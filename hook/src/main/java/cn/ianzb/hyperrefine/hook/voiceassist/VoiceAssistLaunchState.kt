package cn.ianzb.hyperrefine.hook.voiceassist

import android.os.SystemClock
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method

/**
 * 记录最近一次 `VoiceService` 处理 Intent 时的启动来源，并复用旧版电源键的 PowerWake 光效。
 *
 * 双击小白条时 `voice_assist_start_from_key` 会先到 VoiceService，但不一定原样带到聊天
 * Activity 的 Intent；聊天首帧读取这里即可判断来源。
 */
object VoiceAssistLaunchState {

    @Volatile
    var startFrom: String? = null
        private set

    @Volatile
    var updatedAt: Long = 0L
        private set

    @Volatile
    private var voiceService: Any? = null

    @Volatile
    private var powerWakeImpl: Any? = null

    @Volatile
    private var powerWakeStart: Method? = null

    fun record(value: String?) {
        if (value.isNullOrBlank()) return
        startFrom = value
        updatedAt = SystemClock.uptimeMillis()
    }

    fun attachService(service: Any?) {
        if (service != null) voiceService = service
    }

    /** 当前记录的启动来源是否仍在有效时间窗内（优先于应用侧兜底读取）。 */
    fun hasRecentLaunch(maxAgeMs: Long): Boolean {
        val value = startFrom
        return !value.isNullOrBlank() &&
            updatedAt != 0L &&
            SystemClock.uptimeMillis() - updatedAt <= maxAgeMs
    }

    /**
     * 启动官方 PowerWake。8.3.30 的电源键实现位于 `ms1.j.c`：
     * - `os1.k` 使用私有 `r()`；
     * - `os1.p` 使用私有 `h()`；
     * - 旧实现 `ns1.r` 使用 `g()`。
     */
    fun startPowerWake(): Boolean {
        val cached = powerWakeStart
        val impl = powerWakeImpl
        if (cached != null && impl != null) {
            return invoke(cached, impl)
        }

        val service = voiceService ?: return false
        val managerClass = Reflect.findClassIfExists(POWER_MANAGER_CLASS, service.javaClass.classLoader)
            ?: return false
        var manager = runCatching { Reflect.findField(managerClass, "c").get(null) }.getOrNull()
        if (manager == null) {
            runCatching {
                val singleton = Reflect.findField(managerClass, "a").get(null)
                val process = managerClass.declaredMethods.firstOrNull {
                    it.name == "process" && it.parameterCount == 2
                } ?: return@runCatching
                process.isAccessible = true
                process.invoke(singleton, service, true)
            }.onFailure { HookHelper.log("VoiceAssistLaunchState: PowerWake process failed", it) }
            manager = runCatching { Reflect.findField(managerClass, "c").get(null) }.getOrNull()
        }
        if (manager == null) {
            HookHelper.log("VoiceAssistLaunchState: PowerWake manager missing")
            return false
        }

        // OS3 的 ms1.j.c 是 os1.b，真实实现在字段 d；HyperOS 4 的 ns1.e 用字段 e。
        val target = runCatching { Reflect.findField(manager.javaClass, "d").get(manager) }.getOrNull()
            ?: runCatching { Reflect.findField(manager.javaClass, "e").get(manager) }.getOrNull()
            ?: run {
                HookHelper.log("VoiceAssistLaunchState: PowerWake impl missing on ${manager.javaClass.name}")
                return false
            }

        val methodName = when (val name = target.javaClass.name) {
            "os1.k", "os1.p" -> if (name == "os1.k") "r" else "h"
            else -> if (name.endsWith(".os1.k")) "r" else if (name.endsWith(".os1.p")) "h" else "g"
        }
        val start = target.javaClass.declaredMethods.firstOrNull {
            it.name == methodName && it.parameterCount == 0
        } ?: run {
            HookHelper.log("VoiceAssistLaunchState: PowerWake $methodName missing on ${target.javaClass.name}")
            return false
        }

        powerWakeImpl = target
        powerWakeStart = start
        return invoke(start, target)
    }

    private fun invoke(method: Method, target: Any): Boolean = runCatching {
        method.isAccessible = true
        method.invoke(target)
        true
    }.onFailure { HookHelper.log("VoiceAssistLaunchState: PowerWake invoke failed", it) }
        .getOrDefault(false)

    /**
     * 8.3.30 的 `com.xiaomi.voiceassistant.utils.x6/y6` 保存当前启动来源；
     * 8.4.30 改为 `com.xiaomi.voiceassistant.utils.y5`（`d()` 启动来源、`a()` 查询来源）。
     * VoiceService 没有把 extra 带到聊天 Activity 时，用这里兜底。
     */
    fun refreshFromApp(loader: ClassLoader?) {
        if (loader == null) return
        val value = readLegacyOrigin(loader) ?: readY5Origin(loader) ?: return
        if (value != startFrom) {
            startFrom = value
            updatedAt = SystemClock.uptimeMillis()
        }
    }

    private fun readLegacyOrigin(loader: ClassLoader): String? {
        for (className in APP_ORIGIN_CLASSES) {
            val clazz = Reflect.findClassIfExists(className, loader) ?: continue
            val start = Reflect.findMethodIfExists(clazz, "getVoiceAssistStartFromKey")
                ?.takeIf { java.lang.reflect.Modifier.isStatic(it.modifiers) }
            if (start != null) {
                val origin = runCatching { start.invoke(null) as? String }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                if (origin != null) return origin
            }
            val last = Reflect.findMethodIfExists(clazz, "getLastQueryOrigin")
                ?.takeIf { java.lang.reflect.Modifier.isStatic(it.modifiers) } ?: continue
            val origin = runCatching { last.invoke(null) as? String }.getOrNull()
                ?.takeIf { it.isNotBlank() }
            if (origin != null) return origin
        }
        return null
    }

    private fun readY5Origin(loader: ClassLoader): String? {
        val clazz = Reflect.findClassIfExists(NEW_ORIGIN_CLASS, loader) ?: return null
        for (name in NEW_ORIGIN_METHODS) {
            val method = clazz.declaredMethods.firstOrNull {
                it.name == name &&
                    it.parameterCount == 0 &&
                    java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                    it.returnType == String::class.java
            } ?: continue
            val value = runCatching {
                method.isAccessible = true
                method.invoke(null) as? String
            }.getOrNull()
            if (isUsableNewOrigin(value)) return value
        }
        return null
    }

    fun isDoubleClickGestureLine(): Boolean = matchesDoubleClickGestureLine(startFrom)

    private val APP_ORIGIN_CLASSES = listOf(
        "com.xiaomi.voiceassistant.utils.y6",
        "com.xiaomi.voiceassistant.utils.x6",
    )
    private const val POWER_MANAGER_CLASS = "ms1.j"
    private const val NEW_ORIGIN_CLASS = "com.xiaomi.voiceassistant.utils.y5"
    private val NEW_ORIGIN_METHODS = listOf("d", "a")

    fun matchesDoubleClickGestureLine(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val candidate = value.substringAfterLast("&&").takeIf { it.isNotBlank() } ?: value
        if (!candidate.startsWith("double_click") && !value.startsWith("double_click")) return false
        val matched = if (candidate.startsWith("double_click")) candidate else value
        return matched.contains("gesture_line") ||
            matched.contains("fullscreen") ||
            matched.contains("full_screen")
    }

    fun isUsableNewOrigin(value: String?): Boolean =
        !value.isNullOrBlank() && !value.equals("none", ignoreCase = true)
}
