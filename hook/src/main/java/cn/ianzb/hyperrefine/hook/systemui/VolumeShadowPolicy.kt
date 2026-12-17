package cn.ianzb.hyperrefine.hook.systemui

/**
 * 侧边音量面板去阴影的判定逻辑（纯 Kotlin，不依赖 Android 运行时，便于单测）。
 */
internal object VolumeShadowPolicy {

    /** MiSound 原生多应用音量卡片的外阴影高度（dp），与原生实现保持一致。 */
    const val MISO_CARD_ELEVATION_DP = 6f

    /** 仅侧边音量弹窗参与去阴影；控制中心面板复用同一弹窗组件，必须排除。 */
    fun isSidePanelDialog(needShowDialog: Boolean, controlCenterPanel: Boolean): Boolean =
        needShowDialog && !controlCenterPanel

    fun shouldClearSidePanelShadow(
        enabled: Boolean,
        needShowDialog: Boolean,
        controlCenterPanel: Boolean,
    ): Boolean = enabled && isSidePanelDialog(needShowDialog, controlCenterPanel)

    /** 开启去阴影后，隐藏官方按钮时不再重写收起态阴影背景，避免与去阴影互相覆盖。 */
    fun canAdjustCollapsedShadow(removeShadow: Boolean): Boolean = !removeShadow

    /** MiSound 多应用面板卡片 elevation：关闭时保持原 6dp，开启时清零去除外阴影。 */
    fun miSoundCardElevation(removeShadow: Boolean, density: Float): Float =
        if (removeShadow) 0f else MISO_CARD_ELEVATION_DP * density
}
