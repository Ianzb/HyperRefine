package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.Reflect

// Presentation-only override verified against HyperOS 4.0.22.0's native mobile icon model.
class HideMobileActivityHook : BaseHook() {
    override val key = StatusBarExtraKeys.MOBILE_ACTIVITY
    override fun init() {
        val loader = target.classLoader
        val type = Reflect.findClass(
            "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MiuiMobileIconVMImpl",
            loader,
        )
        val getter = StatusBarMembers.methods(type, "getInOutVisible") {
            it.parameterCount == 0 && it.returnType.name == "kotlinx.coroutines.flow.Flow"
        }
        val hidden = StatusBarFlows(loader).mutable(false)
        val guard = StatusBarGuard(tag)
        StatusBarMembers.install(getter.map { method -> { StatusBarMembers.after(method) { param -> guard.run {
            if (param.thisObject != null) param.result = hidden
        } } } })
    }
}
