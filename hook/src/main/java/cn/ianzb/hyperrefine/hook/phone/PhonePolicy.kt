package cn.ianzb.hyperrefine.hook.phone

/**
 * 电话相关功能的纯 JVM 条件决策，便于单元测试。
 */
object PhonePolicy {
    const val MIN_DUAL_SIM_COUNT = 2
    const val VICE_SLOT_VOLTE_DATA_ENABLED = "vice_slot_volte_data_enabled"
    const val CROSS_SIM_CALL_PREFIX = "cross_sim_call_"
    const val CROSS_SIM_AVAILABLE_BOOL = "carrier_cross_sim_ims_available_bool"
    const val CROSS_SIM_OPPORTUNISTIC_BOOL = "enable_cross_sim_calling_on_opportunistic_data_bool"
    const val CLOUD_VOICE_LINK_DISABLED_FIELD = "CLOUD_VOICE_LINK_FEATURE_DISABLED"

    fun hasDualSim(insertedSimCount: Int?): Boolean =
        insertedSimCount != null && insertedSimCount >= MIN_DUAL_SIM_COUNT

    fun shouldOverrideSmartDualSimHidden(enabled: Boolean, insertedSimCount: Int?): Boolean =
        enabled && hasDualSim(insertedSimCount)

    fun shouldOverrideViceSlotVolteHidden(enabled: Boolean, insertedSimCount: Int?): Boolean =
        enabled && hasDualSim(insertedSimCount)

    fun shouldSyncCrossSimCalling(enabled: Boolean, enabledArg: Boolean?): Boolean =
        enabled && enabledArg == true

    fun shouldAddCrossSimConfig(enabled: Boolean, resultIsEmpty: Boolean): Boolean =
        enabled && !resultIsEmpty

    fun shouldSkipQcVodata(
        enabled: Boolean,
        enableArg: Boolean?,
        crossSimCallSwitch: Int?,
    ): Boolean = enabled && enableArg == false && crossSimCallSwitch == 1
}
