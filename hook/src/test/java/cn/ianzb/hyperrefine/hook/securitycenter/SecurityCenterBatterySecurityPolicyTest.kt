package cn.ianzb.hyperrefine.hook.securitycenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class SecurityCenterBatterySecurityPolicyTest {

    @Suppress("unused")
    private class SampleMethods {
        fun first(x: Int): Boolean = x > 0
        fun second(): Boolean = true
    }

    @Suppress("unused")
    private class LocalApi {
        fun req(params: Array<Void>): String = params.size.toString()
        fun otherReq(params: Array<String>): String = params.size.toString()
    }

    @Test
    fun batteryHealthParsesSohStrictlyWithinOneToHundred() {
        assertEquals(85, BatteryHealthPolicy.parseSoh(85))
        assertEquals(92, BatteryHealthPolicy.parseSoh(" 92 "))
        assertEquals(77, BatteryHealthPolicy.parseSoh(77L))

        assertNull(BatteryHealthPolicy.parseSoh(0))
        assertNull(BatteryHealthPolicy.parseSoh(101))
        assertNull(BatteryHealthPolicy.parseSoh(-3))
        assertNull(BatteryHealthPolicy.parseSoh("abc"))
        assertNull(BatteryHealthPolicy.parseSoh(""))
        assertNull(BatteryHealthPolicy.parseSoh(null))
        assertNull(BatteryHealthPolicy.parseSoh(99.5))
        assertNull(BatteryHealthPolicy.parseSoh(Long.MAX_VALUE))
    }

    @Test
    fun batteryHealthComputesRatioSohAndValidatesReportMethod() {
        assertEquals(90, BatteryHealthPolicy.ratioSoh(5_000_000L, 4_500_000L))
        assertEquals(100, BatteryHealthPolicy.ratioSoh(4_500_000L, 5_000_000L))
        assertEquals(86, BatteryHealthPolicy.ratioSoh(500L, 428L))
        assertNull(BatteryHealthPolicy.ratioSoh(500L, 1L))
        assertNull(BatteryHealthPolicy.ratioSoh(0L, 100L))
        assertNull(BatteryHealthPolicy.ratioSoh(null, 100L))

        assertEquals("94%", BatteryHealthPolicy.formatSohText(94))
        assertNull(BatteryHealthPolicy.formatSohText(0))
        assertNull(BatteryHealthPolicy.formatSohText(null))

        val intType = Int::class.javaPrimitiveType!!
        assertTrue(
            BatteryHealthPolicy.isSohReportMethod(Void.TYPE, arrayOf(intType)),
        )
        assertFalse(
            BatteryHealthPolicy.isSohReportMethod(Int::class.javaPrimitiveType!!, arrayOf(intType)),
        )
        assertFalse(BatteryHealthPolicy.isSohReportMethod(Void.TYPE, emptyArray()))
    }

    @Test
    fun batteryHealthFallbackAttemptsAreBudgetedAndCooldownLimited() {
        assertTrue(
            BatteryHealthFallbackPolicy.shouldAttempt(
                attempts = 0,
                nowMs = 100_000L,
                lastAttemptAtMs = 0L,
                inFlight = false,
                hasCachedSoh = false,
            ),
        )
        assertFalse(
            BatteryHealthFallbackPolicy.shouldAttempt(
                attempts = 1,
                nowMs = 105_000L,
                lastAttemptAtMs = 100_000L,
                inFlight = false,
                hasCachedSoh = false,
            ),
        )
        assertTrue(
            BatteryHealthFallbackPolicy.shouldAttempt(
                attempts = 1,
                nowMs = 110_000L,
                lastAttemptAtMs = 100_000L,
                inFlight = false,
                hasCachedSoh = false,
            ),
        )
        assertFalse(
            BatteryHealthFallbackPolicy.shouldAttempt(
                attempts = BatteryHealthFallbackPolicy.MAX_ATTEMPTS,
                nowMs = 1_000_000L,
                lastAttemptAtMs = 0L,
                inFlight = false,
                hasCachedSoh = false,
            ),
        )
        assertFalse(
            BatteryHealthFallbackPolicy.shouldAttempt(
                attempts = 0,
                nowMs = 100_000L,
                lastAttemptAtMs = 0L,
                inFlight = true,
                hasCachedSoh = false,
            ),
        )
        assertFalse(
            BatteryHealthFallbackPolicy.shouldAttempt(
                attempts = 0,
                nowMs = 100_000L,
                lastAttemptAtMs = 0L,
                inFlight = false,
                hasCachedSoh = true,
            ),
        )
    }

    @Test
    fun moreBatteryInfoFormatsCapacitiesVoltageAndCurrentWithoutOverflow() {
        assertEquals("4500 mAh", MoreBatteryInfoPolicy.capacityMahText(4_500_000L))
        assertNull(MoreBatteryInfoPolicy.capacityMahText(0L))
        assertNull(MoreBatteryInfoPolicy.capacityMahText(null))

        assertEquals(90, MoreBatteryInfoPolicy.maxCapacityPercent(5_000_000L, 4_500_000L))
        assertEquals(100, MoreBatteryInfoPolicy.maxCapacityPercent(4_000_000L, 4_500_000L))
        assertNull(MoreBatteryInfoPolicy.maxCapacityPercent(0L, 100L))
        assertEquals("90%", MoreBatteryInfoPolicy.percentText(90))
        assertNull(MoreBatteryInfoPolicy.percentText(101))

        assertEquals("4210 mV", MoreBatteryInfoPolicy.voltageText(4210))
        assertEquals("4200 mV", MoreBatteryInfoPolicy.voltageText(4_200_123))
        assertNull(MoreBatteryInfoPolicy.voltageText(0))
        assertNull(MoreBatteryInfoPolicy.voltageText(null))
        assertEquals(4210, MoreBatteryInfoPolicy.normalizeVoltageMilliVolt(4210L))
        assertEquals(4200, MoreBatteryInfoPolicy.normalizeVoltageMilliVolt(4_200_123L))
        assertNull(MoreBatteryInfoPolicy.normalizeVoltageMilliVolt(0L))
        assertNull(MoreBatteryInfoPolicy.normalizeVoltageMilliVolt(100_000_000L))
        assertNull(MoreBatteryInfoPolicy.normalizeVoltageMilliVolt(null))

        assertEquals("450 mA", MoreBatteryInfoPolicy.currentText(450))
        assertEquals("450 mA", MoreBatteryInfoPolicy.currentText(450_000))
        assertEquals("-2147483 mA", MoreBatteryInfoPolicy.currentText(Int.MIN_VALUE))
        assertEquals("0 mA", MoreBatteryInfoPolicy.currentText(null))
        assertEquals("0 mA", MoreBatteryInfoPolicy.currentText(0))
    }

    @Test
    fun moreBatteryInfoValidatesBatteryDatesAndCycleText() {
        assertTrue(MoreBatteryInfoPolicy.isValidBatteryDate("20240512"))
        assertEquals("2024年5月", MoreBatteryInfoPolicy.formatBatteryDate("20240512"))
        assertNotNull(MoreBatteryInfoPolicy.formatBatteryDate("20240229"))
        assertNull(MoreBatteryInfoPolicy.formatBatteryDate("20230229"))
        assertNull(MoreBatteryInfoPolicy.formatBatteryDate("00000000"))
        assertNull(MoreBatteryInfoPolicy.formatBatteryDate("99999999"))
        assertNull(MoreBatteryInfoPolicy.formatBatteryDate("20241301"))
        assertNull(MoreBatteryInfoPolicy.formatBatteryDate("2024-05-12"))

        val ymd = MoreBatteryInfoPolicy.secondsToYyyyMmDd(1_700_000_000L)
        assertNotNull(ymd)
        assertNotNull(MoreBatteryInfoPolicy.formatBatteryDate(ymd))
        assertNull(MoreBatteryInfoPolicy.secondsToYyyyMmDd(0L))
        assertNull(MoreBatteryInfoPolicy.secondsToYyyyMmDd(-10L))

        assertEquals("0", MoreBatteryInfoPolicy.cycleText(0))
        assertEquals("320", MoreBatteryInfoPolicy.cycleText(320))
        assertNull(MoreBatteryInfoPolicy.cycleText(-1))
        assertEquals(320, MoreBatteryInfoPolicy.parseCycleCount(" 320 "))
        assertEquals(320, MoreBatteryInfoPolicy.parseCycleCount(320))
        assertEquals(0, MoreBatteryInfoPolicy.parseCycleCount("0"))
        assertNull(MoreBatteryInfoPolicy.parseCycleCount("error"))
        assertNull(MoreBatteryInfoPolicy.parseCycleCount(-1))
        assertNull(MoreBatteryInfoPolicy.parseCycleCount(1_000_001))
        assertNull(MoreBatteryInfoPolicy.parseCycleCount(null))
        assertEquals(120, MoreBatteryInfoPolicy.selectCycleCount(listOf(0, null, 120)))
        assertEquals(0, MoreBatteryInfoPolicy.selectCycleCount(listOf(null, 0)))
        assertNull(MoreBatteryInfoPolicy.selectCycleCount(listOf(null)))
        assertEquals("Li-poly", MoreBatteryInfoPolicy.nonBlankOrNull("  Li-poly "))
        assertNull(MoreBatteryInfoPolicy.nonBlankOrNull("   "))
    }

    @Test
    fun moreBatteryInfoKeepSetAndStatusLabelsAreExact() {
        val kept = MoreBatteryInfoPolicy.keptOfficialKeys()
        assertEquals(16, kept.size)
        val requiredOfficial = listOf(
            "reference_battery_health",
            "reference_current_temp",
            "reference_toady_charge_time",
            "reference_cycle_count",
            "reference_production_date",
            "reference_first_use_date",
            "reference_battery_design_capacity",
            "reference_battery_full_capacity",
            "reference_battery_max_capacity",
            "reference_battery_voltage",
            "reference_battery_technology",
            "reference_battery_status",
            "reference_battery_current_now",
            "reference_battery_capacity_level",
            "reference_battery_time_to_full",
            "reference_days_to_full_charge",
        )
        assertTrue(kept.containsAll(requiredOfficial))
        requiredOfficial.forEach { assertTrue(MoreBatteryInfoPolicy.keepOfficialKey(it)) }

        val dynamicSpecs = MoreBatteryInfoPolicy.dynamicRowSpecs()
        assertEquals(13, dynamicSpecs.size)
        assertEquals(13, dynamicSpecs.map { it.key }.toSet().size)
        assertTrue(dynamicSpecs.all { MoreBatteryInfoPolicy.keepOfficialKey(it.key) })
        assertEquals(dynamicSpecs.map { it.order }.sorted(), dynamicSpecs.map { it.order })
        assertFalse(MoreBatteryInfoPolicy.keepOfficialKey("reference_unknown"))
        assertFalse(MoreBatteryInfoPolicy.keepOfficialKey(null))

        assertEquals("充电中", MoreBatteryInfoPolicy.batteryStatusText(2))
        assertEquals("放电中", MoreBatteryInfoPolicy.batteryStatusText(3))
        assertEquals("未在充电", MoreBatteryInfoPolicy.batteryStatusText(4))
        assertEquals("已充满", MoreBatteryInfoPolicy.batteryStatusText(5))
        assertNull(MoreBatteryInfoPolicy.batteryStatusText(1))
        assertEquals("良好", MoreBatteryInfoPolicy.healthStatusText(2))
        assertEquals("过热", MoreBatteryInfoPolicy.healthStatusText(3))
        assertNull(MoreBatteryInfoPolicy.healthStatusText(1))
        assertNull(MoreBatteryInfoPolicy.healthStatusText(null))
    }

    @Test
    fun moreBatteryInfoFormatsCapacityLevelTimeToFullAndSchedule() {
        assertEquals("High", MoreBatteryInfoPolicy.capacityLevelText(" High ", -1))
        assertEquals("Normal", MoreBatteryInfoPolicy.capacityLevelText("  ", -1))
        assertEquals("良好", MoreBatteryInfoPolicy.capacityLevelText(null, 2))
        assertEquals("过热", MoreBatteryInfoPolicy.capacityLevelText(null, 3))
        assertEquals("损坏", MoreBatteryInfoPolicy.capacityLevelText(null, 4))
        assertEquals("电压过高", MoreBatteryInfoPolicy.capacityLevelText(null, 5))
        assertEquals("过冷", MoreBatteryInfoPolicy.capacityLevelText(null, 7))
        assertEquals("Normal", MoreBatteryInfoPolicy.capacityLevelText(null, 6))

        assertEquals("0 min", MoreBatteryInfoPolicy.timeToFullText(null))
        assertEquals("0 min", MoreBatteryInfoPolicy.timeToFullText(-1L))
        assertEquals("0 min", MoreBatteryInfoPolicy.timeToFullText(59_999L))
        assertEquals("1 min", MoreBatteryInfoPolicy.timeToFullText(60_000L))
        assertEquals("42 min", MoreBatteryInfoPolicy.timeToFullText(42L * 60_000L + 500L))

        assertTrue(MoreBatteryInfoPolicy.isAlwaysProtectMode(2))
        assertFalse(MoreBatteryInfoPolicy.isAlwaysProtectMode(0))
        assertFalse(MoreBatteryInfoPolicy.isAlwaysProtectMode(1))
        assertFalse(MoreBatteryInfoPolicy.isAlwaysProtectMode(3))

        val now = 1_700_000_000_000L
        val cycle = MoreBatteryInfoPolicy.FULL_CHARGE_CYCLE_MS
        val day = MoreBatteryInfoPolicy.ONE_DAY_MS
        assertTrue(MoreBatteryInfoPolicy.isNextFullChargeScheduled(0L, now))
        assertTrue(MoreBatteryInfoPolicy.isNextFullChargeScheduled(1L, now))
        assertTrue(MoreBatteryInfoPolicy.isNextFullChargeScheduled(now - cycle, now))
        assertFalse(MoreBatteryInfoPolicy.isNextFullChargeScheduled(now, now))
        assertFalse(MoreBatteryInfoPolicy.isNextFullChargeScheduled(now - 5 * day, now))

        assertEquals("已准备好", MoreBatteryInfoPolicy.daysToFullChargeText(0L, now))
        assertEquals("已准备好", MoreBatteryInfoPolicy.daysToFullChargeText(now - cycle, now))
        assertEquals("还剩 25 天", MoreBatteryInfoPolicy.daysToFullChargeText(now - 5 * day, now))
        assertEquals(
            "不足 1 天",
            MoreBatteryInfoPolicy.daysToFullChargeText(now - cycle + 3_600_000L, now),
        )
        assertEquals(now, MoreBatteryInfoPolicy.toggledLastFullyChargeTimeMs(true, now))
        assertEquals(1L, MoreBatteryInfoPolicy.toggledLastFullyChargeTimeMs(false, now))
    }

    @Test
    fun powerDetailPolicySelectsMethod1OnlyForTrueBranch() {
        val m1 = SampleMethods::class.java.getDeclaredMethod("first", Int::class.javaPrimitiveType!!)
        val m2 = SampleMethods::class.java.getDeclaredMethod("second")

        assertTrue(PowerDetailPolicy.isZeroArgBoolean(Boolean::class.javaPrimitiveType!!, 0))
        assertFalse(PowerDetailPolicy.isZeroArgBoolean(Boolean::class.javaObjectType, 0))
        assertFalse(PowerDetailPolicy.isZeroArgBoolean(Boolean::class.javaPrimitiveType!!, 1))

        assertTrue(PowerDetailPolicy.resultForMethod(true))
        assertFalse(PowerDetailPolicy.resultForMethod(false))
        assertTrue(PowerDetailPolicy.isSameMethod(m1, m1))
        assertFalse(PowerDetailPolicy.isSameMethod(m1, m2))
        assertFalse(PowerDetailPolicy.isSameMethod(m1, null))
    }

    @Test
    fun chargeUnlockSmartChargeAndBooleanPredicatesExcludeGameBooster() {
        val boolType = Boolean::class.javaPrimitiveType!!
        val intType = Int::class.javaPrimitiveType!!

        assertTrue(ChargeUnlockPolicy.isZeroArgBoolean(boolType, emptyArray()))
        assertFalse(ChargeUnlockPolicy.isZeroArgBoolean(Boolean::class.javaObjectType, emptyArray()))

        assertTrue(
            ChargeUnlockPolicy.isContextArgBoolean(
                boolType,
                arrayOf(String::class.java),
                String::class.java,
            ),
        )
        assertFalse(
            ChargeUnlockPolicy.isContextArgBoolean(
                boolType,
                arrayOf(Int::class.javaObjectType),
                String::class.java,
            ),
        )

        assertTrue(ChargeUnlockPolicy.isSmartChargeTarget("com.miui.powercenter.l", boolType, emptyArray()))
        assertTrue(
            ChargeUnlockPolicy.isSmartChargeTarget(
                "com.miui.powercenter.l",
                boolType,
                arrayOf(intType),
            ),
        )
        assertFalse(
            ChargeUnlockPolicy.isSmartChargeTarget(
                "com.miui.gamebooster.utils.o0",
                boolType,
                emptyArray(),
            ),
        )
        assertFalse(
            ChargeUnlockPolicy.isSmartChargeTarget(
                "com.miui.powercenter.l",
                boolType,
                arrayOf(String::class.java),
            ),
        )
        assertFalse(
            ChargeUnlockPolicy.isSmartChargeTarget(
                "com.miui.powercenter.l",
                Int::class.javaPrimitiveType!!,
                arrayOf(intType),
            ),
        )
    }

    @Test
    fun chargeUnlockVoidSetterAndFpsLockPredicates() {
        val boolType = Boolean::class.javaPrimitiveType!!
        val intType = Int::class.javaPrimitiveType!!

        assertTrue(
            ChargeUnlockPolicy.isBooleanArgVoidSetter(Void.TYPE, arrayOf(boolType)),
        )
        assertFalse(
            ChargeUnlockPolicy.isBooleanArgVoidSetter(Void.TYPE, arrayOf(intType)),
        )
        assertFalse(
            ChargeUnlockPolicy.isBooleanArgVoidSetter(Boolean::class.javaObjectType, arrayOf(boolType)),
        )
        assertEquals(
            ChargeUnlockPolicy.WirelessTipMode.VOID_BOOLEAN_ARG,
            ChargeUnlockPolicy.wirelessTipMode(Void.TYPE, arrayOf(boolType)),
        )
        assertNull(ChargeUnlockPolicy.wirelessTipMode(Void.TYPE, emptyArray()))
        assertNull(ChargeUnlockPolicy.wirelessTipMode(Void.TYPE, arrayOf(intType)))
        assertEquals(
            ChargeUnlockPolicy.WirelessTipMode.RETURN_TRUE,
            ChargeUnlockPolicy.wirelessTipMode(boolType, emptyArray()),
        )
        assertEquals(
            ChargeUnlockPolicy.WirelessTipMode.RETURN_TRUE,
            ChargeUnlockPolicy.wirelessTipMode(boolType, arrayOf(intType)),
        )
        assertEquals(
            ChargeUnlockPolicy.WirelessTipMode.RETURN_TRUE,
            ChargeUnlockPolicy.wirelessTipMode(Boolean::class.javaObjectType, emptyArray()),
        )
        assertNull(ChargeUnlockPolicy.wirelessTipMode(intType, emptyArray()))

        assertTrue(
            ChargeUnlockPolicy.isVoidMethodWithParams(
                Void.TYPE,
                arrayOf(String::class.java),
                arrayOf(String::class.java),
            ),
        )
        assertTrue(
            ChargeUnlockPolicy.isPrivateVoidMethodWithParams(
                Void.TYPE,
                Modifier.PRIVATE,
                arrayOf(String::class.java, intType),
                arrayOf(String::class.java, intType),
            ),
        )
        assertFalse(
            ChargeUnlockPolicy.isPrivateVoidMethodWithParams(
                Void.TYPE,
                Modifier.PUBLIC,
                arrayOf(String::class.java, intType),
                arrayOf(String::class.java, intType),
            ),
        )

        assertTrue(ChargeUnlockPolicy.shouldSkipRefreshWrite(60))
        assertTrue(ChargeUnlockPolicy.shouldSkipRefreshWrite(30))
        assertFalse(ChargeUnlockPolicy.shouldSkipRefreshWrite(61))
        assertFalse(ChargeUnlockPolicy.shouldSkipRefreshWrite(120))
        assertFalse(ChargeUnlockPolicy.shouldSkipRefreshWrite(null))
    }

    @Test
    fun usbInstallAndRootCheckPoliciesEnforceExactSignaturesAndDirections() {
        val voidArrayMethod = LocalApi::class.java.getDeclaredMethod("req", Array<Void>::class.java)
        val stringArrayMethod = LocalApi::class.java.getDeclaredMethod(
            "otherReq",
            Array<String>::class.java,
        )
        assertTrue(
            UsbInstallPolicy.isAdbRequestMethod(
                voidArrayMethod.returnType,
                voidArrayMethod.parameterTypes,
            ),
        )
        assertFalse(
            UsbInstallPolicy.isAdbRequestMethod(
                stringArrayMethod.returnType,
                stringArrayMethod.parameterTypes,
            ),
        )
        assertFalse(UsbInstallPolicy.isAdbRequestMethod(String::class.java, arrayOf(Void::class.java)))

        assertTrue(UsbInstallPolicy.isAdbStartVerifyMethod(Void.TYPE, emptyArray()))
        assertFalse(UsbInstallPolicy.isAdbStartVerifyMethod(Void.TYPE, arrayOf(String::class.java)))

        val boolType = Boolean::class.javaPrimitiveType!!
        assertTrue(UsbInstallPolicy.isInterceptEnabledGetter(boolType, emptyArray()))
        assertFalse(
            UsbInstallPolicy.isInterceptEnabledGetter(
                Boolean::class.javaObjectType,
                emptyArray(),
            ),
        )
        assertFalse(UsbInstallPolicy.interceptEnabledOverride())

        assertTrue(RootCheckPolicy.isCheckMethod(boolType, emptyArray(), Modifier.PUBLIC))
        assertFalse(
            RootCheckPolicy.isCheckMethod(
                boolType,
                emptyArray(),
                Modifier.PUBLIC or Modifier.ABSTRACT,
            ),
        )
        assertFalse(
            RootCheckPolicy.isCheckMethod(
                boolType,
                arrayOf(Int::class.javaPrimitiveType!!),
                Modifier.PUBLIC,
            ),
        )
        assertFalse(RootCheckPolicy.DISABLED_CHECK_RESULT)
    }

    @Test
    fun skipCountdownAndGameToastPoliciesMatchVerifiedTargets() {
        assertEquals("KET_STEP_COUNT", SkipCountdownPolicy.STEP_COUNT_KEY)
        assertEquals("KEY_ALLOW_ENABLE", SkipCountdownPolicy.ALLOW_ENABLE_KEY)
        assertEquals(0, SkipCountdownPolicy.stepCountValue())
        assertTrue(SkipCountdownPolicy.allowEnableValue())
        assertTrue(SkipCountdownPolicy.DIRECT_RESULT_OK_FLAG)

        val boolType = Boolean::class.javaPrimitiveType!!
        assertTrue(
            SkipCountdownPolicy.isDirectSkipMethod(
                Void.TYPE,
                arrayOf(boolType),
                Modifier.PUBLIC,
            ),
        )
        assertFalse(
            SkipCountdownPolicy.isDirectSkipMethod(
                Void.TYPE,
                arrayOf(boolType),
                Modifier.PUBLIC or Modifier.ABSTRACT,
            ),
        )
        assertFalse(
            SkipCountdownPolicy.isDirectSkipMethod(
                Void.TYPE,
                arrayOf(Int::class.javaPrimitiveType!!),
                Modifier.PUBLIC,
            ),
        )

        val viewParams = arrayOf<Class<*>>(String::class.java, Int::class.javaPrimitiveType!!)
        assertTrue(
            SkipCountdownPolicy.isInflateViewMethod(
                String::class.java,
                viewParams,
                viewParams,
            ),
        )
        assertFalse(SkipCountdownPolicy.isInflateViewMethod(Void.TYPE, viewParams, viewParams))

        assertTrue(GameToastPolicy.isSlotMethod(GameToastPolicy.SLOT_SHOW, Void.TYPE, 0))
        assertFalse(GameToastPolicy.isSlotMethod(GameToastPolicy.SLOT_SHOW, Void.TYPE, 1))
        assertTrue(GameToastPolicy.isSlotMethod(GameToastPolicy.SLOT_CANCEL, Void.TYPE, 4))
        assertFalse(GameToastPolicy.isSlotMethod(GameToastPolicy.SLOT_CANCEL, Void.TYPE, 0))
        assertFalse(GameToastPolicy.isSlotMethod(99, Void.TYPE, 4))
        assertFalse(GameToastPolicy.isSlotMethod(GameToastPolicy.SLOT_SHOW, String::class.java, 0))
    }
}
