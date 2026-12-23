package cn.ianzb.hyperrefine.hook.securitycenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarSicknessExtraPolicyTest {

    private class SensorStub {
        fun support(context: String): Boolean = context.isNotEmpty()
    }

    private class StaticSensorStub {
        companion object {
            @JvmStatic
            fun support(context: String): Boolean = context.isNotEmpty()

            @JvmStatic
            fun timing(context: String): Int = context.length
        }
    }

    @Test
    fun resolveSupport_combinesOriginalAndBothSensors() {
        assertTrue(CarSicknessPolicy.resolveSupport(originalSupported = true, hasLinearAccel = false, hasGyroscope = false))
        assertTrue(CarSicknessPolicy.resolveSupport(originalSupported = true, hasLinearAccel = false, hasGyroscope = true))
        assertTrue(CarSicknessPolicy.resolveSupport(originalSupported = true, hasLinearAccel = true, hasGyroscope = false))
        assertTrue(CarSicknessPolicy.resolveSupport(originalSupported = true, hasLinearAccel = true, hasGyroscope = true))

        assertTrue(CarSicknessPolicy.resolveSupport(originalSupported = false, hasLinearAccel = true, hasGyroscope = true))
        assertFalse(CarSicknessPolicy.resolveSupport(originalSupported = false, hasLinearAccel = true, hasGyroscope = false))
        assertFalse(CarSicknessPolicy.resolveSupport(originalSupported = false, hasLinearAccel = false, hasGyroscope = true))
        assertFalse(CarSicknessPolicy.resolveSupport(originalSupported = false, hasLinearAccel = false, hasGyroscope = false))
    }

    @Test
    fun normalizeRemindTiming_onlyZeroMeansWhileDriving() {
        assertEquals(CarSicknessPolicy.REMIND_WHILE_DRIVING, CarSicknessPolicy.normalizeRemindTiming(0))
        assertEquals(CarSicknessPolicy.REMIND_ALWAYS, CarSicknessPolicy.normalizeRemindTiming(1))
        assertEquals(CarSicknessPolicy.REMIND_ALWAYS, CarSicknessPolicy.normalizeRemindTiming(2))
        assertEquals(CarSicknessPolicy.REMIND_ALWAYS, CarSicknessPolicy.normalizeRemindTiming(-1))
        assertEquals(0, CarSicknessPolicy.REMIND_WHILE_DRIVING)
        assertEquals(1, CarSicknessPolicy.REMIND_ALWAYS)
    }

    @Test
    fun staticMethodSignature_checksStaticModifierParamsAndReturnType() {
        val contextNames = listOf("java.lang.String")
        val instanceSupport = SensorStub::class.java.getDeclaredMethod("support", String::class.java)
        val staticSupport = StaticSensorStub::class.java.getDeclaredMethod("support", String::class.java)
        val staticTiming = StaticSensorStub::class.java.getDeclaredMethod("timing", String::class.java)

        assertTrue(CarSicknessPolicy.isStaticMethodSignature(staticSupport, contextNames, "boolean"))
        assertFalse(CarSicknessPolicy.isStaticMethodSignature(instanceSupport, contextNames, "boolean"))
        assertTrue(CarSicknessPolicy.isStaticMethodSignature(staticTiming, contextNames, "int"))
        assertFalse(CarSicknessPolicy.isStaticMethodSignature(staticTiming, contextNames, "boolean"))
        assertFalse(CarSicknessPolicy.isStaticMethodSignature(staticSupport, listOf("java.lang.CharSequence"), "boolean"))
        assertFalse(CarSicknessPolicy.isStaticMethodSignature(staticSupport, emptyList(), "boolean"))
        assertFalse(CarSicknessPolicy.isStaticMethodSignature(null, contextNames, "boolean"))
    }

    @Test
    fun remindTimingNormalizationPropertyAcrossWideRange() {
        for (raw in -100..100) {
            val normalized = CarSicknessPolicy.normalizeRemindTiming(raw)
            assertTrue(normalized == 0 || normalized == 1)
            if (raw == 0) {
                assertEquals(0, normalized)
            } else {
                assertEquals(1, normalized)
            }
        }
        // 模拟持久化值经 Settings.System 读取并归一后与服务 action 选择的映射一致性
        val persistedValues = listOf(0, 1, 7, -3)
        val normalizedValues = persistedValues.map { CarSicknessPolicy.normalizeRemindTiming(it) }
        assertEquals(listOf(0, 1, 1, 1), normalizedValues)
        assertEquals(listOf(true, false, false, false), normalizedValues.map { it == 0 })
    }
}
