package cn.ianzb.hyperrefine.hook.market

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class B3DisablePackageMonitorHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_PACKAGE_MONITOR

    override fun init() {
        val monitor = B3MarketReflection.requireClass(
            "com.xiaomi.market.receiver.MyPackageMonitor",
            target.classLoader,
        )
        val init = B3MarketReflection.requireMethod(
            monitor,
            "init",
            Void.TYPE,
            emptyList(),
            static = true,
        )
        HookHelper.hookBefore(init) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                if (!MarketPackageMonitorPolicy.shouldSuppressInit(true)) return@hookBefore
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: package monitor init hook failed", t)
            }
        }
    }
}
