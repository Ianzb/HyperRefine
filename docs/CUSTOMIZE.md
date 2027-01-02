# 二次开发指南

> **文档定位**
> - 负责：把本项目改成另一个模块时必须同步的标识、图标、链接、模块元数据、签名与发布配置。
> - 不负责：Hook 写法与配置组件接口（见 [`API.md`](API.md)）、仓库结构（见 [`STRUCTURE.md`](STRUCTURE.md)）、adb / 逆向 / 许可证合规（见 [`WORKFLOW.md`](WORKFLOW.md)）。
> - 前置：先完成 [`STRUCTURE.md`](STRUCTURE.md) §1–4 的仓库导览；需要改 Hook 行为时再按 [`API.md`](API.md) §7 接线。

本文档说明以本模板为基础开发自己的 LSPosed 模块时，**需要同步修改哪些标识、资源和元数据**：应用标识、图标、链接、模块元数据、签名与发布项。Hook 代码和配置组件只标注需要改的位置，具体写法回到 [`API.md`](API.md) §7。

> 约定：本文中的路径均相对于项目根目录。改完建议全局搜索 `cn.ianzb.miuixguitemplate`、`MiuixGuiTemplate`、`miuix_template` 确保没有遗漏。

---

## 0. 必改清单（Checklist）

| 类别 | 位置 | 说明                                                  |
|---|---|-----------------------------------------------------|
| 项目名 | `settings.gradle.kts` → `rootProject.name` | 工程名                                                 |
| 包名 / 应用 ID | `app/build.gradle.kts` → `namespace`、`applicationId` | 应用标识                                                |
| 包名（hook） | `hook/build.gradle.kts` → `namespace` | 与主包保持一致的前缀                                          |
| 源码包路径 | `app/src/main/java/...`、`hook/src/main/java/...` | 目录与 `package` 声明同步修改                                |
| 版本号 | `app/build.gradle.kts` → `versionCode`、`versionName` |                                                     |
| 应用名 | `res/values/strings.xml`、`res/values-en/strings.xml` → `app_name` |                                                     |
| 应用图标 | `res/drawable/ic_launcher_*.xml`、`res/mipmap-anydpi*/ic_launcher*.xml`、`colors.xml` → `ic_launcher_background` |                                                     |
| 关于页链接 | `strings.xml` → `about_source_code_summary`、`about_telegram_summary` | 展示与跳转均使用该值；`about_telegram` 的文案**须明确写「Telegram 群组」**（不要只写「反馈渠道 / 反馈方式」，否则用户不知道这是 TG 群组） |
| 版权 | `strings.xml` → `copyright` |                                                     |
| **Based on 标注** | `strings.xml` → `about_based_on` | 应用内「关于」页保留 `Based on MiuixGuiTemplate <版本号>` 并更新为所依据的脚手架版本（README 无需标注） |
| 参考与致谢 | 应用内 `LicensePage.kt` → `licenses_section_refs` | 保留对参考项目的致谢（可增不可删），文档不展开具体借鉴说明 |
| 开源协议 | 根目录 `LICENSE`、`NOTICE.md`、`LICENSES/` | 项目默认 AGPL-3.0-only，第三方保留原始授权，见第 11 节 |
| 许可证列表 | `ui/screen/about/LicensePage.kt` → `licenseSections` | 增删依赖库                                               |
| 模块元数据 | `hook/src/main/resources/META-INF/xposed/{module.prop,scope.list,java_init.list}` |                                                     |
| Hook 目标 | `hook/.../base/HookEntryRegistry.kt`、`BaseLoad` 子类 |                                                     |
| 配置项 / 页面 | `ui/screen/features/FeaturesPage.kt`（功能页）、`OptionRegistry` |                                                     |
| 导出文件名 | `ui/screen/settings/SettingsPage.kt` → `exportLauncher.launch(...)` |                                                     |
| 主题 / 颜色 | `res/values/themes.xml`、`res/values/colors.xml` |                                                     |
| README / 更新日志 | `README.md`、`changelog.md` |                                                     |

---

## 1. 应用标识（包名 / 应用名 / 版本）

### 1.1 Gradle

`settings.gradle.kts`：

```kotlin
rootProject.name = "YourModuleName"
```

`app/build.gradle.kts`：

```kotlin
android {
    namespace = "com.yourname.yourmodule"
    defaultConfig {
        applicationId = "com.yourname.yourmodule"
        versionCode = 1
        versionName = "1.0"
    }
}
```

`hook/build.gradle.kts`：

```kotlin
android {
    namespace = "com.yourname.yourmodule.hook"
}
```

> `gradle/libs.versions.toml` 配置的 miuix `0.9.5-rc06` 由 Maven Central 提供，包含 `miuix-glass`、`miuix-material` 和 `miuix-icons-symbol`。

设置页新增静态偏好项时，将新行作为 `AppCardRow` 加入对应的 `appGroupedCardItems`，以字符串资源 ID 作为行键。分组会统一处理首尾圆角、外边距和模糊采样接缝。

### 1.2 源码包重命名

1. 将 `app/src/main/java/cn/ianzb/miuixguitemplate/` 重命名为 `com/yourname/yourmodule/`；
2. 将 `hook/src/main/java/cn/ianzb/miuixguitemplate/hook/` 重命名为 `com/yourname/yourmodule/hook/`；
3. 全局替换 `cn.ianzb.miuixguitemplate` → `com.yourname.yourmodule`（IDE 的 Rename Package 或全量搜索替换）。

> `AndroidManifest.xml` 中的 Activity 使用相对类名（如 `.TemplateApp`、`.MainActivity`），包名变更后无需手动改。

### 1.3 应用名

`app/src/main/res/values/strings.xml` 与 `values-en/strings.xml`：

```xml
<string name="app_name">YourModuleName</string>
```

---

## 2. 应用图标

模板的启动图标为**自适应图标**，需替换以下资源：

| 文件 | 说明 |
|---|---|
| `res/drawable/ic_launcher_background.xml` | 图标背景层 |
| `res/drawable/ic_launcher_foreground.xml` | 图标前景层 |
| `res/mipmap-anydpi/ic_launcher.xml`、`ic_launcher_round.xml` | 自适应图标描述 |
| `res/mipmap-anydpi-v26/ic_launcher.xml`、`ic_launcher_round.xml` | API 26+ 自适应图标描述 |
| `res/values/colors.xml` → `ic_launcher_background` | 背景色 |

**关于页图标无需单独维护**：`AboutPage.kt` 在运行时通过 `packageManager.getApplicationIcon(...)` 读取启动图标，会自动与桌面图标保持同步。

> 若使用 Android Studio 的 Image Asset 工具生成图标，会覆盖上述文件，无需手工编辑。

---

## 3. 关于页与链接

关于页（`ui/screen/about/AboutPage.kt`）的所有链接**均取自字符串资源**，只需修改字符串即可同时更新「显示文本」与「点击跳转」：

`res/values/strings.xml`：

```xml
<string name="about_source_code">项目地址</string>
<string name="about_source_code_summary">https://github.com/Ianzb/HyperRefine</string>
<string name="about_telegram">Telegram 群组</string>
<string name="about_telegram_summary">https://t.me/HyperRefine</string>
<string name="copyright">© 2026 Your Name.</string>
```

`res/values-en/strings.xml` 同步修改英文文案。

> **`about_telegram` 的显示文案须写成「Telegram 群组」（英文 `Telegram Group`）**，不要只写「反馈渠道 / 反馈方式」，否则用户看不出这是 Telegram 群组。`about_telegram_summary` 填群组链接（`https://t.me/...`）。

关于页的「GNU AGPL v3.0」跳转链接为协议官方文本地址；「参考项目」条目跳转第三方许可证页，具体参考与致谢清单在该页维护。关于页 Logo 下方的 `about_based_on` 即 **Based on 标注**，须保留并随脚手架版本更新（见第 11 节）。

---

## 4. 第三方许可证列表

`ui/screen/about/LicensePage.kt` 顶部的 `licenseSections` 定义了分组与库列表：

```kotlin
private val licenseSections: List<LicenseSection> = listOf(
    LicenseSection(
        titleRes = R.string.licenses_section_core,
        libraries = listOf(
            LibraryInfo("Kotlin", "2.5.0", "Apache-2.0", "https://kotlinlang.org/"),
        ),
    ),
    // ...
)
```

- 增删依赖库时同步维护此列表；
- 分组标题在 `strings.xml` 的 `licenses_section_*` 中定义；
- 库名 / 版本 / 许可证 / 官网为字面量（专有名词无需本地化）。

---

## 5. 模块元数据（LSPosed）

目录：`hook/src/main/resources/META-INF/xposed/`

### 5.1 `java_init.list`

```
com.yourname.yourmodule.hook.xposed.XposedEntry
```

> 仅在入口类所在包变更时修改（默认随包名替换自动更新）。

### 5.2 `module.prop`

```
minApiVersion=102
targetApiVersion=102
staticScope=false
```

> `minApiVersion` / `targetApiVersion` 按需调整；`staticScope=false` 表示支持运行时动态申请作用域（配合 `XposedService.requestScope`）。

### 5.3 `scope.list`

每行一个目标包名，例如：

```
system
com.yourname.targetapp
```

> 该文件声明模块默认作用域，也是「申请作用域」的默认目标来源之一。新增 Hook 目标时务必在此加入对应包名。
>
> 主页「作用域」二级页会读取作用域应用的图标 / 名称 / 版本，依赖 `AndroidManifest.xml` 中的 `android.permission.QUERY_ALL_PACKAGES` 权限（模板已声明）；如移除该权限，未对应用可见的包将只能显示包名。

---

## 6. Hook 代码

### 6.1 注册目标包

`hook/.../base/HookEntryRegistry.kt`：

```kotlin
private val loads: List<BaseLoad> = listOf(
    MyLoad(),   // 你的 Load
)
```

### 6.2 编写 Load 与 Hook

代码骨架、`BaseHook` / `BaseLoad` 的注册顺序和 `initHook(...)` 写法统一见 [`API.md`](API.md) §7.1，本文不重复贴示例。改名时只需确认：

- `BaseLoad.targetPackages` 与 `scope.list` 指向同一个新包名；
- `HookEntryRegistry` 已登记该 Load；
- Hook 的 `key` 与 App 侧 `OptionSpec.key` 完全一致。

### 6.3 移除示例 Hook

删除 `hook/.../demo/DemoHook.kt`，并从 `HookEntryRegistry` 中移除 `DemoLoad()`。

### 6.4 配置分组名（保持两端一致）

- `hook/.../prefs/HookPrefs.kt` → `GROUP`
- `app/.../prefs/PrefsStore.kt` → `REMOTE_GROUP`

本项目当前值都是 `hyperrefine_remote`；改成自己的命名时，两处必须同步。

> 两个常量**必须一致**，否则 Hook 进程读不到 App 写入的配置。

### 6.5 DexKit 缓存目录（可选）

`hook/.../dexkit/DexKitCacheManager.kt` → `CACHE_DIR`，本项目当前值为 `hyperrefine`。

> 该目录用于清空缓存时的路径拼接，改名后 App 端 `RootHelper.deleteDexKitCache(scope, DexKitCacheManager.CACHE_DIR)` 会自动使用新值。
> 清空缓存需要 Root，但**无需在文案中说明**——主页「模块状态」卡片已标注是否具备 Root。

### 6.6 兜底 / 安全模式（可选调整）

`hook/.../safemode/SafeModePolicy.kt` 与 `SafeModeManager.kt`：

| 常量 / 配置 | 默认 | 说明 |
|---|---|---|
| `CRASH_THRESHOLD` | `3` | 连续快速启动达到该次数后自动进入安全模式 |
| `SURVIVE_WINDOW_MS` | `15_000` | 存活该时长后重置计数 |
| `USER_RESTART_GRACE_MS` | `30_000` | 应用内主动重启后的免计窗口 |
| `WHITELIST` | `system` / `com.android.systemui` / `com.miui.home` / `com.android.phone` / `com.miui.securitycenter` | 自动安全模式覆盖的目标（`android` 归一化为 `system`） |

> `SafeModeManager.GROUP` 必须与 App 侧 `xposed/SafeModeReader.kt` 的 `GROUP` 一致；作用域页会展示并允许重置安全模式。白名单与键名归一化由 `SafeModePolicy` 在 Hook 侧与 App 侧共用。

---

## 7. 配置项与页面

### 7.1 声明配置项

`OptionSpec` 的字段、`dependsOn` 语义和注册位置见 [`API.md`](API.md) §3、§5、§7.2。二次开发只确认：

- `key` / `targetPackages` 已换成新包名；
- 改默认值时同步考虑 `PrefsMigrations.kt`，避免老用户配置被静默改写；
- 所有 `titleRes` / `summaryRes` 在 `values` 与 `values-en` 都有同名键。

> **可见性**：前置未满足时灰显，不隐藏；规则与 `dependsOn` 用法见 [`API.md`](API.md) §5.7。

### 7.2 构建页面

页面组件参数见 [`API.md`](API.md) §5，二级页模板见 §6。主导航内子页在 `AppSubPage` 和 `AppSubPageContent` 登记，由 `SubPageScaffold` 提供内容边距。独立入口可继续继承 `BaseSubPageActivity` 并登记到清单。二次开发只调整：

- 父页 `HookOptionsPage(sections = ...)` 的分区与入口卡片；
- 作为二级入口的卡片用总结性名词短语做 `titleRes`，描述性内容放二级页；
- 子页通过 `HookSubPage(..., subPages = ...)` 逐层登记，子页自身不设搜索栏，列表使用 `HookSectionList` 以接入进入后的搜索定位与灰色闪烁。

**入口卡片文案**：作为二级菜单入口的卡片尽量不写 `summaryRes`，避免一级页出现说明性长句。详见 [`API.md`](API.md) §5.6。

子页面内容使用 `HookSectionList` 渲染分区（配合 `SubPageScaffold` 的 `contentPadding`、`pageScrollModifiers` 与 `LocalSubPageScrollBehavior`）：命中子页面功能的搜索结果打开页面后，会自动滚动定位并灰色闪烁目标卡片；带页头、说明卡或拆分规则行的页面使用 `SearchLandingLazyColumn` + `searchSectionItem` 并传递 `scope.sectionModifier` / `scope.cardModifier`；不使用这些列表的自定义布局不会自动定位与闪烁。详见 [接口文档](API.md) §5.10 与 §6.1。

### 7.3 从功能页开始开发

模板的「功能」页 `ui/screen/features/FeaturesPage.kt`（子页 `FeatureSubPageActivity.kt`、配置项 `featureSpecs()`）已按真实模块的形态组织：**页面名以功能命名、小标题用单语言**。二次开发时：

- 把 `FeaturesPage.kt` 的示例分区替换为你的真实功能，示例配置项 `featureSpecs()` 一并替换；
- 新增子页面时继承 `BaseSubPageActivity` 并在 `AndroidManifest.xml` 注册；把子页配置项通过 `HookSubPage` 传入父页 `subPages`，即可被搜索直达；子页列表使用 `HookSectionList` 渲染，打开后会自动定位并灰色闪烁目标卡片（多级页面继续在 `HookSubPage.subPages` 中嵌套登记，见 7.2）；
- Tab 标签已为「功能」，无需再改；若删除该页，请同步更新 `MainActivity.kt` 的标签页列表与 `TemplateApp.onCreate()` 的注册。

### 7.4 导出文件名

`ui/screen/settings/SettingsPage.kt`：

```kotlin
exportLauncher.launch("YourModuleName_settings.json")
```

### 7.5 包名列表与重启应用

声明 `OptionType.PACKAGE_LIST` 选项后，用户在二级页面输入包名，页面右上角即出现「重启应用」按钮，点击后勾选应用并批量重启：

```kotlin
OptionSpec(
    key = "quick_action_packages",
    type = OptionType.PACKAGE_LIST,
    titleRes = R.string.quick_action_packages,
    summaryRes = R.string.quick_action_packages_summary,
    defaultString = "",
)
```

也可直接注入自定义应用，无需用户输入：

```kotlin
HookOptionsPage(
    title = stringResource(R.string.tab_features),
    sections = sections,
    customActionPackages = listOf("com.a", "com.b"),
)
```

> 重启需要 Root（主页「模块状态」已标注）。普通应用只会被结束进程，**不会主动重新打开**；`com.android.systemui` 走 `AppRestarter.restartSystemUi()`（结束进程后由系统自动拉起），**不触发系统重启**；仅 `system` / `android` / `system_server` 才执行 `reboot`。

### 7.6 显隐动画与顶栏重启应用

- **显隐动画**：需要真实显隐的组件（如搜索结果展开）统一使用 Miuix 标准弹簧 `MiuixExpandSpec`（`ui/util/MiuixAnimations.kt`），即 `expandVertically(animationSpec = MiuixExpandSpec)` / `shrinkVertically(animationSpec = MiuixExpandSpec)`，禁止使用默认或自定义时长。详见 [接口文档](API.md) 5.6。
- **禁止按配置值隐藏**：依赖前置选项的功能必须始终显示、前置未满足时禁用灰显（见 7.1）；不得用 `AnimatedVisibility` / 条件渲染根据配置值隐藏组件或分区。
- **顶栏重启应用**：批量「重启」入口统一为 `Refresh`（重启）图标 → `QuickActionDialog`。`HookOptionsPage` 自动生成；二级页面通过 `BaseSubPageActivity.topBarActions` 注入 `QuickActionsAction(packages)`，不要自行实现按钮样式。对话框固定标题「重启应用」且**无小标题**，应用列表用 `Card` 圆角容器，每行 `CheckboxPreference`（`checkboxLocation = End`，默认全选），底部左「全选 / 全不选」（全选时显示「全不选」）+ 右「重启」（无勾选禁用）；普通应用仅结束进程，不主动拉起，完成后弹出成功提示（`quick_action_restart_success`）。完整规范见 [接口文档](API.md) 5.6。

### 7.7 滑条 / 横向拖拽子组件

自定义页面里放入需要横向拖拽的组件（滑条等）时，组件必须挂 `Modifier.claimPagerSwipe()`——`HookSliderCard` 已自动挂载；否则主页 Cross-Axis 翻页会先一步消费横向拖拽，组件拖不动。详见 [接口文档](API.md) 5.8。

---

## 8. 主题与颜色

| 文件 | 说明 |
|---|---|
| `res/values/themes.xml` | 应用主题（`Theme.MiuixGuiTemplate`），并设置启动窗口背景 |
| `res/values-night/themes.xml` | 深色模式主题（深色窗口背景），避免启动白屏闪烁 |
| `res/values/colors.xml` → `window_background` | 浅色启动窗口背景（默认 `#FFF7F7F7`） |
| `res/values-night/colors.xml` → `window_background` | 深色启动窗口背景（默认 `#FF000000`，与 Miuix 深色 surface 一致） |
| `res/values/colors.xml` | 基础颜色与 `ic_launcher_background` |
| `ui/theme/Theme.kt` | `AppTheme`（Miuix 主题、深浅色、系统栏图标），一般无需修改 |

> 若要改主题名，请同步替换 `AndroidManifest.xml` 与 `themes.xml` 中的 `Theme.MiuixGuiTemplate`。
>
> `window_background` 必须与页面实际背景（Miuix 主题的 `surface`：浅色 `0xFFF7F7F7`、深色 `0xFF000000`）一致，否则冷启动瞬间会闪现底色。`MainActivity` 还会按应用内主题模式（含手动强制深/浅色）动态覆盖窗口背景，覆盖逻辑见 `ui/util/WindowBackground.kt`。

---

## 9. 其他

| 项目 | 位置 | 说明 |
|---|---|---|
| 应用类 | `TemplateApp.kt` | 初始化配置、服务绑定；改包名后自动生效 |
| 检查更新 | `SettingsPage.kt` / `MainActivity.kt` | 支持检查、下载与调用系统安装界面，仓库和 APK 前缀见 UpdateChecker |
| 清空 DexKit 缓存 | `SettingsPage.kt` + `xposed/RootHelper.kt` | 需要 Root，删除作用域应用的 `cache/<CACHE_DIR>` |
| README | `README.md` | 项目简介、链接、构建说明 |
| 发布与 CI | `.github/workflows/` + `app/build.gradle.kts` | CI 构建 Debug 产物；Release 走签名发布（`release.keystore`、环境变量 / GitHub Secrets 配置见 [README · 发布与 CI](../README.md#发布与-ci)） |
| 更新日志 | `changelog.md` | 按版本记录变更 |
| 接口文档 | `docs/API.md` | 全部对外接口与布局规范 |
| 模块开发工作流 | `docs/WORKFLOW.md` | Hook 需求实现、真机 `adb` 扫描授权与第三方复用合规 |

---

## 10. 修改后自检

1. 全局搜索 `cn.ianzb.miuixguitemplate`、`MiuixGuiTemplate`、`miuix_template`、`your-name`、`your-channel`，确认无残留。
2. `HookPrefs.GROUP` 与 `PrefsStore.REMOTE_GROUP` 一致。
3. `scope.list` 已包含所有 `BaseLoad.targetPackages`。
4. `META-INF/xposed/java_init.list` 指向正确的入口类。
5. 运行 `./gradlew :hook:compileDebugKotlin :app:assembleDebug` 构建通过。
6. 安装到设备，确认模块在 LSPosed 中被识别、作用域正确、Hook 生效。
7. **完成第 11 节「开源协议与致谢」核对表**（协议、致谢、Based on 标注，一次核对到位）。

---

## 11. 开源协议与致谢（必读）

本项目代码默认采用 AGPL-3.0-only。第三方文件保留原有版权、许可证和版本选择条款。DexKit 的 Core 适用 LGPL v3，Java 与 Android 部分适用 Apache-2.0。组合 GPL v3 与 AGPL v3 内容时，按各自 §13 处理。各文件的来源、许可证文本及分发说明见 [NOTICE.md](../NOTICE.md)。

### 11.1 参考与致谢

通知功能的参考来源登记在 `LicensePage.kt` 的参考项目分组，注明 GPL-3.0、仅思路参考、未复用代码或资源。配置与进程范围见 [通知功能说明](features/NOTIFICATION_PORT.md)。

状态栏功能的参考来源也在该分组登记；仅借鉴思路，未引入参考模块或小米 SystemUI 的代码、图片及原生库。各项开关的配置、目标进程和双排堆叠信号实现见 [状态栏功能说明](features/STATUSBAR_PORT.md)。

应用包管理组件的参考来源同样登记在应用内参考项目分组；六项功能独立实现，未复用参考模块或目标应用的代码、资源及原生库。入口、状态含义与适配说明见 [应用包管理组件说明](features/PACKAGE_INSTALLER.md)。

本模板的定位是**个人 Android 模块项目的脚手架模板**。具体参考与致谢清单统一维护在应用内「第三方许可证与致谢」页面（`LicensePage.kt` → `licenses_section_refs` 分组），衍生项目**可增不可删**。

> 文档不展开对具体模块的借鉴说明；复用任何第三方代码前须先核对许可证，无许可证 / 非开源项目默认只能借鉴思路并致谢；取得作者明确授权后可按授权范围复用并在第三方声明中记录授权来源，完整流程见 [模块开发工作流](WORKFLOW.md)。

落点：应用内「第三方许可证与致谢」页面（`LicensePage.kt` → `licenses_section_refs` 分组；「关于」页的「参考项目」入口统一由此页承载）。

### 11.2 Based on 约定

衍生项目**只需**在应用内「关于」页保留形如 `Based on MiuixGuiTemplate <版本号>` 的文本，并把版本号更新为**所依据的脚手架版本**；**无需**在各自的 `README.md` 中强调或标注。

| 落点 | 文件 |
|---|---|
| 应用内「关于」页 Logo 下方 | `strings.xml` → `about_based_on`（两套语言均改） |

用途：同步脚手架的修复与改进时，以该版本号判断差异范围。当前已知衍生项目：**HyperNavBar**。

### 11.3 一次性核对清单

| # | 事项 | 判定标准 |
|---|---|---|
| 1 | `LICENSE` 为 AGPL-3.0 全文 | 根目录存在且未删改条款 |
| 2 | README「许可证」章节声明 AGPL-3.0 并保留第三方许可说明 | 不得改回 Apache-2.0 |
| 3 | 关于页协议条目指向 AGPL-3.0 | `license_agpl*` + `openUri` 指向 AGPL-3.0 文本 |
| 4 | 保留参考与致谢 | 应用内 `LicensePage.kt` `licenses_section_refs` 分组保留致谢；文档仅保留指向该页的说明 |
| 5 | 保留并更新 Based on 标注 | 应用内「关于」页（`about_based_on`），版本号 = 所依据脚手架版本；README 无需标注 |
| 6 | 第三方许可证页完整 | `licenseSections` 覆盖实际依赖 |
| 7 | 引入的第三方源文件保留原始版权 / SPDX 声明 | 如自 miuix 复制的 `Apache-2.0` 文件头 |
| 8 | 修改过的第三方源文件标注改动 | 文件头或相邻注释注明修改点 |
