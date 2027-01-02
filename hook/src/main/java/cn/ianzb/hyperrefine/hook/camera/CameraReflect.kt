package cn.ianzb.hyperrefine.hook.camera

import java.lang.reflect.Method

internal fun findMethodInHierarchy(
    clazz: Class<*>,
    name: String,
    vararg parameterTypes: Class<*>,
): Method? {
    var current: Class<*>? = clazz
    while (current != null) {
        val method = runCatching { current.getDeclaredMethod(name, *parameterTypes) }.getOrNull()
        if (method != null) {
            method.isAccessible = true
            return method
        }
        current = current.superclass
    }
    return null
}
