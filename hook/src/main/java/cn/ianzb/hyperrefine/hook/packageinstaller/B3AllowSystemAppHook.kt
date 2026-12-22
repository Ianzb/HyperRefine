package cn.ianzb.hyperrefine.hook.packageinstaller

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class B3AllowSystemAppHook : BaseHook() {
    override val key: String get() = B3PackageInstallerKeys.ALLOW_SYSTEM_APP

    override fun init() {
        val callingPackage = B3InstallerReflection.requireClass(
            "com.miui.packageInstaller.CallingPackage",
            target.classLoader,
        )
        val isSystemCaller = B3InstallerReflection.requireMethod(
            callingPackage,
            "r",
            Boolean::class.javaObjectType,
            emptyList(),
            static = false,
        )
        HookHelper.hookBefore(isSystemCaller) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: caller check hook failed", t)
            }
        }
    }
}
