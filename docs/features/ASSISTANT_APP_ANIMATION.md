# 负一屏 · 应用打开与关闭动画

为负一屏（`com.miui.personalassistant`）中所有可打开应用的组件提供系统原生应用打开与关闭动画。入口：**实验性功能 → 负一屏 → 过渡动画**。

## 配置

| 键 | 含义 | 作用域 | 默认 |
| --- | --- | --- | --- |
| `assistant_open_anim` | 应用打开动画 | 负一屏、系统框架（`system`）、系统界面 | `false` |
| `assistant_return_flight` | 返回缩回动画 | 负一屏、系统框架（`system`）、系统界面 | `false` |

- 两个开关均默认关闭；开启后需重启设备加载系统框架与系统界面侧 Hook。返回缩回动画依赖打开动画，需同时开启两个开关。
- 两个开关都启用后，从负一屏点开应用时记录启动矩形、快照与隐藏 / 恢复回调；关闭应用回到负一屏时由系统复用这份数据播放缩回动画。

## 行为

### 打开动画

点击以下任一可打开应用的组件，启动外部应用时由系统圆角缩放动画（`ActivityOptions` 102 → WindowManager Shell 202）从组件位置放大展开：

- 服务交付 / 应用网格图标（`AppGrid`，点击源为被点击的图标视图）；
- MAML 微件与服务卡片（`MamlView`、`LayerScreenElement$LayerView`、`MamlSurface`，起点使用宿主写入 Intent 的 `maml_view_location_on_screen` 整视图矩形，裁剪该区域快照；取不到合法矩形时退回点击视图）；
- 快捷方式小组件、服务卡片与第三方 AppWidget（`RemoteViews` 点击源视图；activity `PendingIntent` 直接注入，广播中转由接收器触发启动时注入）；
- 全局搜索栏（`GlobalSearchView` 触摸容器，抬手位移在触摸阈值内时生效；滑动超过阈值后取消，直到下一次点击）；
- 经 `RouterActivity` 等负一屏内部页面中转后再打开外部应用的链路：内部启动不消费点击源，留给随后的外部启动使用（点击源在中转期间需保持挂载）。

动画参数由宿主 `miuix.transition.ActivityOptionsHelper.makeScaleUpAnim(View, Bitmap, ...)` 生成，失败时依次回退框架同名工厂与公开的 `ActivityOptions.makeScaleUpAnimation`。快照在点击后的启动主线程内按源矩形裁剪绘制（最大 600 万像素），圆角优先取视图轮廓，其次按图标 22.5% / 卡片 16dp 计算。系统在打开动画开始 / 结束时通过回调隐藏并恢复源视图，回调丢失时 1.5 秒后自动恢复。

启动拦截点：

- `Instrumentation.execStartActivity` 各带 `Intent` / `Bundle` 的重载（覆盖 `ContextImpl.startActivity` 与 `Activity.startActivity`）；
- `ContextImpl.startActivity(Intent, Bundle)` 与 `ContextImpl.startActivityAsUser(Intent, Bundle, UserHandle)`（覆盖直接走 `startActivityAsUser` 的 MAML 通道）；
- `PendingIntent.sendAndReturnResult`（仅 activity 类型 PendingIntent）。

目标为负一屏自身（显式组件 / 包名或可解析为 `com.miui.personalassistant`）的启动不注入动画也不消费点击源；activity `PendingIntent` 会尝试从填充 Intent 与基础 Intent 解析目标，解析到负一屏自身时同样跳过且不消费，无法解析目标时按外部应用处理。注入选项被系统拒绝或解析异常时记录日志并回退原始启动参数，不阻断宿主启动。点击源有效期 2.5 秒，仅限主线程且要求视图已挂载、可见且宽高有效。

系统桌面（Launcher）注册了通用远程过渡过滤，默认接管「桌面 → 应用」的打开 / 关闭过渡，会抢占系统 202 缩放动画。为此：

- system_server 沿继承链查找 WindowContainer.mDisplayContent。在 ActivityRecordImpl.assignmentForScale 写完数据后清除旧标记，仅当 launchedFromPackage 为 com.miui.personalassistant、无来源 Activity 且缩放类型和方向一致时重新标记。无法确认调用方的代启动保留系统行为。
- 系统界面侧在 `TransitionFilter.matches(TransitionInfo)` 中对带标记且类型为 101 / 102 的过渡返回不匹配，跳过桌面远程过渡过滤，交由系统 `MiuiTransitionHandler` 使用缩放数据播放打开 / 缩回动画。

### 关闭动画

重复启动时，ActivityRecordImpl.applyOptionsAnimation 直接复用既有记录。对已确认来自负一屏的圆角启动，在原方法读取前从本次 ActivityOptions 刷新位置、尺寸、半径和缩略图。

任务级返回仅对 CLOSE / TO_BACK 检查桌面与唯一退出任务，按需在 onReadyForScale 生成缩回数据。系统因旋转或分屏跳过时清除未消费的标记数据。Shell 仅在 prepareScaleAnimation 创建背景层期间将唯一匹配的 TO_FRONT / TO_BACK 映射为 OPEN / CLOSE，退出时恢复原模式。桌面 FIRST_CUSTOM+21 手势未接管，以上行为待真机验证。

系统原生判定 `TransitionImpl.shouldApplyScaleDown` 要求进入页（桌面）关联到正在退出的应用 Activity；普通桌面图标启动由 `ActivityRecordImpl.init` 通过 `sourceRecord` 建立，而负一屏是桌面上的悬浮窗（不是 Activity），启动时没有 `sourceRecord`，因此关联缺失。system_server 侧 Hook 在 `TransitionImpl.shouldApplyScaleDown` 执行前，按系统相同的 `Transition.mTargets` / `info.changes` 对应关系收集进入与退出 Activity：仅当进入页是桌面、退出应用由圆角缩放（102 / 103）启动且没有来源 Activity（即非应用内启动）、进入页尚未关联到当前退出应用且横竖方向一致时，才设置进入页的 `relatedActivity`，随后由系统原判定逻辑校验并播放缩回动画。进入页已有有效关联或不属于桌面场景时不改写。

## 文件

- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantKeys.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantAnimPolicy.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantOpenAnim.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantOpenAnimHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantScaleMarkHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantShellScaleHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantCloseScaleHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantLoad.kt`
- `hook/src/test/java/cn/ianzb/hyperrefine/hook/assistant/AssistantAnimPolicyTest.kt`

## 验证范围

- 应用网格图标、MAML 卡片、快捷方式小组件、服务卡片 / 第三方小组件、搜索栏、经内部页面中转（`RouterActivity`）打开应用；
- 打开后关闭应用回到负一屏缩回原组件位置；悬停于最近任务或按 Home 切后台不触发缩回；应用内启动其他应用或非桌面进入页不触发负一屏缩回；
- 内部页面（设置、反馈、编辑器等）不播放打开动画；点击源在滑动、超时或视图失效后不触发；
- 动画关闭开关关闭后保持原有启动与关闭行为；system_server 与系统界面侧 Hook 需开启系统框架、系统界面作用域并重启设备后生效；
- 深浅色、横竖屏 / 折叠、平板与手机布局下源矩形、圆角与快照方向一致。
