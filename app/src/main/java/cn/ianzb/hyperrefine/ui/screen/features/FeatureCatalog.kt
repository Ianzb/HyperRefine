package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aod.AodKeys
import cn.ianzb.hyperrefine.hook.browser.BrowserEnhancementKeys
import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.connect.BluetoothHighestSampleRateHook
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.connect.MirrorKeys
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.incallui.InCallKeys
import cn.ianzb.hyperrefine.hook.milink.MiLinkKeys
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.mishare.MiShareKeys
import cn.ianzb.hyperrefine.hook.miwallpaper.MiWallpaperKeys
import cn.ianzb.hyperrefine.hook.nfc.NfcKeys
import cn.ianzb.hyperrefine.hook.notification.NotificationKeys
import cn.ianzb.hyperrefine.hook.passkey.PasskeyKeys
import cn.ianzb.hyperrefine.hook.passwords.PasswordsKeys
import cn.ianzb.hyperrefine.hook.phone.PhoneKeys
import cn.ianzb.hyperrefine.hook.systemui.CcTileTiltHook
import cn.ianzb.hyperrefine.hook.systemui.SplitScreenKeys
import cn.ianzb.hyperrefine.hook.systemui.VolumeBarKeys
import cn.ianzb.hyperrefine.hook.systemui.VolumeTimerHook
import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.systemui.radius.CcRadiusKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleBarKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistScreenTranslationKeys
import cn.ianzb.hyperrefine.hook.xmsf.XmsfKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

internal enum class CatalogPageKind {
    GENERIC,
    SYSTEM_APPS,
    NETWORK_ICONS,
    ICON_SETTINGS,
    CAPSULE,
    APP_FONT,
    IME,
    PERCENT_CC_VOLUME,
    PERCENT_CC_BRIGHTNESS,
    PERCENT_SIDE_VOLUME,
}

internal data class CatalogSection(
    val titleRes: Int,
    val specs: List<OptionSpec>,
    val componentPackage: String? = null,
    val isRelatedJump: Boolean = false,
)

internal data class CatalogAppRow(
    val pageId: String,
    val titleRes: Int,
    val iconPackage: String,
)

internal data class CatalogAppGroup(
    val titleRes: Int,
    val rows: List<CatalogAppRow>,
)

internal data class CatalogPage(
    val id: String,
    val titleRes: Int,
    val kind: CatalogPageKind = CatalogPageKind.GENERIC,
    val parentId: String? = null,
    val sections: List<CatalogSection> = emptyList(),
    val appGroups: List<CatalogAppGroup> = emptyList(),
    val experimental: Boolean = false,
    val crossDeviceSettingsAction: Boolean = false,
    val appPackages: List<String> = emptyList(),
    val aliases: List<Int> = emptyList(),
)

internal data class CatalogRootGroup(
    val titleRes: Int,
    val entryKeys: List<String>,
)

internal data class CatalogDestination(
    val pageId: String,
    /** 具体功能或依赖跳转的目标键；普通页面导航为 null。 */
    val searchTarget: String? = null,
    val argument: String? = null,
)

internal data class CatalogAppSearchEntry(
    val destination: CatalogDestination,
    val titleRes: Int,
    /** 图标来源，仅用于展示，不参与安装可用性判断。 */
    val iconPackage: String,
    /** 页面功能实际作用域包，用于包名搜索、详情展示与刷新跟踪。 */
    val packageNames: List<String>,
    /** 页面可用性目标包，只来自实际作用域，不包含 iconPackage。 */
    val availabilityPackages: List<String>,
    val aliases: List<Int>,
    val featureCount: Int,
)

/** 动态页面在运行时登记的搜索目标（例如单个状态栏图标设置项）。 */
internal object CatalogRuntimeDestinations {
    private val destinations = mutableMapOf<String, CatalogDestination>()
    private var versionState by mutableIntStateOf(0)

    val version: Int get() = versionState

    fun register(mapping: Map<String, CatalogDestination>) {
        var changed = false
        mapping.forEach { (key, destination) ->
            if (destinations[key] != destination) {
                destinations[key] = destination
                changed = true
            }
        }
        if (changed) versionState++
    }

    fun find(key: String): CatalogDestination? = destinations[key]
}

private const val CATALOG_SB_ICON_DETAIL_ID = "sb_icon_detail"

/**
 * 功能目录唯一数据源：页面归属、标题、搜索路径、系统应用行与目标应用。
 */
internal class FeatureCatalogData(declaration: List<OptionSpec> = featureSpecs()) {
    private val specs: List<OptionSpec> = declaration
    private val specsByKey: Map<String, OptionSpec> = specs.associateBy { it.key }

    private val ccBrightnessArrow = PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)
    private val ccVolumeArrow = PercentLocation.entryKey(PercentLocation.CC_VOLUME)
    private val sideVolumeArrow = PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)

    val rootGroups: List<CatalogRootGroup> = listOf(
        CatalogRootGroup(
            R.string.feature_group_system_ui,
            listOf(
                KEY_STATUS_BAR_ROOT,
                KEY_CONTROL_CENTER,
                KEY_NOTIFICATION_CENTER,
                KEY_VOLUME_SOUND,
                KEY_LOCK_DISPLAY,
                KEY_MULTITASK_HOME,
                KEY_APPEARANCE,
            ),
        ),
        CatalogRootGroup(
            R.string.feature_group_system_features,
            listOf(
                KEY_DISPLAY_SCREEN,
                KEY_WINDOW_MANAGER,
                KEY_SYSTEM_PERFORMANCE,
                KEY_NETWORK_COMMUNICATION,
                KEY_SECURITY_PRIVACY,
                KEY_DEVICE_CONNECT,
            ),
        ),
        CatalogRootGroup(
            R.string.feature_group_apps,
            listOf(
                KEY_APP_ENHANCEMENTS,
                KEY_SYSTEM_APPS,
            ),
        ),
        CatalogRootGroup(
            R.string.feature_group_experimental,
            listOf(KEY_ASSISTANT),
        ),
    )

    private val rootEntryKeys: Set<String> = rootGroups.flatMap { it.entryKeys }.toSet()

    val pages: List<CatalogPage> = buildPages()
    val pagesById: Map<String, CatalogPage> = pages.associateBy { it.id }
    private val pageScopePackagesById: Map<String, List<String>> = pages.associate { page ->
        page.id to pageScopePackages(page.appPackages, page.sections)
    }

    private val ownerByKey: Map<String, CatalogPage> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                section.specs.forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, page)
                }
            }
        }
    }
    private val sectionByKey: Map<String, CatalogSection> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                section.specs.forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, section)
                }
            }
        }
    }

    val searchLabels: Map<String, List<Int>> = buildMap {
        rootGroups.forEach { group ->
            group.entryKeys.forEach { key -> put(key, listOf(group.titleRes)) }
        }
        pages.forEach { page ->
            page.sections.forEach { section ->
                val labels = labelsFor(page.id, section.titleRes)
                section.specs.forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, labels)
                }
            }
        }
        pages.forEach { page ->
            if (specsByKey.containsKey(page.id)) put(page.id, pageTitlePath(page.id))
        }
    }

    val featureCountByPage: Map<String, Int> = pages.associate { page ->
        page.id to page.sections
            .flatMap { it.specs }
            .filter { it.type != OptionType.ARROW }
            .distinctBy { it.key }
            .size
    }

    val appSearchEntries: List<CatalogAppSearchEntry> = buildList {
        val systemApps = pages.firstOrNull { it.id == KEY_SYSTEM_APPS } ?: return@buildList
        for (group in systemApps.appGroups) {
            for (row in group.rows) {
                val page = pagesById[row.pageId] ?: continue
                val scopePackages = pageScopePackagesById[page.id].orEmpty()
                add(
                    CatalogAppSearchEntry(
                        destination = CatalogDestination(page.id),
                        titleRes = row.titleRes,
                        iconPackage = row.iconPackage,
                        packageNames = scopePackages,
                        availabilityPackages = scopePackages,
                        aliases = page.aliases,
                        featureCount = featureCountByPage[page.id] ?: 0,
                    ),
                )
            }
        }
    }

    private val appSearchEntriesByPageId: Map<String, CatalogAppSearchEntry> =
        appSearchEntries.associateBy { it.destination.pageId }

    /** 系统应用页面可用性目标的并集；不包含仅作图标来源的包。 */
    val appAvailabilityPackages: List<String> = appSearchEntries
        .flatMap { it.availabilityPackages }
        .distinct()

    /** 系统应用图标来源包，仅用于列表/搜索的图标加载与刷新。 */
    val appIconPackages: List<String> = realTargetPackages(appSearchEntries.map { it.iconPackage })

    /** 系统应用列表与全局搜索整体刷新需要跟踪的包：可用性目标 + 图标来源。 */
    val appTrackingPackages: List<String> = (appAvailabilityPackages + appIconPackages).distinct()

    /** 单个应用详情页只刷新自身关联的可用性目标与图标包。 */
    fun pageTrackingPackages(pageId: String): List<String> {
        val entry = appSearchEntriesByPageId[pageId] ?: return emptyList()
        return realTargetPackages(entry.availabilityPackages + entry.iconPackage)
    }

    /** 任意页面的可用性目标包：系统应用页取实际作用域，其它页面取分区/叶子实际目标。 */
    fun pageAvailabilityPackages(pageId: String): List<String> =
        appSearchEntry(pageId)?.availabilityPackages ?: pageScopePackagesById[pageId].orEmpty()

    private val networkIconLeaves: Set<String> = setOf(
        StatusBarKeys.WIFI_ACTIVITY,
        StatusBarKeys.HIDE_TYPE,
        StatusBarKeys.DUAL_MODE,
        StatusBarKeys.DUAL_SCALE,
        StatusBarKeys.DUAL_LEFT_GAP,
        StatusBarKeys.DUAL_RIGHT_GAP,
    )

    operator fun get(pageId: String): CatalogPage? = pagesById[pageId]

    fun ownerOf(specKey: String): CatalogPage? = ownerByKey[specKey]

    fun appSearchEntry(pageId: String): CatalogAppSearchEntry? =
        appSearchEntriesByPageId[pageId]

    private val availabilityPackagesByKey: Map<String, List<String>> by lazy {
        specsByKey.keys.associateWith(::resolveAvailabilityPackages)
    }

    /**
     * 配置项安装可用性依赖的包：
     * - 跳转入口（目标页不同于所属页）统一按最终目标页面的可用性目标判断；
     * - 普通配置项按组件分区、自身目标包、所属应用页作用域的顺序取功能实际作用域；
     * - 非应用页叶子项按自身目标包判断，未声明真实目标时不门控。
     */
    fun availabilityPackages(specKey: String): List<String> =
        availabilityPackagesByKey[specKey].orEmpty()

    private fun resolveAvailabilityPackages(specKey: String): List<String> {
        val owner = ownerByKey[specKey] ?: return emptyList()
        val spec = specsByKey[specKey] ?: return emptyList()
        if (spec.type == OptionType.ARROW) {
            val destinationPageId = destinationFor(specKey)?.pageId
            if (destinationPageId != null && destinationPageId != owner.id) {
                return pageAvailabilityPackages(destinationPageId)
            }
        }
        return featureAvailabilityPackages(
            appEntry = appSearchEntriesByPageId[owner.id],
            sectionComponentPackage = sectionByKey[specKey]?.componentPackage,
            specTargetPackages = spec.targetPackages,
        )
    }

    fun childrenOf(pageId: String): List<CatalogPage> = pages.filter { it.parentId == pageId }

    fun isRootEntry(key: String): Boolean = key in rootEntryKeys

    fun rootGroupFor(pageId: String): CatalogRootGroup? {
        val page = pagesById[pageId] ?: return null
        var top = page
        while (true) {
            val parent = top.parentId?.let { pagesById[it] } ?: break
            top = parent
        }
        return rootGroups.firstOrNull { top.id in it.entryKeys }
    }

    /** 页面在导航中的完整标题链：根分组 → 各层页面标题。 */
    fun pageTitlePath(pageId: String): List<Int> {
        val page = pagesById[pageId] ?: return emptyList()
        val root = rootGroupFor(pageId) ?: return emptyList()
        val chain = generateSequence(page) { it.parentId?.let { pagesById[it] } }
            .map { it.titleRes }
            .toList()
            .asReversed()
        return listOf(root.titleRes) + chain
    }

    fun labelsFor(pageId: String, sectionTitleRes: Int = 0): List<Int> {
        val path = pageTitlePath(pageId)
        if (path.isEmpty()) return emptyList()
        return if (sectionTitleRes != 0 && path.size < 4) path + sectionTitleRes else path
    }

    fun destinationFor(key: String): CatalogDestination? {
        if (key == KEY_AOD) return CatalogDestination(KEY_LOCK_DISPLAY, KEY_AOD_FULL)
        val page = pagesById[key]
        if (page != null && page.kind != CatalogPageKind.ICON_SETTINGS) {
            return CatalogDestination(page.id)
        }
        val owner = ownerByKey[key] ?: return null
        if (key in networkIconLeaves) {
            val component = if (key == StatusBarKeys.WIFI_ACTIVITY) {
                StatusBarIconRegistry.WIFI
            } else {
                StatusBarIconRegistry.MOBILE
            }
            return CatalogDestination(CATALOG_SB_ICON_DETAIL_ID, key, component)
        }
        return CatalogDestination(owner.id, key)
    }

    /**
     * 页面刷新动作只包含本页直接叶子配置项的真实目标，不汇总子页面或系统应用行。
     */
    fun restartPackages(pageId: String): List<String> {
        val page = pagesById[pageId] ?: return emptyList()
        if (page.appGroups.isNotEmpty()) return emptyList()
        return realTargetPackages(
            page.sections
                .flatMap { it.specs }
                .filter { it.type != OptionType.ARROW }
                .flatMap { it.targetPackages },
        )
    }

    private fun spec(key: String): OptionSpec =
        specsByKey[key] ?: error("FeatureCatalog missing spec: $key")

    private fun canonical(source: List<OptionSpec>): List<OptionSpec> = source.map { spec(it.key) }

    private fun keySection(
        titleRes: Int,
        vararg keys: String,
        isRelatedJump: Boolean = false,
    ): CatalogSection = CatalogSection(titleRes, keys.map(::spec), isRelatedJump = isRelatedJump)

    private fun componentSection(
        componentPackage: String,
        titleRes: Int,
        vararg keys: String,
    ): CatalogSection = CatalogSection(titleRes, keys.map(::spec), componentPackage)

    private fun specSection(
        titleRes: Int,
        source: List<OptionSpec>,
        componentPackage: String? = null,
    ): CatalogSection = CatalogSection(titleRes, canonical(source), componentPackage)

    private fun appSections(page: AppSpecPage): List<CatalogSection> =
        AppSpecs.sections(page).map { specSection(it.titleRes, it.specs) }

    private fun percentDisplaySection(location: String): CatalogSection =
        keySection(
            R.string.percent_display_section,
            PercentLocation.masterKey(location),
            "${location}_font_size",
            "${location}_font_weight",
            "${location}_follow_icon",
            PercentLocation.positionKey(location),
        )

    private fun buildPages(): List<CatalogPage> = listOf(
        // ---------------- 系统界面 ----------------
        CatalogPage(
            id = KEY_STATUS_BAR_ROOT,
            titleRes = R.string.section_status_bar,
            sections = listOf(
                keySection(R.string.sb_section_icons_layout, KEY_STATUS_BAR, KEY_STATUS_BAR_CAPSULE),
            ),
        ),
        CatalogPage(
            id = KEY_CONTROL_CENTER,
            titleRes = R.string.feature_control_center,
            sections = listOf(
                keySection(
                    R.string.cc_section_tiles,
                    CcTileTiltHook.KEY,
                    CcGlassKeys.CARD_PRESS_LIGHT,
                ),
                keySection(R.string.cc_section_sliders, ccBrightnessArrow, ccVolumeArrow),
                keySection(
                    R.string.section_related_settings,
                    KEY_GLASS,
                    KEY_CC_RADIUS,
                    isRelatedJump = true,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_NOTIFICATION_CENTER,
            titleRes = R.string.notification_center_title,
            sections = listOf(
                keySection(
                    R.string.notification_section_display,
                    NotificationKeys.GROUP_SWIPE_CLIP,
                    NotificationKeys.DISABLE_FOLD,
                    NotificationKeys.REMOVE_LIMIT,
                ),
                keySection(
                    R.string.notification_section_lockscreen,
                    NotificationKeys.KEEP_ON_LOCKSCREEN,
                    NotificationKeys.ALLOW_LOCKSCREEN,
                ),
                keySection(
                    R.string.notification_section_permissions,
                    NotificationKeys.ALLOW_FLOAT,
                    NotificationKeys.ALLOW_EDIT,
                    NotificationKeys.IMPORTANCE,
                ),
                keySection(R.string.notification_section_focus, XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST),
                keySection(R.string.notification_section_barrage, KEY_BARRAGE),
            ),
        ),
        CatalogPage(
            id = KEY_VOLUME_SOUND,
            titleRes = R.string.category_volume_sound,
            sections = listOf(
                keySection(
                    R.string.volume_sound_section_side,
                    sideVolumeArrow,
                    KEY_VOLUME_BAR_LAYOUT,
                    KEY_APP_VOLUME,
                ),
                keySection(R.string.volume_sound_section_silent, VolumeTimerHook.KEY, VolumeTimerHook.MINUTES),
                keySection(R.string.section_audio, BluetoothHighestSampleRateHook.KEY),
                keySection(
                    R.string.section_related_settings,
                    ccVolumeArrow,
                    KEY_CC_RADIUS,
                    isRelatedJump = true,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_LOCK_DISPLAY,
            titleRes = R.string.category_lock_display,
            sections = listOf(
                keySection(R.string.aod_section_behavior, KEY_AOD_FULL),
                keySection(R.string.aod_section_battery_icons, KEY_AOD_BATTERY, KEY_AOD_BOTTOM_ICONS),
                keySection(R.string.aod_section_wallpaper, AodKeys.UNLOCK_AI_WALLPAPER),
            ),
        ),
        CatalogPage(
            id = KEY_MULTITASK_HOME,
            titleRes = R.string.category_multitask_home,
            sections = listOf(
                keySection(0, HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD, HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE),
            ),
        ),
        CatalogPage(
            id = KEY_APPEARANCE,
            titleRes = R.string.section_appearance_root,
            sections = listOf(
                keySection(0, KEY_GLASS, KEY_CC_RADIUS),
            ),
        ),

        // ---------------- 应用 ----------------
        CatalogPage(
            id = KEY_APP_ENHANCEMENTS,
            titleRes = R.string.category_app_enhancements,
            sections = listOf(
                keySection(R.string.section_appearance, KEY_TOP_BAR_BLUR, KEY_APP_FONT),
                keySection(R.string.section_input_voice, KEY_IME, KEY_VOICE_TRIGGER),
                keySection(R.string.app_enhance_section_links, KEY_BROWSER),
            ),
        ),
        CatalogPage(
            id = KEY_DISPLAY_SCREEN,
            titleRes = R.string.display_screen_title,
            sections = appSections(AppSpecPage.PowerKeeperDisplay) + listOf(
                keySection(R.string.display_section_dark_mode, KEY_DARK_MODE_SCHEDULE),
                keySection(R.string.display_section_wallpaper, KEY_WALLPAPER),
            ),
        ),
        CatalogPage(
            id = KEY_SYSTEM_PERFORMANCE,
            titleRes = R.string.feature_system_performance,
            sections = listOf(
                keySection(R.string.sys_section_system, KEY_SYSTEM_UPDATER),
                keySection(R.string.sys_section_perf_background, KEY_BACKUP_POWER, KEY_GAME_PERFORMANCE),
            ),
        ),
        CatalogPage(
            id = KEY_NETWORK_COMMUNICATION,
            titleRes = R.string.feature_network_communication,
            sections = listOf(
                keySection(R.string.net_section_mobile, KEY_FIVE_G, PhoneKeys.NETWORK_MODE_MENU),
                keySection(
                    R.string.net_section_dual_sim,
                    PhoneKeys.SMART_DUAL_SIM,
                    PhoneKeys.VICE_SLOT_VOLTE_DATA,
                ),
                keySection(R.string.section_nfc, NfcKeys.DISABLE_SOUND),
            ),
        ),
        CatalogPage(
            id = KEY_SECURITY_PRIVACY,
            titleRes = R.string.feature_security_privacy,
            sections = listOf(
                keySection(
                    R.string.security_section_auth,
                    KEY_PASSKEY,
                    PasswordsKeys.TOTP_SYNC,
                ),
                keySection(R.string.security_section_installer, KEY_PACKAGE_INSTALLER),
            ),
        ),
        CatalogPage(
            id = KEY_DEVICE_CONNECT,
            titleRes = R.string.device_connect,
            sections = listOf(
                keySection(0, KEY_CROSS_DEVICE, KEY_MIRROR, KEY_DEVICE_CENTER, KEY_CARLINK),
                keySection(R.string.connect_section_share, MiShareKeys.NO_AUTO_TURN_OFF),
            ),
        ),

        // ---------------- 应用 ----------------
        CatalogPage(
            id = KEY_SYSTEM_APPS,
            titleRes = R.string.feature_system_apps,
            kind = CatalogPageKind.SYSTEM_APPS,
            appGroups = systemAppGroups(),
        ),

        // ---------------- 实验性功能 ----------------
        CatalogPage(
            id = KEY_ASSISTANT,
            titleRes = R.string.feature_assistant,
            sections = listOf(
                keySection(
                    R.string.assistant_section_anim,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.MASK_ALPHA_ZERO,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.FORCE_REVERSE_MERGE,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.MASK_BUFFER,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.OPEN_ANIM,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.RETURN_FLIGHT,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.REMOTE_ANIM_PERMISSION,
                ),
                keySection(R.string.assistant_section_glass, cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.TRAVEL_GLASS),
                keySection(
                    R.string.assistant_section_widgets,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantWidgetKeys.UNLOCK_WIDGET_LIMIT,
                ),
            ),
            experimental = true,
        ),

        // ---------------- 系统界面子页 ----------------
        CatalogPage(
            id = KEY_STATUS_BAR,
            titleRes = R.string.sb_icon_title,
            kind = CatalogPageKind.NETWORK_ICONS,
            parentId = KEY_STATUS_BAR_ROOT,
            sections = listOf(keySection(0, StatusBarIconKeys.ENABLED)),
        ),
        CatalogPage(
            id = CATALOG_SB_ICON_DETAIL_ID,
            titleRes = R.string.sb_icon_detail,
            kind = CatalogPageKind.ICON_SETTINGS,
            parentId = KEY_STATUS_BAR,
            sections = listOf(
                keySection(R.string.sb_icon_wifi, StatusBarKeys.WIFI_ACTIVITY),
                keySection(
                    R.string.sb_icon_mobile,
                    StatusBarKeys.HIDE_TYPE,
                    StatusBarKeys.DUAL_MODE,
                    StatusBarKeys.DUAL_SCALE,
                    StatusBarKeys.DUAL_LEFT_GAP,
                    StatusBarKeys.DUAL_RIGHT_GAP,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_STATUS_BAR_CAPSULE,
            titleRes = R.string.capsule_title,
            kind = CatalogPageKind.CAPSULE,
            parentId = KEY_STATUS_BAR_ROOT,
            sections = listOf(
                keySection(R.string.capsule_section_general, CapsuleBarKeys.ENABLED),
                keySection(
                    R.string.capsule_section_appearance,
                    CapsuleBarKeys.STYLE,
                    CapsuleBarKeys.CELL_DISPLAY,
                    CapsuleBarKeys.FILL_ENABLED,
                    CapsuleBarKeys.FILL_COLOR,
                    CapsuleBarKeys.FILL_ALPHA,
                ),
                keySection(
                    R.string.capsule_section_size_position,
                    CapsuleBarKeys.SCALE,
                    CapsuleBarKeys.OFFSET_X,
                    CapsuleBarKeys.OFFSET_Y,
                    CapsuleBarKeys.INNER_GAP,
                    CapsuleBarKeys.LEFT_ICON_OFFSET,
                ),
                keySection(
                    R.string.capsule_section_colors,
                    CapsuleBarKeys.COLOR_MODE,
                    CapsuleBarKeys.CUSTOM_CHARGE_COLOR,
                    CapsuleBarKeys.CUSTOM_LOW_BATT_COLOR,
                    CapsuleBarKeys.LOW_BATT_THRESHOLD,
                    CapsuleBarKeys.CUSTOM_POWER_SAVE_COLOR,
                    CapsuleBarKeys.CUSTOM_VPN_COLOR,
                ),
                keySection(
                    R.string.capsule_section_scene,
                    CapsuleBarKeys.SHOW_LOCKSCREEN,
                    CapsuleBarKeys.SHOW_QS_HEADER,
                ),
                keySection(
                    R.string.capsule_section_gestures,
                    CapsuleBarKeys.TAP_ACTION,
                    CapsuleBarKeys.TAP_TILE_SPEC,
                    CapsuleBarKeys.LONG_PRESS_ACTION,
                    CapsuleBarKeys.LONG_PRESS_TILE_SPEC,
                ),
                keySection(
                    R.string.capsule_section_feedback,
                    CapsuleBarKeys.HAPTIC_ENABLED,
                    CapsuleBarKeys.TOAST_ENABLED,
                ),
            ),
        ),
        CatalogPage(
            id = ccBrightnessArrow,
            titleRes = R.string.appearance_cc_brightness,
            kind = CatalogPageKind.PERCENT_CC_BRIGHTNESS,
            parentId = KEY_CONTROL_CENTER,
            sections = listOf(percentDisplaySection(PercentLocation.CC_BRIGHTNESS)),
        ),
        CatalogPage(
            id = ccVolumeArrow,
            titleRes = R.string.appearance_cc_volume,
            kind = CatalogPageKind.PERCENT_CC_VOLUME,
            parentId = KEY_CONTROL_CENTER,
            sections = listOf(percentDisplaySection(PercentLocation.CC_VOLUME)),
        ),
        CatalogPage(
            id = KEY_GLASS,
            titleRes = R.string.feature_glass,
            parentId = KEY_APPEARANCE,
            sections = listOf(
                keySection(
                    R.string.glass_section_global,
                    CcGlassKeys.MASTER,
                    CcGlassKeys.THEME_MATERIAL,
                ),
                keySection(
                    R.string.glass_section_cc,
                    CcGlassKeys.BRIGHTNESS,
                    CcGlassKeys.NETWORK,
                    CcGlassKeys.MEDIA,
                    CcGlassKeys.CC_VOLUME,
                ),
                keySection(R.string.glass_section_notification, CcGlassKeys.NOTIFICATION_MEDIA),
                keySection(R.string.glass_section_side_volume, CcGlassKeys.SIDE_VOLUME),
                keySection(
                    R.string.glass_section_device_connect,
                    CcGlassKeys.DEVICE_CENTER,
                    CcGlassKeys.DEVICE_CARD,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_CC_RADIUS,
            titleRes = R.string.cc_radius_title,
            parentId = KEY_APPEARANCE,
            sections = listOf(
                keySection(
                    R.string.corner_section_unified,
                    CcRadiusKeys.MASTER,
                    CcRadiusKeys.COMPONENT,
                    CcRadiusKeys.BACKGROUND,
                ),
                keySection(
                    R.string.corner_section_control_center,
                    CcRadiusKeys.valueKey(CcRadiusKeys.HORIZONTAL_TILE),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SMALL_TILE),
                    CcRadiusKeys.valueKey(CcRadiusKeys.MEDIA),
                    CcRadiusKeys.valueKey(CcRadiusKeys.MEDIA_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SLIDER_L1),
                    CcRadiusKeys.valueKey(CcRadiusKeys.BRIGHTNESS_L2),
                    CcRadiusKeys.valueKey(CcRadiusKeys.BRIGHTNESS_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.CC_VOLUME_L2),
                    CcRadiusKeys.valueKey(CcRadiusKeys.CC_VOLUME_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.DETAIL_BG),
                ),
                keySection(
                    R.string.corner_section_volume_panel,
                    CcRadiusKeys.valueKey(CcRadiusKeys.SIDE_VOLUME_L1),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SIDE_VOLUME_L2),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SIDE_VOLUME_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.RINGER),
                    CcRadiusKeys.valueKey(CcRadiusKeys.TIMER),
                    CcRadiusKeys.valueKey(CcRadiusKeys.APP_VOLUME_BAR),
                    CcRadiusKeys.valueKey(CcRadiusKeys.APP_VOLUME_PANEL),
                ),
                keySection(
                    R.string.corner_section_device_connect,
                    CcRadiusKeys.valueKey(CcRadiusKeys.DEVICE_CENTER),
                ),
            ),
        ),
        CatalogPage(
            id = sideVolumeArrow,
            titleRes = R.string.appearance_side_volume,
            kind = CatalogPageKind.PERCENT_SIDE_VOLUME,
            parentId = KEY_VOLUME_SOUND,
            sections = listOf(
                keySection(
                    R.string.percent_display_section,
                    PercentLocation.masterKey(PercentLocation.SIDE_VOLUME),
                    SIDE_INSIDE_KEY,
                    SIDE_LONGPRESS_KEY,
                ),
                keySection(
                    R.string.percent_style_section,
                    "${PercentLocation.SIDE_VOLUME}_font_size",
                    "${PercentLocation.SIDE_VOLUME}_font_weight",
                    "${PercentLocation.SIDE_VOLUME}_follow_icon",
                    PercentLocation.positionKey(PercentLocation.SIDE_VOLUME),
                ),
                keySection(R.string.side_volume_section_ringer, AppVolumeKeys.HIDE_RINGER),
                keySection(R.string.side_volume_section_dnd, AppVolumeKeys.HIDE_DND),
            ),
        ),
        CatalogPage(
            id = KEY_APP_VOLUME,
            titleRes = R.string.app_volume_section,
            parentId = KEY_VOLUME_SOUND,
            sections = listOf(
                keySection(
                    R.string.app_volume_group_entry,
                    AppVolumeKeys.ENTRY,
                    AppVolumeKeys.ENTRY_VISIBILITY,
                    AppVolumeKeys.HIDE_FLOAT,
                    AppVolumeKeys.AUTO_SHOW,
                ),
                keySection(
                    R.string.app_volume_group_panel,
                    AppVolumeKeys.HEIGHT_AUTO,
                    AppVolumeKeys.HEIGHT_PERCENT,
                    AppVolumeKeys.HIDE_PANEL_BG,
                ),
                keySection(
                    R.string.volume_bar_auto_balance_section,
                    VolumeBarKeys.AUTO_BALANCE_PORTRAIT,
                    VolumeBarKeys.AUTO_BALANCE_LANDSCAPE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_VOLUME_BAR_LAYOUT,
            titleRes = R.string.volume_bar_layout_title,
            parentId = KEY_VOLUME_SOUND,
            sections = listOf(
                keySection(
                    R.string.volume_bar_panel_group_section,
                    VolumeBarKeys.PANEL_BG,
                    VolumeBarKeys.REMOVE_SHADOW,
                    VolumeBarKeys.PANEL_PAD_HORIZONTAL,
                    VolumeBarKeys.PANEL_PAD_VERTICAL,
                ),
                keySection(
                    R.string.volume_bar_size_group_section,
                    VolumeBarKeys.BAR_SIZE,
                    VolumeBarKeys.BAR_HEIGHT,
                    VolumeBarKeys.BAR_WIDTH,
                ),
                keySection(
                    R.string.volume_bar_button_group_section,
                    VolumeBarKeys.BUTTON_STYLE,
                    VolumeBarKeys.BUTTON_HEIGHT,
                    VolumeBarKeys.BUTTON_WIDTH,
                    VolumeBarKeys.BUTTON_RADIUS,
                ),
                keySection(
                    R.string.volume_bar_spacing_group_section,
                    VolumeBarKeys.SPACING,
                    VolumeBarKeys.COLUMN_SPACING,
                ),
                keySection(
                    R.string.volume_bar_position_section,
                    VolumeBarKeys.SIDE_POS,
                    VolumeBarKeys.SIDE_POS_PORTRAIT,
                    VolumeBarKeys.SIDE_POS_LANDSCAPE,
                    VolumeBarKeys.L2_POS,
                    VolumeBarKeys.L2_POS_PORTRAIT,
                    VolumeBarKeys.L2_POS_LANDSCAPE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_BARRAGE,
            titleRes = R.string.extra_barrage_title,
            parentId = KEY_NOTIFICATION_CENTER,
            sections = listOf(specSection(0, AppExtrasSpecs.barrageSpecs())),
        ),
        CatalogPage(
            id = KEY_WALLPAPER,
            titleRes = R.string.wallpaper_page_title,
            parentId = KEY_DISPLAY_SCREEN,
            sections = listOf(
                keySection(R.string.wallpaper_section_features, MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER),
                keySection(
                    R.string.wallpaper_section_dark_mode,
                    KEY_WALLPAPER_DIM,
                    KEY_WALLPAPER_DIM_AMOUNT,
                    KEY_WALLPAPER_DIM_LOCK_AMOUNT,
                    KEY_WALLPAPER_DIM_GLASS,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_WINDOW_MANAGER,
            titleRes = R.string.section_split_window,
            sections = listOf(
                keySection(
                    R.string.split_section_split,
                    SplitScreenKeys.UNLOCK_DIRECTION,
                    SplitScreenKeys.SINGLE_SPLIT_FREE_RATIO,
                    SplitScreenKeys.SPLIT_FREE_RATIO_GLOBAL,
                    SplitScreenKeys.SPLIT_RATIO_MEMORY,
                    SplitScreenKeys.SPLIT_PEEK_TRANSITION,
                ),
                keySection(
                    R.string.split_section_multi,
                    SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM,
                    SplitScreenKeys.MULTIPLE_SPLIT_MAX_STAGES,
                    SplitScreenKeys.MULTIPLE_SPLIT_FREE_RATIO,
                    SplitScreenKeys.CAPTION_BOTH_DIRECTIONS,
                ),
                keySection(
                    R.string.section_freeform_window,
                    SplitScreenKeys.DISABLE_CORNER_FREEFORM,
                    SplitScreenKeys.FREEFORM_FREE_RATIO,
                ),
            ),
        ),

        // ---------------- 系统功能子页 ----------------
        CatalogPage(
            id = KEY_SYSTEM_UPDATER,
            titleRes = R.string.section_system_updater,
            parentId = KEY_SYSTEM_PERFORMANCE,
            sections = appSections(AppSpecPage.UpdaterBasic) + appSections(AppSpecPage.UpdaterAdvanced),
        ),
        CatalogPage(
            id = KEY_BACKUP_POWER,
            titleRes = R.string.backup_power_title,
            parentId = KEY_SYSTEM_PERFORMANCE,
            sections = appSections(AppSpecPage.PowerKeeperBackground),
        ),
        CatalogPage(
            id = KEY_GAME_PERFORMANCE,
            titleRes = R.string.section_joyose,
            parentId = KEY_SYSTEM_PERFORMANCE,
            sections = appSections(AppSpecPage.GamePerformance),
        ),
        CatalogPage(
            id = KEY_PASSKEY,
            titleRes = R.string.feature_passkey,
            parentId = KEY_SECURITY_PRIVACY,
            sections = listOf(
                keySection(
                    R.string.passkey_section_basic,
                    PasskeyKeys.MASTER,
                    PasskeyKeys.SYSTEM_SERVER,
                ),
                keySection(
                    R.string.passkey_section_apps,
                    PasskeyKeys.SETTINGS,
                    PasskeyKeys.BLOCK_SECURITY_CENTER,
                    PasskeyKeys.SCANNER,
                ),
                keySection(R.string.passkey_section_compat, cn.ianzb.hyperrefine.hook.fido.FidoKeys.UNLOCK_PASSKEYS),
            ),
        ),
        CatalogPage(
            id = KEY_PACKAGE_INSTALLER,
            titleRes = R.string.package_installer_title,
            parentId = KEY_SECURITY_PRIVACY,
            sections = AppExtrasSpecs.installerSections().map { specSection(it.titleRes, it.specs) },
        ),
        CatalogPage(
            id = KEY_CROSS_DEVICE,
            titleRes = R.string.section_connect_features,
            parentId = KEY_DEVICE_CONNECT,
            sections = listOf(
                keySection(
                    R.string.cross_section_apps,
                    MiLinkKeys.UNLOCK_SEND_APP,
                    ConnectKeys.PORTRAIT_STREAMING,
                ),
                keySection(
                    R.string.cross_section_device,
                    MiLinkKeys.ALLOW_CAMERA_DEVICES,
                    ConnectKeys.MILINK_MULTI_CHANNEL,
                    ConnectKeys.DISCOVERY_FREQUENCY,
                    MiLinkKeys.BLOCK_HPPLAY_FILES,
                ),
                keySection(
                    R.string.cross_section_clipboard,
                    ConnectKeys.CLIPBOARD_SYNC_BOOST,
                    MiLinkKeys.DISABLE_PC_MANAGER_CLIPBOARD_REGION_CHECK,
                ),
                keySection(R.string.cross_section_notification, ConnectKeys.CROSS_DEVICE_NOTIFICATION),
            ),
            crossDeviceSettingsAction = true,
        ),
        CatalogPage(
            id = KEY_DEVICE_CENTER,
            titleRes = R.string.section_device_center,
            parentId = KEY_DEVICE_CONNECT,
            sections = listOf(
                keySection(R.string.device_center_section_load, KEY_DEVICE_CENTER_FAST_LOAD),
                keySection(
                    R.string.device_center_section_layout,
                    KEY_DEVICE_CENTER_HIDE_MORE,
                    KEY_DEVICE_CENTER_LANDSCAPE_RIGHT,
                    KEY_DEVICE_CENTER_SHRINK_HIT_AREA,
                ),
                keySection(
                    R.string.device_center_section_card,
                    KEY_DEVICE_CENTER_CARD_GLASS,
                    ConnectKeys.SMART_HOME_CARD_ANIMATION,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_MIRROR,
            titleRes = R.string.mirror_page_title,
            parentId = KEY_DEVICE_CONNECT,
            sections = listOf(
                keySection(R.string.mirror_section_window, MirrorKeys.FLOATING_WINDOW),
                keySection(
                    R.string.mirror_section_style,
                    MirrorKeys.FLOATING_RADIUS,
                    MirrorKeys.HIDE_POLE,
                ),
                keySection(R.string.mirror_section_behavior, MirrorKeys.MINIMIZE_ON_SHADE),
                keySection(R.string.mirror_section_refresh, MirrorKeys.REFRESH_RATE, MirrorKeys.REFRESH_RATE_VALUE),
            ),
        ),
        CatalogPage(
            id = KEY_CARLINK,
            titleRes = R.string.section_carlink,
            parentId = KEY_DEVICE_CONNECT,
            sections = appSections(AppSpecPage.CarLink),
        ),

        // ---------------- 应用增强子页 ----------------
        CatalogPage(
            id = KEY_TOP_BAR_BLUR,
            titleRes = R.string.feature_top_bar_blur,
            parentId = KEY_APP_ENHANCEMENTS,
            sections = listOf(
                keySection(
                    R.string.section_top_bar,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.KEY,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.STRENGTH,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.OPACITY,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.MULTI_BLUR,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.MULTI_BLUR_FALLBACK,
                ),
                keySection(
                    R.string.section_top_bar_advanced,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.ADVANCED,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.ADVANCED_NOTES,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.ADVANCED_SOUND_RECORDER,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.ADVANCED_CALCULATOR,
                    cn.ianzb.hyperrefine.hook.miuix.TopBarKeys.ADVANCED_FILE_EXPLORER,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_APP_FONT,
            titleRes = R.string.feature_app_font,
            kind = CatalogPageKind.APP_FONT,
            parentId = KEY_APP_ENHANCEMENTS,
        ),
        CatalogPage(
            id = KEY_IME,
            titleRes = R.string.ime_title,
            kind = CatalogPageKind.IME,
            parentId = KEY_APP_ENHANCEMENTS,
            sections = listOf(
                keySection(
                    R.string.voice_assist_ime_title,
                    KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL,
                    KEY_VOICE_ASSIST_IME_MATERIAL_OPACITY,
                ),
                keySection(
                    R.string.sogou_ime_title,
                    KEY_SOGOU_IME_GLASS,
                    KEY_SOGOU_IME_BLUR_RADIUS,
                    KEY_SOGOU_IME_CORNER_RADIUS,
                ),
                keySection(
                    R.string.phrase_reorder_section,
                    KEY_PHRASE_REORDER,
                    KEY_PHRASE_UNLOCK_LIMIT,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_VOICE_TRIGGER,
            titleRes = R.string.extra_voicetrigger_title,
            parentId = KEY_APP_ENHANCEMENTS,
            sections = listOf(
                specSection(0, AppExtrasSpecs.voiceTriggerSpecs()),
                keySection(
                    R.string.section_related_settings,
                    KEY_VOICE_ASSIST_PAGE,
                    isRelatedJump = true,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_BROWSER,
            titleRes = R.string.link_routing_page_title,
            parentId = KEY_APP_ENHANCEMENTS,
            sections = listOf(
                keySection(
                    R.string.link_section_default_browser,
                    BrowserKeys.MASTER,
                    BrowserKeys.INTENT_INTERCEPT,
                    BrowserKeys.FAKE_INSTALLED,
                    BrowserKeys.PENDING_INTENT,
                    BrowserKeys.ROUTER_SETTINGS,
                ),
                keySection(
                    R.string.link_section_cross_app,
                    BrowserKeys.NOTIFICATION_ICON,
                    BrowserKeys.MISHARE,
                    BrowserKeys.VOICE_ASSIST,
                    BrowserKeys.COPY_DIRECT,
                ),
            ),
        ),

        // ---------------- 系统应用页 ----------------
        CatalogPage(
            id = "app.camera",
            titleRes = R.string.app_camera_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Camera),
            aliases = listOf(R.string.app_alias_camera),
        ),
        CatalogPage(
            id = "app.mediaeditor",
            titleRes = R.string.app_page_mediaeditor_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.MediaEditor),
            aliases = listOf(R.string.app_alias_mediaeditor_gallery),
        ),
        CatalogPage(
            id = "app.creation",
            titleRes = R.string.app_creation_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Creation),
        ),
        CatalogPage(
            id = "app.screenshot",
            titleRes = R.string.app_page_screenshot_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Screenshot),
            aliases = listOf(R.string.app_alias_screenshot_capture),
        ),
        CatalogPage(
            id = "app.screenrecorder",
            titleRes = R.string.app_page_screenrecorder_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.ScreenRecorder),
            aliases = listOf(R.string.app_alias_screenrecorder_record),
        ),
        CatalogPage(
            id = "app.fileexplorer",
            titleRes = R.string.builtin_fileexplorer_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(R.string.fileexplorer_section_name, AppExtrasSpecs.fileExplorerSpecs())),
        ),
        CatalogPage(
            id = "app.downloads",
            titleRes = R.string.extra_downloads_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                keySection(R.string.downloads_section_behavior, DownloadsKeys.BLOCK_XL_DOWNLOAD),
                keySection(R.string.downloads_section_link, DownloadsUiKeys.SHOW_FULL_LINK),
            ),
            appPackages = listOf("com.android.providers.downloads", "com.android.providers.downloads.ui"),
            aliases = listOf(R.string.app_alias_downloads_download),
        ),
        CatalogPage(
            id = "app.soundrecorder",
            titleRes = R.string.builtin_soundrecorder_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.soundRecorderSpecs())),
        ),
        CatalogPage(
            id = "app.calendar",
            titleRes = R.string.builtin_calendar_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.calendarSpecs())),
        ),
        CatalogPage(
            id = "app.remotecontroller",
            titleRes = R.string.app_remote_controller_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.RemoteController),
            aliases = listOf(R.string.app_alias_remote_controller),
        ),
        CatalogPage(
            id = "app.portal",
            titleRes = R.string.app_content_extension_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Portal),
            aliases = listOf(R.string.app_alias_portal),
        ),
        CatalogPage(
            id = "app.phone",
            titleRes = R.string.builtin_incall_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                componentSection(
                    InCallKeys.TARGET_PACKAGE,
                    R.string.phone_section_incall_ui,
                    InCallKeys.HIDE_VIDEO_CRBT,
                    InCallKeys.ANSWER_IN_HEAD_UP,
                ),
                componentSection(
                    PhoneKeys.TARGET_PACKAGE,
                    R.string.phone_section_call_service,
                    PhoneKeys.UNLOCK_VOICE_LINK,
                ),
            ),
            appPackages = listOf("com.android.phone", "com.android.incallui"),
            aliases = listOf(R.string.app_alias_phone_dialer),
        ),
        CatalogPage(
            id = "app.contacts",
            titleRes = R.string.builtin_contacts_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.contactsSpecs())),
        ),
        CatalogPage(
            id = "app.mms",
            titleRes = R.string.app_page_mms_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Mms),
            aliases = listOf(R.string.app_alias_mms_messages),
        ),
        CatalogPage(
            id = "app.voiceassist",
            titleRes = R.string.app_voice_assist_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                keySection(R.string.voice_assist_section_screen_recognition, KEY_SR_ANIMATION_RADIUS),
                keySection(R.string.voice_assist_section_wakeup, KEY_LONG_PRESS_HOME_INTENT_BALL),
                keySection(R.string.voice_assist_section_chat_light, KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT),
                keySection(
                    R.string.voice_assist_section_screen_translation,
                    VoiceAssistScreenTranslationKeys.REMOVE_SCREEN_TRANSLATION_AI_MARK,
                    VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST,
                ),
            ),
            aliases = listOf(R.string.app_alias_voice_assist),
        ),
        CatalogPage(
            id = "app.aitranslation",
            titleRes = R.string.extra_ai_translation_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.aiTranslationSpecs())),
        ),
        CatalogPage(
            id = "app.quicksearch",
            titleRes = R.string.extra_quicksearch_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.quickSearchSpecs())),
        ),
        CatalogPage(
            id = "app.browser",
            titleRes = R.string.app_browser_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                keySection(
                    0,
                    BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS,
                    BrowserEnhancementKeys.ENABLE_STAGING,
                    BrowserEnhancementKeys.DISABLE_URL_BLACKLIST,
                ),
            ),
            aliases = listOf(R.string.app_alias_browser_mi),
        ),
        CatalogPage(
            id = "app.themewallpaper",
            titleRes = R.string.app_theme_wallpaper_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.ThemeManager),
            aliases = listOf(R.string.app_alias_theme),
        ),
        CatalogPage(
            id = "app.wallet",
            titleRes = R.string.app_wallet_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.walletSpecs())),
        ),
        CatalogPage(
            id = "app.health",
            titleRes = R.string.app_health_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Health),
            aliases = listOf(R.string.app_alias_health_watch_notify, R.string.app_alias_health_band_notify),
        ),
        CatalogPage(
            id = "app.community",
            titleRes = R.string.app_community_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Community),
        ),
        CatalogPage(
            id = "app.market",
            titleRes = R.string.app_page_market_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.MarketAds) +
                appSections(AppSpecPage.MarketNotification) +
                appSections(AppSpecPage.MarketPrivacy) +
                appSections(AppSpecPage.MarketAdvanced),
            aliases = listOf(R.string.app_alias_market_store),
        ),
        CatalogPage(
            id = "app.gamecenter",
            titleRes = R.string.app_game_center_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.SecurityAdd),
        ),
        CatalogPage(
            id = "app.backup",
            titleRes = R.string.app_backup_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Backup),
        ),
        CatalogPage(
            id = "app.cloudservice",
            titleRes = R.string.app_cloudservice_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.CloudService),
            aliases = listOf(R.string.app_alias_cloudservice),
        ),
        CatalogPage(
            id = "app.huanji",
            titleRes = R.string.app_huanji_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Huanji),
            aliases = listOf(R.string.app_alias_huanji),
        ),
        CatalogPage(
            id = "app.securitycenter",
            titleRes = R.string.app_security_center_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                keySection(R.string.security_center_section_fast_charge, KEY_FAST_CHARGE_ENTER, KEY_FAST_CHARGE_EXIT),
                keySection(R.string.security_center_section_toolbox, KEY_TOOLBOX_SIDEBAR_GLASS),
            ),
        ),
        CatalogPage(
            id = "app.guardprovider",
            titleRes = R.string.app_page_guardprovider_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.GuardProvider),
        ),
        CatalogPage(
            id = "app.trustservice",
            titleRes = R.string.app_trustservice_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.TrustService),
        ),
        CatalogPage(
            id = "app.analytics",
            titleRes = R.string.extra_analytics_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.analyticsSpecs())),
            aliases = listOf(R.string.app_alias_analytics),
        ),
    )

    private fun systemAppGroups(): List<CatalogAppGroup> = listOf(
        CatalogAppGroup(
            R.string.system_apps_group_media,
            listOf(
                CatalogAppRow("app.camera", R.string.app_camera_title, "com.android.camera"),
                CatalogAppRow("app.mediaeditor", R.string.app_page_mediaeditor_title, "com.miui.mediaeditor"),
                CatalogAppRow("app.creation", R.string.app_creation_title, "com.miui.creation"),
                CatalogAppRow("app.screenshot", R.string.app_page_screenshot_title, "com.miui.screenshot"),
                CatalogAppRow("app.screenrecorder", R.string.app_page_screenrecorder_title, "com.miui.screenrecorder"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_tools,
            listOf(
                CatalogAppRow("app.fileexplorer", R.string.builtin_fileexplorer_title, "com.android.fileexplorer"),
                CatalogAppRow("app.downloads", R.string.extra_downloads_title, "com.android.providers.downloads.ui"),
                CatalogAppRow("app.soundrecorder", R.string.builtin_soundrecorder_title, "com.android.soundrecorder"),
                CatalogAppRow("app.calendar", R.string.builtin_calendar_title, "com.android.calendar"),
                CatalogAppRow("app.remotecontroller", R.string.app_remote_controller_title, "com.duokan.phone.remotecontroller"),
                CatalogAppRow("app.portal", R.string.app_content_extension_title, "com.miui.contentextension"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_comm,
            listOf(
                CatalogAppRow("app.phone", R.string.builtin_incall_title, "com.android.phone"),
                CatalogAppRow("app.contacts", R.string.builtin_contacts_title, "com.android.contacts"),
                CatalogAppRow("app.mms", R.string.app_page_mms_title, "com.android.mms"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_services,
            listOf(
                CatalogAppRow("app.voiceassist", R.string.app_voice_assist_title, "com.miui.voiceassist"),
                CatalogAppRow("app.aitranslation", R.string.extra_ai_translation_title, "com.xiaomi.aiasst.vision"),
                CatalogAppRow("app.quicksearch", R.string.extra_quicksearch_title, "com.android.quicksearchbox"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_life,
            listOf(
                CatalogAppRow("app.browser", R.string.app_browser_title, "com.android.browser"),
                CatalogAppRow("app.themewallpaper", R.string.app_theme_wallpaper_title, "com.android.thememanager"),
                CatalogAppRow("app.wallet", R.string.app_wallet_title, "com.mipay.wallet"),
                CatalogAppRow("app.health", R.string.app_health_title, "com.mi.health"),
                CatalogAppRow("app.community", R.string.app_community_title, "com.xiaomi.vipaccount"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_games,
            listOf(
                CatalogAppRow("app.market", R.string.app_page_market_title, "com.xiaomi.market"),
                CatalogAppRow("app.gamecenter", R.string.app_game_center_title, "com.miui.securityadd"),
                CatalogAppRow(KEY_BARRAGE, R.string.extra_barrage_title, "com.xiaomi.barrage"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_backup,
            listOf(
                CatalogAppRow("app.backup", R.string.app_backup_title, "com.miui.backup"),
                CatalogAppRow("app.cloudservice", R.string.app_cloudservice_title, "com.miui.cloudservice"),
                CatalogAppRow("app.huanji", R.string.app_huanji_title, "com.miui.huanji"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_components,
            listOf(
                CatalogAppRow("app.securitycenter", R.string.app_security_center_title, "com.miui.securitycenter"),
                CatalogAppRow("app.guardprovider", R.string.app_page_guardprovider_title, "com.miui.guardprovider"),
                CatalogAppRow("app.trustservice", R.string.app_trustservice_title, "com.xiaomi.trustservice"),
                CatalogAppRow("app.analytics", R.string.extra_analytics_title, "com.miui.analytics"),
            ),
        ),
    )
}

internal object FeatureCatalog {
    const val SB_ICON_DETAIL_ID = CATALOG_SB_ICON_DETAIL_ID
    const val CATALOG_VERSION = 1

    private val data = FeatureCatalogData()

    val rootGroups: List<CatalogRootGroup> get() = data.rootGroups
    val pages: List<CatalogPage> get() = data.pages
    val pagesById: Map<String, CatalogPage> get() = data.pagesById
    val searchLabels: Map<String, List<Int>> get() = data.searchLabels
    val featureCountByPage: Map<String, Int> get() = data.featureCountByPage
    val appSearchEntries: List<CatalogAppSearchEntry> get() = data.appSearchEntries
    val appAvailabilityPackages: List<String> get() = data.appAvailabilityPackages
    val appIconPackages: List<String> get() = data.appIconPackages
    val appTrackingPackages: List<String> get() = data.appTrackingPackages

    operator fun get(pageId: String): CatalogPage? = data[pageId]

    fun ownerOf(specKey: String): CatalogPage? = data.ownerOf(specKey)

    fun appSearchEntry(pageId: String): CatalogAppSearchEntry? = data.appSearchEntry(pageId)

    fun availabilityPackages(specKey: String): List<String> = data.availabilityPackages(specKey)

    fun pageAvailabilityPackages(pageId: String): List<String> = data.pageAvailabilityPackages(pageId)

    fun pageTrackingPackages(pageId: String): List<String> = data.pageTrackingPackages(pageId)

    fun childrenOf(pageId: String): List<CatalogPage> = data.childrenOf(pageId)

    fun isRootEntry(key: String): Boolean = data.isRootEntry(key)

    fun rootGroupFor(pageId: String): CatalogRootGroup? = data.rootGroupFor(pageId)

    fun pageTitlePath(pageId: String): List<Int> = data.pageTitlePath(pageId)

    fun labelsFor(pageId: String, sectionTitleRes: Int = 0): List<Int> =
        data.labelsFor(pageId, sectionTitleRes)

    fun destinationFor(key: String): CatalogDestination? = data.destinationFor(key)

    fun restartPackages(pageId: String): List<String> = data.restartPackages(pageId)
}
