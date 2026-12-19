package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.app.NotificationManager

internal sealed class CapsuleTorchRequest {
    data class Toggle(val toggle: CapsuleTorchToggle) : CapsuleTorchRequest()
    object AwaitState : CapsuleTorchRequest()
    object Unavailable : CapsuleTorchRequest()
}

/**
 * 手电筒状态与切换请求状态机：
 * - 仅以官方 TorchCallback 回调作为真实状态来源，未知时不猜测切换；
 * - 首次回调尚未送达时缓存切换请求，状态到达后按真实状态生成切换；
 * - 回调注册成功后才标记为成功，失败保持未注册以便下次重试；
 * - 仅接受当前目标相机的回调，unavailable 清除状态与等待请求。
 */
internal class CapsuleTorchState {
    var targetCameraId: String? = null
        private set
    var enabled: Boolean? = null
        private set
    var callbackRegistered: Boolean = false
        private set
    private var pending = false

    @Synchronized
    fun selectCamera(cameraId: String): Boolean {
        if (targetCameraId == cameraId) return false
        targetCameraId = cameraId
        enabled = null
        pending = false
        return true
    }

    @Synchronized
    fun registerCallback(register: () -> Unit): Boolean {
        if (callbackRegistered) return true
        return try {
            register()
            callbackRegistered = true
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** 返回本次回调需要执行的等待切换；无等待请求或非目标相机返回 null。 */
    @Synchronized
    fun onTorchModeChanged(cameraId: String, enabled: Boolean): CapsuleTorchToggle? {
        if (cameraId != targetCameraId) return null
        this.enabled = enabled
        if (!pending) return null
        pending = false
        return CapsuleTorchToggle(cameraId, enabled, !enabled)
    }

    /** 返回是否取消了等待中的切换请求。 */
    @Synchronized
    fun onTorchModeUnavailable(cameraId: String): Boolean {
        if (cameraId != targetCameraId) return false
        enabled = null
        val hadPending = pending
        pending = false
        return hadPending
    }

    @Synchronized
    fun requestToggle(cameraId: String): CapsuleTorchRequest {
        if (cameraId != targetCameraId || !callbackRegistered) {
            return CapsuleTorchRequest.Unavailable
        }
        val before = enabled ?: run {
            pending = true
            return CapsuleTorchRequest.AwaitState
        }
        return CapsuleTorchRequest.Toggle(CapsuleTorchToggle(cameraId, before, !before))
    }

    @Synchronized
    fun cancelPending(cameraId: String): Boolean {
        if (cameraId != targetCameraId) return false
        val hadPending = pending
        pending = false
        return hadPending
    }

    @Synchronized
    fun currentState(): Boolean? = enabled
}

internal data class CapsuleTorchToggle(
    val cameraId: String,
    val beforeActive: Boolean,
    val targetActive: Boolean,
)

/** 勿扰模式状态判定：UNKNOWN 保持未知，调用方不得切换。 */
internal object CapsuleDndPolicy {
    fun isActive(filter: Int): Boolean? = when (filter) {
        NotificationManager.INTERRUPTION_FILTER_ALL -> false
        NotificationManager.INTERRUPTION_FILTER_UNKNOWN -> null
        else -> true
    }

    /** 返回切换后的目标状态；状态未知返回 null，调用方不得写入。 */
    fun toggleTarget(filter: Int): Boolean? = isActive(filter)?.not()
}
