package cn.ianzb.hyperrefine.hook.volume

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget

/**
 * 媒体音量阶数 `system_server` 侧入口：在 `AudioService.<init>` 读取 `ro.config.media_vol_steps`
 * 前挂上 `SystemProperties.getInt` hook。无条件注册，回调内实时读总开关与阶数，UI `showStatus=false`。
 */
class MediaVolumeStepsServerLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MediaVolumeStepsKeys.TARGET_SYSTEM)

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        initHook(MediaVolumeStepsPropertyHook(), true)
    }
}
