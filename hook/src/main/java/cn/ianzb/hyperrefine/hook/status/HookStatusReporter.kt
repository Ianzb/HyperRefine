package cn.ianzb.hyperrefine.hook.status

import android.annotation.SuppressLint
import android.app.Application
import android.app.BroadcastOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.util.UUID

/**
 * Hook 生效状态上报器（hook 进程侧）。
 *
 * 目标进程在每条 hook 安装成功后调用 [markInstalled] 记录已安装的配置键；
 * [markProcessStart] 在 hook 初始化前先发出进程启动信号（用于崩溃循环保护），
 * [flush] 由 `XposedEntry` 在本包**全部 Load 完成后**调用一次，合并上报已安装配置键。
 * 两次上报携带同一个启动标记，App 侧只计一次进程启动。
 *
 * 由于 libxposed 的 `onPackageReady` 早于 `Application` 创建（API 文档：「is ready to create
 * Application」），此时通常拿不到进程上下文。因此上报会挂载一次
 * `Application.attach(Context)` 生命周期钩子，在上下文就绪后补发；若已就绪则直接上报。
 */
object HookStatusReporter {

    private val installedKeys = LinkedHashSet<String>()
    private val evaluatedKeys = LinkedHashSet<String>()
    private val failedKeys = LinkedHashSet<String>()

    @Volatile
    private var pendingSource: Pair<String, String>? = null

    @Volatile
    private var reported = false

    @Volatile
    private var startupReported = false

    @Volatile
    private var startToken: String? = null

    /** 是否存在晚于首次上报的运行期状态更新（允许再次广播）。 */
    @Volatile
    private var pendingUpdate = false

    @Volatile
    private var attachHookInstalled = false

    @Volatile
    private var deferredRetryScheduled = false

    @Volatile
    private var deferredRetryAttempts = 0

    @Volatile
    private var initialDelayScheduled = false

    @Volatile
    private var initialDelayElapsed = false

    /** 记录一个本进程实际尝试安装的配置键（无论成功或失败）。 */
    @Synchronized
    fun markEvaluated(key: String) {
        if (key.isNotBlank()) evaluatedKeys.add(key)
    }

    /** 记录一个已成功安装的配置键。 */
    @Synchronized
    fun markInstalled(key: String) {
        if (key.isBlank()) return
        evaluatedKeys.add(key)
        failedKeys.remove(key)
        installedKeys.add(key)
    }

    /** 记录一个安装失败的配置键，用于 App 侧显示「不可用」。 */
    @Synchronized
    fun markFailed(key: String) {
        if (key.isBlank()) return
        evaluatedKeys.add(key)
        if (key !in installedKeys) failedKeys.add(key)
    }

    /**
     * 在 hook 初始化前上报一次进程启动信号。
     *
     * 系统服务未就绪时只能延后补发，补发前退出的进程无法通过广播计数。
     */
    @Synchronized
    fun markProcessStart(sourcePackage: String, sourceProcess: String) {
        if (sourcePackage.isBlank()) return
        pendingSource = sourcePackage to sourceProcess
        ensureStartTokenLocked()
        val context = currentApplication() ?: systemContext()
        dispatchOrDelayLocked(context)
    }

    /**
     * 合并上报当前进程尝试安装的配置键；无任何尝试时静默跳过。
     */
    @Synchronized
    fun flush(sourcePackage: String, sourceProcess: String) {
        pendingSource = sourcePackage to sourceProcess
        ensureStartTokenLocked()
        if (evaluatedKeys.isEmpty() && !hasPendingReportLocked()) return
        val context = currentApplication() ?: systemContext()
        dispatchOrDelayLocked(context)
    }

    /**
     * 运行期更新单个配置键的真实状态（如原生补丁延迟生效、恢复成功或失败）。
     *
     * 与 [flush] 不同，允许在进程首次上报后再次发送；广播带状态更新标记，
     * App 侧不会把它计为一次进程启动。
     */
    @Synchronized
    fun publishUpdate(
        sourcePackage: String,
        sourceProcess: String,
        key: String,
        installed: Boolean,
    ) {
        if (key.isBlank()) return
        pendingSource = sourcePackage to sourceProcess
        ensureStartTokenLocked()
        evaluatedKeys.add(key)
        if (installed) {
            failedKeys.remove(key)
            installedKeys.add(key)
        } else {
            installedKeys.remove(key)
            failedKeys.add(key)
        }
        pendingUpdate = true
        val context = currentApplication() ?: systemContext()
        dispatchOrDelayLocked(context)
    }

    @Synchronized
    fun reset() {
        installedKeys.clear()
        evaluatedKeys.clear()
        failedKeys.clear()
        pendingSource = null
        reported = false
        startupReported = false
        startToken = null
        pendingUpdate = false
        deferredRetryScheduled = false
        deferredRetryAttempts = 0
        initialDelayScheduled = false
        initialDelayElapsed = false
    }

    private fun ensureStartTokenLocked(): String {
        startToken?.let { return it }
        val token = UUID.randomUUID().toString()
        startToken = token
        return token
    }

    private fun hasPendingReportLocked(): Boolean {
        if (pendingSource == null) return false
        if (!startupReported) return true
        return evaluatedKeys.isNotEmpty() && (!reported || pendingUpdate)
    }

    @Synchronized
    private fun dispatchOrDelayLocked(context: Context?) {
        val source = pendingSource ?: return
        if (!initialDelayElapsed && HookStatusReportPolicy.isSystemServer(source.first, source.second)) {
            val ready = context != null && systemServicesReady(unknown = false)
            val delay = HookStatusReportPolicy.initialDelayMs(source.first, source.second, ready)
            if (delay > 0L) {
                scheduleInitialReportLocked(delay)
                return
            }
            initialDelayElapsed = true
        }
        if (context != null) {
            reportIfPending(context)
        } else {
            ensureAttachHook()
            scheduleDeferredRetry()
        }
    }

    @Synchronized
    private fun scheduleInitialReportLocked(delayMs: Long) {
        if (initialDelayScheduled) return
        initialDelayScheduled = true
        runCatching {
            check(Handler(Looper.getMainLooper()).postDelayed({
                onInitialDelayElapsed()
            }, delayMs))
        }.onFailure {
            initialDelayScheduled = false
            HookHelper.log("hook status: initial delay schedule failed", it)
        }
    }

    @Synchronized
    private fun onInitialDelayElapsed() {
        initialDelayScheduled = false
        initialDelayElapsed = true
        if (!hasPendingReportLocked()) return
        val context = currentApplication() ?: systemContext()
        if (context != null) {
            reportIfPending(context)
        } else {
            scheduleDeferredRetry()
        }
    }

    /** 挂载 `Application.attach(Context)`，在进程上下文就绪后补发一次状态。 */
    @SuppressLint("DiscouragedPrivateApi")
    private fun ensureAttachHook() {
        if (attachHookInstalled) return
        attachHookInstalled = true
        try {
            val attach = Application::class.java
                .getDeclaredMethod("attach", Context::class.java)
                .apply { isAccessible = true }
            HookHelper.intercept(attach) { chain ->
                val result = chain.proceed()
                try {
                    val context = (chain.getArg(0) as? Context)?.let { it.applicationContext ?: it }
                    if (context != null) {
                        synchronized(this) { dispatchOrDelayLocked(context) }
                    }
                } catch (t: Throwable) {
                    HookHelper.log("hook status: attach report failed", t)
                }
                result
            }
        } catch (t: Throwable) {
            attachHookInstalled = false
            HookHelper.log("hook status: attach hook unavailable", t)
        }
    }

    @Synchronized
    private fun reportIfPending(context: Context) {
        val source = pendingSource ?: return
        if (HookStatusReportPolicy.isSystemServer(source.first, source.second) &&
            !systemServicesReady()
        ) {
            scheduleDeferredRetry()
            return
        }
        val token = ensureStartTokenLocked()
        if (!startupReported) {
            val sent = report(
                context = context,
                sourcePackage = source.first,
                sourceProcess = source.second,
                installed = ArrayList(),
                evaluated = ArrayList(),
                failed = ArrayList(),
                statusUpdate = false,
                startupOnly = true,
                startToken = token,
            )
            if (!sent) {
                scheduleDeferredRetry()
                return
            }
            startupReported = true
            deferredRetryAttempts = 0
        }
        if (evaluatedKeys.isEmpty()) return
        val statusUpdate = pendingUpdate && reported
        if (reported && !statusUpdate) return
        val sent = report(
            context = context,
            sourcePackage = source.first,
            sourceProcess = source.second,
            installed = ArrayList(installedKeys),
            evaluated = ArrayList(evaluatedKeys),
            failed = ArrayList(failedKeys),
            statusUpdate = statusUpdate,
            startupOnly = false,
            startToken = token,
        )
        if (sent) {
            reported = true
            pendingUpdate = false
            deferredRetryAttempts = 0
        } else {
            scheduleDeferredRetry()
        }
    }

    private fun report(
        context: Context,
        sourcePackage: String,
        sourceProcess: String,
        installed: ArrayList<String>,
        evaluated: ArrayList<String>,
        failed: ArrayList<String>,
        statusUpdate: Boolean,
        startupOnly: Boolean,
        startToken: String,
    ): Boolean {
        try {
            val intent = Intent(HookStatusContract.ACTION_HOOKS_ACTIVE)
                .setComponent(
                    ComponentName(
                        HookStatusContract.MODULE_PACKAGE,
                        HookStatusContract.RECEIVER_CLASS,
                    )
                )
                .putExtra(HookStatusContract.EXTRA_SOURCE_PACKAGE, sourcePackage)
                .putExtra(HookStatusContract.EXTRA_SOURCE_PROCESS, sourceProcess)
                .putExtra(HookStatusContract.EXTRA_MODULE_VERSION, moduleVersionCode(context))
                .putStringArrayListExtra(HookStatusContract.EXTRA_INSTALLED_KEYS, installed)
                .putStringArrayListExtra(HookStatusContract.EXTRA_EVALUATED_KEYS, evaluated)
                .putStringArrayListExtra(HookStatusContract.EXTRA_FAILED_KEYS, failed)
                .putExtra(HookStatusContract.EXTRA_STATUS_UPDATE, statusUpdate)
                .putExtra(HookStatusContract.EXTRA_STARTUP_ONLY, startupOnly)
                .putExtra(HookStatusContract.EXTRA_START_TOKEN, startToken)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)

            val options = BroadcastOptions.makeBasic().apply {
                setShareIdentityEnabled(true)
            }
            context.sendBroadcast(intent, null, options.toBundle())
            if (startupOnly) {
                HookHelper.log("hook startup reported @ $sourceProcess token=$startToken")
            } else {
                HookHelper.log(
                    "hook status reported: installed=$installed failed=$failed update=$statusUpdate @ $sourceProcess"
                )
            }
            return true
        } catch (t: Throwable) {
            HookHelper.log("hook status report failed @ $sourceProcess", t)
            return false
        }
    }

    @SuppressLint("PrivateApi")
    private fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Context
    }.getOrNull()

    /**
     * system_server 等没有 Application 的进程：退回系统上下文上报。
     * `markProcessStart` / `flush` 调用时机可能早于系统上下文创建，拿不到时由 [scheduleDeferredRetry] 稍后补发。
     */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun systemContext(): Context? = runCatching {
        val thread = Class.forName("android.app.ActivityThread")
            .getMethod("currentActivityThread")
            .invoke(null) ?: return@runCatching null
        var current: Class<*>? = thread.javaClass
        while (current != null) {
            val method = runCatching { current.getDeclaredMethod("getSystemContext") }.getOrNull()
            if (method != null) {
                method.isAccessible = true
                return@runCatching method.invoke(thread) as? Context
            }
            current = current.superclass
        }
        null
    }.getOrNull()

    /** system_server 启动初期检查 AMS / PMS 是否已注册，避免服务未就绪时广播失败。 */
    @SuppressLint("PrivateApi")
    private fun systemServicesReady(unknown: Boolean = true): Boolean {
        val checkService = runCatching {
            Class.forName("android.os.ServiceManager")
                .getMethod("checkService", String::class.java)
        }.getOrNull() ?: return unknown
        val activityReady = runCatching { checkService.invoke(null, "activity") != null }
            .getOrDefault(unknown)
        val packageReady = runCatching { checkService.invoke(null, "package") != null }
            .getOrDefault(unknown)
        return HookStatusReportPolicy.shouldAttemptSend(
            systemServer = true,
            activityServiceReady = activityReady,
            packageServiceReady = packageReady,
        )
    }

    /** 延迟补发（系统上下文或 AMS 尚未就绪时最多重试 [HookStatusReportPolicy.MAX_RETRIES] 次）。 */
    @Synchronized
    private fun scheduleDeferredRetry() {
        if (deferredRetryScheduled) return
        val delayMs = HookStatusReportPolicy.retryDelayMs(deferredRetryAttempts)
        if (delayMs == null) {
            HookHelper.log("hook status: deferred retry exhausted @ ${pendingSource?.second}")
            return
        }
        deferredRetryScheduled = true
        deferredRetryAttempts++
        runCatching {
            check(Handler(Looper.getMainLooper()).postDelayed({
                onDeferredRetry()
            }, delayMs))
        }.onFailure {
            deferredRetryScheduled = false
            HookHelper.log("hook status: deferred retry unavailable", it)
        }
    }

    @Synchronized
    private fun onDeferredRetry() {
        deferredRetryScheduled = false
        if (!hasPendingReportLocked()) return
        val context = currentApplication() ?: systemContext()
        if (context != null) {
            reportIfPending(context)
        } else {
            scheduleDeferredRetry()
        }
    }

    private fun moduleVersionCode(context: Context): Long = runCatching {
        context.packageManager
            .getPackageInfo(HookStatusContract.MODULE_PACKAGE, 0)
            .longVersionCode
    }.getOrDefault(0L)
}
