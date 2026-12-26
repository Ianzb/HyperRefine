package cn.ianzb.hyperrefine.hook.voiceassist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import cn.ianzb.hyperrefine.hook.intentball.IntentBallBridgeEvent
import cn.ianzb.hyperrefine.hook.intentball.IntentBallBridgeProtocol
import cn.ianzb.hyperrefine.hook.intentball.IntentBallBridgeSnapshot
import cn.ianzb.hyperrefine.hook.intentball.IntentBallTouchCoalescer
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.util.concurrent.Callable
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 超级小爱侧的灵感球直接拖拽桥接。
 *
 * 系统界面在长按候选时刻显式绑定 VoiceService，并带上一次性令牌和系统界面 Binder 宿主；
 * 本桥在 `onBind` 中识别并吞掉该绑定，窗口首帧 `notifyBallReady` 时与系统界面宿主完成
 * 双向 UID 认证，再把真实手指的 MOVE / UP / CANCEL 排队交回官方
 * `IntentionalBallWindow` 的触摸入口，复用官方拖拽、速度检测与误触判定。
 * 任一侧校验失败、超时或开关关闭都直接退回原有固定坐标兜底。
 */
internal class IntentBallVoiceBridge(
    private val key: String,
    private val logTag: String,
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    @Volatile
    private var prefEnabled: Boolean = runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(false)
    private var expectedHostUid = -1
    private var touchMethod: Method? = null

    private var pendingBind: HostBinding? = null
    private var pendingExpiry: Runnable? = null
    private var claimed: HostBinding? = null
    private var claimExpiry: Runnable? = null
    private var activeSession: String? = null
    private var activeDriver: WindowDriver? = null
    private var windowAttempt: WindowAttempt? = null

    private var screenReceiverRegistered = false
    private var screenReceiver: BroadcastReceiver? = null

    fun configureWindow(method: Method) {
        touchMethod = method
    }

    fun isEnabled(): Boolean = prefEnabled

    fun captureBind(service: Context, intent: Intent?): Boolean {
        if (intent == null || !IntentBallBridgeProtocol.isBridgeAction(intent.action)) return false
        val enabled = readPref()
        prefEnabled = enabled
        if (!enabled) return false
        ensureScreenReceiver(service)
        val version = intent.getIntExtra(IntentBallBridgeProtocol.EXTRA_VERSION, 0)
        val token = intent.getStringExtra(IntentBallBridgeProtocol.EXTRA_TOKEN)
        val host = runCatching { intent.extras?.getBinder(IntentBallBridgeProtocol.EXTRA_HOST) }.getOrNull()
        if (version != IntentBallBridgeProtocol.VERSION ||
            !IntentBallBridgeProtocol.isValidToken(token) ||
            host == null ||
            !host.isBinderAlive
        ) {
            HookHelper.log("$logTag: ignored invalid bridge bind version=$version token=${token?.length}")
            return false
        }
        val binding = HostBinding(token!!, host)
        binding.boundAt = SystemClock.uptimeMillis()
        binding.death = object : IBinder.DeathRecipient {
            override fun binderDied() {
                onHostDied(host)
            }
        }
        if (runCatching { host.linkToDeath(binding.death, 0); true }.getOrDefault(false).not()) {
            HookHelper.log("$logTag: host binder linkToDeath failed")
            return false
        }
        val expiry = Runnable {
            clearPendingIfSame(binding, "bind-timeout", sendUnregister = false)
        }
        synchronized(lock) {
            discardPendingLocked()
            pendingBind = binding
            pendingExpiry = expiry
            mainHandler.postDelayed(expiry, IntentBallBridgeProtocol.PENDING_BIND_TTL_MS)
        }
        HookHelper.log("$logTag: captured bridge bind tokenLen=${token.length}")
        return true
    }

    fun onPreferenceChanged(enabled: Boolean) {
        prefEnabled = enabled
        if (enabled) return
        mainHandler.post {
            synchronized(lock) { activeSession = null }
            clearPending("pref-off", sendUnregister = true)
            clearClaim("pref-off", sendUnregister = true)
            stopActiveDriver("pref-off", sendUnregister = true)
        }
    }

    fun onBallStart(context: Context, session: String) {
        prefEnabled = readPref()
        ensureScreenReceiver(context)
        resolveHostUid(context)?.let { expectedHostUid = it }
        stopActiveDriver("new-long-press", sendUnregister = true)
        synchronized(lock) {
            activeSession = session
        }
        clearClaim("new-ball", sendUnregister = true)
        val now = SystemClock.uptimeMillis()
        val stale = synchronized(lock) {
            val current = pendingBind
            if (current != null && now - current.boundAt > IntentBallBridgeProtocol.PENDING_BIND_TTL_MS) {
                pendingBind = null
                pendingExpiry?.let { mainHandler.removeCallbacks(it) }
                pendingExpiry = null
                current
            } else {
                null
            }
        }
        if (stale != null) cleanupBinding(stale, sendUnregister = true)
    }

    fun onBallStartFailed(session: String) {
        synchronized(lock) {
            if (activeSession == session) activeSession = null
        }
        stopActiveDriver("start-failed", sendUnregister = true)
    }

    fun onServiceDestroyed() {
        mainHandler.post {
            synchronized(lock) { activeSession = null }
            clearPending("service-destroy", sendUnregister = true)
            clearClaim("service-destroy", sendUnregister = true)
            stopActiveDriver("service-destroy", sendUnregister = true)
        }
    }

    fun onWindowBeforeNotify(window: Any) {
        val method = touchMethod ?: return
        if (!readPref()) return
        val session = runCatching { Reflect.getObjectField(window, "g") as? String }.getOrNull() ?: return
        val container = runCatching { Reflect.getObjectField(window, "c") as? View }.getOrNull() ?: return
        if (!container.isAttachedToWindow) {
            HookHelper.log("$logTag: ball container detached; bridge skipped")
            return
        }
        val context = runCatching { Reflect.getObjectField(window, "a") as? Context }.getOrNull()
        if (context == null) {
            HookHelper.log("$logTag: window context unavailable; bridge skipped")
            return
        }
        val uid = resolveHostUid(context)
        if (uid == null || uid <= 0) {
            HookHelper.log("$logTag: unable to resolve host uid; bridge skipped")
            return
        }
        expectedHostUid = uid
        val shouldClaim = synchronized(lock) {
            activeSession == session && activeDriver == null
        }
        if (!shouldClaim) return
        val binding = claimPendingForWindow() ?: run {
            HookHelper.log("$logTag: no fresh bridge for current session")
            return
        }
        val callback = TouchCallbackBinder(binding.token, uid, logTag)
        val outcome = registerWithTimeout(binding, callback)
        if (outcome == null ||
            outcome.status != IntentBallBridgeProtocol.STATUS_OK ||
            outcome.snapshot == null ||
            !callback.pingVerified
        ) {
            HookHelper.log(
                "$logTag: bridge register rejected status=${outcome?.status} ping=${callback.pingVerified}",
            )
            callback.deactivate()
            clearClaimIfSame(binding, "register-failed", sendUnregister = true)
            return
        }
        val snapshot = outcome.snapshot
        callback.setBaseline(snapshot.seq)
        val driver = synchronized(lock) {
            if (activeSession != session || activeDriver != null || claimed !== binding) {
                HookHelper.log("$logTag: session changed during bridge register")
                callback.deactivate()
                null
            } else {
                claimExpiry?.let { mainHandler.removeCallbacks(it) }
                claimExpiry = null
                claimed = null
                val created = WindowDriver(
                    session = session,
                    token = binding.token,
                    hostBinding = binding,
                    callback = callback,
                    window = window,
                    container = container,
                    snapshot = snapshot,
                    touchMethod = method,
                )
                activeDriver = created
                windowAttempt = WindowAttempt(window, created)
                callback.listener = { created.scheduleDrain() }
                created
            }
        }
        if (driver == null) {
            clearClaimIfSame(binding, "session-changed", sendUnregister = true)
            return
        }
        val startDeadline = Runnable {
            stopDriverIfActive(driver, "start-timeout", sendUnregister = true)
        }
        driver.startDeadline = startDeadline
        mainHandler.postDelayed(startDeadline, IntentBallBridgeProtocol.DRIVER_START_DEADLINE_MS)
        HookHelper.log("$logTag: bridge registered seq=${snapshot.seq}")
    }

    fun onWindowAfterNotify(window: Any) {
        val attempt = synchronized(lock) {
            if (windowAttempt?.window === window) {
                val value = windowAttempt
                windowAttempt = null
                value
            } else {
                null
            }
        }
        val driver = attempt?.driver ?: return
        val shouldStart = synchronized(lock) {
            activeDriver === driver && !driver.ended && driver.coordsServed &&
                !driver.callback.inbox.hasEndedInput()
        }
        if (!shouldStart || !readPref()) {
            stopDriverIfActive(driver, "not-served", sendUnregister = true)
            return
        }
        val snapshot = driver.snapshot
        if (!dispatchMotion(driver, IntentBallBridgeProtocol.ACTION_DOWN, snapshot.x, snapshot.y,
                snapshot.downTime, snapshot.eventTime)
        ) {
            stopDriverIfActive(driver, "down-dispatch-failed", sendUnregister = true)
            return
        }
        var started = false
        synchronized(lock) {
            if (activeDriver === driver && !driver.ended) {
                driver.started = true
                driver.startDeadline?.let { mainHandler.removeCallbacks(it) }
                driver.startDeadline = null
                val maxRunnable = Runnable {
                    stopDriverIfActive(driver, "driver-timeout", sendUnregister = true)
                }
                driver.maxRunnable = maxRunnable
                mainHandler.postDelayed(maxRunnable, IntentBallBridgeProtocol.DRIVER_MAX_MS)
                started = true
            }
        }
        if (started) {
            driver.scheduleDrain()
        } else {
            stopDriverIfActive(driver, "start-race", sendUnregister = true)
        }
    }

    fun realCoordsForBallReady(requestSession: String?): IntentBallBridgeSnapshot? {
        synchronized(lock) {
            if (!prefEnabled) return null
            val driver = activeDriver ?: return null
            if (driver.ended || driver.started || driver.coordsServed) return null
            if (!requestSession.isNullOrBlank() && requestSession != driver.session) return null
            if (driver.callback.inbox.hasEndedInput()) return null
            driver.coordsServed = true
            return driver.snapshot
        }
    }

    fun resolveHostUid(context: Context): Int? {
        expectedHostUid.takeIf { it > 0 }?.let { return it }
        val uid = runCatching {
            context.packageManager.getPackageUid(IntentBallBridgeProtocol.HOST_PACKAGE, 0)
        }.getOrNull()?.takeIf { it > 0 } ?: return null
        expectedHostUid = uid
        return uid
    }

    private fun readPref(): Boolean =
        runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(prefEnabled)

    private fun ensureScreenReceiver(context: Context) {
        if (screenReceiverRegistered) return
        runCatching {
            val app = context.applicationContext ?: context
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                    onScreenOff()
                }
            }
            app.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
            screenReceiver = receiver
            screenReceiverRegistered = true
        }.onFailure { HookHelper.log("$logTag: register screen-off receiver failed", it) }
    }

    private fun onScreenOff() {
        mainHandler.post {
            synchronized(lock) { activeSession = null }
            clearPending("screen-off", sendUnregister = true)
            clearClaim("screen-off", sendUnregister = true)
            stopActiveDriver("screen-off", sendUnregister = true)
        }
    }

    private fun claimPendingForWindow(): HostBinding? {
        var result: HostBinding? = null
        var expired: HostBinding? = null
        synchronized(lock) {
            val current = pendingBind ?: return null
            pendingBind = null
            pendingExpiry?.let { mainHandler.removeCallbacks(it) }
            pendingExpiry = null
            if (SystemClock.uptimeMillis() - current.boundAt > IntentBallBridgeProtocol.PENDING_BIND_TTL_MS) {
                expired = current
            } else {
                claimed?.let { old ->
                    claimExpiry?.let { mainHandler.removeCallbacks(it) }
                    claimExpiry = null
                    expired = old
                }
                claimed = current
                val expiry = Runnable {
                    clearClaimIfSame(current, "claim-timeout", sendUnregister = true)
                }
                claimExpiry = expiry
                mainHandler.postDelayed(expiry, IntentBallBridgeProtocol.PENDING_BIND_TTL_MS)
                result = current
            }
        }
        expired?.let { cleanupBinding(it, sendUnregister = true) }
        return result
    }

    private fun registerWithTimeout(
        binding: HostBinding,
        callback: TouchCallbackBinder,
    ): RegisterOutcome? {
        return try {
            val future = registerExecutor.submit(Callable {
                performRegister(binding.host, binding.token, callback)
            })
            try {
                future.get(IntentBallBridgeProtocol.REGISTRATION_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                future.cancel(true)
                Thread.currentThread().interrupt()
                null
            } catch (_: TimeoutException) {
                future.cancel(true)
                null
            }
        } catch (_: RejectedExecutionException) {
            // 上一次同步 Binder 调用仍未返回时，本次手势保留原生处理。
            null
        } catch (t: Throwable) {
            HookHelper.log("$logTag: bridge register task failed", t)
            null
        }
    }

    private fun performRegister(
        host: IBinder,
        token: String,
        callback: TouchCallbackBinder,
    ): RegisterOutcome? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeString(token)
            data.writeStrongBinder(callback)
            if (!host.transact(IntentBallBridgeProtocol.HOST_TX_REGISTER, data, reply, 0)) {
                return null
            }
            reply.setDataPosition(0)
            val status = reply.readInt()
            if (status != IntentBallBridgeProtocol.STATUS_OK) {
                return RegisterOutcome(status, null)
            }
            val seq = reply.readLong()
            val pointerId = reply.readInt()
            val x = reply.readFloat()
            val y = reply.readFloat()
            val downTime = reply.readLong()
            val eventTime = reply.readLong()
            if (seq < 0L || pointerId < 0 || !IntentBallBridgeProtocol.isValidCoordinate(x, y)) {
                return RegisterOutcome(IntentBallBridgeProtocol.STATUS_INVALID, null)
            }
            RegisterOutcome(
                status,
                IntentBallBridgeSnapshot(seq, pointerId, x, y, downTime, eventTime),
            )
        } catch (t: Throwable) {
            HookHelper.log("$logTag: bridge register transact failed: ${t.javaClass.simpleName}")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun clearPending(reason: String, sendUnregister: Boolean) {
        val binding = synchronized(lock) {
            val current = pendingBind
            pendingBind = null
            pendingExpiry?.let { mainHandler.removeCallbacks(it) }
            pendingExpiry = null
            current
        }
        if (binding != null) {
            HookHelper.log("$logTag: pending bridge cleared reason=$reason")
            cleanupBinding(binding, sendUnregister)
        }
    }

    private fun clearPendingIfSame(binding: HostBinding, reason: String, sendUnregister: Boolean) {
        val removed = synchronized(lock) {
            if (pendingBind !== binding) {
                false
            } else {
                pendingBind = null
                pendingExpiry?.let { mainHandler.removeCallbacks(it) }
                pendingExpiry = null
                true
            }
        }
        if (removed) {
            HookHelper.log("$logTag: pending bridge cleared reason=$reason")
            cleanupBinding(binding, sendUnregister)
        }
    }

    private fun clearClaim(reason: String, sendUnregister: Boolean) {
        val binding = synchronized(lock) {
            val current = claimed
            claimed = null
            claimExpiry?.let { mainHandler.removeCallbacks(it) }
            claimExpiry = null
            current
        }
        if (binding != null) {
            HookHelper.log("$logTag: claimed bridge cleared reason=$reason")
            cleanupBinding(binding, sendUnregister)
        }
    }

    private fun clearClaimIfSame(binding: HostBinding, reason: String, sendUnregister: Boolean) {
        val removed = synchronized(lock) {
            if (claimed !== binding) {
                false
            } else {
                claimed = null
                claimExpiry?.let { mainHandler.removeCallbacks(it) }
                claimExpiry = null
                true
            }
        }
        if (removed) {
            HookHelper.log("$logTag: claimed bridge cleared reason=$reason")
            cleanupBinding(binding, sendUnregister)
        }
    }

    private fun discardPendingLocked() {
        val old = pendingBind
        pendingBind = null
        pendingExpiry?.let { mainHandler.removeCallbacks(it) }
        pendingExpiry = null
        if (old != null) cleanupBinding(old, sendUnregister = true)
    }

    private fun cleanupBinding(binding: HostBinding, sendUnregister: Boolean) {
        runCatching { binding.host.unlinkToDeath(binding.death, 0) }
        if (sendUnregister) sendUnregisterOneWay(binding.host, binding.token)
    }

    private fun onHostDied(host: IBinder) {
        var stop = false
        var pendingLost: HostBinding? = null
        var claimLost: HostBinding? = null
        synchronized(lock) {
            val pending = pendingBind
            if (pending != null && pending.host === host) {
                pendingBind = null
                pendingExpiry?.let { mainHandler.removeCallbacks(it) }
                pendingExpiry = null
                pendingLost = pending
            }
            val claim = claimed
            if (claim != null && claim.host === host) {
                claimed = null
                claimExpiry?.let { mainHandler.removeCallbacks(it) }
                claimExpiry = null
                claimLost = claim
            }
            val driver = activeDriver
            if (driver != null && driver.hostBinding.host === host) {
                stop = true
            }
        }
        if (pendingLost != null || claimLost != null) {
            HookHelper.log("$logTag: host binder died; pending/claim discarded")
        }
        if (stop) {
            mainHandler.post { stopActiveDriver("host-died", sendUnregister = false) }
        }
    }

    private fun stopActiveDriver(reason: String, sendUnregister: Boolean) {
        val driver = synchronized(lock) { activeDriver }
        if (driver != null) stopDriver(driver, reason, sendUnregister)
    }

    private fun stopDriverIfActive(driver: WindowDriver, reason: String, sendUnregister: Boolean) {
        val isActive = synchronized(lock) { activeDriver === driver }
        if (isActive || !driver.ended) stopDriver(driver, reason, sendUnregister)
    }

    private fun stopDriver(driver: WindowDriver, reason: String, sendUnregister: Boolean) {
        val callback: TouchCallbackBinder?
        val binding: HostBinding?
        val wasActive: Boolean
        synchronized(lock) {
            if (driver.ended) return
            driver.ended = true
            wasActive = activeDriver === driver
            if (wasActive) {
                activeDriver = null
                if (activeSession == driver.session) activeSession = null
            }
            if (windowAttempt?.driver === driver) windowAttempt = null
            driver.startDeadline?.let { mainHandler.removeCallbacks(it) }
            driver.startDeadline = null
            driver.maxRunnable?.let { mainHandler.removeCallbacks(it) }
            driver.maxRunnable = null
            callback = driver.callback
            binding = driver.hostBinding
        }
        callback?.deactivate()
        binding?.let { cleanupBinding(it, sendUnregister) }
        if (wasActive) {
            HookHelper.log("$logTag: driver stopped reason=$reason")
        }
    }

    private fun dispatchMotion(
        driver: WindowDriver,
        action: Int,
        rawX: Float,
        rawY: Float,
        downTime: Long,
        eventTime: Long,
    ): Boolean {
        val container = driver.container
        if (!container.isAttachedToWindow) return false
        val location = IntArray(2)
        container.getLocationOnScreen(location)
        val localX = rawX - location[0]
        val localY = rawY - location[1]
        if (!IntentBallBridgeProtocol.isValidCoordinate(localX, localY)) return false
        val safeEventTime = if (eventTime > 0L) eventTime else SystemClock.uptimeMillis()
        val safeDownTime = if (downTime > 0L) downTime else safeEventTime
        val event = MotionEvent.obtain(safeDownTime, safeEventTime, action, localX, localY, 0)
        return try {
            driver.touchMethod.invoke(null, driver.window, container, event)
            true
        } catch (t: Throwable) {
            HookHelper.log("$logTag: dispatch official touch failed", t)
            false
        } finally {
            event.recycle()
        }
    }

    private fun sendUnregisterOneWay(host: IBinder, token: String) {
        val data = Parcel.obtain()
        try {
            data.writeString(token)
            host.transact(
                IntentBallBridgeProtocol.HOST_TX_UNREGISTER,
                data,
                null,
                IBinder.FLAG_ONEWAY,
            )
        } catch (_: Throwable) {
        } finally {
            data.recycle()
        }
    }

    private class HostBinding(
        val token: String,
        val host: IBinder,
    ) {
        var boundAt: Long = 0L
        lateinit var death: IBinder.DeathRecipient
    }

    private data class RegisterOutcome(
        val status: Int,
        val snapshot: IntentBallBridgeSnapshot?,
    )

    private data class WindowAttempt(
        val window: Any,
        val driver: WindowDriver,
    )

    private class TouchCallbackBinder(
        private val expectedToken: String,
        private val expectedHostUid: Int,
        private val logTag: String,
    ) : Binder() {

        val inbox = IntentBallTouchCoalescer()
        @Volatile
        var pingVerified = false
            private set

        @Volatile
        private var active = true

        @Volatile
        var listener: (() -> Unit)? = null

        private val securityLogged = AtomicBoolean(false)

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (!active) return false
            val caller = Binder.getCallingUid()
            if (caller != expectedHostUid) {
                if (securityLogged.compareAndSet(false, true)) {
                    HookHelper.log("$logTag: rejected callback caller uid=$caller")
                }
                return false
            }
            val token = runCatching { data.readString() }.getOrNull() ?: return false
            if (!IntentBallBridgeProtocol.tokensEqual(expectedToken, token)) return false
            return when (code) {
                IntentBallBridgeProtocol.CB_TX_PING -> {
                    pingVerified = true
                    reply?.writeInt(1)
                    true
                }
                IntentBallBridgeProtocol.CB_TX_EVENT -> {
                    val seq = runCatching { data.readLong() }.getOrNull() ?: return false
                    val action = runCatching { data.readInt() }.getOrNull() ?: return false
                    val x = runCatching { data.readFloat() }.getOrNull() ?: return false
                    val y = runCatching { data.readFloat() }.getOrNull() ?: return false
                    val downTime = runCatching { data.readLong() }.getOrNull() ?: return false
                    val eventTime = runCatching { data.readLong() }.getOrNull() ?: return false
                    if (!IntentBallBridgeProtocol.isTouchAction(action)) return false
                    if (inbox.offer(
                            IntentBallBridgeEvent(seq, action, x, y, downTime, eventTime),
                        )
                    ) {
                        listener?.invoke()
                    }
                    true
                }
                IntentBallBridgeProtocol.CB_TX_RELEASE -> {
                    inbox.release()
                    listener?.invoke()
                    true
                }
                else -> false
            }
        }

        fun setBaseline(seq: Long) {
            inbox.setBaseline(seq)
        }

        fun deactivate() {
            active = false
            listener = null
            inbox.release()
        }
    }

    private inner class WindowDriver(
        val session: String,
        val token: String,
        val hostBinding: HostBinding,
        val callback: TouchCallbackBinder,
        val window: Any,
        val container: View,
        val snapshot: IntentBallBridgeSnapshot,
        val touchMethod: Method,
    ) {
        @Volatile
        var started = false
        @Volatile
        var coordsServed = false
        @Volatile
        var ended = false
        var startDeadline: Runnable? = null
        var maxRunnable: Runnable? = null
        private val drainScheduled = AtomicBoolean(false)
        private val drainRunnable = Runnable {
            drainScheduled.set(false)
            drainNow()
        }

        fun scheduleDrain() {
            if (ended || !started) return
            if (drainScheduled.compareAndSet(false, true)) {
                mainHandler.post(drainRunnable)
            }
        }

        private fun drainNow() {
            if (ended || !started) return
            if (callback.inbox.isReleased()) {
                stopDriverIfActive(this, "host-release", sendUnregister = false)
                return
            }
            val events = callback.inbox.drain()
            if (events.isEmpty()) {
                if (callback.inbox.isReleased()) {
                    stopDriverIfActive(this, "host-release", sendUnregister = false)
                }
                return
            }
            for (event in events) {
                if (ended) return
                when (event.action) {
                    IntentBallBridgeProtocol.ACTION_MOVE -> {
                        if (!dispatchMotion(this, event.action, event.x, event.y, event.downTime, event.eventTime)) {
                            stopDriverIfActive(this, "move-dispatch-failed", sendUnregister = true)
                            return
                        }
                    }
                    IntentBallBridgeProtocol.ACTION_UP,
                    IntentBallBridgeProtocol.ACTION_CANCEL -> {
                        dispatchMotion(this, event.action, event.x, event.y, event.downTime, event.eventTime)
                        stopDriverIfActive(this, "terminal", sendUnregister = true)
                        return
                    }
                }
            }
        }
    }

    private companion object {
        // Binder 可能忽略中断，禁止排队持有已过期的窗口和回调。
        val registerExecutor = ThreadPoolExecutor(
            0, 1, 30L, TimeUnit.SECONDS, SynchronousQueue(),
            { runnable -> Thread(runnable, "HyperRefineIntentBallBridge").apply { isDaemon = true } },
        )
    }
}
