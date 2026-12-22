package cn.ianzb.hyperrefine.hook.wallet

import android.content.Intent
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

class DisableSplashAdHook : BaseHook() {

    override val key: String = WalletKeys.DISABLE_SPLASH_AD

    override fun init() {
        val splash = Reflect.findClass("com.xiaomi.jr.app.splash.SplashFragment", target.classLoader)
        val shouldShowAd = Reflect.findMethod(splash, "d3", Intent::class.java)
        check(shouldShowAd.returnType == Boolean::class.javaPrimitiveType) {
            "$tag: unexpected d3 return type ${shouldShowAd.returnType}"
        }
        HookHelper.hookBefore(shouldShowAd) { param ->
            param.setResultValue(false)
        }
    }
}
