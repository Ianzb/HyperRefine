package cn.ianzb.hyperrefine.hook.home

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import cn.ianzb.hyperrefine.hook.intentball.IntentBallBridgeEvent
import cn.ianzb.hyperrefine.hook.intentball.IntentBallBridgeProtocol
import cn.ianzb.hyperrefine.hook.intentball.IntentBallBridgeSnapshot
import cn.ianzb.hyperrefine.hook.intentball.IntentBallGestureCommand
import cn.ianzb.hyperrefine.hook.intentball.IntentBallGestureTracker
import cn.ianzb.hyperrefine.hook.intentball.IntentBallTouchPoint
import cn.ianzb.hyperrefine.hook.intentball.IntentBallTouchPolicy
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 桌面进程内的隐藏输入监视器。
 *
 * 通过 `InputManager.monitorGestureInput` + `SimpleBatchedInputEventReceiver` 只读旁听
 * 默认屏幕触摸，不拦截也不消费桌面原本的手势事件。所有反射都按需执行，
 * 隐藏 API 不可用或结构变化时返回失败并停止，不抛出到桌面主流程。
 */
internal class IntentBallGestureMonitor(
    private val context: Context,
    private val voiceAssistUid: Int,
    private val onState: (Boolean, String?) -> Unit,
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val thread = HandlerThread(THREAD_NAME)
    private lateinit var handler: Handler
    private lateinit var coordinator: TouchBridgeCoordinator
    private val candidateCounter = AtomicLong(0L)
    private var candidateRunnable: Runnable? = null
    private val slopPx = runCatching {
        ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    }.getOrElse { 8f * context.resources.displayMetrics.density }
    private val tracker = IntentBallGestureTracker(slopPx)

    private var inputMonitor: Any? = null
    private var receiver: Any? = null
    private var initError: String? = null
    private val firstTouchLogged = AtomicBoolean(false)

    @Volatile
    private var stopped = false

    @Volatile
    private var ready = false

    fun start() {
        thread.start()
        val looper = thread.looper
        handler = Handler(looper)
        coordinator = TouchBridgeCoordinator(context, voiceAssistUid, handler)
        handler.post {
            if (stopped) {
                quitThread()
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

    fun stop(reason: String) {
        if (stopped) return
        stopped = true
        ready = false
        if (!::handler.isInitialized) {
            runCatching { thread.quitSafely() }
            return
        }
        handler.post {
            cancelCandidateTimer()
            runCatching { tracker.abort() }
            runCatching { coordinator.releaseLocal(reason) }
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
        if ((event.source and InputDevice.SOURCE_TOUCHSCREEN) == 0) return
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_DOWN &&
            action != MotionEvent.ACTION_MOVE &&
            action != MotionEvent.ACTION_UP &&
            action != MotionEvent.ACTION_CANCEL &&
            action != MotionEvent.ACTION_POINTER_DOWN &&
            action != MotionEvent.ACTION_POINTER_UP
        ) {
            return
        }
        val pointerCount = event.pointerCount
        if (pointerCount <= 0) return
        val index = event.actionIndex.coerceIn(0, pointerCount - 1)
        val pointerId = event.getPointerId(index)
        val x = event.getRawX(index)
        val y = event.getRawY(index)
        if (!x.isFinite() || !y.isFinite()) return
        val point = IntentBallTouchPoint(pointerId, x, y, event.downTime, event.eventTime)
        if (firstTouchLogged.compareAndSet(false, true)) {
            HookHelper.log(
                "$TAG: first touch source=0x${event.source.toString(16)} action=$action " +
                    "x=${x.toInt()} y=${y.toInt()}",
            )
        }
        when {
            pointerCount > 1 -> applyCommands(tracker.onSecondaryPointer(point))
            action == MotionEvent.ACTION_DOWN -> {
                val gate = coordinator.evaluateDown(x, y)
                if (gate.allowed) {
                    HookHelper.log(
                        "$TAG: gesture-bar candidate x=${x.toInt()} y=${y.toInt()} " +
                            "delay=${gate.delayMs}ms",
                    )
                }
                val candidateId = candidateCounter.incrementAndGet()
                applyCommands(
                    tracker.onDown(
                        point = point,
                        candidateId = candidateId,
                        delayMs = if (gate.allowed) gate.delayMs else 1L,
                        allowed = gate.allowed,
                    ),
                )
            }
            action == MotionEvent.ACTION_MOVE -> applyCommands(tracker.onMove(pointerId, point))
            action == MotionEvent.ACTION_UP -> applyCommands(tracker.onUp(pointerId, point))
            action == MotionEvent.ACTION_CANCEL -> applyCommands(tracker.onCancel(point))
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
                applyCommands(tracker.onCandidateDeadline(command.candidateId))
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
        const val TAG = "HomeIntentBallBridge"
    }
}

private data class TouchGate(val allowed: Boolean, val delayMs: Long)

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

    fun evaluateDown(x: Float, y: Float): TouchGate {
        return try {
            if (powerManager?.isInteractive != true) return TouchGate(false, 0L)
            if (keyguardManager?.isKeyguardLocked == true) return TouchGate(false, 0L)
            val resolver = context.contentResolver
            if (Settings.Secure.getInt(resolver, "navigation_mode", 0) != 2) {
                return TouchGate(false, 0L)
            }
            val wm = windowManager ?: return TouchGate(false, 0L)
            val metrics = wm.maximumWindowMetrics
            val bounds = metrics.bounds
            val density = context.resources.displayMetrics.density
            val navInset = runCatching {
                metrics.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
            }.getOrDefault(0)
            val band = IntentBallTouchPolicy.bottomBandHeightPx(navInset, density)
            if (!IntentBallTouchPolicy.isInBottomBand(
                    x,
                    y,
                    bounds.width(),
                    bounds.height(),
                    band,
                    edgeTolerancePx = 2f * density,
                )
            ) {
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
            binder = binder,
            connection = connection,
            pointerId = point.pointerId,
            downTime = point.downTime,
            x = point.x,
            y = point.y,
            eventTime = point.eventTime,
        )
        synchronized(lock) { active = session }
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
        val binder: HostBinder,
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
        const val TAG = "HomeIntentBallBridge"
    }
}
