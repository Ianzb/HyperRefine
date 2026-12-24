package cn.ianzb.hyperrefine.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import cn.ianzb.hyperrefine.hook.status.HookStatusContract
import cn.ianzb.hyperrefine.hook.status.HookStatusTargets
import cn.ianzb.hyperrefine.prefs.OptionRegistry

/**
 * 接收目标进程的 Hook 生效回报（App 侧）。
 *
 * 安全校验（防止任意应用伪造「已生效」证据）：
 * 1. 动作匹配；
 * 2. 发送者校验：优先用 `sentFromUid` + `getPackagesForUid` 确认真实来源包；
 *    若某些 ROM/框架未透传发送者 UID，则退回「来源包必须是 App 已声明的目标包」；
 * 3. 模块 versionCode 必须与当前一致（0 视为未知、放行）；
 * 4. 上报的键必须是 App 已声明的配置键子集。
 */
class HookStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HookStatusContract.ACTION_HOOKS_ACTIVE) return

        val sourcePackage = intent.getStringExtra(HookStatusContract.EXTRA_SOURCE_PACKAGE)
        val specs = OptionRegistry.all()
        val knownKeys = specs.mapTo(HashSet()) { it.key }
        val declaredTargets = specs.flatMapTo(HashSet()) { it.targetPackages }
        val senderUid = runCatching { sentFromUid }.getOrDefault(-1)
        val pakOk = if (senderUid >= 0) {
            val senderPackages = context.packageManager
                .getPackagesForUid(senderUid)
                .orEmpty()
                .toList()
            sourcePackage != null && sourcePackage in senderPackages
        } else {
            // 身份不可用时的兜底：来源包必须是已声明的目标包（仍能挡住无关应用伪造）。
            sourcePackage != null && HookStatusTargets.matches(declaredTargets, sourcePackage)
        }
        if (!pakOk) {
            Log.w(TAG, "rejected hook report: identity/package mismatch uid=$senderUid pkg=$sourcePackage")
            return
        }
        val source = requireNotNull(sourcePackage)
        val startupOnly = intent.getBooleanExtra(HookStatusContract.EXTRA_STARTUP_ONLY, false)
        val statusUpdate = intent.getBooleanExtra(HookStatusContract.EXTRA_STATUS_UPDATE, false)
        val startToken = intent.getStringExtra(HookStatusContract.EXTRA_START_TOKEN)

        val reportedVersion = intent.getLongExtra(HookStatusContract.EXTRA_MODULE_VERSION, 0L)
        HookStatusStore.initialize(context)
        val currentVersion = HookStatusStore.currentVersionCode()
        if (reportedVersion != 0L && currentVersion != 0L && reportedVersion != currentVersion) {
            Log.w(TAG, "rejected hook report: module version mismatch ($reportedVersion != $currentVersion)")
            return
        }

        // 目标进程在 hook 初始化前先发送启动信号，用于自动安全模式的崩溃循环计数；
        // 后续生效状态上报携带同一启动标记，不重复计数；运行期状态更新不代表新进程启动。
        if (!statusUpdate) {
            SafeModeReader.initialize(context)
            SafeModeReader.recordProcessStart(
                source,
                intent.getStringExtra(HookStatusContract.EXTRA_SOURCE_PROCESS).orEmpty(),
                startToken,
            )
        }
        if (startupOnly) return

        val applied = intent
            .getStringArrayListExtra(HookStatusContract.EXTRA_INSTALLED_KEYS)
            .orEmpty()
            .filter { it in knownKeys }
        val failed = intent
            .getStringArrayListExtra(HookStatusContract.EXTRA_FAILED_KEYS)
            .orEmpty()
            .filter { it in knownKeys }
        val evaluated = intent
            .getStringArrayListExtra(HookStatusContract.EXTRA_EVALUATED_KEYS)
            .orEmpty()
            .filter { it in knownKeys }
        if (evaluated.isEmpty()) {
            Log.w(
                TAG,
                "rejected hook report: no evaluated known keys from $source " +
                    "(reported=${intent.getStringArrayListExtra(HookStatusContract.EXTRA_INSTALLED_KEYS)}, known=${knownKeys.size})"
            )
            return
        }

        HookStatusStore.record(context, applied, failed, evaluated, source)
        Log.i(
            TAG,
            "recorded hook status from $source: applied=$applied failed=$failed evaluated=$evaluated"
        )
    }

    private companion object {
        const val TAG = "HookStatus"
    }
}
