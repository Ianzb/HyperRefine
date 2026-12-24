package cn.ianzb.hyperrefine.hook.safemode

/**
 * 自动安全模式启动计数的纯 Kotlin 状态策略（可单测）。
 *
 * 处理重复上报去重、包 / 模块更新后的计数重置、手动重启宽限与连续快速启动累计；
 * 仅负责计数与触发判定，不涉及安全模式标记的自动清除。
 */
object SafeModeStartPolicy {

    data class PackageIdentity(
        val packageVersionCode: Long = UNKNOWN,
        val packageLastUpdateTime: Long = UNKNOWN,
        val moduleVersionCode: Long = UNKNOWN,
    ) {
        companion object {
            const val UNKNOWN = -1L
        }
    }

    data class State(
        val count: Int = 0,
        val lastStartAtMs: Long = 0L,
        val lastStartToken: String? = null,
        val userRestartAtMs: Long = 0L,
        val identity: PackageIdentity = PackageIdentity(),
    )

    data class Outcome(
        val ignore: Boolean = false,
        val nextState: State,
        val enterSafeMode: Boolean = false,
        val resetForIdentityChange: Boolean = false,
    )

    fun evaluate(
        packageName: String,
        processName: String,
        startToken: String?,
        nowMs: Long,
        state: State,
        identity: PackageIdentity?,
    ): Outcome {
        if (!SafeModePolicy.shouldCountStart(packageName, processName)) {
            return Outcome(ignore = true, nextState = state)
        }
        val token = startToken?.takeIf { it.isNotBlank() }
        if (token != null && state.lastStartToken == token) {
            return Outcome(ignore = true, nextState = state)
        }

        var count = state.count
        var lastStartAtMs = state.lastStartAtMs
        var lastToken = state.lastStartToken
        var userRestartAtMs = state.userRestartAtMs
        var storedIdentity = state.identity
        var resetForIdentity = false

        if (identity != null && identity != storedIdentity) {
            val hasLegacyData = storedIdentity != PackageIdentity() ||
                state.count != 0 || state.lastStartAtMs != 0L
            if (hasLegacyData) {
                count = 0
                lastStartAtMs = 0L
                lastToken = null
                userRestartAtMs = 0L
                resetForIdentity = true
            }
            storedIdentity = identity
        }

        val inUserRestartGrace = userRestartAtMs > 0L &&
            nowMs >= userRestartAtMs &&
            nowMs - userRestartAtMs <= SafeModePolicy.USER_RESTART_GRACE_MS
        val nextCount: Int
        if (inUserRestartGrace) {
            // 手动重启后的首次启动：记为一次正常启动，不参与崩溃累计。
            nextCount = 1
        } else {
            val recent = lastStartAtMs > 0L &&
                nowMs >= lastStartAtMs &&
                nowMs - lastStartAtMs <= SafeModePolicy.SURVIVE_WINDOW_MS
            nextCount = if (recent) (count + 1).coerceAtLeast(1) else 1
        }
        val nextState = State(
            count = nextCount,
            lastStartAtMs = nowMs,
            lastStartToken = token ?: lastToken,
            userRestartAtMs = 0L,
            identity = identity ?: state.identity,
        )
        return Outcome(
            ignore = false,
            nextState = nextState,
            enterSafeMode = nextCount >= SafeModePolicy.thresholdFor(packageName),
            resetForIdentityChange = resetForIdentity,
        )
    }
}
