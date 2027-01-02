/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: session-based runtime. Every verified native host owns a CapsuleHostSession;
 * the capsule lives inside the native battery view, so visibility, animation and tint follow the host.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.content.Context
import android.os.Handler
import android.os.Looper
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRuntime
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 状态栏胶囊在 SystemUI 进程内的常驻运行时。 */
object CapsuleBarRuntime {

    private const val TAG = "CapsuleBar runtime"
    private const val PREFS_DEBOUNCE_MS = 80L
    private const val DOUBLE_TAP_WINDOW_MS = 300L

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    var config: CapsuleConfig = CapsuleConfig.DEFAULT
        private set

    val state = CapsuleState()

    private var installed = false
    private var announcedMask = 0
    private var pendingSingleTap: Runnable? = null

    @Volatile
    private var tileBridgeNeeded: Boolean = false

    @Volatile
    private var tilePickerNeeded: Boolean = false

    private val prefsRunnable = Runnable {
        runCatching { onPrefsChangedOnMain() }
            .onFailure { HookHelper.log("$TAG apply preferences failed", it) }
    }

    fun isEnabledFast(): Boolean = enabled

    fun isTileBridgeNeededFast(): Boolean = tileBridgeNeeded

    fun isTilePickerNeededFast(): Boolean = tilePickerNeeded

    // ---------------- lifecycle ----------------

    /** CapsuleBarHook.init() 完成全部 hook 安装后调用。 */
    fun onHookInstalled() {
        installed = true
        runOnMainSync {
            runCatching {
                state.onChanged = { dispatchState() }
                applyConfigLocked(CapsuleConfigReader.readHook())
                HookHelper.log(
                    "$TAG installed enabled=$enabled kg=${config.showOnLockscreen} qs=${config.showOnQsHeader} " +
                        "sessions=${CapsuleHostManager.sessionsSnapshot().size}"
                )
            }.onFailure { HookHelper.log("$TAG initial apply failed", it) }
        }
    }

    /** HookPrefs 变更回调（可能不在主线程），防抖后合并应用。 */
    fun onPreferencesChanged() {
        if (!installed) return
        mainHandler.removeCallbacks(prefsRunnable)
        mainHandler.postDelayed(prefsRunnable, PREFS_DEBOUNCE_MS)
    }

    private fun onPrefsChangedOnMain() {
        applyConfigLocked(CapsuleConfigReader.readHook())
    }

    private fun applyConfigLocked(newConfig: CapsuleConfig) {
        cancelPendingSingleTap()
        enabled = newConfig.enabled
        config = newConfig
        tileBridgeNeeded = newConfig.needsTileBridge
        tilePickerNeeded = newConfig.needsTilePicker
        if (!newConfig.enabled) {
            CapsuleHostManager.sessionsSnapshot().forEach { session ->
                runCatching { session.deactivate() }
                    .onFailure { HookHelper.log("$TAG deactivate ${session.location} failed", it) }
            }
            refreshPluginSessionsLocked()
            CapsuleSlotIconManager.restoreAll()
            CapsuleShadeGlide.onStateChanged()
            unbindState()
            CapsuleTileBridge.clearRecords()
            refreshActiveMask()
            return
        }
        if (!tileBridgeNeeded) {
            CapsuleTileBridge.clearTileRecords()
            CapsuleTileBridge.unregisterTileReceiver()
        } else if (!tilePickerNeeded) {
            CapsuleTileBridge.unregisterTileReceiver()
        }
        state.setDualCellBattery(newConfig.dualCellBattery)
        ensureStateBound()
        state.onChanged = { dispatchState() }
        for (session in CapsuleHostManager.sessionsSnapshot()) {
            applySessionLocked(session)
        }
        refreshPluginSessionsLocked()
        CapsuleSlotIconManager.syncAll(config)
        resyncActiveNativeSlotsLocked()
        CapsuleShadeGlide.onStateChanged()
        refreshActiveMask()
    }

    private fun refreshPluginSessionsLocked() {
        for (session in CapsuleHostManager.pluginSessionsSnapshot()) {
            runCatching { session.updateConfig(config, state) }
                .onFailure { HookHelper.log("$TAG plugin header apply config failed", it) }
        }
    }

    /** 插件胶囊卸载时可能恢复其容器内的原生子视图，需要让仍生效的原生会话重新折叠槽位。 */
    private fun resyncActiveNativeSlotsLocked() {
        if (!enabled) return
        for (session in CapsuleHostManager.sessionsSnapshot()) {
            if (!session.isTakeoverActive()) continue
            runCatching {
                session.applyState(state)
                CapsuleSlotIconManager.syncContainer(session.iconContainer, config)
            }.onFailure { HookHelper.log("$TAG native slot resync failed", it) }
        }
    }

    private fun applySessionLocked(session: CapsuleHostSession) {
        session.updateConfig(config)
        if (!isSceneEnabled(session.location)) {
            if (session.isTakeoverActive()) session.deactivate()
            return
        }
        if (!session.isTakeoverActive()) {
            if (!session.activate(config, state)) {
                HookHelper.log("$TAG ${session.location} session not activated (structure mismatch?)")
                return
            }
        }
        session.applyState(state)
        session.requestLayout()
    }

    /** 由 CapsuleHostManager 在原生宿主完成 inflate / attach 后调用。 */
    fun onSessionAttached(session: CapsuleHostSession) {
        runOnMain {
            if (enabled) {
                ensureStateBound()
                applySessionLocked(session)
                refreshPluginSessionsLocked()
                resyncActiveNativeSlotsLocked()
            }
            CapsuleShadeGlide.onStateChanged()
            refreshActiveMask()
        }
    }

    fun onSessionDetached(session: CapsuleHostSession) {
        runOnMain {
            refreshPluginSessionsLocked()
            CapsuleSlotIconManager.syncAll(config)
            CapsuleShadeGlide.onHostDetached()
            refreshActiveMask()
        }
    }

    fun onPluginHeaderAttached(session: CapsulePluginHeaderSession) {
        runOnMain {
            if (enabled) {
                ensureStateBound()
                state.onChanged = { dispatchState() }
                runCatching { session.updateConfig(config, state) }
                    .onFailure { HookHelper.log("$TAG plugin header attach apply failed", it) }
                CapsuleSlotIconManager.syncAll(config)
            } else {
                runCatching { session.updateConfig(config, state) }
                    .onFailure { HookHelper.log("$TAG plugin header idle unmount failed", it) }
            }
            refreshActiveMask()
        }
    }

    fun onPluginHeadersChanged() {
        runOnMain {
            refreshPluginSessionsLocked()
            refreshActiveMask()
        }
    }

    private fun isSceneEnabled(location: CapsuleLocation): Boolean = when (location) {
        CapsuleLocation.HOME -> true
        CapsuleLocation.KEYGUARD -> config.showOnLockscreen
        CapsuleLocation.QS, CapsuleLocation.QS_FAKE -> config.showOnQsHeader
    }

    // ---------------- state / gestures ----------------

    private fun dispatchState() {
        if (!enabled) return
        CapsuleHostManager.sessionsSnapshot().forEach { session ->
            if (session.isTakeoverActive()) session.applyState(state)
        }
        CapsuleHostManager.pluginSessionsSnapshot().forEach { session ->
            if (session.isMounted()) session.applyState(state)
        }
    }

    /** 单击与双击手势分发：配置双击时延迟 [DOUBLE_TAP_WINDOW_MS] 判断第二次点击。 */
    fun handleTap(context: Context?) {
        val cfg = config
        if (!cfg.hasDoubleTapAction) {
            cancelPendingSingleTap()
            runCapsuleAction(context, cfg.tapAction, cfg.tapTileSpec, cfg.tapTileLabel, cfg.toastEnabled, "tap")
            return
        }
        val pending = pendingSingleTap
        if (pending != null) {
            mainHandler.removeCallbacks(pending)
            pendingSingleTap = null
            runCapsuleAction(
                context,
                cfg.doubleTapAction,
                cfg.doubleTapTileSpec,
                cfg.doubleTapTileLabel,
                cfg.toastEnabled,
                "double tap",
            )
            return
        }
        val single = Runnable {
            pendingSingleTap = null
            val latest = config
            runCapsuleAction(
                context,
                latest.tapAction,
                latest.tapTileSpec,
                latest.tapTileLabel,
                latest.toastEnabled,
                "tap",
            )
        }
        pendingSingleTap = single
        mainHandler.postDelayed(single, DOUBLE_TAP_WINDOW_MS)
    }

    fun handleLongPress(context: Context?): Boolean {
        cancelPendingSingleTap()
        val cfg = config
        if (!cfg.hasLongPressAction) return false
        runCapsuleAction(
            context,
            cfg.longPressAction,
            cfg.longPressTileSpec,
            cfg.longPressTileLabel,
            cfg.toastEnabled,
            "long press",
        )
        return true
    }

    private fun cancelPendingSingleTap() {
        pendingSingleTap?.let { mainHandler.removeCallbacks(it) }
        pendingSingleTap = null
    }

    private fun runCapsuleAction(
        context: Context?,
        action: String,
        tileSpec: String,
        tileLabel: String,
        showToast: Boolean,
        kind: String,
    ) {
        if (action == CapsuleBarKeys.ACTION_NONE) return
        runCatching {
            CapsuleGestureExecutor.execute(
                context,
                action,
                tileSpec.ifBlank { tileLabel },
                showToast,
            )
        }.onFailure { HookHelper.log("$TAG $kind action failed", it) }
    }

    // ---------------- internals ----------------

    private fun ensureStateBound() {
        val context = CapsuleHostManager.sessionsSnapshot().firstOrNull()?.host?.context
            ?: CapsuleHostManager.pluginSessionsSnapshot().firstOrNull()?.target?.context
            ?: return
        runCatching { CapsuleTileBridge.ensureTileReceiver(context) }
            .onFailure { HookHelper.log("$TAG tile receiver ensure failed", it) }
        runCatching { state.bind(context) }
            .onFailure { HookHelper.log("$TAG state bind failed", it) }
    }

    private fun unbindState() {
        state.onChanged = null
        runCatching { state.unbind() }
            .onFailure { HookHelper.log("$TAG state unbind failed", it) }
    }

    private fun activeMask(): Int {
        var mask = 0
        for (session in CapsuleHostManager.sessionsSnapshot()) {
            if (!session.isTakeoverActive()) continue
            mask = mask or when (session.location) {
                CapsuleLocation.HOME -> 1
                CapsuleLocation.KEYGUARD -> 2
                CapsuleLocation.QS -> 4
                CapsuleLocation.QS_FAKE -> 8
            }
        }
        return mask
    }

    private fun refreshActiveMask() {
        val newMask = activeMask()
        if (newMask == announcedMask) return
        announcedMask = newMask
        notifyStatusBarRuntime()
    }

    private fun notifyStatusBarRuntime() {
        val runtimeEnabled = runCatching {
            HookPrefs.getBoolean(StatusBarIconKeys.ENABLED, false)
        }.getOrDefault(false)
        if (!runtimeEnabled) return
        runCatching { StatusBarIconRuntime.onPreferencesChanged() }
            .onFailure { HookHelper.log("$TAG notify status bar runtime failed", it) }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching(block).onFailure { HookHelper.log("$TAG main task failed", it) }
        } else {
            mainHandler.post {
                runCatching(block).onFailure { HookHelper.log("$TAG main task failed", it) }
            }
        }
    }

    private fun runOnMainSync(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching(block).onFailure { HookHelper.log("$TAG main task failed", it) }
        } else {
            mainHandler.post {
                runCatching(block).onFailure { HookHelper.log("$TAG main task failed", it) }
            }
        }
    }
}
