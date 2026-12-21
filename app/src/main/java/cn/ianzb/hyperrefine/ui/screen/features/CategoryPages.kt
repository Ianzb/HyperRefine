package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.screen.features.packageinstaller.PackageInstallerFeature
import cn.ianzb.hyperrefine.hook.assistant.AssistantKeys
import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.connect.BluetoothAudioLoad
import cn.ianzb.hyperrefine.hook.connect.BluetoothHighestSampleRateHook
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.miuix.MiuixAppLoad
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerKeys
import cn.ianzb.hyperrefine.hook.passkey.PasskeyKeys
import cn.ianzb.hyperrefine.hook.sogou.SogouImeKeys
import cn.ianzb.hyperrefine.hook.systemserver.DarkModeScheduleKeys
import cn.ianzb.hyperrefine.hook.systemui.CcTileTiltHook
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeKeys
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.searchSectionItem
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.BaseSubPageActivity
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openAppSubPage
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers

/** 「状态栏与通知」分类页。 */
class StatusNotificationsActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.category_status_notifications

    override val topBarActions: @Composable () -> Unit = StatusNotificationsActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        StatusNotificationsContent(isBlurEnabled, contentPadding)
    }
}

internal val StatusNotificationsActions: @Composable () -> Unit =
    { QuickActionsAction(listOf("com.android.systemui")) }

@Composable
internal fun StatusNotificationsContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = listOf(
        HookSection(
            titleRes = R.string.sb_title,
            specs = listOf(
                featureSpec(KEY_STATUS_BAR),
                featureSpec(KEY_STATUS_BAR_CAPSULE),
            ),
        ),
        HookSection(
            titleRes = R.string.notifications_title,
            specs = listOf(featureSpec(KEY_NOTIFICATIONS)),
        ),
    )
    FeatureSectionsPage(contentPadding, sections) { key ->
        when (key) {
            KEY_STATUS_BAR -> openAppSubPage(context, openInHost, AppSubPage.NetworkIcons)
            KEY_STATUS_BAR_CAPSULE -> openAppSubPage(context, openInHost, AppSubPage.Capsule)
            KEY_NOTIFICATIONS -> openAppSubPage(context, openInHost, AppSubPage.Notifications)
        }
    }
}

/** 「控制中心」分类页。 */
class ControlCenterActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.feature_control_center

    override val topBarActions: @Composable () -> Unit = ControlCenterActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        ControlCenterContent(isBlurEnabled, contentPadding)
    }
}

internal val ControlCenterActions: @Composable () -> Unit =
    { QuickActionsAction(listOf("com.android.systemui")) }

@Composable
internal fun ControlCenterContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = listOf(
        HookSection(
            titleRes = R.string.section_appearance,
            specs = listOf(
                featureSpec(KEY_GLASS),
                featureSpec(KEY_CC_RADIUS),
                featureSpec(CcTileTiltHook.KEY),
            ),
        ),
        HookSection(
            titleRes = R.string.appearance_cc_brightness,
            specs = listOf(featureSpec(PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS))),
        ),
        HookSection(
            titleRes = R.string.network_section,
            specs = listOf(featureSpec(KEY_FIVE_G)),
        ),
    )
    FeatureSectionsPage(contentPadding, sections) { key ->
        when (key) {
            KEY_GLASS -> openAppSubPage(context, openInHost, AppSubPage.Glass)
            KEY_CC_RADIUS -> openAppSubPage(context, openInHost, AppSubPage.CornerRadius)
            PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS) ->
                openAppSubPage(context, openInHost, AppSubPage.CcBrightness)
        }
    }
}

/** 「音量与声音」分类页。 */
class VolumeSoundActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.category_volume_sound

    override val topBarActions: @Composable () -> Unit = VolumeSoundActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        VolumeSoundContent(isBlurEnabled, contentPadding)
    }
}

internal val VolumeSoundActions: @Composable () -> Unit = {
    QuickActionsAction(
        listOf("com.android.systemui", AppVolumeKeys.TARGET_PACKAGE, BluetoothAudioLoad.TARGET)
    )
}

@Composable
internal fun VolumeSoundContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = listOf(
        HookSection(
            titleRes = R.string.section_volume_bar,
            specs = listOf(
                featureSpec(PercentLocation.entryKey(PercentLocation.CC_VOLUME)),
                featureSpec(PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)),
                featureSpec(KEY_APP_VOLUME),
                featureSpec(KEY_VOLUME_BAR_LAYOUT),
            ),
        ),
        HookSection(
            titleRes = R.string.section_audio,
            specs = listOf(featureSpec(BluetoothHighestSampleRateHook.KEY)),
        ),
    )
    FeatureSectionsPage(contentPadding, sections) { key ->
        when (key) {
            PercentLocation.entryKey(PercentLocation.CC_VOLUME) ->
                openAppSubPage(context, openInHost, AppSubPage.CcVolume)
            PercentLocation.entryKey(PercentLocation.SIDE_VOLUME) ->
                openAppSubPage(context, openInHost, AppSubPage.SideVolume)
            KEY_APP_VOLUME -> openAppSubPage(context, openInHost, AppSubPage.AppVolume)
            KEY_VOLUME_BAR_LAYOUT -> openAppSubPage(context, openInHost, AppSubPage.VolumeBarLayout)
        }
    }
}

/** 「锁屏与显示」分类页。 */
class LockDisplayActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.category_lock_display

    override val topBarActions: @Composable () -> Unit = LockDisplayActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        LockDisplayContent(isBlurEnabled, contentPadding)
    }
}

internal val LockDisplayActions: @Composable () -> Unit = {
    QuickActionsAction(listOf("com.android.systemui", DarkModeScheduleKeys.TARGET))
}

@Composable
internal fun LockDisplayContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = listOf(
        HookSection(
            specs = listOf(
                featureSpec(KEY_AOD),
                featureSpec(KEY_WALLPAPER),
                featureSpec(KEY_DARK_MODE_SCHEDULE),
            ),
        ),
    )
    FeatureSectionsPage(contentPadding, sections) { key ->
        when (key) {
            KEY_AOD -> openAppSubPage(context, openInHost, AppSubPage.Aod)
            KEY_WALLPAPER -> openAppSubPage(context, openInHost, AppSubPage.Wallpaper)
        }
    }
}

/** 「多任务与桌面」分类页。 */
class MultitaskHomeActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.category_multitask_home

    override val topBarActions: @Composable () -> Unit = MultitaskHomeActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        MultitaskHomeContent(isBlurEnabled, contentPadding)
    }
}

internal val MultitaskHomeActions: @Composable () -> Unit = {
    QuickActionsAction(
        listOf(HomeKeys.TARGET_PACKAGE, AssistantKeys.TARGET_PACKAGE, "com.android.systemui")
    )
}

@Composable
internal fun MultitaskHomeContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = listOf(
        HookSection(
            specs = listOf(
                featureSpec(HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE),
                featureSpec(HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD),
                featureSpec(KEY_ASSISTANT),
                featureSpec(KEY_WINDOW_MANAGER),
            ),
        ),
    )
    FeatureSectionsPage(contentPadding, sections) { key ->
        when (key) {
            KEY_ASSISTANT -> openAppSubPage(context, openInHost, AppSubPage.Assistant)
            KEY_WINDOW_MANAGER -> openAppSubPage(context, openInHost, AppSubPage.WindowManager)
        }
    }
}

/** 「应用增强」分类页。 */
class AppEnhancementsActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.category_app_enhancements

    override val topBarActions: @Composable () -> Unit = AppEnhancementsActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        AppEnhancementsContent(isBlurEnabled, contentPadding)
    }
}

internal val AppEnhancementsActions: @Composable () -> Unit = {
    QuickActionsAction(
        listOf(
            *MiuixAppLoad.MIUIX_PACKAGES.toTypedArray(),
            VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME,
            SogouImeKeys.PKG_SOGOU_IME,
            "com.miui.voiceassist",
            BrowserKeys.PKG_MISHARE,
            BrowserKeys.PKG_AI_ENGINE,
            BrowserKeys.PKG_VOICE_ASSIST,
            BrowserKeys.PKG_SETTINGS,
            BrowserKeys.PKG_MARKET,
            BrowserKeys.PKG_CONTENT_CATCHER,
            BrowserKeys.PKG_AI_VISION,
            "com.miui.securitycenter",
            PasskeyKeys.TARGET_SETTINGS,
            PasskeyKeys.TARGET_SECURITY_CENTER,
            PasskeyKeys.TARGET_SCANNER,
            PackageInstallerKeys.PACKAGE_NAME,
        )
    )
}

@Composable
internal fun AppEnhancementsContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = listOf(
        HookSection(
            titleRes = R.string.section_appearance,
            specs = listOf(
                featureSpec(KEY_TOP_BAR_BLUR),
                featureSpec(KEY_APP_FONT),
            ),
        ),
        HookSection(
            titleRes = R.string.section_input_voice,
            specs = listOf(
                featureSpec(KEY_IME),
                featureSpec(KEY_VOICE_ASSIST),
            ),
        ),
        HookSection(
            titleRes = R.string.section_system_apps,
            specs = listOf(
                featureSpec(KEY_BROWSER),
                featureSpec(KEY_SECURITY_CENTER),
            ),
        ),
        HookSection(
            titleRes = R.string.section_system_components,
            specs = listOf(
                featureSpec(KEY_PASSKEY),
                featureSpec(PackageInstallerFeature.ENTRY_KEY),
            ),
        ),
    )
    FeatureSectionsPage(contentPadding, sections) { key ->
        when (key) {
            KEY_TOP_BAR_BLUR -> openAppSubPage(context, openInHost, AppSubPage.TopBarBlur)
            KEY_APP_FONT -> openAppSubPage(context, openInHost, AppSubPage.AppFont)
            KEY_IME -> openAppSubPage(context, openInHost, AppSubPage.Ime)
            KEY_VOICE_ASSIST -> openAppSubPage(context, openInHost, AppSubPage.VoiceAssist)
            KEY_BROWSER -> openAppSubPage(context, openInHost, AppSubPage.Browser)
            KEY_SECURITY_CENTER -> openAppSubPage(context, openInHost, AppSubPage.SecurityCenter)
            KEY_PASSKEY -> openAppSubPage(context, openInHost, AppSubPage.Passkey)
            PackageInstallerFeature.ENTRY_KEY -> openAppSubPage(context, openInHost, AppSubPage.PackageInstaller)
        }
    }
}

@Composable
internal fun FeatureSectionsPage(
    contentPadding: PaddingValues,
    sections: List<HookSection>,
    onArrowClick: (String) -> Unit = {},
) {
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    SearchLandingLazyColumn(
        scrollBehavior = scrollBehavior,
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (scrollBehavior != null) {
                    Modifier.pageScrollModifiers(
                        showTopAppBar = true,
                        topAppBarScrollBehavior = scrollBehavior,
                        contentState = listState,
                    )
                } else {
                    Modifier
                }
            ),
        contentPadding = contentPadding,
    ) {
        sections.forEach { section ->
            searchSectionItem(section) {
                HookSectionCard(section) {
                    section.specs.forEach { spec ->
                        HookOptionView(spec = spec, onArrowClick = { onArrowClick(spec.key) })
                    }
                }
            }
        }
    }
}
