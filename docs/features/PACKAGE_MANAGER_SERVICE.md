# 包管理服务

入口：**系统框架 → 包管理服务**（首页「核心系统」分组 → 系统框架，`KEY_PACKAGE_SERVICE = "feature_package_service"`，`parentId = KEY_SYSTEM_FRAMEWORK`，`CATALOG_VERSION = 16`）。

「包管理服务」是作用于系统框架包管理服务（`system_server`）的独立功能页，与「应用包管理组件」（`com.miui.packageinstaller` 安装器应用）完全分离：

- 本页不挂载任何安装器界面开关；`KEY_PACKAGE_INSTALLER` 页只保留安装器应用自身的 14 个配置项。
- 本页开关的 `targetPackages` 均为 `["system"]`，在 LSPosed 中需勾选**系统框架**作用域；`realTargetPackages` 将 `system` 过滤后 `availabilityPackages` 为空，页面与开关不会因安装器应用是否安装而灰显。
- 右上角快捷重启目标只包含非 `system` 包，因此本页不提供 `system_server` 快捷重启项；涉及重启生效的改动需要用户重启设备。

## 页面结构与原文文案

页面顶部由 `catalogPageHeaderItems(pageId)` 按需挂载紧凑必要作用域提示（`page_scope_prompt`）：本页 `FeatureCatalog.requiredScopePackages` 为 `["system"]`，仅当模块已激活且系统框架作用域未全部勾选时经 `AnimatedVisibility`（`MiuixExpandSpec`）展开 `CatalogScopePrompt`，列出缺失的「系统框架」短名称并提供一键申请当前缺失作用域与跳转作用域管理入口；授权完整或未激活时高度为 0 不占空间。其后为 `package_service_tip` 提示卡（`CatalogPage.headerNoteRes` 非零时渲染），文案说明功能风险与生效方式。下方分为三个分区，全部 17 个开关 `defaultBoolean = false`：

1. **常规**（`package_service_section_default`，8 项）：启用（总开关）、允许降级安装应用、禁用软件包管理器签名验证、禁用系统完整性校验、绕过共享用户签名验证（`dependsOn = CORE_PATCH_AUTH_CREAK`）、禁用 APK 签名验证、禁用分包签名匹配、安装时始终使用已安装应用的签名。除总开关外的 7 项均直接或经 `CORE_PATCH_AUTH_CREAK` 传递依赖总开关，总开关关闭时统一灰显不可操作。
2. **扩展**（`package_service_section_expand`，8 项）：禁用低 API 校验、禁用持久性检查、禁用安装包验证代理、禁用隔离应用检查、允许安装系统应用、绕过最低 SDK 版本限制、禁用 Android 开发者验证、禁用 HyperOS ADB 安装限制。
3. **无标题分区**（`titleRes = 0`，1 项）：禁用重置指纹。

标题、副标题与顶部提示使用资源文件（`values/core_patch.xml`、`values-en/core_patch.xml`，以及更新为对应原文的 `sys_ext_pms_low_api`、`sys_ext_pms_persistent`、`sys_ext_isolation_bypass`、`sys_ext_pms_sys_update` 四组资源）；`FeatureCopyPolicyTest` 仅对 14 个固定原文 key 豁免英文标题 `Allow` 前缀与英文摘要末尾句号两条格式断言，其余泄漏词检查对全部条目执行。

## 生效机制与 Hook 实现

核心挂载类为 `CorePatchLoad`（`hook/.../systemserver/CorePatchHooks.kt`，`targetPackages = listOf("system")`，注册在 `HookEntryRegistry.loads`），同时复用已有的扩展组挂载入口：

| 分区 | 配置键（`SystemServerExtraKeys`） | 挂载条件与读取方式 | Hook 行为与实现类 |
| --- | --- | --- | --- |
| 常规 | `CORE_PATCH_ENABLE`（`system_framework_core_patch_enable`） | `CorePatchLoad` 启动时读取；为 true 才挂载核心 Patch 组 | 控制核心 Patch 组整体是否加载，改动后需重启设备生效 |
| 常规 | `CORE_PATCH_DOWNGR`（`system_framework_core_patch_downgr`） | 随总开关挂载，回调内实时读取 | `CorePatchDowngradeHook`：`PackageManagerServiceUtils.checkDowngrade` 各已知签名重载（`PackageSetting` / `AndroidPackage` + `PackageInfoLite`）在开关开启时跳过执行并返回 null |
| 常规 | `CORE_PATCH_AUTH_CREAK`（`system_framework_core_patch_auth_creak`） | 子项随总开关挂载并在回调内实时读取 | `CorePatchAuthCreakHook`：`ScanPackageUtils.assertMinSignatureSchemeIsValid`（void 重载）在开关开启时短路跳过；`StrictJarVerifier` 构造器关闭回滚保护，布尔返回的 `verifyMessageDigest`/`verify` 在开关开启时返回 true；`MessageDigest.isEqual` 在开关开启时返回 true；`AssetManager.containsAllocatedTable` 无参布尔方法在开关开启时返回 false（不去优化）；`canJoinSharedUserId` 去优化；`ApkSigningBlockUtils` verity 摘要截取（长度 >= 32 时取前 32 字节）与校验跳过；`ApkSignatureVerifier.getMinimumSignatureSchemeVersionForTargetSdk` 在开关开启时返回 0；`verifyV1Signature` 异常与 -103 结果兜底（见下文） |
| 常规 | `CORE_PATCH_DISABLE_INTEGRITY`（`system_framework_core_patch_disable_integrity`） | `CorePatchLoad` 启动时在总开关开启时读取；为 true 时置 `disableIntegrityForced`，重启生效 | `CorePatchAuthCreakHook` 内 `ApkSignatureVerifier.getMinimumSignatureSchemeVersionForTargetSdk`：`CORE_PATCH_AUTH_CREAK` 开启时返回 0；否则在 `disableIntegrityForced` 为 true 时返回 1；均未生效时保持原值 |
| 常规 | `CORE_PATCH_SHARED_USER`（`system_framework_core_patch_shared_user`） | 随总开关挂载；UI 依赖 `CORE_PATCH_AUTH_CREAK`，代码内有效条件为 `CORE_PATCH_DIGEST_CREAK && CORE_PATCH_SHARED_USER` 同时为 true | `CorePatchSharedUserHook`：`reconcilePackages` 去优化，Load 时若组合条件满足则尝试去 final 写 `ALLOW_NON_PRELOADS_SYSTEM_SHAREDUIDS = true`（失败仅记日志）；`hasCommonAncestor` 在 `verifySignatures` 调用栈内返回 true；`PackageManagerServiceUtils.verifySignatures` 布尔重载在 `auth_creak` 开启时返回 false；`SharedUserSetting.removePackage` 在删除前、`addPackage` 在原方法成功后按剩余包签名重算并合并 `mSigningDetails`（内部 `checkCapability` 通过 `HookHelper.invokeOrigin` 绕过 Hook 链防递归） |
| 常规 | `CORE_PATCH_DIGEST_CREAK`（`system_framework_core_patch_digest_creak`） | 随总开关挂载，回调内实时读取 | `CorePatchDigestCreakHook`：`SigningDetails.checkCapability` 与 `checkCapabilityRecover` 除 capability 4（PERMISSION）与 16（AUTHORIZATION）外返回 true；`StrictJarVerifier.verifyBytes` 在非「使用已安装签名」模式下解析 PKCS#7 返回签名证书链并清除原校验异常；`ApplicationInfo.isPackageWhitelistedForHiddenApis` 对系统/更新系统应用返回 true；`KeySetManagerService.shouldCheckUpgradeKeySetLocked` 与 `checkUpgradeKeySetLocked` 在 `preparePackage` / `reconcileInstallPackages` / `preparePackageLI` / `installPackageLI` 调用栈内均于执行原方法前短路返回 true（同包权限声明与密钥集升级校验直接放行） |
| 常规 | `CORE_PATCH_EXACT_SIGNATURE_CHECK`（`system_framework_core_patch_exact_signature_check`） | 随总开关挂载，回调内实时读取 | `CorePatchExactSignCheckHook`：`SigningDetails.signaturesMatchExactly` 各重载返回 true |
| 常规 | `CORE_PATCH_USE_PRE_SIGNATURE`（`system_framework_core_patch_use_pre_signature`） | 随总开关挂载，回调内实时读取 | `verifyV1Signature` 兜底时按开关优先从 `PackageManager` 查询已安装应用签名构造 `SigningDetails`；与 `digest_creak` 同时开启时 `InstallPackageHelper.doesSignatureMatchForPermissions` 在同包名或原方法以已安装旧包签名仍返回 false 且再次匹配通过时改为 true |
| 扩展 | `PMS_BYPASS_LOW_API`（`pms_bypass_low_target_sdk`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `LowApiBypassHook`：`resolvePreparePackageMethod` 按 `SDK >= 36` 优先 `preparePackage`、否则优先 `preparePackageLI`（互相回退）定位安装准备窗口，窗口内将 `InstallRequest.getInstallFlags()` 叠加 `0x01000000`（不改写 final 字段） |
| 扩展 | `PMS_DISABLE_PERSISTENT`（`pms_disable_persistent_install`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `DisablePersistentHook`：在同一安装准备窗口内将 `PackageSetting.isPersistent()` 返回值改为 false，窗口外保持原值（ThreadLocal 深度计数支持嵌套并在 finally 恢复） |
| 扩展 | `CORE_PATCH_DISABLE_VERIFICATION_AGENT`（`system_framework_disable_verification_agent`） | 位于扩展分区，但按功能实现随 `CorePatchLoad` 总开关挂载，回调内实时读取自身开关 | `CorePatchVerificationAgentHook`：`VerifyingSession`（>=34）/`VerificationParams`（33）/`PackageManagerService`（其它）中存在的 `isVerificationEnabled` 在开关开启时返回 false；`VerifyingSession.handleStartVerify` 在开关开启时给 `mInstallFlags` 叠加 `0x00080000`（`INSTALL_DISABLE_VERIFICATION`）；`VerifyingSession.isAdbVerificationEnabled` 在开关开启时返回 false |
| 扩展 | `BYPASS_ISOLATION_VIOLATION`（`bypass_isolation_violation`） | `ServerPackageInstallExtraLoad` 启动时读取，重启生效 | `BypassIsolationViolationHook`：`PackageManagerServiceImpl.verifyIsolationViolation(ParsedPackage, InstallSource)` 开启时跳过并返回 null |
| 扩展 | `PMS_ALLOW_SYSTEM_UPDATE`（`pms_allow_system_app_update`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `AllowSystemUpdateHook`：`PackageManagerServiceImpl.canBeUpdate(String)` 开启时跳过并返回 null |
| 扩展 | `CORE_PATCH_BYPASS_MIN_SDK`（`system_framework_core_patch_bypass_min_sdk`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `CorePatchMinSdkHook`：在 `PackageParser` / `ParsingPackageUtils` / `FrameworkParsingPackageUtils` 中定位 `computeMinSdkVersion` 且前三参为 `(int, String, int)` 的方法，`minCode` 为空且 `minVers > platformSdkVersion` 时将首参替换为平台版本 |
| 扩展 | `CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION`（`system_framework_core_patch_disable_developer_verification`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `CorePatchDeveloperVerificationHook`：对 `PackageInstallerSession.startDeveloperVerificationSession` 去优化，`shouldUseVerificationService()` 返回 false |
| 扩展 | `CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL`（`system_framework_core_patch_disable_hyperos_adb_install_restrictions`） | `PackageMgmtExtraLoad` 启动时读取，重启生效 | `CorePatchHyperOsAdbInstallHook`：`PackageManagerServiceImpl.verifyInstallFromShell(Context, int, String)` 跳过执行并返回 null |
| 无标题 | `CORE_PATCH_UNLOSS_FINGERPRINT`（`system_framework_core_patch_unloss_fingerprint`） | `CorePatchLoad` 仅在 `SDK >= 36` 且启动时开关开启时挂载，重启生效 | `CorePatchFingerprintKeepHook`：开关开启时 `FingerprintProvider.copyFingerprintXml`（void）短路跳过执行 |

### `verifyV1Signature` 细节

`CorePatchAuthCreakHook` Hook 全部非抽象的 `verifyV1Signature` 重载，通过 `safeCoreHookAfter` 在原方法返回或抛出异常后取得结果/异常，再在回调中判定是否替换：

- 仅在 `CORE_PATCH_AUTH_CREAK` 实时开启时介入。原方法抛出异常时，仅当异常本身或其 cause 是错误码为 `-103` 的 `PackageParserException` 才继续；原方法正常返回时，仅当返回类型为 `ParseResult`、`isError()` 为 true 且 `getErrorCode()` 为 `-103` 才继续；其他异常与错误码保持原行为。
- 签名来源优先级：①「安装时始终使用已安装应用的签名」开启时，按方法参数中的 `String` APK 路径取已安装应用 `signingInfo.signingCertificateHistory`（空则回退 `signatures`）；②`digest_creak` 开启时用 `StrictJarFile` 与 `ApkSignatureVerifier.loadCertificates`/`convertToSignatures` 从待装 APK 提取签名（`ParseResult` 错误路径使用携带 `ParseInput` 的三参重载并取 `getResult()`，异常路径使用两参重载）；③内置证书构造兜底 `Signature`。
- 构造 `SigningDetails`（优先 `(Signature[], int)` 传 `1`，兼容其它以 `Signature[]` 为首参的构造器）并包装为 `ApkSignatureVerifier$SigningDetailsWithDigests`（`newDetails`）。
- 异常路径仅在 `newDetails` 与声明返回类型兼容时替换结果并清除原异常；`ParseResult` 路径先在参数中定位同时具备 `reset()` 与兼容 `success(newDetails)` 的解析输入，确认 `success` 声明返回类型兼容后连续执行 `reset` 与 `success`，仅当返回对象非空、属于方法返回类型实例且未出错时赋给结果，否则保持原结果。

## 安全约束

- **默认关闭与显式依赖**：全部 17 项默认关闭；UI 上常规分区除总开关外的 7 项均依赖「启用」总开关（`dependsOn = CORE_PATCH_ENABLE`，其中「绕过共享用户签名验证」同时依赖「禁用软件包管理器签名验证」），总开关关闭时灰显而不隐藏；扩展分区与禁用重置指纹保持独立，不依赖总开关。代码行为同时受 `digest_creak && shared_user` 联合门控。
- **解析失败 fail-closed**：类或方法解析不到对应签名/返回类型重载时跳过该子块并记日志，单个子块解析失败不拖垮同组其它独立 Hook 点；整组一个 Hook 点都未解析到时抛 `HookSkippedException` 主动跳过并标记未生效。
- **显式异常模式与回调异常隔离**：`CorePatchHooks.kt` 内所有 Hook 统一使用 `safeCoreHookBefore` / `safeCoreHookAfter` 或显式 `ExceptionMode.PROTECTIVE` 的 `intercept` 挂载；回调体内部统一 `runCatching` 兜底并限频记日志。`safeCoreHookAfter` 默认仅原方法正常返回后回调，仅 V1 签名与证书链提取使用 `captureThrowable = true` 捕获原异常并允许回调清除，回调未清除异常时原样抛出原异常，回调自身抛错时恢复原结果与原异常。
- **返回值类型守卫**：`CorePatchPolicy.isResultValueCompatible` 在每次短路或替换返回前校验返回值与声明返回类型兼容（void 放行任意返回值；基本类型拒绝 null 且要求对应装箱类型；引用类型要求 `isInstance`），不兼容时 before 回退执行原方法、after 回退为原返回值，避免向宿主返回不兼容对象或基本类型 null。
- **防递归原方法调用**：`HookHelper.invokeOrigin`（`HookApi.kt`）通过 `xposed.getInvoker(method)` 并设置 `Invoker.Type.ORIGIN` 调用原始实现（解包 `InvocationTargetException`），供已被拦截的方法在回调内安全调用，避免死循环。
- **远程偏好同步**：`XposedEntry.onSystemServerStarting` 与 `onModuleLoaded`/`onPackageReady` 一致调用 `HookPrefs.init(getRemotePreferences(HookPrefs.GROUP))`，保证 `system_server` 启动阶段即可读取最新远程配置。

## 配置与文案位置

- 配置键常量：`hook/.../systemserver/SystemServerExtraKeys.kt`（13 个 `CORE_PATCH_*` 键，加上复用的 `PMS_BYPASS_LOW_API`、`PMS_DISABLE_PERSISTENT`、`BYPASS_ISOLATION_VIOLATION`、`PMS_ALLOW_SYSTEM_UPDATE` 四键）。
- 配置声明：`app/.../ui/screen/features/systemserver/SystemServerExtraSpecs.kt` 的 `packageServiceRegularKeys`、`packageServiceExpandKeys` 与 `packageServiceSpecs()`，经 `DomainExtraSpecs.all()` 汇入 `featureSpecs()`；`KEY_PACKAGE_SERVICE` 的 ARROW `OptionSpec` 声明在 `FeatureSpecs.kt`。
- 目录与页面：`catalog/SystemFeaturesCatalog.kt` 中 `KEY_PACKAGE_SERVICE` 子页挂在 `KEY_SYSTEM_FRAMEWORK`（系统框架）下；`FeatureCatalog.kt` 的 `CatalogPage.headerNoteRes` 默认 `0`；`CatalogPageActivity.kt` 经 `catalogPageHeaderItems(page.id)` 在 `FeatureCatalog.requiredScopePackages(page.id)` 非空时挂载 `CatalogScopePrompt`（仅已激活且缺失时可见），并在 `headerNoteRes != 0` 时用 `AppSectionCard` + `MiuixText` 渲染提示卡。
- 搜索关键词：复用键旧标题与「最低签名方案降至 v1」等历史检索词并入对应 `search_kw_191/193/194/195/196`，`FeatureSearchKeywords.kt` 将 `search_kw_193` 映射到 `package_service_auth_creak_summary`。

## 验证范围

- **JVM 单元测试**：
  - `hook/src/test/.../systemserver/CorePatchPolicyTest.kt`：最低签名方案覆盖条件与动态返回矩阵、`use_pre_signature`/`shared_user` 联合条件、capability 4/16 排除、系统应用 hidden API flag 判定、`preparePackage`/`reconcileInstallPackages`/`preparePackageLI`/`installPackageLI`/`verifySignatures` 栈帧匹配、同包名权限签名放行、`-103` 错误码、指纹保护 SDK 门槛、验证代理类名选择、降级方法签名匹配、返回值类型守卫（void/基本类型/引用类型/数组协变）。
  - `app/src/test/.../PackageServiceCatalogTest.kt`：独立页面归属（`parentId == KEY_SYSTEM_FRAMEWORK`）与不受安装器可用性门控、`KEY_PACKAGE_INSTALLER` 纯净化（不含任何 `system` 目标项）、三个分区的 key 顺序/默认值/依赖关系（含总开关关闭时常规 7 项与传递依赖灰显）、全部 17 项与顶部提示/分区标题的中英文文案逐项比对。
  - `FeatureCopyPolicyTest`、`FeatureCatalogTest`、`DomainExtraCatalogTest`：文案策略豁免精确限定在 14 个固定原文项，目录版本号为 16，高风险开关默认关闭检查覆盖新键。
- **真机验证边界**：`system_server` 内 Hook 在开机 `onSystemServerStarting` 阶段加载，安装新 APK 后必须重启设备且 LSPosed 作用域包含**系统框架**才会执行。构建与单测通过不等同于各 ROM 版本上所有签名/共享用户路径已实测；各子项实际绕过效果、指纹重置规避效果需在用户授权并重启设备后逐项安装实测。
