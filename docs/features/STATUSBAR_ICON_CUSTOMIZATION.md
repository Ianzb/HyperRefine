# 状态栏图标自定义

入口：**系统界面 → 状态栏 → 图标与布局 → 状态栏图标**（页面标题“状态栏图标”）。目标进程 `com.android.systemui`；首次启用总开关和调整右侧顺序需要重启系统界面，其余显示条件、几何、时钟格式、字号与图标样式通过跨进程偏好即时刷新。

## 1. 组件与分组

组件注册表包含 47 个组件，按用途分为 5 组：`时间与文字`、`网络与连接`、`电量与充电`、`系统状态`、`隐私与提示`；用途分组仅用于摘要与详情检索，不限制排序范围。左侧宿主包含运营商、时间、平板日期与通知图标 4 个固定位置，不提供拖拽；其他组件位于右侧 `statusIcons` 宿主，全部可重排组件共享同一份全局顺序，可跨用途分组任意拖动排序，电池与隐私指示等系统固定位置项保持在列表首尾。主页面与详情页均按组件实际宿主能力展示选项。

| 分组 | 组件 ID |
|---|---|
| 时间与文字 | `operator`、`clock`、`pad_clock`、`network_speed` |
| 网络与连接 | `nfc`、`cast`、`vpn`、`ethernet`、`bluetooth`、`wifi`、`hotspot`、`hd`、`airplane`、`mobile`、`no_sim` |
| 电量与充电 | `bluetooth_handsfree_battery`、`battery` |
| 系统状态 | `mute`、`headset`、`mikey`、`managed_profile`、`second_space`、`stealth`、`tty`、`alarm`、`sound_box_group`、`stereo`、`sound_box_screen`、`sound_box`、`wireless_headset`、`zen`、`volume`、`dist_compute`、`glasses`、`car`、`tv`、`pc`、`pad`、`phone` |
| 隐私与提示 | `notifications`、`micphone`、`privacy_mode`、`gps`、`missed_call`、`location`、`camera`、`privacy` |

左侧宿主为 `phone_status_bar_left_container`（运营商、时间、平板日期、通知图标），右侧宿主为 `statusIcons`（其余 43 个组件；电池位于右侧末尾，隐私指示为根布局最右的覆盖层）。只有右侧 slot 组件带排序手柄；平板日期仅在平板设备显示入口。

## 2. 显示条件与模式

每个组件的主显示项是唯一互斥的 `_display` 值：`system` 跟随系统、`always` 始终显示、`hidden` 始终隐藏、`cc_only_show` 仅控制中心显示、`cc_only_hide` 仅控制中心隐藏，以及 `condition:<id>` 组件状态条件。左侧图标没有独立控制中心宿主，只保留状态栏语义的前五项；右侧组件（含隐私指示）支持全部五种模式；`cc_only_*` 会按状态栏宿主与控制中心宿主分别判断。

组件状态条件仅在支持对应状态时出现在下拉列表中：

| 组件 | 可用状态条件 |
|---|---|
| `alarm` | 闹钟前显示（`alarm_within`，同页 0..72 小时滑条控制阈值，默认 24） |
| `bluetooth`、`wifi` | 连接/断开、开启/关闭 |
| `mobile` | 连接/断开、移动数据开/关 |
| `battery` | 充电/未充电 |
| `notifications` | 无条件项，仅显示/隐藏、最多图标数与溢出圆点数量 |

其余组件只有前五项基础模式。条件只决定“是否显示该图标”；宿主没有创建对应 View 时不会凭空显示，“始终显示”同样受此限制。右侧 slot 的显示切换记录原生 `ignoredSlots` 归属和 `mBlocked` 原值：只有原生 `isIconVisible()` 为真时才解除 ignored/blocked 并强制可见；切回 `system` 时恢复原生状态。时钟、平板日期、运营商、通知区、隐私指示等独立宿主只在有实际文本或子 View 时强制显示；电池始终强制。隐私指示按可见子 View 判断，避免空容器占位。

## 3. 图标样式替换

右侧可排序 slot 图标支持替换为本地图像，详情页「图标样式」分组仅对满足 `slot != null && reorderable && !special && !textual && 非 Wi‑Fi/移动网络` 的 38 个组件显示：

- 导入图像使用系统文件选择器选择本地图片，模块按 96px 尺寸处理并保存到应用私有目录；运行时替换宿主 `getIcon` 返回的 `Drawable`，沿用原生固有尺寸与明暗着色路径。
- 引用保存在本地键 `runtime_sb_icon_artwork_<id>`（文件名校验 `sbicon-[0-9a-f]{32}`），属于设备本地资源，配置备份与云同步排除 `runtime_` 键，不随偏好导出。
- 导入新图像或恢复系统图标后需重启系统界面生效；显示条件、尺寸、透明度等其余设置仍即时生效。

## 4. 配置模型

全部使用扁平偏好，前缀 `statusbar_icon_`；App 侧与 Hook 侧使用同一字符串键。

| 键（省略前缀 `statusbar_icon_`） | 类型 | 默认 | 说明 |
|---|---|---|---|
| `custom` | Boolean | false | 总开关；关闭后运行时恢复原生 ignoredSlots、显隐与几何 |
| `order` | String | `""` | 右侧可重排组件的逗号分隔 ID；空表示宿主原生顺序 |
| `<id>_display` | String | 迁移值 | 唯一显示条件：`system` / `always` / `hidden` / `cc_only_show` / `cc_only_hide` / `condition:<id>` |
| `<id>_mode`、`<id>_condition`、`<id>_logic` | String | `system` / `none` / `default` | 旧分键只读迁移为 `_display`；不显示在 UI |
| `<id>_alarm_within` | Int | 24 | 闹钟前显示阈值，0..72 小时；仅闹钟 |
| `<id>_offset_y` | Float | 0 | 上下偏移 dp，-24..24；步长 0.5 |
| `<id>_gap_start`、`<id>_gap_end` | Float | 0 | 左右间距 dp，-16..32；步长 0.5 |
| `<id>_scale` | Float | 1 | 大小缩放 0.3..3.0；步长 0.05；仅自定义时覆盖原生动画缩放 |
| `<id>_alpha` | Float | 1 | 不透明度 0..1；步长 0.05；仅自定义时覆盖原生动画透明度 |
| `<id>_align` | String | `system` | 时间 / 网速对齐；按组件内可用宽度计算文字水平位移，其余组件不显示 |
| `<id>_font_weight_enabled`、`<id>_font_weight` | Boolean / Int | false / 推荐值 | 字重覆盖开关；100..900，步长 10；时钟与网速推荐 500，其余 400 |
| `<id>_font_size_enabled`、`<id>_font_size` | Boolean / Float | false / 推荐值 | 字号覆盖开关与字号；普通文字 8..32sp 步长 1，时钟 14、平板日期 12、运营商 12；网速使用独立 `_speed_font_size`（6..24sp，步长 0.5，默认 7，旧非零值视为开启） |
| `clock_pattern_<scene>_custom` | Boolean | false | 是否启用该场景自定义格式；关闭时跟随系统 |
| `clock_pattern_status`、`clock_pattern_notification_big`、`clock_pattern_notification_small`、`clock_pattern_control_center`、`clock_pattern_horizontal`、`clock_pattern_pad` | String | 系统时间/日期格式 | 状态栏、通知中心大/小标题、控制中心、横屏、平板日期六类格式；横屏默认在日期与星期之间保留空格 |
| `clock_refresh` | Boolean | false | 强制 1s ticker；格式含秒时也会自动开启 |
| `clock_am_pm` | Boolean | false | 把中文时段（上午/下午等）替换为 AM/PM；对系统与自定义格式都生效 |
| `clock_lock_width`、`clock_width` | Boolean / Int | false / 60 | 固定状态栏时钟宽度；20..240dp；开关关闭时不写入布局 |
| `<id>_speed_style` | String | `system` | 网速指示器样式：`system` / `single_line` / `dual_line`；兼容旧值 `number_only` 按仅数值处理 |
| `<id>_speed_unit_style` | String | `kb_s` | `kb_s` / `k` / `kb` / `kbit` / `kbit_s` / `none`；无新键时按旧 `_speed_show_unit` 迁移（false→`none`） |
| `<id>_speed_dual_arrow_style` | String | `arrow` | 上下行箭头样式：`arrow` / `triangle` / `none`；无新键时按旧 `_speed_dual_arrows` 迁移（true→`arrow`，否则 `none`） |
| `<id>_speed_dual_arrow_position` | String | `left` | 双排箭头位置：`left` / `right` |
| `<id>_speed_dual_upload_first` | Boolean | true | 双排样式下上行显示在第一排 |
| `<id>_speed_row_gap` | Float | 0 | 双排行间距 dp，-4..12，步长 0.5 |
| `<id>_speed_font_size` | Float | 0 | 0 表示自动；6..24sp，受 `_font_size_enabled` 控制；单行样式未手动设字号时使用普通数值字号约两倍 |
| `<id>_speed_slow_hide`、`<id>_speed_slow_threshold` | Boolean / Int | false / 10 | 是否隐藏低于阈值的网速；阈值 0..1024 KB/s（UI 滑条 0..1024，0 表示不隐藏） |
| `<id>_speed_interval` | Int | 1 | 1..10 秒；改写 `NetworkSpeedController` 的 200001 采样延时 |
| `<id>_max_notifications` | Int | 3 | 1..16；调用宿主 `setMaxIconsAmount` |
| `<id>_notification_multi_dot` | Boolean | false | 开启后按隐藏图标数绘制 1..3 个原生圆点；关闭保持系统固定三点 |

非法枚举回退默认值；数值按声明范围 clamp；字体、颜色等资源缺失时保留原生表现。网速的旧字号、单位、箭头等兼容键在缺少新键时参与迁移，新键写入后以新键为准。

## 5. UI 页面结构

### 主页面 `NetworkIconsActivity`

1. 总开关卡片：副标题说明统一管理显示、状态条件与布局，拖动行末手柄排序；首次启用和排序需重启系统界面，其余设置即时生效。页面不显示搜索栏，避免与拖拽手势冲突。
2. 实时预览：状态栏样式预览条使用固定浅色壁纸渐变背景与圆角边界；按当前显示条件实时筛选左侧固定图标与右侧图标，并按当前保存顺序排列。右侧可横向滑动并初始靠右对齐；缩放、透明度、上下偏移、左右间距、字号字重、时钟格式、网速样式、电池电量/充电状态、隐私指示与总开关灰显均实时反映。拖动排序时当前图标高亮并自动滚入可视区域；全部隐藏时显示空态文案。
3. 左右分区卡片：顶部为左侧固定卡片，列出运营商、时间、平板日期（平板/折叠设备）与通知图标，无拖拽手柄；其下为右侧单一列表卡片，依次为固定前置项、全部可重排图标、固定尾部项（电池、隐私指示）与启用时的恢复默认顺序项。可重排图标每行带手柄，拖动可在整个右侧列表内跨用途分组调整全局顺序（`moveStatusBarOrder`），不按用途拆成多张卡片。
4. 恢复默认顺序：写入空 `statusbar_icon_order`，运行时回到捕获的宿主原生顺序；重启系统界面后由宿主按原生顺序加载。
5. 行内容使用 Miuix `BasicComponent` + `HookSectionCard`，包含抓手、图标预览、标题、用途分组与显示状态摘要、箭头。

### 详情页 `IconSettingsActivity`

统一顺序：**实时预览 → 显示方式 → 图标样式 → 文字样式 → 尺寸与间距 → 位置偏移 → 特殊行为**，仅展示当前组件支持的分组与控件：

1. 实时预览：卡片底部为迷你状态栏预览条，目标组件高亮并位于所属侧，另一侧保留少量上下文图标；预览应用目标组件当前样式配置与状态自绘。列表行的图标预览同样反映时钟格式、网速样式等即时变化，文字预览按内容动态宽度避免裁切。
2. 显示方式：唯一互斥的「显示条件」下拉菜单；闹钟选中「闹钟前显示」后在本组显示阈值滑条。
3. 图标样式：仅 `StatusBarIconArtwork.supports` 的 38 个右侧图标显示导入图像、恢复系统图标与说明。
4. 文字样式：仅 textual 组件显示字重开关 + 100..900 滑条、字号开关 + 字号滑条；网速字号独立 6..24sp，与时钟同位置逻辑；时钟与平板日期包含各场景格式自定义开关、格式输入框、AM/PM 替换，顶栏提供官方格式说明入口。
5. 尺寸与间距：大小缩放、不透明度、左右间距。
6. 位置偏移：上下偏移；仅时间与网速显示对齐方式。
7. 特殊行为：
   - 时间：状态栏/通知中心大标题/通知中心小标题/控制中心/横屏/平板日期格式（先开关后输入框）、AM/PM、1s 刷新、固定宽度开关 + 20..240dp 滑条。
   - 网速：指示器样式（系统双行 / 单行 / 上下行双排）、单位样式（含不显示单位）、上下行箭头样式（双排时）、箭头位置（箭头或三角时）、上行显示在第一排（双排时）、双排行间距（双排时）、慢速隐藏主开关 + 阈值、刷新间隔；单行样式默认使用普通字号约两倍，显式字号优先。
   - 通知：最多图标数、按隐藏图标数量显示圆点。
   - 隐私指示：状态栏 `privacy_area` 与控制中心 `MiuiPrivacyContainerView` / `MiuiFakePrivacyContainerView` 分别按五种模式生效；预览为自绘相机 + 麦克风组合。
   - Wi‑Fi：Wi‑Fi 活动隐藏（`statusbar_wifi_hide_activity`）及网络类型隐藏、双排等关联项位于同页或网络详情。
   - 移动网络：网络类型隐藏（`statusbar_mobile_hide_type`）、双排信号（`statusbar_mobile_dual_rows`）及双排缩放/间距；双排垂直偏移统一使用本页「上下偏移」。
   - 电池：不提供无效的字重/字号项；电量百分比与充电图形由原生绘制，预览按当前电量自绘比例电池。
8. 组件不支持的条件不进入列表；受主开关控制的滑条始终显示并按禁用态灰显。分组标题与卡片间距沿用 `SmallTitle` + `Card` 规范。
9. 详情页使用独立中性的 `IconSettingsActivity`，不触发控制中心 PassBlur 的类名误判，窗口结构与其它二级页一致。

## 6. 实现落点

1. **注册键与组件模型**：`StatusBarIconKeys`、`StatusBarIconRegistry`、`StatusBarIconConfig`、`StatusBarIconArtwork` 定义 47 个组件、五组归类、统一显示条件、兼容迁移键与本地图标引用规则。
2. **运行时宿主**：`StatusBarIconHook` 挂在 `MiuiPhoneStatusBarView.onFinishInflate/onAttachedToWindow/updateCutoutLocation/setNotificationIconAreaInnner`、`StatusBarIconControllerImpl.addIconGroup`、`IconManager.onSetIcon/onRemoveIcon`、`DarkIconManager.onIconAdded`、`NetworkSpeedView.setNetworkSpeed/updateNetworkSpeed$1`、`StatusBarIconView.onDraw/getIcon`、`MiuiBatteryMeterView.onFinishInflate`、`Clock.getSmallTime`、`MiuiClock.updateTime`，以及可选 `Handler.sendEmptyMessageDelayed` 调整网速采样间隔。
3. **排序**：首次 `addIconGroup` 前按 `mViewOnlySlots.mName` 重排并同步重排 `mSlots`；`StatusBarIconControllerImpl` 构造器捕获 controller，兼容模块晚于图标组加载的情况。配置变化后 120ms 合并一次，先校验两个 slot 列表，再对每个 `IconManager` 走官方 `removeIconGroup` + `addIconGroup` 重建子 View，不直接搬动子 View。组件 ID 先映射为真实 slot（如 `alarm` → `alarm_clock`），在右侧可重排 slot 集合内按全局顺序重排，未暴露的 slot 保持原位。
4. **显示与控制中心**：系统 slot 通过 `MiuiStatusIconContainer.setIgnoredSlots` + `requestLayout` + 子 View 显隐控制；`always`/`cc_only_show`/`cc_only_hide` 额外强制 `VISIBLE` 并解除 `blocked`。控制中心过渡使用的 `ControlCenterFakeStatusIcons` 是独立临时组件，沿用 `RIGHT_BLOCK_LIST`；蓝牙设备电量在该 `IconManager` 的 block list 里，运行时通过过滤 `setBlockList` 与重新下发生效。时钟、平板日期、电池、通知、隐私、运营商是独立宿主，直接控制各自 View/容器；隐私指示的控制中心宿主从每个 `iconGroups` 的 `rootView` 额外发现并在原生更新后重新套用。状态栏与「控制中心顶部假图标组」是两个独立容器，隐藏/仅控制中心模式同步 `StatusBarIconControllerImpl.mIconHideList` 并 `refreshIconGroups`，同时处理 `ModernStatusBarWifiView` 等将 `setBlocked` 实现为空的图标。控制中心展开状态优先读 `NotificationIconContainerInject.controlCenterPanelExpanded`，回退 `notificationPanelExpanded`，再回退 `animatorController.controlPanelExpand`。
5. **条件**：`StatusBarIconConditionEvaluator` 使用 `ConnectivityManager`、`BluetoothManager`、`AlarmManager`、电池 sticky intent、通知容器计数与网速字段；不可判定时不强行隐藏。
6. **几何**：偏移/大小缩放/透明度在 `OnPreDraw` 中只对自定义项复写；间距通过增加子 View 最小宽度并用 `scrollX` 移动绘制内容，避免与原生 translationX 叠加冲突；对齐按组件内可用宽度计算文字水平位移。明暗切换不重设 `imageTintList`，保留主题图标着色。
7. **时间/网速**：按 `clock` / `big_time` / `date_time` / `normal_control_center_date_view` / `horizontal_time` / `pad_clock` 分场景套用 `SimpleDateFormat`。每个场景先检查独立自定义开关，关闭时完全不干预宿主；开启后格式为空回退到系统时间/日期语法，横屏补空格。含秒自动启动 1s ticker；`clock_lock_width` 写入 `clock_width` dp，关闭恢复原宽度；字重同时写入 `Typeface` 与可变字体 `wght` 轴（静态字体回退就近字重），字号缓存原始 px。网速支持系统双行、仅数字、单行、上下行双排；单行使用降采样值拼接数字与单位，默认字号为普通数值两倍；双排支持箭头样式、箭头位置、上行优先与行间距；更新间隔通过 `Handler.sendEmptyMessageDelayed(200001)` 改写 `NetworkSpeedController` 的采样延时，失败时回退原生节奏。
8. **图标样式**：`StatusBarIconArtwork` 仅支持右侧可排序 slot 图标；运行时在 `getIcon` 返回替换 Drawable，不修改宿主资源；引用按本地文件名校验后加载，缺失或校验失败时回退原生图标。
9. **UI**：主页面与详情页使用 Miuix `HookSectionCard` / `BasicComponent` / `WindowDropdownPreference` / `SliderPreference` / `WindowDialog`；实时预览条与详情预览在 `StatusBarPreview.kt`，预览纯逻辑（顺序加载与移动、显示筛选、时钟与网速样例、字号推导）在 `StatusBarIconOrdering.kt` 与 `StatusBarPreviewModel.kt`，图标渲染在 `StatusBarIconUi.kt`；入口与搜索由 `FeatureCatalog.kt` 登记，经 `CatalogPageActivity.kt` 路由。

## 7. 明确的边界

1. **跨宿主拖动不实现**：左侧 `phone_status_bar_left_container` 与右侧 `MiuiStatusIconContainer` 是不同 ViewGroup，直接搬动单个 `StatusBarIconView` 会破坏 `StatusBarIconControllerImpl` 的 slot 索引、动画与 `onRemoveIcon(index)`；主页面右侧列表只提供同一宿主内的全局排序，不提供左右宿主之间的拖拽。
2. **右侧 slot 排序经官方重建**：运行时重排 `mViewOnlySlots`/`mSlots` 后用 `removeIconGroup`/`addIconGroup` 重建图标组；若宿主 `mGroup` 结构不同则失败关闭、保持原生顺序。
3. **不能凭空创建图标**：`always` 只能解除模块隐藏/原生 ignored/`blocked`，并在 View 已存在时保持 `VISIBLE`；没有 SIM、没有连接、没有通知或 VPN 关闭时，对应图标仍可能不存在。
4. **控制中心状态依赖宿主字段**：若宿主不更新 `controlCenterPanelExpanded` / `notificationPanelExpanded` / `controlPanelExpand`，`cc_only` 模式会退化为按状态栏显示。
5. **原生绘制的角标/文本不接管**：网络类型、上下行、信号格、蓝牙电量、闹钟下一次时间、通知排序/去重/优先级/点击行为、网速上下行拆分仍由 SystemUI 绘制；本页控制可见性、最大通知数、溢出圆点数量、文本单位、采样/刷新间隔、字号/字重、图标样式与时钟格式。
6. **左侧顺序由宿主决定**：左侧容器不提供拖拽；平板日期只在平板显示入口；`gps` 与 `location` 合并为定位组件（`location` 行）。
7. **ticker 代价**：任一格式含秒或强制开启每秒刷新时才运行 1s 主线程 ticker；关闭即移除。
8. **格式语义**：纯时间格式中的大写 `MM`/`SS` 按分/秒语义处理；含 `yyyy`/`dd`/`MMM` 的日期格式保持 `SimpleDateFormat` 原语义。
9. **字重/字号范围**：字重对时间、平板日期、运营商、网速等含文字组件开放；字号对时间、平板日期、运营商与网速开放，其余组件使用原生字号。电池百分比由 `MiuiBatteryMeterView` 自绘，不提供字重/字号项。
10. **本地图标资源不随备份同步**：`runtime_sb_icon_artwork_<id>` 属于本机文件引用，恢复配置或换机后需要重新导入；导入与恢复系统图标均需重启系统界面。

## 8. 验证状态

- 单元测试覆盖 `StatusBarIconRegistryTest`（47 个组件 ID/slot 唯一、五分组完整性、左侧固定顺序、排序去重、枚举回退）、`StatusBarIconConfigTest`（默认值、范围 clamp、旧键迁移、网速样式与字号兼容）、`StatusBarIconOrderingTest`（全局顺序加载、非法项过滤、跨用途分组移动与首尾边界）、`StatusBarPreviewModelTest`（预览显示筛选、左侧控制中心模式归一、时钟样例格式、字号推导与网速样式行）以及搜索/路由归属测试。
- 图标详情页使用独立中性页面类，避免窗口被控制中心 PassBlur 按类名误判为系统状态栏；页面内容、配置读写与窗口结构与其他二级页一致。
- 主页面实时预览、详情页预览与右侧全局拖拽顺序需在真机上逐项确认；排序在重启系统界面后的运行时生效，构建与单测通过不代表具体 ROM 的运行时行为已验证。
- 静态核对基于目标 HyperOS 4 设备的 SystemUI 私有成员与 View 结构；其他 ROM 的私有接口兼容性不做推断，失败时保持原生表现。
