package cn.ianzb.hyperrefine.hook.market

import android.app.Activity
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class B3DisableAdsHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_ADS

    override fun init() {
        val loader = target.classLoader
        val booleanType = Boolean::class.javaPrimitiveType!!

        val appDetail = B3MarketReflection.requireClass(
            "com.xiaomi.market.common.network.retrofit.response.bean.AppDetailV3",
            loader,
        )
        val appDetailHooks = MarketAdPolicy.APP_DETAIL_OVERRIDES.map { (methodName, expected) ->
            val method = B3MarketReflection.requireMethod(
                appDetail,
                methodName,
                booleanType,
                emptyList(),
                static = false,
            )
            method to expected
        }

        val splashManager = B3MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.SplashManager",
            loader,
        )
        val needShowSplash = B3MarketReflection.requireMethod(
            splashManager,
            "needShowSplash",
            booleanType,
            listOf(Activity::class.java),
            static = false,
        )
        val tryAdSplash = B3MarketReflection.requireMethod(
            splashManager,
            "tryAdSplash",
            Void.TYPE,
            listOf(Activity::class.java, String::class.java),
            static = false,
        )

        val detailSplash = B3MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.DetailSplashAdManager",
            loader,
        )
        val envClass = B3MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.DetailSplashAdManager\$Env",
            loader,
        )
        val baseActivityClass = B3MarketReflection.requireClass(
            "com.xiaomi.market.ui.BaseActivity",
            loader,
        )
        check(Activity::class.java.isAssignableFrom(baseActivityClass)) {
            "unexpected BaseActivity class: ${baseActivityClass.name}"
        }
        val canRequestSplashAd = B3MarketReflection.requireMethod(
            detailSplash,
            "canRequestSplashAd",
            booleanType,
            listOf(envClass),
            static = true,
        )
        val isRequesting = B3MarketReflection.requireMethod(
            detailSplash,
            "isRequesting",
            booleanType,
            emptyList(),
            static = true,
        )
        val tryToRequestSplashAd = B3MarketReflection.requireMethod(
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
