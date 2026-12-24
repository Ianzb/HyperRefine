# 桌面原生功能：无字模式抽屉标题 / 隐藏举报入口

本篇记录系统桌面的原生（Dart AOT）功能：开启「无字模式」时在应用抽屉保留应用标题，以及隐藏部分应用卸载对话框中的「举报该应用」入口。入口均位于首页「核心系统」分组 → **系统桌面**（`KEY_MULTITASK_HOME` 页）的无标题分区，默认关闭，目标进程均为 `com.miui.home` 主进程，目标库 `libapp.so`（Flutter + Dart AOT，无 Java 入口）。

## 无字模式抽屉显示标题

- 配置键 `home_show_drawer_titles_in_no_word`，默认 `false`；开启或关闭后由运行期镜像与原生补丁即时应用或恢复，无需重启桌面。
- 桌面 Dart AOT 站点通过固定指令骨架 + 易变字段通配的模板定位，不维护逐构建签名表。该功能登记 4 个模板站点，由功能级多站点事务整组写入，全有或全无：
  1. `_getTopPadding`：无字模式下跳过顶部 padding 归零，但对非抽屉图标保持原生归零；补丁改为读取 widget 配置并检查自定义配置标志，仅抽屉网格 / 抽屉搜索推荐等自定义配置继续原本的 padding 计算路径，工作区、文件夹与底栏图标仍返回 0。
  2. `_buildTextWidget` 早期分支：无字模式下仅自定义配置（抽屉）组件继续构建标题，其他组件仍走原生空 widget 返回路径；补丁替换早期条件分支骨架并通过 `CopyBitsFrom` / `RetargetBranch` 派生随构建变化的栈偏移、加载偏移与分支目标。
  3. `_buildTextWidget` 第三处 `!isNoWord` 判断：标题 widget 始终按非无字路径构建；固定精确补丁。
  4. `_buildTextWidget` 配置读取链校验：核对 widget `+0x17` 指向配置对象并读取 `+0xb` 自定义配置布尔值的指令骨架；仅校验不写入字节，布局不符时整功能拒绝写入。
- 模板由固定指令骨架与易变字段掩码组成：相对分支/调用位移、加载偏移等随构建或内联位置变化的字段通配，操作码与寄存器等语义骨架保持精确。
- 每个站点必须整库唯一命中，且 4 个站点地址互不重复。模板命中后按每项补丁的掩码期望校验实际指令字，按固定规则、`RetargetBranch` 或 `CopyBitsFrom` 派生替换值，并捕获实际原值供恢复使用；任一字不匹配、派生失败或替换值等于当前字都整功能拒绝，不写入任何字节。校验站点在应用前按模板掩码重新核对目标指令字。
- 部分站点命中、任一站点多命中或站点地址重复均判定冲突并拒绝写入，上报 `UNSUPPORTED`；全部站点未命中按未知构建跳过并上报 `UNSUPPORTED`。配置校验站点缺失同样按部分命中冲突处理。
- 关闭开关执行反向事务，按捕获的实际原值恢复原始指令；`Mixed` / `Unknown` 状态 fail-closed 永久停写。

## 隐藏举报入口

- 配置键 `home_title_hide_report_text`，默认 `false`；开启或关闭后由运行期镜像与原生补丁即时应用或恢复，无需重启桌面。
- 目标为 Dart AOT 函数 `UninstallController._shouldShowReport`，用于部分应用卸载对话框控制「举报该应用」入口是否显示。
- 模板由固定 36 字节（9 条指令）骨架精确定位，跨手机、平板与旧版样本唯一命中；命中后按两个固定补丁把函数入口改写为返回 Dart AOT false 单例（`add x0, x22, #0x30; ret`），仅隐藏举报入口，不改变其他卸载按钮、弹窗布局与卸载流程。
- 单站点事务在应用前校验站点唯一命中、指令字期望与原值捕获；任一步失败均整功能拒绝并回滚，不写入任何字节。关闭开关按捕获的实际原值恢复原始指令；`Mixed` / `Unknown` 状态 fail-closed 停写。

## 配置镜像

原生侧同时解析 `home_hide_recents_world_circulate`、`home_show_drawer_titles_in_no_word` 与 `home_title_hide_report_text`，写入两份配置文件（设备保护目录与外部回退目录）并带 `updated_at`；缺任一键时该项按关闭处理，重复键或非法布尔值使整份文件非法。Kotlin 侧 `HomeNativeConfigMirror` 按三开关状态复用或推进版本，任一开关变化都会生成更新版本并镜像到本地、远程与设备保护副本。

## 诊断证据

- 原生侧在初始化、模块载入、配置监听、JNI 启停、看护补救与 fail-closed 时更新固定路径诊断文件 `/data/user_de/0/com.miui.home/files/hyperrefine-native-diag.txt`：写入前先取得写锁并在锁内生成快照，同进程通过同目录临时文件原子替换当前快照；新进程先备份已有上一进程快照，将旧当前快照轮换为上一进程快照，再把临时文件替换为当前快照，替换失败时恢复当前与上一份快照并清理临时与备份文件，任一步失败都保留已有两份快照。内容不超过 8 KiB，包含触发来源、时间戳、进程号、fail-closed 标志、三个功能的开关 / 真实状态 / 应用标志 / 模块 `base` 与可执行段范围，以及每条已应用补丁的地址、原始指令字与替换指令字；诊断文件写入失败仅记录一次日志，不影响补丁与恢复流程。
- 原生应用事务成功后在 `NativeHook` 日志中逐条记录 `AOT: <feature> [apply] verified patch i/n addr=... original=... replacement=...`，恢复仍记录原有恢复与回滚日志。
- Kotlin 侧在桌面主进程就绪与偏好变化时记录 `HomeDiagnostics: trigger=...` 快照，包含桌面版本、进程号、模块文件大小与修改时间、原生库是否加载，以及三个开关的偏好值与原生真实状态；原生库未加载时状态如实记录为 `BRIDGE_UNAVAILABLE`。
- 桌面异常退出后可将 tombstone 的故障地址、`libapp.so` 映射基址与本文件或日志中的 `base` / 补丁地址逐条比对，核对异常时启用的功能与指令位置；诊断记录只用于核对事实，不代替 tombstone 与其他模块加载情况判定归因。

## 文件

- `hook/src/main/rust/nativehook/src/lib.rs`（`AOT_SIGNATURES`、`HOME_FEATURE_SPECS`、`select_unique_feature_sites`、`select_signature_plan`、`resolve_template_site`、`apply_template_sites`、`rewrite_concrete_patches`、`probe_concrete_outcome`、三键配置解析、看护与 JNI）
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeKeys.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeDiagnostics.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeDrawerTitlesHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeHideReportTextHook.kt`
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/home/HomeLoad.kt`（`HomeNativeFeatureRuntime` 运行期控制、有界重试与诊断快照）
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/nativehook/NativeHomeBridge.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/prefs/HomeNativeConfigMirror.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/FeatureCatalog.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/FeatureSpecs.kt`

## 验证

- Rust 单测覆盖：
  - 抽屉模板在平板、手机与旧版样本指令窗口及合成易变字段上的唯一命中；
  - 未知固定骨架、部分站点命中（含缺少配置校验站点）、站点多命中与站点地址重复的冲突或拒绝；
  - 主计划与页尾回退计划选择、无可用单页计划拒绝；
  - 结构掩码、`RetargetBranch` 与 `CopyBitsFrom` 派生校验，非法掩码/派生组合与非法分支范围拒绝；
  - 举报入口 9 条指令模板在平板、手机与旧版样本窗口上的唯一命中、固定 2 条补丁期望与替换校验、单站点拒绝与恢复；
  - 模板解析捕获具体原值、掩码期望不符预检零写入、校验站点内容不符拒绝写入；
  - 多站点事务成功（4 站点 / 32 条具体补丁）、加写失败、回读失败回滚与页权限恢复失败回滚；
  - 已应用补丁的逐条指令布局日志、诊断快照字段与长度上限、诊断文件原子替换与超限拒写、轮换失败保留当前与上一份快照、当前快照替换失败回滚两份快照，以及并发写入时快照在写锁内生成且后写者按顺序更新当前与上一份快照；
  - 三键配置解析（缺键按关闭、重复键/非法值拒绝）、功能级应用状态、保护区间聚合与清理。
- 离线样本验证：对平板、手机与旧版 `libapp.so` 样本扫描，抽屉 4 个模板与举报入口模板均唯一命中，抽屉 4 站点地址互不重复，32 条具体补丁与举报入口 2 条补丁的页内布局、掩码与替换校验通过。
- 真机验证：安装新 APK、开启开关并重载桌面进程后，`NativeHook` 日志应出现 `home: feature=drawer_titles patch applied & verified (32/32) across 4 site(s)` 或 `home: feature=hide_report patch applied & verified (2/2) across 1 site(s)` 与状态 `APPLIED`；随后在桌面开启无字模式并打开应用抽屉核对标题，工作区、文件夹与底栏图标名称仍隐藏；在卸载对话框核对「举报该应用」入口隐藏且其他选项正常。

## 已知限制

- 模板仅匹配受校验的固定骨架与易变字段范围；桌面构建升级若改变固定骨架、结构掩码或补丁期望位，会安全跳过并上报 `UNSUPPORTED`，不写入任何字节。
- 抽屉站点命中位于页尾、主计划不满足单页写入时，仅当签名声明的回退计划可用且校验通过才写入；否则拒绝写入。
- 三个桌面原生功能共用原生库、模板引擎、配置镜像与全局 fail-closed 标记；任一功能进入 `Mixed` / `Unknown` 后原生写保护整体停写。
