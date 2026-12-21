package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openAppSubPage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.screen.features.packageinstaller.PackageInstallerFeature
import cn.ianzb.hyperrefine.hook.assistant.AssistantKeys
import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.connect.BluetoothHighestSampleRateHook
import cn.ianzb.hyperrefine.hook.connect.BluetoothAudioLoad
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.connect.MirrorKeys
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.miuix.MiuixAppLoad
import cn.ianzb.hyperrefine.hook.miuix.TopBarKeys
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.passkey.PasskeyKeys
import cn.ianzb.hyperrefine.hook.phrase.PhraseReorderKeys
import cn.ianzb.hyperrefine.hook.systemserver.DarkModeScheduleKeys
import cn.ianzb.hyperrefine.hook.systemui.AodBatteryStyleHook
import cn.ianzb.hyperrefine.hook.systemui.AodBottomIconsHook
import cn.ianzb.hyperrefine.hook.systemui.AodFullScreenKeepHook
import cn.ianzb.hyperrefine.hook.systemui.CcTileTiltHook
import cn.ianzb.hyperrefine.hook.systemui.FiveGSwitchHook
import cn.ianzb.hyperrefine.hook.systemui.VolumeBarKeys
import cn.ianzb.hyperrefine.hook.systemui.VolumeTimerHook
import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.systemui.radius.CcRadiusKeys
import cn.ianzb.hyperrefine.hook.systemui.SplitScreenKeys
import cn.ianzb.hyperrefine.hook.systemui.wallpaper.WallpaperDimKeys
import cn.ianzb.hyperrefine.hook.sogou.SogouImeKeys
import cn.ianzb.hyperrefine.hook.voiceassist.ScreenRecognitionRadiusHook
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionsPage
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSubPage
import cn.ianzb.hyperrefine.ui.component.pref.FIRST_SEARCH_SECTION

/**
 * 功能页：模块全部功能入口。
 *
 * 一级分类：系统界面（状态栏与通知 / 控制中心 / 音量与声音 / 锁屏与显示 / 多任务与桌面）、
 * 设备与应用（设备互联 / 应用增强）。页面布局由通用组件 [HookOptionsPage] 提供。
 */
@Composable
fun FeaturesPageView(
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
    pendingSearchKey: String? = null,
    onSearchKeyHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val specs = remember { featureSpecs() }
    val sections = remember(specs) {
        listOf(
            HookSection(
                titleRes = R.string.feature_system_ui,
                specs = listOf(
                    specByKey(specs, KEY_STATUS_NOTIFICATIONS),
                    specByKey(specs, KEY_CONTROL_CENTER),
                    specByKey(specs, KEY_VOLUME_SOUND),
                    specByKey(specs, KEY_LOCK_DISPLAY),
                    specByKey(specs, KEY_MULTITASK_HOME),
                ),
            ),
            HookSection(
                titleRes = R.string.feature_group_device_apps,
                specs = listOf(
                    specByKey(specs, KEY_DEVICE_CONNECT),
                    specByKey(specs, KEY_APP_ENHANCEMENTS),
                ),
            ),
        )
    }
    // 每个一级入口都是分类页；通过嵌套 subPages 让搜索直达多级功能。
    val subPages = remember(specs, context, openInHost) {
        listOf(
            HookSubPage(
                titleRes = R.string.category_status_notifications,
                specs = listOf(
                    specByKey(specs, KEY_STATUS_BAR),
                    specByKey(specs, KEY_STATUS_BAR_CAPSULE),
                    specByKey(specs, KEY_NOTIFICATIONS),
                ),
                onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.StatusNotifications, key) },
                subPages = listOf(
                    HookSubPage(
                        titleRes = R.string.sb_icon_title,
                        specs = statusBarSpecs(specs),
                        onOpen = { key ->
                            val component = if (key == StatusBarKeys.WIFI_ACTIVITY) {
                                StatusBarIconRegistry.WIFI
                            } else {
                                StatusBarIconRegistry.MOBILE
                            }
                            openDetail(context, openInHost, component, key)
                        },
                    ),
                    HookSubPage(
                        titleRes = R.string.capsule_title,
                        specs = capsuleSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Capsule, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.notifications_enhance_title,
                        specs = notificationSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Notifications, key) },
                    ),
                ),
            ),
            HookSubPage(
                titleRes = R.string.feature_control_center,
                specs = listOf(
                    specByKey(specs, KEY_GLASS),
                    specByKey(specs, KEY_CC_RADIUS),
                    specByKey(specs, CcTileTiltHook.KEY),
                    specByKey(specs, PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)),
                    specByKey(specs, KEY_FIVE_G),
                ),
                onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.ControlCenter, key) },
                subPages = listOf(
                    HookSubPage(
                        titleRes = R.string.feature_glass,
                        specs = glassSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Glass, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.cc_radius_title,
                        specs = cornerRadiusSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.CornerRadius, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.appearance_cc_brightness,
                        specs = locationSpecs(specs, PercentLocation.CC_BRIGHTNESS),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.CcBrightness, key) },
                    ),
                ),
            ),
            HookSubPage(
                titleRes = R.string.category_volume_sound,
                specs = listOf(
                    specByKey(specs, PercentLocation.entryKey(PercentLocation.CC_VOLUME)),
                    specByKey(specs, PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)),
                    specByKey(specs, KEY_APP_VOLUME),
                    specByKey(specs, KEY_VOLUME_BAR_LAYOUT),
                    specByKey(specs, BluetoothHighestSampleRateHook.KEY),
                ),
                onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.VolumeSound, key) },
                subPages = listOf(
                    HookSubPage(
                        titleRes = R.string.appearance_cc_volume,
                        specs = locationSpecs(specs, PercentLocation.CC_VOLUME),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.CcVolume, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.appearance_side_volume,
                        specs = locationSpecs(specs, PercentLocation.SIDE_VOLUME),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.SideVolume, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.app_volume_section,
                        specs = appVolumeSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.AppVolume, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.volume_bar_layout_title,
                        specs = volumeBarLayoutSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.VolumeBarLayout, key) },
                    ),
                ),
            ),
            HookSubPage(
                titleRes = R.string.category_lock_display,
                specs = listOf(
                    specByKey(specs, KEY_AOD),
                    specByKey(specs, KEY_WALLPAPER),
                    specByKey(specs, KEY_DARK_MODE_SCHEDULE),
                ),
                onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.LockDisplay, key) },
                subPages = listOf(
                    HookSubPage(
                        titleRes = R.string.aod_page_title,
                        specs = aodSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Aod, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.wallpaper_dim_title,
                        specs = wallpaperSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Wallpaper, key) },
                    ),
                ),
            ),
            HookSubPage(
                titleRes = R.string.category_multitask_home,
                specs = listOf(
                    specByKey(specs, HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE),
                    specByKey(specs, HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD),
                    specByKey(specs, KEY_ASSISTANT),
                    specByKey(specs, KEY_WINDOW_MANAGER),
                ),
                onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.MultitaskHome, key) },
                subPages = listOf(
                    HookSubPage(
                        titleRes = R.string.feature_assistant,
                        specs = assistantSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Assistant, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.section_split_window,
                        specs = windowManagerSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.WindowManager, key) },
                    ),
                ),
            ),
            HookSubPage(
                titleRes = R.string.device_connect,
                specs = listOf(
                    specByKey(specs, KEY_CROSS_DEVICE),
                    specByKey(specs, KEY_DEVICE_CENTER),
                    specByKey(specs, KEY_MIRROR),
                ),
                onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.DeviceConnect, key) },
                subPages = listOf(
                    HookSubPage(
                        titleRes = R.string.section_connect_features,
                        specs = crossDeviceSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.CrossDevice, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.section_device_center,
                        specs = deviceCenterSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.DeviceCenter, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.mirror_page_title,
                        specs = mirrorSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Mirror, key) },
                    ),
                ),
            ),
            HookSubPage(
                titleRes = R.string.category_app_enhancements,
                specs = listOf(
                    specByKey(specs, KEY_TOP_BAR_BLUR),
                    specByKey(specs, KEY_APP_FONT),
                    specByKey(specs, KEY_IME),
                    specByKey(specs, KEY_VOICE_ASSIST),
                    specByKey(specs, KEY_BROWSER),
                    specByKey(specs, KEY_SECURITY_CENTER),
                    specByKey(specs, KEY_PASSKEY),
                    specByKey(specs, PackageInstallerFeature.ENTRY_KEY),
                ),
                onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.AppEnhancements, key) },
                subPages = listOf(
                    HookSubPage(
                        titleRes = R.string.feature_top_bar_blur,
                        specs = topBarSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.TopBarBlur, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.feature_app_font,
                        specs = listOf(specByKey(specs, KEY_APP_FONT)),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.AppFont, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.ime_title,
                        specs = listOf(
                            specByKey(specs, KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL),
                            specByKey(specs, KEY_VOICE_ASSIST_IME_MATERIAL_OPACITY),
                            specByKey(specs, KEY_SOGOU_IME_GLASS),
                            specByKey(specs, KEY_SOGOU_IME_BLUR_RADIUS),
                            specByKey(specs, KEY_SOGOU_IME_CORNER_RADIUS),
                            specByKey(specs, KEY_PHRASE_REORDER),
                        ),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Ime, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.section_voice_assist,
                        specs = voiceAssistSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.VoiceAssist, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.section_browser,
                        specs = browserSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Browser, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.section_security_center,
                        specs = securityCenterSpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.SecurityCenter, key) },
                    ),
                    HookSubPage(
                        titleRes = R.string.section_passkey,
                        specs = passkeySpecs(specs),
                        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.Passkey, key) },
                    ),
                    PackageInstallerFeature.searchPage(context, openInHost),
                ),
            ),
        )
    }

    fun openEntry(spec: OptionSpec, searchTarget: String? = null) {
        when (spec.key) {
            KEY_STATUS_NOTIFICATIONS ->
                openAppSubPage(context, openInHost, AppSubPage.StatusNotifications, searchTarget)
            KEY_CONTROL_CENTER ->
                openAppSubPage(context, openInHost, AppSubPage.ControlCenter, searchTarget)
            KEY_VOLUME_SOUND ->
                openAppSubPage(context, openInHost, AppSubPage.VolumeSound, searchTarget)
            KEY_LOCK_DISPLAY ->
                openAppSubPage(context, openInHost, AppSubPage.LockDisplay, searchTarget)
            KEY_MULTITASK_HOME ->
                openAppSubPage(context, openInHost, AppSubPage.MultitaskHome, searchTarget)
            KEY_DEVICE_CONNECT ->
                openAppSubPage(context, openInHost, AppSubPage.DeviceConnect, searchTarget)
            KEY_APP_ENHANCEMENTS ->
                openAppSubPage(context, openInHost, AppSubPage.AppEnhancements, searchTarget)
        }
    }

    HookOptionsPage(
        title = stringResource(R.string.tab_features),
        sections = sections,
        subPages = subPages,
        isBlurEnabled = isBlurEnabled,
        extraBottomPadding = extraBottomPadding,
        onArrowClick = { openEntry(it) },
        onSearchEntryClick = { openEntry(it, FIRST_SEARCH_SECTION) },
        topBarActions = {
            QuickActionsAction(
                listOf(
                    "com.android.systemui",
                    "com.miui.securitycenter",
                    "com.milink.service",
                    "com.xiaomi.mirror",
                    AppVolumeKeys.TARGET_PACKAGE,
                    AssistantKeys.TARGET_PACKAGE,
                    *MiuixAppLoad.MIUIX_PACKAGES.toTypedArray(),
                    BrowserKeys.PKG_MISHARE,
                    BrowserKeys.PKG_AI_ENGINE,
                    BrowserKeys.PKG_VOICE_ASSIST,
                    BrowserKeys.PKG_MARKET,
                    BrowserKeys.PKG_CONTENT_CATCHER,
                    BrowserKeys.PKG_AI_VISION,
                    PasskeyKeys.TARGET_SCANNER,
                )
            )
        },
        externalSearchKey = pendingSearchKey,
        onExternalSearchHandled = onSearchKeyHandled,
    )
}

const val KEY_STATUS_NOTIFICATIONS = "feature_status_notifications"
const val KEY_CONTROL_CENTER = "feature_control_center"
const val KEY_VOLUME_SOUND = "feature_volume_sound"
const val KEY_LOCK_DISPLAY = "feature_lock_display"
const val KEY_MULTITASK_HOME = "feature_multitask_home"
const val KEY_CROSS_DEVICE = "feature_cross_device"
const val KEY_MIRROR = "feature_mirror"
const val KEY_APP_ENHANCEMENTS = "feature_app_enhancements"
const val KEY_APP_FONT = "feature_app_font"
const val KEY_TOP_BAR_BLUR = "feature_top_bar_blur"
const val KEY_IME = "feature_ime"
const val KEY_WINDOW_MANAGER = "feature_window_manager"
const val KEY_GLASS = "feature_glass"
const val KEY_VOLUME_BAR_LAYOUT = "feature_volume_bar_layout"
const val KEY_DEVICE_CENTER = "feature_device_center"
const val KEY_APP_VOLUME = "feature_app_volume"
const val KEY_DEVICE_CENTER_HIDE_MORE = "device_center_hide_more"
const val KEY_DEVICE_CENTER_FAST_LOAD = "device_center_fast_load"
const val KEY_DEVICE_CENTER_LANDSCAPE_RIGHT = "device_center_landscape_right"
const val KEY_DEVICE_CENTER_SHRINK_HIT_AREA = "device_center_shrink_hit_area"
const val KEY_DEVICE_CENTER_CARD_GLASS = "device_center_card_glass"
const val KEY_SECURITY_CENTER = "feature_security_center"
const val KEY_DEVICE_CONNECT = "feature_device_connect"
const val KEY_PASSKEY = "feature_passkey"
const val KEY_BROWSER = "feature_browser"
const val KEY_AOD = "feature_aod"
const val KEY_WALLPAPER = "feature_wallpaper"
const val KEY_DARK_MODE_SCHEDULE = DarkModeScheduleKeys.IMMEDIATE
const val KEY_FIVE_G = FiveGSwitchHook.KEY
const val KEY_AOD_BATTERY = AodBatteryStyleHook.KEY
const val KEY_AOD_FULL = AodFullScreenKeepHook.KEY
const val KEY_AOD_BOTTOM_ICONS = AodBottomIconsHook.KEY
const val KEY_WALLPAPER_DIM = WallpaperDimKeys.ENABLED
const val KEY_WALLPAPER_DIM_AMOUNT = WallpaperDimKeys.AMOUNT
const val KEY_WALLPAPER_DIM_LOCK_AMOUNT = WallpaperDimKeys.LOCK_AMOUNT
const val KEY_WALLPAPER_DIM_GLASS = WallpaperDimKeys.GLASS_ENABLED
const val KEY_CLIPBOARD_SYNC_BOOST = ConnectKeys.CLIPBOARD_SYNC_BOOST
const val KEY_SR_ANIMATION_RADIUS = ScreenRecognitionRadiusHook.KEY
const val KEY_LONG_PRESS_HOME_INTENT_BALL = VoiceAssistKeys.LONG_PRESS_HOME_INTENT_BALL
const val KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT = VoiceAssistKeys.DOUBLE_CLICK_CHAT_FULL_EFFECT
const val KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL = VoiceAssistImeKeys.GLOBAL_MATERIAL
const val KEY_VOICE_ASSIST_IME_MATERIAL_OPACITY = VoiceAssistImeKeys.MATERIAL_OPACITY
const val KEY_SOGOU_IME_GLASS = SogouImeKeys.GLASS
const val KEY_SOGOU_IME_BLUR_RADIUS = SogouImeKeys.BLUR_RADIUS
const val KEY_SOGOU_IME_CORNER_RADIUS = SogouImeKeys.CORNER_RADIUS
const val KEY_PHRASE_REORDER = PhraseReorderKeys.ENABLED
const val KEY_VOICE_ASSIST = "feature_voice_assist"
const val KEY_ASSISTANT = "feature_assistant"
const val KEY_CC_RADIUS = "feature_cc_radius"
const val KEY_TOOLBOX_SIDEBAR_GLASS = "security_center_toolbox_sidebar_glass"
const val KEY_FAST_CHARGE_ENTER = "security_center_fast_charge_enter_notify"
const val KEY_FAST_CHARGE_EXIT = "security_center_fast_charge_exit_notify"
const val SIDE_INSIDE_KEY = "side_volume_inside"
const val SIDE_LONGPRESS_KEY = AppVolumeKeys.SIDE_LONGPRESS

/** 位置标识：与配置键前缀一致。 */
object PercentLocation {
    const val CC_VOLUME = "cc_volume"
    const val CC_BRIGHTNESS = "cc_brightness"
    const val SIDE_VOLUME = "side_volume"

    fun all(): List<String> = listOf(CC_VOLUME, CC_BRIGHTNESS, SIDE_VOLUME)

    fun masterKey(location: String): String = "${location}_percent"

    fun positionKey(location: String): String = "${location}_position"

    fun entryKey(location: String): String = "appearance_$location"
}

private fun specByKey(specs: List<OptionSpec>, key: String): OptionSpec =
    specs.first { it.key == key }

/** 各位置页面内（三级页面）的配置项，用于多级搜索直达。 */
private fun locationSpecs(specs: List<OptionSpec>, location: String): List<OptionSpec> {
    val keys = mutableListOf(
        PercentLocation.masterKey(location),
        PercentLocation.positionKey(location),
        "${location}_font_size",
        "${location}_font_weight",
        "${location}_follow_icon",
    )
    if (location == PercentLocation.SIDE_VOLUME) {
        keys += SIDE_INSIDE_KEY
        keys += SIDE_LONGPRESS_KEY
        keys += AppVolumeKeys.HIDE_RINGER
        keys += AppVolumeKeys.HIDE_DND
    }
    return keys.map { specByKey(specs, it) }
}

/** 控制中心「圆角调整」二级页内的配置项，用于功能页搜索直达。 */
private fun cornerRadiusSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    buildList {
        add(specByKey(specs, CcRadiusKeys.MASTER))
        add(specByKey(specs, CcRadiusKeys.COMPONENT))
        add(specByKey(specs, CcRadiusKeys.BACKGROUND))
        CcRadiusKeys.ITEMS.forEach { add(specByKey(specs, CcRadiusKeys.valueKey(it))) }
    }

/** 柔光玻璃二级页内的配置项，用于功能页搜索直达。 */
private fun glassSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, CcGlassKeys.MASTER),
        specByKey(specs, CcGlassKeys.CARD_PRESS_LIGHT),
        specByKey(specs, CcGlassKeys.THEME_MATERIAL),
    ) + glassScenes.keys.map { specByKey(specs, it) }

internal val glassScenes = linkedMapOf(
    CcGlassKeys.BRIGHTNESS to R.string.cc_glass_brightness,
    CcGlassKeys.NETWORK to R.string.cc_glass_network,
    CcGlassKeys.MEDIA to R.string.cc_glass_media,
    CcGlassKeys.NOTIFICATION_MEDIA to R.string.cc_glass_notification_media,
    CcGlassKeys.CC_VOLUME to R.string.cc_glass_cc_volume,
    CcGlassKeys.SIDE_VOLUME to R.string.cc_glass_side_volume,
    CcGlassKeys.DEVICE_CENTER to R.string.cc_glass_device_center,
    CcGlassKeys.DEVICE_CARD to R.string.cc_glass_device_card,
)

/** 顶栏渐变二级页内的配置项，用于功能页搜索直达。 */
fun topBarSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, TopBarKeys.KEY),
        specByKey(specs, TopBarKeys.STRENGTH),
        specByKey(specs, TopBarKeys.OPACITY),
        specByKey(specs, TopBarKeys.MULTI_BLUR),
        specByKey(specs, TopBarKeys.MULTI_BLUR_FALLBACK),
        specByKey(specs, TopBarKeys.ADVANCED),
        specByKey(specs, TopBarKeys.ADVANCED_NOTES),
        specByKey(specs, TopBarKeys.ADVANCED_SOUND_RECORDER),
        specByKey(specs, TopBarKeys.ADVANCED_CALCULATOR),
        specByKey(specs, TopBarKeys.ADVANCED_FILE_EXPLORER),
    )

/** 融合设备中心二级页内的配置项，用于功能页搜索直达。 */
private fun deviceCenterSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, KEY_DEVICE_CENTER_FAST_LOAD),
        specByKey(specs, KEY_DEVICE_CENTER_HIDE_MORE),
        specByKey(specs, KEY_DEVICE_CENTER_SHRINK_HIT_AREA),
        specByKey(specs, KEY_DEVICE_CENTER_CARD_GLASS),
        specByKey(specs, ConnectKeys.SMART_HOME_CARD_ANIMATION),
        specByKey(specs, KEY_DEVICE_CENTER_LANDSCAPE_RIGHT),
    )

/** 「分屏与窗口」二级页内的配置项，用于功能页搜索直达。 */
private fun windowManagerSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, SplitScreenKeys.UNLOCK_DIRECTION),
        specByKey(specs, SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM),
        specByKey(specs, SplitScreenKeys.MULTIPLE_SPLIT_MAX_STAGES),
        specByKey(specs, SplitScreenKeys.MULTIPLE_SPLIT_FREE_RATIO),
        specByKey(specs, SplitScreenKeys.SINGLE_SPLIT_FREE_RATIO),
        specByKey(specs, SplitScreenKeys.SPLIT_FREE_RATIO_GLOBAL),
        specByKey(specs, SplitScreenKeys.SPLIT_RATIO_MEMORY),
        specByKey(specs, SplitScreenKeys.SPLIT_PEEK_TRANSITION),
        specByKey(specs, SplitScreenKeys.CAPTION_BOTH_DIRECTIONS),
        specByKey(specs, SplitScreenKeys.DISABLE_CORNER_FREEFORM),
        specByKey(specs, SplitScreenKeys.FREEFORM_FREE_RATIO),
    )

/** 「息屏显示」二级页内的配置项，用于功能页搜索直达。 */
internal fun aodSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, KEY_AOD_FULL),
        specByKey(specs, KEY_AOD_BATTERY),
        specByKey(specs, KEY_AOD_BOTTOM_ICONS),
    )

/** 「壁纸压暗」二级页内的配置项，用于功能页搜索直达。 */
internal fun wallpaperSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, KEY_WALLPAPER_DIM),
        specByKey(specs, KEY_WALLPAPER_DIM_AMOUNT),
        specByKey(specs, KEY_WALLPAPER_DIM_LOCK_AMOUNT),
        specByKey(specs, KEY_WALLPAPER_DIM_GLASS),
    )

/** 多应用音量二级页内的配置项，用于功能页搜索直达。 */
private fun appVolumeSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, AppVolumeKeys.ENTRY),
        specByKey(specs, AppVolumeKeys.ENTRY_VISIBILITY),
        specByKey(specs, AppVolumeKeys.HIDE_FLOAT),
        specByKey(specs, AppVolumeKeys.AUTO_SHOW),
        specByKey(specs, AppVolumeKeys.HEIGHT_AUTO),
        specByKey(specs, AppVolumeKeys.HEIGHT_PERCENT),
        specByKey(specs, AppVolumeKeys.HIDE_PANEL_BG),
        specByKey(specs, VolumeBarKeys.AUTO_BALANCE_PORTRAIT),
        specByKey(specs, VolumeBarKeys.AUTO_BALANCE_LANDSCAPE),
    )

/** 「音量条布局」二级页内的配置项，用于功能页搜索直达。 */
private fun volumeBarLayoutSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, VolumeTimerHook.KEY),
        specByKey(specs, VolumeTimerHook.MINUTES),
        specByKey(specs, VolumeBarKeys.PANEL_BG),
        specByKey(specs, VolumeBarKeys.PANEL_PAD_VERTICAL),
        specByKey(specs, VolumeBarKeys.PANEL_PAD_HORIZONTAL),
        specByKey(specs, VolumeBarKeys.REMOVE_SHADOW),
        specByKey(specs, VolumeBarKeys.BAR_SIZE),
        specByKey(specs, VolumeBarKeys.BAR_HEIGHT),
        specByKey(specs, VolumeBarKeys.BAR_WIDTH),
        specByKey(specs, VolumeBarKeys.BUTTON_STYLE),
        specByKey(specs, VolumeBarKeys.BUTTON_WIDTH),
        specByKey(specs, VolumeBarKeys.BUTTON_HEIGHT),
        specByKey(specs, VolumeBarKeys.BUTTON_RADIUS),
        specByKey(specs, VolumeBarKeys.SPACING),
        specByKey(specs, VolumeBarKeys.COLUMN_SPACING),
        specByKey(specs, VolumeBarKeys.SIDE_POS),
        specByKey(specs, VolumeBarKeys.SIDE_POS_PORTRAIT),
        specByKey(specs, VolumeBarKeys.SIDE_POS_LANDSCAPE),
        specByKey(specs, VolumeBarKeys.L2_POS),
        specByKey(specs, VolumeBarKeys.L2_POS_PORTRAIT),
        specByKey(specs, VolumeBarKeys.L2_POS_LANDSCAPE),
    )

/** 安全服务二级页内的配置项，用于功能页搜索直达。 */
private fun securityCenterSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, KEY_FAST_CHARGE_ENTER),
        specByKey(specs, KEY_FAST_CHARGE_EXIT),
        specByKey(specs, KEY_TOOLBOX_SIDEBAR_GLASS),
    )

/** 「跨设备流转」二级页内的配置项，用于功能页搜索直达。 */
fun crossDeviceSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, ConnectKeys.CROSS_DEVICE_NOTIFICATION),
        specByKey(specs, ConnectKeys.PORTRAIT_STREAMING),
        specByKey(specs, ConnectKeys.MILINK_MULTI_CHANNEL),
        specByKey(specs, ConnectKeys.DISCOVERY_FREQUENCY),
        specByKey(specs, ConnectKeys.CLIPBOARD_SYNC_BOOST),
    )

/** 「妙享桌面」二级页内的配置项，用于功能页搜索直达。 */
fun mirrorSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, MirrorKeys.FLOATING_WINDOW),
        specByKey(specs, MirrorKeys.FLOATING_RADIUS),
        specByKey(specs, MirrorKeys.HIDE_POLE),
        specByKey(specs, MirrorKeys.MINIMIZE_ON_SHADE),
        specByKey(specs, MirrorKeys.REFRESH_RATE),
        specByKey(specs, MirrorKeys.REFRESH_RATE_VALUE),
    )

/** 「超级小爱」二级页内的配置项，用于功能页搜索直达。 */
private fun voiceAssistSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    listOf(
        specByKey(specs, KEY_SR_ANIMATION_RADIUS),
        specByKey(specs, KEY_LONG_PRESS_HOME_INTENT_BALL),
        specByKey(specs, KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT),
    )

/** 密码二级页内的配置项，用于功能页搜索直达。 */
fun passkeySpecs(specs: List<OptionSpec>): List<OptionSpec> = listOf(
    specByKey(specs, PasskeyKeys.MASTER),
    specByKey(specs, PasskeyKeys.SYSTEM_SERVER),
    specByKey(specs, PasskeyKeys.SETTINGS),
    specByKey(specs, PasskeyKeys.BLOCK_SECURITY_CENTER),
    specByKey(specs, PasskeyKeys.SCANNER),
)

/** 负一屏二级页内的配置项，用于功能页搜索直达。 */
fun assistantSpecs(specs: List<OptionSpec>): List<OptionSpec> = listOf(
    specByKey(specs, AssistantKeys.MASK_ALPHA_ZERO),
    specByKey(specs, AssistantKeys.FORCE_REVERSE_MERGE),
    specByKey(specs, AssistantKeys.MASK_BUFFER),
    specByKey(specs, AssistantKeys.OPEN_ANIM),
    specByKey(specs, AssistantKeys.RETURN_FLIGHT),
    specByKey(specs, AssistantKeys.TRAVEL_GLASS),
    specByKey(specs, AssistantKeys.REMOTE_ANIM_PERMISSION),
)

private fun assistantFeatureSpecs(): List<OptionSpec> = listOf(
    OptionSpec(
        key = KEY_ASSISTANT,
        type = OptionType.ARROW,
        titleRes = R.string.feature_assistant,
        experimental = true,
    ),
    OptionSpec(
        key = AssistantKeys.MASK_ALPHA_ZERO, type = OptionType.SWITCH,
        titleRes = R.string.assistant_mask_alpha_zero,
        summaryRes = R.string.assistant_mask_alpha_zero_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.FORCE_REVERSE_MERGE, type = OptionType.SWITCH,
        titleRes = R.string.assistant_force_reverse_merge,
        summaryRes = R.string.assistant_force_reverse_merge_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.MASK_BUFFER, type = OptionType.SWITCH,
        titleRes = R.string.assistant_mask_buffer,
        summaryRes = R.string.assistant_mask_buffer_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.OPEN_ANIM, type = OptionType.SWITCH,
        titleRes = R.string.assistant_open_anim,
        summaryRes = R.string.assistant_open_anim_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.RETURN_FLIGHT, type = OptionType.SWITCH,
        titleRes = R.string.assistant_return_flight,
        summaryRes = R.string.assistant_return_flight_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE),
        dependsOn = AssistantKeys.OPEN_ANIM, showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.TRAVEL_GLASS, type = OptionType.SWITCH,
        titleRes = R.string.assistant_travel_glass,
        summaryRes = R.string.assistant_travel_glass_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.REMOTE_ANIM_PERMISSION, type = OptionType.SWITCH,
        titleRes = R.string.assistant_remote_anim_permission,
        summaryRes = R.string.assistant_remote_anim_permission_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE), showStatus = true,
    ),
)

/** 浏览器二级页内的配置项，用于功能页搜索直达。 */
fun browserSpecs(specs: List<OptionSpec>): List<OptionSpec> = listOf(
    specByKey(specs, BrowserKeys.MASTER),
    specByKey(specs, BrowserKeys.INTENT_INTERCEPT),
    specByKey(specs, BrowserKeys.FAKE_INSTALLED),
    specByKey(specs, BrowserKeys.PENDING_INTENT),
    specByKey(specs, BrowserKeys.NOTIFICATION_ICON),
    specByKey(specs, BrowserKeys.MISHARE),
    specByKey(specs, BrowserKeys.VOICE_ASSIST),
    specByKey(specs, BrowserKeys.COPY_DIRECT),
    specByKey(specs, BrowserKeys.ROUTER_SETTINGS),
)

/** 按键取功能配置项（供各功能子页复用同一份声明）。 */
fun featureSpec(key: String): OptionSpec =
    featureSpecs().first { it.key == key }

/** 功能页的全部配置项（App 启动时注册，供全局搜索与作用域申请使用）。 */
internal fun featureSpecs(): List<OptionSpec> {
    val systemUi = listOf("com.android.systemui")
    val securityCenter = listOf("com.miui.securitycenter")
    // 设备互联三项目标包：任一功能开启都同时申请 MiLink 与小米互联，避免 mirror 未授权导致流转/竖屏失效。
    val connect = listOf("com.milink.service", "com.xiaomi.mirror")
    // 妙享桌面增强只作用于小米互联。
    val mirror = listOf("com.xiaomi.mirror")
    // 顶栏渐变作用于设置 / 短信 / 联系人等 MIUIX 应用。
    val miuixApps = MiuixAppLoad.MIUIX_PACKAGES
    // 密码：设置 / 安全中心 / 扫描器（system_server 部分随设备重启生效，不在此申请）。
    val passkeyTargets = listOf(
        PasskeyKeys.TARGET_SETTINGS,
        PasskeyKeys.TARGET_SECURITY_CENTER,
        PasskeyKeys.TARGET_SCANNER,
    )
    // 浏览器：小米互传 / AI 引擎 / 超级小爱 / 设置 / 应用商店 / 内容捕手 / AI 视觉助手。
    val browserTargets = listOf(
        BrowserKeys.PKG_MISHARE,
        BrowserKeys.PKG_AI_ENGINE,
        BrowserKeys.PKG_VOICE_ASSIST,
        BrowserKeys.PKG_SETTINGS,
        BrowserKeys.PKG_MARKET,
        BrowserKeys.PKG_CONTENT_CATCHER,
        BrowserKeys.PKG_AI_VISION,
    )
    val specs = mutableListOf(
        OptionSpec(
            key = KEY_STATUS_NOTIFICATIONS,
            type = OptionType.ARROW,
            titleRes = R.string.category_status_notifications,
        ),
        OptionSpec(
            key = KEY_CONTROL_CENTER,
            type = OptionType.ARROW,
            titleRes = R.string.feature_control_center,
        ),
        OptionSpec(
            key = KEY_VOLUME_SOUND,
            type = OptionType.ARROW,
            titleRes = R.string.category_volume_sound,
        ),
        OptionSpec(
            key = KEY_LOCK_DISPLAY,
            type = OptionType.ARROW,
            titleRes = R.string.category_lock_display,
        ),
        OptionSpec(
            key = KEY_MULTITASK_HOME,
            type = OptionType.ARROW,
            titleRes = R.string.category_multitask_home,
        ),
        OptionSpec(
            key = KEY_APP_ENHANCEMENTS,
            type = OptionType.ARROW,
            titleRes = R.string.category_app_enhancements,
        ),
        OptionSpec(
            key = KEY_CROSS_DEVICE,
            type = OptionType.ARROW,
            titleRes = R.string.section_connect_features,
        ),
        OptionSpec(
            key = KEY_MIRROR,
            type = OptionType.ARROW,
            titleRes = R.string.mirror_page_title,
        ),
        OptionSpec(
            key = HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE,
            type = OptionType.SWITCH,
            titleRes = R.string.home_hide_recents_world_circulate,
            summaryRes = R.string.home_hide_recents_world_circulate_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD,
            type = OptionType.SWITCH,
            titleRes = R.string.home_show_drawer_titles_in_no_word,
            summaryRes = R.string.home_show_drawer_titles_in_no_word_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_APP_FONT,
            type = OptionType.ARROW,
            titleRes = R.string.feature_app_font,
        ),
        OptionSpec(
            key = KEY_TOP_BAR_BLUR,
            type = OptionType.ARROW,
            titleRes = R.string.feature_top_bar_blur,
        ),
        OptionSpec(
            key = KEY_IME,
            type = OptionType.ARROW,
            titleRes = R.string.ime_title,
        ),
        OptionSpec(
            key = KEY_WINDOW_MANAGER,
            type = OptionType.ARROW,
            titleRes = R.string.section_split_window,
        ),
        OptionSpec(
            key = KEY_GLASS,
            type = OptionType.ARROW,
            titleRes = R.string.feature_glass,
        ),
        OptionSpec(
            key = KEY_VOLUME_BAR_LAYOUT,
            type = OptionType.ARROW,
            titleRes = R.string.volume_bar_layout_title,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER,
            type = OptionType.ARROW,
            titleRes = R.string.section_device_center,
        ),
        OptionSpec(
            key = KEY_APP_VOLUME,
            type = OptionType.ARROW,
            titleRes = R.string.app_volume_section,
        ),
        OptionSpec(
            key = SplitScreenKeys.UNLOCK_DIRECTION,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_unlock_split_direction,
            summaryRes = R.string.sosc_unlock_split_direction_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM,
            type = OptionType.SWITCH,
            titleRes = R.string.multiple_split_stages_custom,
            summaryRes = R.string.multiple_split_stages_custom_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.MULTIPLE_SPLIT_MAX_STAGES,
            type = OptionType.SLIDER,
            titleRes = R.string.multiple_split_max_stages,
            sliderValueLabelRes = R.string.multiple_split_max_stages,
            defaultFloat = SplitScreenKeys.DEFAULT_STAGES.toFloat(),
            sliderMin = SplitScreenKeys.MIN_STAGES.toFloat(),
            sliderMax = SplitScreenKeys.MAX_STAGES.toFloat(),
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM,
        ),
        OptionSpec(
            key = SplitScreenKeys.MULTIPLE_SPLIT_FREE_RATIO,
            type = OptionType.SWITCH,
            titleRes = R.string.multiple_split_free_ratio,
            summaryRes = R.string.multiple_split_free_ratio_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SINGLE_SPLIT_FREE_RATIO,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_single_split_free_ratio,
            summaryRes = R.string.sosc_single_split_free_ratio_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SPLIT_FREE_RATIO_GLOBAL,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_split_free_ratio_global,
            summaryRes = R.string.sosc_split_free_ratio_global_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SPLIT_RATIO_MEMORY,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_split_ratio_memory,
            summaryRes = R.string.sosc_split_ratio_memory_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SPLIT_PEEK_TRANSITION,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_split_peek_transition,
            summaryRes = R.string.sosc_split_peek_transition_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.CAPTION_BOTH_DIRECTIONS,
            type = OptionType.SWITCH,
            titleRes = R.string.mulwin_caption_both_directions,
            summaryRes = R.string.mulwin_caption_both_directions_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = SplitScreenKeys.UNLOCK_DIRECTION,
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.DISABLE_CORNER_FREEFORM,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_disable_corner_freeform,
            summaryRes = R.string.sosc_disable_corner_freeform_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.FREEFORM_FREE_RATIO,
            type = OptionType.SWITCH,
            titleRes = R.string.freeform_free_ratio,
            summaryRes = R.string.freeform_free_ratio_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_HIDE_MORE,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_hide_more,
            summaryRes = R.string.device_center_hide_more_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_FAST_LOAD,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_fast_load,
            summaryRes = R.string.device_center_fast_load_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_LANDSCAPE_RIGHT,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_landscape_right,
            summaryRes = R.string.device_center_landscape_right_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PHONE),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_SHRINK_HIT_AREA,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_shrink_hit_area,
            summaryRes = R.string.device_center_shrink_hit_area_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_CARD_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_card_glass,
            summaryRes = R.string.device_center_card_glass_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.milink.service"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_AOD,
            type = OptionType.ARROW,
            titleRes = R.string.aod_page_title,
        ),
        OptionSpec(
            key = KEY_WALLPAPER,
            type = OptionType.ARROW,
            titleRes = R.string.wallpaper_dim_title,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM,
            type = OptionType.SWITCH,
            titleRes = R.string.wallpaper_dark_dim,
            summaryRes = R.string.wallpaper_dark_dim_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM_AMOUNT,
            type = OptionType.SLIDER,
            titleRes = R.string.wallpaper_dark_dim_amount,
            sliderValueLabelRes = R.string.wallpaper_dark_dim_amount,
            defaultFloat = WallpaperDimKeys.DEFAULT_AMOUNT,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = systemUi,
            dependsOn = KEY_WALLPAPER_DIM,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM_LOCK_AMOUNT,
            type = OptionType.SLIDER,
            titleRes = R.string.wallpaper_dark_dim_lock_amount,
            sliderValueLabelRes = R.string.wallpaper_dark_dim_lock_amount,
            defaultFloat = WallpaperDimKeys.DEFAULT_AMOUNT,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = systemUi,
            dependsOn = KEY_WALLPAPER_DIM,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.wallpaper_dark_dim_glass,
            summaryRes = R.string.wallpaper_dark_dim_glass_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            dependsOn = KEY_WALLPAPER_DIM,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DARK_MODE_SCHEDULE,
            type = OptionType.SWITCH,
            titleRes = R.string.dark_mode_schedule_immediate,
            summaryRes = R.string.dark_mode_schedule_immediate_summary,
            defaultBoolean = false,
            targetPackages = listOf(DarkModeScheduleKeys.TARGET),
            showStatus = true,
        ),
        OptionSpec(
            key = BluetoothHighestSampleRateHook.KEY,
            type = OptionType.SWITCH,
            titleRes = R.string.bluetooth_highest_sample_rate,
            summaryRes = R.string.bluetooth_highest_sample_rate_summary,
            targetPackages = listOf(BluetoothAudioLoad.TARGET),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_FIVE_G,
            type = OptionType.SWITCH,
            titleRes = R.string.five_g_switch,
            summaryRes = R.string.five_g_switch_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_AOD_BATTERY,
            type = OptionType.SWITCH,
            titleRes = R.string.aod_battery_style_keep,
            summaryRes = R.string.aod_battery_style_keep_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_AOD_FULL,
            type = OptionType.SWITCH,
            titleRes = R.string.aod_full_screen_keep,
            summaryRes = R.string.aod_full_screen_keep_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_AOD_BOTTOM_ICONS,
            type = OptionType.SWITCH,
            titleRes = R.string.aod_keep_bottom_icons,
            summaryRes = R.string.aod_keep_bottom_icons_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_CLIPBOARD_SYNC_BOOST,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_clipboard_sync_boost,
            summaryRes = R.string.connect_clipboard_sync_boost_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.milink.service"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_SR_ANIMATION_RADIUS,
            type = OptionType.SWITCH,
            titleRes = R.string.sr_animation_radius,
            summaryRes = R.string.sr_animation_radius_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.miui.voiceassist"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_LONG_PRESS_HOME_INTENT_BALL,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_long_press_intent_ball,
            summaryRes = R.string.voice_assist_long_press_intent_ball_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.miui.voiceassist"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_double_click_chat_full_effect,
            summaryRes = R.string.voice_assist_double_click_chat_full_effect_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.voiceassist"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_ime_global_material,
            summaryRes = R.string.voice_assist_ime_global_material_summary,
            defaultBoolean = false,
            targetPackages = listOf(VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_VOICE_ASSIST_IME_MATERIAL_OPACITY,
            type = OptionType.SLIDER,
            titleRes = R.string.voice_assist_ime_material_opacity,
            summaryRes = R.string.voice_assist_ime_material_opacity_summary,
            sliderValueLabelRes = R.string.voice_assist_ime_material_opacity,
            defaultFloat = VoiceAssistImeKeys.DEFAULT_MATERIAL_OPACITY,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 5f,
            sliderDecimals = 0,
            targetPackages = listOf(VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME),
            dependsOn = KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL,
        ),
        OptionSpec(
            key = KEY_SOGOU_IME_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.sogou_ime_glass,
            summaryRes = R.string.sogou_ime_glass_summary,
            defaultBoolean = false,
            targetPackages = listOf(SogouImeKeys.PKG_SOGOU_IME),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_SOGOU_IME_BLUR_RADIUS,
            type = OptionType.SLIDER,
            titleRes = R.string.sogou_ime_blur_radius,
            summaryRes = R.string.sogou_ime_blur_radius_summary,
            sliderValueLabelRes = R.string.sogou_ime_blur_radius,
            defaultFloat = SogouImeKeys.DEFAULT_BLUR_RADIUS,
            sliderMin = 0f,
            sliderMax = 60f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf(SogouImeKeys.PKG_SOGOU_IME),
            dependsOn = KEY_SOGOU_IME_GLASS,
        ),
        OptionSpec(
            key = KEY_SOGOU_IME_CORNER_RADIUS,
            type = OptionType.SLIDER,
            titleRes = R.string.sogou_ime_corner_radius,
            summaryRes = R.string.sogou_ime_corner_radius_summary,
            sliderValueLabelRes = R.string.sogou_ime_corner_radius,
            defaultFloat = SogouImeKeys.DEFAULT_CORNER_RADIUS,
            sliderMin = 0f,
            sliderMax = 48f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf(SogouImeKeys.PKG_SOGOU_IME),
            dependsOn = KEY_SOGOU_IME_GLASS,
        ),
        OptionSpec(
            key = KEY_PHRASE_REORDER,
            type = OptionType.SWITCH,
            titleRes = R.string.phrase_reorder_enabled,
            summaryRes = R.string.phrase_reorder_enabled_summary,
            defaultBoolean = false,
            targetPackages = listOf(PhraseReorderKeys.PKG_SOGOU_IME),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_VOICE_ASSIST,
            type = OptionType.ARROW,
            titleRes = R.string.section_voice_assist,
        ),
        OptionSpec(
            key = KEY_SECURITY_CENTER,
            type = OptionType.ARROW,
            titleRes = R.string.section_security_center,
        ),
        OptionSpec(
            key = KEY_TOOLBOX_SIDEBAR_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.toolbox_sidebar_glass,
            summaryRes = R.string.toolbox_sidebar_glass_summary,
            defaultBoolean = false,
            targetPackages = securityCenter,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_FAST_CHARGE_ENTER,
            type = OptionType.SWITCH,
            titleRes = R.string.fast_charge_notify_enter,
            summaryRes = R.string.fast_charge_notify_enter_summary,
            defaultBoolean = false,
            targetPackages = securityCenter,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_FAST_CHARGE_EXIT,
            type = OptionType.SWITCH,
            titleRes = R.string.fast_charge_notify_exit,
            summaryRes = R.string.fast_charge_notify_exit_summary,
            defaultBoolean = false,
            targetPackages = securityCenter,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CONNECT,
            type = OptionType.ARROW,
            titleRes = R.string.device_connect,
        ),
        OptionSpec(
            key = ConnectKeys.CROSS_DEVICE_NOTIFICATION,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_cross_device_notification,
            summaryRes = R.string.connect_cross_device_notification_summary,
            defaultBoolean = false,
            targetPackages = connect,
            deviceScope = setOf(DeviceType.PAD),
            showStatus = true,
        ),
        OptionSpec(
            key = ConnectKeys.PORTRAIT_STREAMING,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_portrait_streaming,
            summaryRes = R.string.connect_portrait_streaming_summary,
            defaultBoolean = false,
            targetPackages = connect,
            deviceScope = setOf(DeviceType.PAD),
            showStatus = true,
        ),
        OptionSpec(
            key = ConnectKeys.MILINK_MULTI_CHANNEL,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_milink_multi_channel,
            summaryRes = R.string.connect_milink_multi_channel_summary,
            defaultBoolean = false,
            targetPackages = connect,
            showStatus = true,
        ),
        OptionSpec(
            key = ConnectKeys.DISCOVERY_FREQUENCY,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_discovery_frequency,
            summaryRes = R.string.connect_discovery_frequency_summary,
            defaultBoolean = false,
            targetPackages = connect,
            showStatus = true,
        ),
        OptionSpec(
            key = MirrorKeys.FLOATING_WINDOW,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_floating_window,
            summaryRes = R.string.mirror_floating_window_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = MirrorKeys.FLOATING_RADIUS,
            type = OptionType.SLIDER,
            titleRes = R.string.mirror_floating_radius,
            summaryRes = R.string.mirror_floating_radius_summary,
            defaultFloat = MirrorKeys.FLOATING_RADIUS_DEFAULT.toFloat(),
            sliderMin = 0f,
            sliderMax = 60f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.cc_radius_unit,
            sliderValueLabelRes = R.string.mirror_floating_radius,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = MirrorKeys.FLOATING_WINDOW,
        ),
        OptionSpec(
            key = MirrorKeys.HIDE_POLE,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_hide_pole,
            summaryRes = R.string.mirror_hide_pole_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = MirrorKeys.FLOATING_WINDOW,
        ),
        OptionSpec(
            key = MirrorKeys.MINIMIZE_ON_SHADE,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_minimize_on_shade,
            summaryRes = R.string.mirror_minimize_on_shade_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = MirrorKeys.FLOATING_WINDOW,
        ),
        OptionSpec(
            key = MirrorKeys.REFRESH_RATE,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_refresh_rate,
            summaryRes = R.string.mirror_refresh_rate_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            showStatus = true,
        ),
        OptionSpec(
            key = MirrorKeys.REFRESH_RATE_VALUE,
            type = OptionType.DROPDOWN,
            titleRes = R.string.mirror_refresh_rate_value,
            summaryRes = R.string.mirror_refresh_rate_value_summary,
            defaultString = "120",
            entryResIds = listOf(
                R.string.mirror_refresh_rate_60,
                R.string.mirror_refresh_rate_90,
                R.string.mirror_refresh_rate_120,
            ),
            entryValues = listOf("60", "90", "120"),
            targetPackages = mirror,
            dependsOn = MirrorKeys.REFRESH_RATE,
        ),
        OptionSpec(
            key = TopBarKeys.KEY,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_gradient,
            summaryRes = R.string.top_bar_gradient_summary,
            defaultBoolean = false,
            targetPackages = miuixApps,
            showStatus = true,
        ),
        OptionSpec(
            key = TopBarKeys.STRENGTH,
            type = OptionType.SLIDER,
            titleRes = R.string.top_bar_gradient_strength,
            summaryRes = R.string.top_bar_gradient_strength_summary,
            defaultFloat = 10f,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.dp_unit,
            sliderValueLabelRes = R.string.top_bar_gradient_strength,
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.OPACITY,
            type = OptionType.SLIDER,
            titleRes = R.string.top_bar_gradient_opacity,
            summaryRes = R.string.top_bar_gradient_opacity_summary,
            defaultFloat = 100f,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.percent_unit,
            sliderValueLabelRes = R.string.top_bar_gradient_opacity,
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.MULTI_BLUR,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_multi_blur,
            summaryRes = R.string.top_bar_multi_blur_summary,
            defaultBoolean = false,
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.MULTI_BLUR_FALLBACK,
            type = OptionType.DROPDOWN,
            titleRes = R.string.top_bar_multi_blur_fallback,
            summaryRes = R.string.top_bar_multi_blur_fallback_summary,
            defaultString = TopBarKeys.FALLBACK_MASK,
            entryResIds = listOf(
                R.string.top_bar_multi_blur_fallback_mask,
                R.string.top_bar_multi_blur_fallback_none,
            ),
            entryValues = listOf(TopBarKeys.FALLBACK_MASK, TopBarKeys.FALLBACK_NONE),
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.MULTI_BLUR,
            dependsOnValue = false,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced,
            summaryRes = R.string.top_bar_advanced_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.notes", "com.miui.calculator"),
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_NOTES,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_notes,
            summaryRes = R.string.top_bar_advanced_notes_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.notes"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_SOUND_RECORDER,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_sound_recorder,
            summaryRes = R.string.top_bar_advanced_sound_recorder_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.android.soundrecorder"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_CALCULATOR,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_calculator,
            summaryRes = R.string.top_bar_advanced_calculator_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.calculator"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_FILE_EXPLORER,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_file_explorer,
            summaryRes = R.string.top_bar_advanced_file_explorer_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.android.fileexplorer"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
    )
    specs += passkeyFeatureSpecs(passkeyTargets)
    specs += browserFeatureSpecs(browserTargets)
    specs += assistantFeatureSpecs()
    specs += OptionSpec(
        key = CcGlassKeys.MASTER,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_glass_master,
        summaryRes = R.string.cc_glass_master_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    specs += OptionSpec(
        key = ConnectKeys.SMART_HOME_CARD_ANIMATION,
        type = OptionType.SWITCH,
        titleRes = R.string.device_center_smart_home_card_animation,
        summaryRes = R.string.device_center_smart_home_card_animation_summary,
        defaultBoolean = false,
        targetPackages = listOf("com.xiaomi.smarthome"),
        showStatus = true,
    )
    glassScenes.forEach { (key, title) ->
        specs += OptionSpec(
            key = key,
            type = OptionType.SWITCH,
            titleRes = title,
            summaryRes = when (key) {
                CcGlassKeys.MEDIA, CcGlassKeys.NOTIFICATION_MEDIA -> R.string.cc_glass_media_summary
                CcGlassKeys.DEVICE_CENTER -> R.string.cc_glass_device_center_summary
                CcGlassKeys.DEVICE_CARD -> R.string.cc_glass_device_card_summary
                else -> 0
            },
            defaultBoolean = true,
            targetPackages = if (key == CcGlassKeys.DEVICE_CARD) {
                listOf("com.milink.service", "com.xiaomi.smarthome")
            } else systemUi,
            dependsOn = CcGlassKeys.MASTER,
            showStatus = key == CcGlassKeys.DEVICE_CARD,
        )
    }
    specs += OptionSpec(
        key = CcGlassKeys.CARD_PRESS_LIGHT,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_glass_card_press_light,
        summaryRes = R.string.cc_glass_card_press_light_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    specs += OptionSpec(
        key = CcGlassKeys.THEME_MATERIAL,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_glass_theme_material,
        summaryRes = R.string.cc_glass_theme_material_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    specs += OptionSpec(
        key = CcTileTiltHook.KEY,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_tile_tilt,
        summaryRes = R.string.cc_tile_tilt_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    PercentLocation.all().forEach { location ->
        val titleRes = when (location) {
            PercentLocation.CC_VOLUME -> R.string.appearance_cc_volume
            PercentLocation.CC_BRIGHTNESS -> R.string.appearance_cc_brightness
            else -> R.string.appearance_side_volume
        }
        val followSummaryRes = if (location == PercentLocation.CC_BRIGHTNESS) {
            R.string.brightness_follow_icon_summary
        } else {
            R.string.volume_follow_icon_summary
        }
        // 入口卡片用「音量条 / 亮度条」；开关标题保留「百分比」字样。
        val switchTitleRes = when (location) {
            PercentLocation.CC_VOLUME -> R.string.percent_volume_title
            PercentLocation.CC_BRIGHTNESS -> R.string.percent_brightness_title
            else -> R.string.percent_side_volume_title
        }
        specs += OptionSpec(
            key = PercentLocation.entryKey(location),
            type = OptionType.ARROW,
            titleRes = titleRes,
        )
        specs += OptionSpec(
            key = PercentLocation.masterKey(location),
            type = OptionType.SWITCH,
            titleRes = switchTitleRes,
            summaryRes = R.string.percent_switch_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        )
        // 百分比样式子配置项（由所属开关控制启用 / 禁用；始终显示，不隐藏）。
        specs += OptionSpec(
            key = "${location}_font_size",
            type = OptionType.SLIDER,
            titleRes = R.string.percent_font_size,
            summaryRes = R.string.percent_font_size_summary,
            defaultFloat = 13f,
            sliderMin = 8f,
            sliderMax = 24f,
            sliderStep = 0.5f,
            sliderDecimals = 1,
            sliderUnitRes = R.string.percent_font_size_unit,
            sliderValueLabelRes = R.string.percent_font_size_label,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        specs += OptionSpec(
            key = "${location}_font_weight",
            type = OptionType.SLIDER,
            titleRes = R.string.percent_font_weight,
            summaryRes = R.string.percent_font_weight_summary,
            defaultFloat = 400f,
            sliderMin = 100f,
            sliderMax = 900f,
            sliderStep = 10f,
            sliderDecimals = 0,
            sliderValueLabelRes = R.string.percent_font_weight,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        specs += OptionSpec(
            key = "${location}_follow_icon",
            type = OptionType.SWITCH,
            titleRes = R.string.percent_follow_icon,
            summaryRes = followSummaryRes,
            defaultBoolean = true,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        specs += OptionSpec(
            key = PercentLocation.positionKey(location),
            type = OptionType.SLIDER,
            titleRes = R.string.percent_position,
            summaryRes = R.string.percent_position_summary,
            defaultFloat = 90f,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.percent_unit,
            sliderValueLabelRes = R.string.percent_position,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        if (location == PercentLocation.SIDE_VOLUME) {
            specs += OptionSpec(
                key = SIDE_INSIDE_KEY,
                type = OptionType.SWITCH,
                titleRes = R.string.side_volume_inside,
                summaryRes = R.string.side_volume_inside_summary,
                defaultBoolean = false,
                targetPackages = systemUi,
                dependsOn = PercentLocation.masterKey(PercentLocation.SIDE_VOLUME),
            )
            specs += OptionSpec(
                key = SIDE_LONGPRESS_KEY,
                type = OptionType.DROPDOWN,
                titleRes = R.string.side_volume_longpress,
                summaryRes = R.string.side_volume_longpress_summary,
                defaultString = AppVolumeKeys.SIDE_MODE_OFF,
                entryResIds = listOf(
                    R.string.side_volume_longpress_off,
                    R.string.side_volume_longpress_hide,
                    R.string.side_volume_longpress_long_press,
                ),
                entryValues = listOf(
                    AppVolumeKeys.SIDE_MODE_OFF,
                    AppVolumeKeys.SIDE_MODE_HIDE,
                    AppVolumeKeys.SIDE_MODE_LONG_PRESS,
                ),
                targetPackages = systemUi,
            )
        }
    }
    specs += buildAppVolumeSpecs(systemUi)
        specs += buildVolumeBarSpecs(systemUi)
        specs += buildSidePosSpecs(systemUi)
        specs += buildL2PosSpecs(systemUi)
        specs += buildAutoBalanceSpecs(systemUi)
    specs += ccRadiusSpecs(systemUi)
    specs += notificationFeatureSpecs()
    specs += statusBarFeatureSpecs()
    specs += capsuleFeatureSpecs()
    specs += PackageInstallerFeature.registrySpecs()
    return specs
}

/** 密码页配置项（通行密钥修复）。 */
private fun passkeyFeatureSpecs(targets: List<String>): List<OptionSpec> = listOf(
    OptionSpec(key = KEY_PASSKEY, type = OptionType.ARROW, titleRes = R.string.section_passkey),
    OptionSpec(
        key = PasskeyKeys.MASTER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_master, summaryRes = R.string.passkey_master_summary,
        defaultBoolean = false, targetPackages = targets, showStatus = true,
    ),
    OptionSpec(
        key = PasskeyKeys.SYSTEM_SERVER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_system_server, summaryRes = R.string.passkey_system_server_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = PasskeyKeys.SETTINGS, type = OptionType.SWITCH,
        titleRes = R.string.passkey_settings, summaryRes = R.string.passkey_settings_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = PasskeyKeys.BLOCK_SECURITY_CENTER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_block_security_center,
        summaryRes = R.string.passkey_block_security_center_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = PasskeyKeys.SCANNER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_scanner, summaryRes = R.string.passkey_scanner_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
)

/** 浏览器页配置项。 */
private fun browserFeatureSpecs(targets: List<String>): List<OptionSpec> = listOf(
    OptionSpec(key = KEY_BROWSER, type = OptionType.ARROW, titleRes = R.string.section_browser),
    OptionSpec(
        key = BrowserKeys.MASTER, type = OptionType.SWITCH,
        titleRes = R.string.browser_master, summaryRes = R.string.browser_master_summary,
        defaultBoolean = false, targetPackages = targets, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.INTENT_INTERCEPT, type = OptionType.SWITCH,
        titleRes = R.string.browser_intent_intercept, summaryRes = R.string.browser_intent_intercept_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.FAKE_INSTALLED, type = OptionType.SWITCH,
        titleRes = R.string.browser_fake_installed, summaryRes = R.string.browser_fake_installed_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.PENDING_INTENT, type = OptionType.SWITCH,
        titleRes = R.string.browser_pending_intent, summaryRes = R.string.browser_pending_intent_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.NOTIFICATION_ICON, type = OptionType.SWITCH,
        titleRes = R.string.browser_notification_icon, summaryRes = R.string.browser_notification_icon_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.MISHARE, type = OptionType.SWITCH,
        titleRes = R.string.browser_mishare, summaryRes = R.string.browser_mishare_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.VOICE_ASSIST, type = OptionType.SWITCH,
        titleRes = R.string.browser_voice_assist, summaryRes = R.string.browser_voice_assist_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.COPY_DIRECT, type = OptionType.SWITCH,
        titleRes = R.string.browser_copy_direct, summaryRes = R.string.browser_copy_direct_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.ROUTER_SETTINGS, type = OptionType.SWITCH,
        titleRes = R.string.browser_router_settings, summaryRes = R.string.browser_router_settings_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
)

/** 控制中心「圆角调整」配置项：总开关 + 组件/背景统一圆角 + 各子项自定义。 */
private fun ccRadiusSpecs(systemUi: List<String>): List<OptionSpec> = buildList {
    add(
        OptionSpec(
            key = KEY_CC_RADIUS,
            type = OptionType.ARROW,
            titleRes = R.string.cc_radius_title,
        )
    )
    add(
        OptionSpec(
            key = CcRadiusKeys.MASTER,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_radius_title,
            summaryRes = R.string.cc_radius_master_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        )
    )
    add(
        ccRadiusUnifiedSpec(
            key = CcRadiusKeys.COMPONENT,
            titleRes = R.string.cc_radius_component,
            summaryRes = R.string.cc_radius_component_summary,
            defaultFloat = CcRadiusKeys.DEFAULT_COMPONENT,
            systemUi = systemUi,
        )
    )
    add(
        ccRadiusUnifiedSpec(
            key = CcRadiusKeys.BACKGROUND,
            titleRes = R.string.cc_radius_background,
            summaryRes = R.string.cc_radius_background_summary,
            defaultFloat = CcRadiusKeys.DEFAULT_BACKGROUND,
            systemUi = systemUi,
        )
    )
    CcRadiusKeys.ITEMS.forEach { item ->
        val isAppVolume = item == CcRadiusKeys.APP_VOLUME_PANEL || item == CcRadiusKeys.APP_VOLUME_BAR
        add(
            OptionSpec(
                key = CcRadiusKeys.valueKey(item),
                type = OptionType.SLIDER,
                titleRes = ccRadiusItemTitle(item),
                summaryRes = if (isAppVolume) {
                    R.string.cc_radius_app_volume_summary
                } else {
                    R.string.cc_radius_item_summary
                },
                defaultFloat = CcRadiusKeys.itemValueDefault(item),
                sliderMin = 0f,
                sliderMax = 60f,
                sliderStep = 1f,
                sliderDecimals = 0,
                sliderUnitRes = R.string.cc_radius_unit,
                sliderValueLabelRes = ccRadiusItemTitle(item),
                targetPackages = if (isAppVolume) listOf(AppVolumeKeys.TARGET_PACKAGE) else systemUi,
                // 单项自定义不依赖总开关：总开关关闭时仍可单独启用并生效。
                masterKey = CcRadiusKeys.customKey(item),
                masterDefault = CcRadiusKeys.itemCustomDefault(item),
            )
        )
    }
}

private fun ccRadiusUnifiedSpec(
    key: String,
    titleRes: Int,
    summaryRes: Int,
    defaultFloat: Float,
    systemUi: List<String>,
): OptionSpec = OptionSpec(
    key = key,
    type = OptionType.SLIDER,
    titleRes = titleRes,
    summaryRes = summaryRes,
    defaultFloat = defaultFloat,
    sliderMin = 0f,
    sliderMax = 60f,
    sliderStep = 1f,
    sliderDecimals = 0,
    sliderUnitRes = R.string.cc_radius_unit,
    sliderValueLabelRes = titleRes,
    targetPackages = systemUi,
    dependsOn = CcRadiusKeys.MASTER,
)

private fun ccRadiusItemTitle(item: String): Int = when (item) {
    CcRadiusKeys.HORIZONTAL_TILE -> R.string.cc_radius_horizontal_tile
    CcRadiusKeys.SMALL_TILE -> R.string.cc_radius_small_tile
    CcRadiusKeys.MEDIA -> R.string.cc_radius_media
    CcRadiusKeys.SLIDER_L1 -> R.string.cc_radius_slider_l1
    CcRadiusKeys.BRIGHTNESS_L2 -> R.string.cc_radius_brightness_l2
    CcRadiusKeys.SIDE_VOLUME_L1 -> R.string.cc_radius_side_volume_l1
    CcRadiusKeys.SIDE_VOLUME_L2 -> R.string.cc_radius_side_volume_l2
    CcRadiusKeys.CC_VOLUME_L2 -> R.string.cc_radius_cc_volume_l2
    CcRadiusKeys.RINGER -> R.string.cc_radius_ringer
    CcRadiusKeys.TIMER -> R.string.cc_radius_timer
    CcRadiusKeys.DEVICE_CENTER -> R.string.cc_radius_device_center
    CcRadiusKeys.APP_VOLUME_BAR -> R.string.cc_radius_app_volume_bar
    CcRadiusKeys.BRIGHTNESS_L2_BG -> R.string.cc_radius_brightness_l2_bg
    CcRadiusKeys.MEDIA_L2_BG -> R.string.cc_radius_media_l2_bg
    CcRadiusKeys.DETAIL_BG -> R.string.cc_radius_detail_bg
    CcRadiusKeys.CC_VOLUME_L2_BG -> R.string.cc_radius_cc_volume_l2_bg
    CcRadiusKeys.SIDE_VOLUME_L2_BG -> R.string.cc_radius_side_volume_l2_bg
    CcRadiusKeys.APP_VOLUME_PANEL -> R.string.cc_radius_app_volume_panel
    else -> R.string.cc_radius_horizontal_tile
}

/** 「多应用音量」配置项（侧边音量条）。 */
private fun buildAppVolumeSpecs(systemUi: List<String>): List<OptionSpec> = listOf(
    OptionSpec(
        key = AppVolumeKeys.ENTRY,
        type = OptionType.SWITCH,
        titleRes = R.string.app_volume_entry,
        summaryRes = R.string.app_volume_entry_summary,
        defaultBoolean = false,
        targetPackages = systemUi + AppVolumeKeys.TARGET_PACKAGE,
        showStatus = true,
    ),
    OptionSpec(
        key = AppVolumeKeys.HIDE_RINGER,
        type = OptionType.SWITCH,
        titleRes = R.string.app_volume_hide_ringer,
        summaryRes = R.string.app_volume_hide_ringer_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
    ),
    OptionSpec(
        key = AppVolumeKeys.HIDE_DND,
        type = OptionType.SWITCH,
        titleRes = R.string.app_volume_hide_dnd,
        summaryRes = R.string.app_volume_hide_dnd_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
    ),
    OptionSpec(
        key = AppVolumeKeys.ENTRY_VISIBILITY,
        type = OptionType.DROPDOWN,
        titleRes = R.string.app_volume_entry_visibility,
        summaryRes = R.string.app_volume_entry_visibility_summary,
        defaultString = AppVolumeKeys.VISIBILITY_AUTO,
        entryResIds = listOf(
            R.string.app_volume_entry_visibility_auto,
            R.string.app_volume_entry_visibility_always,
            R.string.app_volume_entry_visibility_never,
        ),
        entryValues = listOf(
            AppVolumeKeys.VISIBILITY_AUTO,
            AppVolumeKeys.VISIBILITY_ALWAYS,
            AppVolumeKeys.VISIBILITY_NEVER,
        ),
        targetPackages = systemUi,
        dependsOn = AppVolumeKeys.ENTRY,
    ),
    OptionSpec(
        key = AppVolumeKeys.HIDE_FLOAT,
        type = OptionType.SWITCH,
        titleRes = R.string.app_volume_hide_float,
        summaryRes = R.string.app_volume_hide_float_summary,
        defaultBoolean = true,
        targetPackages = listOf(AppVolumeKeys.TARGET_PACKAGE),
        dependsOn = AppVolumeKeys.ENTRY,
        showStatus = true,
    ),
    OptionSpec(
        key = AppVolumeKeys.AUTO_SHOW,
        type = OptionType.SWITCH,
        titleRes = R.string.app_volume_auto_show,
        summaryRes = R.string.app_volume_auto_show_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        dependsOn = AppVolumeKeys.ENTRY,
    ),
    OptionSpec(
        key = AppVolumeKeys.HEIGHT_AUTO,
        type = OptionType.SWITCH,
        titleRes = R.string.app_volume_height_auto,
        summaryRes = R.string.app_volume_height_auto_summary,
        defaultBoolean = true,
        targetPackages = listOf(AppVolumeKeys.TARGET_PACKAGE),
        dependsOn = AppVolumeKeys.ENTRY,
    ),
    OptionSpec(
        key = AppVolumeKeys.HEIGHT_PERCENT,
        type = OptionType.SLIDER,
        titleRes = R.string.app_volume_height_percent,
        summaryRes = R.string.app_volume_height_percent_summary,
        defaultFloat = 50f,
        sliderMin = 0f,
        sliderMax = 100f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.percent_unit,
        sliderValueLabelRes = R.string.app_volume_height_percent,
        targetPackages = listOf(AppVolumeKeys.TARGET_PACKAGE),
        dependsOn = AppVolumeKeys.HEIGHT_AUTO,
        dependsOnValue = false,
    ),
    OptionSpec(
        key = AppVolumeKeys.HIDE_PANEL_BG,
        type = OptionType.SWITCH,
        titleRes = R.string.app_volume_hide_panel_bg,
        summaryRes = R.string.app_volume_hide_panel_bg_summary,
        defaultBoolean = false,
        targetPackages = listOf(AppVolumeKeys.TARGET_PACKAGE),
        dependsOn = AppVolumeKeys.ENTRY,
    ),
)

/** 侧边音量条竖直位置调节配置项（系统界面）。 */
private fun buildSidePosSpecs(systemUi: List<String>): List<OptionSpec> = listOf(
    OptionSpec(
        key = VolumeBarKeys.SIDE_POS,
        type = OptionType.SWITCH,
        titleRes = R.string.side_volume_pos,
        summaryRes = R.string.side_volume_pos_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    ),
    OptionSpec(
        key = VolumeBarKeys.SIDE_POS_PORTRAIT,
        type = OptionType.SLIDER,
        titleRes = R.string.side_volume_pos_portrait,
        summaryRes = R.string.side_volume_pos_percent_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_SIDE_POS_PORTRAIT,
        sliderMin = 0f,
        sliderMax = 100f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.percent_unit,
        sliderValueLabelRes = R.string.side_volume_pos_portrait,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.SIDE_POS,
    ),
    OptionSpec(
        key = VolumeBarKeys.SIDE_POS_LANDSCAPE,
        type = OptionType.SLIDER,
        titleRes = R.string.side_volume_pos_landscape,
        summaryRes = R.string.side_volume_pos_percent_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_SIDE_POS_LANDSCAPE,
        sliderMin = 0f,
        sliderMax = 100f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.percent_unit,
        sliderValueLabelRes = R.string.side_volume_pos_landscape,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.SIDE_POS,
    ),
)

/** 侧边音量条二级（展开）面板整体竖直位置调节配置项（系统界面）。 */
private fun buildL2PosSpecs(systemUi: List<String>): List<OptionSpec> = listOf(
    OptionSpec(
        key = VolumeBarKeys.L2_POS,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_l2_pos,
        summaryRes = R.string.volume_bar_l2_pos_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    ),
    OptionSpec(
        key = VolumeBarKeys.L2_POS_PORTRAIT,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_l2_pos_portrait,
        summaryRes = R.string.volume_bar_l2_pos_percent_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_L2_POS_PORTRAIT,
        sliderMin = 0f,
        sliderMax = 100f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.percent_unit,
        sliderValueLabelRes = R.string.volume_bar_l2_pos_portrait,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.L2_POS,
    ),
    OptionSpec(
        key = VolumeBarKeys.L2_POS_LANDSCAPE,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_l2_pos_landscape,
        summaryRes = R.string.volume_bar_l2_pos_percent_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_L2_POS_LANDSCAPE,
        sliderMin = 0f,
        sliderMax = 100f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.percent_unit,
        sliderValueLabelRes = R.string.volume_bar_l2_pos_landscape,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.L2_POS,
    ),
)

/** 显示多应用音量入口时是否自动平衡整体平均高度（系统界面，竖屏 / 横屏分别控制）。 */
private fun buildAutoBalanceSpecs(systemUi: List<String>): List<OptionSpec> = listOf(
    OptionSpec(
        key = VolumeBarKeys.AUTO_BALANCE_PORTRAIT,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_auto_balance_portrait,
        summaryRes = R.string.volume_bar_auto_balance_summary,
        defaultBoolean = true,
        targetPackages = systemUi,
    ),
    OptionSpec(
        key = VolumeBarKeys.AUTO_BALANCE_LANDSCAPE,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_auto_balance_landscape,
        summaryRes = R.string.volume_bar_auto_balance_summary,
        defaultBoolean = true,
        targetPackages = systemUi,
    ),
)

/** 「音量条」配置项（系统界面：多应用面板 + 官方侧边音量条）。 */
private fun buildVolumeBarSpecs(systemUi: List<String>): List<OptionSpec> = listOf(
    OptionSpec(
        key = VolumeTimerHook.KEY,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_timer_custom,
        summaryRes = R.string.volume_timer_custom_summary,
        targetPackages = systemUi,
    ),
    OptionSpec(
        key = VolumeTimerHook.MINUTES,
        type = OptionType.TEXT,
        titleRes = R.string.volume_timer_minutes,
        summaryRes = R.string.volume_timer_minutes_summary,
        defaultString = VolumeTimerHook.DEFAULT,
        targetPackages = systemUi,
        dependsOn = VolumeTimerHook.KEY,
        textValidator = VolumeTimerHook.Companion::isValid,
    ),
    OptionSpec(
        key = VolumeBarKeys.PANEL_BG,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_panel_bg,
        summaryRes = R.string.volume_bar_panel_bg_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
    ),
    OptionSpec(
        key = VolumeBarKeys.PANEL_PAD_VERTICAL,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_panel_pad_vertical,
        summaryRes = R.string.volume_bar_panel_pad_vertical_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_PAD,
        sliderMin = 0f,
        sliderMax = 48f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_panel_pad_vertical,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.PANEL_BG,
    ),
    OptionSpec(
        key = VolumeBarKeys.PANEL_PAD_HORIZONTAL,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_panel_pad_horizontal,
        summaryRes = R.string.volume_bar_panel_pad_horizontal_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_PAD,
        sliderMin = 0f,
        sliderMax = 48f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_panel_pad_horizontal,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.PANEL_BG,
    ),
    OptionSpec(
        key = VolumeBarKeys.REMOVE_SHADOW,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_remove_shadow,
        summaryRes = R.string.volume_bar_remove_shadow_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    ),
    OptionSpec(
        key = VolumeBarKeys.BAR_SIZE,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_size,
        summaryRes = R.string.volume_bar_size_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    ),
    OptionSpec(
        key = VolumeBarKeys.BAR_HEIGHT,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_height,
        summaryRes = R.string.volume_bar_height_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_HEIGHT,
        sliderMin = 80f,
        sliderMax = 320f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_height,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.BAR_SIZE,
    ),
    OptionSpec(
        key = VolumeBarKeys.BAR_WIDTH,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_width,
        summaryRes = R.string.volume_bar_width_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_WIDTH,
        sliderMin = 20f,
        sliderMax = 140f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_width,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.BAR_SIZE,
    ),
    OptionSpec(
        key = VolumeBarKeys.BUTTON_STYLE,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_button_style,
        summaryRes = R.string.volume_bar_button_style_summary,
        targetPackages = systemUi,
    ),
    OptionSpec(
        key = VolumeBarKeys.BUTTON_WIDTH,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_button_width,
        defaultFloat = VolumeBarKeys.DEFAULT_BUTTON_WIDTH,
        sliderMin = 24f,
        sliderMax = 140f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_button_width,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.BUTTON_STYLE,
    ),
    OptionSpec(
        key = VolumeBarKeys.BUTTON_HEIGHT,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_button_height,
        defaultFloat = VolumeBarKeys.DEFAULT_BUTTON_HEIGHT,
        sliderMin = 24f,
        sliderMax = 100f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_button_height,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.BUTTON_STYLE,
    ),
    OptionSpec(
        key = VolumeBarKeys.BUTTON_RADIUS,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_button_radius,
        defaultFloat = VolumeBarKeys.DEFAULT_BUTTON_RADIUS,
        sliderMin = 0f,
        sliderMax = 50f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_button_radius,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.BUTTON_STYLE,
    ),
    OptionSpec(
        key = VolumeBarKeys.SPACING,
        type = OptionType.SWITCH,
        titleRes = R.string.volume_bar_spacing,
        summaryRes = R.string.volume_bar_spacing_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
    ),
    OptionSpec(
        key = VolumeBarKeys.COLUMN_SPACING,
        type = OptionType.SLIDER,
        titleRes = R.string.volume_bar_column_spacing,
        summaryRes = R.string.volume_bar_column_spacing_summary,
        defaultFloat = VolumeBarKeys.DEFAULT_SPACING,
        sliderMin = 0f,
        sliderMax = 48f,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.cc_radius_unit,
        sliderValueLabelRes = R.string.volume_bar_column_spacing,
        targetPackages = systemUi,
        dependsOn = VolumeBarKeys.SPACING,
    ),
)
