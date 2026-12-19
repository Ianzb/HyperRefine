// SPDX-License-Identifier: LGPL-3.0-only
//! nativehook —— 桌面最近任务妙享中心按钮隐藏（原生 Hook）。
//!
//! 仅面向桌面进程（`com.miui.home`）：Flutter + Dart AOT（`libapp.so`）中
//! `ApplicationConfig.isSupportRecentsMenuEnterWorldCirculate` 门控最近任务侧边菜单的
//! 妙享中心（WorldCirculate）按钮；开关开启时把目标函数改写为恒返回 false，菜单列表
//! 不再生成该项。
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
use core::sync::atomic::{AtomicBool, AtomicPtr, AtomicUsize, Ordering};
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

static IS_HOME_PROCESS: AtomicBool = AtomicBool::new(false);
static HOME_HIDE_WORLD_CIRCULATE: AtomicBool = AtomicBool::new(false);
/// Java 入口通过 JNI 显式设置后，不让磁盘配置覆盖其启停决策。
static HOME_CONFIG_FROM_JNI: AtomicBool = AtomicBool::new(false);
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

/// 未适配/签名冲突时记录的模块身份，只有身份变化才重新扫描。
static HOME_UNSUPPORTED_BASE: AtomicUsize = AtomicUsize::new(0);
static HOME_UNSUPPORTED_EXEC: AtomicUsize = AtomicUsize::new(0);
static HOME_UNSUPPORTED_EXEC_LEN: AtomicUsize = AtomicUsize::new(0);

struct PhdrSearch {
    target: *const c_char,
}

/// 一次补丁：相对签名起点的偏移 + 期望原值 + 新值。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct AotPatch {
    offset: usize,
    expected: u32,
    replacement: u32,
}

/// 一条签名：目标模块 + 定位特征（bytes+mask，mask=0x00 为通配）与其补丁。
struct AotSignature {
    name: &'static str,
    module: &'static str,
    bytes: &'static [u8],
    mask: &'static [u8],
    patches: &'static [AotPatch],
}

/// 全匹配掩码。
const M_ALL: &[u8] = &[0xffu8; 24];

// ---- 签名表：按当前版本硬编码，版本变更即失效 ----
//
// 桌面 8.01.03.1029（RELEASE-8.01.03.1029-261123-12081903-R）：
// 实际 REDMI K90 Pro Max（Android 17 / HyperOS 4，手机）桌面包 libapp.so
// sha256=72c384bdd1518aca44b1acd842eab427ab44a9cc8d79d0e07cfb37ca4efcf76b；
// 以包体版本号识别，不按手机/平板划分。
// `ApplicationConfig.isSupportRecentsMenuEnterWorldCirculate`（libapp.so vaddr 0x142acdc）。
// 函数入口改写为 `add x0, x22, #0x30; ret`（Dart AOT false 单例恒返回 false）。
// 24 字节签名覆盖函数前 6 条指令（含相对 BL 偏移），版本不符时不会命中，保持原样。
static HOME_WORLD_CIRCULATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, // stp fp, lr, [x15, #-0x10]!
    0xfd, 0x03, 0x0f, 0xaa, // mov fp, x15
    0x8f, 0x65, 0xd8, 0x97, // bl 0xa44320
    0xe0, 0x01, 0x20, 0x37, // tbnz w0, #4, 0x142ad24
    0x41, 0x3f, 0x40, 0xf9, // ldr x1, [x26, #0x78]
    0x21, 0x5c, 0x5e, 0xf9, // ldr x1, [x1, #0x3cb8]
];
// 旧版桌面样本 8.01.02.8244（RELEASE-8.01.02.8244-260915-09172210-R，旧包体，
// 并非按手机/平板划分的签名；当前真机 K90 Pro Max 实际版本为 8.01.03.1029）：
// 同名函数（libapp.so vaddr 0x11ca77c），函数体结构相同，仅 BL 相对偏移与
// 对象池字段偏移不同，因此单独列一条精确签名（不跨版本通配）。
static HOME_WORLD_CIRCULATE_LEGACY_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, // stp fp, lr, [x15, #-0x10]!
    0xfd, 0x03, 0x0f, 0xaa, // mov fp, x15
    0x95, 0x9f, 0xe0, 0x97, // bl 0x9f25d8
    0xe0, 0x01, 0x20, 0x37, // tbnz w0, #4, 0x11ca7c4
    0x41, 0x3f, 0x40, 0xf9, // ldr x1, [x26, #0x78]
    0x21, 0xe4, 0x59, 0xf9, // ldr x1, [x1, #0x33c8]
];
// 平板桌面 8.01.03.1036（pad-8.01.03.1036.apk，libapp.so
// sha256=3a2ab6cb0316092401a8fc1b2b3deba1284382b702470311853625cc2a6b1672）：
// 同名函数（libapp.so vaddr 0x1428ffc），函数体结构与 1029/8244 相同，仅 BL
// 相对偏移不同，因此单独列一条精确签名（不跨版本通配）。
static HOME_WORLD_CIRCULATE_1036_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, // stp fp, lr, [x15, #-0x10]!
    0xfd, 0x03, 0x0f, 0xaa, // mov fp, x15
    0x8c, 0x68, 0xd8, 0x97, // bl 0xa43234
    0xe0, 0x01, 0x20, 0x37, // tbnz w0, #4, 0x1429044
    0x41, 0x3f, 0x40, 0xf9, // ldr x1, [x26, #0x78]
    0x21, 0x5c, 0x5e, 0xf9, // ldr x1, [x1, #0x3cb8]
];
static HOME_WORLD_CIRCULATE_PATCHES: &[AotPatch] = &[
    AotPatch { offset: 0, expected: 0xa9bf79fd, replacement: 0x9100c2c0 }, // add x0, x22, #0x30
    AotPatch { offset: 4, expected: 0xaa0f03fd, replacement: 0xd65f03c0 }, // ret
];
// 1036 入口位于 4 KB 页尾（0x1428ffc），入口两条补丁会跨页并被保护拒绝。
// 将 0x1429008 的条件分支改为无条件跳转到函数内原有 false 返回 0x1429034，
// 序言已执行，随后走原有 0x1429038..0x1429040 的栈恢复与返回。
static HOME_WORLD_CIRCULATE_1036_PATCHES: &[AotPatch] = &[
    AotPatch { offset: 12, expected: 0x372001e0, replacement: 0x1400000b }, // b 0x1429034
];

const HOME_AOT_INDEX: usize = 0;
const HOME_AOT_LEGACY_INDEX: usize = 1;
const HOME_AOT_1036_INDEX: usize = 2;
const HOME_AOT_INDICES: [usize; 3] = [
    HOME_AOT_INDEX,
    HOME_AOT_LEGACY_INDEX,
    HOME_AOT_1036_INDEX,
];

static AOT_SIGNATURES: &[AotSignature] = &[
    AotSignature {
        name: "home-hide-recents-world-circulate-8.01.03.1029",
        module: HOME_APP_LIB,
        bytes: HOME_WORLD_CIRCULATE_BYTES,
        mask: M_ALL,
        patches: HOME_WORLD_CIRCULATE_PATCHES,
    },
    AotSignature {
        name: "home-hide-recents-world-circulate-8.01.02.8244",
        module: HOME_APP_LIB,
        bytes: HOME_WORLD_CIRCULATE_LEGACY_BYTES,
        mask: M_ALL,
        patches: HOME_WORLD_CIRCULATE_PATCHES,
    },
    AotSignature {
        name: "home-hide-recents-world-circulate-8.01.03.1036",
        module: HOME_APP_LIB,
        bytes: HOME_WORLD_CIRCULATE_1036_BYTES,
        mask: M_ALL,
        patches: HOME_WORLD_CIRCULATE_1036_PATCHES,
    },
];

/// 各签名是否已完整应用（仅完整写入、写后校验且权限恢复成功后置位）。
static AOT_APPLIED: [AtomicBool; 3] = [
    AtomicBool::new(false),
    AtomicBool::new(false),
    AtomicBool::new(false),
];
/// 串行化 AOT 补丁的定位、校验、写入与标记，避免并发重复写入或交叉回滚。
static AOT_LOCK: Mutex<()> = Mutex::new(());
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

static HOME_STATUS: AtomicUsize = AtomicUsize::new(HOME_STATUS_DISABLED as usize);
static HOME_APPLIED_INDEX: AtomicUsize = AtomicUsize::new(usize::MAX);
static HOME_HIT_ADDR: AtomicUsize = AtomicUsize::new(0);
static HOME_APPLIED_BASE: AtomicUsize = AtomicUsize::new(0);
static HOME_APPLIED_EXEC: AtomicUsize = AtomicUsize::new(0);
static HOME_APPLIED_EXEC_LEN: AtomicUsize = AtomicUsize::new(0);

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
    if sig.patches.is_empty() {
        return Err("empty patch set");
    }
    for (i, patch) in sig.patches.iter().enumerate() {
        if patch.expected == patch.replacement {
            return Err("patch replacement equals expected");
        }
        if patch.offset & 3 != 0 {
            return Err("unaligned patch offset");
        }
        let Some(end) = patch.offset.checked_add(4) else {
            return Err("patch offset overflow");
        };
        if end > sig.bytes.len() {
            return Err("patch offset outside signature");
        }
        for prev in &sig.patches[..i] {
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

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum SignatureChoice {
    None,
    One { idx: usize, hit: usize },
    Conflict,
    Invalid(&'static str),
}

/// 扫描一组签名并强制唯一性：同签名多命中或任意两条同时命中都视为冲突且拒绝写入。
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
    OffsetOutsideSignature {
        offset: usize,
        sig_len: usize,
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
            ProbeFailure::OffsetOutsideSignature { offset, sig_len } => {
                format!("patch offset {offset} outside signature len {sig_len}")
            }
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

/// 详细版只读探测：返回可观测的失败原因或混合/未知指令细节，供终态日志记录一次。
fn probe_signature_outcome<B: PatchBackend>(
    sig: &AotSignature,
    hit_addr: usize,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> Result<ProbeOutcome, ProbeFailure> {
    validate_signature(sig).map_err(ProbeFailure::InvalidSignature)?;
    if hit_addr == 0 || exec_len == 0 {
        return Err(ProbeFailure::MissingTargetOrExec);
    }
    let exec_end = exec.checked_add(exec_len).ok_or(ProbeFailure::RangeOverflow)?;
    let count = sig.patches.len();
    let mut words = Vec::with_capacity(count);
    for patch in sig.patches {
        let addr = hit_addr
            .checked_add(patch.offset)
            .ok_or(ProbeFailure::RangeOverflow)?;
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
        if patch
            .offset
            .checked_add(4)
            .map_or(true, |end| end > sig.bytes.len())
        {
            return Err(ProbeFailure::OffsetOutsideSignature {
                offset: patch.offset,
                sig_len: sig.bytes.len(),
            });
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
    for (patch, &word) in sig.patches.iter().zip(words.iter()) {
        if word == patch.expected {
            expected_count += 1;
        } else if word == patch.replacement {
            replaced_count += 1;
        } else {
            let addr = hit_addr + patch.offset;
            return Ok(ProbeOutcome::Unknown {
                addr,
                expected: patch.expected,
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
fn classify_patch_words(patches: &[AotPatch], words: &[u32]) -> PatchWordState {
    if patches.is_empty() || patches.len() != words.len() {
        return PatchWordState::Unknown;
    }
    let mut expected = 0usize;
    let mut replaced = 0usize;
    for (patch, &word) in patches.iter().zip(words.iter()) {
        if word == patch.expected {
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

/// 只读检查一条签名当前的目标指令字，读取前先验证范围与 `/proc/self/maps` 可读覆盖。
#[cfg(test)]
fn probe_signature_state<B: PatchBackend>(
    sig: &AotSignature,
    hit_addr: usize,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> Option<PatchWordState> {
    probe_signature_outcome(sig, hit_addr, exec, exec_len, backend)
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

fn build_protected_ranges(sig: &AotSignature, hit_addr: usize, page: usize) -> Vec<ProtectedRange> {
    let mut ranges = Vec::new();
    if hit_addr == 0 || !page.is_power_of_two() || page < 4 {
        return ranges;
    }
    for patch in sig.patches {
        let Some(addr) = hit_addr.checked_add(patch.offset) else {
            continue;
        };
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

fn set_home_protected_ranges(sig: &AotSignature, hit_addr: usize) {
    replace_protected_ranges(build_protected_ranges(sig, hit_addr, page_size()));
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

/// 事务化改写一条签名的全部补丁（应用=expected→replacement，恢复=replacement→expected）。
/// 先完成签名、范围、映射、权限与当前指令字全部只读校验，再临时加写；写入后回读，
/// 失败回滚，原权限恢复成功才算成功。
fn rewrite_signature_patches<B: PatchBackend>(
    sig: &AotSignature,
    hit: *mut u8,
    exec: usize,
    exec_len: usize,
    backend: &B,
    forward: bool,
) -> bool {
    let hit_addr = hit as usize;
    let op = if forward { "apply" } else { "restore" };
    if hit_addr == 0 {
        backend.log(&format!("AOT: {} validation failed: null target", sig.name));
        return false;
    }
    if exec_len == 0 {
        backend.log(&format!("AOT: {} validation failed: empty exec segment", sig.name));
        return false;
    }
    let Some(exec_end) = exec.checked_add(exec_len) else {
        backend.log(&format!("AOT: {} validation failed: exec segment overflow", sig.name));
        return false;
    };
    if let Err(reason) = validate_signature(sig) {
        backend.log(&format!("AOT: {} signature invalid: {reason}", sig.name));
        return false;
    }

    let mut patches: Vec<PlannedPatch> = Vec::with_capacity(sig.patches.len());
    for p in sig.patches {
        let Some(addr) = hit_addr.checked_add(p.offset) else {
            backend.log(&format!("AOT: {} validation failed: patch address overflow", sig.name));
            return false;
        };
        let Some(target_end) = addr.checked_add(4) else {
            backend.log(&format!("AOT: {} validation failed: patch range overflow", sig.name));
            return false;
        };
        if addr < exec || target_end > exec_end {
            backend.log(&format!(
                "AOT: {} validation failed: target 0x{addr:x}..0x{target_end:x} outside exec 0x{exec:x}..0x{exec_end:x}",
                sig.name
            ));
            return false;
        }
        if addr & 3 != 0 {
            backend.log(&format!(
                "AOT: {} validation failed: unaligned patch address 0x{addr:x}",
                sig.name
            ));
            return false;
        }
        if p.offset.checked_add(4).map_or(true, |end| end > sig.bytes.len()) {
            backend.log(&format!(
                "AOT: {} validation failed: patch offset {} outside signature",
                sig.name, p.offset
            ));
            return false;
        }
        let overlaps = patches.iter().any(|prev| {
            prev.addr
                .checked_add(4)
                .map_or(true, |prev_end| addr < prev_end && prev.addr < target_end)
        });
        if overlaps {
            backend.log(&format!(
                "AOT: {} validation failed: overlapping patches at 0x{addr:x}",
                sig.name
            ));
            return false;
        }
        patches.push(PlannedPatch {
            addr,
            expected: if forward { p.expected } else { p.replacement },
            replacement: if forward { p.replacement } else { p.expected },
        });
    }

    let page = backend.page_size();
    if !page.is_power_of_two() || page < 4 {
        backend.log(&format!(
            "AOT: {} validation failed: invalid page size 0x{page:x}",
            sig.name
        ));
        return false;
    }
    let page_start = patches[0].addr & !(page - 1);
    let Some(page_end) = page_start.checked_add(page) else {
        backend.log(&format!("AOT: {} validation failed: page range overflow", sig.name));
        return false;
    };
    for pp in &patches {
        let Some(target_end) = pp.addr.checked_add(4) else {
            backend.log(&format!("AOT: {} validation failed: patch range overflow", sig.name));
            return false;
        };
        if pp.addr < page_start || target_end > page_end {
            backend.log(&format!(
                "AOT: {} validation failed: cross-page patch at 0x{:x} spanning 0x{page_start:x}..0x{page_end:x}, skip patch",
                sig.name, pp.addr
            ));
            return false;
        }
    }
    let Some(first_map) = backend.mapping(page_start) else {
        backend.log(&format!(
            "AOT: {} validation failed: no mapping for 0x{page_start:x}, skip patch",
            sig.name
        ));
        return false;
    };
    let Some(last_map) = backend.mapping(page_end - 1) else {
        backend.log(&format!(
            "AOT: {} validation failed: no mapping for 0x{:x}, skip patch",
            sig.name,
            page_end - 1
        ));
        return false;
    };
    if first_map.prot != last_map.prot {
        backend.log(&format!(
            "AOT: {} validation failed: mapping protection changes within 0x{page_start:x}..0x{page_end:x}, skip patch",
            sig.name
        ));
        return false;
    }
    if first_map.start > page_start
        || first_map.end < page_end
        || last_map.start > page_start
        || last_map.end < page_end
    {
        backend.log(&format!(
            "AOT: {} validation failed: mapping does not cover page 0x{page_start:x}..0x{page_end:x}, skip patch",
            sig.name
        ));
        return false;
    }
    if first_map.prot & PROT_READ == 0 {
        backend.log(&format!(
            "AOT: {} validation failed: mapping 0x{page_start:x} not readable, skip patch",
            sig.name
        ));
        return false;
    }

    // 只读阶段：全部补丁的当前指令必须与期望值一致；失败不写任何字节。
    for pp in &patches {
        let Some(cur) = backend.read_u32(pp.addr) else {
            backend.log(&format!(
                "AOT: {} validation failed at 0x{:x}: target unreadable",
                sig.name, pp.addr
            ));
            return false;
        };
        if cur != pp.expected {
            backend.log(&format!(
                "AOT: {} validation failed at 0x{:x}: expected 0x{:08x}, got 0x{cur:08x}",
                sig.name, pp.addr, pp.expected
            ));
            return false;
        }
    }
    let page_info = PlannedPage {
        start: page_start,
        len: page,
        original: first_map.prot,
    };

    // 权限阶段 1：临时加 W；失败不写入任何指令。
    let writable_prot = page_info.original | PROT_WRITE;
    let rc = backend.mprotect(page_info.start, page_info.len, writable_prot);
    if rc != 0 {
        backend.log(&format!(
            "AOT: {} [{op}] mprotect add-write 0x{:x} len=0x{:x} prot=0x{:x}->0x{:x} failed: {rc}",
            sig.name, page_info.start, page_info.len, page_info.original, writable_prot
        ));
        return false;
    }
    backend.log(&format!(
        "AOT: {} [{op}] mprotect add-write 0x{:x} len=0x{:x} prot=0x{:x}->0x{:x} ok (rc=0)",
        sig.name, page_info.start, page_info.len, page_info.original, writable_prot
    ));

    // 权限阶段 2：写入全部补丁并刷新指令缓存，然后回读校验实际字节。
    for pp in &patches {
        backend.write_u32(pp.addr, pp.replacement);
        backend.flush_icache(pp.addr, pp.addr + 4);
    }
    for pp in &patches {
        let after = backend.read_u32(pp.addr);
        if after != Some(pp.replacement) {
            let got = match after {
                Some(v) => format!("0x{v:08x}"),
                None => "unreadable".to_string(),
            };
            backend.log(&format!(
                "AOT: {} [{op}] verification failed at 0x{:x}: expected 0x{:08x}, got {got}",
                sig.name, pp.addr, pp.replacement
            ));
            for rp in patches.iter().rev() {
                backend.write_u32(rp.addr, rp.expected);
                backend.flush_icache(rp.addr, rp.addr + 4);
            }
            backend.log(&format!(
                "AOT: {} [{op}] rollback wrote original value to {}/{} patch(es)",
                sig.name,
                patches.len(),
                patches.len()
            ));
            if !restore_page(backend, &page_info, sig.name, op) {
                backend.log(&format!(
                    "AOT: {} rollback restored instructions but page 0x{:x} permissions remain writable",
                    sig.name, page_info.start
                ));
            }
            return false;
        }
    }

    // 权限阶段 3：恢复原权限；失败重试一次，仍失败则页保持可写，可直接回写原指令。
    if restore_page(backend, &page_info, sig.name, op) {
        let verb = if forward { "patched" } else { "restored" };
        backend.log(&format!(
            "AOT: {} [{op}] {verb} & verified {}/{} patch(es) at 0x{hit_addr:x}; page 0x{:x} prot=0x{:x} restored (rc=0)",
            sig.name,
            patches.len(),
            patches.len(),
            page_info.start,
            page_info.original
        ));
        return true;
    }
    for pp in patches.iter().rev() {
        backend.write_u32(pp.addr, pp.expected);
        backend.flush_icache(pp.addr, pp.addr + 4);
    }
    if restore_page(backend, &page_info, sig.name, op) {
        backend.log(&format!(
            "AOT: {} [{op}] page permission restore failed; rollback wrote original value to {}/{} patch(es) and restored page 0x{:x}",
            sig.name,
            patches.len(),
            patches.len(),
            page_info.start
        ));
    } else {
        backend.log(&format!(
            "AOT: {} rollback restored instructions but page 0x{:x} permissions remain writable",
            sig.name, page_info.start
        ));
    }
    false
}

/// 应用补丁：原指令 expected → replacement。
fn apply_signature_patches<B: PatchBackend>(
    sig: &AotSignature,
    hit: *mut u8,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> bool {
    rewrite_signature_patches(sig, hit, exec, exec_len, backend, true)
}

/// 恢复补丁：replacement → 原指令 expected。
fn restore_signature_patches<B: PatchBackend>(
    sig: &AotSignature,
    hit: *mut u8,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> bool {
    rewrite_signature_patches(sig, hit, exec, exec_len, backend, false)
}

/// 串行化执行一条签名的定位与事务补丁；只有完整成功才标记已应用。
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
    if !apply_signature_patches(sig, hit, exec, exec_len, backend) {
        backend.log(&format!("AOT: {} patch failed, not marked applied", sig.name));
        return false;
    }
    applied.store(true, Ordering::Release);
    backend.log(&format!(
        "AOT: {} patched {}/{}",
        sig.name,
        sig.patches.len(),
        sig.patches.len()
    ));
    true
}

fn execute_aot_signature(
    idx: usize,
    sig: &AotSignature,
    resolve: impl FnOnce() -> Option<(*mut u8, usize, usize)>,
) -> bool {
    execute_aot_signature_with(&AOT_LOCK, &AOT_APPLIED, idx, sig, resolve, &RealBackend)
}

/// 桌面模块首次定位到 libapp.so 的日志去重标记。
static HOME_MODULE_LOGGED: AtomicBool = AtomicBool::new(false);

const HOME_CONFIG_MAX_BYTES: usize = 64 * 1024;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct HomeNativeConfig {
    enabled: bool,
    updated_at: u64,
}

/// 解析原生配置文件：只认开关与可选 `updated_at`，无文件/缺键/非法值均按关闭处理。
fn parse_home_native_config_entry(text: &str) -> Result<Option<HomeNativeConfig>, &'static str> {
    let mut value: Option<bool> = None;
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
        if key != HOME_CONFIG_KEY {
            continue;
        }
        if value.is_some() {
            return Err("duplicate key");
        }
        let normalized = raw_value.trim().to_ascii_lowercase();
        value = Some(match normalized.as_str() {
            "1" | "true" | "on" => true,
            "0" | "false" | "off" => false,
            _ => return Err("invalid boolean value"),
        });
    }
    Ok(value.map(|enabled| HomeNativeConfig {
        enabled,
        updated_at: updated_at.unwrap_or(0),
    }))
}

#[cfg(test)]
fn parse_home_native_config(text: &str) -> Result<Option<bool>, &'static str> {
    parse_home_native_config_entry(text).map(|config| config.map(|entry| entry.enabled))
}

enum HomeConfigRead {
    Enabled(String),
    Disabled(String),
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
        Some((path, config)) => {
            if config.enabled {
                HomeConfigRead::Enabled(path)
            } else {
                HomeConfigRead::Disabled(path)
            }
        }
        None => HomeConfigRead::Missing,
    }
}

/// 纯原生桌面入口的配置读取：任何失败/缺省均 fail-closed 为关闭，并记录命中的路径与结果。
fn reload_home_native_config(trigger: &str) -> bool {
    let outcome = read_home_native_config(HOME_CONFIG_PATHS);
    let enabled = match outcome {
        HomeConfigRead::Enabled(path) => {
            log(&format!(
                "home: native config [{trigger}] path={path} {HOME_CONFIG_KEY}=1"
            ));
            HOME_HIDE_WORLD_CIRCULATE.store(true, Ordering::Release);
            true
        }
        HomeConfigRead::Disabled(path) => {
            log(&format!(
                "home: native config [{trigger}] path={path} {HOME_CONFIG_KEY}=0"
            ));
            HOME_HIDE_WORLD_CIRCULATE.store(false, Ordering::Release);
            false
        }
        HomeConfigRead::Missing => {
            log(&format!(
                "home: native config [{trigger}] {HOME_CONFIG_FILE} not found in {} candidates; fail-closed {HOME_CONFIG_KEY}=0",
                HOME_CONFIG_PATHS.len()
            ));
            HOME_HIDE_WORLD_CIRCULATE.store(false, Ordering::Release);
            false
        }
        HomeConfigRead::Invalid(path, reason) => {
            log(&format!(
                "home: native config [{trigger}] invalid at {path}: {reason}; fail-closed {HOME_CONFIG_KEY}=0"
            ));
            HOME_HIDE_WORLD_CIRCULATE.store(false, Ordering::Release);
            false
        }
    };
    notify_home_watchdog();
    enabled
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
    if HOME_CONFIG_FROM_JNI.load(Ordering::Acquire) {
        return;
    }
    let enabled = reload_home_native_config("config-watch");
    if enabled {
        let status = apply_home_aot();
        log(&format!(
            "home: config-watch apply status={} ({})",
            home_status_name(status),
            status
        ));
    } else if HOME_APPLIED_INDEX.load(Ordering::Acquire) != usize::MAX {
        let status = restore_home_aot();
        log(&format!(
            "home: config-watch restore status={} ({})",
            home_status_name(status),
            status
        ));
    } else {
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
    }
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

/// 补丁成功后仅对目标指令所在页做 best-effort mlock，失败由 watch 线程重打兜底。
fn lock_home_pages(sig: &AotSignature, hit_addr: usize) {
    let page = page_size();
    if !page.is_power_of_two() || page < 4 {
        return;
    }
    let mut locked = match HOME_LOCKED_PAGES.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    for patch in sig.patches {
        let Some(addr) = hit_addr.checked_add(patch.offset) else {
            continue;
        };
        let start = addr & !(page - 1);
        if locked.iter().any(|p| p.start == start) {
            continue;
        }
        if locked.len() >= HOME_MAX_LOCKED_PAGES {
            continue;
        }
        let rc = lock_memory_page(start, page);
        if rc == 0 {
            locked.push(HomeLockedPage { start, len: page });
        } else if !HOME_MLOCK_FAILED_LOGGED.swap(true, Ordering::AcqRel) {
            log(&format!(
                "home: mlock 0x{start:x} failed ({rc}), watchdog remains the fallback"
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

fn home_unsupported_matches(base: usize, exec: usize, exec_len: usize) -> bool {
    base != 0
        && exec != 0
        && exec_len != 0
        && HOME_UNSUPPORTED_BASE.load(Ordering::Acquire) == base
        && HOME_UNSUPPORTED_EXEC.load(Ordering::Acquire) == exec
        && HOME_UNSUPPORTED_EXEC_LEN.load(Ordering::Acquire) == exec_len
}

fn set_home_unsupported_mapping(base: usize, exec: usize, exec_len: usize) {
    HOME_UNSUPPORTED_BASE.store(base, Ordering::Release);
    HOME_UNSUPPORTED_EXEC.store(exec, Ordering::Release);
    HOME_UNSUPPORTED_EXEC_LEN.store(exec_len, Ordering::Release);
}

fn clear_home_unsupported_mapping() {
    HOME_UNSUPPORTED_BASE.store(0, Ordering::Release);
    HOME_UNSUPPORTED_EXEC.store(0, Ordering::Release);
    HOME_UNSUPPORTED_EXEC_LEN.store(0, Ordering::Release);
}

fn clear_home_applied_state_locked() {
    let idx = HOME_APPLIED_INDEX.swap(usize::MAX, Ordering::AcqRel);
    if let Some(flag) = AOT_APPLIED.get(idx) {
        flag.store(false, Ordering::Release);
    }
    HOME_HIT_ADDR.store(0, Ordering::Release);
    HOME_APPLIED_BASE.store(0, Ordering::Release);
    HOME_APPLIED_EXEC.store(0, Ordering::Release);
    HOME_APPLIED_EXEC_LEN.store(0, Ordering::Release);
    clear_protected_ranges();
}

fn record_home_applied_locked(idx: usize, hit: usize, base: usize, exec: usize, exec_len: usize) {
    HOME_APPLIED_INDEX.store(idx, Ordering::Release);
    HOME_HIT_ADDR.store(hit, Ordering::Release);
    HOME_APPLIED_BASE.store(base, Ordering::Release);
    HOME_APPLIED_EXEC.store(exec, Ordering::Release);
    HOME_APPLIED_EXEC_LEN.store(exec_len, Ordering::Release);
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
    HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
    notify_home_watchdog();
}

/// 桌面进程：只有开关开启时才应用最近任务补丁。
/// 返回 HOME_STATUS_*，明确区分等待模块、版本未适配、补丁失败与已生效。
fn apply_home_aot() -> i32 {
    let _guard = lock_home_patch();
    apply_home_aot_locked()
}

fn apply_home_aot_locked() -> i32 {
    if !IS_HOME_PROCESS.load(Ordering::Acquire) {
        return HOME_STATUS_NOT_PROCESS;
    }
    if !HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire) {
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
        HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
        return HOME_STATUS_PATCH_FAILED;
    }
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        clear_home_unsupported_mapping();
        if HOME_APPLIED_INDEX.load(Ordering::Acquire) != usize::MAX {
            log("home: libapp.so no longer mapped; clearing stale applied state");
            clear_home_applied_state_locked();
            unlock_home_pages();
        }
        let prev = HOME_STATUS.load(Ordering::Acquire) as i32;
        if prev != HOME_STATUS_WAITING_MODULE {
            log("home: libapp.so not loaded yet; waiting for load callback / retry");
        }
        HOME_STATUS.store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        return HOME_STATUS_WAITING_MODULE;
    }
    if home_unsupported_matches(base, exec, exec_len) {
        HOME_STATUS.store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
        return HOME_STATUS_UNSUPPORTED;
    }
    if HOME_UNSUPPORTED_BASE.load(Ordering::Acquire) != 0 {
        clear_home_unsupported_mapping();
        log("home: libapp.so mapping identity changed; clearing unsupported marker and rescanning");
    }
    let applied_idx = HOME_APPLIED_INDEX.load(Ordering::Acquire);
    if applied_idx != usize::MAX {
        let flag_applied = AOT_APPLIED
            .get(applied_idx)
            .map(|flag| flag.load(Ordering::Acquire))
            .unwrap_or(false);
        if !flag_applied {
            clear_home_applied_state_locked();
            unlock_home_pages();
        } else {
            let hit = HOME_HIT_ADDR.load(Ordering::Acquire);
            let same_mapping = base == HOME_APPLIED_BASE.load(Ordering::Acquire)
                && exec == HOME_APPLIED_EXEC.load(Ordering::Acquire)
                && exec_len == HOME_APPLIED_EXEC_LEN.load(Ordering::Acquire);
            if same_mapping && hit != 0 {
                let sig = AOT_SIGNATURES.get(applied_idx);
                let probe = match sig {
                    Some(s) => probe_signature_outcome(s, hit, exec, exec_len, &RealBackend),
                    None => Err(ProbeFailure::InvalidSignature(
                        "applied signature index out of range",
                    )),
                };
                match probe {
                    Ok(ProbeOutcome::Applied) => {
                        HOME_STATUS.store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                        return HOME_STATUS_APPLIED;
                    }
                    Ok(ProbeOutcome::Reverted) => {
                        let Some(sig) = sig else {
                            HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                            return HOME_STATUS_PATCH_FAILED;
                        };
                        log("home: target instruction reverted while enabled; re-applying");
                        AOT_APPLIED[applied_idx].store(false, Ordering::Release);
                        let ok = execute_aot_signature(applied_idx, sig, || {
                            Some((hit as *mut u8, exec, exec_len))
                        });
                        if ok {
                            record_home_applied_locked(applied_idx, hit, base, exec, exec_len);
                            lock_home_pages(sig, hit);
                            set_home_protected_ranges(sig, hit);
                            clear_home_unsupported_mapping();
                            HOME_STATUS.store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                            log(&format!(
                                "home: patch re-applied & verified ({}) via {}",
                                sig.patches.len(),
                                sig.name
                            ));
                            return HOME_STATUS_APPLIED;
                        }
                        clear_home_applied_state_locked();
                        unlock_home_pages();
                        HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                        log(&format!(
                            "home: patch re-apply failed for {}; not marked applied",
                            sig.name
                        ));
                        return HOME_STATUS_PATCH_FAILED;
                    }
                    Ok(outcome) => {
                        let detail = match sig {
                            Some(sig) => format!(
                                "sig={} hit=0x{hit:x} {}",
                                sig.name,
                                outcome.describe()
                            ),
                            None => format!("hit=0x{hit:x} {}", outcome.describe()),
                        };
                        mark_home_failed_closed("mixed/unknown target instruction", Some(&detail));
                        unlock_home_pages();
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
                            log("home: libapp.so changed during patch validation; rescanning");
                            clear_home_applied_state_locked();
                            unlock_home_pages();
                            HOME_STATUS
                                .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
                            return HOME_STATUS_WAITING_MODULE;
                        }
                        let detail = match sig {
                            Some(sig) => format!(
                                "sig={} hit=0x{hit:x} exec=0x{exec:x} len=0x{exec_len:x} {}",
                                sig.name,
                                err.describe()
                            ),
                            None => format!(
                                "hit=0x{hit:x} exec=0x{exec:x} len=0x{exec_len:x} {}",
                                err.describe()
                            ),
                        };
                        mark_home_failed_closed("unreadable target instruction", Some(&detail));
                        unlock_home_pages();
                        return HOME_STATUS_PATCH_FAILED;
                    }
                }
            } else {
                log("home: libapp.so mapping changed; discarding stale applied state and rescanning");
                clear_home_applied_state_locked();
                unlock_home_pages();
            }
        }
    }
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        HOME_STATUS.store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        return HOME_STATUS_WAITING_MODULE;
    }
    if !HOME_MODULE_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: libapp.so found source=phdr base=0x{base:x} exec=0x{exec:x} len=0x{exec_len:x}"
        ));
    }
    match select_unique_signature(
        &HOME_AOT_INDICES,
        AOT_SIGNATURES,
        exec,
        exec_len,
        &RealBackend,
    ) {
        SignatureChoice::One { idx, hit } => {
            let Some(sig) = AOT_SIGNATURES.get(idx) else {
                HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                log("home: selected signature index out of range; no write attempted");
                return HOME_STATUS_PATCH_FAILED;
            };
            log(&format!(
                "home: signature matched {} at 0x{hit:x} (vaddr offset 0x{:x})",
                sig.name,
                hit.saturating_sub(base)
            ));
            let ok = execute_aot_signature(idx, sig, || Some((hit as *mut u8, exec, exec_len)));
            if ok || AOT_APPLIED[idx].load(Ordering::Acquire) {
                record_home_applied_locked(idx, hit, base, exec, exec_len);
                lock_home_pages(sig, hit);
                set_home_protected_ranges(sig, hit);
                clear_home_unsupported_mapping();
                HOME_STATUS.store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                log(&format!(
                    "home: patch applied & verified ({}/{}) via {}",
                    sig.patches.len(),
                    sig.patches.len(),
                    sig.name
                ));
                return HOME_STATUS_APPLIED;
            }
            HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
            log(&format!(
                "home: patch failed for {} (see AOT validation/mprotect logs), not marked applied",
                sig.name
            ));
            HOME_STATUS_PATCH_FAILED
        }
        SignatureChoice::Conflict => {
            set_home_unsupported_mapping(base, exec, exec_len);
            HOME_STATUS.store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
            log(&format!(
                "home: signature conflict in libapp.so (base=0x{base:x}, exec_len=0x{exec_len:x}); all writes rejected, unsupported Home build"
            ));
            HOME_STATUS_UNSUPPORTED
        }
        SignatureChoice::Invalid(_) => {
            HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
            log("home: signature validation/scan failed; no write attempted");
            HOME_STATUS_PATCH_FAILED
        }
        SignatureChoice::None => {
            set_home_unsupported_mapping(base, exec, exec_len);
            HOME_STATUS.store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
            log(&format!(
                "home: libapp.so loaded (base=0x{base:x}, exec_len=0x{exec_len:x}) but no supported signature matched; unsupported Home build, skipped"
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
fn restore_home_aot() -> i32 {
    let _guard = lock_home_patch();
    restore_home_aot_locked()
}

fn restore_home_aot_locked() -> i32 {
    if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
        HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
        return HOME_STATUS_PATCH_FAILED;
    }
    let idx = HOME_APPLIED_INDEX.load(Ordering::Acquire);
    if idx == usize::MAX {
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    if !AOT_APPLIED
        .get(idx)
        .map(|flag| flag.load(Ordering::Acquire))
        .unwrap_or(false)
    {
        clear_home_applied_state_locked();
        unlock_home_pages();
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let Some(sig) = AOT_SIGNATURES.get(idx) else {
        clear_home_applied_state_locked();
        unlock_home_pages();
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    };
    let hit = HOME_HIT_ADDR.load(Ordering::Acquire);
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    let same_mapping = base != 0
        && exec != 0
        && hit != 0
        && base == HOME_APPLIED_BASE.load(Ordering::Acquire)
        && exec == HOME_APPLIED_EXEC.load(Ordering::Acquire)
        && exec_len == HOME_APPLIED_EXEC_LEN.load(Ordering::Acquire);
    if !same_mapping {
        log("home: libapp.so unmapped or remapped during restore; clearing stale applied state");
        clear_home_applied_state_locked();
        unlock_home_pages();
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let probed_outcome = probe_signature_outcome(sig, hit, exec, exec_len, &RealBackend);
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
            if restore_signature_patches(sig, hit as *mut u8, exec, exec_len, &RealBackend) {
                clear_home_applied_state_locked();
                unlock_home_pages();
                HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
                log(&format!("home: original instructions restored via {}", sig.name));
                HOME_STATUS_DISABLED
            } else {
                HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                log("home: restore failed; patch state kept for retry");
                HOME_STATUS_PATCH_FAILED
            }
        }
        RestoreDisposition::ClearDisabled => {
            if module_changed {
                log("home: libapp.so changed during restore; clearing stale applied state");
            } else if matches!(probed, Some(PatchWordState::Reverted)) {
                log("home: target instructions already original during restore; clearing applied state");
            }
            clear_home_applied_state_locked();
            unlock_home_pages();
            HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
            HOME_STATUS_DISABLED
        }
        RestoreDisposition::RefuseFailClosed => {
            let (reason, detail) = match probed_outcome {
                Ok(outcome) => (
                    "restore refused: mixed/unknown target instruction",
                    format!(
                        "sig={} hit=0x{hit:x} {}",
                        sig.name,
                        outcome.describe()
                    ),
                ),
                Err(err) => (
                    "restore refused: unreadable target instruction",
                    format!(
                        "sig={} hit=0x{hit:x} exec=0x{exec:x} len=0x{exec_len:x} {}",
                        sig.name,
                        err.describe()
                    ),
                ),
            };
            mark_home_failed_closed(reason, Some(&detail));
            unlock_home_pages();
            HOME_STATUS_PATCH_FAILED
        }
    }
}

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
    let mut repair_pending = false;
    let mut budget_logged = false;
    loop {
        let generation = home_watchdog_generation();
        let monitor = {
            let _sync = lock_home_sync();
            if HOME_FAILED_CLOSED.load(Ordering::Acquire) {
                unlock_home_pages();
                log("home: watchdog exiting after fail-closed");
                return;
            }
            IS_HOME_PROCESS.load(Ordering::Acquire)
                && home_watchdog_should_monitor(
                    HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire),
                    HOME_APPLIED_INDEX.load(Ordering::Acquire) != usize::MAX,
                )
        };
        if !monitor {
            repair_pending = false;
            budget_logged = false;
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
        let enabled = HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire);
        let applied_idx = HOME_APPLIED_INDEX.load(Ordering::Acquire);
        if !home_watchdog_should_monitor(enabled, applied_idx != usize::MAX) {
            repair_pending = false;
            budget_logged = false;
            continue;
        }
        let _home = lock_home_patch();
        if enabled {
            if applied_idx == usize::MAX {
                if HOME_STATUS.load(Ordering::Acquire) as i32 == HOME_STATUS_UNSUPPORTED {
                    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
                    if base != 0 && exec != 0 && home_unsupported_matches(base, exec, exec_len) {
                        continue;
                    }
                    clear_home_unsupported_mapping();
                    if base != 0 && exec != 0 {
                        log("home: libapp.so mapping changed; rescanning previously unsupported build");
                    }
                }
                if !budget.allows_write() {
                    if !budget_logged {
                        budget_logged = true;
                        log(&format!(
                            "home: apply retry delayed by repair budget ({} tick(s))",
                            budget.wait_ticks()
                        ));
                    }
                    continue;
                }
                let status = apply_home_aot_locked();
                if status == HOME_STATUS_PATCH_FAILED {
                    budget.record_failure();
                    repair_pending = false;
                    budget_logged = false;
                    log(&format!(
                        "home: apply failed; retry in {} tick(s)",
                        budget.wait_ticks()
                    ));
                } else if status == HOME_STATUS_APPLIED {
                    repair_pending = false;
                    budget_logged = false;
                }
            } else {
                service_home_active_locked(&mut budget, &mut repair_pending, &mut budget_logged);
            }
        } else if applied_idx != usize::MAX {
            if !budget.allows_write() {
                if !budget_logged {
                    budget_logged = true;
                    log(&format!(
                        "home: restore retry delayed by repair budget ({} tick(s))",
                        budget.wait_ticks()
                    ));
                }
                continue;
            }
            let status = restore_home_aot_locked();
            if status == HOME_STATUS_PATCH_FAILED {
                budget.record_failure();
                budget_logged = false;
                log(&format!(
                    "home: restore failed; retry in {} tick(s)",
                    budget.wait_ticks()
                ));
            } else {
                repair_pending = false;
                budget_logged = false;
            }
        } else {
            repair_pending = false;
            budget_logged = false;
        }
    }
}

#[cfg(not(test))]
fn service_home_active_locked(
    budget: &mut HomeRepairBudget,
    repair_pending: &mut bool,
    budget_logged: &mut bool,
) {
    let idx = HOME_APPLIED_INDEX.load(Ordering::Acquire);
    if idx == usize::MAX {
        *repair_pending = false;
        *budget_logged = false;
        return;
    }
    let Some(sig) = AOT_SIGNATURES.get(idx) else {
        log("home: applied signature index out of range; clearing stale state");
        clear_home_applied_state_locked();
        unlock_home_pages();
        HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
        return;
    };
    let hit = HOME_HIT_ADDR.load(Ordering::Acquire);
    let stored_base = HOME_APPLIED_BASE.load(Ordering::Acquire);
    let stored_exec = HOME_APPLIED_EXEC.load(Ordering::Acquire);
    let stored_len = HOME_APPLIED_EXEC_LEN.load(Ordering::Acquire);
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        log("home: libapp.so unmapped while monitored; clearing cached patch state");
        clear_home_applied_state_locked();
        clear_home_unsupported_mapping();
        unlock_home_pages();
        *repair_pending = false;
        *budget_logged = false;
        HOME_STATUS.store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        return;
    }
    if hit == 0
        || base != stored_base
        || exec != stored_exec
        || exec_len != stored_len
    {
        log("home: libapp.so mapping changed; rescanning and applying");
        clear_home_applied_state_locked();
        clear_home_unsupported_mapping();
        unlock_home_pages();
        *repair_pending = false;
        if !budget.allows_write() {
            if !*budget_logged {
                *budget_logged = true;
                log(&format!(
                    "home: apply after remap delayed by repair budget ({} tick(s))",
                    budget.wait_ticks()
                ));
            }
            return;
        }
        let status = apply_home_aot_locked();
        if status == HOME_STATUS_PATCH_FAILED {
            budget.record_failure();
            *budget_logged = false;
            log(&format!(
                "home: apply after remap failed; retry in {} tick(s)",
                budget.wait_ticks()
            ));
        } else if status == HOME_STATUS_APPLIED {
            *budget_logged = false;
        }
        return;
    }
    match probe_signature_outcome(sig, hit, exec, exec_len, &RealBackend) {
        Ok(ProbeOutcome::Applied) => {
            *repair_pending = false;
            *budget_logged = false;
            HOME_STATUS.store(HOME_STATUS_APPLIED as usize, Ordering::Release);
        }
        Ok(ProbeOutcome::Reverted) => {
            if !*repair_pending {
                *repair_pending = true;
                log(&format!(
                    "home: target instruction reverted while monitored; re-applying {}",
                    sig.name
                ));
            }
            if !budget.allows_write() {
                if !*budget_logged {
                    *budget_logged = true;
                    log(&format!(
                        "home: repair budget cooling down for {} tick(s)",
                        budget.wait_ticks()
                    ));
                }
                return;
            }
            AOT_APPLIED[idx].store(false, Ordering::Release);
            let ok = execute_aot_signature(idx, sig, || {
                Some((hit as *mut u8, exec, exec_len))
            });
            if ok {
                record_home_applied_locked(idx, hit, base, exec, exec_len);
                lock_home_pages(sig, hit);
                set_home_protected_ranges(sig, hit);
                HOME_STATUS.store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                budget.record_repair();
                *repair_pending = false;
                *budget_logged = false;
                log(&format!(
                    "home: patch re-applied & verified ({}) via {}",
                    sig.patches.len(),
                    sig.name
                ));
            } else {
                clear_home_applied_state_locked();
                unlock_home_pages();
                HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                budget.record_failure();
                *repair_pending = false;
                *budget_logged = false;
                log(&format!(
                    "home: re-apply failed; retry in {} tick(s)",
                    budget.wait_ticks()
                ));
            }
        }
        Ok(outcome) => {
            let detail = format!("sig={} hit=0x{hit:x} {}", sig.name, outcome.describe());
            mark_home_failed_closed("mixed/unknown target instruction", Some(&detail));
            unlock_home_pages();
        }
        Err(err) => {
            let (now_base, now_exec, now_len) = find_module(HOME_APP_LIB);
            if now_base == 0
                || now_exec == 0
                || now_base != base
                || now_exec != exec
                || now_len != exec_len
            {
                log("home: libapp.so changed during probe; clearing stale state");
                clear_home_applied_state_locked();
                clear_home_unsupported_mapping();
                unlock_home_pages();
                *repair_pending = false;
                *budget_logged = false;
                HOME_STATUS.store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
                return;
            }
            let detail = format!(
                "sig={} hit=0x{hit:x} exec=0x{exec:x} len=0x{exec_len:x} {}",
                sig.name,
                err.describe()
            );
            mark_home_failed_closed("unreadable target instruction", Some(&detail));
            unlock_home_pages();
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
        let enabled = if HOME_CONFIG_FROM_JNI.load(Ordering::Acquire) {
            HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire)
        } else {
            reload_home_native_config("on_module_loaded")
        };
        if enabled {
            log(&format!(
                "home: on_module_loaded library={lib_name}; config enabled, applying"
            ));
            apply_home_aot();
        } else {
            log(&format!(
                "home: on_module_loaded library={lib_name}; config disabled"
            ));
            if HOME_APPLIED_INDEX.load(Ordering::Acquire) != usize::MAX {
                restore_home_aot();
            } else {
                HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
            }
        }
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
    if enabled > 1 {
        let status = HOME_STATUS.load(Ordering::Acquire) as i32;
        log(&format!(
            "home: JNI setHideWorldCirculate invalid value={enabled}; ignored, status={} ({status})",
            home_status_name(status)
        ));
        return status;
    }
    let _guard = lock_home_sync();
    HOME_CONFIG_FROM_JNI.store(true, Ordering::Release);
    let desired = enabled != 0;
    HOME_HIDE_WORLD_CIRCULATE.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_aot()
    } else {
        restore_home_aot()
    };
    log(&format!(
        "home: JNI setHideWorldCirculate={desired} -> status={} ({status})",
        home_status_name(status)
    ));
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
    HOME_STATUS.load(Ordering::Acquire) as i32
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
        let (enabled, source) = if HOME_CONFIG_FROM_JNI.load(Ordering::Acquire) {
            (HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire), "jni")
        } else {
            (reload_home_native_config("native_init"), "native_config")
        };
        log(&format!("home: native_init config source={source} enabled={enabled}"));
        if enabled {
            let status = apply_home_aot();
            log(&format!(
                "home: native_init apply status={} ({})",
                home_status_name(status),
                status
            ));
        } else {
            HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
            log("home: native_init config disabled; no patch attempted");
        }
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

    #[test]
    fn preflight_mismatch_aborts_without_any_write() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, 0xdead_beef);
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);

        assert!(!apply_signature_patches(
            sig,
            base as *mut u8,
            base,
            24,
            &backend
        ));

        assert_eq!(read_word(base), sig.patches[0].expected);
        assert_eq!(read_word(base + 4), 0xdead_beef);
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("validation failed")));
        });
    }

    #[test]
    fn preflight_out_of_exec_aborts_without_any_write() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);

        assert!(!apply_signature_patches(
            sig,
            base as *mut u8,
            base,
            4,
            &backend
        ));

        assert_eq!(read_word(base), sig.patches[0].expected);
        assert_eq!(read_word(base + 4), sig.patches[1].expected);
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("outside exec")));
        });
    }

    #[test]
    fn failure_is_not_marked_applied_and_retry_succeeds() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, 0);
        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);
        let mut resolved = 0usize;

        let first = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 24))
            },
            &backend,
        );
        assert!(!first);
        assert_eq!(resolved, 1);
        assert!(!flags[HOME_AOT_INDEX].load(Ordering::Acquire));
        assert_eq!(read_word(base), sig.patches[0].expected);
        assert_eq!(read_word(base + 4), 0);

        write_word(base + 4, sig.patches[1].expected);
        let second = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 24))
            },
            &backend,
        );
        assert!(second);
        assert_eq!(resolved, 2);
        assert!(flags[HOME_AOT_INDEX].load(Ordering::Acquire));
        assert_eq!(read_word(base), sig.patches[0].replacement);
        assert_eq!(read_word(base + 4), sig.patches[1].replacement);
    }

    #[test]
    fn cross_page_patch_aborts_without_any_write() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        // 命中地址位于页尾 (base+60)：offset 0 在 0x3c..0x40，offset 4 跨入下一页 0x40。
        write_word(base + 60, sig.patches[0].expected);
        write_word(base + 64, sig.patches[1].expected);
        let backend = FakeBackend::new(PAGE, base, 128, vec![]);

        assert!(!apply_signature_patches(
            sig,
            (base + 60) as *mut u8,
            base,
            128,
            &backend
        ));

        assert_eq!(read_word(base + 60), sig.patches[0].expected);
        assert_eq!(read_word(base + 64), sig.patches[1].expected);
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("cross-page")));
        });
    }

    #[test]
    fn cross_page_patch_aborts_on_4k_page_without_any_write() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = PageAlignedMemory::new();
        let page = mem.0.as_ptr() as usize;
        assert_eq!(page & 0xfff, 0);
        let hit = page + 0xffc;
        write_word(hit, sig.patches[0].expected);
        write_word(hit + 4, sig.patches[1].expected);
        let backend = FakeBackend::new(4096, page, 8192, vec![]);

        assert!(!apply_signature_patches(
            sig,
            hit as *mut u8,
            page,
            8192,
            &backend
        ));

        assert_eq!(read_word(hit), sig.patches[0].expected);
        assert_eq!(read_word(hit + 4), sig.patches[1].expected);
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
            assert!(st.logs.iter().any(|l| l.contains("cross-page")));
        });
    }

    #[test]
    fn home_1036_single_page_patch_applies_and_restores_on_4k_page() {
        let sig = &AOT_SIGNATURES[HOME_AOT_1036_INDEX];
        assert_eq!(sig.patches.len(), 1);
        let patch = &sig.patches[0];
        assert_eq!(patch.offset, 12);
        let mem = PageAlignedMemory::new();
        let page = mem.0.as_ptr() as usize;
        assert_eq!(page & 0xfff, 0);
        let hit = page + 0xffc;
        assert_eq!(hit & 0xfff, 0xffc);
        let mut originals = [0u32; 6];
        for (i, original) in originals.iter_mut().enumerate() {
            let offset = i * 4;
            *original = u32::from_le_bytes(sig.bytes[offset..offset + 4].try_into().unwrap());
            write_word(hit + offset, *original);
        }
        assert_eq!(originals[3], patch.expected);
        let patch_addr = hit + patch.offset as usize;
        assert_eq!(patch_addr & 0xfff, 8);

        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(4096, page, 8192, vec![]);
        let applied = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_1036_INDEX,
            sig,
            || Some((hit as *mut u8, page, 8192)),
            &backend,
        );
        assert!(applied);
        assert!(flags[HOME_AOT_1036_INDEX].load(Ordering::Acquire));
        for (i, original) in originals.iter().enumerate() {
            let expected = if i == 3 { patch.replacement } else { *original };
            assert_eq!(read_word(hit + i * 4), expected);
        }
        assert_eq!(read_word(patch_addr), 0x1400000b);
        backend.with_state(|st| {
            assert_eq!(st.mprotect_calls.len(), 2);
            assert_eq!(
                st.mprotect_calls[0],
                (page + 0x1000, 4096, RX | PROT_WRITE)
            );
            assert_eq!(st.mprotect_calls[1], (page + 0x1000, 4096, RX));
            assert_eq!(st.write_calls, vec![(patch_addr, patch.replacement)]);
            assert_eq!(st.flush_calls, vec![(patch_addr, patch_addr + 4)]);
            assert!(!st.logs.iter().any(|l| l.contains("cross-page")));
        });

        assert!(restore_signature_patches(
            sig,
            hit as *mut u8,
            page,
            8192,
            &backend
        ));
        for (i, original) in originals.iter().enumerate() {
            assert_eq!(read_word(hit + i * 4), *original);
        }
        backend.with_state(|st| {
            assert_eq!(st.mprotect_calls.len(), 4);
            assert_eq!(
                st.mprotect_calls[2],
                (page + 0x1000, 4096, RX | PROT_WRITE)
            );
            assert_eq!(st.mprotect_calls[3], (page + 0x1000, 4096, RX));
            let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
            assert_eq!(values, vec![patch.replacement, patch.expected]);
        });
    }

    #[test]
    fn restore_failure_rolls_back_written_instructions() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        // 加写成功；恢复首次与重试均失败；回滚阶段重新写回原指令后恢复权限成功。
        let backend = FakeBackend::new(PAGE, base, 24, vec![0, -1, -1]);

        assert!(!apply_signature_patches(
            sig,
            base as *mut u8,
            base,
            24,
            &backend
        ));

        assert_eq!(read_word(base), sig.patches[0].expected);
        assert_eq!(read_word(base + 4), sig.patches[1].expected);
        backend.with_state(|st| {
            assert_eq!(st.mprotect_calls.len(), 4);
            assert_eq!(*st.mprotect_calls.last().unwrap(), (base, PAGE, RX));
            let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
            assert_eq!(
                values,
                vec![
                    sig.patches[0].replacement,
                    sig.patches[1].replacement,
                    sig.patches[1].expected,
                    sig.patches[0].expected,
                ]
            );
            assert_eq!(st.flush_calls.len(), 4);
            assert!(st.logs.iter().any(|l| l.contains("retrying")));
            assert!(st.logs.iter().any(|l| l.contains("restore") && l.contains("failed")));
        });
    }

    #[test]
    fn rollback_restore_failure_still_restores_instructions() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        // 加写成功；恢复与回滚后的再次恢复均失败：原指令必须全部回写，只允许残留可写权限。
        let backend = FakeBackend::new(PAGE, base, 24, vec![0, -1, -1, -1, -1]);

        assert!(!apply_signature_patches(
            sig,
            base as *mut u8,
            base,
            24,
            &backend
        ));

        assert_eq!(read_word(base), sig.patches[0].expected);
        assert_eq!(read_word(base + 4), sig.patches[1].expected);
        backend.with_state(|st| {
            assert_eq!(st.mprotect_calls.len(), 5);
            let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
            assert_eq!(
                values,
                vec![
                    sig.patches[0].replacement,
                    sig.patches[1].replacement,
                    sig.patches[1].expected,
                    sig.patches[0].expected,
                ]
            );
            assert_eq!(st.flush_calls.len(), 4);
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("rollback restored instructions") && l.contains("writable")));
        });
    }

    #[test]
    fn transient_restore_failure_retries_and_succeeds() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        // 加写成功；恢复首次失败、重试成功，不应回滚。
        let backend = FakeBackend::new(PAGE, base, 24, vec![0, -1, 0]);

        assert!(apply_signature_patches(
            sig,
            base as *mut u8,
            base,
            24,
            &backend
        ));

        assert_eq!(read_word(base), sig.patches[0].replacement);
        assert_eq!(read_word(base + 4), sig.patches[1].replacement);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 2);
            assert_eq!(st.mprotect_calls.len(), 3);
            assert_eq!(*st.mprotect_calls.last().unwrap(), (base, PAGE, RX));
            assert!(st.logs.iter().any(|l| l.contains("retrying")));
        });
    }

    #[test]
    fn duplicate_call_applies_once() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);
        let mut resolved = 0usize;

        let first = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 24))
            },
            &backend,
        );
        assert!(first);
        assert_eq!(resolved, 1);
        assert!(flags[HOME_AOT_INDEX].load(Ordering::Acquire));

        let second = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 24))
            },
            &backend,
        );
        assert!(!second);
        assert_eq!(resolved, 1);
        assert_eq!(read_word(base), sig.patches[0].replacement);
        assert_eq!(read_word(base + 4), sig.patches[1].replacement);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 2);
            assert_eq!(
                st.mprotect_calls,
                vec![
                    (base, PAGE, RX | PROT_WRITE),
                    (base, PAGE, RX)
                ]
            );
        });
    }

    #[test]
    fn concurrent_calls_apply_once() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        let backend = Arc::new(FakeBackend::new(PAGE, base, 24, vec![]));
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
                    HOME_AOT_INDEX,
                    sig,
                    || {
                        resolved.fetch_add(1, Ordering::SeqCst);
                        Some((base as *mut u8, base, 24))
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
        assert!(flags[HOME_AOT_INDEX].load(Ordering::Acquire));
        assert_eq!(read_word(base), sig.patches[0].replacement);
        assert_eq!(read_word(base + 4), sig.patches[1].replacement);
        backend.with_state(|st| {
            assert_eq!(st.write_calls.len(), 2);
            assert_eq!(st.mprotect_calls.len(), 2);
        });
    }

    #[test]
    fn unresolved_signature_is_not_marked_applied() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);
        let mut resolved = 0usize;

        let first = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_INDEX,
            sig,
            || {
                resolved += 1;
                None::<(*mut u8, usize, usize)>
            },
            &backend,
        );
        assert!(!first);
        assert_eq!(resolved, 1);
        assert!(!flags[HOME_AOT_INDEX].load(Ordering::Acquire));
        backend.with_state(|st| {
            assert!(st.write_calls.is_empty());
            assert!(st.mprotect_calls.is_empty());
        });

        let second = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_INDEX,
            sig,
            || {
                resolved += 1;
                Some((base as *mut u8, base, 24))
            },
            &backend,
        );
        assert!(second);
        assert_eq!(resolved, 2);
        assert!(flags[HOME_AOT_INDEX].load(Ordering::Acquire));
    }

    #[test]
    fn home_signatures_are_registered() {
        assert_eq!(AOT_SIGNATURES.len(), 3);
        assert_eq!(AOT_APPLIED.len(), AOT_SIGNATURES.len());
        assert_eq!(
            HOME_AOT_INDICES,
            [HOME_AOT_INDEX, HOME_AOT_LEGACY_INDEX, HOME_AOT_1036_INDEX]
        );
        let current = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let legacy = &AOT_SIGNATURES[HOME_AOT_LEGACY_INDEX];
        let pad_1036 = &AOT_SIGNATURES[HOME_AOT_1036_INDEX];
        assert_ne!(current.bytes, legacy.bytes);
        assert_ne!(current.bytes, pad_1036.bytes);
        assert_ne!(legacy.bytes, pad_1036.bytes);
        assert!(current.name.contains("8.01.03.1029"));
        assert!(legacy.name.contains("8.01.02.8244"));
        assert!(pad_1036.name.contains("8.01.03.1036"));
        for idx in [HOME_AOT_INDEX, HOME_AOT_LEGACY_INDEX] {
            assert_eq!(AOT_SIGNATURES[idx].module, HOME_APP_LIB);
            assert!(core::ptr::eq(
                AOT_SIGNATURES[idx].patches,
                HOME_WORLD_CIRCULATE_PATCHES
            ));
        }
        assert_eq!(pad_1036.module, HOME_APP_LIB);
        assert!(core::ptr::eq(
            pad_1036.patches,
            HOME_WORLD_CIRCULATE_1036_PATCHES
        ));
        assert_eq!(pad_1036.patches.len(), 1);
        assert_eq!(pad_1036.patches[0].offset, 12);
        assert_eq!(pad_1036.patches[0].expected, 0x372001e0);
        assert_eq!(pad_1036.patches[0].replacement, 0x1400000b);
    }

    #[test]
    fn restore_roundtrip_restores_original_instructions() {
        let sig = &AOT_SIGNATURES[HOME_AOT_LEGACY_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        let (lock, flags) = new_local_state();
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);

        let applied = execute_aot_signature_with(
            &lock,
            &flags,
            HOME_AOT_LEGACY_INDEX,
            sig,
            || Some((base as *mut u8, base, 24)),
            &backend,
        );
        assert!(applied);
        assert_eq!(read_word(base), sig.patches[0].replacement);
        assert_eq!(read_word(base + 4), sig.patches[1].replacement);

        assert!(restore_signature_patches(
            sig,
            base as *mut u8,
            base,
            24,
            &backend
        ));
        assert_eq!(read_word(base), sig.patches[0].expected);
        assert_eq!(read_word(base + 4), sig.patches[1].expected);
        backend.with_state(|st| {
            let values: Vec<u32> = st.write_calls.iter().map(|(_, value)| *value).collect();
            assert_eq!(
                values,
                vec![
                    sig.patches[0].replacement,
                    sig.patches[1].replacement,
                    sig.patches[0].expected,
                    sig.patches[1].expected,
                ]
            );
            assert_eq!(st.mprotect_calls.len(), 4);
        });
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
            HomeConfigRead::Enabled(found) => assert_eq!(found, path_str),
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
                updated_at: 42,
            }))
        );
        assert_eq!(
            parse_home_native_config_entry("home_hide_recents_world_circulate=0\n"),
            Ok(Some(HomeNativeConfig {
                enabled: false,
                updated_at: 0,
            }))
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
            HomeConfigRead::Disabled(found) => assert_eq!(found, external_str),
            _ => panic!("newer external copy must override stale device-protected copy"),
        }

        std::fs::write(
            &external,
            "version=1\nupdated_at=100\nhome_hide_recents_world_circulate=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Enabled(found) => assert_eq!(found, device_str),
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
            HomeConfigRead::Enabled(found) => assert_eq!(found, device_str),
            _ => panic!("newer device-protected copy must win"),
        }

        std::fs::write(
            &external,
            "version=1\nupdated_at=oops\nhome_hide_recents_world_circulate=0\n",
        )
        .unwrap();
        match read_home_native_config(&[device_str.as_str(), external_str.as_str()]) {
            HomeConfigRead::Enabled(found) => assert_eq!(found, device_str),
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
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        assert_eq!(sig.patches.len(), 2);
        assert_eq!(
            classify_patch_words(
                sig.patches,
                &[sig.patches[0].replacement, sig.patches[1].replacement]
            ),
            PatchWordState::Applied
        );
        assert_eq!(
            classify_patch_words(
                sig.patches,
                &[sig.patches[0].expected, sig.patches[1].expected]
            ),
            PatchWordState::Reverted
        );
        assert_eq!(
            classify_patch_words(
                sig.patches,
                &[sig.patches[0].replacement, sig.patches[1].expected]
            ),
            PatchWordState::Mixed
        );
        assert_eq!(
            classify_patch_words(sig.patches, &[sig.patches[0].replacement, 0xdead_beef]),
            PatchWordState::Unknown
        );
        assert_eq!(classify_patch_words(sig.patches, &[]), PatchWordState::Unknown);

        let pad = &AOT_SIGNATURES[HOME_AOT_1036_INDEX];
        assert_eq!(pad.patches.len(), 1);
        assert_eq!(
            classify_patch_words(pad.patches, &[pad.patches[0].expected]),
            PatchWordState::Reverted
        );
        assert_eq!(
            classify_patch_words(pad.patches, &[pad.patches[0].replacement]),
            PatchWordState::Applied
        );
        assert_eq!(
            classify_patch_words(pad.patches, &[0xdead_beef]),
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
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);
        assert_eq!(
            probe_signature_outcome(sig, base, base, 24, &backend),
            Ok(ProbeOutcome::Reverted)
        );
        assert!(matches!(
            probe_signature_outcome(sig, base, base, 4, &backend),
            Err(ProbeFailure::OutsideExec { .. })
        ));
        write_word(base, 0xdead_beef);
        assert!(matches!(
            probe_signature_outcome(sig, base, base, 24, &backend),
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
            probe_signature_outcome(sig, base, base, 24, &backend),
            Err(ProbeFailure::MappingNotReadable { .. })
        ));
    }

    #[test]
    fn probe_signature_state_is_read_only_and_rejects_unsafe_reads() {
        let sig = &AOT_SIGNATURES[HOME_AOT_INDEX];
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        write_word(base, sig.patches[0].expected);
        write_word(base + 4, sig.patches[1].expected);
        let backend = FakeBackend::new(PAGE, base, 24, vec![]);

        assert_eq!(
            probe_signature_state(sig, base, base, 24, &backend),
            Some(PatchWordState::Reverted)
        );
        backend.with_state(|st| {
            assert!(st.mprotect_calls.is_empty());
            assert!(st.write_calls.is_empty());
            assert!(st.flush_calls.is_empty());
        });

        write_word(base, sig.patches[0].replacement);
        write_word(base + 4, sig.patches[1].replacement);
        assert_eq!(
            probe_signature_state(sig, base, base, 24, &backend),
            Some(PatchWordState::Applied)
        );

        write_word(base + 4, sig.patches[1].expected);
        assert_eq!(
            probe_signature_state(sig, base, base, 24, &backend),
            Some(PatchWordState::Mixed)
        );

        write_word(base, 0xdead_beef);
        assert_eq!(
            probe_signature_state(sig, base, base, 24, &backend),
            Some(PatchWordState::Unknown)
        );

        assert_eq!(probe_signature_state(sig, base, base, 4, &backend), None);
        assert_eq!(
            probe_signature_state(sig, base + PAGE, base, PAGE * 2, &backend),
            None
        );

        backend
            .state
            .lock()
            .unwrap()
            .page_prot
            .insert(base, PROT_EXEC);
        assert_eq!(probe_signature_state(sig, base, base, 24, &backend), None);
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
        replacement: 0x0000_0001,
    }];
    static SCAN_B_BYTES: &[u8] = &[0x21, 0x43, 0x65, 0x87];
    static SCAN_B_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x8765_4321,
        replacement: 0x0000_0002,
    }];
    static SCAN_BYTES3: &[u8] = &[1, 2, 3];
    static SCAN_MASK3: &[u8] = &[0xff, 0xff, 0xff];
    static SCAN_EMPTY_PATCHES: &[AotPatch] = &[];
    static SCAN_SAME_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0x1234_5678,
        replacement: 0x1234_5678,
    }];
    static SCAN_UNALIGNED_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 1,
        expected: 0x1234_5678,
        replacement: 0x0000_0001,
    }];
    static SCAN_OOB_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 4,
        expected: 0x1234_5678,
        replacement: 0x0000_0001,
    }];
    static SCAN_OVERLAP_BYTES: &[u8] = &[1, 2, 3, 4, 5, 6, 7, 8];
    static SCAN_OVERLAP_MASK: &[u8] = &[0xff; 8];
    static SCAN_OVERLAP_PATCHES: &[AotPatch] = &[
        AotPatch {
            offset: 0,
            expected: 0x0403_0201,
            replacement: 0x0000_0001,
        },
        AotPatch {
            offset: 0,
            expected: 0x0403_0201,
            replacement: 0x0000_0002,
        },
    ];

    fn test_sig(
        bytes: &'static [u8],
        mask: &'static [u8],
        patches: &'static [AotPatch],
    ) -> AotSignature {
        AotSignature {
            name: "test-signature",
            module: HOME_APP_LIB,
            bytes,
            mask,
            patches,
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
        HOME_STATUS.store(HOME_STATUS_APPLIED as usize, Ordering::Release);
        replace_protected_ranges(vec![ProtectedRange {
            start: 0x1000,
            end: 0x2000,
        }]);
        mark_home_failed_closed("test mixed target instruction", None);
        assert!(HOME_FAILED_CLOSED.load(Ordering::Acquire));
        assert_eq!(
            HOME_STATUS.load(Ordering::Acquire) as i32,
            HOME_STATUS_PATCH_FAILED
        );
        let ranges = HOME_PROTECTED_RANGES.lock().unwrap();
        assert!(ranges.is_empty());
        drop(ranges);
        assert_eq!(restore_home_aot_locked(), HOME_STATUS_PATCH_FAILED);
        assert_eq!(
            HOME_STATUS.load(Ordering::Acquire) as i32,
            HOME_STATUS_PATCH_FAILED
        );
        HOME_FAILED_CLOSED.store(false, Ordering::Release);
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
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
        let ranges = build_protected_ranges(&AOT_SIGNATURES[HOME_AOT_INDEX], 0x4000, 4096);
        assert_eq!(
            ranges,
            vec![ProtectedRange {
                start: 0x4000,
                end: 0x5000
            }]
        );
        let pad_ranges =
            build_protected_ranges(&AOT_SIGNATURES[HOME_AOT_1036_INDEX], 0x1ffc, 4096);
        assert_eq!(
            pad_ranges,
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

}
