package cn.ianzb.hyperrefine.hook.health

object HealthFocusNotifyPolicy {

    /** 启用时白名单判定恒为 true；关闭时返回 null，不改变原方法结果。 */
    fun resolveWhitelistResult(enabled: Boolean): Boolean? = if (enabled) true else null

    fun isSupportedMethod(
        isStatic: Boolean,
        parameterCount: Int,
        firstParameterIsString: Boolean,
        returnsBoolean: Boolean,
    ): Boolean = !isStatic && parameterCount == 1 && firstParameterIsString && returnsBoolean
}
