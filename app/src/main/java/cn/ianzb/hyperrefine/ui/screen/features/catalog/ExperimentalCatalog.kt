package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.assistant.AssistantExtraKeys
import cn.ianzb.hyperrefine.hook.assistant.AssistantKeys
import cn.ianzb.hyperrefine.hook.assistant.AssistantWidgetKeys
import cn.ianzb.hyperrefine.ui.screen.features.*

internal fun experimentalPages(f: CatalogSectionFactory): List<CatalogPage> = with(f) {
    listOf(
        CatalogPage(
            id = KEY_ASSISTANT,
            titleRes = R.string.feature_assistant,
            sections = listOf(
                keySection(
                    R.string.assistant_section_anim,
                    AssistantKeys.OPEN_ANIM,
                    AssistantKeys.RETURN_FLIGHT,
                ),
                keySection(R.string.assistant_section_glass, cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.TRAVEL_GLASS),
                keySection(
                    R.string.assistant_section_widgets,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantWidgetKeys.UNLOCK_WIDGET_LIMIT,
                    AssistantExtraKeys.DISABLE_LITE,
                ),
            ),
            experimental = true,
        )
    )
}
