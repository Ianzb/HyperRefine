# 系统桌面原生功能

本篇记录系统桌面的原生功能：隐藏最近任务侧边菜单的妙享中心按钮、无字模式抽屉显示标题、隐藏部分应用卸载对话框的举报入口、长按菜单分享应用、长按菜单分别隐藏系统入口、快捷菜单柔光玻璃，以及平板底栏固定应用与最近任务数量调整。入口均位于首页「核心系统」分组 → **系统桌面**（`KEY_MULTITASK_HOME` 页），默认关闭，目标进程均为 `com.miui.home` 主进程。除分享应用的外发组件与快捷菜单柔光玻璃的引擎入口外，目标库为 `libapp.so`（Flutter + Dart AOT）；快捷菜单柔光玻璃另在 `libhyper_os_flutter.so` 官方引擎入口安装原生 hook。当前功能集合共 14 个开关，适配版本集合覆盖 8.01.03.308、311、330、338、339、343、344、1029、1032（`MiuiHome_eaa4f2be`）、1036、1383、1675 共 12 个桌面安装包；版本集合维护与新增包适配流程见「版本适配维护」。

## 隐藏最近任务妙享中心按钮

- 配置键 `home_hide_recents_world_circulate`，默认 `false`；开启或关闭后由运行期镜像与原生补丁即时应用或恢复，无需重启桌面。
- 目标为 Dart AOT 函数 `ApplicationConfig.isSupportRecentsMenuEnterWorldCirculate`，作用为最近任务侧边菜单不生成妙享中心（WorldCirculate）按钮。
- 模板覆盖完整 29 条指令（116 字节）函数骨架：入口 helper 调用 `BL imm26` 与 5 处字段加载 `LDR imm12` 为易变字段通配，prologue、条件分支、false 返回路径与 epilogue 精确校验；在手机、平板、当前 12 个版本样本与旧版样本上均唯一命中。
- 补丁为单条 4 字节指令：通过 `BranchToOffset { target_offset: 0x38 }` 把 offset 12 的首个条件分支（`tbnz w0, #4, ...`）派生为跳转到模板内原有 false 返回路径的无条件分支，保留原 prologue、helper 调用与函数返回序列；false 返回路径返回 Dart AOT false 单例（`add x0, x22, #0x30`）。单条指令写入不跨页，也不存在多条指令分次写入的中间态。
- 模板仅在完整骨架唯一命中且补丁字期望匹配时写入；未知布局直接按未知版本跳过并上报 `UNSUPPORTED`，不写入任何字节。关闭开关按捕获的实际原值恢复原始指令；未知指令值、不可读或恢复时混合态按原生规范 fail-closed 永久停写。

## 无字模式抽屉显示标题

- 配置键 `home_show_drawer_titles_in_no_word`，默认 `false`；开启或关闭后由运行期镜像与原生补丁即时应用或恢复，无需重启桌面。
- 桌面 Dart AOT 站点通过固定指令骨架 + 易变字段通配的模板定位，不维护逐构建签名表。该功能登记 4 个模板站点，由功能级多站点事务整组写入，全有或全无：
  1. `_getTopPadding`：无字模式下跳过顶部 padding 归零，但对非抽屉图标保持原生归零；补丁改为读取 widget 配置并检查自定义配置标志，仅抽屉网格 / 抽屉搜索推荐等自定义配置继续原本的 padding 计算路径，工作区、文件夹与底栏图标仍返回 0。
  2. `_buildTextWidget` 早期分支：无字模式下仅自定义配置（抽屉）组件继续构建标题，其他组件仍走原生空 widget 返回路径；补丁替换早期条件分支骨架并通过 `CopyBitsFrom` / `RetargetBranch` 派生随构建变化的栈偏移、加载偏移与分支目标。
  3. `_buildTextWidget` 第三处 `!isNoWord` 判断：标题 widget 始终按非无字路径构建；固定精确补丁。
  4. `_buildTextWidget` 配置读取链校验：核对 widget `+0x17` 指向配置对象并读取 `+0xb` 自定义配置布尔值的指令骨架；仅校验不写入字节，布局不符时整功能拒绝写入。
- 该功能登记主布局（4 站点）与 1675 替代布局（4 站点：TOP / EARLY 1675 变体 + 共享 THIRD / CONFIG）。选择时扫描主布局与替代布局：只有一个布局完整命中时采用该布局；两个布局同时完整命中、任一站点多命中或地址重复、没有任何完整布局但存在部分命中，均按冲突拒绝写入。
- 1675 替代布局的两个变体仅在 1675 命中：TOP 模板覆盖 21 条指令（84 字节，起始于 `_getTopPadding+0xc`），以 `mov x17,#0x11b` 作为字段偏移漂移的判别词；EARLY 模板覆盖 22 条指令（88 字节，起始于 `_buildTextWidget+0xc`），包含以未缩放偏移结构掩码校验的 `STUR` 期望位。两者沿用 `CopyBitsFrom`、`RetargetBranch` 与固定补丁派生并捕获实际原值；THIRD 与 CONFIG 校验站点在 1675 仍由原模板命中。
- 模板由固定指令骨架与易变字段掩码组成：相对分支/调用位移、加载偏移等随构建或内联位置变化的字段通配，操作码与寄存器等语义骨架保持精确。
- 每个站点必须整库唯一命中，且 4 个站点地址互不重复。模板命中后按每项补丁的掩码期望校验实际指令字，按固定规则、`RetargetBranch`、`CopyBitsFrom` 或 `BranchToOffset` 派生替换值，并捕获实际原值供恢复使用；任一字不匹配、派生失败或替换值等于当前字都整功能拒绝，不写入任何字节。校验站点在应用前按模板掩码重新核对目标指令字。
- 部分站点命中、任一站点多命中或站点地址重复均判定冲突并拒绝写入，上报 `UNSUPPORTED`；全部站点未命中按未知构建跳过并上报 `UNSUPPORTED`。配置校验站点缺失同样按部分命中冲突处理。
- 关闭开关执行反向事务，按捕获的实际原值恢复原始指令；已应用期间发现部分指令还原且全部字仍为原始值或替换值时，在修复预算内逐字校验并事务补齐；出现未知指令值、不可读或恢复时仍为混合态则 fail-closed 停写。

## 隐藏举报入口

- 配置键 `home_title_hide_report_text`，默认 `false`；开启或关闭后由运行期镜像与原生补丁即时应用或恢复，无需重启桌面。
- 目标为 Dart AOT 函数 `UninstallController._shouldShowReport`，用于部分应用卸载对话框控制「举报该应用」入口是否显示。
- 模板覆盖完整 35 条指令（140 字节）函数骨架：2 处对象池加载字段（`ADD imm12` / `LDR imm12`）与尾部 helper 调用 `BL imm26` 为易变字段通配，prologue、参数检查分支、字段读取与 epilogue 精确校验；在手机、平板、当前 12 个版本样本与旧版样本上均唯一命中。
- 补丁为单条 4 字节指令：将 offset 0x78（120）的正常返回出口 `eor x0, x1, #0x10` 替换为 `add x0, x22, #0x30`（Dart AOT false 单例）。函数所有正常返回路径都经过该出口，补丁保留 prologue、参数检查与 epilogue，仅隐藏举报入口，不改变其他卸载按钮、弹窗布局与卸载流程；单条写入不跨页且不存在多字撕裂窗口。
- 单站点事务在应用前校验站点唯一命中、指令字期望与原值捕获；任一步失败均整功能拒绝并回滚，不写入任何字节。关闭开关按捕获的实际原值恢复原始指令；未知指令值、不可读或恢复时混合态 fail-closed 停写。

## 长按菜单分享应用

- 配置键 `home_long_press_share_app`，默认 `false`，手机与平板均支持；开启或关闭后即时应用或恢复，无需重启桌面。
- 菜单入口与点击放行：功能登记 2 个模板站点，由功能级多站点事务整组写入，全有或全无：
  1. `ValidShareAppShortcutMenu.isValid` 完整 168 字节（42 条指令）骨架，将 offset 160 的 Dart false 单例 `add x0, x22, #0x30` 精确替换为 Dart true 单例 `add x0, x22, #0x20`（编码 `0x910082c0`），仅放行长按菜单的「分享应用」项，不改变其余菜单项、布局、图标或动画。
  2. `ValidShareAppShortcutMenu.onItemClick` 点击处理窗口（function + 0xb4 .. + 0x16c，184 字节 / 46 条指令），将 offset 0x10 的点击状态门 `tbnz` 经 `BranchToOffset { target_offset: 0x24 }` 改为无条件分支直达后续处理，将 offset 0x48 的文件空值退出分支改为跳往 0x50，同时保留原续体修正。在 1383 上，旧方案只修改 0x4c，文件对象为空时更早退出。2026-12-26 真机点击已进入模块 Activity 并弹出系统分享面板。两个模板在当前 12 个版本样本上均唯一命中，单站点内补丁位于同一页；1675 的 `libapp_launcher.so` 仍导入 `Scene_start_activity` 与所需的 `Intent_*` / `ComponentName_unflatten_from_string` 符号。
- 点击链路：官方 `shareApk` 经 Flutter Rust Bridge 进入 `libapp_launcher.so`，使用系统 `Scene_start_activity` 原生 Binder 启动，绕过 Java `Context` / `Activity` 框架方法。原生库在功能生效前通过 `dl_iterate_phdr` 遍历已加载模块，在内存 ELF 动态段（`DT_SYMTAB` / `DT_STRTAB` / `DT_GNU_HASH`）中解析 `libhyper_os_ui_public.so` 的 `Scene_start_activity` 与 `libhyper_os_schema_public.so` 的 `Intent_get_*`、`Intent_set_component`、`ComponentName_unflatten_from_string`（不调用 `dlopen`，避免注入命名空间差异），仅接受已定义且位于模块加载映射内的符号；系统库未加载时等待，符号缺失或 hook 安装失败时保留菜单模板不写入并上报失败（fail-closed）。
- 原生 hook 仅安装在 `Scene_start_activity` 入口，trampoline 保存参数寄存器、`x18`、`x30` 与 `x8` 返回缓冲，调用无分配、无日志的后端判断；仅当功能开关开启、补丁已应用且状态为 `APPLIED` 时检查 Intent：要求 data / component 为空、extras 非空、flags 为 1、action 为 `android.intent.action.SEND`、type 为 `application/vnd.android.package-archive`。匹配后把 component 设置为 `cn.ianzb.hyperrefine/cn.ianzb.hyperrefine.share.ShareApkActivity`，保留原 action、type、flags 与 extras（含目标包名），其余 Intent 原样放行。`Intent_set_component` 接管 `ComponentName` 所有权，调用后不再单独释放。
- 外发组件：`ShareApkActivity` 为透明无历史、不进入最近任务的导出 Activity，校验发起方包名为空或属于 `com.miui.home` / `android` / 模块自身，拒绝携带 data、clipData 或 `EXTRA_STREAM` 的请求，读取 `android.intent.extra.PACKAGE_NAME`（米分享包名额外键存在时必须一致）并经包名格式校验；只通过 `PackageManager` 解析当前已安装应用的 `ApplicationInfo.sourceDir` 基础 APK，不接受外部传入路径。分包应用仅提供基础安装包；应用不存在、已卸载或 APK 不可读时提示并结束。
- 文件授权：`ShareApkProvider` 非导出且 `grantUriPermissions=true`，仅接受 `content://cn.ianzb.hyperrefine.shareapk/apk/<包名>` 的只读打开请求；`openFile` 仅允许 `r` 模式并重新通过 `PackageManager` 解析应用，`query` 仅返回显示名与大小，插入/删除/更新均拒绝。分享 Intent 使用 `ACTION_SEND`、APK MIME、`EXTRA_STREAM` content URI、`ClipData` 与 `FLAG_GRANT_READ_URI_PERMISSION`，仅向系统分享面板选中的应用授予临时只读权限。
- 关闭开关恢复原始菜单指令并移除 `Scene_start_activity` hook；hook 移除失败时保留安装但由状态门控直通原函数。系统 API 等待、符号缺失、hook 失败、未知版本或模板冲突均不影响其他桌面功能。

## 长按菜单隐藏系统按钮

- 系统桌面 → 长按菜单子页上方为分享应用与柔光玻璃背景，下方「隐藏菜单项」保留 7 个独立开关。配置键 `home_shortcut_hide_app_details`、`home_shortcut_hide_uninstall`、`home_shortcut_hide_small_window`、`home_shortcut_hide_split_screen`、`home_shortcut_hide_icon_size`、`home_shortcut_hide_edit`、`home_shortcut_hide_delete`，均默认 `false`，手机与平板通用；开启或关闭后由运行期镜像与原生补丁即时应用或恢复，无需重启桌面。分享应用继续由 `home_long_press_share_app` 控制显示，不新增隐藏分享开关。
- 目标为应用长按快捷菜单 7 个系统入口各自的 Dart AOT `Valid*.isValid`。模板定位对应函数窗口，将唯一的 true 出口（或另一分支出口）替换为 Dart false 单例（`add xN, x22, #0x30`），使该入口不进入菜单列表；不修改描述符、其他菜单项、布局、图标与点击逻辑。无效项不会加入菜单列表，隐藏后不生成该菜单项本身，是否残留间距以真机验收为准。
- 7 个隐藏模板（函数内相对偏移）：

| 开关 | 目标函数 | 模板窗口（字节 / 指令） | 补丁 |
| --- | --- | --- | --- |
| 隐藏应用信息 | `ValidAppDetailsShortcutMenu.isValid` | 68 / 17 | `+0xb4` `add x1,x22,#0x20` → false |
| 隐藏卸载 | `ValidUninstallShortcutMenu.isValid` | 56 / 14 | `+0x178` `eor x1,x3,#0x10` → false |
| 隐藏小窗 | `ValidSmallWindowShortcutMenu.isValid` | 60 / 15 | `+0x4a8` true → false；`+0x4bc` 条件调用 `BL` → false |
| 隐藏分屏 | `ValidMultipleSmallWindowShortcutMenu.isValid` | 48 / 12 | `+0x604` true → false；`+0x60c` `ldur` → false |
| 隐藏图标大小 | `ValidAppIconSizeShortcutMenu.isValid` | 60 / 15 | `+0x154` `eor x1,x3,#0x10` → false |
| 隐藏编辑 | `ValidEditShortcutMenuItem.isValid` | 284 / 71 | `+0x10c` true → false；窗口从函数前 4 字节起，以相邻函数末尾 `B` 的 opcode 掩码区分同构函数，不覆盖分享应用补丁 |
| 隐藏删除 | `ValidDeleteShortcutMenuItem.isValid` | 56 / 14 | `+0x194` `eor x1,x3,#0x10` → false |

- 模板仅对 12 个版本包间实际出现过差异的字段放宽掩码：`BL` / `B` 的 opcode、`LDR` / `STR` 的 imm12 与未缩放 `LDUR` / `STUR` 的 imm9；补丁期望字除隐藏小窗第二处按 `BL` 结构掩码校验外均为精确匹配。7 个模板在当前 12 个版本包中均恰好 1 次唯一命中，且单站点补丁位于同一页。
- 每个开关独立单站点事务：命中后按补丁掩码校验实际指令并捕获原值，任一字不匹配、站点多命中或地址重复、替换值等于当前字均整功能拒绝并回滚，不写入任何字节；关闭开关按捕获的实际原值恢复，未知指令值或混合态按 fail-closed 停写。每个功能维护独立状态与修复预算，单个开关失败不影响其他桌面功能。
- 隐藏「编辑」或「删除」会同时隐藏小部件快捷菜单中的同名入口：两个 `Valid*` 类由系统菜单与小部件菜单共用；页面副标题已明确说明。其余 5 项系统入口未在小部件菜单构建器中复用。系统菜单在桌面抽屉 / 搜索结果长按中是否共用同一路径需真机确认，若共用则同样生效。

## 快捷菜单柔光玻璃

- 配置键 `home_shortcut_menu_soft_glass`，默认关闭；手机与平板通用。功能由 `libapp.so` Dart AOT 材质判定放行与 `libhyper_os_flutter.so` 官方引擎玻璃入口接管两部分组成，纯原生桌面同样生效。
- Dart AOT 侧四个模板站点同事务应用与恢复：
  - `ShortcutMenu.build` 材质配置区段（30 条指令）将 `isMaterialDisabled` 调用替换为 Dart false，允许快捷菜单启用材质；
  - `ShortcutMenu.build` 背景配置区段（25 条指令）将 `+0x4f` 背板开关设为 Dart true，保留原始半径、场景编号与系统模糊开关；
  - `LayerMaterialState.hasBackdropMaterial`（17 条指令完整函数）将短路分支改为无条件跳转到原有 Dart true 返回路径，使背景材质闸门恒真；
  - `_PopupMenuFolmeAnimationState._isMaterialEffective`（25 条指令完整函数）跳过两处短路返回 Dart false 的闸门，并将材质判定结果改为 Dart true，使超材质判定恒真。
- 引擎侧仅在系统库 `libhyper_os_flutter.so` 已加载后，按运行期指令模板在可执行段内唯一匹配 `Canvas::DrawHyperMaterial`（22 条指令入口骨架）与 `Canvas::FindGlassFilter`（40 条指令入口骨架）；`DrawHyperMaterial` 的保存区与启动语义保持固定，参数寄存器分配、栈帧大小、金丝雀目标寄存器与栈槽偏移按掩码通配；`FindGlassFilter` 的条件分支、调用位移与递归调用位移按掩码通配，其余骨架精确校验。系统库未加载时等待；模板缺失、非唯一命中或地址重复时拒绝写入并上报 `UNSUPPORTED`，hook 安装失败上报 `PATCH_FAILED`，Dart 模板保持不写入（fail-closed）。
- 引擎入口 hook 行为：`DrawHyperMaterial` 替换函数按原 ABI 转发全部参数与返回值，将本次绘制矩形面积（宽高位于矩形 `+8` / `+12`）写入按线程指针索引的固定无锁槽位并更新历史最大面积，调用原函数后恢复槽位；`FindGlassFilter` 替换函数先调用原函数，原结果非空时通过对象虚表 `shared()`（`vptr + 0x10`，AArch64 `x8` sret）复制并保留一份玻璃模板，并计算该滤镜标量与四个参数向量的语义哈希；后续真实玻璃滤镜语义哈希与模板不同且连续两次观测一致时刷新模板（每次引擎加载最多尝试刷新 32 次，克隆后校验失败也计入预算，忽略基类元数据与向量指针地址，旧模板保留到进程结束），以跟踪主题 / 壁纸切换后的玻璃色调；原结果为空、功能已生效且存在模板、当前面积非零并严格小于历史最大面积的 90% 时返回缓存模板，其余情况原样返回空。替换函数常规路径无日志、无分配、无阻塞，线程槽位最多 8 个；模板复制仅在首次捕获与稳定样式变化时分配。
- 生命周期：`libapp.so` 与 `libhyper_os_flutter.so` 加载均由模块加载回调无锁推进加载代次并唤醒看护线程；Dart 模板写入且状态为 `APPLIED` 后才开启玻璃注入，关闭开关时恢复 Dart 指令、关闭注入并移除两个引擎 hook（移除失败时保留安装但由注入开关门控直通原函数）。看护线程在已应用状态下确认引擎 hook 就绪，缺失时恢复菜单模板，并输出模板捕获或刷新日志；引擎映射变化时清空陈旧 hook 状态、模板与刷新状态后重新定位。全局 fail-closed 置位时立即关闭注入。
- 当前 12 个版本样本均能唯一定位四处 Dart 模板；手机（8.01.03.1383 / OS4.0.8.0，引擎库 `18,968,112` 字节）与平板（8.01.03.1383 / OS4.0.6.0，引擎库 `18,882,704` 字节）两份 `libhyper_os_flutter.so` 上 `FindGlassFilter` 与 `DrawHyperMaterial` 模板均唯一命中，`DlGlassImageFilter` 虚表 `shared()` 槽位与 `x8` sret 布局一致。未知构建、骨架不符、站点缺失或冲突按 fail-closed 跳过并保留原行为。

## 平板底栏应用数量

- 配置键 `home_tablet_dock_unlock_apps`，默认 `false`，仅平板可用（`deviceScope = PAD`，配置镜像在手机与折叠屏上按关闭处理，页面开关灰显）。
- 目标为 `HotSeatsConstants2.hotseatMaxFixedCount` 的平板分支与 `HotseatsList._migrateOverflowFixedToWorkspaceIfNeeded` 迁移阈值，允许平板底栏固定应用上限为 9：
  - 新版布局模板覆盖 88 字节（22 条指令）函数窗口，将 offset 52 的 `BL`（`isQsbOn` 判断）替换为 Dart false 单例，使平板分支返回 9；
  - 旧版布局模板覆盖 56 字节（14 条指令）窗口，将 offset 32 的 `movz #5` 精确改为 `movz #9`；
  - 共享迁移模板覆盖 80 字节（20 条指令），将 offset 28 的阈值比较 `cmp #5` 改为 `cmp #9`，并将 offset 56 的 `movz #5` 改为 `movz #9`，避免第 6～9 个固定应用被官方迁移逻辑移回工作区。
- 新版、旧版与 1675 布局采用互斥替代组选择：主布局为新版容量模板 + 迁移模板，替代布局为旧版容量模板 + 迁移模板、新版容量模板 + 1675 迁移变体。每个布局必须完整且唯一命中；多个布局同时完整命中、部分站点命中且无完整布局、站点多命中或地址重复均判定歧义并拒绝写入，只有完整且唯一的布局才整组事务写入。1675 迁移变体覆盖 76 字节（19 条指令）窗口，将 `cmp #5` 改为 `cmp #9` 并同步把迁移队列长度 `#5` 改为 `#9`，仅在 1675 命中。9 个固定应用的图标尺寸、间距、占位与布局计算沿用桌面官方实现，不写入桌面数据库或用户布局；关闭开关后恢复官方数量与迁移阈值，已放置在底栏的应用由桌面官方逻辑处理，不会因模块改写而丢失数据。

## 平板底栏最近任务应用数量

- 配置键 `home_tablet_dock_unlock_recents`，默认 `false`，仅平板可用（`deviceScope = PAD`，配置镜像在手机与折叠屏上按关闭处理，页面开关灰显）。
- 目标为 `HotSeatsConstants2.recommendMaxCount` 的平板分支，将最近任务应用上限由 3 提升为 5，同时保持原有排序、去重、应用关闭后的更新与图标更新逻辑：
  - 新版布局模板覆盖 80 字节（20 条指令），将 offset 56 的 `BL`（`isQsbOn` 判断）替换为 Dart false 单例，并将 offset 64 的 `movz #3` 精确改为 `movz #5`；
  - 旧版布局模板覆盖 88 字节（22 条指令），将 offset 60 的 `BL` 替换为 Dart false 单例，并将 offset 68 的 `movz #3` 改为 `movz #5`。
- 新旧布局同时命中按歧义拒绝；该功能与固定应用数量功能各自独立开关、独立事务，可单独或同时开启。同时开启时仅修改官方容量常量，由桌面官方布局逻辑在固定应用区域与最近任务区域之间分配空间，不额外创建 Dock 或覆盖层，也不改变系统最近任务页面。关闭后恢复官方上限，最近任务为空、不足、超出或应用关闭时均沿用官方状态处理。

## 配置镜像

原生侧解析全部 14 个桌面配置键：`home_hide_recents_world_circulate`、`home_show_drawer_titles_in_no_word`、`home_title_hide_report_text`、`home_long_press_share_app`、`home_shortcut_menu_soft_glass`、`home_tablet_dock_unlock_apps`、`home_tablet_dock_unlock_recents` 与 `home_shortcut_hide_app_details`、`home_shortcut_hide_uninstall`、`home_shortcut_hide_small_window`、`home_shortcut_hide_split_screen`、`home_shortcut_hide_icon_size`、`home_shortcut_hide_edit`、`home_shortcut_hide_delete`，写入设备保护目录与外部回退目录两份配置文件并带 `updated_at`；缺键按关闭处理，重复键或非法布尔值使整份文件非法。Kotlin 侧 `HomeNativeConfigMirror` 按 14 个开关状态与设备类型复用或推进版本，任一开关变化都会生成更新版本并镜像到本地、远程与设备保护副本；平板底栏两项在非平板设备上同步为关闭。

## 加载与看护

- 目标库（`libapp.so` 与快捷菜单玻璃所需的 `libhyper_os_flutter.so`）被宿主加载时，模块加载回调只无锁记录待应用状态并唤醒看护线程，不读取配置、不定位模板也不写入指令；配置同步、模板定位、补丁应用、恢复、系统 API 解析、内联 hook 安装与诊断持久化均由看护线程或 JNI 调用在同步锁内执行，避免与宿主动态链接器锁嵌套。
- 看护线程每次唤醒先检查 fail-closed 状态，再按当前开关与真实状态应用、检查或恢复；全部关闭且无已应用补丁时等待事件唤醒，开启或存在已应用补丁时按 1 秒节拍看护。分享应用与快捷菜单柔光玻璃在已应用状态下分别确认原生 hook / 引擎 hook 仍就绪，如丢失则恢复对应菜单模板。
- 各功能独立状态、独立修复预算与失败隔离：每个功能维护自己的补救预算、退避与冷却计数，单个功能的签名缺失、歧义、补丁失败或分享系统 API 不可用只影响自身状态，不连带其他桌面功能（例如分享应用的等待或失败不会阻塞快捷菜单柔光玻璃的写入）。已应用功能被外部整体还原，或部分还原且全部字仍严格为 `original` / `replacement` 时，看护线程在各自预算内执行同事务重写：整体还原重打，部分还原逐字校验后补齐到完整 `replacement`，写入后回读并按权恢复，失败按操作前实际观测值回滚，补齐成功前如实上报失败态并记录 `watchdog-repair-mixed` / `watchdog-repair-mixed-failed` 诊断事件。仅当出现既非原始值也非替换值的未知指令、目标不可读、映射变化未确认，或关闭恢复时仍为 `Mixed` / `Unknown`，才置位全局 fail-closed 停止写入。

## 诊断证据

- 原生侧在初始化、模块载入、配置监听、JNI 启停、看护补救与 fail-closed 时更新固定路径诊断文件 `/data/user_de/0/com.miui.home/files/hyperrefine-native-diag.txt`：写入前先取得写锁并在锁内生成快照，同进程通过同目录临时文件原子替换当前快照；新进程先备份已有上一进程快照，将旧当前快照轮换为上一进程快照，再把临时文件替换为当前快照，替换失败时恢复当前与上一份快照并清理临时与备份文件，任一步失败都保留已有两份快照。内容不超过 8 KiB，包含触发来源、时间戳、进程号、fail-closed 标志、14 个功能的开关 / 真实状态 / 应用标志 / 模块 `base` 与可执行段范围，以及每条已应用补丁的地址、原始指令字与替换指令字；超出预算时截断并标记，诊断文件写入失败仅记录一次日志，不影响补丁与恢复流程。
- 原生应用事务成功后在 `NativeHook` 日志中逐条记录 `AOT: <feature> [apply] verified patch i/n addr=... original=... replacement=...`，恢复仍记录原有恢复与回滚日志；分享原生 hook 与玻璃引擎 hook 记录安装、移除、等待、失败分类与模板留存日志。
- Kotlin 侧在桌面主进程就绪与偏好变化时记录 `HomeDiagnostics: trigger=...` 快照，包含桌面版本、进程号、模块文件大小与修改时间、原生库是否加载，以及 14 个开关的偏好值与原生真实状态；原生库未加载时状态如实记录为 `BRIDGE_UNAVAILABLE`。
- 桌面异常退出后可将 tombstone 的故障地址、`libapp.so` 映射基址与本文件或日志中的 `base` / 补丁地址逐条比对，核对异常时启用的功能与指令位置；诊断记录只用于核对事实，不代替 tombstone 与其他模块加载情况判定归因。

## 文件

- `hook/src/main/rust/nativehook/src/lib.rs`（`AOT_SIGNATURES`、14 功能模板与替代布局选择、`HOME_FEATURE_SPECS`、分享系统 API 解析与 `Scene_start_activity` hook、玻璃引擎指令模板匹配与 `DrawHyperMaterial` / `FindGlassFilter` hook、事务写入、看护与 JNI）
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeKeys.kt`、`HomeFeaturePolicy.kt`、`HomeShareContract.kt`、`HomeSharePolicy.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeDiagnostics.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeShareAppHook.kt`、`HomeShortcutHideHook.kt`、`HomeShortcutMenuSoftGlassHook.kt`、`HomeTabletDockAppsHook.kt`、`HomeTabletDockRecentsHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeLoad.kt`（14 功能运行期控制、设备准入、有界重试与诊断快照）
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/nativehook/NativeHomeBridge.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/share/ShareApkActivity.kt`、`ShareApkResolver.kt`、`ShareApkProvider.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/prefs/HomeNativeConfigMirror.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/FeatureSpecs.kt`、`catalog/SystemUiCatalog.kt`

## 验证

- Rust 单测覆盖：
  - 世界妙享 29 条指令与举报入口 35 条指令完整函数模板在多个真实样本窗口及合成易变字段上的唯一命中，固定骨架、内部布局与返回路径变更拒绝；分享应用 42 / 46 条指令与快捷菜单 30 / 25 / 17 / 25 条指令模板及补丁契约校验（含 `BranchToOffset` 派生、NOP 与 Dart true 常量替换）；
  - 7 个隐藏模板的精确补丁契约、易变掩码范围与唯一命中，真实样本窗口上的补丁应用 / 关闭恢复、期望字不符零写入与未知窗口拒绝；
  - 抽屉模板在平板、手机、旧版与 1675 样本指令窗口及合成易变字段上的唯一命中；1675 的 TOP / EARLY / 迁移变体补丁契约与派生结果、旧模板拒绝 1675 窗口，以及抽屉与底栏替代布局在旧版、新版、1675 之间完整互斥选择与歧义 / 部分命中拒绝；
  - 未知固定骨架、部分站点命中（含缺少配置校验站点）、站点多命中与站点地址重复的冲突或拒绝；平板底栏新旧布局歧义、仅共享迁移站点命中拒绝与新旧 / 1675 样本选择；
  - 主计划与页尾回退计划选择、无可用单页计划拒绝；
  - 结构掩码、`Fixed` 未缩放偏移结构掩码、`RetargetBranch`、`CopyBitsFrom` 与 `BranchToOffset` 派生校验；底栏固定应用数量与迁移补丁共同应用/恢复、固定与最近任务同时应用并独立恢复；
  - 单条与多站点模板解析捕获具体原值、掩码期望不符预检零写入、校验站点内容不符拒绝写入、多站点事务回滚与页权限恢复；
  - 分享系统 Intent 形状匹配（action / MIME / flags / data / component / extras 边界）、功能生效门控（开关、已应用、状态）、系统 ABI 结果前缀布局；
  - 玻璃引擎指令模板与掩码结构（入口寄存器分配/栈帧通配）、掩码通配扫描、非唯一命中/非法签名拒绝、矩形面积有效性与 90% 注入阈值边界；
  - 14 键配置解析（旧配置缺新键按关闭、重复键/非法值拒绝）、功能级应用状态、保护区间聚合与清理；
  - 已知混合态跨页事务补齐成功（仅补齐被还原的字并逐字回读）、出现未知值时零写入拒绝、页面权限恢复失败时按修复前实际观测值回滚；恢复路径对 `Mixed` / `Unknown` 仍拒绝并 fail-closed。
- 离线样本验证：对当前 12 个 8.01.03 版本（308、311、330、338、339、343、344、1029、1032、1036、1383、1675）扫描，世界妙享、举报入口、分享应用 2 模板、快捷菜单 4 模板、7 个隐藏模板与抽屉 THIRD / CONFIG 站点在各包均唯一命中；抽屉 TOP / EARLY 与底栏迁移旧模板仅在 308–1383、1032 共 11 包唯一命中，对应 1675 变体仅在 1675 唯一命中；固定应用新版容量模板在全部 12 包唯一命中，旧版模板在旧版 / 8.01.02 样本唯一命中；最近任务新版模板在 330–1675 共 10 包唯一命中，旧版模板在 308、311 及旧版 / 8.01.02 样本唯一命中；旧版 / 平板 `libapp.so` 样本覆盖世界妙享、抽屉、举报与底栏模板。全部 12 个 APK 内的 `libapp_launcher.so` 均导入 `Scene_start_activity` 与所需的 `Intent_*` / `ComponentName_unflatten_from_string` 符号，且其 `DT_NEEDED` 均包含 `libhyper_os_ui_public.so`、`libhyper_os_schema_public.so` 与 `libhyper_os_intent_public.so`。真机系统库（8.01.03.1383 / OS4.0.8.0）核实：`Scene_start_activity` 由 `libhyper_os_ui_public.so` 导出，`Intent_*` 与 `ComponentName_unflatten_from_string` 由 `libhyper_os_schema_public.so` 导出（`libhyper_os_intent_public.so` 仅导出小写 `intent_*` C API），内存符号解析器在拉取的两份系统库上命中全部 9 个符号；`libhyper_os_flutter.so` 中 `FindGlassFilter` 与 `DrawHyperMaterial` 运行期指令模板在手机 OS4.0.8.0 与平板 OS4.0.6.0 两份引擎库上均唯一命中，`DlGlassImageFilter::shared()` 虚表槽位（`vptr + 0x10`）与 `x8` sret 返回布局已核对。
- 真机验证步骤与状态：当前 Debug APK 已安装到手机 `b40f8eee` 且设备内哈希与本地一致，桌面进程仍启动于安装之前，需重启桌面或设备加载新包后开启对应开关；核对 `NativeHook` 日志出现对应功能的 `patch applied & verified`（分享应用额外出现 `share native hook installed (Scene_start_activity)`，快捷菜单柔光玻璃额外出现 `glass engine hooks installed (DrawHyperMaterial=... FindGlassFilter=...)` 与 `glass template captured at ...`）与状态 `APPLIED`；随后分别验证长按应用菜单分享（普通桌面 / 抽屉 / 文件夹、平板与手机、分包应用能力边界）、7 个隐藏开关逐项开启后对应菜单入口消失且关闭后恢复（同时核对「编辑」「删除」对小部件菜单的影响与 1675 下抽屉标题 / 平板底栏行为）、快捷菜单柔光玻璃、平板底栏固定应用 9 个与最近任务 5 个、各自关闭恢复以及组合开启。真机结果以设备验收记录为准，静态扫描与本地单测不等同于真机生效。

## 版本适配维护

- 当前桌面版本样本集：8.01.03.308、311、330、338、339、343、344、1029、1032（`MiuiHome_eaa4f2be`）、1036、1383、1675，共 12 个 `com.miui.home` 安装包。样本 APK 与提取的 `libapp.so` 仅作本地离线分析，不纳入版本库。
- 设备实际安装的桌面包更新后，先以只读方式取出当前 `base.apk` 并核对 `versionCode` / `versionName` 与 `libapp.so` 摘要，将其加入样本集并同步更新本节清单与上文适配范围；随后对全部桌面功能模板（当前 27 个：既有 17 个、隐藏模板 7 个、1675 变体 3 个）在新旧全部包上重新扫描，确认每个功能被选中的布局组在每个包内唯一完整命中、补丁期望字校验通过。
- 新包若导致某功能主模板失配，按版本增加替代布局与变体模板，并补充 Rust 契约 / 选择 / 应用恢复单测；不得通过放宽语义骨架掩码、删除旧版本支持或跳过验证来通过扫描。完成代码与文档更新后运行 Rust 单测、Gradle 全量单测与 Debug 构建，真机重载桌面进程后再验收新包上的功能。

## 已知限制

- 模板仅匹配受校验的固定骨架与易变字段范围；桌面构建升级若改变固定骨架、内部布局、结构掩码或补丁期望位，会安全跳过并上报 `UNSUPPORTED`，不写入任何字节。快捷菜单柔光玻璃另依赖 `libhyper_os_flutter.so` 的引擎指令模板与虚表槽位，引擎库未加载时等待，模板未知或冲突时拒绝写入并保持官方渲染行为。
- 符号解析依赖运行期已加载模块的内存 ELF 动态段（`DT_GNU_HASH`）；若目标 ROM 系统库未加载、未导出预期符号或隐藏动态段，分享应用等待或拒绝写入菜单模板，不出现无响应菜单入口。
- 隐藏开关的目标类与中文入口名称的对应关系由符号名、日志字符串与构建顺序高置信推断，仍需在真机上逐项开启确认实际消失的菜单入口；应用图标长按在桌面、抽屉与搜索结果中是否共用同一系统菜单路径同样需真机确认。隐藏「编辑」「删除」会一并隐藏小部件快捷菜单同名入口，已在页面副标题说明。
- 平板底栏数量修改仅调整官方容量常量与迁移阈值；9 个固定应用与 5 个最近任务应用同时开启时的实际宽屏排布、间距与是否存在挤压需在平板横竖屏与不同字体缩放下真机核对，本模块不重写桌面布局算法。
- 14 个桌面原生功能共用原生库、模板引擎、配置镜像与全局 fail-closed 标记；任一功能遇到含未知值的混合态、未知指令、不可读或关闭恢复时的 `Mixed` / `Unknown` 后原生写保护整体停写；仅由原始值 / 替换值组成的部分还原由看护在预算内事务补齐，不触发全局停写。
