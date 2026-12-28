package cn.ianzb.hyperrefine.hook.health

/** 表盘试用限制解除的常量与时间计算，便于单元测试。 */
internal object HealthWatchFaceTrialPolicy {
    const val WATCH_FACE_MODULE_CLASS = "com.xiaomi.wearable.yrn.modules.WatchFaceModule"
    const val WATCH_FACE_METHOD = "getEnterFaceMarketTime"
    const val PROMISE_CLASS = "com.facebook.react.bridge.Promise"

    const val TRIAL_OFFSET_MS: Long = 100L * 365L * 24L * 60L * 60L * 1000L

    fun resolveTimestamp(nowMs: Long): Double = (nowMs + TRIAL_OFFSET_MS).toDouble()

    fun isSupportedMethod(
        isStatic: Boolean,
        returnTypeIsVoid: Boolean,
        firstParameterIsString: Boolean,
        secondParameterIsPromise: Boolean,
        parameterCount: Int,
    ): Boolean = !isStatic &&
        returnTypeIsVoid &&
        parameterCount == 2 &&
        firstParameterIsString &&
        secondParameterIsPromise
}
