# 负一屏 · 出行助手卡片玻璃

为负一屏（`com.miui.personalassistant`）出行助手的行程卡片与授权提示卡片添加系统柔光玻璃。入口：负一屏 → 卡片外观 → 出行助手玻璃效果。

## 配置

| 键 | 含义 | 默认 |
| --- | --- | --- |
| `assistant_travel_glass` | 出行助手卡片柔光玻璃 | `false` |

首次启用后需重载负一屏进程；之后新 inflate 的卡片即时生效。

## 行为

处理三类卡片布局中的半透明纯色底表面：

| 根布局 | 表面视图 ID |
| --- | --- |
| `TravelCardView` | `travel_current_travel_view`（当前行程）、`travel_near_travel_view`（临近行程） |
| `TravelCardViewAssistant` | `travel_bind_account_tip_view`（授权提示） |
| `TravelCardViewIncomplete` | `travel_bind_account_tip_view`（未完成行程授权提示） |

在卡片 `onFinishInflate()` 之后以及 `TravelCardViewContainer.onConfigurationChanged(Configuration)` 之后（深浅色切换时宿主会重置卡片底色）执行：

1. 按 `APP_VAULT` 场景登记 `HyperLightGlass`，再调用宿主 `GlassEffectUtil.e(view, GlassEffectUtil.c())` 应用系统柔光玻璃；`GlassEffectUtil.c()` 按深色 / 浅色壁纸 / 默认选择材质 token。
2. 将卡片表面背景改为透明，保留宿主 `i6.b` 的圆角轮廓与 `clipToOutline`；卡片内胶囊、天气、按钮等子视图背景不变。
3. 深浅色切换时重新应用并刷新 token；授权卡片动态 inflate 时同样处理。

## 能力判定

仅当以下条件全部满足时应用，否则保持原背景不变：

- `miuix.core.util.m.f()` 为真（系统支持背景模糊与 bionic 材质）；
- `Settings.Secure.background_blur_enable == 1`（系统背景模糊开启）；
- `Settings.Secure.material_style == 1`（高级材质开启）；
- `View` 的 `setMiBackgroundBlurMode` / `setMiViewBlurMode` / `setMiViewMaterialType` / `setMiGlassBlurRadius` / `setMiGlass` 与宿主 `homepage.utils.o` 的 `c()` / `e(View, token)` 均可解析。

任一 API 解析失败、调用异常或卡片没有独立圆角轮廓时跳过该表面，不修改背景。

HyperLight SFG 未启用或未安装时保留系统原生玻璃参数；场景映射见 [`HYPERLIGHT_SFG.md`](HYPERLIGHT_SFG.md)。

## 文件

- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantKeys.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantTravelGlassHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/assistant/AssistantLoad.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/AssistantActivity.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/FeaturesPage.kt`

## 验证范围

- 首次展开负一屏、当前行程与临近行程同时显示、仅显示授权提示卡片、深浅色切换、壁纸切换、横竖屏 / 折叠切换、卡片动态增删后玻璃与圆角保持一致；
- 关闭系统背景模糊或高级材质、启用 / 未启用 HyperLight 时的回退行为；
- 卡片内胶囊、天气与按钮保持原背景，文字点击区域与原有轮廓裁剪不受影响。
