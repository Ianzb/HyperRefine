package cn.ianzb.hyperrefine.hook.market

import android.app.Activity
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class MarketDisableAdsHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_ADS

    override fun init() {
        val loader = target.classLoader
        val booleanType = Boolean::class.javaPrimitiveType!!

        val appDetail = MarketReflection.requireClass(
            "com.xiaomi.market.common.network.retrofit.response.bean.AppDetailV3",
            loader,
        )
        val appDetailHooks = MarketAdPolicy.APP_DETAIL_OVERRIDES.map { (methodName, expected) ->
            val method = MarketReflection.requireMethod(
                appDetail,
                methodName,
                booleanType,
                emptyList(),
                static = false,
            )
            method to expected
        }

        val splashManager = MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.SplashManager",
            loader,
        )
        val needShowSplash = MarketReflection.requireMethod(
            splashManager,
            "needShowSplash",
            booleanType,
            listOf(Activity::class.java),
            static = false,
        )
        val tryAdSplash = MarketReflection.requireMethod(
            splashManager,
            "tryAdSplash",
            Void.TYPE,
            listOf(Activity::class.java, String::class.java),
            static = false,
        )

        val detailSplash = MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.DetailSplashAdManager",
            loader,
        )
        val envClass = MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.DetailSplashAdManager\$Env",
            loader,
        )
        val baseActivityClass = MarketReflection.requireClass(
            "com.xiaomi.market.ui.BaseActivity",
            loader,
        )
        check(Activity::class.java.isAssignableFrom(baseActivityClass)) {
            "unexpected BaseActivity class: ${baseActivityClass.name}"
        }
        val canRequestSplashAd = MarketReflection.requireMethod(
            detailSplash,
            "canRequestSplashAd",
            booleanType,
            listOf(envClass),
            static = true,
        )
        val isRequesting = MarketReflection.requireMethod(
            detailSplash,
            "isRequesting",
            booleanType,
            emptyList(),
            static = true,
        )
        val tryToRequestSplashAd = MarketReflection.requireMethod(
            detailSplash,
            "tryToRequestSplashAd",
            Void.TYPE,
            listOf(baseActivityClass, Runnable::class.java, Runnable::class.java),
            static = true,
        )

        appDetailHooks.forEach { (method, expected) ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (param.args.isNotEmpty()) return@hookBefore
                    param.setResultValue(expected)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: AppDetailV3 ad method failed", t)
                }
            }
        }

        HookHelper.hookBefore(needShowSplash) { param ->
            try {
                if (param.args.size != 1 || !Activity::class.java.isInstance(param.args[0])) {
                    return@hookBefore
                }
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: splash decision hook failed", t)
            }
        }

        HookHelper.hookBefore(tryAdSplash) { param ->
            try {
                if (param.args.size != 2 || !Activity::class.java.isInstance(param.args[0]) ||
                    param.args[1] !is String
                ) {
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: ad splash hook failed", t)
            }
        }

        HookHelper.hookBefore(canRequestSplashAd) { param ->
            try {
                if (param.args.size != 1 || !envClass.isInstance(param.args[0])) return@hookBefore
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: splash request gate hook failed", t)
            }
        }

        HookHelper.hookBefore(isRequesting) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: splash requesting hook failed", t)
            }
        }

        HookHelper.hookBefore(tryToRequestSplashAd) { param ->
            try {
                if (param.args.size != 3 || !baseActivityClass.isInstance(param.args[0])) {
                    return@hookBefore
                }
                val firstCallback = param.args[1]
                val secondCallback = param.args[2]
                if ((firstCallback != null && firstCallback !is Runnable) ||
                    (secondCallback != null && secondCallback !is Runnable)
                ) {
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: detail splash request hook failed", t)
            }
        }
    }
}
