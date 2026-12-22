package cn.ianzb.hyperrefine.hook.packageinstaller

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class B3DisableIcpHintHook : BaseHook() {
    override val key: String get() = B3PackageInstallerKeys.DISABLE_ICP_HINT

    override fun init() {
        val cloudParams = B3InstallerReflection.requireClass(
            "com.miui.packageInstaller.model.CloudParams",
            target.classLoader,
        )
        val unrecorded = B3InstallerReflection.requireMethod(
            cloudParams,
            "isUnrecorded",
            Boolean::class.javaPrimitiveType!!,
            emptyList(),
            static = false,
        )
        val newUnregistered = B3InstallerReflection.requireMethod(
            cloudParams,
            "isNewUnregistered",
            Boolean::class.javaPrimitiveType!!,
            emptyList(),
            static = false,
        )
        listOf(unrecorded, newUnregistered).forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (param.args.isNotEmpty()) return@hookBefore
                    param.setResultValue(false)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: ICP hint predicate failed", t)
                }
            }
        }
    }
}
