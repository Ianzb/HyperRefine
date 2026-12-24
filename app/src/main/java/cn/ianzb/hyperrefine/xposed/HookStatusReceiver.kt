package cn.ianzb.hyperrefine.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import cn.ianzb.hyperrefine.hook.status.HookStatusContract
import cn.ianzb.hyperrefine.prefs.OptionRegistry
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.hook.status.HookStatusTargets

/**
 * 接收目标进程的 Hook 生效回报（App 侧）。
 *
 * 安全校验（防止任意应用伪造「已生效」证据）：
 * 1. 动作匹配；
 * 2. 发送者校验：必须能通过 `sentFromUid` + `getPackagesForUid` 确认真实来源包；
 *    身份不可用或来源包不属于该 UID 时直接拒绝，不信任发送方自报信息；
 * 3. 来源进程名、启动标记格式与上报键数量有界；
 * 4. 模块 versionCode 必须与当前一致（0 视为未知、放行）；
 * 5. 上报的键必须是 App 已声明的配置键子集，且该键的目标包包含来源包。
 */
class HookStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HookStatusContract.ACTION_HOOKS_ACTIVE) return

        val sourcePackage = intent.getStringExtra(HookStatusContract.EXTRA_SOURCE_PACKAGE)
        val senderUid = runCatching { sentFromUid }.getOrDefault(-1)
        val senderPackages = if (senderUid >= 0) {
            runCatching { context.packageManager.getPackagesForUid(senderUid)?.toList() }.getOrNull()
        } else {
            null
        }
        val source = HookStatusTrustPolicy.verifiedSource(senderUid, senderPackages, sourcePackage)
        if (source == null) {
            Log.w(TAG, "rejected hook report: untrusted sender uid=$senderUid pkg=$sourcePackage")
            return
        }

        val sourceProcess = intent.getStringExtra(HookStatusContract.EXTRA_SOURCE_PROCESS).orEmpty()
        if (!HookStatusTrustPolicy.isValidProcessName(sourceProcess)) {
            Log.w(TAG, "rejected hook report: invalid source process from $source")
            return
        }
        val startToken = intent.getStringExtra(HookStatusContract.EXTRA_START_TOKEN)
        if (!HookStatusTrustPolicy.isValidStartToken(startToken)) {
            Log.w(TAG, "rejected hook report: invalid start token from $source")
            return
        }

        val rawInstalled = intent.getStringArrayListExtra(HookStatusContract.EXTRA_INSTALLED_KEYS)
        val rawEvaluated = intent.getStringArrayListExtra(HookStatusContract.EXTRA_EVALUATED_KEYS)
        val rawFailed = intent.getStringArrayListExtra(HookStatusContract.EXTRA_FAILED_KEYS)
        if (!HookStatusTrustPolicy.rawKeyListWithinLimit(rawInstalled) ||
            !HookStatusTrustPolicy.rawKeyListWithinLimit(rawEvaluated) ||
            !HookStatusTrustPolicy.rawKeyListWithinLimit(rawFailed)
        ) {
            Log.w(TAG, "rejected hook report: key list exceeds bound from $source")
            return
        }

        val startupOnly = intent.getBooleanExtra(HookStatusContract.EXTRA_STARTUP_ONLY, false)
        val statusUpdate = intent.getBooleanExtra(HookStatusContract.EXTRA_STATUS_UPDATE, false)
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
            SafeModeReader.recordProcessStart(source, sourceProcess, startToken)
        }
        if (startupOnly) return

        val (specs, targets) = reportIndex()
        val applied = HookStatusTrustPolicy.filterAllowedKeys(rawInstalled, specs, source, targets)
        val failed = HookStatusTrustPolicy.filterAllowedKeys(rawFailed, specs, source, targets)
        val evaluated = HookStatusTrustPolicy.filterAllowedKeys(rawEvaluated, specs, source, targets)
        if (evaluated.isEmpty()) {
            Log.w(
                TAG,
                "rejected hook report: no evaluated known keys from $source " +
                    "(reported=${rawInstalled?.size ?: 0}, known=${specs.size})"
            )
            return
        }

        HookStatusStore.record(context, applied, failed, evaluated, source, sourceProcess)
        Log.i(
            TAG,
            "recorded hook status from $source: applied=$applied failed=$failed evaluated=$evaluated"
        )
    }

    private companion object {
        private var cachedVersion = -1
        private var index = emptyMap<String, OptionSpec>() to emptySet<String>()

        /** Receiver runs on the main thread, as does option registration. */
        private fun reportIndex(): Pair<Map<String, OptionSpec>, Set<String>> {
            if (cachedVersion != OptionRegistry.version) {
                val options = OptionRegistry.all()
                index = options.associateBy { it.key } to
                    HookStatusTargets.canonicalSet(options.flatMap { it.targetPackages })
                cachedVersion = OptionRegistry.version
            }
            return index
        }

        const val TAG = "HookStatus"
    }
}
