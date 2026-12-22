package cn.ianzb.hyperrefine.hook.health

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 允许所有应用发送焦点通知到手表 / 手环：启用时让通知同步中的
 * `NotificationFilterHelper.isNotificationSpotlightAppInWhiteList(String)` 恒返回 true。
 *
 * 仅解除小米健康应用侧的白名单过滤；应用侧黑名单与系统焦点通知权限判定保持不变。
 * 锚点缺失或签名不符时安装失败，保持原有白名单过滤。
 */
class HealthFocusNotifyWhitelistHook : BaseHook() {

    override val key: String = HealthKeys.FOCUS_NOTIFY_ALL_APPS

    override fun init() {
        val loader = target.classLoader
        val helperClass = Reflect.findClass(
            "com.xiaomi.fitness.notify.util.NotificationFilterHelper",
            loader,
        )
        val isWhitelist = Reflect.findMethod(
            helperClass,
            "isNotificationSpotlightAppInWhiteList",
            String::class.java,
        )
        val parameters = isWhitelist.parameterTypes
        check(
            HealthFocusNotifyPolicy.isSupportedMethod(
                isStatic = Modifier.isStatic(isWhitelist.modifiers),
                parameterCount = isWhitelist.parameterCount,
                firstParameterIsString = parameters.size == 1 && parameters[0] == String::class.java,
                returnsBoolean = isWhitelist.returnType == Boolean::class.javaPrimitiveType,
            )
        ) { "$tag: unexpected isNotificationSpotlightAppInWhiteList signature" }

        HookHelper.hookBefore(isWhitelist) { param ->
            try {
                HealthFocusNotifyPolicy.resolveWhitelistResult(HookPrefs.getBoolean(key, false))
                    ?.let { param.setResultValue(it) }
            } catch (t: Throwable) {
                HookHelper.log("$tag: isNotificationSpotlightAppInWhiteList failed", t)
            }
        }
    }
}
