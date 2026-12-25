package cn.ianzb.hyperrefine.hook.home

import android.content.Context
import android.os.Handler
import android.os.Looper
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.status.HookStatusReporter
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 桌面侧灵感球触摸桥接的运行期控制。
 *
 * 开关开启时在桌面进程内启动只读的隐藏手势输入监视器；长按小白条期间把实时坐标
 * 通过一次性 Binder 会话交给超级小爱，使官方灵感球出现后可直接继续拖动。
 * 开关关闭、作用域缺失或隐藏 API 不可用时静默退出，保留原有长按后点球拖拽的降级路径。
 */
internal object HomeIntentBallBridgeRuntime {

    private const val TAG = "HomeIntentBallBridge"
    private val key = VoiceAssistKeys.LONG_PRESS_HOME_INTENT_BALL
    private val mainHandler = Handler(Looper.getMainLooper())

    private var sourcePackage = HomeKeys.TARGET_PACKAGE
    private var sourceProcess = HomeKeys.TARGET_PACKAGE
    private var initialized = false
    private var enabled = false
    private var starting = false
    private var initAttempts = 0
    private var monitor: IntentBallGestureMonitor? = null
    private var publishedInstalled: Boolean? = null

    fun onPackageLoaded(target: cn.ianzb.hyperrefine.hook.base.PackageTarget) {
        sourcePackage = target.packageName
        sourceProcess = target.processName
        HookStatusReporter.markEvaluated(key)
        HookStatusReporter.markInstalled(key)
        if (!initialized) {
            initialized = true
            HookPrefs.registerListener {
                mainHandler.post { syncPreference("listener") }
            }
        }
        mainHandler.post { syncPreference("startup") }
        HookHelper.log(
            "$TAG: package ready version=${target.appVersionName} (${target.appVersionCode}) " +
                "pref=${runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(false)}",
        )
    }

    private fun syncPreference(trigger: String) {
        val desired = runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(false)
        if (!desired) {
            if (enabled || monitor != null || starting) {
                HookHelper.log("$TAG: disable trigger=$trigger")
            }
            enabled = false
            starting = false
            initAttempts = 0
            monitor?.let { it.stop("pref-off") }
            monitor = null
            return
        }
        if (enabled && monitor != null) return
        enabled = true
        ensureMonitor(trigger)
    }

    private fun ensureMonitor(trigger: String) {
        if (!enabled || monitor != null || starting) return
        val app = resolveApplication()
        if (app == null) {
            if (initAttempts >= MAX_INIT_ATTEMPTS) {
                HookHelper.log("$TAG: application context unavailable after $initAttempts attempts")
                publish(false)
                return
            }
            if (initAttempts == 0) {
                HookHelper.log("$TAG: waiting for application context trigger=$trigger")
            }
            initAttempts++
            mainHandler.postDelayed({
                if (enabled) ensureMonitor("retry")
            }, INIT_RETRY_MS)
            return
        }
        val voiceUid = resolvePackageUid(app, "com.miui.voiceassist")
        if (voiceUid == null) {
            HookHelper.log("$TAG: unable to resolve com.miui.voiceassist uid")
            publish(false)
            return
        }
        starting = true
        val created = try {
            IntentBallGestureMonitor(app.applicationContext, voiceUid) { ready, reason ->
                onMonitorState(created = monitor, ready = ready, reason = reason)
            }
        } catch (t: Throwable) {
            starting = false
            HookHelper.log("$TAG: create monitor failed", t)
            publish(false)
            return
        }
        monitor = created
        try {
            created.start()
        } catch (t: Throwable) {
            starting = false
            if (monitor === created) monitor = null
            runCatching { created.stop("start-failed") }
            HookHelper.log("$TAG: start monitor failed", t)
            publish(false)
        }
    }

    private fun onMonitorState(created: IntentBallGestureMonitor?, ready: Boolean, reason: String?) {
        starting = false
        if (created == null || monitor !== created) {
            if (!ready) created?.stop("stale-failure")
            return
        }
        if (!enabled) {
            created.stop("disabled")
            monitor = null
            return
        }
        if (ready) {
            HookHelper.log("$TAG: touch bridge ready trigger=${if (reason == null) "ok" else reason}")
            publish(true)
        } else {
            HookHelper.log("$TAG: touch bridge unavailable: $reason")
            created.stop("init-failed")
            monitor = null
            publish(false)
        }
    }

    private fun publish(installed: Boolean) {
        if (publishedInstalled == installed) return
        publishedInstalled = installed
        HookStatusReporter.publishUpdate(sourcePackage, sourceProcess, key, installed)
    }

    private fun resolvePackageUid(context: Context, packageName: String): Int? = runCatching {
        context.packageManager.getPackageUid(packageName, 0)
    }.getOrNull()?.takeIf { it > 0 }

    private fun resolveApplication(): Context? {
        runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        }.getOrNull()?.let { return it }
        runCatching {
            val cls = Class.forName("android.app.ActivityThread")
            val thread = cls.getMethod("currentActivityThread").invoke(null) ?: return@runCatching null
            val method = thread.javaClass.getMethod("getApplication")
            method.isAccessible = true
            method.invoke(thread) as? Context
        }.getOrNull()?.let { return it }
        return runCatching {
            Class.forName("android.app.AppGlobals")
                .getMethod("getInitialApplication")
                .invoke(null) as? Context
        }.getOrNull()
    }

    private const val INIT_RETRY_MS = 100L
    private const val MAX_INIT_ATTEMPTS = 100
}
