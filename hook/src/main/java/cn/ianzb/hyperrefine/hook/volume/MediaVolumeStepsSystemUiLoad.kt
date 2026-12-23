package cn.ianzb.hyperrefine.hook.volume

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget

/**
 * 媒体音量阶数 SystemUI 侧入口（主进程）：
 * 1. 进程级 `SystemProperties.getInt` hook（早于插件 `VolumeUtils.<clinit>` 读取属性，使其自然初始化新阶数）；
 * 2. 插件桥内 `VolumeUtils.getMEDIA_VOL_STEPS` after 兜底。
 * 两者均无条件注册并实时读开关，UI `showStatus=false`。
 */
class MediaVolumeStepsSystemUiLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MediaVolumeStepsKeys.TARGET_SYSTEMUI)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.processName != target.packageName) return
        initHook(MediaVolumeStepsPropertyHook(), true)
        initHook(MediaVolumeStepsPluginHook(), true)
    }
}
