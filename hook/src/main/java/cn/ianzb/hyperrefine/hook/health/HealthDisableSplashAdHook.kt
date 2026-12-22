package cn.ianzb.hyperrefine.hook.health

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 禁用小米健康开屏广告：启用时让 `SplashAdPreference.checkShowSplashAdEnable()` 返回 false，
 * 由启动页直接进入正常首页。
 *
 * 锚点缺失或签名不符时安装失败，保持原有开屏行为。
 */
class HealthDisableSplashAdHook : BaseHook() {

    override val key: String = HealthKeys.DISABLE_SPLASH_AD

    override fun init() {
        val loader = target.classLoader
        val preferenceClass = Reflect.findClass(
            "com.xiaomi.fitness.login.ad.SplashAdPreference",
            loader,
        )
        val checkShowSplashAdEnable = Reflect.findMethod(preferenceClass, "checkShowSplashAdEnable")
        check(
            HealthSplashAdPolicy.isSupportedMethod(
                isStatic = Modifier.isStatic(checkShowSplashAdEnable.modifiers),
                parameterCount = checkShowSplashAdEnable.parameterCount,
                returnsBoolean = checkShowSplashAdEnable.returnType == Boolean::class.javaPrimitiveType,
            )
        ) { "$tag: unexpected checkShowSplashAdEnable signature" }

        HookHelper.hookBefore(checkShowSplashAdEnable) { param ->
            try {
                HealthSplashAdPolicy.resolveResult(HookPrefs.getBoolean(key, false))
                    ?.let { param.setResultValue(it) }
            } catch (t: Throwable) {
                HookHelper.log("$tag: checkShowSplashAdEnable failed", t)
            }
        }
    }
}
