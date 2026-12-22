package cn.ianzb.hyperrefine.hook.market

object MarketAdPolicy {
    val APP_DETAIL_TRUE_METHODS = listOf(
        "isBrowserMarketAdOff",
        "isBrowserSourceFileAdOff",
    )

    val APP_DETAIL_FALSE_METHODS = listOf(
        "isInternalAd",
        "needShowAds",
        "needShowAdsWithSourceFile",
        "showRecommend",
        "showTopBanner",
        "showTopVideo",
        "getShowOpenScreenAd",
        "isSourceFileShowAdStyle",
    )

    val APP_DETAIL_OVERRIDES: Map<String, Boolean> = linkedMapOf<String, Boolean>().apply {
        APP_DETAIL_TRUE_METHODS.forEach { put(it, true) }
        APP_DETAIL_FALSE_METHODS.forEach { put(it, false) }
    }

    fun expectedResult(methodName: String): Boolean? = APP_DETAIL_OVERRIDES[methodName]

    fun isAdMethod(methodName: String): Boolean = APP_DETAIL_OVERRIDES.containsKey(methodName)
}

object MarketPackageMonitorPolicy {
    fun shouldInstallHook(enabled: Boolean): Boolean = enabled

    fun shouldSuppressInit(enabled: Boolean): Boolean = enabled
}

object MarketRiskPolicy {
    const val EXCELLENT_FIELD = "TOTAL_EXCELLENT"
    const val EXCELLENT_ORDINAL = 0
    const val FORCED_RISK_RESULT = 0
    const val FORCED_ERROR_COUNT = 0

    fun forcedTotalResultField(methodName: String): String? = when (methodName) {
        "getTotalResult", "getSecurityResultTxtByPage", "updateResultStatus" -> EXCELLENT_FIELD
        else -> null
    }

    fun forcedRiskResultValue(methodName: String): Int? = when (methodName) {
        "getRiskAppResult", "getRiskResultTxtByMine" -> FORCED_RISK_RESULT
        else -> null
    }

    fun forcedErrorCount(methodName: String): Int? = when (methodName) {
        "getSecurityResultTxtByPage" -> FORCED_ERROR_COUNT
        else -> null
    }
}

object MarketDeviceSpoofPolicy {
    data class FieldBinding(val buildField: String, val prefKey: String)

    val FIELDS: List<FieldBinding> = listOf(
        FieldBinding("DEVICE", MarketKeys.SPOOF_DEVICE),
        FieldBinding("MODEL", MarketKeys.SPOOF_MODEL),
        FieldBinding("MANUFACTURER", MarketKeys.SPOOF_MANUFACTURER),
    )

    fun sanitize(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    fun bindingFor(buildField: String): FieldBinding? = FIELDS.firstOrNull { it.buildField == buildField }

    fun activeKeys(rawByPref: Map<String, String?>): List<String> =
        FIELDS.mapNotNull { binding -> binding.prefKey.takeIf { sanitize(rawByPref[it]) != null } }

    fun plannedOverrides(rawByField: Map<String, String?>): Map<String, String> = buildMap {
        FIELDS.forEach { binding ->
            val value = sanitize(rawByField[binding.buildField]) ?: return@forEach
            put(binding.buildField, value)
        }
    }
}
