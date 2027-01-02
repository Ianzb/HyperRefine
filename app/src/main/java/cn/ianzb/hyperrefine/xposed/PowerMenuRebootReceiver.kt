package cn.ianzb.hyperrefine.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuKeys
import cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuPolicy
import cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuRebootContract
import cn.ianzb.hyperrefine.prefs.PrefsStore

internal fun trustedPowerMenuSender(
    ordered: Boolean,
    senderUid: Int,
    senderPackage: String?,
    uidPackages: Collection<String>?,
): Boolean = ordered && senderPackage == PowerMenuRebootContract.SOURCE_PACKAGE &&
    HookStatusTrustPolicy.verifiedSource(senderUid, uidPackages, senderPackage) == senderPackage

/**
 * 电源菜单特殊重启的 Root 桥接接收器（App 侧）。
 *
 * 系统界面进程没有 `REBOOT` 权限，[cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuSlidersHook]
 * 在 `PowerManager.reboot` 被拒绝后发送定向有序广播到这里，由已授权 Root 的 App 进程执行
 * 白名单内的底层重启命令并回报结果。
 *
 * 安全校验：发送者 UID 必须实际拥有 `com.android.systemui` 包、原因必须在白名单内、
 * 对应功能开关必须处于开启状态；任一条件不满足即拒绝。
 */
class PowerMenuRebootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PowerMenuRebootContract.ACTION_REBOOT_REQUEST) return

        // 先验证系统提供的调用身份，再解析外部 extras。共享 UID 不能替代实际发送包名。
        if (!isOrderedBroadcast) return
        val senderUid = runCatching { sentFromUid }.getOrDefault(-1)
        val senderPackage = runCatching { sentFromPackage }.getOrNull()
        if (senderPackage != PowerMenuRebootContract.SOURCE_PACKAGE) {
            setResultCode(PowerMenuRebootContract.RESULT_REJECTED)
            return
        }
        val senderPackages = if (senderUid >= 0) {
            runCatching { context.packageManager.getPackagesForUid(senderUid)?.toList() }.getOrNull()
        } else {
            null
        }
        if (!trustedPowerMenuSender(isOrderedBroadcast, senderUid, senderPackage, senderPackages)) {
            setResultCode(PowerMenuRebootContract.RESULT_REJECTED)
            return
        }
        val rawReason = runCatching {
            if (intent.getStringExtra(PowerMenuRebootContract.EXTRA_SOURCE_PACKAGE) == senderPackage) {
                intent.getStringExtra(PowerMenuRebootContract.EXTRA_REASON)
            } else null
        }.getOrNull()
        if (rawReason == null || !PowerMenuPolicy.isValidReason(rawReason)) {
            Log.w(TAG, "rejected invalid reboot request")
            setResultCode(PowerMenuRebootContract.RESULT_REJECTED)
            return
        }
        val reason = rawReason

        val pending = goAsync()
        val appContext = context.applicationContext ?: context
        val worker = Thread({
            val code = runCatching {
                PrefsStore.init(appContext)
                if (!PrefsStore.getBoolean(PowerMenuKeys.MULTI_FUNCTION, false)) {
                    Log.w(TAG, "rejected reboot request: feature disabled")
                    PowerMenuRebootContract.RESULT_REJECTED
                } else {
                    val commands = RootCommandPolicy.powerMenuRebootCommands(reason)
                    when {
                        commands.isEmpty() -> PowerMenuRebootContract.RESULT_REJECTED
                        !RootHelper.isRootAvailable() -> {
                            Log.w(TAG, "reboot($reason) failed: root unavailable")
                            PowerMenuRebootContract.RESULT_ROOT_UNAVAILABLE
                        }
                        else -> {
                            SafeModeReader.noteUserRestart("system")
                            val ok = commands.any { command -> RootHelper.exec(command) }
                            if (ok) {
                                Log.i(TAG, "reboot($reason) requested via root bridge")
                                PowerMenuRebootContract.RESULT_OK
                            } else {
                                Log.w(TAG, "reboot($reason) failed: root commands rejected")
                                PowerMenuRebootContract.RESULT_EXEC_FAILED
                            }
                        }
                    }
                }
            }.onFailure {
                Log.w(TAG, "reboot($reason) bridge failed", it)
            }.getOrDefault(PowerMenuRebootContract.RESULT_EXEC_FAILED)
            runCatching {
                pending.setResultCode(code)
                pending.finish()
            }.onFailure {
                Log.w(TAG, "finish reboot bridge result failed", it)
            }
        }, "HyperRefine-PowerMenuRebootBridge").apply { isDaemon = true }
        runCatching { worker.start() }.onFailure {
            Log.w(TAG, "reboot($reason) worker start failed", it)
            runCatching {
                pending.setResultCode(PowerMenuRebootContract.RESULT_EXEC_FAILED)
                pending.finish()
            }.onFailure { finishError ->
                Log.w(TAG, "finish reboot bridge fallback failed", finishError)
            }
        }
    }

    private companion object {
        const val TAG = "HyperRefinePowerMenuReboot"
    }
}
