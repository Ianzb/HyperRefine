package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 桌面长按菜单：显示「分享应用」入口。
 *
 * 原生补丁使 Dart AOT 菜单校验与点击状态门放行该项，并在 `Scene_start_activity`
 * 原生入口把官方 SEND APK Intent 的 component 指向模块只读分享组件。
 * 作用域为 `com.miui.home`。
 */
class HomeShareAppHook : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val key: String = HomeKeys.LONG_PRESS_SHARE_APP

    override val required: Boolean = false

    override val description: String = "长按菜单显示分享应用入口"
}
