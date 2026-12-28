package cn.ianzb.hyperrefine.hook.gms

/** GMS feature 解锁的纯判定逻辑，便于单元测试。 */
internal object GmsUnlockPolicy {

    fun shouldHideFeature(enabled: Boolean, name: String?): Boolean =
        enabled && name != null && name in GmsUnlockKeys.RESTRICTED_FEATURES

    fun shouldFilterFeatureInfo(enabled: Boolean, name: String?): Boolean =
        shouldHideFeature(enabled, name)

    fun filteredFeatureNames(enabled: Boolean, names: List<String?>): List<String?> =
        if (!enabled) names else names.filterNot { it != null && it in GmsUnlockKeys.RESTRICTED_FEATURES }
}
