package cn.ianzb.hyperrefine.hook.home

/** 系统桌面（`com.miui.home`）相关配置键。 */
object HomeKeys {

    const val TARGET_PACKAGE = "com.miui.home"

    /** 隐藏最近任务侧边菜单中的妙享中心按钮。 */
    const val HIDE_RECENTS_WORLD_CIRCULATE = "home_hide_recents_world_circulate"

    /** 无字模式下应用抽屉仍显示应用标题。 */
    const val SHOW_DRAWER_TITLES_IN_NO_WORD = "home_show_drawer_titles_in_no_word"

    /** 隐藏部分应用卸载对话框中的「举报该应用」入口。 */
    const val HIDE_REPORT_TEXT = "home_title_hide_report_text"

    /** 长按菜单中显示「分享应用」入口。 */
    const val LONG_PRESS_SHARE_APP = "home_long_press_share_app"

    /** 长按快捷菜单背景使用官方柔光玻璃材质。 */
    const val SHORTCUT_MENU_SOFT_GLASS = "home_shortcut_menu_soft_glass"

    /** 平板底栏固定应用数量上限解锁（仅平板）。 */
    const val TABLET_DOCK_UNLOCK_APPS = "home_tablet_dock_unlock_apps"

    /** 平板底栏最近任务应用数量上限解锁（仅平板）。 */
    const val TABLET_DOCK_UNLOCK_RECENTS = "home_tablet_dock_unlock_recents"
}
