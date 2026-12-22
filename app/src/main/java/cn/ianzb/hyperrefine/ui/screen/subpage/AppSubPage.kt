package cn.ianzb.hyperrefine.ui.screen.subpage

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import cn.ianzb.hyperrefine.LicenseActivity
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.component.SubPageScaffold
import cn.ianzb.hyperrefine.ui.component.pref.LocalSearchTarget
import cn.ianzb.hyperrefine.ui.component.pref.normalizeSearchTarget
import cn.ianzb.hyperrefine.ui.component.pref.withSearchTarget
import cn.ianzb.hyperrefine.ui.screen.about.LicensePageContent
import cn.ianzb.hyperrefine.ui.screen.features.CatalogDestination
import cn.ianzb.hyperrefine.ui.screen.features.CatalogPage
import cn.ianzb.hyperrefine.ui.screen.features.CatalogPageActivity
import cn.ianzb.hyperrefine.ui.screen.features.CatalogPageScreen
import cn.ianzb.hyperrefine.ui.screen.features.FeatureCatalog
import cn.ianzb.hyperrefine.ui.screen.safemode.SafeModeActivity
import cn.ianzb.hyperrefine.ui.screen.safemode.SafeModeContent
import cn.ianzb.hyperrefine.ui.screen.scope.ScopeListActivity
import cn.ianzb.hyperrefine.ui.screen.scope.ScopeListContent
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf

/**
 * 二级页面标识：功能目录页面直接使用 [FeatureCatalog] 页面 id，
 * 作用域 / 安全模式 / 许可证保留独立页面。
 */
internal data class AppSubPage(val id: String) {

    val catalogPage: CatalogPage?
        get() = FeatureCatalog[id]

    @get:StringRes
    val titleRes: Int
        get() = when (id) {
            SPECIAL_SCOPE -> R.string.home_scope
            SPECIAL_SAFE_MODE -> R.string.safe_mode_manage
            SPECIAL_LICENSES -> R.string.third_party_licenses_title
            else -> catalogPage?.titleRes ?: R.string.tab_features
        }

    val standaloneActivity: Class<out Activity>?
        get() = when (id) {
            SPECIAL_SCOPE -> ScopeListActivity::class.java
            SPECIAL_SAFE_MODE -> SafeModeActivity::class.java
            SPECIAL_LICENSES -> LicenseActivity::class.java
            else -> null
        }

    companion object {
        private const val SPECIAL_SCOPE = "special:scope"
        private const val SPECIAL_SAFE_MODE = "special:safe_mode"
        private const val SPECIAL_LICENSES = "special:licenses"

        val Scope = AppSubPage(SPECIAL_SCOPE)
        val SafeMode = AppSubPage(SPECIAL_SAFE_MODE)
        val Licenses = AppSubPage(SPECIAL_LICENSES)

        fun isKnown(id: String): Boolean = when (id) {
            SPECIAL_SCOPE, SPECIAL_SAFE_MODE, SPECIAL_LICENSES -> true
            else -> FeatureCatalog[id] != null
        }
    }
}

internal sealed interface AppPageRoute : NavKey {
    data object Main : AppPageRoute
    data class SubPage(val page: AppSubPage, val searchTarget: String? = null, val argument: String? = null) : AppPageRoute
}

internal fun encodeAppSubPageRoute(route: AppPageRoute.SubPage): String =
    "${route.page.id}|${route.argument.orEmpty()}|${normalizeSearchTarget(route.searchTarget).orEmpty()}"

internal fun decodeAppSubPageRoute(entry: String): AppPageRoute.SubPage? {
    val fields = entry.split("|", limit = 3)
    val id = fields.getOrNull(0).orEmpty()
    if (fields.size != 3 || !AppSubPage.isKnown(id)) return null
    return AppPageRoute.SubPage(
        page = AppSubPage(id),
        searchTarget = normalizeSearchTarget(fields[2]),
        argument = fields[1].ifEmpty { null },
    )
}

private val appPageBackStackSaver = Saver<NavBackStack, ArrayList<String>>(
    save = { stack ->
        ArrayList(stack.filterIsInstance<AppPageRoute.SubPage>().map(::encodeAppSubPageRoute))
    },
    restore = { entries ->
        val restored = canonicalAppSubPageHistory(entries.mapNotNull(::decodeAppSubPageRoute))
        navBackStackOf(AppPageRoute.Main).apply {
            addAll(restored)
        }
    },
)

@Composable
internal fun rememberAppPageBackStack(): NavBackStack =
    rememberSaveable(saver = appPageBackStackSaver) { navBackStackOf(AppPageRoute.Main) }

internal typealias OpenAppSubPage = (AppPageRoute.SubPage) -> Unit

internal val LocalOpenAppSubPage = staticCompositionLocalOf<OpenAppSubPage?> { null }

@Composable
internal fun rememberOpenAppSubPage(page: AppSubPage): () -> Unit {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    return remember(context, openInHost, page) {
        { openAppSubPage(context, openInHost, page, searchTarget = null) }
    }
}

internal fun openAppSubPage(
    context: Context,
    openInHost: OpenAppSubPage?,
    page: AppSubPage,
    searchTarget: String? = null,
    argument: String? = null,
) {
    val target = normalizeSearchTarget(searchTarget)
    if (openInHost != null) {
        openInHost(AppPageRoute.SubPage(page, target, argument))
        return
    }
    val activity = page.standaloneActivity ?: CatalogPageActivity::class.java
    val intent = Intent(context, activity)
        .putExtra(CatalogPageActivity.EXTRA_PAGE_ID, page.id)
        .putExtra(CatalogPageActivity.EXTRA_ARGUMENT, argument)
        .withSearchTarget(target)
    context.startActivity(intent)
}

internal fun openCatalogDestination(
    context: Context,
    openInHost: OpenAppSubPage?,
    destination: CatalogDestination,
) {
    openAppSubPage(
        context = context,
        openInHost = openInHost,
        page = AppSubPage(destination.pageId),
        searchTarget = destination.searchTarget,
        argument = destination.argument,
    )
}

@Composable
internal fun AppSubPageContent(
    page: AppSubPage,
    isBlurEnabled: Boolean,
    onBack: () -> Unit,
    searchTarget: String? = null,
    argument: String? = null,
) {
    if (page.id == AppSubPage.Licenses.id) {
        LicensePageContent(onBack = onBack, isBlurEnabled = isBlurEnabled)
        return
    }
    val target = normalizeSearchTarget(searchTarget)
    if (page.id == AppSubPage.Scope.id || page.id == AppSubPage.SafeMode.id) {
        SubPageScaffold(
            title = stringResource(page.titleRes),
            isBlurEnabled = isBlurEnabled,
            onBack = onBack,
        ) { padding ->
            CompositionLocalProvider(LocalSearchTarget provides target) {
                if (page.id == AppSubPage.Scope.id) ScopeListContent(padding) else SafeModeContent(padding)
            }
        }
        return
    }
    val catalogPage = page.catalogPage ?: return
    CatalogPageScreen(
        page = catalogPage,
        isBlurEnabled = isBlurEnabled,
        onBack = onBack,
        argument = argument,
        searchTarget = target,
    )
}
