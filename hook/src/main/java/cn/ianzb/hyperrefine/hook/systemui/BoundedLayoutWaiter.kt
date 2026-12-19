package cn.ianzb.hyperrefine.hook.systemui

/**
 * 有上限、可取消、去重的布局等待调度器。
 *
 * 同一时刻最多只保留一个待执行回调；达到尝试上限、成功后或显式取消时移除回调并结束。
 * 调度动作由调用方注入，便于在纯 JVM 测试中验证生命周期与重试预算。
 */
internal class BoundedLayoutWaiter(
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
    private val postDelayed: (Runnable, Long) -> Unit,
    private val removeCallbacks: (Runnable) -> Unit,
) {
    init {
        require(maxAttempts > 0) { "maxAttempts must be positive" }
        require(retryDelayMs >= 0L) { "retryDelayMs must be non-negative" }
    }

    enum class Outcome { APPLIED, EXHAUSTED, CANCELLED }

    private var active = false
    private var scheduled = false
    private var attempts = 0
    private var task: Runnable? = null
    private var result: ((Outcome) -> Unit)? = null

    val isActive: Boolean get() = active

    fun start(onAttempt: () -> Boolean, onResult: (Outcome) -> Unit) {
        if (active) return
        active = true
        scheduled = false
        attempts = 0
        result = onResult
        val runnable = Runnable { runAttempt(onAttempt) }
        task = runnable
        schedule(runnable, 0L)
    }

    fun cancel() {
        finish(Outcome.CANCELLED)
    }

    private fun schedule(runnable: Runnable, delayMs: Long) {
        if (!active || scheduled) return
        scheduled = true
        postDelayed(runnable, delayMs)
    }

    private fun runAttempt(onAttempt: () -> Boolean) {
        scheduled = false
        if (!active) return
        attempts++
        val applied = try {
            onAttempt()
        } catch (_: Throwable) {
            false
        }
        when {
            applied -> finish(Outcome.APPLIED)
            attempts >= maxAttempts -> finish(Outcome.EXHAUSTED)
            else -> schedule(task ?: return, retryDelayMs)
        }
    }

    private fun finish(outcome: Outcome) {
        if (!active) return
        active = false
        scheduled = false
        val runnable = task
        task = null
        if (runnable != null) {
            try {
                removeCallbacks(runnable)
            } catch (_: Throwable) {
            }
        }
        val callback = result
        result = null
        callback?.invoke(outcome)
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 12
        const val DEFAULT_RETRY_DELAY_MS = 50L
    }
}
