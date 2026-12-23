package cn.ianzb.hyperrefine.xposed

/** 统计处于 STARTED 状态的 Activity 数，在应用从后台回到前台（0 → 1）时触发一次回调。 */
internal class ForegroundActivityTracker(private val onEnterForeground: () -> Unit) {
    private var startedCount = 0

    val isForeground: Boolean get() = startedCount > 0

    fun onActivityStarted() {
        startedCount++
        if (startedCount == 1) onEnterForeground()
    }

    fun onActivityStopped() {
        if (startedCount > 0) startedCount--
    }
}
