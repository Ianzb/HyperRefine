# HyperRefine 接口文档

> **文档定位**
> - 负责：接口契约、函数 / 类签名、配置系统行为、UI 组件参数、端到端接入顺序。
> - 不负责：仓库导览与文件地图（见 [`STRUCTURE.md`](STRUCTURE.md)）、真机 adb / 逆向 / 许可证（见 [`WORKFLOW.md`](WORKFLOW.md)）、二次开发标识清单（见 [`CUSTOMIZE.md`](CUSTOMIZE.md)）。
> - 前置：先读 [`STRUCTURE.md`](STRUCTURE.md) §4–5 确认要改的文件链；本文 §7 是接线细节的唯一来源。

本文档描述模板对外暴露的全部接口，按模块划分：Hook 封装、DexKit 缓存、配置系统、服务与状态、UI 组件、二级页面模板，以及接入步骤。

- 模块结构：`:app`（UI + 服务绑定 + 配置）与 `:hook`（libxposed 入口 + Hook 封装 + 原生 Hook 封装 + DexKit）
- 底层：`io.github.libxposed:api:102.0.0`（compileOnly）、`io.github.libxposed:service:102.0.0`、`org.luckypray:dexkit:2.3.1`
- UI：`top.yukonga.miuix.kmp`

---

## 目录

1. [Hook 封装（`:hook`）](#1-hook-封装hook)
2. [DexKit 缓存（`:hook`）](#2-dexkit-缓存hook)
3. [配置系统（`:app`）](#3-配置系统app)
4. [服务与状态（`:app`）](#4-服务与状态app)
5. [UI 组件（`:app`）](#5-ui-组件app)
6. [二级页面模板](#6-二级页面模板)
7. [接入步骤](#7-接入步骤)
8. [关键文件索引](#8-关键文件索引)

---

## 1. Hook 封装（`:hook`）

包名：`cn.ianzb.hyperrefine.hook`

模板把 Hook 分为两类，命名与落点严格区分：

| 类别 | 作用对象 | 入口 | 封装 | 声明文件 |
|---|---|---|---|---|
| **JavaHook** | ART 方法调用 | `XposedModule` | `HookHelper` + `BaseHook` | `META-INF/xposed/java_init.list` |
| **NativeHook** | 机器码 / 符号 / 函数表 | `native_init` | `NativeHookHelper` + `BaseNativeHook` | `META-INF/xposed/native_init.list` |

两者共用同一套「开关配置、安全模式、版本筛选、设备筛选」链路；区别仅在于 Hook 代码写在 Java/Kotlin 还是原生库。选择依据见 [原生 Hook 指南 · 两种 Hook 的区别](NATIVE_HOOK.md#0-两种-hook-的区别)。

### 1.1 `HookHelper`

`object`，对 libxposed `XposedInterface` 的二次封装。所有创建的 `HookHandle` 会自动登记到 `HookRegistry`。

```kotlin
object HookHelper {
    fun init(module: XposedInterface)            // 由 XposedEntry 调用，勿手动调用
    fun log(message: String)
    fun log(message: String, throwable: Throwable)

    // 基础挂载
    fun intercept(
        executable: Executable,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
        mode: ExceptionMode = ExceptionMode.DEFAULT,
        hooker: Hooker,
    ): HookHandle

    fun hookBefore(executable: Executable, priority: Int = XposedInterface.PRIORITY_DEFAULT, callback: (HookParam) -> Unit): HookHandle
    fun hookAfter(executable: Executable, priority: Int = XposedInterface.PRIORITY_DEFAULT, callback: (HookParam) -> Unit): HookHandle
    fun hookReplace(executable: Executable, priority: Int = XposedInterface.PRIORITY_DEFAULT, callback: (HookParam) -> Any?): HookHandle
    fun hookClassInitializer(clazz: Class<*>, priority: Int = XposedInterface.PRIORITY_DEFAULT, callback: (HookParam) -> Unit): HookHandle

    // 查找并挂载
    fun findAndHookMethod(clazz: Class<*>, methodName: String, vararg parameterTypes: Class<*>, callback: (HookParam) -> Unit): HookHandle
    fun findAndHookMethodAfter(clazz: Class<*>, methodName: String, vararg parameterTypes: Class<*>, callback: (HookParam) -> Unit): HookHandle
    fun findAndHookMethodReplace(clazz: Class<*>, methodName: String, vararg parameterTypes: Class<*>, callback: (HookParam) -> Any?): HookHandle
    fun findAndHookMethod(className: String, classLoader: ClassLoader?, methodName: String, vararg parameterTypes: Class<*>, callback: (HookParam) -> Unit): HookHandle
    fun findAndHookConstructor(clazz: Class<*>, vararg parameterTypes: Class<*>, callback: (HookParam) -> Unit): HookHandle
    fun findAndHookConstructorAfter(clazz: Class<*>, vararg parameterTypes: Class<*>, callback: (HookParam) -> Unit): HookHandle
    fun hookAllMethods(clazz: Class<*>, methodName: String, callback: (HookParam) -> Unit): List<HookHandle>
    fun hookAllConstructors(clazz: Class<*>, callback: (HookParam) -> Unit): List<HookHandle>

    // 调用原方法
    fun invokeOriginal(method: Method, thisObject: Any?, vararg args: Any?): Any?
    fun invokeOriginal(constructor: Constructor<*>, vararg args: Any?): Any?
}
```

### 1.2 `HookParam`

```kotlin
class HookParam(
    val executable: Any?,       // Method / Constructor / Class（<clinit>）
    val thisObject: Any?,
    val args: List<Any?>,
) {
    var result: Any?
    var hasResult: Boolean
    fun setResultValue(value: Any?)   // 在 hookBefore 中设置可跳过原方法
}
```

### 1.3 `HookRegistry`

```kotlin
object HookRegistry {
    fun register(handle: HookHandle)
    fun unhookAll()     // 卸载时统一调用
    fun size(): Int
}
```

### 1.4 `Reflect`

常用反射工具：

```kotlin
object Reflect {
    fun findClass(name: String, classLoader: ClassLoader? = null): Class<*>
    fun findClassIfExists(name: String, classLoader: ClassLoader? = null): Class<*>?
    fun findMethod(clazz: Class<*>, name: String, vararg parameterTypes: Class<*>): Method
    fun findMethodIfExists(clazz: Class<*>, name: String, vararg parameterTypes: Class<*>): Method?
    fun findField(clazz: Class<*>, name: String): Field
    fun callMethod(instance: Any, name: String, vararg args: Any?): Any?
    fun callStaticMethod(clazz: Class<*>, name: String, vararg args: Any?): Any?
    fun getObjectField(instance: Any, name: String): Any?
    fun setObjectField(instance: Any, name: String, value: Any?)
    fun getStaticObjectField(clazz: Class<*>, name: String): Any?
    fun setStaticObjectField(clazz: Class<*>, name: String, value: Any?)
    fun newInstance(clazz: Class<*>, vararg args: Any?): Any
}
```

### 1.5 `BaseHook`

单条 Hook 规则基类。

```kotlin
abstract class BaseHook {
    open val tag: String            // 默认类名
    open val key: String            // 配置键 / 状态标识，默认类名
    open fun useDexKit(): Boolean = false
    open fun initDexKit(): Boolean = true
    open fun init()

    // 当前目标包信息，由 BaseLoad 在安装前注入，可在 init() 中读取（如 target.classLoader）
    protected lateinit var target: PackageTarget

    // DexKit 辅助（仅在 initDexKit 中调用）
    protected fun <T> requiredMember(key: String, finder: IDexKit): T
    protected fun <T> requiredMemberList(key: String, finder: IDexKitList): List<T>
    protected fun <T> optionalMember(key: String, finder: IDexKit): T?
    protected fun <T> optionalMemberList(key: String, finder: IDexKitList): List<T>
}
```

> **`init()` 时机红线**：`onPackageReady` / `init()` 早于目标进程 `Application` 创建与 `Context` 就绪（libxposed 在创建 ClassLoader 阶段回调）。禁止在 `init()` 中直接调用依赖 `Context` 的目标方法、读取 telephony / system 服务实例或主动触发目标业务类的 `<clinit>`。`<clinit>` 在此阶段失败（例如内部 `Context.getSystemService` 因 null Context 抛 NPE）会使相关类被 ART 永久标记为初始化失败，`catch`/`runCatching` 只能接住第一次异常，随后系统正常流程调用到这些类时会抛 `NoClassDefFoundError` 导致目标进程崩溃循环。所有此类业务调用必须放进 Hook 回调内并捕获 `Throwable` 兜底。

### 1.6 `BaseLoad`

按目标包组织的一组 Hook。

```kotlin
abstract class BaseLoad {
    abstract val targetPackages: List<String>
    protected open fun onPackageLoaded(target: PackageTarget)
    protected fun initHook(hook: BaseHook, enabled: Boolean)   // 声明本包需要的 hook
    fun onPackageReady(target: PackageTarget)                  // 由框架调用
}
```

### 1.7 `HookEntryRegistry`

目标包注册表，新增目标时在此登记。

```kotlin
object HookEntryRegistry {
    fun loadsFor(packageName: String): List<BaseLoad>
    fun all(): List<BaseLoad>
}
```

### 1.8 `PackageTarget`

```kotlin
class PackageTarget(
    val packageName: String,
    val processName: String,
    val applicationInfo: ApplicationInfo?,
    val classLoader: ClassLoader?,
    val isSystemServer: Boolean,
)
```

### 1.9 `XposedEntry`

`io.github.libxposed.api.XposedModule` 入口，声明于 `hook/src/main/resources/META-INF/xposed/java_init.list`。

生命周期：

| 回调 | 说明 |
|---|---|
| `onModuleLoaded` | 初始化 `HookHelper` / `HookPrefs` / `SafeModeManager` |
| `onPackageReady` | 安全模式检查、在 Hook 初始化前上报进程启动信号，再按包分发 `BaseLoad.onPackageReady` 并上报生效状态 |
| `onSystemServerStarting` | `system_server` 安全模式检查、在 Hook 初始化前上报进程启动信号，再分发系统服务 Load 并上报生效状态 |

### 1.10 原生 Hook 封装

包名：`cn.ianzb.hyperrefine.hook.nativehook`。与 [1.1 `HookHelper`](#11-hookhelper) 对称，负责把原生库「声明 / 加载 / 开关 / 状态」接进模板链路；真正的 hook 由原生库导出的 `native_init` 完成。完整原理与工作流见 [原生 Hook 指南](NATIVE_HOOK.md)，行为与安全红线见 [NativeHook 实现规范](NATIVE_HOOK_SPEC.md)。

```kotlin
data class NativeLibrarySpec(
    val libraryName: String,                 // "native_hook" 或 "libnative_hook.so" 均可
    val key: String = "native_$libraryName", // 状态 / 配置键
    val required: Boolean = true,            // 加载失败是否判定规则失败
    val description: String = "",
)

object NativeHookHelper {
    fun load(spec: NativeLibrarySpec): Boolean
    fun load(libraryName: String, key: String = libraryName, required: Boolean = true): Boolean
    fun loaded(): List<NativeLibrarySpec>
    fun isLoaded(libraryName: String): Boolean
    fun size(): Int
}

abstract class BaseNativeHook {
    abstract val libraryName: String
    open val key: String get() = "native_$libraryName"
    open val required: Boolean get() = true
    open val description: String get() = ""
    fun install(): Boolean
}
```

`BaseLoad` 新增声明入口（与 `initHook` 对称）：

```kotlin
fun initNativeHook(hook: BaseNativeHook, enabled: Boolean)
```

用法：

```kotlin
class MyLoad : BaseLoad() {
    override val targetPackages = listOf("com.example.target")
    override fun onPackageLoaded(target: PackageTarget) {
        initNativeHook(MyNativeHook(), HookPrefs.getBoolean(MyNativeHook.KEY, false))
    }
}
```

原生侧入口契约（Rust，导出 C ABI）见 `hook/src/main/rust/nativehook/src/lib.rs`；`.so` 文件名需写入 `META-INF/xposed/native_init.list`；用 `cargo-ndk` 构建，Gradle 不参与 Rust 编译。完整流程见 [原生 Hook 指南](NATIVE_HOOK.md)，行为与安全红线见 [NativeHook 实现规范](NATIVE_HOOK_SPEC.md)。

### 1.11 版本筛选（`HookVersionGate`）

包名：`cn.ianzb.hyperrefine.hook.rule`。为所有 Hook 封装（JavaHook 与 NativeHook）提供统一的版本筛选，支持 `>` `<` 比较、多重规则（AND / OR），可按 **Android / HyperOS / MIUI / 指定应用版本** 应用不同 Hook 代码。

```kotlin
// 1) 整体门禁：不满足则整条规则跳过（不安装、不记录失败）
override val versionGate = hookVersionGate {
    android { ge("35") }
    hyperOs { range("1.0", "2.0") }
    app("com.miui.home") { gt("8.01.02.7709") }
}

// 2) 版本分支：不同版本区间执行不同 Hook 代码（按声明顺序命中第一个）
override val variants = listOf(
    hookVariant("new", { app("com.miui.home") { ge("8.01.02.7709") } }) {
        // 新版本：按指令签名定位
    },
    hookVariant("legacy", { app("com.miui.home") { lt("8.01.02.7709") } }) {
        // 旧版本：按类名定位
    },
)
```

| 元素 | 说明 |
|---|---|
| `hookVersionGate(mode) { ... }` | 构建门禁；`mode` 为 `MatchMode.ALL`（默认，AND）或 `ANY`（OR） |
| `android {}` / `hyperOs {}` / `miui {}` / `app(pkg) {}` | 选择版本来源 |
| `gt/ge/lt/le/eq/ne(value)` / `range(min, max)` | 比较运算（`range` 为闭区间） |
| `VersionRule(source, op, value, value2, packageName)` | 单条约束，可 `builder.rule(...)` 直接加入 |
| `hookVariant(name, mode) { gate } { body }` | 版本分支；`variants` 非空但全部不匹配时抛出 `HookSkippedException` |

- **JavaHook**：`BaseHook.versionGate` / `BaseHook.variants`，由 `BaseLoad` 在安装前判定；跳过时状态留空（UI 视为未应用）。
- **NativeHook**：`BaseNativeHook.versionGate`，不满足时不会把原生库载入目标进程。
- 版本值采用宽松比较（数字段按数值、文本段按字典序），可正确处理 `8.01.02.7722-260904-...-R`、`OS4.0.0.33.XPMCNXM`、`35` 等形态。
- 应用版本通过当前进程的 `PackageManager` 解析；解析不到时按空值处理（此时 `app {}` 规则不命中）。

### 1.12 设备筛选（`DeviceScope`）

包名：`cn.ianzb.hyperrefine.hook.device`。所有 Hook 封装默认**各设备通用**；需要按设备区分时声明 `deviceScope`（白名单），不匹配即跳过该规则（不安装、不记录失败）。

```kotlin
// JavaHook
override val deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD)

// NativeHook
override val deviceScope = setOf(DeviceType.PAD)

// 版本分支里也可按设备区分
override val variants = listOf(
    hookVariant("pad", setOf(DeviceType.PAD), gate = { app("com.miui.home") { ge("8.01.02.7709") } }) { /* 平板 */ },
    hookVariant("others", { app("com.miui.home") { ge("8.01.02.7709") } }) { /* 其余设备 */ },
)
```

| 元素 | 说明 |
|---|---|
| `DeviceType.PHONE` / `PAD` / `FOLD` | 手机 / 平板 / 折叠屏 |
| `BaseHook.deviceScope` / `BaseNativeHook.deviceScope` | 设备白名单；null / 空 = 各设备通用 |
| `hookVariant(name, devices) { gate } { body }` | 按设备（可叠加版本）选择分支 |
| `DeviceContext.current` | 运行期设备上下文（`type`、`isFoldable`、`isFlip`、`isTablet`、`smallestWidthDp` 等） |

**判定方式**：

- 平板：`miui.os.Build.IS_TABLET`，回退 `Resources.getSystem().configuration.smallestScreenWidthDp >= 600`；
- 折叠屏：`persist.sys.multi_display_type` 低 4 位（2 后屏 / 3 内折 / 4 翻盖 / 5 外折），回退 `persist.sys.muiltdisplay_type`（1 后屏 / 2 内折）；
- 归类优先级：MIUI 平板标记 → 折叠屏 → 宽度 ≥ 600dp → 手机（避免展开态折叠屏被误判为平板）。

hook 代码内需要按设备分支时，直接读 `DeviceContext.current.type`。

**手动覆盖**：设置页「模块 → 当前设备类型」提供 `默认（<模块判定>）` / `手机` / `平板` / `折叠屏` 四项。覆盖值存于配置键 `device_type`（`auto` / `phone` / `pad` / `fold`），经 `PrefsStore` 同步到远程偏好，hook 进程由 `DeviceContext.current` 读取生效；`默认` 即使用 `DeviceContext.detected`。修改后需重启目标进程。

### 1.13 设备互联功能（`connect` 包）

包名：`cn.ianzb.hyperrefine.hook.connect`。移植自 [HyperConnectToolkit](https://github.com/silverpoetry/HyperConnectToolkit)（Apache-2.0，见应用内「第三方许可」页），目标为 `com.milink.service` 与 `com.xiaomi.mirror`。

| 类 | 目标进程 | 作用 |
|---|---|---|
| `MiLinkLoad` | `com.milink.service`（按进程路由） | 分发以下三条 |
| `MiLinkDiscoveryHook` | `com.milink.service:ui` | 本机发现前置检查的 Cast 位深度绕过（仅平板） |
| `MiLinkNotificationFlowHook` | `com.milink.crossdeviceservice` | 通知点击桥接为原生 `PIN_APP`，并吞掉成对的重复被动串流命令（仅平板） |
| `MiLinkMultiChannelHook` | `com.milink.service:core` | 通道上限 1 → 2 + `HostNotBound(215)` 官方绑定修复 |
| `XiaomiMirrorLoad` / `PortraitStreamingHook` | `com.xiaomi.mirror` | 首包尺寸纠正 + sink Activity 方向放开（仅平板） |

- 纯判定逻辑抽到 `CompatibilityPolicy`，结构适配器为 `ChannelLimitPolicy` / `HostBindingRepair` / `NotificationClickSession`，便于独立测试。
- 各功能为独立 `BaseHook`：反射解析失败即抛错、不安装、不回报状态（fail-closed 失败隔离）。
- 配置键统一定义在 `ConnectKeys`（与 App 侧 `OptionSpec.key` 共用）。

### 1.14 输入法 / 窗口材质类 Hook 规范

适用于自带窗口渲染器的输入法（如 `com.xiaomi.type`）、系统界面材质、圆角与模糊类需求。
首要原则：**复用官方状态谓词和官方绘制入口，不复制渲染层**。自己往 Window 上叠一个
`View`、`RenderEffect` 或悬浮窗，通常会与官方层级、输入法 Insets、窗口动画互相打架。

以超级小爱输入法 `0.2.1246` 的 `jb.f0`（HyperMaterialHelper）为例：

| 成员 | 含义 |
|---|---|
| `w` | 当前输入框所属包名 |
| `x` | 包名 → 材质版本允许表 |
| `y` | 包名 → 材质版本黑名单 |
| `z` | 当前包名是否命中圆角名单；`g()` 读取，`e0` / `u1` 据此决定上边缘圆角 |
| `f` | 当前是否已启用材质；`h()` 读取 |
| `v` | 平台能力位（系统模糊开关是否可用） |

`k()` 会在 `onStartInput` / `onStartInputView` / `onWindowShown` 等时机按当前包名重算上述状态；
`o9.e.a("hyper_material_enabled", true)` 是输入法设置里的「高级材质」总开关。官方用包名允许表
决定哪些应用启用，因此“只在部分官方应用生效”不是绘制差异，而是**状态谓词差异**。

正确接法（`VoiceAssistImeMaterialHook` 即此模式）：

0. 优先 hook 两个布尔谓词：`h()`（是否启用材质）与 `g()`（是否命中圆角名单）。它们直接决定
   官方是否创建透明材质层、`e0` / `u1` 是否取顶部圆角；字段表只用于扩展允许列表，字段解析
   失败时仍保留这两条谓词 Hook。
1. `k()` **before**：把 `w` 以版本 `1` 写入 `x`，从 `y` 删除；让官方
   `k()` 自己完成材质状态、透明层、模糊与圆角的全部计算。`v` 同时反映系统“背景模糊”
   总开关，**不要强行置 true**，否则系统未开模糊时会留下没有真实模糊的透明层。
2. 只对 `hyper_material_enabled` 这一个 key 拦截 `o9.e.a(String, Boolean)`，让模块开关可以覆盖
   输入法设置里的总开关；不要替换整个偏好读取方法。
3. `k()` **after**：把 `z` / `f` 置为 `true`，并对官方材质 `View`（`j`）调用
   `invalidateOutline()`；OutlineProvider 的圆角只在 invalidate 后重新取值。
4. `g()` 只影响形状，不能替代允许表；如果只 hook `g()`，材质层可能仍不会创建。
5. **禁止**用 `InputMonitor`、`InputManager.injectInputEvent`、透明悬浮窗或自建 `RenderEffect`
   去“补”输入法效果：既拿不到已经开始的输入手势，也会造成输入分发超时 / ANR。

生命周期与安全要求：

- `invalidateOutline()` 必须回主线程（非主线程用 `View.post`）。
- 只改当前 helper 实例的字段，不修改系统 Settings、不写目标应用偏好。
- 混淆类名 / 字段名随版本变化，必须 `versionGate` + `findClassIfExists` + 字段解析失败即
  fail-closed（只记录日志，不向输入法进程抛异常）；定位信息只落本地逆向目录（见 [WORKFLOW](WORKFLOW.md)）。
- 开关默认关闭；关闭时完全不干预官方包名白名单。Hook 可以始终安装并在回调里实时读
  `HookPrefs`（后续切换免重启生效；模块首次安装 / 更新后仍需重启一次目标进程），此时不要给
  `OptionSpec.showStatus = true`，否则关闭状态也会显示「已生效」；若按启动开关决定是否安装，
  则必须在 UI 说明需要重启目标进程。

### 1.15 Hook 侧安全与稳定性策略

- `RotationOverridePolicy`（`systemserver/ServerDisplayWindow.kt`）：`ScreenRotationHook` 仅在开关开启时将 `areAllRotationsAllowed`、`getAllowAllRotations` 与 `mAllowAllRotations` 覆盖为允许全部旋转；关闭时保留原生返回值且不写字段。
- `BrowserUrlRecovery`（`browser/BrowserUrlRecovery.kt`）：单次遍历共享 `UrlTraversalGuard`，限制深度 4、节点 256、容器元素 256 与 extras / 查询参数数量；使用 `IdentityHashMap` 做循环引用检测。`BrowserIntentInterceptor` 的判定与重定向异常记录日志后回退原调用。
- `UnsafeField`（`passkey/UnsafeField.kt`）：`setBoolean` / `setInt` / `setObject` 仅在写入真正完成时返回 `true`；非静态字段 `target == null`、Unsafe 或偏移不可用、写入抛异常均返回 `false`。
- `PasskeyReturnCompatPolicy`（`passkey/PasskeySecurityCenterHook.kt`）：拦截默认配置写入时按被 Hook 方法的真实返回类型返回安全的未写入值（void 与引用类型为 `null`，boolean 为 `false`，数值与 char 为零值）；`PasskeyScannerHook` 仅挂载无参且返回 `String` 的 `getAppPackageName`，`PasskeySystemServerHook` 仅挂载返回 `ComponentName` 的 `getOemOverrideComponentName`，字段写入失败记录日志。
- `FidoPolicy` / `FidoAssetlinkGate` / `FidoAssetlinkCache`：`isAssetlinkVerifyUrl` 仅接受无 userInfo、host 非空的 HTTPS `/pass/verify/assetlink`（可带尾斜杠）；声明地址固定包含 `<rp>/.well-known/assetlinks.json`，额外地址只采信同域或子域 HTTPS 地址且最多 8 个。成功声明写入进程内 LRU 缓存（默认最多 32 条、TTL 10 分钟），失败不缓存。`FidoUnlockPasskeysHook` 在主线程只使用缓存判定并异步预热（单线程有界队列，溢出任务丢弃），缓存未命中时拒绝；后台线程保留联网校验。

---

## 2. DexKit 缓存（`:hook`）

包名：`cn.ianzb.hyperrefine.hook.dexkit`

### 2.1 `DexKit`

```kotlin
object DexKit {
    fun ready(target: PackageTarget, tag: String)
    fun <T> findMember(key: String, finder: IDexKit): T?
    fun <T> findMemberList(key: String, finder: IDexKitList): List<T>?
    fun close()
    fun clearAllCache()
}
```

### 2.2 `IDexKit` / `IDexKitList`

```kotlin
fun interface IDexKit {
    @Throws(ReflectiveOperationException::class)
    fun dexkit(bridge: DexKitBridge): BaseData
}

fun interface IDexKitList {
    @Throws(ReflectiveOperationException::class)
    fun dexkit(bridge: DexKitBridge): List<*>
}
```

### 2.3 `DexKitCacheManager`

```kotlin
object DexKitCacheManager {
    const val CACHE_DIR = "hyperrefine"
    const val CACHE_FILE = "dexkit_cache.json"

    fun init(target: PackageTarget, tag: String)
    fun <T> findMember(key: String, finder: IDexKit): T?
    fun <T> findMemberList(key: String, finder: IDexKitList): List<T>?
    fun releaseBridge()
    fun clearAllCache()
    fun deleteAllCacheFiles(context: Context, scopeList: Collection<String>?)
}
```

缓存文件位于目标应用 `dataDir/cache/hyperrefine/dexkit_cache.json`，写入时使用文件锁。

- `version` 由 `JsonFileCache.CACHE_VERSION` 控制，当前为 `2`。缓存结构或 finder 匹配语义发生不兼容变化时递增。
- `pkgVersion` 记录主 APK 和所有 split APK 的路径、大小与修改时间，并在能读取 `ApplicationInfo.longVersionCode` 时纳入完整的 64 位版本号。任一 APK 文件信息不可用时，本次只使用内存缓存。SystemUI 还校验 `osVersion`（`Build.VERSION.INCREMENTAL`）。
- 版本失配时丢弃过期快照。命中的单个成员或列表任一项反序列化、反射解析失败时，移除该键并重新执行一次 finder。全部成员解析成功后才写回，失败则向调用方传播异常。
- LSPosed 日志中的 `DexKit cache invalidated` 表示快照失效。`DexKit invalid cache entry` 记录失效键，随后通过 `DexKit refreshed cache entry` 或 `DexKit cache refresh failed` 确认重新查询的结果。

### 2.4 在 `BaseHook` 中使用

```kotlin
class MyHook : BaseHook() {
    override fun useDexKit() = true

    private lateinit var target: Method

    override fun initDexKit(): Boolean {
        target = requiredMember("TargetMethod") { bridge ->
            bridge.findMethod { name("doSomething") }.first()
        }
        return true
    }

    override fun init() {
        HookHelper.hookBefore(target) { param -> /* ... */ }
    }
}
```

### 2.5 清空缓存

App 侧通过 `RootHelper.deleteDexKitCache(scope, DexKitCacheManager.CACHE_DIR)` 以 `su` 删除各作用域应用缓存目录。包名与目录名先经 `RootCommandPolicy` 白名单格式校验并转义；框架别名 `system` / `android` / `system_server` 跳过，空列表、非法输入返回 `false` 并记录日志；命令执行超时 10 秒、输出最多 64 KiB。

> 是否具备 Root 权限由主页「模块状态」卡片标注，无需在文案中额外说明；无 Root 时该操作会失败。

---

## 3. 配置系统（`:app`）

包名：`cn.ianzb.hyperrefine.prefs`

### 3.1 `OptionSpec`（组件声明）

```kotlin
data class OptionSpec(
    val key: String,                    // 配置键（持久化时自动加 prefs_key_ 前缀）
    val type: OptionType,
    val titleRes: Int,
    val summaryRes: Int = 0,
    val defaultBoolean: Boolean = false,
    val defaultInt: Int = 0,
    val defaultFloat: Float = 0f,
    val defaultString: String = "",
    val entryResIds: List<Int> = emptyList(),   // 下拉 / 单选选项文本
    val entryValues: List<String> = emptyList(),
    val targetPackages: List<String> = emptyList(),
    val deviceScope: Set<DeviceType>? = null,   // 设备形态白名单；空 = 各设备通用（非白名单设备禁用不隐藏）
    val showStatus: Boolean = false,            // 标题后展示四态 Hook 徽标（等待启动 / 已生效 / 未生效 / 不可用）
    val dependsOn: String? = null,              // 依赖键（绑定机制）
    val dependsOnValue: Boolean = true,
    val masterKey: String? = null,              // 滑块主开关键
    val sliderMin: Float = 0f,
    val sliderMax: Float = 100f,
    val sliderStep: Float = 1f,
    val sliderDecimals: Int = 0,
    val sliderUnitRes: Int = 0,
    val sliderValueLabelRes: Int = 0,           // 数值类型说明（滑块行左侧）
    val groupSpecs: List<OptionSpec> = emptyList(), // MULTI_SELECT 子配置项，保留独立配置键
    val maxSelected: Int = Int.MAX_VALUE,          // MULTI_SELECT 最多可选数量
)
```

`OptionType`：`SWITCH` / `CHECKBOX` / `ARROW` / `DROPDOWN` / `SPINNER` / `RADIO` / `SLIDER` / `TEXT` / `PACKAGE_LIST` / `MULTI_SELECT`

字段用途对照：

| 字段 | 适用类型 | 说明 |
|---|---|---|
| `key` | 全部 | 持久化键，自动加 `prefs_key_` 前缀 |
| `titleRes` / `summaryRes` | 全部 | 标题 / 副标题字符串资源；面向普通用户书写：副标题说明实际效果、操作方式与必要限制 / 风险，严禁写代码内部行为或实现视角词汇（如报告支持某能力、返回某值、改写读取、入参 / 字段 / 门控 / 判定、包可见性放行等），不用「上一项」「下方列表」等位置指代引用其它选项，需引用时写精确名称；不在卡片底部逐条堆叠重启或作用域说明小字 |
| `defaultBoolean` | SWITCH / CHECKBOX | 默认开关 |
| `defaultString` / `entryResIds` / `entryValues` | DROPDOWN / RADIO / SPINNER | 选项文本与取值，默认取第一项 |
| `defaultString` | TEXT / PACKAGE_LIST | 文本内容 / 包名列表（换行、逗号、分号或空格分隔） |
| `dependsOn` / `dependsOnValue` | 全部 | 依赖其他键启用 / 禁用 |
| `masterKey` | SLIDER | 主开关键，控制滑块显隐与生效 |
| `sliderMin/Max/Step/Decimals` | SLIDER | 范围、步长、小数位 |
| `sliderUnitRes` / `sliderValueLabelRes` | SLIDER | `sliderUnitRes`=数值**右侧**单位；`sliderValueLabelRes`=数值**左侧**标签。**两者都不设时**标题才会显示在滑块外面，详见下文「`HookSliderCard` 细则」 |
| `targetPackages` | 全部 | 目标包，用于作用域申请 |
| `deviceScope` | 全部 | 设备形态白名单（`PHONE` / `PAD` / `FOLD`）；非白名单设备上组件**禁用灰显不隐藏**，更改「当前设备类型」后实时刷新。空 = 各设备通用 |
| `showStatus` | SWITCH / CHECKBOX | 在标题后展示该键的四态徽标（见 [4.5 Hook 生效状态](#45-hook-生效状态四态徽标)），目标进程重启后刷新；仅在功能已启用且开关打开时展示 |
| `groupSpecs` / `maxSelected` | MULTI_SELECT | 子配置项列表与最多可选数量；子项保留各自 `key`、默认值、依赖与目标包，递归展开注册并参与搜索、目录归属、计数与重启目标；组合键仅作界面与搜索锚点，不写入持久化偏好，子键独立持久化与备份，选择数量达到 `maxSelected` 后未选项禁用 |

### 3.2 `OptionRegistry`

```kotlin
object OptionRegistry {
    fun register(spec: OptionSpec)
    fun registerAll(specs: List<OptionSpec>)
    fun all(): List<OptionSpec>          // 可观察（mutableStateMapOf）
    fun find(key: String): OptionSpec?
    fun search(context: Context, query: String): List<OptionSpec>
}
```

`register` / `registerAll` 递归展开 `MULTI_SELECT` 的 `groupSpecs`，组合键与子配置键都会进入注册表，供全局搜索、依赖解析与配置备份校验使用。

### 3.3 `PrefsStore`

```kotlin
object PrefsStore {
    const val PREFS_NAME = "hyperrefine_prefs"
    const val REMOTE_GROUP = "hyperrefine_remote"   // 与 :hook HookPrefs.GROUP 一致

    fun init(context: Context)
    fun attachRemote(remotePrefs: SharedPreferences?)  // 服务绑定后调用，并同步本地→远程
    fun syncToRemote()
    fun getBoolean(key: String, default: Boolean = false): Boolean
    fun getInt(key: String, default: Int = 0): Int
    fun getLong(key: String, default: Long = 0L): Long
    fun getFloat(key: String, default: Float = 0f): Float
    fun getString(key: String, default: String? = null): String?
    fun getStringSet(key: String, default: Set<String> = emptySet()): Set<String>
    fun put(key: String, value: Any?)                  // 写物理存储 + 远程偏好
    fun remove(key: String)
    fun getAll(): Map<String, Any?>
    fun clearAll()
}
```

`getBoolean` / `getInt` / `getLong` / `getFloat` / `getString` / `getStringSet` 经类型安全读取：偏好值缺失或存储类型与期望不一致时返回默认值，不抛出类型转换异常。`KEY_PREFIX` 为模块内部常量，备份键过滤遵循 `isBackupKey`。

### 3.4 `ConfigState`

响应式配置状态（Compose 可观察）。

```kotlin
object ConfigState {
    fun init(context: Context)
    fun reload()
    fun get(key: String): Any?
    fun bool(key: String, defaultValue: Boolean): Boolean
    fun int(key: String, defaultValue: Int): Int
    fun float(key: String, defaultValue: Float): Float
    fun string(key: String, defaultValue: String): String
    fun set(key: String, value: Any?)
}
```

### 3.5 `ConfigBackup`

```kotlin
object ConfigBackup {
    fun exportJson(context: Context): String
    fun parseJson(json: String, specs: Map<String, OptionSpec>): ConfigBackupValidator.ValidatedBackup?
    fun applyValidated(context: Context, validated: ConfigBackupValidator.ValidatedBackup): Boolean
    fun importJson(context: Context, json: String): Boolean
}

object ConfigBackupValidator {
    const val FORMAT_VERSION = 1
    const val MAX_JSON_CHARS = 2 * 1024 * 1024
    const val MAX_JSON_NESTING_DEPTH = 16
    const val MAX_KEYS = 4096
    const val MAX_STRING_LENGTH = 4096
    const val MAX_APP_FONT_CONFIG_LENGTH = 64 * 1024
    const val MAX_LIST_ITEMS = 512
    const val MAX_SAFE_MODE_PACKAGES = 128

    fun validate(raw: RawBackup, specs: Map<String, OptionSpec>): ValidatedBackup
    fun exceedsNestingDepth(json: String, maxDepth: Int = MAX_JSON_NESTING_DEPTH): Boolean
    fun isValidPackageName(value: String): Boolean
}
```

备份文件用 `backupVersion` 标识格式版本。`appSettings` 保存主题、Monet 种子色、语言、导航、背景模糊、启动检查更新和桌面图标设置。`featureSettings` 保存功能偏好与设备类型覆盖，`safeModePackages` 保存已启用安全模式的包名。恢复时包含这三组配置；仅含功能偏好的平铺 JSON 按既有合并方式恢复功能偏好。

**导入校验与写入**：
- `parseJson` 先检查字符数（≤ 2 MiB）与 JSON 嵌套深度（≤ 16），要求对象 / 数组只含扁平标量；随后由 `ConfigBackupValidator.validate` 一次性校验并归一化整份备份，任何非法值都拒绝整份备份，不产生部分写入。
- 功能键须符合 `[A-Za-z0-9_.-]` 且长度 ≤ 160，拒绝 `runtime_` 与 `prefs_key_` 前缀；已注册键按 `OptionSpec` 校验类型、范围与取值（开关为布尔、滑块在 `sliderMin..sliderMax`、下拉 / 单选在 `entryValues`、文本与包列表经过长度 / 控制字符 / `textValidator`、`app_font_configs` 经 `AppFontConfig` 归一化）；兼容历史合法取值（如旧字重字符串、旧网速样式、`SIDE_LONGPRESS` 布尔值）。未知历史键只接受有界布尔、有限数值、字符串或字符串集合，嵌套对象 / 数组拒绝。
- `appSettings` 校验主题、颜色、底栏 / 侧栏样式、语言与布尔字段并兼容旧 `isFloatingNavbar` / `isLiquidGlass`；`safeModePackages` 最多 128 项，`android` 归一为 `system`。
- `applyValidated` 在调用线程一次写入 App 设置、功能偏好与安全模式包集合并调用 `ConfigState.reload()`；任一步异常返回 `false`。设置页的文件读取与 `parseJson` 在 `Dispatchers.IO` 执行，导入文件按 `MAX_JSON_CHARS` 有界读取，主线程只调用 `applyValidated` 并给出成功 / 失败反馈。
- 应用列表最多 512 项，包列表文本上限 256 Ki 字符；已登记的文本与包名列表可通过 `OptionSpec.textValidator` 附加校验。
- 启动读取配置同样经 `AppSettings` 与 `PrefsStore` 的类型安全读取，损坏或类型不符的已存值回退默认值，不导致启动崩溃。

LSPosed 的授权范围由系统管理。崩溃计数、运行状态、缓存与已下载的 APK 由设备单独维护。

### 3.6 Hook 侧读取

`:hook` 的 `HookPrefs`（只读）通过 `getRemotePreferences(REMOTE_GROUP)` 读取同一份配置，键名同样自动加 `prefs_key_` 前缀：

```kotlin
object HookPrefs {
    const val GROUP = "hyperrefine_remote"
    fun init(remote: SharedPreferences)
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean
    fun getInt(key: String, defaultValue: Int = 0): Int
    fun getLong(key: String, defaultValue: Long = 0L): Long
    fun getFloat(key: String, defaultValue: Float = 0f): Float
    fun getString(key: String, defaultValue: String? = null): String?
    fun getStringSet(key: String, defaultValue: Set<String> = emptySet()): Set<String>
    fun getAll(): Map<String, *>
    fun registerListener(onChange: () -> Unit)   // 偏好变化回调（不支持时静默忽略）
    fun registerListenerHandle(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener?
    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?)
}
```

`registerListener` 用于「改配置即时生效」的功能（例如滑条调整后立刻重算画面）：宿主 / 框架不支持
偏好变化监听时会静默忽略，此时功能退化为目标进程重启后生效，因此不要把它当作唯一生效路径，
仍要在 `init()` 中按当前配置套用一次。

`registerListenerHandle` 供可重复加载的组件（如系统界面插件会话 `PluginSessionController`）持有可注销句柄：
仅在 `prefs` 已初始化且宿主 `registerOnSharedPreferenceChangeListener` 成功后才把监听加入内部强引用列表并返回句柄；
未初始化或注册抛异常时返回 `null` 且不保留该次新监听的强引用。`unregisterListener`（句柄可空，`null` 直接返回）同时移除强引用
并对当前 `prefs` 注销系统监听。`init(remote)` 在 `synchronized(changeListeners)` 内处理绑定：传入同一实例幂等不重复注册，
若已有监听但分发监听尚未挂载则重试挂载；传入不同实例时解除旧实例分发监听并尝试挂载到新实例，迁移失败时保留已有监听，
后续再次绑定同一实例、切换到新实例或注册新监听时重试挂载并恢复既有监听回调。
可重载会话在句柄为 `null` 时仍正常挂载视图与维持幂等，`release` 时按可空句柄注销，不依赖非空监听才能释放视图绑定。

---

## 4. 服务与状态（`:app`）

包名：`cn.ianzb.hyperrefine.xposed`

### 4.1 `XposedServiceManager`

```kotlin
object XposedServiceManager {
    var isActivated: Boolean            // Compose 可观察
    var isRootAvailable: Boolean        // Compose 可观察（异步检测）
    var rootChecked: Boolean            // 是否已完成 Root 检测
    var scope: List<String>             // Compose 可观察

    fun init()                          // 在 Application.onCreate 调用（含 Root 检测）
    fun checkRoot()                     // 异步检测 Root 权限（会真正拉起一次 su）
    fun getService(): XposedService?
    fun refreshScope()
    fun isInScope(packageName: String): Boolean
    fun ensureScope(packages: List<String>, onResult: ((ScopeRequestResult) -> Unit)? = null)
    fun removeScope(packages: List<String>)
}

data class ScopeRequestResult(
    val ok: Boolean,                              // 仅全部确认已授权时为 true
    val missingPackages: List<String> = emptyList(), // 部分授权时仍未授权的包（system → android）
    val errorMessage: String? = null,             // 显式失败原因（部分授权时为 null）
)
```

**Root 检测时机**：`checkRoot()` 会真正拉起一次 `su`，在部分 Root 管理器上会弹出授权 / 使用
提示，因此只在两个时机调用——应用启动（`init()`）与用户在主页手动点按状态卡片；不要做定时轮询
或每次回到前台都检测，其余场景复用上一次结果（`isRootAvailable` / `rootChecked`）。

**作用域刷新与申请结果核对**：
- **前台统一刷新**：`TemplateApp.onCreate` 注册 `Application.ActivityLifecycleCallbacks`，由纯类 `ForegroundActivityTracker`（`xposed/ForegroundActivityTracker.kt`）统计处于 STARTED 状态的 Activity 数；应用从后台回到前台（`startedCount` 0 → 1，含从 LSPosed 管理器或外部应用切回任一 Activity）时统一调用 `XposedServiceManager.refreshScope()`，因此用户在 LSPosed 修改作用域后返回模块任意页面授权状态都会刷新（不触发 `checkRoot`）。`refreshScope()` 在 `service == null` 时置空 `scope`，读取 `service.scope` 抛异常时保留上次值。
- **服务绑定异常隔离**：`onServiceBind` / `onServiceDied` 中远程偏好、配置镜像与安全模式各步骤独立捕获异常并记录 `XposedService` 日志，单步失败不阻断其余步骤与页面；`checkRoot()` 的后台检测与主线程结果回传异常均捕获，失败时复位 `rootChecking` 并保持可再次检测。
- **`ensureScope` 实际结果核对**：先调用 `refreshScope()` 读取最新已授权作用域再计算 `missingScopePackages`，仅对缺失项调用 `requestScope`（缺失为空直接回调 `ok = true`）；`onScopeRequestApproved(approved)` 后先 `refreshScope()`，再由纯函数 `evaluateScopeRequest(missing, scope, approved)`（`xposed/ScopeRequestPolicy.kt`）按 `scope ∪ approved` 的 canonical 集合重新核对请求缺失集：全部确认授权才 `ok = true`；部分授权返回 `ok = false, errorMessage = null, missingPackages = <仍未授权包>`（`system` 归一为 `android`），`onScopeRequestFailed` 返回 `errorMessage` 且同样先 `refreshScope()`。调用方 Toast 统一用 `scopeRequestToastText(context, result)` 格式化：`ok` → `module_scope_request_success`；`errorMessage != null` → `module_scope_request_failed`；部分授权 → `module_scope_request_partial`（`部分作用域未勾选：%s`，填入缺失作用域短名称）。`SettingsPage`「申请全部作用域」与详情页 `CatalogScopePrompt` 均走该入口。

### 4.2 `RootHelper`

```kotlin
object RootCommandPolicy {
    const val COMMAND_TIMEOUT_MS = 10_000L
    const val MAX_OUTPUT_CHARS = 64 * 1024
    const val MAX_PACKAGES = 256
    const val MAX_CACHE_DIR_LENGTH = 64

    fun isValidPackageName(value: String): Boolean
    fun isValidProcessName(value: String): Boolean
    fun isValidCacheDirName(value: String): Boolean
    fun isValidRestartTarget(value: String): Boolean
    fun isFrameworkAlias(value: String): Boolean
    fun shellQuote(value: String): String
    fun forceStopCommand(packageName: String): String?
    fun killAllCommand(processName: String): String?
    fun pkillFullCommand(processName: String): String?
    fun pidOfCommand(processNames: List<String>): String?
    fun deleteDexKitCacheCommand(packages: List<String>, cacheDirName: String): String?
}

object RootHelper {
    fun isRootAvailable(): Boolean
    fun deleteDexKitCache(packages: List<String>, cacheDirName: String): Boolean
    // internal: exec(command, logFailure) / runCommand(command, timeoutMs, logFailure) -> ExecutionResult
}
```

- 所有进入 `su -c` 的命令由 `RootCommandPolicy` 按白名单格式校验参数并用单引号转义构造；非法包名、进程名、缓存目录名、超量包列表（> 256）或空目标返回 `null`，`RootHelper` / `AppRestarter` 拒绝执行并记录 `HyperRefineRoot` / `HyperRefineRestart` 日志。
- `RootHelper.runCommand` 合并标准错误输出，经 `RootProcessRunner.run` 在 10 秒超时后强制结束进程；成功输出按 64 KiB 有界读取并标记 `outputTruncated`。`ExecutionResult` 区分 `Completed`、`TimedOut` 与 `StartFailed`；`isRootAvailable()` 要求 `id` 输出包含 `uid=0`，`exec()` 仅在退出码为 0 时返回 `true`。
- `deleteDexKitCache` 去重并跳过框架别名（`system` / `android` / `system_server`），对每个包生成 `/data/user/0/<pkg>/cache/<dir>` 与 `/data/data/<pkg>/cache/<dir>` 的转义删除参数（`rm -rf --`）。

### 4.3 `AppRestarter`

```kotlin
object AppRestarter {
    fun isSystemPackage(packageName: String): Boolean   // system / android / system_server
    fun restart(packageName: String): Boolean  // 无 Root 返回 false
    fun reboot(): Boolean
    fun restartSystemUi(processName: String = "com.android.systemui"): Boolean
}
```

- 普通应用：应用在运行时才执行 Root 下 `am force-stop <pkg>`，**只结束进程，不主动拉起应用**；未运行则不更改、不打开。
- 系统界面（`com.android.systemui`）：`restart()` 内部改走 `restartSystemUi()`，结束进程由系统自动拉起（`pkill -f` → `killall` → `am force-stop` 兜底），**不触发系统重启**。
- 系统目标（`system` / `android` / `system_server`）：执行 `reboot`。
- 所有目标先经 `RootCommandPolicy` 校验包名 / 进程名，非法输入返回 `false` 并记录日志；系统重启、应用重启与系统界面重启执行前对对应白名单包调用 `SafeModeReader.noteUserRestart`。
- 无 Root、输入非法或命令失败返回 `false`，调用方据此提示用户。

### 4.4 `SafeModeReader`（Hook 兜底 / 安全模式）

App 侧接收目标进程的启动与状态上报，维护本地安全模式开关与计数，并单向同步到远程偏好分组 `hyperrefine_safe_mode`；hook 侧 `SafeModeManager` 只读该分组决定是否跳过该包全部 hook。自动安全模式白名单、阈值与键名归一化由 `hook/.../safemode/SafeModePolicy.kt` 统一提供。

```kotlin
object SafeModeReader {
    const val GROUP = "hyperrefine_safe_mode"   // 与 :hook SafeModeManager.GROUP 一致
    var safeModePackages: Set<String>              // Compose 可观察：被自动禁用的包
    fun initialize(context: Context)
    fun attach(service: XposedService?)            // 服务绑定/断开时调用
    fun refresh()
    fun isInSafeMode(packageName: String): Boolean
    fun crashCount(packageName: String): Int
    fun noteUserRestart(packageName: String)   // 应用内主动重启目标后调用，排除误判
    fun recordProcessStart(
        packageName: String,
        processName: String = packageName,
        startToken: String? = null,
    )
    fun setSafeMode(packageName: String, enabled: Boolean)
    fun reset(packageName: String)
    fun resetAll()
}
```

**计数策略（`hook/.../safemode/SafeModeStartPolicy.kt`）**：

- 仅统计白名单包对应的主进程（框架主进程为 `system_server`），独立命名与冒号子进程忽略；同一 `startToken` 的重复上报（启动信号与随后生效状态共用）只计一次，`statusUpdate` 不记录新启动。
- 包版本、包最后更新时间或模块版本变化时，若存在历史计数数据则重置计数、时间、启动标记与手动重启宽限；身份读取不可用时保留已有计数。
- 手动重启宽限（`noteUserRestart`）有效期内首次启动记为一次正常启动并消耗宽限，随后快速启动仍按 15 秒存活窗口累计；阈值（默认 3 次）保持不变，达到阈值置安全模式。已有安全模式标记不会因更新或正常启动自动清除，只能手动关闭。
- `recordProcessStart` / `noteUserRestart` 为同步方法；计数、时间戳、标记与已存安全模式读取均容错错误类型，缺失或类型不符时回退默认值。

**兜底机制（`:hook` 的 `SafeModeManager`）**

- 目标进程在 Hook 初始化前先发送仅含启动信号的广播（`startup_only`），随后生效状态上报复用同一 `start_token`；App 侧仅计一次进程启动，仅统计包名对应的主进程（框架为 `system_server`），忽略独立命名、冒号子进程及缺失进程名的上报。进程若在服务可用前退出，广播无法记录这次启动。
- 15s 存活窗口内的重复启动计为一次疑似崩溃并累加，达到阈值（3 次）后自动进入安全模式，跳过该包全部 hook；启动间隔超过 15s 会重置计数。
- 在应用内主动重启目标应用（含「重启系统界面」）后，其 30s 内的下一次启动不计入计数。
- 自动安全模式白名单：`system`（兼容 `android`，键名统一为 `safe_mode_system`）/ `com.android.systemui` / `com.miui.home` / `com.android.phone` / `com.miui.securitycenter`。
- `XposedEntry.onPackageReady` 与 `onSystemServerStarting` 均已接入；初始化、Load 与 Hook 回调异常相互隔离，单个功能失败不会中断同组其它功能加载。
- 作用域页会标注「安全模式」并提供一键恢复（`SafeModeReader.reset`）。

### 4.5 Hook 生效状态（四态徽标）

判断某功能「是否真的在目标进程装上了 Hook」不能靠读远程偏好（Hook 侧只读）或「模块已启用」来猜，而应由**被注入的目标进程主动回报**。App 侧把回报归一为四种状态，并在选项标题后显示 Miuix `Badge`：

| 状态 | 含义 | 颜色 |
|---|---|---|
| `WAITING` | 目标进程尚未回报（通常是还没启动），或开关刚变更、尚未重新回报 | 黄色「等待启动」 |
| `APPLIED` | 目标进程明确回报该键安装成功 | 绿色「已生效」 |
| `NOT_APPLIED` | 目标进程已回报，但没有该键的成功记录（安装失败 / 被跳过也归入此类） | 红色「未生效」 |
| `UNAVAILABLE` | UI 前置条件不满足：作用域未勾选，或设备形态不在 `deviceScope` 白名单内 | 灰色「不可用」 |

「不可用」仅由 App 侧的作用域 / 设备形态判断，不依赖目标进程回报。安装失败仍然是「进程已回报但没装上」，应显示红色「未生效」，不能显示灰色。

**Hook 侧（`:hook`，包 `...hook.status`）**

```kotlin
object HookStatusReporter {
    fun markEvaluated(key: String)                            // BaseLoad 开始尝试安装前调用
    fun markInstalled(key: String)                            // 安装成功后调用
    fun markFailed(key: String)                               // 安装失败 / 跳过时调用
    fun markProcessStart(sourcePackage: String, sourceProcess: String)  // Hook 初始化前发送启动信号
    fun flush(sourcePackage: String, sourceProcess: String)   // XposedEntry 在全部 Load 完成后调用
    fun publishUpdate(
        sourcePackage: String,
        sourceProcess: String,
        key: String,
        installed: Boolean,
    )
}

object HookStatusReportPolicy {
    const val SYSTEM_SERVER_INITIAL_DELAY_MS = 5_000L
    val MAX_RETRIES: Int                 // 5 次，退避 1 / 2 / 4 / 8 / 15 秒
    fun isSystemServer(sourcePackage: String, sourceProcess: String): Boolean
    fun initialDelayMs(sourcePackage: String, sourceProcess: String, ready: Boolean = false): Long
    fun retryDelayMs(attempt: Int): Long?
    fun shouldAttemptSend(systemServer: Boolean, activityServiceReady: Boolean, packageServiceReady: Boolean): Boolean
}
```

- `BaseLoad` 对每条启用 hook 先 `markEvaluated(hook.key)`，成功再 `markInstalled`，异常 `markFailed`；`XposedEntry` 在本包全部 Load 完成后统一 `flush(...)` 一次（每个进程一次广播，多 Load 不会互相顶掉）；无尝试则自动跳过。
- `flush` 通过 `ActivityThread.currentApplication()` 反射取目标进程 Application 作为发送上下文；若此时 Application 尚未就绪，则挂起 `Application.attach` 并在就绪后补发一次，把本进程的 `applied` / `failed` / `evaluated` **合并为一次定向广播** `ACTION_HOOKS_ACTIVE` 发往 App。广播失败时保留待发队列，按有限退避重试。
- `system_server` 上下文与系统服务已就绪时立即上报，否则先等 5 秒，发送前通过 `ServiceManager.checkService("activity")` 与 `"package"` 确认系统服务就绪；服务未就绪或发送失败按 1 / 2 / 4 / 8 / 15 秒退避，最多 5 次重试，不进行常驻轮询。其他进程无初始延迟。
- 所有广播统一携带 `BroadcastOptions.makeBasic().setShareIdentityEnabled(true)`，使 App 侧可校验发送者 UID；协议常量见 `HookStatusContract`。

**App 侧（`:app`，包 `...xposed`）**

```kotlin
enum class HookStatus { WAITING, APPLIED, NOT_APPLIED, UNAVAILABLE }

data class HookStatusSnapshot(
    val byProcess: Map<String, Set<String>> = emptyMap(),
    val pending: Set<String> = emptySet(),
    val reportedPackages: Set<String> = emptySet(),
)

object HookStatusStore {
    val snapshot: StateFlow<HookStatusSnapshot>   // Compose 只订阅这一个 Flow
    fun initialize(context: Context)
    fun statusFor(key: String, targetPackages: Collection<String>): HookStatus
    fun record(
        context: Context,
        applied: Collection<String>,
        failed: Collection<String>,
        evaluated: Collection<String>,
        sourcePackage: String,
        sourceProcess: String,
    )
    fun removeKeys(context: Context, keys: Collection<String>)
    fun clear(context: Context)
}

@Composable
fun rememberHookStatus(spec: OptionSpec): HookStatus   // 见 5.3
```

- `HookStatusReceiver` 校验：动作匹配 → `sentFromUid >= 0` 且 `getPackagesForUid(uid)` 含来源包（共享 UID 与多用户以系统解析的 UID 包列表为准；身份不可用或来源包不属于该 UID 时直接拒绝）→ 来源进程、启动标记格式及各键列表数量（≤ 4096）有界 → 模块 `versionCode` 一致（0 视为未知放行）→ 非 `statusUpdate` 时记录进程启动，`startupOnly` 记录后返回 → 上报键经 `HookStatusTrustPolicy.filterAllowedKeys` 只保留 App 已声明且 `targetPackages` 包含来源包的键（目标包为空的键仅接受已声明目标包来源），`evaluated` 为空即拒绝。发送方自报来源不参与兜底信任。
- `HookStatusStore.statusFor()` 只负责「等待 / 已生效 / 未生效」；「不可用」由 `rememberHookStatus()` 在 UI 层先判断作用域与 `deviceScope`，再决定是否查询存储。每次完整上报只替换同包同进程的结果。applied 为各进程成功键的并集，同一进程内失败优先。
- `HookStatusStore` 使用 **device-protected** 偏好，按 `versionCode` + `lastUpdateTime` + `Settings.Global.BOOT_COUNT` 作用域：来自其他版本或上一次开机的证据自动丢弃。
- **优化点**：不依赖系统签名级 `INTERACT_ACROSS_USERS` 权限（普通模块即可用），改用发送者 UID → 包集合校验防伪造；上报为 `applied` / `failed` / `evaluated` 键集合而非定长位掩码，天然支持任意数量与多进程功能合并。
- ConfigState 更改带状态的配置或导入备份时，按变更键跨进程 清除既有证据并把该键放入 `pending`，因此立即回到「等待启动」，需**重启目标进程**才会再次回报（libxposed 无法热卸载已注册的 hook）；目标进程回报后 `pending` 自动清除。
- 备份通过校验后，写入前记录旧值；同步异常时按逆序尝试恢复，并重新读取 UI 状态。异步落盘错误、进程中断与远程服务失联无法保证回滚。
- 卡片显示规则：作用域未勾选或 `deviceScope` 不匹配时，无论开关状态都直接显示灰色「不可用」；前置条件满足时，开关打开才显示「等待 / 已生效 / 未生效」，开关关闭不展示状态证据。
- **多目标限制**：一个选项声明多个 `targetPackages` 时，只要任一目标包回报，键又不在该包 `applied` / `failed` 中，就会显示「未生效」；四态协议目前按键而不是按「键 + 包」存储。
- 徽标由 `HookSwitchCard` / `HookCheckboxCard` 渲染；滑块、下拉、跳转等值型选项没有独立的「安装成功」语义，不显示生效状态。
- 全量核对 145 个 `OptionSpec`：没有非开关类型声明 `showStatus`；剩余未声明的开关中，只有具备独立 `BaseHook` / 上报键的功能才能安全接入，子选项若与父 Hook 共用安装点则不应单独声明，否则会永久「未生效」。

**文案与颜色约定**：四种徽标文案固定为 `等待启动` / `已生效` / `未生效` / `不可用`，资源键为 `hook_status_waiting` / `hook_status_applied` / `hook_status_not_applied` / `hook_status_unavailable`；红 / 黄 / 绿 / 灰的亮色与暗色值集中定义在 `HookStatusBadge.kt`，组件使用 Miuix `Badge` 渲染，禁止在其它卡片内散落十六进制色值。

### 4.6 广播通信校验策略

| 策略 | 使用方 | 校验规则 |
|---|---|---|
| `HookStatusTrustPolicy` | `HookStatusReceiver` | `sentFromUid >= 0` 且系统包列表包含声明的来源包；来源包、进程名、启动标记与键列表有界；上报键必须存在且 `targetPackages` 与来源匹配。 |
| `AppVolumeControlPolicy` | `MiSoundAppVolumeHook` / `AppVolumePanel` | 仅信任 `com.android.systemui` 与 `cn.ianzb.hyperrefine` 的 UID 包列表（`sentFromUid >= 0`、包列表非空且有交集）；`SET_VOLUME` 要求目标包名合法、`targetUid >= 0`、音量有限且位于 `0f..1f`；`AppVolumePanel` 发送广播携带 identity 选项。 |
| `CapsuleTileContract.isTrustedSender` | `CapsuleTileBridge` / `CapsuleTilePicker` | `sentFromUid >= 0` 且系统包列表包含期望包（App 侧为 `com.android.systemui`，SystemUI 侧为 `cn.ianzb.hyperrefine`）；若附带声明来源则必须等于期望包，不回退信任声明值；`buildEntriesFromExtras` 最多接受 512 项；双方发送广播均携带 identity 选项。 |

---

## 5. UI 组件（`:app`）

包名：`cn.ianzb.hyperrefine.ui.component.pref`

所有组件均基于 Miuix 组件库，并接入配置系统、多语言、依赖绑定、设备形态白名单与全局搜索。

### 5.1 组件一览

| 组件 | 基于 | 说明 |
|---|---|---|
| `HookSwitchCard` | `BasicComponent` + `Switch` | 关不 hook、开 hook |
| `HookCheckboxCard` | `BasicComponent` + `Checkbox` | 复选框卡片 |
| `HookArrowCard` | `ArrowPreference` | 跳转二级页面；`isRelatedJump` 为 `true` 时右侧显示关联跳转（Link）图标 |
| `HookDropdownCard` | `GlassDropdownPreference` | 第一项为默认（不 hook），其余按值 hook |
| `HookRadioCard` | `RadioButtonPreference` | 右侧单选按钮表示选中项 |
| `HookSliderCard` | `SliderPreference` | 主开关控制显隐与生效，支持整数/小数/范围，数值类型说明居左、当前值紧邻箭头，点击弹出输入对话框 |
| `HookTextCard` | `AppArrowPreference` + `AppDialog` + `GlassTextField` | 点击弹出文本输入对话框 |
| `HookMultiSelectCard` | `AppArrowPreference` + `AppDialog` + `GlassCard` + `CheckboxPreference` | 多选组合卡片：摘要显示已选数量与前 3 项名称，点击弹出可滚动多选对话框；子项保留独立配置键、依赖与设备形态灰显，达到 `maxSelected` 限制后禁止继续勾选，确认时逐子项写入并对选中项与组合申请作用域 |
| `AppPickerContract` | `rememberLauncherForActivityResult(remember { AppPickerContract() })` | 使用 `launch(AppPickerRequest(selected = packages))` 预选并多选，传 `multiple = false` 切换单选。可传 `launcherOnly`、`excluded`、`disabled` 与 `allowEmpty`。取消返回 null，确认返回包名列表。调用方负责保存和申请作用域。 |
| `HookPackageListCard` | `AppArrowPreference` + `AppPickerContract` | 独立应用多选页，支持按名称或包名搜索、仅看已选，右上角确认，返回取消，驱动页面右上角「重启应用」按钮 |
| `HookOptionView` | 分发器 | 按 `OptionSpec.type` 渲染对应组件 |
| `HookOptionsPage` | `AppLazyPage` | 通用功能页面；搜索命中本页卡片时定位并灰色闪烁，命中子页面项时交接目标键并打开页面 |
| `HookSectionList` | `LazyColumn` + `HookSectionCard` | 通用二级页面 / 自定义页面复用的分区列表：接入与 `HookOptionsPage` 相同的搜索定位与灰色闪烁，消费 `AppSearchJump` 交接键，也支持 `externalSearchKey` |
| `HookSubPage` | — | 子页面搜索入口：把子页面（支持多级嵌套）内的功能并入父页搜索，命中后打开页面并闪烁其中的目标卡片 |
| `HookSectionCard` | `AppSectionCard` | 组件分区卡片容器；搜索定位高亮由 `HookOptionView(modifier = …)` 只作用于命中卡片，不对整组变色 |
| `SearchJump`（`ui/component/pref/SearchJump.kt`） | — | 搜索结果定位与高亮统一实现：目标解析 `buildSearchTargets`、可视性增量 `searchJumpVisibilityDelta`、卡片级高亮 `searchJumpHighlight` / `playSearchJumpHighlight`、状态与执行 `SearchJumpState` / `executeJump`（规范见 §5.10） |
| `AppSearchJump`（`ui/component/search/AppSearchJump.kt`） | — | 二级页面搜索定位交接：父页面打开二级页前登记目标配置键，目标页的 `HookSectionList` 消费后定位闪烁 |

### 5.2 组件签名

```kotlin
@Composable fun HookSwitchCard(spec: OptionSpec, modifier: Modifier = Modifier)
@Composable fun HookCheckboxCard(spec: OptionSpec, modifier: Modifier = Modifier)
@Composable fun HookArrowCard(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    isRelatedJump: Boolean = false,
)
@Composable fun HookDropdownCard(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop? = LocalPreferenceBackdrop.current,
)
@Composable fun HookRadioCard(spec: OptionSpec, modifier: Modifier = Modifier)
@Composable fun HookSliderCard(spec: OptionSpec, modifier: Modifier = Modifier)
@Composable fun HookTextCard(spec: OptionSpec, modifier: Modifier = Modifier)
@Composable fun HookMultiSelectCard(spec: OptionSpec, modifier: Modifier = Modifier)

@Composable fun HookOptionView(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop? = LocalPreferenceBackdrop.current,
    onArrowClick: () -> Unit = {},
    isRelatedJump: Boolean = false,
)
```

### 5.3 辅助接口

```kotlin
@Composable fun rememberEffectiveDeviceType(): DeviceType
@Composable fun rememberDeviceScopeEnabled(spec: OptionSpec): Boolean
@Composable fun rememberDependencyEnabled(spec: OptionSpec): Boolean
@Composable fun rememberOptionEnabled(spec: OptionSpec): Boolean
@Composable fun rememberHookStatus(spec: OptionSpec): HookStatus
@Composable fun hookSectionTitle(section: HookSection): String
fun ensureScopeFor(spec: OptionSpec)
```

- `rememberEffectiveDeviceType`：返回当前生效的设备形态（优先设置页「当前设备类型」覆盖值，否则用模块自动判定）。读取 `ConfigState`，更改设备类型后**实时刷新**。
- `rememberDeviceScopeEnabled`：设备形态是否在 `spec.deviceScope` 白名单内；未声明白名单（null / 空）视为各设备通用。
- `rememberDependencyEnabled`：根据 `spec.dependsOn` / `spec.dependsOnValue` 返回是否启用。
- `rememberOptionEnabled`：**统一的组件可用性判定** = `rememberDependencyEnabled && rememberDeviceScopeEnabled`。所有 Hook 卡片以它作为 `enabled`，从而让设备独占功能在非白名单设备上**禁用灰显而不隐藏**。
- `rememberHookStatus`：读取 `HookStatusStore.snapshot`，按 `spec.key` / `spec.targetPackages` 返回四态；目标进程重新回报后自动刷新。渲染约定见 [4.5](#45-hook-生效状态四态徽标)。
- `hookSectionTitle`：渲染分区标题；默认仅 `titleRes`，`titleEn` 非空时拼成 `中文（English）`（仅示例 / API 展示用，实际功能页应省略 `titleEn`）。
- `ensureScopeFor`：为 `spec.targetPackages` 中未授权的包申请作用域。

**绑定机制（`dependsOn`）：**

`dependsOn = "masterKey"` 时，仅当 `masterKey` 的布尔值等于 `dependsOnValue`（默认 `true`）时组件才启用；否则置灰不可交互。

依赖支持**多级链**（如 总开关 → 功能开关 → 滑条）：链上任意一环节未满足时，组件同样置灰不可交互。

**设备独占（`deviceScope`）：**

在 `OptionSpec.deviceScope` 声明白名单（如 `setOf(DeviceType.PHONE)`）后，其它设备形态上组件保持可见但**禁用灰显**并在摘要中提示适用设备类型；用户切换「设置 → 当前设备类型」后立即生效。hook 侧由 `BaseHook.deviceScope` / `BaseNativeHook.deviceScope` 使用同一份设备形态（`DeviceContext.current`）同步跳过，且两端 `deviceScope` 必须保持一致（共用一次挂载的多个开关以各自实际 Hook 支持范围为准），保证 UI 与运行时一致。

### 5.4 通用页面 `HookOptionsPage`

提供玻璃顶栏和分区列表。功能页顶栏以及 HyperOS 底栏上的搜索按钮打开全局搜索；当前功能目录由 `FeatureCatalog` 统一登记页面与搜索路径（见 §5.10 与 §6.2），`subPages` 仍可用于独立自定义页面。

```kotlin
data class HookSection(
    val titleRes: Int,               // 分区标题字符串资源（默认单语言）
    val specs: List<OptionSpec>,     // 分区内配置项（按顺序渲染）
    val titleEn: String = "",        // 可选英文组件名；非空时拼成「中文（English）」，仅示例展示用
    val isRelatedJump: Boolean = false, // 关联跳转分区：内部箭头入口显示关联图标而非 Chevron
)

data class HookSubPage(
    val titleRes: Int,               // 子页面标题，作为搜索结果摘要（多级路径）的一部分
    val specs: List<OptionSpec>,     // 该层子页面直接包含的配置项（并入搜索）
    val onOpen: () -> Unit,          // 打开子页面（目标键由 AppSearchJump 交接给目标页）
    val subPages: List<HookSubPage> = emptyList(), // 更深一层子页面，递归并入搜索
)

@Composable
fun HookOptionsPage(
    title: String,
    sections: List<HookSection>,
    subPages: List<HookSubPage> = emptyList(),          // 子页面功能并入搜索
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
    topContent: (@Composable () -> Unit)? = null,        // 页面顶部提示区
    onArrowClick: (OptionSpec) -> Unit = {},
    onBack: (() -> Unit)? = null,
    userScrollEnabled: Boolean = true,
    showSearch: Boolean = true,
    customActionPackages: List<String> = emptyList(),   // 额外注入重启应用包名
    topBarActions: (@Composable () -> Unit)? = null,     // 顶栏右侧扩展槽
    externalSearchKey: String? = null,                  // 待跳转的配置键
    onExternalSearchHandled: () -> Unit = {},
    onSearchEntryClick: ((OptionSpec) -> Unit)? = null,
)

@Composable
fun HookSectionCard(
    section: HookSection,
    modifier: Modifier = Modifier,
    topSpace: Dp = 0.dp,
    content: @Composable () -> Unit,
)

@Composable
fun HookSectionList(
    sections: List<HookSection>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    scrollBehavior: ScrollBehavior? = null,
    onArrowClick: (OptionSpec) -> Unit = {},
    externalSearchKey: String? = null,
    onExternalSearchHandled: () -> Unit = {},
)
```

分区标题默认**单语言**（仅 `titleRes`）。`titleEn` 仅为模板示例保留，用 `hookSectionTitle(section)` 可拼出 `中文（English）`（例如 `开关卡片（SwitchPreference）`）；**实际功能页不要传 `titleEn`**，英文组件名以本文档 5.1 为准。

> 二级页面 / 自定义页面需要同样的搜索定位与灰色闪烁时，使用 [6.1](#61-subpagescaffold) 的 `HookSectionList`；目录页带页头或自定义行时使用 `SearchLandingLazyColumn` + `searchSectionItem`（见 §5.10）；不要复制定位逻辑。

行为：
- 自动把本页分区与 `subPages`（**含多级嵌套 `HookSubPage.subPages`**）内的全部 `OptionSpec` 注册到 `OptionRegistry`，标题接入全局搜索。
- `AppSearchOverlay` 参考 Miuix 官方示例，覆盖导航栏，支持键盘、清除和返回退出。
- 搜索结果为可点击列表项（标题 = 配置项标题，摘要 = 所属分区 / 子页面多级路径「父 / 子」）；命中具体配置项或跨页依赖时通过 `CatalogDestination.searchTarget`（或独立页面的 `Intent.withSearchTarget(key)`）**直接打开目标页面**并定位，**不内联渲染组件**。普通导航（首页入口行、页面内箭头、相关设置箭头、状态栏图标详情点击等）均传 `searchTarget = null`，只导航不触发首卡定位或高亮；搜索结果中的系统应用行与页面入口统一带 `SEARCH_TARGET_FIRST_CARD` 约定，打开二级页面后定位并闪烁该页首张功能卡片（见 §5.10）。
- 搜索按配置项列出结果，可匹配标题、功能说明和页面路径，并在结果中高亮关键词。目标页收到非空 `searchTarget`（经 `normalizeSearchTarget` 去除首尾空白，空白归一为 `null`）后，按 §5.10 的 `buildSearchTargets` 解析到命中配置项卡片（`OptionSpec` 渲染块），执行两步滚动、顶栏同步与单卡片灰色双脉冲；`searchTarget == null` 时只渲染普通列表，不执行任何落地逻辑。搜索定位目标只消费一次：压入新页面、复用栈内已有页面或返回上一页时清除残留 `searchTarget`，回到该页不会重放定位与闪烁。
- 页内搜索命中本页配置项时通过 `externalSearchKey` 传入：先回调 `onExternalSearchHandled()` 清空状态并转成页内定位请求；命中子页面功能时先调用 `AppSearchJump.request(specKey)` 交接目标键，再调用对应层级的 `HookSubPage.onOpen()` 打开目标页面（由目标页 `HookSectionList` 定位并闪烁）。
- 箭头卡片点击回调 `onArrowClick(spec)`。关联跳转由分区显式属性声明：目录页在 `CatalogSection.isRelatedJump` 设置（`keySection(..., isRelatedJump = true)`），映射到 `HookSection.isRelatedJump`；`HookOptionsPage` 与目录页 `CatalogSectionCard` 读取 `HookSection.isRelatedJump` 向 `HookOptionView` / `HookArrowCard` 传值，与分区 `titleRes` 无关。为 `true` 时分区内箭头入口右侧使用 `MiuixIcons.Symbol.Link`（18 dp）替代普通 `ChevronForward`（16 dp），颜色与禁用灰显规则不变。
- **重启应用**：当分区内存在 `PACKAGE_LIST` 选项，或传入 `customActionPackages` 时，顶栏右上角出现「重启」图标按钮。点击弹出 `QuickActionDialog`：每行右侧勾选应用（默认全选），底部左侧「全选 / 全不选」、右侧「重启」（无勾选时禁用），对选中包批量结束进程（需 Root；普通应用不会自动重新打开，系统界面由系统自动拉起），完成后弹出成功提示（`quick_action_restart_success`；缺少 Root 时为 `scope_restart_need_root`）。
  - 包名来源 = 全部 `PACKAGE_LIST` 选项解析结果 + `customActionPackages`，去重。
  - 二次开发可通过 `customActionPackages` 直接暴露任意自定义应用，无需用户手动输入。
- **顶栏扩展**：`topBarActions` 渲染在自动生成的「重启应用」按钮之前；子页面可用 `QuickActionsAction(packages)` 注入同样式的右上角入口（见 5.6）。
- **顶部提示区**：`topContent` 渲染在分区列表上方，用于放置系统版本要求等说明卡片；为空则不显示。

### 5.5 完整使用示例

**（1）声明配置项**

```kotlin
val featureSwitch = OptionSpec(
    key = "feature_switch",
    type = OptionType.SWITCH,
    titleRes = R.string.feature_switch,
    summaryRes = R.string.feature_switch_summary,
    defaultBoolean = false,
    targetPackages = listOf("com.example.target"),
)

val featureLevel = OptionSpec(
    key = "feature_level",
    type = OptionType.DROPDOWN,
    titleRes = R.string.feature_level,
    defaultString = "default",
    entryResIds = listOf(R.string.level_default, R.string.level_high),
    entryValues = listOf("default", "high"),
    targetPackages = listOf("com.example.target"),
)
```

**（2）构建页面**

```kotlin
@Composable
fun MyFeaturePage(isBlurEnabled: Boolean, extraBottomPadding: Dp) {
    val context = LocalContext.current
    val sections = listOf(
        HookSection(
            titleRes = R.string.section_switch,
            specs = listOf(featureSwitch),
        ),
        HookSection(
            titleRes = R.string.section_dropdown,
            specs = listOf(featureLevel),
        ),
    )
    // 子页面功能并入本页搜索（支持多级嵌套）；命中即打开对应层级页面。
    val subPages = listOf(
        HookSubPage(
            titleRes = R.string.my_subpage,
            specs = listOf(featureSub),
            onOpen = { context.startActivity(Intent(context, MySubPageActivity::class.java)) },
            subPages = listOf(
                HookSubPage(
                    titleRes = R.string.my_deep_subpage,
                    specs = listOf(featureDeep),
                    onOpen = { context.startActivity(Intent(context, MyDeepSubPageActivity::class.java)) },
                ),
            ),
        ),
    )
    HookOptionsPage(
        title = stringResource(R.string.my_feature_page),
        sections = sections,
        subPages = subPages,
        isBlurEnabled = isBlurEnabled,
        extraBottomPadding = extraBottomPadding,
        onArrowClick = { /* 打开二级页面 */ },
    )
}
```

**（3）单独使用某个组件**

```kotlin
Card {
    HookSwitchCard(featureSwitch)
    HookDropdownCard(featureLevel)
}
```

**（4）自定义分区容器**

```kotlin
HookSectionCard(
    HookSection(R.string.section_switch, listOf(featureSwitch)),
) {
    HookSwitchCard(featureSwitch)
}
```

### 5.6 布局规范（间距统一，强制要求）

> **所有页面必须遵循以下间距规范**，新增页面 / 组件时请复用 `HookOptionsPage`、`AppSectionCard`、`SubPageScaffold`，禁止自行硬编码间距，以保证全局视觉一致。

| 位置 | 规范 | 说明 |
|---|---|---|
| 分组卡片外边距 | `AppSectionCard`（或 `Modifier.sectionCardPadding(top = …)`） | 左右各 12 dp、底部 12 dp，统一由卡片组自己承担；首组用 `topSpace` / `top` 补与顶栏的距离；多列卡片组把 `sectionCardPadding` 加在整组上 |
| 分组标题 | `SmallTitle(text = hookSectionTitle(section))` | 单语言标题（仅 `titleRes`）；`titleEn` 仅示例展示用；**不要额外加 `Modifier.padding(top = ...)`**，`SmallTitle` 默认 `insideMargin = PaddingValues(28.dp, 8.dp)` 已提供标准间距 |
| 组件行内边距 | `BasicComponentDefaults.InsideMargin`（16dp） | 由 Miuix 组件默认提供，不要覆盖 |
| 页面顶/底内边距 | 使用 `Scaffold` 的 `innerPadding` + `extraBottomPadding` | 不要额外加固定 top 间距 |
| 顶部搜索栏间距 | `Modifier.padding(top = 12.dp, bottom = 8.dp)` | 搜索栏与上方顶栏、下方首个分区的间距 |
| 设备独占 | `OptionSpec.deviceScope` + `rememberOptionEnabled` | 非白名单设备上组件**禁用灰显不隐藏**；切换「当前设备类型」后实时生效 |
| 二级页面 | 主导航内通过 `AppSubPage` 路由，独立入口使用 `BaseSubPageActivity` | 内容使用 `SubPageScaffold` 提供的系统栏、顶栏和动态侧栏间距 |

**标题规范（强制）：** 实际功能页的分区标题使用**单一语言**（仅 `HookSection.titleRes`）。`titleEn` 仅为模板示例保留：非空时由 `HookSection(titleRes, specs, titleEn)` + `hookSectionTitle()` 拼成单行 `中文（English）`（例如 `开关卡片（SwitchPreference）`），用于展示 API 英文组件名；无论哪种情形都不得拆成「英文标题 + 中文副标题」两行。

**入口卡片文案（强制）：** 作为**二级菜单入口**的卡片（`HookArrowCard` 跳转二级页、`HookTextCard` 弹出对话框、`HookPackageListCard` 打开选择页，以及二级页面里指向更深一层的入口等）按以下要求书写：

- **尽量不加小标题（`summaryRes`，即副标题）**：入口本身已通过箭头 / 点击语义表达「可进入」，不要再叠加一行解释；确需提示时才写极短补充（如「需 Root」）。
- **大标题（`titleRes`）用总结性名词短语**：如「高级选项」「重启应用列表」；**不要**写成描述性句子（如「输入包名后可在右上角批量重启」）。
- 描述性、说明性内容放到**二级页面内部**，不放在入口卡片上。

> 与 5.6「重启应用」对话框一致：标题固定为总结性短语（「重启应用」），且不显示小标题。

**显示 / 隐藏动画（强制）：** 组件出现 / 隐藏统一使用 Miuix 标准弹簧 `MiuixExpandSpec`（`folmeSpring(damping = 1.0f, response = 0.4f)`，见 `ui/util/MiuixAnimations.kt`）：

```kotlin
AnimatedVisibility(
    visible = showContent,
    enter = expandVertically(animationSpec = MiuixExpandSpec),
    exit = shrinkVertically(animationSpec = MiuixExpandSpec),
) {
    // 内容
}
```

禁止使用默认 `expandVertically()` / `shrinkVertically()` 或自定义时长，以保证全局动效一致。

**右上角重启样式（强制）：** 需要对目标批量「重启」时，顶栏右上角统一使用 `MiuixIcons.Refresh`（重启）图标按钮（`IconButton` + `tint = onSurface`）→ `QuickActionDialog`：

- 入口：`HookOptionsPage` 在检测到 `PACKAGE_LIST` 选项或传入 `customActionPackages` 时自动生成；二级页面通过 `topBarActions = { QuickActionsAction(packages) }` 注入，不要自行实现；
- 对话框标题固定为「重启应用」（`quick_action_title`），**不显示小标题 / `summary`**；
- 应用列表必须用 Miuix `Card` 圆角容器包裹（可滚动，`heightIn(max = 420.dp)`），**不得**用裸 `Column` 直接平铺；
- 列表每行用 `CheckboxPreference`：`checkboxLocation = CheckboxLocation.End`（对勾必须在应用右侧），且默认**全选**；行标题为应用名、摘要为包名（两者不同时）；
- 底部一行：左侧「全选 / 全不选」`TextButton`（`ButtonDefaults.textButtonColors()`）——**全部勾选时显示「全不选」，否则显示「全选」**；右侧「重启」主按钮（`Button(buttonColorsPrimary)`，`enabled = 已勾选项非空`）；
- 重启只作用于**已勾选**的包；普通应用只结束进程，不主动拉起，系统界面由系统自动恢复；
- 重启完成后弹出提示：全部成功显示 `quick_action_restart_success`（「重启成功」），否则显示 `scope_restart_need_root`（缺少 Root）；
- `system_server`（`system` / `android` / `system_server`）重启前弹出 `SystemRestartConfirmDialog` 二次确认；
- `com.android.systemui` 由 `AppRestarter.restartSystemUi()` 结束进程（系统自动拉起），**不触发系统重启**。

**为什么统一用 `bottom` 而不是 `top`：** 若卡片使用 `top` 间距，同时标题又带 `top` 修饰符，会导致「标题上间距」与其它页面不一致。统一由「上一张卡片的 `bottom = 12.dp` + `SmallTitle` 默认上内边距」提供间距，可保证任意页面、任意分区数量下的间距完全一致。

### 5.7 组件行为细则

| 组件 | 配置写入 | 作用域申请 | 备注 |
|---|---|---|---|
| `HookSwitchCard` | 开/关均写入 | 仅开启时 | 关=不 hook，开=hook |
| `HookCheckboxCard` | 勾选/取消均写入 | 仅勾选时 | 语义同开关 |
| `HookArrowCard` | 不写入 | 无 | 仅触发 `onClick` 跳转二级页 |
| `HookDropdownCard` | 选中即写入 | 选中非默认项时 | 第一项为默认（不 hook） |
| `HookRadioCard` | 选中即写入 | 选中非默认项时 | 右侧复选框，单选语义 |
| `HookSliderCard` | 拖动/输入即写入 | 主开关开启时 | 见下方细则 |
| `HookTextCard` | 确认时写入 | 无 | 弹窗输入 |
| `HookMultiSelectCard` | 确认时逐子项写入 | 确认后对选中子项及组合键申请 | 组合键不落盘；摘要、依赖/设备灰显与最多选择限制见上 |
| `HookOptionView` | 由具体组件决定 | 由具体组件决定 | 按 `type` 分发，`SPINNER` 复用下拉 |

> **依赖前置规范（强制）**：需要前置选项解锁的功能，必须**始终显示**；前置未满足时以**禁用（灰显）**呈现，**禁止隐藏**——不得使用 `AnimatedVisibility` 或条件渲染根据配置值隐藏组件 / 整个分区。
>
> 依赖关系一律用 `OptionSpec.dependsOn`（+ `dependsOnValue`）声明，由 `rememberOptionEnabled(spec)` 统一判定 `enabled`；`HookSliderCard.masterKey` 的开关只控制滑块的**启用 / 禁用**，不控制显隐。设备独占同理（`deviceScope` 不满足时禁用灰显）。

**下拉 / 单选默认项约定：** `entryValues[0]` 为默认值（`defaultString` 应等于它），第一项文本建议形如「默认（中速）」，表示该状态下不 hook；选择非默认项才申请作用域。

**`HookSliderCard` 细则：**
- `masterKey` 非空时，卡片顶部渲染一个 `SwitchPreference`（标题取 `spec.titleRes`），其开关状态只控制滑块**启用 / 禁用**（`enabled = enabled && masterEnabled`）；滑块**始终显示**，不随开关隐藏（见 5.7 顶部的依赖前置规范）。
- `sliderMin` / `sliderMax` / `sliderStep` / `sliderDecimals` 定义范围、步长与小数位；内部用 `BigDecimal` 定点换算，避免浮点精度丢失。
- `sliderValueLabelRes` 作为滑块行的**标题居左**显示（位于数值左侧）；当前值显示在行末、**紧邻箭头**。
- ⚠️ **标签位置（重要，务必遵守）**：滑块的文字分两处——
  - `sliderValueLabelRes` → 显示在**数值左侧**的行内标签；
  - `sliderUnitRes` → 显示在**数值右侧**的单位后缀（如 `%`、`dp`）。
  仅当 `masterKey == null && sliderValueLabelRes == 0` 时，`HookSliderCard` 才会退化为把 `titleRes` 作为**滑动组件外面**的独立标题显示（见 `HookSliderCard.kt` 中 `if (masterKey == null && spec.sliderValueLabelRes == 0)` 分支）。
  **因此：若希望标题与数值同行、显示在数值左侧，必须设置 `sliderValueLabelRes`（可直接复用 `titleRes` 的字符串资源），否则标题会显示在滑动组件外面。** 指定 `sliderValueLabelRes` 后不会再额外渲染外部标题。
- 点击滑块行空白弹出贴底 `AppDialog`（玻璃弹层）：第一行左右显示最小值 / 最大值，中间显示「当前值 · 默认值」；下方用 `GlassTextField` 手动输入（超范围提示错误）；底部按钮 **取消 / 恢复默认 / 确定**。

**`HookTextCard` 细则：** 主界面为一行（标题 + 当前值摘要），点击弹出与滑块一致的对话框，内含当前值、默认值、`GlassTextField` 和取消 / 恢复默认 / 确定按钮。

**设备独占：** 需要仅在特定设备形态显示 / 生效的功能，声明 `OptionSpec.deviceScope`；非白名单设备上组件保持可见但**禁用灰显**，hook 侧由 `BaseHook.deviceScope` / `BaseNativeHook.deviceScope` 用同一份设备形态同步跳过。示例：功能页「控制中心 → 融合设备中心 → 横屏融合设备中心右置」（`deviceScope = setOf(DeviceType.PHONE)`）。

---

### 5.8 主页 Pager 手势冲突（横向拖拽子组件）

主页 `HorizontalPager` 采用 Cross-Axis 拦截模式（`userScrollEnabled = false` + 自实现拖拽接管，见 `MainActivity`）。该模式在 `PointerEventPass.Initial` 阶段（父级先收到事件）消费横向拖拽，因此**页面内需要横向拖动的组件（如 `SliderPreference`）默认收不到手势，无法拖动**。

本项目在 `ui/util/PagerSwipeOverride.kt`（改编自 miuix `PagerGestureUtils.horizontalPagerSwipeOverride`，Apache-2.0）提供放行机制：

- **Pager 侧**：以 `Modifier.pagerSwipeOverride(pagerState = pagerState)` 替代 miuix 的 `pagerGestureOverride`；其余配置（`userScrollEnabled = false`、`pageNestedScrollConnection = PagerGestureNestedScrollConnection`）保持不变。
- **子组件侧**：`Modifier.claimPagerSwipe()` 在按下时同步「认领」本次手势（只观察、不消费事件），被认领的手势 Pager 不拦截。`HookSliderCard` 已内置；新增其它横向拖拽子组件时手工挂上即可。
- 非拖拽区域的左右滑动切页、惯性分页、触控板滚轮 / Pan 翻页、无障碍翻页均不受影响。

---

### 5.9 浮层层级（弹层必须盖在底栏 / 侧栏之上）

悬浮底栏（`GlassNavigationBar` / `IosLiquidGlassNavigationBar`）与宽屏侧栏都是**覆盖在页面内容之上**的导航 chrome，而 miuix 的弹层（`GlassDialog` / `GlassDropdownPreference` 的下拉气泡等）由所在 `Scaffold` 的 `popupHost` 承载。**`popupHost` 的绘制顺序在同一个 `Scaffold` 的 `bottomBar` 之上，但不会越过外层 `Scaffold`**，因此浮层注册到哪一层决定了它会不会被底栏压住。

模板与 miuix 示例（`example/shared/.../AppContent.kt`）保持同一层级：

```text
Scaffold                     ← 只负责弹层：无顶栏 / 底栏，contentWindowInsets = WindowInsets(0)
└── MainScreen
    ├── HorizontalPager → 各页面 Scaffold（顶栏 + 内容）
    └── 悬浮底栏 / 宽屏侧栏（覆盖在页面之上）
```

- `MainActivity` 里这层「只负责弹层」的 `Scaffold` 同时包住 pager、悬浮底栏与侧栏，它的 `popupHost` 因此在绘制顺序上位于底栏 / 侧栏**之上**。
- 所有弹层一律使用 `renderInRootScaffold = true`：`AppDialog` 已固定；`GlassDropdownPreference` 也要显式传 `true`（默认值为 `true`，但**不要**改成 `false`）。
- `AppPageScaffold` 分别录制全宽正文和整页。顶栏采样正文，`LocalPreferenceBackdrop` 提供整页采样，根 `Scaffold` 在采样层外绘制弹窗。关闭模糊或缺少运行时着色器时，采样源为 `null`。
- 这样贴底弹层与遮罩会直接盖在底栏上（与 miuix 示例一致），既不会被底栏遮挡，也**不需要任何避让垫高**；没有底栏的页面（二级页、许可证页）位置同样是库默认值，不做任何特殊处理。
- 页面内容仍然铺满全屏、从底栏下方穿过（玻璃底栏要采样滚动中的内容），所以**不要**给 pager 或页面根布局加底栏高度的 padding；内容底部留白由各页面的 `extraBottomPadding` 负责。

> 反例：把弹层宿主关掉（`Scaffold(popupHost = { })`）或把弹层注册到页面自己的 `Scaffold`（`renderInRootScaffold = false`），弹层就会落在底栏**下面**，表现为「对话框底部被底栏遮住 / 下拉最后一项看不见」。

---

### 5.10 全局搜索与底栏宽度

**两个搜索入口**（与 miuix 示例 `GlassPage` 一致）：

1. 底部玻璃底栏右侧的独立搜索圆钮（`GlassNavigationBar` 的 `trailingAction`，胶囊之外的一颗 `GlassIconButton`）——**只在「功能」页出现**（可搜索的内容都在该页）；
2. 功能页顶栏右侧的搜索按钮（主页容器提供 `LocalAppSearchState`，`FeaturesPageView` 通过 `AppLazyPage(topBarSearchAction = true)` 启用入口；顶栏另有「隐藏未安装应用」筛选按钮 `Filter` 图标，开启时着色 `primary`）。`AppTopAppBar` 为相邻的右侧操作按钮统一提供 8 dp 间距。

两处入口共用同一个 `AppSearchState`，唤起同一个搜索界面。

**搜索界面**（`ui/component/search/AppSearchOverlay.kt`）

使用 miuix 官方 `GlassSearchOverlay`，并将搜索结果列表的滚动位移传给浮层，驱动搜索栏后方的渐进模糊。

- 400ms 弹簧曲线：搜索框宽度生长、右侧「取消」按钮从右侧滑入（位移 / 缩放 / 模糊同步），退出时反向收回；
- 搜索在窄屏覆盖悬浮底栏，宽屏保留可操作的顶部胶囊和左侧面板。搜索框和结果随导航栏形变实时调整边距；
- `imePadding` 跟随键盘；点击空白只收起键盘，`返回键` / 取消按钮才退出；
- 结果由 `content` 槽提供，本项目使用 `AppSearchResults`。

层级：宽屏搜索与页面一起录入导航栏的玻璃采样层。搜索浮层常驻组合在主路由 `AppPageRoute.Main` 条目内（`Scaffold` 之后的同级 `Box` 子节点），不随二级页面入栈出栈而销毁重组：

- `AppSearchOverlay` 位于 `AppPageRoute.Main` 条目内的 `Box` 中、`Scaffold`（`containerColor = Color.Transparent`）之后的同级子节点，跟随 `Main` 条目一起参与 `NavDisplay` 的标准转场（`NavTransitions.MiuixDefault` + `NavDisplayEffects`）：从搜索结果进入二级页时，浮层与主页一样作为下层页面向后平移并叠加暗幕，二级页从右侧滑入；返回时反向还原并露出原搜索页。根页面无二级页时浮层覆盖主页与底栏。
- 点击导航项（底栏 / 侧栏）调用 `onItemSelected`：执行 `searchState.close()` 与 `applyAppSubPages(backStack, emptyList())` 清空二级页栈，再切换 Pager 标签；宽屏侧栏从二级页切回主标签时使用 `skipRouteTransition` 即时退出二级路由。

**返回事件隔离**

`GlassSearchOverlay` 内部通过 `NavigationEventHandler` 拦截返回键关闭搜索。`MainActivity` 用 `SearchBackScope` 包裹搜索浮层，为其提供子 `NavigationEventDispatcher`（父分发器为 Activity 的宿主分发器 `LocalNavigationEventDispatcherOwner`，而不是 `Main` 条目的分发器，保证二级页退场动画期间仍能接管返回），仅当 `searchState.expanded && !isSubPage` 时启用：

- 根页面打开搜索时，返回手势 / 返回键交给搜索浮层执行 `onDismissRequest`（`searchState.close()`）；
- 进入二级页后交回 `NavDisplay` 的预测返回，保证跟手滑动返回且不会误关底层搜索会话；二级页退场动画期间页面已出栈，此时再次返回直接交给搜索浮层关闭搜索，而不是落到 Activity 默认返回退出应用。

**结果与跳转**

- 结果来源：`OptionRegistry.search(context, query)`（`TemplateApp` 启动时注册全部 `featureSpecs()`；自定义页或动态项在进入页面时补注册），并合并 `FeatureCatalog.appSearchEntries` 系统应用候选。`OptionRegistry.register` / `registerAll` 递归展开 `MULTI_SELECT` 子项，组合键与子配置键都有独立搜索候选。
- 多选组合定位：搜索结果可带组合键或其子配置键作为 `searchTarget`；`SearchJump.buildSearchTargets` 递归展开 `groupSpecs`，组合键与子配置键都映射到所属顶层配置项卡片（`specKey` 为顶层卡片键），点击任一子项结果都会定位并高亮那张卡片。
- 结果摘要：`AppSearchIndex`（`TemplateApp` 写入 `FeatureCatalog.searchLabels`，路径与导航标题链一致，同时记录目标是否为子页面供 `opensSubPage` 查询；动态状态栏图标项由 `IconSettingsActivity` 补充登记）。构建搜索候选时 `buildSearchSnapshot` 用 `breadcrumbWithoutTrailingTitle` 省略路径 / 面包屑末尾与结果标题相同的段落，保留上级分组与页面层级。
- 匹配与隐藏关键词：`AppSearchRanking` 对功能候选依次匹配标题精确 / 前缀 / 包含 → 路径包含 → 摘要（`summaryRes` 文本）包含 → 隐藏关键词（`FeatureSearchCandidate.keywords`，由 `FeatureSearchKeywords.textFor(context, spec.summaryRes)` 提供）包含。隐藏关键词优先级最低，仅用于承接精简文案前的旧标题与专有名词，不写入 `RankedSearchItem.summary`（未命中摘要时结果摘要只显示面包屑路径）。
- 点击结果：`AppSearchResults` 回调完整 `CatalogDestination`（含 `pageId`、`searchTarget`、`argument`），`MainActivity` 直接调用 `openSubPage` 压入 `AppPageRoute.SubPage`（`searchTarget` 经 `normalizeSearchTarget` 规范化），同时清除输入焦点并收起键盘。**不关闭搜索会话、不清空关键词、不切换 Pager 标签**：搜索页随 `Main` 条目作为下层页面参与标准页面转场，保留关键词、结果和列表滚动位置，返回时原样露出；再次返回才关闭搜索。`buildSearchSnapshot` 通过 `searchJumpDestination` 为搜索结果补齐定位目标：具体配置项结果保留其配置键 `searchTarget`；系统应用结果与页面入口结果（`searchTarget == null` 的普通导航目标）使用 `SEARCH_TARGET_FIRST_CARD` 约定，使应用入口与同页的页面入口结果保持同一 `CatalogDestination`（继续按最终目标去重、应用入口优先），并在打开二级页面后定位并播放该页首张功能卡片的灰色双脉冲；普通导航仍使用 `searchTarget = null`，不触发定位与高亮。
- 目录搜索、可用性与重启约定（`FeatureCatalogTest` / `SearchRankingTest` 覆盖；目录规范见 [`STRUCTURE.md`](STRUCTURE.md) §6.6）：
  - 每个非 `ARROW` 配置项在目录分区中只归属一次；`MULTI_SELECT` 组合键与其 `groupSpecs` 子配置键同属一个分区，组合键不落盘，子键按独立配置项参与计数、搜索定位、作用域申请与重启目标；搜索路径由 `pageTitlePath`（`parentId` 页面标题链，不含首页分组标题）加非零分区标题（`labelsFor` 在 `path.size < 4` 时追加）构成，最多 4 级，与目录导航标题链一致；
  - 应用条目来自 `FeatureCatalog.appSearchEntries`：由 `homeGroups` 全部入口行与 `extraCatalogAppRows()` 派生，按目标 `pageId` 去重。`iconPackage` 仅用于图标来源；`packageNames` 与 `availabilityPackages` 取统一页面模型 `pageScopeModelById` 的 `availabilityPackages`（有自身直接非 `ARROW` 叶子或 `appPackages` 的页取 `pageScopePackages`，纯导航页沿 `parentId` 子树汇总子页可用性目标）；`gateAvailabilityPackages` 为入口门控包（等于 `FeatureCatalog.pageAvailabilityPackages(pageId)`）；`scopePackages` 等于 `FeatureCatalog.requiredScopePackages(pageId)`（单一必要作用域，规则见下）；`summaryRes` 为入口自定义副标题（0 表示无）；几者不混用；
  - 首页结构（`FeaturesPageView`）：用 `AppLazyPage` 直接渲染 `FeatureCatalog.homeGroups` 6 个分组卡片，组名只作 `HookSection` 标题；组内由 `HomeGroupCard` 对每个 row 在 `key(row.pageId)` 内各读取一次 `rememberAppInstallState(entry?.availabilityPackages, row.iconPackage)` 与 `rememberEntryInstall(entry?.gateAvailabilityPackages, entry?.availabilityPackages, state)`，按 `shouldShowHomeEntry(entryInstall.entryAvailable, state.loading || entryInstall.loading, hideUninstalledFeatures)` 收集可见行，再对可见行用 `SystemAppRowContent(row, entry, state, entryEnabled)` 渲染（内部 `AppArrowPreference`），筛选与行渲染复用同一份状态、不重复订阅，组内全部隐藏时整组不渲染。`hideUninstalledFeatures` 持久化在 `AppSettings`（偏好键 `hide_uninstalled_features`，备份 JSON 字段 `hideUninstalledFeatures`，默认 `false`），由 `MainActivity` 提升状态并在 `persistState` 同步写回。
  - 目录页统一头部 `LazyListScope.catalogPageHeaderItems(pageId)`（`CatalogGenericPageContent` 及图标设置、应用字体、输入法、胶囊、网络图标、调节条详情页共用）：`appSearchEntry(pageId)` 非空时插入 `app_detail`（`SystemAppDetailCard(entry)`），`FeatureCatalog.requiredScopePackages(pageId)` 非空时插入 `page_scope_prompt`（`CatalogScopePrompt`），均位于 `headerNoteRes` 提示卡与页面分区之前。`SystemAppDetailCard` 为紧凑结构：48 dp 图标与文字块垂直居中，文字列为名称（主标题）与副标题行（`body2` + `onSurfaceVariantSummary`，`weight(1f)`），不显示常驻包名行。副标题行与首页入口行 `SystemAppRowContent` 共用 `rememberCatalogEntrySummary(entry, state, entryAvailable)` → 纯函数 `resolveHomeEntrySummary`：`loading`（`state.loading`）显示 `catalog_app_status_checking`；否则 `!entryAvailable` 显示 `catalog_app_not_installed`（拼接 `catalog_app_feature_count` 功能计数）；否则 `!hostInstalled` 显示「部分功能可用」（`catalog_app_partial_available`，拼接功能计数）；否则模块已激活且 `entry.scopePackages` 未全部勾选（`HookStatusTargets.isScopeGranted`）显示 `catalog_scope_not_granted`（「必要作用域未勾选」）；否则 `summaryRes != 0` 时显示自定义副标题，最后回退「已安装」（`catalog_app_status_installed`）拼接功能计数（无计数时不拼接）。`rememberAppInstallState` 在首选 `iconPackage` 仍在加载或已安装时优先返回其图标，避免加载期闪变其它目标图标；详情卡 `entryInstall` 同样经 `rememberEntryInstall` 复用 `appState`。搜索应用条目 `AppSearchResultRow` 同样用 `rememberAppInstallState` 与 `rememberEntryInstall` 复用同一 `state` 计算 `entryInstall`，`enabled = entryInstall.entryAvailable` 且点击有守卫；状态行调 `resolveHomeEntrySummary(loading = state.loading || entryInstall.loading, ..., featureCount = 0, summaryText = null)` 并经 `SearchResultTexts(..., reason = null, statusNote = statusNote)` 以单行中性色文本显示，与首页/详情状态优先级一致且不重复显示原因行。
  - 多组件部分缺失提示：`SystemAppDetailCard` 的组件缺失检测包只取本页分区的 `componentPackage`（`realTargetPackages`），仅在组件检测完成且部分已安装、部分缺失时（`partialMissingPackages`）在副标题下追加一行单行省略提示：缺失名称由 `missingComponentDisplayNames` 解析（优先 `shortPackageNameRes` 短名称，其次组件分区标题，解析不到简短名称则跳过，绝不回退原始包名；全无可解析名称时用 `catalog_app_partial_missing_short`）。`rememberAppInstallState`、`rememberSystemAppState`、`SystemAppInstallRefresh` 与 `LocalOptionAvailability` 灰显机制保持不变。
  - 安装状态仓库与图标缓存（`SystemAppPackages`，`SystemAppPackageRepository.kt`）：包状态保存在共享 `mutableStateMapOf` 中，多处 `rememberSystemAppState` 读取同一缓存项；`request` 只在没有缓存且未加载时入队，`refresh` 经纯 Kotlin 协调器 `InstallRefreshTracker`（`AppInstallCachePolicy.kt`）调度——当目标包正在加载中又收到 `refresh` 时记入 `pendingRefresh` 而不丢弃，当前解析完成写回 `states` 后 `onComplete` 保持 `inFlight` 占位并立即补跑一次解析，直到某次执行期间没有新 `refresh` 才释放 `inFlight`；首次 `request` 的重复请求不额外排队。`resolve` 每次都会重新查询 `getApplicationInfo` 与 `label`（未安装时清除图标缓存并返回未安装），但位图解码经 `AppIconCache`（LRU，上限 128 项，同包写入新键时清理该包旧键）按 `(packageName, sourceDir, lastModified, sizePx)` 缓存——APK 未更新、路径未变且尺寸未变时直接复用缓存 `ImageBitmap`，不重复 `getApplicationIcon` / `toBitmap` 解码。`SystemAppInstallRefresh(packages)` 在所属 `LifecycleOwner` `ON_RESUME` 时对 `packages` 逐项调用 `SystemAppPackages.refresh`。
  - 必要作用域模型（`FeatureCatalog.requiredScopePackages(pageId)` 与 `CatalogScopePrompt`）：纯函数 `pageRequiredScopePackages(explicitRowScopes, appPackages, sections, childRequiredScopes)` 依次判定——① 入口行显式 `CatalogAppRow.scopePackages` canonical 非空时返回；② `appPackages` canonical 后恰为 1 个包时返回；③ 本页直接非 `isRelatedJump` 分区的 `componentPackage` 与非 `ARROW` 叶子 `targetPackages` canonical 并集恰为 1 个包时返回；④ 直接并集为空且所有子页 `requiredScopePackages` 均为同一个单元素列表时继承该值；⑤ 跨多个应用/进程或声明多个 `appPackages` 的页面返回空列表（绝不把整页目标合并成一次必需申请；各开关开启时由 `ensureScopeFor(spec)` 按自身 `targetPackages` 单独申请作用域，Hook 徽标在 `!scopeGranted` 时显示未生效）。canonical（`canonicalScopePackages`）滤除空白与 `*`，并经 `HookStatusTargets.canonical` 把 `android`/`system` 归一为 `system` 后去重。`CatalogScopePrompt` 仅在 `requiredScopePackages` 非空时挂载 lazy item，内部 `AnimatedVisibility(visible = activated && missingPackages.isNotEmpty(), enter = expandVertically(MiuixExpandSpec), exit = shrinkVertically(MiuixExpandSpec))` 控制无标题 `AppSectionCard` 展开/收起：第一行标题 `catalog_scope_not_granted`、副标题为 `missingScopePackages(packages, scope)` 的短名称（`rememberScopeShortName`），点击调用 `XposedServiceManager.ensureScope(missingPackages)` 只请求当前缺失必要作用域，结果经 `scopeRequestToastText` 提示 `module_scope_request_success` / `module_scope_request_failed` / `module_scope_request_partial`（`ensureScope` 内部已按最新实际授权结果核对并刷新 `scope`）；第二行 `catalog_scope_open_list` 经 `openAppSubPage(context, openInHost, AppSubPage.Scope)` 打开作用域页；模块未激活或授权完整时不可见且高度为 0。
  - `FeatureCatalog.availabilityPackages(specKey)`：若 `spec.type == ARROW` 且 `destinationFor(specKey).pageId` 与所属页 id 不同（或所属页为 null），取最终目标页的 `pageAvailabilityPackages(destination.pageId)`（即目标页门控可用性目标）；无所属页的其余规格返回空列表；页内非跨页项依次取组件分区包、自身 `targetPackages` 中的真实应用包；显式声明了 `targetPackages` 但只含 `system` 等系统占位符时返回空列表（按系统作用域处理，不被所属应用安装状态门控），仅当未声明 `targetPackages`（空列表）时才回退所属应用页可用性目标。应用详情页 `CatalogSectionCard` 逐配置项包裹 `CatalogOptionAvailabilityScope`，同页内个别纯系统作用域配置项不被宿主应用安装状态误门控；
  - 页面进入门控可用性目标 `CatalogAppSearchEntry.gateAvailabilityPackages`（由 `pageScopeModelById` 统一计算，`FeatureCatalog.pageAvailabilityPackages(pageId)` 对所有页面返回同一值）：有自身直接非 `ARROW` 叶子或 `directScope` 非空的页面用纯函数 `pageEntryGatePackages`——若页内直接非 `isRelatedJump`、且 `componentPackage` 为空的分区含纯系统作用域叶子（非 `ARROW`，显式声明 `targetPackages` 且无真实应用包），返回空列表表示页面进入不依赖宿主应用安装，否则等于 `directScope`；纯导航页（无直接非 `ARROW` 叶子且 `directScope` 为空）沿 `childrenByParentId` 子页递归——任一子页 `gateAvailabilityPackages` 为空则父页为空，否则取所有子页门控并集经 `realTargetPackages` 过滤（恒为 `availabilityPackages` 子集）。首页入口行（`HomeGroupCard` / `SystemAppRowContent`）、搜索应用结果行（`AppSearchResultRow`）与跨页跳转入口统一经 `rememberEntryInstall(gateAvailabilityPackages, availabilityPackages, state)` 计算入口状态：纯函数 `canReuseAvailabilityForEntry` 判定门控与可用性真实目标包集合相同时，直接复用已聚合的 `state` 经 `entryInstallFromAggregate` 推导（首页、详情卡与搜索不再对同一组包二次订阅/聚合）；目标集合不一致时由 `rememberPageEntryInstall` 单独聚合门控包（空门控直接返回 `entryAvailable = true`，不借用可用性聚合出的 `hostInstalled`）；最终按 `entryAvailable = pageEntryInstallEnabled(gateAvailabilityPackages, hostInstalled)`（`gatePackages.isEmpty() || hostInstalled`）判定能否进入/点击；应用图标按 `iconPackage` / `availabilityPackages` 展示；
  - `FeatureCatalog.appAvailabilityPackages` 只含应用条目可用性目标，`appIconPackages` 只含图标来源，`appTrackingPackages` 为两者并集；首页与全局搜索刷新 `appTrackingPackages`，单个目录页只刷新 `pageTrackingPackages(pageId)`；
  - 可用性与不可用原因统一由纯函数 `resolveOptionAvailability` 与组合入口 `rememberCatalogOptionAvailability` / `buildCatalogOptionAvailability` 计算：同时输入 `FeatureCatalog.availabilityPackages(specKey)`（或对应目标包集合）与 `spec.deviceScope`。详情页 `CatalogOptionAvailabilityScope`（含跨页跳转与关联入口 `ARROW`）、输入法页、调节条详情页 `PercentStyleContent` 与功能搜索结果行（`FeatureSearchResultRow`）全部共用这一入口（应用入口搜索结果 `AppSearchResultRow` 按页面门控 `entryAvailable` 与 `resolveHomeEntrySummary` 判定）；每个目标包只订阅一次安装状态；设备形态不在 `deviceScope` 内时详情与搜索均禁用灰显、不可点击并提示适用设备类型，目标包全部未安装且检测完成时优先提示未安装原因；
  - `FeatureCatalog.restartPackages(pageId)` 只汇总本页直接叶子配置项（含多选组合展开后的子配置项）的真实目标，不汇总子页面、系统应用行或图标包，排除 `*` / `system` / 空值；
  - 首页根入口页与跨页 `ARROW` 指向的二级页通过 `parentId` 形成可达树（首页根入口页 `parentId = null`，不在任何页 `sections` 中出现），不允许重复键、孤立页面或错误的父子关系；`parentId` 只用于目录归属、`childrenOf`、面包屑与搜索路径标题链（`pageTitlePath`），导航跳转只压入实际目标页，不按 `parentId` 重建父级链或裁剪历史；
  - 搜索结果按最终 `CatalogDestination` 去重，同一目的页优先保留应用入口并保留指向具体配置项的功能结果；候选与本地化文本按语言、屏幕配置、注册版本、索引版本、动态目标版本与目录版本缓存；结果列表使用 `LazyColumn` 分项渲染并保留 Miuix 分组圆角。
- 搜索结果定位与高亮规范（强制统一；实现位于 `ui/component/pref/SearchJump.kt`、`HookOptionsPage.kt`、`HookSectionList.kt`、`SearchLanding.kt` 与 `ui/component/search/AppSearchJump.kt`。页面不得自行实现滚动 / 闪烁逻辑，也不得在调用处覆盖本节数值）：
  1. **目标解析（`buildSearchTargets` / `resolveSearchLandingTarget`）**：配置键映射为 `SearchTarget.Section(section, specKey)`（本页）或 `SearchTarget.SubPage(subPage, path, specKey)`（子页面）。直接命中优先：配置项自身的 `key` 永远指向它所在的分区与卡片；`MULTI_SELECT` 的组合键与递归 `groupSpecs` 子配置键都指向所属顶层配置项卡片；`masterKey` 仅在未被任何配置项直接占用时才作为别名指向引用它的卡片；同一别名被多处引用时先出现的生效。目录页在 `buildSearchTargets` 结果上再经 `resolveSearchLandingTarget` 解析：`SEARCH_TARGET_FIRST_CARD` 解析为本页搜索目标表中的第一张功能卡片（跳过无配置项的分区）；本页没有任何配置项卡片时（如 App 字体页）退化为首个分区 + `SEARCH_TARGET_FIRST_CARD` 约定键，由该页把 `scope.cardModifier(SEARCH_TARGET_FIRST_CARD)` 挂到首张卡片（App 字体页的「添加」卡片）上；其他未知键不触发定位。**目标卡片 = 命中的那一张 `OptionSpec` 渲染块**（滑块的主开关行 + 滑块行、单选组整组单选项等同一 `OptionSpec` 的渲染内容视为同一张卡片），不是整个分区卡片组。
  2. **时序**：本页目标（`HookOptionsPage`）先等搜索浮层收起动画 `APP_SEARCH_OVERLAY_TRANSITION_MS`（400 ms）结束，再开始滚动与高亮；二级页面目标（`SearchLandingLazyColumn`、`HookSectionList`，含独立 Activity 二级页）等页面进入转场落位 `SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS`（500 ms）后再滚动与高亮。新的定位请求替换旧请求时取消旧请求的定位与高亮；定位协程因组合生命周期被外部取消（如请求变化导致效应重建）时保留请求与坐标锚点，由重新启动的效应从头重试；用户手势打断滚动时以用户操作为准，放弃本次定位与后续高亮并清理请求。
  3. **两步滚动 + 顶栏同步**：
     - ① 分区锚点：`animateScrollToItem(sectionItemIndex)`。`HookOptionsPage` 取 `(topContent != null ? 1 : 0) + sections.indexOf(section)`，`HookSectionList` 取 `sections.indexOf(section)`；目录页等含页头、说明或拆分规则行的自定义列表由 `SearchLandingScope.searchSectionItem` 在构建列表时记录每个分区首次出现项的实际下标。
     - ② 目标卡片完整可见：通过目标分区项与目标卡片上的 `onGloballyPositioned` 坐标锚点，按 `cardTop = LazyListItemInfo.offset + 卡片相对分区项根节点的纵向偏移`、`viewportHeight = viewportEndOffset - afterContentPadding` 计算，再按 `searchJumpVisibilityDelta` 追加一次最小 `animateScrollBy(delta)`：已完整落在可视区不滚动；底边越过底部则向下滚到卡片底边与可视区底部对齐；顶边越过顶部则回滚到顶边与可视区顶部对齐；卡片高度 ≥ 可视区高度则顶边对齐可视区顶部。卡片在可视区内时不得额外滚动；禁止改 `contentPadding`、插入占位项或直接改写 `firstVisibleItemIndex`。
     - ③ 顶栏同步：两次滚动结束后按最终滚动位置补齐为「手动滑到该位置」的状态。列表已离开顶部（`firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0`）时 `TopAppBarState.heightOffset = heightOffsetLimit` 且 `contentOffset = -饱和距离`（`max(RampStart + RampDistance, ProgressiveBlurRampDistance)`）；仍在顶部时两者归零。仅在 `heightOffsetLimit < 0f && heightOffsetLimit > -10_000f` 时写入折叠值。
  4. **目标卡片高亮（`searchJumpHighlight` / `playSearchJumpHighlight`）**：只作用于目标卡片根节点（`HookOptionView(modifier = …)` / 对应卡片 `modifier`），通过 `Modifier.drawBehind` 在卡片内容之下、分区 `Card` 底色之上叠加 `MiuixTheme.colorScheme.onSurface` 半透明矩形，峰值不透明度 `SEARCH_JUMP_HIGHLIGHT_PEAK_ALPHA = 0.12f`（浅色向黑灰压暗、深色向浅灰提亮）；由分区 `Card` 裁剪，组首 / 组尾自动贴合圆角，中间为通栏矩形；不修改 `CardColors`、文字与图标颜色，禁止用 `primary` 等高亮色替代灰色，禁止整组或分区标题闪烁。2 次脉冲，每次 140 ms 渐入 + 360 ms 渐出，两次间隔 80 ms，总时长 1080 ms，使用 `tween` 遵守系统动画时长缩放（系统关闭动画时脉冲直接结束）；滚动与顶栏同步完成后才开始播放，开始与结束进度归零且只在绘制阶段读取；`SearchJumpRequest` 按实例区分，连续命中同一目标也会重新定位与重放；结束后清空请求并移除高亮修饰符与坐标锚点。
  5. **页面接入与二级页面交接**：
     - 目录页通过 `CatalogPageScreen` / `CatalogPageActivity` / `BaseSubPageActivity` 的 `LocalSearchTarget`、`SEARCH_TARGET_EXTRA` 接收路由目标（`normalizeSearchTarget` 规范化，空白视为普通导航）；`SearchLandingLazyColumn(sections = …)` 每次携带非空 `searchTarget` 进入页面（例如从搜索结果再次打开同一页面）都会重新落地一次，原地更新为新的非空 `searchTarget` 时重新落地；`searchTarget == null` 不进入落地分支。导航栈在离开或复用页面时清除旧目标，返回已访问页面不会重复落地或闪烁。`searchSectionItem(section) { scope -> … }` 记录分区项下标并向内容提供 `scope.sectionModifier` 与 `scope.cardModifier(spec)`；同一分区拆成多个列表项时仅首项承载分区锚点，目标卡片修饰符按配置键匹配；页面没有配置项卡片时用 `scope.cardModifier(SEARCH_TARGET_FIRST_CARD)` 标记首张卡片。
     - `HookOptionsPage` 的 `subPages` 命中时：每次开始新的搜索跳转前 `AppSearchJump.clear()`，随后 `AppSearchJump.request(specKey)` 并调用 `HookSubPage.onOpen()`；目标页使用 `HookSectionList` 读取 `AppSearchJump.pending`，消费一次并按 `buildSearchTargets(sections, emptyList())` 解析，未命中本页时静默丢弃。`HookOptionsPage`、`HookSectionList` 与 `SearchLandingLazyColumn` 共用 `SearchJumpState.executeJump` / `executeJumpAt` 同一实现。

```kotlin
// 唯一数值来源：ui/component/pref/SearchJump.kt（调用处与页面不得覆盖）
internal const val SEARCH_JUMP_HIGHLIGHT_PEAK_ALPHA = 0.12f  // onSurface 灰色峰值不透明度
internal const val SEARCH_JUMP_HIGHLIGHT_FADE_IN_MS = 140    // 渐入
internal const val SEARCH_JUMP_HIGHLIGHT_FADE_OUT_MS = 360   // 渐出
internal const val SEARCH_JUMP_HIGHLIGHT_GAP_MS = 80L        // 两次脉冲间隔
internal const val SEARCH_JUMP_HIGHLIGHT_PULSES = 2          // 脉冲次数（总时长 1080 ms）
internal const val SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS = 500L  // 二级页面转场落位等待
// 搜索结果页面入口 / 系统应用行的首卡约定键（ui/component/pref/SearchLanding.kt）
internal const val SEARCH_TARGET_FIRST_CARD = "__hyperrefine_first_card__"
```

```kotlin
@Composable fun AppSearchOverlay(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    blurEnabled: Boolean = true,
    scrollOffset: () -> Float = { 0f },
    searchTopPadding: () -> Dp = { 0.dp },
    content: @Composable ColumnScope.(String) -> Unit,
)
@Composable internal fun AppSearchResults(
    query: String,
    onPick: (CatalogDestination) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    searchTopPadding: () -> Dp = { 0.dp },
)

@Stable class AppSearchState(initialExpanded: Boolean = false) {
    var expanded: Boolean
        private set
    fun open()
    fun close()
}
@Composable fun rememberAppSearchState(): AppSearchState   // rememberSaveable 持久化 expanded
val LocalAppSearchState: ProvidableCompositionLocal<AppSearchState?>
@Composable fun rememberAppSearchOpen(): (() -> Unit)?
```

**底栏宽度（复刻示例的收敛逻辑）**

手机竖屏底栏本就该铺满（左右各 24.dp 留白）；宽度变大后若继续拉伸，胶囊会被拉得很长、tab 间距也变得松散。`BottomNavigationBar` 因此按示例的做法收敛：

```kotlin
val actionWidth = GlassNavigationBarDefaults.Height + GlassNavigationBarDefaults.ActionSpacing
val available = maxWidth - actionWidth + (10.dp * (tabCount - 1) - 6.dp)
val width = if (available > 400.dp) 344.dp + actionWidth else maxWidth
```

超过阈值时整条底栏收成「344.dp 胶囊 + 搜索按钮」并由父级 `Box` 居中，否则保持铺满（344.dp / 400.dp 为示例 4 个 tab 的实测值，本项目同样是 4 个 tab）。iOS 液态玻璃底栏同时避开横屏开孔与侧边系统导航，并在宽屏居中。

<br>

## 6. 二级页面路由与模板

包名：`cn.ianzb.hyperrefine.ui.component` / `...ui.screen.subpage` / `...ui.screen.features`

当前功能目录统一由 `FeatureCatalog` 驱动：`AppSubPage` 将目录页面 id 与标题、独立启动入口绑定，主导航内通过 `AppSubPageContent` 渲染 `CatalogPageScreen`，独立启动由共享的 `CatalogPageActivity` 承载。目录页的 `CatalogPage.parentId` 只用于目录归属与路径展示，页面返回栈由 `AppNavigationPolicy.kt` 按实际访问历史维护（见 §6.4）。独立功能页统一由共享的 `CatalogPageActivity` 承载；`HookSubPage` 与 `BaseSubPageActivity` 仍保留给独立定制页面或模板示例。

### 6.1 `SubPageScaffold`

```kotlin
@Composable
fun SubPageScaffold(
    title: String,
    isBlurEnabled: Boolean,
    onBack: () -> Unit,
    topBarActions: (@Composable () -> Unit)? = null,   // 顶栏右侧扩展槽
    content: @Composable (PaddingValues) -> Unit,
)
```

使用 `AppPageScaffold` 提供玻璃顶栏和统一的页面采样层。玻璃对话框与下拉从 `LocalPreferenceBackdrop` 获取页面内容采样源，关闭背景模糊时使用不透明材质。顶栏位于采样层之外，主页面弹层统一挂到根 Scaffold。应用顶栏采用 miuix Glass 材质的渐进模糊参数；「顶栏渐变」功能的强度和不透明度设置用于被 Hook 的应用。二级页列表应把自己的 `LazyListState` 传给 `pageScrollModifiers(contentState = ...)`，使短列表也能正常回弹。

主导航通过 miuix `NavDisplay` 展示 `AppPageRoute.SubPage`（`contentKey = { route -> route.entryKey() }`），侧栏在路由宿主外持续显示。列表直接使用 `SubPageScaffold` 提供的 `contentPadding`，侧栏起始留白在测量阶段读取。独立的二级页入口可继续使用 `BaseSubPageActivity`。

#### 页面安全区与侧栏留白

- 水平方向取系统栏、窗口标题栏和挖孔安全区的并集，再在逻辑起始边加动态侧栏宽度。向左或向右横屏时，左右安全区分别取窗口实际值。
- 主页面列表和许可证页使用 `AppLazyPage`，详情页使用 `SubPageScaffold` 提供的边距。「关于」页的标志和列表共用同一水平边距。页面只添加自身的内容间距。
- 顶栏和搜索内容共享水平安全区，顶部留白包括状态栏、窗口标题栏和挖孔。背景和玻璃采样层仍使用完整窗口。

#### miuix 0.9.5 组件用法（rc06）

- 图标使用可变字重的 `miuix-icons-symbol`。模板以 `MiuixIcons.Symbol` 提供导航、顶栏与搜索图标，接受 `ImageVector` 的组件通过 `toImageVector()` 接入。主页、设置和复制使用 `AppOutlineIcons` 中的线框矢量，主页模块状态水印使用独立矢量。
- 设置分组的标题和卡片行使用稳定的列表键与 `Modifier.animateItem()`。Monet 模式切换时，取色行淡入或淡出，后续项目平滑移动。
- 页面与弹层的可见区域模糊裁剪、后台恢复时的玻璃资源重建、下拉锚点动画和按钮按压反馈由 miuix 组件提供。

- 「关于」页的链接分组和批量重启对话框的列表使用 `GlassCard`。该组件提供主题自适应的半透明填充，卡片无需单独录制和模糊背景。「关于」页关闭背景模糊时使用普通卡片配色。
- 顶栏采用库默认的渐进模糊延伸范围。全局搜索在结果向上滚动时切换输入框材质，滑块沿用 `SliderPreference` 自带的轨道点按和拖动。
- `GlassDialog` 和 `GlassDropdownPreference` 注册到根 `Scaffold`。对话框内使用 `GlassDialogButton` 和状态化的 `GlassTextField`。弹窗动画、下拉安全区与滚动指示、圆角和模糊渲染采用库默认实现。
- 本机更新日志使用 `GlassBottomSheet`。标题区的渐进模糊由正文的实际滚动量驱动，弹层返回的标题留白放在滚动内容内部。背景模糊关闭时使用实色弹层。
- 正文、页面弹层和导航栏沿用独立的采样层。需要不透明底色的采样层使用 `rememberLayerBackdrop(backgroundColor = ...)`，让 miuix 单次录制内容。
- 系统动态取色由 `ThemeController` 提供。应用自己的明暗判断与 rc06 玻璃组件使用相同的背景亮度阈值。
- 现有导航由 `GlassNavigationBar`、`GlassNavigationRail` 和 `NavDisplay` 负责。浮动操作按钮、浮动工具栏、可滚动标签栏和锚点展开路由可用于新增的相应交互。

宽屏二级页通过 `selectedIndex = -1` 清除主标签高亮。点击侧栏标签会即时退出二级路由，再由主界面 Pager 负责标签切换动画。

顶栏与「第三方许可证与致谢」页完全同一条代码路径（`AppPageScaffold` 默认的 miuix `GlassTopAppBar`），不自行绘制任何顶栏 / 返回按钮：返回按钮就是组件库的 `GlassIconButton` + `MiuixIcons.Symbol.ChevronBackward`。

页面列表必须接上 `pageScrollModifiers`，否则顶栏不知道内容是否滚动；纯分区列表的二级页面统一用 `HookSectionList` 渲染，这样搜索命中二级页面内的功能时也会自动滚动定位并灰色闪烁目标卡片（见 §5.10 第 5 条）：

```kotlin
@Composable
fun HookSectionList(
    sections: List<HookSection>,
    listState: LazyListState,
    modifier: Modifier = Modifier,                       // 传 fillMaxSize + pageScrollModifiers
    contentPadding: PaddingValues = PaddingValues(0.dp),  // 用 SubPageScaffold 提供的 contentPadding
    scrollBehavior: ScrollBehavior? = null,             // 传 LocalSubPageScrollBehavior.current
    onArrowClick: (OptionSpec) -> Unit = {},
    externalSearchKey: String? = null,                  // 页面自身待定位键（可选）
    onExternalSearchHandled: () -> Unit = {},
)

@Composable
override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    HookSectionList(
        sections = sections,
        listState = listState,
        modifier = Modifier.fillMaxSize().then(
            if (scrollBehavior != null) {
                Modifier.pageScrollModifiers(
                    showTopAppBar = true,
                    topAppBarScrollBehavior = scrollBehavior,
                    contentState = listState,   // 必传：用于判断页面是否真的有滚动余量
                )
            } else {
                Modifier
            },
        ),
        contentPadding = contentPadding,
        scrollBehavior = scrollBehavior,
    )
}
```

- `HookSectionList` 进入组合时会消费 `AppSearchJump` 交接的二级页面搜索键（父页面 `HookSubPage` 命中时登记），等 500 ms 转场落位后滚动定位并灰色闪烁目标卡片；独立 Activity 二级页与主导航内二级页走同一条路径。
- 带页头、说明卡或拆分规则行的目录页使用 `SearchLandingLazyColumn(sections = …)` + `searchSectionItem(section) { scope -> … }`，并把 `scope.sectionModifier`、`scope.cardModifier(spec)` 传给分区卡片与目标卡片，走同一套 `SearchJumpState` 规则（见 §5.10）。
- 不使用 `HookSectionList` / `SearchLandingLazyColumn` 的自定义二级页可以自行放 `HookSectionCard` / `HookOptionView`，但不会自动定位与闪烁。

- `contentState` 会让脚手架知道「页面能不能滚」。内容不足一屏时顶栏不接管上滑手势，由 `overScrollVertical` 做弹性回弹，回弹位移写入 `TopAppBarState.overscrollOffset`：**上滑回弹过程中玻璃带区与渐变模糊会照常出现**，松手后回弹并恢复大标题，不会卡在折叠态。
- 内容可以滚动时就是标准行为：上滑先折叠大标题，滚到边界后弹性回弹，同样带模糊。

### 6.2 `BaseSubPageActivity`

```kotlin
abstract class BaseSubPageActivity : ComponentActivity() {
    protected abstract val titleRes: Int
    protected open val topBarActions: (@Composable () -> Unit)? = null   // 顶栏右侧扩展槽，默认不显示
    @Composable
    protected abstract fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues)
}
```

自动套用模块配置（主题模式、背景模糊），使用系统默认页面切换动画；`topBarActions` 会透传给 `SubPageScaffold`，子类可覆写为 `{ QuickActionsAction(listOf("com.android.systemui")) }`。子类示例：

```kotlin
class MySubPageActivity : BaseSubPageActivity() {
    override val titleRes = R.string.my_subpage

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item { Card { BasicComponent(title = "Hello") } }
        }
    }
}
```

在 `AndroidManifest.xml` 注册：

```xml
<activity android:name=".ui.screen.mysub.MySubPageActivity"
    android:exported="false"
    android:theme="@style/Theme.HyperRefine" />
```

> `HookSubPage` 适用于独立定制页面：在父页 `HookOptionsPage(subPages = ...)` 中传入 `HookSubPage(titleRes, specs, onOpen, subPages = ...)`，子页面自身无需再放搜索栏（见 5.4）；命中子页面功能时父页通过 `AppSearchJump` 交接目标键，子页面用 `HookSectionList` 渲染分区即可自动定位并灰色闪烁目标卡片。目录功能页则通过 `FeatureCatalog` 自动提供搜索路径与目标页面，无需再手工传入 `subPages`。

### 6.3 `SafeModeActivity`（安全模式页）

在设置页「模块」分区提供入口，点击进入 `ui.screen.safemode.SafeModeActivity`：

- 列出全部被 Hook 应用（即当前作用域），逐项用 `Switch` 控制其安全模式；
- 打开：该应用下次启动跳过全部 Hook（JavaHook + NativeHook）；关闭：恢复并清空崩溃计数；
- 顶部固定声明文案（`safe_mode_declaration`）；若已有应用被自动禁用，设置页会额外显示 `safe_mode_active_title` 声明。

`SafeModeReader` 新增：

```kotlin
fun setSafeMode(packageName: String, enabled: Boolean)  // 手动开关
fun reset(packageName: String)                          // = setSafeMode(pkg, false)
```

### 6.4 导航栈策略与路由身份

包名：`cn.ianzb.hyperrefine.ui.screen.subpage`（`AppNavigationPolicy.kt`、`AppSubPage.kt`）

**核心原则**：目录层级（`CatalogPage.parentId`）与用户实际导航历史分离。所有应用内二级页跳转（普通入口、跨分类入口、相关设置、跨页依赖、状态栏图标详情、全局搜索结果）统一走 `openCatalogDestination` / `openAppSubPage` → `LocalOpenAppSubPage`（宿主内为 `MainActivity` 的 `openSubPage`）→ `applyAppSubPagePush(backStack, route)`，不根据 `parentId` 插入未访问的父级页面，也不截断已有历史。`LocalOpenAppSubPage` 为空（独立 `CatalogPageActivity` / `BaseSubPageActivity` 或外部 Intent 场景）时，`openAppSubPage` 向 `page.standaloneActivity ?: CatalogPageActivity` 发起 `startActivity`（附带 `EXTRA_PAGE_ID`、`EXTRA_ARGUMENT` 与经 `withSearchTarget` 写入的 `SEARCH_TARGET_EXTRA`），由系统 Activity 任务栈保留来源并在返回时 `finish()` 回到来源。`CatalogPageActivity` 遇到未知 `pageId` 时在 `LaunchedEffect` 中 `finish()`。

**路由与页面身份**

```kotlin
internal sealed interface AppPageRoute : NavKey {
    data object Main : AppPageRoute
    data class SubPage(
        val page: AppSubPage,
        val searchTarget: String? = null,
        val argument: String? = null,
    ) : AppPageRoute
}

internal data class AppSubPageEntryKey(val pageId: String, val argument: String?)
internal fun AppPageRoute.SubPage.entryKey(): AppSubPageEntryKey
```

- `entryKey` 由 `pageId` 与业务参数 `argument` 组成，不含 `searchTarget`。`NavDisplay` 的 `entry<AppPageRoute.SubPage>(contentKey = { route -> route.entryKey() })` 因此满足「`contentKey` 唯一且 `toString()` 唯一」，同时同一页面的定位目标变化不会被视为替换新页面。
- 状态栏图标详情页（`FeatureCatalog.SB_ICON_DETAIL_ID`）依靠 `argument = component.id` 区分不同图标：Wi-Fi、移动网络、时钟等详情各自独立入栈、互不覆盖；普通点击图标打开详情时 `searchTarget = null`（不触发首卡高亮）。
- `Scope`、`SafeMode`、`Licenses` 是 `AppSubPage` 的特殊页面 id（`AppSubPage.isKnown` 包含它们，`standaloneActivity` 分别指向对应独立 Activity），既可在宿主栈内压栈返回，也可通过独立 Activity 启动。

**入栈与出栈规则**（`pushAppSubPage(current, route)` / `popAppSubPage(current)`，只处理 `Main` 根之上的二级页序列）：

1. 入参先经 `normalized()` 规范化 `searchTarget`；`page.id` 不在 `AppSubPage.isKnown` 中时原样返回 `current`。
2. 栈顶与目标 `entryKey` 相同（重复点击当前页）：未携带新的非空 `searchTarget`（或为相同 `searchTarget`）时返回原列表实例，不重复入栈、不清除已有定位；携带不同非空 `searchTarget` 时原地替换栈顶路由。
3. 目标 `entryKey` 已存在于栈内非栈顶位置（循环 / 交叉跳转）：弹出其上方的所有页面并复用原位置的 `route` 实例（保留原页面滚动位置与展开状态）；清除保留栈内各页面残留的 `searchTarget`，仅当本次显式携带非空 `searchTarget` 时在该实例上原地更新并定位，否则以无定位目标状态展示，避免返回后重放定位与闪烁。
4. 其余情况先清除 `current` 中所有页面的 `searchTarget`，再 `current + target` 压入栈顶（搜索定位目标只对当次落地页面生效）；`popAppSubPage` 弹出栈顶后同样清除新栈顶残留的 `searchTarget`。因此跨分类连续交替跳转有界收敛，不会无限堆积。

`applyAppSubPages(stack: NavBackStack, target: List<AppPageRoute.SubPage>)` 把目标二级页序列写入栈底固定为 `AppPageRoute.Main` 的 `NavBackStack`：先对重叠槽位逐个写入变化的 `route`（`entryKey` 不变，`NavEntry` 身份不变，仅 `searchTarget` 等字段原地刷新，`navReconcile` 判定为 `None`），再裁剪尾部（`Pop` / `MultiPop`），最后追加尾部（`Push`）。由 `pushAppSubPage` / `popAppSubPage` 产生的目标保证 `contentKey` 列表始终前缀相关，不会触发 `Replace` / `ReplaceAll` 替换转场。

- 返回键 / 返回手势：栈内返回统一走 `closeSubPage`（`applyAppSubPagePop`）或 `NavDisplay(onBack = closeSubPage)`，严格弹出栈顶回到上一个实际访问页面。切换主标签（`onItemSelected`）是明确的「回到主标签」操作，调用 `applyAppSubPages(backStack, emptyList())` 清空二级页栈。
- 状态保存与恢复：`rememberAppPageBackStack()` 使用 `appPageBackStackSaver` 保存全部二级页（`encodeAppSubPageRoute` 编码为 `pageId|argument|searchTarget`），恢复时经 `decodeAppSubPageRoute` 过滤未知页面与畸形项后交给 `canonicalAppSubPageHistory`（按上述入栈策略折叠重复与循环条目，保证 `entryKey` 唯一），再放入以 `AppPageRoute.Main` 为栈底的 `navBackStackOf`。横竖屏切换与配置变化由同一 Saver 处理。
- 自动化测试：`AppNavigationPolicyTest` 覆盖普通父子、跨分类、多层连续跳转、重复点击、栈顶原地更新、循环复用、`argument` 身份、特殊页、根保护与随机序列 reconcile 类型；`CatalogNavigationReturnTest` 遍历全目录跨页 / 跨父级 `ARROW`、相关设置、跨页 `dependsOn` 依赖、系统应用行、状态栏图标与搜索结果目标，验证直接压入与精确返回来源实例。

---

## 7. 接入步骤

> 以本模板为基础二次开发时需要修改的**全部内容**（包名、应用名、图标、关于页链接、许可证列表、模块元数据、Hook 代码、配置项、导出文件名等）见 [二次开发指南](CUSTOMIZE.md)。
>
> 实现指定应用的 Hook、或参考其他模块复刻功能时的完整流程（真机 `adb` 扫描授权、隐私边界与开源合规）见 [模块开发工作流](WORKFLOW.md)。

### 7.1 新增一个 Hook 目标

1. 在 `:hook` 的 `META-INF/xposed/scope.list` 加入目标包名。
2. 新建 `BaseHook` 子类实现 `init()`。
3. 新建 `BaseLoad` 子类，在 `onPackageLoaded` 中通过 `initHook(hook, HookPrefs.getBoolean(key, false))` 声明。
4. 在 `HookEntryRegistry` 中登记该 `BaseLoad`。

```kotlin
class MyLoad : BaseLoad() {
    override val targetPackages = listOf("com.example.target")
    override fun onPackageLoaded(target: PackageTarget) {
        initHook(MyHook(), HookPrefs.getBoolean(MyHook.KEY, false))
    }
}

class MyHook : BaseHook() {
    override val key = KEY
    override fun init() {
        val clazz = Reflect.findClass("com.example.target.Foo", target.classLoader)
        HookHelper.findAndHookMethodAfter(clazz, "bar") { param ->
            HookHelper.log("bar called")
        }
    }
    companion object { const val KEY = "example_target_bar" }
}

// HookEntryRegistry
private val loads = listOf(MyLoad())
```

### 7.2 新增一个配置项并接入 UI

```kotlin
val spec = OptionSpec(
    key = "example_target_bar",
    type = OptionType.SWITCH,
    titleRes = R.string.example_target_bar,
    summaryRes = R.string.example_target_bar_summary,
    defaultBoolean = false,
    targetPackages = listOf("com.example.target"),
)
OptionRegistry.register(spec)

// 方式一：通用页面
HookOptionsPage(
    title = stringResource(R.string.page_title),
    sections = listOf(
        HookSection(R.string.section_switch, listOf(spec)),
    ),
)

// 方式二：单组件
Card { HookSwitchCard(spec) }
```

启用开关时，`HookSwitchCard` 会：
1. 写入配置（`ConfigState.set` → `PrefsStore` → 远程偏好）
2. 自动 `ensureScopeFor(spec)` 申请作用域
3. 若声明了 `deviceScope`，非白名单设备上保持可见但禁用灰显

---

## 8. 关键文件索引

| 关注点 | 文件 |
|---|---|
| 工程结构 / 目录地图 / 多文件改动 | `docs/STRUCTURE.md` |
| libxposed 入口 | `hook/src/main/java/.../hook/xposed/XposedEntry.kt` |
| Hook 封装 | `hook/.../hook/xposed/HookApi.kt` |
| 原生 Hook 封装 | `hook/.../hook/nativehook/NativeHookApi.kt`、`BaseNativeHook.kt` |
| 原生入口契约 / 模板 | `hook/src/main/rust/nativehook/`（`src/lib.rs`、`Cargo.toml`） |
| 反射工具 | `hook/.../hook/xposed/Reflect.kt` |
| 规则基类 | `hook/.../hook/base/BaseHook.kt`、`BaseLoad.kt`、`HookEntryRegistry.kt` |
| Hook 配置读取 | `hook/.../hook/prefs/HookPrefs.kt` |
| DexKit 缓存 | `hook/.../hook/dexkit/` |
| 模块元数据 | `hook/src/main/resources/META-INF/xposed/{java_init.list,module.prop,scope.list}` |
| 配置系统 | `app/.../prefs/` |
| 服务与状态 | `app/.../xposed/XposedServiceManager.kt`、`RootHelper.kt`、`SafeModeReader.kt` |
| 组件 | `app/.../ui/component/pref/`（`HookCards.kt`、`HookDropdownCards.kt`、`HookSliderCard.kt`、`HookTextCard.kt`、`HookOptionView.kt`、`HookOptionSupport.kt`、`HookOptionsPage.kt`、`HookSectionList.kt`） |
| 搜索定位 / 高亮 / 交接 | `app/.../ui/component/pref/SearchJump.kt`、`SearchLanding.kt`、`app/.../ui/component/search/AppSearchJump.kt`（规范见 §5.10） |
| 全局搜索界面 | `app/.../ui/component/search/`（`AppSearchOverlay.kt`、`AppSearchResults.kt`、`AppSearchState.kt`） |
| 分组卡片容器 | `app/.../ui/component/AppSectionCard.kt`（`AppSectionCard` / `Modifier.sectionCardPadding()`） |
| 顶栏重启应用 | `app/.../ui/component/QuickActionsAction.kt` |
| 显隐动画 | `app/.../ui/util/MiuixAnimations.kt`（`MiuixExpandSpec`） |
| 二级页面模板 | `app/.../ui/component/SubPageScaffold.kt`、`app/.../ui/screen/subpage/AppSubPage.kt`、`BaseSubPageActivity.kt` |
| 功能页 | `app/.../ui/screen/features/FeatureCatalog.kt`（目录数据派生与查询门面）、`catalog/`（领域 `CatalogPage` 与 `HomeCatalog.kt` 首页分组/入口行声明）、`FeaturesPage.kt`、`CatalogPageActivity.kt` |
