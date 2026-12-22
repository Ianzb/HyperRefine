package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.contentextension.ContentExtensionKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.mishare.MiShareKeys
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
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistB3Keys
import cn.ianzb.hyperrefine.hook.xmsf.XmsfKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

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
)

internal data class CatalogRootGroup(
    val titleRes: Int,
    val entryKeys: List<String>,
)

internal data class CatalogDestination(
    val pageId: String,
    val searchTarget: String?,
    val argument: String? = null,
)

/** 动态页面在运行时登记的搜索目标（例如单个状态栏图标设置项）。 */
internal object CatalogRuntimeDestinations {
    private val destinations = mutableMapOf<String, CatalogDestination>()

    fun register(mapping: Map<String, CatalogDestination>) {
        destinations.putAll(mapping)
    }

    fun find(key: String): CatalogDestination? = destinations[key]
}

/**
 * 功能目录唯一数据源：页面归属、标题、搜索路径、系统应用行与目标应用。
 */
internal object FeatureCatalog {
    const val FIRST_SECTION = ""
    const val SB_ICON_DETAIL_ID = "sb_icon_detail"

    private val specs: List<OptionSpec> = featureSpecs()
    private val specsByKey: Map<String, OptionSpec> = specs.associateBy { it.key }

    private val statusBarArrow = KEY_STATUS_BAR
    private val statusBarCapsuleArrow = KEY_STATUS_BAR_CAPSULE
    private val notificationsArrow = KEY_NOTIFICATIONS
    private val ccBrightnessArrow = PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)
    private val ccVolumeArrow = PercentLocation.entryKey(PercentLocation.CC_VOLUME)
    private val sideVolumeArrow = PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)

    val rootGroups: List<CatalogRootGroup> = listOf(
        CatalogRootGroup(
            R.string.feature_group_system_ui,
            listOf(
                KEY_STATUS_NOTIFICATIONS,
                KEY_VOLUME_SOUND,
                KEY_LOCK_DISPLAY,
                KEY_MULTITASK_HOME,
            ),
        ),
        CatalogRootGroup(
            R.string.feature_group_system_features,
            listOf(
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

    private val ownerByKey: Map<String, CatalogPage> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                section.specs.forEach { spec -> put(spec.key, page) }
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
                section.specs.forEach { spec -> put(spec.key, labels) }
            }
        }
        pages.forEach { page ->
            if (specsByKey.containsKey(page.id)) put(page.id, pageTitlePath(page.id))
        }
    }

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
        val page = pagesById[key]
        if (page != null && page.kind != CatalogPageKind.ICON_SETTINGS) {
            return CatalogDestination(page.id, FIRST_SECTION)
        }
        val owner = ownerByKey[key] ?: return null
        if (key in networkIconLeaves) {
            val component = if (key == StatusBarKeys.WIFI_ACTIVITY) {
                StatusBarIconRegistry.WIFI
            } else {
                StatusBarIconRegistry.MOBILE
            }
            return CatalogDestination(SB_ICON_DETAIL_ID, key, component)
        }
        return CatalogDestination(owner.id, key)
    }

    /**
     * 页面刷新动作只包含本页直接叶子配置项的真实目标，不汇总子页面或系统应用行。
     */
    fun restartPackages(pageId: String): List<String> {
        val page = pagesById[pageId] ?: return emptyList()
        if (page.appGroups.isNotEmpty()) return emptyList()
        return page.sections
            .flatMap { it.specs }
            .filter { it.type != OptionType.ARROW }
            .flatMap { it.targetPackages }
            .filter { it.isNotBlank() && it != "*" && it != "system" }
            .distinct()
    }

    private fun spec(key: String): OptionSpec =
        specsByKey[key] ?: error("FeatureCatalog missing spec: $key")

    private fun canonical(source: List<OptionSpec>): List<OptionSpec> = source.map { spec(it.key) }

    private fun keySection(titleRes: Int, keys: List<String>): CatalogSection =
        CatalogSection(titleRes, keys.map(::spec))

    private fun keySection(titleRes: Int, vararg keys: String): CatalogSection =
        keySection(titleRes, keys.toList())

    private fun specSection(titleRes: Int, source: List<OptionSpec>): CatalogSection =
        CatalogSection(titleRes, canonical(source))

    private fun appFlat(page: AppSpecPage): List<OptionSpec> =
        AppSpecs.sections(page).flatMap { it.specs }

    private fun appSections(page: AppSpecPage): List<CatalogSection> =
        AppSpecs.sections(page).map { CatalogSection(it.titleRes, canonical(it.specs)) }

    private fun percentDisplaySection(location: String, includeInside: Boolean = false): CatalogSection =
        keySection(
            R.string.percent_display_section,
            buildList {
                add(PercentLocation.masterKey(location))
                add("${location}_font_size")
                add("${location}_font_weight")
                add("${location}_follow_icon")
                add(PercentLocation.positionKey(location))
                if (includeInside) add(SIDE_INSIDE_KEY)
            },
        )

    private fun buildPages(): List<CatalogPage> {
        val glassScenes = glassSpecs(specs).drop(3)
        val browser = browserSpecs(specs)
        val assistant = assistantSpecs(specs)

        return listOf(
            // ---------------- 系统界面 ----------------
            CatalogPage(
                id = KEY_STATUS_NOTIFICATIONS,
                titleRes = R.string.category_status_notifications,
                sections = listOf(
                    keySection(R.string.section_status_bar, statusBarArrow),
                    keySection(R.string.section_capsule, statusBarCapsuleArrow),
                    keySection(R.string.section_notifications, notificationsArrow),
                    keySection(
                        R.string.section_control_center,
                        ccBrightnessArrow,
                        KEY_GLASS,
                        KEY_CC_RADIUS,
                        CcTileTiltHook.KEY,
                    ),
                ),
            ),
            CatalogPage(
                id = KEY_VOLUME_SOUND,
                titleRes = R.string.category_volume_sound,
                sections = listOf(
                    keySection(R.string.section_volume, ccVolumeArrow, sideVolumeArrow),
                    keySection(R.string.section_volume_bar, KEY_APP_VOLUME, KEY_VOLUME_BAR_LAYOUT),
                    keySection(R.string.section_audio, "bluetooth_highest_sample_rate"),
                ),
            ),
            CatalogPage(
                id = KEY_LOCK_DISPLAY,
                titleRes = R.string.category_lock_display,
                sections = listOf(
                    keySection(R.string.section_lock_aod, KEY_AOD),
                    keySection(R.string.section_wallpaper, KEY_WALLPAPER),
                    keySection(R.string.section_dark_mode, KEY_DARK_MODE_SCHEDULE),
                ),
            ),
            CatalogPage(
                id = KEY_MULTITASK_HOME,
                titleRes = R.string.category_multitask_home,
                sections = listOf(
                    keySection(
                        R.string.section_home,
                        HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE,
                        HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD,
                    ),
                    keySection(R.string.section_multitask, KEY_WINDOW_MANAGER),
                ),
            ),

            // 状态栏与通知子页
            CatalogPage(
                id = statusBarArrow,
                titleRes = R.string.sb_icon_title,
                kind = CatalogPageKind.NETWORK_ICONS,
                parentId = KEY_STATUS_NOTIFICATIONS,
                sections = listOf(
                    keySection(0, StatusBarIconKeys.ENABLED),
                ),
            ),
            CatalogPage(
                id = SB_ICON_DETAIL_ID,
                titleRes = R.string.sb_icon_detail,
                kind = CatalogPageKind.ICON_SETTINGS,
                parentId = statusBarArrow,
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
                id = statusBarCapsuleArrow,
                titleRes = R.string.capsule_title,
                kind = CatalogPageKind.CAPSULE,
                parentId = KEY_STATUS_NOTIFICATIONS,
                sections = listOf(
                    keySection(R.string.capsule_section_general, CapsuleBarKeys.ENABLED),
                    keySection(
                        R.string.capsule_section_appearance,
                        CapsuleBarKeys.STYLE,
                        CapsuleBarKeys.SCALE,
                        CapsuleBarKeys.OFFSET_X,
                        CapsuleBarKeys.OFFSET_Y,
                        CapsuleBarKeys.INNER_GAP,
                        CapsuleBarKeys.LEFT_ICON_OFFSET,
                        CapsuleBarKeys.CELL_DISPLAY,
                        CapsuleBarKeys.FILL_ENABLED,
                        CapsuleBarKeys.FILL_COLOR,
                        CapsuleBarKeys.FILL_ALPHA,
                    ),
                    keySection(
                        R.string.capsule_section_colors,
                        CapsuleBarKeys.COLOR_MODE,
                        CapsuleBarKeys.CUSTOM_CHARGE_COLOR,
                        CapsuleBarKeys.CUSTOM_LOW_BATT_COLOR,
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
                        CapsuleBarKeys.LOW_BATT_THRESHOLD,
                    ),
                ),
            ),
            CatalogPage(
                id = notificationsArrow,
                titleRes = R.string.notifications_enhance_title,
                parentId = KEY_STATUS_NOTIFICATIONS,
                sections = listOf(
                    specSection(R.string.notification_section, notificationSpecs(specs)),
                ),
            ),
            CatalogPage(
                id = ccBrightnessArrow,
                titleRes = R.string.appearance_cc_brightness,
                kind = CatalogPageKind.PERCENT_CC_BRIGHTNESS,
                parentId = KEY_STATUS_NOTIFICATIONS,
                sections = listOf(
                    percentDisplaySection(PercentLocation.CC_BRIGHTNESS),
                ),
            ),
            CatalogPage(
                id = KEY_GLASS,
                titleRes = R.string.feature_glass,
                parentId = KEY_STATUS_NOTIFICATIONS,
                sections = listOf(
                    CatalogSection(R.string.section_cc_glass, listOf(spec(CcGlassKeys.MASTER)) + glassScenes),
                    keySection(R.string.section_appearance, CcGlassKeys.CARD_PRESS_LIGHT, CcGlassKeys.THEME_MATERIAL),
                ),
            ),
            CatalogPage(
                id = KEY_CC_RADIUS,
                titleRes = R.string.cc_radius_title,
                parentId = KEY_STATUS_NOTIFICATIONS,
                sections = listOf(
                    keySection(
                        R.string.cc_radius_section_master,
                        CcRadiusKeys.MASTER,
                        CcRadiusKeys.COMPONENT,
                        CcRadiusKeys.BACKGROUND,
                    ),
                    CatalogSection(
                        R.string.cc_radius_section_component,
                        CcRadiusKeys.COMPONENT_ITEMS.map { spec(CcRadiusKeys.valueKey(it)) },
                    ),
                    CatalogSection(
                        R.string.cc_radius_section_background,
                        CcRadiusKeys.BACKGROUND_ITEMS.map { spec(CcRadiusKeys.valueKey(it)) },
                    ),
                ),
            ),

            // 音量与声音子页
            CatalogPage(
                id = ccVolumeArrow,
                titleRes = R.string.appearance_cc_volume,
                kind = CatalogPageKind.PERCENT_CC_VOLUME,
                parentId = KEY_VOLUME_SOUND,
                sections = listOf(
                    percentDisplaySection(PercentLocation.CC_VOLUME),
                ),
            ),
            CatalogPage(
                id = sideVolumeArrow,
                titleRes = R.string.appearance_side_volume,
                kind = CatalogPageKind.PERCENT_SIDE_VOLUME,
                parentId = KEY_VOLUME_SOUND,
                sections = listOf(
                    percentDisplaySection(PercentLocation.SIDE_VOLUME, includeInside = true),
                    keySection(
                        R.string.side_volume_interaction_section,
                        SIDE_LONGPRESS_KEY,
                        AppVolumeKeys.HIDE_RINGER,
                        AppVolumeKeys.HIDE_DND,
                    ),
                ),
            ),
            CatalogPage(
                id = KEY_APP_VOLUME,
                titleRes = R.string.app_volume_section,
                parentId = KEY_VOLUME_SOUND,
                sections = listOf(
                    keySection(
                        0,
                        AppVolumeKeys.ENTRY,
                        AppVolumeKeys.ENTRY_VISIBILITY,
                        AppVolumeKeys.HIDE_FLOAT,
                        AppVolumeKeys.AUTO_SHOW,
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
                        R.string.volume_timer_section,
                        VolumeTimerHook.KEY,
                        VolumeTimerHook.MINUTES,
                    ),
                    keySection(
                        R.string.volume_bar_panel_group_section,
                        VolumeBarKeys.PANEL_BG,
                        VolumeBarKeys.PANEL_PAD_VERTICAL,
                        VolumeBarKeys.PANEL_PAD_HORIZONTAL,
                        VolumeBarKeys.REMOVE_SHADOW,
                    ),
                    keySection(
                        R.string.volume_bar_style_group_section,
                        VolumeBarKeys.BAR_SIZE,
                        VolumeBarKeys.BAR_HEIGHT,
                        VolumeBarKeys.BAR_WIDTH,
                        VolumeBarKeys.BUTTON_STYLE,
                        VolumeBarKeys.BUTTON_WIDTH,
                        VolumeBarKeys.BUTTON_HEIGHT,
                        VolumeBarKeys.BUTTON_RADIUS,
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

            // 锁屏与显示子页
            CatalogPage(
                id = KEY_AOD,
                titleRes = R.string.aod_page_title,
                parentId = KEY_LOCK_DISPLAY,
                sections = listOf(
                    specSection(0, aodSpecs(specs)),
                ),
            ),
            CatalogPage(
                id = KEY_WALLPAPER,
                titleRes = R.string.wallpaper_dim_title,
                parentId = KEY_LOCK_DISPLAY,
                sections = listOf(
                    specSection(0, wallpaperSpecs(specs)),
                ),
            ),

            // 多任务与桌面子页
            CatalogPage(
                id = KEY_WINDOW_MANAGER,
                titleRes = R.string.section_split_window,
                parentId = KEY_MULTITASK_HOME,
                sections = listOf(
                    keySection(
                        R.string.section_split_screen,
                        SplitScreenKeys.UNLOCK_DIRECTION,
                        SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM,
                        SplitScreenKeys.MULTIPLE_SPLIT_MAX_STAGES,
                        SplitScreenKeys.MULTIPLE_SPLIT_FREE_RATIO,
                        SplitScreenKeys.SINGLE_SPLIT_FREE_RATIO,
                        SplitScreenKeys.SPLIT_FREE_RATIO_GLOBAL,
                        SplitScreenKeys.SPLIT_RATIO_MEMORY,
                        SplitScreenKeys.SPLIT_PEEK_TRANSITION,
                        SplitScreenKeys.CAPTION_BOTH_DIRECTIONS,
                    ),
                    keySection(
                        R.string.section_freeform_window,
                        SplitScreenKeys.DISABLE_CORNER_FREEFORM,
                        SplitScreenKeys.FREEFORM_FREE_RATIO,
                    ),
                ),
            ),

            // ---------------- 系统功能 ----------------
            CatalogPage(
                id = KEY_SYSTEM_PERFORMANCE,
                titleRes = R.string.feature_system_performance,
                sections = listOf(
                    specSection(R.string.section_system_updater, appFlat(AppSpecPage.Updater)),
                    specSection(R.string.section_powerkeeper, appFlat(AppSpecPage.PowerKeeper)),
                    specSection(R.string.section_joyose, appFlat(AppSpecPage.GamePerformance)),
                ),
            ),
            CatalogPage(
                id = KEY_NETWORK_COMMUNICATION,
                titleRes = R.string.feature_network_communication,
                sections = listOf(
                    keySection(
                        R.string.section_mobile_network,
                        KEY_FIVE_G,
                        PhoneKeys.NETWORK_MODE_MENU,
                        PhoneKeys.SMART_DUAL_SIM,
                        PhoneKeys.VICE_SLOT_VOLTE_DATA,
                    ),
                    specSection(R.string.section_nfc, appFlat(AppSpecPage.Nfc)),
                ),
            ),
            CatalogPage(
                id = KEY_SECURITY_PRIVACY,
                titleRes = R.string.feature_security_privacy,
                sections = listOf(
                    keySection(
                        R.string.section_auth,
                        KEY_PASSKEY,
                        PasswordsKeys.TOTP_SYNC,
                        XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST,
                    ),
                    keySection(R.string.section_installer, KEY_PACKAGE_INSTALLER),
                ),
            ),
            CatalogPage(
                id = KEY_DEVICE_CONNECT,
                titleRes = R.string.device_connect,
                sections = listOf(
                    keySection(0, KEY_CROSS_DEVICE, KEY_DEVICE_CENTER, KEY_MIRROR),
                    specSection(R.string.section_milink, appFlat(AppSpecPage.MiLink)),
                    specSection(R.string.section_carlink, appFlat(AppSpecPage.CarLink)),
                    keySection(R.string.section_mishare, MiShareKeys.NO_AUTO_TURN_OFF),
                ),
            ),

            // 安全与隐私子页
            CatalogPage(
                id = KEY_PASSKEY,
                titleRes = R.string.feature_passkey,
                parentId = KEY_SECURITY_PRIVACY,
                sections = listOf(
                    keySection(
                        R.string.passkey_section_route,
                        PasskeyKeys.MASTER,
                        PasskeyKeys.SYSTEM_SERVER,
                    ),
                    keySection(
                        R.string.passkey_section_apps,
                        PasskeyKeys.SETTINGS,
                        PasskeyKeys.BLOCK_SECURITY_CENTER,
                        PasskeyKeys.SCANNER,
                    ),
                    specSection(R.string.b3_section_fido, AppSpecs.sections(AppSpecPage.SecurityAuth)[1].specs),
                ),
            ),
            CatalogPage(
                id = KEY_PACKAGE_INSTALLER,
                titleRes = R.string.package_installer_title,
                parentId = KEY_SECURITY_PRIVACY,
                sections = listOf(
                    specSection(R.string.section_installer, AppExtrasSpecs.installerSpecs()),
                ),
            ),

            // 设备互联子页
            CatalogPage(
                id = KEY_CROSS_DEVICE,
                titleRes = R.string.section_connect_features,
                parentId = KEY_DEVICE_CONNECT,
                sections = listOf(
                    specSection(0, crossDeviceSpecs(specs)),
                ),
                crossDeviceSettingsAction = true,
            ),
            CatalogPage(
                id = KEY_DEVICE_CENTER,
                titleRes = R.string.section_device_center,
                parentId = KEY_DEVICE_CONNECT,
                sections = listOf(
                    specSection(0, deviceCenterSpecs(specs)),
                ),
            ),
            CatalogPage(
                id = KEY_MIRROR,
                titleRes = R.string.mirror_page_title,
                parentId = KEY_DEVICE_CONNECT,
                sections = listOf(
                    specSection(0, mirrorSpecs(specs)),
                ),
            ),

            // ---------------- 应用 ----------------
            CatalogPage(
                id = KEY_APP_ENHANCEMENTS,
                titleRes = R.string.category_app_enhancements,
                sections = listOf(
                    keySection(R.string.section_appearance, KEY_TOP_BAR_BLUR, KEY_APP_FONT),
                    keySection(R.string.section_input_voice, KEY_IME, KEY_VOICE_TRIGGER),
                    keySection(R.string.generic_enhance_title, KEY_BROWSER),
                ),
            ),
            CatalogPage(
                id = KEY_SYSTEM_APPS,
                titleRes = R.string.feature_system_apps,
                kind = CatalogPageKind.SYSTEM_APPS,
                appGroups = systemAppGroups(),
            ),

            // 应用增强子页
            CatalogPage(
                id = KEY_TOP_BAR_BLUR,
                titleRes = R.string.feature_top_bar_blur,
                parentId = KEY_APP_ENHANCEMENTS,
                sections = topBarSpecs(specs).let { list ->
                    listOf(
                        CatalogSection(R.string.section_top_bar, list.take(5)),
                        CatalogSection(R.string.section_top_bar_advanced, list.drop(5)),
                    )
                },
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
                ),
            ),
            CatalogPage(
                id = KEY_BROWSER,
                titleRes = R.string.generic_enhance_title,
                parentId = KEY_APP_ENHANCEMENTS,
                sections = listOf(
                    CatalogSection(R.string.browser_section_general, browser.take(4)),
                    CatalogSection(R.string.browser_section_scenarios, browser.subList(4, 9)),
                ),
            ),

            // 实验性功能
            CatalogPage(
                id = KEY_ASSISTANT,
                titleRes = R.string.feature_assistant,
                sections = listOf(
                    CatalogSection(R.string.assistant_section_anim, assistant.subList(0, 3)),
                    CatalogSection(R.string.assistant_section_open_anim, assistant.subList(3, 5)),
                    CatalogSection(R.string.assistant_section_glass, assistant.subList(5, 6)),
                    CatalogSection(R.string.assistant_section_server, assistant.subList(6, 7)),
                    CatalogSection(R.string.assistant_section_widgets, assistant.subList(7, 8)),
                ),
                experimental = true,
            ),
        ) + buildAppPages(browser)
    }

    private fun buildAppPages(browser: List<OptionSpec>): List<CatalogPage> {
        val creationHealth = AppSpecs.sections(AppSpecPage.CreationHealth)
        val backupCloud = AppSpecs.sections(AppSpecPage.BackupCloud)
        val remoteCommunity = AppSpecs.sections(AppSpecPage.RemoteCommunity)

        return listOf(
            // 影像与创作
            CatalogPage(
                id = "app.camera",
                titleRes = R.string.app_camera_title,
                parentId = KEY_SYSTEM_APPS,
                sections = appSections(AppSpecPage.Camera),
            ),
            CatalogPage(
                id = "app.mediaeditor",
                titleRes = R.string.b3_page_mediaeditor_title,
                parentId = KEY_SYSTEM_APPS,
                sections = appSections(AppSpecPage.MediaEditor),
            ),
            CatalogPage(
                id = "app.creation",
                titleRes = R.string.app_creation_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(CatalogSection(0, canonical(creationHealth[0].specs))),
            ),
            CatalogPage(
                id = "app.screenshot",
                titleRes = R.string.b3_page_screenshot_title,
                parentId = KEY_SYSTEM_APPS,
                sections = appSections(AppSpecPage.Screenshot),
            ),
            CatalogPage(
                id = "app.screenrecorder",
                titleRes = R.string.b3_page_screenrecorder_title,
                parentId = KEY_SYSTEM_APPS,
                sections = appSections(AppSpecPage.ScreenRecorder),
            ),

            // 系统工具
            CatalogPage(
                id = "app.fileexplorer",
                titleRes = R.string.builtin_fileexplorer_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(specSection(0, AppExtrasSpecs.fileExplorerSpecs())),
            ),
            CatalogPage(
                id = "app.downloads",
                titleRes = R.string.extra_downloads_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(specSection(0, AppExtrasSpecs.downloadsSpecs())),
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
                sections = listOf(CatalogSection(0, canonical(remoteCommunity[0].specs))),
            ),
            CatalogPage(
                id = "app.portal",
                titleRes = R.string.app_content_extension_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(keySection(0, ContentExtensionKeys.DOUBLE_PRESS)),
            ),

            // 通讯
            CatalogPage(
                id = "app.phone",
                titleRes = R.string.builtin_incall_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(
                    specSection(0, AppExtrasSpecs.inCallSpecs()),
                    specSection(R.string.b3_section_phone_call, AppSpecs.sections(AppSpecPage.Phone)[1].specs),
                ),
            ),
            CatalogPage(
                id = "app.contacts",
                titleRes = R.string.builtin_contacts_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(specSection(0, AppExtrasSpecs.contactsSpecs())),
            ),
            CatalogPage(
                id = "app.mms",
                titleRes = R.string.b3_page_mms_title,
                parentId = KEY_SYSTEM_APPS,
                sections = appSections(AppSpecPage.Mms),
            ),

            // 智能服务
            CatalogPage(
                id = "app.voiceassist",
                titleRes = R.string.app_voice_assist_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(
                    keySection(R.string.section_screen_recognition, KEY_SR_ANIMATION_RADIUS),
                    keySection(
                        R.string.section_voice_assist_wakeup,
                        KEY_LONG_PRESS_HOME_INTENT_BALL,
                        KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT,
                    ),
                    keySection(
                        R.string.voice_assist_section_b3,
                        VoiceAssistB3Keys.REMOVE_SCREEN_TRANSLATION_AI_MARK,
                        VoiceAssistB3Keys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST,
                    ),
                ),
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

            // 内容与生活
            CatalogPage(
                id = "app.browser",
                titleRes = R.string.app_browser_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(
                    CatalogSection(R.string.browser_section_b3, browser.drop(9)),
                ),
            ),
            CatalogPage(
                id = "app.themewallpaper",
                titleRes = R.string.app_theme_wallpaper_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(
                    CatalogSection(0, canonical(AppSpecs.sections(AppSpecPage.ThemeWallpaper)[0].specs)),
                ),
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
                sections = listOf(CatalogSection(creationHealth[1].titleRes, canonical(creationHealth[1].specs))),
            ),
            CatalogPage(
                id = "app.community",
                titleRes = R.string.app_community_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(CatalogSection(0, canonical(remoteCommunity[1].specs))),
            ),

            // 应用与游戏
            CatalogPage(
                id = "app.market",
                titleRes = R.string.b3_page_market_title,
                parentId = KEY_SYSTEM_APPS,
                sections = appSections(AppSpecPage.Market),
            ),
            CatalogPage(
                id = "app.gamecenter",
                titleRes = R.string.app_game_center_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(CatalogSection(remoteCommunity[2].titleRes, canonical(remoteCommunity[2].specs))),
            ),
            CatalogPage(
                id = "app.barrage",
                titleRes = R.string.extra_barrage_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(specSection(0, AppExtrasSpecs.barrageSpecs())),
            ),

            // 备份与迁移
            CatalogPage(
                id = "app.backup",
                titleRes = R.string.app_backup_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(CatalogSection(0, canonical(backupCloud[0].specs.take(1)))),
            ),
            CatalogPage(
                id = "app.cloudservice",
                titleRes = R.string.app_cloudservice_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(CatalogSection(0, canonical(backupCloud[0].specs.drop(1)))),
            ),
            CatalogPage(
                id = "app.huanji",
                titleRes = R.string.app_huanji_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(CatalogSection(backupCloud[1].titleRes, canonical(backupCloud[1].specs))),
            ),

            // 系统组件
            CatalogPage(
                id = "app.securitycenter",
                titleRes = R.string.app_security_center_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(
                    keySection(
                        R.string.section_notifications,
                        KEY_FAST_CHARGE_ENTER,
                        KEY_FAST_CHARGE_EXIT,
                    ),
                    keySection(R.string.section_toolbox, KEY_TOOLBOX_SIDEBAR_GLASS),
                ),
            ),
            CatalogPage(
                id = "app.guardprovider",
                titleRes = R.string.b3_page_guardprovider_title,
                parentId = KEY_SYSTEM_APPS,
                sections = appSections(AppSpecPage.GuardProvider),
            ),
            CatalogPage(
                id = "app.trustservice",
                titleRes = R.string.app_trustservice_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(CatalogSection(0, canonical(AppSpecs.sections(AppSpecPage.SecurityAuth)[3].specs))),
            ),
            CatalogPage(
                id = "app.analytics",
                titleRes = R.string.extra_analytics_title,
                parentId = KEY_SYSTEM_APPS,
                sections = listOf(specSection(0, AppExtrasSpecs.analyticsSpecs())),
            ),
        )
    }

    private fun systemAppGroups(): List<CatalogAppGroup> = listOf(
        CatalogAppGroup(
            R.string.system_apps_group_media,
            listOf(
                CatalogAppRow("app.camera", R.string.app_camera_title, "com.android.camera"),
                CatalogAppRow("app.mediaeditor", R.string.b3_page_mediaeditor_title, "com.miui.mediaeditor"),
                CatalogAppRow("app.creation", R.string.app_creation_title, "com.miui.creation"),
                CatalogAppRow("app.screenshot", R.string.b3_page_screenshot_title, "com.miui.screenshot"),
                CatalogAppRow("app.screenrecorder", R.string.b3_page_screenrecorder_title, "com.miui.screenrecorder"),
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
                CatalogAppRow("app.mms", R.string.b3_page_mms_title, "com.android.mms"),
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
                CatalogAppRow("app.market", R.string.b3_page_market_title, "com.xiaomi.market"),
                CatalogAppRow("app.gamecenter", R.string.app_game_center_title, "com.miui.securityadd"),
                CatalogAppRow("app.barrage", R.string.extra_barrage_title, "com.xiaomi.barrage"),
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
                CatalogAppRow("app.guardprovider", R.string.b3_page_guardprovider_title, "com.miui.guardprovider"),
                CatalogAppRow("app.trustservice", R.string.app_trustservice_title, "com.xiaomi.trustservice"),
                CatalogAppRow("app.analytics", R.string.extra_analytics_title, "com.miui.analytics"),
            ),
        ),
    )
}
