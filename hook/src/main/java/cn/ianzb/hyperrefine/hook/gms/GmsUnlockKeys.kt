package cn.ianzb.hyperrefine.hook.gms

object GmsUnlockKeys {
    const val TARGET_PACKAGE = "com.google.android.gms"
    const val PREFIX = "b3_gms_"

    const val UNLOCK_FEATURES = PREFIX + "unlock_features"

    val ALL = listOf(UNLOCK_FEATURES)

    /** 国行 GMS 通过这两个 feature 判断功能是否受限。 */
    val RESTRICTED_FEATURES: Set<String> = setOf(
        "cn.google.services",
        "com.google.android.feature.services_updater",
    )
}
