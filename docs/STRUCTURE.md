# 工程结构与开发规范

> **文档定位**
> - 负责：仓库边界、目录地图、文件级改动路线、上下文纪律、验证顺序。
> - 不负责：字段级接口与组件行为（见 [`API.md`](API.md)）、adb 授权与合规（见 [`WORKFLOW.md`](WORKFLOW.md)）、二次开发标识清单（见 [`CUSTOMIZE.md`](CUSTOMIZE.md)）。
> - 前置：先按根目录 [`AGENTS.md`](../AGENTS.md) 的任务路由选择入口；本文不重复任务索引。
>
> 本文回答两个问题：**改一个功能要动哪些文件**，以及**怎样用最小的读取范围定位问题**。
>
> 配套文档：接口与接入细节见 [`API.md`](API.md)，Rust Hook 见 [`NATIVE_HOOK.md`](NATIVE_HOOK.md)（契约 / 构建 / 接入）与 [`NATIVE_HOOK_SPEC.md`](NATIVE_HOOK_SPEC.md)（行为规范），真机 / 逆向 / 合规见 [`WORKFLOW.md`](WORKFLOW.md)，包名与二次开发清单见 [`CUSTOMIZE.md`](CUSTOMIZE.md)。
>
> 快照：`1.18.0`（`versionCode = 31`）。目录和文件数量会随版本变化，结构约定保持稳定。

## 0. 本文导航

- 找文件、确认仓库边界、理解模块依赖 → §1–4
- 改一个已有功能 / 新增开关 / 新增二级页 → §4–5
- 查工程规范、命名、可见性、Hook 侧约束 → §6
- 查具体符号、缩小读取范围 → §7
- 构建后验证、改动前自检 → §8–9
- 改本文的时机 → §10

字段名、函数签名、组件参数不在本文展开；以 [`API.md`](API.md) 为准。

## 1. 仓库边界与上下文控制

仓库里真正需要阅读的源码只有两个模块，但工作区还存在大量**生成物和本地逆向产物**。它们不应进入上下文。

| 路径 | 是否提交 | 用途 | 阅读建议 |
|---|---|---|---|
| `app/` | 是 | Compose UI、配置系统、服务与状态 | 按功能页定点读取 |
| `hook/` | 是 | libxposed 入口、Hook 封装、各领域 Hook、Rust 原生库 | 按包定点读取 |
| `docs/` | 是 | 权威开发文档 | 先读对应主题，不要通读全部 |
| `gradle/` | 是 | Version Catalog 与 Wrapper | 只在改依赖时读 |
| `build/`、`app/build/`、`hook/build/` | 否 | Gradle 产物 | **不要读**；需要时重新构建 |

工作区还可能包含不提交的构建产物、抓包 / 截图、逆向报告和本机 SDK / 签名配置。这些内容都不应进入上下文；具体边界与存放约定见 [`WORKFLOW.md`](WORKFLOW.md)。

### 1.1 为什么不能全读

工作区可能包含构建产物、抓包、逆向报告等本地内容，体积通常远大于 Git 跟踪的源码。**源码规模不等于工作区体积**，所以定位应依赖 `git ls-files`、按路径读取和关键词搜索，而不是递归列目录。

### 1.2 最小读取原则

1. 先确定“功能垂直切片”：配置键 → Hook 类 → Load → UI 声明 → 文案 → 变更记录。
2. 用 `git ls-files` 限定 Git 跟踪的源码，避免把 `build/` 和本地逆向目录扫进来。
3. 先 `grep` 找符号，再按行号 `read` 前后 40–80 行；不要从第 1 行读到文件尾。
4. 看差异先 `git diff --stat`，再看 `git diff -- <path>`；不要对全仓库打印 diff。
5. 构建 / 测试输出重定向到临时文件，只读尾部错误段。
6. 一次性任务结束后，把“结论、文件、未决项”写进任务记录或本文对应章节，避免下次重新探索。

## 2. 模块关系

```text
┌─────────────────────────────┐
│ :app                        │
│ Compose UI / 配置 / 服务状态 │
│  └─ 依赖 :hook 共享键与类    │
└──────────────┬──────────────┘
               │ implementation(project(":hook"))
┌──────────────▼──────────────┐
│ :hook                       │
│ libxposed 入口 / Hook 封装  │
│ 领域 Hook / Native / DexKit │
└──────────────┬──────────────┘
               │ libxposed API 102
        ┌──────▼──────┐
        │ 目标进程     │
        │ SystemUI /  │
        │ system_server│
        └─────────────┘
```

- `:app` 是普通 Android 应用，负责界面、配置持久化、作用域申请、Hook 状态展示和重启入口。
- `:hook` 是 Android Library，只包含 Hook 运行时、配置键常量、设备/版本规则和原生库；**不要**在 `:hook` 里引用 `:app` 的 Compose、`R` 或页面类。
- 两侧共享的配置键放在 `:hook` 的 `*Keys.kt` 或 Hook 的 `companion object`，`:app` 直接引用同一常量，避免字符串漂移。

## 3. 目录地图

### 3.1 `:app`（`app/src/main/java/cn/ianzb/hyperrefine/`）

| 路径 | 职责 | 关键文件 |
|---|---|---|
| `prefs/` | 配置声明、持久化、迁移、导入导出 | `OptionSpec.kt`、`OptionType.kt`、`OptionRegistry.kt`、`ConfigState.kt`、`PrefsStore.kt`、`PrefsMigrations.kt`、`ConfigBackup.kt`、`ConfigBackupValidator.kt` |
| `ui/screen/features/` | 功能目录、配置声明与页面内容 | `FeatureCatalog.kt`（目录查询/搜索/可用性门面）、`catalog/`（`CatalogPage` 领域声明与 `HomeCatalog.kt` 首页分组/入口行声明）、`FeaturesPage.kt`、`FeatureSpecs.kt`、`AppSpecs.kt`、`AppExtrasSpecs.kt`、`DomainExtraSpecs.kt` 与各领域 `<domain>/<Domain>ExtraSpecs.kt`、`CatalogPageActivity.kt`、自定义内容页 `CapsuleActivity.kt` / `ImeActivity.kt` / `AppFontActivity.kt` / `PercentStyleActivity.kt` / `NetworkIconsActivity.kt` / `IconSettingsActivity.kt` |
| `ui/component/pref/` | 通用配置组件与 `HookOptionsPage` | `HookOptionsPage.kt`、`HookTextCard.kt` 等 |
| `ui/screen/subpage/` | 二级页路由、返回栈策略与模板 | `AppSubPage.kt`、`AppNavigationPolicy.kt`、`BaseSubPageActivity.kt`、`SubPageScaffold` |
| `ui/screen/{home,settings,about,scope,safemode}/` | 主页、设置、关于、作用域、安全模式 | 按页面定位 |
| `ui/theme/`、`ui/icons/`、`ui/util/` | 主题、图标、模糊等 UI 工具 | 只在改视觉基础设施时读 |
| `xposed/` | 模块服务、Hook 状态、Root、重启、安全模式读取 | `XposedServiceManager.kt`、`HookStatus*.kt`、`AppRestarter.kt`、`RootHelper.kt`、`RootCommandPolicy.kt` |
| `util/` | 通用工具 | 按引用定位 |

功能目录只从 `FeatureCatalog` 读取：首页分组、页面归属、标题、父子关系、分区顺序、搜索路径、首页入口行、页面可用性目标与页面重启目标由 `FeatureCatalog.kt`（数据派生与查询门面）及 `catalog/` 下的声明文件（`HomeCatalog.kt` 声明 6 个首页分组入口行与附加应用入口行，各领域 `*Catalog.kt` 声明 `CatalogPage`，`DomainCatalog.kt` 汇总各领域页列表，`CatalogSectionFactory.kt` 提供分区构造 helper）共同构成，不另建平行目录表。`FeatureSpecs.kt`、`AppSpecs.kt`、`AppExtrasSpecs.kt`、`DomainExtraSpecs.kt`（汇总各领域 `<domain>/<Domain>ExtraSpecs.kt`）声明 `OptionSpec`；`FeaturesPage.kt` 按 `FeatureCatalog.homeGroups` 渲染 6 个首页分组卡片并在顶栏提供「隐藏未安装应用」开关，二级页统一由 `AppSubPage` 映射到 `CatalogPageScreen`（独立启动时由 `CatalogPageActivity` 承载）。返回栈由 `AppNavigationPolicy.kt` 按实际访问历史维护，与 `parentId` 目录层级分离（接口契约见 [`API.md`](API.md) §6.4）。**新增普通开关或新页面优先改目录与 specs，不要为每页新建 Activity 或平行注册表。** 目录分组与层级、四类包语义及统一可用性规则见 §6.6。

### 3.2 `:hook`（`hook/src/main/java/cn/ianzb/hyperrefine/hook/`）

| 路径 | 职责 |
|---|---|
| `base/` | `BaseHook`、`BaseLoad`、`HookEntryRegistry` 等生命周期基类 |
| `xposed/` | `XposedEntry`、`HookHelper` 等 libxposed 适配层 |
| `prefs/` | `HookPrefs`，Hook 侧读取配置的唯一入口 |
| `dexkit/` | DexKit 查询与缓存 |
| `nativehook/` | Rust 原生 Hook 的 Java 侧封装 |
| `device/` | `DeviceType`、设备白名单与覆盖逻辑 |
| `rule/` | 版本 / 条件筛选 |
| `safemode/` | 安全模式兜底 |
| `systemui/` | 状态栏、控制中心、锁屏、通知、音量等 SystemUI Hook |
| `systemserver/` | `system_server` 侧 Hook |
| `connect/`、`browser/`、`passkey/`、`home/`、`miuix/`、`misound/`、`notification/`、`securitycenter/`、`sogou/`、`status/`、`volume/`、`assistant/`、`voiceassist/`、`packageinstaller/` | 按目标应用 / 领域分包 |

领域包内常见命名：

- `*Keys.kt`：配置键常量，App 与 Hook 共用。
- `*Hook.kt`：一个功能单元，继承 `BaseHook`，实现 `init()`。
- `*Runtime.kt`：跨 Hook 共享的运行时状态 / 视图操作。
- `*Load.kt`：把一个或多个 Hook 挂到目标包的生命周期上。
- `*Config.kt`：纯数据、枚举、默认值。

### 3.3 资源与模块元数据

| 路径 | 用途 |
|---|---|
| `app/src/main/res/values/strings.xml` | 默认中文文案 |
| `app/src/main/res/values-en/strings.xml` | 英文文案；新增中文键必须同步 |
| `hook/src/main/resources/META-INF/xposed/java_init.list` | Java 入口，当前为 `cn.ianzb.hyperrefine.hook.xposed.XposedEntry` |
| `hook/src/main/resources/META-INF/xposed/module.prop` | `minApiVersion=102`、`targetApiVersion=102`、`staticScope=false` |
| `hook/src/main/resources/META-INF/xposed/scope.list` | 允许的作用域包（当前 82 个），新增目标包必须同步 |
| `hook/src/main/resources/META-INF/xposed/native_init.list` | 原生库名，当前 `libnativehook.so` |
| `hook/src/main/jniLibs/arm64-v8a/` | 预编译原生库 |
| `hook/src/main/rust/nativehook/` | Rust 源码与 `Cargo.toml` |

`AndroidManifest.xml` 中，功能页面 Activity 默认不导出；只有 `MainActivity`（模块设置入口）和启动图标 alias 对外。目录二级页统一由 `.ui.screen.features.CatalogPageActivity` 承载（`exported=false`），新增目录页只改 `FeatureCatalog`，无需逐页注册 Activity；独立页面使用 `BaseSubPageActivity` 时仍需单独注册。目录接线详见 §5.3。

## 4. 一条功能的完整链路

以“新增一个布尔开关 + SystemUI Hook”为例：

```text
OptionSpec(key = X)                 BaseHook(key = X)
        │                                  │
        ▼                                  ▼
FeatureSpecs / AppSpecs             BaseLoad.targetPackages
        │                                  │
        ▼                                  ▼
FeatureCatalog 页面 / 搜索登记 ───►  HookPrefs.getBoolean(X)
        │                                  │
        ▼                                  ▼
目录页面渲染                       目标进程 BaseHook.init()
```

必须按顺序检查的 7 个连接点：

1. **配置键**：放在 `:hook` 的 `*Keys.kt` 或 `companion object`，小写下划线，不带 `prefs_key_` 前缀。
2. **Hook 类**：继承 `BaseHook`，`key` 与 `OptionSpec.key` 完全一致；`init()` 内完成 hook 注册。
3. **Load**：在对应 `BaseLoad.onPackageLoaded` 中用 `HookPrefs.getBoolean(key, false)` 决定是否初始化，并加入 `targetPackages`。
4. **注册**：`HookEntryRegistry` 登记该 Load；`system_server` 目标还要进入 `systemServerLoads()` 的过滤范围。
5. **作用域**：目标包写入 `scope.list`；原生库写入 `native_init.list`。
6. **UI**：`OptionSpec` 加入 `featureSpecs()` 或 `AppSpecs` / `AppExtrasSpecs`，并在 `FeatureCatalog` 登记到所属页面分区或系统应用行；需要二级页时按 §5.3 登记。
7. **文案与记录**：中英文 `strings.xml`、`changelog.md`；涉及许可证 / 致谢时同步 `LicensePage.kt` 等。

> `OptionSpec.key` 与 `BaseHook.key` 不一致，或 `scope.list` 漏包，是最常见的“开关无效”原因。先查这两处，再查 Hook 逻辑。

## 5. 文件级改动路线

> 本节只回答“改哪些文件、按什么顺序检查”。字段、示例、注册代码和组件参数统一见 [`API.md`](API.md) §7，不在这里重复。

### 5.1 给已有功能加一个布尔开关

| 顺序 | 文件 | 动作 |
|---|---|---|
| 1 | `hook/.../<domain>/*Keys.kt` | 新增 `const val` |
| 2 | `hook/.../<domain>/*Hook.kt` | 读取 `HookPrefs.getBoolean`，在 `init()` 中分支 |
| 3 | `app/.../ui/screen/features/FeatureSpecs.kt`（或 `AppSpecs.kt` / `AppExtrasSpecs.kt` / 对应领域 `<Domain>ExtraSpecs.kt`） | 新增 `OptionSpec(type = SWITCH)`，并在 `catalog/` 对应领域页文件的 `sections` 分区登记 |
| 4 | `res/values/strings.xml` + `values-en` | 标题 / 描述 |
| 5 | `changelog.md` | 当前未发布版本段落 |

如果开关依赖某个主开关，用 `OptionSpec.dependsOn = 主开关 key`，不要用 `AnimatedVisibility` 隐藏组件。

### 5.2 只改已有开关的文案 / 默认值

- 只改 `OptionSpec.titleRes` / `summaryRes` / `default*` 与两份 `strings.xml`。
- 文案分工：`titleRes` 用简短明确的功能名（主开关不反复加「（总开关）」后缀，英文标题不以 `Allow` 开头）；`summaryRes` 站在用户视角写能得到什么效果、怎么操作、有什么必要前提与风险 / 兼容性限制，严禁把代码内部行为或思考过程写进副标题（禁止方法名、类名、系统属性、`Build.*` / `ro.*`、报告支持某能力、返回某值、改写属性读取、入参 / 字段 / 门控 / 判定 / 回调等实现视角表述），引用其它开关或下拉选项时写精确名称而不用「上一项」「下方列表」等位置指代，也不在卡片底部逐条堆叠重启 / 重载或作用域说明小字（重启经页面重启入口执行，开启开关或更改非默认选项时自动申请目标作用域）。英文副标题与中文语义同步、为完整句子并以 `.` 结尾。
- 精简标题或摘要时若删掉了用户仍可能搜索的旧名称或专有词，在 `FeatureSearchKeywords`（按 `summaryRes` 映射 `res/values*/search_keywords.xml`）登记隐藏关键词；隐藏关键词只参与最低优先级匹配，不会显示在搜索结果摘要里。
- 改默认值时考虑 `PrefsMigrations.kt`：已安装用户不会被新默认值覆盖，需要迁移时写显式迁移。
- 不要改 `key` 来表示“新默认值”，那会让老配置变成另一项。

### 5.3 新增一个二级功能页

| 顺序 | 文件 | 动作 |
|---|---|---|
| 1 | `app/.../ui/screen/features/catalog/` 下对应领域的目录文件（如 `SystemUiCatalog.kt`） | 先按 §6.6 判断是否归入现有页面；确需新页面时在对应 `*Pages(f)` 列表中添加 `CatalogPage(id, titleRes, parentId, sections = ...)`；入口 `OptionSpec` 声明为 `ARROW`，key 与页面 id 一致并放入父页分区 |
| 2 | 自定义内容页（可选） | 纯配置列表直接使用 `CatalogPageKind.GENERIC`；需要专属交互时新增 `CatalogPageKind` 并在 `CatalogPageActivity.kt` 的 `CatalogPageContent` 分发 |
| 3 | `res/values/strings.xml` + `values-en` | 页面标题、分区标题 |
| 4 | 搜索、可用性与重启 | `FeatureCatalog` 自动派生搜索路径、可用性目标与 `restartPackages`；跨页跳转入口按最终目标页判定可用性；运行时动态键通过 `CatalogRuntimeDestinations` 登记 |
| 5 | `app/src/test/.../FeatureCatalogTest.kt` | 确认页面归属、路径层级、跨页入口可用性、图标与作用域分离、搜索与重启目标测试通过 |

目录页共用 `.ui.screen.features.CatalogPageActivity`（已在 Manifest 注册），新增普通二级页无需修改 Manifest；仅独立启动的非目录页面才使用 `BaseSubPageActivity` 并在 Manifest 注册。

### 5.4 新增一个目标包 / 新领域

1. 在 `hook/.../<domain>/` 新建 `*Keys.kt`、`*Hook.kt`、`*Load.kt`。
2. `HookEntryRegistry` 注册 Load，`targetPackages` 写目标包。
3. `scope.list` 加同一包名；如果是原生库，`native_init.list` 加库名。
4. App 侧在 `FeatureSpecs.kt` / `AppSpecs.kt` / `AppExtrasSpecs.kt` / `<Domain>ExtraSpecs.kt` 声明 `OptionSpec` 并写 `targetPackages`，在 `catalog/` 下对应领域目录文件登记页面分区或系统应用行。
5. 更新本文 §3 的目录表（新增领域包时）。

### 5.5 新增 Native Hook

按 [`NATIVE_HOOK.md`](NATIVE_HOOK.md)（契约与构建）与 [`NATIVE_HOOK_SPEC.md`](NATIVE_HOOK_SPEC.md)（行为与安全规范）执行；本仓库的固定接线点是：

- `hook/src/main/rust/nativehook/` 写 `#[no_mangle] pub extern "C"` 入口。
- `cargo ndk -t arm64-v8a -o hook/src/main/jniLibs build --release`。
- `native_init.list` 写 `.so` 文件名。
- Java 侧 `BaseNativeHook` / `initNativeHook(...)`，并确保幂等。

### 5.6 改版本 / 写变更记录

- `app/build.gradle.kts`：`versionCode` 自增，`versionName` 与 `changelog.md` 标题一致。
- `changelog.md`：新内容写在**未发布**版本段，不要写进已发布段。
- `changelog.md` 条目统一以 `- **功能名**：` 开头，功能名加粗前置；作用域、版本范围或入口写在正文中，不用 `（目标 ...）` 标注作用域。
- Release Notes 直接取对应版本段落；发布前确认版本段没有空段 / 错位。

## 6. 工程规范

### 6.1 命名与分包

- 按**功能领域**分包，不按 `utils/`、`helpers/` 堆杂项。
- Hook 类名用 `<Feature>Hook`，Load 用 `<Target>Load`，键常量集中在 `*Keys.kt`。
- 配置键使用小写下划线；不要手写 `prefs_key_` 前缀，存储层会自动加。
- 一个 Hook 只做一件事；跨 Hook 的共享逻辑放 `*Runtime.kt`，不要互相直接调用 `init()`。

### 6.2 配置与可见性

- `OptionSpec` 是 UI 的单一事实来源；不要在页面里硬编码标题、默认值或 key。
- 依赖 / 设备不满足时**禁用灰显，不隐藏**：用 `dependsOn`、`dependsOnValue(s)`、`rememberOptionEnabled(spec)`、`deviceScope`。
- `masterKey` 只控制启用 / 禁用，不控制显隐；需要显隐用 `dependsOn`。
- 滑块的标题与数值同行时设 `sliderValueLabelRes`。
- 分区标题只传 `titleRes`；描述性内容放二级页，不塞进一级卡片 summary。

### 6.3 Hook 侧

- 所有 Hook 继承 `BaseHook`，在 `init()` 内完成注册；不要在构造函数里做重活。
- 读取配置只走 `HookPrefs`，不要在 Hook 里直接读 `SharedPreferences`。
- 反射 / 混淆成员解析失败必须 fail-closed，不要猜测字段或强行调用。
- 视觉 / 输入法 / 窗口材质类改动优先修改官方状态谓词与渲染入口；不要新增悬浮窗、`RenderEffect` 或输入监听补效果。
- 目标进程重启：SystemUI 用 `AppRestarter.restartSystemUi()`；`system` / `android` / `system_server` 二次确认后重启设备。
- 需要“已生效”状态时设 `OptionSpec.showStatus = true`，由目标进程通过 `HookStatusReporter` 回报。

### 6.4 UI 与资源

- 组件出现 / 隐藏统一用 `MiuixExpandSpec`（`expandVertically` / `shrinkVertically`），不要默认动画参数或自定时长。
- 新增文案必须同时写 `values/strings.xml` 与 `values-en/strings.xml`；不要硬编码中文。
- 目录二级页由 `FeatureCatalog` 统一登记，经 `AppSubPage` 与 `CatalogPageScreen` 路由；独立页面才使用 `BaseSubPageActivity` 并在 Manifest 注册。二级页跳转统一走 `openCatalogDestination` / `openAppSubPage`（宿主内交给 `LocalOpenAppSubPage`），不要直接操作 `backStack` 或按 `parentId` 拼接父级链。普通页面 / 系统应用 / 图标详情跳转 `searchTarget` 传 `null`，只有定位具体配置项或跨页依赖时才传配置键。
- 页面重启菜单只汇总本页直接叶子配置项的真实目标，不汇总子页面或系统应用行。
- 跨页跳转入口的安装可用性按最终目标页面判定；应用详情页只刷新自身关联包，列表与搜索执行整体刷新。
- 二级页自身不放搜索栏；搜索路径由 `FeatureCatalog.searchLabels` 与 `CatalogRuntimeDestinations` 统一提供。

### 6.5 文档与合规

- 改功能行为时同步 `changelog.md`；改接口 / 接入方式时同步 `docs/API.md`；改原生 Hook 时同步 `docs/NATIVE_HOOK.md` 与 `docs/NATIVE_HOOK_SPEC.md`。
- 逆向产物只放 [`WORKFLOW.md`](WORKFLOW.md) 约定的本地目录，永不提交、不 `git add -f`。
- 第三方代码 / 资源先查许可证；无许可证的项目只借鉴思路并在 `LicensePage.kt` 致谢，不复制代码或文案。
- 真机 adb 操作逐次获得授权，默认只读；不要用屏幕点击 / 滑动 / 截图代替日志验证。

### 6.6 功能目录与安装可用性

- **单一数据源**：页面、分区、父子关系、标题、搜索路径、首页入口行与重启目标只由 `FeatureCatalog` 派生并提供查询；`CatalogPage` 声明按领域放在 `ui/screen/features/catalog/` 下（`HomeCatalog.kt` 的 `homeCatalogGroups()` 与 `extraCatalogAppRows()` 声明首页分组入口行与附加应用入口行，各领域 `*Catalog.kt` 声明 `CatalogPage`，`DomainCatalog.kt` 汇总），由 `FeatureCatalog.kt` 统一加载与校验；`OptionSpec` 只声明配置，不在页面硬编码目录，也不按列表下标切分功能。
- **分组与层级**：首页由 `FeatureCatalog.homeGroups` 直接平铺 6 个分组，组名仅作分组标题：核心系统（「系统框架」置顶，其后为系统界面、系统桌面、设置、手机管家、电量与性能）、系统组件（包安装器、息屏显示、系统更新、屏幕录制等）、互联与通信、系统应用、通用增强（应用字体、顶栏模糊、链接与跳转、系统菜单）、实验性功能（负一屏）。`isHomeEntry(key)` 按首页入口行 `pageId` 集合判定；首页根入口页的 `parentId` 为 `null`，根入口 `ARROW` 不放入任何 `page.sections`（因此 `ownerOf(根入口key)` 为 `null`）。「系统框架」「系统界面」内部通过 `parentId` 子页细分：系统框架下设显示与屏幕、窗口与多任务、音量与音频、应用管理、包管理服务、网络与连接、权限与隐私 7 个一级子页（分屏/小窗/气泡归窗口与多任务，应用预加载与链式启动归应用管理，通行密钥挂在权限与隐私下）；系统界面下设状态栏、控制中心、通知中心、音量面板、柔光玻璃、界面外观、电源菜单 7 个一级子页（含壁纸与圆角调整入口，蓝牙解锁提示等锁屏提醒归通知中心锁屏通知）；系统桌面不拆 `parentId` 子页，直接以无标题基础分区承载桌面独立外观、桌面旋转、无字模式抽屉标题、隐藏最近任务妙享中心按钮与隐藏举报入口，并以「长按菜单」分区承载分享应用、快捷菜单背景柔光玻璃，以「平板底栏」分区承载平板底栏应用数量、平板底栏最近任务应用数量（页面共 9 项开关，其中后四项为原生模板功能，平板底栏两项仅平板可用）。手机管家父页仅以「通用设置」「电池与充电」「特色功能」3 个纯导航分区进入 11 个统一子页（首页与启动、应用管理、提示与通知、安全设置、电池信息、充电设置、游戏工具箱、视频工具箱、通话与美颜、晕车防护、侧边栏），不直接承载开关。调整首页分组或「系统框架」「系统界面」一级子页、系统桌面承载方式前先更新本节与目录测试。页面层级不超过 4 级；非根页不得只有一个 `ARROW` 子入口充当穿透中间页。
- **归类与分区组织**：新增功能优先归入现有页面分区或首页入口行；已有详情页的功能优先放入对应详情页；只有形成独立领域且现有页面无法承载时才新增页面，不按单个功能随意扩张顶层分类。分区按用户场景命名与聚合，同一卡片组一般容纳 2～6 个关联选项，最多不超过 8 个；单个功能原则上不独占带标题分区（独立主配置或明确的单主题分区除外）；常用功能在前，开发调试与高级选项在后，主开关与其依赖项必须相邻；同类批量隐藏优先使用 `MULTI_SELECT` 多选弹窗并保留子项独立配置键与必要防误操作限制（如至少保留一项）；页面分区顺序遵循基础设置、外观、行为、高级设置、相关设置；跨场景功能只保留一个实际配置入口（跨场景柔光玻璃集中在「柔光玻璃」页，「界面外观」只保留壁纸与圆角调整入口，不重复玻璃叶子），其它位置使用 `isRelatedJump = true` 的相关设置分区跳转；「显示与屏幕」以深色与方向开关（定时切换立即生效、允许所有应用使用强制深色、全方向屏幕旋转）为主，底部用无标题分区放全局水印与「正在上层显示」悬浮提醒开关，刷新率与小米设置高刷适配集中在「电量与性能 › 刷新率」，设置应用自身的永不锁屏超时与显示增强开关归「设置 › 显示与屏幕」；禁止按上游项目、迁移批次、来源模块或 Hook 实现类划分用户页面分区；已拆分子页的页面（如手机管家）父页只保留纯导航分区，不混合一级开关与二级子页；不新增无必要的二级页面或提升现有页面层级；分区标题尽量不超过 12 个汉字，副标题只补充必要说明；同步维护搜索路径、作用域、重启目标及中英文文案；调整分区或归属不得改动已有 `OptionSpec.key`、默认值与用户配置。
- **页面与搜索**：每个非 `ARROW` `OptionSpec.key` 在页面分区中只归属一次；父子关系由 `parentId` 构成可达树，只用于目录归属、面包屑与搜索路径，不用于改写返回栈；搜索路径由 `pageTitlePath`（`parentId` 页面标题链，不含首页分组名）与分区标题派生；首页入口行与附加应用行统一使用 `CatalogAppRow`（可声明 `summaryRes` 自定义副标题与 `scopePackages` 必要作用域），`appSearchEntries` 由首页全部入口行与 `extraCatalogAppRows()` 派生并按目标 `pageId` 去重；动态目标通过 `CatalogRuntimeDestinations` 登记；搜索结果按最终 `CatalogDestination` 去重并保留应用入口与页内功能定位。
- **四类包语义**：
  1. 图标来源 `iconPackage`：只用于加载与回退图标，不参与页面或功能可用性判定。
  2. 页面可用性目标 `availabilityPackages`：由 `FeatureCatalog` 的 `pageScopeModelById` 统一计算。有自身直接非 `ARROW` 叶子或显式 `appPackages` 的页面取 `pageScopePackages`（显式 `appPackages` 优先，否则由组件分区与叶子真实目标推导）；纯导航页（无直接非 `ARROW` 叶子且直接作用域为空）沿 `parentId` 子页（`childrenByParentId`）递归汇总子页 `availabilityPackages` 并经 `realTargetPackages` 过滤，不把空目标当成已安装；任一包已安装即可用。
  3. 功能实际作用域：带组件分区取 `componentPackage`，否则取叶子 `targetPackages` 中的真实应用包；显式声明了 `targetPackages` 但只含 `system` 等系统占位符时不门控应用安装状态（可用性包为空，仅按设备形态等设备条件判定）；仅当 `targetPackages` 为空时才回退所属应用页可用性目标。应用详情页 `CatalogSectionCard` 逐配置项提供独立可用性作用域，允许同页内个别系统框架开关按自身实际作用域判定。
  - 页面进入与跨页跳转门控：统一取 `gateAvailabilityPackages`（`FeatureCatalog.pageAvailabilityPackages(pageId)` 对所有页面返回该门控集合）。有自身直接非 `ARROW` 叶子或 `directScope` 非空的页面由 `pageEntryGatePackages` 计算：页内直接非跳转、且不挂在应用组件分区下的分区含纯系统作用域叶子时该值为空，否则等于 `directScope`；纯导航页沿 `childrenByParentId` 子页递归：任一子页门控为空则父页门控为空，否则取各子页门控并集的真实应用包（恒为 `availabilityPackages` 子集）。挂在 `componentSection` 下的叶子始终按 `componentPackage` 门控，不影响入口门控。首页入口行、搜索应用条目、详情卡与跨页跳转入口统一经 `rememberEntryInstall` 计算 `entryAvailable`（`canReuseAvailabilityForEntry` 判定门控与可用性真实包集合相同时复用已聚合安装状态经 `entryInstallFromAggregate` 推导，不一致时才由 `rememberPageEntryInstall` 单独聚合门控包，再经 `pageEntryInstallEnabled` 得出 `entryAvailable`）。首页行、详情卡与搜索应用条目状态文案统一由 `resolveHomeEntrySummary`（首页行与详情卡经 `rememberCatalogEntrySummary`）计算（优先级：检测中 → 未安装 → 部分功能可用 → 必要作用域未勾选 → 自定义 `summaryRes` 副标题 → 已安装 · N 项功能，未安装/部分可用时拼接功能计数；搜索应用条目传 `featureCount = 0`、`summaryText = null`，只显示一行状态文本不重复原因行）。
  4. 重启目标 `restartPackages`：只取本页直接叶子真实目标，不汇总子页面、入口行或图标包。
  - 必要作用域 `scopePackages` 与 `FeatureCatalog.requiredScopePackages(pageId)`：由纯函数 `pageRequiredScopePackages` 统一计算，首页入口行 `CatalogAppSearchEntry.scopePackages`、详情摘要、搜索结果与详情提示卡同源。优先级：① 入口行显式 `CatalogAppRow.scopePackages` canonical 后非空；② 页面 `appPackages` canonical 后恰为 1 个包；③ 本页直接非 `isRelatedJump` 分区的 `componentPackage` 与非 `ARROW` 叶子 `targetPackages` canonical 并集恰为 1 个包；④ 纯导航页直接并集为空且所有子页必要作用域均为同一个单元素列表时继承该值；⑤ 其余（跨多个应用/进程或声明多个 `appPackages` 的页面）返回空列表，绝不把整页全部目标合并为必需集合一次申请（各开关开启时由 `ensureScopeFor(spec)` 按自身 `targetPackages` 单独申请，Hook 徽标按 `scopeGranted` 显示未生效）。canonical 归一（`canonicalScopePackages`）滤除空白与 `*`，并经 `HookStatusTargets.canonical` 把 `android` / `system` 统一为 `system`。
- **统一安装可用性**：首页入口行、搜索、详情与页内选项共用 `AppInstallStatus` 聚合规则：任一真实目标包已安装即立即可用；检测未完成保持等待态；全部未安装时灰显并禁止点击。跨页跳转 `ARROW`（目标页不同于所属页，含首页根入口 `ARROW`）统一按最终目标页面的可用性目标判断；同页 `ARROW` 按自身实际作用域判断。多包页面支持部分安装：页面可进入，未安装组件或功能项单独灰显。
- **首页显示与作用域提示**：`AppSettings.hideUninstalledFeatures`（默认 `false`）控制首页「隐藏未安装应用」筛选；纯函数 `shouldShowHomeEntry(entryAvailable, loading, hideUninstalled)` 只在开启筛选、`loading == false` 且 `entryAvailable == false` 时隐藏入口（`loading` 取 `state.loading || entryInstall.loading`）。首页 `HomeGroupCard` 每行在 `key(row.pageId)` 内读取一次 `rememberAppInstallState` 并经 `rememberEntryInstall` 复用该状态推导门控（目标集合不一致时才追加门控包聚合），筛选与渲染复用同一份状态并交给 `SystemAppRowContent` 绘制，行内不再重复订阅；搜索应用条目同样复用 `rememberEntryInstall`；组内全部隐藏时整组不渲染。首页行、详情卡与搜索应用条目在模块已激活且必要作用域未全部勾选（`HookStatusTargets.isScopeGranted`）时摘要显示「必要作用域未勾选」。目录详情页统一经 `LazyListScope.catalogPageHeaderItems(pageId)` 插入头部项（`CatalogGenericPageContent` 及应用字体、输入法、胶囊、网络图标、调节条与图标详情页共用）：`app_detail`（`SystemAppDetailCard(entry)`，仅 `appSearchEntry(pageId)` 非空时）与 `page_scope_prompt`（仅 `requiredScopePackages(pageId)` 非空时），其后才是 `headerNoteRes` 提示卡与页面分区。`CatalogScopePrompt` 不常驻显示：内部用 `AnimatedVisibility(visible = activated && missingPackages.isNotEmpty(), enter = expandVertically(MiuixExpandSpec), exit = shrinkVertically(MiuixExpandSpec))` 包裹无标题 `AppSectionCard`；第一行标题为「必要作用域未勾选」、副标题为缺失包短名称（`HookStatusTargets.missingScopePackages` 计算缺失项，`system` 映射为 `android`），点击调用 `XposedServiceManager.ensureScope(missingPackages)` 只申请当前缺失的必要作用域（内部先 `refreshScope()` 再申请，回调按实际授权结果核对缺失项并刷新 `scope`），并用原生 Toast 经 `scopeRequestToastText` 区分全部确认 / 显式失败 / 部分授权（提示缺失短名称）反馈结果；第二行跳转 `openAppSubPage(context, openInHost, AppSubPage.Scope)` 作用域管理页；模块未激活或授权完整时高度为 0 不占空间。
- **刷新范围与缓存**：首页与全局搜索刷新全部可用性目标和图标包（`appTrackingPackages`）；单个目录页只刷新自身关联的可用性目标、入口行可用性/图标包与页内 ARROW 目标包（`pageTrackingPackages(pageId)`）。`SystemAppPackages.refresh` 由 `InstallRefreshTracker` 协调并发与待刷新标记（加载中收到 `refresh` 记 `pendingRefresh`，当前任务完成后立即补跑一次而不丢弃），图标位图由 `AppIconCache` 按 `(packageName, sourceDir, lastModified, sizePx)` 缓存（LRU 上限 128，APK 未更新不重复解码，未安装时清理该包缓存）。**作用域前台刷新**：`TemplateApp` 通过 `ActivityLifecycleCallbacks` + `ForegroundActivityTracker` 在应用从后台回到前台（STARTED Activity 数 0 → 1）时统一 `XposedServiceManager.refreshScope()`，从 LSPosed 改完作用域返回任意模块页面均会刷新授权状态；`ensureScope` 回调必须按实际授权结果核对缺失项，不得凭 `onScopeRequestApproved` 直接报全部成功。
- **同步测试**：改动目录、页面归属、包名或搜索路径时同步更新 `FeatureCatalogTest` / `DomainExtraCatalogTest` / `SearchRankingTest` / `CatalogHomePolicyTest`，覆盖首页分组与层级、单入口中间页、跨页跳转与根入口目标页可用性、图标来源与作用域分离、必要作用域单包推导与跨多应用不并集、纯导航页派生、隐藏未安装与摘要优先级、详情刷新范围、重启目标及搜索去重缓存；改动跨页 `ARROW`、相关设置、跨页依赖或路由身份时同步更新 `CatalogNavigationReturnTest` / `AppNavigationPolicyTest`（返回栈契约见 [`API.md`](API.md) §6.4）。

## 7. 上下文预算操作手册

### 7.1 定位顺序

```text
1. git ls-files | grep <关键词>          # 先限定 Git 跟踪源码
2. grep -RIn --include='*.kt' '<符号>' app hook
3. 读命中行前后 40–80 行
4. 沿“配置键 → Hook → Load → UI”一条链走完
5. 只改这条链上的文件，不做全仓库重构
```

### 7.2 搜索关键词对照

| 要查 | 搜索 |
|---|---|
| 配置键定义 | `grep -RIn --include='*.kt' 'const val .*KEY' app hook` |
| 某个 key 的使用 | `grep -RIn --include='*.kt' 'the_key_name' app hook` |
| Hook 注册 | `grep -RIn --include='*.kt' 'class .*Load' hook` / `HookEntryRegistry` |
| 页面入口 | `grep -RIn --include='*.kt' 'CatalogPage(\\|destinationFor(\\|parentId' app` |
| 字符串资源 | `grep -RIn 'name="the_string"' app/src/main/res` |
| 构建产物 / 版本 | `grep -n 'versionCode\\|versionName' app/build.gradle.kts` |

### 7.3 不要做的事

- 不要 `Get-ChildItem -Recurse` / `find .` 扫仓库根；本地逆向目录和 `build/` 会把上下文撑爆。
- 不要整文件读 `strings.xml`、`FeaturesPage.kt`、`changelog.md`；用 `grep -n` 定位段落。
- 不要读 `.apk`、`.so`、`.dex`、`.jar`、`build/` 下的中间产物；需要时重新构建。
- 不要把完整 Gradle / 测试日志贴回上下文；只保留 `FAILURE`、错误文件和首个 stack。
- 不要同时打开多个领域包“看看有没有关系”；先沿一条链验证，再扩展。

## 8. 构建与验证

构建命令、JDK 要求与产物路径以 [`README.md`](../README.md)「构建」为准；本文只保留验证顺序。

验证顺序：

1. 构建通过，确认没有新增 `e:` 编译错误。
2. 安装 APK（需用户授权），在 LSPosed 中启用模块并勾选作用域。
3. 打开开关，重启目标进程（SystemUI / 目标应用 / 设备）。
4. 卡片显示「已生效」；必要时只读 `adb logcat -s <TAG>`。
5. 涉及 `system_server` 的 Hook 必须整机重启后验证。

> 长驻命令不要用管道截断输出；重定向到临时文件后只读尾部。不要用屏幕点击 / 滑动 / 截图代替日志验证。

## 9. 改动前检查表

- [ ] 配置键在 `:hook` 定义，`OptionSpec.key == BaseHook.key`
- [ ] 目标包同时出现在 `BaseLoad.targetPackages` 与 `scope.list`
- [ ] 新 Load 已加入 `HookEntryRegistry`，`system` 目标进入 `systemServerLoads()`
- [ ] 依赖 / 设备条件用 `dependsOn` / `deviceScope` 灰显，没有条件隐藏
- [ ] 新文案同时写中文与英文资源
- [ ] 新页面已在 `FeatureCatalog` 登记归属、父级与搜索路径，入口 `ARROW` key 与页面 id 一致，测试通过
- [ ] 新功能已按 §6.6 优先归入现有页面 / 分区 / 系统应用行；页面层级不超过 4 级且无单入口穿透中间页
- [ ] 跨页跳转入口按最终目标页判定可用性；`iconPackage` 未混入可用性；详情页只刷新自身关联包
- [ ] 页面重启菜单目标只包含本页真实叶子目标，不包含子页或 `system_server` 误汇总
- [ ] 动画使用 `MiuixExpandSpec`
- [ ] 反射 / 混淆成员失败时 fail-closed
- [ ] `changelog.md` 写在未发布版本段
- [ ] 构建通过，真机验证路径明确

## 10. 本文维护规则

- 新增**领域包**、**基础组件**、**新的接入层**时更新 §3 / §4。
- 只改具体功能实现时，不需要改本文；把细节写进对应 `docs/features/` 或代码注释。
- 本文只做“地图与规则”，不复制 `API.md` 的接口签名；接口变化以 `API.md` 为准。
- 发现某条路径经常被误读，把它加入 §1.2 或 §7.3 的“不要读”清单。
