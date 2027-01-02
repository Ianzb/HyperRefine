package cn.ianzb.hyperrefine.hook.home

import android.os.Handler
import android.os.Looper
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.device.DeviceContext
import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook
import cn.ianzb.hyperrefine.hook.nativehook.NativeHomeBridge
import cn.ianzb.hyperrefine.hook.nativehook.NativeHookHelper
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.status.HookStatusReporter
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 系统桌面（`com.miui.home`）目标 Load。 */
class HomeLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.processName != TARGET_PACKAGE) return
        HomeWorldCirculateRuntime.onPackageLoaded(target)
        HomeDrawerTitlesRuntime.onPackageLoaded(target)
        HomeHideReportTextRuntime.onPackageLoaded(target)
        HomeShareAppRuntime.onPackageLoaded(target)
        HomeShortcutHideRuntimes.onPackageLoaded(target)
        HomeShortcutGlassRuntime.onPackageLoaded(target)
        HomeTabletDockAppsRuntime.onPackageLoaded(target)
        HomeTabletDockRecentsRuntime.onPackageLoaded(target)
        HomeDiagnostics.logPackageReady(target)
    }

    companion object {
        const val TARGET_PACKAGE = HomeKeys.TARGET_PACKAGE
    }
}

/**
 * 隐藏最近任务妙享中心按钮的运行期控制。
 */
private object HomeWorldCirculateRuntime {
    private val runtime = HomeNativeFeatureRuntime(
        tag = "HomeWorldCirculate",
        hook = HomeWorldCirculateHook(),
        setNative = NativeHomeBridge::setHideWorldCirculate,
    )

    fun onPackageLoaded(target: PackageTarget) = runtime.onPackageLoaded(target)
}

/**
 * 无字模式抽屉显示标题的运行期控制。
 */
private object HomeDrawerTitlesRuntime {
    private val runtime = HomeNativeFeatureRuntime(
        tag = "HomeDrawerTitles",
        hook = HomeDrawerTitlesHook(),
        setNative = NativeHomeBridge::setShowDrawerTitlesInNoWord,
    )

    fun onPackageLoaded(target: PackageTarget) = runtime.onPackageLoaded(target)
}

/**
 * 隐藏卸载对话框举报入口的运行期控制。
 */
private object HomeHideReportTextRuntime {
    private val runtime = HomeNativeFeatureRuntime(
        tag = "HomeHideReportText",
        hook = HomeHideReportTextHook(),
        setNative = NativeHomeBridge::setHideReportText,
    )

    fun onPackageLoaded(target: PackageTarget) = runtime.onPackageLoaded(target)
}

/** 长按菜单显示「分享应用」的运行期控制。 */
private object HomeShareAppRuntime {
    private val runtime = HomeNativeFeatureRuntime(
        tag = "HomeShareApp",
        hook = HomeShareAppHook(),
        setNative = NativeHomeBridge::setShareApp,
    )

    fun onPackageLoaded(target: PackageTarget) = runtime.onPackageLoaded(target)
}

/** 快捷菜单隐藏系统按钮的运行期控制。 */
private object HomeShortcutHideRuntimes {
    private val runtimes = listOf(
        HomeNativeFeatureRuntime(
            tag = "HomeShortcutHideAppDetails",
            hook = HomeShortcutHideHook(
                key = HomeKeys.SHORTCUT_HIDE_APP_DETAILS,
                description = "快捷菜单隐藏应用信息入口",
            ),
            setNative = NativeHomeBridge::setShortcutHideAppDetails,
        ),
        HomeNativeFeatureRuntime(
            tag = "HomeShortcutHideUninstall",
            hook = HomeShortcutHideHook(
                key = HomeKeys.SHORTCUT_HIDE_UNINSTALL,
                description = "快捷菜单隐藏卸载入口",
            ),
            setNative = NativeHomeBridge::setShortcutHideUninstall,
        ),
        HomeNativeFeatureRuntime(
            tag = "HomeShortcutHideSmallWindow",
            hook = HomeShortcutHideHook(
                key = HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW,
                description = "快捷菜单隐藏小窗入口",
            ),
            setNative = NativeHomeBridge::setShortcutHideSmallWindow,
        ),
        HomeNativeFeatureRuntime(
            tag = "HomeShortcutHideSplitScreen",
            hook = HomeShortcutHideHook(
                key = HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN,
                description = "快捷菜单隐藏分屏入口",
            ),
            setNative = NativeHomeBridge::setShortcutHideSplitScreen,
        ),
        HomeNativeFeatureRuntime(
            tag = "HomeShortcutHideIconSize",
            hook = HomeShortcutHideHook(
                key = HomeKeys.SHORTCUT_HIDE_ICON_SIZE,
                description = "快捷菜单隐藏图标大小入口",
            ),
            setNative = NativeHomeBridge::setShortcutHideIconSize,
        ),
        HomeNativeFeatureRuntime(
            tag = "HomeShortcutHideEdit",
            hook = HomeShortcutHideHook(
                key = HomeKeys.SHORTCUT_HIDE_EDIT,
                description = "快捷菜单隐藏编辑入口",
            ),
            setNative = NativeHomeBridge::setShortcutHideEdit,
        ),
        HomeNativeFeatureRuntime(
            tag = "HomeShortcutHideDelete",
            hook = HomeShortcutHideHook(
                key = HomeKeys.SHORTCUT_HIDE_DELETE,
                description = "快捷菜单隐藏删除入口",
            ),
            setNative = NativeHomeBridge::setShortcutHideDelete,
        ),
    )

    fun onPackageLoaded(target: PackageTarget) {
        runtimes.forEach { it.onPackageLoaded(target) }
    }
}

/** 快捷菜单柔光玻璃背景的运行期控制。 */
private object HomeShortcutGlassRuntime {
    private val runtime = HomeNativeFeatureRuntime(
        tag = "HomeShortcutGlass",
        hook = HomeShortcutMenuSoftGlassHook(),
        setNative = NativeHomeBridge::setShortcutMenuSoftGlass,
    )

    fun onPackageLoaded(target: PackageTarget) = runtime.onPackageLoaded(target)
}

/** 平板底栏固定应用数量上限的运行期控制。 */
private object HomeTabletDockAppsRuntime {
    private val runtime = HomeNativeFeatureRuntime(
        tag = "HomeTabletDockApps",
        hook = HomeTabletDockAppsHook(),
        setNative = NativeHomeBridge::setUnlockTabletDockApps,
    )

    fun onPackageLoaded(target: PackageTarget) = runtime.onPackageLoaded(target)
}

/** 平板底栏最近任务应用数量上限的运行期控制。 */
private object HomeTabletDockRecentsRuntime {
    private val runtime = HomeNativeFeatureRuntime(
        tag = "HomeTabletDockRecents",
        hook = HomeTabletDockRecentsHook(),
        setNative = NativeHomeBridge::setUnlockTabletDockRecents,
    )

    fun onPackageLoaded(target: PackageTarget) = runtime.onPackageLoaded(target)
}

/**
 * 桌面原生功能的运行期控制。
 *
 * - 启动时即注册偏好监听：开关从关闭改为开启时载入原生库并补丁，关闭时恢复原始指令。
 * - 只有原生侧确认「签名命中且写入校验通过」才上报已生效；等待 `libapp.so` 时做有界重试，
 *   未适配版本 / 补丁失败 / 超时均明确上报失败并保留诊断日志，不再把「库已加载」当作成功。
 */
private class HomeNativeFeatureRuntime(
    private val tag: String,
    private val hook: BaseNativeHook,
    private val setNative: (Boolean) -> Int,
) {

    private val key: String = hook.key
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val retryRunnable = Runnable { retryTick() }

    private var started = false
    private var sourcePackage = HomeKeys.TARGET_PACKAGE
    private var sourceProcess = HomeKeys.TARGET_PACKAGE
    private var desired = false
    private var deviceAllowed = true
    private var active = false
    private var retryAttempt = 0
    private var lastStatus: Int? = null
    private var lastPublishedInstalled: Boolean? = null

    private fun isDeviceAllowed(): Boolean {
        val scope = hook.deviceScope
        return scope.isNullOrEmpty() || DeviceContext.current.type in scope
    }

    @Synchronized
    fun onPackageLoaded(target: PackageTarget) {
        sourcePackage = target.packageName
        sourceProcess = target.processName
        val version = "${target.appVersionName} (${target.appVersionCode})"
        val enabled = HookPrefs.getBoolean(key, false)
        HookHelper.log("$tag: package ready version=$version pref=$enabled")
        if (!started) {
            started = true
            HookPrefs.registerListener { onPreferencesChanged() }
        }
        desired = enabled
        deviceAllowed = isDeviceAllowed()
        active = desired && deviceAllowed
        if (active) {
            applyEnabled("startup")
        } else if (enabled) {
            HookStatusReporter.markEvaluated(key)
            logBlocked("startup")
            publish(false)
        } else {
            HookHelper.log("$tag: disabled at startup; no patch requested")
        }
    }

    @Synchronized
    private fun onPreferencesChanged() {
        val enabled = HookPrefs.getBoolean(key, false)
        val nextDeviceAllowed = isDeviceAllowed()
        if (enabled == desired && nextDeviceAllowed == deviceAllowed) {
            return
        }
        val wasActive = active
        desired = enabled
        deviceAllowed = nextDeviceAllowed
        active = enabled && deviceAllowed
        if (active && !wasActive) {
            applyEnabled("pref-change")
        } else if (!active) {
            if (wasActive) {
                applyDisabled()
            } else if (enabled) {
                HookStatusReporter.markEvaluated(key)
                logBlocked("pref-change")
                publish(false)
            }
        }
        HomeDiagnostics.logSnapshot("pref-change")
    }

    private fun logBlocked(trigger: String) {
        HookHelper.log("$tag: skipped ($trigger); device type ${DeviceContext.current.type} not allowed")
    }

    @Synchronized
    private fun applyEnabled(trigger: String) {
        cancelRetryLocked()
        retryAttempt = 0
        lastStatus = null
        HookStatusReporter.markEvaluated(key)
        if (!deviceAllowed) {
            active = false
            deviceAllowed = isDeviceAllowed()
            logBlocked("apply")
            publish(false)
            return
        }
        HookHelper.log("$tag: apply requested trigger=$trigger")
        if (!NativeHookHelper.load(hook.spec())) {
            HookHelper.log("$tag: native library failed to load ($trigger)")
            publish(false)
            return
        }
        handleStatus(setNative(true))
    }

    @Synchronized
    private fun applyDisabled() {
        cancelRetryLocked()
        retryAttempt = 0
        lastStatus = null
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("$tag: disabled; native library not loaded, nothing to restore")
            return
        }
        val status = setNative(false)
        HookHelper.log("$tag: disable -> ${NativeHomeBridge.statusName(status)}")
        if (status == NativeHomeBridge.STATUS_PATCH_FAILED) {
            HookHelper.log("$tag: restore failed; patch state kept in native for retry (see AOT logs)")
        }
        publish(false)
    }

    @Synchronized
    private fun retryTick() {
        if (!active) return
        if (!isDeviceAllowed()) {
            active = false
            deviceAllowed = isDeviceAllowed()
            logBlocked("retry")
            publish(false)
            return
        }
        retryAttempt++
        if (retryAttempt % RETRY_PROGRESS_STEP == 0) {
            HookHelper.log(
                "$tag: still waiting for libapp.so (attempt $retryAttempt/$MAX_RETRY_ATTEMPTS)"
            )
        }
        // 重新触发扫描：模块加载回调可能早于开关写入或被框架漏发，这里以真实状态为准。
        handleStatus(setNative(true))
    }

    private fun handleStatus(status: Int) {
        if (!active) {
            if (status == NativeHomeBridge.STATUS_APPLIED) {
                restoreNative()
                HookHelper.log("$tag: preference turned off while patching; restored")
            }
            return
        }
        if (status != lastStatus) {
            HookHelper.log("$tag: status=${NativeHomeBridge.statusName(status)}")
            lastStatus = status
        }
        when (status) {
            NativeHomeBridge.STATUS_APPLIED -> {
                cancelRetryLocked()
                HookHelper.log("$tag: patch applied & verified in libapp.so")
                publish(true)
            }
            NativeHomeBridge.STATUS_WAITING_MODULE -> {
                if (retryAttempt >= MAX_RETRY_ATTEMPTS) {
                    HookHelper.log(
                        "$tag: timeout waiting for libapp.so after $MAX_RETRY_ATTEMPTS attempts; not applied (restart Home to retry)"
                    )
                    restoreNative()
                    publish(false)
                    return
                }
                if (retryAttempt == 0) {
                    HookHelper.log(
                        "$tag: libapp.so not loaded yet; bounded retry started " +
                            "(${MAX_RETRY_ATTEMPTS}x${RETRY_INTERVAL_MS}ms)"
                    )
                }
                scheduleRetryLocked()
            }
            NativeHomeBridge.STATUS_UNSUPPORTED -> terminalFailure(
                "libapp.so has no supported signature for this Home build; skipped safely",
                resetFlag = true,
            )
            NativeHomeBridge.STATUS_PATCH_FAILED -> terminalFailure(
                "native patch/restore failed; see AOT logs above",
                resetFlag = true,
            )
            NativeHomeBridge.STATUS_NOT_PROCESS -> terminalFailure(
                "not running in com.miui.home main process; skipped",
                resetFlag = false,
            )
            NativeHomeBridge.STATUS_BRIDGE_UNAVAILABLE -> terminalFailure(
                "native bridge unavailable",
                resetFlag = false,
            )
            else -> terminalFailure("unexpected native status $status", resetFlag = false)
        }
    }

    private fun restoreNative() {
        setNative(false)
    }

    private fun terminalFailure(reason: String, resetFlag: Boolean) {
        cancelRetryLocked()
        HookHelper.log("$tag: not applied: $reason")
        if (resetFlag) {
            val reset = setNative(false)
            HookHelper.log("$tag: reset native flag -> ${NativeHomeBridge.statusName(reset)}")
        }
        publish(false)
    }

    private fun scheduleRetryLocked() {
        handler.removeCallbacks(retryRunnable)
        handler.postDelayed(retryRunnable, RETRY_INTERVAL_MS)
    }

    private fun cancelRetryLocked() {
        handler.removeCallbacks(retryRunnable)
    }

    private fun publish(installed: Boolean) {
        if (lastPublishedInstalled == installed) return
        lastPublishedInstalled = installed
        HookStatusReporter.publishUpdate(sourcePackage, sourceProcess, key, installed)
    }

    private companion object {
        const val RETRY_INTERVAL_MS = 500L
        const val MAX_RETRY_ATTEMPTS = 60
        const val RETRY_PROGRESS_STEP = 10
    }
}
