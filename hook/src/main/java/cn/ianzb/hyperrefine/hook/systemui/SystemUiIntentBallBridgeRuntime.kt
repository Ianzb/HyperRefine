package cn.ianzb.hyperrefine.hook.systemui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.InputEvent
import android.view.MotionEvent
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.intentball.IntentBallBridgeProtocol
import cn.ianzb.hyperrefine.hook.intentball.IntentBallCaptureMode
import cn.ianzb.hyperrefine.hook.intentball.IntentBallGestureMonitor
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.status.HookStatusReporter
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

/**
 * 系统界面侧灵感球触摸桥接的运行期控制。
 *
 * 开关开启时只读旁听系统界面 WMShell 官方手势接收器的输入事件（官方接收器不可用时
 * 回退到隐藏手势监视器）；长按时把实时坐标通过一次性 Binder 会话交给超级小爱，
 * 使官方灵感球出现后可直接继续拖动。开关关闭、作用域缺失或输入源不可用时静默退出，
 * 保留原有长按后点球拖拽的降级路径。
 */
internal object SystemUiIntentBallBridgeRuntime {

    private const val TAG = "IntentBallBridge"
    private val key = VoiceAssistKeys.LONG_PRESS_HOME_INTENT_BALL
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private var initialized = false
    private var enabled = false
    private var starting = false
    private var initAttempts = 0
    @Volatile
    private var monitor: IntentBallGestureMonitor? = null
    private var classLoader: ClassLoader? = null
    private var receiverHookInstalled = false
    private var sourcePackage = SystemUiLoad.TARGET_PACKAGE
    private var sourceProcess = SystemUiLoad.TARGET_PACKAGE
    private var publishedInstalled: Boolean? = null

    fun onPackageLoaded(target: PackageTarget) {
        if (target.processName != SystemUiLoad.TARGET_PACKAGE) return
        sourcePackage = target.packageName
        sourceProcess = target.processName
        classLoader = target.classLoader
        HookStatusReporter.markEvaluated(key)
        HookStatusReporter.markInstalled(key)
        if (!initialized) {
            initialized = true
            HookPrefs.registerForKeys(setOf(key)) {
                mainHandler.post { syncPreference("listener") }
            }
        }
        mainHandler.post { syncPreference("startup") }
        HookHelper.log(
            "$TAG: host ready version=${target.appVersionName} (${target.appVersionCode}) " +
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
        val voiceUid = resolvePackageUid(app, IntentBallBridgeProtocol.VOICE_ASSIST_PACKAGE)
        if (voiceUid == null) {
            HookHelper.log("$TAG: unable to resolve ${IntentBallBridgeProtocol.VOICE_ASSIST_PACKAGE} uid")
            publish(false)
            return
        }
        starting = true
        val officialFeed = installOfficialReceiverHook()
        var createdRef: IntentBallGestureMonitor? = null
        val created = try {
            IntentBallGestureMonitor(app.applicationContext, voiceUid) { ready, reason ->
                onMonitorState(created = createdRef, ready = ready, reason = reason)
            }
        } catch (t: Throwable) {
            starting = false
            HookHelper.log("$TAG: create monitor failed", t)
            publish(false)
            return
        }
        createdRef = created
        monitor = created
        if (!officialFeed) {
            HookHelper.log("$TAG: official receiver unavailable; using hidden monitor fallback")
        }
        try {
            created.start(
                if (officialFeed) {
                    IntentBallCaptureMode.OFFICIAL_RECEIVER
                } else {
                    IntentBallCaptureMode.HIDDEN_MONITOR
                },
            )
        } catch (t: Throwable) {
            starting = false
            if (monitor === created) monitor = null
            runCatching { created.stop("start-failed") }.onFailure { if (it !== t) t.addSuppressed(it) }
            HookHelper.log("$TAG: start monitor failed", t)
            publish(false)
        }
    }

    private fun installOfficialReceiverHook(): Boolean {
        if (receiverHookInstalled) return true
        val loader = classLoader ?: return false
        return try {
            val clazz = Reflect.findClassIfExists(RECEIVER_CLASS, loader)
            if (clazz == null) {
                HookHelper.log("$TAG: official receiver class unavailable: $RECEIVER_CLASS")
                false
            } else {
                val method = clazz.declaredMethods.firstOrNull { candidate ->
                    candidate.name == RECEIVER_METHOD &&
                        candidate.parameterTypes.size == 1 &&
                        InputEvent::class.java.isAssignableFrom(candidate.parameterTypes[0])
                }
                if (method == null) {
                    HookHelper.log("$TAG: official receiver method unavailable: ${clazz.name}#$RECEIVER_METHOD")
                    false
                } else {
                    method.isAccessible = true
                    HookHelper.hookBefore(method) { param ->
                        val event = param.args.getOrNull(0) as? MotionEvent ?: return@hookBefore
                        monitor?.offerMotionEvent(event)
                    }
                    receiverHookInstalled = true
                    HookHelper.log("$TAG: official receiver hook installed: ${clazz.name}#$RECEIVER_METHOD")
                    true
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$TAG: official receiver hook failed", t)
            false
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
            HookHelper.log("$TAG: gesture monitor ready trigger=${reason ?: "ok"}")
            publish(true)
        } else {
            HookHelper.log("$TAG: gesture monitor unavailable: $reason")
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

    private const val RECEIVER_CLASS =
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor." +
            "MulWinSwitchEventController\$EventReceiver"
    private const val RECEIVER_METHOD = "onInputEvent"
    private const val INIT_RETRY_MS = 100L
    private const val MAX_INIT_ATTEMPTS = 100
}
