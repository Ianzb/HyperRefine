package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/** 胶囊残留网络制式修复的纯策略函数（便于 JVM 单测，不直接依赖 Android 视图实例）。 */
internal object CapsuleResidualPolicy {

    const val MODERN_STATUS_BAR_VIEW =
        "com.android.systemui.statusbar.pipeline.shared.ui.view.ModernStatusBarView"

    /** 胶囊或左侧图标组偏移跨出容器边界时，需要关闭该容器的裁剪。 */
    fun needsClipDisable(clipChildren: Boolean, clipToPadding: Boolean): Boolean =
        clipChildren || clipToPadding

    /** 仅 `ModernStatusBarView` 层级（含 mobile/wifi 根视图）属于可抑制根，避免隐藏任意 TextView/ImageView。 */
    fun isModernStatusBarRootHierarchy(classNames: List<String>): Boolean =
        classNames.any { it == MODERN_STATUS_BAR_VIEW }

    fun shouldSuppressRoot(slot: String?, classNames: List<String>): Boolean =
        slot != null &&
            CapsuleBarSlots.isTargetHiddenSlot(slot) &&
            isModernStatusBarRootHierarchy(classNames)
}
