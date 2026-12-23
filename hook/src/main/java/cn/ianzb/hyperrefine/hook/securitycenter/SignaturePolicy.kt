package cn.ianzb.hyperrefine.hook.securitycenter

/** 各子开关共用的方法签名安全校验（纯 JVM 反射类型判断，不触发 Android 框架调用）。 */
internal object SignaturePolicy {
    fun isZeroParamBoolean(returnType: Class<*>, paramCount: Int, isAbstract: Boolean): Boolean =
        returnType == Boolean::class.javaPrimitiveType && paramCount == 0 && !isAbstract

    fun isSingleStringParamBoolean(
        returnType: Class<*>,
        paramTypes: List<Class<*>>,
        isAbstract: Boolean,
    ): Boolean =
        returnType == Boolean::class.javaPrimitiveType &&
            paramTypes.size == 1 &&
            paramTypes[0] == String::class.java &&
            !isAbstract

    enum class VoidBooleanAction {
        SKIP_VOID,
        RETURN_FALSE,
        DO_NOT_HOOK,
    }

    /** void 方法跳过原调用返回 null，boolean 方法返回 false，其它返回类型一律不挂载。 */
    fun voidOrBooleanSkipAction(isVoid: Boolean, isBoolean: Boolean): VoidBooleanAction = when {
        isVoid -> VoidBooleanAction.SKIP_VOID
        isBoolean -> VoidBooleanAction.RETURN_FALSE
        else -> VoidBooleanAction.DO_NOT_HOOK
    }
}
