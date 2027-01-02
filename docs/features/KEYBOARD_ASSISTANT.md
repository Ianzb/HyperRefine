# 键盘助手

键盘助手页面位于 `系统框架 › 键盘助手`（页面标题「键盘助手」，搜索别名「HyperOS 键盘助手」），实际作用域为系统框架 `system`（`system_server`），主开关默认关闭。主开关在系统服务启动时决定是否安装 Hook，更改后需重启设备；其余选项由偏好监听实时刷新，无需重启。

本页覆盖物理键盘快捷键接管、白名单应用输入法自动切换与恢复、提示通知和推荐应用目录；不包含宏、录制或输入注入。

## 页面与配置

| 分区 | 配置键 | 控件 / 默认值 | 行为 |
| --- | --- | --- | --- |
| 启用与应用范围 | `keyboard_assistant_enabled` | 开关 / 关闭；带生效状态 | 主开关。系统服务启动时安装直通与兼容两套按键 Hook、配置监听和输入法轮询；关闭时回调直接放行。 |
| 启用与应用范围 | `keyboard_assistant_apps` | 应用列表 / 空 | 选中的应用包名按换行保存，解析兼容逗号、分号、空格与制表符并去重。选择器使用统一应用选择页，可按名称或包名搜索已安装应用。 |
| 按键策略 | `keyboard_assistant_mode` | 下拉 / `compatibility` | `compatibility` 兼容模式或 `direct` 直通模式，运行时实时生效。 |
| 按键策略 | `keyboard_assistant_all_shortcuts` | 开关 / 开启 | 仅兼容模式使用；关闭时兼容模式不接管任何快捷键，直通模式不受该开关影响。 |
| 输入衔接 | `keyboard_assistant_auto_ime` | 开关 / 关闭 | 进入白名单应用时自动切换到目标输入法。 |
| 输入衔接 | `keyboard_assistant_ime` | 下拉 / 空 | 列出当前已启用的输入法（系统输入法管理器 `enabledInputMethodList`），第一项为未选择；默认空白不切换。 |
| 输入衔接 | `keyboard_assistant_ime_once` | 开关 / 关闭 | 每次进入同一白名单应用只自动切换一次；检测到用户手动切换后本次停留不再自动切回。 |
| 提示通知 | `keyboard_assistant_notify` | 开关 / 开启 | 总通知开关，需在系统设置中允许 HyperRefine 发送通知；未授权时接收端直接忽略事件。 |
| 提示通知 | `keyboard_assistant_notify_open` | 开关 / 开启 | 前台切换到白名单应用时通知。 |
| 提示通知 | `keyboard_assistant_notify_switched` | 开关 / 开启 | 自动切换到目标输入法成功时通知。 |
| 提示通知 | `keyboard_assistant_notify_dismiss` | 开关 / 开启 | 开启时通知约 4 秒后自动收起；关闭时常驻直到手动清除。 |
| 提示通知 | `keyboard_assistant_notify_title` | 文本 / 空 | 自定义通知标题，留空回退为「键盘助手」。 |

所有叶子选项均声明 `targetPackages = listOf("system")`，页面必要作用域为 `system`。依赖关系：应用白名单、按键处理方式、接管全部快捷键、自动切换输入法与通知总开关依赖主开关；目标输入法与每次进入仅切换一次依赖自动切换输入法；其余通知子项依赖通知总开关。主开关关闭时子项灰显，主开关默认关闭。主开关及全部子项仅归属 `系统框架 › 键盘助手` 页面一次。

在应用白名单下方，若本机安装了推荐目录中尚未选中的远程控制、串流或云游戏应用，会显示「添加推荐的远程控制和串流应用（N）」行，点击后把这些包名追加到白名单，不覆盖已选应用。推荐目录按显式包名（52 项）和规范化应用标签别名（67 项，去除空白、大小写与标点后匹配完全相等、前缀或后缀）识别；读取已安装应用与桌面启动入口，不联网。

## 运行行为

### 直通模式

作用于 `system_server` 的 `com.android.server.wm.InputManagerCallback`：

- `interceptKeyBeforeQueueing(KeyEvent, int)` 在命中时直接返回 `1`（`ACTION_PASS_TO_USER`）。
- `interceptKeyBeforeDispatching(IBinder, KeyEvent, int): long` 返回 `0L`，`interceptKeyBeforeDispatching(IBinder, KeyEvent): boolean` 返回 `false`；其他签名不挂载。
- 命中条件：主开关开启、模式为 `direct`、设备是物理键盘（`deviceId >= 0` 且 source 含 `SOURCE_KEYBOARD`）、当前前台包在白名单内。前台包来自每秒一次的轮询缓存。

### 兼容模式

拦截 HyperOS 与 AOSP 窗口策略消费白名单前台应用的物理键盘快捷键：

- `com.android.server.policy.BaseMiuiPhoneWindowManager`：`interceptKeyBeforeDispatching(IBinder, KeyEvent, int): long`、`interceptKeyBeforeDispatching(IBinder, KeyEvent): boolean`、`handleAltTab(KeyEvent): void`、`handleMetaKey(KeyEvent): void`、`disableAOSPShortcut(KeyEvent): boolean`。
- 回退 `com.android.server.policy.PhoneWindowManager.interceptKeyBeforeDispatching(IBinder, KeyEvent): boolean`（Android 17 策略方法迁移时使用）。
- `com.android.server.input.KeyCombinationManager` 或 `com.android.server.policy.KeyCombinationManager` 的 `interceptKey(KeyEvent, boolean): boolean`。
- 命中条件：主开关开启、模式为 `compatibility`、接管全部快捷键开启、物理键盘事件、快捷键候选（Meta / Alt / Ctrl 键、带 Meta / Alt / Ctrl / Function 修饰的组合键或 F1–F12）、实时查询的当前前台包在白名单内。
- 前置处理：`interceptKeyBeforeDispatching` 返回 `0L` / `false`；`handleAltTab` 在 Alt+Tab 或 Alt 键时返回 `null`；`handleMetaKey` 在 Meta 键或 metaState 含 `META_META_ON` 时返回 `null`；`disableAOSPShortcut` 返回 `true`；`interceptKey` 返回 `false`。
- 后置处理：仅 `interceptKeyBeforeDispatching`；原方法返回已消费（三参数 `-1L` 或双参数 `true`）且命中条件成立时改为 `0L` / `false`。

前台包实时查询使用缓存的 `ActivityTaskManager.getService()`、`getFocusedRootTaskInfo()` 与 `topActivity` 字段反射结果。锚点缺失时记录 `EXACT_HOOK_SKIPPED` 并降级；每个类、方法与异常类型只记录一次 `HOOK_EXCEPTION`。若直通与兼容两套 Hook 都未能安装，整体 Hook 初始化失败并保持宿主原行为。

### 输入法衔接与通知

- `AutoImeController` 在独立 `HandlerThread` 上每秒读取一次当前前台包并写入直通模式使用的缓存；前台包通过 `ActivityTaskManager.getService().getFocusedRootTaskInfo().topActivity` 获取。
- 进入白名单应用且开启自动切换、已选择目标输入法时，先确认目标输入法位于 `Settings.Secure.ENABLED_INPUT_METHODS`，记录进入前的 `DEFAULT_INPUT_METHOD`，随后优先通过 `LocalServices.getService(InputMethodManagerInternal).switchToInputMethod(id, currentUserId)` 切换，不可用或返回 `false` 时回退写入 `Settings.Secure.DEFAULT_INPUT_METHOD`。
- 离开白名单应用或关闭主开关导致不再需要自动切换时，若切换由模块完成、进入前输入法仍已启用且用户未手动改动，则恢复进入前的输入法；每次进入仅在切换后记录会话状态，用户手动改变输入法后不恢复。
- 进入白名单应用且通知、进入通知开启时发送 `app_open` 事件；切换输入法成功且通知、切换通知开启时发送 `auto_ime` 事件。事件通过显式组件广播发给应用侧 `cn.ianzb.hyperrefine.keyboard.KeyboardNoticeReceiver`，携带事件类型、自定义标题与是否自动收起；接收器未导出。
- 接收器先检查 `NotificationManager.areNotificationsEnabled()`，通道固定为 `keyboard_assistant`（重要度 `IMPORTANCE_DEFAULT`），打开类事件使用通知 ID `3201`、切换类事件使用 `3202`，开启自动收起时 `setTimeoutAfter(4000L)`。
- 主开关开启时 Hook 才安装；运行期偏好监听覆盖全部键盘配置键并原子更新配置快照，热路径只读快照与缓存；主开关关闭后按键回调不再生效并恢复模块切换过的输入法，重新开启可在已安装 Hook 的本次开机内恢复生效。系统服务启动时主开关关闭则需重启设备后才会安装 Hook。

## 实现位置

- Hook 侧：`hook/src/main/java/cn/ianzb/hyperrefine/hook/keyboard/`
  - `KeyboardKeys.kt`：配置键、模式、事件与广播协议常量。
  - `KeyboardConfig.kt`：配置快照、白名单解析、偏好监听与事件广播。
  - `KeyboardPolicy.kt`：物理键盘、快捷键候选、模式与通知的纯判定逻辑。
  - `KeyboardRuntime.kt`、`KeyboardForeground.kt`：system_server 类加载器、反射、Context 缓存与前台包查询。
  - `AutoImeController.kt`、`KeyboardDirectHook.kt`、`KeyboardPolicyHook.kt`、`KeyboardAssistantHook.kt`、`KeyboardAssistantLoad.kt`：输入法轮询、两套按键 Hook 与 `system` 目标 Load。
  - 注册点：`hook/src/main/java/cn/ianzb/hyperrefine/hook/base/HookEntryRegistry.kt`。
- 应用侧：
  - `app/src/main/java/cn/ianzb/hyperrefine/keyboard/KeyboardNoticeReceiver.kt`、`KeyboardRecommendedApps.kt`。
  - `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/keyboard/KeyboardExtraSpecs.kt`：配置项声明。
  - `app/src/main/java/cn/ianzb/hyperrefine/ui/component/pref/KeyboardAssistantPreferences.kt`：输入法选择行与推荐应用行。
  - `FeatureSpecs.kt`（`KEY_KEYBOARD_ASSISTANT` 页面入口）、`DomainExtraSpecs.kt`、`catalog/SystemFeaturesCatalog.kt`（页面与分区）、`CatalogPageActivity.kt`（`keyboard_assistant_apps` / `keyboard_assistant_ime` 专用渲染）、`FeatureCatalog.kt`（`CATALOG_VERSION = 23`）。
  - 资源：`app/src/main/res/values/keyboard_extra.xml`、`values-en/keyboard_extra.xml`。
  - `AndroidManifest.xml`：`POST_NOTIFICATIONS` 权限与不导出的 `KeyboardNoticeReceiver`。
- 测试：`hook/src/test/java/cn/ianzb/hyperrefine/hook/keyboard/KeyboardPolicyTest.kt`、`app/src/test/java/cn/ianzb/hyperrefine/keyboard/KeyboardRecommendedAppsTest.kt`，以及 `FeatureCatalogTest`、`DomainExtraCatalogTest`、`FeatureCopyPolicyTest` 中的目录、依赖、文案与契约断言。

## 许可证与来源

键盘助手适配自 [HMQYHM/HyperOSKeyboardFix](https://github.com/HMQYHM/HyperOSKeyboardFix) 1.6.0（commit `1a7b279e6a953d87f1c27bd7c3e74512db4e6fba`），Copyright (C) 2026 HMQYHM，上游以 GPL-3.0-only 授权。

- `hook/keyboard` 与 `app` 侧 `keyboard`、配置与界面适配文件均保留上游版权、修改说明与 `SPDX-License-Identifier: GPL-3.0-only` 文件头；许可证声明见 [`LICENSES/HyperOSKeyboardFix.txt`](../../LICENSES/HyperOSKeyboardFix.txt)，GPL v3 全文见 [`LICENSES/GPL-3.0.txt`](../../LICENSES/GPL-3.0.txt)。
- 与 AGPL-3.0-only 的 HyperRefine 组合按 GPL v3 与 AGPL v3 §13 处理，各部分保留各自条款；来源与修改范围登记在 [`NOTICE.md`](../../NOTICE.md)，应用内「关于 → 第三方许可证与致谢」同步展示。
- 2027-01 的适配改动：使用 HyperRefine 的 `HookHelper`、`Reflect`、`HookPrefs` 与状态上报替换独立桥接层；配置键改用 `keyboard_assistant_` 前缀；通知接收器与显式广播迁移到 `cn.ianzb.hyperrefine.keyboard` 包名；推荐应用目录逐项保留上游 52 个包名与 67 个标签别名；通知与输入法切换的反射调用在保持原行为的前提下复用缓存字段与类反射路径。

## 验证范围

- 单元测试覆盖：白名单分隔与去重、物理键盘判定、快捷键候选、两种模式与白名单/主开关/全部快捷键开关的组合判定、自动切换与进入通知条件、推荐应用标签归一化与目录关键包存在性、目录页面分区/配置键/默认值/依赖关系/作用域与搜索目标。
- 离线构建与全量单元测试结果见 [`SYSTEM_APPS.md`](SYSTEM_APPS.md)「验证范围」。
- 真机行为边界：当前验证仅覆盖静态契约、单元测试与构建产物；`system_server` 锚点是否匹配、兼容 / 直通模式下物理键盘快捷键的实际放行效果、输入法切换与恢复、通知权限与通知展示仍需在安装新构建、勾选系统框架作用域、开启主开关并重启设备后，通过外接物理键盘和白名单应用手动验证。未匹配锚点或宿主版本差异时 Hook 记录 `EXACT_HOOK_SKIPPED` 并保持宿主原行为，恢复依赖重启设备。
