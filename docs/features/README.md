# 功能档案索引

> **文档定位**：这里只保存**单个功能**的行为、实现位置与验证范围。跨功能规范、接口签名、仓库地图不写在这里。
>
> 读法：先按功能选一篇，只读该篇；不要通读整个目录。通用开发规则从根目录 [`AGENTS.md`](../../AGENTS.md) 进入。

| 功能 | 档案 | 什么时候读 |
|---|---|---|
| 状态栏图标自定义 | [`STATUSBAR_ICON_CUSTOMIZATION.md`](STATUSBAR_ICON_CUSTOMIZATION.md) | 改图标显示条件、布局、图标样式、时钟 / 网速 / 通知参数或排序 |
| 状态栏功能 | [`STATUSBAR_PORT.md`](STATUSBAR_PORT.md) | 查 Wi‑Fi / 移动网络活动隐藏、网络类型隐藏、双排堆叠信号的行为与边界 |
| 状态栏胶囊（CapsuleBar） | [`STATUSBAR_CAPSULE.md`](STATUSBAR_CAPSULE.md) | 改胶囊外观 / 显示项 / 圆环 / 动效 / 颜色 / 显示场景 / 手势与快捷磁贴、插件顶栏与槽位图标协调，或核对上游对照与验证范围 |
| 通知功能 | [`NOTIFICATION_PORT.md`](NOTIFICATION_PORT.md) | 改通知卡片、HUN、锁屏通知、重要度与侧滑裁切相关行为 |
| 壁纸压暗 | [`WALLPAPER_DARK_DIM.md`](WALLPAPER_DARK_DIM.md) | 改桌面 / 锁屏分别压暗、息屏玻璃跟随压暗 |
| 负一屏出行助手卡片玻璃 | [`ASSISTANT_TRAVEL_GLASS.md`](ASSISTANT_TRAVEL_GLASS.md) | 改出行 / 授权卡片玻璃、能力判定或深浅色重应用 |
| 负一屏应用打开与关闭动画 | [`ASSISTANT_APP_ANIMATION.md`](ASSISTANT_APP_ANIMATION.md) | 改负一屏点开应用的圆角缩放动画、关闭缩回关联或点击源拦截 |
| 桌面原生功能（隐藏妙享中心按钮 / 抽屉标题 / 隐藏举报入口 / 分享应用 / 快捷菜单柔光玻璃 / 平板底栏数量） | [`HOME_DRAWER_TITLES.md`](HOME_DRAWER_TITLES.md) | 改桌面模板适配、多版本兼容、多站点事务、分享原生拦截、配置镜像或核对行为 |
| HyperLight 柔光玻璃 | [`HYPERLIGHT_SFG.md`](HYPERLIGHT_SFG.md) | 核对场景映射、兼容与验证范围 |
| 搜狗输入法玻璃材质与剪贴板面板偏移修复 | [`SOGOU_IME_GLASS.md`](SOGOU_IME_GLASS.md) | 改键盘背景模糊与圆角、剪贴板 / 常用语弹窗接管或平板偏移修复，或核对输入法分组选项 |
| 键盘助手 | [`KEYBOARD_ASSISTANT.md`](KEYBOARD_ASSISTANT.md) | 改物理键盘快捷键接管、白名单应用输入法自动切换与恢复、提示通知、推荐应用目录或键盘助手页面 |
| 相机与相册编辑 | [`CAMERA_EDITOR.md`](CAMERA_EDITOR.md) | 改相机调色盘、徕卡、传奇一瞬、水印、模式编辑、隐藏拍摄模式、M3 渲染或 M10-R 模型包 |
| 应用包管理组件 | [`PACKAGE_INSTALLER.md`](PACKAGE_INSTALLER.md) | 改安装器应用的推广、风险检测、云配置、安全守护提示、频繁安装检查、安装信息上传与安装界面提示开关 |
| 包管理服务 | [`PACKAGE_MANAGER_SERVICE.md`](PACKAGE_MANAGER_SERVICE.md) | 改系统框架 `system_server` 的包管理签名验证、降级安装、共享用户、分包签名、低 API / 持久性 / 隔离检查、验证代理或指纹重置保护开关 |
| 系统应用与系统功能 | [`SYSTEM_APPS.md`](SYSTEM_APPS.md) | 改系统应用行、系统功能扩展或核对行为边界、风险提示与验证范围 |
| 系统行为扩展配置 | [`SYSTEM_BEHAVIOR_EXTENSIONS.md`](SYSTEM_BEHAVIOR_EXTENSIONS.md) | 查跨页面状态栏/控制中心/通知/小窗/音量/剪贴板/菜单/链接/安全服务分组子页/输入法/桌面等扩展选项的归属、Hook 接线、风险边界与验证范围 |
| 第三方图标资源来源 | [`THIRD_PARTY_ICONS.md`](THIRD_PARTY_ICONS.md) | 核对预览图、主题图标资源与许可证 |
