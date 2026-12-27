package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.intentresolver.IntentResolverKeys
import cn.ianzb.hyperrefine.hook.sogou.FullImeListKeys
import cn.ianzb.hyperrefine.hook.sogou.ImeExtraKeys
import cn.ianzb.hyperrefine.hook.sogou.SogouImeKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeKeys
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.ui.screen.features.*

internal fun applicationPages(f: CatalogSectionFactory): List<CatalogPage> = with(f) {
    listOf(
        CatalogPage(
            id = KEY_APP_FONT,
            titleRes = R.string.feature_app_font,
            kind = CatalogPageKind.APP_FONT,
        ),
        CatalogPage(
            id = KEY_TOP_BAR_BLUR,
            titleRes = R.string.feature_top_bar_blur_short,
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
            aliases = listOf(R.string.feature_top_bar_blur),
        ),
        CatalogPage(
            id = KEY_IME,
            titleRes = R.string.ime_title,
            kind = CatalogPageKind.IME,
            sections = listOf(
                componentSection(
                    VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME,
                    R.string.voice_assist_ime_title,
                    KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL,
                    KEY_VOICE_ASSIST_IME_MATERIAL_OPACITY,
                ),
                componentSection(
                    SogouImeKeys.PKG_SOGOU_IME,
                    R.string.sogou_ime_title,
                    KEY_SOGOU_IME_GLASS,
                    KEY_SOGOU_IME_BLUR_RADIUS,
                    KEY_SOGOU_IME_CORNER_RADIUS,
                    ImeExtraKeys.MIUI_BOTTOM_STYLE,
                ),
                keySection(
                    R.string.phrase_reorder_section,
                    ImeExtraKeys.SOGOU_CLIPBOARD_LIMIT,
                    KEY_SOGOU_IME_PHRASE_POPUP_OFFSET,
                    KEY_PHRASE_REORDER,
                    KEY_PHRASE_UNLOCK_LIMIT,
                ),
                componentSection(
                    SogouImeKeys.PKG_SOGOU_IME,
                    R.string.ext_sec_ime_list,
                    FullImeListKeys.MASTER,
                    FullImeListKeys.SYSTEM_SIDE,
                    FullImeListKeys.IME_SIDE_LIST,
                    FullImeListKeys.IME_HEIGHT_UNLOCK,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_VOICE_TRIGGER,
            titleRes = R.string.extra_voicetrigger_title,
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
                keySection(
                    R.string.ext_sec_links_store,
                    SystemServerExtraKeys.APP_LINK_VERIFY_BYPASS,
                    SystemServerExtraKeys.FORCE_MI_STORE_BYPASS,
                    SystemServerExtraKeys.MARKET_OPEN_FREEFORM,
                    SystemServerExtraKeys.FORCE_DOWNLOADUI_BYPASS,
                ),
            ),
        ),
        CatalogPage(
            id = "feature_system_menu",
            titleRes = R.string.ext_page_system_menu,
            sections = listOf(
                keySection(
                    R.string.ext_sec_menu_clean,
                    SystemServerExtraKeys.CLEAN_SHARE_MENU,
                    SystemServerExtraKeys.CLEAN_SHARE_MENU_PACKAGES,
                    SystemServerExtraKeys.CLEAN_OPEN_MENU,
                    SystemServerExtraKeys.CLEAN_OPEN_MENU_PACKAGES,
                    SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU,
                    SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU_PACKAGES,
                ),
                keySection(
                    R.string.share_panel_section,
                    IntentResolverKeys.SHARE_PANEL_STYLE,
                    IntentResolverKeys.RERANK_TARGETS,
                    IntentResolverKeys.RERANK_STRICT,
                    KEY_SHARE_TARGET_RULES,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_SHARE_TARGET_RULES,
            titleRes = R.string.share_target_rerank_rules,
            kind = CatalogPageKind.SHARE_TARGET_RULES,
            parentId = "feature_system_menu",
            sections = listOf(
                keySection(
                    R.string.share_rule_apps,
                    IntentResolverKeys.RERANK_MAP,
                ),
            ),
        ),
    )
}
