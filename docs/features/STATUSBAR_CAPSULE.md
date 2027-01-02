# 状态栏胶囊（CapsuleBar）

入口：**系统界面 → 状态栏 → 图标与布局 → 状态栏胶囊**（功能页搜索 `状态栏胶囊` / `胶囊` 通过 `KEY_STATUS_BAR_CAPSULE` 直达）。目标进程 `com.android.systemui`。首次开启总开关后需重启系统界面（页面右上角沿用现有 `QuickActionsAction` 重启系统界面入口）；总开关开启后，其余外观、颜色、场景、手势与反馈项由跨进程偏好 80ms 防抖即时刷新，不需要再次重启。关闭总开关即移除胶囊并恢复原生电池子视图、图标槽位与被胶囊折叠的视图；被胶囊纳入显示项的已选原生状态栏图标会自动隐藏，其余图标仍由状态栏图标显示设置控制。

胶囊不是独立悬浮层：它是原生 `MiuiBatteryMeterView` 的真实直接子 View，由原生电池的 after-measure / after-layout 驱动尺寸与位置，并继承父级的 alpha、scale、translation 与转场动画。控制中心插件顶栏另以独立宿主会话把胶囊挂载到顶栏容器中。

## 1. 需求理解

1. 将上游 [MOUAJMD/CapsuleBar](https://github.com/MOUAJMD/CapsuleBar)（v9.0，commit `7b8a0b8f779f585f10773902127f5c60f2e1ed93`，MIT）的状态栏聚合胶囊移植为 HyperRefine 自有功能，按 HyperRefine 的配置、页面、搜索、备份恢复、作用域与生效状态机制重新接线，并包含上游 v7.2、v8.0、v8.1 与 PR #13 配置恢复修复。
2. 在状态栏自定义区域提供独立入口：总开关、分组子项、实时效果预览与恢复默认；保留上游的精细控制能力，不简化成固定预设。
3. 运行逻辑常驻注册在 `SystemUiLoad`，按偏好实时挂载/卸载；不新增悬浮窗、输入注入、常驻服务或独立 `SharedPreferences`。胶囊启用且任一手势需要活体磁贴（固定开关官方路径或配置为快捷磁贴）时缓存活体磁贴；仅在任一手势配置为快捷磁贴时注册包名限定的磁贴列表请求/回复广播（发送方 UID/包名校验）供 App 可视化选择器使用；取消快捷磁贴手势时注销接收器，不需要任何活体磁贴时清理磁贴缓存，关闭胶囊后全部清理；不复用或重复 Hook 现有状态栏功能。
4. 与现有状态栏图标自定义（时钟、网速、电池/信号/图标隐藏、间距布局）共用同一宿主视图；胶囊作为原生电池的真实子 View 显示，并按当前样式已纳入的槽位自动折叠对应原生状态栏图标（信号 / VPN / 无 SIM 等固定槽位随胶囊启用隐藏，其余可选槽位按胶囊显示项或圆环中心项隐藏），同时在控制中心插件顶栏容器内折叠被接管的电池与已选槽位视图。关闭或停用对应宿主时恢复原生电池子视图、图标槽位、折叠视图与图标偏移，且不覆盖 `StatusBarIconRuntime` 的其他改动。
5. 严格区分纯 JVM 已验证内容与需真机验证的系统行为；对 HyperOS 4 的混淆/实现差异采用“四个已反编译验证的宿主精确接线 + 控制中心插件顶栏运行期探测 + 其余宿主 fail-closed 不接管”的策略。

## 2. 上游功能对照清单

| 分类 | 上游 CapsuleBar 能力 | 本模块实现 | 结论与说明 |
|---|---|---|---|
| 视觉形态 | 经典胶囊 / 开放圆环 / 完整正圆；电池百分比、电量数字随背景反色、充电动画、低电外框、省电模式强调色、VPN 着色、填充层、自适应宽度、分隔点 | `CircularStatusView.java`（MIT 适配移植）自绘两种样式与全部状态元素；`CapsuleBarMath` 负责信号点阵/网络制式与几何换算 | **完整支持**。关闭“强调色”模式时退回状态栏 tint；自适应宽度默认开启；经典胶囊保留本地视觉细节：电量数字按新版规则随位数取 0.39 / 0.42 倍高度并按字形墨迹居中、双项按图标与数字实际宽度计算最小间距、Wi‑Fi 圆点上移、颜色与资源 id 缓存避免逐帧解析 |
| 显示项与槽位 | 13 种显示项：Wi-Fi/移动数据、电量数字、蓝牙连接、NFC、功耗/充电功率、响铃模式、闹钟、定位、勿扰、移动热点、电池温度、飞行模式、上下行网速；可勾选、排序、设置最大项数（2–8） | `CAPSULE_ITEMS`（有序逗号串）+ `CAPSULE_MAX_ITEMS`；App 端多选与顺序调整对话框；`visibleCapsuleItems` 解析与归一化；圆环中心项独立下拉（13 项 + 不显示） | **完整支持**。最少保留 2 项；未配置项不足 2 项时补齐网络与电量 |
| 信号与网络 | 单卡单行、双卡双行（SIM1 上 / SIM2 下）、仅显示上网卡信号、无卡保留暗点、无卡底部电量；5G 5 点、4G 及其他 4 点；Wi-Fi 亮/暗、流量双箭头、Wi-Fi 图标与信号点阵显示开关、Wi-Fi 与移动数据槽位选择 | `CapsuleBarMath.resolveActiveCellularGen`、`litDotCount`、`resolveNetGen`；`CapsuleState` 读取 Telephony/Wi-Fi/Connectivity 回调与广播，`CapsuleNetworkTracker` 按 Network 分别维护 Wi-Fi 与蜂窝在线集合及 Wi-Fi 信号等级 | **完整支持**。无 SIM 时保留暗点；当前数据卡取自系统 data slot |
| 蜂窝显示 | 信号点阵样式 `icon` / 制式文字 `gen` | `statusbar_capsule_cell_display` 下拉 | **完整支持** |
| 布局与排版 | 整体缩放 60%–150%；水平/垂直偏移；内部间距；内部图标与文字大小 70%–130%；图标大小单独调整；字体粗细 400–900；左侧图标水平位置；填充开关/颜色/透明度 0–100 | `SCALE`、`CONTENT_SCALE_PCT`、`ICON_SCALE_PCT`、`FONT_WEIGHT`、`OFFSET_X`、`OFFSET_Y`、`INNER_GAP`、`LEFT_ICON_OFFSET`、`FILL_ENABLED`、`FILL_COLOR`、`FILL_ALPHA` | **完整支持**。X 范围为 `-24..24` dp；Y `-12..12` dp；内部间距设置值 `-12..8` dp，渲染统一偏移 −2 dp；左侧图标水平位置 `-6..6` dp，渲染统一偏移 −2 dp（设置值 0 对应向左 2 dp），只平移胶囊外侧左侧的状态栏图标容器（`MiuiStatusIconContainer`）；胶囊水平偏移正值把胶囊右缘限制在宿主右边界内且不移动左侧图标组，负值同步左移外侧左侧图标组保持间距 |
| 圆环扩展 | 开放圆环 / 完整正圆；充电闪电图标与顶部/左侧/右侧位置；环外信息（功率+温度、电量+功率、仅功率、仅温度）与左/右侧位置；环外信息按实时功率与电池温度显示 | `RING_SHAPE_MODE`、`RING_CENTER_ITEM`、`RING_CHARGE_LIGHTNING`、`RING_BOLT_POS`、`RING_OUTER_INFO`、`RING_OUTER_SIDE`；`CapsuleState` 提供功率与温度快照 | **完整支持**。圆环设置分区在非圆环样式下禁用；闪电依赖圆环样式，位置与环外位置按上游规则互斥/灰显 |
| 颜色 | 配色模式 莫奈 `monet` / Pixel 原生取色 `pixel_monet` / 自定义 `custom` / 关闭强调色 `off`；自定义充电、快充、低电量、省电模式、VPN 五色；快充功率 >10W 使用快充色 | `COLOR_MODE`、`CUSTOM_*_COLOR`；取色对话框支持十六进制、10 个预设与 HSV 滑条 | **完整支持**。莫奈取色读取 `system_accent1_*` 资源；Pixel 原生取色按上游模板规则取色；关闭强调色时退回状态栏 tint |
| 动效与保护 | 充电波浪进度条（圆环为流光）；防烧屏轨道微移；双电芯功率 ×2；下拉连贯过渡动画 | `CHARGING_WAVY_PROGRESS`、`ANTI_BURN_IN`（默认开启）、`DUAL_CELL_BATTERY`、`SHADE_GLIDE_ANIM`；分别接入视图渲染、功率校正与 `CapsuleShadeGlide` | **完整支持**。下拉连贯过渡不依赖面板展开 Hook：仅在桌面与控制中心胶囊同时存在时，按两侧宿主父链透明度在过渡窗口内交叉消隐，最长约 1.8 秒，窗口结束后以低频检查两侧可见性并在面板收起、宿主卸载或关闭开关时恢复；默认关闭，需真机验证 |
| 显示场景 | 首页状态栏常驻；锁屏状态栏独立开关；通知栏/控制中心顶栏独立开关；控制中心插件顶栏独立胶囊 | `SHOW_LOCKSCREEN`、`SHOW_QS_HEADER`；按 HOME / KEYGUARD / QS / QS_FAKE 四个原生宿主建立 `CapsuleHostSession`；`CapsulePluginHeaderSession` 单独挂载到控制中心插件顶栏容器 | **完整支持**。原生宿主结构校验失败时跳过该宿主，不隐藏原生电池与图标；插件顶栏探测失败时不挂载并保持宿主原样 |
| 原生图标协调 | 胶囊已显示的槽位自动折叠原生状态栏图标；插件顶栏内电池、信号、Wi-Fi 与已选槽位折叠 | `CapsuleSlotPolicy` 纯规则 + `CapsuleSlotIconManager` 视图级隐藏/恢复；`CapsuleBarCoordinator` 与 `MiuiStatusIconContainer.onViewAdded` 同步；插件顶栏 `prepareContainer` 折叠 | **完整支持**。只处理被胶囊覆盖的槽位：信号/VPN/无 SIM 固定隐藏；可选槽位仅在成为胶囊显示项或圆环中心项时隐藏；通知图标排除；隐藏时保存 visibility/padding/尺寸/margin/drawable，关闭、切换样式或卸载时完整恢复 |
| 手势动作 | 单击、双击与长按分别绑定 17 种动作：无动作、移动数据、省电模式、Wi-Fi、蓝牙、定位、手电筒、自动旋转、勿扰、响铃/震动/静音、飞行模式、锁屏、截屏、媒体播放/暂停、展开通知栏、展开快捷设置面板、指定快捷磁贴 | `CapsuleBarRuntime` 负责 300ms 双击判定窗口（配置双击时首次单击延迟执行，长按取消待定单击）；`CapsuleGestureExecutor` 映射 17 种动作；8 个固定开关动作与 `qs_tile` 优先经 `CapsuleTileBridge` 官方活体磁贴路径；定位仅调用 `LocationManager.setLocationEnabledForUser` 并回退 `Settings.Secure.LOCATION_MODE`；媒体控制仅调用 `AudioManager.dispatchMediaKeyEvent(KEYCODE_MEDIA_PLAY_PAUSE)`，无输入注入 | **完整支持（受限路径）**：截屏仅调用 `ScreenshotHelper`，不提供输入注入兜底；定位/媒体控制依赖系统权限与厂商策略，失败时提示失败，不崩溃 |
| 快捷磁贴选择 | 设置页通过广播 IPC 向 SystemUI 请求实时磁贴列表，弹窗选择或手填 Spec/类名；运行期点击活体磁贴 | 胶囊启用且任一手势需要活体磁贴时，SystemUI 侧弱引用捕获活体磁贴；仅在配置快捷磁贴手势时注册包名限定的请求/回复广播：合并活体磁贴与 `sysui_qs_tiles` 兜底列表回复 App。App 选择器用 Miuix 列表展示、搜索（名称/Spec/类名）与选中态，支持刷新、超时提示与手动输入高级选项；`CapsuleTileBridge.matchTile` 精确 Spec → 忽略大小写精确 Spec/名称/类名 → 子串模糊，任一层多候选返回歧义并拒绝执行；反射点击成功仅提示「已触发磁贴」，不承诺最终切换状态 | **完整支持**。选择前需先下拉一次控制中心捕获活体磁贴；`TAP_TILE_LABEL` / `DOUBLE_TAP_TILE_LABEL` / `LONG_PRESS_TILE_LABEL` 为隐藏兼容键，Spec 为空时回退 |
| 重启 SystemUI | 设置页右上角通过 `su` 执行命令重启 SystemUI | 沿用 HyperRefine 现有顶栏 `QuickActionsAction(listOf(CapsuleBarKeys.TARGET))` 重启系统界面入口 | **完整支持**：不引入 root 命令或额外的进程管理逻辑 |
| 设置页与预览 | 上游为原生 View 设置页，无实时效果预览 | Miuix Compose 二级页，按开启胶囊/实时预览/胶囊样式/尺寸与位置/圆环设置/动效与保护/颜色与状态/显示场景/手势操作/操作反馈分组；6 个预览场景（日常、移动数据、充电、低电、省电、VPN）+ 深浅背景切换；预览禁用实际手势与水平偏移 | **完整支持并增强**。预览直接使用真实 `CircularStatusView`，读取 `ConfigState` 实时刷新 |
| 恢复默认 | 重置全部配置 | 恢复默认写入 `CapsuleBarKeys.ALL` 的默认值，不改变总开关、不影响其他功能；隐藏兼容键重置为空字符串 | **完整支持** |
| 多 ROM 派系 | HyperOS/MIUI、ColorOS/OxygenOS、AOSP Compose、AOSP View、OriginOS 多派系自动探测与各自适配 | 仅 HyperOS 4 的 `com.android.systemui`（项目范围）；类名/字段/方法缺失时跳过对应 Hook 且不隐藏原生视图 | **仅支持 HyperOS 4**：非 HyperOS 4 系统不启用胶囊接管 |
| 总开关 | 上游无总开关（LSPosed 启用即生效） | `statusbar_capsule_enabled` 总开关，默认关闭；关闭时移除胶囊、停用全部宿主与插件会话、解除状态监听、清除磁贴捕获、恢复原生电池子视图、全部隐藏槽位、折叠视图与图标偏移 | **完整支持** |
| 状态刷新 | 电池、省电、Wi-Fi/移动网络、SIM、蓝牙、NFC、响铃模式、闹钟、定位、勿扰、热点、飞行模式广播与网络回调；实时功率/网速/温度遥测 | `CapsuleState` 使用 `BroadcastReceiver`、`ConnectivityManager.NetworkCallback`、`TelephonyCallback`、`SubscriptionManager` 与 `LocationManager` 事件驱动，并以 1.5s 轻量遥测刷新充电功率、电池温度与实时上下行网速；偏好监听 80ms 防抖；弱引用持有根视图 | **完整支持**。关闭后解除全部监听与轮询回调，避免泄漏 |

## 3. 配置模型

全部使用扁平偏好键，前缀 `statusbar_capsule_`，App 侧 `OptionSpec.key` 与 Hook 侧 `CapsuleBarKeys` / `CapsuleConfigReader` 完全一致。`CapsuleBarKeys.ALL` 共 51 项，其中 UI 可见 48 项 + 隐藏兼容 3 项；另加总开关 `ENABLED`，共持久化 52 键，页面/搜索可见 49 项。

| 键（省略前缀 `statusbar_capsule_`） | 类型 | 默认 | 范围 / 取值 | 页面分组与说明 |
|---|---|---|---|---|
| `enabled` | Boolean | false | — | 开启胶囊：总开关；首次开启需重启系统界面 |
| `style` | String | `capsule` | `capsule` 经典胶囊 / `ring` 开放圆环 | 胶囊样式 |
| `scale` | Int | 100 | 60..150（%） | 尺寸与位置：整体缩放 |
| `content_scale_pct` | Int | 100 | 70..130（%） | 尺寸与位置：内部图标与文字大小；依赖 `style=capsule` |
| `icon_scale_pct` | Int | 100 | 70..130（%） | 尺寸与位置：内部图标大小；依赖 `style=capsule` |
| `font_weight` | Int | 700 | 400..900（步进 100） | 尺寸与位置：文字与图标粗细；依赖 `style=capsule` |
| `offset_x` | Int | 0 | -24..24（dp） | 尺寸与位置：水平偏移 |
| `offset_y` | Int | 0 | -12..12（dp） | 尺寸与位置：垂直偏移 |
| `inner_gap` | Int | 0 | -12..8（dp） | 尺寸与位置：电量与网络图标间距；渲染时统一偏移 −2 dp；依赖 `style=capsule` |
| `left_icon_offset` | Int | 0 | -6..6（dp） | 尺寸与位置：胶囊左侧图标水平位置；渲染时统一偏移 −2 dp（设置值 0 对应向左 2 dp） |
| `cell_display` | String | `icon` | `icon` 信号点阵 / `gen` 制式文字 | 胶囊样式：蜂窝网络显示 |
| `adaptive_width` | Boolean | true | — | 胶囊样式：胶囊长度自适应；依赖 `style=capsule` |
| `items` | String | `net,battery` | 13 种槽位有序逗号串 | 胶囊样式：胶囊显示项目（2–8 项，可调整顺序）；依赖 `style=capsule` |
| `max_items` | Int | 5 | 2..8 | 胶囊样式：胶囊最大显示上限；依赖 `style=capsule` |
| `separator_dot` | Boolean | false | — | 胶囊样式：项目间分隔点；依赖 `style=capsule` |
| `ring_center_item` | String | `net` | 13 种槽位 + `none` | 圆环设置：圆环模式中心内容；依赖 `style=ring` |
| `ring_shape_mode` | String | `open` | `open` 开放圆环 / `round` 完整正圆 | 圆环设置：圆环造型；依赖 `style=ring` |
| `ring_charge_lightning` | Boolean | false | — | 圆环设置：圆环充电闪电图标；依赖 `style=ring` |
| `ring_bolt_pos` | String | `top` | `top` 顶部 / `left` 左侧 / `right` 右侧 | 圆环设置：闪电图标位置；依赖 `ring_charge_lightning=true` |
| `ring_outer_info` | String | `none` | `none` / `power_temp` / `batt_power` / `power` / `temp` | 圆环设置：圆环外侧扩展信息；依赖 `style=ring` |
| `ring_outer_side` | String | `left` | `left` 左侧 / `right` 右侧 | 圆环设置：环外信息位置；依赖 `ring_outer_info≠none` |
| `show_wifi_icon` | Boolean | true | — | 胶囊样式：显示 Wi-Fi 图标 |
| `show_signal_dots` | Boolean | true | — | 胶囊样式：显示信号点阵 |
| `single_data_sim` | Boolean | false | — | 胶囊样式：仅显示上网卡信号 |
| `no_sim_bottom_battery` | Boolean | false | — | 胶囊样式：无卡时底部显示电量 |
| `anti_burn_in` | Boolean | true | — | 动效与保护：防烧屏（轨道微移） |
| `charging_wavy_progress` | Boolean | false | — | 动效与保护：充电波浪进度条（圆环为流光） |
| `dual_cell_battery` | Boolean | false | — | 动效与保护：双电芯功率翻倍（×2） |
| `shade_glide_anim` | Boolean | false | — | 动效与保护：下拉连贯过渡动画 |
| `fill_enabled` | Boolean | false | — | 胶囊样式：胶囊内部填充 |
| `fill_color` | String | `#55000000` | 6/8 位十六进制 | 胶囊样式：填充色；依赖 `fill_enabled` |
| `fill_alpha` | Int | 30 | 0..100（%） | 胶囊样式：填充透明度；依赖 `fill_enabled` |
| `color_mode` | String | `custom` | `monet` 莫奈 / `pixel_monet` Pixel 原生取色 / `custom` 自定义 / `off` 关闭强调色 | 颜色与状态 |
| `custom_charge_color` | String | `#4ADE80` | 6/8 位十六进制 | 颜色与状态：充电强调色；依赖 `color_mode=custom` |
| `custom_fast_charge_color` | String | `#4ADE80` | 6/8 位十六进制 | 颜色与状态：快充强调色（功率 >10W）；依赖 `color_mode=custom` |
| `custom_low_batt_color` | String | `#FF897D` | 6/8 位十六进制 | 颜色与状态：低电量强调色；依赖 `color_mode=custom` |
| `custom_power_save_color` | String | `#FDD663` | 6/8 位十六进制 | 颜色与状态：省电模式强调色；依赖 `color_mode=custom` |
| `custom_vpn_color` | String | `#4285F4` | 6/8 位十六进制 | 颜色与状态：VPN 强调色；依赖 `color_mode=custom` |
| `show_lockscreen` | Boolean | true | — | 显示场景：锁屏状态栏 |
| `show_qs_header` | Boolean | true | — | 显示场景：通知栏 / 控制中心顶栏（含插件顶栏） |
| `tap_action` | String | `none` | 17 个动作值之一 | 手势操作：单击动作 |
| `tap_tile_spec` | String | `""` | 任意文本 | 手势操作：单击目标快捷磁贴；依赖 `tap_action=qs_tile` |
| `tap_tile_label` | String | `""` | 隐藏兼容键 | 单击磁贴 Spec 为空时的回退匹配值；页面不显示，重置时清空 |
| `double_tap_action` | String | `none` | 17 个动作值之一 | 手势操作：双击动作 |
| `double_tap_tile_spec` | String | `""` | 任意文本 | 手势操作：双击目标快捷磁贴；依赖 `double_tap_action=qs_tile` |
| `double_tap_tile_label` | String | `""` | 隐藏兼容键 | 双击磁贴 Spec 为空时的回退匹配值；页面不显示，重置时清空 |
| `long_press_action` | String | `none` | 17 个动作值之一 | 手势操作：长按动作 |
| `long_press_tile_spec` | String | `""` | 任意文本 | 手势操作：长按目标快捷磁贴；依赖 `long_press_action=qs_tile` |
| `long_press_tile_label` | String | `""` | 隐藏兼容键 | 长按磁贴 Spec 为空时的回退匹配值；页面不显示，重置时清空 |
| `haptic_enabled` | Boolean | true | — | 操作反馈：触感反馈 |
| `toast_enabled` | Boolean | true | — | 操作反馈：操作提示 Toast |
| `low_batt_threshold` | Int | 20 | 0..50（%，0 关闭） | 颜色与状态：低电外框阈值；电量 ≤ 阈值且未充电时使用低电强调色 |

动作值：`none`、`mobile_data`、`power_save`、`wifi`、`bluetooth`、`location`、`flashlight`、`auto_rotate`、`dnd`、`ringer_mode`、`airplane`、`lock_screen`、`screenshot`、`media_play_pause`、`expand_notif`、`expand_qs`、`qs_tile`。

非法枚举回退默认值；数值读取按声明范围 clamp；字体粗细按 100 步进归一；颜色解析失败回退默认色；显示项非法或不足 2 项时补齐 `net,battery`；Hook 侧配置读取失败或总开关关闭时按关闭处理。

## 4. UI 页面结构

页面实现位于 `CapsuleActivity.kt`，入口为 `KEY_STATUS_BAR_CAPSULE = "feature_statusbar_capsule"`（`OptionType.ARROW`，标题 `状态栏胶囊`）。

1. **开启胶囊**：总开关卡片。
2. **实时预览**：直接渲染真实 `CircularStatusView`，读取当前 `ConfigState`；提供 6 个场景（日常、移动数据、充电、低电、省电、VPN）与深/浅背景切换；关闭总开关时显示关闭提示；预览禁用实际手势与水平偏移，并补充蓝牙、充电功率、电池温度、实时网速等覆盖显示项的示例状态。
3. **胶囊样式**：样式、蜂窝显示、自适应宽度、显示项目、最大显示上限、分隔点、Wi-Fi 图标、信号点阵、仅显示上网卡信号、无卡底部电量、内部填充开关/颜色/透明度。
4. **尺寸与位置**：缩放、内部图标与文字大小、内部图标大小、文字与图标粗细、X/Y 偏移、内部间距、左侧图标水平位置。
5. **圆环设置**：圆环中心内容、圆环造型、充电闪电图标与位置、环外扩展信息与位置。
6. **动效与保护**：防烧屏、充电波浪进度条、双电芯功率翻倍、下拉连贯过渡动画。
7. **颜色与状态**：配色模式、五个自定义强调色、低电外框阈值。颜色项复用统一的取色对话框（十六进制输入、预设色板、HSV 滑条、恢复默认）；非自定义模式下相关项灰显禁用。
8. **显示场景**：锁屏状态栏、通知栏/控制中心顶栏开关。
9. **手势操作**：单击、双击、长按动作及各自目标磁贴选择器；仅选择 `qs_tile` 时显示对应磁贴选择项。点击选择项打开可视化选择器弹窗（搜索框、加载/空/超时/无匹配提示、Miuix 复选列表与选中态、重试、手动输入高级选项）；弹窗通过动态注册的广播接收器向 SystemUI 请求磁贴列表并校验发送方 UID/包名，注销时释放接收器。
10. **操作反馈**：触感反馈、操作提示 Toast。
11. **显示项目对话框**：从 13 种槽位中勾选并调整从左到右顺序，至少保留 2 项、最多不超过当前最大显示上限；已选项目按顺序前置显示，超限或不足下限时禁用不可操作项。
12. **恢复默认**：确认对话框后写入 `CapsuleBarKeys.ALL` 的默认值（不含总开关）。
13. **搜索与备份恢复**：50 个可见项全部注册到 `featureSpecs()` / `OptionRegistry`，功能页搜索可直达子页；配置走现有 `ConfigState` / `HookPrefs` 备份恢复链路，隐藏兼容键随偏好一同持久化。
14. **顶栏动作**：`QuickActionsAction` 提供重启系统界面入口。

## 5. 实现落点

### Hook 侧 `hook/src/main/java/cn/ianzb/hyperrefine/hook/systemui/statusbar/capsule/`

| 文件 | 职责 |
|---|---|
| `CapsuleBarKeys.kt` | 51 个配置键、默认值、范围、13 槽位、17 动作、枚举解析、显示项解析/拼接与 clamp；App/Hook 共用 |
| `CapsuleConfig.kt` | `CapsuleConfig` 模型、`CapsulePrefsSource` 抽象、`CapsuleConfigReader` 与派生标志（`hasTapAction` / `hasDoubleTapAction` / `hasLongPressAction` / `hasAnyGesture` / `needsTileBridge` / `needsTilePicker` / `visibleCapsuleItems` / `isRing` / `isRoundRing` / `isPixelMonetMode` / `hasRingOuterInfo`） |
| `CapsuleConfigReaderTest.kt`（test） | 配置读取、clamp、非法枚举/颜色回退、完整 round-trip、派生标志 |
| `CapsuleColorUtils.kt` | 6/8 位十六进制解析/格式化/通道/clamp/深浅判断/预设色 |
| `CapsuleBarMath.kt` | 信号格、制式、双卡、点阵数量、圆环间距、外部左侧图标偏移、胶囊水平偏移位移分配与右边界钳制等纯计算 |
| `CapsuleBarSlots.kt` | 四类宿主（HOME / KEYGUARD / QS / QS_FAKE）精确类名映射、沿 superclass 与祖先链定位、胶囊 tag 与电池/图标容器识别 |
| `CapsuleState.kt` | 电池、省电、Wi-Fi、移动网络、双卡、VPN、蓝牙、NFC、响铃模式、闹钟、定位、勿扰、热点、飞行模式、充电功率、电池温度与网速事件订阅/遥测及快照推送；关闭时解绑并停止轮询 |
| `CapsuleNetworkTracker.kt` | 按 Network 分别维护 Wi-Fi 在线集合与信号等级、蜂窝在线集合（纯 JVM 可测）；集合为空才判定离线；Wi-Fi 信号等级只接受已记录网络的回调 |
| `CircularStatusView.java` | MIT 适配移植的上游自绘视图（约 2800 行）：胶囊/圆环形态、完整正圆、13 槽位、自适应宽度、分隔点、圆环闪电与外环信息、充电流光/波浪进度、防烧屏、Pixel 原生取色与快充色、字体捕获/字重、内容与图标缩放；保留本地光学内收 1dp、水平/垂直偏移、左侧图标让位、右边界钳制、触感触发与预览模式禁用；默认按布局方向向屏幕内侧光学收进 1dp 再叠加用户偏移，负偏移生成左侧图标组同步左移量，正偏移按托管会话给出的宿主右边界钳制；间距设置值 0 渲染为 −2 dp；经典双项胶囊按实际图标与电量墨迹宽度计算对称间距，电量数字按新版规则随位数取 0.39 / 0.42 倍高度并墨迹居中，Wi‑Fi 圆点上移；颜色解析结果与系统颜色资源 id 缓存复用；触感走 `CapsuleHaptics` 并抑制系统默认长按震动；控制中心原生宿主已接管胶囊时跳过插件顶栏挂载，避免重复显示 |
| `CapsuleViewSpec.java` | Java 视图侧常量与归一化入口，字段来源保持 `CapsuleBarKeys` / `CapsuleColorUtils` 单一事实源 |
| `CapsuleHaptics.kt` | 手势处理与触感触发/系统长按震动抑制的纯决策逻辑 |
| `CapsuleGestureExecutor.kt` | 17 种手势动作执行；固定开关动作与指定快捷磁贴优先调用 `CapsuleTileBridge` 官方活体磁贴路径，未命中、未监听或失败时回退直接系统 API；定位调用 `LocationManager.setLocationEnabledForUser` 并回退 `Settings.Secure.LOCATION_MODE`；媒体控制仅派发 `KEYCODE_MEDIA_PLAY_PAUSE`；写入统一经 `CapsuleFallbackPolicy`；官方点击与回退操作的新手势都会使上一次反馈轮询与上一次 Toast 失效 |
| `CapsuleFallbackPolicy.kt` | 系统 API 回退统一策略：写入失败直接失败提示，成功封装为待确认动作；复用 `CapsuleActionFeedback` 轮询真实状态，连续确认后提示「已开启/已关闭」，初始状态未知、不可读、未变化、振荡或超时使用「切换已触发」中性文案 |
| `CapsuleActionFeedback.kt` | 官方磁贴及系统 API 回退的状态确认纯状态机与操作令牌门控 |
| `CapsuleTileContract.kt` | 选择器广播动作/extra 常量、固定动作到官方磁贴 Spec 映射与 `needsTileBridge` / `needsTilePicker` 四参纯谓词、活体+系统设置列表合并、广播数组解析、搜索过滤与发送方 UID/包名校验纯逻辑 |
| `CapsuleTileCapture.kt` | 活体磁贴弱引用缓存：按对象身份去重、门控跳过、仅新磁贴或显式刷新读取 Spec，清理死引用 |
| `CapsuleTileState.kt` | 活体磁贴真实状态与监听态读取；反射 `isListening()` / `isDestroyed()` 判断是否处于 RESUMED 监听态，异常一律 fail-closed |
| `CapsuleTileInvoker.kt` | 快捷磁贴点击反射执行器：主线程同步调用并返回真实结果，后台线程有限等待主线程结果，异常/超时/无方法返回失败 |
| `CapsuleTileBridge.kt` | 通过宿主 Hook 捕获活体快捷磁贴；固定开关动作仅在磁贴处于 RESUMED 监听态且未销毁时走官方点击，否则回退直接系统 API；`qs_tile` 走官方点击路由；包名限定的磁贴列表请求/回复广播与生命周期；`TileMatchResult` 分层匹配（歧义拒绝执行）及提示文案 |
| `CapsuleHostSession.kt` | 单个已验证原生宿主的会话：校验三个原生电池子 View 的父级后添加胶囊、保存并归零原生子 View `LayoutParams`、收集电池到宿主之间原生开启裁剪的容器并关闭其 `clipChildren` / `clipToPadding`（不修改 `iconContainer` 自身裁剪，不越过宿主）；宿主容器测量前强制电池重新测量；after-measure 测量胶囊并反射覆盖电池 measured 尺寸；after-layout 在电池内容区居中胶囊并按宿主本地坐标钳制右缘；同步左侧图标偏移与胶囊左移转嫁量；从原生电池 tint 字段同步颜色；激活/停用时同步与恢复图标槽位折叠；具体事务状态与回滚委托 `CapsuleTakeoverEngine` |
| `CapsuleTakeoverEngine.kt` | 胶囊接管事务状态机（INACTIVE / ACTIVE / FAILED）与按容器身份引用计数的 `CapsuleClipChain`：测量/布局/激活任一异常立即移除胶囊、恢复原生子 View `LayoutParams`、释放裁剪链并只请求一次电池重排，进入 FAILED 后忽略后续 measure/layout 回调避免布局循环 |
| `CapsuleResidualPolicy.kt` | 胶囊与左侧图标组跨出容器边界时的容器裁剪判定纯策略函数（供 JVM 单测） |
| `CapsuleHostManager.kt` | 四类原生宿主的弱引用会话注册表，以及控制中心插件顶栏的独立会话注册表；按 `battery` / `statusIcons` 资源 id 与类名校验宿主子树后建会话；分发 measure/layout/tint/容器测量回调；沿视图祖先查找会话；宿主 detached 时销毁会话并通知运行时 |
| `CapsuleTint.kt` | 原生电池 tint 决策纯函数：`useTint` 区域 tint 与 `darkIntensity > 0` 深色规则，区域未命中/透明色回退白色 |
| `CapsuleBatteryGeometry.kt` | 电池 measured 尺寸取原生/胶囊较大值、胶囊在内容区居中并在内容区不足时贴齐 padding 起点/顶部的纯计算 |
| `CapsuleBarCoordinator.kt` | `MiuiStatusIconContainer.onLayout` 后同步会话的外部左侧图标偏移与图标槽位折叠；判定胶囊会话受控电池供 `StatusBarIconRuntime` 跳过 |
| `CapsuleSlotPolicy.kt` | 槽位覆盖纯规则：信号/VPN/无 SIM 固定跟随胶囊启用隐藏；可选槽位按当前样式显示项或圆环中心项映射并隐藏；定义 `isSlotEnabledInCapsule` |
| `CapsuleSlotIconManager.kt` | 视图级槽位折叠与恢复：按容器遍历叶视图，反射 `getSlot()`/字段读取槽位，排除通知图标；命中时保存 visibility/padding/尺寸/margin/drawable 并隐藏（清空 ImageView drawable、跳过 ConstraintLayout 布局参数写入）；恢复时完整还原；同步宿主容器与插件顶栏容器 |
| `CapsulePluginHeaderSession.kt` | 控制中心插件顶栏独立宿主会话：开关或场景关闭时卸载；折叠顶栏内电池/信号/Wi-Fi 与被接管槽位视图；挂载胶囊并关闭目标及其两层祖先裁剪，失败回滚；卸载时移除胶囊、恢复裁剪与折叠视图；跟随夜间模式解析黑白 tint |
| `CapsulePluginHeaderHook.kt` | 插件顶栏运行期探测与 Hook：匹配 `ControlCenterWindowViewImpl` / `MainPanelController` / `MainPanelHeaderController` / `MiuiControlCenter` 类名与 `fake_status_bar_icons` / `header_status_bar_icons` / `fake_status_bar` / `main_panel_header` 资源 id；经 `PluginLoader` 捕获 MIUISystemUIPlugin 插件 ClassLoader 后安装，并在插件入口 `onCreated` 捕获插件 ClassLoader 递归安装；按声明方法回调 `onFinishInflate` / `onAttachedToWindow` / `onDetachedFromWindow` / 面板可见性与创建事件，延迟重试挂载；使用 `StatusBarGuard` 与 WeakHashMap 防重复安装 |
| `CapsuleShadeGlide.kt` | 下拉连贯过渡的简化实现：仅在开关开启且桌面与控制中心胶囊宿主同时可见时，以 `Choreographer` 逐帧读取父链 alpha / transitionAlpha，在两侧均清晰可见时抑制较淡一侧绘制并保持更清晰一侧，最长 108 帧、稳定 26 帧停止；停止后仍有抑制视图时以 150ms 低频观察两侧可见性，面板收起或任一侧消失立即恢复；宿主卸载或关闭开关时立即恢复全部视图；无面板展开 Hook |
| `CapsuleBarRuntime.kt` | 常驻运行时：偏好防抖、原生与插件会话挂载/卸载、场景开关、状态分发、双击判定窗口与手势入口；按活动会话掩码通知 `StatusBarIconRuntime` 重新评估电池宿主；维护 `tileBridgeNeeded` / `tilePickerNeeded` 门控与磁贴广播接收器注册/清理；同步槽位折叠与下拉过渡 |
| `CapsuleBarHook.kt` | Hook 安装：四类宿主与插件顶栏的 inflate/attach/detach；`MiuiBatteryMeterView` 的 `onMeasure` / `onLayout` / 原生 tint 回调及 `setIsHideBattery(boolean)` 防宿主隐藏胶囊；`MiuiStatusBatteryContainer.onMeasure` 测量前回调；`MiuiStatusIconContainer.onLayout` 与 `onViewAdded` 同步槽位折叠；快捷磁贴桥与偏好监听 |
| `CapsuleTintTest.kt`、`CapsuleBatteryGeometryTest.kt`（test） | tint 原生语义、区域判定、电池尺寸、内容区居中及内容区不足时贴齐 padding 起点/顶部的计算回归测试 |
| `CapsuleBarKeysTest.kt`（test） | 51 键 / 17 动作 / 13 槽位完整性、枚举与 clamp、显示项解析与补齐、字体步进与兼容偏移计算 |
| `CapsuleSlotPolicyTest.kt`（test） | 槽位覆盖规则：禁用、固定槽位、可选槽位在胶囊显示项与圆环中心项下的隐藏判定 |
| `CapsuleResidualPolicyTest.kt`、`CapsuleTakeoverEngineTest.kt`、`CapsuleActionFeedbackTest.kt`、`CapsuleFallbackPolicyTest.kt`、`CapsuleTileStateTest.kt`、`CapsuleNetworkTrackerTest.kt`（test） | 裁剪判定、接管事务回滚与多宿主裁剪引用计数、官方磁贴反馈、系统 API 回退、活体磁贴状态读取与网络状态回归 |

接线：`SystemUiLoad.initHook(CapsuleBarHook(), true)`（常驻安装，内部按偏好启停）。`StatusBarIconRuntime` 仅在电池组件处理处调用 `CapsuleBarCoordinator.isBatteryControlled`，避免显隐或几何变换作用到作为胶囊宿主的电池视图；其他图标槽位的显隐、排序、条件与布局由 `StatusBarIconRuntime` 与胶囊槽位折叠协同处理。

### App 侧

- `app/.../features/CapsuleOptions.kt`：`KEY_STATUS_BAR_CAPSULE`、`capsuleFeatureSpecs()`（51 个 `OptionSpec`，涵盖开关、滑条、下拉、磁贴文本、显示项目入口与颜色）、`capsuleSpecs()`、`capsuleDefaultValue()`、`capsuleResetDefaults()`、`resetCapsuleDefaults()`、`ACTION_LABEL_RES`（17 项）、`SLOT_LABEL_RES`（13 项 + 不显示）、依赖关系与单位/范围。
- `app/.../features/CapsuleActivity.kt`：分组页面、实时预览、显示项目多选与顺序对话框、取色对话框、恢复默认、重启入口；手势区接入磁贴选择器，预览视图禁用实际手势与水平偏移标志。
- `app/.../features/CapsuleTilePicker.kt`：磁贴选择项摘要、手动输入解析、可视化选择器弹窗（广播请求/校验/超时/重试、搜索、复选列表、选中态）与手动输入高级弹窗。
- `FeatureCatalog.kt`、`CatalogPageActivity.kt`：功能注册、状态栏区域入口、搜索/子页路由与页面承载（`CATALOG_VERSION = 24`）。
- `res/values/strings.xml`、`res/values-en/strings.xml`：`capsule_*` 中英文文案（含百分比文案的 `capsule_scale_summary` / `capsule_content_scale_pct_summary` / `capsule_icon_scale_pct_summary` 标记 `formatted="false"`；中英文键一致）。

### 许可证与声明

- 上游许可证：MIT（`Copyright (c) 2026 MOUAJMD`），全文位于 `LICENSES/MIT-CapsuleBar.txt`；`NOTICE.md` 与 `LicensePage.kt` 登记来源与 commit `7b8a0b8`。
- 复用方式：按 MIT 要求保留版权与许可声明；`CircularStatusView.java` 与 `CapsuleViewSpec.java` 以上游 v9.0 版本适配移植并在文件头注明来源、commit 与 HyperRefine 修改说明，其余 Kotlin 模块按本模块架构重写并接入统一偏好/UI 与 fail-closed 策略。
- 与 HyperRefine（AGPL-3.0）兼容：MIT 代码可并入并保留声明。

## 6. 兼容性与边界

1. **仅 HyperOS 4 已验证宿主**：`CapsuleBarSlots` 只接受四个精确宿主类名（HOME `MiuiPhoneStatusBarView`、KEYGUARD `MiuiKeyguardStatusBarView`、QS `ControlCenterStatusBarIcon`、QS_FAKE `ControlCenterFakeStatusIcons`），并沿 superclass 链识别子类。`CapsuleHostManager` 要求宿主子树内能按资源 id `battery` 找到 `MiuiBatteryMeterView`、按 `statusIcons` 找到 `MiuiStatusIconContainer`，否则记录一次诊断并跳过该宿主，不创建会话、不修改原生视图。其他类名、`SHADE_CARRIER_GROUP` 等未验证位置一律 fail-closed。控制中心插件顶栏通过类名与资源 id 运行期探测 `ControlCenterWindowViewImpl` / `MainPanelController` / `MainPanelHeaderController` / `MiuiControlCenter` 与 `fake_status_bar_icons` / `header_status_bar_icons` / `fake_status_bar` / `main_panel_header`，全部缺失时不挂载。
2. **与状态栏图标自定义共存**：胶囊按覆盖关系折叠原生状态栏图标：信号点阵、VPN、无 SIM 等固定槽位随胶囊启用隐藏；Wi-Fi、蓝牙、NFC、响铃模式、闹钟、定位、勿扰、热点、飞行模式、网速等可选槽位仅在成为当前样式显示项或圆环中心项时隐藏；未纳入胶囊的槽位以及通知图标不处理。折叠以宿主容器与插件顶栏容器为范围，保存并恢复视图原有 visibility/padding/尺寸/margin/drawable，不修改 `IconManager.mBlockList` 或 `MiuiStatusIconContainer.ignoredSlots`。`StatusBarIconRuntime` 的排序、显示条件、独立移动网络类型、双排信号、网速、时钟、字体与间距等设置继续在原容器内生效；通知图标数量仍由 `NotificationLimitPolicy` 校验 `mMaxIcons`、`mMaxStaticIcons`、`mInject.showNotificationIcons`。胶囊是原生电池的真实子 View，原生电池根视图保持可见，`StatusBarIconRuntime` 通过 `isBatteryControlled` 跳过胶囊会话的电池宿主；电池占位按原生与胶囊较大值计算，不挤压通知图标。`QS_FAKE` 与真实宿主同样建立会话；`setIsHideBattery(boolean)` 为 true 且该电池存在活动胶囊会话时阻止宿主隐藏电池，避免胶囊被连带隐藏。
3. **原生电池子 View 架构（无悬浮层、无屏幕钳制）**：
   - 四类宿主的胶囊都加入该宿主 `MiuiBatteryMeterView`，作为真实直接子 View 参与原生布局；位置、父级 alpha / scale / translation 和宿主转场动画由原生电池继承给胶囊。
   - 原生三个电池子 View（`mBatteryDigitalView`、`mBatteryChargingView`、`mBatteryPercentContainer`）在激活前先全部校验父级，随后保存 `LayoutParams` 并置为 `0×0`；胶囊以 `WRAP_CONTENT` 加入。上述归零参数与新增胶囊一律使用 `ViewGroup.MarginLayoutParams`，因为原生 `MiuiBatteryMeterView.onMeasure` 会调用 `measureChildWithMargins` 并强转 `MarginLayoutParams`。
   - 原生电池的 `onMeasure` / `onLayout` 为 final 且不调用 super；`CapsuleHostSession` 在 after-hook 中按未指定尺寸测量胶囊，并通过反射 `View.setMeasuredDimension` 把电池 measured 尺寸覆盖为「原生尺寸与胶囊+padding 的较大值」，再在 after-layout 中把胶囊放到电池内容区：内容区足够时居中，内容区不足时贴齐内容区 padding 起点/顶部。
   - 宿主 `MiuiStatusBatteryContainer.onMeasure` 前回调 `session.prepareBatteryMeasure()`，接管或重排时先 `battery.forceLayout()` 再 `battery.requestLayout()` 清除 measure cache，使容器测量与右对齐布局始终按胶囊宽度计算。
   - 裁剪覆盖电池到宿主之间的容器链：只收集原生 `clipChildren || clipToPadding` 为 true 的容器（含电池及控制中心 `status_area` 等中间容器，止于并包含宿主），关闭其裁剪并登记；不修改 `iconContainer` 自身裁剪，也不越过宿主。裁剪链由 `CapsuleClipChain` 按容器身份引用计数与回滚。
   - 缩放、水平/垂直偏移、填充与内部间距由 `CircularStatusView` 内部绘制与 `translationX/Y` 表达；默认按布局方向向屏幕内侧光学收进 1dp（LTR 向左、RTL 向右），用户偏移叠加；布局不使用屏幕坐标、动态 Spacer 或延迟刷新；正值水平偏移按宿主本地坐标把胶囊右缘限制在宿主右边界内，负值通过 `CapsuleBarMath.planHorizontalOffsets` 同步左移外部 `iconContainer`。左侧图标水平位置只作用于会话的 `iconContainer.translationX`，按 `-6..6` dp 夹紧并叠加 −2 dp 渲染偏移；停用、回滚或宿主卸载时清零。
4. **电池与图标恢复**：胶囊不隐藏电池根视图；停用或宿主 detached 时移除胶囊、清零外部左侧图标 `translationX`、恢复三个原生电池子 View 原 `LayoutParams`、裁剪链与槽位折叠视图，电池继续由原生逻辑显示。激活初始化、`afterMeasure`（含反射 `setMeasuredDimension` 失败）或 `afterLayout` 抛出异常时，`CapsuleTakeoverEngine` 执行完整回滚并把会话置为 FAILED，后续 measure/layout 回调直接返回，避免确定性异常导致布局循环。tint 只在原生 `updateLightDarkTint` / `onDarkChanged` / `onLightDarkTintChanged` 回调后从宿主电池字段重新读取，颜色不变时不下发。
5. **控制中心插件顶栏**：`CapsulePluginHeaderSession` 在顶栏容器内折叠原生电池、信号、Wi-Fi 等视图并挂载独立胶囊，挂载前关闭目标容器及其两层祖先裁剪并记录原值，挂载失败时回滚；`MainPanelController` / `MainPanelHeaderController` / `ControlCenterWindowViewImpl` 等回调在窗口附加后延迟重试挂载（450ms / 350ms）。原生 QS / QS_FAKE 宿主已接管胶囊、根视图已有其他胶囊或已有其他已挂载插件会话时跳过挂载；原生宿主接入、解绑或配置变化后重新评估插件会话，避免下拉控制中心出现两个胶囊。插件界面重建、顶栏 detach 或总开关/场景关闭时移除胶囊、恢复裁剪与被折叠视图；重复回调按会话与视图身份去重。插件顶栏路径尚未真机验证，失败时保持插件原有顶栏显示。
6. **快捷磁贴官方路径与选择器 IPC**：胶囊启用且任一手势为固定开关动作或 `qs_tile`（`needsTileBridge`）时启用活体磁贴捕获；仅任一手势为 `qs_tile`（`needsTilePicker`）时注册列表接收器。SystemUI 侧接收器以 `Context.RECEIVER_EXPORTED` 动态注册并只响应 `cn.ianzb.hyperrefine.action.CAPSULE_REQUEST_TILES`，校验系统解析的发送方 UID 包列表包含 `cn.ianzb.hyperrefine`（UID 或包列表不可用时拒绝，附带声明来源必须与期望包一致，不采信自报来源）；回复使用 `setPackage("cn.ianzb.hyperrefine")` 的 `ACTION_TILES_RESULT`，内容为活体磁贴 + `Settings.Secure.sysui_qs_tiles` 兜底并按 Spec 去重、限制长度、最多 512 项。App 选择器动态注册回复接收器并按相同规则校验发送方 UID 包列表包含 `com.android.systemui`，1400ms 超时后提示可重试/手动输入，弹窗关闭即注销。双方发送广播均携带 `BroadcastOptions.setShareIdentityEnabled(true)`。固定开关动作按官方 Spec 映射（移动数据→`cell`、省电→`batterysaver`、Wi-Fi→`wifi`、蓝牙→`bt`、手电筒→`flashlight`、自动旋转→`rotation`、勿扰→`quietmode`、飞行→`airplane`）：仅当磁贴 `isListening()` 为 true（生命周期处于 RESUMED）且未销毁时，才调用活体磁贴公共 `click`、回退 `handleClick`，按真实反射结果返回成功/失败；否则回退直接系统 API。`qs_tile` 仍然直接匹配并调用活体磁贴 `click`/`handleClick`，支持单击、双击与长按独立配置。
7. **手势权限与系统限制**：固定开关动作（移动数据、省电模式、Wi-Fi、蓝牙、手电筒、自动旋转、勿扰、飞行模式）与指定快捷磁贴优先调用控制中心活体磁贴官方点击路径；未命中、未监听或失败时回退直接系统服务 API（不可用时按实现回退 `Settings.Global/System` 或发送系统广播），写入操作统一校验返回值与异常，失败直接提示失败；写入被接受后按与官方磁贴一致的状态确认机制轮询真实系统状态，连续两次稳定确认才提示已开启/已关闭，初始状态未知、不可读、状态未变/振荡或 900ms 超时使用「切换已触发」中性文案。定位优先 `LocationManager.setLocationEnabledForUser` 反射调用，不可用时回退写入 `Settings.Secure.LOCATION_MODE`；媒体播放/暂停仅调用 `AudioManager.dispatchMediaKeyEvent(KeyEvent(ACTION_DOWN/UP, KEYCODE_MEDIA_PLAY_PAUSE))`，不注入输入事件。手电筒仅以官方 `CameraManager.TorchCallback` 回调作为真实状态来源；勿扰模式使用官方 `NotificationManager.INTERRUPTION_FILTER_*` 常量，状态为 `INTERRUPTION_FILTER_UNKNOWN`（0）时直接返回失败；响铃模式、锁屏、截屏、展开面板使用直接系统路径。截屏仅使用 `ScreenshotHelper`，不注入 `KEYCODE_SYSRQ`。
8. **双击判定**：配置双击动作时，首次单击延迟 300ms 执行；窗口内第二次点击取消单击并执行双击动作；长按取消待定单击。仅配置单击动作时保持即时响应，无双击延迟。预览视图、未配置任何手势时均不触发动作或触感。
9. **性能与资源**：状态由系统广播/回调驱动，并以 1.5s 轻量遥测刷新充电功率、电池温度与实时网速（仅在胶囊启用且状态已绑定时运行，关闭后停止并解绑）；偏好变更 80ms 防抖合并；`CircularStatusView` 自绘，未重复创建 Drawable；宿主、电池与会话使用 `WeakHashMap`，宿主 detached 即销毁会话；槽位折叠按容器与视图身份跟踪并支持幂等恢复，通知图标排除；布局由电池 after-measure / after-layout 驱动，无全局布局监听或屏幕定位回调；下拉连贯过渡由有界 `Choreographer` 帧循环实现（最长 108 帧），停止后仍保留抑制时用 150ms 低频检查两侧可见性直到恢复；仅在开关开启且两侧宿主同时存在时运行，开关关闭或一方宿主卸载立即停止并恢复；关闭总开关时移除胶囊、恢复原生子视图、裁剪链、槽位折叠与图标偏移、注销磁贴列表接收器并清空磁贴捕获。
10. **未知环境**：四个宿主、`MiuiStatusBatteryContainer` 的 `onMeasure` 布局顺序、`MiuiStatusIconContainer` 不修改容器级 `translationX`、`MiuiBatteryMeterView` 的三个原生子字段、`updateLightDarkTint` 的 6 参签名与 `onMeasure` / `onLayout` 的 final 行为均来自目标 HyperOS 4 设备 SystemUI 与系统框架 `View.measure` / `View.layout` 的反编译核对；控制中心插件顶栏、槽位反射字段（`getSlot()` / `mSlot` / `slot`）、下拉连贯过渡与实时功率/温度/网速遥测需在真机安装后验证。

## 7. 验证状态

### 自动验证与静态核对

- Debug APK 构建与离线单元测试结果以交付记录为准；测试覆盖配置读写与范围回退（51 键 / 17 动作 / 13 槽位）、宿主位置映射、数学与几何布局、外部左侧图标偏移、胶囊水平偏移与右边界钳制、裁剪链与事务回滚、触感、磁贴捕获/调用/状态读取、官方点击反馈与系统 API 回退、手电筒回调状态机、勿扰 `INTERRUPTION_FILTER_UNKNOWN` 处理、按 Network 维护网络状态、槽位覆盖策略、显示项解析与字体步进、隐藏兼容键。通知图标数量回归覆盖 `mMaxIcons`、`mMaxStaticIcons`、`mInject.showNotificationIcons` 三字段校验与原生基线捕获。
- 只读反编译核对基于目标 HyperOS 4 设备 SystemUI：四类宿主的 `battery` / `statusIcons` 资源 id、`MiuiStatusBatteryContainer` 先测量电池再右对齐布局的顺序、`MiuiStatusIconContainer` 不写容器级 `translationX`、`MiuiBatteryMeterView` 的三个原生子字段与 measure/layout/tint 签名、`ControlCenterFakeStatusIcons` 过渡宿主；快捷磁贴的 `click(Expandable)` / `handleClick`、`isListening()`（生命周期处于 RESUMED）、`isDestroyed()`、`handleSetListeningInternal` 的首个/末个监听器切换语义，`MiuiQSHostAdapter.getTiles`、`sysui_qs_tiles` 配置与系统磁贴的官方 Spec 映射。

### 手机验收与回归清单

真机验证覆盖手机基础显示、下拉通知中心 / 控制中心与返回桌面过渡、间距偏移与 Wi‑Fi 圆点位置。每次涉及胶囊、图标协调或手势的改动后按以下清单回归：

1. HOME 状态栏胶囊位置正确、不遮挡网速/勿扰/静音；随电池 parent 的动画/透明度一致。
2. KEYGUARD 胶囊位置正确、无重叠，滑动解锁时与原生电池同步移动。
3. 深/浅色背景下胶囊颜色跟随原生图标 tint 变化；切换莫奈 / Pixel 原生取色 / 自定义 / 关闭强调色时颜色正确。
4. logcat 出现 `CapsuleBar session clip scope ...`；胶囊接管不影响原生图标测量与布局；槽位折叠后原有图标布局空位释放、关闭后完整恢复。
5. 启用胶囊后原生信号、VPN、无 SIM 图标隐藏；在显示项目勾选 Wi-Fi、蓝牙、NFC、响铃模式、闹钟、定位、勿扰、热点、飞行模式、网速后对应原生图标隐藏，取消勾选或切换圆环样式后恢复；通知图标不受影响。
6. 显示项目对话框中可多选并调整顺序，少于 2 项、超过最大上限时对应选项被禁用；胶囊内项目顺序与设置一致，自适应宽度随项目数量变化。
7. 圆环模式可切换开放圆环/完整正圆、中心内容、充电闪电与位置、环外信息与左右位置；功率 / 温度数据与系统状态一致。
8. 充电波浪进度与圆环流光、防烧屏、双电芯功率翻倍（需双电芯设备验证）按开关生效。
9. 下拉控制中心过渡层与 QS 顶栏均出现胶囊；胶囊完整落在宿主电池已布局边界内，右侧不被容器裁剪；桌面隐私胶囊显示或隐藏电池时同样不被裁切。
10. 控制中心完全展开时胶囊不覆盖原生控件；下拉连贯过渡开启后桌面与顶栏过渡无明显重影，关闭或控制中心收起后恢复。
11. 控制中心插件顶栏仅在原生 QS / QS_FAKE 顶栏未显示胶囊时补充显示独立胶囊，下拉控制中心只有一个胶囊；插件顶栏在本机显示胶囊且原电池/信号/Wi-Fi 被折叠，退出控制中心或关闭开关后插件顶栏恢复原样；插件顶栏结构不匹配时保持原样不崩溃。
12. 控制中心原生网络图标与胶囊内部蜂窝代际同步正常，无双排信号空槽位或错位。
13. 胶囊动画、透明度与同排原生图标一致；关闭胶囊后 logcat 出现 `CapsuleBar session takeover=released ...`，原生电池子视图、槽位图标、折叠视图与左侧图标偏移恢复。
14. 展开一次控制中心后，单击/双击/长按胶囊触发对应动作：单击与双击区分正确（300ms 内二次点击走双击）、长按取消待定单击；新增定位与媒体播放/暂停可用或按预期提示失败；操作 Toast 文案自然。
15. 收起控制中心后连续点击手电筒等固定开关动作，每次都能按真实状态切换并同步对应磁贴状态。
16. 调整胶囊左侧图标水平位置时，只有胶囊外侧左侧的状态栏图标组左右平移，胶囊与电池位置不变；关闭胶囊或对应场景后图标组恢复原位。
17. 胶囊水平偏移向右调大时，胶囊自身右移并在达到宿主右边界时停止，右侧不被裁切，外侧左侧图标组保持不动；向左调大时胶囊自身与外侧左侧图标组同步左移、间距保持不变且不重叠。
18. 移动数据下开启个人热点后，胶囊左侧仍显示移动数据图标而不是灰色 Wi-Fi 占位符；关闭热点后图标保持正常。

折叠屏、多用户、主题切换、SystemUI 重建、控制中心插件顶栏与下拉连贯过渡的其他系统版本仍需单独验证。
