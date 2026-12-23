package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.screen.features.CatalogPage

internal fun buildDomainCatalogPages(specsByKey: Map<String, OptionSpec>): List<CatalogPage> {
    val f = CatalogSectionFactory(specsByKey)
    return systemUiPages(f) +
        systemFeaturesPages(f) +
        applicationPages(f) +
        systemAppsPages(f) +
        experimentalPages(f)
}
