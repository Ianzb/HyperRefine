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
#[cfg(all(not(test), target_arch = "aarch64"))]
use core::cell::UnsafeCell;
use std::ffi::{CStr, CString};
use std::io::{BufRead, BufReader, Read};
use std::sync::{Mutex, OnceLock};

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
/// Flutter 引擎主库名（快捷菜单超材质与玻璃滤镜绘制入口）。
const HOME_ENGINE_LIB: &str = "libhyper_os_flutter.so";
/// 纯原生桌面进程读取的配置文件与键（App 侧 `HomeNativeConfigMirror` 原子写入）。
const HOME_CONFIG_KEY: &str = "home_hide_recents_world_circulate";
const HOME_CONFIG_DRAWER_KEY: &str = "home_show_drawer_titles_in_no_word";
const HOME_CONFIG_REPORT_KEY: &str = "home_title_hide_report_text";
const HOME_CONFIG_SHARE_KEY: &str = "home_long_press_share_app";
const HOME_CONFIG_SHORTCUT_GLASS_KEY: &str = "home_shortcut_menu_soft_glass";
const HOME_CONFIG_DOCK_FIXED_KEY: &str = "home_tablet_dock_unlock_apps";
const HOME_CONFIG_DOCK_RECENTS_KEY: &str = "home_tablet_dock_unlock_recents";
const HOME_CONFIG_HIDE_APP_DETAILS_KEY: &str = "home_shortcut_hide_app_details";
const HOME_CONFIG_HIDE_UNINSTALL_KEY: &str = "home_shortcut_hide_uninstall";
const HOME_CONFIG_HIDE_SMALL_WINDOW_KEY: &str = "home_shortcut_hide_small_window";
const HOME_CONFIG_HIDE_SPLIT_SCREEN_KEY: &str = "home_shortcut_hide_split_screen";
const HOME_CONFIG_HIDE_ICON_SIZE_KEY: &str = "home_shortcut_hide_icon_size";
const HOME_CONFIG_HIDE_EDIT_KEY: &str = "home_shortcut_hide_edit";
const HOME_CONFIG_HIDE_DELETE_KEY: &str = "home_shortcut_hide_delete";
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
/// 目标模块加载回调置位此标志，由看护线程在链接器锁释放后再应用补丁。
static HOME_MODULE_LOADED_PENDING: AtomicBool = AtomicBool::new(false);
#[cfg(not(test))]
static HOME_CONFIG_WATCHER_STARTED: AtomicBool = AtomicBool::new(false);
#[cfg(not(test))]
static HOME_WATCHDOG_STARTED: AtomicBool = AtomicBool::new(false);

// 只在加载通知中推进。等待同步锁期间发生重载时，释放锁后重新枚举。
static HOME_MODULE_EPOCH: AtomicUsize = AtomicUsize::new(0);

#[derive(Clone, Copy, Default)]
struct HomeScan {
    range: ModuleRange,
    engine_range: ModuleRange,
    epoch: usize,
    #[cfg(all(not(test), target_arch = "aarch64"))]
    share_failed: bool,
}

impl HomeScan {
    fn reloaded(self) -> bool {
        self.epoch != HOME_MODULE_EPOCH.load(Ordering::Acquire)
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn prepare_share_symbols() -> ShareHookPrepare {
    if SHARE_NATIVE_API.get().is_none() {
        if find_module(SHARE_UI_LIB).0 == 0
            || (find_module(SHARE_SCHEMA_LIB).0 == 0 && find_module(SHARE_INTENT_LIB).0 == 0)
        {
            return share_wait_once("system scene/intent native API not loaded yet");
        }
        let Some(api) = (unsafe { resolve_share_native_api() }) else {
            return share_fail_once("required scene/intent system symbols missing");
        };
        let _ = SHARE_NATIVE_API.set(api);
        SHARE_HOOK_WAITING_LOGGED.store(false, Ordering::Release);
    }
    ShareHookPrepare::Ready
}

fn scan_and_lock_home(_request_share: bool) -> (std::sync::MutexGuard<'static, ()>, HomeScan) {
    scan_and_lock_with(|| {
        let epoch = HOME_MODULE_EPOCH.load(Ordering::Acquire);
        let range = find_module(HOME_APP_LIB);
        let engine_range = find_module(HOME_ENGINE_LIB);
        #[cfg(all(not(test), target_arch = "aarch64"))]
        let share_failed = range.0 != 0
            && (_request_share || HOME_FEATURE_STATES[HOME_FEATURE_SHARE].enabled.load(Ordering::Acquire))
            && prepare_share_symbols() == ShareHookPrepare::Failed;
        HomeScan {
            range,
            engine_range,
            epoch,
            #[cfg(all(not(test), target_arch = "aarch64"))]
            share_failed,
        }
    })
}

fn scan_and_lock_with(mut discover: impl FnMut() -> HomeScan)
    -> (std::sync::MutexGuard<'static, ()>, HomeScan)
{
    loop {
        let scan = discover();
        let guard = lock_home_sync();
        if !scan.reloaded() {
            return (guard, scan);
        }
    }
}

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
    alternatives: &'static [&'static [usize]],
}

const HOME_FEATURE_MAX_SITES: usize = 4;
/// 抽屉替代布局 4 站点合计 33 条补丁，预留余量并覆盖各功能上限校验。
const HOME_FEATURE_MAX_PATCHES: usize = 48;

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
const PT_DYNAMIC: u32 = 2;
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

type ModuleRange = (usize, usize, usize);

struct PhdrSearch {
    result: ModuleRange,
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

// ---- `ValidShareAppShortcutMenu.isValid`：校验区段窗口 0x180..0x228（42 words）；末尾返回表达式将 Dart false 单例改为 true 单例。
// 易变字段掩码：word 3: 0xff 0x03 0xc0 0xff; word 4: 0xff 0x03 0xc0 0xff; word 7: 0xff 0x03 0xc0 0xff; word 8: 0xff 0x03 0xc0 0xff; word 11: 0xff 0x03 0xc0 0xff; word 12: 0xff 0x03 0xc0 0xff; word 13: 0xff 0x03 0xc0 0xff; word 16: 0xff 0x03 0xc0 0xff; word 17: 0x00 0x00 0x00 0xfc; word 18: 0xff 0x03 0xc0 0xff; word 19: 0xff 0x03 0xc0 0xff; word 20: 0xff 0x03 0xc0 0xff; word 21: 0xff 0x03 0xc0 0xff; word 22: 0x00 0x00 0x00 0xfc; word 24: 0xff 0x03 0xc0 0xff; word 26: 0xff 0x03 0xc0 0xff; word 27: 0xff 0x03 0xc0 0xff; word 28: 0xff 0x03 0xc0 0xff; word 31: 0xff 0x03 0xc0 0xff; word 32: 0x00 0x00 0x00 0xfc; word 34: 0xff 0x03 0xc0 0xff; word 36: 0xff 0x03 0xc0 0xff; word 37: 0xff 0x03 0xc0 0xff; word 38: 0xff 0x03 0xc0 0xff; word 39: 0x00 0x00 0x00 0xfc; word 41: 0x00 0x00 0x00 0xfc
static HOME_SHARE_TEMPLATE_BYTES: &[u8] = &[
    0x42, 0x80, 0x1c, 0x8b, 0x43, 0xf0, 0x40, 0xf8, 0x3f, 0x00, 0x03, 0xeb, 0xd0, 0x82, 0x00, 0x91,
    0xd1, 0xc2, 0x00, 0x91, 0x02, 0x02, 0x91, 0x9a, 0xa2, 0x03, 0x11, 0xf8, 0x41, 0x3f, 0x40, 0xf9,
    0x21, 0x24, 0x5f, 0xf9, 0x3f, 0x00, 0x16, 0x6b, 0xc1, 0x03, 0x00, 0x54, 0x40, 0x3f, 0x40, 0xf9,
    0x00, 0xf0, 0x4e, 0xf9, 0x70, 0x23, 0x40, 0xf9, 0x1f, 0x00, 0x10, 0x6b, 0x61, 0x00, 0x00, 0x54,
    0x62, 0xc7, 0x7c, 0xf9, 0xa8, 0x97, 0x06, 0x94, 0x70, 0x27, 0x40, 0x91, 0x10, 0xe6, 0x46, 0xf9,
    0xf0, 0x01, 0x00, 0xf9, 0x64, 0x2b, 0x40, 0xf9, 0x06, 0x7e, 0xc1, 0x97, 0x11, 0x00, 0x00, 0x14,
    0xaf, 0x03, 0x04, 0xd1, 0xa0, 0x83, 0x12, 0xf8, 0x40, 0x3f, 0x40, 0xf9, 0x00, 0xdc, 0x52, 0xf9,
    0x70, 0x23, 0x40, 0xf9, 0x1f, 0x00, 0x10, 0x6b, 0x61, 0x00, 0x00, 0x54, 0x62, 0x33, 0x40, 0xf9,
    0x99, 0x97, 0x06, 0x94, 0xb0, 0x83, 0x52, 0xf8, 0xf0, 0x01, 0x00, 0xf9, 0xe1, 0x03, 0x00, 0xaa,
    0x62, 0x4f, 0x42, 0x91, 0x42, 0x78, 0x44, 0xf9, 0x64, 0x93, 0x40, 0xf9, 0x83, 0x1a, 0xb7, 0x97,
    0xc0, 0xc2, 0x00, 0x91, 0x00, 0x08, 0xfb, 0x17,
];
static HOME_SHARE_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc,
];
static HOME_SHARE_PRIMARY_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 160,
        expected: 0x9100c2c0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x910082c0,
        derive: PatchDerive::Fixed,
},
];

// ---- `ShortcutMenu.build` 内联闭包材质判定区段（build+0x120..0x198，30 words）；将 isMaterialDisabled 调用替换为 Dart false，保留 isBlurSupported 原生回退。
// 易变字段掩码：word 0: 0x00 0x00 0x00 0xfc; word 1: 0x00 0x00 0x00 0xfc; word 6: 0x00 0x00 0x00 0xfc; word 18: 0x00 0x00 0x00 0xfc; word 23: 0x00 0x00 0x00 0xfc; word 28: 0xff 0x03 0xc0 0xff
static HOME_SHORTCUT_BG_TEMPLATE_BYTES: &[u8] = &[
    0xb6, 0xd9, 0xdf, 0x97, 0xb0, 0xa9, 0x12, 0x94, 0x00, 0x10, 0x67, 0x1e, 0xa0, 0x03, 0x1f, 0xf8,
    0x00, 0x70, 0x00, 0xfc, 0x00, 0xf0, 0x00, 0xfc, 0xf7, 0xa9, 0x12, 0x94, 0xe1, 0x03, 0x00, 0xaa,
    0xa0, 0x03, 0x5f, 0xf8, 0xa1, 0x83, 0x1e, 0xf8, 0x20, 0x70, 0x00, 0xb8, 0x20, 0xb0, 0x00, 0xb8,
    0x20, 0xf0, 0x00, 0xb8, 0x20, 0x30, 0x01, 0xb8, 0xa0, 0x83, 0x5f, 0xf8, 0x02, 0xf0, 0x40, 0xb8,
    0x42, 0x80, 0x1c, 0x8b, 0xa2, 0x03, 0x1f, 0xf8, 0x9d, 0x5a, 0xd8, 0x97, 0x1f, 0x00, 0x7c, 0xf2,
    0xe1, 0x07, 0x9f, 0x9a, 0x21, 0xf8, 0x7f, 0xd3, 0xa1, 0x03, 0x1e, 0xf8, 0xf8, 0xdb, 0x11, 0x94,
    0xa0, 0x03, 0x5c, 0xfc, 0xa0, 0x83, 0x1d, 0xf8, 0x00, 0x70, 0x00, 0xfc, 0x00, 0xf0, 0x00, 0xfc,
    0xc1, 0x82, 0x00, 0x91, 0x01, 0xb0, 0x01, 0xb8,
];
static HOME_SHORTCUT_BG_TEMPLATE_MASK: &[u8] = &[
    0x00, 0x00, 0x00, 0xfc, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff,
];
static HOME_SHORTCUT_BG_PRIMARY_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 72,
        expected: 0x94000000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0x9100c2c0,
        derive: PatchDerive::Fixed,
},
];

// ---- `ValidShareAppShortcutMenu.onItemClick`：点击处理窗口 function+0xb4..+0x16c（46 words）；模块按包名解析 base APK，文件对象为空或不存在时也进入原有分享续体，直达 shareApk。
// 易变字段掩码：word 0/3/16/23/28/34: 0xfc000000；word 1: 0xffe00fff；word 20/21/25/26/29: 0xffc003ff
static HOME_SHARE_ONITEM_TEMPLATE_BYTES: &[u8] = &[
    0x5b, 0x82, 0x1a, 0x94, 0x01, 0xf0, 0x40, 0xb8, 0x21, 0x80, 0x1c, 0x8b, 0x49, 0x0d, 0xdc, 0x97,
    0xa0, 0x00, 0x20, 0x37, 0xe0, 0x03, 0x16, 0xaa, 0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6, 0xa0, 0x83, 0x5f, 0xf8, 0x01, 0xb0, 0x40, 0xb8, 0x21, 0x80, 0x1c, 0x8b,
    0x3f, 0x00, 0x16, 0x6b, 0x61, 0x00, 0x00, 0x54, 0xe0, 0x03, 0x16, 0xaa, 0x02, 0x00, 0x00, 0x14,
    0x1d, 0x5e, 0xc3, 0x97, 0x1f, 0x00, 0x16, 0x6b, 0x20, 0x02, 0x00, 0x54, 0x00, 0x02, 0x20, 0x37,
    0x61, 0x3b, 0x42, 0x91, 0x21, 0xdc, 0x42, 0xf9, 0xc2, 0xc2, 0x00, 0x91, 0x06, 0xbb, 0x0e, 0x94,
    0xa2, 0x03, 0x5e, 0xf8, 0x61, 0x47, 0x43, 0x91, 0x21, 0x74, 0x47, 0xf9, 0xa0, 0x83, 0x1f, 0xf8,
    0xba, 0x86, 0x1a, 0x94, 0x70, 0xdf, 0x46, 0xf9, 0xbe, 0x83, 0x5f, 0xf8, 0xfe, 0xc1, 0x00, 0xa9,
    0xe0, 0x01, 0x00, 0xf9, 0x64, 0x27, 0x40, 0xf9, 0x56, 0x72, 0x08, 0x94, 0xe0, 0x03, 0x16, 0xaa,
    0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6, 0xfd, 0x79, 0xbf, 0xa9,
    0xfd, 0x03, 0x0f, 0xaa, 0xa0, 0x0f, 0x40, 0xf9, 0x01, 0x70, 0x41, 0xb8, 0x21, 0x80, 0x1c, 0x8b,
    0xa0, 0x0b, 0x40, 0xf9, 0xa0, 0x02, 0x20, 0x37,
];
static HOME_SHARE_ONITEM_TEMPLATE_MASK: &[u8] = &[
    0x00, 0x00, 0x00, 0xfc, 0xff, 0x0f, 0xe0, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
];
static HOME_SHARE_ONITEM_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 0x10,
        expected: 0x372000a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x14000000,
        derive: PatchDerive::BranchToOffset { target_offset: 0x24 },
    },
    AotPatch {
        offset: 0x48,
        expected: 0x54000220,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x14000000,
        derive: PatchDerive::BranchToOffset { target_offset: 0x50 },
    },
    AotPatch {
        offset: 0xb4,
        expected: 0x372002a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: A64_NOP,
        derive: PatchDerive::Fixed,
    },
];

// ShortcutMenu.build：以 Shor 场景标记和配置字段写入序列限定快捷菜单。
// 与同版布局切换菜单对齐 +0x4f，保留原始半径、场景编号和系统模糊开关。
static HOME_SHORTCUT_BACKDROP_TEMPLATE_BYTES: &[u8] = &[
    0xa0, 0x83, 0x5d, 0xf8, 0xa1, 0x83, 0x1c, 0xf8, 0x20, 0xb0, 0x00, 0xb8, 0xa0, 0x03, 0x5d, 0xf8,
    0x20, 0xf0, 0x00, 0xb8, 0xc0, 0xc2, 0x00, 0x91, 0x20, 0xf0, 0x04, 0xb8, 0x22, 0x00, 0x80, 0xd2,
    0x22, 0x30, 0x01, 0xf8, 0xa2, 0x03, 0x5e, 0xf8, 0x43, 0x7c, 0x41, 0x93, 0x23, 0xb0, 0x01, 0xf8,
    0x3f, 0x30, 0x02, 0xf8, 0x3f, 0xb0, 0x02, 0xf8, 0x62, 0x3b, 0x42, 0x91, 0x42, 0x50, 0x46, 0xf9,
    0x22, 0x30, 0x03, 0xb8, 0x62, 0x3b, 0x42, 0x91, 0x42, 0x54, 0x46, 0xf9, 0x22, 0x70, 0x03, 0xb8,
    0x42, 0xee, 0x8d, 0xd2, 0x02, 0x6d, 0xaa, 0xf2, 0x22, 0xb0, 0x03, 0xf8, 0x42, 0x01, 0x80, 0xd2,
    0x22, 0x30, 0x04, 0xf8,
];
static HOME_SHORTCUT_BACKDROP_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_SHORTCUT_BACKDROP_PATCHES: &[AotPatch] = &[AotPatch {
    offset: 20,
    expected: 0x9100_c2c0,
    expected_mask: PATCH_MASK_EXACT,
    replacement: 0x9100_82c0,
    derive: PatchDerive::Fixed,
}];

// ---- `LayerMaterialState.hasBackdropMaterial`：完整 17 条指令函数骨架；仅内部调用目标为易变字段，其余骨架（含字段短路与返回路径）精确校验。补丁将首个短路分支改为无条件跳转到原有 Dart true 返回路径，使面板背景材质闸门恒真。
// 易变字段掩码：word 13: 0x00 0x00 0x00 0xfc
static HOME_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, 0xfd, 0x03, 0x0f, 0xaa,
    0x20, 0xf0, 0x40, 0xb8, 0x00, 0x80, 0x1c, 0x8b,
    0x80, 0x00, 0x20, 0x36, 0x20, 0xb0, 0x40, 0xb8,
    0x00, 0x80, 0x1c, 0x8b, 0x60, 0x00, 0x20, 0x37,
    0xc0, 0x82, 0x00, 0x91, 0x05, 0x00, 0x00, 0x14,
    0x20, 0xf0, 0x43, 0xb8, 0x00, 0x80, 0x1c, 0x8b,
    0xe1, 0x03, 0x00, 0xaa, 0x04, 0x00, 0x00, 0x94,
    0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6,
];
static HOME_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_SHORTCUT_BACKDROP_MATERIAL_PATCHES: &[AotPatch] = &[AotPatch {
    offset: 0x10,
    expected: 0x3620_0080,
    expected_mask: PATCH_MASK_EXACT,
    replacement: 0x1400_0000,
    derive: PatchDerive::BranchToOffset { target_offset: 0x20 },
}];

// ---- `_PopupMenuFolmeAnimationState._isMaterialEffective`：完整 25 条指令函数骨架；仅内部调用目标为易变字段，其余骨架（含短路闸门、设备判定与返回路径）精确校验。补丁跳过两处短路返回 Dart false 的闸门、把既有 false 单例改为 true 单例，并将末尾设备材质判定调用改为 Dart true，使超材质判定恒真并走官方原生玻璃管线。
// 易变字段掩码：word 6: 0x00 0x00 0x00 0xfc; word 19: 0x00 0x00 0x00 0xfc
static HOME_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, 0xfd, 0x03, 0x0f, 0xaa,
    0xef, 0x21, 0x00, 0xd1, 0xe0, 0x03, 0x01, 0xaa,
    0xa1, 0x83, 0x1f, 0xf8, 0xe1, 0x03, 0x02, 0xaa,
    0x6f, 0xa7, 0xff, 0x97, 0x1f, 0x00, 0x16, 0x6b,
    0x41, 0x01, 0x00, 0x54, 0xa0, 0x83, 0x5f, 0xf8,
    0x01, 0xb0, 0x40, 0xb8, 0x21, 0x80, 0x1c, 0x8b,
    0x3f, 0x00, 0x16, 0x6b, 0x80, 0x01, 0x00, 0x54,
    0x20, 0xb0, 0x42, 0xb8, 0x00, 0x80, 0x1c, 0x8b,
    0xa0, 0x00, 0x20, 0x37, 0x02, 0x00, 0x00, 0x14,
    0x60, 0x00, 0x20, 0x37, 0xf6, 0x1c, 0xfc, 0x97,
    0x02, 0x00, 0x00, 0x14, 0xc0, 0xc2, 0x00, 0x91,
    0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6,
];
static HOME_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_SHORTCUT_MATERIAL_EFFECTIVE_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 0x40,
        expected: 0x3720_00a0,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: A64_NOP,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 0x48,
        expected: 0x3720_0060,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: A64_NOP,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 0x4c,
        expected: 0x9400_0000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0x9100_82c0,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 0x54,
        expected: 0x9100_c2c0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100_82c0,
        derive: PatchDerive::Fixed,
    },
];

// ---- `HotSeatsConstants2.hotseatMaxFixedCount` 新版布局（size 0x84，22 words）；pad 分支的 isQsbOn 调用替换为 Dart false，使 pad 固定项上限为 9。
// 易变字段掩码：word 2: 0x00 0x00 0x00 0xfc; word 8: 0x00 0x00 0x00 0xfc; word 9: 0xff 0x03 0xc0 0xff; word 10: 0xff 0x03 0xc0 0xff; word 13: 0x00 0x00 0x00 0xfc; word 16: 0xff 0x03 0xc0 0xff; word 18: 0xff 0x03 0xc0 0xff
static HOME_DOCK_FIXED_NEW_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, 0xfd, 0x03, 0x0f, 0xaa, 0xb5, 0x1c, 0x37, 0x94, 0xa0, 0x00, 0x20, 0x37,
    0xa0, 0x01, 0x80, 0xd2, 0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6,
    0x13, 0xe7, 0xf3, 0x97, 0x70, 0x27, 0x40, 0x91, 0x10, 0xa2, 0x41, 0xf9, 0x1f, 0x00, 0x10, 0x6b,
    0x61, 0x01, 0x00, 0x54, 0xa4, 0x1f, 0xf6, 0x97, 0x1f, 0x00, 0x7c, 0xf2, 0xe1, 0x07, 0x9f, 0x9a,
    0x21, 0x04, 0x00, 0xd1, 0x21, 0xf0, 0x7d, 0x92, 0x21, 0x48, 0x00, 0x91, 0x20, 0x7c, 0x41, 0x93,
    0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8,
];
static HOME_DOCK_FIXED_NEW_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, 0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
];
static HOME_DOCK_FIXED_NEW_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 52,
        expected: 0x94000000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0x9100c2c0,
        derive: PatchDerive::Fixed,
},
];

// ---- `HotSeatsConstants2.hotseatMaxFixedCount` 旧版布局（size 0xe8，14 words）；pad 特殊分支 movz #5 改为 movz #9。
// 易变字段掩码：word 1: 0xff 0x03 0xc0 0xff; word 2: 0x00 0x00 0x00 0xfc; word 5: 0x00 0x00 0x00 0xfc; word 6: 0xff 0x03 0xc0 0xff
static HOME_DOCK_FIXED_OLD_TEMPLATE_BYTES: &[u8] = &[
    0x61, 0x00, 0x00, 0x54, 0x62, 0x83, 0x7b, 0xf9, 0xb9, 0x27, 0x3c, 0x94, 0x01, 0x70, 0x46, 0xb8,
    0x21, 0x80, 0x1c, 0x8b, 0xd6, 0xe3, 0x2d, 0x94, 0x1f, 0x20, 0x00, 0x71, 0x61, 0x00, 0x00, 0x54,
    0xa0, 0x00, 0x80, 0xd2, 0x02, 0x00, 0x00, 0x14, 0x20, 0x01, 0x80, 0xd2, 0xef, 0x03, 0x1d, 0xaa,
    0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6,
];
static HOME_DOCK_FIXED_OLD_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0x03, 0xc0, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
];
static HOME_DOCK_FIXED_OLD_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 32,
        expected: 0xd28000a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd2800120,
        derive: PatchDerive::Fixed,
},
];

// ---- `HotseatsList._migrateOverflowFixedToWorkspaceIfNeeded`（size 0x16c，20 words）；冻结项阈值 5 改为 9，避免第 6~9 个固定应用被迁移。
// 易变字段掩码：word 15: 0xff 0x03 0xc0 0xff; word 16: 0x00 0x00 0x00 0xfc; word 18: 0xff 0x03 0xc0 0xff; word 19: 0x00 0x00 0x00 0xfc
static HOME_DOCK_MIGRATE_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6, 0xa0, 0x83, 0x5f, 0xf8, 0x01, 0xb0, 0x42, 0xb8,
    0x21, 0x80, 0x1c, 0x8b, 0x22, 0xb0, 0x40, 0xb8, 0x43, 0x7c, 0x41, 0x93, 0x7f, 0x14, 0x00, 0xf1,
    0xac, 0x00, 0x00, 0x54, 0xe0, 0x03, 0x16, 0xaa, 0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6, 0xa3, 0x83, 0x5e, 0xf8, 0xa2, 0x00, 0x80, 0xd2, 0x64, 0x3b, 0x40, 0xf9,
    0x0d, 0x61, 0x0a, 0x94, 0xe1, 0x03, 0x00, 0xaa, 0x64, 0x07, 0x42, 0xf9, 0x26, 0x0c, 0x1c, 0x94,
];
static HOME_DOCK_MIGRATE_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff,
    0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0x00, 0x00, 0x00, 0xfc,
];
static HOME_DOCK_MIGRATE_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 28,
        expected: 0xf100147f,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf100247f,
        derive: PatchDerive::Fixed,
},
    AotPatch {
        offset: 56,
        expected: 0xd28000a2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd2800122,
        derive: PatchDerive::Fixed,
},
];

// ---- `HotSeatsConstants2.recommendMaxCount` 新版布局（size 0xcc，20 words）；pad 分支 isQsbOn 替换为 Dart false 并将返回 3 改为返回 5。
// 易变字段掩码：word 2: 0x00 0x00 0x00 0xfc; word 8: 0x00 0x00 0x00 0xfc; word 14: 0x00 0x00 0x00 0xfc
static HOME_DOCK_RECENT_NEW_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, 0xfd, 0x03, 0x0f, 0xaa, 0x92, 0xb2, 0x47, 0x94, 0xa0, 0x00, 0x20, 0x37,
    0x40, 0x01, 0x80, 0xd2, 0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6,
    0x64, 0x30, 0x02, 0x94, 0xa0, 0x00, 0x20, 0x36, 0x00, 0x00, 0x80, 0xd2, 0xef, 0x03, 0x1d, 0xaa,
    0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6, 0x35, 0x30, 0x02, 0x94, 0xa0, 0x00, 0x20, 0x36,
    0x60, 0x00, 0x80, 0xd2, 0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6,
];
static HOME_DOCK_RECENT_NEW_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
];
static HOME_DOCK_RECENT_NEW_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 56,
        expected: 0x94000000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0x9100c2c0,
        derive: PatchDerive::Fixed,
},
    AotPatch {
        offset: 64,
        expected: 0xd2800060,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd28000a0,
        derive: PatchDerive::Fixed,
},
];

// ---- `HotSeatsConstants2.recommendMaxCount` 旧版布局（size 0xe8，22 words）；pad 分支 isQsbOn 替换为 Dart false 并将返回 3 改为返回 5。
// 易变字段掩码：word 2: 0xff 0x03 0xc0 0xff; word 3: 0x00 0x00 0x00 0xfc; word 9: 0x00 0x00 0x00 0xfc; word 15: 0x00 0x00 0x00 0xfc; word 21: 0xff 0x03 0xc0 0xff
static HOME_DOCK_RECENT_OLD_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xbf, 0xa9, 0xfd, 0x03, 0x0f, 0xaa, 0xef, 0x21, 0x00, 0xd1, 0x53, 0x2a, 0x43, 0x94,
    0xa0, 0x00, 0x20, 0x37, 0x40, 0x01, 0x80, 0xd2, 0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6, 0x70, 0x2d, 0x02, 0x94, 0xa0, 0x00, 0x20, 0x36, 0x00, 0x00, 0x80, 0xd2,
    0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8, 0xc0, 0x03, 0x5f, 0xd6, 0x41, 0x2d, 0x02, 0x94,
    0xa0, 0x00, 0x20, 0x36, 0x60, 0x00, 0x80, 0xd2, 0xef, 0x03, 0x1d, 0xaa, 0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6, 0x40, 0x3f, 0x40, 0xf9,
];
static HOME_DOCK_RECENT_OLD_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff, 0xff, 0x03, 0xc0, 0xff,
];
static HOME_DOCK_RECENT_OLD_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 60,
        expected: 0x94000000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0x9100c2c0,
        derive: PatchDerive::Fixed,
},
    AotPatch {
        offset: 68,
        expected: 0xd2800060,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd28000a0,
        derive: PatchDerive::Fixed,
},
];

// ---- 桌面快捷菜单：分别隐藏系统按钮（独立模板窗口，非函数入口） ----
// `ValidAppDetailsShortcutMenu`："应用详情"菜单项入口；将 false 单例判断改为恒 false 以隐藏该项。
static HOME_HIDE_APP_DETAILS_TEMPLATE_BYTES: &[u8] = &[
    0x01, 0x12, 0x91, 0x9a,
    0xe2, 0x03, 0x01, 0xaa,
    0x02, 0x00, 0x00, 0x14,
    0xc2, 0xc2, 0x00, 0x91,
    0xa1, 0x83, 0x5e, 0xf8,
    0x23, 0xf0, 0x40, 0xf8,
    0x63, 0x00, 0x00, 0xb4,
    0xc1, 0xc2, 0x00, 0x91,
    0x02, 0x00, 0x00, 0x14,
    0xc1, 0x82, 0x00, 0x91,
    0x62, 0x00, 0x20, 0x37,
    0xe0, 0x03, 0x01, 0xaa,
    0x02, 0x00, 0x00, 0x14,
    0xc0, 0xc2, 0x00, 0x91,
    0x08, 0x6f, 0xfc, 0x17,
    0xc0, 0xc2, 0x00, 0x91,
    0x06, 0x6f, 0xfc, 0x17,
];
static HOME_HIDE_APP_DETAILS_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 14: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 16: 0xfc000000 volatile
];
static HOME_HIDE_APP_DETAILS_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 36,
        expected: 0x910082c1,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c1, // add x1,x22,#0x20 -> add x1,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
];

// `ValidUninstallShortcutMenu`："卸载"菜单项入口；返回路径末尾恒改为 false 单例以隐藏该项。
static HOME_HIDE_UNINSTALL_TEMPLATE_BYTES: &[u8] = &[
    0xe2, 0x03, 0x01, 0xaa,
    0xa1, 0x03, 0x5f, 0xf8,
    0xf1, 0x26, 0x80, 0xd2,
    0x43, 0x68, 0x71, 0xb8,
    0x63, 0x80, 0x1c, 0x8b,
    0x81, 0x00, 0x20, 0x37,
    0x61, 0x00, 0x7c, 0xd2,
    0xe0, 0x03, 0x01, 0xaa,
    0x02, 0x00, 0x00, 0x14,
    0xc0, 0xc2, 0x00, 0x91,
    0xa3, 0x6e, 0xfc, 0x17,
    0xfd, 0x79, 0xbf, 0xa9,
    0xfd, 0x03, 0x0f, 0xaa,
    0xef, 0x01, 0x04, 0xd1,
];
static HOME_HIDE_UNINSTALL_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 10: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_HIDE_UNINSTALL_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 24,
        expected: 0xd27c0061,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c1, // eor x1,x3,#0x10 -> add x1,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
];

// `ValidSmallWindowShortcutMenu`："小窗"菜单项入口；小窗判断与运行态检查调用点均恒改为 false 单例。
static HOME_HIDE_SMALL_WINDOW_TEMPLATE_BYTES: &[u8] = &[
    0x21, 0xd8, 0x47, 0xf9,
    0xa0, 0x83, 0x1d, 0xf8,
    0x4c, 0x0f, 0x09, 0x94,
    0xa1, 0x83, 0x5d, 0xf8,
    0xe2, 0x03, 0x00, 0xaa,
    0x64, 0x3b, 0x40, 0xf9,
    0xff, 0xc1, 0xb1, 0x97,
    0xc0, 0x82, 0x00, 0x91,
    0x86, 0x71, 0xfc, 0x17,
    0xa1, 0x03, 0x5f, 0xf8,
    0xa2, 0x83, 0x5e, 0xf8,
    0xa3, 0x03, 0x5e, 0xf8,
    0x02, 0x00, 0x00, 0x94,
    0x81, 0x71, 0xfc, 0x17,
    0xfd, 0x79, 0xbf, 0xa9,
];
static HOME_HIDE_SMALL_WINDOW_TEMPLATE_MASK: &[u8] = &[
    0xff, 0x03, 0xc0, 0xff, // word 0: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 2: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 6: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 8: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 13: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
];
static HOME_HIDE_SMALL_WINDOW_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 28,
        expected: 0x910082c0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c0, // add x0,x22,#0x20 -> add x0,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 48,
        expected: 0x94000000,
        expected_mask: A64_BL_STRUCT_MASK,
        replacement: 0x9100c2c0, // bl _checkRunningStateCondition -> add x0,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
];

// `ValidMultipleSmallWindowShortcutMenu`："分屏/多小窗"菜单项入口；两处分支返回值恒改为 false 单例。
static HOME_HIDE_SPLIT_SCREEN_TEMPLATE_BYTES: &[u8] = &[
    0xa1, 0x03, 0x5e, 0xf8,
    0xe2, 0x03, 0x00, 0xaa,
    0x64, 0x3b, 0x40, 0xf9,
    0x27, 0xc5, 0xb1, 0x97,
    0xa1, 0x03, 0x5f, 0xf8,
    0x61, 0x00, 0x20, 0x37,
    0xc0, 0x82, 0x00, 0x91,
    0x02, 0x00, 0x00, 0x14,
    0xa0, 0x83, 0x5e, 0xf8,
    0xaa, 0x74, 0xfc, 0x17,
    0x80, 0x17, 0x09, 0x94,
    0xfd, 0x79, 0xbf, 0xa9,
];
static HOME_HIDE_SPLIT_SCREEN_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 3: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 9: 0xfc000000 volatile
    0x00, 0x00, 0x00, 0xfc, // word 10: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
];
static HOME_HIDE_SPLIT_SCREEN_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 24,
        expected: 0x910082c0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c0, // add x0,x22,#0x20 -> add x0,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 32,
        expected: 0xf85e83a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c0, // ldur x0,[x29,#-0x18] -> add x0,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
];

// `ValidAppIconSizeShortcutMenu`："图标大小"菜单项入口；返回路径末尾恒改为 false 单例以隐藏该项。
static HOME_HIDE_ICON_SIZE_TEMPLATE_BYTES: &[u8] = &[
    0xd0, 0x82, 0x00, 0x91,
    0x3f, 0x00, 0x10, 0x6b,
    0x41, 0x01, 0x00, 0x54,
    0xa1, 0x03, 0x5f, 0xf8,
    0x01, 0x01, 0x20, 0x36,
    0xa1, 0x03, 0x5d, 0xf8,
    0xa2, 0x83, 0x5d, 0xf8,
    0x5f, 0x00, 0x01, 0x6b,
    0x80, 0x00, 0x00, 0x54,
    0x61, 0x00, 0x7c, 0xd2,
    0xe0, 0x03, 0x01, 0xaa,
    0x02, 0x00, 0x00, 0x14,
    0xc0, 0xc2, 0x00, 0x91,
    0x59, 0x70, 0xfc, 0x17,
    0xfd, 0x79, 0xbf, 0xa9,
];
static HOME_HIDE_ICON_SIZE_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 13: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
];
static HOME_HIDE_ICON_SIZE_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 36,
        expected: 0xd27c0061,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c1, // eor x1,x3,#0x10 -> add x1,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
];

// `ValidEditShortcutMenuItem`："编辑"菜单项窗口起始 1 字位于前一函数末尾，补丁位于本函数返回路径，与分享功能补丁无重叠。
static HOME_HIDE_EDIT_TEMPLATE_BYTES: &[u8] = &[
    0x19, 0x6e, 0xfc, 0x17,
    0xfd, 0x79, 0xbf, 0xa9,
    0xfd, 0x03, 0x0f, 0xaa,
    0xef, 0xe1, 0x00, 0xd1,
    0xb6, 0x83, 0x1f, 0xf8,
    0xa1, 0x03, 0x1f, 0xf8,
    0xf0, 0x03, 0x02, 0xaa,
    0xe2, 0x03, 0x01, 0xaa,
    0xe1, 0x03, 0x10, 0xaa,
    0xa1, 0x83, 0x1e, 0xf8,
    0xa3, 0x03, 0x1e, 0xf8,
    0xa5, 0x83, 0x1d, 0xf8,
    0x60, 0x0f, 0x57, 0xf9,
    0xc9, 0x6e, 0xfc, 0x97,
    0xa1, 0x83, 0x5e, 0xf8,
    0x39, 0x00, 0x00, 0x94,
    0xe1, 0x03, 0x00, 0xaa,
    0xa1, 0x03, 0x1d, 0xf8,
    0x35, 0x6e, 0xfc, 0x97,
    0xa0, 0x03, 0x1f, 0xf8,
    0x41, 0x3f, 0x40, 0xf9,
    0x21, 0x34, 0x63, 0xf9,
    0x3f, 0x00, 0x16, 0x6b,
    0xc1, 0x01, 0x00, 0x54,
    0x40, 0x3f, 0x40, 0xf9,
    0x00, 0x0c, 0x51, 0xf9,
    0x70, 0x23, 0x40, 0xf9,
    0x1f, 0x00, 0x10, 0x6b,
    0x61, 0x00, 0x00, 0x54,
    0x62, 0xf3, 0x7c, 0xf9,
    0x40, 0x07, 0x09, 0x94,
    0x70, 0x27, 0x40, 0x91,
    0x10, 0xa2, 0x47, 0xf9,
    0xf0, 0x01, 0x00, 0xf9,
    0x64, 0x2b, 0x40, 0xf9,
    0xe2, 0x80, 0xba, 0x97,
    0xe1, 0x03, 0x00, 0xaa,
    0xa0, 0x83, 0x5e, 0xf8,
    0xf1, 0x26, 0x80, 0xd2,
    0x22, 0x68, 0x71, 0xb8,
    0x42, 0x80, 0x1c, 0x8b,
    0xa2, 0x03, 0x1e, 0xf8,
    0x01, 0xf0, 0x5f, 0xf8,
    0x21, 0x7c, 0x4c, 0xd3,
    0x3f, 0xec, 0x22, 0xf1,
    0x21, 0x02, 0x00, 0x54,
    0x40, 0x3f, 0x40, 0xf9,
    0x00, 0x20, 0x68, 0xf9,
    0x1f, 0x00, 0x16, 0x6b,
    0xa1, 0x01, 0x00, 0x54,
    0x40, 0x3f, 0x40, 0xf9,
    0x00, 0x0c, 0x51, 0xf9,
    0x70, 0x23, 0x40, 0xf9,
    0x1f, 0x00, 0x10, 0x6b,
    0x61, 0x00, 0x00, 0x54,
    0x62, 0xf3, 0x7c, 0xf9,
    0x26, 0x07, 0x09, 0x94,
    0x70, 0x27, 0x40, 0x91,
    0x10, 0xce, 0x46, 0xf9,
    0xf0, 0x01, 0x00, 0xf9,
    0x64, 0x2b, 0x40, 0xf9,
    0xc8, 0x80, 0xba, 0x97,
    0xa1, 0x03, 0x5f, 0xf8,
    0xd0, 0x82, 0x00, 0x91,
    0x3f, 0x00, 0x10, 0x6b,
    0xa1, 0x00, 0x00, 0x54,
    0xa1, 0x03, 0x5e, 0xf8,
    0x61, 0x00, 0x20, 0x36,
    0xc0, 0x82, 0x00, 0x91,
    0x02, 0x00, 0x00, 0x14,
    0xc0, 0xc2, 0x00, 0x91,
];
static HOME_HIDE_EDIT_TEMPLATE_MASK: &[u8] = &[
    0x00, 0x00, 0x00, 0xfc, // word 0: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 12: 0xffc003ff volatile
    0x00, 0x00, 0x00, 0xfc, // word 13: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 18: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 21: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 25: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 29: 0xffc003ff volatile
    0x00, 0x00, 0x00, 0xfc, // word 30: 0xfc000000 volatile
    0xff, 0x03, 0xc0, 0xff, // word 31: 0xffc003ff volatile
    0xff, 0x03, 0xc0, 0xff, // word 32: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 35: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 44: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 47: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 51: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff, // word 55: 0xffc003ff volatile
    0x00, 0x00, 0x00, 0xfc, // word 56: 0xfc000000 volatile
    0xff, 0x03, 0xc0, 0xff, // word 57: 0xffc003ff volatile
    0xff, 0x03, 0xc0, 0xff, // word 58: 0xffc003ff volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 61: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_HIDE_EDIT_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 272,
        expected: 0x910082c0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c0, // add x0,x22,#0x20 -> add x0,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
];

// `ValidDeleteShortcutMenuItem`："删除"菜单项入口；返回路径末尾恒改为 false 单例以隐藏该项。
static HOME_HIDE_DELETE_TEMPLATE_BYTES: &[u8] = &[
    0x3f, 0x40, 0x1f, 0xf1,
    0x40, 0x01, 0x00, 0x54,
    0xa1, 0x03, 0x5f, 0xf8,
    0x01, 0x01, 0x20, 0x36,
    0xa1, 0x03, 0x5e, 0xf8,
    0xc1, 0x00, 0x20, 0x37,
    0xa1, 0x83, 0x5e, 0xf8,
    0x81, 0x00, 0x20, 0x36,
    0x61, 0x00, 0x7c, 0xd2,
    0xe0, 0x03, 0x01, 0xaa,
    0x02, 0x00, 0x00, 0x14,
    0xc0, 0xc2, 0x00, 0x91,
    0xd9, 0x69, 0xfc, 0x17,
    0xfd, 0x79, 0xbf, 0xa9,
];
static HOME_HIDE_DELETE_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc, // word 12: 0xfc000000 volatile
    0xff, 0xff, 0xff, 0xff,
];
static HOME_HIDE_DELETE_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 32,
        expected: 0xd27c0061,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x9100c2c1, // eor x1,x3,#0x10 -> add x1,x22,#0x30 (false)
        derive: PatchDerive::Fixed,
    },
];

// ---- 新版桌面替代布局模板（通过 feature alternatives 与既有主/替代布局互斥选择） ----

// `_getTopPadding` 替代布局：指令重排后的完整 21 字窗口；补丁保留原语义并改写分支目标。
static HOME_DRAWER_TOP_1675_TEMPLATE_BYTES: &[u8] = &[
    0xe0, 0x03, 0x01, 0xaa,
    0xe1, 0x03, 0x02, 0xaa,
    0xa2, 0x83, 0x1f, 0xf8,
    0x58, 0x72, 0x0f, 0x94,
    0xa0, 0x00, 0x20, 0x36,
    0x00, 0x1c, 0x20, 0x6e,
    0xef, 0x03, 0x1d, 0xaa,
    0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6,
    0xa0, 0x83, 0x5f, 0xf8,
    0x71, 0x23, 0x80, 0xd2,
    0x01, 0x68, 0x71, 0xb8,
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
static HOME_DRAWER_TOP_1675_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc,
    0x1f, 0x00, 0xf8, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x1f, 0x00, 0x00, 0xff,
    0x1f, 0x00, 0xf8, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_DRAWER_TOP_1675_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 0,
        expected: 0xaa0103e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf81f03a1,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 36,
        expected: 0xf85f83a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xa97f07a0,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 44,
        expected: 0xb8716801,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb8716822,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 48,
        expected: 0x8b1c8021,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8042,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 56,
        expected: 0x6b10003f,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x6b10005f,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 64,
        expected: 0x372000a1,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0x37200002,
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 64,
            copy_mask: 0x0007ffe0,
        },
    },
    AotPatch {
        offset: 68,
        expected: 0x6e201c00,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb8417002,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 72,
        expected: 0xaa1d03ef,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8042,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 76,
        expected: 0xa8c179fd,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb840b042,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 80,
        expected: 0xd65f03c0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x3727fe22,
        derive: PatchDerive::Fixed,
    },
];

// `_buildTextWidget` 前置判断替代布局：22 字窗口；含未缩放 LDUR/STUR 结构掩码、分支重定位与指令消隐。
static HOME_DRAWER_EARLY_1675_TEMPLATE_BYTES: &[u8] = &[
    0xe0, 0x03, 0x02, 0xaa,
    0xa2, 0x03, 0x1f, 0xf8,
    0xe2, 0x03, 0x01, 0xaa,
    0xa1, 0x83, 0x1f, 0xf8,
    0xe1, 0x03, 0x03, 0xaa,
    0x01, 0x1c, 0xa0, 0x4e,
    0xa3, 0x83, 0x1e, 0xf8,
    0xa0, 0x03, 0x1a, 0xfc,
    0x21, 0x00, 0x80, 0xd2,
    0x67, 0x61, 0x20, 0x94,
    0xe2, 0x03, 0x00, 0xaa,
    0xa0, 0x83, 0x5e, 0xf8,
    0xa2, 0x03, 0x1e, 0xf8,
    0x40, 0xf0, 0x00, 0xb8,
    0x71, 0x23, 0x80, 0xd2,
    0x01, 0x68, 0x71, 0xb8,
    0x21, 0x80, 0x1c, 0x8b,
    0x70, 0x23, 0x40, 0xf9,
    0x3f, 0x00, 0x10, 0x6b,
    0x60, 0x37, 0x00, 0x54,
    0x41, 0x01, 0x20, 0x36,
    0xe1, 0x03, 0x00, 0xaa,
];
static HOME_DRAWER_EARLY_1675_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x0f, 0xe0, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0x1f, 0x00, 0x00, 0xff,
    0x1f, 0x00, 0xf8, 0xff,
    0xff, 0xff, 0xff, 0xff,
];
static HOME_DRAWER_EARLY_1675_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 0,
        expected: 0xaa0203e0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xa93f07a2,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 4,
        expected: 0xf81f03a2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf81e83a3,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 8,
        expected: 0xaa0103e2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xfc0003a0,
        derive: PatchDerive::CopyBitsFrom {
            source_offset: 28,
            copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
        },
    },
    AotPatch {
        offset: 12,
        expected: 0xf81f83a1,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd2802371,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 16,
        expected: 0xaa0303e1,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb8716864,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 20,
        expected: 0x4ea01c01,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8084,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 24,
        expected: 0xf81e83a3,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf9402370,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 28,
        expected: 0xfc1a03a0,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0x6b10009f,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 32,
        expected: 0xd2800021,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x54000000,
        derive: PatchDerive::RetargetBranch { source_offset: 76 },
    },
    AotPatch {
        offset: 36,
        expected: 0x94206167,
        expected_mask: A64_BL_STRUCT_MASK,
        // 非无字模式直接走正常标题构建路径，避免把工作区也当作无字模式隐藏标题。
        replacement: 0x372000a4,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 40,
        expected: 0xaa0003e2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb8417024,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 44,
        expected: 0xf85e83a0,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x8b1c8084,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 48,
        expected: 0xf81e03a2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb840b084,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 52,
        expected: 0xb800f040,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x37200004,
        derive: PatchDerive::RetargetBranch { source_offset: 80 },
    },
    AotPatch {
        offset: 56,
        expected: 0xd2802371,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd2800021,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 60,
        expected: 0xb8716801,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0x94000000,
        derive: PatchDerive::RetargetBranch { source_offset: 36 },
    },
    AotPatch {
        offset: 64,
        expected: 0x8b1c8021,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf85e83a3,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 68,
        expected: 0xf9402370,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf81e03a0,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 72,
        expected: 0x6b10003f,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xb800f003,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 76,
        expected: 0x54003760,
        expected_mask: A64_B_COND_STRUCT_MASK,
        replacement: 0xaa0303e1,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 80,
        expected: 0x36200141,
        expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
        replacement: 0xd503201f,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 84,
        expected: 0xaa0003e1,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd503201f,
        derive: PatchDerive::Fixed,
    },
];

// `HotseatsList._migrateOverflowFixedToWorkspaceIfNeeded` 替代布局：19 字窗口，两处立即数上限调整。
static HOME_DOCK_MIGRATE_1675_TEMPLATE_BYTES: &[u8] = &[
    0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6,
    0xa0, 0x83, 0x5f, 0xf8,
    0x01, 0xb0, 0x42, 0xb8,
    0x21, 0x80, 0x1c, 0x8b,
    0x22, 0xb0, 0x40, 0xb8,
    0x43, 0x7c, 0x41, 0x93,
    0x7f, 0x14, 0x00, 0xf1,
    0xac, 0x00, 0x00, 0x54,
    0xe0, 0x03, 0x16, 0xaa,
    0xef, 0x03, 0x1d, 0xaa,
    0xfd, 0x79, 0xc1, 0xa8,
    0xc0, 0x03, 0x5f, 0xd6,
    0xa2, 0x00, 0x80, 0xd2,
    0x64, 0x3b, 0x40, 0xf9,
    0x08, 0x11, 0x13, 0x94,
    0xe1, 0x03, 0x00, 0xaa,
    0x64, 0x2b, 0x43, 0xf9,
    0x62, 0x80, 0x1a, 0x94,
];
static HOME_DOCK_MIGRATE_1675_TEMPLATE_MASK: &[u8] = &[
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff,
    0x00, 0x00, 0x00, 0xfc,
    0xff, 0xff, 0xff, 0xff,
    0xff, 0x03, 0xc0, 0xff,
    0x00, 0x00, 0x00, 0xfc,
];
static HOME_DOCK_MIGRATE_1675_PATCHES: &[AotPatch] = &[
    AotPatch {
        offset: 28,
        expected: 0xf100147f,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xf100247f,
        derive: PatchDerive::Fixed,
    },
    AotPatch {
        offset: 52,
        expected: 0xd28000a2,
        expected_mask: PATCH_MASK_EXACT,
        replacement: 0xd2800122,
        derive: PatchDerive::Fixed,
    },
];


const HOME_AOT_WORLD_TEMPLATE_INDEX: usize = 0;
const HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX: usize = 1;
const HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX: usize = 2;
const HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX: usize = 3;
const HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX: usize = 4;
const HOME_AOT_REPORT_TEMPLATE_INDEX: usize = 5;
const HOME_AOT_SHARE_TEMPLATE_INDEX: usize = 6;
const HOME_AOT_SHORTCUT_BG_TEMPLATE_INDEX: usize = 7;
const HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX: usize = 8;
const HOME_AOT_DOCK_FIXED_OLD_TEMPLATE_INDEX: usize = 9;
const HOME_AOT_DOCK_MIGRATE_TEMPLATE_INDEX: usize = 10;
const HOME_AOT_DOCK_RECENT_NEW_TEMPLATE_INDEX: usize = 11;
const HOME_AOT_DOCK_RECENT_OLD_TEMPLATE_INDEX: usize = 12;
const HOME_AOT_SHARE_ONITEM_TEMPLATE_INDEX: usize = 13;
const HOME_AOT_SHORTCUT_BACKDROP_TEMPLATE_INDEX: usize = 14;
const HOME_AOT_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_INDEX: usize = 15;
const HOME_AOT_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_INDEX: usize = 16;
const HOME_AOT_HIDE_APP_DETAILS_TEMPLATE_INDEX: usize = 17;
const HOME_AOT_HIDE_UNINSTALL_TEMPLATE_INDEX: usize = 18;
const HOME_AOT_HIDE_SMALL_WINDOW_TEMPLATE_INDEX: usize = 19;
const HOME_AOT_HIDE_SPLIT_SCREEN_TEMPLATE_INDEX: usize = 20;
const HOME_AOT_HIDE_ICON_SIZE_TEMPLATE_INDEX: usize = 21;
const HOME_AOT_HIDE_EDIT_TEMPLATE_INDEX: usize = 22;
const HOME_AOT_HIDE_DELETE_TEMPLATE_INDEX: usize = 23;
const HOME_AOT_DRAWER_TOP_1675_TEMPLATE_INDEX: usize = 24;
const HOME_AOT_DRAWER_EARLY_1675_TEMPLATE_INDEX: usize = 25;
const HOME_AOT_DOCK_MIGRATE_1675_TEMPLATE_INDEX: usize = 26;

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
    AotSignature {
        name: "home-share-app-template",
        module: HOME_APP_LIB,
        bytes: HOME_SHARE_TEMPLATE_BYTES,
        mask: HOME_SHARE_TEMPLATE_MASK,
        patches: HOME_SHARE_PRIMARY_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-shortcut-glass-template",
        module: HOME_APP_LIB,
        bytes: HOME_SHORTCUT_BG_TEMPLATE_BYTES,
        mask: HOME_SHORTCUT_BG_TEMPLATE_MASK,
        patches: HOME_SHORTCUT_BG_PRIMARY_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-dock-fixed-new-template",
        module: HOME_APP_LIB,
        bytes: HOME_DOCK_FIXED_NEW_TEMPLATE_BYTES,
        mask: HOME_DOCK_FIXED_NEW_TEMPLATE_MASK,
        patches: HOME_DOCK_FIXED_NEW_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-dock-fixed-old-template",
        module: HOME_APP_LIB,
        bytes: HOME_DOCK_FIXED_OLD_TEMPLATE_BYTES,
        mask: HOME_DOCK_FIXED_OLD_TEMPLATE_MASK,
        patches: HOME_DOCK_FIXED_OLD_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-dock-migrate-template",
        module: HOME_APP_LIB,
        bytes: HOME_DOCK_MIGRATE_TEMPLATE_BYTES,
        mask: HOME_DOCK_MIGRATE_TEMPLATE_MASK,
        patches: HOME_DOCK_MIGRATE_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-dock-recent-new-template",
        module: HOME_APP_LIB,
        bytes: HOME_DOCK_RECENT_NEW_TEMPLATE_BYTES,
        mask: HOME_DOCK_RECENT_NEW_TEMPLATE_MASK,
        patches: HOME_DOCK_RECENT_NEW_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-dock-recent-old-template",
        module: HOME_APP_LIB,
        bytes: HOME_DOCK_RECENT_OLD_TEMPLATE_BYTES,
        mask: HOME_DOCK_RECENT_OLD_TEMPLATE_MASK,
        patches: HOME_DOCK_RECENT_OLD_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-share-onitem-template",
        module: HOME_APP_LIB,
        bytes: HOME_SHARE_ONITEM_TEMPLATE_BYTES,
        mask: HOME_SHARE_ONITEM_TEMPLATE_MASK,
        patches: HOME_SHARE_ONITEM_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-shortcut-backdrop-template",
        module: HOME_APP_LIB,
        bytes: HOME_SHORTCUT_BACKDROP_TEMPLATE_BYTES,
        mask: HOME_SHORTCUT_BACKDROP_TEMPLATE_MASK,
        patches: HOME_SHORTCUT_BACKDROP_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-shortcut-backdrop-material-template",
        module: HOME_APP_LIB,
        bytes: HOME_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_BYTES,
        mask: HOME_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_MASK,
        patches: HOME_SHORTCUT_BACKDROP_MATERIAL_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-shortcut-material-effective-template",
        module: HOME_APP_LIB,
        bytes: HOME_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_BYTES,
        mask: HOME_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_MASK,
        patches: HOME_SHORTCUT_MATERIAL_EFFECTIVE_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-hide-app-details-template",
        module: HOME_APP_LIB,
        bytes: HOME_HIDE_APP_DETAILS_TEMPLATE_BYTES,
        mask: HOME_HIDE_APP_DETAILS_TEMPLATE_MASK,
        patches: HOME_HIDE_APP_DETAILS_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-hide-uninstall-template",
        module: HOME_APP_LIB,
        bytes: HOME_HIDE_UNINSTALL_TEMPLATE_BYTES,
        mask: HOME_HIDE_UNINSTALL_TEMPLATE_MASK,
        patches: HOME_HIDE_UNINSTALL_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-hide-small-window-template",
        module: HOME_APP_LIB,
        bytes: HOME_HIDE_SMALL_WINDOW_TEMPLATE_BYTES,
        mask: HOME_HIDE_SMALL_WINDOW_TEMPLATE_MASK,
        patches: HOME_HIDE_SMALL_WINDOW_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-hide-split-screen-template",
        module: HOME_APP_LIB,
        bytes: HOME_HIDE_SPLIT_SCREEN_TEMPLATE_BYTES,
        mask: HOME_HIDE_SPLIT_SCREEN_TEMPLATE_MASK,
        patches: HOME_HIDE_SPLIT_SCREEN_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-hide-icon-size-template",
        module: HOME_APP_LIB,
        bytes: HOME_HIDE_ICON_SIZE_TEMPLATE_BYTES,
        mask: HOME_HIDE_ICON_SIZE_TEMPLATE_MASK,
        patches: HOME_HIDE_ICON_SIZE_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-hide-edit-template",
        module: HOME_APP_LIB,
        bytes: HOME_HIDE_EDIT_TEMPLATE_BYTES,
        mask: HOME_HIDE_EDIT_TEMPLATE_MASK,
        patches: HOME_HIDE_EDIT_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-hide-delete-template",
        module: HOME_APP_LIB,
        bytes: HOME_HIDE_DELETE_TEMPLATE_BYTES,
        mask: HOME_HIDE_DELETE_TEMPLATE_MASK,
        patches: HOME_HIDE_DELETE_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-drawer-top-padding-1675-template",
        module: HOME_APP_LIB,
        bytes: HOME_DRAWER_TOP_1675_TEMPLATE_BYTES,
        mask: HOME_DRAWER_TOP_1675_TEMPLATE_MASK,
        patches: HOME_DRAWER_TOP_1675_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-drawer-text-early-1675-template",
        module: HOME_APP_LIB,
        bytes: HOME_DRAWER_EARLY_1675_TEMPLATE_BYTES,
        mask: HOME_DRAWER_EARLY_1675_TEMPLATE_MASK,
        patches: HOME_DRAWER_EARLY_1675_PATCHES,
        fallback_patches: &[],
        validation_only: false,
    },
    AotSignature {
        name: "home-dock-migrate-1675-template",
        module: HOME_APP_LIB,
        bytes: HOME_DOCK_MIGRATE_1675_TEMPLATE_BYTES,
        mask: HOME_DOCK_MIGRATE_1675_TEMPLATE_MASK,
        patches: HOME_DOCK_MIGRATE_1675_PATCHES,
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
const HOME_DRAWER_1675_SITES: [usize; 4] = [
    HOME_AOT_DRAWER_TOP_1675_TEMPLATE_INDEX,
    HOME_AOT_DRAWER_EARLY_1675_TEMPLATE_INDEX,
    HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX,
    HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX,
];
const HOME_DRAWER_ALTS: [&[usize]; 1] = [&HOME_DRAWER_1675_SITES];
const HOME_REPORT_SITES: [usize; 1] = [HOME_AOT_REPORT_TEMPLATE_INDEX];
const HOME_SHARE_SITES: [usize; 2] = [
    HOME_AOT_SHARE_TEMPLATE_INDEX,
    HOME_AOT_SHARE_ONITEM_TEMPLATE_INDEX,
];
const HOME_SHORTCUT_GLASS_SITES: [usize; 4] = [
    HOME_AOT_SHORTCUT_BG_TEMPLATE_INDEX,
    HOME_AOT_SHORTCUT_BACKDROP_TEMPLATE_INDEX,
    HOME_AOT_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_INDEX,
    HOME_AOT_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_INDEX,
];
const HOME_HIDE_APP_DETAILS_SITES: [usize; 1] = [HOME_AOT_HIDE_APP_DETAILS_TEMPLATE_INDEX];
const HOME_HIDE_UNINSTALL_SITES: [usize; 1] = [HOME_AOT_HIDE_UNINSTALL_TEMPLATE_INDEX];
const HOME_HIDE_SMALL_WINDOW_SITES: [usize; 1] = [HOME_AOT_HIDE_SMALL_WINDOW_TEMPLATE_INDEX];
const HOME_HIDE_SPLIT_SCREEN_SITES: [usize; 1] = [HOME_AOT_HIDE_SPLIT_SCREEN_TEMPLATE_INDEX];
const HOME_HIDE_ICON_SIZE_SITES: [usize; 1] = [HOME_AOT_HIDE_ICON_SIZE_TEMPLATE_INDEX];
const HOME_HIDE_EDIT_SITES: [usize; 1] = [HOME_AOT_HIDE_EDIT_TEMPLATE_INDEX];
const HOME_HIDE_DELETE_SITES: [usize; 1] = [HOME_AOT_HIDE_DELETE_TEMPLATE_INDEX];
const HOME_DOCK_FIXED_NEW_SITES: [usize; 2] = [
    HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX,
    HOME_AOT_DOCK_MIGRATE_TEMPLATE_INDEX,
];
const HOME_DOCK_FIXED_OLD_SITES: [usize; 2] = [
    HOME_AOT_DOCK_FIXED_OLD_TEMPLATE_INDEX,
    HOME_AOT_DOCK_MIGRATE_TEMPLATE_INDEX,
];
const HOME_DOCK_FIXED_1675_SITES: [usize; 2] = [
    HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX,
    HOME_AOT_DOCK_MIGRATE_1675_TEMPLATE_INDEX,
];
const HOME_DOCK_FIXED_ALTS: [&[usize]; 2] =
    [&HOME_DOCK_FIXED_OLD_SITES, &HOME_DOCK_FIXED_1675_SITES];
const HOME_DOCK_RECENT_NEW_SITES: [usize; 1] = [HOME_AOT_DOCK_RECENT_NEW_TEMPLATE_INDEX];
const HOME_DOCK_RECENT_OLD_SITES: [usize; 1] = [HOME_AOT_DOCK_RECENT_OLD_TEMPLATE_INDEX];
const HOME_DOCK_RECENT_ALTS: [&[usize]; 1] = [&HOME_DOCK_RECENT_OLD_SITES];

const HOME_FEATURE_WORLD: usize = 0;
const HOME_FEATURE_DRAWER: usize = 1;
const HOME_FEATURE_REPORT: usize = 2;
const HOME_FEATURE_SHARE: usize = 3;
const HOME_FEATURE_SHORTCUT_GLASS: usize = 4;
const HOME_FEATURE_DOCK_FIXED: usize = 5;
const HOME_FEATURE_DOCK_RECENTS: usize = 6;
const HOME_FEATURE_HIDE_APP_DETAILS: usize = 7;
const HOME_FEATURE_HIDE_UNINSTALL: usize = 8;
const HOME_FEATURE_HIDE_SMALL_WINDOW: usize = 9;
const HOME_FEATURE_HIDE_SPLIT_SCREEN: usize = 10;
const HOME_FEATURE_HIDE_ICON_SIZE: usize = 11;
const HOME_FEATURE_HIDE_EDIT: usize = 12;
const HOME_FEATURE_HIDE_DELETE: usize = 13;
const HOME_FEATURE_COUNT: usize = 14;

static HOME_FEATURE_SPECS: [HomeFeatureSpec; HOME_FEATURE_COUNT] = [
    HomeFeatureSpec {
        name: "world_circulate",
        config_key: HOME_CONFIG_KEY,
        sites: &HOME_WORLD_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "drawer_titles",
        config_key: HOME_CONFIG_DRAWER_KEY,
        sites: &HOME_DRAWER_SITES,
        alternatives: &HOME_DRAWER_ALTS,
    },
    HomeFeatureSpec {
        name: "hide_report",
        config_key: HOME_CONFIG_REPORT_KEY,
        sites: &HOME_REPORT_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "share_app",
        config_key: HOME_CONFIG_SHARE_KEY,
        sites: &HOME_SHARE_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "shortcut_glass",
        config_key: HOME_CONFIG_SHORTCUT_GLASS_KEY,
        sites: &HOME_SHORTCUT_GLASS_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "dock_fixed_apps",
        config_key: HOME_CONFIG_DOCK_FIXED_KEY,
        sites: &HOME_DOCK_FIXED_NEW_SITES,
        alternatives: &HOME_DOCK_FIXED_ALTS,
    },
    HomeFeatureSpec {
        name: "dock_recent_apps",
        config_key: HOME_CONFIG_DOCK_RECENTS_KEY,
        sites: &HOME_DOCK_RECENT_NEW_SITES,
        alternatives: &HOME_DOCK_RECENT_ALTS,
    },
    HomeFeatureSpec {
        name: "hide_app_details",
        config_key: HOME_CONFIG_HIDE_APP_DETAILS_KEY,
        sites: &HOME_HIDE_APP_DETAILS_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "hide_uninstall",
        config_key: HOME_CONFIG_HIDE_UNINSTALL_KEY,
        sites: &HOME_HIDE_UNINSTALL_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "hide_small_window",
        config_key: HOME_CONFIG_HIDE_SMALL_WINDOW_KEY,
        sites: &HOME_HIDE_SMALL_WINDOW_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "hide_split_screen",
        config_key: HOME_CONFIG_HIDE_SPLIT_SCREEN_KEY,
        sites: &HOME_HIDE_SPLIT_SCREEN_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "hide_icon_size",
        config_key: HOME_CONFIG_HIDE_ICON_SIZE_KEY,
        sites: &HOME_HIDE_ICON_SIZE_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "hide_edit",
        config_key: HOME_CONFIG_HIDE_EDIT_KEY,
        sites: &HOME_HIDE_EDIT_SITES,
        alternatives: &[],
    },
    HomeFeatureSpec {
        name: "hide_delete",
        config_key: HOME_CONFIG_HIDE_DELETE_KEY,
        sites: &HOME_HIDE_DELETE_SITES,
        alternatives: &[],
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
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
    HomeFeatureState::new(),
];

/// 查找指定模块（完整库名或路径最后一段精确匹配），返回 `(load_base, exec_addr, exec_len)`；未找到返回 0。
fn find_module(suffix: &str) -> (usize, usize, usize) {
    let name = cstring(suffix);
    let mut search = PhdrSearch {
        result: (0, 0, 0),
        target: name.as_ptr(),
    };
    let data = (&mut search as *mut PhdrSearch).cast::<c_void>();
    // SAFETY: `data` 指向本栈帧的 `PhdrSearch`，在 `dl_iterate_phdr` 同步回调期间有效。
    let _ = unsafe { dl_iterate_phdr(phdr_cb, data) };
    search.result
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

#[cfg(test)]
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
    let search = unsafe { &mut *(data as *mut PhdrSearch) };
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
            search.result = (info.dlpi_addr, exec, len);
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
            (PatchDerive::Fixed, A64_UNSCALED_OFFSET_STRUCT_MASK) => {
                if (patch.expected & 0x3b20_0000) != 0x3800_0000 {
                    return Err("structural patch expected must be unscaled LDUR/STUR");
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
    One { sites: Vec<usize>, hits: Vec<usize> },
    Conflict,
    Invalid(&'static str),
}

#[derive(Debug, PartialEq, Eq)]
enum FeatureGroupScan {
    None,
    Complete(Vec<usize>),
    Partial,
    Conflict,
    Invalid(&'static str),
}

fn scan_feature_site_group<B: PatchBackend>(
    spec_name: &str,
    sites: &[usize],
    signatures: &[AotSignature],
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> FeatureGroupScan {
    if sites.is_empty() {
        return FeatureGroupScan::Invalid("feature has no sites");
    }
    let mut hits = Vec::with_capacity(sites.len());
    let mut any_found = false;
    let mut any_missing = false;
    for &site_idx in sites {
        let Some(sig) = signatures.get(site_idx) else {
            return FeatureGroupScan::Invalid("signature index out of range");
        };
        if let Err(reason) = validate_signature(sig) {
            backend.log(&format!("AOT: {} signature invalid: {reason}", sig.name));
            return FeatureGroupScan::Invalid(reason);
        }
        match scan_signature_with(sig, exec, exec_len, backend) {
            ScanOutcome::Found(hit) => {
                if hits.contains(&hit) {
                    backend.log(&format!(
                        "AOT conflict: feature={spec_name} matched duplicate site address 0x{hit:x}; rejecting all writes"
                    ));
                    return FeatureGroupScan::Conflict;
                }
                hits.push(hit);
                any_found = true;
            }
            ScanOutcome::NotFound => {
                any_missing = true;
            }
            ScanOutcome::Multiple { first, second } => {
                backend.log(&format!(
                    "AOT conflict: {} (feature={spec_name}) matched multiple locations 0x{first:x} and 0x{second:x}; rejecting all writes",
                    sig.name
                ));
                return FeatureGroupScan::Conflict;
            }
            ScanOutcome::Invalid(reason) => {
                backend.log(&format!("AOT: {} scan failed: {reason}", sig.name));
                return FeatureGroupScan::Invalid(reason);
            }
        }
    }
    if any_found && any_missing {
        FeatureGroupScan::Partial
    } else if any_missing {
        FeatureGroupScan::None
    } else {
        FeatureGroupScan::Complete(hits)
    }
}

/// 扫描一个功能的全部站点模板（主布局与显式替代布局）：主布局或任一替代布局必须
/// 完整且唯一命中，且只能有一个布局命中；结构多命中 / 重复地址 / 多个布局同时命中
/// 或仅部分站点命中一律拒绝写入，全部未命中才视为版本不支持。
fn select_unique_feature_sites<B: PatchBackend>(
    spec: &HomeFeatureSpec,
    signatures: &[AotSignature],
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> FeatureChoice {
    if spec.sites.is_empty() || spec.sites.len() > HOME_FEATURE_MAX_SITES {
        return FeatureChoice::Invalid("feature has no sites");
    }
    let expected_len = spec.sites.len();
    let mut selected: Option<(Vec<usize>, Vec<usize>)> = None;
    let mut any_partial = false;
    let groups = core::iter::once(spec.sites).chain(spec.alternatives.iter().copied());
    for sites in groups {
        if sites.len() != expected_len {
            backend.log(&format!(
                "AOT: feature={} variant site count {} differs from primary {}; rejecting all writes",
                spec.name,
                sites.len(),
                expected_len
            ));
            return FeatureChoice::Invalid("feature variant site count mismatch");
        }
        match scan_feature_site_group(spec.name, sites, signatures, exec, exec_len, backend) {
            FeatureGroupScan::Invalid(reason) => return FeatureChoice::Invalid(reason),
            FeatureGroupScan::Conflict => return FeatureChoice::Conflict,
            FeatureGroupScan::Partial => any_partial = true,
            FeatureGroupScan::None => {}
            FeatureGroupScan::Complete(hits) => {
                if selected.is_some() {
                    backend.log(&format!(
                        "AOT conflict: feature={} matched more than one layout variant; rejecting all writes",
                        spec.name
                    ));
                    return FeatureChoice::Conflict;
                }
                selected = Some((sites.to_vec(), hits));
            }
        }
    }
    match selected {
        Some((sites, hits)) => FeatureChoice::One { sites, hits },
        None if any_partial => {
            backend.log(&format!(
                "AOT conflict: feature={} partially matched sites without a complete layout variant; rejecting all writes",
                spec.name
            ));
            FeatureChoice::Conflict
        }
        None => FeatureChoice::None,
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
    /// 调用方必须先用 `mapping()` 校验 `addr..addr+4` 完整可读且按 4 字节对齐。
    fn read_u32_raw(&self, addr: usize) -> u32 {
        u32::from_le_bytes([
            self.read_byte(addr),
            self.read_byte(addr + 1),
            self.read_byte(addr + 2),
            self.read_byte(addr + 3),
        ])
    }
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

    fn read_u32_raw(&self, addr: usize) -> u32 {
        // SAFETY: 调用方已确认 `addr..addr+4` 完整落在可读映射内且按 4 字节对齐。
        unsafe { core::ptr::read_unaligned(addr as *const u32) }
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

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum ConcreteRewriteMode {
    Apply,
    Restore,
    Repair,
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
    let mode = if forward {
        ConcreteRewriteMode::Apply
    } else {
        ConcreteRewriteMode::Restore
    };
    rewrite_concrete_patches_mode(
        feature_label,
        patches,
        site_count,
        exec,
        exec_len,
        backend,
        mode,
    )
}

/// 将已知 partial 状态（每个指令字均为 original 或 replacement）事务补齐为完整 replacement。
/// 不猜测未知值；写入前逐字校验，失败按修复前实际值回滚。
fn repair_mixed_concrete_patches<B: PatchBackend>(
    feature_label: &str,
    patches: &[ConcretePatch],
    site_count: usize,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> bool {
    rewrite_concrete_patches_mode(
        feature_label,
        patches,
        site_count,
        exec,
        exec_len,
        backend,
        ConcreteRewriteMode::Repair,
    )
}

fn rewrite_concrete_patches_mode<B: PatchBackend>(
    feature_label: &str,
    patches: &[ConcretePatch],
    site_count: usize,
    exec: usize,
    exec_len: usize,
    backend: &B,
    mode: ConcreteRewriteMode,
) -> bool {
    let op = match mode {
        ConcreteRewriteMode::Apply => "apply",
        ConcreteRewriteMode::Restore => "restore",
        ConcreteRewriteMode::Repair => "repair",
    };
    let repair = mode == ConcreteRewriteMode::Repair;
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
            expected: if mode == ConcreteRewriteMode::Restore {
                patch.replacement
            } else {
                patch.original
            },
            replacement: if mode == ConcreteRewriteMode::Restore {
                patch.original
            } else {
                patch.replacement
            },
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

    // 只读阶段：全部补丁的当前指令必须可信；失败不写任何字节。
    // Repair 模式只接受 original 或 replacement，并记录实际值用于失败回滚。
    for (index, pp) in planned.iter_mut().enumerate() {
        let Some(cur) = backend.read_u32(pp.addr) else {
            backend.log(&format!(
                "AOT: {feature_label} [{op}] validation failed at 0x{:x}: target unreadable",
                pp.addr
            ));
            return false;
        };
        if repair {
            let patch = &patches[index];
            if cur != patch.original && cur != patch.replacement {
                backend.log(&format!(
                    "AOT: {feature_label} [{op}] validation failed at 0x{}: expected original 0x{:08x} or replacement 0x{:08x}, got 0x{cur:08x}",
                    pp.addr, patch.original, patch.replacement
                ));
                return false;
            }
            pp.expected = cur;
        } else if cur != pp.expected {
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
                "AOT: {feature_label} [{op}] rollback wrote pre-operation value to {}/{} feature patch(es)",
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
        let verb = match mode {
            ConcreteRewriteMode::Apply => "patched",
            ConcreteRewriteMode::Restore => "restored",
            ConcreteRewriteMode::Repair => "repaired",
        };
        backend.log(&format!(
            "AOT: {feature_label} [{op}] {verb} & verified {}/{} feature patch(es) across {site_count} site(s) on {} page(s)",
            planned.len(),
            planned.len(),
            pages.len()
        ));
        if mode == ConcreteRewriteMode::Apply {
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
        } else if repair {
            for (index, pp) in planned.iter().enumerate() {
                let patch = &patches[index];
                if pp.expected == patch.original {
                    backend.log(&format!(
                        "AOT: {feature_label} [repair] completed reverted patch {}/{} addr=0x{:x} original=0x{:08x} replacement=0x{:08x}",
                        index + 1,
                        planned.len(),
                        pp.addr,
                        pp.expected,
                        pp.replacement
                    ));
                }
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
        "AOT: {feature_label} [{op}] rollback wrote pre-operation value to {}/{} feature patch(es)",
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

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
struct HomeNativeConfig {
    enabled: bool,
    show_drawer_titles: bool,
    hide_report: bool,
    share_app: bool,
    shortcut_glass: bool,
    dock_fixed_apps: bool,
    dock_recent_apps: bool,
    hide_app_details: bool,
    hide_uninstall: bool,
    hide_small_window: bool,
    hide_split_screen: bool,
    hide_icon_size: bool,
    hide_edit: bool,
    hide_delete: bool,
    updated_at: u64,
}

fn home_native_config_flags(config: &HomeNativeConfig) -> [bool; HOME_FEATURE_COUNT] {
    [
        config.enabled,
        config.show_drawer_titles,
        config.hide_report,
        config.share_app,
        config.shortcut_glass,
        config.dock_fixed_apps,
        config.dock_recent_apps,
        config.hide_app_details,
        config.hide_uninstall,
        config.hide_small_window,
        config.hide_split_screen,
        config.hide_icon_size,
        config.hide_edit,
        config.hide_delete,
    ]
}

fn home_config_keys_text(flags: [bool; HOME_FEATURE_COUNT]) -> String {
    let mut out = String::new();
    for feature in 0..HOME_FEATURE_COUNT {
        if feature > 0 {
            out.push(' ');
        }
        out.push_str(HOME_FEATURE_SPECS[feature].config_key);
        out.push('=');
        out.push(char::from(b'0' + u8::from(flags[feature])));
    }
    out
}

fn current_home_enabled_flags() -> [bool; HOME_FEATURE_COUNT] {
    let mut flags = [false; HOME_FEATURE_COUNT];
    for feature in 0..HOME_FEATURE_COUNT {
        flags[feature] = HOME_FEATURE_STATES[feature]
            .enabled
            .load(Ordering::Acquire);
    }
    flags
}

fn parse_home_native_bool(raw_value: &str) -> Result<bool, &'static str> {
    let normalized = raw_value.trim().to_ascii_lowercase();
    match normalized.as_str() {
        "1" | "true" | "on" => Ok(true),
        "0" | "false" | "off" => Ok(false),
        _ => Err("invalid boolean value"),
    }
}

/// 解析原生配置文件：只认各功能开关与可选 `updated_at`，缺单个开关时该项按关闭处理；
/// 无任何功能键返回 None，重复键或非法布尔值返回错误。
fn parse_home_native_config_entry(text: &str) -> Result<Option<HomeNativeConfig>, &'static str> {
    let mut flags: [Option<bool>; HOME_FEATURE_COUNT] = [None; HOME_FEATURE_COUNT];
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
        for feature in 0..HOME_FEATURE_COUNT {
            if key == HOME_FEATURE_SPECS[feature].config_key {
                if flags[feature].is_some() {
                    return Err("duplicate key");
                }
                flags[feature] = Some(parse_home_native_bool(raw_value)?);
                break;
            }
        }
    }
    if flags.iter().all(Option::is_none) {
        return Ok(None);
    }
    Ok(Some(HomeNativeConfig {
        enabled: flags[HOME_FEATURE_WORLD].unwrap_or(false),
        show_drawer_titles: flags[HOME_FEATURE_DRAWER].unwrap_or(false),
        hide_report: flags[HOME_FEATURE_REPORT].unwrap_or(false),
        share_app: flags[HOME_FEATURE_SHARE].unwrap_or(false),
        shortcut_glass: flags[HOME_FEATURE_SHORTCUT_GLASS].unwrap_or(false),
        dock_fixed_apps: flags[HOME_FEATURE_DOCK_FIXED].unwrap_or(false),
        dock_recent_apps: flags[HOME_FEATURE_DOCK_RECENTS].unwrap_or(false),
        hide_app_details: flags[HOME_FEATURE_HIDE_APP_DETAILS].unwrap_or(false),
        hide_uninstall: flags[HOME_FEATURE_HIDE_UNINSTALL].unwrap_or(false),
        hide_small_window: flags[HOME_FEATURE_HIDE_SMALL_WINDOW].unwrap_or(false),
        hide_split_screen: flags[HOME_FEATURE_HIDE_SPLIT_SCREEN].unwrap_or(false),
        hide_icon_size: flags[HOME_FEATURE_HIDE_ICON_SIZE].unwrap_or(false),
        hide_edit: flags[HOME_FEATURE_HIDE_EDIT].unwrap_or(false),
        hide_delete: flags[HOME_FEATURE_HIDE_DELETE].unwrap_or(false),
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
/// 功能保持其显式启停决策，不被磁盘配置覆盖。返回全部功能当前生效的开启状态。
fn reload_home_native_config(trigger: &str) -> [bool; HOME_FEATURE_COUNT] {
    let outcome = read_home_native_config(HOME_CONFIG_PATHS);
    let apply = |desired: [bool; HOME_FEATURE_COUNT]| {
        for feature in 0..HOME_FEATURE_COUNT {
            let state = &HOME_FEATURE_STATES[feature];
            if !state.from_jni.load(Ordering::Acquire) {
                state.enabled.store(desired[feature], Ordering::Release);
            }
        }
        let mut current = [false; HOME_FEATURE_COUNT];
        for feature in 0..HOME_FEATURE_COUNT {
            current[feature] = HOME_FEATURE_STATES[feature].enabled.load(Ordering::Acquire);
        }
        current
    };
    let disabled = [false; HOME_FEATURE_COUNT];
    let flags = match outcome {
        HomeConfigRead::Loaded { path, config } => {
            let flags = home_native_config_flags(&config);
            log(&format!(
                "home: native config [{trigger}] path={path} {}",
                home_config_keys_text(flags)
            ));
            apply(flags)
        }
        HomeConfigRead::Missing => {
            log(&format!(
                "home: native config [{trigger}] {HOME_CONFIG_FILE} not found in {} candidates; fail-closed {}",
                HOME_CONFIG_PATHS.len(),
                home_config_keys_text(disabled)
            ));
            apply(disabled)
        }
        HomeConfigRead::Invalid(path, reason) => {
            log(&format!(
                "home: native config [{trigger}] invalid at {path}: {reason}; fail-closed {}",
                home_config_keys_text(disabled)
            ));
            apply(disabled)
        }
    };
    notify_home_watchdog();
    flags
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
    let config_guard = lock_home_sync();
    if HOME_FEATURE_STATES
        .iter()
        .all(|state| state.from_jni.load(Ordering::Acquire))
    {
        return;
    }
    let _ = reload_home_native_config("config-watch");
    // 先获取分享开关，再锁外解析符号。重新加锁后以最新配置和 JNI 覆盖为准。
    drop(config_guard);
    let (_guard, scan) = scan_and_lock_home(false);
    for feature in 0..HOME_FEATURE_COUNT {
        let spec = &HOME_FEATURE_SPECS[feature];
        let state = &HOME_FEATURE_STATES[feature];
        if state.from_jni.load(Ordering::Acquire) {
            continue;
        }
        let enabled = state.enabled.load(Ordering::Acquire);
        if enabled {
            let status = apply_home_feature(feature, scan);
            log(&format!(
                "home: config-watch feature={} apply status={} ({status})",
                spec.name,
                home_status_name(status)
            ));
        } else if is_feature_applied(state) {
            let status = restore_home_feature(feature, scan);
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
    if feature == HOME_FEATURE_SHORTCUT_GLASS {
        glass_set_inject_active(false);
    }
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
    glass_set_inject_active(false);
    for state in &HOME_FEATURE_STATES {
        state
            .status
            .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
    }
    persist_home_diagnostics("failed-closed");
    notify_home_watchdog();
}

// =====================================================================
// 长按菜单「分享应用」：原生入口拦截（系统 Scene / Intent C API）
// ---------------------------------------------------------------------
// 官方 `shareApk` 经 Flutter FRB 进入 `libapp_launcher.so`，由 Rust 原生库调用
// `libhyper_os_ui_public.so` 的 `Scene_start_activity` 原生 Binder 启动，不经过 Java
// `Context/Activity` 框架方法。菜单元数据由 AOT 模板放行后，此处在原生 Intent 上把
// 官方 SEND APK Intent 的 component 改为模块只读分享 Activity，保留原 action/type/
// flags/extras（含目标包名），其余 Intent 原样放行。系统 API 缺失或 hook 安装失败时
// 不写入菜单模板（fail-closed），避免出现无法点击的入口。
// =====================================================================

const SHARE_UI_LIB: &str = "libhyper_os_ui_public.so";
const SHARE_SCHEMA_LIB: &str = "libhyper_os_schema_public.so";
const SHARE_INTENT_LIB: &str = "libhyper_os_intent_public.so";
const SHARE_ACTION_SEND: &[u8] = b"android.intent.action.SEND";
const SHARE_APK_MIME: &[u8] = b"application/vnd.android.package-archive";
const SHARE_COMPONENT_NAME: &[u8] =
    b"cn.ianzb.hyperrefine/cn.ianzb.hyperrefine.share.ShareApkActivity";
const SHARE_INTENT_FLAGS: u32 = 1;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum ShareHookPrepare {
    Ready,
    Waiting,
    Failed,
}

#[derive(Clone, Copy)]
struct ShareNativeApi {
    scene_start_activity: usize,
    intent_get_action: usize,
    intent_get_type: usize,
    intent_get_extras: usize,
    intent_get_data: usize,
    intent_get_component: usize,
    intent_get_flags: usize,
    intent_set_component: usize,
    component_unflatten: usize,
}

static SHARE_NATIVE_API: OnceLock<ShareNativeApi> = OnceLock::new();

/// `Intent_get_action` / `Intent_get_type` 的 sret 结果前缀布局。
/// 实际结构不超过 72 字节：tag 位于 +0，UTF-8 指针与长度位于 +8/+16；
/// 其余字段为尾随存储，读取时只访问已确认的前缀。
#[repr(C)]
struct ShareMaybeString {
    tag: u8,
    _pad: [u8; 7],
    ptr: *const u8,
    len: usize,
    _rest: [usize; 6],
}

#[repr(C)]
struct ShareMaybeComponent {
    tag: u32,
    _pad: u32,
    ptr: *mut c_void,
}

#[cfg(all(not(test), target_arch = "aarch64"))]
type ShareIntentGetPtrFn = unsafe extern "C" fn(*mut c_void) -> *mut c_void;
#[cfg(all(not(test), target_arch = "aarch64"))]
type ShareIntentGetMaybeStrFn =
    unsafe extern "C" fn(*mut c_void) -> core::mem::MaybeUninit<ShareMaybeString>;
#[cfg(all(not(test), target_arch = "aarch64"))]
type ShareIntentGetFlagsFn = unsafe extern "C" fn(*mut c_void) -> u32;
#[cfg(all(not(test), target_arch = "aarch64"))]
type ShareIntentSetComponentFn = unsafe extern "C" fn(*mut c_void, *mut c_void);
#[cfg(all(not(test), target_arch = "aarch64"))]
type ShareComponentUnflattenFn =
    unsafe extern "C" fn(*const u8, usize) -> ShareMaybeComponent;

#[cfg(all(not(test), target_arch = "aarch64"))]
const SHARE_SYMBOL_NAMES: [&str; 9] = [
    "Scene_start_activity",
    "Intent_get_action",
    "Intent_get_type",
    "Intent_get_extras",
    "Intent_get_data",
    "Intent_get_component",
    "Intent_get_flags",
    "Intent_set_component",
    "ComponentName_unflatten_from_string",
];

#[cfg(all(not(test), target_arch = "aarch64"))]
#[repr(C)]
#[derive(Clone, Copy)]
struct ShareElf64Dyn {
    d_tag: i64,
    d_val: u64,
}

#[cfg(all(not(test), target_arch = "aarch64"))]
#[repr(C)]
#[derive(Clone, Copy)]
struct ShareElf64Sym {
    st_name: u32,
    st_info: u8,
    st_other: u8,
    st_shndx: u16,
    st_value: u64,
    st_size: u64,
}

#[cfg(all(not(test), target_arch = "aarch64"))]
const DT_NULL: i64 = 0;
#[cfg(all(not(test), target_arch = "aarch64"))]
const DT_STRTAB: i64 = 5;
#[cfg(all(not(test), target_arch = "aarch64"))]
const DT_SYMTAB: i64 = 6;
#[cfg(all(not(test), target_arch = "aarch64"))]
const DT_SYMENT: i64 = 11;
#[cfg(all(not(test), target_arch = "aarch64"))]
const DT_GNU_HASH: i64 = 0x6fff_fef5;

#[cfg(all(not(test), target_arch = "aarch64"))]
struct ShareSymbolSearch {
    found: [usize; 9],
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn share_module_contains(info: &DlPhdrInfo, addr: usize, len: usize) -> bool {
    if len == 0 || info.dlpi_phdr.is_null() {
        return false;
    }
    let Some(end) = addr.checked_add(len) else {
        return false;
    };
    for i in 0..info.dlpi_phnum as usize {
        // SAFETY: `dlpi_phdr` 非空且 `i < dlpi_phnum`，由加载器提供有效程序头表。
        let ph = unsafe { &*info.dlpi_phdr.add(i) };
        if ph.p_type != PT_LOAD {
            continue;
        }
        let Ok(vaddr) = usize::try_from(ph.p_vaddr) else {
            continue;
        };
        let Ok(memsz) = usize::try_from(ph.p_memsz) else {
            continue;
        };
        let Some(start) = info.dlpi_addr.checked_add(vaddr) else {
            continue;
        };
        let Some(seg_end) = start.checked_add(memsz) else {
            continue;
        };
        if addr >= start && end <= seg_end {
            return true;
        }
    }
    false
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn share_read_u32(info: &DlPhdrInfo, addr: usize) -> Option<u32> {
    if !unsafe { share_module_contains(info, addr, 4) } {
        return None;
    }
    // SAFETY: 地址与长度已确认位于该模块已映射的 PT_LOAD 段内，使用非对齐读取。
    Some(unsafe { core::ptr::read_unaligned(addr as *const u32) })
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn share_dynamic_pointer(info: &DlPhdrInfo, value: u64) -> Option<usize> {
    let raw = usize::try_from(value).ok()?;
    if unsafe { share_module_contains(info, raw, 1) } {
        return Some(raw);
    }
    let adjusted = info.dlpi_addr.checked_add(raw)?;
    if unsafe { share_module_contains(info, adjusted, 1) } {
        Some(adjusted)
    } else {
        None
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn share_module_dynamic(info: &DlPhdrInfo) -> Option<(usize, usize, usize)> {
    if info.dlpi_phdr.is_null() || info.dlpi_phnum == 0 {
        return None;
    }
    let base = info.dlpi_addr;
    let mut dyn_addr = 0usize;
    let mut dyn_memsz = 0usize;
    for i in 0..info.dlpi_phnum as usize {
        // SAFETY: `dlpi_phdr` 非空且 `i < dlpi_phnum`。
        let ph = unsafe { &*info.dlpi_phdr.add(i) };
        if ph.p_type == PT_DYNAMIC {
            let vaddr = usize::try_from(ph.p_vaddr).ok()?;
            let memsz = usize::try_from(ph.p_memsz).ok()?;
            dyn_addr = base.checked_add(vaddr)?;
            dyn_memsz = memsz;
            break;
        }
    }
    if dyn_memsz < size_of::<ShareElf64Dyn>()
        || !unsafe { share_module_contains(info, dyn_addr, dyn_memsz) }
    {
        return None;
    }
    let mut symtab = 0usize;
    let mut strtab = 0usize;
    let mut gnu_hash = 0usize;
    let mut syment = 0usize;
    let entries = (dyn_memsz / size_of::<ShareElf64Dyn>()).min(256);
    for i in 0..entries {
        let addr = dyn_addr.checked_add(i.checked_mul(size_of::<ShareElf64Dyn>())?)?;
        if !unsafe { share_module_contains(info, addr, size_of::<ShareElf64Dyn>()) } {
            break;
        }
        // SAFETY: 条目地址与大小已确认在映射段内。
        let entry = unsafe { core::ptr::read_unaligned(addr as *const ShareElf64Dyn) };
        if entry.d_tag == DT_NULL {
            break;
        }
        match entry.d_tag {
            DT_SYMTAB => symtab = unsafe { share_dynamic_pointer(info, entry.d_val) }?,
            DT_STRTAB => strtab = unsafe { share_dynamic_pointer(info, entry.d_val) }?,
            DT_GNU_HASH => gnu_hash = unsafe { share_dynamic_pointer(info, entry.d_val) }?,
            DT_SYMENT => syment = usize::try_from(entry.d_val).ok()?,
            _ => {}
        }
    }
    if symtab == 0 || strtab == 0 || gnu_hash == 0 {
        return None;
    }
    if syment != 0 && syment != size_of::<ShareElf64Sym>() {
        return None;
    }
    Some((symtab, strtab, gnu_hash))
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn share_symbol_name_matches(info: &DlPhdrInfo, addr: usize, expected: &[u8]) -> bool {
    for (i, &byte) in expected.iter().enumerate() {
        let Some(p) = addr.checked_add(i) else {
            return false;
        };
        if !unsafe { share_module_contains(info, p, 1) } {
            return false;
        }
        // SAFETY: 单字节地址已确认位于模块映射段内。
        if unsafe { *(p as *const u8) } != byte {
            return false;
        }
    }
    let Some(end) = addr.checked_add(expected.len()) else {
        return false;
    };
    if !unsafe { share_module_contains(info, end, 1) } {
        return false;
    }
    // SAFETY: 终止字节地址已确认位于模块映射段内。
    unsafe { *(end as *const u8) == 0 }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn share_lookup_symbol_in_dynamic(
    info: &DlPhdrInfo,
    symtab: usize,
    strtab: usize,
    gnu_hash: usize,
    name: &str,
) -> Option<usize> {
    let mut hash = 5381u32;
    for &byte in name.as_bytes() {
        hash = hash.wrapping_mul(33).wrapping_add(byte as u32);
    }
    let nbuckets = unsafe { share_read_u32(info, gnu_hash) }?;
    let symoffset = unsafe { share_read_u32(info, gnu_hash.checked_add(4)?) }?;
    let bloom_size = unsafe { share_read_u32(info, gnu_hash.checked_add(8)?) }?;
    if nbuckets == 0 || nbuckets > 1_000_000 || bloom_size > 1_000_000 || symoffset == 0 {
        return None;
    }
    let bloom_bytes = (bloom_size as usize).checked_mul(8)?;
    let buckets = gnu_hash.checked_add(16)?.checked_add(bloom_bytes)?;
    let chains = buckets.checked_add((nbuckets as usize).checked_mul(4)?)?;
    let bucket_index = (hash % nbuckets) as usize;
    let bucket_addr = buckets.checked_add(bucket_index.checked_mul(4)?)?;
    let mut idx = unsafe { share_read_u32(info, bucket_addr) }?;
    if idx < symoffset {
        return None;
    }
    let expected = name.as_bytes();
    for _ in 0..1_000_000 {
        let chain_index = (idx - symoffset) as usize;
        let chain_addr = chains.checked_add(chain_index.checked_mul(4)?)?;
        let chain = unsafe { share_read_u32(info, chain_addr) }?;
        if (chain | 1) == (hash | 1) {
            let sym_addr = symtab.checked_add(
                (idx as usize).checked_mul(size_of::<ShareElf64Sym>())?,
            )?;
            if unsafe {
                share_module_contains(info, sym_addr, size_of::<ShareElf64Sym>())
            } {
                // SAFETY: 符号表项地址与大小已确认在模块映射段内。
                let sym = unsafe { core::ptr::read_unaligned(sym_addr as *const ShareElf64Sym) };
                if sym.st_shndx != 0 && sym.st_value != 0 {
                    let Ok(value) = usize::try_from(sym.st_value) else {
                        return None;
                    };
                    if let Some(name_addr) = strtab.checked_add(sym.st_name as usize) {
                        if unsafe { share_symbol_name_matches(info, name_addr, expected) } {
                            let addr = info.dlpi_addr.checked_add(value)?;
                            if unsafe { share_module_contains(info, addr, 1) } {
                                return Some(addr);
                            }
                        }
                    }
                }
            }
        }
        if chain & 1 != 0 {
            break;
        }
        idx = idx.checked_add(1)?;
    }
    None
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe extern "C" fn share_resolve_symbols_cb(
    info: *mut DlPhdrInfo,
    _size: usize,
    data: *mut c_void,
) -> c_int {
    if info.is_null() || data.is_null() {
        return 1;
    }
    // SAFETY: `data` 来自 `resolve_share_native_api` 栈上搜索状态，同步回调期间有效。
    let state = unsafe { &mut *(data as *mut ShareSymbolSearch) };
    if state.found.iter().all(|&addr| addr != 0) {
        return 1;
    }
    // SAFETY: `info` 已判空，由 `dl_iterate_phdr` 提供。
    let info = unsafe { &*info };
    if info.dlpi_phdr.is_null() || info.dlpi_phnum == 0 {
        return 0;
    }
    let Some((symtab, strtab, gnu_hash)) = (unsafe { share_module_dynamic(info) }) else {
        return 0;
    };
    for (i, &name) in SHARE_SYMBOL_NAMES.iter().enumerate() {
        if state.found[i] != 0 {
            continue;
        }
        if let Some(addr) =
            unsafe { share_lookup_symbol_in_dynamic(info, symtab, strtab, gnu_hash, name) }
        {
            state.found[i] = addr;
        }
    }
    if state.found.iter().all(|&addr| addr != 0) {
        1
    } else {
        0
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn resolve_share_native_api() -> Option<ShareNativeApi> {
    let mut search = ShareSymbolSearch { found: [0; 9] };
    let data = (&mut search as *mut ShareSymbolSearch).cast::<c_void>();
    // SAFETY: 回调同步执行，`data` 指向本次调用栈上的有效搜索状态。
    let _ = unsafe { dl_iterate_phdr(share_resolve_symbols_cb, data) };
    if search.found.iter().any(|&addr| addr == 0) {
        return None;
    }
    Some(ShareNativeApi {
        scene_start_activity: search.found[0],
        intent_get_action: search.found[1],
        intent_get_type: search.found[2],
        intent_get_extras: search.found[3],
        intent_get_data: search.found[4],
        intent_get_component: search.found[5],
        intent_get_flags: search.found[6],
        intent_set_component: search.found[7],
        component_unflatten: search.found[8],
    })
}

fn share_feature_intercepts(enabled: bool, applied: bool, status: i32) -> bool {
    enabled && applied && status == HOME_STATUS_APPLIED
}

fn share_intent_shape_matches(
    action: Option<&[u8]>,
    mime: Option<&[u8]>,
    flags: u32,
    has_data: bool,
    has_component: bool,
    has_extras: bool,
) -> bool {
    !has_data
        && !has_component
        && has_extras
        && flags == SHARE_INTENT_FLAGS
        && action == Some(SHARE_ACTION_SEND)
        && mime == Some(SHARE_APK_MIME)
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn share_feature_active() -> bool {
    let state = &HOME_FEATURE_STATES[HOME_FEATURE_SHARE];
    share_feature_intercepts(
        state.enabled.load(Ordering::Acquire),
        is_feature_applied(state),
        state.status.load(Ordering::Acquire) as i32,
    )
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn share_maybe_str_bytes<'a>(
    raw: &core::mem::MaybeUninit<ShareMaybeString>,
) -> Option<&'a [u8]> {
    let base = raw.as_ptr().cast::<u8>();
    // SAFETY: 系统 getter 成功时写入 tag 字节；仅在 tag 为 0 时读取 +8/+16 的指针与长度。
    let tag = unsafe { core::ptr::read_unaligned(base) };
    if tag != 0 {
        return None;
    }
    let ptr = unsafe { core::ptr::read_unaligned(base.add(8).cast::<*const u8>()) };
    let len = unsafe { core::ptr::read_unaligned(base.add(16).cast::<usize>()) };
    if ptr.is_null() || len == 0 || len > 128 {
        return None;
    }
    // SAFETY: 系统 Intent getter 返回的 UTF-8 字符串在 Intent 生命周期内有效；
    // 仅在成功 tag 且长度有界时读取。
    Some(unsafe { core::slice::from_raw_parts(ptr, len) })
}

#[cfg(all(not(test), target_arch = "aarch64"))]
extern "C" fn share_rewrite_scene_intent(intent: *mut c_void) {
    if intent.is_null() || !share_feature_active() {
        return;
    }
    let Some(api) = SHARE_NATIVE_API.get() else {
        return;
    };
    // SAFETY: 函数地址来自已加载系统库导出符号；参数为 Scene_start_activity 的 Intent 指针。
    unsafe {
        let get_data: ShareIntentGetPtrFn = core::mem::transmute(api.intent_get_data);
        let get_component: ShareIntentGetPtrFn = core::mem::transmute(api.intent_get_component);
        let get_extras: ShareIntentGetPtrFn = core::mem::transmute(api.intent_get_extras);
        let get_flags: ShareIntentGetFlagsFn = core::mem::transmute(api.intent_get_flags);
        let get_action: ShareIntentGetMaybeStrFn = core::mem::transmute(api.intent_get_action);
        let get_type: ShareIntentGetMaybeStrFn = core::mem::transmute(api.intent_get_type);
        let action_raw = get_action(intent);
        let action = share_maybe_str_bytes(&action_raw);
        if action != Some(SHARE_ACTION_SEND) {
            return;
        }
        let flags = get_flags(intent);
        if flags != SHARE_INTENT_FLAGS {
            return;
        }
        let existing_component = get_component(intent);
        let has_component = !existing_component.is_null();
        if has_component {
            return;
        }
        let extras = get_extras(intent);
        let has_extras = !extras.is_null();
        if !has_extras {
            return;
        }
        let mime_raw = get_type(intent);
        let mime = share_maybe_str_bytes(&mime_raw);
        if mime != Some(SHARE_APK_MIME) {
            return;
        }
        let data = get_data(intent);
        let has_data = !data.is_null();
        if has_data {
            return;
        }
        if !share_intent_shape_matches(
            action,
            mime,
            flags,
            has_data,
            has_component,
            has_extras,
        ) {
            return;
        }
        let unflatten: ShareComponentUnflattenFn =
            core::mem::transmute(api.component_unflatten);
        let component = unflatten(SHARE_COMPONENT_NAME.as_ptr(), SHARE_COMPONENT_NAME.len());
        if component.tag & 1 != 0 || component.ptr.is_null() {
            return;
        }
        // Intent_set_component 接管 ComponentName 所有权，调用后不能再 drop。
        let set_component: ShareIntentSetComponentFn =
            core::mem::transmute(api.intent_set_component);
        set_component(intent, component.ptr);
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
static SHARE_SCENE_BACKUP: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
#[cfg(all(not(test), target_arch = "aarch64"))]
static SHARE_SCENE_TARGET: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
#[cfg(all(not(test), target_arch = "aarch64"))]
static SHARE_SCENE_HOOK_INSTALLED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static SHARE_HOOK_WAITING_LOGGED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static SHARE_HOOK_FAILED_LOGGED: AtomicBool = AtomicBool::new(false);

#[cfg(all(not(test), target_arch = "aarch64"))]
#[unsafe(naked)]
unsafe extern "C" fn share_scene_start_activity_replace() {
    core::arch::naked_asm!(
        "sub sp, sp, #0x60",
        "stp x0, x1, [sp, #0x00]",
        "stp x2, x3, [sp, #0x10]",
        "stp x4, x5, [sp, #0x20]",
        "stp x6, x7, [sp, #0x30]",
        "str x8, [sp, #0x40]",
        "str x18, [sp, #0x48]",
        "str x30, [sp, #0x50]",
        "mov x0, x1",
        "bl {helper}",
        "ldr x8, [sp, #0x40]",
        "ldp x0, x1, [sp, #0x00]",
        "ldp x2, x3, [sp, #0x10]",
        "ldp x4, x5, [sp, #0x20]",
        "ldp x6, x7, [sp, #0x30]",
        "ldr x18, [sp, #0x48]",
        "ldr x30, [sp, #0x50]",
        "add sp, sp, #0x60",
        "1:",
        "adrp x16, {slot}",
        "ldr x16, [x16, :lo12:{slot}]",
        "cbz x16, 2f",
        "br x16",
        "2:",
        "yield",
        "b 1b",
        helper = sym share_rewrite_scene_intent,
        slot = sym SHARE_SCENE_BACKUP,
    );
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn share_wait_once(reason: &str) -> ShareHookPrepare {
    if !SHARE_HOOK_WAITING_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: share native hook waiting: {reason}; menu patch withheld until ready"
        ));
    }
    ShareHookPrepare::Waiting
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn share_fail_once(reason: &str) -> ShareHookPrepare {
    if !SHARE_HOOK_FAILED_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: share native hook unavailable: {reason}; menu patch withheld"
        ));
    }
    ShareHookPrepare::Failed
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn ensure_share_native_hook_locked(scan: HomeScan) -> ShareHookPrepare {
    if SHARE_SCENE_HOOK_INSTALLED.load(Ordering::Acquire) && SHARE_NATIVE_API.get().is_some() {
        SHARE_HOOK_WAITING_LOGGED.store(false, Ordering::Release);
        SHARE_HOOK_FAILED_LOGGED.store(false, Ordering::Release);
        return ShareHookPrepare::Ready;
    }
    let hook = HOOK.load(Ordering::Acquire);
    let unhook = UNHOOK.load(Ordering::Acquire);
    if hook.is_null() || unhook.is_null() {
        return share_fail_once("framework hook/unhook primitive missing");
    }
    let Some(api) = SHARE_NATIVE_API.get() else {
        return if scan.share_failed {
            ShareHookPrepare::Failed
        } else {
            ShareHookPrepare::Waiting
        };
    };
    let target = api.scene_start_activity as *mut c_void;
    if target.is_null() {
        return share_fail_once("Scene_start_activity resolved to null");
    }
    SHARE_SCENE_BACKUP.store(core::ptr::null_mut(), Ordering::Release);
    match install_hook(
        target,
        share_scene_start_activity_replace as *const () as *mut c_void,
    ) {
        Ok(backup) if !backup.is_null() => {
            SHARE_SCENE_TARGET.store(target, Ordering::Release);
            SHARE_SCENE_BACKUP.store(backup, Ordering::Release);
            SHARE_SCENE_HOOK_INSTALLED.store(true, Ordering::Release);
            SHARE_HOOK_FAILED_LOGGED.store(false, Ordering::Release);
            SHARE_HOOK_WAITING_LOGGED.store(false, Ordering::Release);
            log("home: share native hook installed (Scene_start_activity)");
            ShareHookPrepare::Ready
        }
        Ok(_) => {
            // SAFETY: 上方已确认 unhook 非空且来自框架注入的 UnhookFunType。
            let unhook_fn: UnhookFunType = unsafe { core::mem::transmute(unhook) };
            let _ = unsafe { unhook_fn(target) };
            share_fail_once("hook returned empty backup")
        }
        Err(ret) => share_fail_once(&format!("hook install failed code={ret}")),
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn release_share_native_hook_locked() {
    if !SHARE_SCENE_HOOK_INSTALLED.load(Ordering::Acquire) {
        return;
    }
    let target = SHARE_SCENE_TARGET.load(Ordering::Acquire);
    let unhook = UNHOOK.load(Ordering::Acquire);
    if target.is_null() || unhook.is_null() {
        log("home: share native hook release skipped (missing target/unhook)");
        return;
    }
    // SAFETY: unhook 指针来自框架注入的 UnhookFunType，目标为本模块安装 hook 的地址。
    let unhook_fn: UnhookFunType = unsafe { core::mem::transmute(unhook) };
    let ret = unsafe { unhook_fn(target) };
    if ret == 0 {
        SHARE_SCENE_HOOK_INSTALLED.store(false, Ordering::Release);
        SHARE_SCENE_TARGET.store(core::ptr::null_mut(), Ordering::Release);
        log("home: share native hook removed");
    } else {
        log(&format!(
            "home: share native hook removal failed (code={ret}); kept gated off"
        ));
    }
}

#[cfg(test)]
fn ensure_share_native_hook_locked(_scan: HomeScan) -> ShareHookPrepare {
    ShareHookPrepare::Ready
}

#[cfg(test)]
fn release_share_native_hook_locked() {}

#[cfg(all(not(test), not(target_arch = "aarch64")))]
fn ensure_share_native_hook_locked(_scan: HomeScan) -> ShareHookPrepare {
    ShareHookPrepare::Failed
}

#[cfg(all(not(test), not(target_arch = "aarch64")))]
fn release_share_native_hook_locked() {}

fn release_share_hook_if_unapplied(feature: usize) {
    if feature == HOME_FEATURE_SHARE && !is_feature_applied(&HOME_FEATURE_STATES[feature]) {
        release_share_native_hook_locked();
    }
}

// =====================================================================
// 快捷菜单柔光玻璃：Flutter 引擎超材质与玻璃滤镜原生 hook
// ---------------------------------------------------------------------
// Dart 侧材质闸门放行后，官方 `DrawHyperMaterial` 只在滤镜链含玻璃滤镜时
// 走玻璃路径。此处按运行期指令签名定位引擎库的 `Canvas::DrawHyperMaterial`
// 与 `Canvas::FindGlassFilter`：绘制入口记录本次矩形面积与历史最大面积；
// 首个真实玻璃滤镜出现时经其虚表 `shared()` 复制并保留一份模板；真实玻璃滤镜
// 语义参数变化且连续两次观测一致时刷新模板，跟踪主题/壁纸切换后的色调；缺少玻璃
// 滤镜且当前面积小于历史最大面积 90% 时注入模板，由官方引擎完成玻璃渲染。
// 引擎未加载时等待；签名非唯一命中、hook 失败或模板校验失败时停写 Dart
// 模板（fail-closed）。热路径无日志、无分配、无阻塞。
// =====================================================================

struct EngineSignature {
    name: &'static str,
    words: &'static [u32],
    masks: &'static [u32],
}

// `impeller::Canvas::FindGlassFilter(DlImageFilter const*, int)` 入口 40 条指令骨架。
static ENGINE_GLASS_FIND_FILTER_WORDS: &[u32] = &[
    0xa9bd5ffe, 0xa90157f6, 0xa9024ff4, 0x2a0103f3, 0xaa0003f4, 0xaa1f03e0, 0xb4000ad4, 0x7100427f,
    0x54000a8c, 0xf9400288, 0xaa1403e0, 0xf9403d08, 0xd63f0100, 0xb50009e0, 0xf9400288, 0xaa1403e0,
    0xf9400108, 0xd63f0100, 0x7100181f, 0x54000901, 0xf9400288, 0xaa1403e0, 0xf9403108, 0xd63f0100,
    0xa943d416, 0xaa0003f4, 0xb40003d5, 0x910022a1, 0x52800020, 0x97e9a836, 0x11000661, 0xaa1603e0,
    0x97ffffe0, 0xaa0003f6, 0x910022a1, 0x92800000, 0x97e9a723, 0xb5000200, 0xaa1503f7, 0xaa1503e0,
];
static ENGINE_GLASS_FIND_FILTER_MASKS: &[u32] = &[
    0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff,
    0xff00001f, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff,
    0xffffffff, 0xffffffff, 0xffffffff, 0xff00001f, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff,
    0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xfc000000, 0xffffffff, 0xffffffff,
    0xfc000000, 0xffffffff, 0xffffffff, 0xffffffff, 0xfc000000, 0xffffffff, 0xffffffff, 0xffffffff,
];
static ENGINE_GLASS_FIND_FILTER_SIGNATURE: EngineSignature = EngineSignature {
    name: "FindGlassFilter",
    words: ENGINE_GLASS_FIND_FILTER_WORDS,
    masks: ENGINE_GLASS_FIND_FILTER_MASKS,
};

// `impeller::Canvas::DrawHyperMaterial(...)` 入口 22 条指令骨架：浮点保存区、参数保存区、
// 栈帧分配、TPIDR_EL0 栈金丝雀读取与首条参数搬运保持固定语义；参数寄存器分配、栈帧大小、
// 金丝雀目标寄存器与栈槽偏移按掩码通配，覆盖不同系统引擎构建。
static ENGINE_GLASS_DRAW_HYPER_MATERIAL_WORDS: &[u32] = &[
    0x6db63bef, 0x6d0133ed, 0x6d022beb, 0x6d0323e9, 0xa9047bfd, 0xa9056ffc, 0xa90667fa, 0xa9075ff8,
    0xa90857f6, 0xa9094ff4, 0xd12e03ff, 0xd53bd059, 0x1e20400c, 0xaa0703fd, 0xf9401728, 0xaa0603f7,
    0xaa0003f3, 0xaa0503f6, 0xaa0403f5, 0xaa0303f4, 0xf905bfe8, 0xaa0203f8,
];
static ENGINE_GLASS_DRAW_HYPER_MATERIAL_MASKS: &[u32] = &[
    0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff,
    0xffffffff, 0xffffffff, 0xffc003ff, 0xffffffe0, 0xffffffe0, 0xffe0ffe0, 0xffffffff, 0xffe0ffe0,
    0xffe0ffe0, 0xffe0ffe0, 0xffe0ffe0, 0xffe0ffe0, 0xffc003ff, 0xffe0ffe0,
];
static ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE: EngineSignature = EngineSignature {
    name: "DrawHyperMaterial",
    words: ENGINE_GLASS_DRAW_HYPER_MATERIAL_WORDS,
    masks: ENGINE_GLASS_DRAW_HYPER_MATERIAL_MASKS,
};

fn validate_engine_signature(sig: &EngineSignature) -> Result<(), &'static str> {
    if sig.words.is_empty() {
        return Err("empty engine signature");
    }
    if sig.words.len() != sig.masks.len() {
        return Err("engine signature mask length mismatch");
    }
    if sig.masks.iter().any(|&mask| mask == 0) {
        return Err("engine signature has empty word mask");
    }
    Ok(())
}

/// 在可执行段内按 4 字节步长扫描引擎指令骨架；校验映射可读可执行后逐字掩码比较。
fn scan_engine_signature_with<B: PatchBackend>(
    sig: &EngineSignature,
    exec: usize,
    exec_len: usize,
    backend: &B,
) -> ScanOutcome {
    if let Err(reason) = validate_engine_signature(sig) {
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
    let Some(n) = sig.words.len().checked_mul(4) else {
        return ScanOutcome::Invalid("engine signature length overflow");
    };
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
            for (j, (&expected, &mask)) in sig.words.iter().zip(sig.masks.iter()).enumerate() {
                let Some(addr) = j.checked_mul(4).and_then(|off| cursor.checked_add(off)) else {
                    return ScanOutcome::Invalid("signature word offset overflow");
                };
                // 调用方已确认候选窗口完整落在当前可读映射内，且地址按 4 字节对齐。
                let word = backend.read_u32_raw(addr);
                if (word & mask) != (expected & mask) {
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

fn glass_rect_area(width: f32, height: f32) -> u64 {
    if !(width > 0.0) || !(height > 0.0) || !width.is_finite() || !height.is_finite() {
        return 0;
    }
    let area = (width as f64) * (height as f64);
    if !area.is_finite() || area <= 0.0 || area >= (u64::MAX as f64) {
        return 0;
    }
    area as u64
}

/// 仅当已有模板、当前面积非零且严格小于历史最大面积的 90% 时返回 true。
fn glass_should_inject(current_area: u64, max_area: u64, template_present: bool) -> bool {
    if !template_present || current_area == 0 || max_area == 0 {
        return false;
    }
    (current_area as u128) * 10 < (max_area as u128) * 9
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum GlassHookPrepare {
    Ready,
    Waiting,
    Unsupported,
    Failed,
}

#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_DRAW_BACKUP: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_DRAW_TARGET: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_DRAW_HOOKED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_FIND_BACKUP: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_FIND_TARGET: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_FIND_HOOKED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_INJECT_ACTIVE: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_ENGINE_BASE: AtomicUsize = AtomicUsize::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_ENGINE_EXEC_START: AtomicUsize = AtomicUsize::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_ENGINE_EXEC_LEN: AtomicUsize = AtomicUsize::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_TEMPLATE_CAPTURE_STATE: AtomicUsize = AtomicUsize::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_TEMPLATE_PTR: AtomicUsize = AtomicUsize::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_MAX_AREA: core::sync::atomic::AtomicU64 = core::sync::atomic::AtomicU64::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_WAITING_LOGGED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_UNSUPPORTED_LOGGED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_FAILED_LOGGED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_TEMPLATE_LOGGED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_CAPTURE_FAILED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_TEMPLATE_HASH: core::sync::atomic::AtomicU64 = core::sync::atomic::AtomicU64::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_REFRESH_CANDIDATE: core::sync::atomic::AtomicU64 =
    core::sync::atomic::AtomicU64::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_REFRESH_ATTEMPTS: AtomicU32 = AtomicU32::new(0);
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_TEMPLATE_REFRESHED: AtomicBool = AtomicBool::new(false);
#[cfg(all(not(test), target_arch = "aarch64"))]
const GLASS_MAX_TEMPLATE_REFRESH: u32 = 32;

#[cfg(all(not(test), target_arch = "aarch64"))]
#[repr(C)]
struct GlassSharedPtr {
    obj: usize,
    ctrl: usize,
}

#[cfg(all(not(test), target_arch = "aarch64"))]
struct GlassTemplateOwner(UnsafeCell<GlassSharedPtr>);

// SAFETY: 仅由取得捕获权（状态 0 -> 1）的单个线程写入；读取方只读取 Release 发布的原子对象指针。
#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe impl Sync for GlassTemplateOwner {}

#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_TEMPLATE_OWNER: GlassTemplateOwner =
    GlassTemplateOwner(UnsafeCell::new(GlassSharedPtr { obj: 0, ctrl: 0 }));

struct GlassAreaSlot {
    owner: AtomicUsize,
    area: core::sync::atomic::AtomicU64,
}

impl GlassAreaSlot {
    const fn new() -> Self {
        Self {
            owner: AtomicUsize::new(0),
            area: core::sync::atomic::AtomicU64::new(0),
        }
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
const GLASS_AREA_SLOTS: usize = 8;
#[cfg(all(not(test), target_arch = "aarch64"))]
static GLASS_AREA_SLOTS_TABLE: [GlassAreaSlot; GLASS_AREA_SLOTS] =
    [const { GlassAreaSlot::new() }; GLASS_AREA_SLOTS];

/// 读取当前线程指针（TPIDR_EL0）作为无分配线程标识。
#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_thread_token() -> usize {
    let token: usize;
    // SAFETY: TPIDR_EL0 是 AArch64 EL0 可读的线程指针寄存器，此处只读不写。
    unsafe {
        core::arch::asm!(
            "mrs {}, tpidr_el0",
            out(reg) token,
            options(nomem, nostack, preserves_flags)
        );
    }
    token
}

/// 无堆分配、无锁的线程局部面积槽位；槽位耗尽时返回 None（停止注入判定）。
#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_area_slot() -> Option<&'static GlassAreaSlot> {
    let token = glass_thread_token();
    if token == 0 {
        return None;
    }
    for slot in &GLASS_AREA_SLOTS_TABLE {
        if slot.owner.load(Ordering::Relaxed) == token {
            return Some(slot);
        }
    }
    for slot in &GLASS_AREA_SLOTS_TABLE {
        if slot.owner.load(Ordering::Relaxed) == 0
            && slot
                .owner
                .compare_exchange(0, token, Ordering::AcqRel, Ordering::Relaxed)
                .is_ok()
        {
            return Some(slot);
        }
    }
    None
}

#[cfg(all(not(test), target_arch = "aarch64"))]
#[unsafe(naked)]
unsafe extern "C" fn glass_call_shared_method() {
    // 调用方约定：x0 = shared() 函数地址，x1 = this，x2 = sret 缓冲区；C++ ABI 经 x8 返回。
    core::arch::naked_asm!(
        "sub sp, sp, #0x10",
        "str x30, [sp]",
        "mov x16, x0",
        "mov x8, x2",
        "mov x0, x1",
        "blr x16",
        "ldr x30, [sp]",
        "add sp, sp, #0x10",
        "ret",
    );
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_engine_addr_valid(addr: usize) -> bool {
    if addr == 0 || addr & 3 != 0 {
        return false;
    }
    let start = GLASS_ENGINE_EXEC_START.load(Ordering::Acquire);
    let len = GLASS_ENGINE_EXEC_LEN.load(Ordering::Acquire);
    if start == 0 || len == 0 {
        return false;
    }
    start
        .checked_add(len)
        .is_some_and(|end| addr >= start && addr < end)
}

/// 仅由取得捕获/刷新权的线程调用：通过对象虚表 `vptr+0x10` 调用 `DlGlassImageFilter::shared()`
/// 复制一份模板对象。旧模板对象同样保留到进程结束，保证并发绘制期间指针始终有效。
#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn glass_clone_shared(original: *mut c_void) -> usize {
    let obj = original as usize;
    if obj == 0 || obj & 7 != 0 {
        return 0;
    }
    // SAFETY: original 为官方 FindGlassFilter 返回的非空对象且按字对齐；读取其虚表指针。
    let vtable = unsafe { core::ptr::read_unaligned(original.cast::<usize>()) };
    if vtable == 0 || vtable & 7 != 0 {
        return 0;
    }
    let Some(slot) = vtable.checked_add(0x10) else {
        return 0;
    };
    // SAFETY: 虚表来自官方 DlGlassImageFilter 对象；对象 vptr 指向首个虚函数槽，
    // vptr+0x10 为 `shared() const` 槽位。
    let shared_fn = unsafe { core::ptr::read_unaligned(slot as *const usize) };
    if !glass_engine_addr_valid(shared_fn) {
        return 0;
    }
    let owner = GLASS_TEMPLATE_OWNER.0.get();
    let call: unsafe extern "C" fn(usize, *mut c_void, *mut GlassSharedPtr) =
        // SAFETY: 辅助函数按 AArch64 C ABI 将 x0=shared_fn、x1=this、x2=sret 转为虚调用。
        unsafe { core::mem::transmute(glass_call_shared_method as *const ()) };
    // SAFETY: shared_fn 落在已确认的引擎可执行映射内，owner 指向本模块静态存储。
    unsafe { call(shared_fn, original, owner) };
    // SAFETY: shared() 已写入返回的 shared_ptr；单写者由捕获/刷新状态保证。
    unsafe { core::ptr::read(owner.cast::<GlassSharedPtr>()) }.obj
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn glass_hash_bytes(hash: &mut u64, bytes: &[u8]) {
    for &byte in bytes {
        *hash ^= byte as u64;
        *hash = hash.wrapping_mul(0x100000001b3);
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn glass_hash_range(hash: &mut u64, base: *const u8, offset: usize, len: usize) {
    // SAFETY: 调用方传入有效玻璃滤镜对象且范围位于对象大小 0x140 内。
    let bytes = unsafe { core::slice::from_raw_parts(base.add(offset), len) };
    unsafe { glass_hash_bytes(hash, bytes) };
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn glass_hash_vector(hash: &mut u64, base: *const u8, offset: usize) -> bool {
    // SAFETY: 向量头位于有效玻璃滤镜对象 +0x50..+0xe0 的三个指针槽。
    let begin = unsafe { core::ptr::read_unaligned(base.add(offset).cast::<usize>()) };
    let end = unsafe { core::ptr::read_unaligned(base.add(offset + 8).cast::<usize>()) };
    let capacity_end = unsafe { core::ptr::read_unaligned(base.add(offset + 16).cast::<usize>()) };
    if end > capacity_end || (begin == 0 && capacity_end != 0) {
        return false;
    }
    if begin == 0 && end == 0 {
        unsafe { glass_hash_bytes(hash, &0u32.to_le_bytes()) };
        return true;
    }
    let Some(len) = end.checked_sub(begin) else {
        return false;
    };
    if len > 0x400 || (len != 0 && (begin == 0 || begin & 3 != 0)) {
        return false;
    }
    unsafe { glass_hash_bytes(hash, &(len as u32).to_le_bytes()) };
    if len != 0 {
        // SAFETY: begin/end 来自有效对象内 std::vector 的连续存储区间，长度已做上限校验。
        let bytes = unsafe { core::slice::from_raw_parts(begin as *const u8, len) };
        unsafe { glass_hash_bytes(hash, bytes) };
    }
    true
}

/// 计算玻璃滤镜语义字段（标量与四个向量内容）的 64 位哈希；忽略基类元数据与向量指针地址。
#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn glass_template_semantic_hash(filter: *const c_void) -> Option<u64> {
    let ptr = filter as *const u8;
    if ptr.is_null() || (ptr as usize) & 7 != 0 {
        return None;
    }
    let mut hash = 0xcbf29ce484222325u64;
    unsafe {
        glass_hash_range(&mut hash, ptr, 0x28, 16);
        let flag = core::ptr::read_unaligned(ptr.add(0x38));
        glass_hash_bytes(&mut hash, &[flag]);
        glass_hash_range(&mut hash, ptr, 0x3c, 16);
        if !glass_hash_vector(&mut hash, ptr, 0x50)
            || !glass_hash_vector(&mut hash, ptr, 0x78)
            || !glass_hash_vector(&mut hash, ptr, 0xa8)
            || !glass_hash_vector(&mut hash, ptr, 0xc8)
        {
            return None;
        }
        glass_hash_range(&mut hash, ptr, 0x68, 16);
        glass_hash_range(&mut hash, ptr, 0x90, 24);
        glass_hash_range(&mut hash, ptr, 0xc0, 8);
        glass_hash_range(&mut hash, ptr, 0xe0, 0x26);
        glass_hash_range(&mut hash, ptr, 0x108, 0x38);
    }
    Some(hash)
}

/// 仅由取得捕获权的线程调用：通过对象虚表 `vptr+0x10` 调用 `DlGlassImageFilter::shared()`
/// 复制并保留模板；失败时置失败标记，引擎映射变化时重置。
#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_capture_template(original: *mut c_void) {
    if GLASS_TEMPLATE_PTR.load(Ordering::Acquire) != 0 {
        return;
    }
    if GLASS_TEMPLATE_CAPTURE_STATE
        .compare_exchange(0, 1, Ordering::AcqRel, Ordering::Acquire)
        .is_err()
    {
        return;
    }
    let obj_ptr = unsafe { glass_clone_shared(original) };
    let captured = obj_ptr != 0;
    if captured {
        let hash = unsafe { glass_template_semantic_hash(obj_ptr as *const c_void) }.unwrap_or(0);
        GLASS_TEMPLATE_HASH.store(hash, Ordering::Release);
        GLASS_REFRESH_CANDIDATE.store(0, Ordering::Relaxed);
        GLASS_REFRESH_ATTEMPTS.store(0, Ordering::Relaxed);
        GLASS_TEMPLATE_REFRESHED.store(false, Ordering::Release);
        GLASS_TEMPLATE_PTR.store(obj_ptr, Ordering::Release);
    } else {
        GLASS_CAPTURE_FAILED.store(true, Ordering::Release);
    }
    // 0=未抓取；1=抓取/刷新中；2=已发布模板；3=抓取失败（引擎映射变化时重置）。
    GLASS_TEMPLATE_CAPTURE_STATE.store(if captured { 2 } else { 3 }, Ordering::Release);
}

/// 官方玻璃滤镜语义字段变化且连续两次观测一致时刷新模板，跟踪主题/壁纸切换后的玻璃色调。
#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_refresh_template(original: *mut c_void) {
    if GLASS_TEMPLATE_CAPTURE_STATE.load(Ordering::Acquire) != 2 {
        return;
    }
    let template = GLASS_TEMPLATE_PTR.load(Ordering::Acquire);
    if template == 0 || template == original as usize {
        return;
    }
    if GLASS_REFRESH_ATTEMPTS.load(Ordering::Relaxed) >= GLASS_MAX_TEMPLATE_REFRESH {
        return;
    }
    let template_hash = GLASS_TEMPLATE_HASH.load(Ordering::Acquire);
    if template_hash == 0 {
        return;
    }
    let Some(observed) = (unsafe { glass_template_semantic_hash(original as *const c_void) }) else {
        return;
    };
    if observed == template_hash {
        GLASS_REFRESH_CANDIDATE.store(0, Ordering::Relaxed);
        return;
    }
    if GLASS_REFRESH_CANDIDATE.load(Ordering::Relaxed) != observed {
        GLASS_REFRESH_CANDIDATE.store(observed, Ordering::Relaxed);
        return;
    }
    if GLASS_TEMPLATE_CAPTURE_STATE
        .compare_exchange(2, 1, Ordering::AcqRel, Ordering::Acquire)
        .is_err()
    {
        return;
    }
    let mut refreshed_obj = 0usize;
    let mut refreshed_hash = 0u64;
    if GLASS_TEMPLATE_PTR.load(Ordering::Acquire) != 0
        && GLASS_TEMPLATE_HASH.load(Ordering::Acquire) != observed
        && GLASS_REFRESH_ATTEMPTS.load(Ordering::Relaxed) < GLASS_MAX_TEMPLATE_REFRESH
    {
        // 在独占捕获权内复核预算。即使克隆后校验失败，持有的对象仍占用内存。
        GLASS_REFRESH_ATTEMPTS.fetch_add(1, Ordering::Relaxed);
        let candidate = unsafe { glass_clone_shared(original) };
        if candidate != 0 {
            if let Some(hash) =
                unsafe { glass_template_semantic_hash(candidate as *const c_void) }
            {
                if hash == observed {
                    refreshed_obj = candidate;
                    refreshed_hash = hash;
                }
            }
        }
    }
    if refreshed_obj != 0 {
        GLASS_TEMPLATE_HASH.store(refreshed_hash, Ordering::Release);
        GLASS_TEMPLATE_PTR.store(refreshed_obj, Ordering::Release);
        GLASS_REFRESH_CANDIDATE.store(observed, Ordering::Relaxed);
        GLASS_TEMPLATE_REFRESHED.store(true, Ordering::Release);
    }
    GLASS_TEMPLATE_CAPTURE_STATE.store(2, Ordering::Release);
}

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe fn glass_area_from_rect(rect: *const c_void) -> u64 {
    if rect.is_null() {
        return 0;
    }
    // SAFETY: 官方 TRect<float> 以 +0x8 为宽、+0xc 为高；调用方传入引擎提供的有效矩形指针。
    let base = rect.cast::<u8>();
    let width = unsafe { core::ptr::read_unaligned(base.add(8).cast::<f32>()) };
    let height = unsafe { core::ptr::read_unaligned(base.add(12).cast::<f32>()) };
    glass_rect_area(width, height)
}

#[cfg(all(not(test), target_arch = "aarch64"))]
type GlassDrawHyperMaterialFn = unsafe extern "C" fn(
    *mut c_void,
    *const c_void,
    *const c_void,
    *const c_void,
    usize,
    usize,
    usize,
    usize,
    f32,
) -> u32;

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe extern "C" fn glass_draw_hyper_material_replace(
    x0: *mut c_void,
    x1: *const c_void,
    x2: *const c_void,
    x3: *const c_void,
    x4: usize,
    x5: usize,
    x6: usize,
    x7: usize,
    s0: f32,
) -> u32 {
    let backup = loop {
        let ptr = GLASS_DRAW_BACKUP.load(Ordering::Acquire);
        if !ptr.is_null() {
            break ptr;
        }
        core::hint::spin_loop();
    };
    let area = unsafe { glass_area_from_rect(x2) };
    let slot = glass_area_slot();
    let previous = slot
        .map(|slot| slot.area.swap(area, Ordering::Relaxed))
        .unwrap_or(0);
    if area != 0 {
        GLASS_MAX_AREA.fetch_max(area, Ordering::Relaxed);
    }
    // SAFETY: backup 为框架 install_hook 返回的非空原入口 trampoline。
    let original: GlassDrawHyperMaterialFn = unsafe { core::mem::transmute(backup) };
    // SAFETY: 按目标函数 AArch64 C ABI 原样转发 x0..x7 与 s0。
    let result = unsafe { original(x0, x1, x2, x3, x4, x5, x6, x7, s0) };
    if let Some(slot) = slot {
        slot.area.store(previous, Ordering::Relaxed);
    }
    result & 1
}

#[cfg(all(not(test), target_arch = "aarch64"))]
type GlassFindGlassFilterFn =
    unsafe extern "C" fn(*const c_void, c_int) -> *mut c_void;

#[cfg(all(not(test), target_arch = "aarch64"))]
unsafe extern "C" fn glass_find_glass_filter_replace(
    filter: *const c_void,
    depth: c_int,
) -> *mut c_void {
    let backup = loop {
        let ptr = GLASS_FIND_BACKUP.load(Ordering::Acquire);
        if !ptr.is_null() {
            break ptr;
        }
        core::hint::spin_loop();
    };
    // SAFETY: backup 为框架 install_hook 返回的非空原入口 trampoline。
    let original_fn: GlassFindGlassFilterFn = unsafe { core::mem::transmute(backup) };
    // SAFETY: 参数与 FindGlassFilter(DlImageFilter const*, int) 一致。
    let original = unsafe { original_fn(filter, depth) };
    let mut result = original;
    if !original.is_null() {
        if GLASS_TEMPLATE_PTR.load(Ordering::Acquire) == 0 {
            glass_capture_template(original);
        } else if GLASS_INJECT_ACTIVE.load(Ordering::Acquire) {
            glass_refresh_template(original);
        }
    } else if GLASS_INJECT_ACTIVE.load(Ordering::Acquire) {
        let template = GLASS_TEMPLATE_PTR.load(Ordering::Acquire);
        if template != 0 {
            let current = glass_area_slot()
                .map(|slot| slot.area.load(Ordering::Relaxed))
                .unwrap_or(0);
            let max = GLASS_MAX_AREA.load(Ordering::Relaxed);
            if glass_should_inject(current, max, true) {
                result = template as *mut c_void;
            }
        }
    }
    result
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_wait_once(reason: &str) -> GlassHookPrepare {
    if !GLASS_WAITING_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: glass engine hook waiting: {reason}; Dart menu patch withheld until ready"
        ));
    }
    GlassHookPrepare::Waiting
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_unsupported_once(reason: &str) -> GlassHookPrepare {
    if !GLASS_UNSUPPORTED_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: glass engine hook unsupported: {reason}; Dart menu patch withheld"
        ));
    }
    GlassHookPrepare::Unsupported
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_fail_once(reason: &str) -> GlassHookPrepare {
    if !GLASS_FAILED_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: glass engine hook unavailable: {reason}; Dart menu patch withheld"
        ));
    }
    GlassHookPrepare::Failed
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_locate_signature(
    sig: &EngineSignature,
    base: usize,
    exec: usize,
    exec_len: usize,
) -> Result<usize, GlassHookPrepare> {
    match scan_engine_signature_with(sig, exec, exec_len, &RealBackend) {
        ScanOutcome::Found(hit) => Ok(hit),
        ScanOutcome::NotFound => Err(glass_unsupported_once(&format!(
            "libhyper_os_flutter.so base=0x{base:x} exec_len=0x{exec_len:x} no supported signature for {}",
            sig.name
        ))),
        ScanOutcome::Multiple { first, second } => Err(glass_unsupported_once(&format!(
            "conflict for {} at 0x{first:x} and 0x{second:x} (base=0x{base:x}, exec_len=0x{exec_len:x}); all writes rejected",
            sig.name
        ))),
        ScanOutcome::Invalid(reason) => Err(glass_fail_once(&format!(
            "signature scan {} invalid ({reason}); base=0x{base:x} exec_len=0x{exec_len:x}",
            sig.name
        ))),
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_install_one(
    target: usize,
    replace: *mut c_void,
    backup_slot: &AtomicPtr<c_void>,
    target_slot: &AtomicPtr<c_void>,
    hooked: &AtomicBool,
) -> Result<(), c_int> {
    if target == 0 || replace.is_null() {
        return Err(-1);
    }
    backup_slot.store(core::ptr::null_mut(), Ordering::Release);
    match install_hook(target as *mut c_void, replace) {
        Ok(backup) if !backup.is_null() => {
            target_slot.store(target as *mut c_void, Ordering::Release);
            backup_slot.store(backup, Ordering::Release);
            hooked.store(true, Ordering::Release);
            Ok(())
        }
        Ok(_) => {
            let raw_unhook = UNHOOK.load(Ordering::Acquire);
            if !raw_unhook.is_null() {
                // SAFETY: unhook 指针来自框架注入的 UnhookFunType，目标为本次 install_hook 地址。
                let unhook_fn: UnhookFunType = unsafe { core::mem::transmute(raw_unhook) };
                let _ = unsafe { unhook_fn(target as *mut c_void) };
            }
            Err(-2)
        }
        Err(code) => Err(code),
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_unhook_one(
    target_slot: &AtomicPtr<c_void>,
    hooked: &AtomicBool,
    label: &str,
) -> bool {
    if !hooked.load(Ordering::Acquire) {
        return true;
    }
    let target = target_slot.load(Ordering::Acquire);
    let raw_unhook = UNHOOK.load(Ordering::Acquire);
    if target.is_null() || raw_unhook.is_null() {
        log(&format!(
            "home: glass {label} hook release skipped (missing target/unhook); kept gated off"
        ));
        return false;
    }
    // SAFETY: unhook 指针来自框架注入的 UnhookFunType，目标为本模块安装 hook 的地址。
    let unhook_fn: UnhookFunType = unsafe { core::mem::transmute(raw_unhook) };
    let ret = unsafe { unhook_fn(target) };
    if ret == 0 {
        hooked.store(false, Ordering::Release);
        log(&format!("home: glass {label} hook removed"));
        true
    } else {
        log(&format!(
            "home: glass {label} hook removal failed (code={ret}); kept gated off"
        ));
        false
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_reset_for_engine_change() {
    GLASS_INJECT_ACTIVE.store(false, Ordering::Release);
    GLASS_DRAW_HOOKED.store(false, Ordering::Release);
    GLASS_FIND_HOOKED.store(false, Ordering::Release);
    GLASS_DRAW_BACKUP.store(core::ptr::null_mut(), Ordering::Release);
    GLASS_FIND_BACKUP.store(core::ptr::null_mut(), Ordering::Release);
    GLASS_DRAW_TARGET.store(core::ptr::null_mut(), Ordering::Release);
    GLASS_FIND_TARGET.store(core::ptr::null_mut(), Ordering::Release);
    GLASS_TEMPLATE_PTR.store(0, Ordering::Release);
    GLASS_TEMPLATE_CAPTURE_STATE.store(0, Ordering::Release);
    GLASS_TEMPLATE_HASH.store(0, Ordering::Release);
    GLASS_REFRESH_CANDIDATE.store(0, Ordering::Relaxed);
    GLASS_REFRESH_ATTEMPTS.store(0, Ordering::Relaxed);
    GLASS_TEMPLATE_REFRESHED.store(false, Ordering::Release);
    GLASS_MAX_AREA.store(0, Ordering::Release);
    GLASS_CAPTURE_FAILED.store(false, Ordering::Release);
    GLASS_TEMPLATE_LOGGED.store(false, Ordering::Release);
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn release_glass_native_hook_locked() {
    GLASS_INJECT_ACTIVE.store(false, Ordering::Release);
    let _ = glass_unhook_one(&GLASS_DRAW_TARGET, &GLASS_DRAW_HOOKED, "DrawHyperMaterial");
    let _ = glass_unhook_one(&GLASS_FIND_TARGET, &GLASS_FIND_HOOKED, "FindGlassFilter");
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_set_inject_active(active: bool) {
    if active {
        if GLASS_DRAW_HOOKED.load(Ordering::Acquire) && GLASS_FIND_HOOKED.load(Ordering::Acquire) {
            GLASS_INJECT_ACTIVE.store(true, Ordering::Release);
        }
    } else {
        GLASS_INJECT_ACTIVE.store(false, Ordering::Release);
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn glass_log_capture_once() {
    if GLASS_TEMPLATE_PTR.load(Ordering::Acquire) != 0 {
        if !GLASS_TEMPLATE_LOGGED.swap(true, Ordering::AcqRel) {
            log(&format!(
                "home: glass template captured at 0x{:x}",
                GLASS_TEMPLATE_PTR.load(Ordering::Relaxed)
            ));
        }
        if GLASS_TEMPLATE_REFRESHED.swap(false, Ordering::AcqRel) {
            log(&format!(
                "home: glass template refreshed at 0x{:x} attempts={}",
                GLASS_TEMPLATE_PTR.load(Ordering::Relaxed),
                GLASS_REFRESH_ATTEMPTS.load(Ordering::Relaxed)
            ));
        }
    } else if GLASS_CAPTURE_FAILED.swap(false, Ordering::AcqRel) {
        log("home: glass template capture skipped (object/vtable validation failed)");
    }
}

#[cfg(all(not(test), target_arch = "aarch64"))]
fn ensure_glass_native_hook_locked(scan: HomeScan) -> GlassHookPrepare {
    let (base, exec, exec_len) = scan.engine_range;
    if base == 0 || exec == 0 || exec_len == 0 {
        if GLASS_DRAW_HOOKED.load(Ordering::Acquire) || GLASS_FIND_HOOKED.load(Ordering::Acquire) {
            log("home: glass engine library disappeared; clearing stale hooks/template");
            glass_reset_for_engine_change();
        }
        return glass_wait_once("libhyper_os_flutter.so not loaded yet");
    }
    if GLASS_DRAW_HOOKED.load(Ordering::Acquire) && GLASS_FIND_HOOKED.load(Ordering::Acquire) {
        let same_engine = GLASS_ENGINE_BASE.load(Ordering::Acquire) == base
            && GLASS_ENGINE_EXEC_START.load(Ordering::Acquire) == exec
            && GLASS_ENGINE_EXEC_LEN.load(Ordering::Acquire) == exec_len;
        if same_engine {
            GLASS_WAITING_LOGGED.store(false, Ordering::Release);
            GLASS_UNSUPPORTED_LOGGED.store(false, Ordering::Release);
            GLASS_FAILED_LOGGED.store(false, Ordering::Release);
            return GlassHookPrepare::Ready;
        }
        log("home: glass engine mapping changed; discarding stale hooks/template and rescanning");
        glass_reset_for_engine_change();
    }
    let hook = HOOK.load(Ordering::Acquire);
    let unhook = UNHOOK.load(Ordering::Acquire);
    if hook.is_null() || unhook.is_null() {
        return glass_fail_once("framework hook/unhook primitive missing");
    }
    GLASS_ENGINE_BASE.store(base, Ordering::Release);
    GLASS_ENGINE_EXEC_START.store(exec, Ordering::Release);
    GLASS_ENGINE_EXEC_LEN.store(exec_len, Ordering::Release);
    let draw_hit = match glass_locate_signature(
        &ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE,
        base,
        exec,
        exec_len,
    ) {
        Ok(hit) => hit,
        Err(prepare) => return prepare,
    };
    let find_hit =
        match glass_locate_signature(&ENGINE_GLASS_FIND_FILTER_SIGNATURE, base, exec, exec_len) {
            Ok(hit) => hit,
            Err(prepare) => return prepare,
        };
    if draw_hit == find_hit {
        return glass_unsupported_once("engine glass signatures resolved to the same address");
    }
    if !GLASS_DRAW_HOOKED.load(Ordering::Acquire) {
        if let Err(code) = glass_install_one(
            draw_hit,
            glass_draw_hyper_material_replace as *const () as *mut c_void,
            &GLASS_DRAW_BACKUP,
            &GLASS_DRAW_TARGET,
            &GLASS_DRAW_HOOKED,
        ) {
            log(&format!(
                "home: glass DrawHyperMaterial hook install failed code={code}"
            ));
            release_glass_native_hook_locked();
            return glass_fail_once("DrawHyperMaterial hook install failed");
        }
    }
    if !GLASS_FIND_HOOKED.load(Ordering::Acquire) {
        if let Err(code) = glass_install_one(
            find_hit,
            glass_find_glass_filter_replace as *const () as *mut c_void,
            &GLASS_FIND_BACKUP,
            &GLASS_FIND_TARGET,
            &GLASS_FIND_HOOKED,
        ) {
            log(&format!(
                "home: glass FindGlassFilter hook install failed code={code}"
            ));
            release_glass_native_hook_locked();
            return glass_fail_once("FindGlassFilter hook install failed");
        }
    }
    GLASS_WAITING_LOGGED.store(false, Ordering::Release);
    GLASS_UNSUPPORTED_LOGGED.store(false, Ordering::Release);
    GLASS_FAILED_LOGGED.store(false, Ordering::Release);
    log(&format!(
        "home: glass engine hooks installed (DrawHyperMaterial=0x{draw_hit:x} FindGlassFilter=0x{find_hit:x})"
    ));
    GlassHookPrepare::Ready
}

#[cfg(test)]
fn ensure_glass_native_hook_locked(_scan: HomeScan) -> GlassHookPrepare {
    GlassHookPrepare::Ready
}

#[cfg(test)]
fn release_glass_native_hook_locked() {}

#[cfg(test)]
fn glass_set_inject_active(_active: bool) {}

#[cfg(test)]
fn glass_log_capture_once() {}

#[cfg(all(not(test), not(target_arch = "aarch64")))]
fn ensure_glass_native_hook_locked(_scan: HomeScan) -> GlassHookPrepare {
    GlassHookPrepare::Failed
}

#[cfg(all(not(test), not(target_arch = "aarch64")))]
fn release_glass_native_hook_locked() {}

#[cfg(all(not(test), not(target_arch = "aarch64")))]
fn glass_set_inject_active(_active: bool) {}

#[cfg(all(not(test), not(target_arch = "aarch64")))]
fn glass_log_capture_once() {}

fn release_glass_hook_if_unapplied(feature: usize) {
    if feature == HOME_FEATURE_SHORTCUT_GLASS && !is_feature_applied(&HOME_FEATURE_STATES[feature]) {
        glass_set_inject_active(false);
        release_glass_native_hook_locked();
    }
}

fn release_feature_native_hooks_if_unapplied(feature: usize) {
    release_share_hook_if_unapplied(feature);
    release_glass_hook_if_unapplied(feature);
}

/// 桌面进程：只有开关开启时才应用对应功能的补丁。
/// 返回 HOME_STATUS_*，明确区分等待模块、版本未适配、补丁失败与已生效。
fn apply_home_feature(feature: usize, scan: HomeScan) -> i32 {
    let _guard = lock_home_patch();
    apply_home_feature_locked(feature, scan)
}

fn apply_home_feature_locked(feature: usize, scan: HomeScan) -> i32 {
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
    let (base, exec, exec_len) = scan.range;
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
    if feature == HOME_FEATURE_SHARE {
        match ensure_share_native_hook_locked(scan) {
            ShareHookPrepare::Ready => {}
            ShareHookPrepare::Waiting => {
                state
                    .status
                    .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
                return HOME_STATUS_WAITING_MODULE;
            }
            ShareHookPrepare::Failed => {
                state
                    .status
                    .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                return HOME_STATUS_PATCH_FAILED;
            }
        }
    }
    if feature == HOME_FEATURE_SHORTCUT_GLASS {
        match ensure_glass_native_hook_locked(scan) {
            GlassHookPrepare::Ready => {
                if is_feature_applied(state) {
                    glass_set_inject_active(true);
                }
            }
            GlassHookPrepare::Waiting => {
                state
                    .status
                    .store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
                return HOME_STATUS_WAITING_MODULE;
            }
            GlassHookPrepare::Unsupported => {
                set_feature_unsupported(state, base, exec, exec_len);
                state
                    .status
                    .store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
                return HOME_STATUS_UNSUPPORTED;
            }
            GlassHookPrepare::Failed => {
                state
                    .status
                    .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                return HOME_STATUS_PATCH_FAILED;
            }
        }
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
                    Ok(ProbeOutcome::Mixed {
                        expected,
                        replaced,
                        total,
                    }) => {
                        log(&format!(
                            "home: feature={} target instruction partially reverted ({expected} original / {replaced} replacement of {total}); repairing known words across {site_count} site(s)",
                            spec.name
                        ));
                        let ok = repair_mixed_concrete_patches(
                            spec.name,
                            &patches,
                            site_count,
                            exec,
                            exec_len,
                            &RealBackend,
                        );
                        if ok {
                            refresh_home_protection_locked();
                            clear_feature_unsupported(state);
                            state
                                .status
                                .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                            log(&format!(
                                "home: feature={} partial patch repair completed & verified across {site_count} site(s)",
                                spec.name
                            ));
                            return HOME_STATUS_APPLIED;
                        }
                        let after_state = probe_concrete_outcome(&patches, exec, exec_len, &RealBackend)
                            .ok()
                            .map(ProbeOutcome::state);
                        state
                            .status
                            .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                        if matches!(
                            after_state,
                            Some(PatchWordState::Reverted) | Some(PatchWordState::Mixed)
                        ) {
                            log(&format!(
                                "home: feature={} partial patch repair failed; keeping applied state for watchdog retry",
                                spec.name
                            ));
                        } else {
                            let detail = format!(
                                "feature={} sites={site_count} target state after failed mixed repair is uncertain",
                                spec.name
                            );
                            mark_home_failed_closed(
                                "mixed repair failed with uncertain target instruction",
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
                        mark_home_failed_closed("unreadable target instruction", Some(&detail));
                        return HOME_STATUS_PATCH_FAILED;
                    }
                    Err(err) => {
                        if scan.reloaded() {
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
    if scan.reloaded() {
        state.status.store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        return HOME_STATUS_WAITING_MODULE;
    }
    if !HOME_MODULE_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: libapp.so found source=phdr base=0x{base:x} exec=0x{exec:x} len=0x{exec_len:x}"
        ));
    }
    match select_unique_feature_sites(spec, AOT_SIGNATURES, exec, exec_len, &RealBackend) {
        FeatureChoice::One { sites, hits } => {
            if sites.len() != spec.sites.len()
                || hits.len() != sites.len()
                || sites.is_empty()
                || sites.len() > HOME_FEATURE_MAX_SITES
            {
                state
                    .status
                    .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                log(&format!(
                    "home: feature={} selected sites invalid; no write attempted",
                    spec.name
                ));
                release_feature_native_hooks_if_unapplied(feature);
                return HOME_STATUS_PATCH_FAILED;
            }
            let page = RealBackend.page_size();
            let mut resolved_count = 0usize;
            let mut fallback_used = false;
            let mut template_sites = Vec::with_capacity(hits.len());
            for (&idx, &hit) in sites.iter().zip(hits.iter()) {
                let Some(sig) = AOT_SIGNATURES.get(idx) else {
                    state
                        .status
                        .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                    log(&format!(
                        "home: feature={} selected signature index {idx} invalid; no write attempted",
                        spec.name
                    ));
                    release_feature_native_hooks_if_unapplied(feature);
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
                    release_feature_native_hooks_if_unapplied(feature);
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
                    release_feature_native_hooks_if_unapplied(feature);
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
                release_feature_native_hooks_if_unapplied(feature);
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
                if feature == HOME_FEATURE_SHORTCUT_GLASS {
                    glass_set_inject_active(true);
                }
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
                release_feature_native_hooks_if_unapplied(feature);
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
            release_feature_native_hooks_if_unapplied(feature);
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
            release_feature_native_hooks_if_unapplied(feature);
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
            release_feature_native_hooks_if_unapplied(feature);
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
fn restore_home_feature(feature: usize, scan: HomeScan) -> i32 {
    let _guard = lock_home_patch();
    restore_home_feature_locked(feature, scan)
}

fn restore_home_feature_locked(feature: usize, scan: HomeScan) -> i32 {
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
        release_feature_native_hooks_if_unapplied(feature);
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
        release_feature_native_hooks_if_unapplied(feature);
        state
            .status
            .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let (base, exec, exec_len) = scan.range;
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
        release_feature_native_hooks_if_unapplied(feature);
        state
            .status
            .store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let probed_outcome = probe_concrete_outcome(&patches, exec, exec_len, &RealBackend);
    let probed = probed_outcome.ok().map(ProbeOutcome::state);
    let module_changed = probed.is_none() && scan.reloaded();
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
                release_feature_native_hooks_if_unapplied(feature);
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
            release_feature_native_hooks_if_unapplied(feature);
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
    let mut budgets = [HomeRepairBudget::new(); HOME_FEATURE_COUNT];
    let mut repair_pending = [false; HOME_FEATURE_COUNT];
    let mut budget_logged = [false; HOME_FEATURE_COUNT];
    loop {
        let generation = home_watchdog_generation();
        let module_pending = HOME_MODULE_LOADED_PENDING.load(Ordering::Acquire);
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
            budgets = [HomeRepairBudget::new(); HOME_FEATURE_COUNT];
            wait_home_watchdog(generation, None);
            continue;
        }
        if !module_pending && wait_home_watchdog(
            generation,
            Some(std::time::Duration::from_millis(HOME_TICK_INTERVAL_MS)),
        ) {
            continue;
        }
        for budget in &mut budgets {
            budget.advance_tick();
        }
        let (_sync, scan) = scan_and_lock_home(false);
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
        if HOME_MODULE_LOADED_PENDING.swap(false, Ordering::AcqRel) {
            if !HOME_FEATURE_STATES
                .iter()
                .all(|state| state.from_jni.load(Ordering::Acquire))
            {
                let _ = reload_home_native_config("on_module_loaded");
            }
            budgets = [HomeRepairBudget::new(); HOME_FEATURE_COUNT];
            repair_pending = [false; HOME_FEATURE_COUNT];
            budget_logged = [false; HOME_FEATURE_COUNT];
            log(&format!(
                "home: on_module_loaded library={HOME_APP_LIB}/{HOME_ENGINE_LIB}; config {}",
                home_config_keys_text(current_home_enabled_flags())
            ));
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
                budgets[feature] = HomeRepairBudget::new();
                continue;
            }
            let budget = &mut budgets[feature];
            if enabled {
                if !applied {
                    if feature_status(feature) == HOME_STATUS_UNSUPPORTED {
                        let (base, exec, exec_len) = scan.range;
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
                    let status = apply_home_feature_locked(feature, scan);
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
                        scan,
                        budget,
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
                let status = restore_home_feature_locked(feature, scan);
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
                budgets[feature] = HomeRepairBudget::new();
            }
        }
    }
}

#[cfg(not(test))]
fn service_home_active_locked(
    feature: usize,
    scan: HomeScan,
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
    let (base, exec, exec_len) = scan.range;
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
        let status = apply_home_feature_locked(feature, scan);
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
    if feature == HOME_FEATURE_SHARE
        && ensure_share_native_hook_locked(scan) != ShareHookPrepare::Ready
    {
        log(&format!(
            "home: feature={} share native hook unavailable while applied; restoring menu patch",
            spec.name
        ));
        let status = restore_home_feature_locked(feature, scan);
        if status == HOME_STATUS_PATCH_FAILED {
            budget.record_failure();
            *budget_logged = false;
        }
        persist_home_diagnostics("watchdog-share-hook-lost");
        return;
    }
    if feature == HOME_FEATURE_SHORTCUT_GLASS {
        if ensure_glass_native_hook_locked(scan) == GlassHookPrepare::Ready {
            glass_set_inject_active(true);
            glass_log_capture_once();
        } else {
            glass_set_inject_active(false);
            log(&format!(
                "home: feature={} glass engine hook unavailable while applied; restoring menu patch",
                spec.name
            ));
            let status = restore_home_feature_locked(feature, scan);
            if status == HOME_STATUS_PATCH_FAILED {
                budget.record_failure();
                *budget_logged = false;
            }
            persist_home_diagnostics("watchdog-glass-hook-lost");
            return;
        }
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
        Ok(ProbeOutcome::Mixed {
            expected,
            replaced,
            total,
        }) => {
            state
                .status
                .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
            if !*repair_pending {
                *repair_pending = true;
                log(&format!(
                    "home: feature={} target instruction partially reverted ({expected} original / {replaced} replacement of {total}); repairing known words across {site_count} site(s)",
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
            let ok = repair_mixed_concrete_patches(
                spec.name,
                &patches,
                site_count,
                exec,
                exec_len,
                &RealBackend,
            );
            if ok {
                refresh_home_protection_locked();
                clear_feature_unsupported(state);
                state
                    .status
                    .store(HOME_STATUS_APPLIED as usize, Ordering::Release);
                budget.record_repair();
                *repair_pending = false;
                *budget_logged = false;
                log(&format!(
                    "home: feature={} partial patch repair completed & verified across {site_count} site(s)",
                    spec.name
                ));
                persist_home_diagnostics("watchdog-repair-mixed");
            } else {
                let after_state = probe_concrete_outcome(&patches, exec, exec_len, &RealBackend)
                    .ok()
                    .map(ProbeOutcome::state);
                budget.record_failure();
                *repair_pending = false;
                *budget_logged = false;
                if matches!(
                    after_state,
                    Some(PatchWordState::Reverted) | Some(PatchWordState::Mixed)
                ) {
                    state
                        .status
                        .store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
                    log(&format!(
                        "home: feature={} partial patch repair failed; retry in {} tick(s)",
                        spec.name,
                        budget.wait_ticks()
                    ));
                    persist_home_diagnostics("watchdog-repair-mixed-failed");
                } else {
                    let detail = format!(
                        "feature={} sites={site_count} target state after failed mixed repair is uncertain",
                        spec.name
                    );
                    mark_home_failed_closed(
                        "mixed repair failed with uncertain target instruction",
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
            mark_home_failed_closed("unreadable target instruction", Some(&detail));
        }
        Err(err) => {
            if scan.reloaded() {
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
///
/// 该回调在宿主 `dlopen` 期间同步执行，调用线程仍持有动态链接器锁；此处绝不能
/// 等待 `HOME_SYNC_LOCK` 或执行需要链接器锁的定位/打补丁操作，否则与看护线程的
/// 链接器调用形成 ABBA 死锁。仅匹配库名、更新加载代次并唤醒看护线程。
unsafe extern "C" fn on_module_loaded(name: *const c_char, handle: *mut c_void) {
    if name.is_null() || handle.is_null() {
        return;
    }
    if !IS_HOME_PROCESS.load(Ordering::Acquire) {
        return;
    }
    // SAFETY: 调用方保证 `name` 为有效 NUL 结尾 C 字符串。
    let bytes = unsafe { CStr::from_ptr(name) }.to_bytes();
    if !library_name_matches(bytes, HOME_APP_LIB.as_bytes())
        && !library_name_matches(bytes, HOME_ENGINE_LIB.as_bytes())
    {
        return;
    }
    HOME_MODULE_EPOCH.fetch_add(1, Ordering::Release);
    HOME_MODULE_LOADED_PENDING.store(true, Ordering::Release);
    notify_home_watchdog();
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
    let (_guard, scan) = scan_and_lock_home(false);
    state.from_jni.store(true, Ordering::Release);
    let desired = enabled != 0;
    state.enabled.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_feature(feature, scan)
    } else {
        restore_home_feature(feature, scan)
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
    let (_guard, scan) = scan_and_lock_home(false);
    state.from_jni.store(true, Ordering::Release);
    let desired = enabled != 0;
    state.enabled.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_feature(feature, scan)
    } else {
        restore_home_feature(feature, scan)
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
    let (_guard, scan) = scan_and_lock_home(false);
    state.from_jni.store(true, Ordering::Release);
    let desired = enabled != 0;
    state.enabled.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_feature(feature, scan)
    } else {
        restore_home_feature(feature, scan)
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

fn jni_set_home_feature(feature: usize, enabled: u8, label: &str) -> i32 {
    if !is_process(HOME_PROCESS) {
        log(&format!("home: {label} ignored (not com.miui.home)"));
        return HOME_STATUS_NOT_PROCESS;
    }
    IS_HOME_PROCESS.store(true, Ordering::Release);
    let spec = &HOME_FEATURE_SPECS[feature];
    let state = &HOME_FEATURE_STATES[feature];
    if enabled > 1 {
        let status = feature_status(feature);
        log(&format!(
            "home: JNI {label} invalid value={enabled}; ignored, status={} ({status})",
            home_status_name(status)
        ));
        return status;
    }
    let (_guard, scan) = scan_and_lock_home(feature == HOME_FEATURE_SHARE && enabled != 0);
    state.from_jni.store(true, Ordering::Release);
    let desired = enabled != 0;
    state.enabled.store(desired, Ordering::Release);
    let status = if desired {
        apply_home_feature(feature, scan)
    } else {
        restore_home_feature(feature, scan)
    };
    log(&format!(
        "home: JNI {label}={desired} feature={} -> status={} ({status})",
        spec.name,
        home_status_name(status)
    ));
    persist_home_diagnostics("jni");
    notify_home_watchdog();
    status
}

fn jni_get_home_feature_status(feature: usize) -> i32 {
    if !is_process(HOME_PROCESS) {
        return HOME_STATUS_NOT_PROCESS;
    }
    feature_status(feature)
}

/// JNI：长按菜单分享应用入口，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShareApp(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_SHARE, enabled, "setShareApp")
}

/// JNI：查询长按菜单分享应用入口补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShareAppStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_SHARE)
}

/// JNI：快捷菜单柔光玻璃背景，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutMenuSoftGlass(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_SHORTCUT_GLASS, enabled, "setShortcutMenuSoftGlass")
}

/// JNI：查询快捷菜单柔光玻璃背景补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutMenuSoftGlassStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_SHORTCUT_GLASS)
}

/// JNI：平板底栏固定应用数量上限，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetUnlockTabletDockApps(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_DOCK_FIXED, enabled, "setUnlockTabletDockApps")
}

/// JNI：查询平板底栏固定应用数量上限补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetUnlockTabletDockAppsStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_DOCK_FIXED)
}

/// JNI：平板底栏最近任务应用数量上限，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetUnlockTabletDockRecents(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_DOCK_RECENTS, enabled, "setUnlockTabletDockRecents")
}

/// JNI：查询平板底栏最近任务应用数量上限补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetUnlockTabletDockRecentsStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_DOCK_RECENTS)
}

/// JNI：隐藏快捷菜单“应用详情”按钮，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutHideAppDetails(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(
        HOME_FEATURE_HIDE_APP_DETAILS,
        enabled,
        "setShortcutHideAppDetails",
    )
}

/// JNI：查询隐藏快捷菜单“应用详情”按钮补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutHideAppDetailsStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_HIDE_APP_DETAILS)
}

/// JNI：隐藏快捷菜单“卸载”按钮，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutHideUninstall(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_HIDE_UNINSTALL, enabled, "setShortcutHideUninstall")
}

/// JNI：查询隐藏快捷菜单“卸载”按钮补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutHideUninstallStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_HIDE_UNINSTALL)
}

/// JNI：隐藏快捷菜单“小窗”按钮，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutHideSmallWindow(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(
        HOME_FEATURE_HIDE_SMALL_WINDOW,
        enabled,
        "setShortcutHideSmallWindow",
    )
}

/// JNI：查询隐藏快捷菜单“小窗”按钮补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutHideSmallWindowStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_HIDE_SMALL_WINDOW)
}

/// JNI：隐藏快捷菜单“分屏”按钮，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutHideSplitScreen(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(
        HOME_FEATURE_HIDE_SPLIT_SCREEN,
        enabled,
        "setShortcutHideSplitScreen",
    )
}

/// JNI：查询隐藏快捷菜单“分屏”按钮补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutHideSplitScreenStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_HIDE_SPLIT_SCREEN)
}

/// JNI：隐藏快捷菜单“图标大小”按钮，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutHideIconSize(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_HIDE_ICON_SIZE, enabled, "setShortcutHideIconSize")
}

/// JNI：查询隐藏快捷菜单“图标大小”按钮补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutHideIconSizeStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_HIDE_ICON_SIZE)
}

/// JNI：隐藏快捷菜单“编辑”按钮，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutHideEdit(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_HIDE_EDIT, enabled, "setShortcutHideEdit")
}

/// JNI：查询隐藏快捷菜单“编辑”按钮补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutHideEditStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_HIDE_EDIT)
}

/// JNI：隐藏快捷菜单“删除”按钮，enabled=1 启用并尝试补丁；enabled=0 恢复原始指令。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeSetShortcutHideDelete(
    _env: *mut c_void,
    _obj: *mut c_void,
    enabled: u8,
) -> i32 {
    jni_set_home_feature(HOME_FEATURE_HIDE_DELETE, enabled, "setShortcutHideDelete")
}

/// JNI：查询隐藏快捷菜单“删除”按钮补丁真实状态。
#[no_mangle]
pub extern "C" fn Java_cn_ianzb_hyperrefine_hook_nativehook_NativeHomeBridge_nativeGetShortcutHideDeleteStatus(
    _env: *mut c_void,
    _obj: *mut c_void,
) -> i32 {
    jni_get_home_feature_status(HOME_FEATURE_HIDE_DELETE)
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
        let config_guard = lock_home_sync();
        if (0..HOME_FEATURE_COUNT).any(|feature| {
            !HOME_FEATURE_STATES[feature]
                .from_jni
                .load(Ordering::Acquire)
        }) {
            let _ = reload_home_native_config("native_init");
        }
        drop(config_guard);
        let (_guard, scan) = scan_and_lock_home(false);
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
            "home: native_init config source={source} {}",
            home_config_keys_text(current_home_enabled_flags())
        ));
        let mut any_enabled_or_applied = false;
        for feature in 0..HOME_FEATURE_COUNT {
            let spec = &HOME_FEATURE_SPECS[feature];
            let state = &HOME_FEATURE_STATES[feature];
            if state.enabled.load(Ordering::Acquire) {
                any_enabled_or_applied = true;
                let status = apply_home_feature(feature, scan);
                log(&format!(
                    "home: native_init feature={} apply status={} ({status})",
                    spec.name,
                    home_status_name(status)
                ));
            } else if is_feature_applied(state) {
                any_enabled_or_applied = true;
                let status = restore_home_feature(feature, scan);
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

    #[test]
    fn reloaded_scan_is_discarded_before_use_and_retried_outside_sync() {
        let mut calls = 0;
        let (_guard, scan) = scan_and_lock_with(|| {
            let _free = HOME_SYNC_LOCK.try_lock().expect("discovery must run outside sync");
            calls += 1;
            let epoch = HOME_MODULE_EPOCH.load(Ordering::Acquire);
            HomeScan {
                epoch: if calls == 1 { epoch.wrapping_sub(1) } else { epoch },
                range: (calls, 2, 3),
                engine_range: (0, 0, 0),
            }
        });
        assert_eq!(calls, 2);
        assert_eq!(scan.range, (2, 2, 3));
    }

    #[test]
    fn interleaved_phdr_lookups_keep_their_own_results() {
        let name = cstring(HOME_APP_LIB);
        let mut first = PhdrSearch { target: name.as_ptr(), result: (0, 0, 0) };
        let mut second = PhdrSearch { target: name.as_ptr(), result: (0, 0, 0) };
        let ph = ElfPhdr {
            p_type: PT_LOAD, p_flags: PF_X, p_offset: 0, p_vaddr: 0x1000,
            p_paddr: 0, p_filesz: 128, p_memsz: 128, p_align: 4096,
        };
        for (search, base) in [(&mut first, 0x10000), (&mut second, 0x20000)] {
            let mut info = DlPhdrInfo {
                dlpi_addr: base, dlpi_name: name.as_ptr(), dlpi_phdr: &ph, dlpi_phnum: 1,
                dlpi_adds: 0, dlpi_subs: 0, dlpi_tls_modid: 0, dlpi_tls_data: core::ptr::null_mut(),
            };
            // SAFETY: all callback inputs outlive this synchronous call.
            let found = unsafe { phdr_cb(&mut info, 0, (search as *mut PhdrSearch).cast()) };
            assert_eq!(found, 1);
        }
        assert_eq!(first.result, (0x10000, 0x11000, 128));
        assert_eq!(second.result, (0x20000, 0x21000, 128));
    }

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

    // 真实桌面 libapp.so 308 样本窗口（7 个独立快捷菜单模板对应地址，测试内嵌常量）。
    const HIDE_WINDOWS_308: [&[u32]; 7] = [
        // hide-appdetails
        &[
            0x9a911201, 0xaa0103e2, 0x14000002, 0x9100c2c2, 0xf85e83a1, 0xf840f023, 0xb4000063, 0x9100c2c1,
            0x14000002, 0x910082c1, 0x37200062, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fb08ef, 0x9100c2c0,
            0x17fb08ed,
        ],
        // hide-uninstall
        &[
            0xaa0103e2, 0xf85f03a1, 0xd28026f1, 0xb8716843, 0x8b1c8063, 0x37200081, 0xd27c0061, 0xaa0103e0,
            0x14000002, 0x9100c2c0, 0x17fb088a, 0xa9bf79fd, 0xaa0f03fd, 0xd10401ef,
        ],
        // hide-smallwindow
        &[
            0xf944f021, 0xf81d83a0, 0x94069f7e, 0xf85d83a1, 0xaa0003e2, 0xf9403b64, 0x97b71ea8, 0x910082c0,
            0x17fb0b6d, 0xf85f03a1, 0xf85e83a2, 0xf85e03a3, 0x94000002, 0x17fb0b68, 0xa9bf79fd,
        ],
        // hide-multismallwindow
        &[
            0xf85e03a1, 0xaa0003e2, 0xf9403b64, 0x97b721d0, 0xf85f03a1, 0x37200061, 0x910082c0, 0x14000002,
            0xf85e83a0, 0x17fb0e91, 0x9406a7b2, 0xa9bf79fd,
        ],
        // hide-appiconsize
        &[
            0x910082d0, 0x6b10003f, 0x54000141, 0xf85f03a1, 0x36200101, 0xf85d03a1, 0xf85d83a2, 0x6b01005f,
            0x54000080, 0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fb0a40, 0xa9bf79fd,
        ],
        // hide-edit
        &[
            0x17fb0800, 0xa9bf79fd, 0xaa0f03fd, 0xd100e1ef, 0xf81f83b6, 0xf81f03a1, 0xaa0203f0, 0xaa0103e2,
            0xaa1003e1, 0xf81e83a1, 0xf81e03a3, 0xf81d83a5, 0xf9570360, 0x97fb08b0, 0xf85e83a1, 0x94000039,
            0xaa0003e1, 0xf81d03a1, 0x97fb081c, 0xf81f03a0, 0xf9403f41, 0xf95f2421, 0x6b16003f, 0x540001c1,
            0xf9403f40, 0xf94ef000, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97cc762, 0x94069772, 0x91402770,
            0xf946e610, 0xf90001f0, 0xf9402b64, 0x97c17dd0, 0xaa0003e1, 0xf85e83a0, 0xd28026f1, 0xb8716822,
            0x8b1c8042, 0xf81e03a2, 0xf85ff001, 0xd34c7c21, 0xf122683f, 0x54000221, 0xf9403f40, 0xf9675800,
            0x6b16001f, 0x540001a1, 0xf9403f40, 0xf94ef000, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97cc762,
            0x94069758, 0x91402770, 0xf9461210, 0xf90001f0, 0xf9402b64, 0x97c17db6, 0xf85f03a1, 0x910082d0,
            0x6b10003f, 0x540000a1, 0xf85e03a1, 0x36200061, 0x910082c0, 0x14000002, 0x9100c2c0,
        ],
        // hide-delete
        &[
            0xf11f403f, 0x54000140, 0xf85f03a1, 0x36200101, 0xf85e03a1, 0x372000c1, 0xf85e83a1, 0x36200081,
            0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fb063c, 0xa9bf79fd,
        ],
    ];

    // 真实桌面 libapp.so 1029 样本窗口（7 个独立快捷菜单模板对应地址，测试内嵌常量）。
    const HIDE_WINDOWS_1029: [&[u32]; 7] = [
        // hide-appdetails
        &[
            0x9a911201, 0xaa0103e2, 0x14000002, 0x9100c2c2, 0xf85e83a1, 0xf840f023, 0xb4000063, 0x9100c2c1,
            0x14000002, 0x910082c1, 0x37200062, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fc6f08, 0x9100c2c0,
            0x17fc6f06,
        ],
        // hide-uninstall
        &[
            0xaa0103e2, 0xf85f03a1, 0xd28026f1, 0xb8716843, 0x8b1c8063, 0x37200081, 0xd27c0061, 0xaa0103e0,
            0x14000002, 0x9100c2c0, 0x17fc6ea3, 0xa9bf79fd, 0xaa0f03fd, 0xd10401ef,
        ],
        // hide-smallwindow
        &[
            0xf947d821, 0xf81d83a0, 0x94090f4c, 0xf85d83a1, 0xaa0003e2, 0xf9403b64, 0x97b1c1ff, 0x910082c0,
            0x17fc7186, 0xf85f03a1, 0xf85e83a2, 0xf85e03a3, 0x94000002, 0x17fc7181, 0xa9bf79fd,
        ],
        // hide-multismallwindow
        &[
            0xf85e03a1, 0xaa0003e2, 0xf9403b64, 0x97b1c527, 0xf85f03a1, 0x37200061, 0x910082c0, 0x14000002,
            0xf85e83a0, 0x17fc74aa, 0x94091780, 0xa9bf79fd,
        ],
        // hide-appiconsize
        &[
            0x910082d0, 0x6b10003f, 0x54000141, 0xf85f03a1, 0x36200101, 0xf85d03a1, 0xf85d83a2, 0x6b01005f,
            0x54000080, 0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fc7059, 0xa9bf79fd,
        ],
        // hide-edit
        &[
            0x17fc6e19, 0xa9bf79fd, 0xaa0f03fd, 0xd100e1ef, 0xf81f83b6, 0xf81f03a1, 0xaa0203f0, 0xaa0103e2,
            0xaa1003e1, 0xf81e83a1, 0xf81e03a3, 0xf81d83a5, 0xf9570f60, 0x97fc6ec9, 0xf85e83a1, 0x94000039,
            0xaa0003e1, 0xf81d03a1, 0x97fc6e35, 0xf81f03a0, 0xf9403f41, 0xf9633421, 0x6b16003f, 0x540001c1,
            0xf9403f40, 0xf9510c00, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97cf362, 0x94090740, 0x91402770,
            0xf947a210, 0xf90001f0, 0xf9402b64, 0x97ba80e2, 0xaa0003e1, 0xf85e83a0, 0xd28026f1, 0xb8716822,
            0x8b1c8042, 0xf81e03a2, 0xf85ff001, 0xd34c7c21, 0xf122ec3f, 0x54000221, 0xf9403f40, 0xf9682000,
            0x6b16001f, 0x540001a1, 0xf9403f40, 0xf9510c00, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97cf362,
            0x94090726, 0x91402770, 0xf946ce10, 0xf90001f0, 0xf9402b64, 0x97ba80c8, 0xf85f03a1, 0x910082d0,
            0x6b10003f, 0x540000a1, 0xf85e03a1, 0x36200061, 0x910082c0, 0x14000002, 0x9100c2c0,
        ],
        // hide-delete
        &[
            0xf11f403f, 0x54000140, 0xf85f03a1, 0x36200101, 0xf85e03a1, 0x372000c1, 0xf85e83a1, 0x36200081,
            0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fc69d9, 0xa9bf79fd,
        ],
    ];

    // 真实桌面 libapp.so 1383 样本窗口（7 个独立快捷菜单模板对应地址，测试内嵌常量）。
    const HIDE_WINDOWS_1383: [&[u32]; 7] = [
        // hide-appdetails
        &[
            0x9a911201, 0xaa0103e2, 0x14000002, 0x9100c2c2, 0xf85e83a1, 0xf840f023, 0xb4000063, 0x9100c2c1,
            0x14000002, 0x910082c1, 0x37200062, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fc5b8b, 0x9100c2c0,
            0x17fc5b89,
        ],
        // hide-uninstall
        &[
            0xaa0103e2, 0xf85f03a1, 0xd28026f1, 0xb8716843, 0x8b1c8063, 0x37200081, 0xd27c0061, 0xaa0103e0,
            0x14000002, 0x9100c2c0, 0x17fc5b26, 0xa9bf79fd, 0xaa0f03fd, 0xd10401ef,
        ],
        // hide-smallwindow
        &[
            0xf9452421, 0xf81d83a0, 0x94094e52, 0xf85d83a1, 0xaa0003e2, 0xf9403b64, 0x97b9ec0f, 0x910082c0,
            0x17fc5e09, 0xf85f03a1, 0xf85e83a2, 0xf85e03a3, 0x94000002, 0x17fc5e04, 0xa9bf79fd,
        ],
        // hide-multismallwindow
        &[
            0xf85e03a1, 0xaa0003e2, 0xf9403b64, 0x97b9ef39, 0xf85f03a1, 0x37200061, 0x910082c0, 0x14000002,
            0xf85e83a0, 0x17fc612f, 0x94095688, 0xa9bf79fd,
        ],
        // hide-appiconsize
        &[
            0x910082d0, 0x6b10003f, 0x54000141, 0xf85f03a1, 0x36200101, 0xf85d03a1, 0xf85d83a2, 0x6b01005f,
            0x54000080, 0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fc5cdc, 0xa9bf79fd,
        ],
        // hide-edit
        &[
            0x17fc5a9c, 0xa9bf79fd, 0xaa0f03fd, 0xd100e1ef, 0xf81f83b6, 0xf81f03a1, 0xaa0203f0, 0xaa0103e2,
            0xaa1003e1, 0xf81e83a1, 0xf81e03a3, 0xf81d83a5, 0xf9570f60, 0x97fc5b4c, 0xf85e83a1, 0x94000039,
            0xaa0003e1, 0xf81d03a1, 0x97fc5ab8, 0xf81f03a0, 0xf9403f41, 0xf963bc21, 0x6b16003f, 0x540001c1,
            0xf9403f40, 0xf9528000, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97cf762, 0x94094646, 0x91402b70,
            0xf940de10, 0xf90001f0, 0xf9402b64, 0x97b8e0d6, 0xaa0003e1, 0xf85e83a0, 0xd28026f1, 0xb8716822,
            0x8b1c8042, 0xf81e03a2, 0xf85ff001, 0xd34c7c21, 0xf123403f, 0x54000221, 0xf9403f40, 0xf968ec00,
            0x6b16001f, 0x540001a1, 0xf9403f40, 0xf9528000, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97cf762,
            0x9409462c, 0x91402b70, 0xf9400a10, 0xf90001f0, 0xf9402b64, 0x97b8e0bc, 0xf85f03a1, 0x910082d0,
            0x6b10003f, 0x540000a1, 0xf85e03a1, 0x36200061, 0x910082c0, 0x14000002, 0x9100c2c0,
        ],
        // hide-delete
        &[
            0xf11f403f, 0x54000140, 0xf85f03a1, 0x36200101, 0xf85e03a1, 0x372000c1, 0xf85e83a1, 0x36200081,
            0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fc57b8, 0xa9bf79fd,
        ],
    ];

    // 真实桌面 libapp.so 1675 样本窗口（7 个独立快捷菜单模板对应地址，测试内嵌常量）。
    const HIDE_WINDOWS_1675: [&[u32]; 7] = [
        // hide-appdetails
        &[
            0x9a911201, 0xaa0103e2, 0x14000002, 0x9100c2c2, 0xf85e83a1, 0xf840f023, 0xb4000063, 0x9100c2c1,
            0x14000002, 0x910082c1, 0x37200062, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fa086d, 0x9100c2c0,
            0x17fa086b,
        ],
        // hide-uninstall
        &[
            0xaa0103e2, 0xf85f03a1, 0xd28026f1, 0xb8716843, 0x8b1c8063, 0x37200081, 0xd27c0061, 0xaa0103e0,
            0x14000002, 0x9100c2c0, 0x17fa0808, 0xa9bf79fd, 0xaa0f03fd, 0xd10401ef,
        ],
        // hide-smallwindow
        &[
            0xf9452821, 0xf81d83a0, 0x940714d3, 0xf85d83a1, 0xaa0003e2, 0xf9403b64, 0x97affd1e, 0x910082c0,
            0x17fa0aeb, 0xf85f03a1, 0xf85e83a2, 0xf85e03a3, 0x94000002, 0x17fa0ae6, 0xa9bf79fd,
        ],
        // hide-multismallwindow
        &[
            0xf85e03a1, 0xaa0003e2, 0xf9403b64, 0x97b00030, 0xf85f03a1, 0x37200061, 0x910082c0, 0x14000002,
            0xf85e83a0, 0x17fa0df9, 0x94071cf1, 0xa9bf79fd,
        ],
        // hide-appiconsize
        &[
            0x910082d0, 0x6b10003f, 0x54000141, 0xf85f03a1, 0x36200101, 0xf85d03a1, 0xf85d83a2, 0x6b01005f,
            0x54000080, 0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fa09be, 0xa9bf79fd,
        ],
        // hide-edit
        &[
            0x17fa077e, 0xa9bf79fd, 0xaa0f03fd, 0xd100e1ef, 0xf81f83b6, 0xf81f03a1, 0xaa0203f0, 0xaa0103e2,
            0xaa1003e1, 0xf81e83a1, 0xf81e03a3, 0xf81d83a5, 0xf9598f60, 0x97fa082e, 0xf85e83a1, 0x94000039,
            0xaa0003e1, 0xf81d03a1, 0x97fa079a, 0xf81f03a0, 0xf9403f41, 0xf9640021, 0x6b16003f, 0x540001c1,
            0xf9403f40, 0xf9529400, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97d8f62, 0x94070cc7, 0x91402b70,
            0xf9419210, 0xf90001f0, 0xf9402b64, 0x97ba81eb, 0xaa0003e1, 0xf85e83a0, 0xd28026f1, 0xb8716822,
            0x8b1c8042, 0xf81e03a2, 0xf85ff001, 0xd34c7c21, 0xf121883f, 0x54000221, 0xf9403f40, 0xf9694000,
            0x6b16001f, 0x540001a1, 0xf9403f40, 0xf9529400, 0xf9402370, 0x6b10001f, 0x54000061, 0xf97d8f62,
            0x94070cad, 0x91402b70, 0xf940be10, 0xf90001f0, 0xf9402b64, 0x97ba81d1, 0xf85f03a1, 0x910082d0,
            0x6b10003f, 0x540000a1, 0xf85e03a1, 0x36200061, 0x910082c0, 0x14000002, 0x9100c2c0,
        ],
        // hide-delete
        &[
            0xf11f403f, 0x54000140, 0xf85f03a1, 0x36200101, 0xf85e03a1, 0x372000c1, 0xf85e83a1, 0x36200081,
            0xd27c0061, 0xaa0103e0, 0x14000002, 0x9100c2c0, 0x17fa049a, 0xa9bf79fd,
        ],
    ];

    const DRAWER_TOP_1675_WORDS: [u32; 21] = [
        0xaa0103e0, 0xaa0203e1, 0xf81f83a2, 0x940f7258, 0x362000a0, 0x6e201c00, 0xaa1d03ef, 0xa8c179fd,
        0xd65f03c0, 0xf85f83a0, 0xd2802371, 0xb8716801, 0x8b1c8021, 0xf9402370, 0x6b10003f, 0x540004a0,
        0x372000a1, 0x6e201c00, 0xaa1d03ef, 0xa8c179fd, 0xd65f03c0,
    ];

    const DRAWER_EARLY_1675_WORDS: [u32; 22] = [
        0xaa0203e0, 0xf81f03a2, 0xaa0103e2, 0xf81f83a1, 0xaa0303e1, 0x4ea01c01, 0xf81e83a3, 0xfc1a03a0,
        0xd2800021, 0x94206167, 0xaa0003e2, 0xf85e83a0, 0xf81e03a2, 0xb800f040, 0xd2802371, 0xb8716801,
        0x8b1c8021, 0xf9402370, 0x6b10003f, 0x54003760, 0x36200141, 0xaa0003e1,
    ];

    const DOCK_MIGRATE_1675_WORDS: [u32; 19] = [
        0xa8c179fd, 0xd65f03c0, 0xf85f83a0, 0xb842b001, 0x8b1c8021, 0xb840b022, 0x93417c43, 0xf100147f,
        0x540000ac, 0xaa1603e0, 0xaa1d03ef, 0xa8c179fd, 0xd65f03c0, 0xd28000a2, 0xf9403b64, 0x94131108,
        0xaa0003e1, 0xf9432b64, 0x941a8062,
    ];

    const DRAWER_CONFIG_1675_WORDS: [u32; 9] = [
        0xf85f83a0, 0xfc1983a0, 0xb8417001, 0x8b1c8021, 0xb840b022, 0x8b1c8042, 0x372000a2, 0xb8407022,
        0x8b1c8042,
    ];

    const DRAWER_THIRD_1675_WORDS: [u32; 6] = [
        0xd27c0020, 0xf85f03a1, 0xf81f83a0, 0x97cf6ba3, 0xf81f03a0, 0x94152219,
    ];

    const DOCK_FIXED_NEW_1675_WORDS: [u32; 22] = [
        0xa9bf79fd, 0xaa0f03fd, 0x94450e2e, 0x372000a0, 0xd28001a0, 0xaa1d03ef, 0xa8c179fd, 0xd65f03c0,
        0x94000019, 0x91402770, 0xf9444a10, 0x6b10001f, 0x54000161, 0x97ffe0bf, 0xf27c001f, 0x9a9f07e1,
        0xd1000421, 0x927df021, 0x91004821, 0x93417c20, 0xaa1d03ef, 0xa8c179fd,
    ];

    const HIDE_SAMPLE_TAGS: [(&str, [&[u32]; 7]); 4] = [
        ("308", HIDE_WINDOWS_308),
        ("1029", HIDE_WINDOWS_1029),
        ("1383", HIDE_WINDOWS_1383),
        ("1675", HIDE_WINDOWS_1675),
    ];

    const HIDE_FEATURE_TEMPLATES: [(usize, usize); 7] = [
        (HOME_FEATURE_HIDE_APP_DETAILS, HOME_AOT_HIDE_APP_DETAILS_TEMPLATE_INDEX),
        (HOME_FEATURE_HIDE_UNINSTALL, HOME_AOT_HIDE_UNINSTALL_TEMPLATE_INDEX),
        (HOME_FEATURE_HIDE_SMALL_WINDOW, HOME_AOT_HIDE_SMALL_WINDOW_TEMPLATE_INDEX),
        (HOME_FEATURE_HIDE_SPLIT_SCREEN, HOME_AOT_HIDE_SPLIT_SCREEN_TEMPLATE_INDEX),
        (HOME_FEATURE_HIDE_ICON_SIZE, HOME_AOT_HIDE_ICON_SIZE_TEMPLATE_INDEX),
        (HOME_FEATURE_HIDE_EDIT, HOME_AOT_HIDE_EDIT_TEMPLATE_INDEX),
        (HOME_FEATURE_HIDE_DELETE, HOME_AOT_HIDE_DELETE_TEMPLATE_INDEX),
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
        assert_eq!(AOT_SIGNATURES.len(), 27);
        assert_eq!(HOME_AOT_WORLD_TEMPLATE_INDEX, 0);
        assert_eq!(HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX, 1);
        assert_eq!(HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX, 2);
        assert_eq!(HOME_AOT_DRAWER_THIRD_TEMPLATE_INDEX, 3);
        assert_eq!(HOME_AOT_DRAWER_CONFIG_TEMPLATE_INDEX, 4);
        assert_eq!(HOME_AOT_REPORT_TEMPLATE_INDEX, 5);
        assert_eq!(HOME_AOT_SHARE_TEMPLATE_INDEX, 6);
        assert_eq!(HOME_AOT_SHORTCUT_BG_TEMPLATE_INDEX, 7);
        assert_eq!(HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX, 8);
        assert_eq!(HOME_AOT_DOCK_FIXED_OLD_TEMPLATE_INDEX, 9);
        assert_eq!(HOME_AOT_DOCK_MIGRATE_TEMPLATE_INDEX, 10);
        assert_eq!(HOME_AOT_DOCK_RECENT_NEW_TEMPLATE_INDEX, 11);
        assert_eq!(HOME_AOT_DOCK_RECENT_OLD_TEMPLATE_INDEX, 12);
        assert_eq!(HOME_AOT_SHARE_ONITEM_TEMPLATE_INDEX, 13);
        assert_eq!(HOME_AOT_SHORTCUT_BACKDROP_TEMPLATE_INDEX, 14);
        assert_eq!(HOME_AOT_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_INDEX, 15);
        assert_eq!(HOME_AOT_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_INDEX, 16);
        assert_eq!(HOME_AOT_HIDE_APP_DETAILS_TEMPLATE_INDEX, 17);
        assert_eq!(HOME_AOT_HIDE_UNINSTALL_TEMPLATE_INDEX, 18);
        assert_eq!(HOME_AOT_HIDE_SMALL_WINDOW_TEMPLATE_INDEX, 19);
        assert_eq!(HOME_AOT_HIDE_SPLIT_SCREEN_TEMPLATE_INDEX, 20);
        assert_eq!(HOME_AOT_HIDE_ICON_SIZE_TEMPLATE_INDEX, 21);
        assert_eq!(HOME_AOT_HIDE_EDIT_TEMPLATE_INDEX, 22);
        assert_eq!(HOME_AOT_HIDE_DELETE_TEMPLATE_INDEX, 23);
        assert_eq!(HOME_AOT_DRAWER_TOP_1675_TEMPLATE_INDEX, 24);
        assert_eq!(HOME_AOT_DRAWER_EARLY_1675_TEMPLATE_INDEX, 25);
        assert_eq!(HOME_AOT_DOCK_MIGRATE_1675_TEMPLATE_INDEX, 26);
        assert!(HOME_FEATURE_MAX_PATCHES >= 40);
        assert_eq!(HOME_FEATURE_MAX_SITES, 4);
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
        assert_eq!(HOME_FEATURE_COUNT, 14);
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
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER].alternatives,
            &[HOME_DRAWER_1675_SITES.as_slice()]
        );
        assert_eq!(
            HOME_DRAWER_1675_SITES,
            [
                HOME_AOT_DRAWER_TOP_1675_TEMPLATE_INDEX,
                HOME_AOT_DRAWER_EARLY_1675_TEMPLATE_INDEX,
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
        assert_eq!(HOME_FEATURE_SPECS[HOME_FEATURE_SHARE].name, "share_app");
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_SHARE].config_key,
            HOME_CONFIG_SHARE_KEY
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_SHARE].sites,
            &[
                HOME_AOT_SHARE_TEMPLATE_INDEX,
                HOME_AOT_SHARE_ONITEM_TEMPLATE_INDEX,
            ]
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_SHORTCUT_GLASS].name,
            "shortcut_glass"
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_SHORTCUT_GLASS].config_key,
            HOME_CONFIG_SHORTCUT_GLASS_KEY
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_SHORTCUT_GLASS].sites,
            &[
                HOME_AOT_SHORTCUT_BG_TEMPLATE_INDEX,
                HOME_AOT_SHORTCUT_BACKDROP_TEMPLATE_INDEX,
                HOME_AOT_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_INDEX,
                HOME_AOT_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_INDEX,
            ]
        );
        assert_eq!(HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED].name, "dock_fixed_apps");
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED].config_key,
            HOME_CONFIG_DOCK_FIXED_KEY
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED].sites,
            &HOME_DOCK_FIXED_NEW_SITES
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED].alternatives,
            &[
                HOME_DOCK_FIXED_OLD_SITES.as_slice(),
                HOME_DOCK_FIXED_1675_SITES.as_slice(),
            ]
        );
        assert_eq!(
            HOME_DOCK_FIXED_1675_SITES,
            [
                HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX,
                HOME_AOT_DOCK_MIGRATE_1675_TEMPLATE_INDEX,
            ]
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_RECENTS].name,
            "dock_recent_apps"
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_RECENTS].config_key,
            HOME_CONFIG_DOCK_RECENTS_KEY
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_RECENTS].sites,
            &HOME_DOCK_RECENT_NEW_SITES
        );
        assert_eq!(
            HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_RECENTS].alternatives,
            &[HOME_DOCK_RECENT_OLD_SITES.as_slice()]
        );
        let hide_features = [
            (
                HOME_FEATURE_HIDE_APP_DETAILS,
                "hide_app_details",
                HOME_CONFIG_HIDE_APP_DETAILS_KEY,
                HOME_AOT_HIDE_APP_DETAILS_TEMPLATE_INDEX,
                "home-hide-app-details-template",
                68,
                1,
            ),
            (
                HOME_FEATURE_HIDE_UNINSTALL,
                "hide_uninstall",
                HOME_CONFIG_HIDE_UNINSTALL_KEY,
                HOME_AOT_HIDE_UNINSTALL_TEMPLATE_INDEX,
                "home-hide-uninstall-template",
                56,
                1,
            ),
            (
                HOME_FEATURE_HIDE_SMALL_WINDOW,
                "hide_small_window",
                HOME_CONFIG_HIDE_SMALL_WINDOW_KEY,
                HOME_AOT_HIDE_SMALL_WINDOW_TEMPLATE_INDEX,
                "home-hide-small-window-template",
                60,
                2,
            ),
            (
                HOME_FEATURE_HIDE_SPLIT_SCREEN,
                "hide_split_screen",
                HOME_CONFIG_HIDE_SPLIT_SCREEN_KEY,
                HOME_AOT_HIDE_SPLIT_SCREEN_TEMPLATE_INDEX,
                "home-hide-split-screen-template",
                48,
                2,
            ),
            (
                HOME_FEATURE_HIDE_ICON_SIZE,
                "hide_icon_size",
                HOME_CONFIG_HIDE_ICON_SIZE_KEY,
                HOME_AOT_HIDE_ICON_SIZE_TEMPLATE_INDEX,
                "home-hide-icon-size-template",
                60,
                1,
            ),
            (
                HOME_FEATURE_HIDE_EDIT,
                "hide_edit",
                HOME_CONFIG_HIDE_EDIT_KEY,
                HOME_AOT_HIDE_EDIT_TEMPLATE_INDEX,
                "home-hide-edit-template",
                284,
                1,
            ),
            (
                HOME_FEATURE_HIDE_DELETE,
                "hide_delete",
                HOME_CONFIG_HIDE_DELETE_KEY,
                HOME_AOT_HIDE_DELETE_TEMPLATE_INDEX,
                "home-hide-delete-template",
                56,
                1,
            ),
        ];
        for (feature, name, key, template_index, template_name, bytes_len, patch_count) in
            hide_features
        {
            let spec = &HOME_FEATURE_SPECS[feature];
            assert_eq!(spec.name, name);
            assert_eq!(spec.config_key, key);
            assert_eq!(spec.sites, &[template_index]);
            assert!(spec.alternatives.is_empty());
            let sig = &AOT_SIGNATURES[template_index];
            assert_eq!(sig.name, template_name);
            assert_eq!(sig.bytes.len(), bytes_len);
            assert_eq!(sig.patches.len(), patch_count);
            assert!(!sig.validation_only);
            assert!(validate_signature(sig).is_ok());
        }
        for feature in &HOME_FEATURE_SPECS {
            assert!(!feature.sites.is_empty());
            assert!(feature.sites.len() <= HOME_FEATURE_MAX_SITES);
            for &idx in feature.sites {
                let sig = &AOT_SIGNATURES[idx];
                assert_eq!(sig.module, HOME_APP_LIB);
                assert!(validate_signature(sig).is_ok());
            }
            for alt in feature.alternatives {
                assert_eq!(alt.len(), feature.sites.len());
                assert!(!alt.is_empty());
                for &idx in *alt {
                    let sig = &AOT_SIGNATURES[idx];
                    assert_eq!(sig.module, HOME_APP_LIB);
                    assert!(validate_signature(sig).is_ok());
                }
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
                ..HomeNativeConfig::default()
            }))
        );
        assert_eq!(
            parse_home_native_config_entry("home_hide_recents_world_circulate=0\n"),
            Ok(Some(HomeNativeConfig {
                enabled: false,
                show_drawer_titles: false,
                hide_report: false,
                updated_at: 0,
                ..HomeNativeConfig::default()
            }))
        );
        assert_eq!(
            parse_home_native_config_entry("home_show_drawer_titles_in_no_word=1\n"),
            Ok(Some(HomeNativeConfig {
                enabled: false,
                show_drawer_titles: true,
                hide_report: false,
                updated_at: 0,
                ..HomeNativeConfig::default()
            }))
        );
        assert_eq!(
            parse_home_native_config_entry("home_title_hide_report_text=1\n"),
            Ok(Some(HomeNativeConfig {
                enabled: false,
                show_drawer_titles: false,
                hide_report: true,
                updated_at: 0,
                ..HomeNativeConfig::default()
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
                ..HomeNativeConfig::default()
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

    #[test]
    fn home_feature_repair_budgets_are_independent() {
        let mut budgets = [HomeRepairBudget::new(); HOME_FEATURE_COUNT];
        for budget in &mut budgets {
            budget.advance_tick();
        }
        budgets[HOME_FEATURE_SHARE].record_failure();
        assert!(!budgets[HOME_FEATURE_SHARE].allows_write());
        assert!(budgets[HOME_FEATURE_SHORTCUT_GLASS].allows_write());
        assert!(budgets[HOME_FEATURE_DOCK_FIXED].allows_write());

        budgets[HOME_FEATURE_SHORTCUT_GLASS].record_repair();
        assert!(!budgets[HOME_FEATURE_SHORTCUT_GLASS].allows_write());
        assert!(budgets[HOME_FEATURE_DOCK_FIXED].allows_write());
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
    static SCAN_STRUCT_UNSCALED_LDUR_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0xfc1a_03a0,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0x6b10_009f,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_UNSCALED_STUR_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0xf81e_03a0,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0x6b10_009f,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_UNSCALED_NOT_LDUR_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0xaa01_03e0,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0x6b10_009f,
        derive: PatchDerive::Fixed,
    }];
    static SCAN_STRUCT_UNSCALED_SAME_MASKED_PATCHES: &[AotPatch] = &[AotPatch {
        offset: 0,
        expected: 0xfc1a_03a0,
        expected_mask: A64_UNSCALED_OFFSET_STRUCT_MASK,
        replacement: 0xfc1a_13a0,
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
                SCAN_STRUCT_UNSCALED_LDUR_PATCHES
            )),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_UNSCALED_STUR_PATCHES
            )),
            Ok(())
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_UNSCALED_NOT_LDUR_PATCHES
            )),
            Err("structural patch expected must be unscaled LDUR/STUR")
        );
        assert_eq!(
            validate_signature(&test_sig(
                SCAN_A_BYTES,
                SCAN_A_MASK,
                SCAN_STRUCT_UNSCALED_SAME_MASKED_PATCHES
            )),
            Err("patch replacement equals expected")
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
            restore_home_feature_locked(HOME_FEATURE_WORLD, HomeScan::default()),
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
                FeatureChoice::One {
                    sites: world.sites.to_vec(),
                    hits: vec![hit]
                }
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
                    sites: drawer.sites.to_vec(),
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
            FeatureChoice::One {
                sites: report.sites.to_vec(),
                hits: vec![hit]
            }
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
            alternatives: &[],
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
            alternatives: &[],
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
                        ..HomeNativeConfig::default()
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
                        ..HomeNativeConfig::default()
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
    fn new_home_templates_define_exact_patch_contracts() {
        let cases: [(usize, usize, &[(usize, u32, u32, u32)]); 7] = [
            (
                HOME_AOT_SHARE_TEMPLATE_INDEX,
                168,
                &[(160, 0x9100_c2c0, PATCH_MASK_EXACT, 0x9100_82c0)],
            ),
            (
                HOME_AOT_SHORTCUT_BG_TEMPLATE_INDEX,
                120,
                &[(72, 0x9400_0000, A64_BL_STRUCT_MASK, 0x9100_c2c0)],
            ),
            (
                HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX,
                88,
                &[(52, 0x9400_0000, A64_BL_STRUCT_MASK, 0x9100_c2c0)],
            ),
            (
                HOME_AOT_DOCK_FIXED_OLD_TEMPLATE_INDEX,
                56,
                &[(32, 0xd280_00a0, PATCH_MASK_EXACT, 0xd280_0120)],
            ),
            (
                HOME_AOT_DOCK_MIGRATE_TEMPLATE_INDEX,
                80,
                &[
                    (28, 0xf100_147f, PATCH_MASK_EXACT, 0xf100_247f),
                    (56, 0xd280_00a2, PATCH_MASK_EXACT, 0xd280_0122),
                ],
            ),
            (
                HOME_AOT_DOCK_RECENT_NEW_TEMPLATE_INDEX,
                80,
                &[
                    (56, 0x9400_0000, A64_BL_STRUCT_MASK, 0x9100_c2c0),
                    (64, 0xd280_0060, PATCH_MASK_EXACT, 0xd280_00a0),
                ],
            ),
            (
                HOME_AOT_DOCK_RECENT_OLD_TEMPLATE_INDEX,
                88,
                &[
                    (60, 0x9400_0000, A64_BL_STRUCT_MASK, 0x9100_c2c0),
                    (68, 0xd280_0060, PATCH_MASK_EXACT, 0xd280_00a0),
                ],
            ),
        ];
        for (index, expected_len, expected_patches) in cases {
            let sig = &AOT_SIGNATURES[index];
            assert!(sig.name.contains("template"));
            assert_eq!(sig.bytes.len(), expected_len);
            assert_eq!(sig.mask.len(), expected_len);
            assert_eq!(sig.patches.len(), expected_patches.len());
            let template = words_of(sig.bytes);
            for (patch, expected) in sig.patches.iter().zip(expected_patches.iter()) {
                assert_eq!(patch.offset, expected.0);
                assert_eq!(patch.expected, expected.1);
                assert_eq!(patch.expected_mask, expected.2);
                assert_eq!(patch.replacement, expected.3);
                assert_eq!(patch.derive, PatchDerive::Fixed);
                let word = template[patch.offset / 4];
                assert!(patch_word_matches(patch, word));
                assert_ne!(word, patch.replacement);
            }
            assert!(template_matches_words(sig, &template));
        }
    }

    #[test]
    fn new_home_templates_apply_and_restore_original_words() {
        let cases = [
            (
                HOME_SHARE_SITES[0],
                160usize,
                0x9100_82c0,
            ),
            (
                HOME_SHORTCUT_GLASS_SITES[0],
                72usize,
                0x9100_c2c0,
            ),
            (
                HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX,
                52usize,
                0x9100_c2c0,
            ),
            (
                HOME_AOT_DOCK_FIXED_OLD_TEMPLATE_INDEX,
                32usize,
                0xd280_0120,
            ),
            (
                HOME_AOT_DOCK_RECENT_NEW_TEMPLATE_INDEX,
                56usize,
                0x9100_c2c0,
            ),
            (
                HOME_AOT_DOCK_RECENT_OLD_TEMPLATE_INDEX,
                60usize,
                0x9100_c2c0,
            ),
        ];
        for (index, patch_offset, replacement) in cases {
            let sig = &AOT_SIGNATURES[index];
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let words = words_of(sig.bytes);
            stamp_words(base + 0x100, &words);
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            let sites = vec![template_site(sig, base + 0x100)];
            let patches = apply_template_sites(sig.name, &sites, base, 8192, &backend)
                .expect("new template apply should succeed");
            assert_eq!(read_word(base + 0x100 + patch_offset), replacement);
            assert!(rewrite_concrete_patches(
                sig.name,
                &patches,
                1,
                base,
                8192,
                &backend,
                false
            ));
            assert_eq!(
                read_word(base + 0x100 + patch_offset),
                words[patch_offset / 4]
            );
        }
    }

    #[test]
    fn extended_home_templates_define_exact_patch_contracts() {
        let onitem = &AOT_SIGNATURES[HOME_AOT_SHARE_ONITEM_TEMPLATE_INDEX];
        assert_eq!(onitem.name, "home-share-onitem-template");
        assert!(!onitem.validation_only);
        assert_eq!(onitem.bytes.len(), 0xb8);
        assert_eq!(onitem.mask.len(), 0xb8);
        assert_eq!(onitem.mask[4..8], [0xff, 0x0f, 0xe0, 0xff]);
        assert_eq!(onitem.mask[80..88], [0xff, 0x03, 0xc0, 0xff, 0xff, 0x03, 0xc0, 0xff]);
        assert_eq!(onitem.patches.len(), 3);
        assert_eq!(
            onitem.patches[0],
            AotPatch {
                offset: 0x10,
                expected: 0x3720_00a0,
                expected_mask: PATCH_MASK_EXACT,
                replacement: 0x1400_0000,
                derive: PatchDerive::BranchToOffset { target_offset: 0x24 },
            }
        );
        assert_eq!(
            onitem.patches[1],
            AotPatch {
                offset: 0x48,
                expected: 0x5400_0220,
                expected_mask: PATCH_MASK_EXACT,
                replacement: 0x1400_0000,
                derive: PatchDerive::BranchToOffset { target_offset: 0x50 },
            }
        );
        assert_eq!(
            onitem.patches[2],
            AotPatch {
                offset: 0xb4,
                expected: 0x3720_02a0,
                expected_mask: PATCH_MASK_EXACT,
                replacement: A64_NOP,
                derive: PatchDerive::Fixed,
            }
        );
        let onitem_words = words_of(onitem.bytes);
        assert!(template_matches_words(onitem, &onitem_words));
        assert_eq!(
            patch_replacement_with_source(&onitem.patches[0], onitem_words[4], None),
            Some(0x1400_0005)
        );

        let backdrop = &AOT_SIGNATURES[HOME_AOT_SHORTCUT_BACKDROP_TEMPLATE_INDEX];
        assert_eq!(backdrop.name, "home-shortcut-backdrop-template");
        assert!(!backdrop.validation_only);
        assert_eq!(backdrop.bytes.len(), 100);
        assert_eq!(backdrop.patches.len(), 1);
        assert_eq!(backdrop.patches[0].offset, 20);
        let mut words = words_of(backdrop.bytes);
        assert_eq!(words[5], 0x9100_c2c0);
        assert_eq!(words[6], 0xb804_f020);
        assert_eq!(patch_replacement_with_source(&backdrop.patches[0], words[5], None),
                   Some(0x9100_82c0));
        assert!(template_matches_words(backdrop, &words));
        words[15] ^= 0x400;
        assert!(template_matches_words(backdrop, &words));
        words[20] ^= 0x20;
        assert!(!template_matches_words(backdrop, &words));

        let backdrop_material = &AOT_SIGNATURES[HOME_AOT_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_INDEX];
        assert_eq!(backdrop_material.name, "home-shortcut-backdrop-material-template");
        assert!(!backdrop_material.validation_only);
        assert_eq!(backdrop_material.bytes.len(), 68);
        assert_eq!(backdrop_material.mask.len(), 68);
        assert_eq!(backdrop_material.mask[52..56], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(backdrop_material.patches.len(), 1);
        assert_eq!(
            backdrop_material.patches[0],
            AotPatch {
                offset: 0x10,
                expected: 0x3620_0080,
                expected_mask: PATCH_MASK_EXACT,
                replacement: 0x1400_0000,
                derive: PatchDerive::BranchToOffset { target_offset: 0x20 },
            }
        );
        let backdrop_material_words = words_of(backdrop_material.bytes);
        assert!(template_matches_words(backdrop_material, &backdrop_material_words));
        assert_eq!(
            patch_replacement_with_source(
                &backdrop_material.patches[0],
                backdrop_material_words[4],
                None,
            ),
            Some(0x1400_0004)
        );

        let material_effective =
            &AOT_SIGNATURES[HOME_AOT_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_INDEX];
        assert_eq!(material_effective.name, "home-shortcut-material-effective-template");
        assert!(!material_effective.validation_only);
        assert_eq!(material_effective.bytes.len(), 100);
        assert_eq!(material_effective.mask.len(), 100);
        assert_eq!(material_effective.mask[24..28], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(material_effective.mask[76..80], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(material_effective.patches.len(), 4);
        assert_eq!(
            material_effective.patches,
            &[
                AotPatch {
                    offset: 0x40,
                    expected: 0x3720_00a0,
                    expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
                    replacement: A64_NOP,
                    derive: PatchDerive::Fixed,
                },
                AotPatch {
                    offset: 0x48,
                    expected: 0x3720_0060,
                    expected_mask: A64_TBZ_TBNZ_STRUCT_MASK,
                    replacement: A64_NOP,
                    derive: PatchDerive::Fixed,
                },
                AotPatch {
                    offset: 0x4c,
                    expected: 0x9400_0000,
                    expected_mask: A64_BL_STRUCT_MASK,
                    replacement: 0x9100_82c0,
                    derive: PatchDerive::Fixed,
                },
                AotPatch {
                    offset: 0x54,
                    expected: 0x9100_c2c0,
                    expected_mask: PATCH_MASK_EXACT,
                    replacement: 0x9100_82c0,
                    derive: PatchDerive::Fixed,
                },
            ]
        );
        let material_effective_words = words_of(material_effective.bytes);
        assert!(template_matches_words(material_effective, &material_effective_words));
        assert_eq!(
            patch_replacement_with_source(
                &material_effective.patches[0],
                material_effective_words[16],
                None,
            ),
            Some(A64_NOP)
        );
        assert_eq!(
            patch_replacement_with_source(
                &material_effective.patches[2],
                material_effective_words[19],
                None,
            ),
            Some(0x9100_82c0)
        );
        let mut altered = material_effective_words.clone();
        altered[19] = 0x9400_0004;
        assert_eq!(
            patch_replacement_with_source(&material_effective.patches[2], altered[19], None),
            Some(0x9100_82c0)
        );
        altered[10] ^= 0x20;
        assert!(!template_matches_words(material_effective, &altered));
    }

    #[test]
    fn extended_home_templates_apply_and_restore_original_words() {
        let cases: &[(usize, &[(usize, u32)])] = &[
            (
                HOME_AOT_SHARE_ONITEM_TEMPLATE_INDEX,
                &[
                    (0x10, 0x1400_0005),
                    (0x48, 0x1400_0002),
                    (0xb4, A64_NOP),
                ],
            ),
            (
                HOME_AOT_SHORTCUT_BACKDROP_TEMPLATE_INDEX,
                &[(20, 0x9100_82c0)],
            ),
            (
                HOME_AOT_SHORTCUT_BACKDROP_MATERIAL_TEMPLATE_INDEX,
                &[(0x10, 0x1400_0004)],
            ),
            (
                HOME_AOT_SHORTCUT_MATERIAL_EFFECTIVE_TEMPLATE_INDEX,
                &[
                    (0x40, A64_NOP),
                    (0x48, A64_NOP),
                    (0x4c, 0x9100_82c0),
                    (0x54, 0x9100_82c0),
                ],
            ),
        ];
        for &(index, expected) in cases {
            let sig = &AOT_SIGNATURES[index];
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let words = words_of(sig.bytes);
            stamp_words(base + 0x100, &words);
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            let sites = vec![template_site(sig, base + 0x100)];
            let patches = apply_template_sites(sig.name, &sites, base, 8192, &backend)
                .expect("extended template apply should succeed");
            for &(offset, replacement) in expected {
                assert_eq!(read_word(base + 0x100 + offset), replacement);
            }
            assert!(rewrite_concrete_patches(
                sig.name,
                &patches,
                1,
                base,
                8192,
                &backend,
                false
            ));
            for &(offset, _) in expected {
                assert_eq!(read_word(base + 0x100 + offset), words[offset / 4]);
            }
        }
    }

    #[test]
    fn dock_variants_select_single_complete_layout_and_reject_ambiguity() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let new_hit = base + 0x100;
        let old_hit = base + 0x500;
        let migrate_hit = base + 0x900;
        stamp_words(new_hit, &words_of(HOME_DOCK_FIXED_NEW_TEMPLATE_BYTES));
        stamp_words(old_hit, &words_of(HOME_DOCK_FIXED_OLD_TEMPLATE_BYTES));
        stamp_words(migrate_hit, &words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES));
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let fixed = &HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED];
        let clear = |hit: usize, index: usize| {
            let count = AOT_SIGNATURES[index].bytes.len() / 4;
            for word in 0..count {
                write_word(hit + word * 4, 0);
            }
        };

        // 新版布局：主布局完整命中、旧版布局部分命中（共享迁移站点），选择主布局。
        clear(old_hit, HOME_AOT_DOCK_FIXED_OLD_TEMPLATE_INDEX);
        let choice = select_unique_feature_sites(fixed, AOT_SIGNATURES, base, 8192, &backend);
        match choice {
            FeatureChoice::One { sites, hits } => {
                assert_eq!(sites, HOME_DOCK_FIXED_NEW_SITES.to_vec());
                assert_eq!(hits, vec![new_hit, migrate_hit]);
            }
            other => panic!("expected new layout selection, got {other:?}"),
        }

        // 新版与旧版布局同时完整命中：跨布局歧义必须拒绝。
        stamp_words(old_hit, &words_of(HOME_DOCK_FIXED_OLD_TEMPLATE_BYTES));
        assert_eq!(
            select_unique_feature_sites(fixed, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );

        // 移除新版布局后只命中旧版完整布局（共同迁移站点导致主布局部分命中）。
        clear(new_hit, HOME_AOT_DOCK_FIXED_NEW_TEMPLATE_INDEX);
        match select_unique_feature_sites(fixed, AOT_SIGNATURES, base, 8192, &backend) {
            FeatureChoice::One { sites, hits } => {
                assert_eq!(sites, HOME_DOCK_FIXED_OLD_SITES.to_vec());
                assert_eq!(hits, vec![old_hit, migrate_hit]);
            }
            other => panic!("expected old layout selection, got {other:?}"),
        }

        // 仅共享迁移站点命中：两个布局都只有部分站点，必须拒绝。
        clear(old_hit, HOME_AOT_DOCK_FIXED_OLD_TEMPLATE_INDEX);
        assert_eq!(
            select_unique_feature_sites(fixed, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );

        // 全部模板都不存在：版本不支持，不写入。
        clear(migrate_hit, HOME_AOT_DOCK_MIGRATE_TEMPLATE_INDEX);
        assert_eq!(
            select_unique_feature_sites(fixed, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::None
        );

        let recent = &HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_RECENTS];
        stamp_words(new_hit, &words_of(HOME_DOCK_RECENT_NEW_TEMPLATE_BYTES));
        stamp_words(old_hit, &words_of(HOME_DOCK_RECENT_OLD_TEMPLATE_BYTES));
        assert_eq!(
            select_unique_feature_sites(recent, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );
        clear(old_hit, HOME_AOT_DOCK_RECENT_OLD_TEMPLATE_INDEX);
        match select_unique_feature_sites(recent, AOT_SIGNATURES, base, 8192, &backend) {
            FeatureChoice::One { sites, hits } => {
                assert_eq!(sites, HOME_DOCK_RECENT_NEW_SITES.to_vec());
                assert_eq!(hits, vec![new_hit]);
            }
            other => panic!("expected new recent layout selection, got {other:?}"),
        }
        clear(new_hit, HOME_AOT_DOCK_RECENT_NEW_TEMPLATE_INDEX);
        stamp_words(old_hit, &words_of(HOME_DOCK_RECENT_OLD_TEMPLATE_BYTES));
        match select_unique_feature_sites(recent, AOT_SIGNATURES, base, 8192, &backend) {
            FeatureChoice::One { sites, hits } => {
                assert_eq!(sites, HOME_DOCK_RECENT_OLD_SITES.to_vec());
                assert_eq!(hits, vec![old_hit]);
            }
            other => panic!("expected old recent layout selection, got {other:?}"),
        }
        clear(old_hit, HOME_AOT_DOCK_RECENT_OLD_TEMPLATE_INDEX);
        assert_eq!(
            select_unique_feature_sites(recent, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::None
        );
    }

    #[test]
    fn dock_fixed_variant_applies_limit_and_migration_patches_together() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let fixed_hit = base + 0x100;
        let migrate_hit = base + 0x600;
        stamp_words(fixed_hit, &words_of(HOME_DOCK_FIXED_NEW_TEMPLATE_BYTES));
        stamp_words(migrate_hit, &words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES));
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let spec = &HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED];
        let FeatureChoice::One { sites, hits } =
            select_unique_feature_sites(spec, AOT_SIGNATURES, base, 8192, &backend)
        else {
            panic!("expected dock fixed layout");
        };
        let template_sites: Vec<TemplateSite> = sites
            .iter()
            .zip(hits.iter())
            .map(|(&index, &hit)| template_site(&AOT_SIGNATURES[index], hit))
            .collect();
        let patches =
            apply_template_sites(spec.name, &template_sites, base, 8192, &backend).expect("apply");
        assert_eq!(patches.len(), 3);
        assert_eq!(read_word(fixed_hit + 52), 0x9100_c2c0);
        assert_eq!(read_word(migrate_hit + 28), 0xf100_247f);
        assert_eq!(read_word(migrate_hit + 56), 0xd280_0122);
        assert!(rewrite_concrete_patches(
            spec.name,
            &patches,
            sites.len(),
            base,
            8192,
            &backend,
            false
        ));
        assert_eq!(
            read_word(fixed_hit + 52),
            words_of(HOME_DOCK_FIXED_NEW_TEMPLATE_BYTES)[13]
        );
        assert_eq!(
            read_word(migrate_hit + 28),
            words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES)[7]
        );
        assert_eq!(
            read_word(migrate_hit + 56),
            words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES)[14]
        );
    }

    #[test]
    fn dock_fixed_and_recent_apply_together_and_restore_independently() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let fixed_hit = base + 0x100;
        let migrate_hit = base + 0x500;
        let recent_hit = base + 0x900;
        stamp_words(fixed_hit, &words_of(HOME_DOCK_FIXED_NEW_TEMPLATE_BYTES));
        stamp_words(migrate_hit, &words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES));
        stamp_words(recent_hit, &words_of(HOME_DOCK_RECENT_NEW_TEMPLATE_BYTES));
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let fixed_spec = &HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED];
        let recent_spec = &HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_RECENTS];
        let FeatureChoice::One {
            sites: fixed_sites,
            hits: fixed_hits,
        } = select_unique_feature_sites(fixed_spec, AOT_SIGNATURES, base, 8192, &backend)
        else {
            panic!("expected fixed layout");
        };
        let FeatureChoice::One {
            sites: recent_sites,
            hits: recent_hits,
        } = select_unique_feature_sites(recent_spec, AOT_SIGNATURES, base, 8192, &backend)
        else {
            panic!("expected recent layout");
        };
        let fixed_templates: Vec<TemplateSite> = fixed_sites
            .iter()
            .zip(fixed_hits.iter())
            .map(|(&index, &hit)| template_site(&AOT_SIGNATURES[index], hit))
            .collect();
        let recent_templates: Vec<TemplateSite> = recent_sites
            .iter()
            .zip(recent_hits.iter())
            .map(|(&index, &hit)| template_site(&AOT_SIGNATURES[index], hit))
            .collect();
        let fixed_patches = apply_template_sites(
            fixed_spec.name,
            &fixed_templates,
            base,
            8192,
            &backend,
        )
        .expect("fixed apply");
        let recent_patches = apply_template_sites(
            recent_spec.name,
            &recent_templates,
            base,
            8192,
            &backend,
        )
        .expect("recent apply");
        assert_eq!(fixed_patches.len(), 3);
        assert_eq!(recent_patches.len(), 2);
        assert_eq!(read_word(fixed_hit + 52), 0x9100_c2c0);
        assert_eq!(read_word(migrate_hit + 28), 0xf100_247f);
        assert_eq!(read_word(migrate_hit + 56), 0xd280_0122);
        assert_eq!(read_word(recent_hit + 56), 0x9100_c2c0);
        assert_eq!(read_word(recent_hit + 64), 0xd280_00a0);

        assert!(rewrite_concrete_patches(
            fixed_spec.name,
            &fixed_patches,
            fixed_sites.len(),
            base,
            8192,
            &backend,
            false
        ));
        assert_eq!(
            read_word(fixed_hit + 52),
            words_of(HOME_DOCK_FIXED_NEW_TEMPLATE_BYTES)[13]
        );
        assert_eq!(
            read_word(migrate_hit + 28),
            words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES)[7]
        );
        assert_eq!(read_word(recent_hit + 56), 0x9100_c2c0);
        assert_eq!(read_word(recent_hit + 64), 0xd280_00a0);

        assert!(rewrite_concrete_patches(
            recent_spec.name,
            &recent_patches,
            recent_sites.len(),
            base,
            8192,
            &backend,
            false
        ));
        assert_eq!(
            read_word(recent_hit + 56),
            words_of(HOME_DOCK_RECENT_NEW_TEMPLATE_BYTES)[14]
        );
        assert_eq!(
            read_word(recent_hit + 64),
            words_of(HOME_DOCK_RECENT_NEW_TEMPLATE_BYTES)[16]
        );
    }

    #[test]
    fn home_native_config_parses_fourteen_feature_keys_and_rejects_bad_entries() {
        let all_keys = [
            HOME_CONFIG_KEY,
            HOME_CONFIG_DRAWER_KEY,
            HOME_CONFIG_REPORT_KEY,
            HOME_CONFIG_SHARE_KEY,
            HOME_CONFIG_SHORTCUT_GLASS_KEY,
            HOME_CONFIG_DOCK_FIXED_KEY,
            HOME_CONFIG_DOCK_RECENTS_KEY,
            HOME_CONFIG_HIDE_APP_DETAILS_KEY,
            HOME_CONFIG_HIDE_UNINSTALL_KEY,
            HOME_CONFIG_HIDE_SMALL_WINDOW_KEY,
            HOME_CONFIG_HIDE_SPLIT_SCREEN_KEY,
            HOME_CONFIG_HIDE_ICON_SIZE_KEY,
            HOME_CONFIG_HIDE_EDIT_KEY,
            HOME_CONFIG_HIDE_DELETE_KEY,
        ];
        assert_eq!(all_keys.len(), HOME_FEATURE_COUNT);
        let mut content = String::from("version=1\nupdated_at=99\n");
        for key in all_keys {
            content.push_str(key);
            content.push_str("=1\n");
        }
        let parsed = parse_home_native_config_entry(&content)
            .expect("valid fourteen-key config")
            .expect("some config");
        assert_eq!(
            parsed,
            HomeNativeConfig {
                enabled: true,
                show_drawer_titles: true,
                hide_report: true,
                share_app: true,
                shortcut_glass: true,
                dock_fixed_apps: true,
                dock_recent_apps: true,
                hide_app_details: true,
                hide_uninstall: true,
                hide_small_window: true,
                hide_split_screen: true,
                hide_icon_size: true,
                hide_edit: true,
                hide_delete: true,
                updated_at: 99,
            }
        );
        let flags = home_native_config_flags(&parsed);
        assert_eq!(flags, [true; HOME_FEATURE_COUNT]);
        let rendered = home_config_keys_text(flags);
        let expected_rendered = all_keys
            .iter()
            .map(|key| format!("{key}=1"))
            .collect::<Vec<_>>()
            .join(" ");
        assert_eq!(rendered, expected_rendered);

        // 每个键与功能索引一一对应：单独开启只置位自身；关闭拼写等价；重复/非法布尔整文件拒绝。
        let mut names = std::collections::HashSet::new();
        let mut keys = std::collections::HashSet::new();
        for (feature, spec) in HOME_FEATURE_SPECS.iter().enumerate() {
            assert_eq!(spec.config_key, all_keys[feature]);
            assert!(names.insert(spec.name), "duplicate feature name {}", spec.name);
            assert!(
                keys.insert(spec.config_key),
                "duplicate config key {}",
                spec.config_key
            );
            let single = parse_home_native_config_entry(&format!("{}=1\n", spec.config_key))
                .unwrap()
                .unwrap();
            let single_flags = home_native_config_flags(&single);
            assert!(single_flags[feature]);
            assert_eq!(single_flags.iter().filter(|&&flag| flag).count(), 1);
            assert_eq!(single.updated_at, 0);
            let mut expected_flags = [false; HOME_FEATURE_COUNT];
            expected_flags[feature] = true;
            assert_eq!(single_flags, expected_flags);
            let zero = parse_home_native_config_entry(&format!("{}=0\n", spec.config_key))
                .unwrap()
                .unwrap();
            let off = parse_home_native_config_entry(&format!("{}=off\n", spec.config_key))
                .unwrap()
                .unwrap();
            assert_eq!(zero, off);
            assert_eq!(
                home_native_config_flags(&zero),
                [false; HOME_FEATURE_COUNT]
            );
            assert_eq!(
                parse_home_native_config_entry(&format!("{}=1\n{}=off\n", spec.config_key, spec.config_key)),
                Err("duplicate key")
            );
            assert_eq!(
                parse_home_native_config_entry(&format!("{}=maybe\n", spec.config_key)),
                Err("invalid boolean value")
            );
        }
        assert_eq!(names.len(), HOME_FEATURE_COUNT);
        assert_eq!(keys.len(), HOME_FEATURE_COUNT);

        // 旧配置缺少新键时必须按关闭处理，旧键保持独立生效。
        let partial = parse_home_native_config_entry(
            "home_long_press_share_app=on\nhome_tablet_dock_unlock_recents=true\n",
        )
        .unwrap()
        .unwrap();
        assert_eq!(
            home_native_config_flags(&partial),
            {
                let mut expected = [false; HOME_FEATURE_COUNT];
                expected[HOME_FEATURE_SHARE] = true;
                expected[HOME_FEATURE_DOCK_RECENTS] = true;
                expected
            }
        );
        assert_eq!(partial.updated_at, 0);
        let legacy = parse_home_native_config_entry("home_hide_recents_world_circulate=1\n")
            .unwrap()
            .unwrap();
        for (feature, &flag) in home_native_config_flags(&legacy).iter().enumerate() {
            assert_eq!(flag, feature == HOME_FEATURE_WORLD);
        }
        assert_eq!(
            parse_home_native_config_entry("version=1\nupdated_at=5\nother_key=1\n"),
            Ok(None)
        );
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

    #[test]
    fn mixed_known_patches_repair_transactionally_to_complete_replacement() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = vec![
            ConcretePatch {
                addr: base + 0x104,
                original: 0x3720_00a1,
                replacement: 0x1400_0005,
            },
            ConcretePatch {
                addr: base + 0x1100,
                original: 0x3620_0141,
                replacement: A64_NOP,
            },
        ];
        write_word(patches[0].addr, patches[0].original);
        write_word(patches[1].addr, patches[1].replacement);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Mixed {
                expected: 1,
                replaced: 1,
                total: 2,
            })
        );
        assert!(repair_mixed_concrete_patches(
            "share_app",
            &patches,
            2,
            base,
            8192,
            &backend
        ));
        assert_eq!(read_word(patches[0].addr), patches[0].replacement);
        assert_eq!(read_word(patches[1].addr), patches[1].replacement);
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Applied)
        );
        backend.with_state(|st| {
            assert!(st.logs.iter().any(|l| {
                l.contains("repaired & verified 2/2")
                    && l.contains("across 2 site(s) on 2 page(s)")
            }));
            assert!(st.logs.iter().any(|l| {
                l.contains("[repair] completed reverted patch 1/2")
                    && l.contains(&format!("addr=0x{:x}", patches[0].addr))
            }));
            assert!(!st.logs.iter().any(|l| {
                l.contains("[repair] completed reverted patch 2/2")
            }));
        });
    }

    #[test]
    fn mixed_repair_rejects_unknown_word_without_write_and_rolls_back_to_observed_state() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let patches = vec![
            ConcretePatch {
                addr: base + 0x104,
                original: 0x3720_00a1,
                replacement: 0x1400_0005,
            },
            ConcretePatch {
                addr: base + 0x1100,
                original: 0x3620_0141,
                replacement: A64_NOP,
            },
        ];
        write_word(patches[0].addr, patches[0].original);
        write_word(patches[1].addr, patches[1].replacement);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        write_word(patches[1].addr, 0x1234_5678);
        assert!(!repair_mixed_concrete_patches(
            "share_app",
            &patches,
            2,
            base,
            8192,
            &backend
        ));
        assert_eq!(read_word(patches[0].addr), patches[0].original);
        assert_eq!(read_word(patches[1].addr), 0x1234_5678);
        backend.with_state(|st| {
            assert!(st.write_calls.is_empty());
            assert!(st.mprotect_calls.is_empty());
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("expected original") && l.contains("or replacement")));
        });

        // 页面权限恢复失败时，回滚到修复前观测值（混合态），而不是统一写原值。
        write_word(patches[1].addr, patches[1].replacement);
        let rollback_backend =
            FakeBackend::new(4096, base, 8192, vec![0, 0, 0, -1, -1, 0, 0, 0, 0]);
        assert!(!repair_mixed_concrete_patches(
            "share_app",
            &patches,
            2,
            base,
            8192,
            &rollback_backend
        ));
        assert_eq!(read_word(patches[0].addr), patches[0].original);
        assert_eq!(read_word(patches[1].addr), patches[1].replacement);
        rollback_backend.with_state(|st| {
            assert!(st
                .logs
                .iter()
                .any(|l| l.contains("rollback wrote pre-operation value to 2/2")));
        });
    }

    #[test]
    fn hide_templates_define_exact_contracts_and_volatile_masks() {
        let cases: [(usize, &str, usize, &[(usize, u32, u32, u32)]); 7] = [
            (
                HOME_AOT_HIDE_APP_DETAILS_TEMPLATE_INDEX,
                "home-hide-app-details-template",
                68,
                &[(36, 0x9100_82c1, PATCH_MASK_EXACT, 0x9100_c2c1)],
            ),
            (
                HOME_AOT_HIDE_UNINSTALL_TEMPLATE_INDEX,
                "home-hide-uninstall-template",
                56,
                &[(24, 0xd27c_0061, PATCH_MASK_EXACT, 0x9100_c2c1)],
            ),
            (
                HOME_AOT_HIDE_SMALL_WINDOW_TEMPLATE_INDEX,
                "home-hide-small-window-template",
                60,
                &[
                    (28, 0x9100_82c0, PATCH_MASK_EXACT, 0x9100_c2c0),
                    (48, 0x9400_0000, A64_BL_STRUCT_MASK, 0x9100_c2c0),
                ],
            ),
            (
                HOME_AOT_HIDE_SPLIT_SCREEN_TEMPLATE_INDEX,
                "home-hide-split-screen-template",
                48,
                &[
                    (24, 0x9100_82c0, PATCH_MASK_EXACT, 0x9100_c2c0),
                    (32, 0xf85e_83a0, PATCH_MASK_EXACT, 0x9100_c2c0),
                ],
            ),
            (
                HOME_AOT_HIDE_ICON_SIZE_TEMPLATE_INDEX,
                "home-hide-icon-size-template",
                60,
                &[(36, 0xd27c_0061, PATCH_MASK_EXACT, 0x9100_c2c1)],
            ),
            (
                HOME_AOT_HIDE_EDIT_TEMPLATE_INDEX,
                "home-hide-edit-template",
                284,
                &[(272, 0x9100_82c0, PATCH_MASK_EXACT, 0x9100_c2c0)],
            ),
            (
                HOME_AOT_HIDE_DELETE_TEMPLATE_INDEX,
                "home-hide-delete-template",
                56,
                &[(32, 0xd27c_0061, PATCH_MASK_EXACT, 0x9100_c2c1)],
            ),
        ];
        for (index, name, expected_len, expected_patches) in cases {
            let sig = &AOT_SIGNATURES[index];
            assert_eq!(sig.name, name);
            assert!(!sig.validation_only);
            assert_eq!(sig.bytes.len(), expected_len);
            assert_eq!(sig.mask.len(), expected_len);
            assert_eq!(sig.patches.len(), expected_patches.len());
            let template_words = words_of(sig.bytes);
            let template_mask = words_of(sig.mask);
            assert!(template_matches_words(sig, &template_words), "{name}");
            for (patch, expected) in sig.patches.iter().zip(expected_patches.iter()) {
                assert_eq!(patch.offset, expected.0, "{name}");
                assert_eq!(patch.expected, expected.1, "{name}");
                assert_eq!(patch.expected_mask, expected.2, "{name}");
                assert_eq!(patch.replacement, expected.3, "{name}");
                assert_eq!(patch.derive, PatchDerive::Fixed, "{name}");
                let word = template_words[patch.offset / 4];
                assert!(patch_word_matches(patch, word), "{name}");
                assert_eq!(
                    patch_replacement_with_source(patch, word, None),
                    Some(patch.replacement),
                    "{name}"
                );
                assert_ne!(word, patch.replacement, "{name}");
            }

            // 通配位全量翻转后仍必须命中同一模板且补丁期望不变。
            let mut volatile_words = template_words.clone();
            for word_index in 0..volatile_words.len() {
                volatile_words[word_index] ^= !template_mask[word_index];
            }
            assert!(template_matches_words(sig, &volatile_words), "{name}");
            for patch in sig.patches {
                let word = volatile_words[patch.offset / 4];
                assert!(patch_word_matches(patch, word), "{name} off={}", patch.offset);
                assert_eq!(
                    patch_replacement_with_source(patch, word, None),
                    Some(patch.replacement),
                    "{name}"
                );
            }

            // 固定骨架位被改动时必须拒绝匹配。
            let mut broken = template_words.clone();
            let fixed_bit = template_mask[0] & template_mask[0].wrapping_neg();
            assert_ne!(fixed_bit, 0, "{name}");
            broken[0] ^= fixed_bit;
            assert!(!template_matches_words(sig, &broken), "{name}");
            let first = &sig.patches[0];
            let flip = first.expected_mask & first.expected_mask.wrapping_neg();
            assert_ne!(flip, 0, "{name}");
            let wrong_word = template_words[first.offset / 4] ^ flip;
            assert!(!patch_word_matches(first, wrong_word), "{name}");
            assert_eq!(
                patch_replacement_with_source(first, wrong_word, None),
                None,
                "{name}"
            );
        }

        // 编辑窗口首字属于前一函数末尾且不可被补丁改写，仅尾段返回路径单字补丁。
        let edit = &AOT_SIGNATURES[HOME_AOT_HIDE_EDIT_TEMPLATE_INDEX];
        assert_eq!(edit.bytes.len() / 4, 71);
        assert_eq!(edit.mask[0..4], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(edit.patches.len(), 1);
        assert_eq!(edit.patches[0].offset, 272);
        assert_eq!(edit.patches[0].expected, 0x9100_82c0);
        assert_eq!(edit.patches[0].replacement, 0x9100_c2c0);
    }

    #[test]
    fn hide_templates_match_real_sample_windows_uniquely() {
        for (tag, windows) in HIDE_SAMPLE_TAGS {
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let mut hits = Vec::new();
            for (position, &(_, template_index)) in HIDE_FEATURE_TEMPLATES.iter().enumerate() {
                let hit = base + 0x100 + position * 0x140;
                assert_eq!(
                    windows[position].len(),
                    AOT_SIGNATURES[template_index].bytes.len() / 4,
                    "tag={tag} position={position}"
                );
                stamp_words(hit, windows[position]);
                hits.push(hit);
            }
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            for (position, &(feature, template_index)) in
                HIDE_FEATURE_TEMPLATES.iter().enumerate()
            {
                let sig = &AOT_SIGNATURES[template_index];
                assert_eq!(
                    scan_signature_with(sig, base, 8192, &backend),
                    ScanOutcome::Found(hits[position]),
                    "tag={tag} sig={}",
                    sig.name
                );
                let spec = &HOME_FEATURE_SPECS[feature];
                assert_eq!(
                    select_unique_feature_sites(spec, AOT_SIGNATURES, base, 8192, &backend),
                    FeatureChoice::One {
                        sites: spec.sites.to_vec(),
                        hits: vec![hits[position]],
                    },
                    "tag={tag} feature={}",
                    spec.name
                );
            }
        }
    }

    #[test]
    fn hide_templates_apply_restore_and_abort_on_mismatch_or_unknown_window() {
        let windows_1029 = HIDE_SAMPLE_TAGS[1].1;
        for (position, &(feature, template_index)) in HIDE_FEATURE_TEMPLATES.iter().enumerate() {
            let sig = &AOT_SIGNATURES[template_index];
            let spec = &HOME_FEATURE_SPECS[feature];
            let words = windows_1029[position];
            let hit_offset = 0x100;

            // 正常应用：所有补丁落位且其余指令不变，探针报告 Applied。
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let hit = base + hit_offset;
            stamp_words(hit, words);
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            let patches = apply_template_sites(
                spec.name,
                &[template_site(sig, hit)],
                base,
                8192,
                &backend,
            )
            .expect("hide template apply should succeed");
            assert_eq!(patches.len(), sig.patches.len(), "{}", spec.name);
            for (patch, concrete) in sig.patches.iter().zip(patches.iter()) {
                assert_eq!(concrete.addr, hit + patch.offset, "{}", spec.name);
                assert_eq!(
                    concrete.original, words[patch.offset / 4],
                    "{}",
                    spec.name
                );
                assert_eq!(
                    read_word(hit + patch.offset),
                    patch.replacement,
                    "{}",
                    spec.name
                );
            }
            for (word_index, &word) in words.iter().enumerate() {
                let offset = word_index * 4;
                if sig.patches.iter().any(|patch| patch.offset == offset) {
                    continue;
                }
                assert_eq!(
                    read_word(hit + offset),
                    word,
                    "{} unexpected write at {offset}",
                    spec.name
                );
            }
            assert_eq!(
                probe_concrete_outcome(&patches, base, 8192, &backend),
                Ok(ProbeOutcome::Applied),
                "{}",
                spec.name
            );

            // 恢复：全部原指令回写且探针报告 Reverted。
            assert!(rewrite_concrete_patches(
                spec.name,
                &patches,
                1,
                base,
                8192,
                &backend,
                false
            ));
            for (word_index, &word) in words.iter().enumerate() {
                assert_eq!(
                    read_word(hit + word_index * 4),
                    word,
                    "{} restore mismatch at {}",
                    spec.name,
                    word_index * 4
                );
            }
            assert_eq!(
                probe_concrete_outcome(&patches, base, 8192, &backend),
                Ok(ProbeOutcome::Reverted),
                "{}",
                spec.name
            );

            // 期望指令不匹配：预检失败，不写入任何字节也不改页权限。
            let first = &sig.patches[0];
            let mut mismatched = words.to_vec();
            let flip = first.expected_mask & first.expected_mask.wrapping_neg();
            assert_ne!(flip, 0, "{}", spec.name);
            mismatched[first.offset / 4] ^= flip;
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let hit = base + hit_offset;
            stamp_words(hit, &mismatched);
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            assert!(apply_template_sites(
                spec.name,
                &[template_site(sig, hit)],
                base,
                8192,
                &backend
            )
            .is_none());
            assert_eq!(read_word(hit + first.offset), mismatched[first.offset / 4]);
            backend.with_state(|st| {
                assert!(st.write_calls.is_empty(), "{}", spec.name);
                assert!(st.mprotect_calls.is_empty(), "{}", spec.name);
                assert!(
                    st.logs.iter().any(|line| line.contains("validation failed")),
                    "{}",
                    spec.name
                );
            });

            // 未知窗口：模板掩码不命中，功能级选择返回 None，且不产生任何写入。
            let mut unknown = words.to_vec();
            let mask_words = words_of(sig.mask);
            let masked_bit = mask_words[0] & mask_words[0].wrapping_neg();
            assert_ne!(masked_bit, 0, "{}", spec.name);
            unknown[0] ^= masked_bit;
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            let hit = base + hit_offset;
            stamp_words(hit, &unknown);
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            assert_eq!(
                select_unique_feature_sites(spec, AOT_SIGNATURES, base, 8192, &backend),
                FeatureChoice::None,
                "{}",
                spec.name
            );
            // 扫描未命中完整模板时生产路径不会解析补丁，自然也不会有任何写入。
            backend.with_state(|st| {
                assert!(st.write_calls.is_empty(), "{}", spec.name);
                assert!(st.mprotect_calls.is_empty(), "{}", spec.name);
            });
        }
    }

    #[test]
    fn drawer_and_dock_1675_variant_templates_define_exact_contracts_and_derivations() {
        let top = &AOT_SIGNATURES[HOME_AOT_DRAWER_TOP_1675_TEMPLATE_INDEX];
        assert_eq!(top.name, "home-drawer-top-padding-1675-template");
        assert_eq!(top.bytes.len(), 84);
        assert_eq!(top.mask.len(), 84);
        assert_eq!(top.patches.len(), 10);
        assert_eq!(words_of(top.bytes).as_slice(), &DRAWER_TOP_1675_WORDS);
        assert_eq!(
            words_of(top.mask),
            vec![
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xfc00_0000,
                A64_TBZ_TBNZ_STRUCT_MASK,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                A64_B_COND_STRUCT_MASK,
                A64_TBZ_TBNZ_STRUCT_MASK,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
                0xffff_ffff,
            ]
        );
        assert!(template_matches_words(top, &DRAWER_TOP_1675_WORDS));

        let early = &AOT_SIGNATURES[HOME_AOT_DRAWER_EARLY_1675_TEMPLATE_INDEX];
        assert_eq!(early.name, "home-drawer-text-early-1675-template");
        assert_eq!(early.bytes.len(), 88);
        assert_eq!(early.mask.len(), 88);
        assert_eq!(early.patches.len(), 22);
        assert_eq!(words_of(early.bytes).as_slice(), &DRAWER_EARLY_1675_WORDS);
        assert_eq!(early.mask[28..32], [0xff, 0x0f, 0xe0, 0xff]);
        assert_eq!(early.mask[36..40], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(early.mask[76..80], [0x1f, 0x00, 0x00, 0xff]);
        assert_eq!(early.mask[80..84], [0x1f, 0x00, 0xf8, 0xff]);
        assert!(template_matches_words(early, &DRAWER_EARLY_1675_WORDS));

        let mig = &AOT_SIGNATURES[HOME_AOT_DOCK_MIGRATE_1675_TEMPLATE_INDEX];
        assert_eq!(mig.name, "home-dock-migrate-1675-template");
        assert_eq!(mig.bytes.len(), 76);
        assert_eq!(mig.mask.len(), 76);
        assert_eq!(mig.patches.len(), 2);
        assert_eq!(words_of(mig.bytes).as_slice(), &DOCK_MIGRATE_1675_WORDS);
        assert_eq!(mig.mask[56..60], [0xff, 0x03, 0xc0, 0xff]);
        assert_eq!(mig.mask[60..64], [0x00, 0x00, 0x00, 0xfc]);
        assert_eq!(mig.mask[68..72], [0xff, 0x03, 0xc0, 0xff]);
        assert_eq!(mig.mask[72..76], [0x00, 0x00, 0x00, 0xfc]);
        assert!(template_matches_words(mig, &DOCK_MIGRATE_1675_WORDS));

        for (sig, expected_words) in [
            (top, DRAWER_TOP_1675_WORDS.as_slice()),
            (early, DRAWER_EARLY_1675_WORDS.as_slice()),
            (mig, DOCK_MIGRATE_1675_WORDS.as_slice()),
        ] {
            for patch in sig.patches {
                let word = expected_words[patch.offset / 4];
                assert!(patch_word_matches(patch, word), "{} off={}", sig.name, patch.offset);
                let source = match patch.derive {
                    PatchDerive::Fixed => None,
                    PatchDerive::CopyBitsFrom { source_offset, .. }
                    | PatchDerive::RetargetBranch { source_offset } => {
                        Some(expected_words[source_offset / 4])
                    }
                    PatchDerive::BranchToOffset { .. } => panic!("unexpected derive"),
                };
                let derived = patch_replacement_with_source(patch, word, source)
                    .unwrap_or_else(|| panic!("{} off={} derivation", sig.name, patch.offset));
                assert_ne!(derived, word, "{} off={}", sig.name, patch.offset);
                assert_eq!(
                    patch_word_matches(patch, word ^ (patch.expected_mask & patch.expected_mask.wrapping_neg())),
                    false,
                    "{} off={} wrong expected must fail",
                    sig.name,
                    patch.offset
                );
            }
        }

        // AotPatch.replacement 保留模板 JSON 基值，派生结果与证据 derivedWord 一致。
        let top_copy = top.patches.iter().find(|patch| patch.offset == 64).unwrap();
        assert_eq!(
            top_copy.derive,
            PatchDerive::CopyBitsFrom {
                source_offset: 64,
                copy_mask: 0x0007_ffe0,
            }
        );
        assert_eq!(top_copy.replacement, 0x3720_0002);
        assert_eq!(
            patch_replacement_with_source(
                top_copy,
                DRAWER_TOP_1675_WORDS[16],
                Some(DRAWER_TOP_1675_WORDS[16])
            ),
            Some(0x3720_00a2)
        );
        assert_eq!(
            patch_replacement_with_source(top_copy, 0x3727_ffe1, Some(0x3727_ffe1)),
            Some(0x3727_ffe2)
        );

        let early_copy = early.patches.iter().find(|patch| patch.offset == 8).unwrap();
        assert_eq!(
            early_copy.derive,
            PatchDerive::CopyBitsFrom {
                source_offset: 28,
                copy_mask: A64_UNSCALED_OFFSET_IMM9_MASK,
            }
        );
        assert_eq!(early_copy.replacement, 0xfc00_03a0);
        assert_eq!(
            patch_replacement_with_source(
                early_copy,
                DRAWER_EARLY_1675_WORDS[2],
                Some(DRAWER_EARLY_1675_WORDS[7])
            ),
            Some(0xfc1a_03a0)
        );

        let early_unscaled = early.patches.iter().find(|patch| patch.offset == 28).unwrap();
        assert_eq!(early_unscaled.derive, PatchDerive::Fixed);
        assert_eq!(early_unscaled.expected, 0xfc1a_03a0);
        assert_eq!(early_unscaled.expected_mask, A64_UNSCALED_OFFSET_STRUCT_MASK);
        assert_eq!(early_unscaled.replacement, 0x6b10_009f);
        assert!(patch_word_matches(early_unscaled, 0xfc1a_03a0));
        assert!(patch_word_matches(early_unscaled, 0xfc1a_13a0));
        assert!(!patch_word_matches(early_unscaled, 0xfc1a_03a1));
        assert_eq!(
            patch_replacement_with_source(early_unscaled, 0xfc1a_13a0, None),
            Some(0x6b10_009f)
        );

        let early_branch = early.patches.iter().find(|patch| patch.offset == 32).unwrap();
        assert_eq!(
            early_branch.derive,
            PatchDerive::RetargetBranch { source_offset: 76 }
        );
        assert_eq!(early_branch.replacement, 0x5400_0000);
        assert_eq!(
            patch_replacement_with_source(
                early_branch,
                DRAWER_EARLY_1675_WORDS[8],
                Some(DRAWER_EARLY_1675_WORDS[19])
            ),
            Some(0x5400_38c0)
        );

        let early_empty = early.patches.iter().find(|patch| patch.offset == 52).unwrap();
        assert_eq!(
            early_empty.derive,
            PatchDerive::RetargetBranch { source_offset: 80 }
        );
        assert_eq!(early_empty.replacement, 0x3720_0004);
        assert_eq!(
            patch_replacement_with_source(
                early_empty,
                DRAWER_EARLY_1675_WORDS[13],
                Some(DRAWER_EARLY_1675_WORDS[20])
            ),
            Some(0x3720_0224)
        );

        let early_bl = early.patches.iter().find(|patch| patch.offset == 60).unwrap();
        assert_eq!(
            early_bl.derive,
            PatchDerive::RetargetBranch { source_offset: 36 }
        );
        assert_eq!(early_bl.replacement, 0x9400_0000);
        assert_eq!(
            patch_replacement_with_source(
                early_bl,
                DRAWER_EARLY_1675_WORDS[15],
                Some(DRAWER_EARLY_1675_WORDS[9])
            ),
            Some(0x9420_6161)
        );

        let early_note_word = early.patches.iter().find(|patch| patch.offset == 36).unwrap();
        assert_eq!(early_note_word.expected_mask, A64_BL_STRUCT_MASK);
        assert_eq!(early_note_word.replacement, 0x3720_00a4);
        let early_config = early.patches.iter().find(|patch| patch.offset == 40).unwrap();
        assert_eq!(early_config.expected, 0xaa00_03e2);
        assert_eq!(early_config.replacement, 0xb841_7024);
        let early_cond = early.patches.iter().find(|patch| patch.offset == 76).unwrap();
        assert_eq!(early_cond.expected_mask, A64_B_COND_STRUCT_MASK);
        assert_eq!(early_cond.replacement, 0xaa03_03e1);
        let early_tbz = early.patches.iter().find(|patch| patch.offset == 80).unwrap();
        assert_eq!(early_tbz.expected_mask, A64_TBZ_TBNZ_STRUCT_MASK);
        assert_eq!(early_tbz.replacement, A64_NOP);
        let early_tail = early.patches.iter().find(|patch| patch.offset == 84).unwrap();
        assert_eq!(early_tail.expected_mask, PATCH_MASK_EXACT);
        assert_eq!(early_tail.replacement, A64_NOP);

        // 完整派生序列必须与主布局语义一致：非无字模式走正常标题路径，
        // 无字模式仅自定义配置（抽屉）保留标题；缺任一分支或错位都会回归。
        let early_derived: Vec<(usize, u32)> = early
            .patches
            .iter()
            .map(|patch| {
                let word = DRAWER_EARLY_1675_WORDS[patch.offset / 4];
                let source = match patch.derive {
                    PatchDerive::Fixed => None,
                    PatchDerive::CopyBitsFrom { source_offset, .. }
                    | PatchDerive::RetargetBranch { source_offset } => {
                        Some(DRAWER_EARLY_1675_WORDS[source_offset / 4])
                    }
                    PatchDerive::BranchToOffset { .. } => panic!("unexpected derive"),
                };
                (
                    patch.offset,
                    patch_replacement_with_source(patch, word, source).unwrap(),
                )
            })
            .collect();
        assert_eq!(
            early_derived,
            vec![
                (0, 0xa93f_07a2),
                (4, 0xf81e_83a3),
                (8, 0xfc1a_03a0),
                (12, 0xd280_2371),
                (16, 0xb871_6864),
                (20, 0x8b1c_8084),
                (24, 0xf940_2370),
                (28, 0x6b10_009f),
                (32, 0x5400_38c0),
                (36, 0x3720_00a4),
                (40, 0xb841_7024),
                (44, 0x8b1c_8084),
                (48, 0xb840_b084),
                (52, 0x3720_0224),
                (56, 0xd280_0021),
                (60, 0x9420_6161),
                (64, 0xf85e_83a3),
                (68, 0xf81e_03a0),
                (72, 0xb800_f003),
                (76, 0xaa03_03e1),
                (80, A64_NOP),
                (84, A64_NOP),
            ]
        );

        let mig_first = mig.patches[0];
        assert_eq!(mig_first.offset, 28);
        assert_eq!(mig_first.expected, 0xf100_147f);
        assert_eq!(mig_first.expected_mask, PATCH_MASK_EXACT);
        assert_eq!(mig_first.replacement, 0xf100_247f);
        assert_eq!(mig_first.derive, PatchDerive::Fixed);
        let mig_second = mig.patches[1];
        assert_eq!(mig_second.offset, 52);
        assert_eq!(mig_second.expected, 0xd280_00a2);
        assert_eq!(mig_second.expected_mask, PATCH_MASK_EXACT);
        assert_eq!(mig_second.replacement, 0xd280_0122);
        assert_eq!(mig_second.derive, PatchDerive::Fixed);

        // 通配位翻转仍命中；固定位改动拒绝。
        for (sig, base_words) in [
            (top, DRAWER_TOP_1675_WORDS.as_slice()),
            (early, DRAWER_EARLY_1675_WORDS.as_slice()),
            (mig, DOCK_MIGRATE_1675_WORDS.as_slice()),
        ] {
            let masks = words_of(sig.mask);
            let mut volatile = base_words.to_vec();
            for (index, word) in volatile.iter_mut().enumerate() {
                *word ^= !masks[index];
            }
            assert!(template_matches_words(sig, &volatile), "{}", sig.name);
            let mut broken = base_words.to_vec();
            let bit = masks[0] & masks[0].wrapping_neg();
            broken[0] ^= bit;
            assert!(!template_matches_words(sig, &broken), "{}", sig.name);
        }
    }

    #[test]
    fn drawer_and_dock_1675_variants_match_new_windows_and_old_templates_reject_them() {
        let pair_indices = [
            (
                HOME_AOT_DRAWER_TOP_1675_TEMPLATE_INDEX,
                HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX,
                DRAWER_TOP_1675_WORDS.as_slice(),
            ),
            (
                HOME_AOT_DRAWER_EARLY_1675_TEMPLATE_INDEX,
                HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX,
                DRAWER_EARLY_1675_WORDS.as_slice(),
            ),
            (
                HOME_AOT_DOCK_MIGRATE_1675_TEMPLATE_INDEX,
                HOME_AOT_DOCK_MIGRATE_TEMPLATE_INDEX,
                DOCK_MIGRATE_1675_WORDS.as_slice(),
            ),
        ];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let hits = [base + 0x100, base + 0x300, base + 0x600];
        for (position, &(_, _, words)) in pair_indices.iter().enumerate() {
            stamp_words(hits[position], words);
        }
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        for (position, &(new_index, old_index, _)) in pair_indices.iter().enumerate() {
            assert_eq!(
                scan_signature_with(&AOT_SIGNATURES[new_index], base, 8192, &backend),
                ScanOutcome::Found(hits[position])
            );
            assert_eq!(
                scan_signature_with(&AOT_SIGNATURES[old_index], base, 8192, &backend),
                ScanOutcome::NotFound
            );
        }

        // 旧版真实样本窗口（含旧布局迁移模板自身字节）不得命中 1675 变体模板。
        let old_migrate_words = words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES);
        let old_windows: [&[u32]; 3] = [
            &DRAWER_TOP_WORDS,
            &DRAWER_EARLY_WORDS,
            &old_migrate_words,
        ];
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let old_hits = [base + 0x100, base + 0x300, base + 0x600];
        for (position, words) in old_windows.iter().enumerate() {
            stamp_words(old_hits[position], words);
        }
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        for &(new_index, old_index, _) in &pair_indices {
            assert_eq!(
                scan_signature_with(&AOT_SIGNATURES[old_index], base, 8192, &backend),
                ScanOutcome::Found(old_hits[match old_index {
                    HOME_AOT_DRAWER_TOP_TEMPLATE_INDEX => 0,
                    HOME_AOT_DRAWER_EARLY_TEMPLATE_INDEX => 1,
                    _ => 2,
                }])
            );
            assert_eq!(
                scan_signature_with(&AOT_SIGNATURES[new_index], base, 8192, &backend),
                ScanOutcome::NotFound
            );
        }
    }

    #[test]
    fn drawer_alternatives_select_old_or_1675_layout_and_reject_conflict_or_partial() {
        let drawer = &HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER];

        // 旧版主布局完整命中（替代布局共享 third/config 但缺 fresh top/early，仅部分命中）。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &DRAWER_TOP_WORDS);
        stamp_words(base + 0x200, &DRAWER_EARLY_WORDS);
        stamp_words(base + 0x1100, &DRAWER_THIRD_WORDS);
        stamp_words(base + 0x1300, &DRAWER_CONFIG_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::One {
                sites: HOME_DRAWER_SITES.to_vec(),
                hits: vec![base + 0x100, base + 0x200, base + 0x1100, base + 0x1300],
            }
        );

        // 1675 替代布局完整命中（主布局 shared 站点部分命中）时选择替代布局。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x400, &DRAWER_TOP_1675_WORDS);
        stamp_words(base + 0x500, &DRAWER_EARLY_1675_WORDS);
        stamp_words(base + 0x1100, &DRAWER_THIRD_1675_WORDS);
        stamp_words(base + 0x1300, &DRAWER_CONFIG_1675_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::One {
                sites: HOME_DRAWER_1675_SITES.to_vec(),
                hits: vec![base + 0x400, base + 0x500, base + 0x1100, base + 0x1300],
            }
        );

        // 两个布局同时完整命中：跨布局歧义必须拒绝。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &DRAWER_TOP_WORDS);
        stamp_words(base + 0x200, &DRAWER_EARLY_WORDS);
        stamp_words(base + 0x400, &DRAWER_TOP_1675_WORDS);
        stamp_words(base + 0x500, &DRAWER_EARLY_1675_WORDS);
        stamp_words(base + 0x1100, &DRAWER_THIRD_WORDS);
        stamp_words(base + 0x1300, &DRAWER_CONFIG_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );

        // 仅部分站点命中且无完整布局：拒绝。
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x400, &DRAWER_TOP_1675_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        stamp_words(base + 0x100, &DRAWER_TOP_WORDS);
        stamp_words(base + 0x200, &DRAWER_EARLY_WORDS);
        stamp_words(base + 0x1100, &DRAWER_THIRD_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::Conflict
        );

        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        assert_eq!(
            select_unique_feature_sites(drawer, AOT_SIGNATURES, base, 8192, &backend),
            FeatureChoice::None
        );
    }

    #[test]
    fn dock_fixed_alternatives_select_new_old_1675_and_reject_conflicts_and_partials() {
        let fixed = &HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED];
        let migrate_old_words = words_of(HOME_DOCK_MIGRATE_TEMPLATE_BYTES);
        let new_words = DOCK_FIXED_NEW_1675_WORDS;
        let old_words = words_of(HOME_DOCK_FIXED_OLD_TEMPLATE_BYTES);

        let check_case = |stamp_new: bool,
                          stamp_old: bool,
                          stamp_migrate: bool,
                          stamp_migrate_1675: bool,
                          expected: FeatureChoice| {
            let mem = PageAlignedMemory::new();
            let base = mem.0.as_ptr() as usize;
            if stamp_new {
                stamp_words(base + 0x100, &new_words);
            }
            if stamp_old {
                stamp_words(base + 0x200, &old_words);
            }
            if stamp_migrate {
                stamp_words(base + 0x300, &migrate_old_words);
            }
            if stamp_migrate_1675 {
                stamp_words(base + 0x400, &DOCK_MIGRATE_1675_WORDS);
            }
            let backend = FakeBackend::new(4096, base, 8192, vec![]);
            let actual = select_unique_feature_sites(fixed, AOT_SIGNATURES, base, 8192, &backend);
            let expected = match expected {
                FeatureChoice::One { sites, hits } => FeatureChoice::One {
                    sites,
                    hits: hits
                        .into_iter()
                        .map(|offset| base + offset)
                        .collect(),
                },
                other => other,
            };
            assert_eq!(actual, expected);
        };
        let one = |sites: &'static [usize], offsets: &[usize]| FeatureChoice::One {
            sites: sites.to_vec(),
            hits: offsets.to_vec(),
        };

        // 新版主布局完整命中。
        check_case(
            true,
            false,
            true,
            false,
            one(&HOME_DOCK_FIXED_NEW_SITES, &[0x100, 0x300]),
        );
        // 旧版替代布局完整命中。
        check_case(
            false,
            true,
            true,
            false,
            one(&HOME_DOCK_FIXED_OLD_SITES, &[0x200, 0x300]),
        );
        // 1675 替代布局完整命中（旧 migrate 不存在）。
        check_case(
            true,
            false,
            false,
            true,
            one(&HOME_DOCK_FIXED_1675_SITES, &[0x100, 0x400]),
        );
        // 旧版回退场景：旧布局完整，1675 替代布局仅命中共享 fixed 新模板 + migrate1675。
        check_case(
            false,
            true,
            true,
            true,
            one(&HOME_DOCK_FIXED_OLD_SITES, &[0x200, 0x300]),
        );
        // 主布局与旧版布局同时完整命中。
        check_case(true, true, true, false, FeatureChoice::Conflict);
        // 主布局与 1675 布局同时完整命中。
        check_case(true, false, true, true, FeatureChoice::Conflict);
        // 三个布局同时完整命中。
        check_case(true, true, true, true, FeatureChoice::Conflict);
        // 部分站点命中且无完整布局。
        check_case(true, false, false, false, FeatureChoice::Conflict);
        check_case(false, false, false, true, FeatureChoice::Conflict);
        check_case(false, false, true, false, FeatureChoice::Conflict);
        // 全部未命中：版本不支持。
        check_case(false, false, false, false, FeatureChoice::None);
    }

    #[test]
    fn drawer_1675_layout_applies_all_derived_patches_and_restores() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let top_hit = base + 0x100;
        let early_hit = base + 0x200;
        let third_hit = base + 0x1100;
        let config_hit = base + 0x1300;
        stamp_words(top_hit, &DRAWER_TOP_1675_WORDS);
        stamp_words(early_hit, &DRAWER_EARLY_1675_WORDS);
        stamp_words(third_hit, &DRAWER_THIRD_1675_WORDS);
        stamp_words(config_hit, &DRAWER_CONFIG_1675_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let spec = &HOME_FEATURE_SPECS[HOME_FEATURE_DRAWER];
        let FeatureChoice::One { sites, hits } =
            select_unique_feature_sites(spec, AOT_SIGNATURES, base, 8192, &backend)
        else {
            panic!("expected 1675 drawer layout");
        };
        assert_eq!(sites, HOME_DRAWER_1675_SITES.to_vec());
        assert_eq!(hits, vec![top_hit, early_hit, third_hit, config_hit]);
        let template_sites: Vec<TemplateSite> = sites
            .iter()
            .zip(hits.iter())
            .map(|(&index, &hit)| template_site(&AOT_SIGNATURES[index], hit))
            .collect();
        let patches = apply_template_sites(spec.name, &template_sites, base, 8192, &backend)
            .expect("1675 drawer apply");
        assert_eq!(patches.len(), 33);
        assert!(patches.len() <= HOME_FEATURE_MAX_PATCHES);
        assert_eq!(read_word(top_hit), 0xf81f_03a1);
        assert_eq!(read_word(top_hit + 64), 0x3720_00a2);
        assert_eq!(read_word(early_hit + 8), 0xfc1a_03a0);
        assert_eq!(read_word(early_hit + 28), 0x6b10_009f);
        assert_eq!(read_word(early_hit + 32), 0x5400_38c0);
        assert_eq!(read_word(early_hit + 36), 0x3720_00a4);
        assert_eq!(read_word(early_hit + 40), 0xb841_7024);
        assert_eq!(read_word(early_hit + 52), 0x3720_0224);
        assert_eq!(read_word(early_hit + 60), 0x9420_6161);
        assert_eq!(read_word(early_hit + 76), 0xaa03_03e1);
        assert_eq!(read_word(early_hit + 80), A64_NOP);
        assert_eq!(read_word(early_hit + 84), A64_NOP);
        assert_eq!(read_word(third_hit), 0x9100_82c0);
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Applied)
        );
        assert!(rewrite_concrete_patches(
            spec.name,
            &patches,
            sites.len(),
            base,
            8192,
            &backend,
            false
        ));
        for (offset, expected) in DRAWER_TOP_1675_WORDS.iter().enumerate() {
            assert_eq!(read_word(top_hit + offset * 4), *expected);
        }
        for (offset, expected) in DRAWER_EARLY_1675_WORDS.iter().enumerate() {
            assert_eq!(read_word(early_hit + offset * 4), *expected);
        }
        for (offset, expected) in DRAWER_THIRD_1675_WORDS.iter().enumerate() {
            assert_eq!(read_word(third_hit + offset * 4), *expected);
        }
        for (offset, expected) in DRAWER_CONFIG_1675_WORDS.iter().enumerate() {
            assert_eq!(read_word(config_hit + offset * 4), *expected);
        }
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Reverted)
        );
    }

    #[test]
    fn dock_fixed_1675_layout_applies_and_restores() {
        let mem = PageAlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let fixed_hit = base + 0x100;
        let migrate_hit = base + 0x400;
        stamp_words(fixed_hit, &DOCK_FIXED_NEW_1675_WORDS);
        stamp_words(migrate_hit, &DOCK_MIGRATE_1675_WORDS);
        let backend = FakeBackend::new(4096, base, 8192, vec![]);
        let spec = &HOME_FEATURE_SPECS[HOME_FEATURE_DOCK_FIXED];
        let FeatureChoice::One { sites, hits } =
            select_unique_feature_sites(spec, AOT_SIGNATURES, base, 8192, &backend)
        else {
            panic!("expected 1675 dock fixed layout");
        };
        assert_eq!(sites, HOME_DOCK_FIXED_1675_SITES.to_vec());
        assert_eq!(hits, vec![fixed_hit, migrate_hit]);
        let template_sites: Vec<TemplateSite> = sites
            .iter()
            .zip(hits.iter())
            .map(|(&index, &hit)| template_site(&AOT_SIGNATURES[index], hit))
            .collect();
        let patches = apply_template_sites(spec.name, &template_sites, base, 8192, &backend)
            .expect("1675 dock fixed apply");
        assert_eq!(patches.len(), 3);
        assert_eq!(read_word(fixed_hit + 52), 0x9100_c2c0);
        assert_eq!(read_word(migrate_hit + 28), 0xf100_247f);
        assert_eq!(read_word(migrate_hit + 52), 0xd280_0122);
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Applied)
        );
        assert!(rewrite_concrete_patches(
            spec.name,
            &patches,
            sites.len(),
            base,
            8192,
            &backend,
            false
        ));
        for (offset, expected) in DOCK_FIXED_NEW_1675_WORDS.iter().enumerate() {
            assert_eq!(read_word(fixed_hit + offset * 4), *expected);
        }
        for (offset, expected) in DOCK_MIGRATE_1675_WORDS.iter().enumerate() {
            assert_eq!(read_word(migrate_hit + offset * 4), *expected);
        }
        assert_eq!(
            probe_concrete_outcome(&patches, base, 8192, &backend),
            Ok(ProbeOutcome::Reverted)
        );
    }

    #[test]
    fn share_native_abi_layout_matches_confirmed_prefix() {
        assert_eq!(core::mem::size_of::<ShareMaybeString>(), 72);
        assert_eq!(core::mem::offset_of!(ShareMaybeString, tag), 0);
        assert_eq!(core::mem::offset_of!(ShareMaybeString, ptr), 8);
        assert_eq!(core::mem::offset_of!(ShareMaybeString, len), 16);
        assert_eq!(core::mem::size_of::<ShareMaybeComponent>(), 16);
        assert_eq!(core::mem::offset_of!(ShareMaybeComponent, tag), 0);
        assert_eq!(core::mem::offset_of!(ShareMaybeComponent, ptr), 8);
        assert_eq!(SHARE_ACTION_SEND.len(), 26);
        assert_eq!(SHARE_APK_MIME.len(), 39);
        assert_eq!(
            SHARE_COMPONENT_NAME,
            b"cn.ianzb.hyperrefine/cn.ianzb.hyperrefine.share.ShareApkActivity"
        );
    }

    #[test]
    fn share_hook_shape_accepts_only_official_send_apk_intent() {
        let action = Some(SHARE_ACTION_SEND);
        let mime = Some(SHARE_APK_MIME);
        assert!(share_intent_shape_matches(
            action, mime, 1, false, false, true
        ));
        assert!(!share_intent_shape_matches(
            None, mime, 1, false, false, true
        ));
        assert!(!share_intent_shape_matches(
            Some(b"android.intent.action.VIEW"),
            mime,
            1,
            false,
            false,
            true
        ));
        assert!(!share_intent_shape_matches(
            action,
            None,
            1,
            false,
            false,
            true
        ));
        assert!(!share_intent_shape_matches(
            action,
            Some(b"application/pdf"),
            1,
            false,
            false,
            true
        ));
        assert!(!share_intent_shape_matches(
            action, mime, 0, false, false, true
        ));
        assert!(!share_intent_shape_matches(
            action, mime, 3, false, false, true
        ));
        assert!(!share_intent_shape_matches(
            action, mime, 1, true, false, true
        ));
        assert!(!share_intent_shape_matches(
            action, mime, 1, false, true, true
        ));
        assert!(!share_intent_shape_matches(
            action, mime, 1, false, false, false
        ));
    }

    #[test]
    fn share_hook_gating_requires_enabled_applied_and_applied_status() {
        assert!(share_feature_intercepts(
            true,
            true,
            HOME_STATUS_APPLIED
        ));
        assert!(!share_feature_intercepts(
            false,
            true,
            HOME_STATUS_APPLIED
        ));
        assert!(!share_feature_intercepts(
            true,
            false,
            HOME_STATUS_APPLIED
        ));
        assert!(!share_feature_intercepts(
            true,
            true,
            HOME_STATUS_WAITING_MODULE
        ));
        assert!(!share_feature_intercepts(
            true,
            true,
            HOME_STATUS_PATCH_FAILED
        ));
        assert!(!share_feature_intercepts(
            true,
            true,
            HOME_STATUS_UNSUPPORTED
        ));
    }

    #[test]
    fn engine_glass_signatures_keep_expected_shape_and_masks() {
        assert_eq!(
            validate_engine_signature(&ENGINE_GLASS_FIND_FILTER_SIGNATURE),
            Ok(())
        );
        assert_eq!(
            validate_engine_signature(&ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE),
            Ok(())
        );
        assert_eq!(ENGINE_GLASS_FIND_FILTER_SIGNATURE.words.len(), 40);
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.words.len(),
            22
        );
        assert_eq!(ENGINE_GLASS_FIND_FILTER_SIGNATURE.masks[0], 0xffffffff);
        assert_eq!(ENGINE_GLASS_FIND_FILTER_SIGNATURE.masks[29], 0xfc000000);
        assert_eq!(ENGINE_GLASS_FIND_FILTER_SIGNATURE.masks[36], 0xfc000000);
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.masks[10],
            0xffc003ff
        );
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.masks[11],
            0xffffffe0
        );
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.masks[12],
            0xffffffe0
        );
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.masks[13],
            0xffe0ffe0
        );
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.masks[14],
            0xffffffff
        );
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.masks[20],
            0xffc003ff
        );
        assert_eq!(
            ENGINE_GLASS_DRAW_HYPER_MATERIAL_SIGNATURE.masks[21],
            0xffe0ffe0
        );
        assert!(library_path_matches(
            "/system/lib64/libhyper_os_flutter.so",
            HOME_ENGINE_LIB
        ));
        assert!(!library_name_matches(
            b"libhyper_os_flutter.so.bak",
            HOME_ENGINE_LIB.as_bytes()
        ));
    }

    #[test]
    fn engine_signature_scanner_enforces_word_masks_uniqueness_and_validation() {
        let mem = AlignedMemory::new();
        let base = mem.0.as_ptr() as usize;
        let backend = FakeBackend::new(PAGE, base, 128, vec![]);
        static WORDS: [u32; 2] = [0x1122_3344, 0x5566_7788];
        static MASKS: [u32; 2] = [0xffff_ffff, 0xff00_001f];
        let sig = EngineSignature {
            name: "test-engine",
            words: &WORDS,
            masks: &MASKS,
        };
        assert_eq!(
            scan_engine_signature_with(&sig, base, 128, &backend),
            ScanOutcome::NotFound
        );
        write_word(base, 0x1122_3344);
        // word 1 易变字段不同但掩码期望位一致。
        write_word(base + 4, 0x55ab_cde8);
        assert_eq!(
            scan_engine_signature_with(&sig, base, 128, &backend),
            ScanOutcome::Found(base)
        );
        write_word(base + 8, 0x1122_3344);
        write_word(base + 12, 0x5566_7788);
        assert_eq!(
            scan_engine_signature_with(&sig, base, 128, &backend),
            ScanOutcome::Multiple {
                first: base,
                second: base + 8
            }
        );
        let empty = EngineSignature {
            name: "empty",
            words: &[],
            masks: &[],
        };
        assert_eq!(
            scan_engine_signature_with(&empty, base, 128, &backend),
            ScanOutcome::Invalid("empty engine signature")
        );
        let mismatch = EngineSignature {
            name: "mismatch",
            words: &WORDS,
            masks: &MASKS[..1],
        };
        assert_eq!(
            scan_engine_signature_with(&mismatch, base, 128, &backend),
            ScanOutcome::Invalid("engine signature mask length mismatch")
        );
        let zero_mask = EngineSignature {
            name: "zero-mask",
            words: &WORDS,
            masks: &[0xffff_ffff, 0],
        };
        assert_eq!(
            scan_engine_signature_with(&zero_mask, base, 128, &backend),
            ScanOutcome::Invalid("engine signature has empty word mask")
        );
        assert_eq!(
            scan_engine_signature_with(&sig, base, 0, &backend),
            ScanOutcome::Invalid("empty exec segment")
        );
        assert_eq!(
            scan_engine_signature_with(&sig, base + 1, 128, &backend),
            ScanOutcome::Invalid("unaligned exec segment")
        );
    }

    #[test]
    fn glass_rect_area_and_injection_threshold_match_engine_rules() {
        assert_eq!(glass_rect_area(100.0, 50.0), 5000);
        assert_eq!(glass_rect_area(0.0, 50.0), 0);
        assert_eq!(glass_rect_area(100.0, 0.0), 0);
        assert_eq!(glass_rect_area(-1.0, 50.0), 0);
        assert_eq!(glass_rect_area(f32::NAN, 50.0), 0);
        assert_eq!(glass_rect_area(50.0, f32::NAN), 0);
        assert_eq!(glass_rect_area(f32::INFINITY, 50.0), 0);
        assert_eq!(glass_rect_area(1e20, 1e20), 0);

        assert!(glass_should_inject(89, 100, true));
        assert!(!glass_should_inject(90, 100, true));
        assert!(!glass_should_inject(100, 100, true));
        assert!(!glass_should_inject(89, 100, false));
        assert!(!glass_should_inject(0, 100, true));
        assert!(!glass_should_inject(100, 0, true));
        let max = u64::MAX / 10;
        assert!(glass_should_inject(max, max * 10, true));
        assert!(!glass_should_inject(u64::MAX, u64::MAX, true));
    }
}
