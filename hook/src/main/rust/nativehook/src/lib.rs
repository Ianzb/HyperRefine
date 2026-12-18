// SPDX-License-Identifier: LGPL-3.0-only
//! nativehook —— 天气高级外观解锁 / 桌面最近任务妙享中心按钮隐藏（原生 Hook）。
//!
//! 目标进程按 `/proc/self/cmdline` 区分：
//!
//! - 天气（`com.miui.weather2`）：Flutter + Rust 应用，在渲染引擎
//!   `libhyper_opengl.so`（MajesticGL）侧伪装非平板并解锁 AOT 分支。
//! - 桌面（`com.miui.home`）：Flutter + Dart AOT（`libapp.so`）。最近任务侧边菜单的
//!   妙享中心（WorldCirculate）按钮由 Dart 函数
//!   `ApplicationConfig.isSupportRecentsMenuEnterWorldCirculate` 门控；开关开启时把该函数
//!   入口改写为恒返回 false，菜单列表不再生成该项，自然不占位也不可点击。
//!
//! 桌面补丁默认关闭：纯原生桌面（无 classes.dex，Java 入口不运行）由原生库直接读取
//! App 写入的配置文件 `Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf`；
//! 有 Java 入口的环境仍可由 `NativeHomeBridge` JNI 显式启用/恢复。未开启时不做任何修改。
//!
//! 1. **雨雪物理**：`MajesticGLRenderer::onDrawFrame` 中的开关为
//!    `isHighDeviceLevelOS1() && !isPadDevice()`，平板上 `isPadDevice()==1` 会直接跳过
//!    雨雪粒子物理，因此把 `isPadDevice()` 伪装为非平板即可放行。
//! 2. **主页渐进模糊**：引擎背景模糊由 `sigma>eps && flag` 决定，`sigma` 由 Dart 调
//!    `setBlurRadius()` 写入 `this+0x3B8`；平板主页这条分支不调用该 FFI，导致 sigma
//!    恒为 0。这里在每帧绘制前若发现 sigma≈0 就补一个兜底值。
//!
//! 只有必要的两项判定被 hook，其余（属性伪造 / 设备分级 / 诊断）已移除。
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

/// 天气进程：仅在此进程安装天气相关 hook。
const WEATHER_PROCESS: &str = "com.miui.weather2";
/// 桌面进程：仅在此进程应用最近任务补丁。
const HOME_PROCESS: &str = "com.miui.home";

/// 天气渲染引擎库名。雨雪物理与背景模糊都在其中。
const OPENGL_LIB: &str = "libhyper_opengl.so";
/// 桌面 Dart AOT 主库名。
const HOME_APP_LIB: &str = "libapp.so";
/// 纯原生桌面进程读取的配置文件与键（App 侧 `HomeNativeConfigMirror` 原子写入）。
const HOME_CONFIG_KEY: &str = "home_hide_recents_world_circulate";
const HOME_CONFIG_FILE: &str = "hyperrefine-native.conf";
const HOME_CONFIG_PATHS: &[&str] = &[
    "/storage/emulated/0/Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf",
    "/sdcard/Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf",
    "/data/media/0/Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf",
    "/data/adb/lspd/modules/0/cn.ianzb.hyperrefine/files/hyperrefine-native.conf",
];

static IS_WEATHER_PROCESS: AtomicBool = AtomicBool::new(false);
static IS_HOME_PROCESS: AtomicBool = AtomicBool::new(false);
static HOME_HIDE_WORLD_CIRCULATE: AtomicBool = AtomicBool::new(false);
/// Java 入口通过 JNI 显式设置后，不让磁盘配置覆盖其启停决策。
static HOME_CONFIG_FROM_JNI: AtomicBool = AtomicBool::new(false);

#[cfg(not(test))]
extern "C" {
    fn __android_log_print(prio: c_int, tag: *const c_char, fmt: *const c_char, ...) -> c_int;
    fn dlsym(handle: *mut c_void, symbol: *const c_char) -> *mut c_void;
}

#[cfg(test)]
#[no_mangle]
unsafe extern "C" fn dlsym(_handle: *mut c_void, _symbol: *const c_char) -> *mut c_void {
    core::ptr::null_mut()
}

#[cfg(not(test))]
fn log(msg: &str) {
    let tag = CString::new("NativeHook").unwrap_or_default();
    let fmt = CString::new("%s").unwrap_or_default();
    let text = CString::new(msg).unwrap_or_default();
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
    unsafe { dlsym(handle, name.as_ptr()) }
}

/// 读取主进程名（`/proc/self/cmdline` 首个字段）。
fn process_name() -> Option<String> {
    let bytes = std::fs::read("/proc/self/cmdline").ok()?;
    let end = bytes.iter().position(|b| *b == 0).unwrap_or(bytes.len());
    Some(String::from_utf8_lossy(&bytes[..end]).into_owned())
}

fn is_process(name: &str) -> bool {
    process_name().as_deref() == Some(name)
}

// ---- 1. 雨雪物理：把 isPadDevice() 伪装为非平板 ----
//
// `onDrawFrame` 的雨雪开关为 `isHighDeviceLevelOS1() && !isPadDevice()`；
// 平板上 `isPadDevice()==1` 会跳过 `WeatherRenderer::onPre/DrawPhysics`。

static ORIG_PAD: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());
static ORIG_IN_PAD: AtomicPtr<c_void> = AtomicPtr::new(core::ptr::null_mut());

unsafe extern "C" fn fake_pad(_this: *mut c_void) -> c_int {
    0
}

unsafe extern "C" fn fake_in_pad(_this: *mut c_void) -> c_int {
    0
}

static OPENGL_HOOKED: AtomicBool = AtomicBool::new(false);

/// 渲染引擎加载后安装两处 hook；幂等。
fn hook_engine(handle: *mut c_void) {
    if OPENGL_HOOKED.swap(true, Ordering::AcqRel) {
        return;
    }
    let targets: [(&str, *mut c_void, &AtomicPtr<c_void>); 2] = [
        ("_ZNK11DeviceUtils11isPadDeviceEv", fake_pad as *mut c_void, &ORIG_PAD),
        ("_ZNK11DeviceUtils11isInPadModeEv", fake_in_pad as *mut c_void, &ORIG_IN_PAD),
    ];
    for (symbol, replace, backup) in targets {
        let target = lookup(handle, symbol);
        if target.is_null() {
            log(&format!("symbol not found: {symbol}"));
            continue;
        }
        match install_hook(target, replace) {
            Ok(orig) => {
                backup.store(orig, Ordering::Release);
                log(&format!("hooked {symbol}"));
            }
            Err(code) => log(&format!("hook {symbol} failed: {code}")),
        }
    }
}

// =====================================================================
// AOT 签名补丁引擎
// ---------------------------------------------------------------------
// 目标：不依赖函数符号，对已加载的 ELF（天气的 Dart AOT `libapp.so`）按“字节 +
// 掩码”特征定位目标函数，并改写其中的分支/立即数。这是 HomeTweaks
// （com.miui.home.tweaks）「hook Dart 层」所用的技术。
//
// 流程：dl_iterate_phdr 找模块 → 可执行段内扫描签名 → 相对偏移定位 4 字节指令
//       → 从 /proc/self/maps 读取原页权限 → 临时加 W → 校验原值 → 写入新值
//       → 刷 ICache → 恢复原页权限。
//
// SIGS 中每条对应「某版本的一次补丁」；不匹配时原值校验失败会安全跳过。
// 当前天气版本尚未产出可用签名，故表为空（基础设施就绪，见逆向文档 §6）。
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
    fn getauxval(type_: usize) -> usize;
}

#[cfg(test)]
#[no_mangle]
unsafe extern "C" fn dl_iterate_phdr(_cb: DlIteratePhdrCallback, _data: *mut c_void) -> c_int {
    0
}

#[cfg(test)]
#[no_mangle]
unsafe extern "C" fn mprotect(_addr: *mut c_void, _len: usize, _prot: c_int) -> c_int {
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

/// 当前要查找的模块名后缀（仅在 `dl_iterate_phdr` 调用期间有效）。
static TARGET_NAME: AtomicPtr<c_char> = AtomicPtr::new(core::ptr::null_mut());

/// 一次补丁：相对签名起点的偏移 + 期望原值 + 新值。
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

// ---- 签名表：按当前版本硬编码，版本变更即失效（见逆向文档 §6） ----
//
// 「渐进模糊」解锁：`PassBlurWindow`（`libweather_app.so`）用 `effective_tablet`
// 决定是否走平板/降级分支；该函数（vaddr 0x32b3f0）逻辑为
// `MiuiOsBuild_is_tablet() || (persist.sys.<prop>==2 && ...)`，平板恒返回 true，
// 于是 PassBlur（渐进模糊）不启用。把它入口改成 `mov w0,#0; ret`（恒返回 false），
// 即强制 `effective_tablet=false`，放行手机分支。
static WEATHER_TABLET_BYTES: &[u8] = &[
    0xfd, 0x7b, 0xbd, 0xa9, // stp x29, x30, [sp, #-0x30]!
    0xf5, 0x0b, 0x00, 0xf9, // str x21, [sp, #0x10]
    0xf4, 0x4f, 0x02, 0xa9, // stp x20, x19, [sp, #0x20]
    0xfd, 0x03, 0x00, 0x91, // mov x29, sp
    0xf3, 0x03, 0x00, 0xaa, // mov x19, x0
    0xe3, 0x3b, 0x0c, 0x94, // bl MiuiOsBuild_new@plt
];
static WEATHER_TABLET_PATCHES: &[AotPatch] = &[
    AotPatch { offset: 0, expected: 0xa9bd7bfd, replacement: 0x52800000 }, // mov w0, #0
    AotPatch { offset: 4, expected: 0xf9000bf5, replacement: 0xd65f03c0 }, // ret
];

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

const WEATHER_AOT_INDEX: usize = 0;
const HOME_AOT_INDEX: usize = 1;
const HOME_AOT_LEGACY_INDEX: usize = 2;
const HOME_AOT_1036_INDEX: usize = 3;
const HOME_AOT_INDICES: [usize; 3] = [
    HOME_AOT_INDEX,
    HOME_AOT_LEGACY_INDEX,
    HOME_AOT_1036_INDEX,
];

static AOT_SIGNATURES: &[AotSignature] = &[
    AotSignature {
        name: "weather-effective-tablet",
        module: "libweather_app.so",
        bytes: WEATHER_TABLET_BYTES,
        mask: M_ALL,
        patches: WEATHER_TABLET_PATCHES,
    },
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
static AOT_APPLIED: [AtomicBool; 4] = [
    AtomicBool::new(false),
    AtomicBool::new(false),
    AtomicBool::new(false),
    AtomicBool::new(false),
];
/// 串行化 AOT 补丁的定位、校验、写入与标记，避免并发重复写入或交叉回滚。
static AOT_LOCK: Mutex<()> = Mutex::new(());
/// 桌面补丁的定位/启用/恢复串行化；保证 `MOD_*` 扫描上下文不被并发覆盖。
static HOME_LOCK: Mutex<()> = Mutex::new(());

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

/// 查找指定模块（按名后缀），返回 `(load_base, exec_addr, exec_len)`；未找到返回 0。
fn find_module(suffix: &str) -> (usize, usize, usize) {
    MOD_BASE.store(0, Ordering::Release);
    MOD_EXEC.store(0, Ordering::Release);
    MOD_EXEC_LEN.store(0, Ordering::Release);
    let name = cstring(suffix);
    TARGET_NAME.store(name.as_ptr() as *mut c_char, Ordering::Release);
    unsafe { dl_iterate_phdr(phdr_cb, core::ptr::null_mut()) };
    (
        MOD_BASE.load(Ordering::Acquire),
        MOD_EXEC.load(Ordering::Acquire),
        MOD_EXEC_LEN.load(Ordering::Acquire),
    )
}

/// 记录目标模块的 load base 与可执行段范围。
unsafe extern "C" fn phdr_cb(info: *mut DlPhdrInfo, _size: usize, _data: *mut c_void) -> c_int {
    let info = unsafe { &*info };
    if info.dlpi_name.is_null() {
        return 0;
    }
    let target = TARGET_NAME.load(Ordering::Acquire);
    if target.is_null() {
        return 0;
    }
    let target = unsafe { CStr::from_ptr(target) }.to_bytes();
    let name = unsafe { CStr::from_ptr(info.dlpi_name) }.to_bytes();
    if name.len() < target.len() || &name[name.len() - target.len()..] != target {
        return 0;
    }
    MOD_BASE.store(info.dlpi_addr, Ordering::Release);
    for i in 0..info.dlpi_phnum as usize {
        let ph = unsafe { &*info.dlpi_phdr.add(i) };
        if ph.p_type == PT_LOAD && (ph.p_flags & PF_X) != 0 {
            MOD_EXEC.store(info.dlpi_addr + ph.p_vaddr as usize, Ordering::Release);
            MOD_EXEC_LEN.store(ph.p_memsz as usize, Ordering::Release);
            break;
        }
    }
    1
}

/// 在可执行段内按签名扫描，返回命中地址。
fn scan_signature(sig: &AotSignature) -> *mut u8 {
    let start = MOD_EXEC.load(Ordering::Acquire) as *const u8;
    let len = MOD_EXEC_LEN.load(Ordering::Acquire);
    let n = sig.bytes.len();
    if start.is_null() || len == 0 || n == 0 || sig.mask.len() != n {
        return core::ptr::null_mut();
    }
    let limit = len.saturating_sub(n);
    let mut i = 0usize;
    while i <= limit {
        let mut ok = true;
        let mut j = 0usize;
        while j < n {
            // SAFETY: i+j < len 由 limit 保证。
            let cur = unsafe { *start.add(i + j) };
            if (sig.mask[j] & cur) != (sig.mask[j] & sig.bytes[j]) {
                ok = false;
                break;
            }
            j += 1;
        }
        if ok {
            return unsafe { start.add(i) as *mut u8 };
        }
        i += 4; // AArch64 指令 4 字节对齐
    }
    core::ptr::null_mut()
}

/// 刷新指令缓存（AArch64）。
#[cfg(target_arch = "aarch64")]
unsafe fn flush_icache(begin: usize, end: usize) {
    let mut addr = begin & !63usize;
    while addr < end {
        unsafe { core::arch::asm!("dc cvau, {a}", a = in(reg) addr, options(nostack, preserves_flags)) };
        addr += 64;
    }
    unsafe { core::arch::asm!("dsb ish", options(nostack, preserves_flags)) };
    let mut addr = begin & !63usize;
    while addr < end {
        unsafe { core::arch::asm!("ic ivau, {a}", a = in(reg) addr, options(nostack, preserves_flags)) };
        addr += 64;
    }
    unsafe { core::arch::asm!("dsb ish", options(nostack, preserves_flags)) };
    unsafe { core::arch::asm!("isb", options(nostack, preserves_flags)) };
}

#[cfg(not(target_arch = "aarch64"))]
unsafe fn flush_icache(_begin: usize, _end: usize) {
    core::sync::atomic::compiler_fence(Ordering::SeqCst);
}

fn page_size() -> usize {
    let size = unsafe { getauxval(AT_PAGESZ) };
    if size.is_power_of_two() && size >= 4096 {
        size
    } else {
        4096
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct MappingInfo {
    start: usize,
    end: usize,
    prot: c_int,
}

/// 从 `/proc/self/maps` 读取包含 `addr` 的映射范围与权限。
fn mapping_info(addr: usize) -> Option<MappingInfo> {
    let maps = std::fs::read_to_string("/proc/self/maps").ok()?;
    for line in maps.lines() {
        let mut fields = line.split_whitespace();
        let Some(range) = fields.next() else { continue };
        let Some(perms) = fields.next() else { continue };
        let Some((start_s, end_s)) = range.split_once('-') else { continue };
        let Ok(start) = usize::from_str_radix(start_s, 16) else { continue };
        let Ok(end) = usize::from_str_radix(end_s, 16) else { continue };
        if addr < start || addr >= end {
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
    fn read_u32(&self, addr: usize) -> u32;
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
        unsafe { mprotect(addr as *mut c_void, len, prot) }
    }

    fn read_u32(&self, addr: usize) -> u32 {
        unsafe { core::ptr::read_volatile(addr as *const u32) }
    }

    fn write_u32(&self, addr: usize, value: u32) {
        unsafe { core::ptr::write_volatile(addr as *mut u32, value) };
    }

    fn flush_icache(&self, begin: usize, end: usize) {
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

/// 恢复单页原权限；失败重试一次并记录日志（保留上一版恢复逻辑）。
fn restore_page<B: PatchBackend>(backend: &B, page: &PlannedPage) -> bool {
    let mut restore = backend.mprotect(page.start, page.len, page.original);
    if restore != 0 {
        backend.log(&format!(
            "AOT: mprotect restore 0x{:x} prot={} failed: {restore}, retrying",
            page.start, page.original
        ));
        restore = backend.mprotect(page.start, page.len, page.original);
    }
    if restore != 0 {
        backend.log(&format!(
            "AOT: mprotect restore 0x{:x} prot={} failed: {restore}",
            page.start, page.original
        ));
        return false;
    }
    true
}

/// 事务化改写一条签名的全部补丁（应用=expected→replacement，恢复=replacement→expected）。
/// 要求全部目标位于同一页，跨页直接拒绝；写后校验，失败回滚，原权限恢复成功才返回 true。
fn rewrite_signature_patches<B: PatchBackend>(
    sig: &AotSignature,
    hit: *mut u8,
    exec: usize,
    exec_len: usize,
    backend: &B,
    forward: bool,
) -> bool {
    let hit_addr = hit as usize;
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
    if sig.patches.is_empty() {
        backend.log(&format!("AOT: {} validation failed: empty patch set", sig.name));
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
        if patches
            .iter()
            .any(|prev| addr < prev.addr + 4 && prev.addr < target_end)
        {
            backend.log(&format!(
                "AOT: {} validation failed: overlapping patches at 0x{addr:x}",
                sig.name
            ));
            return false;
        }
        let (from_val, to_val) = if forward {
            (p.expected, p.replacement)
        } else {
            (p.replacement, p.expected)
        };
        let cur = backend.read_u32(addr);
        if cur != from_val {
            backend.log(&format!(
                "AOT: {} validation failed at 0x{addr:x}: expected 0x{from_val:08x}, got 0x{cur:08x}",
                sig.name
            ));
            return false;
        }
        patches.push(PlannedPatch {
            addr,
            expected: from_val,
            replacement: to_val,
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
    let page_info = PlannedPage {
        start: page_start,
        len: page,
        original: first_map.prot,
    };

    // 权限阶段 1：临时加 W；失败不写入任何指令。
    let rc = backend.mprotect(page_info.start, page_info.len, page_info.original | PROT_WRITE);
    if rc != 0 {
        backend.log(&format!(
            "AOT: mprotect add-write 0x{:x} len=0x{:x} failed: {rc}",
            page_info.start, page_info.len
        ));
        return false;
    }

    // 权限阶段 2：写入全部补丁并刷新指令缓存，然后回读校验实际字节。
    for pp in &patches {
        backend.write_u32(pp.addr, pp.replacement);
        backend.flush_icache(pp.addr, pp.addr + 4);
    }
    for pp in &patches {
        let after = backend.read_u32(pp.addr);
        if after != pp.replacement {
            backend.log(&format!(
                "AOT: {} verification failed at 0x{:x}: expected 0x{:08x}, got 0x{after:08x}",
                sig.name, pp.addr, pp.replacement
            ));
            for rp in patches.iter().rev() {
                backend.write_u32(rp.addr, rp.expected);
                backend.flush_icache(rp.addr, rp.addr + 4);
            }
            if !restore_page(backend, &page_info) {
                backend.log(&format!(
                    "AOT: {} rollback restored instructions but page 0x{:x} permissions remain writable",
                    sig.name, page_info.start
                ));
            }
            return false;
        }
    }

    // 权限阶段 3：恢复原权限；失败重试一次，仍失败则页保持可写，可直接回写原指令。
    if restore_page(backend, &page_info) {
        return true;
    }
    for pp in patches.iter().rev() {
        backend.write_u32(pp.addr, pp.expected);
        backend.flush_icache(pp.addr, pp.addr + 4);
    }
    if !restore_page(backend, &page_info) {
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
        log(&format!("AOT: {} patch failed, not marked applied", sig.name));
        return false;
    }
    applied.store(true, Ordering::Release);
    log(&format!(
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

/// 应用单条签名；目标模块未就绪或补丁失败时保留未应用状态，等下次回调重试。
fn apply_aot_signature(idx: usize) {
    let Some(sig) = AOT_SIGNATURES.get(idx) else {
        return;
    };
    execute_aot_signature(idx, sig, || {
        let (base, exec, exec_len) = find_module(sig.module);
        if base == 0 || exec == 0 {
            return None;
        }
        let hit = scan_signature(sig);
        if hit.is_null() {
            log(&format!(
                "AOT: {} not found in {} (base=0x{base:x}, exec=0x{exec:x}, len=0x{exec_len:x})",
                sig.name, sig.module
            ));
            return None;
        }
        Some((hit, exec, exec_len))
    });
}

/// 天气进程：按既有逻辑在模块就绪后应用天气补丁。
fn apply_weather_aot() {
    apply_aot_signature(WEATHER_AOT_INDEX);
}

/// 桌面模块首次定位到 libapp.so 的日志去重标记。
static HOME_MODULE_LOGGED: AtomicBool = AtomicBool::new(false);

/// 解析原生配置文件：只认 `home_hide_recents_world_circulate`，无文件/缺键/非法值均按关闭处理。
fn parse_home_native_config(text: &str) -> Result<Option<bool>, &'static str> {
    let mut value: Option<bool> = None;
    for raw in text.lines() {
        let line = raw.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let Some((raw_key, raw_value)) = line.split_once('=') else {
            continue;
        };
        if raw_key.trim() != HOME_CONFIG_KEY {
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
    Ok(value)
}

enum HomeConfigRead {
    Enabled(String),
    Disabled(String),
    Missing,
    Invalid(String, &'static str),
}

fn read_home_native_config(paths: &[&str]) -> HomeConfigRead {
    for path in paths {
        let Ok(text) = std::fs::read_to_string(path) else {
            continue;
        };
        return match parse_home_native_config(&text) {
            Ok(Some(true)) => HomeConfigRead::Enabled((*path).to_string()),
            Ok(Some(false)) => HomeConfigRead::Disabled((*path).to_string()),
            Ok(None) => HomeConfigRead::Invalid((*path).to_string(), "key missing"),
            Err(reason) => HomeConfigRead::Invalid((*path).to_string(), reason),
        };
    }
    HomeConfigRead::Missing
}

/// 纯原生桌面入口的配置读取：任何失败/缺省均 fail-closed 为关闭，并记录命中的路径与结果。
fn reload_home_native_config(trigger: &str) -> bool {
    let outcome = read_home_native_config(HOME_CONFIG_PATHS);
    match outcome {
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

/// 桌面进程：只有开关开启时才应用最近任务补丁。
/// 返回 HOME_STATUS_*，明确区分等待模块、版本未适配、补丁失败与已生效。
fn apply_home_aot() -> i32 {
    if !IS_HOME_PROCESS.load(Ordering::Acquire) {
        return HOME_STATUS_NOT_PROCESS;
    }
    if !HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire) {
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let _guard = match HOME_LOCK.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    let applied_idx = HOME_APPLIED_INDEX.load(Ordering::Acquire);
    if applied_idx != usize::MAX
        && AOT_APPLIED
            .get(applied_idx)
            .map(|flag| flag.load(Ordering::Acquire))
            .unwrap_or(false)
    {
        HOME_STATUS.store(HOME_STATUS_APPLIED as usize, Ordering::Release);
        return HOME_STATUS_APPLIED;
    }
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        let prev = HOME_STATUS.load(Ordering::Acquire) as i32;
        if prev != HOME_STATUS_WAITING_MODULE {
            log("home: libapp.so not loaded yet; waiting for load callback / retry");
        }
        HOME_STATUS.store(HOME_STATUS_WAITING_MODULE as usize, Ordering::Release);
        return HOME_STATUS_WAITING_MODULE;
    }
    if !HOME_MODULE_LOGGED.swap(true, Ordering::AcqRel) {
        log(&format!(
            "home: libapp.so found base=0x{base:x} exec=0x{exec:x} len=0x{exec_len:x}"
        ));
    }
    for idx in HOME_AOT_INDICES {
        let Some(sig) = AOT_SIGNATURES.get(idx) else {
            continue;
        };
        let hit = scan_signature(sig);
        if hit.is_null() {
            continue;
        }
        log(&format!(
            "home: signature matched {} at 0x{:x} (vaddr offset 0x{:x})",
            sig.name,
            hit as usize,
            (hit as usize).saturating_sub(base)
        ));
        let ok = execute_aot_signature(idx, sig, || Some((hit, exec, exec_len)));
        if ok || AOT_APPLIED[idx].load(Ordering::Acquire) {
            HOME_APPLIED_INDEX.store(idx, Ordering::Release);
            HOME_HIT_ADDR.store(hit as usize, Ordering::Release);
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
        return HOME_STATUS_PATCH_FAILED;
    }
    HOME_STATUS.store(HOME_STATUS_UNSUPPORTED as usize, Ordering::Release);
    log(&format!(
        "home: libapp.so loaded (base=0x{base:x}, exec_len=0x{exec_len:x}) but no supported signature matched; unsupported Home build, skipped"
    ));
    HOME_STATUS_UNSUPPORTED
}

/// 关闭开关时恢复原始指令（幂等）；成功/已关闭返回 DISABLED，恢复失败返回 PATCH_FAILED。
fn restore_home_aot() -> i32 {
    let _guard = match HOME_LOCK.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    let idx = HOME_APPLIED_INDEX.load(Ordering::Acquire);
    if idx == usize::MAX
        || !AOT_APPLIED
            .get(idx)
            .map(|flag| flag.load(Ordering::Acquire))
            .unwrap_or(false)
    {
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    let Some(sig) = AOT_SIGNATURES.get(idx) else {
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    };
    let hit = HOME_HIT_ADDR.load(Ordering::Acquire) as *mut u8;
    let (base, exec, exec_len) = find_module(HOME_APP_LIB);
    if base == 0 || exec == 0 {
        log("home: libapp.so not mapped during restore; clearing applied state");
        AOT_APPLIED[idx].store(false, Ordering::Release);
        HOME_APPLIED_INDEX.store(usize::MAX, Ordering::Release);
        HOME_HIT_ADDR.store(0, Ordering::Release);
        HOME_MODULE_LOGGED.store(false, Ordering::Release);
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        return HOME_STATUS_DISABLED;
    }
    if restore_signature_patches(sig, hit, exec, exec_len, &RealBackend) {
        AOT_APPLIED[idx].store(false, Ordering::Release);
        HOME_APPLIED_INDEX.store(usize::MAX, Ordering::Release);
        HOME_HIT_ADDR.store(0, Ordering::Release);
        HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
        log(&format!("home: original instructions restored via {}", sig.name));
        HOME_STATUS_DISABLED
    } else {
        HOME_STATUS.store(HOME_STATUS_PATCH_FAILED as usize, Ordering::Release);
        log("home: restore failed; patch state kept for retry");
        HOME_STATUS_PATCH_FAILED
    }
}

/// 载入回调：按进程类型处理对应库与 AOT 补丁。
unsafe extern "C" fn on_module_loaded(name: *const c_char, handle: *mut c_void) {
    if name.is_null() || handle.is_null() {
        return;
    }
    let lib_name = unsafe { CStr::from_ptr(name) }.to_string_lossy();
    if IS_WEATHER_PROCESS.load(Ordering::Acquire) {
        if lib_name.ends_with(OPENGL_LIB) {
            hook_engine(handle);
        }
        apply_weather_aot();
    }
    if IS_HOME_PROCESS.load(Ordering::Acquire) && lib_name.ends_with(HOME_APP_LIB) {
        let enabled = if HOME_CONFIG_FROM_JNI.load(Ordering::Acquire) {
            HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire)
        } else {
            reload_home_native_config("on_module_loaded")
        };
        if enabled {
            log("home: on_module_loaded received for libapp.so; config enabled, applying");
            apply_home_aot();
        } else {
            log("home: on_module_loaded received for libapp.so; config disabled");
            if HOME_APPLIED_INDEX.load(Ordering::Acquire) != usize::MAX {
                restore_home_aot();
            } else {
                HOME_STATUS.store(HOME_STATUS_DISABLED as usize, Ordering::Release);
            }
        }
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
    HOME_CONFIG_FROM_JNI.store(true, Ordering::Release);
    if enabled != 0 {
        if !HOME_HIDE_WORLD_CIRCULATE.swap(true, Ordering::AcqRel) {
            log("home: setHideWorldCirculate=true");
        }
        apply_home_aot()
    } else {
        if HOME_HIDE_WORLD_CIRCULATE.swap(false, Ordering::AcqRel) {
            log("home: setHideWorldCirculate=false");
        }
        restore_home_aot()
    }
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
        return None;
    }
    let entries = unsafe { &*entries };
    if let Some(hook) = entries.hook_func {
        HOOK.store(hook as *mut c_void, Ordering::Release);
    }
    if is_process(WEATHER_PROCESS) {
        IS_WEATHER_PROCESS.store(true, Ordering::Release);
        log(&format!("native_init called (weather), api version={}", entries.version));
        // 目标 Rust 库可能已先于本模块加载，这里先尝试一次 AOT 补丁。
        apply_weather_aot();
        return Some(on_module_loaded);
    }
    if is_process(HOME_PROCESS) {
        IS_HOME_PROCESS.store(true, Ordering::Release);
        log(&format!("native_init called (home), api version={}", entries.version));
        // 纯原生桌面（无 classes.dex）不会运行 Java 入口：这里直接读取 App 写入的配置文件。
        // 有 Java 入口时之后仍可通过 JNI 显式覆盖并触发恢复。
        let enabled = if HOME_CONFIG_FROM_JNI.load(Ordering::Acquire) {
            HOME_HIDE_WORLD_CIRCULATE.load(Ordering::Acquire)
        } else {
            reload_home_native_config("native_init")
        };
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
        return Some(on_module_loaded);
    }
    None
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

        fn read_u32(&self, addr: usize) -> u32 {
            unsafe { core::ptr::read_volatile(addr as *const u32) }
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
        unsafe { core::ptr::write_volatile(addr as *mut u32, value) };
    }

    fn read_word(addr: usize) -> u32 {
        unsafe { core::ptr::read_volatile(addr as *const u32) }
    }

    fn new_local_state() -> (Mutex<()>, [AtomicBool; 4]) {
        (
            Mutex::new(()),
            [
                AtomicBool::new(false),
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
        assert_eq!(AOT_SIGNATURES.len(), 4);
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
}
