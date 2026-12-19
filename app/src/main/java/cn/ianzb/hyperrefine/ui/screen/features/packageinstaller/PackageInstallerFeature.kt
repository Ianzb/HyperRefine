package cn.ianzb.hyperrefine.ui.screen.features.packageinstaller

import android.content.Context
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.HookSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.OpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openAppSubPage

/** App-side entry, search registration and option specs for the package installer feature. */
internal object PackageInstallerFeature {
    const val ENTRY_KEY = "feature_packageinstaller"

    fun entrySpec() = OptionSpec(
        key = ENTRY_KEY,
        type = OptionType.ARROW,
        titleRes = R.string.package_installer_title,
    )

    fun registrySpecs(): List<OptionSpec> = listOf(entrySpec()) + packageInstallerSpecs()

    fun searchPage(context: Context, openInHost: OpenAppSubPage?) = HookSubPage(
        titleRes = R.string.package_installer_title,
        specs = packageInstallerSpecs(),
        onOpen = { key -> openAppSubPage(context, openInHost, AppSubPage.PackageInstaller, key) },
    )
}
