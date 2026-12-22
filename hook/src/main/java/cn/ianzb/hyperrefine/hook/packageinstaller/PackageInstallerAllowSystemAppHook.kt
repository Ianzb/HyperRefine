package cn.ianzb.hyperrefine.hook.packageinstaller

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class PackageInstallerAllowSystemAppHook : BaseHook() {
    override val key: String get() = PackageInstallerAdditionalKeys.ALLOW_SYSTEM_APP

    override fun init() {
        val callingPackage = PackageInstallerAdditionalReflection.requireClass(
            "com.miui.packageInstaller.CallingPackage",
            target.classLoader,
        )
        val isSystemCaller = PackageInstallerAdditionalReflection.requireMethod(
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
