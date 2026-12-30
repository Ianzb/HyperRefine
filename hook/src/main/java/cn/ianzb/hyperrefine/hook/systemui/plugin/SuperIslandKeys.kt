package cn.ianzb.hyperrefine.hook.systemui.plugin

/** 超级岛（SystemUI 插件侧）白名单放宽配置键；作用域为 `com.android.systemui`。 */
object SuperIslandKeys {
    const val TARGET_PACKAGE = "com.android.systemui"

    const val NOTIFICATION_WHITELIST = "super_island_notification_whitelist"
    const val MEDIA_WHITELIST = "super_island_media_whitelist"
    const val HEADS_UP_BLEND = "super_island_heads_up_blend"
}
