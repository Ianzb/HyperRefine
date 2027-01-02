# 相机与相册编辑

相机（`com.android.camera`，基准版本 `6.7.000500.0`）与相册编辑（`com.miui.mediaeditor`，基准版本 `2.12.0.1.4`）的联合功能页。入口：**系统应用 → 相机 / 相册编辑**。

两个目标进程均在 `Application.attach` 完成后安装 Hook，以确保获得 Application 上下文和可加载宿主 Dex 的类加载器。相机侧属性钩子先于其他 DexKit 成员解析安装。

## 相机

| 分区 | 配置键 | 行为 |
| --- | --- | --- |
| 调色盘 | `b3_camera_palette_camera` | 以 `pref_camera_style_edit_panel_type_key` + `PALETTE` 探测入口后，将 `camera.feature.styleVersion` 返回值小于 2 的情况修正为 2；锚点缺失时 fail-closed。 |
| 徕卡 | `b3_camera_leica_ui` | 将徕卡风格界面的静态门禁固定为 true，只影响界面资源与样式。 |
| 徕卡 | `b3_camera_leica_vibrant` | 将普通拍照风格配置调用的设备能力虚门禁及其设备类体系实现固定为 true，启用徕卡生动 / 经典等风格选择。 |
| 传奇一瞬 | `b3_camera_legendary_moment` | 解除模式入口与设备门禁，向模式列表补入 256 模式，为选择页注入 M10-R 第三页；拍摄后按模式处理原片。需要同时勾选相机与相册编辑作用域。 |
| 传奇一瞬 | `b3_camera_m10r_download` / `b3_camera_m10r_uninstall` | 下载、校验、安装或卸载 M10-R 离线模型包（`com.hypermax.m10r`，versionCode 2）；下载固定 URL、大小 74,920,872 字节与 SHA-256，断点续传并在校验通过后由系统安装器安装。已安装 release 高版本时隐藏下载行；非 release 签名且不受信任时提示签名不符。 |
| 水印 | `b3_camera_watermark_unlock` | 强制视频水印、云水印调试与无限制属性为 true，兜底视频水印与调试门禁，并在水印资源缺失时触发重新拷贝。 |
| 水印 | `b3_camera_custom_watermark_*` | 自定义水印厂商与机型；文本为空时保持原始水印。 |
| 拍摄增强 | `b3_camera_hide_composition_guide` | 隐藏智能构图引导视图并跳过构图提示文字下发，不关闭智能构图本身。 |
| 拍摄增强 | `b3_camera_mode_edit_unlock` | 将锁定模式的 `getItemViewType` 返回值从 10 改为 0，并在首屏满 10 个模式时接管跨区拖动，复用原适配器插入 / 移除逻辑。 |
| 进阶解锁 | `b3_camera_unlock_ultra_quality` | 将 JPEG 画质设置页调用的设备能力门禁固定为 true。 |
| 进阶解锁 | `b3_camera_enable_lab` | 通过共享属性钩子让 `camera.lab.options` 返回 true。 |
| 进阶解锁 | `b3_camera_unlock_eye_tracking` | 将 `applyTrackEyeEnable` 使用的单参静态能力检查固定为 true；依赖「启用相机实验室」，两者同时开启时生效。 |
| 隐藏拍摄模式 | `b3_camera_unlock_mode_*`（10 项） | 将各 `*ModuleEntry.support()` 及其设备能力门禁实现固定为 true，解锁 AI 水印、夜景、超级月亮、街拍、电影、拍立得、50MP、文档、分身与证件照模式。 |

启动时若遗留键 `b3_camera_force_cloud_watermark` 为开启，在新键未设置时开启「解锁全部水印」，随后移除遗留键并写入一次性迁移标记。

### 传奇一瞬处理链路

- **选片**：读取 `camera_settings_simple_mode_local_0` 的 `pref_legendary_mode_key`（`M3` / `M9` / `M10R`）。旧选择器仅有两页时注入第三页并替换图标、示例图与文案，应用时写入 `M10R`；页面标题乱码时替换为「相机模拟选择」。
- **成片处理**：拍照完成回调中按标题匹配待处理记录，并在单线程队列中处理原片。M10-R 优先调用已安装且签名可信的模型包 `render` provider；未安装模型包时回退相册编辑 `EditorService` Binder 协议。M3 / M9 始终通过相册编辑服务渲染。
- **协议**：服务 Binder 仅接受相机 UID、`content://media/...` 图片 URI 与合法的 `EditorService` 描述符；按 1（M3 灰度）/ 2（M9）/ 3（M10-R）选择本地处理器，M9 / M10-R 传入本地 LE 17³ LUT。M3 同时定位 XMP `<subimage>` 中的徕卡红标并在输出中恢复红色徽标。
- **替换与元数据**：渲染输出写入原目录临时文件，校验尺寸不超过 1300 万像素上限（M10-R 允许原尺寸）与 M3 灰度后，原子替换原文件；拷贝 11 项 EXIF，M3 / M9 写入 `legendmode`，M10-R 写入 48 字节大端 `MakerNote`；随后通知媒体扫描并刷新相机缩略图。原片变化、输出尺寸异常或服务不可用时保留原片。
- **预览**：通过 `SurfaceControl.Transaction` 单色矩阵与（Android 16+）`DisplayLuts` 在 `preview_surface_view` 上实时显示 M3 灰度或 M9 / M10-R 色彩预览，并读取曝光 / 色温元数据插值 LUT。

## 相册编辑

| 分区 | 配置键 | 行为 |
| --- | --- | --- |
| 调色盘 | `b3_mediaeditor_palette_editor` | 兼容 `devices: String[]` + `supportsDevice(String[])Z` 与 guide 调用的无参接口布尔门禁两种定位方式，任一成功即安装。 |
| M3 渲染 | `b3_mediaeditor_monopan_test` | 生成 768×768 四段色卡并交给相册编辑进程走本地 M3 处理链路，校验色条跨度与灰度后删除待发布测试图并回报结果。 |
| M3 渲染 | `b3_mediaeditor_monopan_render` | 选择图片后本地渲染 M3 黑白副本，以 JPEG 质量 96 保存到 `Pictures/HyperRefine/M3_<时间戳>.jpg`。 |
| 编辑功能 | `b3_mediaeditor_unlock_aigc` / `b3_mediaeditor_unlock_min_crop` | 解除 AIGC 设备白名单、移除最小裁切限制。 |
| 水印 / 画框 / 主题 | 其余 `b3_mediaeditor_*` | 自定义水印、云端水印、定制画框与 Disney 定制；当前宿主缺少对应锚点时按 fail-closed 保持原行为。 |

本地 M3 渲染协议（`b3_mediaeditor_local_monopan`）在相册编辑进程始终挂载：`EditorService.onBind` 对模块协议返回 `RenderBinder`，`PhotoEditor.onCreate` 仅在调用方为模块包且携带测试 / 渲染参数时显示进度层并执行处理，完成后通过结果 Extra 返回。

## 资产与第三方声明

`app/src/main/assets/` 分发四份 M10-R / M9 预览配置与选择页示例资源，Hook 通过模块 APK 路径按需读取并缓存（单文件上限 8 MiB，拒绝绝对路径与 `..`）。四份资源与上游发布一致，上游来源与许可见根目录 [`NOTICE.md`](../../NOTICE.md) 与应用内许可页。

## 文件

- `hook/src/main/java/cn/ianzb/hyperrefine/hook/camera/`：相机 Hook、DexKit 定位、传奇一瞬 / M10-R 处理、M3 协议与资产读取
- `hook/src/main/java/cn/ianzb/hyperrefine/hook/mediaeditor/`：相册编辑调色盘、本地 M3 渲染与既有编辑功能
- `app/src/main/java/cn/ianzb/hyperrefine/camera/M10rDownload.kt`、`util/VerifiedDownload.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/M10rModelPack.kt`、`M3Actions.kt`
- `app/src/main/java/cn/ianzb/hyperrefine/ui/screen/features/AppSpecs.kt`、`CatalogPageActivity.kt`
- `app/src/main/assets/`：`legend_m10r.webp`、`legend_m10r_icon.webp`、`leica_filter_param_m10r_preview.bin`、`leica_filter_param_m9_preview.bin`

## 验证范围

- 单元测试覆盖隐藏模式规格与键集合、LE 配置解析与插值、M3 尺寸 / 原子替换协议、徕卡红标区域与圆形检测、M10-R 下载 / 断点续传 / 哈希校验与固定参数、目录分区与依赖声明。
- 真机验证需在开启对应开关并重启相机、相册编辑后核对：各模式入口与编辑限制、水印与实验室入口、传奇一瞬选择页及 M3 / M9 / M10-R 成片与 EXIF、预览效果、模型包下载安装与卸载回退、相册编辑调色盘及 M3 检测 / 副本入口、异常路径保留原片。
- 涉及不同 HyperOS / 应用版本时，DexKit 锚点缺失的 Hook 按 fail-closed 保持宿主原行为，并通过 Hook 状态显示未生效。
