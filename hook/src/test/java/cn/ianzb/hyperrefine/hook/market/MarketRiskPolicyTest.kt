package cn.ianzb.hyperrefine.hook.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketRiskPolicyTest {

    @Test
    fun forcedRiskConstantsAreStable() {
        assertEquals("TOTAL_EXCELLENT", MarketRiskPolicy.EXCELLENT_FIELD)
        assertEquals(0, MarketRiskPolicy.EXCELLENT_ORDINAL)
        assertEquals(0, MarketRiskPolicy.FORCED_RISK_RESULT)
        assertEquals(0, MarketRiskPolicy.FORCED_ERROR_COUNT)
    }

    @Test
    fun totalResultFieldMappingOnlyCoversKnownMethods() {
        listOf("getTotalResult", "getSecurityResultTxtByPage", "updateResultStatus").forEach { name ->
            assertEquals(MarketRiskPolicy.EXCELLENT_FIELD, MarketRiskPolicy.forcedTotalResultField(name))
        }
        listOf("getRiskAppResult", "getRiskResultTxtByMine", "equals", "", "unknown").forEach { name ->
            assertNull(MarketRiskPolicy.forcedTotalResultField(name))
        }
    }

    @Test
    fun riskResultValueMappingOnlyCoversKnownMethods() {
        listOf("getRiskAppResult", "getRiskResultTxtByMine").forEach { name ->
            assertEquals(MarketRiskPolicy.FORCED_RISK_RESULT, MarketRiskPolicy.forcedRiskResultValue(name))
        }
        listOf("getTotalResult", "getSecurityResultTxtByPage", "updateResultStatus", "unknown").forEach { name ->
            assertNull(MarketRiskPolicy.forcedRiskResultValue(name))
        }
    }

    @Test
    fun errorCountMappingOnlyCoversSecurityTxtMethod() {
        assertEquals(
            MarketRiskPolicy.FORCED_ERROR_COUNT,
            MarketRiskPolicy.forcedErrorCount("getSecurityResultTxtByPage"),
        )
        listOf("getTotalResult", "getRiskAppResult", "getRiskResultTxtByMine", "updateResultStatus", "unknown")
            .forEach { name -> assertNull(MarketRiskPolicy.forcedErrorCount(name)) }
    }
}
