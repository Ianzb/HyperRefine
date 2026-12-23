# 应用包管理组件

入口：**系统功能 → 安全与隐私 → 应用安装 → 应用包管理组件**（`KEY_PACKAGE_INSTALLER`，归属 `安全与隐私`）。页面包含两部分：

1. **安装器界面侧 10 个开关**：目标为 `com.miui.packageinstaller`，按 `界面与推广`、`安装包信息`、`安装行为`、`隐私`、`高级设置` 五组展示，独立配置、默认关闭。
2. **系统框架服务端 10 个开关**：追加在页面下方 `包管理安装限制放宽`、`签名方案与安装来源`、`受保护应用停用` 三个分区，Hook 实际挂载在系统框架（`system` / `system_server`），默认全部关闭并上报生效徽标。

## 使用与范围

### 安装器界面侧开关

将应用包管理组件加入模块作用域，启用所需选项后通过页面右上角重启该组件进程；更改在下次打开安装界面时生效。状态回报可能有延迟，调用应用包管理组件后可返回本页查看。启用功能可能增加组件启动耗时，当前没有量化耗时数据。

| 选项 | 行为 |
| --- | --- |
| 禁用推广 | 控制应用包管理组件中的广告推广。 |
| 禁用风险检测 | 阻断本地与云端的风险检测，保留 Android 签名及安装授权校验。 |
| 阻断云端配置下发 | 拦截从云端获取配置，不清除已有缓存。 |
| 禁用安全守护提示 | 控制安全守护提示，部分场景可能不生效。 |
| 禁用频繁安装应用信息检查 | 阻止检查频繁安装的应用信息。 |
| 禁止安装时上传应用信息 | 阻止自动上传待安装应用的信息，同时影响相应的云风险判定结果、附加验证和推广。 |
| 隐藏应用商店审核提示 | 隐藏安装页“该应用未经小米安全审核”等提示，仅影响本机显示。 |
| 显示更多安装包信息 | 在安装确认页补充包名、版本、已安装版本、大小、目标 SDK、架构、分包数量和签名 SHA-256；标签固定为中文。 |
| 解除系统应用安装限制 | 允许通过文件管理、浏览器等非系统渠道安装或更新系统应用；仅放开安装器侧限制，系统签名与权限校验仍有效。 |
| 禁用 ICP 备案提示 | 隐藏未备案应用的 ICP 备案提示并直接进入安装确认；仅影响本机提示，不改变应用来源合规性。 |

规则按业务特征识别 Hook 入口，不将组件版本号或 DEX 摘要作为兼容白名单；特征不明确时保留组件自身行为并记录原因。

### 系统框架服务端开关

这 10 个开关全部作用于系统框架（`targetPackages = ["system"]`）：

- **作用域要求**：必须在本模块的 LSPosed 作用域中勾选**系统框架**并**软重启**（或重启设备）后生效；只勾选「应用包管理组件」不会加载这组 Hook。
- **快捷重启与可用性边界**：目录的 `restartPackages` 只汇总非 ARROW 叶子的非 `system` 目标包，因此本页右上角快捷重启只列 `com.miui.packageinstaller`，不提供 `system_server` 重启项；这组叶子经 `realTargetPackages` 过滤后的 `availabilityPackages` 为空，不受安装器应用是否安装的门控（未安装安装器也保持可选）。
- **与界面侧开关的关系**：「放开系统应用覆盖更新（服务端）」跳过 `system_server` 侧 PMS 限制，与界面侧「解除系统应用安装限制」（放开安装器拦截）处于不同层级，互补而非重复；两者都不绕过签名校验。

| 分区 | 选项 | 行为与风险 |
| --- | --- | --- |
| 包管理安装限制放宽 | 禁用低 targetSdk 安装拦截 | 给安装请求附加绕过标记，允许安装 targetSdk 过低的旧应用而不再被「专为旧版 Android 打造」拦截；旧应用兼容性需自行承担。 |
| 包管理安装限制放宽 | 放开系统应用覆盖更新（服务端） | 跳过 MIUI 包管理服务对系统应用覆盖更新的服务端限制检查；签名校验仍然生效。 |
| 包管理安装限制放宽 | 安装窗口绕过常驻应用保护 | 仅在安装准备窗口内将目标包的常驻（persistent）标记判定改为 `false`，便于覆盖安装声明常驻保护的系统应用；不绕过签名校验。 |
| 包管理安装限制放宽 | 启用极速安装 V2 通道 | 让系统报告支持极速安装 V2 能力；实际速度提升取决于底层支持与安装器实现。 |
| 签名方案与安装来源 | 降低最低签名方案版本至 v1 | 将系统要求的最低 APK 签名方案版本降为 v1；**仍需携带有效签名、并非免验签**，不能安装签名不一致的应用，但会降低防篡改保护强度，建议仅在安装特定旧包时临时开启。 |
| 签名方案与安装来源 | 默认放开未知来源安装限制 | 放宽系统对应用「安装未知来源应用」权限的部分默认限制；会增加恶意应用诱导安装风险，建议按需短期开启。 |
| 签名方案与安装来源 | 禁用隔离应用安装检查 | 跳过系统安装流程中的隔离违规检查，允许安装被来源隔离策略拦截的应用包；签名校验仍保留，安装安全防护降低。 |
| 受保护应用停用 | 允许在设置中停用受保护应用 | 在应用包管理器设置启用/停用状态的特定禁用调用路径上跳过受保护状态拦截（窄路径，排除挂起与安装替换流程）；误停用关键组件可能导致功能异常或无法开机。 |
| 受保护应用停用 | 跳过受保护应用状态变更限制 | 跳过系统包管理器对应用启用/停用状态变更的限制检查；误停用核心系统组件可能导致功能异常或无法开机。 |
| 受保护应用停用 | 更广泛放开受保护应用停用判定 | 在排除挂起与安装替换保护流程的前提下更广泛跳过受保护包状态查询拦截；风险高于窄路径，误停用关键组件可能导致无法开机。 |

## 状态说明

开关下的「已生效」表示对应功能的必需 Hook 组完整注册并上报了该键，不等同于所有业务路径均已触发或所有请求均被阻断。安装器界面侧可选的推广展示入口不计入完整挂载状态；服务端 10 个开关均为独立开关门控挂载并独立上报。状态回报可能有延迟，宿主重新回报后页面状态标签随之更新。

## 集成与维护

- **安装器界面侧**：Hook 实现在 `hook/.../packageinstaller/`，配置声明在 `app/.../ui/screen/features/AppExtrasSpecs.kt` 的 `installerSections()`（五组）与 `installerSpecs()`，文案在 `values/installer.xml` 与 `values-en/installer.xml`。
- **系统框架服务端侧**：配置键在 `hook/systemserver/SystemServerExtraKeys.kt`（`PMS_BYPASS_LOW_API`、`PMS_ALLOW_SYSTEM_UPDATE`、`PMS_DISABLE_PERSISTENT`、`SPEED_INSTALL_V2`、`MIN_SIGN_SCHEME_V1`、`BYPASS_UNKNOWN_SOURCES`、`BYPASS_ISOLATION_VIOLATION`、`PROTECTED_DISABLE_BYPASS`、`PROTECTED_FREEZE_ALLOW`、`PROTECTED_DISABLE_GLOBAL`），配置规格由 `SystemServerExtraSpecs` 汇入 `DomainExtraSpecs.all()`；Hook 实现在 `hook/.../systemserver/`（`LowApiBypassHook`、`AllowSystemUpdateHook`、`DisablePersistentHook`、`SpeedInstallV2Hook`、`MinSignSchemeV1Hook`、`UnknownSourcesHook`、`BypassIsolationViolationHook`、`ProtectedDisableSharedHook`、`ProtectedFreezeHook` 等），经 `PackageMgmtExtraLoad`、`ServerPackageInstallExtraLoad`、`ProtectedAppsExtraLoad` 挂载并统一登记到 `HookEntryRegistry`。
- **页面归属与文案**：三个服务端分区通过 `catalog/SystemFeaturesCatalog.kt` 的 `KEY_PACKAGE_INSTALLER` 页 `keySection` 追加在 `AppExtrasSpecs.installerSections()` 之后（分区标题资源在 `values/ext_sections.xml` / `values-en/ext_sections.xml`，选项文案在系统框架领域 `<domain>_extra.xml` 中英文资源中）。搜索路径、目的地、页面可用性与重启目标统一由 `FeatureCatalog.kt` 派生，`AppSubPage.kt` 与 `CatalogPageActivity.kt` 负责路由。

关闭某项开关后需要重启对应目标进程（安装器进程或系统框架软重启）使更改生效。移除功能时，应同步撤回目录条目、配置声明、注册表、作用域、文档及致谢；只删除业务目录会遗留编译引用。宿主文件已有后续修改时，应逐段审查冲突，避免覆盖其他功能；不通过全局解除 Hook 或清除目标数据实现移除。
