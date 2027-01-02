package cn.ianzb.hyperrefine.hook.settings

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OTG 保活策略（纯 JVM 可测）。
 *
 * HyperOS 在 OTG 开启后 10 分钟未使用会自动关闭，实际关断由底层固件执行。
 * 在 OTG 处于开启状态期间定期向 `cc_toggle` 重新写入开启值以刷新空闲计时；
 * 仅当节点当前已为开启时才写入，用户关闭 OTG 后不会主动重新开启。
 */
internal object OtgKeepAlivePolicy {
    const val CHECK_INTERVAL_MS: Long = 60_000L
    const val REFRESH_INTERVAL_MS: Long = 4 * 60_000L
    const val AUTO_OFF_TIMEOUT_MS: Long = 10 * 60_000L

    data class Step(
        val shouldWrite: Boolean,
        val nextLastRefreshMs: Long,
    )

    fun step(nowMs: Long, lastRefreshMs: Long, enabled: Boolean): Step {
        if (!enabled) return Step(shouldWrite = false, nextLastRefreshMs = 0L)
        if (lastRefreshMs <= 0L || lastRefreshMs > nowMs) {
            return Step(shouldWrite = true, nextLastRefreshMs = nowMs)
        }
        if (nowMs - lastRefreshMs >= REFRESH_INTERVAL_MS) {
            return Step(shouldWrite = true, nextLastRefreshMs = nowMs)
        }
        return Step(shouldWrite = false, nextLastRefreshMs = lastRefreshMs)
    }
}

/** `cc_toggle` 节点定位与读写；只操作已存在的节点，不创建新文件。 */
internal object OtgKeepAliveNode {
    const val XM_POWER_TOGGLE_PATH: String = "/sys/class/xm_power/typec/cc_toggle"
    val defaultToggleCandidates: List<File> = listOf(
        File(XM_POWER_TOGGLE_PATH),
        File("/sys/class/qcom-battery/cc_toggle"),
        File("/sys/class/power_supply/battery/cc_toggle"),
    )

    private val ENABLED_BYTES = byteArrayOf('1'.code.toByte())

    fun findToggleNode(candidates: List<File> = defaultToggleCandidates): File? =
        candidates.firstOrNull { it.isFile && it.canRead() && it.canWrite() }

    /** 同目录存在 `otg_ui_support` 时要求其为 1；旧平台没有该节点时视为可尝试。 */
    fun isOtgSupported(toggleNode: File): Boolean {
        val support = File(toggleNode.parentFile, "otg_ui_support")
        if (Files.notExists(support.toPath())) return true
        return runCatching { support.isFile && support.readText().trim() == "1" }.getOrDefault(false)
    }

    fun readEnabled(toggleNode: File): Boolean = toggleNode.readText().trim() == "1"

    fun writeEnabled(toggleNode: File): Boolean {
        // 采样和实际刷新之间，用户可能已关闭 OTG。禁止重建消失的节点。
        if (!readEnabled(toggleNode)) return false
        Files.write(toggleNode.toPath(), ENABLED_BYTES, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
        return true
    }
}

/**
 * 阻止系统在 OTG 开启后 10 分钟未使用时自动关闭。
 *
 * 仅作用于设置主进程：设置进程以 uid 1000 / `system_app` 运行，可直接读写
 * `/sys/class/xm_power/typec/cc_toggle`（`0660 system system`），无需 Root。
 * 看护线程随设置进程存活；进程退出后停止，重建时按当前节点状态恢复。
 */
class OtgKeepAliveHook : BaseHook() {

    override val key: String = SettingsExtraKeys.OTG_KEEP_ALIVE

    override fun init() {
        if (target.processName != target.packageName) {
            throw HookSkippedException("otg keep-alive only runs in main settings process")
        }
        val node = OtgKeepAliveNode.findToggleNode()
            ?: throw HookSkippedException("writable cc_toggle node not found")
        if (!OtgKeepAliveNode.isOtgSupported(node)) {
            throw HookSkippedException("otg_ui_support is not enabled")
        }
        if (!started.compareAndSet(false, true)) return
        try {
            OtgKeepAliveRuntime(node).start()
        } catch (failure: Throwable) {
            started.set(false)
            throw failure
        }
        HookHelper.log("$tag: keep-alive thread started on ${node.path}")
    }

    private companion object {
        val started = AtomicBoolean(false)
    }
}

private const val OTG_KEEP_ALIVE_THREAD_NAME = "HyperRefine-OtgKeepAlive"

private class OtgKeepAliveRuntime(private val node: File) {

    fun start() {
        Thread(::runLoop, OTG_KEEP_ALIVE_THREAD_NAME).apply {
            isDaemon = true
            start()
        }
    }

    private fun runLoop() {
        var lastRefreshMs = 0L
        var readFailureLogged = false
        var writeFailureLogged = false
        var firstWriteLogged = false
        while (true) {
            val enabled = try {
                val value = OtgKeepAliveNode.readEnabled(node)
                readFailureLogged = false
                value
            } catch (t: Throwable) {
                if (!readFailureLogged) {
                    readFailureLogged = true
                    HookHelper.log("OtgKeepAliveHook: read cc_toggle failed", t)
                }
                null
            }

            if (enabled == null) {
                lastRefreshMs = 0L
            } else {
                val step = OtgKeepAlivePolicy.step(nowMs(), lastRefreshMs, enabled)
                if (step.shouldWrite) {
                    try {
                        val refreshed = OtgKeepAliveNode.writeEnabled(node)
                        lastRefreshMs = if (refreshed) step.nextLastRefreshMs else 0L
                        if (refreshed && !firstWriteLogged) {
                            firstWriteLogged = true
                            HookHelper.log("OtgKeepAliveHook: cc_toggle refreshed")
                        }
                        if (refreshed && writeFailureLogged) {
                            writeFailureLogged = false
                            HookHelper.log("OtgKeepAliveHook: cc_toggle refresh recovered")
                        }
                    } catch (t: Throwable) {
                        if (!writeFailureLogged) {
                            writeFailureLogged = true
                            HookHelper.log("OtgKeepAliveHook: refresh cc_toggle failed", t)
                        }
                    }
                } else {
                    lastRefreshMs = step.nextLastRefreshMs
                }
            }

            try {
                Thread.sleep(OtgKeepAlivePolicy.CHECK_INTERVAL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000L
}
