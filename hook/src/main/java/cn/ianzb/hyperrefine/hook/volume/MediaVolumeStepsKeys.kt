package cn.ianzb.hyperrefine.hook.volume

import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

object MediaVolumeStepsKeys {
    const val MASTER = "media_volume_steps_master"
    const val STEPS = "media_volume_steps"

    const val TARGET_SYSTEM = "system"
    const val TARGET_SYSTEMUI = "com.android.systemui"
    const val MIN_STEPS = 15
    const val MAX_STEPS = 29

    fun isEnabled(): Boolean = HookPrefs.getBoolean(MASTER, false)

    fun currentSteps(): Int =
        HookPrefs.getIntFlexible(STEPS, 15).coerceIn(MIN_STEPS, MAX_STEPS)
}
