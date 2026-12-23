# 包管理服务

入口：**系统功能 → 系统与性能 → 包管理服务**（`KEY_PACKAGE_SERVICE = "feature_package_service"`，`parentId = KEY_SYSTEM_PERFORMANCE`，`CATALOG_VERSION = 10`）。

「包管理服务」是作用于系统框架包管理服务（`system_server`）的独立功能页，与「应用包管理组件」（`com.miui.packageinstaller` 安装器应用）完全分离：

- 本页不挂载任何安装器界面开关；`KEY_PACKAGE_INSTALLER` 页只保留安装器应用自身的 10 个开关。
- 本页开关的 `targetPackages` 均为 `["system"]`，在 LSPosed 中需勾选**系统框架**作用域；`realTargetPackages` 将 `system` 过滤后 `availabilityPackages` 为空，页面与开关不会因安装器应用是否安装而灰显。
- 右上角快捷重启目标只包含非 `system` 包，因此本页不提供 `system_server` 快捷重启项；涉及重启生效的改动需要用户重启设备。

## 页面结构与原文文案

页面顶部显示 `package_service_tip` 提示卡（`CatalogPage.headerNoteRes` 非零时由 `CatalogPageActivity` 在分区列表顶部渲染），文案说明功能风险与生效方式。下方分为三个分区，全部 14 个开关 `defaultBoolean = false`：

1. **常规**（`package_service_section_default`，8 项）：启用（总开关）、允许降级安装应用、禁用软件包管理器签名验证、禁用系统完整性校验、绕过共享用户签名验证（`dependsOn = CORE_PATCH_AUTH_CREAK`）、禁用 APK 签名验证、禁用分包签名匹配、安装时始终使用已安装应用的签名。
2. **扩展**（`package_service_section_expand`，5 项）：禁用低 API 校验、禁用持久性检查、禁用安装包验证代理、禁用隔离应用检查、允许安装系统应用。
3. **无标题分区**（`titleRes = 0`，1 项）：禁用重置指纹。

标题、副标题与顶部提示使用固定中英文原文资源（`values/core_patch.xml`、`values-en/core_patch.xml`，以及更新为对应原文的 `sys_ext_pms_low_api`、`sys_ext_pms_persistent`、`sys_ext_isolation_bypass`、`sys_ext_pms_sys_update` 四组资源），不随用户视角文案规范改写句式或补句号；`FeatureCopyPolicyTest` 仅对这 14 个 key 豁免英文标题 `Allow` 前缀与英文摘要末尾句号两条格式断言，其余泄漏词检查照常执行。

## 生效机制与 Hook 实现

核心挂载类为 `CorePatchLoad`（`hook/.../systemserver/CorePatchHooks.kt`，`targetPackages = listOf("system")`，注册在 `HookEntryRegistry.loads`），同时复用已有的扩展组挂载入口：

| 分区 | 配置键（`SystemServerExtraKeys`） | 挂载条件与读取方式 | Hook 行为与实现类 |
| --- | --- | --- | --- |
| 常规 | `CORE_PATCH_ENABLE`（`system_framework_core_patch_enable`） | `CorePatchLoad` 启动时读取；为 true 才挂载核心 Patch 组 | 控制核心 Patch 组整体是否加载，改动后需重启设备生效 |
| 常规 | `CORE_PATCH_DOWNGR`（`system_framework_core_patch_downgr`） | 随总开关挂载，回调内实时读取 | `CorePatchDowngradeHook`：`PackageManagerServiceUtils.checkDowngrade` 各已知签名重载（`PackageSetting` / `AndroidPackage` + `PackageInfoLite`）在开关开启时跳过执行并返回 null |
| 常规 | `CORE_PATCH_AUTH_CREAK`（`system_framework_core_patch_auth_creak`） | 子项随总开关挂载并在回调内实时读取；同时参与 Load 时最低签名方案 Hook 判定 | `CorePatchAuthCreakHook`：`ScanPackageUtils.assertMinSignatureSchemeIsValid` 吞掉校验异常并正常返回；`StrictJarVerifier` 构造器关闭回滚保护并令 `verifyMessageDigest`/`verify` 返回 true；`MessageDigest.isEqual` 返回 true；`AssetManager.containsAllocatedTable` 返回 false；`canJoinSharedUserId` 去优化；`ApkSigningBlockUtils` verity 摘要截取与校验跳过；`ApkVerifier.getMinimumSignatureSchemeVersionForTargetSdk` 返回 0；`verifyV1Signature` 出错处理（见下文） |
| 常规 | `CORE_PATCH_DISABLE_INTEGRITY`（`system_framework_core_patch_disable_integrity`） | `CorePatchLoad` 启动时与 `CORE_PATCH_AUTH_CREAK` 做或运算，且总开关开启时置 `minSchemeForced` | `CorePatchAuthCreakHook` 内 `ApkSignatureVerifier.getMinimumSignatureSchemeVersionForTargetSdk`：`minSchemeForced` 为 true 时恒返回 1；否则动态随 `CORE_PATCH_AUTH_CREAK` 返回 0 或保持原值。改动后需重启设备生效 |
| 常规 | `CORE_PATCH_SHARED_USER`（`system_framework_core_patch_shared_user`） | 随总开关挂载；UI 依赖 `CORE_PATCH_AUTH_CREAK`，代码内有效条件为 `CORE_PATCH_DIGEST_CREAK && CORE_PATCH_SHARED_USER` 同时为 true | `CorePatchSharedUserHook`：`reconcilePackages` 去优化，Load 时若组合条件满足则尝试去 final 写 `ALLOW_NON_PRELOADS_SYSTEM_SHAREDUIDS = true`（失败仅记日志）；`hasCommonAncestor` 在 `verifySignatures` 调用栈内返回 true；`PackageManagerServiceUtils.verifySignatures` 布尔重载在 `auth_creak` 开启时返回 false；`SharedUserSetting.addPackage`/`removePackage` 在增删非系统包时按剩余包签名重算并合并 `mSigningDetails`（内部 `checkCapability` 通过 `HookHelper.invokeOrigin` 绕过 Hook 链防递归） |
| 常规 | `CORE_PATCH_DIGEST_CREAK`（`system_framework_core_patch_digest_creak`） | 随总开关挂载，回调内实时读取 | `CorePatchDigestCreakHook`：`SigningDetails.checkCapability` 除 capability 4（PERMISSION）与 16（AUTHORIZATION）外返回 true；`StrictJarVerifier.verifyBytes` 在非「使用已安装签名」模式下解析 PKCS#7 返回签名证书链；`ApplicationInfo.isPackageWhitelistedForHiddenApis` 对系统/更新系统应用返回 true；`KeySetManagerService.shouldCheckUpgradeKeySetLocked` / `checkUpgradeKeySetLocked` 在安装准备（`preparePackage*` 调用栈）窗口内放行 |
| 常规 | `CORE_PATCH_EXACT_SIGNATURE_CHECK`（`system_framework_core_patch_exact_signature_check`） | 随总开关挂载，回调内实时读取 | `CorePatchExactSignCheckHook`：`SigningDetails.signaturesMatchExactly` 各重载返回 true |
| 常规 | `CORE_PATCH_USE_PRE_SIGNATURE`（`system_framework_core_patch_use_pre_signature`） | 随总开关挂载，与 `CORE_PATCH_DIGEST_CREAK` 联合实时判定 | 与 `digest_creak` 同时开启时生效：`verifyV1Signature` 优先从 `PackageManager` 查询已安装应用签名构造 `SigningDetails`；`InstallPackageHelper.doesSignatureMatchForPermissions` 在同包名但签名不匹配（返回 false）时改为 true |
| 扩展 | `PMS_BYPASS_LOW_API`（`pms_bypass_low_target_sdk`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `LowApiBypassHook`：`resolvePreparePackageMethod` 按 `SDK >= 36` 优先 `preparePackage`、否则优先 `preparePackageLI`（互相回退）定位安装准备窗口，窗口内将 `InstallRequest.getInstallFlags()` 叠加 `0x01000000`（不改写 final 字段） |
| 扩展 | `PMS_DISABLE_PERSISTENT`（`pms_disable_persistent_install`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `DisablePersistentHook`：在同一安装准备窗口内将 `PackageSetting.isPersistent()` 返回值改为 false，窗口外保持原值（ThreadLocal 深度计数支持嵌套并在 finally 恢复） |
| 扩展 | `CORE_PATCH_DISABLE_VERIFICATION_AGENT`（`system_framework_disable_verification_agent`） | 位于扩展分区，但按功能实现随 `CorePatchLoad` 总开关挂载，回调内实时读取自身开关 | `CorePatchVerificationAgentHook`：按 SDK 选择 `VerifyingSession`（>=34）/`VerificationParams`（33）/`PackageManagerService`（其它）的 `isVerificationEnabled` 方法在开关开启时返回 false |
| 扩展 | `BYPASS_ISOLATION_VIOLATION`（`bypass_isolation_violation`） | `ServerPackageInstallExtraLoad` 启动时读取，重启生效 | `BypassIsolationViolationHook`：`PackageManagerServiceImpl.verifyIsolationViolation(ParsedPackage, InstallSource)` 开启时跳过并返回 null |
| 扩展 | `PMS_ALLOW_SYSTEM_UPDATE`（`pms_allow_system_app_update`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `AllowSystemUpdateHook`：`PackageManagerServiceImpl.canBeUpdate(String)` 开启时跳过并返回 null |
| 无标题 | `CORE_PATCH_UNLOSS_FINGERPRINT`（`system_framework_core_patch_unloss_fingerprint`） | `CorePatchLoad` 仅在 `SDK >= 36` 且启动时开关开启时挂载，重启生效 | `CorePatchFingerprintKeepHook`：`FingerprintProvider.copyFingerprintXml` 替换返回 null |

### `verifyV1Signature` 细节

`CorePatchAuthCreakHook` 用 `HookHelper.intercept` 同时捕获 `chain.proceed()` 的返回值与异常（对应原实现 after 回调读取 `getThrowable()`/`getResult()` 的语义）：

- 仅当 `CORE_PATCH_AUTH_CREAK` 实时开启时介入；否则原样返回结果或抛出原异常。
- 识别 `ParseResult` 返回类型上的 `isError()`/`getErrorCode()` 错误码，以及 `PackageParserException`（含其 `cause`）的 `error` 字段。
- 签名来源优先级：①「使用已安装签名」生效时取已安装应用 `signingInfo.signingCertificateHistory`（空则回退 `signatures`）；②`digest_creak` 开启时用 `StrictJarFile` 与 `ApkSignatureVerifier.loadCertificates`/`convertToSignatures` 提取待装包签名；③内置证书构造兜底 `Signature`。
- 构造 `SigningDetails`（优先 `(Signature[], int)` 传 `1`，兼容其它以 `Signature[]` 为首参的构造器）并按需包装 `ApkSignatureVerifier$SigningDetailsWithDigests`。
- 异常路径仅在 `PackageParserException.error == -103` 时以构造的 `SigningDetails` 替换并吞掉异常；`ParseResult` 路径仅在 `errorCode == -103` 时调用原输入的 `reset()` 与 `success(newDetails)` 返回成功结果；其余错误码或异常保持系统原有失败结果。

## 安全约束

- **默认关闭与显式依赖**：全部 14 项默认关闭；UI 上「绕过共享用户签名验证」依赖「禁用软件包管理器签名验证」开启才可选（灰显而不隐藏），代码行为同时受 `digest_creak && shared_user` 联合门控。
- **解析失败 fail-closed**：类或方法解析不到对应重载时跳过该子块并记日志，单个子块解析失败不拖垮同组其它独立 Hook 点；整组一个 Hook 点都未解析到时抛 `HookSkippedException` 主动跳过并标记未生效。
- **回调异常隔离**：所有 `system_server` 内 Hook 回调内部反射与签名处理均用 `try/catch`/`runCatching` 隔离并限频记日志，绝不向 `system_server` 主流程抛出回调自身异常（需透传的原方法校验异常除外）。
- **防递归原方法调用**：`HookHelper.invokeOrigin`（`HookApi.kt`）通过 `xposed.getInvoker(method)` 并设置 `Invoker.Type.ORIGIN` 调用原始实现（解包 `InvocationTargetException`），供已被拦截的方法在回调内安全调用，避免死循环。
- **远程偏好同步**：`XposedEntry.onSystemServerStarting` 与 `onModuleLoaded`/`onPackageReady` 一致调用 `HookPrefs.init(getRemotePreferences(HookPrefs.GROUP))`，保证 `system_server` 启动阶段即可读取最新远程配置。

## 配置与文案位置

- 配置键常量：`hook/.../systemserver/SystemServerExtraKeys.kt`（10 个 `CORE_PATCH_*` 新键，加上复用的 `PMS_BYPASS_LOW_API`、`PMS_DISABLE_PERSISTENT`、`BYPASS_ISOLATION_VIOLATION`、`PMS_ALLOW_SYSTEM_UPDATE` 四键）。
- 配置声明：`app/.../ui/screen/features/systemserver/SystemServerExtraSpecs.kt` 的 `packageServiceRegularKeys`、`packageServiceExpandKeys` 与 `packageServiceSpecs()`，经 `DomainExtraSpecs.all()` 汇入 `featureSpecs()`；`KEY_PACKAGE_SERVICE` 的 ARROW `OptionSpec` 声明在 `FeatureSpecs.kt`。
- 目录与页面：`catalog/SystemFeaturesCatalog.kt` 中 `KEY_PACKAGE_SERVICE` 子页挂在 `KEY_SYSTEM_PERFORMANCE` 下；`FeatureCatalog.kt` 的 `CatalogPage.headerNoteRes` 默认 `0`；`CatalogPageActivity.kt` 在 `headerNoteRes != 0` 时用 `AppSectionCard` + `MiuixText` 渲染提示卡。
- 搜索关键词：复用键旧标题与「最低签名方案降至 v1」等历史检索词并入对应 `search_kw_191/193/194/195/196`，`FeatureSearchKeywords.kt` 将 `search_kw_193` 映射到 `package_service_auth_creak_summary`。

## 验证范围

- **JVM 单元测试**：
  - `hook/src/test/.../systemserver/CorePatchPolicyTest.kt`：最低签名方案覆盖条件与动态返回矩阵、`use_pre_signature`/`shared_user` 联合条件、capability 4/16 排除、系统应用 hidden API flag 判定、`preparePackage`/`verifySignatures` 栈帧匹配、同包名权限签名放行、`-103` 错误码、指纹保护 SDK 门槛、验证代理类名选择、降级方法签名匹配。
  - `app/src/test/.../PackageServiceCatalogTest.kt`：独立页面归属（`parentId == KEY_SYSTEM_PERFORMANCE`）与不受安装器可用性门控、`KEY_PACKAGE_INSTALLER` 纯净化（不含任何 `system` 目标项）、三个分区的 key 顺序/默认值/依赖关系、全部 14 项与顶部提示/分区标题的中英文原文逐字比对。
  - `FeatureCopyPolicyTest`、`FeatureCatalogTest`、`DomainExtraCatalogTest`：文案策略豁免精确限定在 14 个原文项，目录版本号为 10，高风险开关默认关闭检查覆盖新键。
- **真机验证边界**：`system_server` 内 Hook 在开机 `onSystemServerStarting` 阶段加载，安装新 APK 后必须重启设备且 LSPosed 作用域包含**系统框架**才会执行。构建与单测通过不等同于各 ROM 版本上所有签名/共享用户路径已实测；各子项实际绕过效果、指纹重置规避效果需在用户授权并重启设备后逐项安装实测。
