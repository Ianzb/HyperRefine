# 状态栏图标自定义

入口：**系统界面 → 状态栏 → 图标与布局 → 状态栏图标**（页面标题“状态栏图标”）。目标进程 `com.android.systemui`；首次启用总开关和调整右侧顺序需要重启系统界面，其余显示条件、几何、时钟格式、字号与图标样式通过跨进程偏好即时刷新。

## 1. 组件与分组

组件注册表包含 46 个组件，按用途分为 5 组：`时间与文字`、`网络与连接`、`电量与充电`、`系统状态`、`隐私与提示`；用途分组仅用于摘要与详情检索，不限制排序范围。左侧宿主包含运营商、时间、平板日期与通知图标 4 个固定位置，不提供拖拽；其他组件位于右侧 `statusIcons` 宿主，全部可重排组件共享同一份全局顺序，可跨用途分组任意拖动排序，电池与隐私指示等系统固定位置项保持在列表首尾。`mobile_type` 是由模块注入的合成组件，不依赖宿主 slot 配置，位置与显隐均与 `mobile` 完全独立。主页面与详情页均按组件实际宿主能力展示选项。

| 分组 | 组件 ID |
|---|---|
| 时间与文字 | `operator`、`clock`、`pad_clock`、`network_speed` |
| 网络与连接 | `nfc`、`cast`、`vpn`、`ethernet`、`bluetooth`、`wifi`、`hotspot`、`airplane`、`mobile`、`mobile_type`、`no_sim` |
| 电量与充电 | `bluetooth_handsfree_battery`、`battery` |
| 系统状态 | `mute`、`headset`、`mikey`、`managed_profile`、`second_space`、`stealth`、`tty`、`alarm`、`sound_box_group`、`stereo`、`sound_box_screen`、`sound_box`、`wireless_headset`、`zen`、`volume`、`dist_compute`、`glasses`、`car`、`tv`、`pc`、`pad`、`phone` |
| 隐私与提示 | `notifications`、`micphone`、`privacy_mode`、`gps`、`location`、`camera`、`privacy` |

左侧宿主为 `phone_status_bar_left_container`（运营商、时间、平板日期、通知图标），右侧宿主为 `statusIcons`（其余 42 个组件；电池位于右侧末尾，隐私指示为根布局最右的覆盖层）。只有右侧 slot 组件带排序手柄；平板日期仅在平板设备显示入口。

## 2. 显示条件与模式

每个组件的主显示项是唯一互斥的 `_display` 值：`system` 跟随系统、`always` 始终显示、`hidden` 始终隐藏、`cc_only_show` 仅控制中心显示、`cc_only_hide` 仅控制中心隐藏，以及 `condition:<id>` 组件状态条件。左侧图标没有独立控制中心宿主，只保留状态栏语义的前五项；右侧组件（含隐私指示）支持全部五种模式；`cc_only_*` 会按状态栏宿主与控制中心宿主分别判断。

组件状态条件仅在支持对应状态时出现在下拉列表中：

| 组件 | 可用状态条件 |
|---|---|
| `alarm` | 闹钟前显示（`alarm_within`，同页 0..72 小时滑条控制阈值，默认 24） |
| `bluetooth`、`wifi` | 连接/断开、开启/关闭 |
| `mobile`、`mobile_type` | 连接/断开、移动数据开/关 |
| `battery` | 充电/未充电 |
| `notifications` | 无条件项，仅显示/隐藏、最多图标数与溢出圆点数量 |

其余组件只有前五项基础模式。条件只决定“是否显示该图标”；宿主没有创建对应 View 时不会凭空显示，“始终显示”同样受此限制。右侧 slot 的显示切换记录原生 `ignoredSlots` 归属和 `mBlocked` 原值：只有原生 `isIconVisible()` 为真时才解除 ignored/blocked 并强制可见；切回 `system` 时恢复原生状态。隐藏模式与状态栏条件模式也会把 slot 加入各图标组自己的 `ignoredSlots`，状态栏、控制中心头部与过渡临时组不会因 `View.GONE` 残留空白占位，且只撤销模块自己添加的项、保留原生黑名单。时钟、平板日期、运营商、通知区、隐私指示等独立宿主只在有实际文本或子 View 时强制显示；电池始终强制。隐私指示按可见子 View 判断，避免空容器占位。

`mobile_type` 默认关闭独立显示，关闭时主页面预览隐藏该项、运行时保持原生网络类型不变；开启 `_standalone` 后，模块向官方图标控制器注入合成 slot 并显示独立网络类型文字，不自动隐藏移动网络图标内的原生类型角标。需要替换原生角标时，可在移动网络组件详情开启「隐藏网络类型角标」（`statusbar_mobile_hide_type`）：该开关只隐藏原生移动网络图标内的类型显示，不影响独立网络类型组件。独立组件的显隐仅由自身独立显示开关、自身显示条件和蜂窝类型可用状态决定，与移动网络组件及原生类型角标均独立；`_standalone` 关闭时，其显示方式与后续样式控件灰显。宿主字段、Flow 或 slot 注入任一环节不可用时保持原生显示，不产生空白占位。

## 3. 图标样式替换

右侧可排序 slot 图标支持替换为本地图像，详情页「图标样式」分组仅对满足 `slot != null && reorderable && !special && !textual && !synthetic && 非 Wi‑Fi/移动网络` 的 38 个组件显示：

- 导入图像使用系统文件选择器选择本地图片，模块按 96px 尺寸处理并保存到应用私有目录；运行时替换宿主 `getIcon` 返回的 `Drawable`，沿用原生固有尺寸与明暗着色路径。
- 引用保存在本地键 `runtime_sb_icon_artwork_<id>`（文件名校验 `sbicon-[0-9a-f]{32}`），属于设备本地资源，配置备份与云同步排除 `runtime_` 键，不随偏好导出。
- 导入新图像或恢复系统图标后需重启系统界面生效；显示条件、尺寸、透明度等其余设置仍即时生效。

## 4. 配置模型

全部使用扁平偏好，前缀 `statusbar_icon_`；App 侧与 Hook 侧使用同一字符串键。

| 键（省略前缀 `statusbar_icon_`） | 类型 | 默认 | 说明 |
|---|---|---|---|
| `custom` | Boolean | false | 总开关；关闭后运行时恢复原生 ignoredSlots、显隐与几何 |
| `order` | String | `""` | 右侧可重排组件的逗号分隔 ID；空表示宿主原生顺序；已保存顺序缺少 `mobile_type` 时在加载时插入到 `mobile` 之后 |
| `<id>_display` | String | 迁移值 | 唯一显示条件：`system` / `always` / `hidden` / `cc_only_show` / `cc_only_hide` / `condition:<id>` |
| `<id>_mode`、`<id>_condition`、`<id>_logic` | String | `system` / `none` / `default` | 旧分键只读迁移为 `_display`；不显示在 UI |
| `<id>_alarm_within` | Int | 24 | 闹钟前显示阈值，0..72 小时；仅闹钟 |
| `<id>_offset_y` | Float | 0 | 上下偏移 dp，-24..24；步长 0.5 |
| `<id>_gap_start`、`<id>_gap_end` | Float | 0 | 左右间距 dp，-16..32；步长 0.5 |
| `<id>_scale` | Float | 1 | 大小缩放 0.3..3.0；步长 0.05；仅自定义时覆盖原生动画缩放 |
| `<id>_alpha` | Float | 1 | 不透明度 0..1；步长 0.05；仅自定义时覆盖原生动画透明度 |
| `<id>_align` | String | `system` | 时间 / 网速对齐；按组件内可用宽度计算文字水平位移，其余组件不显示 |
| `<id>_font_weight_enabled`、`<id>_font_weight` | Boolean / Int | false / 推荐值 | 字重覆盖开关；100..900，步长 10；时钟与网速推荐 500，其余 400 |
| `<id>_font_size_enabled`、`<id>_font_size` | Boolean / Float | false / 推荐值 | 字号覆盖开关与字号；普通文字 8..32sp 步长 1，时钟 14、平板日期 12、运营商 12；移动网络类型 9..20sp 步长 0.5、默认 13.5；网速使用独立 `_speed_font_size`（6..24sp，步长 0.5，默认 7，旧非零值视为开启） |
| `<id>_standalone` | Boolean | false | 移动网络类型独立显示开关；仅 `mobile_type` 使用，显隐与移动网络组件及原生类型角标独立 |
| `<id>_subscript_size` | Float | 11 | 5GA 末位 A 的副标字号，4..15sp 步长 0.5；仅 `mobile_type` 使用 |
| `<id>_subscript_drop` | Float | 3.5 | 5GA 末位 A 相对主文字的基线下沉，0..10dp 步长 0.5；仅 `mobile_type` 使用 |
| `<id>_ga_right_margin` | Float | 0 | 文本以 GA 结尾时额外叠加的右侧间距，-5..5dp 步长 0.5；仅 `mobile_type` 使用 |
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

1. 总开关卡片：副标题说明统一管理显示、状态条件与布局，拖动图标左侧手柄排序；首次启用和排序需重启系统界面，其余设置即时生效。页面不显示搜索栏，避免与拖拽手势冲突。
2. 图标来源：列表与预览条共享 `SystemPreviewGlyph.kt`。按资源名只读加载本机 SystemUI 图标，优先选择可着色版本，按固有宽高比绘制。配置变化时更新资源，后台串行解码并使用 4 MiB 缓存。缺失或加载失败时回退内置图标、自绘或文字。电池使用成对的外框和进度资源，充电外框自带闪电。移动网络活动箭头在左，Wi-Fi 在右，均受活动状态和隐藏开关控制。双排“始终”复用实际绘制器；“自动”以单卡为样例，不读取 SIM 信息。
   实时预览：状态栏样式预览条使用与 HyperOS 4 原生状态栏资源一致的圆角条，尺寸与边距按设备形态与屏幕宽度档位计算（手机默认 24dp 高、13dp 图标、4dp 左右边距；平板与折叠屏在 600dp 起采用 6dp/8dp 边距，1500dp 起 36dp 高、22.5dp 图标，1900dp 起 48dp 高、30dp 图标）。预览读取窗口 `WindowManager.currentWindowMetrics` 的实际顶部挖孔几何（相对宽度比例与 dp 高度），多个顶部挖孔分别保留 `DisplayCutout.cutoutPath` 原始矢量轮廓绘制，横纵使用预览宽度与窗口宽度计算出的同一缩放比例以保持原始宽高比，不合并为单个区域，也不统一套用底部圆角；路径不可用时按各矩形区域分别遮罩并按同一比例缩放。图标避让按每个挖孔独立计算可用区间，仅重叠或首尾相接的禁区合并，不相邻挖孔之间的空隙可供图标使用，不再把首尾之间整体视为禁区；左侧图标在可用区间之间依次避让，右侧图标组位于末尾可用区间，仅剩一个可用区间时左右图标在该区间内共用；无顶部挖孔时左右两侧直接分区。外观默认跟随应用深色主题，也可通过浅色/深色按钮独立切换并保持用户选择；背景渐变、图标与高亮色、图标灰度重着色同步变化。预览条下方提供跟随应用/浅色/深色与 8 项条件按钮（已连接、网络开启、移动数据、充电中、网络活动、隐私使用中、有通知、有闹钟），按当前显示条件、慢速隐藏阈值与条件结果实时筛选左侧固定图标与右侧图标，并更新电池充电标记、网速零值样例与图标显隐；`mobile_type` 仅在开启独立显示且显示条件允许时纳入预览；预览遵循原生默认可见性，运营商在系统默认模式下保持隐藏，系统默认屏蔽的右侧图标在系统默认与仅控制中心隐藏下按原生保持隐藏，两者显式设为始终显示或条件满足时才纳入预览，网速仅在系统开启显示网速时纳入预览，隐私指示在系统默认模式下仅在开启「隐私使用中」时纳入预览，平板日期仅在平板与折叠设备纳入预览。右侧可横向滑动并初始靠右对齐；缩放、透明度、上下偏移、左右间距、字号字重、5GA 副标排版、时钟格式与网速样式均实时反映。拖动排序时当前图标高亮并自动滚入可视区域；全部隐藏时显示空态文案。
3. 左右分区卡片：顶部为左侧固定卡片，列出运营商、时间、平板日期（平板/折叠设备）与通知图标，无拖拽手柄；其下为右侧单一列表卡片，依次为固定前置项、全部可重排图标、固定尾部项（电池、隐私指示）与启用时的恢复默认顺序项。可重排图标每行左侧带手柄，拖动使用根视图坐标计算位移并在接近列表上下边缘时按帧自动滚动，可在整个右侧列表内跨用途分组调整全局顺序（`moveStatusBarOrder`），不按用途拆成多张卡片。
4. 恢复默认顺序：写入空 `statusbar_icon_order`，运行时回到捕获的宿主原生顺序；重启系统界面后由宿主按原生顺序加载。
5. 行内容使用 Miuix `BasicComponent` + `HookSectionCard`，包含抓手、图标预览、标题、用途分组与显示状态摘要、箭头；移动网络类型未开启独立显示时，状态摘要显示“未启用”。

### 详情页 `IconSettingsActivity`

统一顺序：**实时预览 → 显示方式 → 图标样式 → 文字样式 → 尺寸与间距 → 位置偏移 → 特殊行为**，仅展示当前组件支持的分组与控件：

1. 实时预览：卡片底部为迷你状态栏预览条，与主页面共用同一份预览状态（浅色/深色外观、自定义外观选择、条件模拟状态与网速开关），进入详情再返回不会重置；同时共用原生默认可见性门控，读取实际挖孔几何和设备档位；按当前条件筛选后，目标组件高亮并位于所属侧（条件不满足时随预览隐藏），另一侧保留少量上下文图标；目标组件应用当前样式配置与状态自绘，移动网络类型以 5GA 为样例呈现主副标与右侧间距。列表行的图标预览同样反映时钟格式、网速样式等即时变化，文字预览按内容动态宽度避免裁切。
2. 显示方式：唯一互斥的「显示条件」下拉菜单；移动网络类型在顶部增加「独立显示网络类型」开关，关闭时该下拉与后续样式、尺寸、位置控件灰显；闹钟选中「闹钟前显示」后在本组显示阈值滑条。
3. 图标样式：仅 `StatusBarIconArtwork.supports` 的 38 个右侧图标显示导入图像、恢复系统图标与说明。
4. 文字样式：仅 textual 组件显示字重开关 + 100..900 滑条、字号开关 + 字号滑条；移动网络类型增加 5GA 副标字号、副标下沉与右侧间距滑条；网速字号独立 6..24sp，与时钟同位置逻辑；时钟与平板日期包含各场景格式自定义开关、格式输入框、AM/PM 替换，顶栏提供官方格式说明入口。
5. 尺寸与间距：大小缩放、不透明度、左右间距。
6. 位置偏移：上下偏移；仅时间与网速显示对齐方式。
7. 特殊行为：
   - 时间：状态栏/通知中心大标题/通知中心小标题/控制中心/横屏/平板日期格式（先开关后输入框）、AM/PM、1s 刷新、固定宽度开关 + 20..240dp 滑条。
   - 网速：指示器样式（系统双行 / 单行 / 上下行双排）、单位样式（含不显示单位）、上下行箭头样式（双排时）、箭头位置（箭头或三角时）、上行显示在第一排（双排时）、双排行间距（双排时）、慢速隐藏主开关 + 阈值、刷新间隔；单行样式默认使用普通字号约两倍，显式字号优先。
   - 通知：最多图标数、按隐藏图标数量显示圆点。
   - 隐私指示：状态栏 `privacy_area` 与控制中心 `MiuiPrivacyContainerView` / `MiuiFakePrivacyContainerView` 分别按五种模式生效；系统默认模式下仅在开启预览「隐私使用中」时显示自绘相机 + 麦克风组合，始终显示等显式模式可直接预览。
   - Wi‑Fi：Wi‑Fi 活动隐藏（`statusbar_wifi_hide_activity`）及网络类型隐藏、双排等关联项位于同页或网络详情。
   - 移动网络：网络类型隐藏（`statusbar_mobile_hide_type`）、双排信号（`statusbar_mobile_dual_rows`）及双排缩放/间距；双排垂直偏移统一使用本页「上下偏移」。
   - 移动网络类型：独立显示开关、显示条件与 5GA 副标排版；关闭独立显示时样式、尺寸与位置控件灰显。与移动网络组件显隐独立，原生类型角标由移动网络详情的「隐藏网络类型角标」单独控制。
   - 电池：不提供无效的字重/字号项；电量百分比与充电图形由原生绘制，预览使用固定的 72% 样电自绘比例电池，开启充电条件时显示绿色电量与白色闪电标记。
8. 组件不支持的条件不进入列表；受主开关控制的滑条始终显示并按禁用态灰显。分组标题与卡片间距沿用 `SmallTitle` + `Card` 规范。
9. 详情页使用独立中性的 `IconSettingsActivity`，不触发控制中心 PassBlur 的类名误判，窗口结构与其它二级页一致。

## 6. 实现落点

1. **注册键与组件模型**：`StatusBarIconKeys`、`StatusBarIconRegistry`、`StatusBarIconConfig`、`StatusBarIconArtwork` 与 `MobileTypePolicy` 定义 46 个组件（含合成 `mobile_type`）、五组归类、统一显示条件、兼容迁移键与本地图标引用规则。
2. **运行时宿主**：`StatusBarIconHook` 挂在 `MiuiPhoneStatusBarView.onFinishInflate/onAttachedToWindow/updateCutoutLocation/setNotificationIconAreaInnner`、`StatusBarIconControllerImpl.addIconGroup`、`IconManager.onSetIcon/onRemoveIcon`、`DarkIconManager.onIconAdded`、`NetworkSpeedView.setNetworkSpeed/updateNetworkSpeed$1`、`StatusBarIconView.onDraw/getIcon`、`MiuiBatteryMeterView.onFinishInflate`、`Clock.getSmallTime`、`MiuiClock.updateTime`，以及可选 `Handler.sendEmptyMessageDelayed` 调整网速采样间隔。
3. **排序**：首次 `addIconGroup` 前按 `mViewOnlySlots.mName` 重排并同步重排 `mSlots`；`StatusBarIconControllerImpl` 构造器捕获 controller，兼容模块晚于图标组加载的情况。启用总开关时先注入合成 `mobile_type` slot，再纳入同一份完整 slot 顺序；未保存自定义顺序时在原生顺序中紧跟 `mobile`，已保存顺序缺少 `mobile_type` 时在加载阶段插入到 `mobile` 之后。配置变化后 120ms 合并一次，先校验两个 slot 列表，再对每个 `IconManager` 走官方 `removeIconGroup` + `addIconGroup` 重建子 View，不直接搬动子 View。组件 ID 先映射为真实 slot（如 `alarm` → `alarm_clock`），在右侧可重排 slot 集合内按全局顺序重排，未暴露的 slot 保持原位。
4. **显示与控制中心**：系统 slot 通过 `MiuiStatusIconContainer.setIgnoredSlots` + `requestLayout` + 子 View 显隐控制；`always`/`cc_only_show`/`cc_only_hide` 额外强制 `VISIBLE` 并解除 `blocked`。`hidden`、状态栏条件与 `cc_only_*` 会按宿主计算每个图标组的 `ignoredHide`，由 `StatusBarIconVisibilityPolicy` 管理 `ignoredSlots` 的模块归属：隐藏 WiFi、移动网络等现代图标时同步进入状态栏、正常控制中心头部与 `ControlCenterFakeStatusIcons` 临时组各自的 `ignoredSlots`，释放时只撤销模块添加的 slot，保留原生黑名单。控制中心过渡使用的 `ControlCenterFakeStatusIcons` 是独立临时组件，沿用 `RIGHT_BLOCK_LIST`；蓝牙设备电量在该 `IconManager` 的 block list 里，运行时通过过滤 `setBlockList` 与重新下发生效。时钟、平板日期、电池、通知、隐私、运营商是独立宿主，直接控制各自 View/容器；隐私指示的控制中心宿主从每个 `iconGroups` 的 `rootView` 额外发现并在原生更新后重新套用。状态栏与「控制中心顶部假图标组」是两个独立容器，隐藏/仅控制中心模式同步 `StatusBarIconControllerImpl.mIconHideList` 并 `refreshIconGroups`，同时处理 `ModernStatusBarWifiView` 等将 `setBlocked` 实现为空的图标。控制中心展开状态优先读 `NotificationIconContainerInject.controlCenterPanelExpanded`，回退 `notificationPanelExpanded`，再回退 `animatorController.controlPanelExpand`。
5. **条件**：`StatusBarIconConditionEvaluator` 使用 `ConnectivityManager`、`BluetoothManager`、`AlarmManager`、电池 sticky intent、通知容器计数与网速字段；不可判定时不强行隐藏。
6. **几何**：偏移/大小缩放/透明度在即时刷新与布局变化时只对自定义项复写；间距通过增加子 View 最小宽度并用 `scrollX` 移动绘制内容，避免与原生 translationX 叠加冲突；对齐按组件内可用宽度计算文字水平位移。预绘制监听仅在确有隐藏/强制显示、对齐、通知条件、闹钟条件或仅控制中心模式时安装，默认配置不逐帧执行宿主反射或遍历。明暗切换不重设 `imageTintList`，保留主题图标着色。
7. **时间/网速**：按 `clock` / `big_time` / `date_time` / `normal_control_center_date_view` / `horizontal_time` / `pad_clock` 分场景套用 `SimpleDateFormat`。每个场景先检查独立自定义开关，关闭时完全不干预宿主；开启后格式为空回退到系统时间/日期语法，横屏补空格。含秒自动启动 1s ticker；`clock_lock_width` 写入 `clock_width` dp，关闭恢复原宽度；字重同时写入 `Typeface` 与可变字体 `wght` 轴（静态字体回退就近字重），字号缓存原始 px。网速支持系统双行、仅数字、单行、上下行双排；单行使用降采样值拼接数字与单位，默认字号为普通数值两倍；双排支持箭头样式、箭头位置、上行优先与行间距；更新间隔通过 `Handler.sendEmptyMessageDelayed(200001)` 改写 `NetworkSpeedController` 的采样延时，失败时回退原生节奏。
8. **图标样式**：`StatusBarIconArtwork` 仅支持右侧可排序 slot 图标；运行时在 `getIcon` 返回替换 Drawable，不修改宿主资源；引用按本地文件名校验后加载，缺失或校验失败时回退原生图标。
9. **UI**：主页面与详情页使用 Miuix `HookSectionCard` / `BasicComponent` / `WindowDropdownPreference` / `SliderPreference` / `WindowDialog`；实时预览条、详情预览与浅色/深色/条件控件在 `StatusBarPreview.kt`，预览纯逻辑（顺序加载与移动、显示筛选与条件结果、时钟与网速样例、字号推导、独立网络类型可见性、深浅色配色与图标着色、实际挖孔几何转换、原生尺寸档位与间距偏移）在 `StatusBarIconOrdering.kt` 与 `StatusBarPreviewModel.kt`，图标渲染与预览位图着色缓存在 `StatusBarIconUi.kt`；显示、格式化与配置解析共享 `StatusBarIconDisplayPolicy` / `StatusBarIconFormatPolicy` / `StatusBarIconConfigParser`，宿主监听生命周期由 `StatusBarHostLifecycle` 管理；入口与搜索由 `FeatureCatalog.kt` 登记，经 `CatalogPageActivity.kt` 路由；搜索关键词覆盖图标旧称与别名。
10. **移动网络类型独立显示**：`MobileTypeRuntime` 在 `MiuiMobileIconVMImpl$$ExternalSyntheticLambda0.invoke`、`MiuiMobileIconBinder.bind`、`MobileUiAdapter.start` 挂载后记录蜂窝模型与移动视图，保留 `MiuiCellularIconVM` 的 `mobileTypeVisible`、`mobileTypeImageVisible`、`mobileTypeSingleVisible`、`showSpecial5GIcon` 原生 Flow 用于跟踪真实状态，并将对应字段替换为由运行时控制、以宿主只读 Flow 包装的镜像 Flow。开启独立显示且宿主校验、slot 注入与持有者可见性控制成功时，合成 slot 通过官方 `StatusBarIconControllerImpl.setIcon(CharSequence, String, int)` 注入，文字由 `MobileTypeTextDrawable` 经 `StatusBarIconView.getIcon` 返回；独立显示不再改写原生类型 Flow，只有移动网络组件的「隐藏网络类型角标」开关开启时才将宿主读取的四个类型 Flow 输出置为 false，关闭时恢复原生输出。关闭独立显示或任一环节不可用时移除合成 slot 并保持原生表现。`MobileTypePolicy` 统一默认值、范围、GA 判定与下标切分，5GA 末位 A 作为下标绘制，GA 右侧间距仅在文本以 GA 结尾时叠加到右间距。
11. **高频读取与缓存生命周期**：状态栏配置读取、时钟样式、双卡信号、电池详情隐藏与移动类型角标隐藏分别使用按前缀或逻辑键隔离的 `HookPrefs.revisionScope`，仅本功能相关配置变化或远程偏好实例重绑时失效；远程偏好使用单个原生分发监听，一次偏好事件只推进一次各作用域版本与全局编号，再按过滤条件回调各监听，避免多个监听重复推进和额外遍历；偏好实例重绑时尝试迁移分发器，迁移失败保留已注册监听而不丢弃，后续再次绑定同一实例、切换到新实例或注册新监听时重试挂载并恢复既有监听；`Reflect` 的字段、方法与构造器缓存使用 `ClassValue` 绑定目标类生命周期，按名称、静态属性与参数个数缓存候选成员，再按实际参数类型匹配，不以参数类名或 Class 作为缓存键，避免不同 ClassLoader 下同名参数错误命中；线程热路径只保存弱引用与基础类型，避免插件类加载器重建时滞留宿主类与反射成员。

## 7. 明确的边界

1. **跨宿主拖动不实现**：左侧 `phone_status_bar_left_container` 与右侧 `MiuiStatusIconContainer` 是不同 ViewGroup，直接搬动单个 `StatusBarIconView` 会破坏 `StatusBarIconControllerImpl` 的 slot 索引、动画与 `onRemoveIcon(index)`；主页面右侧列表只提供同一宿主内的全局排序，不提供左右宿主之间的拖拽。
2. **右侧 slot 排序经官方重建**：运行时重排 `mViewOnlySlots`/`mSlots` 后用 `removeIconGroup`/`addIconGroup` 重建图标组；若宿主 `mGroup` 结构不同则失败关闭、保持原生顺序。
3. **不能凭空创建图标**：`always` 只能解除模块隐藏/原生 ignored/`blocked`，并在 View 已存在时保持 `VISIBLE`；没有 SIM、没有连接、没有通知或 VPN 关闭时，对应图标仍可能不存在。`mobile_type` 是唯一由模块注入的合成 slot，仅在总开关、宿主字段校验与持有者控制全部成功时创建；关闭独立显示或注入失败时移除图标并交给原生显示逻辑处理。
4. **控制中心状态依赖宿主字段**：若宿主不更新 `controlCenterPanelExpanded` / `notificationPanelExpanded` / `controlPanelExpand`，`cc_only` 模式会退化为按状态栏显示。
5. **原生绘制的角标/文本不接管**：上下行、信号格、蓝牙电量、闹钟下一次时间、通知排序/去重/优先级/点击行为、网速上下行拆分仍由 SystemUI 绘制；网络类型文字在关闭独立显示时由 SystemUI 绘制，开启独立显示后由模块自绘并通过原生明暗着色路径呈现，不会自动隐藏移动网络图标内的原生类型角标（需在移动网络详情开启「隐藏网络类型角标」）；本页控制可见性、最大通知数、溢出圆点数量、文本单位、采样/刷新间隔、字号/字重、图标样式与时钟格式。
6. **左侧顺序由宿主决定**：左侧容器不提供拖拽；平板日期只在平板显示入口；`gps` 与 `location` 是独立组件，`location` 对应原生定位服务使用中指示，`gps` 对应 `stat_sys_gps_on` 定位图标，触发方未在本机确认，保留独立入口与名称。
7. **ticker 代价**：任一格式含秒或强制开启每秒刷新时才运行 1s 主线程 ticker；关闭即移除。
8. **格式语义**：纯时间格式中的大写 `MM`/`SS` 按分/秒语义处理；含 `yyyy`/`dd`/`MMM` 的日期格式保持 `SimpleDateFormat` 原语义。
9. **字重/字号范围**：字重对时间、平板日期、运营商、网速与独立移动网络类型开放；字号对时间、平板日期、运营商、网速与独立移动网络类型开放，其中移动网络类型默认 13.5sp、范围 9..20sp 步长 0.5，并支持 5GA 副标字号/下沉/右侧间距；其余组件使用原生字号。电池百分比由 `MiuiBatteryMeterView` 自绘，不提供字重/字号项。
10. **本地图标资源不随备份同步**：`runtime_sb_icon_artwork_<id>` 属于本机文件引用，恢复配置或换机后需要重新导入；导入与恢复系统图标均需重启系统界面。
11. **独立网络类型依赖宿主蜂窝模型**：`mobile_type` 的文本来自当前活动蜂窝模型的 `showName`，仅在蜂窝激活、根视图可见且非卫星模式下显示；其显隐不跟随移动网络组件的显示开关或原生类型角标。宿主 `MiuiCellularIconVM` 字段或 Flow 结构不匹配时整体失败关闭，不创建合成 slot、不改写原生类型 Flow。
12. **图标名称语义与证据**：

    - 手机与平板 SystemUI 17.03.260226.r 样本中，config_statusBarIcons 仍含 hd 和 missed_call。MiuiMobileIconBinder 把 stat_sys_speech_hd 交给移动信号组的 speechHd 子视图，MiuiBaseNotifUtil 按电话服务的通知标签 missed_call 判断未接来电。未找到两者独立槽位的实际写入，故不再提供独立控制，也不把旧设置映射到整个移动信号组或通知区。旧配置不删除，读取排序时跳过这两个 ID。该结论不代表其他固件永久弃用。
    - 范围为注册表 46 项。单独声明但未注册的 IME 不属于列表。按宿主、写入路径与资源分层核查，资源存在不能证明该版本一定展示对应图标。
    - 独立宿主与组合视图：运营商名称、时间、平板日期与星期、通知图标分别由 operator_name、clock、pad_clock、notification_icon_area 等承载；电池包括电量指示条。网速为速率文字，移动网络信号与独立的网络类型标签分开控制。
    - 隐私使用提示覆盖 privacy_area、home_privacy_container 及控制中心宿主。MiuiPrivacyFlaresDotController 使用 system_animation_ongoing_dot，样本直径 6.545 dp；MiuiPrivacyControllerImpl 允许提示方传入颜色与 RemoteViews。预览使用收起态原色圆点，不固定模拟某两种权限同时使用。
    - MiuiPhoneStatusBarPolicy 通过 HEADSET_PLUG 区分有线耳机，通过 onLocationActiveChanged 读取活动定位请求。蓝牙连接与蓝牙设备电量走独立回调。勿扰模式使用 quiet_mode，飞行模式使用 signal_flightmode。其余网络和系统状态项包括 Wi-Fi、个人热点、以太网、VPN、NFC、无 SIM 卡、闹钟、工作资料、TTY 模式，保留各自含义。
    - MiLinkPrivacyObserver 初始化手机、平板、电脑、电视、汽车和米家摄像头的互联状态，以及全屋播放、有屏音箱、音箱立体声、音箱和眼镜。connected_with_* 和 using_* 文案区分连接和使用状态。无线耳机另有 using_wireless_headset 文案，未在该初始化列表中发现，不推断为同一调用链。
    - 仅有槽位或相关资源的项目（如 GPS、米键、访客模式、算力共享）保留既有名称，未确认当前固件各自的全部触发条件。

    - 已按本机证据修正：`volume` 对应原生铃声模式，称“静音/振动”；`mute` 对应通话中麦克风静音，称“通话麦克风静音”；`micphone` 对应 `AUDIO_MIC_PLUG_STATE` 外接麦克风插拔，称“外接麦克风”；`location` 对应活动定位请求，称“正在定位”；`second_space` 采用原生无障碍文案“分身空间”；`stealth` 采用原生无障碍文案“隐身模式”；`sound_box_group`、`sound_box_screen`、`camera` 分别采用原生“全屋播放”“有屏音箱”“米家摄像头互联”；`cast` 采用原生投屏文案“投屏”；`mikey` 采用设置资源中的“米键”。
    - `privacy_mode` 对应访客模式：本机设置资源 `privacy_mode_enable_title` / `privacy_mode_dialog_title` 的简体中文为“访客模式”、英文为“Guest mode”，SystemUI 插件 `ExtraSettings.Secure.PRIVACY_MODE_ENABLED = "privacy_mode_enabled"` 与 `config_statusBarIcons` 中的槽位一致，因此采用“访客模式 / Guest mode”，搜索保留旧称“隐私模式”。
    - `dist_compute` 对应算力共享：本机设置资源 `compute_power_sharing` 的简体中文为“算力共享”、英文为“Computing support”，说明为借助手机算力支持平板实现 AI 功能；设置代码同时存在 `dist_compute_power_share` 与 `dist_compute_support` 键，槽位与 `stat_sys_dist_compute` 资源对应，因此采用“算力共享 / Computing support”，搜索保留旧称“分布式计算”。
    - `gps` 名称“GPS”与槽位、`stat_sys_gps_on` 资源名一致。

## 8. 验证状态

- 单元测试覆盖 `StatusBarIconRegistryTest` 与 `StatusBarIconSlotMappingTest`（46 个组件 ID/slot 唯一、slot 与 hideSlot 映射、五分组完整性、左侧固定顺序、排序去重与旧顺序迁移、合成组件元数据、枚举回退）、`StatusBarIconVisibilityPolicyTest`（隐藏图标在各图标组的 ignoredSlots 决策、仅控制中心模式按宿主区分、合成组件规则与原生 ignored 归属保护）、`StatusBarIconConfigTest`（默认值、范围 clamp、旧键迁移、网速样式与字号兼容、顺序解析与按偏好代号刷新缓存、读取缓存只在本功能前缀变化或偏好重绑时失效）、`StatusBarIconDisplayPolicyTest`（统一显示条件优先级、左侧控制中心模式归一、旧版逻辑标志与有效显示一致、原生默认屏蔽 slot 判定、条件求值与隐藏判定）、`StatusBarIconFormatPolicyTest`（时钟格式规范化、样例格式化、网速活动/零值单位精度与箭头装饰）、`StatusBarHostLifecycleTest`（禁用单次恢复、启用单次监听、销毁重挂载与重复刷新幂等）、`HookPrefsFilterTest`（前缀/按键监听过滤、代号推进、多个监听共用单次版本推进、独立作用域在无关配置与宽监听下不失效、远程偏好重绑与迁移失败时保留监听并在后续绑定或注册时恢复）、`ReflectTest`（字段/方法/构造器缓存正确性、跨 ClassLoader 同名参数不错误命中、`ClassValue` 缓存绑定与线程弱引用生命周期）、`MobileTypePolicyTest`（GA 判定、下标切分与样式范围 clamp）、`StatusBarIconOrderingTest`（全局顺序加载、非法项过滤、旧顺序补齐、跨用途分组移动与首尾边界、移动网络与类型互不联动、持久化与恢复默认往返）、`StatusBarPreviewModelTest`（预览显示筛选、运营商系统默认隐藏与显式显示、系统默认屏蔽图标门控、网速系统开关门控、隐私使用中模拟门控、独立类型开启门控、平板日期设备门控、左侧控制中心模式归一、时钟样例格式、字号推导、网速样式行与慢速隐藏、8 项条件组合、深浅色配色与图标着色、多个顶部挖孔分别转换与不合并、挖孔路径横纵统一缩放比例、多挖孔独立可用区间与间隙图标位置分配、手机/平板/折叠尺寸档位、间距偏移、固定电池样电与预览/运行显示策略一致性）、`StatusBarPreviewStateTest`（主页面与详情页共享预览条件与外观状态）、`StatusBarResourceCoverageTest`（全部组件中英文标题资源、改名同步含高清通话、未接电话、访客模式与算力共享、左侧手柄文案与旧称搜索别名）以及搜索/路由归属测试。
- 图标详情页使用独立中性页面类，避免窗口被控制中心 PassBlur 按类名误判为系统状态栏；页面内容、配置读写与窗口结构与其他二级页一致。
- 主页面实时预览、详情页预览、移动网络类型独立显示与右侧全局拖拽顺序需在真机上逐项确认；实际挖孔位置与尺寸、深浅色外观、条件组合以及手机/平板原生状态栏截图对照仍需真机验证；排序与独立显示在重启系统界面后的运行时生效，构建与单测通过不代表具体 ROM 的运行时行为已验证。
- 静态核对基于目标 HyperOS 4 设备的 SystemUI 私有成员与 View 结构；其他 ROM 的私有接口兼容性不做推断，失败时保持原生表现。
