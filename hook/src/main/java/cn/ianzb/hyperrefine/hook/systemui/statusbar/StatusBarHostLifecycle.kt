package cn.ianzb.hyperrefine.hook.systemui.statusbar

/**
 * 状态栏宿主的监听与恢复生命周期。
 *
 * - 总开关关闭时只恢复一次，并停止广播接收器与 PreDraw 监听；
 * - 总开关开启且宿主已附加时只启动一次监听；
 * - 宿主销毁后重挂载时重新启动监听，不重复注册，也不重复恢复。
 */
internal class StatusBarHostLifecycle {

    data class Transition(
        val startListening: Boolean,
        val stopListening: Boolean,
        val restore: Boolean,
    )

    var listening: Boolean = false
        private set
    private var restoredDisabled = false

    fun onRefresh(enabled: Boolean, attachedToWindow: Boolean): Transition {
        if (!enabled) {
            val stop = listening
            listening = false
            val restore = !restoredDisabled
            restoredDisabled = true
            return Transition(
                startListening = false,
                stopListening = stop,
                restore = restore,
            )
        }
        restoredDisabled = false
        val start = attachedToWindow && !listening
        if (start) listening = true
        return Transition(
            startListening = start,
            stopListening = false,
            restore = false,
        )
    }

    /** 宿主已从窗口移除；返回此前是否正在监听，供调用方执行一次注销。 */
    fun onDetached(): Boolean {
        val stop = listening
        listening = false
        return stop
    }
}
