package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/**
 * 胶囊手势触感的纯决策逻辑。
 *
 * - 未配置对应动作（单击 / 长按为无动作）时既不处理事件也不触发触感；
 * - 关闭触感时 SystemUI 默认长按震动也必须被抑制；
 * - 有配置且已处理时由视图统一触发恰好一次触感，避免手动触发 + `super.performLongClick()` 重复震动。
 */
internal object CapsuleHaptics {

    fun shouldHandleClick(hasTapAction: Boolean, passedToShade: Boolean): Boolean =
        !passedToShade && hasTapAction

    fun shouldHandleLongPress(hasLongPressAction: Boolean, passedToShade: Boolean): Boolean =
        !passedToShade && hasLongPressAction

    fun shouldTriggerClickFeedback(handled: Boolean, hasTapAction: Boolean, hapticEnabled: Boolean): Boolean =
        handled && hasTapAction && hapticEnabled

    fun shouldTriggerLongPressFeedback(
        handled: Boolean,
        hasLongPressAction: Boolean,
        hapticEnabled: Boolean,
    ): Boolean = handled && hasLongPressAction && hapticEnabled

    fun shouldSuppressSystemHaptic(suppressingSystemLongPressHaptic: Boolean): Boolean =
        suppressingSystemLongPressHaptic
}
