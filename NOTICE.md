# HyperRefine 许可与第三方声明

项目代码的默认许可为 [`AGPL-3.0-only`](LICENSE)。文件头或下表中的第三方组件继续适用各自的原始授权。许可证全文末尾的示例声明只用于说明如何授权新作品。

## 其他许可适用范围

| 范围 | 授权与来源 |
| --- | --- |
| Gradle Wrapper | [Apache-2.0](LICENSES/Apache-2.0.txt)，Gradle 构建工具，随源码分发 |
| 源自 miuix 的界面组件 | [Apache-2.0](LICENSES/Apache-2.0.txt)，Copyright 2026, compose-miuix-ui contributors；适用文件保留 SPDX 与原始署名 |
| AndroidLiquidGlass 液态玻璃底栏组件 | [Apache-2.0](LICENSES/Apache-2.0.txt)，来源 [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)；适用文件位于 `ui/component/liquid` 与 `ui/component/animation`，保留版权、SPDX 与来源注释 |
| 移植自 HyperConnectToolkit 的设备互联逻辑 | [Apache-2.0](LICENSES/Apache-2.0.txt)，[上游项目](https://github.com/silverpoetry/HyperConnectToolkit)，适用文件在 `hook/connect` 下以移植注释标记 |
| 顶栏渐变中的 HyperBackground 实现 | [MIT](LICENSES/MIT-HyperBackground.txt)，Copyright (c) 2026 HyperBackground contributors，来源 [Solomonstery/HyperBackground](https://github.com/Solomonstery/HyperBackground)；修改与来源见 `TopBarGradientHook.kt` |
| 状态栏胶囊（CapsuleBar） | [MIT](LICENSES/MIT-CapsuleBar.txt)，Copyright (c) 2026 MOUAJMD，来源 [MOUAJMD/CapsuleBar](https://github.com/MOUAJMD/CapsuleBar)（commit `7b8a0b8`，v9.0 及 PR #13）；修改与来源见 `hook/systemui/statusbar/capsule` 各文件头 |
| 浏览器跳转修复思路参考（Fxxk-MiBrowser） | [MIT](LICENSES/MIT-Fxxk-MiBrowser.txt)，Copyright (c) 2026 DuhMatt，来源 [DuhMatt/Fxxk-MiBrowser](https://github.com/DuhMatt/Fxxk-MiBrowser)（v1.3.2）；本项目为独立实现，来源注释见 `hook/browser` 各文件头 |
| 妙享桌面增强（自由浮窗 / 下拉最小化 / 投屏刷新率） | 非开源，经酷安 @ayyya 评论区作者授权移植；适用文件位于 `hook/connect` 下相关实现并保留来源注释 |
| 复刻与适配的功能逻辑 | [AGPL-3.0](LICENSE)，来源 [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler)（commit `a4c8ccd1d`），Copyright (C) 2023-2026 HyperCeiler Contributions；适用文件保留来源说明与 AGPL v3 声明 |
| 电源菜单滑条与手机管家侧边栏扩展 | [AGPL-3.0-or-later](LICENSES/AGPL-3.0-or-later.txt)，来源 [HyperChanger](https://github.com/ColdP/HyperChanger)，Copyright 2026 btm_m；适用文件在 `hook/systemui/power` 与 `hook/securitycenter/sidebar` 下保留上游版权、许可与修改说明 |
| HyperOS 键盘助手功能适配 | [GPL-3.0-only](LICENSES/HyperOSKeyboardFix.txt)，来源 [HMQYHM/HyperOSKeyboardFix](https://github.com/HMQYHM/HyperOSKeyboardFix)（1.6.0，commit `1a7b279e6a953d87f1c27bd7c3e74512db4e6fba`），Copyright (C) 2026 HMQYHM；适配与修改文件位于 `hook/keyboard`、`app` 侧 `keyboard` 与键盘助手配置界面实现（2027-01 修改），保留上游版权与 GPL v3 声明，许可证全文见 [GPL-3.0](LICENSES/GPL-3.0.txt)。包含物理键盘快捷键接管、输入法自动切换与恢复、提示通知及推荐应用目录；按 GPL v3 与 AGPL v3 §13 组合，各部分保留各自条款 |
| 相机 / 相册编辑功能适配与传奇一瞬预览资源 | [AGPL-3.0](LICENSE)，来源 [HyperMax](https://github.com/LDS-XiaoYe/HyperMax)，Copyright LDS-XiaoYe；适配与修改文件位于 `hook/camera`、`hook/mediaeditor`、`app` 侧相机 / 相册编辑实现及 `app/src/main/assets`（2027-01 修改），四份预览 / LUT 资源与上游一致，M10-R 模型包按上游发布地址分发 |
| XiaomiHelper / HyperHelper 状态栏预览资源与功能逻辑适配 | 状态栏资源见[资源说明](docs/features/THIRD_PARTY_ICONS.md)；适配文件（SOTA 过滤、权限直达、浏览器搜索、传送门超级小爱集成与贴背屏、AIVS 目录重定向、手机管家首页与净化、权限管理剪贴板与自启动、浏览器增强、应用商店净化与标签过滤、音乐、应用安装器、电量与性能、安全守护及短信扩展、分享面板样式与目标排序、状态栏空白区域动作、通知自动展开与置顶、通知白名单、锁屏状态栏与运营商标签、融合设备中心单行设备、超级岛白名单）保留来源与 [GPL-3.0-or-later](LICENSES/GPL-3.0.txt) 声明，版权归 HowieHChen 所有。上游资源文件未在已核对文件中明确授予后续版本选择权 |
| `hook/src/main/rust/nativehook` | [LGPL-3.0-only](LICENSES/LGPL-3.0-only.txt)，与 [GPL v3 全文](LICENSES/GPL-3.0.txt)一并提供 |
| DexKit 2.3.1 | `Core/` 适用[上游 LGPL v3 声明](LICENSES/DexKit-Core.txt)，其他目录适用 [Apache-2.0](LICENSES/Apache-2.0.txt)。[上游版本及源码](https://github.com/LuckyPray/DexKit/tree/2.3.1) |
| commonmark-java | [BSD-2-Clause 及原作者署名](LICENSES/BSD-2-Clause-commonmark.txt) |
| Miuix、Kotlin、Kotlin Coroutines、AndroidX、libxposed API / Service | [Apache-2.0](LICENSES/Apache-2.0.txt)。依赖版本以 Gradle 解析结果为准 |

## 版本与分发

- `-only` 表示使用指定版本。`-or-later` 表示原权利人允许使用指定版本或任何后续版本。应保留上游原本的授权范围。
- GNU 许可证正文最后的应用示例、GitHub 的简写标签和 Maven POM 都可能缺少实际的版本选择条款。优先核对具体文件和该版发行物的授权声明。无充分证据时，记录已确认的版本及来源，不推断额外授权。
- AGPL v3 §13 和 GPL v3 §13 允许组合符合条件的作品。各部分保留各自条款。[GitHub 发布附件](https://github.com/Ianzb/HyperRefine/releases)提供每个 APK 的对应项目源码。二次分发须按实际构建版本提供对应源码并附许可及原始声明。
- 原生库的构建和替换方式见[原生 Hook 构建文档](docs/NATIVE_HOOK.md)。若使用修改版 DexKit，可从对应上游版本构建替代 AAR，用它替换 Gradle 中的 DexKit 依赖，再按 [README](README.md) 自行构建、签名和安装 APK。
- 仅借鉴思路的项目在应用内单独致谢。混合授权、例外条款与重新分发义务以对应源码所附声明为准。

官方说明：[SPDX 版本限定标识](https://spdx.org/licenses/AGPL-3.0-only.html)、[后续版本授权标识](https://spdx.org/licenses/AGPL-3.0-or-later.html)。
