package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 桌面最近任务：隐藏侧边菜单中的妙享中心（WorldCirculate）按钮。
 *
 * 由原生库对 Dart AOT 函数
 * `ApplicationConfig.isSupportRecentsMenuEnterWorldCirculate` 打补丁，使菜单项列表
 * 不再生成该项，其他最近任务菜单项与操作保持原样。作用域为 `com.miui.home`。
 */
class HomeWorldCirculateHook : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val key: String = HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE

    override val required: Boolean = false

    override val description: String = "隐藏桌面最近任务的妙享中心按钮"
}
