package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/** 胶囊与左侧图标组跨出容器边界时的裁剪判定纯策略函数（便于 JVM 单测，不直接依赖 Android 视图实例）。 */
internal object CapsuleResidualPolicy {

    /** 胶囊或左侧图标组偏移跨出容器边界时，需要关闭该容器的裁剪。 */
    fun needsClipDisable(clipChildren: Boolean, clipToPadding: Boolean): Boolean =
        clipChildren || clipToPadding
}
