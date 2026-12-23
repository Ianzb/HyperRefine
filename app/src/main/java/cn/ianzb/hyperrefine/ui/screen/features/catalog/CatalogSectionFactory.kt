package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.screen.features.*

internal class CatalogSectionFactory(
    private val specsByKey: Map<String, OptionSpec>,
) {
    val ccBrightnessArrow: String = PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)
    val ccVolumeArrow: String = PercentLocation.entryKey(PercentLocation.CC_VOLUME)
    val sideVolumeArrow: String = PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)

    fun spec(key: String): OptionSpec =
        specsByKey[key] ?: error("FeatureCatalog missing spec: $key")

    fun canonical(source: List<OptionSpec>): List<OptionSpec> = source.map { spec(it.key) }

    fun keySection(
        titleRes: Int,
        vararg keys: String,
        isRelatedJump: Boolean = false,
    ): CatalogSection = CatalogSection(titleRes, keys.map(::spec), isRelatedJump = isRelatedJump)

    fun componentSection(
        componentPackage: String,
        titleRes: Int,
        vararg keys: String,
    ): CatalogSection = CatalogSection(titleRes, keys.map(::spec), componentPackage)

    fun specSection(
        titleRes: Int,
        source: List<OptionSpec>,
        componentPackage: String? = null,
    ): CatalogSection = CatalogSection(titleRes, canonical(source), componentPackage)

    fun appSections(page: AppSpecPage): List<CatalogSection> =
        AppSpecs.sections(page).map { specSection(it.titleRes, it.specs) }

    fun percentDisplaySection(location: String): CatalogSection =
        keySection(
            R.string.percent_display_section,
            PercentLocation.masterKey(location),
            "${location}_font_size",
            "${location}_font_weight",
            "${location}_follow_icon",
            PercentLocation.positionKey(location),
        )


}
