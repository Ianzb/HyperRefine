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
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.MASK_ALPHA_ZERO,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.FORCE_REVERSE_MERGE,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.MASK_BUFFER,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.OPEN_ANIM,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.RETURN_FLIGHT,
                    cn.ianzb.hyperrefine.hook.assistant.AssistantKeys.REMOTE_ANIM_PERMISSION,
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
