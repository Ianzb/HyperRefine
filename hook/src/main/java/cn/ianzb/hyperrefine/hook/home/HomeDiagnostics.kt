package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.nativehook.NativeHomeBridge
import cn.ianzb.hyperrefine.hook.nativehook.NativeHookHelper
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.io.File

internal data class HomeFeatureDiagnostic(
    val name: String,
    val key: String,
    val pref: Boolean,
    val status: Int,
    val statusName: String,
)

internal object HomeDiagnosticFormatter {
    const val MAX_LENGTH = 2400

    fun format(
        version: String,
        pid: Int,
        nativeLoaded: Boolean,
        module: String,
        features: List<HomeFeatureDiagnostic>,
    ): String {
        val head = "version=${sanitize(version)} pid=$pid native_loaded=${if (nativeLoaded) 1 else 0} module=${sanitize(module)}"
        val body = features.joinToString(" ") { feature ->
            "feature=${sanitize(feature.name)} key=${sanitize(feature.key)} pref=${if (feature.pref) 1 else 0} status=${feature.status}(${sanitize(feature.statusName)})"
        }
        return bound(if (body.isEmpty()) head else "$head $body")
    }

    private fun sanitize(value: String): String = value
        .map { ch -> if (ch == '\n' || ch == '\r' || ch == '\t' || ch == '\u0000') ' ' else ch }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(160)

    private fun bound(text: String): String =
        if (text.length <= MAX_LENGTH) text else text.take(MAX_LENGTH - 3) + "..."
}

/**
 * 桌面进程启动与开关切换时的诊断快照。
 *
 * 记录目标版本、进程号、模块文件指纹、全部十四项开关偏好与原生真实状态，配合原生库写入的
 * 固定路径诊断文件，可在桌面异常退出后核对当时是否启用了原生补丁及补丁布局。
 */
internal object HomeDiagnostics {

    @Volatile
    private var version: String = "unknown"

    fun logPackageReady(target: PackageTarget) {
        version = "${target.appVersionName} (${target.appVersionCode})"
        logSnapshot("package-ready")
    }

    fun logSnapshot(trigger: String) {
        val features = listOf(
            feature(
                "world_circulate",
                HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE,
                NativeHomeBridge::getHideWorldCirculateStatus,
            ),
            feature(
                "drawer_titles",
                HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD,
                NativeHomeBridge::getShowDrawerTitlesInNoWordStatus,
            ),
            feature(
                "hide_report",
                HomeKeys.HIDE_REPORT_TEXT,
                NativeHomeBridge::getHideReportTextStatus,
            ),
            feature(
                "share_app",
                HomeKeys.LONG_PRESS_SHARE_APP,
                NativeHomeBridge::getShareAppStatus,
            ),
            feature(
                "hide_app_details",
                HomeKeys.SHORTCUT_HIDE_APP_DETAILS,
                NativeHomeBridge::getShortcutHideAppDetailsStatus,
            ),
            feature(
                "hide_uninstall",
                HomeKeys.SHORTCUT_HIDE_UNINSTALL,
                NativeHomeBridge::getShortcutHideUninstallStatus,
            ),
            feature(
                "hide_small_window",
                HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW,
                NativeHomeBridge::getShortcutHideSmallWindowStatus,
            ),
            feature(
                "hide_split_screen",
                HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN,
                NativeHomeBridge::getShortcutHideSplitScreenStatus,
            ),
            feature(
                "hide_icon_size",
                HomeKeys.SHORTCUT_HIDE_ICON_SIZE,
                NativeHomeBridge::getShortcutHideIconSizeStatus,
            ),
            feature(
                "hide_edit",
                HomeKeys.SHORTCUT_HIDE_EDIT,
                NativeHomeBridge::getShortcutHideEditStatus,
            ),
            feature(
                "hide_delete",
                HomeKeys.SHORTCUT_HIDE_DELETE,
                NativeHomeBridge::getShortcutHideDeleteStatus,
            ),
            feature(
                "shortcut_glass",
                HomeKeys.SHORTCUT_MENU_SOFT_GLASS,
                NativeHomeBridge::getShortcutMenuSoftGlassStatus,
            ),
            feature(
                "dock_fixed_apps",
                HomeKeys.TABLET_DOCK_UNLOCK_APPS,
                NativeHomeBridge::getUnlockTabletDockAppsStatus,
            ),
            feature(
                "dock_recent_apps",
                HomeKeys.TABLET_DOCK_UNLOCK_RECENTS,
                NativeHomeBridge::getUnlockTabletDockRecentsStatus,
            ),
        )
        val line = HomeDiagnosticFormatter.format(
            version = version,
            pid = android.os.Process.myPid(),
            nativeLoaded = NativeHookHelper.isLoaded("nativehook"),
            module = moduleFingerprint(),
            features = features,
        )
        HookHelper.log("HomeDiagnostics: trigger=${cleanTrigger(trigger)} $line")
    }

    private fun feature(name: String, key: String, statusGetter: () -> Int): HomeFeatureDiagnostic {
        val pref = runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(false)
        val status = runCatching(statusGetter).getOrDefault(NativeHomeBridge.STATUS_BRIDGE_UNAVAILABLE)
        return HomeFeatureDiagnostic(name, key, pref, status, NativeHomeBridge.statusName(status))
    }

    private fun cleanTrigger(trigger: String): String = trigger
        .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        .take(32)
        .ifEmpty { "unknown" }

    private fun moduleFingerprint(): String = runCatching {
        val location = HomeLoad::class.java.protectionDomain?.codeSource?.location
            ?: return@runCatching "unknown"
        val file = if (location.protocol == "file") File(location.toURI()) else File(location.path)
        "${file.name}:${file.length()}:${file.lastModified()}"
    }.getOrDefault("unknown")
}
