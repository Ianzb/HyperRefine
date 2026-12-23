package cn.ianzb.hyperrefine.hook.xposed

import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private val callbackWarned = ConcurrentHashMap.newKeySet<String>()

private fun warnCallbackOnce(label: String, t: Throwable) {
    if (callbackWarned.add(label)) {
        try { HookHelper.log("HookExt callback error [$label]", t) } catch (_: Throwable) {}
    }
}

fun findClassOrNull(name: String, loader: ClassLoader?): Class<*>? =
    runCatching {
        Class.forName(name, false, loader ?: ClassLoader.getSystemClassLoader())
    }.getOrNull()

fun Class<*>.methodOrNull(name: String, vararg params: Class<*>): Method? {
    var current: Class<*>? = this
    while (current != null) {
        val m = runCatching { current.getDeclaredMethod(name, *params) }.getOrNull()
        if (m != null) {
            try { m.isAccessible = true } catch (_: Throwable) {}
            return m
        }
        current = current.superclass
    }
    return null
}

fun Class<*>.requireMethod(name: String, vararg params: Class<*>): Method =
    methodOrNull(name, *params) ?: throw NoSuchMethodException("$name(${params.joinToString { it.name }}) in ${this.name}")

fun Class<*>.methodsNamed(
    name: String,
    declaredOnly: Boolean = false,
    predicate: (Method) -> Boolean = { true },
): List<Method> {
    val out = LinkedHashMap<String, Method>()
    var current: Class<*>? = this
    while (current != null) {
        val declared = try { current.declaredMethods } catch (_: Throwable) { emptyArray() }
        for (m in declared) {
            if (m.name != name) continue
            val sig = m.parameterTypes.joinToString(",") { it.name } + ":" + m.returnType.name
            if (out.containsKey(sig)) continue
            if (predicate(m)) {
                try { m.isAccessible = true } catch (_: Throwable) {}
                out[sig] = m
            }
        }
        if (declaredOnly) break
        current = current.superclass
    }
    return out.values.toList()
}

fun Class<*>.fieldOrNull(name: String): Field? {
    var current: Class<*>? = this
    while (current != null) {
        val f = runCatching { current.getDeclaredField(name) }.getOrNull()
        if (f != null) {
            try { f.isAccessible = true } catch (_: Throwable) {}
            return f
        }
        current = current.superclass
    }
    return null
}

fun safeBefore(
    executable: Executable,
    label: String = executable.name,
    callback: (HookParam) -> Unit,
): HookHandle {
    HookHelper.deoptimize(executable)
    return HookHelper.hookBefore(executable) { param ->
        try {
            callback(param)
        } catch (t: Throwable) {
            warnCallbackOnce(label, t)
        }
    }
}

fun safeAfter(
    executable: Executable,
    label: String = executable.name,
    callback: (HookParam) -> Unit,
): HookHandle {
    HookHelper.deoptimize(executable)
    return HookHelper.hookAfter(executable) { param ->
        try {
            callback(param)
        } catch (t: Throwable) {
            warnCallbackOnce(label, t)
        }
    }
}

fun safeReplace(
    executable: Executable,
    label: String = executable.name,
    onError: (HookParam) -> Any?,
    callback: (HookParam) -> Any?,
): HookHandle {
    HookHelper.deoptimize(executable)
    return HookHelper.hookReplace(executable) { param ->
        try {
            callback(param)
        } catch (t: Throwable) {
            warnCallbackOnce(label, t)
            onError(param)
        }
    }
}

fun setStaticNonFinalInt(clazz: Class<*>, name: String, value: Int) {
    val f = clazz.fieldOrNull(name) ?: throw NoSuchFieldException("${clazz.name}#$name")
    require(Modifier.isStatic(f.modifiers) && !Modifier.isFinal(f.modifiers) && f.type == Int::class.javaPrimitiveType) {
        "Field ${clazz.name}#$name is not non-final static int"
    }
    f.setInt(null, value)
}

fun setStaticNonFinalBoolean(clazz: Class<*>, name: String, value: Boolean) {
    val f = clazz.fieldOrNull(name) ?: throw NoSuchFieldException("${clazz.name}#$name")
    require(Modifier.isStatic(f.modifiers) && !Modifier.isFinal(f.modifiers) && f.type == Boolean::class.javaPrimitiveType) {
        "Field ${clazz.name}#$name is not non-final static boolean"
    }
    f.setBoolean(null, value)
}

private val PACKAGE_SPLIT_REGEX = Regex("[,，;；\\s]+")

fun parsePackageSet(raw: String?): Set<String> {
    if (raw.isNullOrBlank()) return emptySet()
    return raw.split(PACKAGE_SPLIT_REGEX)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toCollection(LinkedHashSet())
}

fun stackContainsFragment(vararg fragments: String): Boolean = stackMatches(
    Thread.currentThread().stackTrace.map { "${it.className}.${it.methodName}" },
    *fragments,
)

fun stackMatches(frames: List<String>, vararg fragments: String): Boolean {
    if (fragments.isEmpty()) return false
    val limit = minOf(frames.size, 100)
    for (i in 0 until limit) {
        val line = frames[i]
        if (fragments.any { line.contains(it) }) return true
    }
    return false
}
