# 状态栏图标预览资源来源

`app/src/main/res/drawable/ic_stat_sys_*.xml` 为 MIUI/HyperOS 状态栏图标的矢量重绘资源，取自
[XiaomiHelper / HyperHelper](https://github.com/HowieHChen/XiaomiHelper)，
用于设置页中本机 SystemUI 资源不可用时的预览回退，不参与 SystemUI 运行时绘制。系统素材仅在设备本地读取，不随模块分发。

- 原项目许可证为 GNU General Public License v3.0；适配源码文件头保留 GPL-3.0-or-later 声明，资源按 GPL-3.0 处理（已核对资源文件未明确授予后续版本选择权），保留[许可证全文](../../LICENSES/GPL-3.0.txt)。
- 上游资源保留 GPL v3 声明，项目代码适用其各自的许可。组合按 GPL v3 与 AGPL v3 §13 处理。
- 本地改动：仅调整资源文件名以匹配本模块组件 ID，不修改图形语义。新增图标时须同步本文件与应用内
  「关于 → 第三方许可证与致谢」中的 XiaomiHelper 条目。
- 电池优先组合本机资源，缺失时自绘。隐私提示优先显示系统持续使用圆点，缺失时自绘。`privacy_notice` 用于访客模式的预览回退，`handle_battery` 保留以兼容既有构建。
- 涉及文件：`ic_stat_sys_airplane`、`alarm_clock`、`bluetooth`、`bluetooth_handsfree_battery`、`call_mute`、
  `camera`、`car`、`compound`、`dist_compute`、`glasses`、`handle_battery`、`headset`、`hotspot`、
  `location`、`micphone`、`mobile`、`net_speed`、`nfc`、`no_sim`、`pad`、`pc`、`phone`、
  `privacy_notice`、`second_space`、`sound_box`、`sound_box_group`、`sound_box_screen`、`speech_hd`、
  `stealth`、`stereo`、`tv`、`unknown`、`volume`、`vpn`、`wifi`、`wireless_headset`、`zen`。
