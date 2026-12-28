package cn.ianzb.hyperrefine.hook.health

object HealthKeys {
    const val TARGET_PACKAGE = "com.mi.health"
    const val PREFIX = "b3_health_"

    const val DISABLE_SPLASH_AD = PREFIX + "disable_splash_ad"
    const val FOCUS_NOTIFY_ALL_APPS = PREFIX + "focus_notify_all_apps"
    const val REMOVE_WATCH_FACE_TRIAL = PREFIX + "remove_watch_face_trial"

    val ALL = listOf(DISABLE_SPLASH_AD, FOCUS_NOTIFY_ALL_APPS, REMOVE_WATCH_FACE_TRIAL)
}
