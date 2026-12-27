package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeKeys
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openCatalogDestination
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import cn.ianzb.hyperrefine.xposed.XposedServiceManager

@Composable
internal fun ImeContent(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val voiceSpec = featureSpec(KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL)
    val activated = XposedServiceManager.isActivated
    val voiceInScope = XposedServiceManager.isInScope(VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME)

    // 开关打开但作用域被重置时，进入本页自动补齐缺失作用域。
    LaunchedEffect(activated, voiceInScope, voiceSpec.key) {
        if (activated && !voiceInScope && ConfigState.bool(voiceSpec.key, false)) {
            XposedServiceManager.ensureScope(voiceSpec.targetPackages)
        }
    }

    val sections = remember {
        FeatureCatalog[KEY_IME]?.sections.orEmpty().map { section ->
            HookSection(
                titleRes = section.titleRes,
                specs = section.specs,
                isRelatedJump = section.isRelatedJump,
            )
        }
    }
    val trackingPackages = remember {
        FeatureCatalog.pageTrackingPackages(KEY_IME)
    }
    SystemAppInstallRefresh(trackingPackages)

    val listState = rememberLazyListState()
    SearchLandingLazyColumn(
        sections = sections,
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
        catalogPageHeaderItems(KEY_IME)
        sections.forEach { section ->
            searchSectionItem(section) { scope ->
                CatalogSectionCard(
                    section = section,
                    onArrowClick = { spec ->
                        FeatureCatalog.destinationFor(spec.key)?.let { destination ->
                            openCatalogDestination(context, openInHost, destination)
                        }
                    },
                    sectionModifier = scope.sectionModifier,
                    optionModifier = { spec -> scope.cardModifier(spec) },
                )
            }
        }
    }
}
