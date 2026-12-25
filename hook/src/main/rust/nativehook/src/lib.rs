// SPDX-License-Identifier: LGPL-3.0-only
//! nativehook —— 桌面原生 Hook（最近任务妙享中心按钮隐藏、无字模式抽屉显示标题、卸载举报入口隐藏）。
//!
//! 仅面向桌面进程（`com.miui.home`）：Flutter + Dart AOT（`libapp.so`）中按版本签名
//! 定位并改写目标指令：
//! - `home_hide_recents_world_circulate`：`ApplicationConfig.isSupportRecentsMenuEnterWorldCirculate`
//!   恒返回 false，最近任务侧边菜单不再生成妙享中心（WorldCirculate）按钮。
//! - `home_show_drawer_titles_in_no_word`：无字模式下应用抽屉仍显示应用标题；同一版本
//!   的三个站点作为一次全有或全无事务写入，工作区与应用抽屉热座保持原行为。
//! - `home_title_hide_report_text`：`UninstallController._shouldShowReport` 恒返回 false，
//!   部分应用卸载对话框不再显示「举报该应用」入口。
//!
//! 桌面补丁默认关闭：纯原生桌面（无 classes.dex，Java 入口不运行）由原生库直接读取
//! App 写入的配置文件。设备保护路径 `/data/user_de/0/com.miui.home/files/hyperrefine-native.conf`
//! 在首次解锁前即可读，优先于外部媒体路径；原生库监听配置变化，桌面早于解锁启动时
//! 也能在配置落盘后应用或恢复。补丁应用后常驻只读探测目标指令，发现系统回收导致
//! 指令回退时在预算内事务重打并 best-effort mlock / madvise 看护目标页；出现混合、
//! 未知或不可读指令时 fail-closed 永久停止写入。有 Java 入口的环境可由
//! `NativeHomeBridge` JNI 显式启用/恢复；未开启时不做任何修改。
//!
//! 构建（需 `cargo-ndk`）：
//! ```text
//! cargo ndk -t arm64-v8a -o hook/src/main/jniLibs build --release
//! ```
//! 随后把 `libnativehook.so` 写入 `META-INF/xposed/native_init.list`。

#![allow(non_snake_case)]

use core::ffi::{c_char, c_int, c_void};
use core::sync::atomic::{AtomicBool, AtomicPtr, AtomicU32, AtomicUsize, Ordering};
use std::ffi::{CStr, CString};
use std::io::{BufRead, BufReader, Read};
use std::sync::Mutex;

/// 框架提供的内联 hook 原语。
pub type HookFunType =
    unsafe extern "C" fn(func: *mut c_void, replace: *mut c_void, backup: *mut *mut c_void) -> c_int;
/// 框架提供的取消 hook 原语。
pub type UnhookFunType = unsafe extern "C" fn(func: *mut c_void) -> c_int;
/// 每个 so 载入时的回调。
pub type NativeOnModuleLoaded = unsafe extern "C" fn(name: *const c_char, handle: *mut c_void);

/// 框架传入的结构体（只读）。
#[repr(C)]
pub struct NativeAPIEntries {
    pub version: u32,
    pub hook_func: Option<HookFunType>,
    pub unhook_func: Option<UnhookFunType>,
}

static HOOK: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
static UNHOOK: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());

/// 桌面进程：仅在此进程应用最近任务补丁。
const HOME_PROCESS: &str = "com.miui.home";

/// 桌面 Dart AOT 主库名。
const HOME_APP_LIB: &str = "libapp.so";
/// 纯原生桌面进程读取的配置文件与键（App 侧 `HomeNativeConfigMirror` 原子写入）。
const HOME_CONFIG_KEY: &str = "home_hide_recents_world_circulate";
const HOME_CONFIG_DRAWER_KEY: &str = "home_show_drawer_titles_in_no_word";
const HOME_CONFIG_REPORT_KEY: &str = "home_title_hide_report_text";
const HOME_CONFIG_UPDATED_KEY: &str = "updated_at";
const HOME_CONFIG_FILE: &str = "hyperrefine-native.conf";
/// 设备保护存储中的配置：桌面 directBootAware，首次解锁前外部媒体路径不可读但此路径可读。
const HOME_DE_CONFIG_PATH: &str =
    "/data/user_de/0/com.miui.home/files/hyperrefine-native.conf";
/// 设备保护路径优先；外部媒体为已解锁后的回退通道，若其 `updated_at` 严格更新则覆盖旧的设备保护副本。
const HOME_CONFIG_PATHS: &[&str] = &[
    HOME_DE_CONFIG_PATH,
    "/storage/emulated/0/Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf",
    "/sdcard/Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf",
    "/data/media/0/Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf",
];
#[cfg(not(test))]
const HOME_DIAG_DIR: &str = "/data/user_de/0/com.miui.home/files";
#[cfg(not(test))]
const HOME_DIAG_PATH: &str =
    "/data/user_de/0/com.miui.home/files/hyperrefine-native-diag.txt";
#[cfg(not(test))]
const HOME_DIAG_TMP_PATH: &str =
    "/data/user_de/0/com.miui.home/files/hyperrefine-native-diag.txt.tmp";
#[cfg(not(test))]
const HOME_DIAG_PREV_PATH: &str =
    "/data/user_de/0/com.miui.home/files/hyperrefine-native-diag.previous.txt";
#[cfg(not(test))]
const HOME_DIAG_BACKUP_PATH: &str =
    "/data/user_de/0/com.miui.home/files/hyperrefine-native-diag.previous.txt.bak";
const HOME_DIAG_MAX_BYTES: usize = 8 * 1024;
#[cfg(not(test))]
static HOME_DIAG_WRITE_FAILED_LOGGED: AtomicBool = AtomicBool::new(false);
#[cfg(not(test))]
static HOME_DIAG_LAST_PID: AtomicU32 = AtomicU32::new(0);
#[cfg(not(test))]
static HOME_DIAG_WRITE_LOCK: Mutex<()> = Mutex::new(());

static IS_HOME_PROCESS: AtomicBool = AtomicBool::new(false);
static HOME_FAILED_CLOSED: AtomicBool = AtomicBool::new(false);
/// 串行化桌面配置读取与补丁/恢复，避免监听线程、模块回调与 JNI 交叉。
static HOME_SYNC_LOCK: Mutex<()> = Mutex::new(());
#[cfg(not(test))]
static HOME_CONFIG_WATCHER_STARTED: AtomicBool = AtomicBool::new(false);
#[cfg(not(test))]
static HOME_WATCHDOG_STARTED: AtomicBool = AtomicBool::new(false);

fn lock_home_sync() -> std::sync::MutexGuard<'static, ()> {
    match HOME_SYNC_LOCK.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    }
}

fn home_watchdog_should_monitor(enabled: bool, has_applied_patch: bool) -> bool {
    enabled || has_applied_patch
}

#[cfg(not(test))]
fn any_home_feature_needs_monitor() -> bool {
    (0..HOME_FEATURE_COUNT).any(|feature| {
        let state = &HOME_FEATURE_STATES[feature];
        home_watchdog_should_monitor(
            state.enabled.load(Ordering::Acquire),
            is_feature_applied(state),
        )
    })
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct HomeFeatureSpec {
    name: &'static str,
    config_key: &'static str,
    sites: &'static [usize],
}

const HOME_FEATURE_MAX_SITES: usize = 4;
const HOME_FEATURE_MAX_PATCHES: usize = 32;

struct HomeFeatureState {
    enabled: AtomicBool,
    status: AtomicUsize,
    from_jni: AtomicBool,
    applied: AtomicBool,
    applied_patch_count: AtomicUsize,
    applied_patch_addrs: [AtomicUsize; HOME_FEATURE_MAX_PATCHES],
    applied_originals: [AtomicU32; HOME_FEATURE_MAX_PATCHES],
    applied_replacements: [AtomicU32; HOME_FEATURE_MAX_PATCHES],
    applied_site_count: AtomicUsize,
    applied_base: AtomicUsize,
    applied_exec: AtomicUsize,
    applied_exec_len: AtomicUsize,
    unsupported_base: AtomicUsize,
    unsupported_exec: AtomicUsize,
    unsupported_exec_len: AtomicUsize,
}

impl HomeFeatureState {
    const fn new() -> Self {
        Self {
            enabled: AtomicBool::new(false),
            status: AtomicUsize::new(5),
            from_jni: AtomicBool::new(false),
            applied: AtomicBool::new(false),
            applied_patch_count: AtomicUsize::new(0),
            applied_patch_addrs: [const { AtomicUsize::new(0) }; HOME_FEATURE_MAX_PATCHES],
            applied_originals: [const { AtomicU32::new(0) }; HOME_FEATURE_MAX_PATCHES],
            applied_replacements: [const { AtomicU32::new(0) }; HOME_FEATURE_MAX_PATCHES],
            applied_site_count: AtomicUsize::new(0),
            applied_base: AtomicUsize::new(0),
            applied_exec: AtomicUsize::new(0),
            applied_exec_len: AtomicUsize::new(0),
            unsupported_base: AtomicUsize::new(0),
            unsupported_exec: AtomicUsize::new(0),
            unsupported_exec_len: AtomicUsize::new(0),
        }
    }
}

#[cfg(not(test))]
struct HomeWatchdogWake {
    generation: Mutex<u64>,
    condvar: std::sync::Condvar,
}

#[cfg(not(test))]
static HOME_WATCHDOG_WAKE: HomeWatchdogWake = HomeWatchdogWake {
    generation: Mutex::new(0),
    condvar: std::sync::Condvar::new(),
};

/// 唤醒处于空闲等待或定时等待中的桌面看护线程；不获取同步锁/补丁锁，可安全在任意状态变更点调用。
#[cfg(not(test))]
fn notify_home_watchdog() {
    let mut generation = match HOME_WATCHDOG_WAKE.generation.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    *generation = generation.wrapping_add(1);
    HOME_WATCHDOG_WAKE.condvar.notify_all();
}

#[cfg(test)]
fn notify_home_watchdog() {}

#[cfg(not(test))]
fn home_watchdog_generation() -> u64 {
    match HOME_WATCHDOG_WAKE.generation.lock() {
        Ok(guard) => *guard,
        Err(poisoned) => *poisoned.into_inner(),
    }
}

/// `timeout = None` 时事件驱动休眠直到状态变更通知；返回是否被通知（而非定时超时）。
#[cfg(not(test))]
fn wait_home_watchdog(generation: u64, timeout: Option<std::time::Duration>) -> bool {
    let guard = match HOME_WATCHDOG_WAKE.generation.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    if *guard != generation {
        return true;
    }
    match timeout {
        Some(timeout) => {
            let (guard, wait) = match HOME_WATCHDOG_WAKE.condvar.wait_timeout(guard, timeout) {
                Ok(result) => result,
                Err(poisoned) => poisoned.into_inner(),
            };
            *guard != generation || !wait.timed_out()
        }
        None => {
            let _guard = match HOME_WATCHDOG_WAKE.condvar.wait(guard) {
                Ok(guard) => guard,
                Err(poisoned) => poisoned.into_inner(),
            };
            true
        }
    }
}

#[cfg(not(test))]
extern "C" {
    fn __android_log_print(prio: c_int, tag: *const c_char, fmt: *const c_char, ...) -> c_int;
    fn dlsym(handle: *mut c_void, symbol: *const c_char) -> *mut c_void;
}

#[cfg(test)]
#[no_mangle]
unsafe extern "C" fn dlsym(_handle: *mut c_void, _symbol: *const c_char) -> *mut c_void {
    // SAFETY: 测试桩不访问任何指针。
    core::ptr::null_mut()
}

const LOG_MAX_BYTES: usize = 512;
const LOG_TRUNCATED_SUFFIX: &str = " ...[truncated]";

/// 日志文本消毒：替换内嵌 NUL 并按 UTF-8 边界限制总长度，保证 `CString` 与日志缓冲有界。
fn prepare_log_message(msg: &str) -> String {
    let truncated = msg.len() > LOG_MAX_BYTES;
    let budget = if truncated {
        LOG_MAX_BYTES.saturating_sub(LOG_TRUNCATED_SUFFIX.len())
    } else {
        LOG_MAX_BYTES
    };
    let mut out = String::with_capacity(msg.len().min(LOG_MAX_BYTES));
    for ch in msg.chars() {
        let ch = if ch == '\0' { ' ' } else { ch };
        if out.len() + ch.len_utf8() > budget {
            break;
        }
        out.push(ch);
    }
    if truncated {
        out.push_str(LOG_TRUNCATED_SUFFIX);
    }
    out
}

#[cfg(not(test))]
fn log(msg: &str) {
    let tag = CString::new("NativeHook").unwrap_or_default();
    let fmt = CString::new("%s").unwrap_or_default();
    let text = CString::new(prepare_log_message(msg)).unwrap_or_default();
    // SAFETY: 标签、格式串与文本均为有效 NUL 结尾 C 字符串，格式串固定为 "%s"。
    unsafe {
        __android_log_print(4, tag.as_ptr(), fmt.as_ptr(), text.as_ptr());
    }
}

#[cfg(test)]
fn log(_msg: &str) {}

fn cstring(s: &str) -> CString {
    CString::new(s).unwrap_or_default()
}

/// 安装 hook：成功返回可调用原函数的 trampoline。
fn install_hook(target: *mut c_void, replace: *mut c_void) -> Result<*mut c_void, c_int> {
    let raw = HOOK.load(Ordering::Acquire);
    if raw.is_null() {
        return Err(-1);
    }
    // SAFETY: 指针来自框架注入的 HookFunType。
    let hook: HookFunType = unsafe { core::mem::transmute(raw) };
    let mut backup: *mut c_void = core::ptr::null_mut();
    // SAFETY: 目标与替换函数指针由调用方按 HookFunType 契约提供，backup 指向栈上有效指针。
    let ret = unsafe { hook(target, replace, &mut backup) };
    if ret == 0 {
        Ok(backup)
    } else {
        Err(ret)
    }
}

/// 在指定库句柄内解析符号地址。
fn lookup(handle: *mut c_void, symbol: &str) -> *mut c_void {
    let name = cstring(symbol);
    // SAFETY: `name` 为有效 NUL 结尾 C 字符串；`handle` 由调用方提供。
    unsafe { dlsym(handle, name.as_ptr()) }
}

const PROCESS_NAME_MAX_BYTES: usize = 256;

/// 读取主进程名（`/proc/self/cmdline` 首个字段），读取长度有界。
fn process_name() -> Option<String> {
    let file = std::fs::File::open("/proc/self/cmdline").ok()?;
    let mut bytes = Vec::new();
    let mut limited = file.take((PROCESS_NAME_MAX_BYTES as u64).saturating_add(1));
    limited.read_to_end(&mut bytes).ok()?;
    let scan_len = bytes.len().min(PROCESS_NAME_MAX_BYTES);
    let end = bytes[..scan_len]
        .iter()
        .position(|b| *b == 0)
        .unwrap_or(scan_len);
    Some(String::from_utf8_lossy(&bytes[..end]).into_owned())
}

fn is_process(name: &str) -> bool {
    process_name().as_deref() == Some(name)
}

// =====================================================================
// AOT 签名补丁引擎
// ---------------------------------------------------------------------
// 目标：不依赖函数符号，对已加载的 ELF（桌面 Dart AOT `libapp.so`）按“字节 +
// 掩码”特征定位目标函数，并改写其中的分支/立即数。
//
// 流程：dl_iterate_phdr 找模块 → 可执行段内唯一命中扫描 → 相对偏移定位 4 字节指令
//       → 从 /proc/self/maps 读取原页权限 → 校验签名与范围 → 临时加 W → 校验原值
//       → 事务写入与 ICache 刷新 → 回读校验 → 恢复原页权限。
//
// 签名表仅登记当前已确认的桌面版本；任何冲突（同签名多命中 / 多签名同时命中）
// 或未知版本一律不写入并 fail-closed。
// =====================================================================

type DlIteratePhdrCallback =
    unsafe extern "C" fn(info: *mut DlPhdrInfo, size: usize, data: *mut c_void) -> c_int;

#[repr(C)]
struct DlPhdrInfo {
    dlpi_addr: usize,
    dlpi_name: *const c_char,
    dlpi_phdr: *const ElfPhdr,
    dlpi_phnum: u16,
    dlpi_adds: u64,
    dlpi_subs: u64,
    dlpi_tls_modid: usize,
    dlpi_tls_data: *mut c_void,
}

#[repr(C)]
struct ElfPhdr {
    p_type: u32,
    p_flags: u32,
    p_offset: u64,
    p_vaddr: u64,
    p_paddr: u64,
    p_filesz: u64,
    p_memsz: u64,
    p_align: u64,
}

const PT_LOAD: u32 = 1;
const PF_X: u32 = 1;

#[cfg(not(test))]
extern "C" {
    fn dl_iterate_phdr(callback: DlIteratePhdrCallback, data: *mut c_void) -> c_int;
    fn mprotect(addr: *mut c_void, len: usize, prot: c_int) -> c_int;
    fn mlock(addr: *const c_void, len: usize) -> c_int;
    fn munlock(addr: *const c_void, len: usize) -> c_int;
    fn getauxval(type_: usize) -> usize;
}

#[cfg(not(test))]
fn lock_memory_page(addr: usize, len: usize) -> c_int {
    // SAFETY: `addr` 为页对齐地址，`len` 为页长；mlock 仅锁定用户空间映射页。
    unsafe { mlock(addr as *const c_void, len) }
}

#[cfg(not(test))]
fn unlock_memory_page(addr: usize, len: usize) -> c_int {
    // SAFETY: `addr`/`len` 来自受管页列表，与已成功 mlock 的区间一致。
    unsafe { munlock(addr as *const c_void, len) }
}

#[cfg(test)]
fn lock_memory_page(_addr: usize, _len: usize) -> c_int {
    0
}

#[cfg(test)]
fn unlock_memory_page(_addr: usize, _len: usize) -> c_int {
    0
}

#[cfg(test)]
#[no_mangle]
unsafe extern "C" fn dl_iterate_phdr(_cb: DlIteratePhdrCallback, _data: *mut c_void) -> c_int {
    // SAFETY: 测试桩不调用回调或解引用指针。
    0
}

#[cfg(test)]
#[no_mangle]
unsafe extern "C" fn mprotect(_addr: *mut c_void, _len: usize, _prot: c_int) -> c_int {
    // SAFETY: 测试桩不访问任何指针。
    -1
}

#[cfg(test)]
#[no_mangle]
unsafe extern "C" fn getauxval(_type: usize) -> usize {
    4096
}

const PROT_READ: c_int = 1;
const PROT_WRITE: c_int = 2;
const PROT_EXEC: c_int = 4;
const AT_PAGESZ: usize = 6;

static MOD_BASE: AtomicUsize = AtomicUsize::new(0);
static MOD_EXEC: AtomicUsize = AtomicUsize::new(0);
static MOD_EXEC_LEN: AtomicUsize = AtomicUsize::new(0);

struct PhdrSearch {
    target: *const c_char,
}

/// 期望值的匹配方式与替换值的来源。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum PatchDerive {
    Fixed,
    RetargetBranch {
        source_offset: usize,
    },
    CopyBitsFrom {
        source_offset: usize,
        copy_mask: u32,
    },
    /// 从补丁位置生成跳转到模板内目标指令的无条件/条件分支（`replacement` 为零位移分支基值）。
    BranchToOffset {
        target_offset: usize,
    },
}

/// 一次补丁：相对签名起点的偏移 + 掩码期望原值 + 新值（或派生规则）。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct AotPatch {
    offset: usize,
    expected: u32,
    expected_mask: u32,
    replacement: u32,
    derive: PatchDerive,
}

/// 一条指令模板签名：目标模块 + 定位骨架（bytes+mask，mask=0x00 为通配）与主/回退补丁计划。
struct AotSignature {
    name: &'static str,
    module: &'static str,
    bytes: &'static [u8],
    mask: &'static [u8],
    patches: &'static [AotPatch],
    fallback_patches: &'static [AotPatch],
    validation_only: bool,
}

const PATCH_MASK_EXACT: u32 = u32::MAX;
const A64_TBZ_TBNZ_STRUCT_MASK: u32 = 0xfff8_001f;
const A64_TBZ_TBNZ_IMM14_MASK: u32 = 0x0007_ffe0;
const A64_B_COND_STRUCT_MASK: u32 = 0xff00_001f;
const A64_BL_STRUCT_MASK: u32 = 0xfc00_0000;
const A64_UNSCALED_OFFSET_STRUCT_MASK: u32 = 0xffe0_0fff;
const A64_UNSCALED_OFFSET_IMM9_MASK: u32 = 0x001f_f000;
const A64_NOP: u32 = 0xd503_201f;

// ---- 桌面 Dart AOT 指令模板：固定骨架 + 易变字段通配，不按构建版本分表 ----
// `ApplicationConfig.isSupportRecentsMenuEnterWorldCirculate`：完整 29 条指令函数骨架；
// 入口 helper 调用与字段加载偏移为易变字段，其余骨架（含内部条件分支与 false 返回路径）
// 精确校验。补丁仅把 offset 12 的首个条件分支改为跳转到模板内原有 false 返回路径
// （offset 0x38），保留 prologue 与 helper 调用，并以单条 4 字节指令写入。
static HOME_WORLD_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, // word 0: stp fp, lr, [sp, #-0x10]!
    0xfd, 0x03, 0x0f, 0xaa, // word 1: mov fp, sp
    0x8f, 0x65, 0xd8, 0x97, // word 2: bl <helper> (imm26 volatile)
    0xe0, 0x01, 0x20, 0x37, // word 3: tbnz w0, #4, +0x3c
    0x41, 0x3f, 0x40, 0xf9, // word 4: ldr x1, [x26, #0x78]
    0x21, 0x5c, 0x5e, 0xf9, // word 5: ldr x1, [x1, #imm12] (volatile)
    0x01, 0x01, 0x20, 0x37, // word 6: tbnz w1, #4, +8
    0x41, 0x3f, 0x40, 0xf9, // word 7: ldr x1, [x26, #0x78]
    0x21, 0x64, 0x5e, 0xf9, // word 8: ldr x1, [x1, #imm12] (volatile)
    0xa1, 0x00, 0x20, 0x37, // word 9: tbnz w1, #4, +5
    0x41, 0x3f, 0x40, 0xf9, // word 10: ldr x1, [x26, #0x78]
    0x21, 0x68, 0x5e, 0xf9, // word 11: ldr x1, [x1, #imm12] (volatile)
    0xe0, 0x03, 0x01, 0xaa, // word 12: mov x0, x1
    0x02, 0x00, 0x00, 0x14, // word 13: b +2
    0xc0, 0xc2, 0x00, 0x91, // word 14 (0x38): add x0, x22, #0x30 (false)
    0xef, 0x03, 0x1d, 0xaa, // word 15: mov x15, x29
    0xfd, 0x79, 0xc1, 0xa8, // word 16: ldp fp, lr, [sp], #16
    0xc0, 0x03, 0x5f, 0xd6, // word 17: ret
    0x41, 0x3f, 0x40, 0xf9, // word 18: ldr x1, [x26, #0x78]
    0x21, 0x64, 0x5e, 0xf9, // word 19: ldr x1, [x1, #imm12] (volatile)
    0xa1, 0x00, 0x20, 0x37, // word 20: tbnz w1, #4, +5
    0x41, 0x3f, 0x40, 0xf9, // word 21: ldr x1, [x26, #0x78]
    0x21, 0x68, 0x5e, 0xf9, // word 22: ldr x1, [x1, #imm12] (volatile)
    0xe0, 0x03, 0x01, 0xaa, // word 23: mov x0, x1
    0x02, 0x00, 0x00, 0x14, // word 24: b +2
    0xc0, 0xc2, 0x00, 0x91, // word 25: add x0, x22, #0x30 (false)
    0xef, 0x03, 0x1d, 0xaa, // word 26: mov x15, x29
    0xfd, 0x79, 0xc1, 0xa8, // word 27: ldp fp, lr, [sp], #16
    0xc0, 0x03, 0x5f, 0xd6, // word 28: ret
];
static HOME_WORLD_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, // word 0 exact
    0xff, 0xff, 0xff, 0xff, // word 1 exact
    0x00, 0x00, 0x00, 0xfc, // word 2: BL imm26 volatile
    0xff, 0xff, 0xff, 0xff, // word 3 exact
    0xff, 0xff, 0xff, 0xff, // word 4 exact
    0xff, 0x03, 0xc0, 0xff, // word 5: LDR imm12 volatile
    0xff, 0xff, 0xff, 0xff, // word 6 exact
    0xff, 0xff, 0xff, 0xff, // word 7 exact
    0xff, 0x03, 0xc0, 0xff, // word 8: LDR imm12 volatile
    0xff, 0xff, 0xff, 0xff, // word 9 exact
    0xff, 0xff, 0xff, 0xff, // word 10 exact
    0xff, 0x03, 0xc0, 0xff, // word 11: LDR imm12 volatile
    0xff, 0xff, 0xff, 0xff, // word 12 exact
    0xff, 0xff, 0xff, 0xff, // word 13 exact
    0xff, 0xff, 0xff, 0xff, // word 14 exact
    0xff, 0xff, 0xff, 0xff, // word 15 exact
    0xff, 0xff, 0xff, 0xff, // word 16 exact
    0xff, 0xff, 0xff, 0xff, // word 17 exact
    0xff, 0xff, 0xff, 0xff, // word 18 exact
    0xff, 0x03, 0xc0, 0xff, // word 19: LDR imm12 volatile
    0xff, 0xff, 0xff, 0xff, // word 20 exact
    0xff, 0xff, 0xff, 0xff, // word 21 exact
    0xff, 0x03, 0xc0, 0xff, // word 22: LDR imm12 volatile
    0xff, 0xff, 0xff, 0xff, // word 23 exact
    0xff, 0xff, 0xff, 0xff, // word 24 exact
    0xff, 0xff, 0xff, 0xff, // word 25 exact
    0xff, 0xff, 0xff, 0xff, // word 26 exact
    0xff, 0xff, 0xff, 0xff, // word 27 exact
    0xff, 0xff, 0xff, 0xff, // word 28 exact
];
static HOME_WORLD_PRIMARY_PATCHES: &[AotPatch] = &[AotPatch {
    offset: 12,
    expected: 0x372001e0,
    expected_mask: PATCH_MASK_EXACT,
    replacement: 0x1400_0000, // b <template false return path>
    derive: PatchDerive::BranchToOffset { target_offset: 0x38 },
}];

// ---- 抽屉无字模式站点模板：4 个站点由 feature 级多站点事务整体写入 ----
// `_getTopPadding`：仅当组件使用自定义配置（抽屉网格 / 抽屉搜索推荐）时，
// 无字模式下仍计算标题顶部 padding；工作区 / 文件夹 / 停靠栏组件继续返回 0。
static HOME_DRAWER_TOP_TEMPLATE_BYTES: &[u8] = &[
    0xe0, 0x03, 0x01, 0xaa,
    0xe1, 0x03, 0x02, 0xaa,
    0xa2, 0x83, 0x1f, 0xf8,
    0x0b, 0xd0, 0x0f, 0x94,
    0xa0, 0x00, 0x20, 0x36,
    0x00, 0x1c, 0x20, 0x6e,
    0xef, 0x03, 0x1d, 0xaa,
    0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6,
    0xa0, 0x83, 0x5f, 0xf8,
    0x01, 0xf0, 0x4f, 0xb8,
    0x21, 0x80, 0x1c, 0x8b,
    0x70, 0x23, 0x40, 0xf9,
    0x3f, 0x00, 0x10, 0x6b,
    0xa0, 0x04, 0x00, 0x54,
    0xa1, 0x00, 0x20, 0x37,
    0x00, 0x1c, 0x20, 0x6e,
    0xef, 0x03, 0x1d, 0xaa,
    0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6,
];
static HOME_DRAWER_TOP_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 3: BL imm26 volatile
    0x1f, 0x00, 0xf8, 0xff, // word 4: TBZ/TBNZ imm14 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x0f, 0xe0, 0xff, // word 10: LDUR/STUR imm9 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x1f, 0x00, 0x00, 0xff, // word 14: B.cond cond kept, imm19 volatile
    0x1f, 0x00, 0xf8, 0xff, // word 15: TBZ/TBNZ imm14 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_DRAWER_TOP_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 0,
        expected: 0xaa0103e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf81f03a1, // stur x1, [x29, #-0x10]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 36,
        expected: 0xf85f83a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xa97f07a0, // ldp x0, x1, [x29, #-0x10]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 40,
        expected: 0xb84ff001,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0xb8400022, // ldur w2, [x1, #imm9]
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 40,
            copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
        },
    },
    AotPatch {
        offset: 44,
        expected: 0x8b1c8021,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8042, // add x2, x2, x28, lsl #32
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 52,
        expected: 0x6b10003f,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x6b10005f, // cmp w2, w16
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 60,
        expected: 0x372000a1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x37200002, // tbnz w2, #4, <imm14>
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 60,
            copy_mask: A64_TBZ_TBNZ_IMM14_MASK,
        },
    },
    AotPatch {
        offset: 64,
        expected: 0x6e201c00,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb8417002, // ldur w2, [x0, #0x17]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 68,
        expected: 0xaa1d03ef,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8042, // add x2, x2, x28, lsl #32
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 72,
        expected: 0xa8c179fd,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb840b042, // ldur w2, [x2, #0xb]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 76,
        expected: 0xd65f03c0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x3727fe42, // tbnz w2, #4, return-0 epilogue
        derive: PatchDerive::Fixed,
    },
];

// `_buildTextWidget` 早期分支：无字模式下仅允许自定义配置（抽屉）组件继续构建标题；
// 其他组件仍走原生空 widget 返回路径。
static HOME_DRAWER_EARLY_TEMPLATE_BYTES: &[u8] = &[
    0xe0, 0x03, 0x02, 0xaa,
    0xa2, 0x03, 0x1f, 0xf8,
    0xe2, 0x03, 0x01, 0xaa,
    0xa1, 0x83, 0x1f, 0xf8,
    0xe1, 0x03, 0x03, 0xaa,
    0x01, 0x1c, 0xa0, 0x4e,
    0xa3, 0x83, 0x1e, 0xf8,
    0xa0, 0x03, 0x1a, 0xfc,
    0x21, 0x00, 0x80, 0xd2,
    0x65, 0xf1, 0x1f, 0x94,
    0xe2, 0x03, 0x00, 0xaa,
    0xa0, 0x83, 0x5e, 0xf8,
    0xa2, 0x03, 0x1e, 0xf8,
    0x40, 0xf0, 0x00, 0xb8,
    0x01, 0xf0, 0x4f, 0xb8,
    0x21, 0x80, 0x1c, 0x8b,
    0x70, 0x23, 0x40, 0xf9,
    0x3f, 0x00, 0x10, 0x6b,
    0xe0, 0x36, 0x00, 0x54,
    0xe1, 0x00, 0x20, 0x36,
    0xe1, 0x03, 0x00, 0xaa,
];
static HOME_DRAWER_EARLY_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x0f, 0xe0, 0xff, // word 7: LDUR/STUR imm9 volatile
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 9: BL imm26 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x0f, 0xe0, 0xff, // word 14: LDUR/STUR imm9 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x1f, 0x00, 0x00, 0xff, // word 18: B.cond cond kept, imm19 volatile
    0x1f, 0x00, 0xf8, 0xff, // word 19: TBZ/TBNZ imm14 volatile
    0xff, 0xff, 0xff, 0xff,
];
static HOME_DRAWER_EARLY_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 0,
        expected: 0xaa0203e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xa93f07a2, // stp x2, x1, [x29, #-0x10]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 4,
        expected: 0xf81f03a2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf81e83a3, // stur x3, [x29, #-0x18]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 8,
        expected: 0xaa0103e2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xfc0003a0, // stur d0, [x29, #imm9]
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 28,
            copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
        },
    },
    AotPatch {
        offset: 12,
        expected: 0xf81f83a1,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb8400064, // ldur w4, [x3, #imm9]
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 56,
            copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
        },
    },
    AotPatch {
        offset: 16,
        expected: 0xaa0303e1,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8084, // add x4, x4, x28, lsl #32
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 20,
        expected: 0x4ea01c01,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf9402370, // ldr x16, [x27, #0x40]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 24,
        expected: 0xf81e83a3,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x6b10009f, // cmp w4, w16
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 28,
        expected: 0xfc1a03a0,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0x54000000, // b.eq <throw target>
        derive: PatchDerive::RetargetBranch { source_offset: 72 },
    },
    AotPatch {
        offset: 32,
        expected: 0xd2800021,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x372000a4, // tbnz w4, #4, <allocator path>
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 36,
        expected: 0x941ff165,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0xb8417024, // ldur w4, [x1, #0x17]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 40,
        expected: 0xaa0003e2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8084, // add x4, x4, x28, lsl #32
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 44,
        expected: 0xf85e83a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb840b084, // ldur w4, [x4, #0xb]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 48,
        expected: 0xf81e03a2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x37200004, // tbnz w4, #4, <empty widget target>
        derive: PatchDerive::RetargetBranch { source_offset: 76 },
    },
    AotPatch {
        offset: 52,
        expected: 0xb800f040,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd2800021, // mov x1, #1
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 56,
        expected: 0xb84ff001,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0x94000000, // bl <allocator target>
        derive: PatchDerive::RetargetBranch { source_offset: 36 },
    },
    AotPatch {
        offset: 60,
        expected: 0x8b1c8021,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf85e83a3, // ldur x3, [x29, #-0x18]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 64,
        expected: 0xf9402370,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf81e03a0, // stur x0, [x29, #-0x20]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 68,
        expected: 0x6b10003f,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb800f003, // stur w3, [x0, #0xf]
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 72,
        expected: 0x540036e0,
        expected_mask: A64_B_COND_STRUCT_MASK,
        replacement: 0xaa0303e1, // mov x1, x3
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 76,
        expected: 0x362000e1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: A64_NOP,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 80,
        expected: 0xaa0003e1,
        expected_mask: PATCH_MASK_EXACT,
        replacement: A64_NOP,
        derive: PatchDerive::Fixed,
    },
];

// `_buildTextWidget` 配置读取链校验：确认 widget -> ShortcutIconWidgetConfig -> custom bool
// 的字段布局；不写入字节，布局不符时整功能 fail-closed。
static HOME_DRAWER_CONFIG_TEMPLATE_BYTES: &[u8] = &[
    0xa0, 0x83, 0x5f, 0xf8,
    0xa0, 0x83, 0x19, 0xfc,
    0x01, 0x70, 0x41, 0xb8,
    0x21, 0x80, 0x1c, 0x8b,
    0x22, 0xb0, 0x40, 0xb8,
    0x42, 0x80, 0x1c, 0x8b,
    0xa2, 0x00, 0x20, 0x37,
    0x22, 0x70, 0x40, 0xb8,
    0x42, 0x80, 0x1c, 0x8b,
];
static HOME_DRAWER_CONFIG_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x0f, 0xe0, 0xff, // word 1: LDUR/STUR imm9 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x1f, 0x00, 0xf8, 0xff, // word 6: TBZ/TBNZ imm14 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];

// `_buildTextWidget` 第三处 `!isNoWord`：标题 widget 始终按非无字路径构建。
static HOME_DRAWER_THIRD_TEMPLATE_BYTES: &[u8] = &[
    0x20, 0x00, 0x7c, 0xd2, // fixed instruction
    0xa1, 0x03, 0x5f, 0xf8, // fixed instruction
    0xa0, 0x83, 0x1f, 0xf8, // fixed instruction
    0x37, 0x90, 0xce, 0x97, // bl <imm26> (volatile)
    0xa0, 0x03, 0x1f, 0xf8, // fixed instruction
    0xff, 0x0d, 0x15, 0x94, // bl <imm26> (volatile)
];
static HOME_DRAWER_THIRD_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 3: BL imm26 volatile
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 5: BL imm26 volatile
];
static HOME_DRAWER_THIRD_PATCHES: &[AotPatch] = &[AotPatch {
    offset: 0,
    expected: 0xd27c0020,
    expected_mask: PATCH_MASK_EXACT,
    replacement: 0x910082c0, // add x0, x22, #0x20
    derive: PatchDerive::Fixed,
}];

// `UninstallController._shouldShowReport`：完整 35 条指令函数骨架；返回路径末尾的
// `eor x0, x1, #0x10` 是正常返回的唯一出口，单条补丁将其替换为 Dart AOT false 单例
// `add x0, x22, #0x30`，保留 prologue、检查逻辑与 epilogue。
static HOME_REPORT_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, // word 0: stp fp, lr, [sp, #-0x10]!
    0xfd, 0x03, 0x0f, 0xaa, // word 1: mov fp, sp
    0xef, 0x41, 0x00, 0xd1, // word 2: sub sp, sp, #0x10
    0x40, 0xb0, 0x40, 0xb8, // word 3: ldur w0, [x2, #0xb]
    0x01, 0x7c, 0x41, 0x93, // word 4: sbfx x1, x0, #1, #31
    0x61, 0x00, 0x00, 0xb4, // word 5: cbz x1, +0xc
    0x3f, 0x04, 0x00, 0xf1, // word 6: cmp x1, #1
    0x6d, 0x00, 0x00, 0x54, // word 7: b.le +0xc
    0xc1, 0x82, 0x00, 0x91, // word 8: add x1, x22, #0x20
    0x15, 0x00, 0x00, 0x14, // word 9: b +0x54
    0xe0, 0x03, 0x01, 0xaa, // word 10: mov x0, x1
    0x01, 0x00, 0x80, 0xd2, // word 11: mov x1, #0
    0x3f, 0x00, 0x00, 0xeb, // word 12: subs xzr, x1, x0
    0xa2, 0x02, 0x00, 0x54, // word 13: b.hs +0x54
    0x40, 0xf0, 0x40, 0xb8, // word 14: ldur w0, [x2, #0xf]
    0x00, 0x80, 0x1c, 0x8b, // word 15: add x0, x0, x28
    0x01, 0xf0, 0x40, 0xb8, // word 16: ldur w0, [x0, #0xf]
    0x21, 0x80, 0x1c, 0x8b, // word 17: add x1, x1, x28
    0x20, 0x70, 0x4c, 0xb8, // word 18: ldur w0, [x1, #0xc7]
    0x00, 0x80, 0x1c, 0x8b, // word 19: add x0, x0, x28
    0x01, 0xf0, 0x5f, 0xf8, // word 20: ldur x1, [x0, #-1]
    0x21, 0x7c, 0x4c, 0xd3, // word 21: ubfx x1, x1, #12, #20
    0x70, 0xb7, 0x40, 0x91, // word 22: add x16, x27, #imm12 (volatile)
    0x10, 0x22, 0x46, 0xf9, // word 23: ldr x16, [x16, #imm12] (volatile)
    0xf0, 0x01, 0x00, 0xa9, // word 24: stp x16, x0, [sp]
    0xe0, 0x03, 0x01, 0xaa, // word 25: mov x0, x1
    0xfe, 0x03, 0x00, 0xaa, // word 26: mov x30, x0
    0xbe, 0x7a, 0x7e, 0xf8, // word 27: ldur x30, [x21, #-0x19]
    0xc0, 0x03, 0x3f, 0xd6, // word 28: blr x30
    0xe1, 0x03, 0x00, 0xaa, // word 29: mov x1, x0
    0x20, 0x00, 0x7c, 0xd2, // word 30 (0x78): eor x0, x1, #0x10
    0xef, 0x03, 0x1d, 0xaa, // word 31: mov x15, x29
    0xfd, 0x79, 0xc1, 0xa8, // word 32: ldp fp, lr, [sp], #16
    0xc0, 0x03, 0x5f, 0xd6, // word 33: ret
    0xe6, 0x3a, 0x1e, 0x94, // word 34: bl <helper> (imm26 volatile)
];
static HOME_REPORT_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, // word 0 exact
    0xff, 0xff, 0xff, 0xff, // word 1 exact
    0xff, 0xff, 0xff, 0xff, // word 2 exact
    0xff, 0xff, 0xff, 0xff, // word 3 exact
    0xff, 0xff, 0xff, 0xff, // word 4 exact
    0xff, 0xff, 0xff, 0xff, // word 5 exact
    0xff, 0xff, 0xff, 0xff, // word 6 exact
    0xff, 0xff, 0xff, 0xff, // word 7 exact
    0xff, 0xff, 0xff, 0xff, // word 8 exact
    0xff, 0xff, 0xff, 0xff, // word 9 exact
    0xff, 0xff, 0xff, 0xff, // word 10 exact
    0xff, 0xff, 0xff, 0xff, // word 11 exact
    0xff, 0xff, 0xff, 0xff, // word 12 exact
    0xff, 0xff, 0xff, 0xff, // word 13 exact
    0xff, 0xff, 0xff, 0xff, // word 14 exact
    0xff, 0xff, 0xff, 0xff, // word 15 exact
    0xff, 0xff, 0xff, 0xff, // word 16 exact
    0xff, 0xff, 0xff, 0xff, // word 17 exact
    0xff, 0xff, 0xff, 0xff, // word 18 exact
    0xff, 0xff, 0xff, 0xff, // word 19 exact
    0xff, 0xff, 0xff, 0xff, // word 20 exact
    0xff, 0xff, 0xff, 0xff, // word 21 exact
    0xff, 0x03, 0xc0, 0xff, // word 22: ADD imm12 volatile
    0xff, 0x03, 0xc0, 0xff, // word 23: LDR imm12 volatile
    0xff, 0xff, 0xff, 0xff, // word 24 exact
    0xff, 0xff, 0xff, 0xff, // word 25 exact
    0xff, 0xff, 0xff, 0xff, // word 26 exact
    0xff, 0xff, 0xff, 0xff, // word 27 exact
    0xff, 0xff, 0xff, 0xff, // word 28 exact
    0xff, 0xff, 0xff, 0xff, // word 29 exact
    0xff, 0xff, 0xff, 0xff, // word 30 exact
    0xff, 0xff, 0xff, 0xff, // word 31 exact
    0xff, 0xff, 0xff, 0xff, // word 32 exact
    0xff, 0xff, 0xff, 0xff, // word 33 exact
    0x00, 0x00, 0x00, 0xfc, // word 34: BL imm26 volatile
];
static HOME_REPORT_PRIMARY_PATCHES: &[AotPatch] = &[AotPatch {
    offset: 120,
    expected: 0xd27c0020,
    expected_mask: PATCH_MASK_EXACT,
    replacement: 0x9100c2c0, // add x0, x22, #0x30
    derive: PatchDerive::Fixed,
}];

const HOME_AOT_WORLD_TEMPLATE_INDEX: usize = 0;
const HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX: usize = 1;
const HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX: usize = 2;
const HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX: usize = 3;
const HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX: usize = 4;
const HOME_AOT_REPORT_TEMPLATE_INDEX: usize = 5;

static AOT_SIGNATURES: &[AotSignature] = &[
    AotSignature {
        name: "home-world-circulate-template",
        module: HOME_APP_LIB,
        bytes: HOME_WORLD_TEMPLATE_BYTES,
        mask: HOME_WORLD_TEMPLATE_MASK,
        patches: HOME_WORLD_PRIMARY_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-drawer-top-padding-template",
        module: HOME_APP_LIB,
        bytes: HOME_DRAWER_TOP_TEMPLATE_BYTES,
        mask: HOME_DRAWER_TOP_TEMPLATE_MASK,
        patches: HOME_DRAWER_TOP_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-drawer-text-early-template",
        module: HOME_APP_LIB,
        bytes: HOME_DRAWER_EARLY_TEMPLATE_BYTES,
        mask: HOME_DRAWER_EARLY_TEMPLATE_MASK,
        patches: HOME_DRAWER_EARLY_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-drawer-text-third-template",
        module: HOME_APP_LIB,
        bytes: HOME_DRAWER_THIRD_TEMPLATE_BYTES,
        mask: HOME_DRAWER_THIRD_TEMPLATE_MASK,
        patches: HOME_DRAWER_THIRD_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-drawer-config-template",
        module: HOME_APP_LIB,
        bytes: HOME_DRAWER_CONFIG_TEMPLATE_BYTES,
        mask: HOME_DRAWER_CONFIG_TEMPLATE_MASK,
        patches: &[],
        fallback_patches: &[],
        validation_only: true,
    },
    AotSignature {
        name: "home-report-entry-template",
        module: HOME_APP_LIB,
        bytes: HOME_REPORT_TEMPLATE_BYTES,
        mask: HOME_REPORT_TEMPLATE_MASK,
        patches: HOME_REPORT_PRIMARY_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
];

const HOME_WORLD_SITES: [usize; 1] = [HOME_AOT_WORLD_TEMPLATE_INDEX];
const HOME_DRAWER_SITES: [usize; 4] = [
    HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX,
    HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX,
    HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX,
    HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX,
];
const HOME_REPORT_SITES: [usize; 1] = [HOME_AOT_REPORT_TEMPLATE_INDEX];

const HOME_FEATURE_WORLD: usize = 0;
const HOME_FEATURE_DRAWER: usize = 1;
const HOME_FEATURE_REPORT: usize = 2;
const HOME_FEATURE_COUNT: usize = 3;

static HOME_FEATURE_SPECS: [HomeFeatureSpec; HOME_FEATURE_COUNT] = [
    HomeFeatureSpec {
        name: "world_circulate",
        config_key: HOME_CONFIG_KEY,
        sites: &HOME_WORLD_SITES,
    },
    HomeFeatureSpec {
        name: "drawer_titles",
        config_key: HOME_CONFIG_DRAWER_KEY,
        sites: &HOME_DRAWER_SITES,
    },
    HomeFeatureSpec {
        name: "hide_report",
        config_key: HOME_CONFIG_REPORT_KEY,
        sites: &HOME_REPORT_SITES,
    },
];
/// 桌面补丁的定位/启用/恢复串行化；保证 `MOD_*` 扫描上下文不被并发覆盖。
static HOME_LOCK: Mutex<()> = Mutex::new(());

fn lock_home_patch() -> std::sync::MutexGuard<'static, ()> {
    match HOME_LOCK.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    }
}

// 返回给 Java 侧的真实补丁状态；与 NativeHomeBridge 常量一一对应。
const HOME_STATUS_NOT_PROCESS: i32 = 0;
const HOME_STATUS_APPLIED: i32 = 1;
const HOME_STATUS_WAITING_MODULE: i32 = 2;
const HOME_STATUS_UNSUPPORTED: i32 = 3;
const HOME_STATUS_PATCH_FAILED: i32 = 4;
const HOME_STATUS_DISABLED: i32 = 5;

static HOME_FEATURE_STATES: [HomeFeatureState; HOME_FEATURE_COUNT] = [
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
];

/// 查找指定模块（完整库名或路径最后一段精确匹配），返回 `(load_base, exec_addr, exec_len)`；未找到返回 0。
fn find_module(suffix: &str) -> (usize, usize, usize) {
    MOD_BASE.store(0, Ordering::Release);
    MOD_EXEC.store(0, Ordering::Release);
    MOD_EXEC_LEN.store(0, Ordering::Release);
    let name = cstring(suffix);
    let mut search = PhdrSearch {
        target: name.as_ptr(),
    };
    let data = (&mut search as *mut PhdrSearch).cast::<c_void>();
    // SAFETY: `data` 指向本栈帧的 `PhdrSearch`，在 `dl_iterate_phdr` 同步回调期间有效。
    let _ = unsafe { dl_iterate_phdr(phdr_cb, data) };
    (
        MOD_BASE.load(Ordering::Acquire),
        MOD_EXEC.load(Ordering::Acquire),
        MOD_EXEC_LEN.load(Ordering::Acquire),
    )
}

fn library_name_matches(name: &[u8], target: &[u8]) -> bool {
    if name.is_empty() || target.is_empty() || name.len() < target.len() {
        return false;
    }
    if name == target {
        return true;
    }
    name.len() > target.len()
        && name[name.len() - target.len() - 1] == b'/'
        && &name[name.len() - target.len()..] == target
}

fn library_path_matches(name: &str, target: &str) -> bool {
    name == target
        || name
            .strip_suffix(target)
            .and_then(|prefix| prefix.strip_suffix('/'))
            .is_some()
}

/// 记录目标模块的 load base 与可执行段范围。
unsafe extern "C" fn phdr_cb(info: *mut DlPhdrInfo, _size: usize, data: *mut c_void) -> c_int {
    if info.is_null() || data.is_null() {
        return 0;
    }
    // SAFETY: 回调数据来自 `find_module` 的栈上 `PhdrSearch`，同步调用期间有效。
    let search = unsafe { &*(data as *const PhdrSearch) };
    if search.target.is_null() {
        return 0;
    }
    // SAFETY: `dl_iterate_phdr` 保证传入的 `info` 指针非空且仅在回调期间有效。
    let info = unsafe { &*info };
    if info.dlpi_name.is_null() {
        return 0;
    }
    // SAFETY: `search.target` 来自有效 `CString`；`dlpi_name` 已判空，加载器提供 NUL 结尾字符串。
    let target = unsafe { CStr::from_ptr(search.target) }.to_bytes();
    // SAFETY: 同上，`dlpi_name` 已判空且由动态链接器提供有效 NUL 结尾字符串。
    let name = unsafe { CStr::from_ptr(info.dlpi_name) }.to_bytes();
    if !library_name_matches(name, target) {
        return 0;
    }
    if info.dlpi_phnum > 0 && info.dlpi_phdr.is_null() {
        return 0;
    }
    for i in 0..info.dlpi_phnum as usize {
        // SAFETY: `dlpi_phdr` 已判空，`dlpi_phnum` 由加载器给出，`i` 在其范围内。
        let ph = unsafe { &*info.dlpi_phdr.add(i) };
        if ph.p_type == PT_LOAD && (ph.p_flags & PF_X) != 0 {
            let Ok(vaddr) = usize::try_from(ph.p_vaddr) else {
                return 0;
            };
            let Ok(len) = usize::try_from(ph.p_memsz) else {
                return 0;
            };
            if len == 0 {
                return 0;
            }
            let Some(exec) = info.dlpi_addr.checked_add(vaddr) else {
                return 0;
            };
            if exec.checked_add(len).is_none() {
                return 0;
            }
            MOD_BASE.store(info.dlpi_addr, Ordering::Release);
            MOD_EXEC.store(exec, Ordering::Release);
            MOD_EXEC_LEN.store(len, Ordering::Release);
            break;
        }
    }
    1
}

fn is_a64_tbz_tbnz(word: u32) -> bool {
    matches!(word >> 24, 0x36 | 0x37)
}

fn is_a64_b_cond(word: u32) -> bool {
    (word & 0xff00_0010) == 0x5400_0000
}

fn is_a64_bl(word: u32) -> bool {
    word >> 26 == 0x25
}

fn is_a64_b(word: u32) -> bool {
    word >> 26 == 0x05
}

fn sign_extend(value: u32, bits: u32) -> i32 {
    let shift = 32 - bits;
    ((value << shift) as i32) >> shift
}

fn extract_branch_offset_words(word: u32) -> Option<i32> {
    if is_a64_tbz_tbnz(word) {
        Some(sign_extend((word >> 5) & 0x3fff, 14))
    } else if is_a64_b_cond(word) {
        Some(sign_extend((word >> 5) & 0x7ffff, 19))
    } else if is_a64_b(word) || is_a64_bl(word) {
        Some(sign_extend(word & 0x03ff_ffff, 26))
    } else {
        None
    }
}

fn is_zero_imm_branch(word: u32) -> bool {
    if is_a64_tbz_tbnz(word) {
        (word & A64_TBZ_TBNZ_IMM14_MASK) == 0
    } else if is_a64_b_cond(word) {
        (word & 0x00ff_ffe0) == 0
    } else if is_a64_b(word) || is_a64_bl(word) {
        (word & 0x03ff_ffff) == 0
    } else {
        false
    }
}

fn encode_branch_offset_words(base: u32, imm_words: i32) -> Option<u32> {
    if !is_zero_imm_branch(base) {
        return None;
    }
    if is_a64_tbz_tbnz(base) {
        if !(-(1 << 13)..(1 << 13)).contains(&imm_words) {
            return None;
        }
        Some((base & A64_TBZ_TBNZ_STRUCT_MASK) | (((imm_words as u32) & 0x3fff) << 5))
    } else if is_a64_b_cond(base) {
        if !(-(1 << 18)..(1 << 18)).contains(&imm_words) {
            return None;
        }
        Some((base & A64_B_COND_STRUCT_MASK) | (((imm_words as u32) & 0x7ffff) << 5))
    } else if is_a64_b(base) || is_a64_bl(base) {
        if !(-(1 << 25)..(1 << 25)).contains(&imm_words) {
            return None;
        }
        Some((base & 0xfc00_0000) | ((imm_words as u32) & 0x03ff_ffff))
    } else {
        None
    }
}

fn retarget_branch(
    replacement_base: u32,
    source_word: u32,
    source_offset: usize,
    dest_offset: usize,
) -> Option<u32> {
    let source_imm = extract_branch_offset_words(source_word)?;
    let delta_bytes = source_offset as i64 - dest_offset as i64;
    if delta_bytes % 4 != 0 {
        return None;
    }
    let new_imm = i32::try_from(source_imm as i64 + delta_bytes / 4).ok()?;
    encode_branch_offset_words(replacement_base, new_imm)
}

fn copy_bits_from(replacement_base: u32, source_word: u32, copy_mask: u32) -> Option<u32> {
    if copy_mask == 0 || (replacement_base & copy_mask) != 0 {
        return None;
    }
    Some((replacement_base & !copy_mask) | (source_word & copy_mask))
}

fn branch_to_offset(replacement_base: u32, patch_offset: usize, target_offset: usize) -> Option<u32> {
    let delta_bytes = target_offset as i64 - patch_offset as i64;
    if delta_bytes % 4 != 0 {
        return None;
    }
    let imm_words = i32::try_from(delta_bytes / 4).ok()?;
    encode_branch_offset_words(replacement_base, imm_words)
}

fn patch_word_matches(patch: &AotPatch, word: u32) -> bool {
    (word & patch.expected_mask) == (patch.expected & patch.expected_mask)
}

fn patch_replacement_with_source(
    patch: &AotPatch,
    word: u32,
    source_word: Option<u32>,
) -> Option<u32> {
    if !patch_word_matches(patch, word) {
        return None;
    }
    let replacement = match patch.derive {
        PatchDerive::Fixed => patch.replacement,
        PatchDerive::RetargetBranch { source_offset } => retarget_branch(
            patch.replacement,
            source_word?,
            source_offset,
            patch.offset,
        )?,
        PatchDerive::CopyBitsFrom {
            copy_mask,
            ..
        } => copy_bits_from(patch.replacement, source_word?, copy_mask)?,
        PatchDerive::BranchToOffset { target_offset } => {
            branch_to_offset(patch.replacement, patch.offset, target_offset)?
        }
    };
    if replacement == word {
        return None;
    }
    Some(replacement)
}

fn validate_derive_source_offset(
    source_offset: usize,
    sig_len: usize,
) -> Result<(), &'static str> {
    if source_offset & 3 != 0 {
        return Err("unaligned derive source offset");
    }
    let Some(end) = source_offset.checked_add(4) else {
        return Err("derive source offset overflow");
    };
    if end > sig_len {
        return Err("derive source offset outside signature");
    }
    Ok(())
}

fn validate_patch_list(
    patches: &[AotPatch],
    sig_len: usize,
    require_nonempty: bool,
) -> Result<(), &'static str> {
    if require_nonempty && patches.is_empty() {
        return Err("empty patch set");
    }
    for (i, patch) in patches.iter().enumerate() {
        match (patch.derive, patch.expected_mask) {
            (PatchDerive::Fixed, PATCH_MASK_EXACT) => {
                if patch.expected == patch.replacement {
                    return Err("patch replacement equals expected");
                }
            }
            (PatchDerive::Fixed, A64_TBZ_TBNZ_STRUCT_MASK) => {
                if !is_a64_tbz_tbnz(patch.expected) {
                    return Err("structural patch expected must be TBZ/TBNZ");
                }
                if patch.replacement != A64_NOP && !is_a64_tbz_tbnz(patch.replacement) {
                    return Err("structural fixed patch replacement must be NOP or TBZ/TBNZ");
                }
                if (patch.expected & patch.expected_mask)
                    == (patch.replacement & patch.expected_mask)
                {
                    return Err("patch replacement equals expected");
                }
            }
            (PatchDerive::Fixed, A64_B_COND_STRUCT_MASK) => {
                if !is_a64_b_cond(patch.expected) {
                    return Err("structural patch expected must be B.cond");
                }
                if (patch.expected & patch.expected_mask)
                    == (patch.replacement & patch.expected_mask)
                {
                    return Err("patch replacement equals expected");
                }
            }
            (PatchDerive::Fixed, A64_BL_STRUCT_MASK) => {
                if !is_a64_bl(patch.expected) {
                    return Err("structural patch expected must be BL");
                }
                if (patch.expected & patch.expected_mask)
                    == (patch.replacement & patch.expected_mask)
                {
                    return Err("patch replacement equals expected");
                }
            }
            (
                PatchDerive::RetargetBranch { source_offset },
                PATCH_MASK_EXACT | A64_UNSCALED_OFFSET_STRUCT_MASK,
            ) => {
                if !is_zero_imm_branch(patch.replacement) {
                    return Err("retarget branch replacement must be zero-imm branch");
                }
                validate_derive_source_offset(source_offset, sig_len)?;
            }
            (
                PatchDerive::CopyBitsFrom {
                    source_offset,
                    copy_mask,
                },
                mask,
            ) => {
                if copy_mask == 0 {
                    return Err("copy bits mask must be nonzero");
                }
                if (patch.replacement & copy_mask) != 0 {
                    return Err("copy bits replacement overlaps copy mask");
                }
                if mask != PATCH_MASK_EXACT && (mask & copy_mask) != 0 {
                    return Err("copy bits expected mask overlaps copy mask");
                }
                validate_derive_source_offset(source_offset, sig_len)?;
            }
            (PatchDerive::BranchToOffset { target_offset }, PATCH_MASK_EXACT) => {
                if !is_zero_imm_branch(patch.replacement) {
                    return Err("branch-to-offset replacement must be zero-imm branch");
                }
                if target_offset & 3 != 0 {
                    return Err("unaligned branch target offset");
                }
                let Some(target_end) = target_offset.checked_add(4) else {
                    return Err("branch target offset overflow");
                };
                if target_end > sig_len {
                    return Err("branch target offset outside signature");
                }
                if target_offset == patch.offset {
                    return Err("branch target equals patch offset");
                }
                if patch.offset & 3 == 0 {
                    let Some(derived) =
                        branch_to_offset(patch.replacement, patch.offset, target_offset)
                    else {
                        return Err("branch target displacement out of range");
                    };
                    if derived == patch.expected {
                        return Err("patch replacement equals expected");
                    }
                }
            }
            _ => return Err("unsupported patch mask/derive"),
        }
        if patch.offset & 3 != 0 {
            return Err("unaligned patch offset");
        }
        let Some(end) = patch.offset.checked_add(4) else {
            return Err("patch offset overflow");
        };
        if end > sig_len {
            return Err("patch offset outside signature");
        }
        for prev in &patches[..i] {
            let Some(prev_end) = prev.offset.checked_add(4) else {
                return Err("patch offset overflow");
            };
            if patch.offset < prev_end && prev.offset < end {
                return Err("overlapping patches");
            }
        }
    }
    Ok(())
}

/// 校验签名表项自身不变量；任何不满足的静态表项在写入前即被拒绝。
fn validate_signature(sig: &AotSignature) -> Result<(), &'static str> {
    if sig.module != HOME_APP_LIB {
        return Err("signature module mismatch");
    }
    if sig.bytes.is_empty() {
        return Err("empty signature bytes");
    }
    if sig.bytes.len() % 4 != 0 {
        return Err("signature length not 4-byte aligned");
    }
    if sig.mask.len() != sig.bytes.len() {
        return Err("signature mask length mismatch");
    }
    if sig.validation_only {
        if !sig.patches.is_empty() {
            return Err("validation-only signature must not have patches");
        }
        if !sig.fallback_patches.is_empty() {
            return Err("validation-only signature must not have fallback patches");
        }
    } else {
        validate_patch_list(sig.patches, sig.bytes.len(), true)?;
        validate_patch_list(sig.fallback_patches, sig.bytes.len(), false)?;
    }
    Ok(())
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum ScanOutcome {
    NotFound,
    Found(usize),
    Multiple { first: usize, second: usize },
    Invalid(&'static str),
}

/// 在可执行段内按 4 字节步长扫描签名；同一映射内校验可读可执行后再读取字节。
fn scan_signature_with<B: PatchBackend>(
    sig: &AotSignature,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> ScanOutcome {
    if let Err(reason) = validate_signature(sig) {
        return ScanOutcome::Invalid(reason);
    }
    if exec == 0 || exec_len == 0 {
        return ScanOutcome::Invalid("empty exec segment");
    }
    if exec & 3 != 0 {
        return ScanOutcome::Invalid("unaligned exec segment");
    }
    let Some(exec_end) = exec.checked_add(exec_len) else {
        return ScanOutcome::Invalid("exec segment overflow");
    };
    let n = sig.bytes.len();
    if n > exec_len {
        return ScanOutcome::NotFound;
    }
    let Some(limit) = exec_end.checked_sub(n) else {
        return ScanOutcome::NotFound;
    };
    let mut cursor = exec;
    let mut first_hit: Option<usize> = None;
    while cursor <= limit {
        let Some(map) = backend.mapping(cursor) else {
            return ScanOutcome::Invalid("exec segment mapping unavailable");
        };
        if map.start > cursor || map.end <= cursor || map.end < map.start {
            return ScanOutcome::Invalid("invalid exec mapping range");
        }
        if map.prot & PROT_READ == 0 || map.prot & PROT_EXEC == 0 {
            return ScanOutcome::Invalid("exec mapping lacks read/execute");
        }
        let chunk_end = map.end.min(exec_end);
        while cursor <= limit {
            let Some(sig_end) = cursor.checked_add(n) else {
                return ScanOutcome::Invalid("candidate range overflow");
            };
            if sig_end > chunk_end {
                break;
            }
            let mut matched = true;
            for (j, &expected_byte) in sig.bytes.iter().enumerate() {
                // SAFETY: `cursor + n <= chunk_end`，且已确认该范围落在当前可读映射内。
                let cur = backend.read_byte(cursor + j);
                let mask = sig.mask[j];
                if (mask & cur) != (mask & expected_byte) {
                    matched = false;
                    break;
                }
            }
            if matched {
                if let Some(first) = first_hit {
                    return ScanOutcome::Multiple {
                        first,
                        second: cursor,
                    };
                }
                first_hit = Some(cursor);
            }
            cursor += 4;
        }
        if cursor <= limit {
            let Some(aligned) = chunk_end.checked_add(3).map(|v| v & !3usize) else {
                return ScanOutcome::Invalid("scan boundary overflow");
            };
            if aligned < cursor {
                return ScanOutcome::Invalid("scan made no progress");
            }
            cursor = aligned;
        }
    }
    match first_hit {
        Some(hit) => ScanOutcome::Found(hit),
        None => ScanOutcome::NotFound,
    }
}

#[cfg(test)]
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum SignatureChoice {
    None,
    One { idx: usize, hit: usize },
    Conflict,
    Invalid(&'static str),
}

/// 扫描一组签名并强制唯一性：同签名多命中或任意两条同时命中都视为冲突且拒绝写入。
#[cfg(test)]
fn select_unique_signature<B: PatchBackend>(
    indices: &[usize],
    signatures: &[AotSignature],
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> SignatureChoice {
    let mut found: Option<(usize, usize)> = None;
    for &idx in indices {
        let Some(sig) = signatures.get(idx) else {
            return SignatureChoice::Invalid("signature index out of range");
        };
        if let Err(reason) = validate_signature(sig) {
            backend.log(&format!("AOT: {} signature invalid: {reason}", sig.name));
            return SignatureChoice::Invalid(reason);
        }
        match scan_signature_with(sig, exec, exec_len, backend) {
            ScanOutcome::NotFound => {}
            ScanOutcome::Found(hit) => {
                if let Some((first_idx, first_hit)) = found {
                    backend.log(&format!(
                        "AOT conflict: {} at 0x{first_hit:x} and {} at 0x{hit:x} both matched; rejecting all writes",
                        signatures[first_idx].name, sig.name
                    ));
                    return SignatureChoice::Conflict;
                }
                found = Some((idx, hit));
            }
            ScanOutcome::Multiple { first, second } => {
                backend.log(&format!(
                    "AOT conflict: {} matched multiple locations 0x{first:x} and 0x{second:x}; rejecting all writes",
                    sig.name
                ));
                return SignatureChoice::Conflict;
            }
            ScanOutcome::Invalid(reason) => {
                backend.log(&format!("AOT: {} scan failed: {reason}", sig.name));
                return SignatureChoice::Invalid(reason);
            }
        }
    }
    match found {
        Some((idx, hit)) => SignatureChoice::One { idx, hit },
        None => SignatureChoice::None,
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
enum FeatureChoice {
    None,
    One { hits: Vec<usize> },
    Conflict,
    Invalid(&'static str),
}

/// 扫描一个功能的全部站点模板：仅当全部站点都唯一命中且互不重复时选中；
/// 任一站点多命中、站点地址重复或只有部分站点命中一律视为冲突并拒绝写入。
fn select_unique_feature_sites<B: PatchBackend>(
    spec: &HomeFeatureSpec,
    signatures: &[AotSignature],
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> FeatureChoice {
    if spec.sites.is_empty() {
        return FeatureChoice::Invalid("feature has no sites");
    }
    let mut hits = Vec::with_capacity(spec.sites.len());
    let mut any_found = false;
    let mut any_missing = false;
    for &site_idx in spec.sites {
        let Some(sig) = signatures.get(site_idx) else {
            return FeatureChoice::Invalid("signature index out of range");
        };
        if let Err(reason) = validate_signature(sig) {
            backend.log(&format!("AOT: {} signature invalid: {reason}", sig.name));
            return FeatureChoice::Invalid(reason);
        }
        match scan_signature_with(sig, exec, exec_len, backend) {
            ScanOutcome::Found(hit) => {
                if hits.contains(&hit) {
                    backend.log(&format!(
                        "AOT conflict: feature={} matched duplicate site address 0x{hit:x}; rejecting all writes",
                        spec.name
                    ));
                    return FeatureChoice::Conflict;
                }
                hits.push(hit);
                any_found = true;
            }
            ScanOutcome::NotFound => {
                hits.push(0);
                any_missing = true;
            }
            ScanOutcome::Multiple { first, second } => {
                backend.log(&format!(
                    "AOT conflict: {} (feature={}) matched multiple locations 0x{first:x} and 0x{second:x}; rejecting all writes",
                    sig.name, spec.name
                ));
                return FeatureChoice::Conflict;
            }
            ScanOutcome::Invalid(reason) => {
                backend.log(&format!("AOT: {} scan failed: {reason}", sig.name));
                return FeatureChoice::Invalid(reason);
            }
        }
    }
    if any_found && any_missing {
        backend.log(&format!(
            "AOT conflict: feature={} partially matched sites without all sites; rejecting all writes",
            spec.name
        ));
        return FeatureChoice::Conflict;
    }
    if any_missing {
        return FeatureChoice::None;
    }
    FeatureChoice::One { hits }
}

/// 一条签名全部目标指令字的运行期状态。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum PatchWordState {
    Applied,
    Reverted,
    Mixed,
    Unknown,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum ProbeOutcome {
    Applied,
    Reverted,
    Mixed {
        expected: usize,
        replaced: usize,
        total: usize,
    },
    Unknown {
        addr: usize,
        expected: u32,
        replacement: u32,
        actual: u32,
    },
}

impl ProbeOutcome {
    fn state(self) -> PatchWordState {
        match self {
            ProbeOutcome::Applied => PatchWordState::Applied,
            ProbeOutcome::Reverted => PatchWordState::Reverted,
            ProbeOutcome::Mixed { .. } => PatchWordState::Mixed,
            ProbeOutcome::Unknown { .. } => PatchWordState::Unknown,
        }
    }

    fn describe(self) -> String {
        match self {
            ProbeOutcome::Applied => "state=applied".to_string(),
            ProbeOutcome::Reverted => "state=reverted".to_string(),
            ProbeOutcome::Mixed {
                expected,
                replaced,
                total,
            } => format!(
                "state=mixed words_expected={expected} words_replaced={replaced} total={total}"
            ),
            ProbeOutcome::Unknown {
                addr,
                expected,
                replacement,
                actual,
            } => format!(
                "state=unknown addr=0x{addr:x} expected=0x{expected:08x} replacement=0x{replacement:08x} actual=0x{actual:08x}"
            ),
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct ConcretePatch {
    addr: usize,
    original: u32,
    replacement: u32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum ProbeFailure {
    InvalidSignature(&'static str),
    MissingTargetOrExec,
    RangeOverflow,
    OutsideExec {
        addr: usize,
        exec: usize,
        exec_end: usize,
    },
    Unaligned {
        addr: usize,
    },
    MappingUnavailable {
        addr: usize,
    },
    MappingNotReadable {
        addr: usize,
        prot: c_int,
    },
    MappingNotCovering {
        addr: usize,
        start: usize,
        end: usize,
    },
    ReadFailed {
        addr: usize,
    },
}

impl ProbeFailure {
    fn describe(self) -> String {
        match self {
            ProbeFailure::InvalidSignature(reason) => format!("signature invalid: {reason}"),
            ProbeFailure::MissingTargetOrExec => "missing target or exec segment".to_string(),
            ProbeFailure::RangeOverflow => "target range overflow".to_string(),
            ProbeFailure::OutsideExec {
                addr,
                exec,
                exec_end,
            } => format!("target 0x{addr:x} outside exec 0x{exec:x}..0x{exec_end:x}"),
            ProbeFailure::Unaligned { addr } => format!("unaligned target 0x{addr:x}"),
            ProbeFailure::MappingUnavailable { addr } => format!("no mapping for 0x{addr:x}"),
            ProbeFailure::MappingNotReadable { addr, prot } => {
                format!("mapping 0x{addr:x} not readable (prot={prot})")
            }
            ProbeFailure::MappingNotCovering { addr, start, end } => {
                format!("mapping 0x{start:x}..0x{end:x} does not cover 0x{addr:x}")
            }
            ProbeFailure::ReadFailed { addr } => format!("read failed at 0x{addr:x}"),
        }
    }
}

/// 详细版只读探测：按具体补丁对返回失败原因或混合/未知指令细节，供终态日志记录一次。
fn probe_concrete_outcome<B: PatchBackend>(
    patches: &[ConcretePatch],
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> Result<ProbeOutcome, ProbeFailure> {
    if patches.is_empty() {
        return Err(ProbeFailure::InvalidSignature("empty concrete patches"));
    }
    if exec == 0 || exec_len == 0 {
        return Err(ProbeFailure::MissingTargetOrExec);
    }
    let exec_end = exec.checked_add(exec_len).ok_or(ProbeFailure::RangeOverflow)?;
    let count = patches.len();
    let mut words = Vec::with_capacity(count);
    for patch in patches {
        let addr = patch.addr;
        if addr == 0 {
            return Err(ProbeFailure::MissingTargetOrExec);
        }
        if patch.original == patch.replacement {
            return Err(ProbeFailure::InvalidSignature(
                "patch replacement equals expected",
            ));
        }
        let target_end = addr.checked_add(4).ok_or(ProbeFailure::RangeOverflow)?;
        if addr < exec || target_end > exec_end {
            return Err(ProbeFailure::OutsideExec {
                addr,
                exec,
                exec_end,
            });
        }
        if addr & 3 != 0 {
            return Err(ProbeFailure::Unaligned { addr });
        }
        let map = backend
            .mapping(addr)
            .ok_or(ProbeFailure::MappingUnavailable { addr })?;
        if map.prot & PROT_READ == 0 {
            return Err(ProbeFailure::MappingNotReadable {
                addr,
                prot: map.prot,
            });
        }
        if map.start > addr || map.end < target_end {
            return Err(ProbeFailure::MappingNotCovering {
                addr,
                start: map.start,
                end: map.end,
            });
        }
        let word = backend
            .read_u32(addr)
            .ok_or(ProbeFailure::ReadFailed { addr })?;
        words.push(word);
    }
    let mut expected_count = 0usize;
    let mut replaced_count = 0usize;
    for (patch, &word) in patches.iter().zip(words.iter()) {
        if word == patch.original {
            expected_count += 1;
        } else if word == patch.replacement {
            replaced_count += 1;
        } else {
            return Ok(ProbeOutcome::Unknown {
                addr: patch.addr,
                expected: patch.original,
                replacement: patch.replacement,
                actual: word,
            });
        }
    }
    if expected_count == count {
        Ok(ProbeOutcome::Reverted)
    } else if replaced_count == count {
        Ok(ProbeOutcome::Applied)
    } else {
        Ok(ProbeOutcome::Mixed {
            expected: expected_count,
            replaced: replaced_count,
            total: count,
        })
    }
}

#[cfg(test)]
fn classify_concrete_words(patches: &[ConcretePatch], words: &[u32]) -> PatchWordState {
    if patches.is_empty() || patches.len() != words.len() {
        return PatchWordState::Unknown;
    }
    let mut expected = 0usize;
    let mut replaced = 0usize;
    for (patch, &word) in patches.iter().zip(words.iter()) {
        if word == patch.original {
            expected += 1;
        } else if word == patch.replacement {
            replaced += 1;
        } else {
            return PatchWordState::Unknown;
        }
    }
    if expected == words.len() {
        PatchWordState::Reverted
    } else if replaced == words.len() {
        PatchWordState::Applied
    } else {
        PatchWordState::Mixed
    }
}

/// 只读检查具体补丁对当前的目标指令字，读取前先验证范围与 `/proc/self/maps` 可读覆盖。
#[cfg(test)]
fn probe_concrete_state<B: PatchBackend>(
    patches: &[ConcretePatch],
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> Option<PatchWordState> {
    probe_concrete_outcome(patches, exec, exec_len, backend)
        .ok()
        .map(ProbeOutcome::state)
}

/// 刷新指令缓存（AArch64）。
#[cfg(target_arch = "aarch64")]
unsafe fn flush_icache(begin: usize, end: usize) {
    let mut addr = begin & !63usize;
    while addr < end {
        // SAFETY: `dc cvau` 清理指定缓存行到 PoU，参数为 64 字节对齐地址。
        unsafe { core::arch::asm!("dc cvau, {a}", a = in(reg) addr, options(nostack, preserves_flags)) };
        addr += 64;
    }
    // SAFETY: `dsb ish` 为无操作数的内存屏障。
    unsafe { core::arch::asm!("dsb ish", options(nostack, preserves_flags)) };
    let mut addr = begin & !63usize;
    while addr < end {
        // SAFETY: `ic ivau` 使指定缓存行的指令失效，参数为 64 字节对齐地址。
        unsafe { core::arch::asm!("ic ivau, {a}", a = in(reg) addr, options(nostack, preserves_flags)) };
        addr += 64;
    }
    // SAFETY: `dsb ish` 为无操作数的内存屏障。
    unsafe { core::arch::asm!("dsb ish", options(nostack, preserves_flags)) };
    // SAFETY: `isb` 为无操作数的指令同步屏障。
    unsafe { core::arch::asm!("isb", options(nostack, preserves_flags)) };
}

#[cfg(not(target_arch = "aarch64"))]
unsafe fn flush_icache(_begin: usize, _end: usize) {
    core::sync::atomic::compiler_fence(Ordering::SeqCst);
}

fn page_size() -> usize {
    // SAFETY: `getauxval` 为只读查询，`AT_PAGESZ` 返回系统页大小。
    let size = unsafe { getauxval(AT_PAGESZ) };
    if size.is_power_of_two() && size >= 4096 {
        size
    } else {
        4096
    }
}

// ---- madvise(MADV_DONTNEED) 回收拦截层（独立于看护线程的补充防线） ----
const MADV_DONTNEED: c_int = 4;

type MadviseFn = unsafe extern "C" fn(addr: *mut c_void, len: usize, advice: c_int) -> c_int;

static MADVISE_ORIGINAL: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
static MADVISE_HOOK_ATTEMPTED: AtomicBool = AtomicBool::new(false);
static HOME_PROTECTED_RANGES: Mutex<Vec<ProtectedRange>> = Mutex::new(Vec::new());

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct ProtectedRange {
    start: usize,
    end: usize,
}

fn build_concrete_protected_ranges(patches: &[ConcretePatch], page: usize) -> Vec<ProtectedRange> {
    let mut ranges = Vec::new();
    if !page.is_power_of_two() || page < 4 {
        return ranges;
    }
    for patch in patches {
        let addr = patch.addr;
        if addr == 0 {
            continue;
        }
        let Some(target_end) = addr.checked_add(4) else {
            continue;
        };
        let start = addr & !(page - 1);
        let Some(range_end) = start.checked_add(page) else {
            continue;
        };
        if target_end > range_end {
            continue;
        }
        if !ranges
            .iter()
            .any(|r: &ProtectedRange| r.start == start && r.end == range_end)
        {
            ranges.push(ProtectedRange {
                start,
                end: range_end,
            });
        }
    }
    ranges.sort_unstable_by_key(|r| r.start);
    ranges
}

fn replace_protected_ranges(ranges: Vec<ProtectedRange>) {
    let mut guard = match HOME_PROTECTED_RANGES.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    *guard = ranges;
}

fn clear_protected_ranges() {
    let mut guard = match HOME_PROTECTED_RANGES.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    guard.clear();
}

fn ranges_overlap_any(ranges: &[ProtectedRange], start: usize, end: usize) -> bool {
    ranges.iter().any(|r| start < r.end && r.start < end)
}

/// madvise 热路径：不分配、不记录日志、不阻塞；仅在原语不可用时退回看护线程。
unsafe extern "C" fn hook_madvise(addr: *mut c_void, len: usize, advice: c_int) -> c_int {
    let original = MADVISE_ORIGINAL.load(Ordering::Acquire);
    if original.is_null() {
        return -1;
    }
    // SAFETY: `original` 仅在安装 hook 成功且 backup 非空后写入，ABI 与 madvise 一致。
    let original: MadviseFn = unsafe { core::mem::transmute(original) };
    if addr.is_null() || len == 0 || advice != MADV_DONTNEED {
        // SAFETY: 参数原样转发给原 madvise 实现。
        return unsafe { original(addr, len, advice) };
    }
    let start = addr as usize;
    let Some(end) = start.checked_add(len) else {
        // SAFETY: 参数原样转发给原 madvise 实现。
        return unsafe { original(addr, len, advice) };
    };
    let suppress = {
        let ranges = match HOME_PROTECTED_RANGES.lock() {
            Ok(guard) => guard,
            Err(poisoned) => poisoned.into_inner(),
        };
        ranges_overlap_any(&ranges, start, end)
    };
    if suppress {
        return 0;
    }
    // SAFETY: 参数原样转发给原 madvise 实现。
    unsafe { original(addr, len, advice) }
}

/// 入口阶段安装一次 MADV_DONTNEED 拦截；失败只记录一次并降级为看护线程 + mlock 保护。
fn install_madvise_hook() {
    if MADVISE_HOOK_ATTEMPTED.swap(true, Ordering::AcqRel) {
        return;
    }
    let target = lookup(core::ptr::null_mut(), "madvise");
    if target.is_null() {
        log("madvise: hook skipped (symbol unavailable); watchdog + mlock protection only");
        return;
    }
    match install_hook(target, hook_madvise as *mut c_void) {
        Ok(backup) if !backup.is_null() => {
            MADVISE_ORIGINAL.store(backup, Ordering::Release);
            log("madvise: MADV_DONTNEED interception installed");
        }
        Ok(_) => {
            log("madvise: hook install returned null backup; watchdog + mlock protection only");
        }
        Err(code) => {
            log(&format!(
                "madvise: hook install failed ({code}); watchdog + mlock protection only"
            ));
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct MappingInfo {
    start: usize,
    end: usize,
    prot: c_int,
}

/// 从 `/proc/self/maps` 逐行读取包含 `addr` 的映射范围与权限（不整块信任）。
fn mapping_info(addr: usize) -> Option<MappingInfo> {
    let file = std::fs::File::open("/proc/self/maps").ok()?;
    let reader = BufReader::new(file);
    for line in reader.lines() {
        let Ok(line) = line else {
            break;
        };
        let mut fields = line.split_whitespace();
        let Some(range) = fields.next() else {
            continue;
        };
        let Some(perms) = fields.next() else {
            continue;
        };
        let Some((start_s, end_s)) = range.split_once('-') else {
            continue;
        };
        let Ok(start) = usize::from_str_radix(start_s, 16) else {
            continue;
        };
        let Ok(end) = usize::from_str_radix(end_s, 16) else {
            continue;
        };
        if start >= end || addr < start || addr >= end {
            continue;
        }
        let bytes = perms.as_bytes();
        let mut prot = 0;
        if bytes.first() == Some(&b'r') {
            prot |= PROT_READ;
        }
        if bytes.get(1) == Some(&b'w') {
            prot |= PROT_WRITE;
        }
        if bytes.get(2) == Some(&b'x') {
            prot |= PROT_EXEC;
        }
        return Some(MappingInfo { start, end, prot });
    }
    None
}

/// 内存读取、权限修改、缓存刷新与日志后端；测试中可注入失败并观察调用。
trait PatchBackend {
    fn page_size(&self) -> usize;
    fn mapping(&self, addr: usize) -> Option<MappingInfo>;
    fn mprotect(&self, addr: usize, len: usize, prot: c_int) -> c_int;
    fn read_u32(&self, addr: usize) -> Option<u32>;
    /// 调用方必须先用 `mapping()` 校验该地址所在范围可读。
    fn read_byte(&self, addr: usize) -> u8;
    fn write_u32(&self, addr: usize, value: u32);
    fn flush_icache(&self, begin: usize, end: usize);
    fn log(&self, msg: &str);
}

struct RealBackend;

impl PatchBackend for RealBackend {
    fn page_size(&self) -> usize {
        page_size()
    }

    fn mapping(&self, addr: usize) -> Option<MappingInfo> {
        mapping_info(addr)
    }

    fn mprotect(&self, addr: usize, len: usize, prot: c_int) -> c_int {
        // SAFETY: 调用方已完成页对齐、范围与映射权限前置校验。
        unsafe { mprotect(addr as *mut c_void, len, prot) }
    }

    fn read_u32(&self, addr: usize) -> Option<u32> {
        let end = addr.checked_add(4)?;
        let map = mapping_info(addr)?;
        if map.prot & PROT_READ == 0 || map.start > addr || map.end < end {
            return None;
        }
        // SAFETY: 已确认 `addr..addr+4` 完整落在可读映射内且按 4 字节对齐。
        Some(unsafe { core::ptr::read_volatile(addr as *const u32) })
    }

    fn read_byte(&self, addr: usize) -> u8 {
        // SAFETY: 调用方用 `mapping()` 确认该地址落在已校验可读映射范围内。
        unsafe { core::ptr::read_volatile(addr as *const u8) }
    }

    fn write_u32(&self, addr: usize, value: u32) {
        // SAFETY: 调用方已确认目标页临时具备 PROT_WRITE 且地址 4 字节对齐。
        unsafe { core::ptr::write_volatile(addr as *mut u32, value) };
    }

    fn flush_icache(&self, begin: usize, end: usize) {
        // SAFETY: 调用参数来自已验证的目标指令范围，刷新函数仅执行 AArch64 缓存维护序列。
        unsafe { flush_icache(begin, end) };
    }

    fn log(&self, msg: &str) {
        crate::log(msg);
    }
}

struct PlannedPatch {
    addr: usize,
    expected: u32,
    replacement: u32,
}

struct PlannedPage {
    start: usize,
    len: usize,
    original: c_int,
}

/// 恢复单页原权限；失败重试一次并记录日志。
fn restore_page<B: PatchBackend>(
    backend: &B,
    page: &PlannedPage,
    sig_name: &str,
    op: &str,
) -> bool {
    let mut restore = backend.mprotect(page.start, page.len, page.original);
    if restore != 0 {
        backend.log(&format!(
            "AOT: {} [{op}] mprotect restore 0x{:x} prot={} failed: {restore}, retrying",
            sig_name, page.start, page.original
        ));
        restore = backend.mprotect(page.start, page.len, page.original);
        if restore == 0 {
            backend.log(&format!(
                "AOT: {} [{op}] mprotect restore 0x{:x} prot={} retry succeeded (rc=0)",
                sig_name, page.start, page.original
            ));
        }
    }
    if restore != 0 {
        backend.log(&format!(
            "AOT: {} [{op}] mprotect restore 0x{:x} prot={} failed: {restore}",
            sig_name, page.start, page.original
        ));
        return false;
    }
    true
}

#[derive(Clone, Copy)]
struct SelectedPlan {
    patches: &'static [AotPatch],
    fallback: bool,
}

fn patches_fit_single_page(hit: usize, page: usize, patches: &[AotPatch]) -> bool {
    if patches.is_empty() || !page.is_power_of_two() || page < 4 {
        return false;
    }
    let mut shared_page: Option<usize> = None;
    for patch in patches {
        let Some(addr) = hit.checked_add(patch.offset) else {
            return false;
        };
        let Some(target_end) = addr.checked_add(4) else {
            return false;
        };
        let page_start = addr & !(page - 1);
        let Some(page_end) = page_start.checked_add(page) else {
            return false;
        };
        if target_end > page_end {
            return false;
        }
        match shared_page {
            None => shared_page = Some(page_start),
            Some(first) if first != page_start => return false,
            Some(_) => {}
        }
    }
    shared_page.is_some()
}

fn select_signature_plan(sig: &AotSignature, hit: usize, page: usize) -> Option<SelectedPlan> {
    if sig.validation_only {
        if sig.patches.is_empty() && sig.fallback_patches.is_empty() {
            return Some(SelectedPlan {
                patches: &[],
                fallback: false,
            });
        }
        return None;
    }
    if patches_fit_single_page(hit, page, sig.patches) {
        return Some(SelectedPlan {
            patches: sig.patches,
            fallback: false,
        });
    }
    if patches_fit_single_page(hit, page, sig.fallback_patches) {
        return Some(SelectedPlan {
            patches: sig.fallback_patches,
            fallback: true,
        });
    }
    None
}

/// 将模板计划解析为具体补丁对：校验范围、映射可读、掩码期望值与派生替换，并捕获真实原值。
fn resolve_template_site<B: PatchBackend>(
    feature_label: &str,
    sig: &AotSignature,
    hit: usize,
    plan: SelectedPlan,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> Option<Vec<ConcretePatch>> {
    if let Err(reason) = validate_signature(sig) {
        backend.log(&format!("AOT: {} signature invalid: {reason}", sig.name));
        return None;
    }
    if hit == 0 {
        backend.log(&format!(
            "AOT: {feature_label} [apply] validation failed: null target"
        ));
        return None;
    }
    if exec == 0 || exec_len == 0 {
        backend.log(&format!(
            "AOT: {feature_label} [apply] validation failed: empty exec segment"
        ));
        return None;
    }
    let Some(exec_end) = exec.checked_add(exec_len) else {
        backend.log(&format!(
            "AOT: {feature_label} [apply] validation failed: exec segment overflow"
        ));
        return None;
    };
    let page = backend.page_size();
    if !page.is_power_of_two() || page < 4 {
        backend.log(&format!(
            "AOT: {feature_label} [apply] validation failed: invalid page size 0x{page:x}"
        ));
        return None;
    }
    if sig.validation_only {
        if !plan.patches.is_empty() || plan.fallback {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: validation-only signature with patch plan"
            ));
            return None;
        }
        if hit & 3 != 0 {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: unaligned template address 0x{hit:x}"
            ));
            return None;
        }
        let Some(sig_end) = hit.checked_add(sig.bytes.len()) else {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: template range overflow"
            ));
            return None;
        };
        if hit < exec || sig_end > exec_end {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: template 0x{hit:x}..0x{sig_end:x} outside exec 0x{exec:x}..0x{exec_end:x}"
            ));
            return None;
        }
        for word_idx in 0..sig.bytes.len() / 4 {
            let addr = hit + word_idx * 4;
            let Some(map) = backend.mapping(addr) else {
                backend.log(&format!(
                    "AOT: {feature_label} [apply] validation failed: no mapping for 0x{addr:x}, skip patch"
                ));
                return None;
            };
            if map.prot & PROT_READ == 0 || map.start > addr || map.end < addr + 4 {
                backend.log(&format!(
                    "AOT: {feature_label} [apply] validation failed: mapping 0x{:x}..0x{:x} cannot read template 0x{addr:x}, skip patch",
                    map.start, map.end
                ));
                return None;
            }
            let Some(word) = backend.read_u32(addr) else {
                backend.log(&format!(
                    "AOT: {feature_label} [apply] validation failed at 0x{addr:x}: template unreadable"
                ));
                return None;
            };
            let offset = word_idx * 4;
            let expected = u32::from_le_bytes([
                sig.bytes[offset],
                sig.bytes[offset + 1],
                sig.bytes[offset + 2],
                sig.bytes[offset + 3],
            ]);
            let mask = u32::from_le_bytes([
                sig.mask[offset],
                sig.mask[offset + 1],
                sig.mask[offset + 2],
                sig.mask[offset + 3],
            ]);
            if (word & mask) != (expected & mask) {
                backend.log(&format!(
                    "AOT: {feature_label} [apply] validation failed at 0x{addr:x}: expected 0x{expected:08x} mask 0x{mask:08x}, got 0x{word:08x}"
                ));
                return None;
            }
        }
        return Some(Vec::new());
    }
    if plan.patches.is_empty() {
        backend.log(&format!(
            "AOT: {feature_label} [apply] validation failed: empty patch plan"
        ));
        return None;
    }
    let mut concrete = Vec::with_capacity(plan.patches.len());
    let mut site_page: Option<usize> = None;
    for patch in plan.patches {
        let Some(addr) = hit.checked_add(patch.offset) else {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: patch address overflow"
            ));
            return None;
        };
        let Some(target_end) = addr.checked_add(4) else {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: patch range overflow"
            ));
            return None;
        };
        if addr < exec || target_end > exec_end {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: target 0x{addr:x}..0x{target_end:x} outside exec 0x{exec:x}..0x{exec_end:x}"
            ));
            return None;
        }
        if addr & 3 != 0 {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: unaligned patch address 0x{addr:x}"
            ));
            return None;
        }
        let page_start = addr & !(page - 1);
        let Some(page_end) = page_start.checked_add(page) else {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: page range overflow"
            ));
            return None;
        };
        if target_end > page_end {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: cross-page patch at 0x{addr:x} spanning 0x{page_start:x}..0x{page_end:x}, skip patch"
            ));
            return None;
        }
        let expected_page = *site_page.get_or_insert(page_start);
        if expected_page != page_start {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: cross-page patch at 0x{addr:x} spanning 0x{expected_page:x}..0x{:x}, skip patch",
                expected_page + page
            ));
            return None;
        }
        let Some(map) = backend.mapping(addr) else {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: no mapping for 0x{addr:x}, skip patch"
            ));
            return None;
        };
        if map.prot & PROT_READ == 0 {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: mapping 0x{addr:x} not readable (prot={}), skip patch",
                map.prot
            ));
            return None;
        }
        if map.start > addr || map.end < target_end {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: mapping 0x{:x}..0x{:x} does not cover 0x{addr:x}, skip patch",
                map.start, map.end
            ));
            return None;
        }
        let Some(word) = backend.read_u32(addr) else {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed at 0x{addr:x}: target unreadable"
            ));
            return None;
        };
        if !patch_word_matches(patch, word) {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed at 0x{addr:x}: expected 0x{:08x} mask 0x{:08x}, got 0x{word:08x}",
                patch.expected, patch.expected_mask
            ));
            return None;
        }
        let source_word = match patch.derive {
            PatchDerive::RetargetBranch { source_offset }
            | PatchDerive::CopyBitsFrom { source_offset, .. } => {
                let Some(src_addr) = hit.checked_add(source_offset) else {
                    backend.log(&format!(
                        "AOT: {feature_label} [apply] validation failed: derive source address overflow"
                    ));
                    return None;
                };
                let Some(src_end) = src_addr.checked_add(4) else {
                    backend.log(&format!(
                        "AOT: {feature_label} [apply] validation failed: derive source range overflow"
                    ));
                    return None;
                };
                if src_addr < exec || src_end > exec_end {
                    backend.log(&format!(
                        "AOT: {feature_label} [apply] validation failed: derive source 0x{src_addr:x}..0x{src_end:x} outside exec 0x{exec:x}..0x{exec_end:x}"
                    ));
                    return None;
                }
                let Some(map) = backend.mapping(src_addr) else {
                    backend.log(&format!(
                        "AOT: {feature_label} [apply] validation failed: no mapping for 0x{src_addr:x}, skip patch"
                    ));
                    return None;
                };
                if map.prot & PROT_READ == 0 || map.start > src_addr || map.end < src_end {
                    backend.log(&format!(
                        "AOT: {feature_label} [apply] validation failed: mapping 0x{:x}..0x{:x} cannot read derive source 0x{src_addr:x}, skip patch",
                        map.start, map.end
                    ));
                    return None;
                }
                let Some(source) = backend.read_u32(src_addr) else {
                    backend.log(&format!(
                        "AOT: {feature_label} [apply] validation failed at 0x{src_addr:x}: derive source unreadable"
                    ));
                    return None;
                };
                Some(source)
            }
            _ => None,
        };
        let Some(replacement) = patch_replacement_with_source(patch, word, source_word) else {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed at 0x{addr:x}: replacement derivation failed for word 0x{word:08x}"
            ));
            return None;
        };
        let overlaps = concrete.iter().any(|prev: &ConcretePatch| {
            prev.addr
                .checked_add(4)
                .map_or(true, |prev_end| addr < prev_end && prev.addr < target_end)
        });
        if overlaps {
            backend.log(&format!(
                "AOT: {feature_label} [apply] validation failed: overlapping patches at 0x{addr:x}"
            ));
            return None;
        }
        concrete.push(ConcretePatch {
            addr,
            original: word,
            replacement,
        });
    }
    Some(concrete)
}

struct TemplateSite<'a> {
    sig: &'a AotSignature,
    hit: usize,
    plan: SelectedPlan,
}

/// 解析全部站点模板并执行具体补丁事务；任一站点校验或写入失败都不写入任何字节。
fn apply_template_sites<B: PatchBackend>(
    feature_label: &str,
    sites: &[TemplateSite<'_>],
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> Option<Vec<ConcretePatch>> {
    if sites.is_empty() || sites.len() > HOME_FEATURE_MAX_SITES {
        backend.log(&format!(
            "AOT: {feature_label} [apply] validation failed: invalid feature sites count {}",
            sites.len()
        ));
        return None;
    }
    let mut concrete = Vec::new();
    for site in sites {
        let site_patches = resolve_template_site(
            feature_label,
            site.sig,
            site.hit,
            site.plan,
            exec,
            exec_len,
            backend,
        )?;
        for patch in site_patches {
            let Some(patch_end) = patch.addr.checked_add(4) else {
                backend.log(&format!(
                    "AOT: {feature_label} [apply] validation failed: patch range overflow"
                ));
                return None;
            };
            let overlaps = concrete.iter().any(|prev: &ConcretePatch| {
                prev.addr
                    .checked_add(4)
                    .map_or(true, |prev_end| patch.addr < prev_end && prev.addr < patch_end)
            });
            if overlaps {
                backend.log(&format!(
                    "AOT: {feature_label} [apply] validation failed: overlapping feature sites at 0x{:x}",
                    patch.addr
                ));
                return None;
            }
            concrete.push(patch);
        }
    }
    if concrete.is_empty() || concrete.len() > HOME_FEATURE_MAX_PATCHES {
        backend.log(&format!(
            "AOT: {feature_label} [apply] validation failed: invalid feature patch count {}",
            concrete.len()
        ));
        return None;
    }
    if !rewrite_concrete_patches(
        feature_label,
        &concrete,
        sites.len(),
        exec,
        exec_len,
        backend,
        true,
    ) {
        return None;
    }
    Some(concrete)
}

/// 事务化改写具体补丁对（应用=original→replacement，恢复=replacement→original）。
/// 先完成范围、对齐、重叠、映射、权限与当前指令字全部只读校验，再临时加写；写入后回读，
/// 失败回滚，原权限恢复成功才算成功。
fn rewrite_concrete_patches<B: PatchBackend>(
    feature_label: &str,
    patches: &[ConcretePatch],
    site_count: usize,
    exec: usize,
    exec_len: usize,
    backend: &B,
    forward: bool,
) -> bool {
    let op = if forward { "apply" } else { "restore" };
    if patches.is_empty() {
        backend.log(&format!(
            "AOT: {feature_label} [{op}] validation failed: empty feature patches"
        ));
        return false;
    }
    if site_count == 0 || site_count > HOME_FEATURE_MAX_SITES {
        backend.log(&format!(
            "AOT: {feature_label} [{op}] validation failed: invalid site count {site_count}"
        ));
        return false;
    }
    if exec == 0 || exec_len == 0 {
        backend.log(&format!(
            "AOT: {feature_label} [{op}] validation failed: empty exec segment"
        ));
        return false;
    }
    let Some(exec_end) = exec.checked_add(exec_len) else {
        backend.log(&format!(
            "AOT: {feature_label} [{op}] validation failed: exec segment overflow"
        ));
        return false;
    };
    let page = backend.page_size();
    if !page.is_power_of_two() || page < 4 {
        backend.log(&format!(
            "AOT: {feature_label} [{op}] validation failed: invalid page size 0x{page:x}"
        ));
        return false;
    }
    let mut planned: Vec<PlannedPatch> = Vec::with_capacity(patches.len());
    for patch in patches {
        let addr = patch.addr;
        if addr == 0 {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: null target"
            ));
            return false;
        }
        let Some(target_end) = addr.checked_add(4) else {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: patch range overflow"
            ));
            return false;
        };
        if addr < exec || target_end > exec_end {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: target 0x{addr:x}..0x{target_end:x} outside exec 0x{exec:x}..0x{exec_end:x}"
            ));
            return false;
        }
        if addr & 3 != 0 {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: unaligned patch address 0x{addr:x}"
            ));
            return false;
        }
        if patch.original == patch.replacement {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: patch replacement equals expected"
            ));
            return false;
        }
        let overlaps = planned.iter().any(|prev| {
            prev.addr
                .checked_add(4)
                .map_or(true, |prev_end| addr < prev_end && prev.addr < target_end)
        });
        if overlaps {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: overlapping patches at 0x{addr:x}"
            ));
            return false;
        }
        planned.push(PlannedPatch {
            addr,
            expected: if forward { patch.original } else { patch.replacement },
            replacement: if forward { patch.replacement } else { patch.original },
        });
    }

    let mut page_starts: Vec<usize> = planned
        .iter()
        .map(|pp| pp.addr & !(page - 1))
        .collect();
    page_starts.sort_unstable();
    page_starts.dedup();
    let mut pages: Vec<PlannedPage> = Vec::with_capacity(page_starts.len());
    for page_start in page_starts {
        let Some(page_end) = page_start.checked_add(page) else {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: page range overflow"
            ));
            return false;
        };
        let Some(first_map) = backend.mapping(page_start) else {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: no mapping for 0x{page_start:x}, skip patch"
            ));
            return false;
        };
        let Some(last_map) = backend.mapping(page_end - 1) else {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: no mapping for 0x{:x}, skip patch",
                page_end - 1
            ));
            return false;
        };
        if first_map.prot != last_map.prot {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: mapping protection changes within 0x{page_start:x}..0x{page_end:x}, skip patch"
            ));
            return false;
        }
        if first_map.start > page_start
            || first_map.end < page_end
            || last_map.start > page_start
            || last_map.end < page_end
        {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: mapping does not cover page 0x{page_start:x}..0x{page_end:x}, skip patch"
            ));
            return false;
        }
        if first_map.prot & PROT_READ == 0 {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed: mapping 0x{page_start:x} not readable, skip patch"
            ));
            return false;
        }
        pages.push(PlannedPage {
            start: page_start,
            len: page,
            original: first_map.prot,
        });
    }

    // 只读阶段：全部补丁的当前指令必须与期望值一致；失败不写任何字节。
    for pp in &planned {
        let Some(cur) = backend.read_u32(pp.addr) else {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed at 0x{:x}: target unreadable",
                pp.addr
            ));
            return false;
        };
        if cur != pp.expected {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed at 0x{:x}: expected 0x{:08x}, got 0x{cur:08x}",
                pp.addr, pp.expected
            ));
            return false;
        }
    }

    // 权限阶段 1：逐页临时加 W；任一页失败则恢复已加写页，不写入任何指令。
    for (page_idx, page_info) in pages.iter().enumerate() {
        let writable_prot = page_info.original | PROT_WRITE;
        let rc = backend.mprotect(page_info.start, page_info.len, writable_prot);
        if rc != 0 {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] mprotect add-write 0x{:x} len=0x{:x} prot=0x{:x}->0x{:x} failed: {rc}",
                page_info.start, page_info.len, page_info.original, writable_prot
            ));
            for prev in pages[..page_idx].iter().rev() {
                restore_page(backend, prev, feature_label, op);
            }
            return false;
        }
        backend.log(&format!(
            "AOT: {feature_label} [{op}] mprotect add-write 0x{:x} len=0x{:x} prot=0x{:x}->0x{:x} ok (rc=0)",
            page_info.start, page_info.len, page_info.original, writable_prot
        ));
    }

    // 权限阶段 2：写入全部补丁并刷新指令缓存，再逐条回读校验。
    for pp in &planned {
        backend.write_u32(pp.addr, pp.replacement);
        backend.flush_icache(pp.addr, pp.addr + 4);
    }
    for pp in &planned {
        let after = backend.read_u32(pp.addr);
        if after != Some(pp.replacement) {
            let got = match after {
                Some(v) => format!("0x{v:08x}"),
                None => "unreadable".to_string(),
            };
            backend.log(&format!(
                "AOT: {feature_label} [{op}] verification failed at 0x{:x}: expected 0x{:08x}, got {got}",
                pp.addr, pp.replacement
            ));
            for rp in planned.iter().rev() {
                backend.write_u32(rp.addr, rp.expected);
                backend.flush_icache(rp.addr, rp.addr + 4);
            }
            backend.log(&format!(
                "AOT: {feature_label} [{op}] rollback wrote original value to {}/{} feature patch(es)",
                planned.len(),
                planned.len()
            ));
            for page_info in pages.iter().rev() {
                if !restore_page(backend, page_info, feature_label, op) {
                    backend.log(&format!(
                        "AOT: {feature_label} rollback restored instructions but page 0x{:x} permissions remain writable",
                        page_info.start
                    ));
                }
            }
            return false;
        }
    }

    // 权限阶段 3：恢复全部页原权限；任一页失败则重新确保所有页可写并回滚全部补丁。
    let mut all_restored = true;
    for page_info in pages.iter().rev() {
        if !restore_page(backend, page_info, feature_label, op) {
            all_restored = false;
        }
    }
    if all_restored {
        let verb = if forward { "patched" } else { "restored" };
        backend.log(&format!(
            "AOT: {feature_label} [{op}] {verb} & verified {}/{} feature patch(es) across {site_count} site(s) on {} page(s)",
            planned.len(),
            planned.len(),
            pages.len()
        ));
        if forward {
            for (index, pp) in planned.iter().enumerate() {
                backend.log(&format!(
                    "AOT: {feature_label} [apply] verified patch {}/{} addr=0x{:x} original=0x{:08x} replacement=0x{:08x}",
                    index + 1,
                    planned.len(),
                    pp.addr,
                    pp.expected,
                    pp.replacement
                ));
            }
        }
        return true;
    }

    backend.log(&format!(
        "AOT: {feature_label} [{op}] page permission restore failed; rolling back {site_count} site(s)"
    ));
    let mut all_writable = true;
    for page_info in &pages {
        let writable_prot = page_info.original | PROT_WRITE;
        let rc = backend.mprotect(page_info.start, page_info.len, writable_prot);
        if rc != 0 {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] rollback mprotect add-write 0x{:x} failed: {rc}, retrying",
                page_info.start
            ));
            if backend.mprotect(page_info.start, page_info.len, writable_prot) != 0 {
                let still_writable = backend
                    .mapping(page_info.start)
                    .map(|map| map.prot & PROT_WRITE != 0)
                    .unwrap_or(false);
                if still_writable {
                    backend.log(&format!(
                        "AOT: {feature_label} [{op}] rollback mprotect add-write 0x{:x} failed; page remains writable, continuing",
                        page_info.start
                    ));
                } else {
                    all_writable = false;
                    backend.log(&format!(
                        "AOT: {feature_label} [{op}] rollback cannot make page 0x{:x} writable",
                        page_info.start
                    ));
                }
            }
        }
    }
    if !all_writable {
        backend.log(&format!(
            "AOT: {feature_label} [{op}] rollback aborted: not all pages writable; target instructions may remain modified"
        ));
        return false;
    }
    for rp in planned.iter().rev() {
        backend.write_u32(rp.addr, rp.expected);
        backend.flush_icache(rp.addr, rp.addr + 4);
    }
    backend.log(&format!(
        "AOT: {feature_label} [{op}] rollback wrote original value to {}/{} feature patch(es)",
        planned.len(),
        planned.len()
    ));
    let mut rollback_restored = true;
    for page_info in pages.iter().rev() {
        if !restore_page(backend, page_info, feature_label, op) {
            rollback_restored = false;
            backend.log(&format!(
                "AOT: {feature_label} rollback restored instructions but page 0x{:x} permissions remain writable",
                page_info.start
            ));
        }
    }
    if rollback_restored {
        backend.log(&format!(
            "AOT: {feature_label} [{op}] rollback restored original instructions and page permissions"
        ));
    }
    false
}

/// 串行化执行一条模板签名的定位与具体补丁事务；只有完整成功才标记已应用。
#[cfg(test)]
fn execute_aot_signature_with<B: PatchBackend>(
    lock: &Mutex<()>,
    applied_flags: &[AtomicBool],
    idx: usize,
    sig: &AotSignature,
    resolve: impl FnOnce() -> Option<(*mut u8, usize, usize)>,
    backend: &B,
) -> bool {
    let Some(applied) = applied_flags.get(idx) else {
        return false;
    };
    if applied.load(Ordering::Acquire) {
        return false;
    }
    let _guard = match lock.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    if applied.load(Ordering::Acquire) {
        return false;
    }
    let Some((hit, exec, exec_len)) = resolve() else {
        return false;
    };
    let Some(plan) = select_signature_plan(sig, hit as usize, backend.page_size()) else {
        backend.log(&format!(
            "AOT: {} [apply] validation failed: no single-page patch plan at 0x{:x}, skip patch",
            sig.name, hit as usize
        ));
        return false;
    };
    let site = TemplateSite {
        sig,
        hit: hit as usize,
        plan,
    };
    let Some(patches) = apply_template_sites(sig.name, &[site], exec, exec_len, backend) else {
        backend.log(&format!("AOT: {} patch failed, not marked applied", sig.name));
        return false;
    };
    applied.store(true, Ordering::Release);
    backend.log(&format!(
        "AOT: {} patched {}/{}",
        sig.name,
        patches.len(),
        patches.len()
    ));
    true
}

/// 桌面模块首次定位到 libapp.so 的日志去重标记。
static HOME_MODULE_LOGGED: AtomicBool = AtomicBool::new(false);

const HOME_CONFIG_MAX_BYTES: usize = 64 * 1024;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct HomeNativeConfig {
    enabled: bool,
    show_drawer_titles: bool,
    hide_report: bool,
    updated_at: u64,
}

fn parse_home_native_bool(raw_value: &str) -> Result<bool, &'static str> {
    let normalized = raw_value.trim().to_ascii_lowercase();
    match normalized.as_str() {
        "1" | "true" | "on" => Ok(true),
        "0" | "false" | "off" => Ok(false),
        _ => Err("invalid boolean value"),
    }
}

/// 解析原生配置文件：只认三个功能开关与可选 `updated_at`，缺单个开关时该项按关闭处理；
/// 无任何功能键返回 None，重复键或非法布尔值返回错误。
fn parse_home_native_config_entry(text: &str) -> Result<Option<HomeNativeConfig>, &'static str> {
    let mut enabled: Option<bool> = None;
    let mut show_drawer_titles: Option<bool> = None;
    let mut hide_report: Option<bool> = None;
    let mut updated_at: Option<u64> = None;
    for raw in text.lines() {
        let line = raw.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let Some((raw_key, raw_value)) = line.split_once('=') else {
            continue;
        };
        let key = raw_key.trim();
        if key == HOME_CONFIG_UPDATED_KEY {
            if updated_at.is_some() {
                return Err("duplicate updated_at");
            }
            let parsed = raw_value
                .trim()
                .parse::<u64>()
                .map_err(|_| "invalid updated_at value")?;
            updated_at = Some(parsed);
            continue;
        }
        if key == HOME_CONFIG_KEY {
            if enabled.is_some() {
                return Err("duplicate key");
            }
            enabled = Some(parse_home_native_bool(raw_value)?);
            continue;
        }
        if key == HOME_CONFIG_DRAWER_KEY {
            if show_drawer_titles.is_some() {
                return Err("duplicate key");
            }
            show_drawer_titles = Some(parse_home_native_bool(raw_value)?);
            continue;
        }
        if key == HOME_CONFIG_REPORT_KEY {
            if hide_report.is_some() {
                return Err("duplicate key");
            }
            hide_report = Some(parse_home_native_bool(raw_value)?);
        }
    }
    if enabled.is_none() && show_drawer_titles.is_none() && hide_report.is_none() {
        return Ok(None);
    }
    Ok(Some(HomeNativeConfig {
        enabled: enabled.unwrap_or(false),
        show_drawer_titles: show_drawer_titles.unwrap_or(false),
        hide_report: hide_report.unwrap_or(false),
        updated_at: updated_at.unwrap_or(0),
    }))
}

#[cfg(test)]
fn parse_home_native_config(text: &str) -> Result<Option<bool>, &'static str> {
    parse_home_native_config_entry(text).map(|config| config.map(|entry| entry.enabled))
}

enum HomeConfigRead {
    Loaded { path: String, config: HomeNativeConfig },
    Missing,
    Invalid(String, &'static str),
}

fn read_bounded_config_text(mut file: std::fs::File) -> Result<String, &'static str> {
    let mut buf = Vec::new();
    let mut limited = file.by_ref().take((HOME_CONFIG_MAX_BYTES as u64).saturating_add(1));
    limited
        .read_to_end(&mut buf)
        .map_err(|_| "read failed")?;
    if buf.len() > HOME_CONFIG_MAX_BYTES {
        return Err("file exceeds 64 KiB limit");
    }
    String::from_utf8(buf).map_err(|_| "invalid utf-8")
}

/// 按顺序读取候选文件：第一个可读文件非法时保持 fail-closed；后续有效文件仅在
/// `updated_at` 严格更新时才可覆盖先前的有效配置，用于 Root 失效后外部媒体副本修复旧设备保护配置。
fn read_home_native_config(paths: &[&str]) -> HomeConfigRead {
    let mut selected: Option<(String, HomeNativeConfig)> = None;
    for path in paths {
        let Ok(file) = std::fs::File::open(path) else {
            continue;
        };
        let parsed = match read_bounded_config_text(file) {
            Ok(text) => parse_home_native_config_entry(&text)
                .and_then(|config| config.ok_or("key missing")),
            Err(reason) => Err(reason),
        };
        match parsed {
            Ok(config) => {
                let replace = match selected.as_ref() {
                    None => true,
                    Some((_, current)) => config.updated_at > current.updated_at,
                };
                if replace {
                    selected = Some(((*path).to_string(), config));
                }
            }
            Err(reason) => {
                if selected.is_none() {
                    return HomeConfigRead::Invalid((*path).to_string(), reason);
                }
            }
        }
    }
    match selected {
        Some((path, config)) => HomeConfigRead::Loaded { path, config },
        None => HomeConfigRead::Missing,
    }
}

/// 纯原生桌面入口的配置读取：任何失败/缺省均 fail-closed 为关闭；Java JNI 已设置的
/// 功能保持其显式启停决策，不被磁盘配置覆盖。返回三个功能当前生效的开启状态。
fn reload_home_native_config(trigger: &str) -> (bool, bool, bool) {
    let outcome = read_home_native_config(HOME_CONFIG_PATHS);
    let apply = |world: bool, drawer: bool, report: bool| {
        let world_state = &HOME_FEATURE_STATES[HOME_FEATURE_WORLD];
        let drawer_state = &HOME_FEATURE_STATES[HOME_FEATURE_DRAWER];
        let report_state = &HOME_FEATURE_STATES[HOME_FEATURE_REPORT];
        if !world_state.from_jni.load(Ordering::Acquire) {
            world_state.enabled.store(world, Ordering::Release);
        }
        if !drawer_state.from_jni.load(Ordering::Acquire) {
            drawer_state.enabled.store(drawer, Ordering::Release);
        }
        if !report_state.from_jni.load(Ordering::Acquire) {
            report_state.enabled.store(report, Ordering::Release);
        }
        (
            world_state.enabled.load(Ordering::Acquire),
            drawer_state.enabled.load(Ordering::Acquire),
            report_state.enabled.load(Ordering::Acquire),
        )
    };
    let (world, drawer, report) = match outcome {
        HomeConfigRead::Loaded { path, config } => {
            log(&format!(
                "home: native config [{trigger}] path={path} {HOME_CONFIG_KEY}={} {HOME_CONFIG_DRAWER_KEY}={} {HOME_CONFIG_REPORT_KEY}={}",
                u8::from(config.enabled),
                u8::from(config.show_drawer_titles),
                u8::from(config.hide_report)
            ));
            apply(config.enabled, config.show_drawer_titles, config.hide_report)
        }
        HomeConfigRead::Missing => {
            log(&format!(
                "home: native config [{trigger}] {HOME_CONFIG_FILE} not found in {} candidates; fail-closed {HOME_CONFIG_KEY}=0 {HOME_CONFIG_DRAWER_KEY}=0 {HOME_CONFIG_REPORT_KEY}=0",
                HOME_CONFIG_PATHS.len()
            ));
            apply(false, false, false)
        }
        HomeConfigRead::Invalid(path, reason) => {
            log(&format!(
                "home: native config [{trigger}] invalid at {path}: {reason}; fail-closed {HOME_CONFIG_KEY}=0 {HOME_CONFIG_DRAWER_KEY}=0 {HOME_CONFIG_REPORT_KEY}=0"
            ));
            apply(false, false, false)
        }
    };
    notify_home_watchdog();
    (world, drawer, report)
}

#[cfg(test)]
fn start_home_config_watcher() {}

#[cfg(not(test))]
fn start_home_config_watcher() {
    if HOME_CONFIG_WATCHER_STARTED.swap(true, Ordering::AcqRel) {
        return;
    }
    if std::thread::Builder::new()
        .name("hyperrefine-home-cfg".to_string())
        .spawn(home_watch::run)
        .is_err()
    {
        HOME_CONFIG_WATCHER_STARTED.store(false, Ordering::Release);
        log("home: failed to start config watcher thread");
    }
}

#[cfg(not(test))]
fn reconcile_home_config_from_watch() {
    let _guard = lock_home_sync();
    if HOME_FEATURE_STATES
        .iter()
        .all(|state| state.from_jni.load(Ordering::Acquire))
    {
        return;
    }
    let _ = reload_home_native_config("config-watch");
    for feature in 0..HOME_FEATURE_COUNT {
        let spec = &HOME_FEATURE_SPECS[feature];
        let state = &HOME_FEATURE_STATES[feature];
        if state.from_jni.load(Ordering::Acquire) {
            continue;
        }
        let enabled = state.enabled.load(Ordering::Acquire);
        if enabled {
            let status = apply_home_feature(feature);
            log(&format!(
                "home: config-watch feature={} apply status={} ({status})",
                spec.name,
                home_status_name(status)
            ));
        } else if is_feature_applied(state) {
            let status = restore_home_feature(feature);
            log(&format!(
                "home: config-watch feature={} restore status={} ({status})",
                spec.name,
                home_status_name(status)
            ));
        } else {
            state
                .status
                .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        }
    }
    persist_home_diagnostics("config-watch");
    notify_home_watchdog();
}

/// 读取配置前先采集元数据时间戳；即使 reconcile 期间配置被更新，记录的仍是读取前旧时间戳，
/// 下一轮能检测到新时间戳并再次重读，避免读取旧配置后记录新时间戳造成漏更新。
fn reconcile_with_pre_read_stamp<S>(
    capture_stamp: impl FnOnce() -> S,
    reconcile: impl FnOnce(),
) -> S {
    let stamp = capture_stamp();
    reconcile();
    stamp
}

fn reconcile_if_stamp_changed<S: PartialEq>(
    last_stamp: &mut S,
    capture_stamp: impl FnOnce() -> S,
    reconcile: impl FnOnce(),
) -> bool {
    let stamp = capture_stamp();
    if stamp == *last_stamp {
        return false;
    }
    reconcile();
    *last_stamp = stamp;
    true
}

const HOME_FALLBACK_POLL_MIN_MS: u64 = 1000;
const HOME_FALLBACK_POLL_MAX_MS: u64 = 30_000;
const HOME_CONFIG_REARM_INTERVAL_MS: u64 = 5000;

/// 仅相关目录事件/自身失效，或缺失监听且达到重试间隔时，才重新执行 inotify_add_watch。
fn home_watch_rearm_due(
    need_rearm: bool,
    any_missing: bool,
    elapsed: std::time::Duration,
) -> bool {
    need_rearm
        || (any_missing
            && elapsed >= std::time::Duration::from_millis(HOME_CONFIG_REARM_INTERVAL_MS))
}

#[derive(Debug, PartialEq, Eq)]
struct HomeWatchEventOutcome {
    reconcile: bool,
    reset_fallback: bool,
}

/// 监听重建成功后即使事件本身无关，也必须补做一次配置核对，
/// 避免监听缺失期间的更新被遗漏。
fn home_watch_event_outcome(
    relevant: bool,
    need_rearm: bool,
    rearmed: bool,
) -> HomeWatchEventOutcome {
    let reconcile = relevant || rearmed;
    HomeWatchEventOutcome {
        reconcile,
        reset_fallback: reconcile || need_rearm,
    }
}

/// 备用轮询空闲时指数退避到上限，配置变化 / watch 恢复后回到较短间隔。
fn next_home_fallback_poll_ms(current_ms: u64, changed: bool) -> u64 {
    if changed {
        HOME_FALLBACK_POLL_MIN_MS
    } else {
        current_ms
            .max(HOME_FALLBACK_POLL_MIN_MS)
            .saturating_mul(2)
            .min(HOME_FALLBACK_POLL_MAX_MS)
    }
}

/// 不完整 inotify 监听下的独立 metadata 检查截止时间（单调时钟，不受无关事件影响）。
struct HomeFallbackSchedule {
    poll_ms: u64,
    next_check: std::time::Instant,
}

impl HomeFallbackSchedule {
    fn new(now: std::time::Instant) -> Self {
        let poll_ms = HOME_FALLBACK_POLL_MIN_MS;
        Self {
            poll_ms,
            next_check: now + std::time::Duration::from_millis(poll_ms),
        }
    }

    #[cfg(test)]
    fn poll_ms(&self) -> u64 {
        self.poll_ms
    }

    fn is_check_due(&self, now: std::time::Instant) -> bool {
        now >= self.next_check
    }

    /// poll 超时不超过下一次 metadata 检查截止时间。
    fn timeout_ms(&self, now: std::time::Instant) -> u64 {
        let remaining_ms = self
            .next_check
            .saturating_duration_since(now)
            .as_millis()
            .min(u64::MAX as u128) as u64;
        remaining_ms.min(self.poll_ms).max(1)
    }

    fn after_check(&mut self, now: std::time::Instant, changed: bool) {
        self.poll_ms = next_home_fallback_poll_ms(self.poll_ms, changed);
        self.next_check = now + std::time::Duration::from_millis(self.poll_ms);
    }

    fn reset(&mut self, now: std::time::Instant) {
        self.after_check(now, true);
    }
}

#[cfg(not(test))]
mod home_watch {
    use super::*;
    use core::ffi::c_ulong;
    use std::io;
    use std::thread;
    use std::time::{Duration, Instant};

    const HOME_DE_HOME_DIR: &str = "/data/user_de/0/com.miui.home";
    const HOME_DE_FILES_DIR: &str = "/data/user_de/0/com.miui.home/files";
    const HOME_EXTERNAL_MEDIA_DIR: &str = "/storage/emulated/0/Android/media";
    const HOME_EXTERNAL_APP_DIR: &str =
        "/storage/emulated/0/Android/media/cn.ianzb.hyperrefine";
    const EXTERNAL_APP_DIR_NAME: &str = "cn.ianzb.hyperrefine";
    const FILES_DIR_NAME: &str = "files";

    const IN_ATTRIB: u32 = 0x0000_0004;
    const IN_CLOSE_WRITE: u32 = 0x0000_0008;
    const IN_MOVED_TO: u32 = 0x0000_0080;
    const IN_CREATE: u32 = 0x0000_0100;
    const IN_DELETE: u32 = 0x0000_0200;
    const IN_DELETE_SELF: u32 = 0x0000_0400;
    const IN_MOVE_SELF: u32 = 0x0000_0800;
    const IN_Q_OVERFLOW: u32 = 0x0000_4000;
    const IN_IGNORED: u32 = 0x0000_8000;
    const IN_ISDIR: u32 = 0x4000_0000;
    const WATCH_MASK: u32 = IN_ATTRIB
        | IN_CLOSE_WRITE
        | IN_MOVED_TO
        | IN_CREATE
        | IN_DELETE
        | IN_DELETE_SELF
        | IN_MOVE_SELF;

    const POLLIN: i16 = 0x0001;
    const POLLERR: i16 = 0x0008;
    const POLLHUP: i16 = 0x0010;
    const POLLNVAL: i16 = 0x0020;

    #[repr(C)]
    struct PollFd {
        fd: c_int,
        events: i16,
        revents: i16,
    }

    extern "C" {
        fn inotify_init1(flags: c_int) -> c_int;
        fn inotify_add_watch(fd: c_int, pathname: *const c_char, mask: u32) -> c_int;
        fn poll(fds: *mut PollFd, nfds: c_ulong, timeout: c_int) -> c_int;
        fn read(fd: c_int, buf: *mut c_void, count: usize) -> isize;
        fn close(fd: c_int) -> c_int;
    }

    fn event_name(bytes: &[u8]) -> &str {
        let end = bytes.iter().position(|&b| b == 0).unwrap_or(bytes.len());
        core::str::from_utf8(&bytes[..end]).unwrap_or("")
    }

    fn config_stamp() -> [Option<(std::time::SystemTime, u64)>; HOME_CONFIG_PATHS.len()] {
        core::array::from_fn(|index| {
            let meta = std::fs::metadata(HOME_CONFIG_PATHS[index]).ok()?;
            Some((meta.modified().ok()?, meta.len()))
        })
    }

    /// 低频轮询兜底：仅当配置候选文件元数据变化时重新读取并协调；空闲时退避降低唤醒。
    fn poll_config_loop() {
        let mut last_stamp =
            reconcile_with_pre_read_stamp(config_stamp, reconcile_home_config_from_watch);
        let mut poll_ms = HOME_FALLBACK_POLL_MIN_MS;
        loop {
            thread::sleep(Duration::from_millis(poll_ms));
            if reconcile_if_stamp_changed(
                &mut last_stamp,
                config_stamp,
                reconcile_home_config_from_watch,
            ) {
                poll_ms = next_home_fallback_poll_ms(poll_ms, true);
            } else {
                poll_ms = next_home_fallback_poll_ms(poll_ms, false);
            }
        }
    }

    fn add_watch(fd: c_int, path: &CString) -> c_int {
        // SAFETY: `path` 为有效 NUL 结尾 `CString`，`fd` 为当前线程持有的 inotify 描述符。
        unsafe { inotify_add_watch(fd, path.as_ptr(), WATCH_MASK) }
    }

    pub(super) fn run() {
        // SAFETY: `inotify_init1` 仅返回文件描述符或负错误码，不涉及指针。
        let fd = unsafe { inotify_init1(0) };
        if fd < 0 {
            log("home: config watcher init failed; degraded to low-frequency polling");
            poll_config_loop();
            return;
        }
        let de_parent_path = cstring(HOME_DE_HOME_DIR);
        let de_files_path = cstring(HOME_DE_FILES_DIR);
        let ext_media_path = cstring(HOME_EXTERNAL_MEDIA_DIR);
        let ext_app_path = cstring(HOME_EXTERNAL_APP_DIR);
        let mut wd_parent = add_watch(fd, &de_parent_path);
        let mut wd_files = add_watch(fd, &de_files_path);
        let mut wd_ext_media = add_watch(fd, &ext_media_path);
        let mut wd_ext_app = add_watch(fd, &ext_app_path);
        if wd_parent < 0 && wd_files < 0 && wd_ext_media < 0 && wd_ext_app < 0 {
            log("home: config watcher cannot watch launcher or external config dirs; degraded to low-frequency polling");
            // SAFETY: `fd >= 0` 为本函数打开的 inotify 描述符。
            unsafe { close(fd) };
            poll_config_loop();
            return;
        }
        log(&format!(
            "home: config watcher active parent_wd={wd_parent} files_wd={wd_files} ext_media_wd={wd_ext_media} ext_app_wd={wd_ext_app}"
        ));
        let mut last_stamp =
            reconcile_with_pre_read_stamp(config_stamp, reconcile_home_config_from_watch);
        let mut last_rearm_attempt = Instant::now();
        let mut fallback_schedule = HomeFallbackSchedule::new(Instant::now());
        let mut buf = [0u8; 4096];
        loop {
            let any_missing =
                wd_parent < 0 || wd_files < 0 || wd_ext_media < 0 || wd_ext_app < 0;
            let watches_complete = !any_missing;
            if !watches_complete && fallback_schedule.is_check_due(Instant::now()) {
                let mut reset_poll = false;
                if reconcile_if_stamp_changed(
                    &mut last_stamp,
                    config_stamp,
                    reconcile_home_config_from_watch,
                ) {
                    reset_poll = true;
                }
                if home_watch_rearm_due(false, any_missing, last_rearm_attempt.elapsed()) {
                    last_rearm_attempt = Instant::now();
                    let mut rearmed = false;
                    if wd_parent < 0 {
                        wd_parent = add_watch(fd, &de_parent_path);
                        if wd_parent >= 0 {
                            log(&format!(
                                "home: config watcher rearmed parent_wd={wd_parent}"
                            ));
                            rearmed = true;
                        }
                    }
                    if wd_files < 0 {
                        let new_wd = add_watch(fd, &de_files_path);
                        if new_wd >= 0 {
                            wd_files = new_wd;
                            log(&format!(
                                "home: config watcher rearmed files_wd={wd_files}"
                            ));
                            rearmed = true;
                        }
                    }
                    if wd_ext_media < 0 {
                        wd_ext_media = add_watch(fd, &ext_media_path);
                        if wd_ext_media >= 0 {
                            log(&format!(
                                "home: config watcher rearmed ext_media_wd={wd_ext_media}"
                            ));
                            rearmed = true;
                        }
                    }
                    if wd_ext_app < 0 {
                        wd_ext_app = add_watch(fd, &ext_app_path);
                        if wd_ext_app >= 0 {
                            log(&format!(
                                "home: config watcher rearmed ext_app_wd={wd_ext_app}"
                            ));
                            rearmed = true;
                        }
                    }
                    if wd_parent < 0
                        && wd_files < 0
                        && wd_ext_media < 0
                        && wd_ext_app < 0
                    {
                        log("home: config watcher rearm failed; degraded to low-frequency polling");
                        break;
                    }
                    if rearmed {
                        reset_poll = true;
                        let _ = reconcile_if_stamp_changed(
                            &mut last_stamp,
                            config_stamp,
                            reconcile_home_config_from_watch,
                        );
                    }
                }
                fallback_schedule.after_check(Instant::now(), reset_poll);
                continue;
            }
            if !watches_complete {
                let mut pfd = PollFd {
                    fd,
                    events: POLLIN,
                    revents: 0,
                };
                let timeout_ms = fallback_schedule
                    .timeout_ms(Instant::now())
                    .min(HOME_FALLBACK_POLL_MAX_MS);
                // SAFETY: `pfd` 为有效栈上结构，`fd` 为当前线程持有的 inotify 描述符。
                let rc = unsafe {
                    poll(
                        &mut pfd,
                        1 as c_ulong,
                        timeout_ms as c_int,
                    )
                };
                if rc < 0 {
                    let err = io::Error::last_os_error();
                    if err.kind() == io::ErrorKind::Interrupted {
                        continue;
                    }
                    log(&format!(
                        "home: config watcher poll failed: {err}; degraded to low-frequency polling"
                    ));
                    break;
                }
                if rc == 0 {
                    continue;
                }
                if pfd.revents & POLLIN == 0 {
                    if pfd.revents & (POLLERR | POLLHUP | POLLNVAL) != 0 {
                        log("home: config watcher poll error; degraded to low-frequency polling");
                        break;
                    }
                    continue;
                }
            }
            // SAFETY: `buf` 为 4 KiB 栈缓冲区，`fd` 为本函数持有的有效描述符。
            let n = unsafe { read(fd, buf.as_mut_ptr() as *mut c_void, buf.len()) };
            if n < 0 {
                let err = io::Error::last_os_error();
                if err.kind() == io::ErrorKind::Interrupted {
                    continue;
                }
                log(&format!(
                    "home: config watcher read failed: {err}; degraded to low-frequency polling"
                ));
                break;
            }
            if n == 0 {
                break;
            }
            let mut offset = 0usize;
            let mut relevant = false;
            let mut need_rearm = false;
            while offset + 16 <= n as usize {
                let wd = i32::from_ne_bytes([
                    buf[offset],
                    buf[offset + 1],
                    buf[offset + 2],
                    buf[offset + 3],
                ]);
                let mask = u32::from_ne_bytes([
                    buf[offset + 4],
                    buf[offset + 5],
                    buf[offset + 6],
                    buf[offset + 7],
                ]);
                let len = u32::from_ne_bytes([
                    buf[offset + 12],
                    buf[offset + 13],
                    buf[offset + 14],
                    buf[offset + 15],
                ]) as usize;
                let name_start = offset + 16;
                let next = name_start.saturating_add(len);
                if next > n as usize {
                    break;
                }
                let name = event_name(&buf[name_start..next]);
                offset = next;

                if mask & IN_Q_OVERFLOW != 0 {
                    relevant = true;
                    need_rearm = true;
                    continue;
                }
                if wd == wd_parent && wd_parent >= 0 {
                    if name == FILES_DIR_NAME && mask & IN_ISDIR != 0 {
                        relevant = true;
                        need_rearm = true;
                    }
                    if mask & (IN_IGNORED | IN_DELETE_SELF | IN_MOVE_SELF) != 0 {
                        wd_parent = -1;
                        relevant = true;
                        need_rearm = true;
                    }
                } else if wd == wd_files && wd_files >= 0 {
                    if mask & (IN_IGNORED | IN_DELETE_SELF | IN_MOVE_SELF) != 0 {
                        wd_files = -1;
                        relevant = true;
                        need_rearm = true;
                    } else if name == HOME_CONFIG_FILE {
                        relevant = true;
                    }
                } else if wd == wd_ext_media && wd_ext_media >= 0 {
                    if name == EXTERNAL_APP_DIR_NAME && mask & IN_ISDIR != 0 {
                        relevant = true;
                        need_rearm = true;
                    }
                    if mask & (IN_IGNORED | IN_DELETE_SELF | IN_MOVE_SELF) != 0 {
                        wd_ext_media = -1;
                        relevant = true;
                        need_rearm = true;
                    }
                } else if wd == wd_ext_app && wd_ext_app >= 0 {
                    if mask & (IN_IGNORED | IN_DELETE_SELF | IN_MOVE_SELF) != 0 {
                        wd_ext_app = -1;
                        relevant = true;
                        need_rearm = true;
                    } else if name == HOME_CONFIG_FILE {
                        relevant = true;
                    }
                }
            }
            let mut rearmed = false;
            if home_watch_rearm_due(need_rearm, any_missing, last_rearm_attempt.elapsed()) {
                last_rearm_attempt = Instant::now();
                if wd_parent < 0 {
                    wd_parent = add_watch(fd, &de_parent_path);
                    if wd_parent >= 0 {
                        rearmed = true;
                        log(&format!(
                            "home: config watcher rearmed parent_wd={wd_parent}"
                        ));
                    }
                }
                if wd_files < 0 || need_rearm {
                    let new_files = add_watch(fd, &de_files_path);
                    if new_files >= 0 {
                        if wd_files < 0 {
                            log(&format!(
                                "home: config watcher rearmed files_wd={new_files}"
                            ));
                        }
                        wd_files = new_files;
                        rearmed = true;
                    } else {
                        wd_files = -1;
                    }
                }
                if wd_ext_media < 0 {
                    wd_ext_media = add_watch(fd, &ext_media_path);
                    if wd_ext_media >= 0 {
                        rearmed = true;
                        log(&format!(
                            "home: config watcher rearmed ext_media_wd={wd_ext_media}"
                        ));
                    }
                }
                if wd_ext_app < 0 || need_rearm {
                    let new_ext_app = add_watch(fd, &ext_app_path);
                    if new_ext_app >= 0 {
                        if wd_ext_app < 0 {
                            log(&format!(
                                "home: config watcher rearmed ext_app_wd={new_ext_app}"
                            ));
                        }
                        wd_ext_app = new_ext_app;
                        rearmed = true;
                    } else {
                        wd_ext_app = -1;
                    }
                }
                if wd_parent < 0 && wd_files < 0 && wd_ext_media < 0 && wd_ext_app < 0 {
                    log("home: config watcher rearm failed; degraded to low-frequency polling");
                    break;
                }
            }
            let outcome = home_watch_event_outcome(relevant, need_rearm, rearmed);
            if outcome.reconcile {
                // 合并同一次原子写入触发的多个事件，避免读到中间状态；
                // 监听恢复时补读一次缺失期间可能遗漏的配置更新。
                thread::sleep(Duration::from_millis(20));
                last_stamp =
                    reconcile_with_pre_read_stamp(config_stamp, reconcile_home_config_from_watch);
            }
            if outcome.reset_fallback {
                fallback_schedule.reset(Instant::now());
            }
        }
        // SAFETY: `fd >= 0` 为本函数打开的 inotify 描述符，退出前仅关闭一次。
        unsafe { close(fd) };
        poll_config_loop();
    }
}

fn home_status_name(status: i32) -> &'static str {
    match status {
        HOME_STATUS_NOT_PROCESS => "NOT_HOME_PROCESS",
        HOME_STATUS_APPLIED => "APPLIED",
        HOME_STATUS_WAITING_MODULE => "WAITING_LIBAPP",
        HOME_STATUS_UNSUPPORTED => "UNSUPPORTED_HOME_BUILD",
        HOME_STATUS_PATCH_FAILED => "PATCH_FAILED",
        HOME_STATUS_DISABLED => "DISABLED",
        _ => "UNKNOWN",
    }
}

#[cfg(not(test))]
const HOME_TICK_INTERVAL_MS: u64 = 1000;
const HOME_MAX_LOCKED_PAGES: usize = 8;
const HOME_REPAIR_STABLE_TICKS: u32 = 30;
const HOME_REPAIR_BURST_LIMIT: u32 = 3;
const HOME_REPAIR_BACKOFF_BASE_TICKS: u32 = 2;
const HOME_REPAIR_BACKOFF_MAX_TICKS: u32 = 60;
const HOME_REPAIR_COOLDOWN_TICKS: u32 = 30;

fn home_repair_backoff_ticks(failures: u32) -> u32 {
    if failures == 0 {
        return 0;
    }
    let shift = core::cmp::min(failures - 1, 16);
    let delay = HOME_REPAIR_BACKOFF_BASE_TICKS.saturating_mul(1u32 << shift);
    if delay > HOME_REPAIR_BACKOFF_MAX_TICKS {
        HOME_REPAIR_BACKOFF_MAX_TICKS
    } else {
        delay
    }
}

/// 由常驻 watch 线程按 tick 推进的修复预算：限制连续重打，失败指数退避，稳定后重置。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct HomeRepairBudget {
    tick: u32,
    last_event_tick: u32,
    burst: u32,
    failures: u32,
    next_allowed_tick: u32,
    cooldown_until: u32,
    repairs: u32,
}

impl HomeRepairBudget {
    const fn new() -> Self {
        Self {
            tick: 0,
            last_event_tick: 0,
            burst: 0,
            failures: 0,
            next_allowed_tick: 0,
            cooldown_until: 0,
            repairs: 0,
        }
    }

    fn advance_tick(&mut self) {
        self.tick = self.tick.saturating_add(1);
        if self.burst > 0
            && self.tick.saturating_sub(self.last_event_tick) >= HOME_REPAIR_STABLE_TICKS
        {
            self.burst = 0;
            self.failures = 0;
        }
    }

    fn allows_write(&self) -> bool {
        self.burst < HOME_REPAIR_BURST_LIMIT
            && self.tick >= self.next_allowed_tick
            && self.tick >= self.cooldown_until
    }

    fn wait_ticks(&self) -> u32 {
        let allowed = if self.next_allowed_tick > self.cooldown_until {
            self.next_allowed_tick
        } else {
            self.cooldown_until
        };
        allowed.saturating_sub(self.tick)
    }

    fn record_repair(&mut self) {
        self.last_event_tick = self.tick;
        self.burst = self.burst.saturating_add(1);
        self.failures = 0;
        self.repairs = self.repairs.saturating_add(1);
        self.next_allowed_tick = self.tick.saturating_add(1);
        if self.burst >= HOME_REPAIR_BURST_LIMIT {
            self.cooldown_until = self.tick.saturating_add(HOME_REPAIR_COOLDOWN_TICKS);
        }
    }

    fn record_failure(&mut self) {
        self.last_event_tick = self.tick;
        self.failures = self.failures.saturating_add(1);
        self.burst = self.burst.saturating_add(1);
        let delay = home_repair_backoff_ticks(self.failures);
        self.next_allowed_tick = self.tick.saturating_add(delay);
        if self.burst >= HOME_REPAIR_BURST_LIMIT {
            self.cooldown_until = self.tick.saturating_add(HOME_REPAIR_COOLDOWN_TICKS);
        }
    }

    #[cfg(test)]
    fn repairs(&self) -> u32 {
        self.repairs
    }

    #[cfg(test)]
    fn failures(&self) -> u32 {
        self.failures
    }
}

#[derive(Clone, Copy)]
struct HomeLockedPage {
    start: usize,
    len: usize,
}

static HOME_LOCKED_PAGES: Mutex<Vec<HomeLockedPage>> = Mutex::new(Vec::new());
static HOME_MLOCK_FAILED_LOGGED: AtomicBool = AtomicBool::new(false);

fn feature_status(feature: usize) -> i32 {
    HOME_FEATURE_STATES
        .get(feature)
        .map(|state| state.status.load(Ordering::Acquire) as i32)
        .unwrap_or(HOME_STATUS_PATCH_FAILED)
}

fn is_feature_applied(state: &HomeFeatureState) -> bool {
    state.applied.load(Ordering::Acquire)
}

/// 读取已应用功能保存的具体补丁对；任一槽位无效时返回空集合。
fn snapshot_feature_patches(state: &HomeFeatureState) -> Vec<ConcretePatch> {
    if !state.applied.load(Ordering::Acquire) {
        return Vec::new();
    }
    let count = state.applied_patch_count.load(Ordering::Acquire);
    if count == 0 || count > HOME_FEATURE_MAX_PATCHES {
        return Vec::new();
    }
    let mut patches = Vec::with_capacity(count);
    for slot in 0..count {
        let addr = state.applied_patch_addrs[slot].load(Ordering::Acquire);
        let original = state.applied_originals[slot].load(Ordering::Acquire);
        let replacement = state.applied_replacements[slot].load(Ordering::Acquire);
        if addr == 0 || original == replacement {
            return Vec::new();
        }
        patches.push(ConcretePatch {
            addr,
            original,
            replacement,
        });
    }
    patches
}

fn feature_applied_site_count(state: &HomeFeatureState) -> usize {
    state.applied_site_count.load(Ordering::Acquire)
}

fn clear_feature_unsupported(state: &HomeFeatureState) {
    state.unsupported_base.store(0, Ordering::Release);
    state.unsupported_exec.store(0, Ordering::Release);
    state.unsupported_exec_len.store(0, Ordering::Release);
}

fn set_feature_unsupported(
    state: &HomeFeatureState,
    base: usize,
    exec: usize,
    exec_len: usize,
) {
    state.unsupported_base.store(base, Ordering::Release);
    state.unsupported_exec.store(exec, Ordering::Release);
    state.unsupported_exec_len.store(exec_len, Ordering::Release);
}

fn feature_unsupported_matches(
    state: &HomeFeatureState,
    base: usize,
    exec: usize,
    exec_len: usize,
) -> bool {
    base != 0
        && exec != 0
        && exec_len != 0
        && state.unsupported_base.load(Ordering::Acquire) == base
        && state.unsupported_exec.load(Ordering::Acquire) == exec
        && state.unsupported_exec_len.load(Ordering::Acquire) == exec_len
}

#[cfg(test)]
fn home_unsupported_matches(base: usize, exec: usize, exec_len: usize) -> bool {
    feature_unsupported_matches(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD], base, exec, exec_len)
}

#[cfg(test)]
fn set_home_unsupported_mapping(base: usize, exec: usize, exec_len: usize) {
    set_feature_unsupported(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD], base, exec, exec_len);
}

#[cfg(test)]
fn clear_home_unsupported_mapping() {
    clear_feature_unsupported(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]);
}

fn clear_feature_applied_locked(feature: usize) {
    let state = &HOME_FEATURE_STATES[feature];
    state.applied.store(false, Ordering::Release);
    state.applied_patch_count.store(0, Ordering::Release);
    for slot in 0..HOME_FEATURE_MAX_PATCHES {
        state.applied_patch_addrs[slot].store(0, Ordering::Release);
        state.applied_originals[slot].store(0, Ordering::Release);
        state.applied_replacements[slot].store(0, Ordering::Release);
    }
    state.applied_site_count.store(0, Ordering::Release);
    state.applied_base.store(0, Ordering::Release);
    state.applied_exec.store(0, Ordering::Release);
    state.applied_exec_len.store(0, Ordering::Release);
}

/// 记录功能已应用的具体补丁对（含真实原值）与模块身份；校验失败不写入任何状态。
fn record_feature_applied_locked(
    feature: usize,
    patches: &[ConcretePatch],
    site_count: usize,
    base: usize,
    exec: usize,
    exec_len: usize,
) -> bool {
    let Some(spec) = HOME_FEATURE_SPECS.get(feature) else {
        return false;
    };
    let expected_sites = spec.sites.len();
    if expected_sites == 0
        || expected_sites > HOME_FEATURE_MAX_SITES
        || site_count != expected_sites
        || patches.is_empty()
        || patches.len() > HOME_FEATURE_MAX_PATCHES
        || base == 0
        || exec == 0
        || exec_len == 0
    {
        return false;
    }
    let Some(exec_end) = exec.checked_add(exec_len) else {
        return false;
    };
    for (idx, patch) in patches.iter().enumerate() {
        if patch.addr == 0
            || patch.addr < exec
            || patch.addr & 3 != 0
            || patch.original == patch.replacement
        {
            return false;
        }
        let Some(end) = patch.addr.checked_add(4) else {
            return false;
        };
        if end > exec_end {
            return false;
        }
        for prev in &patches[..idx] {
            let Some(prev_end) = prev.addr.checked_add(4) else {
                return false;
            };
            if patch.addr < prev_end && prev.addr < end {
                return false;
            }
        }
    }
    let state = &HOME_FEATURE_STATES[feature];
    for (slot, patch) in patches.iter().enumerate() {
        state.applied_patch_addrs[slot].store(patch.addr, Ordering::Release);
        state.applied_originals[slot].store(patch.original, Ordering::Release);
        state.applied_replacements[slot].store(patch.replacement, Ordering::Release);
    }
    for slot in patches.len()..HOME_FEATURE_MAX_PATCHES {
        state.applied_patch_addrs[slot].store(0, Ordering::Release);
        state.applied_originals[slot].store(0, Ordering::Release);
        state.applied_replacements[slot].store(0, Ordering::Release);
    }
    state.applied_patch_count.store(patches.len(), Ordering::Release);
    state.applied_site_count.store(site_count, Ordering::Release);
    state.applied_base.store(base, Ordering::Release);
    state.applied_exec.store(exec, Ordering::Release);
    state.applied_exec_len.store(exec_len, Ordering::Release);
    state.applied.store(true, Ordering::Release);
    true
}

/// 由所有已应用功能的具体补丁地址联合构建受保护页，并同步 mlock 页集合。
fn refresh_home_protection_locked() {
    let page = page_size();
    let mut ranges = Vec::new();
    if page.is_power_of_two() && page >= 4 {
        for feature in 0..HOME_FEATURE_COUNT {
            let state = &HOME_FEATURE_STATES[feature];
            let patches = snapshot_feature_patches(state);
            if patches.is_empty() {
                continue;
            }
            for range in build_concrete_protected_ranges(&patches, page) {
                if !ranges
                    .iter()
                    .any(|r: &ProtectedRange| r.start == range.start && r.end == range.end)
                {
                    ranges.push(range);
                }
            }
        }
    }
    ranges.sort_unstable_by_key(|r| r.start);
    replace_protected_ranges(ranges.clone());
    sync_home_locked_pages(&ranges);
}

fn sync_home_locked_pages(ranges: &[ProtectedRange]) {
    let desired: Vec<HomeLockedPage> = ranges
        .iter()
        .filter(|range| range.end > range.start)
        .take(HOME_MAX_LOCKED_PAGES)
        .map(|range| HomeLockedPage {
            start: range.start,
            len: range.end - range.start,
        })
        .collect();
    let mut locked = match HOME_LOCKED_PAGES.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    let existing = core::mem::take(&mut *locked);
    for page in existing {
        if desired
            .iter()
            .any(|d| d.start == page.start && d.len == page.len)
        {
            locked.push(page);
        } else {
            let rc = unlock_memory_page(page.start, page.len);
            if rc != 0 {
                log(&format!("home: munlock 0x{:x} failed ({rc})", page.start));
            }
        }
    }
    for page in desired {
        if locked.iter().any(|p| p.start == page.start) {
            continue;
        }
        if locked.len() >= HOME_MAX_LOCKED_PAGES {
            continue;
        }
        let rc = lock_memory_page(page.start, page.len);
        if rc == 0 {
            locked.push(page);
        } else if !HOME_MLOCK_FAILED_LOGGED.swap(true, Ordering::AcqRel) {
            log(&format!(
                "home: mlock 0x{:x} failed ({rc}), watchdog remains the fallback",
                page.start
            ));
        }
    }
}

fn unlock_home_pages() {
    let pages: Vec<HomeLockedPage> = {
        let mut locked = match HOME_LOCKED_PAGES.lock() {
            Ok(guard) => guard,
            Err(poisoned) => poisoned.into_inner(),
        };
        core::mem::take(&mut *locked)
    };
    for page in pages {
        let rc = unlock_memory_page(page.start, page.len);
        if rc != 0 {
            log(&format!("home: munlock 0x{:x} failed ({rc})", page.start));
        }
    }
}

fn mark_home_failed_closed(reason: &str, detail: Option<&str>) {
    if !HOME_FAILED_CLOSED.swap(true, Ordering::AcqRel) {
        match detail {
            Some(detail) => log(&format!(
                "home: fail closed ({reason}): {detail}; writes stopped"
            )),
            None => log(&format!(
                "home: fail closed ({reason}), target instruction mixed/unknown/unreadable; writes stopped"
            )),
        }
    }
    clear_protected_ranges();
    unlock_home_pages();
    for state in &HOME_FEATURE_STATES {
        state
            .status
            .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
    }
    persist_home_diagnostics("failed-closed");
    notify_home_watchdog();
}

/// 桌面进程：只有开关开启时才应用对应功能的补丁。
/// 返回 HOME_STATUS_*，明确区分等待模块、版本未适配、补丁失败与已生效。
fn apply_home_feature(feature: usize) -> i32 {
    let _guard = lock_home_patch();
    apply_home_feature_locked(feature)
}

fn apply_home_feature_locked(feature: usize) -> i32 {
    let Some(spec) = HOME_FEATURE_SPECS.get(feature) else {
        return HOME_STATUS_PATCH_FAILED;
    };
    let state = &HOME_FEATURE_STATES[feature];
    if !IS_HOME_PROCESS.load(Ordering::Acquire) {
        return HOME_STATUS_NOT_PROCESS;
    }
    if !state.enabled.load(Ordering::Acquire) {
        state
            .status
            .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
        state
            .status
            .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
        return HOME_STATUS_PATCH_FAILED;
    }
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        clear_feature_unsupported(state);
        if is_feature_applied(state) {
            log(&format!(
                "home: feature={} libapp.so no longer mapped; clearing stale applied state",
                spec.name
            ));
            clear_feature_applied_locked(feature);
            refresh_home_protection_locked();
        }
        let prev = state.status.load(Ordering::Acquire) as i32;
        if prev != HOME_STATUS_WAITING_MODULE {
            log(&format!(
                "home: feature={} libapp.so not loaded yet; waiting for load callback / retry",
                spec.name
            ));
        }
        state
            .status
            .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        return HOME_STATUS_WAITING_MODULE;
    }
    if feature_unsupported_matches(state, base, exec, exec_len) {
        state
            .status
            .store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
        return HOME_STATUS_UNSUPPORTED;
    }
    if state.unsupported_base.load(Ordering::Acquire) != 0 {
        clear_feature_unsupported(state);
        log(&format!(
            "home: feature={} libapp.so mapping identity changed; clearing unsupported marker and rescanning",
            spec.name
        ));
    }
    if is_feature_applied(state) {
        let patches = snapshot_feature_patches(state);
        let site_count = feature_applied_site_count(state);
        let spec_sites = spec.sites.len();
        if patches.is_empty()
            || spec_sites == 0
            || spec_sites > HOME_FEATURE_MAX_SITES
            || site_count != spec_sites
        {
            clear_feature_applied_locked(feature);
            refresh_home_protection_locked();
        } else {
            let same_mapping = base == state.applied_base.load(Ordering::Acquire)
                && exec == state.applied_exec.load(Ordering::Acquire)
                && exec_len == state.applied_exec_len.load(Ordering::Acquire);
            if same_mapping {
                match probe_concrete_outcome(&patches, exec, exec_len, &RealBackend) {
                    Ok(ProbeOutcome::Applied) => {
                        state
                            .status
                            .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                        return HOME_STATUS_APPLIED;
                    }
                    Ok(ProbeOutcome::Reverted) => {
                        log(&format!(
                            "home: feature={} target instruction reverted while enabled; re-applying across {site_count} site(s)",
                            spec.name
                        ));
                        let ok = rewrite_concrete_patches(
                            spec.name,
                            &patches,
                            site_count,
                            exec,
                            exec_len,
                            &RealBackend,
                            true,
                        );
                        if ok {
                            refresh_home_protection_locked();
                            clear_feature_unsupported(state);
                            state
                                .status
                                .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                            log(&format!(
                                "home: feature={} patch re-applied & verified across {site_count} site(s)",
                                spec.name
                            ));
                            return HOME_STATUS_APPLIED;
                        }
                        let after_state = probe_concrete_outcome(&patches, exec, exec_len, &RealBackend)
                            .ok()
                            .map(ProbeOutcome::state);
                        clear_feature_applied_locked(feature);
                        refresh_home_protection_locked();
                        state
                            .status
                            .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                        if matches!(after_state, Some(PatchWordState::Reverted)) {
                            log(&format!(
                                "home: feature={} patch re-apply failed; not marked applied",
                                spec.name
                            ));
                        } else {
                            let detail = format!(
                                "feature={} sites={site_count} target state after failed re-apply is not confirmed original",
                                spec.name
                            );
                            mark_home_failed_closed(
                                "re-apply failed with uncertain target instruction",
                                Some(&detail),
                            );
                        }
                        return HOME_STATUS_PATCH_FAILED;
                    }
                    Ok(outcome) => {
                        let detail = format!(
                            "feature={} sites={site_count} {}",
                            spec.name,
                            outcome.describe()
                        );
                        mark_home_failed_closed("mixed/unknown target instruction", Some(&detail));
                        return HOME_STATUS_PATCH_FAILED;
                    }
                    Err(err) => {
                        let (now_base, now_exec, now_len) = find_module(HOME_APP_LIB);
                        if now_base == 0
                            || now_exec == 0
                            || now_base != base
                            || now_exec != exec
                            || now_len != exec_len
                        {
                            log(&format!(
                                "home: feature={} libapp.so changed during patch validation; rescanning",
                                spec.name
                            ));
                            clear_feature_applied_locked(feature);
                            refresh_home_protection_locked();
                            state
                                .status
                                .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
                            return HOME_STATUS_WAITING_MODULE;
                        }
                        let detail = format!(
                            "feature={} sites={site_count} exec=0x{exec:x} len=0x{exec_len:x} {}",
                            spec.name,
                            err.describe()
                        );
                        mark_home_failed_closed("unreadable target instruction", Some(&detail));
                        return HOME_STATUS_PATCH_FAILED;
                    }
                }
            } else {
                log(&format!(
                    "home: feature={} libapp.so mapping changed; discarding stale applied state and rescanning",
                    spec.name
                ));
                clear_feature_applied_locked(feature);
                refresh_home_protection_locked();
            }
        }
    }
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        state
            .status
            .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        return HOME_STATUS_WAITING_MODULE;
    }
    if !HOME_MODULE_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: libapp.so found source=phdr base=0x{base:x} exec=0x{exec:x} len=0x{exec_len:x}"
        ));
    }
    match select_unique_feature_sites(spec, AOT_SIGNATURES, exec, exec_len, &RealBackend) {
        FeatureChoice::One { hits } => {
            if hits.len() != spec.sites.len() {
                state
                    .status
                    .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                log(&format!(
                    "home: feature={} selected sites invalid; no write attempted",
                    spec.name
                ));
                return HOME_STATUS_PATCH_FAILED;
            }
            let page = RealBackend.page_size();
            let mut resolved_count = 0usize;
            let mut fallback_used = false;
            let mut template_sites = Vec::with_capacity(hits.len());
            for (&idx, &hit) in spec.sites.iter().zip(hits.iter()) {
                let Some(sig) = AOT_SIGNATURES.get(idx) else {
                    state
                        .status
                        .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                    log(&format!(
                        "home: feature={} selected signature index {idx} invalid; no write attempted",
                        spec.name
                    ));
                    return HOME_STATUS_PATCH_FAILED;
                };
                if hit == 0 {
                    state
                        .status
                        .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                    log(&format!(
                        "home: feature={} selected site {} has null match; no write attempted",
                        spec.name, sig.name
                    ));
                    return HOME_STATUS_PATCH_FAILED;
                }
                let Some(plan) = select_signature_plan(sig, hit, page) else {
                    state
                        .status
                        .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                    log(&format!(
                        "home: feature={} signature matched {} at 0x{hit:x} but no single-page patch plan fits; no write attempted",
                        spec.name, sig.name
                    ));
                    return HOME_STATUS_PATCH_FAILED;
                };
                let plan_note = if plan.fallback {
                    fallback_used = true;
                    " using fallback plan"
                } else {
                    ""
                };
                log(&format!(
                    "home: feature={} signature matched {} at 0x{hit:x} (vaddr offset 0x{:x}){plan_note}",
                    spec.name,
                    sig.name,
                    hit.saturating_sub(base)
                ));
                resolved_count += 1;
                template_sites.push(TemplateSite { sig, hit, plan });
            }
            let Some(patches) = apply_template_sites(
                spec.name,
                &template_sites,
                exec,
                exec_len,
                &RealBackend,
            ) else {
                state
                    .status
                    .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                log(&format!(
                    "home: feature={} patch failed (see AOT validation/mprotect logs), not marked applied",
                    spec.name
                ));
                return HOME_STATUS_PATCH_FAILED;
            };
            if record_feature_applied_locked(
                feature,
                &patches,
                resolved_count,
                base,
                exec,
                exec_len,
            ) {
                refresh_home_protection_locked();
                clear_feature_unsupported(state);
                state
                    .status
                    .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                let fallback_suffix = if fallback_used { " (fallback plan)" } else { "" };
                log(&format!(
                    "home: feature={} patch applied & verified ({}/{}) across {resolved_count} site(s){fallback_suffix}",
                    spec.name,
                    patches.len(),
                    patches.len()
                ));
                return HOME_STATUS_APPLIED;
            }
            log(&format!(
                "home: feature={} applied state could not be recorded; rolling back written patches",
                spec.name
            ));
            let rollback_ok = rewrite_concrete_patches(
                spec.name,
                &patches,
                resolved_count,
                exec,
                exec_len,
                &RealBackend,
                false,
            );
            if rollback_ok {
                log(&format!(
                    "home: feature={} patch failed (applied state record failed), original instructions restored, not marked applied",
                    spec.name
                ));
                state
                    .status
                    .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
            } else {
                let detail = format!(
                    "feature={} sites={resolved_count} applied state record and rollback failed",
                    spec.name
                );
                mark_home_failed_closed("applied state record failure", Some(&detail));
            }
            HOME_STATUS_PATCH_FAILED
        }
        FeatureChoice::Conflict => {
            set_feature_unsupported(state, base, exec, exec_len);
            state
                .status
                .store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
            log(&format!(
                "home: feature={} signature conflict in libapp.so (base=0x{base:x}, exec_len=0x{exec_len:x}); all writes rejected, unsupported Home build",
                spec.name
            ));
            HOME_STATUS_UNSUPPORTED
        }
        FeatureChoice::Invalid(reason) => {
            state
                .status
                .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
            log(&format!(
                "home: feature={} signature validation/scan failed ({reason}); no write attempted",
                spec.name
            ));
            HOME_STATUS_PATCH_FAILED
        }
        FeatureChoice::None => {
            set_feature_unsupported(state, base, exec, exec_len);
            state
                .status
                .store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
            log(&format!(
                "home: feature={} libapp.so loaded (base=0x{base:x}, exec_len=0x{exec_len:x}) but no supported template matched; unsupported Home build, skipped",
                spec.name
            ));
            HOME_STATUS_UNSUPPORTED
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum RestoreDisposition {
    Restore,
    ClearDisabled,
    RefuseFailClosed,
}

/// 恢复状态机：按探测状态与模块身份变化决定执行反向事务、清理禁用或 fail-closed。
fn restore_disposition(state: Option<PatchWordState>, module_changed: bool) -> RestoreDisposition {
    match state {
        Some(PatchWordState::Applied) if !module_changed => RestoreDisposition::Restore,
        Some(PatchWordState::Applied) => RestoreDisposition::ClearDisabled,
        Some(PatchWordState::Reverted) => RestoreDisposition::ClearDisabled,
        Some(PatchWordState::Mixed) | Some(PatchWordState::Unknown) => {
            RestoreDisposition::RefuseFailClosed
        }
        None if module_changed => RestoreDisposition::ClearDisabled,
        None => RestoreDisposition::RefuseFailClosed,
    }
}

/// 关闭开关时恢复原始指令（幂等）；成功/已关闭返回 DISABLED，恢复失败返回 PATCH_FAILED。
fn restore_home_feature(feature: usize) -> i32 {
    let _guard = lock_home_patch();
    restore_home_feature_locked(feature)
}

fn restore_home_feature_locked(feature: usize) -> i32 {
    let Some(spec) = HOME_FEATURE_SPECS.get(feature) else {
        return HOME_STATUS_PATCH_FAILED;
    };
    let state = &HOME_FEATURE_STATES[feature];
    if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
        state
            .status
            .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
        return HOME_STATUS_PATCH_FAILED;
    }
    if !is_feature_applied(state) {
        state
            .status
            .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let patches = snapshot_feature_patches(state);
    let site_count = feature_applied_site_count(state);
    let spec_sites = spec.sites.len();
    if patches.is_empty()
        || spec_sites == 0
        || spec_sites > HOME_FEATURE_MAX_SITES
        || site_count != spec_sites
    {
        log(&format!(
            "home: feature={} applied state invalid; clearing stale state",
            spec.name
        ));
        clear_feature_applied_locked(feature);
        refresh_home_protection_locked();
        state
            .status
            .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    let same_mapping = base != 0
        && exec != 0
        && base == state.applied_base.load(Ordering::Acquire)
        && exec == state.applied_exec.load(Ordering::Acquire)
        && exec_len == state.applied_exec_len.load(Ordering::Acquire);
    if !same_mapping {
        log(&format!(
            "home: feature={} libapp.so unmapped or remapped during restore; clearing stale applied state",
            spec.name
        ));
        clear_feature_applied_locked(feature);
        refresh_home_protection_locked();
        state
            .status
            .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let probed_outcome = probe_concrete_outcome(&patches, exec, exec_len, &RealBackend);
    let probed = probed_outcome.ok().map(ProbeOutcome::state);
    let module_changed = if probed.is_some() {
        false
    } else {
        let (now_base, now_exec, now_len) = find_module(HOME_APP_LIB);
        now_base == 0
            || now_exec == 0
            || now_base != base
            || now_exec != exec
            || now_len != exec_len
    };
    match restore_disposition(probed, module_changed) {
        RestoreDisposition::Restore => {
            let ok = rewrite_concrete_patches(
                spec.name,
                &patches,
                site_count,
                exec,
                exec_len,
                &RealBackend,
                false,
            );
            if ok {
                clear_feature_applied_locked(feature);
                refresh_home_protection_locked();
                state
                    .status
                    .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
                log(&format!(
                    "home: feature={} original instructions restored across {site_count} site(s)",
                    spec.name
                ));
                HOME_STATUS_DISABLED
            } else {
                state
                    .status
                    .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                log(&format!(
                    "home: feature={} restore failed; patch state kept for retry",
                    spec.name
                ));
                HOME_STATUS_PATCH_FAILED
            }
        }
        RestoreDisposition::ClearDisabled => {
            if module_changed {
                log(&format!(
                    "home: feature={} libapp.so changed during restore; clearing stale applied state",
                    spec.name
                ));
            } else if matches!(probed, Some(PatchWordState::Reverted)) {
                log(&format!(
                    "home: feature={} target instructions already original during restore; clearing applied state",
                    spec.name
                ));
            }
            clear_feature_applied_locked(feature);
            refresh_home_protection_locked();
            state
                .status
                .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
            HOME_STATUS_DISABLED
        }
        RestoreDisposition::RefuseFailClosed => {
            let (reason, detail) = match probed_outcome {
                Ok(outcome) => (
                    "restore refused: mixed/unknown target instruction",
                    format!(
                        "feature={} sites={site_count} {}",
                        spec.name,
                        outcome.describe()
                    ),
                ),
                Err(err) => (
                    "restore refused: unreadable target instruction",
                    format!(
                        "feature={} sites={site_count} exec=0x{exec:x} len=0x{exec_len:x} {}",
                        spec.name,
                        err.describe()
                    ),
                ),
            };
            mark_home_failed_closed(reason, Some(&detail));
            HOME_STATUS_PATCH_FAILED
        }
    }
}

struct HomeFeatureDiag<'a> {
    name: &'a str,
    enabled: bool,
    status: i32,
    from_jni: bool,
    applied: bool,
    base: usize,
    exec: usize,
    exec_len: usize,
    sites: usize,
    patches: &'a [ConcretePatch],
}

fn home_diag_token(value: &str) -> String {
    let mut out = String::new();
    for ch in value.chars() {
        if out.len() >= 32 {
            break;
        }
        if ch.is_ascii_alphanumeric() || ch == '_' || ch == '-' {
            out.push(ch);
        } else {
            out.push('_');
        }
    }
    if out.is_empty() {
        "unknown".to_string()
    } else {
        out
    }
}

/// 生成有界、逐行结构化的桌面补丁状态快照；所有字段均为内部状态或固定名称。
fn format_home_diagnostics(
    trigger: &str,
    now_ms: u128,
    pid: u32,
    failed_closed: bool,
    features: &[HomeFeatureDiag<'_>],
) -> String {
    let mut out = String::with_capacity(1024);
    out.push_str("# hyperrefine home native diagnostics v1\n");
    out.push_str(&format!(
        "trigger={} timestamp_ms={} pid={} failed_closed={}\n",
        home_diag_token(trigger),
        now_ms,
        pid,
        u8::from(failed_closed)
    ));
    for feature in features {
        let name = home_diag_token(feature.name);
        out.push_str(&format!(
            "feature={} enabled={} status={}({}) from_jni={} applied={} base=0x{:x} exec=0x{:x} exec_len=0x{:x} sites={} patches={}\n",
            name,
            u8::from(feature.enabled),
            feature.status,
            home_status_name(feature.status),
            u8::from(feature.from_jni),
            u8::from(feature.applied),
            feature.base,
            feature.exec,
            feature.exec_len,
            feature.sites,
            feature.patches.len()
        ));
        for (index, patch) in feature.patches.iter().enumerate() {
            out.push_str(&format!(
                "patch feature={} index={} addr=0x{:x} original=0x{:08x} replacement=0x{:08x}\n",
                name, index, patch.addr, patch.original, patch.replacement
            ));
        }
    }
    if out.len() > HOME_DIAG_MAX_BYTES {
        const TRUNCATED: &str = "truncated=1\n";
        let budget = HOME_DIAG_MAX_BYTES.saturating_sub(TRUNCATED.len());
        let mut cut = budget.min(out.len());
        while cut > 0 && !out.is_char_boundary(cut) {
            cut -= 1;
        }
        out.truncate(cut);
        out.push_str(TRUNCATED);
    }
    out
}

#[cfg(not(test))]
fn home_diagnostics_snapshot(trigger: &str) -> String {
    let now_ms = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|duration| duration.as_millis())
        .unwrap_or(0);
    let patches: Vec<Vec<ConcretePatch>> = (0..HOME_FEATURE_COUNT)
        .map(|feature| snapshot_feature_patches(&HOME_FEATURE_STATES[feature]))
        .collect();
    let features: Vec<HomeFeatureDiag<'_>> = (0..HOME_FEATURE_COUNT)
        .map(|feature| {
            let spec = &HOME_FEATURE_SPECS[feature];
            let state = &HOME_FEATURE_STATES[feature];
            HomeFeatureDiag {
                name: spec.name,
                enabled: state.enabled.load(Ordering::Acquire),
                status: state.status.load(Ordering::Acquire) as i32,
                from_jni: state.from_jni.load(Ordering::Acquire),
                applied: is_feature_applied(state),
                base: state.applied_base.load(Ordering::Acquire),
                exec: state.applied_exec.load(Ordering::Acquire),
                exec_len: state.applied_exec_len.load(Ordering::Acquire),
                sites: feature_applied_site_count(state),
                patches: &patches[feature],
            }
        })
        .collect();
    format_home_diagnostics(
        trigger,
        now_ms,
        std::process::id(),
        HOME_FAILED_CLOSED.load(Ordering::Acquire),
        &features,
    )
}

/// 固定路径、有界内容、先写临时文件再原子替换；失败返回原因且不影响补丁主流程。
fn atomic_write_home_diagnostics(
    path: &str,
    temp: &str,
    text: &str,
) -> Result<(), &'static str> {
    stage_home_diagnostics(temp, text)?;
    match std::fs::rename(temp, path) {
        Ok(()) => Ok(()),
        Err(_) => {
            let _ = std::fs::remove_file(temp);
            Err("rename_failed")
        }
    }
}

fn stage_home_diagnostics(temp: &str, text: &str) -> Result<(), &'static str> {
    if text.len() > HOME_DIAG_MAX_BYTES {
        return Err("oversize");
    }
    if std::fs::write(temp, text.as_bytes()).is_err() {
        let _ = std::fs::remove_file(temp);
        return Err("write_failed");
    }
    Ok(())
}

/// 新进程首次写入前先把上一进程快照轮换到独立文件，同一进程后续更新只覆盖当前快照。
/// 轮换前备份原上一份快照，替换当前快照失败时恢复当前与上一份快照并清理临时文件；
/// 任一步失败都保留已有两份快照且不影响补丁主流程。
fn write_home_diagnostics_for_process(
    pid: u32,
    last_pid: &AtomicU32,
    current_path: &str,
    temp_path: &str,
    previous_path: &str,
    backup_path: &str,
    text: &str,
) -> Result<(), &'static str> {
    write_home_diagnostics_with_rename(
        pid,
        last_pid,
        current_path,
        temp_path,
        previous_path,
        backup_path,
        text,
        |from, to| std::fs::rename(from, to),
    )
}

fn write_home_diagnostics_with_rename<R>(
    pid: u32,
    last_pid: &AtomicU32,
    current_path: &str,
    temp_path: &str,
    previous_path: &str,
    backup_path: &str,
    text: &str,
    mut rename: R,
) -> Result<(), &'static str>
where
    R: FnMut(&str, &str) -> std::io::Result<()>,
{
    if pid == 0 {
        return Err("invalid_pid");
    }
    if last_pid.load(Ordering::Acquire) == pid {
        return atomic_write_home_diagnostics(current_path, temp_path, text);
    }
    stage_home_diagnostics(temp_path, text)?;
    let has_previous = match std::fs::metadata(previous_path) {
        Ok(_) => true,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => false,
        Err(_) => {
            let _ = std::fs::remove_file(temp_path);
            return Err("rotate_failed");
        }
    };
    if has_previous {
        if std::fs::copy(previous_path, backup_path).is_err() {
            let _ = std::fs::remove_file(backup_path);
            let _ = std::fs::remove_file(temp_path);
            return Err("rotate_failed");
        }
    } else {
        let _ = std::fs::remove_file(backup_path);
    }
    let rotated_current = match rename(current_path, previous_path) {
        Ok(()) => true,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => false,
        Err(_) => {
            let _ = std::fs::remove_file(backup_path);
            let _ = std::fs::remove_file(temp_path);
            return Err("rotate_failed");
        }
    };
    if rename(temp_path, current_path).is_err() {
        let restored_current = if rotated_current {
            rename(previous_path, current_path).is_ok()
        } else {
            true
        };
        if restored_current {
            if has_previous && rotated_current {
                if rename(backup_path, previous_path).is_err()
                    && std::fs::copy(backup_path, previous_path).is_ok()
                {
                    let _ = std::fs::remove_file(backup_path);
                }
            } else {
                let _ = std::fs::remove_file(backup_path);
            }
        }
        let _ = std::fs::remove_file(temp_path);
        return Err("rename_failed");
    }
    let _ = std::fs::remove_file(backup_path);
    last_pid.store(pid, Ordering::Release);
    Ok(())
}

fn persist_home_diagnostics_with<F>(
    lock: &Mutex<()>,
    pid: u32,
    last_pid: &AtomicU32,
    current_path: &str,
    temp_path: &str,
    previous_path: &str,
    backup_path: &str,
    trigger: &str,
    snapshot: F,
) -> Result<(), &'static str>
where
    F: FnOnce(&str) -> String,
{
    let _guard = match lock.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    let text = snapshot(trigger);
    write_home_diagnostics_for_process(
        pid,
        last_pid,
        current_path,
        temp_path,
        previous_path,
        backup_path,
        &text,
    )
}

#[cfg(not(test))]
fn persist_home_diagnostics(trigger: &str) {
    let _ = std::fs::create_dir_all(HOME_DIAG_DIR);
    if let Err(reason) = persist_home_diagnostics_with(
        &HOME_DIAG_WRITE_LOCK,
        std::process::id(),
        &HOME_DIAG_LAST_PID,
        HOME_DIAG_PATH,
        HOME_DIAG_TMP_PATH,
        HOME_DIAG_PREV_PATH,
        HOME_DIAG_BACKUP_PATH,
        trigger,
        home_diagnostics_snapshot,
    ) {
        if !HOME_DIAG_WRITE_FAILED_LOGGED.swap(true, Ordering::AcqRel) {
            log(&format!(
                "home: diagnostics file write failed reason={reason} path={HOME_DIAG_PATH} previous={HOME_DIAG_PREV_PATH}"
            ));
        }
    }
}

#[cfg(test)]
fn persist_home_diagnostics(_trigger: &str) {}

#[cfg(test)]
fn start_home_watchdog() {}

#[cfg(not(test))]
fn start_home_watchdog() {
    if HOME_WATCHDOG_STARTED.swap(true, Ordering::AcqRel) {
        return;
    }
    if std::thread::Builder::new()
        .name("hyperrefine-home-watch".to_string())
        .spawn(run_home_watchdog)
        .is_err()
    {
        HOME_WATCHDOG_STARTED.store(false, Ordering::Release);
        log("home: failed to start watchdog thread");
        return;
    }
    log(&format!(
        "home: watchdog thread started tick_ms={HOME_TICK_INTERVAL_MS}"
    ));
}

#[cfg(not(test))]
fn run_home_watchdog() {
    let mut budget = HomeRepairBudget::new();
    let mut repair_pending = [false; HOME_FEATURE_COUNT];
    let mut budget_logged = [false; HOME_FEATURE_COUNT];
    loop {
        let generation = home_watchdog_generation();
        let monitor = {
            let _sync = lock_home_sync();
            if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
                unlock_home_pages();
                log("home: watchdog exiting after fail-closed");
                return;
            }
            IS_HOME_PROCESS.load(Ordering::Acquire) && any_home_feature_needs_monitor()
        };
        if !monitor {
            repair_pending = [false; HOME_FEATURE_COUNT];
            budget_logged = [false; HOME_FEATURE_COUNT];
            budget = HomeRepairBudget::new();
            wait_home_watchdog(generation, None);
            continue;
        }
        if wait_home_watchdog(
            generation,
            Some(std::time::Duration::from_millis(HOME_TICK_INTERVAL_MS)),
        ) {
            continue;
        }
        budget.advance_tick();
        let _sync = lock_home_sync();
        if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
            unlock_home_pages();
            log("home: watchdog exiting after fail-closed");
            return;
        }
        if !IS_HOME_PROCESS.load(Ordering::Acquire) {
            continue;
        }
        if !any_home_feature_needs_monitor() {
            repair_pending = [false; HOME_FEATURE_COUNT];
            budget_logged = [false; HOME_FEATURE_COUNT];
            continue;
        }
        let _home = lock_home_patch();
        for feature in 0..HOME_FEATURE_COUNT {
            if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
                break;
            }
            let spec = &HOME_FEATURE_SPECS[feature];
            let state = &HOME_FEATURE_STATES[feature];
            let enabled = state.enabled.load(Ordering::Acquire);
            let applied = is_feature_applied(state);
            if !home_watchdog_should_monitor(enabled, applied) {
                repair_pending[feature] = false;
                budget_logged[feature] = false;
                continue;
            }
            if enabled {
                if !applied {
                    if feature_status(feature) == HOME_STATUS_UNSUPPORTED {
                        let (base, exec, exec_len) = find_module(HOME_APP_LIB);
                        if base != 0
                            && exec != 0
                            && feature_unsupported_matches(state, base, exec, exec_len)
                        {
                            continue;
                        }
                        clear_feature_unsupported(state);
                        if base != 0 && exec != 0 {
                            log(&format!(
                                "home: feature={} libapp.so mapping changed; rescanning previously unsupported build",
                                spec.name
                            ));
                        }
                    }
                    if !budget.allows_write() {
                        if !budget_logged[feature] {
                            budget_logged[feature] = true;
                            log(&format!(
                                "home: feature={} apply retry delayed by repair budget ({} tick(s))",
                                spec.name,
                                budget.wait_ticks()
                            ));
                        }
                        continue;
                    }
                    let status = apply_home_feature_locked(feature);
                    if status == HOME_STATUS_PATCH_FAILED {
                        budget.record_failure();
                        repair_pending[feature] = false;
                        budget_logged[feature] = false;
                        log(&format!(
                            "home: feature={} apply failed; retry in {} tick(s)",
                            spec.name,
                            budget.wait_ticks()
                        ));
                    } else if status == HOME_STATUS_APPLIED {
                        repair_pending[feature] = false;
                        budget_logged[feature] = false;
                        persist_home_diagnostics("watchdog-apply");
                    }
                } else {
                    service_home_active_locked(
                        feature,
                        &mut budget,
                        &mut repair_pending[feature],
                        &mut budget_logged[feature],
                    );
                }
            } else if applied {
                if !budget.allows_write() {
                    if !budget_logged[feature] {
                        budget_logged[feature] = true;
                        log(&format!(
                            "home: feature={} restore retry delayed by repair budget ({} tick(s))",
                            spec.name,
                            budget.wait_ticks()
                        ));
                    }
                    continue;
                }
                let status = restore_home_feature_locked(feature);
                if status == HOME_STATUS_PATCH_FAILED {
                    budget.record_failure();
                    budget_logged[feature] = false;
                    log(&format!(
                        "home: feature={} restore failed; retry in {} tick(s)",
                        spec.name,
                        budget.wait_ticks()
                    ));
                } else {
                    repair_pending[feature] = false;
                    budget_logged[feature] = false;
                    persist_home_diagnostics("watchdog-restore");
                }
            } else {
                repair_pending[feature] = false;
                budget_logged[feature] = false;
            }
        }
    }
}

#[cfg(not(test))]
fn service_home_active_locked(
    feature: usize,
    budget: &mut HomeRepairBudget,
    repair_pending: &mut bool,
    budget_logged: &mut bool,
) {
    let spec = &HOME_FEATURE_SPECS[feature];
    let state = &HOME_FEATURE_STATES[feature];
    if !is_feature_applied(state) {
        *repair_pending = false;
        *budget_logged = false;
        return;
    }
    let patches = snapshot_feature_patches(state);
    let site_count = feature_applied_site_count(state);
    let spec_sites = spec.sites.len();
    if patches.is_empty()
        || spec_sites == 0
        || spec_sites > HOME_FEATURE_MAX_SITES
        || site_count != spec_sites
    {
        log(&format!(
            "home: feature={} applied state invalid; clearing stale state",
            spec.name
        ));
        clear_feature_applied_locked(feature);
        refresh_home_protection_locked();
        state
            .status
            .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
        persist_home_diagnostics("watchdog-invalid-state");
        return;
    }
    let stored_base = state.applied_base.load(Ordering::Acquire);
    let stored_exec = state.applied_exec.load(Ordering::Acquire);
    let stored_len = state.applied_exec_len.load(Ordering::Acquire);
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        log(&format!(
            "home: feature={} libapp.so unmapped while monitored; clearing cached patch state",
            spec.name
        ));
        clear_feature_applied_locked(feature);
        clear_feature_unsupported(state);
        refresh_home_protection_locked();
        *repair_pending = false;
        *budget_logged = false;
        state
            .status
            .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        persist_home_diagnostics("watchdog-unmapped");
        return;
    }
    if base != stored_base || exec != stored_exec || exec_len != stored_len {
        log(&format!(
            "home: feature={} libapp.so mapping changed; rescanning and applying",
            spec.name
        ));
        clear_feature_applied_locked(feature);
        clear_feature_unsupported(state);
        refresh_home_protection_locked();
        *repair_pending = false;
        persist_home_diagnostics("watchdog-remap-scan");
        if !budget.allows_write() {
            if !*budget_logged {
                *budget_logged = true;
                log(&format!(
                    "home: feature={} apply after remap delayed by repair budget ({} tick(s))",
                    spec.name,
                    budget.wait_ticks()
                ));
            }
            return;
        }
        let status = apply_home_feature_locked(feature);
        if status == HOME_STATUS_PATCH_FAILED {
            budget.record_failure();
            *budget_logged = false;
            log(&format!(
                "home: feature={} apply after remap failed; retry in {} tick(s)",
                spec.name,
                budget.wait_ticks()
            ));
        } else if status == HOME_STATUS_APPLIED {
            *budget_logged = false;
            persist_home_diagnostics("watchdog-remap-applied");
        }
        return;
    }
    match probe_concrete_outcome(&patches, exec, exec_len, &RealBackend) {
        Ok(ProbeOutcome::Applied) => {
            *repair_pending = false;
            *budget_logged = false;
            state
                .status
                .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
        }
        Ok(ProbeOutcome::Reverted) => {
            if !*repair_pending {
                *repair_pending = true;
                log(&format!(
                    "home: feature={} target instruction reverted while monitored; re-applying across {site_count} site(s)",
                    spec.name
                ));
            }
            if !budget.allows_write() {
                if !*budget_logged {
                    *budget_logged = true;
                    log(&format!(
                        "home: feature={} repair budget cooling down for {} tick(s)",
                        spec.name,
                        budget.wait_ticks()
                    ));
                }
                return;
            }
            let ok = rewrite_concrete_patches(
                spec.name,
                &patches,
                site_count,
                exec,
                exec_len,
                &RealBackend,
                true,
            );
            if ok {
                refresh_home_protection_locked();
                state
                    .status
                    .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                budget.record_repair();
                *repair_pending = false;
                *budget_logged = false;
                log(&format!(
                    "home: feature={} patch re-applied & verified across {site_count} site(s)",
                    spec.name
                ));
                persist_home_diagnostics("watchdog-repair");
            } else {
                let after_state = probe_concrete_outcome(&patches, exec, exec_len, &RealBackend)
                    .ok()
                    .map(ProbeOutcome::state);
                clear_feature_applied_locked(feature);
                refresh_home_protection_locked();
                budget.record_failure();
                *repair_pending = false;
                *budget_logged = false;
                if matches!(after_state, Some(PatchWordState::Reverted)) {
                    state
                        .status
                        .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                    log(&format!(
                        "home: feature={} re-apply failed; retry in {} tick(s)",
                        spec.name,
                        budget.wait_ticks()
                    ));
                    persist_home_diagnostics("watchdog-repair-failed");
                } else {
                    let detail = format!(
                        "feature={} sites={site_count} target state after failed re-apply is not confirmed original",
                        spec.name
                    );
                    mark_home_failed_closed(
                        "re-apply failed with uncertain target instruction",
                        Some(&detail),
                    );
                }
            }
        }
        Ok(outcome) => {
            let detail = format!(
                "feature={} sites={site_count} {}",
                spec.name,
                outcome.describe()
            );
            mark_home_failed_closed("mixed/unknown target instruction", Some(&detail));
        }
        Err(err) => {
            let (now_base, now_exec, now_len) = find_module(HOME_APP_LIB);
            if now_base == 0
                || now_exec == 0
                || now_base != base
                || now_exec != exec
                || now_len != exec_len
            {
                log(&format!(
                    "home: feature={} libapp.so changed during probe; clearing stale state",
                    spec.name
                ));
                clear_feature_applied_locked(feature);
                clear_feature_unsupported(state);
                refresh_home_protection_locked();
                *repair_pending = false;
                *budget_logged = false;
                state
                    .status
                    .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
                persist_home_diagnostics("watchdog-remapped");
                return;
            }
            let detail = format!(
                "feature={} sites={site_count} exec=0x{exec:x} len=0x{exec_len:x} {}",
                spec.name,
                err.describe()
            );
            mark_home_failed_closed("unreadable target instruction", Some(&detail));
        }
    }
}

/// 载入回调：按进程类型处理对应库与 AOT 补丁。
unsafe extern "C" fn on_module_loaded(name: *const c_char, handle: *mut c_void) {
    if name.is_null() || handle.is_null() {
        return;
    }
    // SAFETY: 调用方保证 `name` 为有效 NUL 结尾 C 字符串。
    let lib_name = unsafe { CStr::from_ptr(name) }.to_string_lossy();
    if IS_HOME_PROCESS.load(Ordering::Acquire) && library_path_matches(&lib_name, HOME_APP_LIB) {
        let _guard = lock_home_sync();
        if (0..HOME_FEATURE_COUNT).any(|feature| {
            !HOME_FEATURE_STATES[feature]
                .from_jni
                .load(Ordering::Acquire)
        }) {
            let _ = reload_home_native_config("on_module_loaded");
        }
        let world_enabled = HOME_FEATURE_STATES[HOME_FEATURE_WORLD]
            .enabled
            .load(Ordering::Acquire);
        let drawer_enabled = HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]
            .enabled
            .load(Ordering::Acquire);
        let report_enabled = HOME_FEATURE_STATES[HOME_FEATURE_REPORT]
            .enabled
            .load(Ordering::Acquire);
        log(&format!(
            "home: on_module_loaded library={lib_name}; config {HOME_CONFIG_KEY}={} {HOME_CONFIG_DRAWER_KEY}={} {HOME_CONFIG_REPORT_KEY}={}",
            u8::from(world_enabled),
            u8::from(drawer_enabled),
            u8::from(report_enabled)
        ));
        for feature in 0..HOME_FEATURE_COUNT {
            let spec = &HOME_FEATURE_SPECS[feature];
            let state = &HOME_FEATURE_STATES[feature];
            if state.enabled.load(Ordering::Acquire) {
                let status = apply_home_feature(feature);
                log(&format!(
                    "home: on_module_loaded feature={} apply status={} ({status})",
                    spec.name,
                    home_status_name(status)
                ));
            } else if is_feature_applied(state) {
                let status = restore_home_feature(feature);
                log(&format!(
                    "home: on_module_loaded feature={} restore status={} ({status})",
                    spec.name,
                    home_status_name(status)
                ));
            } else {
                state
                    .status
                    .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
            }
        }
        persist_home_diagnostics("on_module_loaded");
        notify_home_watchdog();
    }
}

/// JNI：由 `NativeHomeBridge` 在桌面进程读取开关后调用。
/// enabled=1 启用并立即尝试补丁；enabled=0 恢复原始指令。
/// 返回 HOME_STATUS_* 状态码（不再无条件返回成功）。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetHideWorldCirculate(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    if !is_process(HOME_PROCESS) {
        log("home: setHideWorldCirculate ignored (not com.miui.home)");
        return HOME_STATUS_NOT_PROCESS;
    }
    IS_HOME_PROCESS.store(true, Ordering::Release);
    let feature = HOME_FEATURE_WORLD;
    let spec = &HOME_FEATURE_SPECS[feature];
    let state = &HOME_FEATURE_STATES[feature];
    if enabled > 1 {
        let status = feature_status(feature);
        log(&format!(
            "home: JNI setHideWorldCirculate invalid value={enabled}; ignored, status={} ({status})",
            home_status_name(status)
        ));
        return status;
    }
    let _guard = lock_home_sync();
    state.from_jni.store(true, Ordering::Release);
    let desired = enabled != 0;
    state.enabled.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_feature(feature)
    } else {
        restore_home_feature(feature)
    };
    log(&format!(
        "home: JNI setHideWorldCirculate={desired} feature={} -> status={} ({status})",
        spec.name,
        home_status_name(status)
    ));
    persist_home_diagnostics("jni");
    notify_home_watchdog();
    status
}

/// JNI：查询当前桌面补丁真实状态（供 Java 侧有界重试与状态上报）。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetHideWorldCirculateStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    if !is_process(HOME_PROCESS) {
        return HOME_STATUS_NOT_PROCESS;
    }
    feature_status(HOME_FEATURE_WORLD)
}

/// JNI：无字模式时抽屉仍显示应用标题，enabled=1 启用并立即尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShowDrawerTitlesInNoWord(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    if !is_process(HOME_PROCESS) {
        log("home: setShowDrawerTitlesInNoWord ignored (not com.miui.home)");
        return HOME_STATUS_NOT_PROCESS;
    }
    IS_HOME_PROCESS.store(true, Ordering::Release);
    let feature = HOME_FEATURE_DRAWER;
    let spec = &HOME_FEATURE_SPECS[feature];
    let state = &HOME_FEATURE_STATES[feature];
    if enabled > 1 {
        let status = feature_status(feature);
        log(&format!(
            "home: JNI setShowDrawerTitlesInNoWord invalid value={enabled}; ignored, status={} ({status})",
            home_status_name(status)
        ));
        return status;
    }
    let _guard = lock_home_sync();
    state.from_jni.store(true, Ordering::Release);
    let desired = enabled != 0;
    state.enabled.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_feature(feature)
    } else {
        restore_home_feature(feature)
    };
    log(&format!(
        "home: JNI setShowDrawerTitlesInNoWord={desired} feature={} -> status={} ({status})",
        spec.name,
        home_status_name(status)
    ));
    persist_home_diagnostics("jni");
    notify_home_watchdog();
    status
}

/// JNI：查询当前无字模式抽屉标题补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShowDrawerTitlesInNoWordStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    if !is_process(HOME_PROCESS) {
        return HOME_STATUS_NOT_PROCESS;
    }
    feature_status(HOME_FEATURE_DRAWER)
}

/// JNI：隐藏部分应用卸载对话框中的举报入口，enabled=1 启用并立即尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetHideReportText(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    if !is_process(HOME_PROCESS) {
        log("home: setHideReportText ignored (not com.miui.home)");
        return HOME_STATUS_NOT_PROCESS;
    }
    IS_HOME_PROCESS.store(true, Ordering::Release);
    let feature = HOME_FEATURE_REPORT;
    let spec = &HOME_FEATURE_SPECS[feature];
    let state = &HOME_FEATURE_STATES[feature];
    if enabled > 1 {
        let status = feature_status(feature);
        log(&format!(
            "home: JNI setHideReportText invalid value={enabled}; ignored, status={} ({status})",
            home_status_name(status)
        ));
        return status;
    }
    let _guard = lock_home_sync();
    state.from_jni.store(true, Ordering::Release);
    let desired = enabled != 0;
    state.enabled.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_feature(feature)
    } else {
        restore_home_feature(feature)
    };
    log(&format!(
        "home: JNI setHideReportText={desired} feature={} -> status={} ({status})",
        spec.name,
        home_status_name(status)
    ));
    persist_home_diagnostics("jni");
    notify_home_watchdog();
    status
}

/// JNI：查询隐藏举报入口补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetHideReportTextStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    if !is_process(HOME_PROCESS) {
        return HOME_STATUS_NOT_PROCESS;
    }
    feature_status(HOME_FEATURE_REPORT)
}

/// 框架入口：与 libxposed 原生入口 `native_init` 一一对应（C ABI）。
#[no_mangle]
pub extern "C" fn native_init(entries: *const NativeAPIEntries) -> Option<NativeOnModuleLoaded> {
    if entries.is_null() {
        log("native_init: null entries; ignored");
        return None;
    }
    // SAFETY: 已检查非空；框架保证 `entries` 在本次调用期间有效。
    let entries = unsafe { &*entries };
    if let Some(hook) = entries.hook_func {
        HOOK.store(hook as *mut c_void, Ordering::Release);
    }
    if let Some(unhook) = entries.unhook_func {
        UNHOOK.store(unhook as *mut c_void, Ordering::Release);
    }
    if !is_process(HOME_PROCESS) {
        let name = process_name().unwrap_or_else(|| "<unreadable>".to_string());
        log(&format!("native_init: ignored process={name}"));
        return None;
    }
    IS_HOME_PROCESS.store(true, Ordering::Release);
    log(&format!(
        "native_init called (home), api version={} hook={} unhook={}",
        entries.version,
        entries.hook_func.is_some(),
        entries.unhook_func.is_some()
    ));
    install_madvise_hook();
    // 纯原生桌面（无 classes.dex）不会运行 Java 入口：这里直接读取 App 写入的配置文件。
    // 有 Java 入口时之后仍可通过 JNI 显式覆盖并触发恢复。
    {
        let _guard = lock_home_sync();
        if (0..HOME_FEATURE_COUNT).any(|feature| {
            !HOME_FEATURE_STATES[feature]
                .from_jni
                .load(Ordering::Acquire)
        }) {
            let _ = reload_home_native_config("native_init");
        }
        let world_enabled = HOME_FEATURE_STATES[HOME_FEATURE_WORLD]
            .enabled
            .load(Ordering::Acquire);
        let drawer_enabled = HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]
            .enabled
            .load(Ordering::Acquire);
        let report_enabled = HOME_FEATURE_STATES[HOME_FEATURE_REPORT]
            .enabled
            .load(Ordering::Acquire);
        let all_from_jni = HOME_FEATURE_STATES
            .iter()
            .all(|state| state.from_jni.load(Ordering::Acquire));
        let any_from_jni = HOME_FEATURE_STATES
            .iter()
            .any(|state| state.from_jni.load(Ordering::Acquire));
        let source = if all_from_jni {
            "jni"
        } else if any_from_jni {
            "mixed"
        } else {
            "native_config"
        };
        log(&format!(
            "home: native_init config source={source} {HOME_CONFIG_KEY}={} {HOME_CONFIG_DRAWER_KEY}={} {HOME_CONFIG_REPORT_KEY}={}",
            u8::from(world_enabled),
            u8::from(drawer_enabled),
            u8::from(report_enabled)
        ));
        let mut any_enabled_or_applied = false;
        for feature in 0..HOME_FEATURE_COUNT {
            let spec = &HOME_FEATURE_SPECS[feature];
            let state = &HOME_FEATURE_STATES[feature];
            if state.enabled.load(Ordering::Acquire) {
                any_enabled_or_applied = true;
                let status = apply_home_feature(feature);
                log(&format!(
                    "home: native_init feature={} apply status={} ({status})",
                    spec.name,
                    home_status_name(status)
                ));
            } else if is_feature_applied(state) {
                any_enabled_or_applied = true;
                let status = restore_home_feature(feature);
                log(&format!(
                    "home: native_init feature={} restore status={} ({status})",
                    spec.name,
                    home_status_name(status)
                ));
            } else {
                state
                    .status
                    .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
            }
        }
        if !any_enabled_or_applied {
            log("home: native_init config disabled; no patch attempted");
        }
        persist_home_diagnostics("native_init");
    }
    start_home_config_watcher();
    start_home_watchdog();
    Some(on_module_loaded)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;
    use std::sync::atomic::AtomicUsize;
    use std::sync::{Arc, Barrier};
    use std::thread;

    const RX: c_int = PROT_READ | PROT_EXEC;
    const PAGE: usize = 64;

    #[repr(C, align(64))]
    struct AlignedMemory([u32; 32]);

    impl AlignedMemory {
        fn new() -> Box<Self> {
            Box::new(Self([0; 32]))
        }
    }

    #[repr(C, align(4096))]
    struct PageAlignedMemory([u32; 2048]);

    impl PageAlignedMemory {
        fn new() -> Box<Self> {
            Box::new(Self([0; 2048]))
        }
    }

    #[repr(C, align(16384))]
    struct WidePageMemory([u32; 8192]);

    impl WidePageMemory {
        fn new() -> Box<Self> {
            Box::new(Self([0; 8192]))
        }
    }

    struct FakeBackendState {
        region_start: usize,
        region_end: usize,
        page_prot: HashMap<usize, c_int>,
        mprotect_results: Vec<c_int>,
        mprotect_calls: Vec<(usize, usize, c_int)>,
        write_calls: Vec<(usize, u32)>,
        flush_calls: Vec<(usize, usize)>,
        logs: Vec<String>,
    }

    struct FakeBackend {
        page_size: usize,
        state: Mutex<FakeBackendState>,
    }

    impl FakeBackend {
        fn new(page_size: usize, base: usize, mem_len: usize, results: Vec<c_int>) -> Self {
            let region_start = base & !(page_size - 1);
            let region_end = (base + mem_len + page_size - 1) & !(page_size - 1);
            Self {
                page_size,
                state: Mutex::new(FakeBackendState {
                    region_start,
                    region_end,
                    page_prot: HashMap::new(),
                    mprotect_results: results,
                    mprotect_calls: Vec::new(),
                    write_calls: Vec::new(),
                    flush_calls: Vec::new(),
                    logs: Vec::new(),
                }),
            }
        }

        fn with_state<R>(&self, f: impl FnOnce(&FakeBackendState) -> R) -> R {
            let state = self.state.lock().unwrap();
            f(&state)
        }
    }

    impl PatchBackend for FakeBackend {
        fn page_size(&self) -> usize {
            self.page_size
        }

        fn mapping(&self, addr: usize) -> Option<MappingInfo> {
            let st = self.state.lock().unwrap();
            if addr < st.region_start || addr >= st.region_end {
                return None;
            }
            let page_start = addr & !(self.page_size - 1);
            let prot = st.page_prot.get(&page_start).copied().unwrap_or(RX);
            Some(MappingInfo {
                start: page_start,
                end: page_start + self.page_size,
                prot,
            })
        }

        fn mprotect(&self, addr: usize, len: usize, prot: c_int) -> c_int {
            let mut st = self.state.lock().unwrap();
            st.mprotect_calls.push((addr, len, prot));
            let rc = if st.mprotect_results.is_empty() {
                0
            } else {
                st.mprotect_results.remove(0)
            };
            if rc != 0 {
                return rc;
            }
            if addr % self.page_size != 0 || len == 0 || len % self.page_size != 0 {
                return -1;
            }
            let mut offset = 0;
            while offset < len {
                st.page_prot.insert(addr + offset, prot);
                offset += self.page_size;
            }
            0
        }

        fn read_u32(&self, addr: usize) -> Option<u32> {
            let st = self.state.lock().unwrap();
            if addr < st.region_start || addr >= st.region_end || addr & 3 != 0 {
                return None;
            }
            let end = addr.checked_add(4)?;
            if end > st.region_end {
                return None;
            }
            let page_start = addr & !(self.page_size - 1);
            let page_end = page_start.checked_add(self.page_size)?;
            if end > page_end {
                return None;
            }
            let prot = st.page_prot.get(&page_start).copied().unwrap_or(RX);
            if prot & PROT_READ == 0 {
                return None;
            }
            drop(st);
            // SAFETY: 已确认地址落在测试内存区域内且页面可读对齐。
            Some(unsafe { core::ptr::read_volatile(addr as *const u32) })
        }

        fn read_byte(&self, addr: usize) -> u8 {
            // SAFETY: 调用方（扫描器）已确认地址位于可读映射范围内。
            unsafe { core::ptr::read_volatile(addr as *const u8) }
        }

        fn write_u32(&self, addr: usize, value: u32) {
            let page_start = addr & !(self.page_size - 1);
            {
                let mut st = self.state.lock().unwrap();
                let prot = st.page_prot.get(&page_start).copied().unwrap_or(RX);
                assert!(
                    prot & PROT_WRITE != 0,
                    "write to non-writable page 0x{page_start:x} (prot={prot})"
                );
                st.write_calls.push((addr, value));
            }
            // SAFETY: 已确认目标页临时可写，地址在测试内存区域内。
            unsafe { core::ptr::write_volatile(addr as *mut u32, value) };
        }

        fn flush_icache(&self, begin: usize, end: usize) {
            self.state.lock().unwrap().flush_calls.push((begin, end));
        }

        fn log(&self, msg: &str) {
            self.state.lock().unwrap().logs.push(msg.to_string());
        }
    }

    fn write_word(addr: usize, value: u32) {
        // SAFETY: 仅用于写入测试分配的页对齐内存缓冲区。
        unsafe { core::ptr::write_volatile(addr as *mut u32, value) };
    }

    fn read_word(addr: usize) -> u32 {
        // SAFETY: 仅用于读取测试分配的页对齐内存缓冲区。
        unsafe { core::ptr::read_volatile(addr as *const u32) }
    }

    fn new_local_state() -> (Mutex<()>, [AtomicBool; 3]) {
        (
            Mutex::new(()),
            [
                AtomicBool::new(false),
                AtomicBool::new(false),
                AtomicBool::new(false),
            ],
        )
    }

    const WORLD_WORDS: [u32; 29] = [
        0xa9bf79fd,
        0xaa0f03fd,
        0x97d8688c,
        0x372001e0,
        0xf9403f41,
        0xf95e5c21,
        0x37200101,
        0xf9403f41,
        0xf95e6421,
        0x372000a1,
        0xf9403f41,
        0xf95e6821,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0xf9403f41,
        0xf95e6421,
        0x372000a1,
        0xf9403f41,
        0xf95e6821,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
    ];
    const WORLD_WORDS_1029: [u32; 29] = [
        0xa9bf79fd,
        0xaa0f03fd,
        0x97d8658f,
        0x372001e0,
        0xf9403f41,
        0xf95e5c21,
        0x37200101,
        0xf9403f41,
        0xf95e6421,
        0x372000a1,
        0xf9403f41,
        0xf95e6821,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0xf9403f41,
        0xf95e6421,
        0x372000a1,
        0xf9403f41,
        0xf95e6821,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
    ];
    const WORLD_WORDS_8244: [u32; 29] = [
        0xa9bf79fd,
        0xaa0f03fd,
        0x97e09f95,
        0x372001e0,
        0xf9403f41,
        0xf959e421,
        0x37200101,
        0xf9403f41,
        0xf959ec21,
        0x372000a1,
        0xf9403f41,
        0xf959f021,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0xf9403f41,
        0xf959ec21,
        0x372000a1,
        0xf9403f41,
        0xf959f021,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
    ];
    const WORLD_WORDS_308: [u32; 29] = [
        0xa9bf79fd,
        0xaa0f03fd,
        0x97de1959,
        0x372001e0,
        0xf9403f41,
        0xf95aac21,
        0x37200101,
        0xf9403f41,
        0xf95ab421,
        0x372000a1,
        0xf9403f41,
        0xf95ab821,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0xf9403f41,
        0xf95ab421,
        0x372000a1,
        0xf9403f41,
        0xf95ab821,
        0xaa0103e0,
        0x14000002,
        0x9100c2c0,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
    ];
    const DRAWER_TOP_WORDS: [u32; 20] = [
        0xaa0103e0,
        0xaa0203e1,
        0xf81f83a2,
        0x940fd00b,
        0x362000a0,
        0x6e201c00,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0xf85f83a0,
        0xb84ff001,
        0x8b1c8021,
        0xf9402370,
        0x6b10003f,
        0x540004a0,
        0x372000a1,
        0x6e201c00,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
    ];
    const DRAWER_TOP_WORDS_1029: [u32; 20] = [
        0xaa0103e0,
        0xaa0203e1,
        0xf81f83a2,
        0x940fd01d,
        0x362000a0,
        0x6e201c00,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0xf85f83a0,
        0xb84ff001,
        0x8b1c8021,
        0xf9402370,
        0x6b10003f,
        0x54000440,
        0x372000a1,
        0x6e201c00,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
    ];
    const DRAWER_TOP_WORDS_8244: [u32; 20] = [
        0xaa0103e0,
        0xaa0203e1,
        0xf81f83a2,
        0x940e5396,
        0x362000a0,
        0x6e201c00,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0xf85f83a0,
        0xb84ef001,
        0x8b1c8021,
        0xf9402370,
        0x6b10003f,
        0x540004a0,
        0x372000a1,
        0x6e201c00,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
    ];
    const DRAWER_EARLY_WORDS: [u32; 21] = [
        0xaa0203e0,
        0xf81f03a2,
        0xaa0103e2,
        0xf81f83a1,
        0xaa0303e1,
        0x4ea01c01,
        0xf81e83a3,
        0xfc1a03a0,
        0xd2800021,
        0x941ff165,
        0xaa0003e2,
        0xf85e83a0,
        0xf81e03a2,
        0xb800f040,
        0xb84ff001,
        0x8b1c8021,
        0xf9402370,
        0x6b10003f,
        0x540036e0,
        0x362000e1,
        0xaa0003e1,
    ];
    const DRAWER_EARLY_WORDS_1029: [u32; 21] = [
        0xaa0203e0,
        0xf81f03a2,
        0xaa0103e2,
        0xf81f83a1,
        0xaa0303e1,
        0x4ea01c01,
        0xf81e83a3,
        0xfc1a03a0,
        0xd2800021,
        0x941ff0be,
        0xaa0003e2,
        0xf85e83a0,
        0xf81e03a2,
        0xb800f040,
        0xb84ff001,
        0x8b1c8021,
        0xf9402370,
        0x6b10003f,
        0x540036e0,
        0x36200141,
        0xaa0003e1,
    ];
    const DRAWER_EARLY_WORDS_8244: [u32; 21] = [
        0xaa0203e0,
        0xf81f03a2,
        0xaa0103e2,
        0xf81f83a1,
        0xaa0303e1,
        0x4ea01c01,
        0xf81e83a3,
        0xfc1b03a0,
        0xd2800021,
        0x941ca170,
        0xaa0003e2,
        0xf85e83a0,
        0xf81e03a2,
        0xb800f040,
        0xb84ef001,
        0x8b1c8021,
        0xf9402370,
        0x6b10003f,
        0x54003340,
        0x362000e1,
        0xaa0003e1,
    ];
    const DRAWER_CONFIG_WORDS: [u32; 9] = [
        0xf85f83a0,
        0xfc1983a0,
        0xb8417001,
        0x8b1c8021,
        0xb840b022,
        0x8b1c8042,
        0x372000a2,
        0xb8407022,
        0x8b1c8042,
    ];
    const DRAWER_CONFIG_WORDS_8244: [u32; 9] = [
        0xf85f83a0,
        0xfc1a83a0,
        0xb8417001,
        0x8b1c8021,
        0xb840b022,
        0x8b1c8042,
        0x372000a2,
        0xb8407022,
        0x8b1c8042,
    ];
    const DRAWER_THIRD_WORDS: [u32; 6] = [
        0xd27c0020,
        0xf85f03a1,
        0xf81f83a0,
        0x97ce9037,
        0xf81f03a0,
        0x94150dff,
    ];
    const DRAWER_THIRD_WORDS_1029: [u32; 6] = [
        0xd27c0020,
        0xf85f03a1,
        0xf81f83a0,
        0x97ce8497,
        0xf81f03a0,
        0x94150ec6,
    ];
    const DRAWER_THIRD_WORDS_8244: [u32; 6] = [
        0xd27c0020,
        0xf85f03a1,
        0xf81f83a0,
        0x97d1a862,
        0xf81f03a0,
        0x94121f84,
    ];
    const REPORT_WORDS: [u32; 35] = [
        0xa9bf79fd,
        0xaa0f03fd,
        0xd10041ef,
        0xb840b040,
        0x93417c01,
        0xb4000061,
        0xf100043f,
        0x5400006d,
        0x910082c1,
        0x14000015,
        0xaa0103e0,
        0xd2800001,
        0xeb00003f,
        0x540002a2,
        0xb840f040,
        0x8b1c8000,
        0xb840f001,
        0x8b1c8021,
        0xb84c7020,
        0x8b1c8000,
        0xf85ff001,
        0xd34c7c21,
        0x9140b770,
        0xf9462210,
        0xa90001f0,
        0xaa0103e0,
        0xaa0003fe,
        0xf87e7abe,
        0xd63f03c0,
        0xaa0003e1,
        0xd27c0020,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0x941e3ae6,
    ];
    const REPORT_WORDS_308: [u32; 35] = [
        0xa9bf79fd,
        0xaa0f03fd,
        0xd10041ef,
        0xb840b040,
        0x93417c01,
        0xb4000061,
        0xf100043f,
        0x5400006d,
        0x910082c1,
        0x14000015,
        0xaa0103e0,
        0xd2800001,
        0xeb00003f,
        0x540002a2,
        0xb840f040,
        0x8b1c8000,
        0xb840f001,
        0x8b1c8021,
        0xb84c7020,
        0x8b1c8000,
        0xf85ff001,
        0xd34c7c21,
        0x91409f70,
        0xf9474e10,
        0xa90001f0,
        0xaa0103e0,
        0xaa0003fe,
        0xf87e7abe,
        0xd63f03c0,
        0xaa0003e1,
        0xd27c0020,
        0xaa1d03ef,
        0xa8c179fd,
        0xd65f03c0,
        0x941cc31d,
    ];

    fn stamp_words(hit: usize, words: &[u32]) {
        for (i, word) in words.iter().enumerate() {
            write_word(hit + i * 4, *word);
        }
    }

    fn words_of(bytes: &[u8]) -> Vec<u32> {
        bytes
            .chunks_exact(4)
            .map(|chunk| u32::from_le_bytes(chunk.try_into().unwrap()))
            .collect()
    }

    fn template_matches_words(sig: &AotSignature, words: &[u32]) -> bool {
        let sig_words = words_of(sig.bytes);
        let mask_words = words_of(sig.mask);
        words.len() == sig_words.len()
            && words.iter().enumerate().all(|(i, word)| {
                *word & mask_words[i] == sig_words[i] & mask_words[i]
            })
    }

    fn two_word_concrete_patches(base: usize) -> Vec<ConcretePatch> {
        vec![
            ConcretePatch {
                addr: base,
                original: 0xa9bf79fd,
                replacement: 0x9100c2c0,
            },
            ConcretePatch {
                addr: base + 4,
                original: 0xaa0f03fd,
                replacement: 0xd65f03c0,
            },
        ]
    }

    fn concrete_world_primary(base: usize) -> Vec<ConcretePatch> {
        vec![ConcretePatch {
            addr: base + 12,
            original: 0x372001e0,
            replacement: 0x1400000b,
        }]
    }

    fn concrete_report_primary(base: usize) -> Vec<ConcretePatch> {
        vec![ConcretePatch {
            addr: base + 120,
            original: 0xd27c0020,
            replacement: 0x9100c2c0,
        }]
    }

    #[test]
    fn preflight_mismatch_aborts_without_any_write() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        write_word(base + 12, 0xdead_beef);
        let backend = FakeBackend::new(PAGE, base, 128, vec![]);
        let plan = select_signature_plan(sig, base, PAGE).unwrap();
        let site = TemplateSite {
            sig,
            hit: base,
            plan,
        };

        assert!(apply_template_sites("world_circulate", &[site], base, 128, &backend).is_none());

        assert_eq!(read_word(base + 12), 0xdead_beef);
        assert_eq!(read_word(base + 56), WORLD_WORDS[14]);
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("validation failed")));
        });
    }

    #[test]
    fn preflight_out_of_exec_aborts_without_any_write() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        let backend = FakeBackend::new(PAGE, base, 128, vec![]);
        let plan = select_signature_plan(sig, base, PAGE).unwrap();
        let site = TemplateSite {
            sig,
            hit: base,
            plan,
        };

        assert!(apply_template_sites("world_circulate", &[site], base, 12, &backend).is_none());

        assert_eq!(read_word(base + 12), WORLD_WORDS[3]);
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("outside exec")));
        });
    }

    #[test]
    fn failure_is_not_marked_applied_and_retry_succeeds() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let mut resolved = 0usize;

        write_word(base + 12, 0);
        let first = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_WORLD_TEMPLATE_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 8192))
            },
            &backend,
        );
        assert!(!first);
        assert_eq!(resolved, 1);
        assert!(!flags[HOME_AOT_WORLD_TEMPLATE_INDEX].load(Ordering::Acquire));
        assert_eq!(read_word(base + 12), 0);
        assert_eq!(read_word(base + 56), WORLD_WORDS[14]);

        write_word(base + 12, WORLD_WORDS[3]);
        let second = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_WORLD_TEMPLATE_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 8192))
            },
            &backend,
        );
        assert!(second);
        assert_eq!(resolved, 2);
        assert!(flags[HOME_AOT_WORLD_TEMPLATE_INDEX].load(Ordering::Acquire));
        assert_eq!(read_word(base + 12), 0x1400000b);
        assert_eq!(read_word(base + 56), WORLD_WORDS[14]);
    }

    #[test]
    fn signature_plan_prefers_primary_and_selects_fallback_on_page_tail() {
        let world = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        assert_eq!(world.patches.len(), 1);
        let mem = PageAlignedMemory::new();
        let page = mem.0.as_ptr() as usize;
        let world_plan = select_signature_plan(world, page + 0xffc, 4096).unwrap();
        assert!(!world_plan.fallback);
        assert_eq!(world_plan.patches.len(), 1);
        assert_eq!(world_plan.patches[0].offset, 12);
        assert_eq!(world_plan.patches[0].derive, PatchDerive::BranchToOffset {
            target_offset: 0x38,
        });

        let primary_patches: &'static [AotPatch] = &[
            AotPatch {
                offset: 0,
                expected: 0xa9bf79fd,
                expected_mask: PATCH_MASK_EXACT,
                replacement: 0x9100c2c0,
                derive: PatchDerive::Fixed,
            },
            AotPatch {
                offset: 4,
                expected: 0xaa0f03fd,
                expected_mask: PATCH_MASK_EXACT,
                replacement: 0xd65f03c0,
                derive: PatchDerive::Fixed,
            },
        ];
        let fallback_patches: &'static [AotPatch] = &[AotPatch {
            offset: 12,
            expected: 0x372001e0,
            expected_mask: PATCH_MASK_EXACT,
            replacement: 0x1400000b,
            derive: PatchDerive::Fixed,
        }];
        let with_fallback = AotSignature {
            name: "test-with-fallback",
            module: HOME_APP_LIB,
            bytes: &[0u8; 16],
            mask: &[0xffu8; 16],
            patches: primary_patches,
            fallback_patches,
            validation_only: false,
        };
        let tail = page + 0xffc;
        assert!(!patches_fit_single_page(tail, 4096, with_fallback.patches));
        assert!(patches_fit_single_page(
            tail,
            4096,
            with_fallback.fallback_patches
        ));
        let fallback = select_signature_plan(&with_fallback, tail, 4096).unwrap();
        assert!(fallback.fallback);
        assert_eq!(fallback.patches.len(), 1);
        assert_eq!(fallback.patches[0].offset, 12);

        let custom = AotSignature {
            name: "test-no-fallback",
            module: HOME_APP_LIB,
            bytes: &[0u8; 16],
            mask: &[0xffu8; 16],
            patches: primary_patches,
            fallback_patches: &[],
            validation_only: false,
        };
        assert!(select_signature_plan(&custom, tail, 4096).is_none());
        assert!(select_signature_plan(&custom, page, 4096).is_some());
    }

    #[test]
    fn forced_cross_page_plan_is_rejected_without_any_write() {
        let cross_page_patches: &'static [AotPatch] = &[
            AotPatch {
                offset: 0,
                expected: 0x04030201,
                expected_mask: PATCH_MASK_EXACT,
                replacement: 0x00000001,
                derive: PatchDerive::Fixed,
            },
            AotPatch {
                offset: 4,
                expected: 0x08070605,
                expected_mask: PATCH_MASK_EXACT,
                replacement: 0x00000002,
                derive: PatchDerive::Fixed,
            },
        ];
        let sig = AotSignature {
            name: "test-cross-page",
            module: HOME_APP_LIB,
            bytes: &[1, 2, 3, 4, 5, 6, 7, 8],
            mask: &[0xff; 8],
            patches: cross_page_patches,
            fallback_patches: &[],
            validation_only: false,
        };
        let mem = PageAlignedMemory::new();
        let page = mem.0.as_ptr() as usize;
        let hit = page + 0xffc;
        write_word(hit, 0x04030201);
        write_word(hit + 4, 0x08070605);
        let backend = FakeBackend::new(4096, page, 8192, vec![]);
        let forced = SelectedPlan {
            patches: sig.patches,
            fallback: false,
        };

        assert!(resolve_template_site(
            "test_feature",
            &sig,
            hit,
            forced,
            page,
            8192,
            &backend
        )
        .is_none());

        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert!(
                st.logs.iter().any(|l| l.contains("cross-page")),
                "logs={:?}",
                st.logs
            );
        });
    }

    #[test]
    fn home_world_single_word_patch_applies_and_restores_on_page_tail() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        for page_size in [4096usize, 16384usize] {
            let mem = WidePageMemory::new();
            let page = mem.0.as_ptr() as usize;
            assert_eq!(page & (page_size - 1), 0);
            let hit = page + page_size - 4;
            stamp_words(hit, &WORLD_WORDS);
            let patch_addr = hit + 12;
            assert_eq!(patch_addr & (page_size - 1), 8);
            assert_eq!(WORLD_WORDS[3], 0x372001e0);

            let (lock, flags) = new_local_state();
            let backend = FakeBackend::new(page_size, page, page_size * 2, vec![]);
            let applied = execute_aot_signature_with(
                &lock,
                &flags,
                HOME_AOT_WORLD_TEMPLATE_INDEX,
                sig,
                || Some((hit as *mut u8, page, page_size * 2)),
                &backend,
            );
            assert!(applied, "page_size=0x{page_size:x}");
            assert!(flags[HOME_AOT_WORLD_TEMPLATE_INDEX].load(Ordering::Acquire));
            for (i, original) in WORLD_WORDS.iter().enumerate() {
                let expected = if i == 3 { 0x1400000b } else { *original };
                assert_eq!(read_word(hit + i * 4), expected);
            }
            backend.with_state(|st| {
                assert_eq!(st.mprotect_calls.len(), 2);
                assert_eq!(
                    st.mprotect_calls[0],
                    (page + page_size, page_size, RX | PROT_WRITE)
                );
                assert_eq!(st.mprotect_calls[1], (page + page_size, page_size, RX));
                assert_eq!(st.write_calls, vec![(patch_addr, 0x1400000b)]);
                assert_eq!(st.flush_calls, vec![(patch_addr, patch_addr + 4)]);
                assert!(!st.logs.iter().any(|l| l.contains("cross-page")));
            });

            let concrete = vec![ConcretePatch {
                addr: patch_addr,
                original: WORLD_WORDS[3],
                replacement: 0x1400000b,
            }];
            assert!(rewrite_concrete_patches(
                "world_circulate",
                &concrete,
                1,
                page,
                page_size * 2,
                &backend,
                false
            ));
            for (i, original) in WORLD_WORDS.iter().enumerate() {
                assert_eq!(read_word(hit + i * 4), *original);
            }
            backend.with_state(|st| {
                assert_eq!(st.mprotect_calls.len(), 4);
                assert_eq!(
                    st.mprotect_calls[2],
                    (page + page_size, page_size, RX | PROT_WRITE)
                );
                assert_eq!(st.mprotect_calls[3], (page + page_size, page_size, RX));
                let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
                assert_eq!(values, vec![0x1400000b, WORLD_WORDS[3]]);
            });
        }
    }

    #[test]
    fn home_template_masks_match_known_build_windows_and_volatile_fields() {
        let world = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        for words in [
            &WORLD_WORDS,
            &WORLD_WORDS_1029,
            &WORLD_WORDS_8244,
            &WORLD_WORDS_308,
        ] {
            assert!(template_matches_words(world, words));
        }
        let mut world_volatile = WORLD_WORDS;
        world_volatile[2] ^= 0x03ff_ffff;
        for &idx in &[5usize, 8, 11, 19, 22] {
            world_volatile[idx] ^= 0x003f_fc00;
        }
        assert!(template_matches_words(world, &world_volatile));
        let mut world_bad = WORLD_WORDS;
        world_bad[2] ^= 0x0400_0000;
        assert!(!template_matches_words(world, &world_bad));
        let mut world_bad_rt = WORLD_WORDS;
        world_bad_rt[5] ^= 0x1;
        assert!(!template_matches_words(world, &world_bad_rt));
        let mut world_bad_fixed = WORLD_WORDS;
        world_bad_fixed[0] ^= 0x1;
        assert!(!template_matches_words(world, &world_bad_fixed));
        let mut world_bad_false_path = WORLD_WORDS;
        world_bad_false_path[14] ^= 0x1;
        assert!(!template_matches_words(world, &world_bad_false_path));
        let mut world_bad_layout = WORLD_WORDS;
        world_bad_layout[3] ^= 0x20;
        assert!(!template_matches_words(world, &world_bad_layout));

        let top = &AOT_SIGNATURES[HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX];
        for words in [
            &DRAWER_TOP_WORDS,
            &DRAWER_TOP_WORDS_1029,
            &DRAWER_TOP_WORDS_8244,
        ] {
            assert!(template_matches_words(top, words));
        }
        let mut top_volatile = DRAWER_TOP_WORDS;
        top_volatile[3] ^= 0x03ff_ffff;
        top_volatile[4] ^= 0x0007_ffe0;
        top_volatile[10] ^= 0x001f_f000;
        top_volatile[14] ^= 0x00ff_ffe0;
        top_volatile[15] ^= 0x0007_ffe0;
        assert!(template_matches_words(top, &top_volatile));
        let mut top_bad_cond = DRAWER_TOP_WORDS;
        top_bad_cond[14] ^= 0x1;
        assert!(!template_matches_words(top, &top_bad_cond));
        let mut top_bad_bit = DRAWER_TOP_WORDS;
        top_bad_bit[4] ^= 0x0008_0000;
        assert!(!template_matches_words(top, &top_bad_bit));
        let mut top_bad_bl = DRAWER_TOP_WORDS;
        top_bad_bl[3] ^= 0x0400_0000;
        assert!(!template_matches_words(top, &top_bad_bl));
        let mut top_bad_offset = DRAWER_TOP_WORDS;
        top_bad_offset[10] ^= 0x0020_0000;
        assert!(!template_matches_words(top, &top_bad_offset));
        let mut top_bad_fixed = DRAWER_TOP_WORDS;
        top_bad_fixed[0] ^= 0x1;
        assert!(!template_matches_words(top, &top_bad_fixed));

        let early = &AOT_SIGNATURES[HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX];
        for words in [
            &DRAWER_EARLY_WORDS,
            &DRAWER_EARLY_WORDS_1029,
            &DRAWER_EARLY_WORDS_8244,
        ] {
            assert!(template_matches_words(early, words));
        }
        let mut early_volatile = DRAWER_EARLY_WORDS;
        early_volatile[7] ^= 0x001f_f000;
        early_volatile[9] ^= 0x03ff_ffff;
        early_volatile[14] ^= 0x001f_f000;
        early_volatile[18] ^= 0x00ff_ffe0;
        early_volatile[19] ^= 0x0007_ffe0;
        assert!(template_matches_words(early, &early_volatile));
        let mut early_bad_cond = DRAWER_EARLY_WORDS;
        early_bad_cond[18] ^= 0x1;
        assert!(!template_matches_words(early, &early_bad_cond));
        let mut early_bad_rt = DRAWER_EARLY_WORDS;
        early_bad_rt[19] ^= 0x1;
        assert!(!template_matches_words(early, &early_bad_rt));
        let mut early_bad_bl = DRAWER_EARLY_WORDS;
        early_bad_bl[9] ^= 0x0400_0000;
        assert!(!template_matches_words(early, &early_bad_bl));
        let mut early_bad_offset = DRAWER_EARLY_WORDS;
        early_bad_offset[7] ^= 0x0020_0000;
        assert!(!template_matches_words(early, &early_bad_offset));
        let mut early_bad_fixed = DRAWER_EARLY_WORDS;
        early_bad_fixed[0] ^= 0x1;
        assert!(!template_matches_words(early, &early_bad_fixed));

        let config = &AOT_SIGNATURES[HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX];
        for words in [&DRAWER_CONFIG_WORDS, &DRAWER_CONFIG_WORDS_8244] {
            assert!(template_matches_words(config, words));
        }
        let mut config_volatile = DRAWER_CONFIG_WORDS;
        config_volatile[1] ^= 0x001f_f000;
        config_volatile[6] ^= 0x0007_ffe0;
        assert!(template_matches_words(config, &config_volatile));
        let mut config_bad_offset = DRAWER_CONFIG_WORDS;
        config_bad_offset[1] ^= 0x0020_0000;
        assert!(!template_matches_words(config, &config_bad_offset));
        let mut config_bad_bit = DRAWER_CONFIG_WORDS;
        config_bad_bit[6] ^= 0x0008_0000;
        assert!(!template_matches_words(config, &config_bad_bit));
        let mut config_bad_fixed = DRAWER_CONFIG_WORDS;
        config_bad_fixed[0] ^= 0x1;
        assert!(!template_matches_words(config, &config_bad_fixed));

        let third = &AOT_SIGNATURES[HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX];
        for words in [
            &DRAWER_THIRD_WORDS,
            &DRAWER_THIRD_WORDS_1029,
            &DRAWER_THIRD_WORDS_8244,
        ] {
            assert!(template_matches_words(third, words));
        }
        let mut third_volatile = DRAWER_THIRD_WORDS;
        third_volatile[3] ^= 0x03ff_ffff;
        third_volatile[5] ^= 0x03ff_ffff;
        assert!(template_matches_words(third, &third_volatile));
        let mut third_bad_bl = DRAWER_THIRD_WORDS;
        third_bad_bl[3] ^= 0x0400_0000;
        assert!(!template_matches_words(third, &third_bad_bl));
        let mut third_bad_fixed = DRAWER_THIRD_WORDS;
        third_bad_fixed[0] ^= 0x1;
        assert!(!template_matches_words(third, &third_bad_fixed));

        let report = &AOT_SIGNATURES[HOME_AOT_REPORT_TEMPLATE_INDEX];
        assert!(template_matches_words(report, &REPORT_WORDS));
        assert!(template_matches_words(report, &REPORT_WORDS_308));
        let mut report_volatile = REPORT_WORDS;
        report_volatile[22] ^= 0x003f_fc00;
        report_volatile[23] ^= 0x003f_fc00;
        report_volatile[34] ^= 0x03ff_ffff;
        assert!(template_matches_words(report, &report_volatile));
        let mut report_bad_bl = REPORT_WORDS;
        report_bad_bl[34] ^= 0x0400_0000;
        assert!(!template_matches_words(report, &report_bad_bl));
        let mut report_bad_offset = REPORT_WORDS;
        report_bad_offset[22] ^= 0x1;
        assert!(!template_matches_words(report, &report_bad_offset));
        let mut report_bad_return = REPORT_WORDS;
        report_bad_return[30] ^= 0x1;
        assert!(!template_matches_words(report, &report_bad_return));
        let mut report_bad_layout = REPORT_WORDS;
        report_bad_layout[9] ^= 0x20;
        assert!(!template_matches_words(report, &report_bad_layout));
    }

    #[test]
    fn derived_replacement_helpers_derive_offsets_and_retarget_branches() {
        let top = &AOT_SIGNATURES[HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX];
        let copy_patch = top.patches.iter().find(|p| p.offset == 40).unwrap();
        let word = DRAWER_TOP_WORDS[10];
        assert!(patch_word_matches(copy_patch, word));
        assert!(patch_word_matches(copy_patch, 0xb84ef001));
        assert!(!patch_word_matches(copy_patch, word ^ 0x1));
        assert_eq!(
            patch_replacement_with_source(copy_patch, word, Some(word)),
            Some(0xb84ff022)
        );
        assert_eq!(
            patch_replacement_with_source(copy_patch, 0xb84ef001, Some(0xb84ef001)),
            Some(0xb84ef022)
        );
        assert_eq!(patch_replacement_with_source(copy_patch, word, None), None);

        let tbz_patch = top.patches.iter().find(|p| p.offset == 60).unwrap();
        assert_eq!(
            patch_replacement_with_source(tbz_patch, 0x372000a1, Some(0x372000a1)),
            Some(0x372000a2)
        );
        assert_eq!(
            patch_replacement_with_source(tbz_patch, 0x3727ffe1, Some(0x3727ffe1)),
            Some(0x3727ffe2)
        );
        assert_eq!(patch_replacement_with_source(tbz_patch, 0x372000a1, None), None);
        assert_eq!(
            patch_replacement_with_source(tbz_patch, 0x382000a1, Some(0x382000a1)),
            None
        );

        let early = &AOT_SIGNATURES[HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX];
        let eq_patch = early.patches.iter().find(|p| p.offset == 28).unwrap();
        let eq_orig = DRAWER_EARLY_WORDS[18];
        assert_eq!(
            patch_replacement_with_source(eq_patch, DRAWER_EARLY_WORDS[7], Some(eq_orig)),
            Some(0x54003840)
        );
        assert_eq!(
            patch_replacement_with_source(
                eq_patch,
                DRAWER_EARLY_WORDS_8244[7],
                Some(DRAWER_EARLY_WORDS_8244[18])
            ),
            Some(0x540034a0)
        );
        assert_eq!(patch_replacement_with_source(eq_patch, DRAWER_EARLY_WORDS[7], None), None);

        let empty_patch = early.patches.iter().find(|p| p.offset == 48).unwrap();
        assert_eq!(
            patch_replacement_with_source(
                empty_patch,
                DRAWER_EARLY_WORDS[12],
                Some(DRAWER_EARLY_WORDS[19])
            ),
            Some(0x372001c4)
        );
        assert_eq!(
            patch_replacement_with_source(
                empty_patch,
                DRAWER_EARLY_WORDS_1029[12],
                Some(DRAWER_EARLY_WORDS_1029[19])
            ),
            Some(0x37200224)
        );

        let bl_patch = early.patches.iter().find(|p| p.offset == 56).unwrap();
        assert_eq!(
            patch_replacement_with_source(
                bl_patch,
                DRAWER_EARLY_WORDS[14],
                Some(DRAWER_EARLY_WORDS[9])
            ),
            Some(0x941ff160)
        );
        assert_eq!(
            patch_replacement_with_source(
                bl_patch,
                DRAWER_EARLY_WORDS_1029[14],
                Some(DRAWER_EARLY_WORDS_1029[9])
            ),
            Some(0x941ff0b9)
        );
        assert_eq!(
            patch_replacement_with_source(
                bl_patch,
                DRAWER_EARLY_WORDS_8244[14],
                Some(DRAWER_EARLY_WORDS_8244[9])
            ),
            Some(0x941ca16b)
        );
        assert_eq!(patch_replacement_with_source(bl_patch, DRAWER_EARLY_WORDS[14], None), None);

        assert_eq!(extract_branch_offset_words(0x14000005), Some(5));
        assert_eq!(extract_branch_offset_words(0x3707ffe1), Some(-1));
        assert_eq!(extract_branch_offset_words(0x54000000), Some(0));
        assert_eq!(extract_branch_offset_words(0xd503201f), None);
        assert_eq!(encode_branch_offset_words(0x54000000, 1 << 18), None);
        assert_eq!(encode_branch_offset_words(0x37200004, 1 << 13), None);
        assert_eq!(encode_branch_offset_words(0x94000000, 1 << 25), None);
        assert_eq!(encode_branch_offset_words(0x14000001, 0), None);
        assert_eq!(copy_bits_from(0xb8400022, 0xb84ff001, 0x001f_f000), Some(0xb84ff022));
        assert_eq!(copy_bits_from(0xb8400022, 0xb84ff001, 0), None);
        assert_eq!(copy_bits_from(0xb8400022, 0xb84ff001, 0x0000_0022), None);
        assert!(is_a64_b_cond(0x54000000));
        assert!(!is_a64_b_cond(0x14000000));
        assert!(is_a64_bl(0x94000000));
        assert!(!is_a64_bl(0x14000000));
        assert!(is_a64_tbz_tbnz(0x362000e1));
        assert!(!is_a64_tbz_tbnz(0xd503201f));

        let world_patch = &HOME_WORLD_PRIMARY_PATCHES[0];
        assert_eq!(
            patch_replacement_with_source(world_patch, 0x372001e0, None),
            Some(0x1400000b)
        );
        assert_eq!(
            patch_replacement_with_source(world_patch, WORLD_WORDS[3], None),
            Some(0x1400000b)
        );
        assert_eq!(
            patch_replacement_with_source(world_patch, 0x372001e0 ^ 0x1, None),
            None
        );
        assert_eq!(branch_to_offset(0x1400_0000, 12, 56), Some(0x1400000b));
        assert_eq!(branch_to_offset(0x1400_0000, 20, 8), Some(0x17fffffd));
        assert_eq!(branch_to_offset(0x1400_0001, 12, 56), None);
        assert_eq!(branch_to_offset(0x5400_0000, 0, 6), None);
        assert_eq!(branch_to_offset(0x1400_0000, 12, 0x1000_0000), None);
    }

    #[test]
    fn restore_failure_rolls_back_written_instructions() {
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = two_word_concrete_patches(base);
        write_word(base, patches[0].original);
        write_word(base + 4, patches[1].original);
        // 加写成功；恢复首次与重试均失败；回滚阶段重新加写并写回原指令，最后恢复权限成功。
        let backend = FakeBackend::new(PAGE, base, 24, vec![0, -1, -1]);

        assert!(!rewrite_concrete_patches(
            "world_circulate",
            &patches,
            1,
            base,
            24,
            &backend,
            true
        ));

        assert_eq!(read_word(base), patches[0].original);
        assert_eq!(read_word(base + 4), patches[1].original);
        backend.with_state(|st| {
            assert_eq!(st.mprotect_calls.len(), 5);
            assert_eq!(*st.mprotect_calls.last().unwrap(), (base, PAGE, RX));
            let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
            assert_eq!(
                values,
                vec![
                    patches[0].replacement,
                    patches[1].replacement,
                    patches[1].original,
                    patches[0].original,
                ]
            );
            assert_eq!(st.flush_calls.len(), 4);
            assert!(st.logs.iter().any(|l| l.contains("retrying")));
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("rollback restored original instructions")));
        });
    }

    #[test]
    fn rollback_restore_failure_still_restores_instructions() {
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = two_word_concrete_patches(base);
        write_word(base, patches[0].original);
        write_word(base + 4, patches[1].original);
        // 加写成功；恢复与重试失败；回滚时加写与重试也失败，但页仍可写，原指令必须全部回写。
        let backend = FakeBackend::new(PAGE, base, 24, vec![0, -1, -1, -1, -1, -1, -1]);

        assert!(!rewrite_concrete_patches(
            "world_circulate",
            &patches,
            1,
            base,
            24,
            &backend,
            true
        ));

        assert_eq!(read_word(base), patches[0].original);
        assert_eq!(read_word(base + 4), patches[1].original);
        backend.with_state(|st| {
            assert_eq!(st.mprotect_calls.len(), 7);
            let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
            assert_eq!(
                values,
                vec![
                    patches[0].replacement,
                    patches[1].replacement,
                    patches[1].original,
                    patches[0].original,
                ]
            );
            assert_eq!(st.flush_calls.len(), 4);
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("page remains writable, continuing")));
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("permissions remain writable")));
        });
    }

    #[test]
    fn transient_restore_failure_retries_and_succeeds() {
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = two_word_concrete_patches(base);
        write_word(base, patches[0].original);
        write_word(base + 4, patches[1].original);
        // 加写成功；恢复首次失败、重试成功，不应回滚。
        let backend = FakeBackend::new(PAGE, base, 24, vec![0, -1, 0]);

        assert!(rewrite_concrete_patches(
            "world_circulate",
            &patches,
            1,
            base,
            24,
            &backend,
            true
        ));

        assert_eq!(read_word(base), patches[0].replacement);
        assert_eq!(read_word(base + 4), patches[1].replacement);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 2);
            assert_eq!(st.mprotect_calls.len(), 3);
            assert_eq!(*st.mprotect_calls.last().unwrap(), (base, PAGE, RX));
            assert!(st.logs.iter().any(|l| l.contains("retrying")));
        });
    }

    #[test]
    fn duplicate_call_applies_once() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let mut resolved = 0usize;

        let first = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_WORLD_TEMPLATE_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 8192))
            },
            &backend,
        );
        assert!(first);
        assert_eq!(resolved, 1);
        assert!(flags[HOME_AOT_WORLD_TEMPLATE_INDEX].load(Ordering::Acquire));

        let second = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_WORLD_TEMPLATE_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 8192))
            },
            &backend,
        );
        assert!(!second);
        assert_eq!(resolved, 1);
        assert_eq!(read_word(base + 12), 0x1400000b);
        assert_eq!(read_word(base + 56), WORLD_WORDS[14]);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 1);
            assert_eq!(
                st.mprotect_calls,
                vec![(base, 4096, RX | PROT_WRITE), (base, 4096, RX)]
            );
        });
    }

    #[test]
    fn concurrent_calls_apply_once() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        let backend = Arc::new(FakeBackend::new(4096, base, 8192, vec![]));
        let lock = Arc::new(Mutex::new(()));
        let flags = Arc::new([
            AtomicBool::new(false),
            AtomicBool::new(false),
            AtomicBool::new(false),
        ]);
        let resolved = Arc::new(AtomicUsize::new(0));
        let barrier = Arc::new(Barrier::new(8));
        let mut handles = Vec::new();
        for _ in 0..8 {
            let lock = Arc::clone(&lock);
            let flags = Arc::clone(&flags);
            let backend = Arc::clone(&backend);
            let resolved = Arc::clone(&resolved);
            let barrier = Arc::clone(&barrier);
            handles.push(thread::spawn(move || {
                barrier.wait();
                execute_aot_signature_with(
                    &lock,
                    flags.as_slice(),
                    HOME_AOT_WORLD_TEMPLATE_INDEX,
                    sig,
                    || {
                        resolved.fetch_add(1, Ordering::SeqCst);
                        Some((base as *mut u8, base, 8192))
                    },
                    backend.as_ref(),
                )
            }));
        }
        let mut successes = 0;
        for handle in handles {
            if handle.join().unwrap() {
                successes += 1;
            }
        }
        assert_eq!(successes, 1);
        assert_eq!(resolved.load(Ordering::SeqCst), 1);
        assert!(flags[HOME_AOT_WORLD_TEMPLATE_INDEX].load(Ordering::Acquire));
        assert_eq!(read_word(base + 12), 0x1400000b);
        assert_eq!(read_word(base + 56), WORLD_WORDS[14]);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 1);
            assert_eq!(st.mprotect_calls.len(), 2);
        });
    }

    #[test]
    fn unresolved_signature_is_not_marked_applied() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let mut resolved = 0usize;

        let first = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_WORLD_TEMPLATE_INDEX,
            sig,
            || {
                resolved += 1;
                None::<(*mut u8, usize, usize)>
            },
            &backend,
        );
        assert!(!first);
        assert_eq!(resolved, 1);
        assert!(!flags[HOME_AOT_WORLD_TEMPLATE_INDEX].load(Ordering::Acquire));
        backend.with_state(|st| {
            assert!(st.write_calls.is_empty());
            assert!(st.mprotect_calls.is_empty());
        });

        let second = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_WORLD_TEMPLATE_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 8192))
            },
            &backend,
        );
        assert!(second);
        assert_eq!(resolved, 2);
        assert!(flags[HOME_AOT_WORLD_TEMPLATE_INDEX].load(Ordering::Acquire));
        assert_eq!(read_word(base + 12), 0x1400000b);
    }

    #[test]
    fn home_signatures_are_registered_as_templates() {
        assert_eq!(AOT_SIGNATURES.len(), 6);
        assert_eq!(HOME_AOT_WORLD_TEMPLATE_INDEX, 0);
        assert_eq!(HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX, 1);
        assert_eq!(HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX, 2);
        assert_eq!(HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX, 3);
        assert_eq!(HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX, 4);
        assert_eq!(HOME_AOT_REPORT_TEMPLATE_INDEX, 5);
        for sig in AOT_SIGNATURES {
            assert_eq!(sig.module, HOME_APP_LIB);
            assert!(validate_signature(sig).is_ok());
            assert!(sig.name.contains("template"));
            assert!(!sig.name.contains("8.01."));
            assert_eq!(sig.bytes.len() % 4, 0);
            assert_eq!(sig.mask.len(), sig.bytes.len());
            if sig.validation_only {
                assert!(sig.patches.is_empty(), "{}", sig.name);
                assert!(sig.fallback_patches.is_empty(), "{}", sig.name);
            } else {
                assert!(!sig.patches.is_empty(), "{}", sig.name);
            }
        }

        let world = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        assert_eq!(world.name, "home-world-circulate-template");
        assert!(!world.validation_only);
        assert_eq!(world.bytes.len(), 116);
        assert_eq!(world.patches, HOME_WORLD_PRIMARY_PATCHES);
        assert_eq!(world.patches.len(), 1);
        assert_eq!(world.patches[0].offset, 12);
        assert_eq!(world.patches[0].expected, 0x372001e0);
        assert_eq!(world.patches[0].expected_mask, PATCH_MASK_EXACT);
        assert_eq!(world.patches[0].replacement, 0x1400_0000);
        assert_eq!(
            world.patches[0].derive,
            PatchDerive::BranchToOffset { target_offset: 0x38 }
        );
        assert!(world.fallback_patches.is_empty());
        assert_eq!(world.mask[8..12], [0x00, 0x00, 0x00, 0xfc]);
        for range in [20..24, 32..36, 44..48, 76..80, 88..92] {
            assert_eq!(world.mask[range], [0xff, 0x03, 0xc0, 0xff]);
        }

        let top = &AOT_SIGNATURES[HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX];
        assert_eq!(top.name, "home-drawer-top-padding-template");
        assert!(!top.validation_only);
        assert_eq!(top.bytes.len(), 80);
        assert_eq!(top.mask[12..16], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(top.mask[16..20], [0x1f, 0x00, 0xf8, 0xff]);
        assert_eq!(top.mask[40..44], [0xff, 0x0f, 0xe0, 0xff]);
        assert_eq!(top.mask[56..60], [0x1f, 0x00, 0x00, 0xff]);
        assert_eq!(top.mask[60..64], [0x1f, 0x00, 0xf8, 0xff]);
        assert_eq!(top.patches.len(), 10);
        assert_eq!(top.patches[0].offset, 0);
        assert_eq!(top.patches[0].replacement, 0xf81f03a1);
        let top_copy_offset = top.patches.iter().find(|p| p.offset == 40).unwrap();
        assert_eq!(top_copy_offset.expected, 0xb84ff001);
        assert_eq!(top_copy_offset.expected_mask, A64_UNSCALED_OFFSET_STRUCT_MASK);
        assert_eq!(
            top_copy_offset.derive,
            PatchDerive::CopyBitsFrom {
                source_offset: 40,
                copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
            }
        );
        let top_copy_branch = top.patches.iter().find(|p| p.offset == 60).unwrap();
        assert_eq!(top_copy_branch.expected, 0x372000a1);
        assert_eq!(top_copy_branch.expected_mask, A64_TBZ_TBNZ_STRUCT_MASK);
        assert_eq!(
            top_copy_branch.derive,
            PatchDerive::CopyBitsFrom {
                source_offset: 60,
                copy_mask: A64_TBZ_TBNZ_IMM14_MASK,
            }
        );
        assert_eq!(
            patch_replacement_with_source(top_copy_branch, 0x372000a1, Some(0x372000a1)),
            Some(0x372000a2)
        );
        assert!(top.fallback_patches.is_empty());

        let early = &AOT_SIGNATURES[HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX];
        assert_eq!(early.name, "home-drawer-text-early-template");
        assert!(!early.validation_only);
        assert_eq!(early.bytes.len(), 84);
        assert_eq!(early.mask[28..32], [0xff, 0x0f, 0xe0, 0xff]);
        assert_eq!(early.mask[36..40], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(early.mask[56..60], [0xff, 0x0f, 0xe0, 0xff]);
        assert_eq!(early.mask[72..76], [0x1f, 0x00, 0x00, 0xff]);
        assert_eq!(early.mask[76..80], [0x1f, 0x00, 0xf8, 0xff]);
        assert_eq!(early.patches.len(), 21);
        let early_stack = early.patches.iter().find(|p| p.offset == 8).unwrap();
        assert_eq!(
            early_stack.derive,
            PatchDerive::CopyBitsFrom {
                source_offset: 28,
                copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
            }
        );
        let early_offset = early.patches.iter().find(|p| p.offset == 12).unwrap();
        assert_eq!(
            early_offset.derive,
            PatchDerive::CopyBitsFrom {
                source_offset: 56,
                copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
            }
        );
        let early_eq = early.patches.iter().find(|p| p.offset == 28).unwrap();
        assert_eq!(
            early_eq.derive,
            PatchDerive::RetargetBranch { source_offset: 72 }
        );
        assert_eq!(early_eq.replacement, 0x54000000);
        let early_empty = early.patches.iter().find(|p| p.offset == 48).unwrap();
        assert_eq!(
            early_empty.derive,
            PatchDerive::RetargetBranch { source_offset: 76 }
        );
        assert_eq!(early_empty.replacement, 0x37200004);
        let early_bl = early.patches.iter().find(|p| p.offset == 56).unwrap();
        assert_eq!(
            early_bl.derive,
            PatchDerive::RetargetBranch { source_offset: 36 }
        );
        assert_eq!(early_bl.replacement, 0x94000000);
        let early_move = early.patches.iter().find(|p| p.offset == 72).unwrap();
        assert_eq!(early_move.expected_mask, A64_B_COND_STRUCT_MASK);
        assert_eq!(early_move.replacement, 0xaa0303e1);
        let early_nop = early.patches.iter().find(|p| p.offset == 76).unwrap();
        assert_eq!(early_nop.expected_mask, A64_TBZ_TBNZ_STRUCT_MASK);
        assert_eq!(early_nop.replacement, A64_NOP);
        assert!(early.fallback_patches.is_empty());

        let third = &AOT_SIGNATURES[HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX];
        assert_eq!(third.name, "home-drawer-text-third-template");
        assert!(!third.validation_only);
        assert_eq!(third.bytes.len(), 24);
        assert_eq!(third.mask[12..16], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(third.mask[20..24], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(third.patches[0].offset, 0);
        assert_eq!(third.patches[0].expected, 0xd27c0020);
        assert_eq!(third.patches[0].expected_mask, PATCH_MASK_EXACT);
        assert_eq!(third.patches[0].replacement, 0x910082c0);
        assert_eq!(third.patches[0].derive, PatchDerive::Fixed);

        let config = &AOT_SIGNATURES[HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX];
        assert_eq!(config.name, "home-drawer-config-template");
        assert!(config.validation_only);
        assert_eq!(config.bytes.len(), 36);
        assert_eq!(config.mask[4..8], [0xff, 0x0f, 0xe0, 0xff]);
        assert_eq!(config.mask[24..28], [0x1f, 0x00, 0xf8, 0xff]);
        assert!(config.patches.is_empty());
        assert!(config.fallback_patches.is_empty());

        let report = &AOT_SIGNATURES[HOME_AOT_REPORT_TEMPLATE_INDEX];
        assert_eq!(report.name, "home-report-entry-template");
        assert!(!report.validation_only);
        assert_eq!(report.bytes.len(), 140);
        assert_eq!(report.patches, HOME_REPORT_PRIMARY_PATCHES);
        assert_eq!(report.patches.len(), 1);
        assert_eq!(report.patches[0].offset, 120);
        assert_eq!(report.patches[0].expected, 0xd27c0020);
        assert_eq!(report.patches[0].expected_mask, PATCH_MASK_EXACT);
        assert_eq!(report.patches[0].replacement, 0x9100c2c0);
        assert_eq!(report.patches[0].derive, PatchDerive::Fixed);
        assert!(report.fallback_patches.is_empty());
        assert_eq!(report.mask[88..92], [0xff, 0x03, 0xc0, 0xff]);
        assert_eq!(report.mask[92..96], [0xff, 0x03, 0xc0, 0xff]);
        assert_eq!(report.mask[136..140], [0x00, 0x00, 0x00, 0xfc]);

        assert_eq!(HOME_FEATURE_SPECS.len(), HOME_FEATURE_COUNT);
        assert_eq!(HOME_FEATURE_COUNT, 3);
        assert_eq!(HOME_FEATURE_SPECS[HOME_FEATURE_WORLD].name, "world_circulate");
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_WORLD].config_key,
            HOME_CONFIG_KEY
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_WORLD].sites,
            &HOME_WORLD_SITES
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_WORLD].sites,
            &[HOME_AOT_WORLD_TEMPLATE_INDEX]
        );
        assert_eq!(HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER].name, "drawer_titles");
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER].config_key,
            HOME_CONFIG_DRAWER_KEY
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER].sites,
            &HOME_DRAWER_SITES
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER].sites,
            &[
                HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX,
                HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX,
                HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX,
                HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX,
            ]
        );
        assert_eq!(HOME_FEATURE_SPECS[HOME_FEATURE_REPORT].name, "hide_report");
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_REPORT].config_key,
            HOME_CONFIG_REPORT_KEY
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_REPORT].sites,
            &HOME_REPORT_SITES
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_REPORT].sites,
            &[HOME_AOT_REPORT_TEMPLATE_INDEX]
        );
        for feature in &HOME_FEATURE_SPECS {
            assert!(!feature.sites.is_empty());
            assert!(feature.sites.len() <= HOME_FEATURE_MAX_SITES);
            for &idx in feature.sites {
                let sig = &AOT_SIGNATURES[idx];
                assert_eq!(sig.module, HOME_APP_LIB);
                assert!(validate_signature(sig).is_ok());
            }
        }
    }

    #[test]
    fn restore_roundtrip_restores_original_instructions() {
        let sig = &AOT_SIGNATURES[HOME_AOT_WORLD_TEMPLATE_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        let backend = FakeBackend::new(PAGE, base, 128, vec![]);
        let plan = select_signature_plan(sig, base, PAGE).unwrap();
        let site = TemplateSite {
            sig,
            hit: base,
            plan,
        };
        let patches = apply_template_sites("world_circulate", &[site], base, 128, &backend)
            .expect("template apply should succeed");
        assert_eq!(patches, concrete_world_primary(base));
        assert_eq!(read_word(base + 12), 0x1400000b);
        assert_eq!(read_word(base + 56), WORLD_WORDS[14]);

        assert!(rewrite_concrete_patches(
            "world_circulate",
            &patches,
            1,
            base,
            128,
            &backend,
            false
        ));
        assert_eq!(read_word(base + 12), 0x372001e0);
        assert_eq!(read_word(base + 56), WORLD_WORDS[14]);
        backend.with_state(|st| {
            let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
            assert_eq!(values, vec![0x1400000b, 0x372001e0]);
            assert_eq!(st.mprotect_calls.len(), 4);
        });
    }

    #[test]
    fn report_entry_roundtrip_restores_original_instructions() {
        let sig = &AOT_SIGNATURES[HOME_AOT_REPORT_TEMPLATE_INDEX];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &REPORT_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let plan = select_signature_plan(sig, base, 4096).unwrap();
        let site = TemplateSite {
            sig,
            hit: base,
            plan,
        };
        let patches = apply_template_sites("hide_report", &[site], base, 8192, &backend)
            .expect("report template apply should succeed");
        assert_eq!(patches, concrete_report_primary(base));
        assert_eq!(read_word(base + 120), 0x9100c2c0);
        assert_eq!(read_word(base), REPORT_WORDS[0]);
        assert_eq!(read_word(base + 124), REPORT_WORDS[31]);

        assert!(rewrite_concrete_patches(
            "hide_report",
            &patches,
            1,
            base,
            8192,
            &backend,
            false
        ));
        assert_eq!(read_word(base + 120), 0xd27c0020);
        assert_eq!(read_word(base), REPORT_WORDS[0]);
        assert_eq!(read_word(base + 124), REPORT_WORDS[31]);
    }

    #[test]
    fn report_template_does_not_match_other_home_features() {
        let report = &AOT_SIGNATURES[HOME_AOT_REPORT_TEMPLATE_INDEX];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base, &WORLD_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            scan_signature_with(report, base, 8192, &backend),
            ScanOutcome::NotFound
        );
    }

    #[test]
    fn home_native_config_parser_accepts_only_explicit_booleans() {
        assert_eq!(parse_home_native_config(""), Ok(None));
        assert_eq!(parse_home_native_config("# comment\nversion=1\n"), Ok(None));
        assert_eq!(
            parse_home_native_config("# c\n home_hide_recents_world_circulate = 1 \n"),
            Ok(Some(true))
        );
        assert_eq!(
            parse_home_native_config("home_hide_recents_world_circulate=true"),
            Ok(Some(true))
        );
        assert_eq!(
            parse_home_native_config("home_hide_recents_world_circulate=0"),
            Ok(Some(false))
        );
        assert_eq!(
            parse_home_native_config("home_hide_recents_world_circulate=false"),
            Ok(Some(false))
        );
        assert_eq!(
            parse_home_native_config("home_hide_recents_world_circulate=yes"),
            Err("invalid boolean value")
        );
        assert_eq!(
            parse_home_native_config("home_title_hide_report_text=1"),
            Ok(Some(false))
        );
        assert_eq!(
            parse_home_native_config("home_title_hide_report_text=maybe"),
            Err("invalid boolean value")
        );
        assert_eq!(
            parse_home_native_config("home_hide_recents_world_circulate=1\nhome_hide_recents_world_circulate=0"),
            Err("duplicate key")
        );
        assert_eq!(
            parse_home_native_config("other_key=1\n"),
            Ok(None)
        );
    }

    #[test]
    fn home_native_config_reader_skips_missing_candidate_and_uses_first_readable() {
        let unique = format!(
            "hyperrefine-native-{}-{}.conf",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos())
                .unwrap_or(0)
        );
        let dir = std::env::current_dir().unwrap().join("target").join("test-tmp");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join(unique);
        std::fs::write(&path, "# auto\nhome_hide_recents_world_circulate=1\n").unwrap();
        let path_str = path.to_string_lossy().into_owned();
        let missing = format!("{}.missing", path_str);
        let outcome = read_home_native_config(&[missing.as_str(), path_str.as_str()]);
        let _ = std::fs::remove_file(&path);
        match outcome {
            HomeConfigRead::Loaded { path: found, config } => {
                assert_eq!(found, path_str);
                assert!(config.enabled);
                assert!(!config.show_drawer_titles);
                assert!(!config.hide_report);
            }
            _ => panic!("expected enabled config from readable candidate"),
        }
    }

    #[test]
    fn home_native_config_reader_fails_closed_on_missing_or_invalid() {
        let unique = format!(
            "hyperrefine-native-invalid-{}-{}.conf",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos())
                .unwrap_or(0)
        );
        let dir = std::env::current_dir().unwrap().join("target").join("test-tmp");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join(unique);
        std::fs::write(&path, "home_hide_recents_world_circulate=maybe\n").unwrap();
        let path_str = path.to_string_lossy().into_owned();
        match read_home_native_config(&[path_str.as_str()]) {
            HomeConfigRead::Invalid(found, reason) => {
                assert_eq!(found, path_str);
                assert_eq!(reason, "invalid boolean value");
            }
            _ => panic!("expected invalid config to fail closed"),
        }
        let _ = std::fs::remove_file(&path);
        assert!(matches!(
            read_home_native_config(&[path_str.as_str()]),
            HomeConfigRead::Missing
        ));
    }

    #[test]
    fn home_native_config_prioritizes_device_protected_path() {
        assert_eq!(
            HOME_DE_CONFIG_PATH,
            "/data/user_de/0/com.miui.home/files/hyperrefine-native.conf"
        );
        assert_eq!(HOME_CONFIG_PATHS.first().copied(), Some(HOME_DE_CONFIG_PATH));
        assert_eq!(
            HOME_CONFIG_PATHS
                .iter()
                .filter(|path| path.starts_with("/storage/emulated/0/Android/media/"))
                .count(),
            1
        );
        assert!(!HOME_CONFIG_PATHS.iter().any(|path| path.contains("/data/adb/lspd/")));
    }

    #[test]
    fn home_native_config_parser_reads_updated_at_and_rejects_malformed_marker() {
        assert_eq!(
            parse_home_native_config_entry(
                "# c\nversion=1\nupdated_at=42\nhome_hide_recents_world_circulate=1\n"
            ),
            Ok(Some(HomeNativeConfig {
                enabled: true,
                show_drawer_titles: false,
                hide_report: false,
                updated_at: 42,
            }))
        );
        assert_eq!(
            parse_home_native_config_entry("home_hide_recents_world_circulate=0\n"),
            Ok(Some(HomeNativeConfig {
                enabled: false,
                show_drawer_titles: false,
                hide_report: false,
                updated_at: 0,
            }))
        );
        assert_eq!(
            parse_home_native_config_entry("home_show_drawer_titles_in_no_word=1\n"),
            Ok(Some(HomeNativeConfig {
                enabled: false,
                show_drawer_titles: true,
                hide_report: false,
                updated_at: 0,
            }))
        );
        assert_eq!(
            parse_home_native_config_entry("home_title_hide_report_text=1\n"),
            Ok(Some(HomeNativeConfig {
                enabled: false,
                show_drawer_titles: false,
                hide_report: true,
                updated_at: 0,
            }))
        );
        assert_eq!(
            parse_home_native_config_entry(
                "home_hide_recents_world_circulate=1\nhome_show_drawer_titles_in_no_word=true\nupdated_at=7\n"
            ),
            Ok(Some(HomeNativeConfig {
                enabled: true,
                show_drawer_titles: true,
                hide_report: false,
                updated_at: 7,
            }))
        );
        assert_eq!(
            parse_home_native_config_entry(
                "home_title_hide_report_text=1\nhome_title_hide_report_text=0\n"
            ),
            Err("duplicate key")
        );
        assert_eq!(
            parse_home_native_config_entry("home_title_hide_report_text=maybe\n"),
            Err("invalid boolean value")
        );
        assert_eq!(
            parse_home_native_config_entry(
                "home_show_drawer_titles_in_no_word=1\nhome_show_drawer_titles_in_no_word=0\n"
            ),
            Err("duplicate key")
        );
        assert_eq!(
            parse_home_native_config_entry("home_show_drawer_titles_in_no_word=maybe\n"),
            Err("invalid boolean value")
        );
        assert_eq!(
            parse_home_native_config_entry(
                "updated_at=1\nupdated_at=2\nhome_hide_recents_world_circulate=1\n"
            ),
            Err("duplicate updated_at")
        );
        assert_eq!(
            parse_home_native_config_entry(
                "updated_at=nope\nhome_hide_recents_world_circulate=1\n"
            ),
            Err("invalid updated_at value")
        );
        assert_eq!(
            parse_home_native_config_entry(
                "updated_at=-1\nhome_hide_recents_world_circulate=1\n"
            ),
            Err("invalid updated_at value")
        );
        assert_eq!(
            parse_home_native_config_entry("updated_at=1\n"),
            Ok(None)
        );
    }

    #[test]
    fn home_native_config_newer_external_copy_overrides_stale_device_copy() {
        let device = temp_config_path("fresh-device");
        let external = temp_config_path("fresh-external");
        let device_str = device.to_string_lossy().into_owned();
        let external_str = external.to_string_lossy().into_owned();

        std::fs::write(
            &device,
            "version=1\nupdated_at=100\nhome_hide_recents_world_circulate=1\n",
        )
        .unwrap();
        std::fs::write(
            &external,
            "version=1\nupdated_at=200\nhome_hide_recents_world_circulate=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Loaded { path: found, config } => {
                assert_eq!(found, external_str);
                assert!(!config.enabled);
            }
            _ => panic!("newer external copy must override stale device-protected copy"),
        }

        std::fs::write(
            &external,
            "version=1\nupdated_at=100\nhome_hide_recents_world_circulate=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Loaded { path: found, config } => {
                assert_eq!(found, device_str);
                assert!(config.enabled);
            }
            _ => panic!("equal timestamp must keep device-protected priority"),
        }

        std::fs::write(
            &device,
            "version=1\nupdated_at=300\nhome_hide_recents_world_circulate=1\n",
        )
        .unwrap();
        std::fs::write(
            &external,
            "version=1\nupdated_at=200\nhome_hide_recents_world_circulate=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Loaded { path: found, config } => {
                assert_eq!(found, device_str);
                assert!(config.enabled);
            }
            _ => panic!("newer device-protected copy must win"),
        }

        std::fs::write(
            &external,
            "version=1\nupdated_at=oops\nhome_hide_recents_world_circulate=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Loaded { path: found, config } => {
                assert_eq!(found, device_str);
                assert!(config.enabled);
            }
            _ => panic!("invalid later candidate must not invalidate earlier valid config"),
        }
        let _ = std::fs::remove_file(&device);
        let _ = std::fs::remove_file(&external);
    }

    #[test]
    fn home_watchdog_idles_only_when_disabled_and_no_applied_patch() {
        assert!(!home_watchdog_should_monitor(false, false));
        assert!(home_watchdog_should_monitor(true, false));
        assert!(home_watchdog_should_monitor(true, true));
        assert!(home_watchdog_should_monitor(false, true));
    }

    #[test]
    fn home_fallback_poll_backoff_caps_and_resets_after_config_change() {
        assert_eq!(next_home_fallback_poll_ms(0, false), 2000);
        let mut interval = HOME_FALLBACK_POLL_MIN_MS;
        let mut sequence = Vec::new();
        for _ in 0..8 {
            interval = next_home_fallback_poll_ms(interval, false);
            sequence.push(interval);
        }
        assert_eq!(
            sequence,
            vec![2000, 4000, 8000, 16000, 30000, 30000, 30000, 30000]
        );
        assert_eq!(
            next_home_fallback_poll_ms(HOME_FALLBACK_POLL_MAX_MS, true),
            HOME_FALLBACK_POLL_MIN_MS
        );
        assert_eq!(
            next_home_fallback_poll_ms(30000, false),
            HOME_FALLBACK_POLL_MAX_MS
        );
        assert_eq!(
            next_home_fallback_poll_ms(u64::MAX, false),
            HOME_FALLBACK_POLL_MAX_MS
        );
    }

    #[test]
    fn home_watch_rearm_respects_interval_for_unrelated_events() {
        use std::time::Duration;
        // 无缺失且无需要重注册的目录事件：无关文件事件永不触发重注册。
        assert!(!home_watch_rearm_due(false, false, Duration::ZERO));
        assert!(!home_watch_rearm_due(false, false, Duration::from_secs(60)));
        // 部分监听缺失时，未到 5 秒重试间隔不重新注册。
        assert!(!home_watch_rearm_due(false, true, Duration::ZERO));
        assert!(!home_watch_rearm_due(
            false,
            true,
            Duration::from_millis(HOME_CONFIG_REARM_INTERVAL_MS - 1)
        ));
        assert!(home_watch_rearm_due(
            false,
            true,
            Duration::from_millis(HOME_CONFIG_REARM_INTERVAL_MS)
        ));
        // 相关目录事件 / 自身失效：立即允许重注册。
        assert!(home_watch_rearm_due(true, false, Duration::ZERO));
        assert!(home_watch_rearm_due(true, true, Duration::from_millis(1)));
    }

    #[test]
    fn home_watch_unrelated_event_after_rearm_still_reconciles_config() {
        use std::time::Duration;
        // 无关事件在监听缺失且到期时触发重建；重建成功后即使事件无关也须核对配置并重置备用轮询。
        let due = home_watch_rearm_due(
            false,
            true,
            Duration::from_millis(HOME_CONFIG_REARM_INTERVAL_MS),
        );
        assert!(due);
        assert_eq!(
            home_watch_event_outcome(false, false, true),
            HomeWatchEventOutcome {
                reconcile: true,
                reset_fallback: true,
            }
        );
        // 重建失败时继续依赖后续独立退避检查。
        assert_eq!(
            home_watch_event_outcome(false, false, false),
            HomeWatchEventOutcome {
                reconcile: false,
                reset_fallback: false,
            }
        );
        // 相关事件本身始终核对并重置备用轮询。
        assert_eq!(
            home_watch_event_outcome(true, false, false),
            HomeWatchEventOutcome {
                reconcile: true,
                reset_fallback: true,
            }
        );
    }

    #[test]
    fn home_incomplete_watch_schedule_fires_checks_despite_continuous_unrelated_events() {
        use std::time::{Duration, Instant};
        let start = Instant::now();
        let mut schedule = HomeFallbackSchedule::new(start);
        let mut now = start;
        let mut checks = Vec::new();
        // 持续无关事件每 10ms 到达，metadata 检查仍只在独立截止时间触发并保持退避。
        for _ in 0..7000 {
            now += Duration::from_millis(10);
            if schedule.is_check_due(now) {
                checks.push((now - start).as_millis() as u64);
                schedule.after_check(now, false);
            }
        }
        assert_eq!(checks, vec![1000, 3000, 7000, 15000, 31000, 61000]);
        assert_eq!(schedule.poll_ms(), HOME_FALLBACK_POLL_MAX_MS);
    }

    #[test]
    fn home_incomplete_watch_schedule_timeout_tracks_deadline_and_resets_short() {
        use std::time::{Duration, Instant};
        let start = Instant::now();
        let mut schedule = HomeFallbackSchedule::new(start);
        assert_eq!(schedule.timeout_ms(start), HOME_FALLBACK_POLL_MIN_MS);
        assert_eq!(
            schedule.timeout_ms(start + Duration::from_millis(900)),
            100
        );
        assert!(!schedule.is_check_due(start + Duration::from_millis(999)));
        let first_check = start + Duration::from_millis(1000);
        assert!(schedule.is_check_due(first_check));

        schedule.after_check(first_check, false);
        assert_eq!(schedule.poll_ms(), 2000);
        assert_eq!(
            schedule.timeout_ms(first_check + Duration::from_millis(500)),
            1500
        );

        // 配置变化 / watch 恢复后恢复 1 秒短间隔，并设置新的独立截止时间。
        schedule.after_check(first_check, true);
        assert_eq!(schedule.poll_ms(), HOME_FALLBACK_POLL_MIN_MS);
        assert!(!schedule.is_check_due(first_check + Duration::from_millis(999)));
        assert!(schedule.is_check_due(first_check + Duration::from_millis(1000)));

        schedule.after_check(first_check + Duration::from_millis(1000), false);
        assert_eq!(schedule.poll_ms(), 2000);
        schedule.reset(first_check + Duration::from_millis(1500));
        assert_eq!(schedule.poll_ms(), HOME_FALLBACK_POLL_MIN_MS);
        assert!(schedule.is_check_due(first_check + Duration::from_millis(2500)));
    }

    #[test]
    fn home_config_watch_records_pre_read_stamp_when_writer_updates_during_reconcile() {
        use std::sync::{mpsc, Arc, Mutex};

        let stamp = Arc::new(Mutex::new(10u64));
        let content = Arc::new(Mutex::new(1u64));
        let (read_started_tx, read_started_rx) = mpsc::channel();
        let (writer_done_tx, writer_done_rx) = mpsc::channel();

        let stamp_for_watcher = Arc::clone(&stamp);
        let content_for_watcher = Arc::clone(&content);
        let reconcile = move || {
            // reconcile 已读取旧配置，但尚未返回；随后写入者才更新文件与时间戳。
            read_started_tx
                .send(*content_for_watcher.lock().unwrap())
                .unwrap();
            writer_done_rx.recv().unwrap();
        };
        let writer_stamp = Arc::clone(&stamp);
        let writer_content = Arc::clone(&content);
        let writer = std::thread::spawn(move || {
            assert_eq!(read_started_rx.recv().unwrap(), 1);
            *writer_content.lock().unwrap() = 2;
            *writer_stamp.lock().unwrap() = 20;
            writer_done_tx.send(()).unwrap();
        });

        let captured =
            reconcile_with_pre_read_stamp(|| *stamp_for_watcher.lock().unwrap(), reconcile);
        writer.join().unwrap();

        // 必须记录读取前的旧时间戳，而不是写入后的新时间戳；否则下一轮会漏掉新配置。
        assert_eq!(captured, 10);
        assert_eq!(*stamp.lock().unwrap(), 20);
        assert_eq!(*content.lock().unwrap(), 2);
    }

    #[test]
    fn home_config_watch_retries_after_stamp_changes_during_reconcile() {
        let stamp = std::sync::Mutex::new(10u64);
        let content = std::sync::Mutex::new(1u64);
        let mut last_stamp = *stamp.lock().unwrap();
        let mut reads = Vec::new();
        let mut reconciled = 0u32;

        // 无变化不触发 reconcile。
        assert!(!reconcile_if_stamp_changed(
            &mut last_stamp,
            || *stamp.lock().unwrap(),
            || panic!("unchanged stamp must not reconcile"),
        ));

        // 检测到时间戳 10 -> 20 后读取期间，写入者再次更新到 30。
        *stamp.lock().unwrap() = 20;
        let mut updated_during_reconcile = false;
        assert!(reconcile_if_stamp_changed(
            &mut last_stamp,
            || *stamp.lock().unwrap(),
            || {
                reads.push(*content.lock().unwrap());
                reconciled += 1;
                if !updated_during_reconcile {
                    updated_during_reconcile = true;
                    *content.lock().unwrap() = 2;
                    *stamp.lock().unwrap() = 30;
                }
            },
        ));
        assert_eq!(last_stamp, 20);
        assert_eq!(reads, vec![1]);

        // 下一轮以读取前采集的 20 对比当前 30，补读最新配置。
        assert!(reconcile_if_stamp_changed(
            &mut last_stamp,
            || *stamp.lock().unwrap(),
            || {
                reads.push(*content.lock().unwrap());
                reconciled += 1;
            },
        ));
        assert_eq!(last_stamp, 30);
        assert_eq!(reads, vec![1, 2]);
        assert_eq!(reconciled, 2);
        assert!(!reconcile_if_stamp_changed(
            &mut last_stamp,
            || *stamp.lock().unwrap(),
            || panic!("unchanged stamp must not reconcile"),
        ));
    }

    #[test]
    fn patch_word_classification_covers_applied_reverted_mixed_unknown() {
        let world = two_word_concrete_patches(0x1000);
        assert_eq!(world.len(), 2);
        assert_eq!(
            classify_concrete_words(
                &world,
                &[world[0].replacement, world[1].replacement]
            ),
            PatchWordState::Applied
        );
        assert_eq!(
            classify_concrete_words(&world, &[world[0].original, world[1].original]),
            PatchWordState::Reverted
        );
        assert_eq!(
            classify_concrete_words(&world, &[world[0].replacement, world[1].original]),
            PatchWordState::Mixed
        );
        assert_eq!(
            classify_concrete_words(&world, &[world[0].replacement, 0xdead_beef]),
            PatchWordState::Unknown
        );
        assert_eq!(classify_concrete_words(&world, &[]), PatchWordState::Unknown);

        let derived = vec![ConcretePatch {
            addr: 0x2000,
            original: 0x372000a1,
            replacement: 0x14000005,
        }];
        assert_eq!(
            classify_concrete_words(&derived, &[0x14000005]),
            PatchWordState::Applied
        );
        assert_eq!(
            classify_concrete_words(&derived, &[0x372000a1]),
            PatchWordState::Reverted
        );
        assert_eq!(
            classify_concrete_words(&derived, &[0xdead_beef]),
            PatchWordState::Unknown
        );
    }

    #[test]
    fn log_message_is_bounded_and_nul_safe() {
        assert_eq!(prepare_log_message("a\0b"), "a b");
        let long = "x".repeat(1000);
        let bounded = prepare_log_message(&long);
        assert!(bounded.len() <= LOG_MAX_BYTES);
        assert!(bounded.ends_with(LOG_TRUNCATED_SUFFIX));
        let unicode = "中".repeat(300);
        let bounded = prepare_log_message(&unicode);
        assert!(bounded.len() <= LOG_MAX_BYTES);
        assert!(bounded.ends_with(LOG_TRUNCATED_SUFFIX));
        assert!(bounded.is_char_boundary(bounded.len()));
    }

    #[test]
    fn probe_outcome_reports_detailed_failure_reasons() {
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = two_word_concrete_patches(base);
        write_word(base, patches[0].original);
        write_word(base + 4, patches[1].original);
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);
        assert_eq!(
            probe_concrete_outcome(&patches, base, 24, &backend),
            Ok(ProbeOutcome::Reverted)
        );
        assert!(matches!(
            probe_concrete_outcome(&patches, base, 4, &backend),
            Err(ProbeFailure::OutsideExec { .. })
        ));
        write_word(base, 0xdead_beef);
        assert!(matches!(
            probe_concrete_outcome(&patches, base, 24, &backend),
            Ok(ProbeOutcome::Unknown {
                addr,
                expected: 0xa9bf79fd,
                replacement: 0x9100c2c0,
                actual: 0xdead_beef,
            }) if addr == base
        ));
        backend
            .state
            .lock()
            .unwrap()
            .page_prot
            .insert(base, PROT_EXEC);
        assert!(matches!(
            probe_concrete_outcome(&patches, base, 24, &backend),
            Err(ProbeFailure::MappingNotReadable { .. })
        ));
    }

    #[test]
    fn probe_concrete_state_is_read_only_and_rejects_unsafe_reads() {
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = two_word_concrete_patches(base);
        write_word(base, patches[0].original);
        write_word(base + 4, patches[1].original);
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);

        assert_eq!(
            probe_concrete_state(&patches, base, 24, &backend),
            Some(PatchWordState::Reverted)
        );
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
        });

        write_word(base, patches[0].replacement);
        write_word(base + 4, patches[1].replacement);
        assert_eq!(
            probe_concrete_state(&patches, base, 24, &backend),
            Some(PatchWordState::Applied)
        );

        write_word(base + 4, patches[1].original);
        assert_eq!(
            probe_concrete_state(&patches, base, 24, &backend),
            Some(PatchWordState::Mixed)
        );

        write_word(base, 0xdead_beef);
        assert_eq!(
            probe_concrete_state(&patches, base, 24, &backend),
            Some(PatchWordState::Unknown)
        );

        assert_eq!(probe_concrete_state(&patches, base, 4, &backend), None);
        let unmapped = two_word_concrete_patches(base + PAGE);
        assert_eq!(
            probe_concrete_state(&unmapped, base, PAGE * 2, &backend),
            None
        );

        backend
            .state
            .lock()
            .unwrap()
            .page_prot
            .insert(base, PROT_EXEC);
        assert_eq!(probe_concrete_state(&patches, base, 24, &backend), None);
        backend.with_state(|st| {
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
        });
    }

    #[test]
    fn home_repair_budget_backs_off_failures_and_throttles_bursts() {
        assert_eq!(home_repair_backoff_ticks(0), 0);
        assert_eq!(home_repair_backoff_ticks(1), 2);
        assert_eq!(home_repair_backoff_ticks(2), 4);
        assert_eq!(home_repair_backoff_ticks(3), 8);
        assert_eq!(home_repair_backoff_ticks(6), 60);
        assert_eq!(home_repair_backoff_ticks(10), 60);

        let mut burst = HomeRepairBudget::new();
        assert!(burst.allows_write());
        burst.advance_tick();
        burst.record_repair();
        assert_eq!(burst.repairs(), 1);
        assert!(!burst.allows_write());
        burst.advance_tick();
        assert!(burst.allows_write());
        burst.record_repair();
        burst.advance_tick();
        burst.record_repair();
        assert_eq!(burst.repairs(), 3);
        assert!(!burst.allows_write());
        assert_eq!(burst.wait_ticks(), HOME_REPAIR_COOLDOWN_TICKS);
        for _ in 0..HOME_REPAIR_COOLDOWN_TICKS {
            burst.advance_tick();
        }
        assert!(burst.allows_write());

        let mut failures = HomeRepairBudget::new();
        failures.advance_tick();
        failures.record_failure();
        assert_eq!(failures.failures(), 1);
        assert_eq!(failures.wait_ticks(), 2);
        assert!(!failures.allows_write());
        failures.advance_tick();
        assert!(!failures.allows_write());
        failures.advance_tick();
        assert!(failures.allows_write());
        failures.record_failure();
        assert_eq!(failures.failures(), 2);
        assert_eq!(failures.wait_ticks(), 4);
        for _ in 0..HOME_REPAIR_STABLE_TICKS {
            failures.advance_tick();
        }
        assert_eq!(failures.failures(), 0);
        assert!(failures.allows_write());
    }
    static GLOBAL_STATE_TEST_LOCK: Mutex<()> = Mutex::new(());
    static MADVISE_TEST_CALLS: AtomicUsize = AtomicUsize::new(0);

    static SCAN_A_BYTES: &[u8] = &[0x78, 0x56, 0x34, 0x12];
    static SCAN_A_MASK: &[u8] = &[0xff, 0xff, 0xff, 0xff];
    static SCAN_WILDCARD_MASK: &[u8] = &[0xff, 0xff, 0xff, 0x00];
    static SCAN_A_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1234_5678,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x0000_0001,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_B_BYTES: &[u8] = &[0x21, 0x43, 0x65, 0x87];
    static SCAN_B_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x8765_4321,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x0000_0002,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_BYTES3: &[u8] = &[1, 2, 3];
    static SCAN_MASK3: &[u8] = &[0xff, 0xff, 0xff];
    static SCAN_EMPTY_PATCHES: &[AotPatch] = &[];
    static SCAN_SAME_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1234_5678,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1234_5678,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_UNALIGNED_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 1,
        expected: 0x1234_5678,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x0000_0001,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_OOB_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 4,
        expected: 0x1234_5678,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x0000_0001,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_OVERLAP_BYTES: &[u8] = &[1, 2, 3, 4, 5, 6, 7, 8];
    static SCAN_OVERLAP_MASK: &[u8] = &[0xff; 8];
    static SCAN_OVERLAP_PATCHES: &[AotPatch] = &[
        AotPatch {
            offset: 0,
            expected: 0x0403_0201,
            expected_mask: PATCH_MASK_EXACT,
            replacement: 0x0000_0001,
            derive: PatchDerive::Fixed,
        },
        AotPatch {
            offset: 0,
            expected: 0x0403_0201,
            expected_mask: PATCH_MASK_EXACT,
            replacement: 0x0000_0002,
            derive: PatchDerive::Fixed,
        },
    ];
    static SCAN_UNSUPPORTED_MASK_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1234_5678,
        expected_mask: 0x00ff_ffff,
        replacement: 0x0000_0001,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_NOT_TBZ_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1234_5678,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: A64_NOP,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_BAD_REPLACEMENT_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3620_00e1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x1400_0000,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_TBZ_REPLACEMENT_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_00a1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x3720_00a2,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_BCOND_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x5400_0000,
        expected_mask: A64_B_COND_STRUCT_MASK,
        replacement: 0xaa03_03e1,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_BCOND_NOT_COND_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1234_5678,
        expected_mask: A64_B_COND_STRUCT_MASK,
        replacement: 0xaa03_03e1,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_BL_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x9400_0000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0xf81f_03a1,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_BL_NOT_BL_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1400_0000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0xf81f_03a1,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_RETARGET_NONZERO_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x5400_0000,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0005,
        derive: PatchDerive::RetargetBranch { source_offset: 0 },
    }];
    static SCAN_RETARGET_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x5400_0000,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::RetargetBranch { source_offset: 0 },
    }];
    static SCAN_RETARGET_BAD_MASK_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x5400_0000,
        expected_mask: 0x00ff_ffff,
        replacement: 0x1400_0000,
        derive: PatchDerive::RetargetBranch { source_offset: 0 },
    }];
    static SCAN_RETARGET_UNALIGNED_SOURCE_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x5400_0000,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::RetargetBranch { source_offset: 1 },
    }];
    static SCAN_RETARGET_OOB_SOURCE_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x5400_0000,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::RetargetBranch { source_offset: 4 },
    }];
    static SCAN_COPY_BITS_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_00a1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x3720_0002,
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 0,
            copy_mask: A64_TBZ_TBNZ_IMM14_MASK,
        },
    }];
    static SCAN_COPY_BITS_ZERO_MASK_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_00a1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x3720_0002,
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 0,
            copy_mask: 0,
        },
    }];
    static SCAN_COPY_BITS_REPLACEMENT_OVERLAP_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_00a1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x3720_0022,
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 0,
            copy_mask: A64_TBZ_TBNZ_IMM14_MASK,
        },
    }];
    static SCAN_COPY_BITS_MASK_OVERLAP_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_00a1,
        expected_mask: 0x00ff_ffe0,
        replacement: 0x3720_0002,
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 0,
            copy_mask: A64_TBZ_TBNZ_IMM14_MASK,
        },
    }];
    static SCAN_COPY_BITS_OOB_SOURCE_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_00a1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x3720_0002,
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 4,
            copy_mask: A64_TBZ_TBNZ_IMM14_MASK,
        },
    }];
    static SCAN_BRANCH_BYTES: &[u8] = &[0u8; 16];
    static SCAN_BRANCH_MASK: &[u8] = &[0xffu8; 16];
    static SCAN_BRANCH_TARGET_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_01e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::BranchToOffset { target_offset: 8 },
    }];
    static SCAN_BRANCH_NONZERO_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_01e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0001,
        derive: PatchDerive::BranchToOffset { target_offset: 8 },
    }];
    static SCAN_BRANCH_UNALIGNED_TARGET_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_01e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::BranchToOffset { target_offset: 9 },
    }];
    static SCAN_BRANCH_OOB_TARGET_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_01e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::BranchToOffset { target_offset: 16 },
    }];
    static SCAN_BRANCH_OVERFLOW_TARGET_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_01e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::BranchToOffset {
            target_offset: usize::MAX - 3,
        },
    }];
    static SCAN_BRANCH_SELF_TARGET_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_01e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::BranchToOffset { target_offset: 0 },
    }];
    static SCAN_BRANCH_SAME_REPLACEMENT_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1400_0002,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x1400_0000,
        derive: PatchDerive::BranchToOffset { target_offset: 8 },
    }];
    static SCAN_BRANCH_BAD_MASK_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x3720_01e0,
        expected_mask: 0x00ff_ffff,
        replacement: 0x1400_0000,
        derive: PatchDerive::BranchToOffset { target_offset: 8 },
    }];

    fn test_sig(
        bytes: &'static [u8],
        mask: &'static [u8],
        patches: &'static [AotPatch],
    ) -> AotSignature {
        test_sig_with_fallback(bytes, mask, patches, &[])
    }

    fn test_sig_with_fallback(
        bytes: &'static [u8],
        mask: &'static [u8],
        patches: &'static [AotPatch],
        fallback_patches: &'static [AotPatch],
    ) -> AotSignature {
        AotSignature {
            name: "test-signature",
            module: HOME_APP_LIB,
            bytes,
            mask,
            patches,
            fallback_patches,
            validation_only: false,
        }
    }

    unsafe extern "C" fn fake_madvise(
        _addr: *mut c_void,
        _len: usize,
        _advice: c_int,
    ) -> c_int {
        MADVISE_TEST_CALLS.fetch_add(1, Ordering::SeqCst);
        77
    }

    fn temp_config_path(tag: &str) -> std::path::PathBuf {
        let unique = format!(
            "hyperrefine-native-{}-{}-{}.conf",
            tag,
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos())
                .unwrap_or(0)
        );
        let dir = std::env::current_dir()
            .unwrap()
            .join("target")
            .join("test-tmp");
        std::fs::create_dir_all(&dir).unwrap();
        dir.join(unique)
    }

    #[test]
    fn validate_signature_rejects_invalid_definitions() {
        assert_eq!(
            validate_signature(&test_sig(SCAN_A_BYTES, SCAN_A_MASK, SCAN_A_PATCHES)),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(&[], &[], SCAN_A_PATCHES)),
            Err("empty signature bytes")
        );
        let wrong_module = AotSignature {
            name: "wrong-module",
            module: "libother.so",
            bytes: SCAN_A_BYTES,
            mask: SCAN_A_MASK,
            patches: SCAN_A_PATCHES,
            fallback_patches: &[],
            validation_only: false,
        };
        assert_eq!(
            validate_signature(&wrong_module),
            Err("signature module mismatch")
        );
        assert_eq!(
            validate_signature(&test_sig(SCAN_BYTES3, SCAN_MASK3, SCAN_A_PATCHES)),
            Err("signature length not 4-byte aligned")
        );
        assert_eq!(
            validate_signature(&test_sig(SCAN_A_BYTES, SCAN_MASK3, SCAN_A_PATCHES)),
            Err("signature mask length mismatch")
        );
        assert_eq!(
            validate_signature(&test_sig(SCAN_A_BYTES, SCAN_A_MASK, SCAN_EMPTY_PATCHES)),
            Err("empty patch set")
        );
        assert_eq!(
            validate_signature(&test_sig(SCAN_A_BYTES, SCAN_A_MASK, SCAN_SAME_PATCHES)),
            Err("patch replacement equals expected")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_UNALIGNED_PATCHES
            )),
            Err("unaligned patch offset")
        );
        assert_eq!(
            validate_signature(&test_sig(SCAN_A_BYTES, SCAN_A_MASK, SCAN_OOB_PATCHES)),
            Err("patch offset outside signature")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_OVERLAP_BYTES,
                SCAN_OVERLAP_MASK,
                SCAN_OVERLAP_PATCHES
            )),
            Err("overlapping patches")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_UNSUPPORTED_MASK_PATCHES
            )),
            Err("unsupported patch mask/derive")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_NOT_TBZ_PATCHES
            )),
            Err("structural patch expected must be TBZ/TBNZ")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_BAD_REPLACEMENT_PATCHES
            )),
            Err("structural fixed patch replacement must be NOP or TBZ/TBNZ")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_TBZ_REPLACEMENT_PATCHES
            )),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_BCOND_PATCHES
            )),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_BCOND_NOT_COND_PATCHES
            )),
            Err("structural patch expected must be B.cond")
        );
        assert_eq!(
            validate_signature(&test_sig(SCAN_A_BYTES, SCAN_A_MASK, SCAN_STRUCT_BL_PATCHES)),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_BL_NOT_BL_PATCHES
            )),
            Err("structural patch expected must be BL")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_RETARGET_PATCHES
            )),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_RETARGET_NONZERO_PATCHES
            )),
            Err("retarget branch replacement must be zero-imm branch")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_RETARGET_BAD_MASK_PATCHES
            )),
            Err("unsupported patch mask/derive")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_RETARGET_UNALIGNED_SOURCE_PATCHES
            )),
            Err("unaligned derive source offset")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_RETARGET_OOB_SOURCE_PATCHES
            )),
            Err("derive source offset outside signature")
        );
        assert_eq!(
            validate_signature(&test_sig(SCAN_A_BYTES, SCAN_A_MASK, SCAN_COPY_BITS_PATCHES)),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_COPY_BITS_ZERO_MASK_PATCHES
            )),
            Err("copy bits mask must be nonzero")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_COPY_BITS_REPLACEMENT_OVERLAP_PATCHES
            )),
            Err("copy bits replacement overlaps copy mask")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_COPY_BITS_MASK_OVERLAP_PATCHES
            )),
            Err("copy bits expected mask overlaps copy mask")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_COPY_BITS_OOB_SOURCE_PATCHES
            )),
            Err("derive source offset outside signature")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_TARGET_PATCHES
            )),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_NONZERO_PATCHES
            )),
            Err("branch-to-offset replacement must be zero-imm branch")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_UNALIGNED_TARGET_PATCHES
            )),
            Err("unaligned branch target offset")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_OOB_TARGET_PATCHES
            )),
            Err("branch target offset outside signature")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_OVERFLOW_TARGET_PATCHES
            )),
            Err("branch target offset overflow")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_SELF_TARGET_PATCHES
            )),
            Err("branch target equals patch offset")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_SAME_REPLACEMENT_PATCHES
            )),
            Err("patch replacement equals expected")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_BRANCH_BYTES,
                SCAN_BRANCH_MASK,
                SCAN_BRANCH_BAD_MASK_PATCHES
            )),
            Err("unsupported patch mask/derive")
        );
        let validation_only = AotSignature {
            name: "validation-only",
            module: HOME_APP_LIB,
            bytes: SCAN_A_BYTES,
            mask: SCAN_A_MASK,
            patches: &[],
            fallback_patches: &[],
            validation_only: true,
        };
        assert_eq!(validate_signature(&validation_only), Ok(()));
        let validation_only_with_patches = AotSignature {
            patches: SCAN_A_PATCHES,
            ..validation_only
        };
        assert_eq!(
            validate_signature(&validation_only_with_patches),
            Err("validation-only signature must not have patches")
        );
        let validation_only_with_fallback = AotSignature {
            fallback_patches: SCAN_A_PATCHES,
            ..validation_only
        };
        assert_eq!(
            validate_signature(&validation_only_with_fallback),
            Err("validation-only signature must not have fallback patches")
        );
        assert_eq!(
            validate_signature(&test_sig_with_fallback(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_A_PATCHES,
                SCAN_OOB_PATCHES
            )),
            Err("patch offset outside signature")
        );
        for sig in AOT_SIGNATURES {
            assert_eq!(validate_signature(sig), Ok(()), "sig={}", sig.name);
        }
    }

    #[test]
    fn signature_scanner_enforces_mask_uniqueness_and_conflicts() {
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let backend = FakeBackend::new(PAGE, base, 128, vec![]);
        let sig_a = test_sig(SCAN_A_BYTES, SCAN_A_MASK, SCAN_A_PATCHES);
        let sig_wild = test_sig(SCAN_A_BYTES, SCAN_WILDCARD_MASK, SCAN_A_PATCHES);

        assert_eq!(
            scan_signature_with(&sig_a, base, 128, &backend),
            ScanOutcome::NotFound
        );
        write_word(base, 0xab34_5678);
        assert_eq!(
            scan_signature_with(&sig_a, base, 128, &backend),
            ScanOutcome::NotFound
        );
        assert_eq!(
            scan_signature_with(&sig_wild, base, 128, &backend),
            ScanOutcome::Found(base)
        );
        write_word(base, 0x1234_5678);
        assert_eq!(
            scan_signature_with(&sig_a, base, 128, &backend),
            ScanOutcome::Found(base)
        );
        write_word(base + 32, 0x1234_5678);
        assert_eq!(
            scan_signature_with(&sig_a, base, 128, &backend),
            ScanOutcome::Multiple {
                first: base,
                second: base + 32
            }
        );

        let mem2 = AlignedMemory::new();
        let base2 = mem2.0.as_ptr() as usize;
        let backend2 = FakeBackend::new(PAGE, base2, 128, vec![]);
        write_word(base2, 0x1234_5678);
        write_word(base2 + 4, 0x8765_4321);
        let sig_b = test_sig(SCAN_B_BYTES, SCAN_A_MASK, SCAN_B_PATCHES);
        let sigs = [sig_a, sig_b];
        assert_eq!(
            select_unique_signature(&[0, 1], &sigs, base2, 128, &backend2),
            SignatureChoice::Conflict
        );
        backend2.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("conflict")));
        });

        let mem3 = AlignedMemory::new();
        let base3 = mem3.0.as_ptr() as usize;
        let backend3 = FakeBackend::new(PAGE, base3, 128, vec![]);
        assert_eq!(
            select_unique_signature(&[0, 1], &sigs, base3, 128, &backend3),
            SignatureChoice::None
        );
        backend3.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
        });
        write_word(base3 + 4, 0x8765_4321);
        assert_eq!(
            select_unique_signature(&[0, 1], &sigs, base3, 128, &backend3),
            SignatureChoice::One {
                idx: 1,
                hit: base3 + 4
            }
        );
    }

    #[test]
    fn library_matching_requires_exact_basename() {
        assert!(library_path_matches("/data/app/lib/arm64/libapp.so", "libapp.so"));
        assert!(library_path_matches("libapp.so", "libapp.so"));
        assert!(!library_path_matches("/data/app/notlibapp.so", "libapp.so"));
        assert!(!library_path_matches("/data/app/libapp.so.bak", "libapp.so"));
        assert!(!library_path_matches("/data/app/libapp.sox", "libapp.so"));
        assert!(library_name_matches(b"libapp.so", b"libapp.so"));
        assert!(library_name_matches(b"/system/lib64/libapp.so", b"libapp.so"));
        assert!(!library_name_matches(b"fakelibapp.so", b"libapp.so"));
    }

    #[test]
    fn home_native_config_reader_rejects_oversize_non_utf8_and_no_fallback_after_first_open() {
        let oversized = temp_config_path("oversize");
        std::fs::write(&oversized, vec![b'a'; HOME_CONFIG_MAX_BYTES + 1]).unwrap();
        let oversized_str = oversized.to_string_lossy().into_owned();
        match read_home_native_config(&[oversized_str.as_str()]) {
            HomeConfigRead::Invalid(found, reason) => {
                assert_eq!(found, oversized_str);
                assert!(reason.contains("exceeds"), "reason={reason}");
            }
            _ => panic!("expected oversized config to be invalid"),
        }
        let _ = std::fs::remove_file(&oversized);

        let non_utf8 = temp_config_path("non-utf8");
        std::fs::write(&non_utf8, [0xffu8, 0xfe, 0xfd]).unwrap();
        let non_utf8_str = non_utf8.to_string_lossy().into_owned();
        match read_home_native_config(&[non_utf8_str.as_str()]) {
            HomeConfigRead::Invalid(found, reason) => {
                assert_eq!(found, non_utf8_str);
                assert_eq!(reason, "invalid utf-8");
            }
            _ => panic!("expected non-utf8 config to be invalid"),
        }

        let valid = temp_config_path("fallback-valid");
        std::fs::write(&valid, "home_hide_recents_world_circulate=1\n").unwrap();
        let valid_str = valid.to_string_lossy().into_owned();
        match read_home_native_config(&[non_utf8_str.as_str(), valid_str.as_str()]) {
            HomeConfigRead::Invalid(found, reason) => {
                assert_eq!(found, non_utf8_str);
                assert_eq!(reason, "invalid utf-8");
            }
            _ => panic!("first opened file must decide and never merge/fallback"),
        }
        let _ = std::fs::remove_file(&non_utf8);

        let missing_key = temp_config_path("missing-key");
        std::fs::write(&missing_key, "other_key=1\n").unwrap();
        let missing_key_str = missing_key.to_string_lossy().into_owned();
        match read_home_native_config(&[missing_key_str.as_str()]) {
            HomeConfigRead::Invalid(found, reason) => {
                assert_eq!(found, missing_key_str);
                assert_eq!(reason, "key missing");
            }
            _ => panic!("missing key must be invalid"),
        }
        let _ = std::fs::remove_file(&missing_key);

        let duplicate = temp_config_path("duplicate");
        std::fs::write(
            &duplicate,
            "home_hide_recents_world_circulate=1\nhome_hide_recents_world_circulate=0\n",
        )
        .unwrap();
        let duplicate_str = duplicate.to_string_lossy().into_owned();
        match read_home_native_config(&[duplicate_str.as_str()]) {
            HomeConfigRead::Invalid(found, reason) => {
                assert_eq!(found, duplicate_str);
                assert_eq!(reason, "duplicate key");
            }
            _ => panic!("duplicate key must be invalid"),
        }
        let _ = std::fs::remove_file(&duplicate);
        let _ = std::fs::remove_file(&valid);
    }

    #[test]
    fn restore_disposition_covers_all_states() {
        assert_eq!(
            restore_disposition(Some(PatchWordState::Applied), false),
            RestoreDisposition::Restore
        );
        assert_eq!(
            restore_disposition(Some(PatchWordState::Applied), true),
            RestoreDisposition::ClearDisabled
        );
        assert_eq!(
            restore_disposition(Some(PatchWordState::Reverted), false),
            RestoreDisposition::ClearDisabled
        );
        assert_eq!(
            restore_disposition(Some(PatchWordState::Mixed), false),
            RestoreDisposition::RefuseFailClosed
        );
        assert_eq!(
            restore_disposition(Some(PatchWordState::Unknown), false),
            RestoreDisposition::RefuseFailClosed
        );
        assert_eq!(
            restore_disposition(None, true),
            RestoreDisposition::ClearDisabled
        );
        assert_eq!(
            restore_disposition(None, false),
            RestoreDisposition::RefuseFailClosed
        );
    }

    #[test]
    fn fail_closed_latch_blocks_restore_and_clears_protected_ranges() {
        let _guard = GLOBAL_STATE_TEST_LOCK.lock().unwrap();
        HOME_FAILED_CLOSED.store(false, Ordering::Release);
        let world = &HOME_FEATURE_STATES[HOME_FEATURE_WORLD];
        world
            .status
            .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
        replace_protected_ranges(vec![ProtectedRange {
            start: 0x1000,
            end: 0x2000,
        }]);
        mark_home_failed_closed("test mixed target instruction", None);
        assert!(HOME_FAILED_CLOSED.load(Ordering::Acquire));
        assert_eq!(feature_status(HOME_FEATURE_WORLD), HOME_STATUS_PATCH_FAILED);
        let ranges = HOME_PROTECTED_RANGES.lock().unwrap();
        assert!(ranges.is_empty());
        drop(ranges);
        assert_eq!(
            restore_home_feature_locked(HOME_FEATURE_WORLD),
            HOME_STATUS_PATCH_FAILED
        );
        assert_eq!(feature_status(HOME_FEATURE_WORLD), HOME_STATUS_PATCH_FAILED);
        HOME_FAILED_CLOSED.store(false, Ordering::Release);
        world
            .status
            .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
    }

    #[test]
    fn unsupported_identity_helpers_match_only_exact_triple() {
        let _guard = GLOBAL_STATE_TEST_LOCK.lock().unwrap();
        clear_home_unsupported_mapping();
        assert!(!home_unsupported_matches(0x1000, 0x2000, 0x3000));
        set_home_unsupported_mapping(0x1000, 0x2000, 0x3000);
        assert!(home_unsupported_matches(0x1000, 0x2000, 0x3000));
        assert!(!home_unsupported_matches(0x1001, 0x2000, 0x3000));
        assert!(!home_unsupported_matches(0x1000, 0x2001, 0x3000));
        assert!(!home_unsupported_matches(0x1000, 0x2000, 0x3001));
        clear_home_unsupported_mapping();
        assert!(!home_unsupported_matches(0x1000, 0x2000, 0x3000));
    }

    #[test]
    fn madvise_interception_only_swallows_overlapping_dontneed() {
        let _guard = GLOBAL_STATE_TEST_LOCK.lock().unwrap();
        clear_protected_ranges();
        MADVISE_TEST_CALLS.store(0, Ordering::SeqCst);
        MADVISE_ORIGINAL.store(core::ptr::null_mut(), Ordering::Release);
        // SAFETY: 仅调用纯检查函数，原函数为空时直接返回 -1。
        assert_eq!(
            unsafe { hook_madvise(0x4000 as *mut c_void, 0x100, MADV_DONTNEED) },
            -1
        );

        MADVISE_ORIGINAL.store(fake_madvise as *mut c_void, Ordering::Release);
        let ranges = build_concrete_protected_ranges(&concrete_world_primary(0x4000), 4096);
        assert_eq!(
            ranges,
            vec![ProtectedRange {
                start: 0x4000,
                end: 0x5000
            }]
        );
        let derived = [ConcretePatch {
            addr: 0x2000,
            original: 0x3720_00a1,
            replacement: 0x1400_0005,
        }];
        let derived_ranges = build_concrete_protected_ranges(&derived, 4096);
        assert_eq!(
            derived_ranges,
            vec![ProtectedRange {
                start: 0x2000,
                end: 0x3000
            }]
        );
        replace_protected_ranges(ranges);

        // SAFETY: 使用测试伪造的 ABI 兼容原函数指针；参数边界由被测函数检查。
        assert_eq!(
            unsafe { hook_madvise(0x4800 as *mut c_void, 0x100, MADV_DONTNEED) },
            0
        );
        assert_eq!(MADVISE_TEST_CALLS.load(Ordering::SeqCst), 0);
        // SAFETY: 同上，测试部分重叠区间。
        assert_eq!(
            unsafe { hook_madvise(0x3f00 as *mut c_void, 0x200, MADV_DONTNEED) },
            0
        );
        assert_eq!(MADVISE_TEST_CALLS.load(Ordering::SeqCst), 0);
        // SAFETY: 同上，不重叠调用必须转发原函数。
        assert_eq!(
            unsafe { hook_madvise(0x5000 as *mut c_void, 0x100, MADV_DONTNEED) },
            77
        );
        assert_eq!(MADVISE_TEST_CALLS.load(Ordering::SeqCst), 1);
        // SAFETY: 非 MADV_DONTNEED 不得拦截。
        assert_eq!(
            unsafe { hook_madvise(0x4800 as *mut c_void, 0x100, 3) },
            77
        );
        assert_eq!(MADVISE_TEST_CALLS.load(Ordering::SeqCst), 2);
        // SAFETY: NULL / 零长度 / 溢出参数必须原样转发。
        assert_eq!(
            unsafe { hook_madvise(core::ptr::null_mut(), 0x100, MADV_DONTNEED) },
            77
        );
        assert_eq!(
            unsafe { hook_madvise(0x4800 as *mut c_void, 0, MADV_DONTNEED) },
            77
        );
        assert_eq!(
            unsafe { hook_madvise(usize::MAX as *mut c_void, 8, MADV_DONTNEED) },
            77
        );
        assert_eq!(MADVISE_TEST_CALLS.load(Ordering::SeqCst), 5);
        clear_protected_ranges();
        // SAFETY: 清空受保护区间后重叠地址也应转发。
        assert_eq!(
            unsafe { hook_madvise(0x4800 as *mut c_void, 0x100, MADV_DONTNEED) },
            77
        );
        assert_eq!(MADVISE_TEST_CALLS.load(Ordering::SeqCst), 6);
        MADVISE_ORIGINAL.store(core::ptr::null_mut(), Ordering::Release);
    }

    #[test]
    fn native_init_rejects_null_entries_without_panicking() {
        assert!(native_init(core::ptr::null()).is_none());
    }

    fn template_site(sig: &'static AotSignature, hit: usize) -> TemplateSite<'static> {
        let plan = select_signature_plan(sig, hit, 4096).expect("expected single-page plan");
        TemplateSite { sig, hit, plan }
    }

    fn drawer_template_sites(hits: [usize; 4]) -> [TemplateSite<'static>; 4] {
        [
            template_site(
                &AOT_SIGNATURES[HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX],
                hits[0],
            ),
            template_site(
                &AOT_SIGNATURES[HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX],
                hits[1],
            ),
            template_site(
                &AOT_SIGNATURES[HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX],
                hits[2],
            ),
            template_site(
                &AOT_SIGNATURES[HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX],
                hits[3],
            ),
        ]
    }

    fn stamp_drawer_original_words(hits: [usize; 4]) {
        stamp_words(hits[0], &DRAWER_TOP_WORDS);
        stamp_words(hits[1], &DRAWER_EARLY_WORDS);
        stamp_words(hits[2], &DRAWER_THIRD_WORDS);
        stamp_words(hits[3], &DRAWER_CONFIG_WORDS);
    }

    #[test]
    fn feature_selection_matches_template_windows_across_build_variants() {
        let world = &HOME_FEATURE_SPECS[HOME_FEATURE_WORLD];
        let mut world_volatile = WORLD_WORDS;
        world_volatile[2] ^= 0x03ff_ffff;
        for &idx in &[5usize, 8, 11, 19, 22] {
            world_volatile[idx] ^= 0x003f_fc00;
        }
        let world_cases = [
            &WORLD_WORDS,
            &WORLD_WORDS_1029,
            &WORLD_WORDS_8244,
            &world_volatile,
        ];
        for words in world_cases {
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let hit = base + 0x100;
            stamp_words(hit, words);
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            assert_eq!(
                select_unique_feature_sites(world, AOT_SIGNATURES, base, 8192, &backend),
                FeatureChoice::One { hits: vec![hit] }
            );
        }

        let mut top_volatile = DRAWER_TOP_WORDS;
        top_volatile[3] ^= 0x0000_0004;
        top_volatile[4] ^= 0x0000_0020;
        top_volatile[10] ^= 0x0000_1000;
        top_volatile[14] ^= 0x0000_0020;
        top_volatile[15] ^= 0x0000_0020;
        let mut early_volatile = DRAWER_EARLY_WORDS;
        early_volatile[7] ^= 0x0000_1000;
        early_volatile[9] ^= 0x0000_0004;
        early_volatile[14] ^= 0x0000_1000;
        early_volatile[18] ^= 0x0000_0020;
        early_volatile[19] ^= 0x0000_0020;
        let mut config_volatile = DRAWER_CONFIG_WORDS;
        config_volatile[1] ^= 0x0000_1000;
        config_volatile[6] ^= 0x0000_0020;
        let mut third_volatile = DRAWER_THIRD_WORDS;
        third_volatile[3] ^= 0x0000_0004;
        third_volatile[5] ^= 0x0000_0004;
        let drawer_cases = [
            (
                &DRAWER_TOP_WORDS,
                &DRAWER_EARLY_WORDS,
                &DRAWER_THIRD_WORDS,
                &DRAWER_CONFIG_WORDS,
            ),
            (
                &DRAWER_TOP_WORDS_1029,
                &DRAWER_EARLY_WORDS_1029,
                &DRAWER_THIRD_WORDS_1029,
                &DRAWER_CONFIG_WORDS,
            ),
            (
                &DRAWER_TOP_WORDS_8244,
                &DRAWER_EARLY_WORDS_8244,
                &DRAWER_THIRD_WORDS_8244,
                &DRAWER_CONFIG_WORDS_8244,
            ),
            (
                &top_volatile,
                &early_volatile,
                &third_volatile,
                &config_volatile,
            ),
        ];
        let drawer = &HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER];
        for (top, early, third, config) in drawer_cases {
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let hits = [base + 0x100, base + 0x300, base + 0x500, base + 0x700];
            stamp_words(hits[0], top);
            stamp_words(hits[1], early);
            stamp_words(hits[2], third);
            stamp_words(hits[3], config);
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            assert_eq!(
                select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
                FeatureChoice::One {
                    hits: hits.to_vec()
                }
            );
        }

        // 未知构建的固定骨架不匹配时必须跳过，不能靠版本号或邻近指令强行写入。
        let report = &HOME_FEATURE_SPECS[HOME_FEATURE_REPORT];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let hit = base + 0x100;
        stamp_words(hit, &REPORT_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(report, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::One { hits: vec![hit] }
        );

        let mut unrecognized = WORLD_WORDS;
        unrecognized[0] ^= 0x1;
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &unrecognized);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(world, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::None
        );
    }

    #[test]
    fn feature_selection_rejects_partial_shared_and_ambiguous_matches() {
        let drawer = &HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER];

        // 共享的 top / early / third 命中但缺少 config 校验站点：功能级站点不完整，必须拒绝。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &DRAWER_TOP_WORDS);
        stamp_words(base + 0x300, &DRAWER_EARLY_WORDS);
        stamp_words(base + 0x500, &DRAWER_THIRD_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );

        // 仅 config 校验站点命中：同样视为部分命中冲突。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x700, &DRAWER_CONFIG_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );

        // 空内存：没有任何站点命中。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::None
        );

        // 同一站点模板出现两次：多命中冲突。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &DRAWER_TOP_WORDS);
        stamp_words(base + 0x180, &DRAWER_TOP_WORDS);
        stamp_words(base + 0x300, &DRAWER_EARLY_WORDS);
        stamp_words(base + 0x500, &DRAWER_THIRD_WORDS);
        stamp_words(base + 0x700, &DRAWER_CONFIG_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );
        backend.with_state(|st| {
            assert!(st.logs.iter().any(|l| l.contains("multiple locations")));
        });

        // config 站点多命中：整功能冲突。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &DRAWER_TOP_WORDS);
        stamp_words(base + 0x300, &DRAWER_EARLY_WORDS);
        stamp_words(base + 0x500, &DRAWER_THIRD_WORDS);
        stamp_words(base + 0x700, &DRAWER_CONFIG_WORDS);
        stamp_words(base + 0x780, &DRAWER_CONFIG_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );

        // 功能站点表重复指向同一模板且命中同一地址：重复站点地址冲突。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &DRAWER_TOP_WORDS);
        static DUPLICATE_SITES: [usize; 2] = [
            HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX,
            HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX,
        ];
        static EMPTY_SITES: [usize; 0] = [];
        let duplicate_spec = HomeFeatureSpec {
            name: "duplicate_site",
            config_key: "duplicate_site",
            sites: &DUPLICATE_SITES,
        };
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(&duplicate_spec, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );
        backend.with_state(|st| {
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("duplicate site address")));
        });

        let empty_spec = HomeFeatureSpec {
            name: "empty_site",
            config_key: "empty_site",
            sites: &EMPTY_SITES,
        };
        assert_eq!(
            select_unique_feature_sites(&empty_spec, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Invalid("feature has no sites")
        );
    }

    #[test]
    fn template_multisite_transaction_applies_and_captures_concrete_originals() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let hits = [base + 0x100, base + 0x300, base + 0x1100, base + 0x500];
        stamp_words(hits[0], &DRAWER_TOP_WORDS);
        stamp_words(hits[1], &DRAWER_EARLY_WORDS_1029);
        stamp_words(hits[2], &DRAWER_THIRD_WORDS_1029);
        stamp_words(hits[3], &DRAWER_CONFIG_WORDS);
        let sites = drawer_template_sites(hits);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);

        let concrete =
            apply_template_sites("drawer_titles", &sites, base, 8192, &backend).expect("apply");
        assert_eq!(concrete.len(), 32);
        assert_eq!(
            concrete[0],
            ConcretePatch {
                addr: hits[0],
                original: 0xaa01_03e0,
                replacement: 0xf81f_03a1,
            }
        );
        assert_eq!(
            concrete[2],
            ConcretePatch {
                addr: hits[0] + 40,
                original: 0xb84f_f001,
                replacement: 0xb84f_f022,
            }
        );
        assert_eq!(
            concrete[5],
            ConcretePatch {
                addr: hits[0] + 60,
                original: 0x3720_00a1,
                replacement: 0x3720_00a2,
            }
        );
        assert_eq!(
            concrete[10],
            ConcretePatch {
                addr: hits[1],
                original: 0xaa02_03e0,
                replacement: 0xa93f_07a2,
            }
        );
        assert_eq!(
            concrete[12],
            ConcretePatch {
                addr: hits[1] + 8,
                original: 0xaa01_03e2,
                replacement: 0xfc1a_03a0,
            }
        );
        assert_eq!(
            concrete[13],
            ConcretePatch {
                addr: hits[1] + 12,
                original: 0xf81f_83a1,
                replacement: 0xb84f_f064,
            }
        );
        assert_eq!(
            concrete[17],
            ConcretePatch {
                addr: hits[1] + 28,
                original: 0xfc1a_03a0,
                replacement: 0x5400_3840,
            }
        );
        assert_eq!(
            concrete[22],
            ConcretePatch {
                addr: hits[1] + 48,
                original: 0xf81e_03a2,
                replacement: 0x3720_0224,
            }
        );
        assert_eq!(
            concrete[24],
            ConcretePatch {
                addr: hits[1] + 56,
                original: 0xb84f_f001,
                replacement: 0x941f_f0b9,
            }
        );
        assert_eq!(
            concrete[29],
            ConcretePatch {
                addr: hits[1] + 76,
                original: 0x3620_0141,
                replacement: A64_NOP,
            }
        );
        assert_eq!(
            concrete[30],
            ConcretePatch {
                addr: hits[1] + 80,
                original: 0xaa00_03e1,
                replacement: A64_NOP,
            }
        );
        assert_eq!(
            concrete[31],
            ConcretePatch {
                addr: hits[2],
                original: 0xd27c_0020,
                replacement: 0x9100_82c0,
            }
        );
        assert_eq!(read_word(hits[0]), 0xf81f_03a1);
        assert_eq!(read_word(hits[0] + 40), 0xb84f_f022);
        assert_eq!(read_word(hits[0] + 60), 0x3720_00a2);
        assert_eq!(read_word(hits[1] + 28), 0x5400_3840);
        assert_eq!(read_word(hits[1] + 48), 0x3720_0224);
        assert_eq!(read_word(hits[1] + 56), 0x941f_f0b9);
        assert_eq!(read_word(hits[1] + 76), A64_NOP);
        assert_eq!(read_word(hits[2]), 0x9100_82c0);
        assert_eq!(read_word(hits[3]), 0xf85f_83a0);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 32);
            assert_eq!(st.flush_calls.len(), 32);
            assert_eq!(st.mprotect_calls.len(), 4);
            assert_eq!(st.page_prot.get(&base).copied(), Some(RX));
            assert_eq!(st.page_prot.get(&(base + 0x1000)).copied(), Some(RX));
            assert!(st.logs.iter().any(|l| {
                l.contains("patched & verified 32/32")
                    && l.contains("across 4 site(s) on 2 page(s)")
            }));
        });

        assert!(rewrite_concrete_patches(
            "drawer_titles",
            &concrete,
            4,
            base,
            8192,
            &backend,
            false
        ));
        for (hit, words) in [
            (hits[0], &DRAWER_TOP_WORDS[..]),
            (hits[1], &DRAWER_EARLY_WORDS_1029[..]),
            (hits[2], &DRAWER_THIRD_WORDS_1029[..]),
            (hits[3], &DRAWER_CONFIG_WORDS[..]),
        ] {
            for (i, &word) in words.iter().enumerate() {
                assert_eq!(read_word(hit + i * 4), word);
            }
        }
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 64);
            assert_eq!(st.flush_calls.len(), 64);
            assert_eq!(st.mprotect_calls.len(), 8);
            assert_eq!(st.page_prot.get(&base).copied(), Some(RX));
            assert_eq!(st.page_prot.get(&(base + 0x1000)).copied(), Some(RX));
            assert!(st.logs.iter().any(|l| {
                l.contains("restored & verified 32/32")
                    && l.contains("across 4 site(s) on 2 page(s)")
            }));
        });
    }

    #[test]
    fn multisite_preflight_mismatch_aborts_without_any_write() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let hits = [base + 0x100, base + 0x300, base + 0x1100, base + 0x500];
        stamp_drawer_original_words(hits);
        write_word(hits[2], 0xdead_beef);
        let sites = drawer_template_sites(hits);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);

        assert!(apply_template_sites("drawer_titles", &sites, base, 8192, &backend).is_none());
        assert_eq!(read_word(hits[2]), 0xdead_beef);
        assert_eq!(read_word(hits[0]), 0xaa01_03e0);
        assert_eq!(read_word(hits[0] + 40), 0xb84f_f001);
        assert_eq!(read_word(hits[1]), 0xaa02_03e0);
        assert_eq!(read_word(hits[1] + 76), 0x3620_00e1);
        assert_eq!(read_word(hits[3]), 0xf85f_83a0);
        backend.with_state(|st| {
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert!(st.mprotect_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("validation failed")));
        });
    }

    #[test]
    fn multisite_config_site_missing_aborts_without_any_write() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let hits = [base + 0x100, base + 0x300, base + 0x1100, base + 0x500];
        stamp_words(hits[0], &DRAWER_TOP_WORDS);
        stamp_words(hits[1], &DRAWER_EARLY_WORDS);
        stamp_words(hits[2], &DRAWER_THIRD_WORDS);
        // 配置校验站点模板不匹配：整功能拒绝且不写入任何字节。
        write_word(hits[3], 0xdead_beef);
        let sites = drawer_template_sites(hits);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);

        assert!(apply_template_sites("drawer_titles", &sites, base, 8192, &backend).is_none());
        assert_eq!(read_word(hits[3]), 0xdead_beef);
        assert_eq!(read_word(hits[0]), 0xaa01_03e0);
        assert_eq!(read_word(hits[1]), 0xaa02_03e0);
        assert_eq!(read_word(hits[2]), 0xd27c_0020);
        backend.with_state(|st| {
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert!(st.mprotect_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("validation failed")));
        });
    }

    #[test]
    fn multisite_add_write_failure_restores_writable_page_without_writing() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let hits = [base + 0x100, base + 0x300, base + 0x1100, base + 0x500];
        stamp_drawer_original_words(hits);
        let sites = drawer_template_sites(hits);
        // 第 1 页加写成功；第 2 页加写失败；第 1 页恢复权限成功。
        let backend = FakeBackend::new(4096, base, 8192, vec![0, -1]);

        assert!(apply_template_sites("drawer_titles", &sites, base, 8192, &backend).is_none());
        assert_eq!(read_word(hits[0]), 0xaa01_03e0);
        assert_eq!(read_word(hits[0] + 40), 0xb84f_f001);
        assert_eq!(read_word(hits[1]), 0xaa02_03e0);
        assert_eq!(read_word(hits[1] + 76), 0x3620_00e1);
        assert_eq!(read_word(hits[2]), 0xd27c_0020);
        assert_eq!(read_word(hits[3]), 0xf85f_83a0);
        backend.with_state(|st| {
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert_eq!(st.mprotect_calls.len(), 3);
            assert_eq!(st.mprotect_calls[0], (base, 4096, RX | PROT_WRITE));
            assert_eq!(
                st.mprotect_calls[1],
                (base + 0x1000, 4096, RX | PROT_WRITE)
            );
            assert_eq!(st.mprotect_calls[2], (base, 4096, RX));
            assert_eq!(st.page_prot.get(&base).copied(), Some(RX));
            assert_eq!(st.page_prot.get(&(base + 0x1000)).copied().unwrap_or(RX), RX);
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("mprotect add-write") && l.contains("failed")));
        });
    }

    #[test]
    fn multisite_permission_restore_failure_rolls_back_all_sites() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let hits = [base + 0x100, base + 0x300, base + 0x1100, base + 0x500];
        stamp_drawer_original_words(hits);
        let sites = drawer_template_sites(hits);
        // 加写两页成功；恢复第二页首次与重试均失败，第一页恢复成功；
        // 回滚重新加写两页并恢复两页权限均成功。
        let backend = FakeBackend::new(
            4096,
            base,
            8192,
            vec![0, 0, -1, -1, 0, 0, 0, 0, 0],
        );

        assert!(apply_template_sites("drawer_titles", &sites, base, 8192, &backend).is_none());
        assert_eq!(read_word(hits[0]), 0xaa01_03e0);
        assert_eq!(read_word(hits[0] + 40), 0xb84f_f001);
        assert_eq!(read_word(hits[1]), 0xaa02_03e0);
        assert_eq!(read_word(hits[1] + 76), 0x3620_00e1);
        assert_eq!(read_word(hits[2]), 0xd27c_0020);
        assert_eq!(read_word(hits[3]), 0xf85f_83a0);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 64);
            assert_eq!(st.flush_calls.len(), 64);
            assert_eq!(st.mprotect_calls.len(), 9);
            assert_eq!(st.page_prot.get(&base).copied(), Some(RX));
            assert_eq!(st.page_prot.get(&(base + 0x1000)).copied(), Some(RX));
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("rolling back 4 site(s)")));
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("rollback restored original instructions and page permissions")));
        });
    }

    #[test]
    fn probe_concrete_outcome_aggregates_multisite_word_states() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = vec![
            ConcretePatch {
                addr: base + 0x104,
                original: 0x3720_00a1,
                replacement: 0x1400_0005,
            },
            ConcretePatch {
                addr: base + 0x300,
                original: 0x3620_0141,
                replacement: A64_NOP,
            },
            ConcretePatch {
                addr: base + 0x500,
                original: 0xd27c_0020,
                replacement: 0x9100_82c0,
            },
        ];
        let backend = FakeBackend::new(4096, base, 8192, vec![]);

        for patch in &patches {
            write_word(patch.addr, patch.original);
        }
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Reverted)
        );

        for patch in &patches {
            write_word(patch.addr, patch.replacement);
        }
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Applied)
        );

        write_word(patches[2].addr, patches[2].original);
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Mixed {
                expected: 1,
                replaced: 2,
                total: 3,
            })
        );

        write_word(patches[1].addr, 0x1234_5678);
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Unknown {
                addr: patches[1].addr,
                expected: patches[1].original,
                replacement: patches[1].replacement,
                actual: 0x1234_5678,
            })
        );
    }

    #[test]
    fn feature_applied_state_protection_and_cleanup_are_per_feature() {
        let _guard = GLOBAL_STATE_TEST_LOCK.lock().unwrap();
        for feature in 0..HOME_FEATURE_COUNT {
            clear_feature_applied_locked(feature);
            clear_feature_unsupported(&HOME_FEATURE_STATES[feature]);
            HOME_FEATURE_STATES[feature]
                .enabled
                .store(false, Ordering::Release);
            HOME_FEATURE_STATES[feature]
                .from_jni
                .store(false, Ordering::Release);
            HOME_FEATURE_STATES[feature]
                .status
                .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        }
        HOME_FAILED_CLOSED.store(false, Ordering::Release);
        unlock_home_pages();
        let fake_page = 0x4000_0000usize;
        let world_patches = concrete_world_primary(fake_page);
        let drawer_patches = vec![
            ConcretePatch {
                addr: fake_page + 0x1100,
                original: 0x3720_00a1,
                replacement: 0x1400_0005,
            },
            ConcretePatch {
                addr: fake_page + 0x1200,
                original: 0x3620_0141,
                replacement: A64_NOP,
            },
            ConcretePatch {
                addr: fake_page + 0x1300,
                original: 0xd27c_0020,
                replacement: 0x9100_82c0,
            },
        ];

        // 抽屉功能必须记录 4 个站点；站点数错误、空补丁或超限补丁都必须拒绝。
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_DRAWER,
            &drawer_patches,
            0,
            fake_page,
            fake_page,
            0x2000,
        ));
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_DRAWER,
            &drawer_patches,
            3,
            fake_page,
            fake_page,
            0x2000,
        ));
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_DRAWER,
            &drawer_patches,
            HOME_FEATURE_MAX_SITES + 1,
            fake_page,
            fake_page,
            0x2000,
        ));
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_WORLD,
            &[],
            1,
            fake_page,
            fake_page,
            0x2000,
        ));
        let too_many: Vec<ConcretePatch> = (0..=HOME_FEATURE_MAX_PATCHES)
            .map(|i| ConcretePatch {
                addr: fake_page + 0x40 * i,
                original: 0x1000 + i as u32,
                replacement: 0x2000 + i as u32,
            })
            .collect();
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_WORLD,
            &too_many,
            1,
            fake_page,
            fake_page,
            0x2000,
        ));
        let overlapping = vec![
            ConcretePatch {
                addr: fake_page,
                original: 1,
                replacement: 2,
            },
            ConcretePatch {
                addr: fake_page,
                original: 3,
                replacement: 4,
            },
        ];
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_WORLD,
            &overlapping,
            1,
            fake_page,
            fake_page,
            0x2000,
        ));
        let outside = vec![ConcretePatch {
            addr: fake_page + 0x2000,
            original: 1,
            replacement: 2,
        }];
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_WORLD,
            &outside,
            1,
            fake_page,
            fake_page,
            0x2000,
        ));
        let same_word = vec![ConcretePatch {
            addr: fake_page,
            original: 1,
            replacement: 1,
        }];
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_WORLD,
            &same_word,
            1,
            fake_page,
            fake_page,
            0x2000,
        ));
        assert!(!is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]));
        assert!(!is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]));

        assert!(record_feature_applied_locked(
            HOME_FEATURE_WORLD,
            &world_patches,
            1,
            fake_page,
            fake_page,
            0x2000,
        ));
        assert!(is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]));
        assert_eq!(
            feature_applied_site_count(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]),
            1
        );
        assert_eq!(
            snapshot_feature_patches(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]),
            world_patches
        );
        // 已应用后再次提交非法记录不得破坏现有状态。
        assert!(!record_feature_applied_locked(
            HOME_FEATURE_WORLD,
            &overlapping,
            1,
            fake_page,
            fake_page,
            0x2000,
        ));
        assert!(is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]));
        assert_eq!(
            snapshot_feature_patches(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]),
            world_patches
        );

        assert!(record_feature_applied_locked(
            HOME_FEATURE_DRAWER,
            &drawer_patches,
            4,
            fake_page,
            fake_page,
            0x2000,
        ));
        assert!(is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]));
        assert_eq!(
            feature_applied_site_count(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]),
            4
        );
        assert_eq!(
            snapshot_feature_patches(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]),
            drawer_patches
        );
        refresh_home_protection_locked();
        {
            let ranges = HOME_PROTECTED_RANGES.lock().unwrap();
            assert_eq!(
                *ranges,
                vec![
                    ProtectedRange {
                        start: fake_page,
                        end: fake_page + 0x1000,
                    },
                    ProtectedRange {
                        start: fake_page + 0x1000,
                        end: fake_page + 0x2000,
                    },
                ]
            );
        }
        assert_eq!(HOME_LOCKED_PAGES.lock().unwrap().len(), 2);

        clear_feature_applied_locked(HOME_FEATURE_WORLD);
        refresh_home_protection_locked();
        assert!(!is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]));
        assert!(snapshot_feature_patches(&HOME_FEATURE_STATES[HOME_FEATURE_WORLD]).is_empty());
        assert!(is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]));
        assert_eq!(
            snapshot_feature_patches(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]),
            drawer_patches
        );
        {
            let ranges = HOME_PROTECTED_RANGES.lock().unwrap();
            assert_eq!(
                *ranges,
                vec![ProtectedRange {
                    start: fake_page + 0x1000,
                    end: fake_page + 0x2000,
                }]
            );
        }
        {
            let locked = HOME_LOCKED_PAGES.lock().unwrap();
            assert_eq!(locked.len(), 1);
            assert_eq!(locked[0].start, fake_page + 0x1000);
        }

        clear_feature_applied_locked(HOME_FEATURE_DRAWER);
        refresh_home_protection_locked();
        assert!(!is_feature_applied(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]));
        assert!(snapshot_feature_patches(&HOME_FEATURE_STATES[HOME_FEATURE_DRAWER]).is_empty());
        assert!(HOME_PROTECTED_RANGES.lock().unwrap().is_empty());
        assert!(HOME_LOCKED_PAGES.lock().unwrap().is_empty());
    }

    #[test]
    fn home_native_config_reads_both_feature_keys_and_keeps_newer_override() {
        let device = temp_config_path("dual-device");
        let external = temp_config_path("dual-external");
        let device_str = device.to_string_lossy().into_owned();
        let external_str = external.to_string_lossy().into_owned();

        std::fs::write(
            &device,
            "version=1\nupdated_at=100\nhome_hide_recents_world_circulate=1\nhome_show_drawer_titles_in_no_word=1\nhome_title_hide_report_text=1\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str()]) {
            HomeConfigRead::Loaded { path, config } => {
                assert_eq!(path, device_str);
                assert_eq!(
                    config,
                    HomeNativeConfig {
                        enabled: true,
                        show_drawer_titles: true,
                        hide_report: true,
                        updated_at: 100,
                    }
                );
            }
            _ => panic!("expected dual-key config"),
        }

        // 较新的仅含新键的外部副本覆盖旧设备副本，旧键缺省按关闭处理。
        std::fs::write(
            &external,
            "version=1\nupdated_at=200\nhome_show_drawer_titles_in_no_word=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Loaded { path, config } => {
                assert_eq!(path, external_str);
                assert_eq!(
                    config,
                    HomeNativeConfig {
                        enabled: false,
                        show_drawer_titles: false,
                        hide_report: false,
                        updated_at: 200,
                    }
                );
            }
            _ => panic!("newer external copy must override stale device copy"),
        }

        // 等时间戳保持设备副本优先。
        std::fs::write(
            &external,
            "version=1\nupdated_at=100\nhome_show_drawer_titles_in_no_word=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Loaded { path, config } => {
                assert_eq!(path, device_str);
                assert!(config.enabled);
                assert!(config.show_drawer_titles);
            }
            _ => panic!("equal timestamp must keep device priority"),
        }
        let _ = std::fs::remove_file(&device);
        let _ = std::fs::remove_file(&external);
    }

    #[test]
    fn home_diagnostics_format_is_structured_and_bounded() {
        let patch = ConcretePatch {
            addr: 0x1800,
            original: 0x1234_5678,
            replacement: 0x8765_4321,
        };
        let features = [HomeFeatureDiag {
            name: "drawer_titles",
            enabled: true,
            status: HOME_STATUS_APPLIED,
            from_jni: true,
            applied: true,
            base: 0x1000,
            exec: 0x1100,
            exec_len: 0x200,
            sites: 4,
            patches: core::slice::from_ref(&patch),
        }];
        let text = format_home_diagnostics("native_init", 123_456, 789, false, &features);
        assert!(text.contains("trigger=native_init timestamp_ms=123456 pid=789 failed_closed=0"));
        assert!(text.contains(
            "feature=drawer_titles enabled=1 status=1(APPLIED) from_jni=1 applied=1 base=0x1000 exec=0x1100 exec_len=0x200 sites=4 patches=1"
        ));
        assert!(text.contains(
            "patch feature=drawer_titles index=0 addr=0x1800 original=0x12345678 replacement=0x87654321"
        ));
        assert!(!text.contains("truncated=1"));

        // 外部触发名不能伪造额外诊断行。
        let injected = format_home_diagnostics("evil\nfeature=fake", 0, 1, true, &[]);
        assert!(!injected.contains("\nfeature=fake"));
        assert!(injected.contains("trigger=evil_feature_fake timestamp_ms=0 pid=1 failed_closed=1"));

        let many: Vec<ConcretePatch> = (0..HOME_FEATURE_MAX_PATCHES)
            .map(|index| ConcretePatch {
                addr: 0x1_0000_0000 + index * 4,
                original: 0xffff_ffff,
                replacement: 0xeeee_eeee,
            })
            .collect();
        let huge_features: Vec<HomeFeatureDiag<'_>> = (0..HOME_FEATURE_COUNT)
            .map(|_| HomeFeatureDiag {
                name: "drawer_titles",
                enabled: true,
                status: HOME_STATUS_APPLIED,
                from_jni: false,
                applied: true,
                base: usize::MAX,
                exec: usize::MAX,
                exec_len: usize::MAX,
                sites: HOME_FEATURE_MAX_SITES,
                patches: &many,
            })
            .collect();
        let huge = format_home_diagnostics("x", u128::MAX, u32::MAX, true, &huge_features);
        assert!(huge.len() <= HOME_DIAG_MAX_BYTES);
        assert!(huge.ends_with("truncated=1\n"));
    }

    #[test]
    fn home_diagnostics_atomic_write_replaces_and_rejects_bad_input() {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|duration| duration.as_nanos())
            .unwrap_or(0);
        let dir = std::env::current_dir()
            .unwrap()
            .join("target")
            .join("test-tmp")
            .join(format!("diag-{}-{nanos}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("diag.txt");
        let temp = dir.join("diag.txt.tmp");
        let path_text = path.to_string_lossy().into_owned();
        let temp_text = temp.to_string_lossy().into_owned();

        assert_eq!(
            atomic_write_home_diagnostics(&path_text, &temp_text, "first\n"),
            Ok(())
        );
        assert_eq!(std::fs::read_to_string(&path).unwrap(), "first\n");
        assert_eq!(
            atomic_write_home_diagnostics(&path_text, &temp_text, "second\n"),
            Ok(())
        );
        assert_eq!(std::fs::read_to_string(&path).unwrap(), "second\n");

        let oversize = "x".repeat(HOME_DIAG_MAX_BYTES + 1);
        assert_eq!(
            atomic_write_home_diagnostics(&path_text, &temp_text, &oversize),
            Err("oversize")
        );
        assert_eq!(std::fs::read_to_string(&path).unwrap(), "second\n");

        let missing = dir.join("missing").join("diag.txt");
        assert!(atomic_write_home_diagnostics(
            &missing.to_string_lossy(),
            &temp_text,
            "x\n"
        )
        .is_err());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn home_diagnostics_preserves_current_and_previous_process_snapshots() {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|duration| duration.as_nanos())
            .unwrap_or(0);
        let dir = std::env::current_dir()
            .unwrap()
            .join("target")
            .join("test-tmp")
            .join(format!("diag-rotate-{}-{nanos}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let current = dir.join("diag.txt");
        let temp = dir.join("diag.txt.tmp");
        let previous = dir.join("diag.previous.txt");
        let backup = dir.join("diag.previous.txt.bak");
        let current_text = current.to_string_lossy().into_owned();
        let temp_text = temp.to_string_lossy().into_owned();
        let previous_text = previous.to_string_lossy().into_owned();
        let backup_text = backup.to_string_lossy().into_owned();
        let write = |pid: u32, last: &AtomicU32, text: &str| {
            write_home_diagnostics_for_process(
                pid,
                last,
                &current_text,
                &temp_text,
                &previous_text,
                &backup_text,
                text,
            )
        };

        let process_a = AtomicU32::new(0);
        assert_eq!(write(101, &process_a, "pid=101 trigger=native_init\n"), Ok(()));
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=101 trigger=native_init\n"
        );
        assert!(!previous.exists());
        assert_eq!(write(101, &process_a, "pid=101 trigger=watchdog\n"), Ok(()));
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=101 trigger=watchdog\n"
        );
        assert!(!previous.exists());

        let process_b = AtomicU32::new(0);
        assert_eq!(write(202, &process_b, "pid=202 trigger=native_init\n"), Ok(()));
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=202 trigger=native_init\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=101 trigger=watchdog\n"
        );
        assert_eq!(write(202, &process_b, "pid=202 trigger=jni\n"), Ok(()));
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=202 trigger=jni\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=101 trigger=watchdog\n"
        );

        let process_c = AtomicU32::new(0);
        assert_eq!(write(303, &process_c, "pid=303 trigger=native_init\n"), Ok(()));
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=303 trigger=native_init\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=202 trigger=jni\n"
        );

        let oversize = "x".repeat(HOME_DIAG_MAX_BYTES + 1);
        assert_eq!(
            write(404, &AtomicU32::new(0), &oversize),
            Err("oversize")
        );
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=303 trigger=native_init\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=202 trigger=jni\n"
        );
        let _ = std::fs::remove_file(&previous);
        std::fs::create_dir_all(&previous).unwrap();
        assert_eq!(
            write(404, &AtomicU32::new(0), "pid=404 trigger=native_init\n"),
            Err("rotate_failed")
        );
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=303 trigger=native_init\n"
        );
        assert!(!backup.exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn home_diagnostics_rotation_failure_preserves_both_snapshots() {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|duration| duration.as_nanos())
            .unwrap_or(0);
        let dir = std::env::current_dir()
            .unwrap()
            .join("target")
            .join("test-tmp")
            .join(format!("diag-rotate-fail-{}-{nanos}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let current = dir.join("diag.txt");
        let temp = dir.join("diag.txt.tmp");
        let previous = dir.join("diag.previous.txt");
        let backup = dir.join("diag.previous.txt.bak");
        std::fs::write(&current, "pid=303 trigger=current\n").unwrap();
        std::fs::write(&previous, "pid=202 trigger=previous\n").unwrap();
        let current_text = current.to_string_lossy().into_owned();
        let temp_text = temp.to_string_lossy().into_owned();
        let previous_text = previous.to_string_lossy().into_owned();
        let backup_text = backup.to_string_lossy().into_owned();
        let last_pid = AtomicU32::new(0);

        let result = write_home_diagnostics_with_rename(
            404,
            &last_pid,
            &current_text,
            &temp_text,
            &previous_text,
            &backup_text,
            "pid=404 trigger=new\n",
            |from, to| {
                if from == current_text.as_str() && to == previous_text.as_str() {
                    return Err(std::io::Error::new(
                        std::io::ErrorKind::Other,
                        "injected rotation failure",
                    ));
                }
                std::fs::rename(from, to)
            },
        );

        assert_eq!(result, Err("rotate_failed"));
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=303 trigger=current\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=202 trigger=previous\n"
        );
        assert!(!temp.exists());
        assert!(!backup.exists());
        assert_eq!(last_pid.load(Ordering::Acquire), 0);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn home_diagnostics_restores_both_snapshots_when_current_replace_fails() {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|duration| duration.as_nanos())
            .unwrap_or(0);
        let dir = std::env::current_dir()
            .unwrap()
            .join("target")
            .join("test-tmp")
            .join(format!("diag-replace-fail-{}-{nanos}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let current = dir.join("diag.txt");
        let temp = dir.join("diag.txt.tmp");
        let previous = dir.join("diag.previous.txt");
        let backup = dir.join("diag.previous.txt.bak");
        std::fs::write(&current, "pid=303 trigger=current\n").unwrap();
        std::fs::write(&previous, "pid=202 trigger=previous\n").unwrap();
        let current_text = current.to_string_lossy().into_owned();
        let temp_text = temp.to_string_lossy().into_owned();
        let previous_text = previous.to_string_lossy().into_owned();
        let backup_text = backup.to_string_lossy().into_owned();
        let last_pid = AtomicU32::new(0);
        let mut inject_replace_failure = true;

        let result = write_home_diagnostics_with_rename(
            404,
            &last_pid,
            &current_text,
            &temp_text,
            &previous_text,
            &backup_text,
            "pid=404 trigger=new\n",
            |from, to| {
                if inject_replace_failure
                    && from == temp_text.as_str()
                    && to == current_text.as_str()
                {
                    inject_replace_failure = false;
                    return Err(std::io::Error::new(
                        std::io::ErrorKind::Other,
                        "injected current replace failure",
                    ));
                }
                std::fs::rename(from, to)
            },
        );

        assert_eq!(result, Err("rename_failed"));
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=303 trigger=current\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=202 trigger=previous\n"
        );
        assert!(!temp.exists());
        assert!(!backup.exists());
        assert_eq!(last_pid.load(Ordering::Acquire), 0);

        assert_eq!(
            write_home_diagnostics_for_process(
                404,
                &last_pid,
                &current_text,
                &temp_text,
                &previous_text,
                &backup_text,
                "pid=404 trigger=retry\n",
            ),
            Ok(())
        );
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=404 trigger=retry\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=303 trigger=current\n"
        );
        assert!(!backup.exists());
        assert_eq!(last_pid.load(Ordering::Acquire), 404);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn home_diagnostics_snapshot_is_captured_under_write_lock() {
        use std::sync::mpsc;
        use std::time::Duration;

        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|duration| duration.as_nanos())
            .unwrap_or(0);
        let dir = std::env::current_dir()
            .unwrap()
            .join("target")
            .join("test-tmp")
            .join(format!("diag-concurrent-{}-{nanos}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let current = dir.join("diag.txt");
        let temp = dir.join("diag.txt.tmp");
        let previous = dir.join("diag.previous.txt");
        let backup = dir.join("diag.previous.txt.bak");
        let current_text = current.to_string_lossy().into_owned();
        let temp_text = temp.to_string_lossy().into_owned();
        let previous_text = previous.to_string_lossy().into_owned();
        let backup_text = backup.to_string_lossy().into_owned();
        let lock = Mutex::new(());
        let last_pid = AtomicU32::new(0);

        let (a_snapshot_started_tx, a_snapshot_started_rx) = mpsc::channel();
        let (release_a_tx, release_a_rx) = mpsc::channel();
        let (b_ready_tx, b_ready_rx) = mpsc::channel();
        let (b_snapshot_tx, b_snapshot_rx) = mpsc::channel();
        let lock_ref = &lock;
        let last_pid_ref = &last_pid;
        let current_ref = current_text.as_str();
        let temp_ref = temp_text.as_str();
        let previous_ref = previous_text.as_str();
        let backup_ref = backup_text.as_str();

        std::thread::scope(|scope| {
            let first = scope.spawn(move || {
                persist_home_diagnostics_with(
                    lock_ref,
                    101,
                    last_pid_ref,
                    current_ref,
                    temp_ref,
                    previous_ref,
                    backup_ref,
                    "first",
                    |_| {
                        a_snapshot_started_tx.send(()).unwrap();
                        release_a_rx
                            .recv_timeout(Duration::from_secs(5))
                            .unwrap();
                        "pid=101 trigger=first\n".to_string()
                    },
                )
            });
            a_snapshot_started_rx
                .recv_timeout(Duration::from_secs(5))
                .unwrap();
            assert!(!current.exists());

            let second = scope.spawn(move || {
                b_ready_tx.send(()).unwrap();
                persist_home_diagnostics_with(
                    lock_ref,
                    202,
                    last_pid_ref,
                    current_ref,
                    temp_ref,
                    previous_ref,
                    backup_ref,
                    "second",
                    |_| {
                        b_snapshot_tx.send(()).unwrap();
                        "pid=202 trigger=second\n".to_string()
                    },
                )
            });
            b_ready_rx
                .recv_timeout(Duration::from_secs(5))
                .unwrap();
            assert!(
                b_snapshot_rx.recv_timeout(Duration::from_millis(200)).is_err(),
                "second writer must wait for the write lock before taking a snapshot"
            );

            release_a_tx.send(()).unwrap();
            assert_eq!(first.join().unwrap(), Ok::<(), &'static str>(()));
            assert_eq!(second.join().unwrap(), Ok::<(), &'static str>(()));
        });

        assert!(b_snapshot_rx.recv_timeout(Duration::from_secs(1)).is_ok());
        assert_eq!(
            std::fs::read_to_string(&current).unwrap(),
            "pid=202 trigger=second\n"
        );
        assert_eq!(
            std::fs::read_to_string(&previous).unwrap(),
            "pid=101 trigger=first\n"
        );
        assert!(!backup.exists());
        assert_eq!(last_pid.load(Ordering::Acquire), 202);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn apply_logs_verified_patch_layout_for_crash_correlation() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = two_word_concrete_patches(base);
        write_word(base, patches[0].original);
        write_word(base + 4, patches[1].original);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert!(rewrite_concrete_patches(
            "world_circulate",
            &patches,
            1,
            base,
            8192,
            &backend,
            true
        ));
        backend.with_state(|st| {
            assert!(st.logs.iter().any(|line| {
                line.contains(&format!(
                    "verified patch 1/2 addr=0x{base:x} original=0x{:08x} replacement=0x{:08x}",
                    patches[0].original, patches[0].replacement
                ))
            }));
            assert!(st.logs.iter().any(|line| {
                line.contains(&format!(
                    "verified patch 2/2 addr=0x{:x} original=0x{:08x} replacement=0x{:08x}",
                    base + 4,
                    patches[1].original,
                    patches[1].replacement
                ))
            }));
        });
    }
}
