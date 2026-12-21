package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 桌面无字模式：应用抽屉仍正常显示应用标题。
 *
 * 由原生库对 Dart AOT 抽屉标题布局与绘制分支打补丁，使无字模式下抽屉内仍生成并绘制标题，
 * 桌面工作区保持无字效果。作用域为 `com.miui.home`。
 */
class HomeDrawerTitlesHook : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val key: String = HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD

    override val required: Boolean = false

    override val description: String = "无字模式下应用抽屉仍显示应用标题"
}
