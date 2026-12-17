package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/**
 * 胶囊作为电池原生子 View 时的测量 / 布局计算（纯函数，便于 JVM 测试）。
 *
 * `MiuiBatteryMeterView.onMeasure/onLayout` 是 final 且不调用 super，
 * 胶囊必须由外部 after-hook 按原生测得值重新测量并覆盖电池尺寸。
 */
object CapsuleBatteryGeometry {

    fun measuredDimension(nativeSize: Int, capsuleSize: Int, paddingStart: Int, paddingEnd: Int): Int =
        maxOf(nativeSize, capsuleSize + paddingStart + paddingEnd)

    fun childLeft(paddingStart: Int, contentSize: Int, capsuleSize: Int): Int =
        paddingStart + maxOf(0, (contentSize - capsuleSize) / 2)

    fun childTop(paddingTop: Int, contentSize: Int, capsuleSize: Int): Int =
        paddingTop + maxOf(0, (contentSize - capsuleSize) / 2)
}
