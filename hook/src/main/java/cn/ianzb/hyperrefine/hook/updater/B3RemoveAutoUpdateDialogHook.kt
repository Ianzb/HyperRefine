package cn.ianzb.hyperrefine.hook.updater

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class B3RemoveAutoUpdateDialogHook : BaseHook() {
    override val key: String get() = UpdaterKeys.REMOVE_AUTO_UPDATE_DIALOG

    override fun init() {
        val loader = target.classLoader
        val base = B3UpdaterReflection.requireClass("com.android.updater.P0", loader)
        val autoSetDialog = B3UpdaterReflection.requireMethod(
            base,
            "p3",
            Void.TYPE,
            listOf(Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
            static = false,
        )
        val mobileDownloadDialog = B3UpdaterReflection.requireMethod(
            base,
            "H3",
            Void.TYPE,
            listOf(Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
            static = false,
        )

        HookHelper.hookBefore(autoSetDialog) { param ->
            try {
                if (param.args.size != 2 || param.args[0] !is Boolean || param.args[1] !is Boolean) {
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: auto update dialog hook failed", t)
            }
        }

        HookHelper.hookBefore(mobileDownloadDialog) { param ->
            try {
                if (param.args.size != 2 || param.args[0] !is Long || param.args[1] !is Int) {
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: mobile download dialog hook failed", t)
            }
        }
    }
}
