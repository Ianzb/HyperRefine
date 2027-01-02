package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 桌面快捷菜单隐藏系统按钮的通用原生 Hook 声明。
 *
 * 原生补丁按 [key] 对应的配置项隐藏长按快捷菜单中的指定系统入口；
 * 具体按钮由构造参数决定，全部作用于 `com.miui.home` 主进程。
 */
class HomeShortcutHideHook(
    override val key: String,
    override val description: String,
) : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val required: Boolean = false
}
