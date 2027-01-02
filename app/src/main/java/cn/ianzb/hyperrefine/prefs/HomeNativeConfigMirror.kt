package cn.ianzb.hyperrefine.prefs

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import cn.ianzb.hyperrefine.hook.device.DeviceContext
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.home.HomeFeaturePolicy
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.xposed.RootCommandPolicy
import io.github.libxposed.service.XposedService
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.concurrent.Executors

/**
 * 串行配置同步的请求合并与异常收尾：异常不会卡住 `syncRunning`，异常期间排队的
 * 新请求会继续被处理而不是丢失。
 */
internal class MirrorSyncCoordinator {

    private val lock = Any()
    private var running = false
    private var requestedGeneration = 0L

    /** 递增请求代次；仅当没有 drain 运行时返回 true，由调用方负责调度。 */
    fun request(): Boolean = synchronized(lock) {
        requestedGeneration++
        if (running) {
            false
        } else {
            running = true
            true
        }
    }

    fun onScheduleFailed() {
        synchronized(lock) { running = false }
    }

    fun <T> drain(
        readValue: () -> T,
        sync: (T) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        try {
            while (true) {
                val generation = synchronized(lock) { requestedGeneration }
                try {
                    sync(readValue())
                } catch (t: Throwable) {
                    onError(t)
                }
                val finished = synchronized(lock) {
                    if (requestedGeneration == generation) {
                        running = false
                        true
                    } else {
                        false
                    }
                }
                if (finished) return
            }
        } catch (t: Throwable) {
            synchronized(lock) { running = false }
            throw t
        }
    }
}

/**
 * 设备保护配置副本的完整性复核策略：内容变化或首次同步立即写入；内容未变时仅在低频
 * 间隔到期后重新执行幂等 Shell 内容比较，避免每次同步都启动 root 进程。
 */
internal object DeviceProtectedSyncPolicy {
    const val INTEGRITY_CHECK_INTERVAL_MS = 30 * 60 * 1000L

    fun shouldVerify(
        lastContent: String?,
        content: String,
        lastVerifiedAtMs: Long,
        nowMs: Long,
    ): Boolean {
        if (lastContent != content) return true
        if (lastVerifiedAtMs <= 0L) return true
        val elapsed = if (nowMs > lastVerifiedAtMs) nowMs - lastVerifiedAtMs else 0L
        return elapsed >= INTEGRITY_CHECK_INTERVAL_MS
    }
}

/**
 * 本地外部媒体副本的同步与低频完整性检查策略：内容变化或文件缺失立即写入；
 * 内容未变时仅在低频间隔到期后读盘比对，避免每次同步都读取文件，同时能自动修复被清空或损坏的副本。
 */
internal object LocalMirrorSyncPolicy {
    const val INTEGRITY_CHECK_INTERVAL_MS = 30 * 60 * 1000L

    sealed class Action {
        data object Skip : Action()
        data object MarkVerified : Action()
        data object Write : Action()
    }

    fun resolveDirectory(provider: () -> Array<File>?): File? = try {
        provider()?.firstOrNull()
    } catch (_: Throwable) {
        null
    }

    fun decide(
        lastContent: String?,
        content: String,
        lastVerifiedAtMs: Long,
        nowMs: Long,
        fileExists: Boolean,
        readContent: () -> String?,
    ): Action {
        if (lastContent != content || !fileExists) return Action.Write
        if (lastVerifiedAtMs > 0L) {
            val elapsed = if (nowMs > lastVerifiedAtMs) nowMs - lastVerifiedAtMs else 0L
            if (elapsed < INTEGRITY_CHECK_INTERVAL_MS) return Action.Skip
        }
        val actual = try {
            readContent()
        } catch (_: Throwable) {
            null
        }
        return if (actual == content) Action.MarkVerified else Action.Write
    }
}

/** 每个同步通道独立隔离异常，避免某一通道失败阻断后续远程与设备保护副本同步。 */
internal fun runIsolatedSyncChannels(
    channels: List<Pair<String, () -> Unit>>,
    onError: (String, Throwable) -> Unit,
) {
    for ((name, action) in channels) {
        try {
            action()
        } catch (t: Throwable) {
            onError(name, t)
        }
    }
}

/**
 * 把纯原生桌面进程无法通过 Java 偏好读取的开关镜像到原生可读文件。
 *
 * 纯原生桌面（无 classes.dex）只会加载 `libnativehook.so`，不会运行 Java Xposed 入口。
 * 原生库默认关闭，只在配置文件中读到 `home_hide_recents_world_circulate=1`、
 * `home_show_drawer_titles_in_no_word=1` 或 `home_title_hide_report_text=1` 时才启用对应补丁；
 * 任何缺文件/非法值都按关闭处理。
 *
 * 桌面是 directBootAware 进程，可能在首次解锁前就启动，此时外部媒体存储不可读。
 * 因此额外通过 Root 把同一配置原子写入 `/data/user_de/0/com.miui.home/files/`（设备保护
 * 存储，解锁前即可读），并保留外部媒体目录与 LSPosed 远程文件作为降级通道。
 */
object HomeNativeConfigMirror {

    const val FILE_NAME = "hyperrefine-native.conf"
    internal const val DEVICE_PROTECTED_CONFIG_PATH =
        "/data/user_de/0/com.miui.home/files/$FILE_NAME"
    private const val TAG = "HyperRefineNativeConfig"
    private const val KEY = HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE
    private const val KEY_DRAWER = HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD
    private const val KEY_REPORT = HomeKeys.HIDE_REPORT_TEXT
    private const val KEY_SHARE_APP = HomeKeys.LONG_PRESS_SHARE_APP
    private const val KEY_SHORTCUT_GLASS = HomeKeys.SHORTCUT_MENU_SOFT_GLASS
    private const val KEY_DOCK_APPS = HomeKeys.TABLET_DOCK_UNLOCK_APPS
    private const val KEY_DOCK_RECENTS = HomeKeys.TABLET_DOCK_UNLOCK_RECENTS
    private const val KEY_HIDE_APP_DETAILS = HomeKeys.SHORTCUT_HIDE_APP_DETAILS
    private const val KEY_HIDE_UNINSTALL = HomeKeys.SHORTCUT_HIDE_UNINSTALL
    private const val KEY_HIDE_SMALL_WINDOW = HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW
    private const val KEY_HIDE_SPLIT_SCREEN = HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN
    private const val KEY_HIDE_ICON_SIZE = HomeKeys.SHORTCUT_HIDE_ICON_SIZE
    private const val KEY_HIDE_EDIT = HomeKeys.SHORTCUT_HIDE_EDIT
    private const val KEY_HIDE_DELETE = HomeKeys.SHORTCUT_HIDE_DELETE
    private const val KEY_DEVICE_TYPE = DeviceContext.KEY_DEVICE_TYPE
    private const val VERSION_PREFS_NAME = "hyperrefine_native_config"
    private const val VERSION_PREFS_KEY = "updated_at"
    private const val VERSION_ENABLED_KEY = "enabled"
    private const val VERSION_DRAWER_TITLES_KEY = "drawer_titles"
    private const val VERSION_REPORT_KEY = "hide_report"
    private const val VERSION_SHARE_APP_KEY = "share_app"
    private const val VERSION_SHORTCUT_GLASS_KEY = "shortcut_glass"
    private const val VERSION_DOCK_APPS_KEY = "dock_fixed_apps"
    private const val VERSION_DOCK_RECENTS_KEY = "dock_recent_apps"
    private const val VERSION_HIDE_APP_DETAILS_KEY = "hide_app_details"
    private const val VERSION_HIDE_UNINSTALL_KEY = "hide_uninstall"
    private const val VERSION_HIDE_SMALL_WINDOW_KEY = "hide_small_window"
    private const val VERSION_HIDE_SPLIT_SCREEN_KEY = "hide_split_screen"
    private const val VERSION_HIDE_ICON_SIZE_KEY = "hide_icon_size"
    private const val VERSION_HIDE_EDIT_KEY = "hide_edit"
    private const val VERSION_HIDE_DELETE_KEY = "hide_delete"
    private const val MAX_EXISTING_CONFIG_BYTES = 4096

    internal data class MirrorTarget(
        val enabled: Boolean,
        val drawerTitles: Boolean,
        val hideReport: Boolean = false,
        val shareApp: Boolean = false,
        val shortcutGlass: Boolean = false,
        val dockFixedApps: Boolean = false,
        val dockRecentApps: Boolean = false,
        val hideAppDetails: Boolean = false,
        val hideUninstall: Boolean = false,
        val hideSmallWindow: Boolean = false,
        val hideSplitScreen: Boolean = false,
        val hideIconSize: Boolean = false,
        val hideEdit: Boolean = false,
        val hideDelete: Boolean = false,
    )

    internal data class MirrorVersion(
        val updatedAt: Long,
        val enabled: Boolean,
        val drawerTitles: Boolean = false,
        val hideReport: Boolean = false,
        val shareApp: Boolean = false,
        val shortcutGlass: Boolean = false,
        val dockFixedApps: Boolean = false,
        val dockRecentApps: Boolean = false,
        val hideAppDetails: Boolean = false,
        val hideUninstall: Boolean = false,
        val hideSmallWindow: Boolean = false,
        val hideSplitScreen: Boolean = false,
        val hideIconSize: Boolean = false,
        val hideEdit: Boolean = false,
        val hideDelete: Boolean = false,
    )

    internal data class MirrorSyncPlan(
        val updatedAt: Long,
        val enabled: Boolean,
        val drawerTitles: Boolean,
        val hideReport: Boolean = false,
        val content: String,
        val reusedVersion: Boolean,
        val persistVersion: Boolean,
        val localWriteNeeded: Boolean,
        val shareApp: Boolean = false,
        val shortcutGlass: Boolean = false,
        val dockFixedApps: Boolean = false,
        val dockRecentApps: Boolean = false,
        val hideAppDetails: Boolean = false,
        val hideUninstall: Boolean = false,
        val hideSmallWindow: Boolean = false,
        val hideSplitScreen: Boolean = false,
        val hideIconSize: Boolean = false,
        val hideEdit: Boolean = false,
        val hideDelete: Boolean = false,
    )

    /**
     * 区分逻辑上最新的配置版本与实际成功持久化的版本：
     * 版本 `commit` 失败时保留旧持久化状态，后续相同配置仍会重新生成 `persistVersion=true` 并重试；
     * 当前逻辑版本始终计入版本下限，即使持久化与本地写盘同时失败、时钟回拨，后续版本也不会回退。
     */
    internal class MirrorVersionState(
        persistedVersion: MirrorVersion?,
        persistedUpdatedAt: Long,
    ) {
        private var persistedVersion: MirrorVersion? = persistedVersion
        private var persistedUpdatedAt: Long = persistedUpdatedAt.coerceAtLeast(0L)
        private var currentVersion: MirrorVersion? = null

        fun plan(
            desiredEnabled: Boolean,
            nowMs: Long,
            existingLocalContent: String?,
            desiredDrawerTitles: Boolean = false,
            desiredHideReport: Boolean = false,
            desiredShareApp: Boolean = false,
            desiredShortcutGlass: Boolean = false,
            desiredDockFixedApps: Boolean = false,
            desiredDockRecentApps: Boolean = false,
            desiredHideAppDetails: Boolean = false,
            desiredHideUninstall: Boolean = false,
            desiredHideSmallWindow: Boolean = false,
            desiredHideSplitScreen: Boolean = false,
            desiredHideIconSize: Boolean = false,
            desiredHideEdit: Boolean = false,
            desiredHideDelete: Boolean = false,
        ): MirrorSyncPlan {
            val floor = maxOf(persistedUpdatedAt, currentVersion?.updatedAt ?: 0L)
            val plan = HomeNativeConfigMirror.planSync(
                desiredEnabled = desiredEnabled,
                nowMs = nowMs,
                persisted = persistedVersion,
                existingLocalContent = existingLocalContent,
                storedUpdatedAt = floor,
                desiredDrawerTitles = desiredDrawerTitles,
                desiredHideReport = desiredHideReport,
                desiredShareApp = desiredShareApp,
                desiredShortcutGlass = desiredShortcutGlass,
                desiredDockFixedApps = desiredDockFixedApps,
                desiredDockRecentApps = desiredDockRecentApps,
                desiredHideAppDetails = desiredHideAppDetails,
                desiredHideUninstall = desiredHideUninstall,
                desiredHideSmallWindow = desiredHideSmallWindow,
                desiredHideSplitScreen = desiredHideSplitScreen,
                desiredHideIconSize = desiredHideIconSize,
                desiredHideEdit = desiredHideEdit,
                desiredHideDelete = desiredHideDelete,
            )
            currentVersion = MirrorVersion(
                plan.updatedAt,
                plan.enabled,
                plan.drawerTitles,
                plan.hideReport,
                plan.shareApp,
                plan.shortcutGlass,
                plan.dockFixedApps,
                plan.dockRecentApps,
                plan.hideAppDetails,
                plan.hideUninstall,
                plan.hideSmallWindow,
                plan.hideSplitScreen,
                plan.hideIconSize,
                plan.hideEdit,
                plan.hideDelete,
            )
            return plan
        }

        fun markPersisted(plan: MirrorSyncPlan, committed: Boolean) {
            if (!committed) return
            persistedVersion = MirrorVersion(
                plan.updatedAt,
                plan.enabled,
                plan.drawerTitles,
                plan.hideReport,
                plan.shareApp,
                plan.shortcutGlass,
                plan.dockFixedApps,
                plan.dockRecentApps,
                plan.hideAppDetails,
                plan.hideUninstall,
                plan.hideSmallWindow,
                plan.hideSplitScreen,
                plan.hideIconSize,
                plan.hideEdit,
                plan.hideDelete,
            )
            persistedUpdatedAt = plan.updatedAt
        }
    }

    private data class StoredVersion(val version: MirrorVersion?, val updatedAt: Long)

    private val lock = Any()
    private val syncExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HyperRefineConfigSync").apply { isDaemon = true }
    }
    private val deviceExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HyperRefineHomeConfig").apply { isDaemon = true }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var service: XposedService? = null

    private var lastLocalContent: String? = null
    private var lastLocalVerifiedAtMs: Long = 0L
    private var lastRemoteContent: String? = null
    private var lastDeviceContent: String? = null
    private var lastDeviceVerifiedAtMs: Long = 0L
    private var deviceSyncPending = false
    private var latestVersion: Long = 0L
    private val coordinator = MirrorSyncCoordinator()
    private val monotonicOriginNs = System.nanoTime()

    // 仅在单线程 syncExecutor 上访问。
    private var workerInitialized = false
    private var versionState = MirrorVersionState(null, 0L)

    fun init(context: Context) {
        appContext = context.applicationContext
        Log.i(
            TAG,
            "init keys=$KEY,$KEY_DRAWER,$KEY_REPORT,$KEY_SHARE_APP,$KEY_SHORTCUT_GLASS," +
                "$KEY_DOCK_APPS,$KEY_DOCK_RECENTS,$KEY_HIDE_APP_DETAILS,$KEY_HIDE_UNINSTALL," +
                "$KEY_HIDE_SMALL_WINDOW,$KEY_HIDE_SPLIT_SCREEN,$KEY_HIDE_ICON_SIZE," +
                "$KEY_HIDE_EDIT,$KEY_HIDE_DELETE",
        )
        requestSync()
    }

    fun onServiceBound(service: XposedService) {
        this.service = service
        synchronized(lock) { lastRemoteContent = null }
        Log.i(TAG, "xposed service bound; remote config channel active file=$FILE_NAME")
        requestSync()
    }

    fun onServiceDied() {
        service = null
        synchronized(lock) { lastRemoteContent = null }
        Log.w(TAG, "xposed service died; remote config channel unavailable until rebound")
    }

    /** 偏好变更后调用；重活全部投递到后台单线程串行执行。 */
    fun onPrefsChanged(storageKey: String? = null) {
        // 仅批量同步或桌面开关 / 设备形态变更时访问文件，避免滑块拖动触发外部存储查询。
        if (storageKey != null &&
            storageKey != PrefsStore.key(KEY) &&
            storageKey != PrefsStore.key(KEY_DRAWER) &&
            storageKey != PrefsStore.key(KEY_REPORT) &&
            storageKey != PrefsStore.key(KEY_SHARE_APP) &&
            storageKey != PrefsStore.key(KEY_SHORTCUT_GLASS) &&
            storageKey != PrefsStore.key(KEY_DOCK_APPS) &&
            storageKey != PrefsStore.key(KEY_DOCK_RECENTS) &&
            storageKey != PrefsStore.key(KEY_HIDE_APP_DETAILS) &&
            storageKey != PrefsStore.key(KEY_HIDE_UNINSTALL) &&
            storageKey != PrefsStore.key(KEY_HIDE_SMALL_WINDOW) &&
            storageKey != PrefsStore.key(KEY_HIDE_SPLIT_SCREEN) &&
            storageKey != PrefsStore.key(KEY_HIDE_ICON_SIZE) &&
            storageKey != PrefsStore.key(KEY_HIDE_EDIT) &&
            storageKey != PrefsStore.key(KEY_HIDE_DELETE) &&
            storageKey != PrefsStore.key(KEY_DEVICE_TYPE)
        ) {
            return
        }
        requestSync()
    }

    private fun requestSync() {
        if (!coordinator.request()) return
        try {
            syncExecutor.execute { drainSyncRequests() }
        } catch (t: Throwable) {
            coordinator.onScheduleFailed()
            Log.w(TAG, "config sync schedule failed", t)
        }
    }

    private fun currentDeviceType(): DeviceType {
        val override = runCatching {
            PrefsStore.getString(KEY_DEVICE_TYPE, DeviceType.OVERRIDE_AUTO)
        }.getOrNull()
        return DeviceType.fromKey(override) ?: DeviceContext.detected.type
    }

    internal fun resolveDesiredTarget(
        enabled: Boolean,
        drawerTitles: Boolean,
        hideReport: Boolean,
        shareApp: Boolean,
        shortcutGlass: Boolean,
        dockFixedAppsPref: Boolean,
        dockRecentAppsPref: Boolean,
        device: DeviceType,
        hideAppDetails: Boolean = false,
        hideUninstall: Boolean = false,
        hideSmallWindow: Boolean = false,
        hideSplitScreen: Boolean = false,
        hideIconSize: Boolean = false,
        hideEdit: Boolean = false,
        hideDelete: Boolean = false,
    ): MirrorTarget = MirrorTarget(
        enabled = enabled,
        drawerTitles = drawerTitles,
        hideReport = hideReport,
        shareApp = shareApp,
        shortcutGlass = shortcutGlass,
        dockFixedApps = HomeFeaturePolicy.isEffectiveEnabled(
            KEY_DOCK_APPS,
            dockFixedAppsPref,
            device,
        ),
        dockRecentApps = HomeFeaturePolicy.isEffectiveEnabled(
            KEY_DOCK_RECENTS,
            dockRecentAppsPref,
            device,
        ),
        hideAppDetails = hideAppDetails,
        hideUninstall = hideUninstall,
        hideSmallWindow = hideSmallWindow,
        hideSplitScreen = hideSplitScreen,
        hideIconSize = hideIconSize,
        hideEdit = hideEdit,
        hideDelete = hideDelete,
    )

    private fun drainSyncRequests() {
        coordinator.drain(
            readValue = {
                resolveDesiredTarget(
                    enabled = PrefsStore.getBoolean(KEY, false),
                    drawerTitles = PrefsStore.getBoolean(KEY_DRAWER, false),
                    hideReport = PrefsStore.getBoolean(KEY_REPORT, false),
                    shareApp = PrefsStore.getBoolean(KEY_SHARE_APP, false),
                    shortcutGlass = PrefsStore.getBoolean(KEY_SHORTCUT_GLASS, false),
                    dockFixedAppsPref = PrefsStore.getBoolean(KEY_DOCK_APPS, false),
                    dockRecentAppsPref = PrefsStore.getBoolean(KEY_DOCK_RECENTS, false),
                    device = currentDeviceType(),
                    hideAppDetails = PrefsStore.getBoolean(KEY_HIDE_APP_DETAILS, false),
                    hideUninstall = PrefsStore.getBoolean(KEY_HIDE_UNINSTALL, false),
                    hideSmallWindow = PrefsStore.getBoolean(KEY_HIDE_SMALL_WINDOW, false),
                    hideSplitScreen = PrefsStore.getBoolean(KEY_HIDE_SPLIT_SCREEN, false),
                    hideIconSize = PrefsStore.getBoolean(KEY_HIDE_ICON_SIZE, false),
                    hideEdit = PrefsStore.getBoolean(KEY_HIDE_EDIT, false),
                    hideDelete = PrefsStore.getBoolean(KEY_HIDE_DELETE, false),
                )
            },
            sync = { target -> syncToAllCopies(target) },
            onError = { t -> Log.w(TAG, "config sync failed", t) },
        )
    }

    private fun syncToAllCopies(target: MirrorTarget) {
        val now = System.currentTimeMillis()
        val plan = if (!workerInitialized) {
            workerInitialized = true
            val existing = readExistingLocalContent()
            val stored = readPersistedVersion()
            versionState = MirrorVersionState(stored.version, stored.updatedAt)
            versionState.plan(
                target.enabled,
                now,
                existing,
                target.drawerTitles,
                target.hideReport,
                target.shareApp,
                target.shortcutGlass,
                target.dockFixedApps,
                target.dockRecentApps,
                target.hideAppDetails,
                target.hideUninstall,
                target.hideSmallWindow,
                target.hideSplitScreen,
                target.hideIconSize,
                target.hideEdit,
                target.hideDelete,
            )
        } else {
            val existingLocal = synchronized(lock) { lastLocalContent }
            versionState.plan(
                target.enabled,
                now,
                existingLocal,
                target.drawerTitles,
                target.hideReport,
                target.shareApp,
                target.shortcutGlass,
                target.dockFixedApps,
                target.dockRecentApps,
                target.hideAppDetails,
                target.hideUninstall,
                target.hideSmallWindow,
                target.hideSplitScreen,
                target.hideIconSize,
                target.hideEdit,
                target.hideDelete,
            )
        }
        synchronized(lock) {
            if (plan.updatedAt > latestVersion) latestVersion = plan.updatedAt
            if (!plan.localWriteNeeded) lastLocalContent = plan.content
        }
        runIsolatedSyncChannels(
            channels = listOf(
                "version" to {
                    if (plan.persistVersion) {
                        val committed = persistVersion(plan)
                        versionState.markPersisted(plan, committed)
                    }
                },
                "local" to { syncLocal(plan.content, target) },
                "remote" to { syncRemote(plan.content, target) },
                "device-protected" to { syncDeviceProtected(plan.content, target, plan.updatedAt) },
            ),
            onError = { channel, t -> Log.w(TAG, "config sync channel=$channel failed", t) },
        )
    }

    internal fun render(
        enabled: Boolean,
        updatedAt: Long = System.currentTimeMillis(),
        drawerTitles: Boolean = false,
        hideReport: Boolean = false,
        shareApp: Boolean = false,
        shortcutGlass: Boolean = false,
        dockFixedApps: Boolean = false,
        dockRecentApps: Boolean = false,
        hideAppDetails: Boolean = false,
        hideUninstall: Boolean = false,
        hideSmallWindow: Boolean = false,
        hideSplitScreen: Boolean = false,
        hideIconSize: Boolean = false,
        hideEdit: Boolean = false,
        hideDelete: Boolean = false,
    ): String =
        "# HyperRefine native config (auto-generated)\n" +
            "version=1\n" +
            "updated_at=$updatedAt\n" +
            "$KEY=${if (enabled) "1" else "0"}\n" +
            "$KEY_DRAWER=${if (drawerTitles) "1" else "0"}\n" +
            "$KEY_REPORT=${if (hideReport) "1" else "0"}\n" +
            "$KEY_SHARE_APP=${if (shareApp) "1" else "0"}\n" +
            "$KEY_SHORTCUT_GLASS=${if (shortcutGlass) "1" else "0"}\n" +
            "$KEY_DOCK_APPS=${if (dockFixedApps) "1" else "0"}\n" +
            "$KEY_DOCK_RECENTS=${if (dockRecentApps) "1" else "0"}\n" +
            "$KEY_HIDE_APP_DETAILS=${if (hideAppDetails) "1" else "0"}\n" +
            "$KEY_HIDE_UNINSTALL=${if (hideUninstall) "1" else "0"}\n" +
            "$KEY_HIDE_SMALL_WINDOW=${if (hideSmallWindow) "1" else "0"}\n" +
            "$KEY_HIDE_SPLIT_SCREEN=${if (hideSplitScreen) "1" else "0"}\n" +
            "$KEY_HIDE_ICON_SIZE=${if (hideIconSize) "1" else "0"}\n" +
            "$KEY_HIDE_EDIT=${if (hideEdit) "1" else "0"}\n" +
            "$KEY_HIDE_DELETE=${if (hideDelete) "1" else "0"}\n"

    internal fun parseUpdatedAt(content: String?): Long {
        if (content.isNullOrEmpty()) return 0L
        var found: Long? = null
        for (raw in content.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val separator = line.indexOf('=')
            if (separator <= 0) continue
            if (line.substring(0, separator).trim() != "updated_at") continue
            if (found != null) return 0L
            val value = line.substring(separator + 1).trim().toLongOrNull() ?: return 0L
            if (value < 0L) return 0L
            found = value
        }
        return found ?: 0L
    }

    internal fun parseExistingVersion(content: String?): MirrorVersion? {
        if (content.isNullOrEmpty()) return null
        var updatedAt: Long? = null
        var enabled: Boolean? = null
        var drawerTitles: Boolean? = null
        var hideReport: Boolean? = null
        var shareApp: Boolean? = null
        var shortcutGlass: Boolean? = null
        var dockFixedApps: Boolean? = null
        var dockRecentApps: Boolean? = null
        var hideAppDetails: Boolean? = null
        var hideUninstall: Boolean? = null
        var hideSmallWindow: Boolean? = null
        var hideSplitScreen: Boolean? = null
        var hideIconSize: Boolean? = null
        var hideEdit: Boolean? = null
        var hideDelete: Boolean? = null
        for (raw in content.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val separator = line.indexOf('=')
            if (separator <= 0) continue
            val key = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            when (key) {
                "updated_at" -> {
                    if (updatedAt != null) return null
                    val parsed = value.toLongOrNull() ?: return null
                    if (parsed <= 0L) return null
                    updatedAt = parsed
                }
                KEY -> {
                    if (enabled != null) return null
                    enabled = parseConfigBool(value) ?: return null
                }
                KEY_DRAWER -> {
                    if (drawerTitles != null) return null
                    drawerTitles = parseConfigBool(value) ?: return null
                }
                KEY_REPORT -> {
                    if (hideReport != null) return null
                    hideReport = parseConfigBool(value) ?: return null
                }
                KEY_SHARE_APP -> {
                    if (shareApp != null) return null
                    shareApp = parseConfigBool(value) ?: return null
                }
                KEY_SHORTCUT_GLASS -> {
                    if (shortcutGlass != null) return null
                    shortcutGlass = parseConfigBool(value) ?: return null
                }
                KEY_DOCK_APPS -> {
                    if (dockFixedApps != null) return null
                    dockFixedApps = parseConfigBool(value) ?: return null
                }
                KEY_DOCK_RECENTS -> {
                    if (dockRecentApps != null) return null
                    dockRecentApps = parseConfigBool(value) ?: return null
                }
                KEY_HIDE_APP_DETAILS -> {
                    if (hideAppDetails != null) return null
                    hideAppDetails = parseConfigBool(value) ?: return null
                }
                KEY_HIDE_UNINSTALL -> {
                    if (hideUninstall != null) return null
                    hideUninstall = parseConfigBool(value) ?: return null
                }
                KEY_HIDE_SMALL_WINDOW -> {
                    if (hideSmallWindow != null) return null
                    hideSmallWindow = parseConfigBool(value) ?: return null
                }
                KEY_HIDE_SPLIT_SCREEN -> {
                    if (hideSplitScreen != null) return null
                    hideSplitScreen = parseConfigBool(value) ?: return null
                }
                KEY_HIDE_ICON_SIZE -> {
                    if (hideIconSize != null) return null
                    hideIconSize = parseConfigBool(value) ?: return null
                }
                KEY_HIDE_EDIT -> {
                    if (hideEdit != null) return null
                    hideEdit = parseConfigBool(value) ?: return null
                }
                KEY_HIDE_DELETE -> {
                    if (hideDelete != null) return null
                    hideDelete = parseConfigBool(value) ?: return null
                }
            }
        }
        val at = updatedAt ?: return null
        if (enabled == null && drawerTitles == null && hideReport == null &&
            shareApp == null && shortcutGlass == null &&
            dockFixedApps == null && dockRecentApps == null &&
            hideAppDetails == null && hideUninstall == null &&
            hideSmallWindow == null && hideSplitScreen == null &&
            hideIconSize == null && hideEdit == null && hideDelete == null
        ) {
            return null
        }
        return MirrorVersion(
            at,
            enabled ?: false,
            drawerTitles ?: false,
            hideReport ?: false,
            shareApp ?: false,
            shortcutGlass ?: false,
            dockFixedApps ?: false,
            dockRecentApps ?: false,
            hideAppDetails ?: false,
            hideUninstall ?: false,
            hideSmallWindow ?: false,
            hideSplitScreen ?: false,
            hideIconSize ?: false,
            hideEdit ?: false,
            hideDelete ?: false,
        )
    }

    private fun parseConfigBool(value: String): Boolean? = when (value.lowercase()) {
        "1", "true", "on" -> true
        "0", "false", "off" -> false
        else -> null
    }

    internal fun seedUpdatedAt(storedPrefs: Long, existingLocalContent: String?): Long =
        maxOf(storedPrefs.coerceAtLeast(0L), parseUpdatedAt(existingLocalContent))

    internal fun nextUpdatedAt(previous: Long, now: Long): Long {
        val base = previous.coerceAtLeast(0L)
        val incremented = if (base == Long.MAX_VALUE) Long.MAX_VALUE else base + 1
        return maxOf(now.coerceAtLeast(0L), incremented)
    }

    private fun MirrorVersion.matchesFlags(
        enabled: Boolean,
        drawerTitles: Boolean,
        hideReport: Boolean,
        shareApp: Boolean,
        shortcutGlass: Boolean,
        dockFixedApps: Boolean,
        dockRecentApps: Boolean,
        hideAppDetails: Boolean,
        hideUninstall: Boolean,
        hideSmallWindow: Boolean,
        hideSplitScreen: Boolean,
        hideIconSize: Boolean,
        hideEdit: Boolean,
        hideDelete: Boolean,
    ): Boolean =
        this.enabled == enabled &&
            this.drawerTitles == drawerTitles &&
            this.hideReport == hideReport &&
            this.shareApp == shareApp &&
            this.shortcutGlass == shortcutGlass &&
            this.dockFixedApps == dockFixedApps &&
            this.dockRecentApps == dockRecentApps &&
            this.hideAppDetails == hideAppDetails &&
            this.hideUninstall == hideUninstall &&
            this.hideSmallWindow == hideSmallWindow &&
            this.hideSplitScreen == hideSplitScreen &&
            this.hideIconSize == hideIconSize &&
            this.hideEdit == hideEdit &&
            this.hideDelete == hideDelete

    private fun sameFeatureFlags(a: MirrorVersion, b: MirrorVersion): Boolean =
        a.matchesFlags(
            b.enabled,
            b.drawerTitles,
            b.hideReport,
            b.shareApp,
            b.shortcutGlass,
            b.dockFixedApps,
            b.dockRecentApps,
            b.hideAppDetails,
            b.hideUninstall,
            b.hideSmallWindow,
            b.hideSplitScreen,
            b.hideIconSize,
            b.hideEdit,
            b.hideDelete,
        )

    internal fun planSync(
        desiredEnabled: Boolean,
        nowMs: Long,
        persisted: MirrorVersion?,
        existingLocalContent: String?,
        storedUpdatedAt: Long = persisted?.updatedAt ?: 0L,
        desiredDrawerTitles: Boolean = false,
        desiredHideReport: Boolean = false,
        desiredShareApp: Boolean = false,
        desiredShortcutGlass: Boolean = false,
        desiredDockFixedApps: Boolean = false,
        desiredDockRecentApps: Boolean = false,
        desiredHideAppDetails: Boolean = false,
        desiredHideUninstall: Boolean = false,
        desiredHideSmallWindow: Boolean = false,
        desiredHideSplitScreen: Boolean = false,
        desiredHideIconSize: Boolean = false,
        desiredHideEdit: Boolean = false,
        desiredHideDelete: Boolean = false,
    ): MirrorSyncPlan {
        val existing = parseExistingVersion(existingLocalContent)
        val storedFloor = maxOf(
            storedUpdatedAt.coerceAtLeast(0L),
            persisted?.updatedAt ?: 0L,
        )
        val floor = maxOf(storedFloor, existing?.updatedAt ?: 0L)
        val existingMatchesDesired = existing != null &&
            existing.matchesFlags(
                desiredEnabled,
                desiredDrawerTitles,
                desiredHideReport,
                desiredShareApp,
                desiredShortcutGlass,
                desiredDockFixedApps,
                desiredDockRecentApps,
                desiredHideAppDetails,
                desiredHideUninstall,
                desiredHideSmallWindow,
                desiredHideSplitScreen,
                desiredHideIconSize,
                desiredHideEdit,
                desiredHideDelete,
            )
        val persistedMatchesDesired = persisted != null &&
            persisted.matchesFlags(
                desiredEnabled,
                desiredDrawerTitles,
                desiredHideReport,
                desiredShareApp,
                desiredShortcutGlass,
                desiredDockFixedApps,
                desiredDockRecentApps,
                desiredHideAppDetails,
                desiredHideUninstall,
                desiredHideSmallWindow,
                desiredHideSplitScreen,
                desiredHideIconSize,
                desiredHideEdit,
                desiredHideDelete,
            )
        val persistedReusable = persisted != null &&
            persisted.updatedAt > 0L &&
            persisted.updatedAt >= storedFloor &&
            persistedMatchesDesired &&
            when {
                existing == null -> true
                existingMatchesDesired -> persisted.updatedAt >= existing.updatedAt
                else -> persisted.updatedAt > existing.updatedAt
            }
        val existingReusable = existing != null &&
            existing.updatedAt > 0L &&
            existing.updatedAt >= storedFloor &&
            existingMatchesDesired &&
            (persisted == null ||
                existing.updatedAt > persisted.updatedAt ||
                (existing.updatedAt == persisted.updatedAt && persisted.updatedAt > 0L &&
                    sameFeatureFlags(persisted, existing)))
        val reusedVersion = when {
            existingReusable -> existing.updatedAt
            persistedReusable -> persisted.updatedAt
            else -> null
        }
        val updatedAt = reusedVersion ?: nextUpdatedAt(floor, nowMs)
        val content = render(
            desiredEnabled,
            updatedAt,
            desiredDrawerTitles,
            desiredHideReport,
            desiredShareApp,
            desiredShortcutGlass,
            desiredDockFixedApps,
            desiredDockRecentApps,
            desiredHideAppDetails,
            desiredHideUninstall,
            desiredHideSmallWindow,
            desiredHideSplitScreen,
            desiredHideIconSize,
            desiredHideEdit,
            desiredHideDelete,
        )
        return MirrorSyncPlan(
            updatedAt = updatedAt,
            enabled = desiredEnabled,
            drawerTitles = desiredDrawerTitles,
            hideReport = desiredHideReport,
            content = content,
            reusedVersion = reusedVersion != null,
            persistVersion = persisted != MirrorVersion(
                updatedAt,
                desiredEnabled,
                desiredDrawerTitles,
                desiredHideReport,
                desiredShareApp,
                desiredShortcutGlass,
                desiredDockFixedApps,
                desiredDockRecentApps,
                desiredHideAppDetails,
                desiredHideUninstall,
                desiredHideSmallWindow,
                desiredHideSplitScreen,
                desiredHideIconSize,
                desiredHideEdit,
                desiredHideDelete,
            ),
            localWriteNeeded = existingLocalContent != content,
            shareApp = desiredShareApp,
            shortcutGlass = desiredShortcutGlass,
            dockFixedApps = desiredDockFixedApps,
            dockRecentApps = desiredDockRecentApps,
            hideAppDetails = desiredHideAppDetails,
            hideUninstall = desiredHideUninstall,
            hideSmallWindow = desiredHideSmallWindow,
            hideSplitScreen = desiredHideSplitScreen,
            hideIconSize = desiredHideIconSize,
            hideEdit = desiredHideEdit,
            hideDelete = desiredHideDelete,
        )
    }

    private fun readPersistedVersion(): StoredVersion {
        val context = appContext ?: return StoredVersion(null, 0L)
        return runCatching {
            val prefs = context.getSharedPreferences(VERSION_PREFS_NAME, Context.MODE_PRIVATE)
            val updatedAt = prefs.getLong(VERSION_PREFS_KEY, 0L).coerceAtLeast(0L)
            val version = if (updatedAt > 0L && prefs.contains(VERSION_ENABLED_KEY)) {
                MirrorVersion(
                    updatedAt,
                    prefs.getBoolean(VERSION_ENABLED_KEY, false),
                    prefs.getBoolean(VERSION_DRAWER_TITLES_KEY, false),
                    prefs.getBoolean(VERSION_REPORT_KEY, false),
                    prefs.getBoolean(VERSION_SHARE_APP_KEY, false),
                    prefs.getBoolean(VERSION_SHORTCUT_GLASS_KEY, false),
                    prefs.getBoolean(VERSION_DOCK_APPS_KEY, false),
                    prefs.getBoolean(VERSION_DOCK_RECENTS_KEY, false),
                    prefs.getBoolean(VERSION_HIDE_APP_DETAILS_KEY, false),
                    prefs.getBoolean(VERSION_HIDE_UNINSTALL_KEY, false),
                    prefs.getBoolean(VERSION_HIDE_SMALL_WINDOW_KEY, false),
                    prefs.getBoolean(VERSION_HIDE_SPLIT_SCREEN_KEY, false),
                    prefs.getBoolean(VERSION_HIDE_ICON_SIZE_KEY, false),
                    prefs.getBoolean(VERSION_HIDE_EDIT_KEY, false),
                    prefs.getBoolean(VERSION_HIDE_DELETE_KEY, false),
                )
            } else {
                null
            }
            StoredVersion(version, updatedAt)
        }.getOrDefault(StoredVersion(null, 0L))
    }

    private fun persistVersion(plan: MirrorSyncPlan): Boolean {
        val context = appContext ?: return false
        return try {
            val committed = context.getSharedPreferences(VERSION_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(VERSION_PREFS_KEY, plan.updatedAt)
                .putBoolean(VERSION_ENABLED_KEY, plan.enabled)
                .putBoolean(VERSION_DRAWER_TITLES_KEY, plan.drawerTitles)
                .putBoolean(VERSION_REPORT_KEY, plan.hideReport)
                .putBoolean(VERSION_SHARE_APP_KEY, plan.shareApp)
                .putBoolean(VERSION_SHORTCUT_GLASS_KEY, plan.shortcutGlass)
                .putBoolean(VERSION_DOCK_APPS_KEY, plan.dockFixedApps)
                .putBoolean(VERSION_DOCK_RECENTS_KEY, plan.dockRecentApps)
                .putBoolean(VERSION_HIDE_APP_DETAILS_KEY, plan.hideAppDetails)
                .putBoolean(VERSION_HIDE_UNINSTALL_KEY, plan.hideUninstall)
                .putBoolean(VERSION_HIDE_SMALL_WINDOW_KEY, plan.hideSmallWindow)
                .putBoolean(VERSION_HIDE_SPLIT_SCREEN_KEY, plan.hideSplitScreen)
                .putBoolean(VERSION_HIDE_ICON_SIZE_KEY, plan.hideIconSize)
                .putBoolean(VERSION_HIDE_EDIT_KEY, plan.hideEdit)
                .putBoolean(VERSION_HIDE_DELETE_KEY, plan.hideDelete)
                .commit()
            if (!committed) Log.w(TAG, "config version persist not committed")
            committed
        } catch (t: Throwable) {
            Log.w(TAG, "config version persist failed", t)
            false
        }
    }

    private fun readConfigFile(file: File): String? {
        if (!file.isFile || file.length() > MAX_EXISTING_CONFIG_BYTES) return null
        return file.inputStream().use { input ->
            String(input.readNBytes(MAX_EXISTING_CONFIG_BYTES), Charsets.UTF_8)
        }
    }

    private fun readExistingLocalContent(): String? {
        val context = appContext ?: return null
        return runCatching {
            val dir = LocalMirrorSyncPolicy.resolveDirectory { context.getExternalMediaDirs() }
                ?: return@runCatching null
            readConfigFile(File(dir, FILE_NAME))
        }.getOrNull()
    }

    /** 通过 Root 在原生命名空间中原子替换设备保护配置，属主与桌面数据目录一致。 */
    internal fun deviceProtectedCommand(content: String): String {
        val encoded = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))
        val pkg = HomeKeys.TARGET_PACKAGE
        return """
            set -e
            umask 077
            cd /data/user_de/0/$pkg
            owner=${'$'}(stat -c '%u:%g' .)
            if [ ! -d files ]; then
              mkdir files
              chown "${'$'}owner" files
              restorecon files
            fi
            if [ -f "files/$FILE_NAME" ]; then
              existing=${'$'}(base64 < "files/$FILE_NAME" | tr -d '\n')
              if [ "${'$'}existing" = '$encoded' ]; then
                exit 0
              fi
            fi
            tmp=files/.$FILE_NAME.tmp
            rm -f "${'$'}tmp"
            printf '%s' '$encoded' | base64 -d > "${'$'}tmp"
            chown "${'$'}owner" "${'$'}tmp"
            chmod 600 "${'$'}tmp"
            mv -fT "${'$'}tmp" files/$FILE_NAME
            restorecon "files/$FILE_NAME"
        """.trimIndent()
    }

    private fun monotonicNowMs(): Long {
        val elapsedNs = System.nanoTime() - monotonicOriginNs
        return (elapsedNs / 1_000_000L).coerceAtLeast(1L)
    }

    private fun logTargetFlags(target: MirrorTarget): String =
        "enabled=${target.enabled} drawerTitles=${target.drawerTitles} " +
            "hideReport=${target.hideReport} shareApp=${target.shareApp} " +
            "shortcutGlass=${target.shortcutGlass} dockFixedApps=${target.dockFixedApps} " +
            "dockRecentApps=${target.dockRecentApps} hideAppDetails=${target.hideAppDetails} " +
            "hideUninstall=${target.hideUninstall} hideSmallWindow=${target.hideSmallWindow} " +
            "hideSplitScreen=${target.hideSplitScreen} hideIconSize=${target.hideIconSize} " +
            "hideEdit=${target.hideEdit} hideDelete=${target.hideDelete}"

    private fun syncDeviceProtected(
        content: String,
        target: MirrorTarget,
        version: Long,
    ) {
        val now = monotonicNowMs()
        val dispatch = synchronized(lock) {
            val samePending = deviceSyncPending && lastDeviceContent == content
            if (samePending || !DeviceProtectedSyncPolicy.shouldVerify(
                    lastContent = lastDeviceContent,
                    content = content,
                    lastVerifiedAtMs = lastDeviceVerifiedAtMs,
                    nowMs = now,
                )
            ) {
                false
            } else {
                lastDeviceContent = content
                deviceSyncPending = true
                true
            }
        }
        if (!dispatch) return
        try {
            deviceExecutor.execute {
                synchronized(lock) {
                    if (version < latestVersion) {
                        if (lastDeviceContent == content) deviceSyncPending = false
                        return@execute
                    }
                }
                val synced = writeDeviceProtected(content)
                if (synced) {
                    synchronized(lock) {
                        if (lastDeviceContent == content) {
                            deviceSyncPending = false
                            lastDeviceVerifiedAtMs = monotonicNowMs()
                        }
                    }
                    Log.i(
                        TAG,
                        "device-protected config synced ${logTargetFlags(target)} " +
                            "path=$DEVICE_PROTECTED_CONFIG_PATH",
                    )
                } else {
                    Log.w(TAG, "device-protected config sync failed; external media channel remains active")
                    synchronized(lock) {
                        if (lastDeviceContent == content) {
                            deviceSyncPending = false
                            lastDeviceContent = null
                            lastDeviceVerifiedAtMs = 0L
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            synchronized(lock) {
                if (lastDeviceContent == content) {
                    deviceSyncPending = false
                    lastDeviceContent = null
                    lastDeviceVerifiedAtMs = 0L
                }
            }
            Log.w(TAG, "device-protected config schedule failed", t)
        }
    }

    private fun writeDeviceProtected(content: String): Boolean {
        val command = deviceProtectedCommand(content)
        if (runRootCommand(listOf("su", "-M", "-c", command), warnOnFailure = false)) return true
        return runRootCommand(listOf("su", "-c", command), warnOnFailure = true)
    }

    private fun runRootCommand(argv: List<String>, warnOnFailure: Boolean): Boolean {
        val process = try {
            ProcessBuilder(argv).redirectErrorStream(true).start()
        } catch (t: Throwable) {
            if (warnOnFailure) Log.w(TAG, "root config sync unavailable", t)
            return false
        }
        return try {
            when (val result = RootProcessRunner.run(process, RootCommandPolicy.COMMAND_TIMEOUT_MS)) {
                is RootProcessResult.TimedOut -> {
                    if (warnOnFailure) Log.w(TAG, "root config sync timed out")
                    false
                }
                is RootProcessResult.Finished -> {
                    if (result.exitCode != 0) {
                        if (warnOnFailure) {
                            Log.w(
                                TAG,
                                "root config sync exit=${result.exitCode} output=${result.output.take(200)}",
                            )
                        }
                        false
                    } else {
                        true
                    }
                }
            }
        } catch (t: Throwable) {
            if (warnOnFailure) Log.w(TAG, "root config sync failed", t)
            false
        }
    }

    private fun syncLocal(
        content: String,
        target: MirrorTarget,
    ) {
        val context = appContext ?: return
        val dir = LocalMirrorSyncPolicy.resolveDirectory { context.getExternalMediaDirs() }
        if (dir == null) {
            Log.w(TAG, "local config directory unavailable")
            return
        }
        try {
            val file = File(dir, FILE_NAME)
            val snapshot = synchronized(lock) { lastLocalContent to lastLocalVerifiedAtMs }
            val action = LocalMirrorSyncPolicy.decide(
                lastContent = snapshot.first,
                content = content,
                lastVerifiedAtMs = snapshot.second,
                nowMs = monotonicNowMs(),
                fileExists = file.exists(),
                readContent = { readConfigFile(file) },
            )
            when (action) {
                LocalMirrorSyncPolicy.Action.Skip -> return
                LocalMirrorSyncPolicy.Action.MarkVerified -> {
                    val verifiedAt = monotonicNowMs()
                    synchronized(lock) {
                        if (lastLocalContent == content) lastLocalVerifiedAtMs = verifiedAt
                    }
                    return
                }
                LocalMirrorSyncPolicy.Action.Write -> Unit
            }
            if (!dir.exists() && !dir.mkdirs()) {
                Log.w(TAG, "local dir unavailable: ${dir.absolutePath}")
                return
            }
            val tmp = File(dir, "$FILE_NAME.tmp")
            FileOutputStream(tmp).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.flush()
                output.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                tmp.delete()
                Log.w(TAG, "local config atomic replace failed; existing config preserved")
                return
            }
            file.setReadable(true, false)
            val verifiedAt = monotonicNowMs()
            synchronized(lock) {
                lastLocalContent = content
                lastLocalVerifiedAtMs = verifiedAt
            }
            Log.i(TAG, "local config synced ${logTargetFlags(target)} path=${file.absolutePath}")
        } catch (t: Throwable) {
            Log.w(TAG, "local config sync failed", t)
        }
    }

    private fun syncRemote(
        content: String,
        target: MirrorTarget,
    ) {
        val remoteService = service ?: return
        val alreadySynced = synchronized(lock) { lastRemoteContent == content }
        if (alreadySynced) return
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(remoteService.openRemoteFile(FILE_NAME)).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.flush()
            }
            synchronized(lock) {
                if (service === remoteService) lastRemoteContent = content
            }
            Log.i(TAG, "remote config synced ${logTargetFlags(target)} file=$FILE_NAME")
        } catch (t: Throwable) {
            Log.w(TAG, "remote config sync failed (local channel remains active)", t)
        }
    }
}
