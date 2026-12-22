package cn.ianzb.hyperrefine.hook.joyose

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class JoyoseLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(JoyoseKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            DisableCloudControlHook(),
            HookPrefs.getBoolean(JoyoseKeys.DISABLE_CLOUD_CONTROL, false),
        )
        initHook(
            EnableGpuTunerHook(),
            HookPrefs.getBoolean(JoyoseKeys.ENABLE_GPU_TUNER, false),
        )
    }
}
