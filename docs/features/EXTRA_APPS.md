# 应用增强扩展功能

入口按用途分布：

- **输入与语音**：常用语限制选项位于 **功能 → 应用 → 应用增强 → 输入法**；语音唤醒位于 **功能 → 应用 → 应用增强**。
- **系统应用**：全局搜索、弹幕通知、下载管理、小爱翻译位于 **功能 → 应用 → 系统应用** 的对应应用行；Analytics 位于 **系统应用 → 系统组件**。

所有开关与滑块默认关闭或保持系统默认值，沿用模块既有的偏好同步、作用域申请与 Hook 状态机制。

## 使用与范围

将对应应用加入模块作用域并启用所需选项，然后通过各子页右上角菜单重启该应用；重新打开应用后生效。状态标签「已生效」表示该选项的必需 Hook 已完整注册，不等同于全部业务路径均已触发。

| 应用（包名） | 选项 | 行为 |
| --- | --- | --- |
| 全局搜索 `com.android.quicksearchbox` | 使用默认浏览器搜索 | 将网页搜索、AI 搜索与全网搜索中指向小米浏览器的跳转改写为系统默认浏览器可打开的 URI；对 `V2.p1#c(Context, Intent, String, String, HashMap)` 直接以默认浏览器启动，对 `V2.p1#F(Context, Intent)` 与 `Instrumentation.execStartActivity` 中的小米浏览器 Intent 改写目标；让 `V2.D0#b(Context, String, String)` 对 `support_fullsearch_ai`、`support_fullsearch_ai_sugwords`、`support_fullsearch_onesearch` 返回 `true`。浏览器应用商店下载链接不重定向。 |
| Analytics `com.miui.analytics` | 禁止收集遥测数据 | 让 `a.b.a.e.h0.y#g(long, long, boolean)` 与 `a.b.a.f.f.m#f(long, long)` 在构建遥测 JSON 前返回 `null`；可选网络辅助 `a.b.a.a.a.c.a#W(Context)` 返回 `NONE`、`#m0()` 返回 `false`，两者缺失时跳过而不影响主 Hook。 |
| 常用语 `com.miui.phrase` | 解除常用语限制 | 初始化时及 `InputMethodUtil.queryPhrase(Context)` 后把静态 `sPhraseListSize` 置为 `0`；在 `N1.c#e(Context, SQLiteDatabase, ClipboardContentModel, String)` 前用 `MiuiClipboardManager.jsonToBeanList` 解析旧列表并重建完整 JSON，去除 20 条截断与过期清理；在 `AddPhraseActivity.onCreate(Bundle)` 后把输入框过滤器替换为无限长度的 `InputFilter.LengthFilter`。JSON 重建失败时不改写返回值，保持应用原逻辑。 |
| 弹幕通知 `com.xiaomi.barrage` | 允许所有应用使用弹幕通知 | 在 `NotificationMonitorService.filterNotification(StatusBarNotification)` 前将通知所属包名加入 `mBarragePackageList`；不可清除通知、组摘要通知与最近 100 个「标题: 正文」重复通知仍返回 `true` 过滤。 |
| 弹幕通知 `com.xiaomi.barrage` | 允许全局使用弹幕通知 | 在 `Settings.Secure.getInt` 读取键 `gb_boosting` 后，若值不是 `1` 则写回 `1` 并把结果改为 `1`；仅在功能开启时执行。 |
| 弹幕通知 `com.xiaomi.barrage` | 弹幕通知不可点击 | 在 `BarrageWindowUtils$ComputeInternalInsetsHandler.invoke` 处理 `onComputeInternalInsets` 前，把外层 `BarrageWindowUtils` 的 `mWindowTouchable` 置为 `false`、为 `mWindowParams` 添加 `FLAG_NOT_TOUCHABLE` 并调用 `updateViewLayout`。 |
| 弹幕通知 `com.xiaomi.barrage` | 自定义弹幕长度 | 滑块 12–108，默认 36；36 表示沿用系统限制且不启用 Hook。启用后沿通知/文本生成链路捕获原始弹幕，在渲染后替换为按自定义长度截断并追加 `...` 的文本，保留 UTF-16 代理对不拆开表情；修改后需重启弹幕通知。 |
| 下载管理程序 `com.android.providers.downloads` | 阻止创建 `.xlDownload` 文件夹 | 让 `XLConfig.setDebug(...)` 与 `setSoDebug(...)` 直接返回；拦截 `FileUtil.createFile(String)`，路径包含 `.xlDownload` 时抛出 `IOException`（`PASSTHROUGH` 模式），其余路径正常放行。 |
| 下载管理 `com.android.providers.downloads.ui` | 总是显示完整下载链接 | 在 `N0.k#p0(O0.b)` 展示任务详情前清空任务信息对象 `O0.b` 的说明字段 `r`，保留完整 URL 字段 `o` 显示，避免说明文本遮挡或截断链接。 |
| 小爱翻译 `com.xiaomi.aiasst.vision` | 强制启用实时字幕 | 让 `a6.f2` 的静态无参 `Boolean` 方法 `r()`、`v()`、`x()` 均返回 `true`，解除实时字幕相关能力检查。 |
| 小爱翻译 `com.xiaomi.aiasst.vision` | 解锁分屏翻译 | 让 `a6.f2#w()` 与 `a6.c2#j()` 均返回 `true`，解除分屏翻译的设备能力与分屏检查限制。 |
| 语音唤醒 `com.miui.voicetrigger` | 允许无网录入唤醒词 | 让 `v0.z#c(Context)` 返回 `true`（跳过网络检查），并让 `v0.y#a(String, Context)` 直接返回带 `accuracy` 的合法响应 JSON（跳过在线合法性查询）。 |
| 语音唤醒 `com.miui.voicetrigger` | 唤醒词检测精度 | 滑块 0–100，默认 70，依赖「允许无网录入唤醒词」；Hook 每次调用时实时读取并夹取到 0–100，以 `percent / 100` 保留一位小数写入合法性响应 JSON 的 `data.accuracy`；数值越大越难触发，修改后需重新录入唤醒词。 |

全局搜索的 capability 判定只对包名 `com.android.browser` 与三个 `support_fullsearch_*` 能力键生效；默认浏览器不可解析、URI 不是网页或属于浏览器下载链接时保持原行为。弹幕长度 Hook 在任一条管线锚点缺失或安装失败时卸载已安装的 Hook 并抛出初始化错误，保持应用原状。语音唤醒解析失败或数值越界时按策略夹取并输出合法 JSON，不抛异常给宿主。

当前适配基于手机 `b40f8eee` 上的全局搜索 `13.1.0.121042`、Analytics `6.33.0`、常用语 `5.8.1`、弹幕通知 `3.0.0.260609`、下载管理程序 `137.26.07.800040`、下载管理 `126.10.08.806009`、小爱翻译 `5.14.5.40`、语音唤醒 `10.0.19.0-xiaomi`。实现优先固定当前类与成员签名，未做跨版本模糊兜底；应用更新后若锚点缺失，Hook 初始化失败并保持应用原状，需要按新版本重新核对。

## 验证范围

策略单元测试覆盖默认浏览器链接与能力判定、常用语与剪贴板条目合并、弹幕换行/代理对截断与系统截断对照、`.xlDownload` 路径判定、语音唤醒精度夹取与响应 JSON 格式。模块在 JDK 25 下离线通过 `:hook:testDebugUnitTest`、`:app:testDebugUnitTest` 与 `assembleDebug`。调试 APK 已安装到手机 `b40f8eee`（`versionCode=31`、`versionName=1.18.0`，`lastUpdateTime=2026-12-21 22:00:32`），但未重启目标应用或操作屏幕，全部功能的运行时生效尚未实机验证；弹幕长度完整管线、下载详情字段清空与小爱翻译能力方法影响面需在真机重启对应应用后重点确认。

## 集成与维护

Hook 实现在 `hook/.../quicksearch/`、`analytics/`、`phrase/`、`barrage/`、`downloads/`、`downloadsui/`、`aivision/`、`voicetrigger/`，对应 `QuickSearchLoad`、`AnalyticsLoad`、`PhraseLimitLoad`、`BarrageLoad`、`DownloadsLoad`、`DownloadsUiLoad`、`AiVisionLoad`、`VoiceTriggerLoad` 登记到 `HookEntryRegistry`；作用域由 `hook/src/main/resources/META-INF/xposed/scope.list` 与各 `BaseLoad.targetPackages` 同步。配置声明位于 `app/.../ui/screen/features/AppExtrasSpecs.kt`，页面归属与搜索路径由 `FeatureCatalog.kt` 登记，经 `AppSubPage.kt` 与 `CatalogPageActivity.kt` 路由；中英文资源分别位于 `values/extraapps.xml` 和 `values-en/extraapps.xml`，常用语限制文案位于 `strings.xml`。

配置键必须与对应 `BaseHook.key` 保持一致；`Barrage` 的四个开关共用一个目标包，由各独立 Hook 分别检查启用状态；`VoiceTrigger` 的精度滑块依赖「允许无网录入唤醒词」。移除某一项时，应同步清理配置声明、目录条目、搜索映射、Load、注册表、作用域、文案与对应文档。
