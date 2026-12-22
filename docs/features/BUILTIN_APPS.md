# 系统应用基础增强

入口：**功能 → 应用 → 系统应用**，分别位于录音机、文件管理、电话、日历、钱包、通讯录行。共八个独立开关，默认关闭，沿用模块既有的偏好同步、作用域申请与 Hook 状态机制。

## 使用与范围

将对应应用加入模块作用域并启用所需开关，然后通过各子页右上角菜单重启该应用；重新打开应用后生效。状态标签「已生效」表示该开关的必需 Hook 已完整注册，不等同于全部业务路径均已触发；状态回报可能有延迟，应用重新回报后标签更新。

| 应用（包名） | 选项 | 行为 |
| --- | --- | --- |
| 录音机 `com.android.soundrecorder` | 解锁录音场景 | 将 `miui.util.FeatureParser.getBoolean` 的 `support_record_param`、`support_hd_record_param`、`support_stereo_record` 三个查询结果强制为 `true`，使录音场景、高清录音与立体声录音选项不再受机型配置限制。 |
| 文件管理 `com.android.fileexplorer` | 文件名可长按选择 | 在 `FileListItem.onFinishInflate` 后对文件名 `TextView` 设置 `setTextIsSelectable(true)`，可长按选中并复制文件名。 |
| 文件管理 `com.android.fileexplorer` | 文件名单行显示 | 同一入口对文件名 `TextView` 设置 `isSingleLine = true`；仅应用已启用的属性，关闭时保留布局默认的两行显示。 |
| 电话 `com.android.incallui` | 隐藏视频彩铃 | 让 `Call.getVideoCall()` 返回 `null`，并在 `Call.setPlayingVideoCrbt(int, boolean)` 调用前改写为 `(0, false)`，不展示运营商视频彩铃，保留普通通话界面。 |
| 电话 `com.android.incallui` | 浮动通知接听不进入全屏 | 在 `InCallPresenter.answerIncomingCall(Context, String, int, boolean)` 调用前，当末位 `showUi` 为 `true` 且前台应用非空且不是桌面（`com.miui.home`）时，将末位参数改为 `false`；桌面接听、前台未知或反射失败时保持原行为。 |
| 日历 `com.android.calendar` | 解锁订阅服务 | 拦截 `android.app.SharedPreferencesImpl$EditorImpl.putBoolean`，将 `key_subscription_display`、`key_import_todo`、`key_chinese_almanac_pref`、`key_weather_display`、`key_ai_time_parse` 五个键的写入值强制为 `true`。 |
| 钱包 `com.mipay.wallet` | 隐藏开屏广告 | 让 `com.xiaomi.jr.app.splash.SplashFragment.d3(Intent): Boolean` 返回 `false`，跳过开屏广告分支并走正常启动页流程。 |
| 通讯录 `com.android.contacts` | 屏蔽营业厅广告 | 让营业厅推荐数据的八个推荐 getter 与 `CommonProduct.getActivityData()` 返回 `null`，屏蔽列表适配器中的推荐卡片类型并修正条目数；自动关闭 `RecommendPopupActivity` 与可选的 `RecommendDialogFragment`；在 `SimContainerView` 更新后把“0元领副卡”文案替换为 `SIM N` 并隐藏红点。 |

电话的接听判断通过反射 `miui.process.ProcessManager#getForegroundInfo` 读取 `mForegroundPackageName`，反射失败、返回为空或不是预期类型时保留原始全屏参数；日历使用框架隐藏类 `SharedPreferencesImpl$EditorImpl`，类或方法不可用时该 Hook 初始化失败并回报未生效。通讯录的推荐弹窗页与弹窗 Fragment 按可选锚点处理，缺失时跳过对应关闭逻辑；其余核心锚点缺失时 Hook 初始化失败并保持应用原状。两者均在行为无法确认时保留应用原状。

当前适配基于手机 `b40f8eee` 上的录音机 `8.2.9-db492d7ba`、文件管理 `9.3.2.3`、电话 `40.01.63`、日历 `18.0.2.8`、钱包 `6.117.0.5812.2761`、通讯录 `18.30.00.80`。实现优先固定当前类与成员签名，未做跨版本模糊兜底；应用更新后若锚点缺失，Hook 初始化失败并保持应用原状，需要按新版本重新核对。

## 验证范围

策略单元测试覆盖录音场景键白名单、电话前台判断、日历订阅键白名单和通讯录推荐卡片类型过滤；模块在 JDK 25 下离线通过 `:hook:testDebugUnitTest`、`:app:testDebugUnitTest` 与 `assembleDebug`。调试 APK 已安装到手机 `b40f8eee`（`versionCode=31`、`versionName=1.18.0`，`lastUpdateTime=2026-12-21 22:00:32`），但未重启目标应用或操作屏幕，八项功能的运行时生效尚未实机验证；电话反射路径与日历隐藏类 Hook 需在真机重启对应应用后重点确认。

## 集成与维护

Hook 实现在 `hook/.../soundrecorder/`、`fileexplorer/`、`incallui/`、`calendar/`、`wallet/`、`contacts/`，由 `SoundRecorderLoad`、`FileExplorerLoad`、`InCallLoad`、`CalendarLoad`、`WalletLoad`、`ContactsLoad` 登记到 `HookEntryRegistry`；作用域由 `hook/src/main/resources/META-INF/xposed/scope.list` 与各 `BaseLoad.targetPackages` 同步。配置声明位于 `app/.../ui/screen/features/AppExtrasSpecs.kt`，应用页与搜索路径由 `FeatureCatalog.kt` 登记，经 `AppSubPage.kt` 与 `CatalogPageActivity.kt` 路由；中英文资源分别位于 `values/builtinapps.xml` 和 `values-en/builtinapps.xml`。

配置键必须与对应 `BaseHook.key` 保持一致；`FileExplorer` 的两个开关共用一个 Hook，由 `keys` 返回当前启用键。移除某一项时，应同步清理配置声明、目录条目、搜索映射、Load、注册表、作用域、文案与对应文档。
