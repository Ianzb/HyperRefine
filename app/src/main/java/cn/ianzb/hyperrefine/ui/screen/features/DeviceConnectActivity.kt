package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Intent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.ui.component.AppTopAppBarIconAction
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.icons.SettingsOutlineIcon
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.BaseSubPageActivity
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openAppSubPage
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 「设备互联」分类页。 */
class DeviceConnectActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.device_connect

    override val topBarActions: @Composable () -> Unit = DeviceConnectActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        DeviceConnectContent(isBlurEnabled, contentPadding)
    }
}

internal val DeviceConnectActions: @Composable () -> Unit = {
    QuickActionsAction(
        listOf(
            "com.android.systemui",
            "com.milink.service",
            "com.xiaomi.mirror",
            "com.xiaomi.smarthome",
        )
    )
}

@Composable
internal fun DeviceConnectContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = listOf(
        HookSection(
            specs = listOf(
                featureSpec(KEY_CROSS_DEVICE),
                featureSpec(KEY_DEVICE_CENTER),
                featureSpec(KEY_MIRROR),
                featureSpec(KEY_FIVE_G),
            ),
        ),
    )
    FeatureSectionsPage(contentPadding, sections) { key ->
        when (key) {
            KEY_CROSS_DEVICE -> openAppSubPage(context, openInHost, AppSubPage.CrossDevice)
            KEY_DEVICE_CENTER -> openAppSubPage(context, openInHost, AppSubPage.DeviceCenter)
            KEY_MIRROR -> openAppSubPage(context, openInHost, AppSubPage.Mirror)
        }
    }
}

/** 「跨设备流转」二级页。 */
class CrossDeviceActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.section_connect_features

    override val topBarActions: @Composable () -> Unit = CrossDeviceActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        CrossDeviceContent(isBlurEnabled, contentPadding)
    }
}

internal val CrossDeviceActions: @Composable () -> Unit = {
    OpenCrossDeviceSettingsAction()
    QuickActionsAction(listOf("com.milink.service", "com.xiaomi.mirror"))
}

@Composable
internal fun CrossDeviceContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val sections = listOf(
        HookSection(specs = crossDeviceSpecs(featureSpecs())),
    )
    FeatureSectionsPage(contentPadding, sections)
}

/** 「妙享桌面」二级页。 */
class MirrorActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.mirror_page_title

    override val topBarActions: @Composable () -> Unit = MirrorActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        MirrorContent(isBlurEnabled, contentPadding)
    }
}

internal val MirrorActions: @Composable () -> Unit =
    { QuickActionsAction(listOf("com.xiaomi.mirror")) }

@Composable
internal fun MirrorContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val sections = listOf(
        HookSection(specs = mirrorSpecs(featureSpecs())),
    )
    FeatureSectionsPage(contentPadding, sections)
}

/**
 * 顶栏右上角「打开系统跨设备通知流转设置页面」入口。
 *
 * 打开小米互联（`com.milink.service`）的通知流转设置页（订阅应用）。
 */
@Composable
private fun OpenCrossDeviceSettingsAction() {
    val context = LocalContext.current
    AppTopAppBarIconAction(
        onClick = {
            val intent = Intent().apply {
                setClassName(CROSS_DEVICE_SETTINGS_PACKAGE, CROSS_DEVICE_SETTINGS_PROXY_ACTIVITY)
                putExtra(ConnectKeys.EXTRA_OPEN_NOTIFICATION_SETTINGS, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        },
    ) {
        Icon(
            imageVector = SettingsOutlineIcon,
            contentDescription = stringResource(R.string.device_connect_open_settings),
            tint = MiuixTheme.colorScheme.onSurface,
        )
    }
}

private const val CROSS_DEVICE_SETTINGS_PACKAGE = "com.milink.service"

/**
 * 跳板入口。
 *
 * 目标页 `FeatureNotificationActivity` 受签名级权限 `miui.permission.USE_INTERNAL_GENERAL_API`
 * 保护，普通应用无法直接启动；故先打开目标应用的导出入口 `SettingActivity`，
 * 再由 Hook 侧在同一进程内改启目标页面（见 `MiLinkSettingsTrampolineHook`）。
 */
private const val CROSS_DEVICE_SETTINGS_PROXY_ACTIVITY = "com.milink.ui.setting.SettingActivity"
