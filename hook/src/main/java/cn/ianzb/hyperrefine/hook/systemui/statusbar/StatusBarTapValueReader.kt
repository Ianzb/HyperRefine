package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 状态栏空白区域点击 Hook 读取状态流数值与命令队列状态位的反射工具（不依赖 Android API，可 JVM 单测）。
 */
internal object StatusBarTapValueReader {

    private const val MAX_UNWRAP_DEPTH = 2

    /** 按状态流字段声明类型解析一次取值方式，避免每次点击重复查找反射成员。 */
    class FlowAccessor(flowType: Class<*>) {
        private val getter: Method? = flowType.methodOrNull("getValue")
            ?.takeIf { it.parameterTypes.isEmpty() && !Modifier.isStatic(it.modifiers) }
            ?: flowType.methodOrNull("get")
                ?.takeIf { it.parameterTypes.isEmpty() && !Modifier.isStatic(it.modifiers) }
        private val valueField: Field? = if (getter == null) {
            flowType.fieldOrNull("value")?.takeIf { !Modifier.isStatic(it.modifiers) }
        } else {
            null
        }

        fun read(flow: Any): Any? {
            getter?.let { runCatching { it.invoke(flow) }.getOrNull()?.let { value -> return value } }
            valueField?.let { runCatching { it.get(flow) }.getOrNull()?.let { value -> return value } }
            return null
        }
    }

    /** 优先使用已解析的访问器，失败时回退到通用取值（支持 getValue / get / value 字段与一层包装解包）。 */
    fun readFlow(accessor: FlowAccessor?, flow: Any): Any? =
        accessor?.read(flow) ?: readFallback(flow)

    fun readFallback(stateFlow: Any, depth: Int = 0): Any? {
        if (depth > MAX_UNWRAP_DEPTH) return null
        val cls = stateFlow.javaClass
        for (name in arrayOf("getValue", "get")) {
            val accessor = runCatching { cls.methodOrNull(name) }.getOrNull() ?: continue
            if (accessor.parameterTypes.isNotEmpty() || Modifier.isStatic(accessor.modifiers)) continue
            val result = runCatching { accessor.invoke(stateFlow) }.getOrNull()
            if (result != null) return result
        }
        val valueField = runCatching { cls.fieldOrNull("value") }.getOrNull()
        if (valueField != null && !Modifier.isStatic(valueField.modifiers)) {
            runCatching { valueField.get(stateFlow) }.getOrNull()?.let { return it }
        }
        // ReadonlyStateFlow 等包装类内部持有 StateFlow，必要时解包后再取值。
        var current: Class<*>? = cls
        while (current != null) {
            val currentClass = current
            val fields = runCatching { currentClass.declaredFields }
                .getOrDefault(emptyArray<Field>())
            for (field in fields) {
                if (Modifier.isStatic(field.modifiers) || !isFlowLike(field.type)) continue
                val inner = runCatching {
                    field.isAccessible = true
                    field.get(stateFlow)
                }.getOrNull() ?: continue
                if (inner === stateFlow) continue
                val unwrapped = readFallback(inner, depth + 1)
                if (unwrapped != null) return unwrapped
            }
            current = currentClass.superclass
        }
        return null
    }

    /** 从状态流值（Int、Pair 的第一个元素或带 getFirst / component1 / first 字段的对象）提取状态位。 */
    fun extractFirstInt(value: Any): Int? {
        if (value is Int) return value
        if (value is Pair<*, *>) {
            (value.first as? Int)?.let { return it }
        }
        val cls = value.javaClass
        for (name in arrayOf("getFirst", "component1")) {
            val method = runCatching { cls.methodOrNull(name) }.getOrNull()
            val result = runCatching { method?.invoke(value) }.getOrNull()
            if (result is Int) return result
        }
        val result = runCatching { cls.fieldOrNull("first")?.get(value) }.getOrNull()
        return result as? Int
    }

    private fun isFlowLike(type: Class<*>): Boolean {
        if (type.isPrimitive || type.isArray || type == Any::class.java || type == String::class.java) {
            return false
        }
        val name = type.name
        if (name == "kotlinx.coroutines.flow.MutableStateFlow" ||
            name == "kotlinx.coroutines.flow.StateFlow" ||
            name.startsWith("kotlinx.coroutines.flow.StateFlowImpl")
        ) {
            return true
        }
        return runCatching {
            val getter = type.methodOrNull("getValue")
            getter != null && getter.parameterTypes.isEmpty() && !Modifier.isStatic(getter.modifiers)
        }.getOrDefault(false)
    }
}
