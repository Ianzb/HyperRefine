package cn.ianzb.hyperrefine.hook.calendar

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

object CalendarSubscriptionPolicy {
    val UNLOCK_KEYS: Set<String> = setOf(
        "key_subscription_display",
        "key_import_todo",
        "key_chinese_almanac_pref",
        "key_weather_display",
        "key_ai_time_parse",
    )

    fun shouldForceEnabled(key: String?): Boolean = key in UNLOCK_KEYS
}

class UnlockSubscriptionHook : BaseHook() {

    override val key: String = CalendarKeys.UNLOCK_SUBSCRIPTION

    override fun init() {
        val editorClass = Reflect.findClass(
            "android.app.SharedPreferencesImpl\$EditorImpl",
            target.classLoader,
        )
        val putBoolean = Reflect.findMethod(
            editorClass,
            "putBoolean",
            String::class.java,
            Boolean::class.javaPrimitiveType!!,
        )
        HookHelper.hookBefore(putBoolean) { param ->
            val preferenceKey = param.args.getOrNull(0) as? String ?: return@hookBefore
            if (CalendarSubscriptionPolicy.shouldForceEnabled(preferenceKey)) {
                param.setArg(1, true)
            }
        }
    }
}
