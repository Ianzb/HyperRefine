package cn.ianzb.hyperrefine.hook.systemui.statusbar

/**
 * 组件显示条件的纯语义，Hook 运行时与模块预览共用，避免两端对 `display` 的解释不一致。
 */
object StatusBarIconDisplayPolicy {

    fun effectiveDisplay(config: StatusBarIconComponentConfig): String = when {
        config.display.isNotBlank() -> config.display
        config.logic == StatusBarIconLogic.CUSTOM &&
            config.condition != StatusBarIconCondition.NONE ->
            "condition:${config.condition.value}"
        else -> config.mode.value
    }

    fun effectiveDisplay(
        component: StatusBarIconComponent,
        config: StatusBarIconComponentConfig,
    ): String {
        val display = effectiveDisplay(config)
        return if (!StatusBarIconRegistry.supportsControlCenterDisplay(component.id) &&
            isControlCenterOnlyMode(display)
        ) {
            StatusBarIconMode.SYSTEM.value
        } else {
            display
        }
    }

    fun hasCustomDisplay(config: StatusBarIconComponentConfig): Boolean =
        effectiveDisplay(config) != StatusBarIconMode.SYSTEM.value

    fun hasCustomDisplay(
        component: StatusBarIconComponent,
        config: StatusBarIconComponentConfig,
    ): Boolean = effectiveDisplay(component, config) != StatusBarIconMode.SYSTEM.value

    /** 原生 RIGHT_BLOCK_LIST 默认在状态栏屏蔽的 slot；SYSTEM / CC_ONLY_HIDE 下保持隐藏。 */
    private val NATIVE_DEFAULT_BLOCKED_SLOTS = setOf(
        "mute",
        "micphone",
        "headset",
        "mikey",
        "privacy_mode",
        "gps",
        "missed_call",
        "ime",
        "cast",
        "bluetooth_handsfree_battery",
        "ethernet",
        "nfc",
        "tty",
        "stealth",
        "second_space",
    )

    fun isBlockedByNativeDefault(component: StatusBarIconComponent): Boolean =
        component.slot in NATIVE_DEFAULT_BLOCKED_SLOTS

    fun isControlCenterOnlyMode(display: String): Boolean =
        display == StatusBarIconMode.CC_ONLY_SHOW.value ||
            display == StatusBarIconMode.CC_ONLY_HIDE.value

    fun isConditionDisplay(display: String): Boolean = display.startsWith(CONDITION_PREFIX)

    fun conditionOf(display: String): StatusBarIconCondition =
        StatusBarIconCondition.from(display.removePrefix(CONDITION_PREFIX))

    /**
     * 当前显示模式是否隐藏组件。条件结果为 null 表示 ROM 无法判定，此时保持系统行为（不隐藏）。
     */
    fun hiddenFor(
        display: String,
        centerHost: Boolean,
        conditionResult: (StatusBarIconCondition, Int) -> Boolean?,
        alarmWithinHours: Int = 24,
    ): Boolean = when {
        display == StatusBarIconMode.HIDDEN.value -> true
        display == StatusBarIconMode.ALWAYS.value -> false
        display == StatusBarIconMode.CC_ONLY_SHOW.value -> !centerHost
        display == StatusBarIconMode.CC_ONLY_HIDE.value -> centerHost
        isConditionDisplay(display) -> {
            val condition = conditionOf(display)
            condition != StatusBarIconCondition.NONE &&
                conditionResult(condition, alarmWithinHours) == false
        }
        else -> false
    }

    const val CONDITION_PREFIX = "condition:"
}
