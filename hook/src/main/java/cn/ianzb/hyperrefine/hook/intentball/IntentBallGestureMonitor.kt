package cn.ianzb.hyperrefine.hook.intentball

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.PowerManager
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 系统界面进程内的灵感球触摸输入驱动。
 *
 * 主路径由系统界面 WMShell 官方手势接收器回调实时送入 MotionEvent（只读旁听，
 * 不拦截也不消费原有手势），隐藏手势监视器仅在官方接收器不可用时作为回退。
 * 所有反射都按需执行，初始化失败时停止并上报，不抛出到系统界面主流程。
 */
internal enum class IntentBallCaptureMode {
    OFFICIAL_RECEIVER,
    HIDDEN_MONITOR,
}

internal class IntentBallGestureMonitor(
    private val context: Context,
    private val voiceAssistUid: Int,
    private val onState: (Boolean, String?) -> Unit,
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val thread = HandlerThread(THREAD_NAME)
    private lateinit var handler: Handler
    private lateinit var coordinator: TouchBridgeCoordinator
    private var candidateCounter = 0L
    private var candidateRunnable: Runnable? = null
    private val tracker = IntentBallGestureTracker()

    private var inputMonitor: Any? = null
    private var receiver: Any? = null
    private var initError: String? = null
    private var firstTouchLogged = false

    @Volatile
    private var started = false

    @Volatile
    private var stopped = false

    @Volatile
    private var ready = false

    @Volatile
    private var gestureTracking = false

    @Volatile
    private var pendingDown = false

    fun start(captureMode: IntentBallCaptureMode) {
        if (started) return
        thread.start()
        val looper = thread.looper
        handler = Handler(looper)
        coordinator = TouchBridgeCoordinator(context, voiceAssistUid, handler)
        pendingDown = false
        gestureTracking = false
        started = true
        handler.post {
            if (stopped) {
                quitThread()
                return@post
            }
            if (captureMode == IntentBallCaptureMode.OFFICIAL_RECEIVER) {
                ready = true
                HookHelper.log("$TAG: official gesture receiver feed ready")
                notifyState(true, null)
                return@post
            }
            val installed = runCatching { installHiddenMonitor() }.getOrElse { error ->
                initError = "${error.javaClass.simpleName}: ${error.message}"
                HookHelper.log("$TAG: monitor init threw: $initError", error)
                false
            }
            if (stopped) {
                disposeHiddenMonitor()
                quitThread()
                return@post
            }
            if (!installed) {
                disposeHiddenMonitor()
                notifyState(false, initError ?: "unknown error")
                quitThread()
                return@post
            }
            ready = true
            HookHelper.log("$TAG: gesture monitor installed")
            notifyState(true, null)
        }
    }

    /** 官方手势接收器线程上的只读入口：当场提取字段，避免宿主回收 MotionEvent 后失效。 */
    fun offerMotionEvent(event: MotionEvent) {
        if (stopped || !started || !ready) return
        val action = event.actionMasked
        // 状态机空闲时 MOVE / UP / CANCEL 不会改变状态，直接丢弃以减少跨线程投递。
        if (action != MotionEvent.ACTION_DOWN && !gestureTracking && !pendingDown) return
        val sample = TouchSample.from(event) ?: return
        if (!::handler.isInitialized) return
        if (action == MotionEvent.ACTION_DOWN) pendingDown = true
        val posted = handler.post {
            if (!stopped && ready) safeHandleTouch(sample)
        }
        if (!posted) {
            pendingDown = false
            gestureTracking = false
        }
    }

    fun stop(reason: String) {
        if (stopped) return
        stopped = true
        ready = false
        pendingDown = false
        gestureTracking = false
        if (!::handler.isInitialized) {
            runCatching { thread.quitSafely() }
            return
        }
        handler.post {
            cancelCandidateTimer()
            runCatching { tracker.abort() }
            runCatching { if (::coordinator.isInitialized) coordinator.releaseLocal(reason) }
            disposeHiddenMonitor()
            handler.removeCallbacksAndMessages(null)
            quitThread()
        }
    }

    private fun notifyState(ready: Boolean, reason: String?) {
        mainHandler.post { onState(ready, reason) }
    }

    private fun quitThread() {
        runCatching { thread.quitSafely() }
    }

    private fun installHiddenMonitor(): Boolean {
        initError = null
        val inputManager = context.getSystemService(Context.INPUT_SERVICE)
            ?: throw IllegalStateException("input service unavailable")
        val inputManagerClass = Class.forName("android.hardware.input.InputManager")
        val monitorMethod = inputManagerClass.getDeclaredMethod(
            "monitorGestureInput",
            String::class.java,
            Int::class.javaPrimitiveType,
        )
        monitorMethod.isAccessible = true
        val monitor = monitorMethod.invoke(inputManager, MONITOR_NAME, 0)
            ?: throw IllegalStateException("monitorGestureInput returned null")
        inputMonitor = monitor
        val getChannel = monitor.javaClass.getMethod("getInputChannel")
        getChannel.isAccessible = true
        val channel = getChannel.invoke(monitor)
            ?: throw IllegalStateException("getInputChannel returned null")
        val channelClass = getChannel.returnType
        val choreographerClass = Class.forName("android.view.Choreographer")
        val choreographer = choreographerClass.getMethod("getInstance").invoke(null)
            ?: throw IllegalStateException("Choreographer.getInstance returned null")
        val listenerInterface = Class.forName(
            "android.view.BatchedInputEventReceiver\$SimpleBatchedInputEventReceiver\$InputEventListener",
        )
        val listener = Proxy.newProxyInstance(
            listenerInterface.classLoader,
            arrayOf(listenerInterface),
        ) { proxy, method, args ->
            when (method.name) {
                "onInputEvent" -> {
                    val event = args?.getOrNull(0) as? MotionEvent
                    if (event != null) handleMotionEvent(event)
                    false
                }
                "toString" -> "HyperRefineIntentBallTouchListener"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                else -> null
            }
        }
        val receiverClass = Class.forName(
            "android.view.BatchedInputEventReceiver\$SimpleBatchedInputEventReceiver",
        )
        val constructor = receiverClass.getDeclaredConstructor(
            channelClass,
            Looper::class.java,
            choreographerClass,
            listenerInterface,
        )
        constructor.isAccessible = true
        val created = constructor.newInstance(channel, Looper.myLooper(), choreographer, listener)
        receiver = created
        runCatching {
            val setBatching = Class.forName("android.view.BatchedInputEventReceiver")
                .getMethod("setBatchingEnabled", java.lang.Boolean.TYPE)
            setBatching.isAccessible = true
            setBatching.invoke(created, false)
        }.onFailure {
            HookHelper.log("$TAG: disable input batching failed: ${it.javaClass.simpleName}: ${it.message}")
        }
        return true
    }

    private fun disposeHiddenMonitor() {
        val receiverRef = receiver
        receiver = null
        if (receiverRef != null) {
            runCatching {
                val dispose = receiverRef.javaClass.getMethod("dispose")
                dispose.isAccessible = true
                dispose.invoke(receiverRef)
            }.onFailure { HookHelper.log("$TAG: receiver dispose failed: ${it.message}") }
        }
        val monitorRef = inputMonitor
        inputMonitor = null
        if (monitorRef != null) {
            runCatching {
                val dispose = monitorRef.javaClass.getMethod("dispose")
                dispose.isAccessible = true
                dispose.invoke(monitorRef)
            }.onFailure { HookHelper.log("$TAG: monitor dispose failed: ${it.message}") }
        }
    }

    private fun handleMotionEvent(event: MotionEvent) {
        if (stopped || !ready) return
        val sample = TouchSample.from(event) ?: return
        safeHandleTouch(sample)
    }

    private fun safeHandleTouch(sample: TouchSample) {
        try {
            handleTouch(sample)
        } catch (t: Throwable) {
            failClosed("touch-failed", t)
        }
    }

    private fun failClosed(message: String, t: Throwable) {
        HookHelper.log("$TAG: $message", t)
        pendingDown = false
        gestureTracking = false
        cancelCandidateTimer()
        runCatching { tracker.abort() }
        runCatching { if (::coordinator.isInitialized) coordinator.releaseLocal(message) }
    }

    private fun handleTouch(sample: TouchSample) {
        if (stopped || !ready) return
        if (sample.action == MotionEvent.ACTION_DOWN) pendingDown = false
        val pointerCount = sample.pointerCount
        val point = IntentBallTouchPoint(
            pointerId = sample.pointerId,
            x = sample.x,
            y = sample.y,
            downTime = sample.downTime,
            eventTime = sample.eventTime,
        )
        if (!firstTouchLogged) {
            firstTouchLogged = true
            HookHelper.log(
                "$TAG: first touch source=0x${sample.source.toString(16)} action=${sample.action} " +
                    "x=${sample.x.toInt()} y=${sample.y.toInt()}",
            )
        }
        when {
            pointerCount > 1 -> {
                if (tracker.isCandidate()) {
                    HookHelper.log("$TAG: candidate cancelled secondary pointer count=$pointerCount")
                }
                applyCommands(tracker.onSecondaryPointer(point))
            }
            sample.action == MotionEvent.ACTION_DOWN -> {
                val gate = coordinator.evaluateDown(sample.x, sample.y)
                if (gate.allowed) {
                    HookHelper.log(
                        "$TAG: gesture-bar candidate x=${sample.x.toInt()} y=${sample.y.toInt()} " +
                            "delay=${gate.delayMs}ms",
                    )
                }
                val candidateId = candidateCounter++
                applyCommands(
                    tracker.onDown(
                        point = point,
                        candidateId = candidateId,
                        delayMs = if (gate.allowed) gate.delayMs else 1L,
                        allowed = gate.allowed,
                    ),
                )
            }
            sample.action == MotionEvent.ACTION_MOVE -> {
                val withinBand = if (tracker.isCandidate()) {
                    coordinator.isWithinBottomBand(sample.x, sample.y)
                } else {
                    true
                }
                if (!withinBand) {
                    HookHelper.log(
                        "$TAG: candidate cancelled move outside bottom band " +
                            "x=${sample.x.toInt()} y=${sample.y.toInt()}",
                    )
                }
                applyCommands(tracker.onMove(sample.pointerId, point, withinCandidateBand = withinBand))
            }
            sample.action == MotionEvent.ACTION_UP -> {
                if (tracker.isCandidate()) {
                    HookHelper.log(
                        "$TAG: candidate cancelled up x=${sample.x.toInt()} y=${sample.y.toInt()}",
                    )
                }
                applyCommands(tracker.onUp(sample.pointerId, point))
            }
            sample.action == MotionEvent.ACTION_CANCEL -> {
                if (tracker.isCandidate()) {
                    HookHelper.log("$TAG: candidate cancelled cancel action")
                }
                applyCommands(tracker.onCancel(point))
            }
        }
        gestureTracking = tracker.isCandidate() || tracker.isActive()
    }

    private data class TouchSample(
        val source: Int,
        val action: Int,
        val pointerCount: Int,
        val pointerId: Int,
        val x: Float,
        val y: Float,
        val downTime: Long,
        val eventTime: Long,
    ) {
        companion object {
            fun from(event: MotionEvent): TouchSample? {
                if ((event.source and InputDevice.SOURCE_TOUCHSCREEN) == 0) return null
                val action = event.actionMasked
                if (action != MotionEvent.ACTION_DOWN &&
                    action != MotionEvent.ACTION_MOVE &&
                    action != MotionEvent.ACTION_UP &&
                    action != MotionEvent.ACTION_CANCEL &&
                    action != MotionEvent.ACTION_POINTER_DOWN &&
                    action != MotionEvent.ACTION_POINTER_UP
                ) {
                    return null
                }
                val pointerCount = event.pointerCount
                if (pointerCount <= 0) return null
                val index = event.actionIndex.coerceIn(0, pointerCount - 1)
                val x = event.getRawX(index)
                val y = event.getRawY(index)
                if (!x.isFinite() || !y.isFinite()) return null
                return TouchSample(
                    source = event.source,
                    action = action,
                    pointerCount = pointerCount,
                    pointerId = event.getPointerId(index),
                    x = x,
                    y = y,
                    downTime = event.downTime,
                    eventTime = event.eventTime,
                )
            }
        }
    }

    private fun applyCommands(commands: List<IntentBallGestureCommand>) {
        for (command in commands) {
            when (command) {
                is IntentBallGestureCommand.ScheduleCandidate -> scheduleCandidate(command)
                IntentBallGestureCommand.CancelCandidate -> cancelCandidateTimer()
                is IntentBallGestureCommand.StartSession -> {
                    cancelCandidateTimer()
                    coordinator.startSession(command.point)
                }
                is IntentBallGestureCommand.Move -> coordinator.moveActive(command.point)
                is IntentBallGestureCommand.End -> coordinator.endActive(command.action, command.point)
                IntentBallGestureCommand.AbortActive -> {
                    cancelCandidateTimer()
                    coordinator.abortActive()
                }
            }
        }
    }

    private fun scheduleCandidate(command: IntentBallGestureCommand.ScheduleCandidate) {
        cancelCandidateTimer()
        val runnable = Runnable {
            candidateRunnable = null
            if (!stopped) {
                try {
                    applyCommands(tracker.onCandidateDeadline(command.candidateId))
                } catch (t: Throwable) {
                    failClosed("candidate-start-failed", t)
                } finally {
                    gestureTracking = tracker.isCandidate() || tracker.isActive()
                }
            }
        }
        candidateRunnable = runnable
        handler.postDelayed(runnable, command.delayMs)
    }

    private fun cancelCandidateTimer() {
        candidateRunnable?.let { handler.removeCallbacks(it) }
        candidateRunnable = null
    }

    private companion object {
        const val THREAD_NAME = "HyperRefineIntentBallInput"
        const val MONITOR_NAME = "HyperRefineIntentBallMonitor"
        const val TAG = "IntentBallBridge"
    }
}

private data class TouchGate(val allowed: Boolean, val delayMs: Long)

private data class BottomBand(
    val width: Int,
    val height: Int,
    val bandPx: Int,
    val edgeTolerancePx: Float,
)

private class TouchBridgeCoordinator(
    private val context: Context,
    val voiceAssistUid: Int,
    private val handler: Handler,
) {

    private val lock = Any()
    private val securityLogged = AtomicBoolean(false)
    private val powerManager = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
    private val keyguardManager = runCatching { context.getSystemService(KeyguardManager::class.java) }.getOrNull()
    private val windowManager = runCatching { context.getSystemService(WindowManager::class.java) }.getOrNull()
    private var active: HostSession? = null
    private var lastBottomBand: BottomBand? = null

    fun evaluateDown(x: Float, y: Float): TouchGate {
        return try {
            if (powerManager?.isInteractive != true) return TouchGate(false, 0L)
            if (keyguardManager?.isKeyguardLocked == true) return TouchGate(false, 0L)
            val band = resolveBottomBand() ?: return TouchGate(false, 0L)
            lastBottomBand = band
            if (!inBottomBand(x, y, band)) return TouchGate(false, 0L)
            val resolver = context.contentResolver
            if (Settings.Secure.getInt(resolver, "navigation_mode", 0) != 2) {
                return TouchGate(false, 0L)
            }
            val timeout = runCatching {
                Settings.Secure.getInt(
                    resolver,
                    "long_press_timeout",
                    IntentBallTouchPolicy.DEFAULT_LONG_PRESS_TIMEOUT_MS,
                )
            }.getOrDefault(IntentBallTouchPolicy.DEFAULT_LONG_PRESS_TIMEOUT_MS)
            TouchGate(true, IntentBallTouchPolicy.candidateDelayMs(timeout))
        } catch (t: Throwable) {
            TouchGate(false, 0L)
        }
    }

    fun isWithinBottomBand(x: Float, y: Float): Boolean {
        return try {
            val band = lastBottomBand ?: resolveBottomBand()?.also { lastBottomBand = it } ?: return false
            inBottomBand(x, y, band)
        } catch (t: Throwable) {
            false
        }
    }

    private fun resolveBottomBand(): BottomBand? = runCatching {
        val wm = windowManager ?: return@runCatching null
        val metrics = wm.maximumWindowMetrics
        val bounds = metrics.bounds
        val density = context.resources.displayMetrics.density
        val navInset = metrics.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
        BottomBand(
            width = bounds.width(),
            height = bounds.height(),
            bandPx = IntentBallTouchPolicy.bottomBandHeightPx(navInset, density),
            edgeTolerancePx = 2f * density,
        )
    }.getOrNull()

    private fun inBottomBand(x: Float, y: Float, band: BottomBand): Boolean =
        IntentBallTouchPolicy.isInBottomBand(
            x,
            y,
            band.width,
            band.height,
            band.bandPx,
            edgeTolerancePx = band.edgeTolerancePx,
        )

    fun startSession(point: IntentBallTouchPoint) {
        if (!point.x.isFinite() || !point.y.isFinite() || point.pointerId < 0) return
        val token = IntentBallBridgeProtocol.generateToken()
        val binder = HostBinder(this, voiceAssistUid, token)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                HookHelper.log("$TAG: bridge connected binder=${service != null}")
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                handler.post { releaseByTokenIfActive(token, "service-disconnected") }
            }

            override fun onBindingDied(name: ComponentName?) {
                handler.post { releaseByTokenIfActive(token, "binding-died") }
            }

            override fun onNullBinding(name: ComponentName?) {
                HookHelper.log("$TAG: bridge bound with null binder (expected)")
            }
        }
        val session = HostSession(
            token = token,
            connection = connection,
            pointerId = point.pointerId,
            downTime = point.downTime,
            x = point.x,
            y = point.y,
            eventTime = point.eventTime,
        )
        val previous = synchronized(lock) {
            val old = active
            active = session
            old
        }
        if (previous != null) {
            HookHelper.log("$TAG: replacing previous session")
            releaseSessionNow(previous, notifyRelease = true, reason = "replaced")
        }
        HookHelper.log(
            "$TAG: session start x=${point.x.toInt()} y=${point.y.toInt()} " +
                "pointer=${point.pointerId} tokenLen=${token.length}",
        )
        scheduleSessionTimers(session)
        val intent = Intent().apply {
            component = ComponentName(
                IntentBallBridgeProtocol.VOICE_ASSIST_PACKAGE,
                IntentBallBridgeProtocol.VOICE_SERVICE_CLASS,
            )
            action = IntentBallBridgeProtocol.ACTION_BRIDGE
            data = Uri.parse(IntentBallBridgeProtocol.bridgeIntentData(token))
            putExtras(android.os.Bundle().apply {
                putInt(
                    IntentBallBridgeProtocol.EXTRA_VERSION,
                    IntentBallBridgeProtocol.VERSION,
                )
                putString(IntentBallBridgeProtocol.EXTRA_TOKEN, token)
                putBinder(IntentBallBridgeProtocol.EXTRA_HOST, binder)
            })
        }
        val bound = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
            .getOrElse { error ->
                HookHelper.log("$TAG: bindService threw", error)
                false
            }
        if (bound) {
            val stillActive = synchronized(lock) {
                if (active === session) {
                    session.bound = true
                    true
                } else {
                    false
                }
            }
            if (!stillActive) {
                runCatching { context.unbindService(connection) }
            }
        } else {
            HookHelper.log("$TAG: bindService rejected")
            releaseSessionNow(session, notifyRelease = false, reason = "bind-failed", unbind = false)
        }
    }

    fun moveActive(point: IntentBallTouchPoint) {
        if (!IntentBallBridgeProtocol.isValidCoordinate(point.x, point.y)) return
        val event: IntentBallBridgeEvent
        val callback: IBinder?
        val session: HostSession
        synchronized(lock) {
            val current = active ?: return
            if (!current.pointerDown || current.pointerId != point.pointerId) return
            current.seq += 1L
            current.x = point.x
            current.y = point.y
            current.eventTime = point.eventTime
            event = IntentBallBridgeEvent(
                seq = current.seq,
                action = IntentBallBridgeProtocol.ACTION_MOVE,
                x = current.x,
                y = current.y,
                downTime = current.downTime,
                eventTime = current.eventTime,
            )
            callback = current.callback
            session = current
        }
        val target = callback ?: return
        if (!sendCallbackEvent(target, session.token, event)) {
            HookHelper.log("$TAG: event send failed; releasing session")
            releaseSessionNow(session, notifyRelease = false, reason = "event-send-failed")
        }
    }

    fun endActive(action: Int, point: IntentBallTouchPoint) {
        if (action != IntentBallBridgeProtocol.ACTION_UP &&
            action != IntentBallBridgeProtocol.ACTION_CANCEL
        ) {
            return
        }
        val event: IntentBallBridgeEvent
        val callback: IBinder?
        val session: HostSession
        synchronized(lock) {
            val current = active ?: return
            if (!current.pointerDown) return
            val matches = point.pointerId == current.pointerId
            val x = if (matches && point.x.isFinite()) point.x else current.x
            val y = if (matches && point.y.isFinite()) point.y else current.y
            val eventTime = if (point.eventTime >= current.eventTime) point.eventTime else current.eventTime
            current.seq += 1L
            current.x = x
            current.y = y
            current.eventTime = eventTime
            current.pointerDown = false
            event = IntentBallBridgeEvent(
                seq = current.seq,
                action = action,
                x = x,
                y = y,
                downTime = current.downTime,
                eventTime = eventTime,
            )
            callback = current.callback
            session = current
            current.screenRunnable?.let { handler.removeCallbacks(it) }
            current.screenRunnable = null
            val cleanup = Runnable {
                releaseByTokenIfActive(session.token, "post-up")
            }
            current.cleanupRunnable = cleanup
            handler.postDelayed(cleanup, IntentBallBridgeProtocol.POST_UP_GRACE_MS)
        }
        if (callback != null) {
            sendCallbackEvent(callback, session.token, event)
        }
    }

    fun abortActive() {
        val session = synchronized(lock) { active } ?: return
        releaseSessionNow(session, notifyRelease = true, reason = "touch-conflict")
    }

    fun releaseLocal(reason: String) {
        val session = synchronized(lock) {
            val current = active ?: return
            active = null
            current
        }
        releaseSessionNow(session, notifyRelease = true, reason = reason)
    }

    fun handleRegister(token: String, callback: IBinder, reply: Parcel): Boolean {
        var session: HostSession? = null
        var status = IntentBallBridgeProtocol.STATUS_OK
        val death = object : IBinder.DeathRecipient {
            override fun binderDied() {
                onCallbackDied(token, callback)
            }
        }
        synchronized(lock) {
            val current = active
            if (current == null || !IntentBallBridgeProtocol.tokensEqual(current.token, token)) {
                status = IntentBallBridgeProtocol.STATUS_INVALID
            } else if (!current.pointerDown) {
                status = IntentBallBridgeProtocol.STATUS_ENDED
            } else if (current.callback != null) {
                status = IntentBallBridgeProtocol.STATUS_BUSY
            } else {
                current.callback = callback
                current.callbackDeath = death
                runCatching { callback.linkToDeath(death, 0) }.onFailure { error ->
                    current.callback = null
                    current.callbackDeath = null
                    status = IntentBallBridgeProtocol.STATUS_AUTH_FAILED
                    HookHelper.log("$TAG: callback linkToDeath failed: ${error.message}")
                }
                if (status == IntentBallBridgeProtocol.STATUS_OK) {
                    session = current
                }
            }
        }
        val targetSession = session
        if (status != IntentBallBridgeProtocol.STATUS_OK || targetSession == null) {
            writeRegisterReply(reply, status, null)
            return true
        }
        if (!pingCallback(callback, token)) {
            runCatching {
                synchronized(lock) {
                    val current = active
                    if (current === targetSession && current.callback === callback) {
                        current.callback = null
                        current.callbackDeath?.let { deathRef ->
                            runCatching { callback.unlinkToDeath(deathRef, 0) }
                        }
                        current.callbackDeath = null
                    }
                }
            }
            HookHelper.log("$TAG: callback authentication failed")
            writeRegisterReply(reply, IntentBallBridgeProtocol.STATUS_AUTH_FAILED, null)
            return true
        }
        val snapshot: IntentBallBridgeSnapshot?
        synchronized(lock) {
            val current = active
            if (current !== targetSession || current.callback !== callback) {
                writeRegisterReply(reply, IntentBallBridgeProtocol.STATUS_ENDED, null)
                return true
            }
            if (!current.pointerDown) {
                current.callback = null
                current.callbackDeath?.let { runCatching { callback.unlinkToDeath(it, 0) } }
                current.callbackDeath = null
                writeRegisterReply(reply, IntentBallBridgeProtocol.STATUS_ENDED, null)
                return true
            }
            snapshot = IntentBallBridgeSnapshot(
                seq = current.seq,
                pointerId = current.pointerId,
                x = current.x,
                y = current.y,
                downTime = current.downTime,
                eventTime = current.eventTime,
            )
        }
        writeRegisterReply(reply, IntentBallBridgeProtocol.STATUS_OK, snapshot)
        return true
    }

    fun postUnregister(token: String) {
        synchronized(lock) {
            val current = active
            if (current != null && IntentBallBridgeProtocol.tokensEqual(current.token, token)) {
                val callback = current.callback
                val death = current.callbackDeath
                current.callback = null
                current.callbackDeath = null
                if (callback != null && death != null) {
                    runCatching { callback.unlinkToDeath(death, 0) }
                }
            }
        }
        handler.post { releaseByTokenIfActive(token, "unregister") }
    }

    fun logSecurity(message: String) {
        if (securityLogged.compareAndSet(false, true)) {
            HookHelper.log("$TAG: rejected bridge transaction: $message")
        }
    }

    private fun onCallbackDied(token: String, callback: IBinder) {
        synchronized(lock) {
            val current = active
            if (current != null &&
                IntentBallBridgeProtocol.tokensEqual(current.token, token) &&
                current.callback === callback
            ) {
                current.callback = null
                current.callbackDeath = null
            }
        }
        handler.post { releaseByTokenIfActive(token, "callback-died") }
    }

    private fun scheduleSessionTimers(session: HostSession) {
        val maxRunnable = Runnable {
            releaseByTokenIfActive(session.token, "session-timeout")
        }
        session.maxRunnable = maxRunnable
        handler.postDelayed(maxRunnable, IntentBallBridgeProtocol.SESSION_MAX_MS)
        val screenRunnable = object : Runnable {
            override fun run() {
                val stillDown = synchronized(lock) {
                    active === session && session.pointerDown
                }
                if (!stillDown) return
                if (powerManager?.isInteractive != true) {
                    releaseByTokenIfActive(session.token, "screen-off")
                    return
                }
                handler.postDelayed(this, IntentBallBridgeProtocol.SCREEN_CHECK_INTERVAL_MS)
            }
        }
        session.screenRunnable = screenRunnable
        handler.postDelayed(screenRunnable, IntentBallBridgeProtocol.SCREEN_CHECK_INTERVAL_MS)
    }

    private fun releaseByTokenIfActive(token: String, reason: String) {
        val session = synchronized(lock) {
            val current = active
            if (current != null && IntentBallBridgeProtocol.tokensEqual(current.token, token)) {
                current
            } else {
                null
            }
        } ?: return
        releaseSessionNow(session, notifyRelease = true, reason = reason)
    }

    private fun releaseSessionNow(
        session: HostSession,
        notifyRelease: Boolean,
        reason: String,
        unbind: Boolean = true,
    ) {
        val callback: IBinder?
        val death: IBinder.DeathRecipient?
        val bound: Boolean
        val wasActive: Boolean
        synchronized(lock) {
            wasActive = active === session
            if (wasActive) active = null
            callback = session.callback
            death = session.callbackDeath
            session.callback = null
            session.callbackDeath = null
            bound = session.bound
            session.bound = false
            session.cleanupRunnable?.let { handler.removeCallbacks(it) }
            session.screenRunnable?.let { handler.removeCallbacks(it) }
            session.maxRunnable?.let { handler.removeCallbacks(it) }
            session.cleanupRunnable = null
            session.screenRunnable = null
            session.maxRunnable = null
        }
        if (callback != null && death != null) {
            runCatching { callback.unlinkToDeath(death, 0) }
        }
        if (notifyRelease && callback != null) {
            sendCallbackRelease(callback, session.token)
        }
        if (unbind && bound) {
            runCatching { context.unbindService(session.connection) }.onFailure {
                HookHelper.log("$TAG: unbindService failed: ${it.message}")
            }
        }
        if (wasActive) {
            HookHelper.log("$TAG: session released reason=$reason notify=$notifyRelease")
        }
    }

    private fun pingCallback(callback: IBinder, token: String): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeString(token)
            if (!callback.transact(IntentBallBridgeProtocol.CB_TX_PING, data, reply, 0)) {
                return false
            }
            reply.setDataPosition(0)
            reply.readInt() == 1
        } catch (t: Throwable) {
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun sendCallbackEvent(
        callback: IBinder,
        token: String,
        event: IntentBallBridgeEvent,
    ): Boolean {
        val data = Parcel.obtain()
        return try {
            data.writeString(token)
            data.writeLong(event.seq)
            data.writeInt(event.action)
            data.writeFloat(event.x)
            data.writeFloat(event.y)
            data.writeLong(event.downTime)
            data.writeLong(event.eventTime)
            callback.transact(
                IntentBallBridgeProtocol.CB_TX_EVENT,
                data,
                null,
                IBinder.FLAG_ONEWAY,
            )
        } catch (t: Throwable) {
            false
        } finally {
            data.recycle()
        }
    }

    private fun sendCallbackRelease(callback: IBinder, token: String) {
        val data = Parcel.obtain()
        try {
            data.writeString(token)
            callback.transact(
                IntentBallBridgeProtocol.CB_TX_RELEASE,
                data,
                null,
                IBinder.FLAG_ONEWAY,
            )
        } catch (_: Throwable) {
        } finally {
            data.recycle()
        }
    }

    private fun writeRegisterReply(
        reply: Parcel,
        status: Int,
        snapshot: IntentBallBridgeSnapshot?,
    ) {
        reply.writeInt(status)
        if (status == IntentBallBridgeProtocol.STATUS_OK && snapshot != null) {
            reply.writeLong(snapshot.seq)
            reply.writeInt(snapshot.pointerId)
            reply.writeFloat(snapshot.x)
            reply.writeFloat(snapshot.y)
            reply.writeLong(snapshot.downTime)
            reply.writeLong(snapshot.eventTime)
        }
    }

    private class HostBinder(
        private val coordinator: TouchBridgeCoordinator,
        private val voiceAssistUid: Int,
        private val expectedToken: String,
    ) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (Binder.getCallingUid() != voiceAssistUid) {
                coordinator.logSecurity("caller uid ${Binder.getCallingUid()} != $voiceAssistUid")
                return false
            }
            val token = runCatching { data.readString() }.getOrNull() ?: return false
            if (!IntentBallBridgeProtocol.tokensEqual(expectedToken, token)) return false
            return when (code) {
                IntentBallBridgeProtocol.HOST_TX_REGISTER -> {
                    val callback = runCatching { data.readStrongBinder() }.getOrNull()
                    if (callback == null || reply == null) {
                        reply?.writeInt(IntentBallBridgeProtocol.STATUS_INVALID)
                        true
                    } else {
                        coordinator.handleRegister(token, callback, reply)
                    }
                }
                IntentBallBridgeProtocol.HOST_TX_UNREGISTER -> {
                    coordinator.postUnregister(token)
                    true
                }
                else -> false
            }
        }
    }

    private class HostSession(
        val token: String,
        val connection: ServiceConnection,
        val pointerId: Int,
        val downTime: Long,
        var x: Float,
        var y: Float,
        var eventTime: Long,
        var seq: Long = 0L,
        var pointerDown: Boolean = true,
        var callback: IBinder? = null,
        var callbackDeath: IBinder.DeathRecipient? = null,
        var bound: Boolean = false,
        var cleanupRunnable: Runnable? = null,
        var screenRunnable: Runnable? = null,
        var maxRunnable: Runnable? = null,
    )

    private companion object {
        const val TAG = "IntentBallBridge"
    }
}
