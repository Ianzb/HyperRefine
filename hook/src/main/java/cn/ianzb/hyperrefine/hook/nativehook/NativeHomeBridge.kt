package cn.ianzb.hyperrefine.hook.nativehook

import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 桌面原生补丁的 JNI 桥。
 *
 * 原生库必须已经由 [NativeHookHelper] 载入；仅在桌面主进程调用有效。
 * 返回值对应原生库的 `HOME_STATUS_*`：明确区分已生效、等待 `libapp.so`、
 * 版本未适配、补丁失败等状态，不再用布尔值误报成功。
 */
object NativeHomeBridge {

    /** Java 侧兜底状态：原生库未加载或 JNI 调用异常。 */
    const val STATUS_BRIDGE_UNAVAILABLE = -1
    const val STATUS_NOT_PROCESS = 0
    const val STATUS_APPLIED = 1
    const val STATUS_WAITING_MODULE = 2
    const val STATUS_UNSUPPORTED = 3
    const val STATUS_PATCH_FAILED = 4
    const val STATUS_DISABLED = 5

    @JvmStatic
    private external fun nativeSetHideWorldCirculate(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetHideWorldCirculateStatus(): Int

    @JvmStatic
    private external fun nativeSetShowDrawerTitlesInNoWord(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShowDrawerTitlesInNoWordStatus(): Int

    @JvmStatic
    private external fun nativeSetHideReportText(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetHideReportTextStatus(): Int

    @JvmStatic
    private external fun nativeSetShareApp(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShareAppStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutMenuSoftGlass(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutMenuSoftGlassStatus(): Int

    @JvmStatic
    private external fun nativeSetUnlockTabletDockApps(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetUnlockTabletDockAppsStatus(): Int

    @JvmStatic
    private external fun nativeSetUnlockTabletDockRecents(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetUnlockTabletDockRecentsStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutHideAppDetails(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutHideAppDetailsStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutHideUninstall(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutHideUninstallStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutHideSmallWindow(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutHideSmallWindowStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutHideSplitScreen(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutHideSplitScreenStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutHideIconSize(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutHideIconSizeStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutHideEdit(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutHideEditStatus(): Int

    @JvmStatic
    private external fun nativeSetShortcutHideDelete(enabled: Boolean): Int

    @JvmStatic
    private external fun nativeGetShortcutHideDeleteStatus(): Int

    @JvmStatic
    fun setHideWorldCirculate(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetHideWorldCirculate(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetHideWorldCirculate failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getHideWorldCirculateStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetHideWorldCirculateStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetHideWorldCirculateStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShowDrawerTitlesInNoWord(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShowDrawerTitlesInNoWord(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShowDrawerTitlesInNoWord failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShowDrawerTitlesInNoWordStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShowDrawerTitlesInNoWordStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShowDrawerTitlesInNoWordStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setHideReportText(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetHideReportText(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetHideReportText failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getHideReportTextStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetHideReportTextStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetHideReportTextStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShareApp(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShareApp(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShareApp failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShareAppStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShareAppStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShareAppStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutMenuSoftGlass(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutMenuSoftGlass(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutMenuSoftGlass failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutMenuSoftGlassStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutMenuSoftGlassStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutMenuSoftGlassStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setUnlockTabletDockApps(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetUnlockTabletDockApps(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetUnlockTabletDockApps failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getUnlockTabletDockAppsStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetUnlockTabletDockAppsStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetUnlockTabletDockAppsStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setUnlockTabletDockRecents(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetUnlockTabletDockRecents(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetUnlockTabletDockRecents failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getUnlockTabletDockRecentsStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetUnlockTabletDockRecentsStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetUnlockTabletDockRecentsStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutHideAppDetails(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutHideAppDetails(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutHideAppDetails failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutHideAppDetailsStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutHideAppDetailsStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutHideAppDetailsStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutHideUninstall(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutHideUninstall(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutHideUninstall failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutHideUninstallStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutHideUninstallStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutHideUninstallStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutHideSmallWindow(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutHideSmallWindow(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutHideSmallWindow failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutHideSmallWindowStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutHideSmallWindowStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutHideSmallWindowStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutHideSplitScreen(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutHideSplitScreen(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutHideSplitScreen failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutHideSplitScreenStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutHideSplitScreenStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutHideSplitScreenStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutHideIconSize(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutHideIconSize(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutHideIconSize failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutHideIconSizeStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutHideIconSizeStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutHideIconSizeStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutHideEdit(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutHideEdit(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutHideEdit failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutHideEditStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutHideEditStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutHideEditStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun setShortcutHideDelete(enabled: Boolean): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) {
            HookHelper.log("NativeHomeBridge: nativehook not loaded")
            return STATUS_BRIDGE_UNAVAILABLE
        }
        return runCatching { nativeSetShortcutHideDelete(enabled) }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeSetShortcutHideDelete failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun getShortcutHideDeleteStatus(): Int {
        if (!NativeHookHelper.isLoaded("nativehook")) return STATUS_BRIDGE_UNAVAILABLE
        return runCatching { nativeGetShortcutHideDeleteStatus() }.getOrElse { t ->
            HookHelper.log("NativeHomeBridge: nativeGetShortcutHideDeleteStatus failed", t)
            STATUS_BRIDGE_UNAVAILABLE
        }
    }

    @JvmStatic
    fun statusName(status: Int): String = when (status) {
        STATUS_BRIDGE_UNAVAILABLE -> "BRIDGE_UNAVAILABLE"
        STATUS_NOT_PROCESS -> "NOT_HOME_PROCESS"
        STATUS_APPLIED -> "APPLIED"
        STATUS_WAITING_MODULE -> "WAITING_LIBAPP"
        STATUS_UNSUPPORTED -> "UNSUPPORTED_HOME_BUILD"
        STATUS_PATCH_FAILED -> "PATCH_FAILED"
        STATUS_DISABLED -> "DISABLED"
        else -> "UNKNOWN($status)"
    }
}
