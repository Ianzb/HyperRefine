/*
 * Modified for HyperRefine: unifies direct system-API fallback paths with state confirmation; write API
 * failures are reported as failures and unconfirmed/unknown/oscillating outcomes use neutral feedback.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

internal sealed class CapsuleFallbackAction {
    data class Message(val text: String) : CapsuleFallbackAction()
    data class Confirm(
        val label: String,
        val beforeActive: Boolean?,
        val readActive: () -> Boolean?,
    ) : CapsuleFallbackAction()
    object Deferred : CapsuleFallbackAction()
}

internal object CapsuleFallbackPolicy {
    fun outcomeMessage(label: String, enabled: Boolean): String =
        if (enabled) "${label}已开启" else "${label}已关闭"

    fun neutralMessage(label: String): String = "${label}切换已触发"

    fun failureMessage(label: String): String =
        if (label == "Wi-Fi") "切换 Wi-Fi 失败" else "切换${label}失败"

    fun afterWrite(
        label: String,
        beforeActive: Boolean?,
        write: () -> Boolean,
        readActive: () -> Boolean?,
        failureText: String = failureMessage(label),
        onError: (Throwable) -> Unit = {},
    ): CapsuleFallbackAction {
        val accepted = try {
            write()
        } catch (t: Throwable) {
            onError(t)
            false
        }
        return if (accepted) {
            CapsuleFallbackAction.Confirm(label, beforeActive, readActive)
        } else {
            CapsuleFallbackAction.Message(failureText)
        }
    }
}

internal class CapsuleOutcomeConfirmation(
    private val label: String,
    private val beforeActive: Boolean?,
    startedAtMs: Long,
) {
    sealed class Decision {
        data class Wait(val delayMs: Long) : Decision()
        data class Toast(val text: String) : Decision()
    }

    private val feedback = CapsuleActionFeedback(beforeActive, startedAtMs)

    fun poll(nowMs: Long, readActive: () -> Boolean?): Decision {
        val after = if (beforeActive == null) {
            null
        } else {
            try {
                readActive()
            } catch (_: Throwable) {
                null
            }
        }
        return when (val decision = feedback.poll(nowMs, after)) {
            is CapsuleActionFeedback.Decision.Finish -> {
                val text = decision.active?.let { CapsuleFallbackPolicy.outcomeMessage(label, it) }
                    ?: CapsuleFallbackPolicy.neutralMessage(label)
                Decision.Toast(text)
            }
            is CapsuleActionFeedback.Decision.Wait -> Decision.Wait(decision.delayMs)
        }
    }
}
