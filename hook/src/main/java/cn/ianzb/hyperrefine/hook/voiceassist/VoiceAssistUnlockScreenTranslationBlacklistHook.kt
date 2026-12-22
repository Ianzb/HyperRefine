package cn.ianzb.hyperrefine.hook.voiceassist

import android.app.Service
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 解除屏幕翻译的应用黑名单限制。
 *
 * 当前版本 `com.xiaomi.voiceassist.ScreenTranslationService` 用静态集合字段保存受限制应用，
 * 默认包含 `"com.tencent.mm"`。服务在判断顶层应用是否受限、以及处理受限应用逻辑时读取该集合。
 * 本 hook 在服务生命周期入口同步开关状态：
 * - 开启时把已校验的静态集合字段替换为新的空的可变集合；
 * - 关闭时若字段仍指向本 hook 写入的集合，则恢复为首次替换前的原始集合引用。
 *
 * 原始集合对象不会被原地清空或修改；字段替换优先使用反射，失败时回退到 `sun.misc.Unsafe`
 * 并读回校验，失败则尝试回滚并保留原始集合引用，以便后续关闭开关或再次同步时重试恢复。
 * 服务类、生命周期方法与锚点字段在安装任何回调前完成解析和校验，
 * 缺失或结构不符时抛出异常、不安装回调（fail-closed）。
 *
 * 目标进程：`com.miui.voiceassist`。
 */
class VoiceAssistUnlockScreenTranslationBlacklistHook : BaseHook() {

    override val key: String = VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST

    private val lock = Any()

    private var blacklistFields: List<Field> = emptyList()

    private val applied = LinkedHashMap<Field, AppliedEntry>()

    private val appliedLogged = AtomicBoolean(false)

    override fun init() {
        val loader = target.classLoader
            ?: throw IllegalStateException("$tag: target class loader unavailable")
        val clazz = Reflect.findClassIfExists(SERVICE_CLASS, loader)
            ?: throw IllegalStateException("$tag: $SERVICE_CLASS not found")
        require(Service::class.java.isAssignableFrom(clazz)) {
            "$tag: $SERVICE_CLASS is not a Service"
        }
        val lifecycleMethods = resolveLifecycleMethods(clazz)
        val fields = clazz.declaredFields.filter { field ->
            isStaticSetField(field) && containsAnchor(readField(field), BLACKLIST_ANCHOR)
        }
        require(fields.size == 1) {
            "$tag: expected 1 screen translation blacklist field, got ${fields.size}"
        }
        blacklistFields = fields
        HookHelper.log("$tag: resolved ${clazz.name}.${fields.single().name} and lifecycle ${lifecycleMethods.joinToString { it.name }}")

        HookHelper.hookAfter(lifecycleMethods.first { it.name == "onCreate" }) { syncBlacklist() }
        HookHelper.hookBefore(lifecycleMethods.first { it.name == "onStartCommand" }) { syncBlacklist() }
        HookHelper.hookBefore(lifecycleMethods.first { it.name == "onBind" }) { syncBlacklist() }
    }

    private fun resolveLifecycleMethods(clazz: Class<*>): List<Method> =
        LIFECYCLE_SPECS.map { spec ->
            val candidates = clazz.declaredMethods.filter { it.name == spec.name }
            require(candidates.size == 1) {
                "$tag: expected 1 ${spec.name} method, got ${candidates.size}"
            }
            val method = candidates.single()
            verifyLifecycleMethod(method)
            method
        }

    /** 每次生命周期入口都实时读取开关，异常只记录日志并保持宿主原有行为。 */
    private fun syncBlacklist() {
        try {
            val enabled = HookPrefs.getBoolean(key, false)
            synchronized(lock) {
                if (enabled) applyBlacklistLocked() else restoreBlacklistLocked()
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: screen translation blacklist sync failed", t)
        }
    }

    private fun applyBlacklistLocked() {
        if (blacklistFields.isEmpty()) return
        for (field in blacklistFields) {
            val existing = applied[field]
            val original = try {
                readField(field)
            } catch (t: Throwable) {
                HookHelper.log("$tag: read blacklist field ${field.name} failed", t)
                continue
            }
            if (existing != null && original === existing.replacement) continue
            if (existing != null) {
                // 字段已被宿主替换为其他集合，不再保留旧快照跟踪。
                applied.remove(field)
            }
            if (!containsAnchor(original, BLACKLIST_ANCHOR)) {
                // 字段不再是已知的受限应用集合，避免覆盖未知状态。
                continue
            }

            val replacement = emptyBlacklistSet()
            try {
                writeField(field, replacement)
                val after = readField(field)
                check(after === replacement) {
                    "blacklist field read-back mismatch after replace"
                }
                applied[field] = AppliedEntry(original, replacement)
                if (appliedLogged.compareAndSet(false, true)) {
                    HookHelper.log("$tag: screen translation blacklist unlocked")
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: replace blacklist field ${field.name} failed", t)
                rollbackFailedReplaceLocked(field, original, replacement)
            }
        }
    }

    /**
     * 替换失败后的回滚：原始集合对象未被修改，若字段已不是原引用则尝试写回。
     * 若回滚仍失败且字段当前指向本次替换集合，则保留跟踪项，等待后续同步或关闭开关时恢复。
     */
    private fun rollbackFailedReplaceLocked(field: Field, original: Any?, replacement: Set<String>) {
        try {
            val current = readField(field)
            if (current !== original) {
                writeField(field, original)
                check(readField(field) === original) {
                    "blacklist field read-back mismatch after rollback"
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: rollback blacklist field ${field.name} failed", t)
            try {
                if (readField(field) === replacement) {
                    applied[field] = AppliedEntry(original, replacement)
                }
            } catch (readError: Throwable) {
                HookHelper.log("$tag: verify blacklist field ${field.name} after rollback failed", readError)
            }
        }
    }

    private fun restoreBlacklistLocked() {
        if (applied.isEmpty()) return
        val iterator = applied.entries.iterator()
        while (iterator.hasNext()) {
            val (field, entry) = iterator.next()
            try {
                val current = readField(field)
                if (current === entry.replacement) {
                    writeField(field, entry.original)
                    check(readField(field) === entry.original) {
                        "blacklist field read-back mismatch after restore"
                    }
                }
                iterator.remove()
            } catch (t: Throwable) {
                HookHelper.log("$tag: restore blacklist field ${field.name} failed", t)
            }
        }
    }

    private data class AppliedEntry(val original: Any?, val replacement: Set<String>)

    companion object {
        internal const val SERVICE_CLASS = "com.xiaomi.voiceassist.ScreenTranslationService"
        internal const val BLACKLIST_ANCHOR = "com.tencent.mm"

        internal data class LifecycleSpec(
            val name: String,
            val parameterTypeNames: List<String>,
            val returnTypeName: String,
        )

        internal val LIFECYCLE_SPECS: List<LifecycleSpec> = listOf(
            LifecycleSpec("onCreate", emptyList(), "void"),
            LifecycleSpec("onStartCommand", listOf("android.content.Intent", "int", "int"), "int"),
            LifecycleSpec("onBind", listOf("android.content.Intent"), "android.os.IBinder"),
        )

        internal fun isStaticSetField(field: Field): Boolean =
            Modifier.isStatic(field.modifiers) && Set::class.java.isAssignableFrom(field.type)

        internal fun containsAnchor(value: Any?, anchor: String): Boolean =
            value is Set<*> && value.contains(anchor)

        internal fun emptyBlacklistSet(): Set<String> = ConcurrentHashMap.newKeySet<String>()

        internal fun matchesLifecycleShape(
            methodName: String,
            parameterTypeNames: List<String>,
            returnTypeName: String,
            isStatic: Boolean,
            isPublic: Boolean,
        ): Boolean = LIFECYCLE_SPECS.any { spec ->
            spec.name == methodName &&
                spec.parameterTypeNames == parameterTypeNames &&
                spec.returnTypeName == returnTypeName &&
                !isStatic &&
                isPublic
        }

        internal fun verifyLifecycleMethod(method: Method) {
            require(
                matchesLifecycleShape(
                    method.name,
                    method.parameterTypes.map { it.name },
                    method.returnType.name,
                    Modifier.isStatic(method.modifiers),
                    Modifier.isPublic(method.modifiers),
                )
            ) {
                "unexpected lifecycle signature ${method.name}(${method.parameterTypes.joinToString { it.name }})"
            }
        }

        private fun readField(field: Field): Any? {
            field.isAccessible = true
            return field.get(null)
        }

        private fun writeField(field: Field, value: Any?) {
            field.isAccessible = true
            val directError = try {
                field.set(null, value)
                return
            } catch (t: Throwable) {
                t
            }
            try {
                writeFieldViaUnsafe(field, value)
            } catch (t: Throwable) {
                t.addSuppressed(directError)
                throw IllegalStateException("cannot write static field ${field.name}", t)
            }
        }

        private fun writeFieldViaUnsafe(field: Field, value: Any?) {
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val unsafeField = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
            val unsafe = unsafeField.get(null) ?: throw IllegalStateException("Unsafe instance unavailable")
            val base = unsafeClass.getMethod("staticFieldBase", Field::class.java).invoke(unsafe, field)
            val offset = unsafeClass.getMethod("staticFieldOffset", Field::class.java)
                .invoke(unsafe, field) as Long
            val putObject = unsafeClass.getMethod(
                "putObject",
                Any::class.java,
                Long::class.javaPrimitiveType!!,
                Any::class.java,
            )
            putObject.invoke(unsafe, base, offset, value)
        }
    }
}
