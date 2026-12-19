package cn.ianzb.hyperrefine.hook.packageinstaller

import android.os.Build
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class PackageInstallerLoad : BaseLoad() {
    override val targetPackages = listOf(PackageInstallerKeys.PACKAGE_NAME)

    override fun onPackageLoaded(target: PackageTarget) {
        configure(target)
    }

    private fun configure(target: PackageTarget) {
        val enabled = PackageInstallerKeys.ALL.filter { HookPrefs.getBoolean(it, false) }
        HookHelper.log("PackageInstaller[r10]: entry sdk=${Build.VERSION.SDK_INT} process=${target.processName} enabled=${enabled.size}/6")
        if (enabled.isEmpty()) {
            HookHelper.log("PackageInstaller[r10]: no enabled installer settings received; no business hooks requested")
            return
        }
        val info = target.applicationInfo
        if (info == null) {
            HookHelper.log("PackageInstaller[r10]: skipped, ApplicationInfo unavailable")
            return
        }
        if (!InstallerContract.supports(
                Build.VERSION.SDK_INT, target.packageName, target.processName,
                !info.splitSourceDirs.isNullOrEmpty(),
            )
        ) {
            HookHelper.log("PackageInstaller[r10]: skipped, environment sdk=${Build.VERSION.SDK_INT} package=${target.packageName} process=${target.processName} splits=${info.splitSourceDirs?.size ?: 0}")
            return
        }
        initHook(InstallerBusinessHook(enabled), true)
    }
}
