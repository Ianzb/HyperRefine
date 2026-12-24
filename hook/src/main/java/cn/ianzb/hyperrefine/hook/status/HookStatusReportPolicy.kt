package cn.ianzb.hyperrefine.hook.status

/**
 * Hook 状态广播的时机与重试策略（纯 Kotlin，可单测）。
 *
 * system_server 在启动初期系统服务尚未就绪，过早发送会连续失败；保留有限延迟兜底，并在
 * 服务就绪后发送，失败时按固定退避序列有限重试，不进行常驻轮询。
 */
object HookStatusReportPolicy {

    /** system_server 启动后的首次上报延迟，等待 AMS / PMS 完成注册。 */
    const val SYSTEM_SERVER_INITIAL_DELAY_MS = 5_000L

    private val RETRY_DELAYS_MS = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)

    /** 最多重试次数（不含首次延迟后的尝试）。 */
    val MAX_RETRIES: Int get() = RETRY_DELAYS_MS.size

    fun isSystemServer(sourcePackage: String, sourceProcess: String): Boolean =
        HookStatusTargets.canonical(sourcePackage) == HookStatusTargets.SYSTEM &&
            sourceProcess == "system_server"

    fun initialDelayMs(sourcePackage: String, sourceProcess: String, ready: Boolean = false): Long =
        if (!ready && isSystemServer(sourcePackage, sourceProcess)) SYSTEM_SERVER_INITIAL_DELAY_MS else 0L

    /** 第 [attempt] 次失败后的重试延迟（从 0 开始）；超出上限返回 `null`。 */
    fun retryDelayMs(attempt: Int): Long? = RETRY_DELAYS_MS.getOrNull(attempt)

    fun shouldAttemptSend(
        systemServer: Boolean,
        activityServiceReady: Boolean,
        packageServiceReady: Boolean,
    ): Boolean = !systemServer || (activityServiceReady && packageServiceReady)
}
