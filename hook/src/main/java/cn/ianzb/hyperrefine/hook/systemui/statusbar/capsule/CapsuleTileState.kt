/*
 * Modified for HyperRefine: pure reader for live quick-tile active state and
 * lifecycle-listening state used to verify gesture outcomes and route stale tiles.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/** 读取活体快捷磁贴的真实激活状态与监听态（可被 Hook 单测覆盖）。 */
internal object CapsuleTileState {

    private const val STATE_INACTIVE = 1
    private const val STATE_ACTIVE = 2

    /**
     * QSTileImpl 仅在生命周期达到 RESUMED 时保持 Controller/StateFlow 订阅并刷新缓存状态。
     * 控制中心收起后磁贴缓存会陈旧，直接点击会重复旧状态计算出的同一目标，必须回退直接系统 API。
     * 方法缺失、类型异常或抛错一律视为不可点击（fail-closed）。
     */
    fun isListening(tile: Any?): Boolean {
        if (tile == null) return false
        if (hasPublicNoArgMethod(tile, "isDestroyed") && readBoolean(tile, "isDestroyed") != false) {
            return false
        }
        return readBoolean(tile, "isListening") == true
    }

    private fun hasPublicNoArgMethod(tile: Any, name: String): Boolean =
        runCatching { tile.javaClass.getMethod(name).parameterTypes.isEmpty() }.getOrDefault(false)

    private fun readBoolean(tile: Any, name: String): Boolean? = runCatching {
        val method = tile.javaClass.getMethod(name)
        if (method.parameterTypes.isNotEmpty()) return@runCatching null
        val returnType = method.returnType
        if (returnType != Boolean::class.javaPrimitiveType && returnType != Boolean::class.javaObjectType) {
            return@runCatching null
        }
        method.invoke(tile) as? Boolean
    }.getOrNull()

    fun readActive(tile: Any?): Boolean? {
        if (tile == null) return null
        val state = runCatching {
            val method = tile.javaClass.getMethod("getState")
            if (method.parameterTypes.isEmpty()) method.invoke(tile) else null
        }.getOrNull() ?: return null
        val code = when (state) {
            is Number -> state.toInt()
            else -> readStateCode(state)
        } ?: return null
        return when (code) {
            STATE_ACTIVE -> true
            STATE_INACTIVE -> false
            else -> null
        }
    }

    private fun readStateCode(state: Any): Int? {
        val methodCode = runCatching {
            val method = state.javaClass.getMethod("getState")
            if (method.parameterTypes.isEmpty() &&
                (method.returnType == Int::class.javaPrimitiveType || method.returnType == Int::class.javaObjectType)
            ) {
                (method.invoke(state) as? Number)?.toInt()
            } else {
                null
            }
        }.getOrNull()
        val fieldCode = runCatching {
            val field = findField(state.javaClass, "state")
                ?: findField(state.javaClass, "mState")
                ?: return@runCatching null
            field.isAccessible = true
            (field.get(state) as? Number)?.toInt()
        }.getOrNull()
        return listOfNotNull(methodCode, fieldCode)
            .firstOrNull { it == STATE_ACTIVE || it == STATE_INACTIVE }
            ?: methodCode ?: fieldCode
    }

    private fun findField(type: Class<*>, name: String): java.lang.reflect.Field? {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) return field
            current = current.superclass
        }
        return null
    }
}
