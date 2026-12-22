package cn.ianzb.hyperrefine.hook.health

object HealthSplashAdPolicy {

    /** 启用时跳过开屏广告入口；关闭时返回 null，不改变原方法结果。 */
    fun resolveResult(enabled: Boolean): Boolean? = if (enabled) false else null

    fun isSupportedMethod(isStatic: Boolean, parameterCount: Int, returnsBoolean: Boolean): Boolean =
        !isStatic && parameterCount == 0 && returnsBoolean
}
