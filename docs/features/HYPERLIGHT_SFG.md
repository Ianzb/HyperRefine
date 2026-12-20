# HyperLight 柔光玻璃接入

HyperRefine 通过 [HyperLight SFG API v1](https://github.com/KiminonawaResa/HyperLight/blob/main/HyperLight%20SFG%20API/SOFT_GLASS_API.md) 读取只读快照。每个宿主进程各自监听变更，在后台刷新快照，渲染调用读取内存。未启用柔光或 API 不可用时沿用原生材质。

| 使用位置 | HyperLight 场景 | 混色来源 |
| --- | --- | --- |
| 控制中心亮度、网络详情、播放器、控制中心内的音量面板、融合设备中心入口 | `DEFAULT` | `CONTROL_CENTER_OFF`，启用态保留系统材质 |
| 通知中心播放器的横向音量条与输出设备列表 | `NOTIFICATION` | `NOTIFICATION`，选中设备保留系统材质 |
| 侧边音量、多应用音量 | `VOLUME` | 原生混色 |
| 负一屏出行助手行程卡片与授权提示卡片 | `APP_VAULT` | 原生混色 |
| 融合设备中心由设备互联和米家提供的展开卡片 | `DEFAULT` | 供应方混色，米家外层保留零玻璃模糊半径 |
| 游戏、视频、通话工具箱（启用统一工具箱柔光玻璃时） | `SIDEBAR` | 普通侧边栏材质的混色 |

`DEFAULT` 和 `NOTIFICATION` 共用亮度槽位 34，混色各自独立。工具箱统一选项同时复用普通侧边栏材质和场景亮度，因此使用 `SIDEBAR`。`APP_VAULT` 保持原生混色，只按 `app_vault` 场景亮度调整（统一模式下叠加侧边面板偏移）。

| 其他功能 | 材质来源 |
| --- | --- |
| MIUIX 渐变顶栏、搜狗输入法 | 背景模糊半径由各自的设置控制 |
| 壁纸压暗、锁屏/AOD 原生玻璃叠色、厂商玻璃圆角 | 这些功能调整压暗或几何。材质由宿主绘制，未接管宿主玻璃 |
| HyperRefine 设置页 | 玻璃导航和弹层由 Miuix Compose 自绘，未使用系统 View 柔光参数 |

`HyperLightGlass` 为模块登记的原生玻璃 View 设置防冲突标记。场景、混色、半径和 42 槽位从 API 推导，各 View 保留自己的系统基参。参数变化后对该 View 重新应用，保留视图轮廓、裁剪与合成层级。

启用态的白色遮罩由系统材质保留。亮度详情磁贴根据原生动画进度切换，网络列表和播放器设备根据选中状态切换。

设备回归需覆盖首次展开、条目回收重绑、切换预设、关闭 HyperLight 柔光、未安装 HyperLight，以及米家卡片展开过程中卡片内外的背景。
