# 状态栏胶囊（CapsuleBar）

入口：**功能 → 系统界面 → 状态栏 → 状态栏胶囊**（功能页搜索 `状态栏胶囊` / `胶囊` 通过 `KEY_STATUS_BAR_CAPSULE` 直达）。目标进程 `com.android.systemui`。首次开启总开关后需重启系统界面（页面右上角沿用现有 `QuickActionsAction` 重启入口）；总开关开启后，其余外观、颜色、场景、手势与反馈项由跨进程偏好 80ms 防抖即时刷新，不需要再次重启。关闭总开关即移除胶囊并恢复原生电池子视图与图标槽位。

胶囊不是独立悬浮层：它是原生 `MiuiBatteryMeterView` 的真实直接子 View，由原生电池的 after-measure / after-layout 驱动尺寸与位置，并继承父级的 alpha、scale、translation 与转场动画。

## 1. 需求理解

1. 将上游 [MOUAJMD/CapsuleBar](https://github.com/MOUAJMD/CapsuleBar)（commit `126828eb62ae2d790998d7edfafb99d06b9943c6`，MIT）的状态栏聚合胶囊移植为 HyperRefine 自有功能，按 HyperRefine 的配置、页面、搜索、备份恢复、作用域与生效状态机制重新接线。
2. 在状态栏自定义区域提供独立入口：总开关、分组子项、实时效果预览与恢复默认；保留上游的精细控制能力，不简化成固定预设。
3. 运行逻辑常驻注册在 `SystemUiLoad`，按偏好实时挂载/卸载；不新增悬浮窗、输入注入、常驻服务或独立 `SharedPreferences`。胶囊启用且任一手势需要活体磁贴（固定开关官方路径或配置为快捷磁贴）时缓存活体磁贴；仅在任一手势配置为快捷磁贴时注册包名限定的磁贴列表请求/回复广播（发送方 UID/包名校验）供 App 可视化选择器使用；取消快捷磁贴手势时注销接收器，不再需要活体磁贴时清理磁贴缓存，关闭胶囊后全部清理；不重复 Hook 现有状态栏功能。
4. 与现有状态栏图标自定义（时钟、网速、电池/信号/图标隐藏、间距布局）共用同一宿主视图；胶囊作为原生电池的真实子 View 显示，同时接管 `wifi` / `mobile` / `vpn` 槽位。关闭或停用对应宿主时恢复原生电池子视图与槽位，且不覆盖 `StatusBarIconRuntime` 的其他改动。
5. 严格区分纯 JVM 已验证内容与需真机验证的系统行为；对 HyperOS 4 的混淆/实现差异采用“四个已反编译验证的宿主精确接线，其余宿主 fail-closed 不接管”的策略。

## 2. 上游功能对照清单

| 分类 | 上游 CapsuleBar 能力 | 本模块实现 | 结论与说明 |
|---|---|---|---|
| 视觉形态 | 经典胶囊 / 开放圆环；电池百分比、电量数字随背景反色、充电动画、低电外框、省电模式强调色、VPN 着色、填充层 | `CircularStatusView` 自绘两种形态与全部状态元素；`CapsuleBarMath` 负责信号点阵/网络制式换算 | **完整支持**。关闭“强调色”模式时退回状态栏 tint |
| 信号与网络 | 单卡单行、双卡双行（SIM1 上 / SIM2 下）、无卡保留 4 个暗点；5G 5 点、4G 及其他 4 点；Wi-Fi 亮/暗、流量双箭头、Wi-Fi 与移动数据槽位选择 | `CapsuleBarMath.resolveActiveCellularGen`、`litDotCount`、`resolveNetGen`；`CapsuleState` 读取 Telephony/Wi-Fi/Connectivity 回调与广播 | **完整支持**。无 SIM 时保留暗点；当前数据卡取自系统 data slot |
| 蜂窝显示 | 信号点阵样式 `icon` / 制式文字 `gen` | `statusbar_capsule_cell_display` 下拉 | **完整支持** |
| 布局 | 整体缩放 60%–150%；水平偏移、垂直偏移、内部间距；填充开关/颜色/透明度 0–100 | `SCALE`、`OFFSET_X`、`OFFSET_Y`、`INNER_GAP`、`FILL_ENABLED`、`FILL_COLOR`、`FILL_ALPHA` | **完整支持**。X 实际范围按上游源码 `-24..24` dp（上游 README 的 ±36dp 与源码/滑条不一致，以源码为准）；Y `-12..12` dp；内部间距设置值 `-12..8` dp，渲染统一偏移 −2 dp（设置 0 dp 等同旧版 −2 dp 的视觉间距），按网络图标与电量数字实际宽度、描边内边距与最小安全间隙计算，负值可收紧到互不重叠 |
| 颜色 | 配色模式 莫奈 `monet` / 自定义 `custom` / 关闭强调色 `off`；自定义充电、低电量、省电模式、VPN 四色；默认使用自定义配色 | `COLOR_MODE`、`CUSTOM_*_COLOR`；取色对话框支持十六进制、10 个预设与 HSV 滑条 | **完整支持**。莫奈取色读取 `system_accent1_*` 资源；关闭强调色时退回状态栏 tint |
| 显示场景 | 首页状态栏常驻；锁屏状态栏独立开关；通知栏/控制中心顶栏独立开关 | `SHOW_LOCKSCREEN`、`SHOW_QS_HEADER`；按四个已反编译验证的宿主（HOME / KEYGUARD / QS / QS_FAKE）分别建立会话，胶囊作为各宿主 `MiuiBatteryMeterView` 的真实子 View 显示，不创建额外叠层（`FrameLayout`）、Spacer、固定偏移或屏幕坐标钳制 | **完整支持**。任一宿主结构校验失败时跳过该宿主，不隐藏原生电池与图标 |
| 手势动作 | 单击与长按分别绑定 15 种动作：无动作、移动数据、省电模式、Wi-Fi、蓝牙、手电筒、自动旋转、勿扰、响铃/震动/静音、飞行模式、锁屏、截屏、展开通知栏、展开快捷设置面板、指定快捷磁贴 | `CapsuleGestureExecutor` 逐一映射；8 个固定开关动作与 `qs_tile` 优先经 `CapsuleTileBridge` 调用控制中心对应活体磁贴的官方点击路径；固定动作仅在对应磁贴处于 RESUMED 监听态时走官方点击，未捕获磁贴、磁贴未监听或已销毁、调用失败时固定动作回退直接系统 API，避免控制中心收起后磁贴缓存陈旧导致后续点击按旧状态重复同一目标；回退写入结果与异常统一校验后复用同一状态确认机制，无法确认时使用中性提示；官方磁贴点击后：点击前状态未知时只使用不承诺结果的中性文案；已知时短时轮询磁贴真实 `state`，连续两次确认偏离点击前状态才按实际结果提示「移动数据已开启/已关闭」等，轮询有独立于候选状态的硬截止时间（900ms），超时、状态振荡或不可读时使用「移动数据切换已触发」中性文案，连续手势会使旧反馈停止并失效；`haptic` / `toast` 开关控制反馈 | **部分支持**：截屏仅调用 `ScreenshotHelper` 截屏；上游失败时用 `InputManager.injectInputEvent(KEYCODE_SYSRQ)` 兜底，本模块按“禁止输入注入”硬约束移除该兜底。其余 14 种动作完整 |
| 快捷磁贴选择 | 设置页通过广播 IPC 向 SystemUI 请求实时磁贴列表，弹窗选择或手填 Spec/类名；运行期点击活体磁贴 | 胶囊启用且任一手势需要活体磁贴时，SystemUI 侧弱引用捕获活体磁贴；仅在配置快捷磁贴手势时注册包名限定的请求/回复广播：合并活体磁贴与 `sysui_qs_tiles` 兜底列表回复 App。App 选择器用 Miuix 列表展示、搜索（名称/Spec/类名）与选中态，支持刷新、超时提示与手动输入高级选项；`CapsuleTileBridge.matchTile` 精确 Spec → 忽略大小写精确 Spec/名称/类名 → 子串模糊，任一层多候选返回歧义并拒绝执行；反射点击成功仅提示「已触发磁贴」，不承诺最终切换状态 | **完整支持并增强**。仍需先下拉一次控制中心捕获活体磁贴；选择器仅在 SystemUI 可达时返回列表，超时可重试或手动输入。`TAP_TILE_LABEL` / `LONG_PRESS_TILE_LABEL` 为隐藏兼容键，Spec 为空时回退 |
| 重启 SystemUI | 设置页右上角通过 `su` 执行命令重启 SystemUI | 沿用 HyperRefine 现有顶栏 `QuickActionsAction(listOf(CapsuleBarKeys.TARGET))` 重启系统界面入口 | **完整支持（机制替换）**：不引入 root 命令或新的进程管理逻辑 |
| 设置页与预览 | 上游为原生 View 设置页，无实时效果预览 | Miuix Compose 二级页，按基础/效果预览/外观与布局/颜色/显示场景/手势动作/反馈与提醒分组；6 个预览场景（日常、移动数据、充电、低电、省电、VPN）+ 深浅背景切换 | **完整支持并增强**。预览直接使用真实 `CircularStatusView`，读取 `ConfigState` 实时刷新 |
| 恢复默认 | 重置全部配置 | 恢复默认写入 `CapsuleBarKeys.ALL` 的默认值，不改变总开关、不影响其他功能；隐藏兼容键清空为 `""` | **完整支持** |
| 多 ROM 派系 | HyperOS/MIUI、ColorOS/OxygenOS、AOSP Compose、AOSP View、OriginOS 多派系自动探测与各自适配 | 仅 HyperOS 4 的 `com.android.systemui`（项目范围）；类名/字段/方法缺失时跳过对应 Hook 且不隐藏原生视图 | **暂未支持（范围外）**：非 HyperOS 4 系统不启用胶囊接管 |
| 总开关 | 上游无总开关（LSPosed 启用即生效） | 新增 `statusbar_capsule_enabled` 总开关，默认关闭；关闭时移除胶囊、停用全部会话、解除状态监听、清除磁贴捕获并恢复原生 block list / ignoredSlots / 电池子视图 | **统一机制新增** |
| 状态刷新 | 电池、省电、Wi-Fi/移动网络、SIM 订阅等广播/回调驱动 | `CapsuleState` 使用 `BroadcastReceiver`、`ConnectivityManager.NetworkCallback`、`TelephonyCallback`、`SubscriptionManager` 事件驱动，无轮询；偏好监听 80ms 防抖；弱引用持有根视图 | **完整支持**。关闭后解除全部监听，避免泄漏 |
| 原生协调 | 隐藏原生电池与 wifi/mobile/vpn 槽位，关闭后恢复 | `CapsuleBarCoordinator` 分别追踪 `IconManager.mBlockList` 基线、`MiuiStatusIconContainer.ignoredSlots` 原生集合与胶囊新增项；胶囊会话激活时把 `wifi` / `mobile` / `vpn` 及容器中发现的网络制式槽位并入两份列表；原生电池不隐藏，改为将三个原生电池子 View 的 `LayoutParams` 归零；`MiuiStatusIconContainer.onLayout` 之后仅对已接管宿主的胶囊目标槽位且属于 `ModernStatusBarView` 层级的根 View 强制 `GONE` 并登记原可见性，`onViewRemoved` 清理原生移除动画临时副本，停用/回滚/卸载时按原生 `isIconVisible` 恢复；`QS_FAKE` 与真实宿主同样建立会话，保证控制中心过渡时有胶囊；`StatusBarIconRuntime` 在显隐/恢复路径避开胶囊接管槽位与受控电池 | **完整支持**。与已有状态栏图标自定义兼容，见 §6 |

## 3. 配置模型

全部使用扁平偏好键，前缀 `statusbar_capsule_`，App 侧 `OptionSpec.key` 与 Hook 侧 `CapsuleBarKeys` / `CapsuleConfigReader` 完全一致。`CapsuleBarKeys.ALL` 共 25 项，其中 UI 可见 23 项 + 隐藏兼容 2 项；另加总开关 `ENABLED`，共持久化 26 键，页面/搜索可见 24 项。

| 键（省略前缀 `statusbar_capsule_`） | 类型 | 默认 | 范围 / 取值 | 页面分组与说明 |
|---|---|---|---|---|
| `enabled` | Boolean | false | — | 基础：总开关；首次开启需重启系统界面 |
| `style` | String | `capsule` | `capsule` 经典胶囊 / `ring` 开放圆环 | 外观与布局 |
| `scale` | Int | 100 | 60..150（%） | 外观与布局：整体缩放 |
| `offset_x` | Int | 0 | -24..24（dp） | 外观与布局：水平偏移 |
| `offset_y` | Int | 0 | -12..12（dp） | 外观与布局：垂直偏移 |
| `inner_gap` | Int | 0 | -12..8（dp） | 外观与布局：电量与网络图标间距；渲染时统一偏移 −2 dp，设置 0 等同旧版 −2 的视觉间距；负值收紧，按实际元素宽度防止重叠与越出描边 |
| `cell_display` | String | `icon` | `icon` 信号点阵 / `gen` 制式文字 | 外观与布局：蜂窝网络显示 |
| `fill_enabled` | Boolean | false | — | 外观与布局：胶囊内部填充 |
| `fill_color` | String | `#55000000` | 6/8 位十六进制 | 外观与布局：填充色；依赖 `fill_enabled` |
| `fill_alpha` | Int | 30 | 0..100（%） | 外观与布局：填充透明度；依赖 `fill_enabled` |
| `color_mode` | String | `custom` | `monet` 莫奈 / `custom` 自定义 / `off` 关闭强调色 | 颜色 |
| `custom_charge_color` | String | `#4ADE80` | 6/8 位十六进制 | 颜色：充电强调色；依赖 `color_mode=custom` |
| `custom_low_batt_color` | String | `#FF897D` | 6/8 位十六进制 | 颜色：低电量强调色；依赖 `color_mode=custom` |
| `custom_power_save_color` | String | `#FDD663` | 6/8 位十六进制 | 颜色：省电模式强调色；依赖 `color_mode=custom` |
| `custom_vpn_color` | String | `#4285F4` | 6/8 位十六进制 | 颜色：VPN 强调色；依赖 `color_mode=custom` |
| `show_lockscreen` | Boolean | true | — | 显示场景：锁屏状态栏 |
| `show_qs_header` | Boolean | true | — | 显示场景：通知栏 / 控制中心顶栏 |
| `tap_action` | String | `none` | 15 个动作值之一 | 手势动作：单击动作 |
| `tap_tile_spec` | String | `""` | 任意文本 | 手势动作：单击目标快捷磁贴；依赖 `tap_action=qs_tile` |
| `tap_tile_label` | String | `""` | 隐藏兼容键 | 单击磁贴 Spec 为空时的回退匹配值；页面不显示，重置时清空 |
| `long_press_action` | String | `none` | 15 个动作值之一 | 手势动作：长按动作 |
| `long_press_tile_spec` | String | `""` | 任意文本 | 手势动作：长按目标快捷磁贴；依赖 `long_press_action=qs_tile` |
| `long_press_tile_label` | String | `""` | 隐藏兼容键 | 长按磁贴 Spec 为空时的回退匹配值；页面不显示，重置时清空 |
| `haptic_enabled` | Boolean | true | — | 反馈与提醒：触感反馈 |
| `toast_enabled` | Boolean | true | — | 反馈与提醒：操作提示 Toast |
| `low_batt_threshold` | Int | 20 | 0..50（%），0 关闭 | 反馈与提醒：低电外框阈值；电量 ≤ 阈值且未充电时使用低电强调色 |

动作值（与上游 `GestureConfig` 一致）：`none`、`mobile_data`、`power_save`、`wifi`、`bluetooth`、`flashlight`、`auto_rotate`、`dnd`、`ringer_mode`、`airplane`、`lock_screen`、`screenshot`、`expand_notif`、`expand_qs`、`qs_tile`。

非法枚举回退默认值；数值读取按声明范围 clamp；颜色解析失败回退默认色。Hook 侧配置读取失败或总开关关闭时按关闭处理。

## 4. UI 页面结构

页面实现位于 `CapsuleActivity.kt`，入口为 `KEY_STATUS_BAR_CAPSULE = "feature_statusbar_capsule"`（`OptionType.ARROW`，标题 `状态栏胶囊`）。

1. **基础**：总开关卡片。
2. **效果预览**：直接渲染真实 `CircularStatusView`，读取当前 `ConfigState`；提供 6 个场景（日常、移动数据、充电、低电、省电、VPN）与深/浅背景切换；关闭总开关时显示关闭提示；莫奈模式提示强调色取系统动态色。
3. **外观与布局**：样式、缩放、X/Y 偏移、内部间距、蜂窝显示、内部填充开关/颜色/透明度。
4. **颜色**：配色模式、四个自定义强调色。五个颜色项复用统一的取色对话框（十六进制输入、预设色板、HSV 滑条、恢复默认）；非自定义模式下相关项灰显禁用。
5. **显示场景**：锁屏状态栏、通知栏/控制中心顶栏开关。
6. **手势动作**：单击动作 + 目标磁贴选择器、长按动作 + 目标磁贴选择器；仅选择 `qs_tile` 时显示磁贴选择项。点击选择项打开可视化选择器弹窗（搜索框、加载/空/超时/无匹配提示、Miuix 复选列表与选中态、重试、手动输入高级选项）；弹窗通过动态注册的广播接收器向 SystemUI 请求磁贴列表并校验发送方 UID/包名，注销时释放接收器。
7. **反馈与提醒**：触感反馈、操作提示 Toast、低电外框阈值。
8. **恢复默认**：确认对话框后写入 `CapsuleBarKeys.ALL` 的默认值（不含总开关）。
9. **搜索与备份恢复**：24 个可见项全部注册到 `featureSpecs()` / `OptionRegistry`，功能页搜索可直达子页；配置走现有 `ConfigState` / `HookPrefs` 备份恢复链路，隐藏兼容键随偏好一同持久化。
10. **顶栏动作**：`QuickActionsAction` 提供重启系统界面入口。

## 5. 实现落点

### Hook 侧 `hook/src/main/java/cn/ianzb/hyperrefine/hook/systemui/statusbar/capsule/`

| 文件 | 职责 |
|---|---|
| `CapsuleBarKeys.kt` | 键、默认值、取值范围、枚举与 clamp；App/Hook 共用 |
| `CapsuleConfig.kt` | `CapsuleConfig` 模型、`CapsulePrefsSource` 抽象、`CapsuleConfigReader`（HookPrefs / 任意来源）与派生标志 `hasTapAction` / `hasLongPressAction` / `needsTileBridge` / `needsTilePicker` |
| `CapsuleConfigReaderTest.kt`（test） | 配置读取、clamp、非法枚举/颜色回退、完整 round-trip、派生标志 |
| `CapsuleColorUtils.kt` | 6/8 位十六进制解析/格式化/通道/clamp/深浅判断/预设色；上游调色逻辑 |
| `CapsuleBarMath.kt` | 信号格、制式、双卡、点阵数量、圆环间距等纯计算 |
| `CapsuleBarSlots.kt` | 四类宿主（HOME / KEYGUARD / QS / QS_FAKE）精确类名映射、沿 superclass 与祖先链定位、`wifi` / `mobile` / `vpn` 及网络制式槽位判定、胶囊 tag 与电池/图标容器识别 |
| `CapsuleState.kt` | 电池、省电、Wi-Fi、移动网络、双卡、VPN 等事件订阅与快照推送；关闭时解绑 |
| `CircularStatusView.kt` | 胶囊/圆环自绘、状态元素、配色/填充/缩放/偏移；按动作与触感开关统一触发触感，抑制系统默认长按震动避免重复或关闭后仍震动；胶囊内部间距按图标/电量实际宽度与安全间隙计算，电量数字统一字号并按字形实际墨迹边界垂直居中；Wi-Fi 图标底部圆点较弧线中心略上移；预览与运行时共用 |
| `CapsuleHaptics.kt` | 手势处理与触感触发/系统长按震动抑制的纯决策逻辑 |
| `CapsuleGestureExecutor.kt` | 15 种手势动作执行；固定开关动作与指定快捷磁贴优先调用 `CapsuleTileBridge` 的官方活体磁贴点击路径，固定动作仅在磁贴处于 RESUMED 监听态时走官方点击，未命中、未监听或失败时回退直接系统 API；回退时统一经 `CapsuleFallbackPolicy` 检查写入返回值（含 `putInt` 等 Settings 写入）与异常，写入失败直接提示失败，成功触发后再按同一状态确认机制轮询真实系统状态，无法确认时使用中性提示；官方点击与回退操作的新手势都会使旧反馈轮询与旧 Toast 失效 |
| `CapsuleFallbackPolicy.kt` | 系统 API 回退统一策略：写入返回 false 或抛异常时直接失败提示（触发错误回调），写入成功封装为待确认动作；复用 `CapsuleActionFeedback` 轮询真实状态，连续确认后提示「已开启/已关闭」，初始状态未知、不可读、未变化、振荡或超时使用「切换已触发」中性文案 |
| `CapsuleActionFeedback.kt` | 官方磁贴及系统 API 回退的状态确认纯状态机与操作令牌门控：初始状态未知不推断成功、连续稳定确认、独立于候选状态的硬截止时间、连续操作取消旧反馈 |
| `CapsuleTileContract.kt` | 选择器广播动作/extra 常量、固定动作到官方磁贴 Spec 映射与 `needsTileBridge` / `needsTilePicker` 纯谓词、活体+系统设置列表合并、广播数组解析、搜索过滤与发送方 UID/包名校验纯逻辑 |
| `CapsuleTileCapture.kt` | 活体磁贴弱引用缓存：按对象身份去重、门控跳过、仅新磁贴或显式刷新读取 Spec，清理死引用 |
| `CapsuleTileState.kt` | 活体磁贴真实状态与监听态读取：兼容 `State.getState()` 与 `state` 字段，区分激活/未激活与不可读；反射 `isListening()` / `isDestroyed()` 判断磁贴是否处于 RESUMED 监听态，方法缺失、返回类型异常或抛错一律 fail-closed 视为不可点击 |
| `CapsuleTileInvoker.kt` | 快捷磁贴点击反射执行器：主线程同步调用并返回真实结果，后台线程有限等待主线程结果，异常/超时/无方法返回失败 |
| `CapsuleTileBridge.kt` | 通过宿主 Hook 捕获活体快捷磁贴；固定开关动作仅在磁贴处于 RESUMED 监听态且未销毁时走官方点击，否则返回未触发以回退直接系统 API，避免控制中心收起后陈旧缓存导致再次点击无效；`qs_tile` 的官方点击路由；包名限定的磁贴列表请求/回复广播与生命周期；`TileMatchResult` 分层匹配（歧义拒绝执行）及提示文案 |
| `CapsuleHostSession.kt` | 单个已验证宿主的会话：校验三个原生电池子 View 的父级后添加胶囊、保存并归零原生子 View `LayoutParams`（全部使用 `ViewGroup.MarginLayoutParams`，避免原生 `measureChildWithMargins` 强转崩溃）、仅在直接父级 `battery` 原生开启裁剪时关闭其 `clipChildren` / `clipToPadding`（不再触碰任何祖先容器）；after-measure 测量胶囊并反射覆盖电池 measured 尺寸；after-layout 在电池内容区居中胶囊；从原生电池 tint 字段同步颜色；具体事务状态与回滚委托 `CapsuleTakeoverEngine` |
| `CapsuleTakeoverEngine.kt` | 胶囊接管事务状态机（INACTIVE / ACTIVE / FAILED）与按容器身份引用计数的 `CapsuleClipChain`：测量/布局/激活任一异常立即移除胶囊、恢复原生子 View `LayoutParams`、释放裁剪链并只请求一次电池重排，进入 FAILED 后忽略后续 measure/layout 回调避免布局循环；measure / layout / activation 日志通道彼此独立，同一通道只记一次 |
| `CapsuleResidualPolicy.kt` | 胶囊残留网络制式修复的纯策略函数：直接父级裁剪判定、`ModernStatusBarView` 层级根判断、仅目标隐藏槽位可抑制（供 JVM 单测） |
| `CapsuleHostManager.kt` | 四类宿主的弱引用会话注册表：按 `battery` / `statusIcons` 资源 id 与类名校验宿主子树后建会话；电池 measure/layout/tint 回调分发；沿视图祖先查找会话；宿主 detached 时销毁会话 |
| `CapsuleTint.kt` | 原生电池 tint 决策纯函数：`useTint` 区域 tint 与 `darkIntensity > 0` 深色规则，区域未命中/透明色回退白色；`isInArea` 过半宽度覆盖判定 |
| `CapsuleBatteryGeometry.kt` | 电池 measured 尺寸取原生/胶囊较大值与内容区居中纯计算 |
| `CapsuleBarCoordinator.kt` | `IconManager.mBlockList` 与 `MiuiStatusIconContainer.ignoredSlots` 的原生基线/胶囊新增项分离追踪，按会话激活状态合并与恢复；`MiuiStatusIconContainer.onLayout` 后对已激活会话的目标槽位现代根（`ModernStatusBarView` 层级）强制 `GONE` 并按 View 记录原可见性，停用/回滚/卸载/运行时恢复/清理记录时按原生 `isIconVisible` 恢复；`onViewRemoved` 移除原生动效临时副本并恢复子 View 可见性；显式停用恢复路径不依赖已被移除的会话索引；`QS_FAKE` 与真实宿主同样协调；胶囊槽位不再由 `StatusBarIconRuntime` 重复处理 |
| `CapsuleBarRuntime.kt` | 常驻运行时：偏好防抖、会话挂载/卸载、场景开关、tint/状态分发、手势入口；按活动会话掩码通知 `StatusBarIconRuntime`；维护 `tileBridgeNeeded` / `tilePickerNeeded` 门控与磁贴广播接收器注册/清理 |
| `CapsuleBarHook.kt` | Hook 安装：四类宿主的 `onFinishInflate` / `onAttachedToWindow` / `onDetachedFromWindow`；`MiuiBatteryMeterView` 的 `onMeasure` / `onLayout` / 原生 tint 回调；`IconManager.setBlockList`、`StatusBarIconControllerImpl.addIconGroup`、`MiuiStatusIconContainer` 的 `setIgnoredSlots` / `addIgnoredSlots` / `onViewAdded` / `onAttachedToWindow` / `onLayout` / `onViewRemoved`；快捷磁贴桥与偏好监听 |
| `CapsuleTintTest.kt`、`CapsuleBatteryGeometryTest.kt`（test） | tint 原生语义、区域判定、电池尺寸与居中计算回归测试 |
| `CapsuleResidualPolicyTest.kt`（test） | 残留策略回归：仅直接父级 battery 裁剪需要处理、仅含 `ModernStatusBarView` 的层级可抑制、仅 `mobile`/`wifi`/`mobile_type` 目标槽位抑制且不触碰网速/时钟/普通 TextView/ImageView |
| `CapsuleTakeoverEngineTest.kt`（test） | 接管事务异常路径回归：测量反射失败、布局失败、激活失败后的原生子 View / 裁剪 / 图标隐藏状态 / 电池尺寸恢复，FAILED 后不再重试或请求布局，以及多宿主共享祖先裁剪的引用计数恢复 |
| `CapsuleActionFeedbackTest.kt`（test） | 官方磁贴反馈回归：初始状态未知不推断成功、稳定变化确认、状态振荡与无变化在硬截止时间结束、不可读状态不确认、连续操作令旧反馈令牌失效 |
| `CapsuleFallbackPolicyTest.kt`（test） | 系统 API 回退回归：`putInt`/写入返回 false 报告失败且不读取状态、写入抛异常报告失败并回调错误、成功写入等待两次稳定确认后才提示已开启/已关闭、未知初始状态/状态不可读/未变化/振荡均在截止时间以中性文案结束 |
| `CapsuleTileStateTest.kt`（test） | 活体磁贴状态与监听态读取回归：State getter/字段兼容、不可读/不可用/异常归一为未知；`isListening()` 与 `isDestroyed()` 正常/缺失/错误类型/参数不匹配/抛错及 null 的 fail-closed 判定 |

接线：`SystemUiLoad.initHook(CapsuleBarHook(), true)`（常驻安装，内部按偏好启停）。`StatusBarIconRuntime` 在 block list 过滤、`ignoredSlots` 记录/恢复、右侧组件遍历、电池组件处理处调用 `CapsuleBarCoordinator`，避免与已有状态栏图标自定义互相覆盖。

### App 侧

- `app/.../features/CapsuleOptions.kt`：`KEY_STATUS_BAR_CAPSULE`、`capsuleFeatureSpecs()`、`capsuleSpecs()`、`capsuleDefaultValue()`、`capsuleResetDefaults()`、`resetCapsuleDefaults()`、`ACTION_LABEL_RES`、依赖关系与单位/范围。
- `app/.../features/CapsuleActivity.kt`：分组页面、实时预览、取色对话框、恢复默认、重启入口；手势区接入磁贴选择器，预览视图禁用单击/长按动作标志。
- `app/.../features/CapsuleTilePicker.kt`：磁贴选择项摘要、手动输入解析、可视化选择器弹窗（广播请求/校验/超时/重试、搜索、复选列表、选中态）与手动输入高级弹窗。
- `FeaturesPage.kt`、`SystemUiActivity.kt`、`AppSubPage.kt`、`AndroidManifest.xml`：功能页注册、状态栏区域入口、搜索/子页路由与 Activity 声明。
- `res/values/strings.xml`、`res/values-en/strings.xml`：各 109 条 `capsule_*` 中英文文案（`capsule_scale_summary` 标记 `formatted="false"` 避免 AAPT 多占位符告警；中英文键完全一致）。

### 许可证与声明

- 上游许可证：MIT（`Copyright (c) 2026 MOUAJMD`），全文已加入 `LICENSES/MIT-CapsuleBar.txt`；`NOTICE.md` 与 `LicensePage.kt` 已补充来源与 commit `126828e`。
- 复用方式：按 MIT 要求保留版权与许可声明，在 `hook/.../capsule/` 各文件头标注上游来源、commit 与 HyperRefine 修改说明；非逐字复制，已按本模块架构重写为 Kotlin、接入统一偏好/UI 与 fail-closed 策略。
- 与 HyperRefine（AGPL-3.0）兼容：MIT 代码可并入并保留声明。

## 6. 兼容性与边界

1. **仅 HyperOS 4 已验证宿主**：`CapsuleBarSlots` 只接受四个精确宿主类名（HOME `MiuiPhoneStatusBarView`、KEYGUARD `MiuiKeyguardStatusBarView`、QS `ControlCenterStatusBarIcon`、QS_FAKE `ControlCenterFakeStatusIcons`），并沿 superclass 链识别子类。`CapsuleHostManager` 还要求宿主子树内能按资源 id `battery` 找到 `MiuiBatteryMeterView`、按 `statusIcons` 找到 `MiuiStatusIconContainer`，否则记录一次诊断并跳过该宿主，不创建会话、不修改原生视图。其他类名、`SHADE_CARRIER_GROUP` 等未验证位置一律 fail-closed。
2. **与状态栏图标自定义共存**：会话激活时，`CapsuleBarCoordinator` 在保留原生基线的前提下，把 `wifi` / `mobile` / `vpn` 与容器内实际发现的网络制式槽位并入 `IconManager.mBlockList` 和 `MiuiStatusIconContainer.ignoredSlots`；`StatusBarIconRuntime` 通过 `shouldHideSlotInGroup` / `isBatteryControlled` 跳过这些槽位与胶囊电池，其余图标自定义（网速、勿扰、静音、时钟、字体、间距等）继续在原容器内生效。胶囊是电池的真实子 View，原生电池根视图不做 `GONE`，因此不会因为电池占位变化挤压通知图标；通知图标数量仍由 `NotificationLimitPolicy` 同时校验 `mMaxIcons`、`mMaxStaticIcons`、`mInject.showNotificationIcons` 三份字段，避免宿主写回 1 后不再重放。`QS_FAKE` 与真实宿主同样建立会话，控制中心过渡层不再出现无胶囊或重复隐藏。被胶囊加入 `ignoredSlots` 的现代状态栏根（`ModernStatusBarView` 层级，如 `ModernStatusBarMobileView`）会被原生跳过测量/布局成 0×0 但仍保持 `VISIBLE`，其 `mobile_type` 的 `MobileTypeDrawable` 不检查 bounds 且祖先原生 `clipChildren=false`，会越界绘制出残留 5G；因此 `MiuiStatusIconContainer.onLayout` 之后只对已激活会话的目标槽位现代根强制 `GONE`（使原生 `applyToView` 的 gone 分支跳过整棵子树）并登记原可见性，`onViewRemoved` 清除原生移除动画临时副本。关闭胶囊、关闭对应场景、宿主 detached、回滚或运行时恢复时显式恢复现代根可见性（优先原生 `isIconVisible`，回退捕获值）、原生 `ignoredSlots`、block list 与电池子视图，不触碰 `MobileTypeHooks` 的独立开关；不做全局 TextView / ImageView / 信号容器隐藏。
3. **原生电池子 View 架构（无悬浮层、无固定偏移）**：
   - 四类宿主的胶囊都加入该宿主 `MiuiBatteryMeterView`，作为真实直接子 View 参与原生布局；位置、父级 alpha / scale / translation 和宿主转场动画由原生电池继承给胶囊。
   - 原生三个电池子 View（`mBatteryDigitalView`、`mBatteryChargingView`、`mBatteryPercentContainer`）在激活前先全部校验父级，随后保存 `LayoutParams` 并置为 `0×0`；胶囊以 `WRAP_CONTENT` 加入。上述归零参数与新增胶囊一律使用 `ViewGroup.MarginLayoutParams`，因为原生 `MiuiBatteryMeterView.onMeasure` 会调用 `measureChildWithMargins` 并强转 `MarginLayoutParams`，使用普通 `LayoutParams` 会抛出 `ClassCastException`。任一步失败时不改动原生状态。
   - 原生电池的 `onMeasure` / `onLayout` 为 final 且不调用 super，无法通过 View 自身布局；`CapsuleHostSession` 在 after-hook 中按未指定尺寸测量胶囊，并通过反射 `View.setMeasuredDimension` 把电池 measured 尺寸覆盖为「原生尺寸与胶囊+padding 的较大值」，再在 after-layout 中把胶囊居中放到电池内容区。
   - 取消裁剪范围收窄为仅直接父级 `battery`，且只有 `battery.clipChildren || battery.clipToPadding` 原生为 true 时才关闭并登记；不再沿祖先链关闭 `system_icons`、QS 中间容器或宿主的裁剪，避免原本依靠裁剪隐藏的零尺寸网络制式视图越界绘制。裁剪链仍由 `CapsuleClipChain` 按容器身份（`WeakHashMap`，值不反向强引用键）引用计数与回滚，保证充电动画等电池内绘制不被裁切且多宿主/回滚安全。
   - 缩放、水平/垂直偏移、填充、圆环间距仍由 `CircularStatusView` 内部绘制与 `translationX/Y` 表达，只影响胶囊自身，不作为宿主布局锚点；不再使用屏幕坐标、右侧屏幕钳制、动态 Spacer 或延迟刷新掩盖布局问题。
4. **电池与图标恢复**：胶囊不隐藏电池根视图，也不 Hook 原生电池显隐方法；停用或宿主 detached 时移除胶囊、恢复三个原生电池子 View 的原 `LayoutParams` 与裁剪链，电池继续由原生逻辑显示。激活初始化、`afterMeasure`（含反射 `setMeasuredDimension` 失败）或 `afterLayout` 抛出异常时，`CapsuleTakeoverEngine` 立即执行完整回滚：移除胶囊、恢复原生子 View `LayoutParams`、释放裁剪链、通知协调器恢复图标槽位与 `blockList` 基线、只请求一次电池重排，并将会话置为 FAILED，后续 measure/layout 回调直接返回，避免确定性异常导致布局循环；measure / layout / activation 失败日志使用独立标记，不会互相吞掉。tint 只在原生 `updateLightDarkTint` / `onDarkChanged` / `onLightDarkTintChanged` 回调后从宿主电池字段重新读取，颜色不变时不下发。
5. **快捷磁贴官方路径与选择器 IPC**：胶囊启用且任一手势为固定开关动作或 `qs_tile`（`CapsuleConfig.needsTileBridge`）时启用活体磁贴捕获；仅任一手势为 `qs_tile`（`CapsuleConfig.needsTilePicker`）时注册列表接收器。SystemUI 侧接收器以 `Context.RECEIVER_EXPORTED` 动态注册并只响应 `cn.ianzb.hyperrefine.action.CAPSULE_REQUEST_TILES`，校验发送方 UID 包名（不可用时回退显式 `source_package` extra）为 `cn.ianzb.hyperrefine`；回复使用 `setPackage("cn.ianzb.hyperrefine")` 的 `ACTION_TILES_RESULT`，内容为活体磁贴 + `Settings.Secure.sysui_qs_tiles` 兜底并按 Spec 去重、限制长度。App 选择器动态注册回复接收器并同样校验发送方为 `com.android.systemui`，1400ms 超时后提示可重试/手动输入，弹窗关闭即注销。取消快捷磁贴手势时仅注销接收器，仍有固定开关动作时保留磁贴缓存；不再需要任何活体磁贴时清空磁贴缓存；关闭总开关时注销接收器并清空全部记录。固定开关动作按官方 Spec 映射（移动数据→`cell`、省电→`batterysaver`、Wi-Fi→`wifi`、蓝牙→`bt`、手电筒→`flashlight`、自动旋转→`rotation`、勿扰→`quietmode`、飞行→`airplane`）：仅当磁贴 `isListening()` 为 true（生命周期处于 RESUMED）且未销毁时，才调用活体磁贴公共 `click`、回退 `handleClick`，按真实反射结果返回成功/失败；控制中心收起后磁贴停止监听、缓存状态陈旧，此时跳过官方点击并返回未触发，让固定动作回退直接系统 API，避免第二次点击仍按旧缓存计算同一目标而无效；`qs_tile` 仍直接匹配并调用活体磁贴 `click`/`handleClick`。固定动作官方点击成功后轮询活体磁贴 `state`：点击前状态已知且连续两次确认偏离才提示原有「移动数据已开启/已关闭」等实际结果；点击前状态未知、超时、状态振荡或不可读时使用「移动数据切换已触发」中性文案；连续手势会取消上一次反馈的轮询与待显示提示。固定动作未捕获对应磁贴、磁贴未监听/已销毁或调用失败时回退直接系统 API。SystemUI 侧仍在宿主创建磁贴时记录，需开启胶囊后至少展开一次控制中心捕获活体磁贴；`qs_tile` 匹配任一层出现多个候选时拒绝执行并提示重新选择，不执行输入注入。
6. **截屏**：仅使用 `ScreenshotHelper` 的公开/隐藏 API 路径；不注入 `KEYCODE_SYSRQ`。部分系统版本若 `ScreenshotHelper` 签名不匹配会提示失败，属于已知限制。
7. **手势权限与系统限制**：固定开关动作（移动数据、省电模式、Wi-Fi、蓝牙、手电筒、自动旋转、勿扰、飞行模式）与指定快捷磁贴优先调用控制中心活体磁贴的官方点击路径，但固定动作仅在目标磁贴处于 RESUMED 监听态且未销毁时走官方点击；未捕获对应磁贴、磁贴未监听（控制中心收起后缓存陈旧）/已销毁或调用失败时，固定开关动作回退直接系统服务 API（不可用时按实现回退 `Settings.Global/System` 或发送系统广播），写入操作统一校验返回值与异常（包括 `Settings.Global/System.putInt` 返回 false），失败直接提示失败而不误报成功；写入被接受后按与官方磁贴一致的状态确认机制轮询真实系统状态，连续两次稳定确认才提示已开启/已关闭，初始状态未知、读取不可用、状态未变/振荡或 900ms 超时使用「切换已触发」中性文案。回退路径中手电筒仅以官方 `CameraManager.TorchCallback` 回调作为真实状态来源（不再依赖不存在的公开 `getTorchMode` 反射），先解析目标相机，仅在回调注册真正成功后标记已注册、失败允许下次重试；首次回调尚未送达时缓存首次切换请求并在有界超时（800ms）内等待，回调到达后按真实状态切换，超时或 unavailable 取消等待并提示失败，不猜测状态；仅接受当前目标相机的状态回调，unavailable 清除为未知；勿扰模式使用官方 `NotificationManager.INTERRUPTION_FILTER_*` 常量，状态为 `INTERRUPTION_FILTER_UNKNOWN`（0）时直接返回失败而不调用 `setInterruptionFilter`。响铃模式、锁屏、截屏、展开面板使用直接系统路径（响铃模式写入后读回核对，不一致使用中性文案）；受系统权限/厂商策略限制时 Toast 提示失败，不崩溃。
8. **性能与资源**：状态由系统广播/回调驱动，无定时轮询；偏好变更 80ms 防抖合并；`CircularStatusView` 自绘，未重复创建 Drawable；宿主、电池与会话均使用 `WeakHashMap`，宿主 detached 即销毁会话。布局完全由电池 after-measure / after-layout 驱动，不再注册全局布局监听、屏幕定位回调或右边缘钳制 Runnable；tint 字段值不变时不下发。关闭总开关时移除胶囊、恢复原生子视图与裁剪链、注销磁贴列表接收器并清空磁贴捕获。`CapsuleTileBridge` 通过 `CapsuleConfig.needsTileBridge` 门控，胶囊关闭或两个手势都不需要活体磁贴时 `recordTile` 在入口直接返回（零反射、零弱引用分配）；选择器广播接收器另由 `CapsuleConfig.needsTilePicker` 门控；`CapsuleTileCapture` 按对象身份去重，`getState` / `refreshState` 等高频回调不重复反射读取 Spec 也不新建 `WeakReference`，仅新磁贴或 `setTileSpec` 刷新规格时读取；`mainHandler` 延迟初始化便于纯 JVM 测试。触感方面：未配置单击/长按动作时不处理事件也不震动；长按期间抑制 `super.performLongClick()` 内部的系统 `performHapticFeedback`，有动作且触感开启时由视图统一触发一次，关闭触感不震动。
9. **未知环境**：四个宿主、`MiuiBatteryMeterView` 的三个原生子字段、`updateLightDarkTint` 的 6 参签名与 `onMeasure` / `onLayout` 的 final 行为均来自设备 `device-MiuiSystemUI.apk`（versionName `17.03.260226.r`）的反编译核对；`ModernStatusBarMobileView` 的 binder、`MiuiStatusIconContainer` 的 `ignoredSlots` / `onLayout` / `onViewRemoved` 临时视图路径、`MobileTypeDrawable.draw` 不检查 bounds 与 `MiuiStatusBarFolmeViewState.applyToView` 的 `gone` 分支来自同版本反编译核对。手机与平板共用同一 SystemUI 包名，但横屏 QS 与过渡层仍需实机确认。折叠屏、主题切换、SystemUI 重建、多用户、控制中心完全展开时的动画同步尚未真机验证。

## 7. 验证状态

### 已实际执行（本地，2026-12-19：胶囊官方磁贴监听态回退修复后的最新结果）


- Debug APK 构建通过（`./gradlew assembleDebug --offline --console=plain`）。
- `:hook:testDebugUnitTest`：47 个测试类、432 个用例全部通过；胶囊定向 17 个测试类、100 个用例全部通过（`CapsuleBarSlotsTest` 覆盖官方动作 Spec 映射与磁贴桥/选择器门控谓词测试，`CapsuleConfigReaderTest` 覆盖默认无动作、`needsTileBridge` / `needsTilePicker` 分离，`CapsuleBarMathTest` 覆盖按实际元素宽度收紧间距/防裁切与字形墨迹垂直居中测试，`CapsuleBarKeysTest` 覆盖默认无动作、间距默认 0、clamp 与 −2 dp 渲染偏移等价：`CapsuleBarKeysTest` 6、`CapsuleBarMathTest` 11、`CapsuleBarSlotsTest` 15、`CapsuleBatteryGeometryTest` 3、`CapsuleColorUtilsTest` 7、`CapsuleConfigReaderTest` 5、`CapsuleHapticsTest` 3、`CapsuleHookContractTest` 1、`CapsuleResidualPolicyTest` 3、`CapsuleTakeoverEngineTest` 5、`CapsuleTileCaptureTest` 6、`CapsuleTileInvokerTest` 7、`CapsuleTileStateTest` 4、`CapsuleActionFeedbackTest` 6、`CapsuleFallbackPolicyTest` 6、`CapsuleGesturePolicyTest` 7、`CapsuleTintTest` 5）。其余新增回归：`ColumnNodeCacheTest` 4（同数量子视图替换、嵌套布局变化失效与弱引用回收）、`BoundedLayoutWaiterTest` 5（去重、重试上限、取消与异常预算）、`VolumeContextStackTest` 3（嵌套上下文与异常恢复）。
- `:app:testDebugUnitTest`：7 个测试类、55 个用例全部通过（其中 `HomeNativeConfigMirrorTest` 29、`CapsuleOptionsTest` 9、`CapsuleTilePickerTest` 4）。
- 通知图标数量回归：`NotificationLimitPolicyTest` 3 个、`NotificationCompatibilityTest` 9 个全部通过，验证三字段同时校验与原生基线捕获。
- JDK 25 全量复测通过。Hook 432 项、App 55 项，共 487 项，无失败、错误或跳过；Rust `cargo test --lib --offline` 42 项通过且 `cargo check --lib --offline` 通过。`CapsuleGesturePolicyTest` 使用 Android 官方 `INTERRUPTION_FILTER_*` 常量覆盖勿扰未知状态，并覆盖手电筒首次回调前请求等待、重复请求合并、目标相机隔离与注册失败重试。本轮修复控制中心收起状态下官方磁贴缓存陈旧导致第二次点击无效：`CapsuleTileState.isListening` 通过 `isListening()`/`isDestroyed()` 判定磁贴是否处于 RESUMED 监听态（缺失/异常 fail-closed），`CapsuleTileBridge.invokeOfficialAction` 仅对监听中且未销毁的磁贴走官方点击，否则返回未触发并走既有直接系统 API 回退；新增 `CapsuleTileStateTest` 两组监听态/销毁态/缺失/错误类型/抛错回归。本轮未改动原生代码；Debug APK 构建打包后本地与 APK 内 `libnativehook.so` SHA-256 一致：`eb4bebf25eed3e492ceaf4b29c284b4079fc1e2b532831ba3617bcd2c03e415f`。
- 只读核对：反编译设备 `device-MiuiSystemUI.apk` 核对四类宿主的 `battery` / `statusIcons` 资源 id、`MiuiBatteryMeterView` 的 `mBatteryDigitalView` / `mBatteryChargingView` / `mBatteryPercentContainer` 字段、`onMeasure` / `onLayout` final 行为、`updateLightDarkTint` 6 参签名、`mUseTint` / `mTintAreas` / `mDarkIntensity` / `mTintColor` / `mLightColor` / `mDarkColor` 字段，以及 `ControlCenterFakeStatusIcons` 过渡宿主；补充核对 `QSTile` / `QSTileImpl` 的 `click(Expandable)` / `handleClick` 官方点击链路、`MiuiQSHostAdapter.getTiles`、设备 `sysui_qs_tiles` 配置与 `MiuiCellularTile` / `MiuiWifiTile` / `MiuiBluetoothTile` / `MiuiFlashlightTile` / `MiuiAirplaneModeTile` / `MiuiRotationLockTile` / `QuietModeTile` / `PowerSaverTile` 的点击行为及官方 Spec 映射；本轮补充核对 `QSTileImpl.isListening()`（`mLifecycle.state.isAtLeast(RESUMED)`）、`isDestroyed()`、`handleSetListeningInternal` 在首个监听器加入/最后一个监听器移除后异步切换生命周期，以及 `MiuiFlashlightTile.handleClick` 将旧状态传给 `refreshState`、`FlashlightTileWithLevel` 仅在 RESUMED 收集 `dataInteractor.tileData()`，确认控制中心收起后磁贴缓存陈旧是再次点击无效的根因。其余布局证据详见 `reverse_report/t02_evidence.md` §7、§8、§10。
- 历史真机安装与只读核对（平板 `b6af3237`）：上一轮 Debug APK `lastUpdateTime=2026-12-19 20:59:04`，SystemUI 于 `20:59:07` 重载。本轮修复后 Debug APK 于 `2026-12-19 21:19:50` 安装成功；只读检查显示 SystemUI 仍为 `20:59:08` 启动的旧进程、尚未重载，修复效果需重启系统界面后在设备上人工验证（收起控制中心连续点击手电筒等固定开关动作）。
- 本轮未用 UI 自动化操作屏幕；`git diff --check` 通过。间距偏移与 Wi‑Fi 圆点位置已经设备人工确认，胶囊颜色选择对话框三按钮排版、自然 Toast 文案以及本轮连续点击修复仍需在设备上人工点按确认。

### DexKit 2.3.0 测试兼容性

- DexKit 2.3.0 为 `MethodData` 和 `FieldData` 的私有构造器新增了 `accessFlags`，导致沿用旧签名的 6 项测试失败。
- 测试夹具现按实际构造器参数创建对象，并校验转换结果。`InstallerAdapterMaterializationTest` 原有 7 项和新增的 1 项回归测试均通过。生产代码未改动。

### 手机验收与回归清单

2026-12-17，用户在 REDMI K90 Pro Max 上反馈功能正常。此前复现的普通状态栏独立 5G 和控制中心网速重叠已通过用户复测。以下为后续版本的回归清单。

1. HOME 状态栏胶囊位置正确、不遮挡网速/勿扰/静音；随电池 parent 的动画/透明度一致。
2. KEYGUARD 胶囊位置正确、无重叠，滑动解锁时与原生电池同步移动。
3. 深/浅色背景下胶囊颜色跟随原生图标 tint 变化。
4. Wi‑Fi 连接时普通状态栏不再出现独立 5G；logcat 出现 `CapsuleBar session clip scope ...: none`（或 `battery only`）与 `suppressed modern root slot=mobile|wifi ...`。
5. HOME 独立的 5G / 移动制式图标被隐藏，不出现于胶囊之外；下拉控制中心过渡层/顶栏/锁屏按场景独立生效。
6. 下拉控制中心过渡层与 QS 顶栏均出现胶囊。
7. 控制中心完全展开时胶囊不覆盖原生控件。
8. 控制中心原生移动图标被隐藏且无空槽位。
9. 胶囊动画、透明度与同排原生图标一致。
10. 关闭胶囊后 logcat 出现 `restored modern root ... reason=session-inactive` 与 `restored native ignoredSlots ...`，原生网络图标、用户原有独立网络类型隐藏设置与双排信号/网速均完整恢复；胶囊内部蜂窝代际仍按本身逻辑正常显示。
11. 展开一次控制中心后，单击/长按胶囊触发移动数据、省电模式等开关时，控制中心对应图标状态同步变化；未捕获磁贴时回退系统服务仍可切换。

折叠屏、多用户及其他系统版本仍需单独验证。
