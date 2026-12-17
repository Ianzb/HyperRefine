package cn.ianzb.hyperrefine.hook.systemui.statusbar

/**
 * 通知图标上限的纯状态判定。
 *
 * HyperOS 的 `NotificationIconContainer` 同时维护 `mMaxIcons`、`mMaxStaticIcons`
 * 和 `mInject.showNotificationIcons` 三份副本；只校验 `mMaxIcons` 会在其余字段
 * 被宿主写回 1 时提前返回，导致通知图标只显示 1 个。
 */
internal object NotificationLimitPolicy {

    data class State(
        val maxIcons: Int,
        val maxStaticIcons: Int?,
        val showNotificationIcons: Int?,
    )

    fun resolveTarget(configured: Int): Int = configured.coerceIn(1, 16)

    fun captureBase(currentMaxIcons: Int): Int = currentMaxIcons.takeIf { it in 1..64 } ?: 3

    fun needsApply(state: State, target: Int): Boolean =
        state.maxIcons != target ||
            state.maxStaticIcons?.let { it != target } == true ||
            state.showNotificationIcons?.let { it != target } == true
}
