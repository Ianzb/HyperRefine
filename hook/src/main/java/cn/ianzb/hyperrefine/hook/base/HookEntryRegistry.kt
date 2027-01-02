package cn.ianzb.hyperrefine.hook.base

import cn.ianzb.hyperrefine.hook.aivision.AiVisionLoad
import cn.ianzb.hyperrefine.hook.aivs.FindDeviceLoad
import cn.ianzb.hyperrefine.hook.analytics.AnalyticsLoad
import cn.ianzb.hyperrefine.hook.barrage.BarrageLoad
import cn.ianzb.hyperrefine.hook.connect.MiLinkLoad
import cn.ianzb.hyperrefine.hook.connect.BluetoothAudioLoad
import cn.ianzb.hyperrefine.hook.connect.XiaomiMirrorLoad
import cn.ianzb.hyperrefine.hook.appfont.AppFontLoad
import cn.ianzb.hyperrefine.hook.assistant.AssistantWidgetLoad
import cn.ianzb.hyperrefine.hook.assistant.AssistantLoad
import cn.ianzb.hyperrefine.hook.browser.BrowserEnhancementLoad
import cn.ianzb.hyperrefine.hook.browser.BrowserLoad
import cn.ianzb.hyperrefine.hook.calendar.CalendarLoad
import cn.ianzb.hyperrefine.hook.contacts.ContactsLoad
import cn.ianzb.hyperrefine.hook.downloads.DownloadsLoad
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiLoad
import cn.ianzb.hyperrefine.hook.fileexplorer.FileExplorerLoad
import cn.ianzb.hyperrefine.hook.fido.FidoLoad
import cn.ianzb.hyperrefine.hook.home.HomeLoad
import cn.ianzb.hyperrefine.hook.intentresolver.IntentResolverLoad
import cn.ianzb.hyperrefine.hook.incallui.InCallLoad
import cn.ianzb.hyperrefine.hook.keyboard.KeyboardAssistantLoad
import cn.ianzb.hyperrefine.hook.misound.MiSoundLoad
import cn.ianzb.hyperrefine.hook.miuix.MiuixAppLoad
import cn.ianzb.hyperrefine.hook.notification.NotificationLoad
import cn.ianzb.hyperrefine.hook.lbe.LbeLoad
import cn.ianzb.hyperrefine.hook.music.MusicLoad
import cn.ianzb.hyperrefine.hook.passkey.PasskeyLoad
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerAdditionalLoad
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerLoad
import cn.ianzb.hyperrefine.hook.passwords.PasswordsLoad
import cn.ianzb.hyperrefine.hook.phrase.PhraseLimitLoad
import cn.ianzb.hyperrefine.hook.phrase.PhraseLoad
import cn.ianzb.hyperrefine.hook.quicksearch.QuickSearchLoad
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterLoad
import cn.ianzb.hyperrefine.hook.sogou.SogouImeLoad
import cn.ianzb.hyperrefine.hook.soundrecorder.SoundRecorderLoad
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerLoad
import cn.ianzb.hyperrefine.hook.systemui.SystemUiLoad
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistScreenTranslationLoad
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeLoad
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistLoad
import cn.ianzb.hyperrefine.hook.voicetrigger.VoiceTriggerLoad
import cn.ianzb.hyperrefine.hook.wallet.WalletLoad
import cn.ianzb.hyperrefine.hook.xmsf.XmsfLoad
import cn.ianzb.hyperrefine.hook.aod.AodLoad
import cn.ianzb.hyperrefine.hook.backup.BackupLoad
import cn.ianzb.hyperrefine.hook.camera.CameraLoad
import cn.ianzb.hyperrefine.hook.carlink.CarLinkLoad
import cn.ianzb.hyperrefine.hook.cloudservice.CloudServiceLoad
import cn.ianzb.hyperrefine.hook.contentextension.ContentExtensionLoad
import cn.ianzb.hyperrefine.hook.community.CommunityLoad
import cn.ianzb.hyperrefine.hook.creation.CreationLoad
import cn.ianzb.hyperrefine.hook.guardprovider.GuardProviderLoad
import cn.ianzb.hyperrefine.hook.gms.GmsUnlockLoad
import cn.ianzb.hyperrefine.hook.health.HealthLoad
import cn.ianzb.hyperrefine.hook.huanji.HuanjiLoad
import cn.ianzb.hyperrefine.hook.joyose.JoyoseLoad
import cn.ianzb.hyperrefine.hook.milink.MiLinkFeaturesLoad
import cn.ianzb.hyperrefine.hook.mediaeditor.MediaEditorLoad
import cn.ianzb.hyperrefine.hook.market.MarketLoad
import cn.ianzb.hyperrefine.hook.mishare.MiShareLoad
import cn.ianzb.hyperrefine.hook.miwallpaper.MiWallpaperLoad
import cn.ianzb.hyperrefine.hook.mms.MmsLoad
import cn.ianzb.hyperrefine.hook.nfc.NfcLoad
import cn.ianzb.hyperrefine.hook.phone.PhoneLoad
import cn.ianzb.hyperrefine.hook.powerkeeper.PowerKeeperLoad
import cn.ianzb.hyperrefine.hook.remotecontroller.RemoteControllerLoad
import cn.ianzb.hyperrefine.hook.screenrecorder.ScreenRecorderLoad
import cn.ianzb.hyperrefine.hook.screenshot.ScreenshotLoad
import cn.ianzb.hyperrefine.hook.securityadd.SecurityAddLoad
import cn.ianzb.hyperrefine.hook.thememanager.ThemeManagerLoad
import cn.ianzb.hyperrefine.hook.trustservice.TrustServiceLoad
import cn.ianzb.hyperrefine.hook.updater.UpdaterLoad
import cn.ianzb.hyperrefine.hook.assistant.AssistantDisableLiteLoad
import cn.ianzb.hyperrefine.hook.externalstorage.ExternalStorageExtraLoad
import cn.ianzb.hyperrefine.hook.home.HomeRotationAppearanceLoad
import cn.ianzb.hyperrefine.hook.misettings.MiSettingsRefreshRateLoad
import cn.ianzb.hyperrefine.hook.powerkeeper.PowerKeeperGmsDozeLoad
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraLoad
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterSidebarLoad
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterToolboxLoad
import cn.ianzb.hyperrefine.hook.securitycenter.CarSicknessSettingsExtraLoad
import cn.ianzb.hyperrefine.hook.settings.MoreNotificationPrefsLoad
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraCoreLoad
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraLoad
import cn.ianzb.hyperrefine.hook.sogou.SogouImeExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.AudioServerExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.ClipboardServerExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.CorePatchLoad
import cn.ianzb.hyperrefine.hook.systemserver.MenuAndNotifyExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.PackageMgmtExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.PreloadWakeExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.DeviceNameServerExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.FullImeServerLoad
import cn.ianzb.hyperrefine.hook.systemserver.GmsDozeServerLoad
import cn.ianzb.hyperrefine.hook.systemserver.ProtectedAppsExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.ServerDisplayWindowExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.ServerFreeformExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.ServerMiscExtraLoad
import cn.ianzb.hyperrefine.hook.systemserver.ServerPackageInstallExtraLoad
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraLoad
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterTileExtraLoad
import cn.ianzb.hyperrefine.hook.systemui.freeform.FreeformUiExtraLoad
import cn.ianzb.hyperrefine.hook.systemui.lockscreen.LockScreenExtraLoad
import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraLoad
import cn.ianzb.hyperrefine.hook.systemui.plugin.SystemUiPluginExtraLoad
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraLoad
import cn.ianzb.hyperrefine.hook.volume.MediaVolumeStepsServerLoad
import cn.ianzb.hyperrefine.hook.volume.MediaVolumeStepsSystemUiLoad

/**
 * 目标 Load 注册表。
 *
 * 新增目标包时，在这里登记对应的 [BaseLoad] 实现即可。
 */
object HookEntryRegistry {

    /** 全局通配：声明该目标的 Load 会安装到任意进程（配合 `android` 框架作用域）。 */
    const val GLOBAL = "*"

    private val loads: List<BaseLoad> = listOf(
        AppFontLoad(),
        AssistantLoad(),
        AssistantWidgetLoad(),
        HomeLoad(),
        IntentResolverLoad(),
        SystemUiLoad(),
        BluetoothAudioLoad(),
        SystemServerLoad(),
        NotificationLoad(),
        SecurityCenterLoad(),
        PackageInstallerLoad(),
        PackageInstallerAdditionalLoad(),
        MarketLoad(),
        MusicLoad(),
        LbeLoad(),
        UpdaterLoad(),
        ScreenshotLoad(),
        ScreenRecorderLoad(),
        MiLinkLoad(),
        XiaomiMirrorLoad(),
        MiSoundLoad(),
        MiuixAppLoad(),
        PasskeyLoad(),
        PasswordsLoad(),
        BrowserLoad(),
        BrowserEnhancementLoad(),
        PhraseLoad(),
        VoiceAssistLoad(),
        VoiceAssistScreenTranslationLoad(),
        VoiceAssistImeLoad(),
        FindDeviceLoad(),
        SogouImeLoad(),
        SoundRecorderLoad(),
        FileExplorerLoad(),
        FidoLoad(),
        XmsfLoad(),
        InCallLoad(),
        CalendarLoad(),
        WalletLoad(),
        QuickSearchLoad(),
        AnalyticsLoad(),
        PhraseLimitLoad(),
        BarrageLoad(),
        ContactsLoad(),
        DownloadsLoad(),
        DownloadsUiLoad(),
        AiVisionLoad(),
        VoiceTriggerLoad(),
        AodLoad(),
        BackupLoad(),
        CameraLoad(),
        CarLinkLoad(),
        CloudServiceLoad(),
        CommunityLoad(),
        ContentExtensionLoad(),
        CreationLoad(),
        GuardProviderLoad(),
        GmsUnlockLoad(),
        HealthLoad(),
        HuanjiLoad(),
        JoyoseLoad(),
        MediaEditorLoad(),
        MiLinkFeaturesLoad(),
        MiShareLoad(),
        MiWallpaperLoad(),
        MmsLoad(),
        NfcLoad(),
        PhoneLoad(),
        PowerKeeperLoad(),
        RemoteControllerLoad(),
        SecurityAddLoad(),
        ThemeManagerLoad(),
        TrustServiceLoad(),
        AssistantDisableLiteLoad(),
        ExternalStorageExtraLoad(),
        HomeRotationAppearanceLoad(),
        MiSettingsRefreshRateLoad(),
        PowerKeeperGmsDozeLoad(),
        SecurityCenterExtraLoad(),
        SecurityCenterToolboxLoad(),
        SecurityCenterSidebarLoad(),
        CarSicknessSettingsExtraLoad(),
        MoreNotificationPrefsLoad(),
        SettingsExtraCoreLoad(),
        SettingsExtraLoad(),
        SogouImeExtraLoad(),
        AudioServerExtraLoad(),
        ClipboardServerExtraLoad(),
        MenuAndNotifyExtraLoad(),
        CorePatchLoad(),
        PackageMgmtExtraLoad(),
        PreloadWakeExtraLoad(),
        DeviceNameServerExtraLoad(),
        FullImeServerLoad(),
        GmsDozeServerLoad(),
        KeyboardAssistantLoad(),
        ProtectedAppsExtraLoad(),
        ServerDisplayWindowExtraLoad(),
        ServerFreeformExtraLoad(),
        ServerMiscExtraLoad(),
        ServerPackageInstallExtraLoad(),
        ControlCenterExtraLoad(),
        ControlCenterTileExtraLoad(),
        FreeformUiExtraLoad(),
        LockScreenExtraLoad(),
        NotificationExtraLoad(),
        SystemUiPluginExtraLoad(),
        StatusBarExtraLoad(),
        MediaVolumeStepsServerLoad(),
        MediaVolumeStepsSystemUiLoad(),
    )

    fun loadsFor(packageName: String): List<BaseLoad> =
        loads.filter {
            it.targetPackages.contains(packageName) || it.targetPackages.contains(GLOBAL)
        }

    /** 需要在 system_server 中安装的 Load（`targetPackages` 含 `system`）。 */
    fun systemServerLoads(): List<BaseLoad> =
        loads.filter { it.targetPackages.contains("system") }

    fun all(): List<BaseLoad> = loads
}
