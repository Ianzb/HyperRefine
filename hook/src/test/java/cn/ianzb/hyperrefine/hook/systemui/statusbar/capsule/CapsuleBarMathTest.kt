package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleBarMathTest {

    @Test fun extractSignalLevelKeepsBestOrClampsToRange() {
        assertEquals(2, CapsuleBarMath.extractSignalLevel(2, intArrayOf(), intArrayOf()))
        assertEquals(4, CapsuleBarMath.extractSignalLevel(7, intArrayOf(), intArrayOf()))
        assertEquals(0, CapsuleBarMath.extractSignalLevel(-1, intArrayOf(), intArrayOf()))
        assertEquals(3, CapsuleBarMath.extractSignalLevel(0, intArrayOf(1, 3, 2), intArrayOf()))
        assertEquals(4, CapsuleBarMath.extractSignalLevel(1, intArrayOf(0), intArrayOf(-90)))
    }

    @Test fun extractSignalLevelFallsBackToDbmOnlyWhenLevelIsLow() {
        assertEquals(4, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(-90)))
        assertEquals(4, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(-95)))
        assertEquals(3, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(-96)))
        assertEquals(3, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(-105)))
        assertEquals(2, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(-106)))
        assertEquals(2, CapsuleBarMath.extractSignalLevel(1, intArrayOf(0), intArrayOf(-115)))
        assertEquals(0, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(-116)))
        assertEquals(0, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(0)))
        assertEquals(0, CapsuleBarMath.extractSignalLevel(0, intArrayOf(0), intArrayOf(-140)))
        // 已有 2 格以上时不使用 dBm 兜底。
        assertEquals(2, CapsuleBarMath.extractSignalLevel(2, intArrayOf(0), intArrayOf(-90)))
    }

    @Test fun extractSignalLevelPrefersValidMiuiLevel() {
        // 手机实测：NR_SA ssRsrp=-82 时 AOSP level=2，但系统 miuiLevel=4（状态栏满格 4 格）。
        assertEquals(4, CapsuleBarMath.extractSignalLevel(2, intArrayOf(2), intArrayOf(-82), miuiLevel = 4))
        assertEquals(5, CapsuleBarMath.litDotCount(4, 5))
        assertEquals(0, CapsuleBarMath.extractSignalLevel(2, intArrayOf(2), intArrayOf(-82), miuiLevel = 0))
        // 无效 / 缺失的 miuiLevel 回退到原算法。
        assertEquals(2, CapsuleBarMath.extractSignalLevel(2, intArrayOf(2), intArrayOf(-82), miuiLevel = null))
        assertEquals(2, CapsuleBarMath.extractSignalLevel(2, intArrayOf(2), intArrayOf(-82), miuiLevel = -1))
        assertEquals(2, CapsuleBarMath.extractSignalLevel(2, intArrayOf(2), intArrayOf(-82), miuiLevel = 5))
    }

    @Test fun isNrDisplayMatchesTelephonyConstants() {
        assertTrue(CapsuleBarMath.isNrDisplay(20, 0))
        assertTrue(CapsuleBarMath.isNrDisplay(0, 3))
        assertTrue(CapsuleBarMath.isNrDisplay(13, 5))
        assertFalse(CapsuleBarMath.isNrDisplay(13, 0))
        assertFalse(CapsuleBarMath.isNrDisplay(13, 1))
        assertFalse(CapsuleBarMath.isNrDisplay(3, 2))
    }

    @Test fun resolveNetGenMapsLegacyRadioTypes() {
        assertEquals("5G", CapsuleBarMath.resolveNetGen(1, 0, nr = true))
        assertEquals("5G", CapsuleBarMath.resolveNetGen(20, 0, nr = true))

        assertEquals("4G", CapsuleBarMath.resolveNetGen(13, 0, nr = false))
        assertEquals("4G", CapsuleBarMath.resolveNetGen(18, 0, nr = false))
        assertEquals("4G", CapsuleBarMath.resolveNetGen(3, 1, nr = false))
        assertEquals("4G", CapsuleBarMath.resolveNetGen(3, 2, nr = false))

        for (type in listOf(3, 5, 6, 8, 9, 10, 12, 14, 15, 17)) {
            assertEquals("type=$type", "3G", CapsuleBarMath.resolveNetGen(type, 0, nr = false))
        }
        for (type in listOf(1, 2, 4, 7, 11, 16)) {
            assertEquals("type=$type", "2G", CapsuleBarMath.resolveNetGen(type, 0, nr = false))
        }
        assertEquals("4G", CapsuleBarMath.resolveNetGen(0, 0, nr = false))
        assertEquals("4G", CapsuleBarMath.resolveNetGen(99, 0, nr = false))
        assertEquals("4G", CapsuleBarMath.resolveNetGen(20, 0, nr = false))
    }

    @Test fun resolveActiveCellularGenFollowsDataSlotThenFallsBack() {
        assertEquals(
            "5G",
            CapsuleBarMath.resolveActiveCellularGen(
                dataSlot = 0,
                sim1Level = 3,
                sim2Level = 4,
                sim1NetGen = "5G",
                sim2NetGen = "4G",
                sim1Is5G = true,
                sim2Is5G = false,
            ),
        )
        assertEquals(
            "4G",
            CapsuleBarMath.resolveActiveCellularGen(
                dataSlot = 1,
                sim1Level = 3,
                sim2Level = 4,
                sim1NetGen = "5G",
                sim2NetGen = "4G",
                sim1Is5G = true,
                sim2Is5G = false,
            ),
        )
        assertEquals(
            "3G",
            CapsuleBarMath.resolveActiveCellularGen(-1, 3, 4, "3G", "4G", false, false),
        )
        assertEquals(
            "4G",
            CapsuleBarMath.resolveActiveCellularGen(-1, -1, 2, "5G", "4G", true, false),
        )
        assertEquals(
            "4G",
            CapsuleBarMath.resolveActiveCellularGen(-1, -1, -1, "5G", "5G", true, true),
        )
    }

    @Test fun resolveActiveCellularGenUsesIs5GWhenNetGenEmpty() {
        assertEquals(
            "5G",
            CapsuleBarMath.resolveActiveCellularGen(0, 3, 4, "", "4G", true, false),
        )
        assertEquals(
            "4G",
            CapsuleBarMath.resolveActiveCellularGen(0, 3, 4, "", "5G", false, true),
        )
        assertEquals(
            "5G",
            CapsuleBarMath.resolveActiveCellularGen(1, 3, 4, "4G", "", false, true),
        )
        assertEquals(
            "5G",
            CapsuleBarMath.resolveActiveCellularGen(-1, 2, -1, "", "", true, false),
        )
    }

    @Test fun litDotCountMapsLevelToFourOrFiveDots() {
        assertEquals(0, CapsuleBarMath.litDotCount(0, 4))
        assertEquals(1, CapsuleBarMath.litDotCount(1, 4))
        assertEquals(4, CapsuleBarMath.litDotCount(4, 4))
        assertEquals(4, CapsuleBarMath.litDotCount(9, 4))
        assertEquals(0, CapsuleBarMath.litDotCount(-2, 4))

        assertEquals(0, CapsuleBarMath.litDotCount(0, 5))
        assertEquals(1, CapsuleBarMath.litDotCount(1, 5))
        assertEquals(3, CapsuleBarMath.litDotCount(2, 5))
        assertEquals(4, CapsuleBarMath.litDotCount(3, 5))
        assertEquals(5, CapsuleBarMath.litDotCount(4, 5))
        assertEquals(5, CapsuleBarMath.litDotCount(8, 5))
        assertEquals(0, CapsuleBarMath.litDotCount(-1, 5))

        assertEquals(3, CapsuleBarMath.litDotCount(4, 3))
        assertEquals(0, CapsuleBarMath.litDotCount(2, 0))
    }

    @Test fun halfDistanceClampsBetweenMinAndMax() {
        assertEquals(10f, CapsuleBarMath.halfDistance(10f, 0f, 4f, 20f), 0.001f)
        assertEquals(20f, CapsuleBarMath.halfDistance(10f, 15f, 4f, 20f), 0.001f)
        assertEquals(4f, CapsuleBarMath.halfDistance(10f, -15f, 4f, 20f), 0.001f)
        assertEquals(6.75f, CapsuleBarMath.halfDistance(5.5f, 1.25f, 4f, 10f), 0.001f)
        assertEquals(8f, CapsuleBarMath.halfDistance(10f, 0f, 8f, 2f), 0.001f)
    }

    @Test fun capsuleHalfDistancePacksElementsAndAvoidsClipping() {
        val iconW = 6.9f
        val twoDigitW = 6.1f
        val threeDigitW = 9.1f
        val innerHalfSpan = 22.55f
        val edge = 0.95f
        val minGap = 0.75f

        assertEquals(
            11.05f,
            CapsuleBarMath.capsuleHalfDistance(11.05f, 0f, iconW, twoDigitW, innerHalfSpan, edge, minGap),
            0.001f,
        )
        val tightTwo = CapsuleBarMath.capsuleHalfDistance(11.05f, -6f, iconW, twoDigitW, innerHalfSpan, edge, minGap)
        val tightThree = CapsuleBarMath.capsuleHalfDistance(11.05f, -6f, iconW, threeDigitW, innerHalfSpan, edge, minGap)
        assertEquals((iconW + twoDigitW + minGap) * 0.5f, tightTwo, 0.001f)
        assertEquals((iconW + threeDigitW + minGap) * 0.5f, tightThree, 0.001f)
        assertTrue(2f * tightTwo - (iconW + twoDigitW) >= minGap - 0.001f)
        assertTrue(2f * tightThree - (iconW + threeDigitW) >= minGap - 0.001f)

        val wideThree = CapsuleBarMath.capsuleHalfDistance(11.05f, 6f, iconW, threeDigitW, innerHalfSpan, edge, minGap)
        assertEquals(innerHalfSpan - edge - threeDigitW, wideThree, 0.001f)
        assertTrue(wideThree + threeDigitW <= innerHalfSpan - edge + 0.001f)
    }

    @Test fun centeredGlyphBaselineCentersInkBoundsVertically() {
        val baseline = CapsuleBarMath.centeredGlyphBaseline(50f, -20, 2)
        assertEquals(59f, baseline, 0.001f)
        assertEquals(50f, ((baseline - 20f) + (baseline + 2f)) * 0.5f, 0.001f)
    }

    @Test fun externalIconOffsetConvertsClampedDpToPixels() {
        // 设置值 0 对应向左 2 dp；其余档位在此基础上线性偏移。
        assertEquals(-5.5f, CapsuleBarMath.externalIconOffsetPx(0, 2.75f), 0.001f)
        assertEquals(-11f, CapsuleBarMath.externalIconOffsetPx(-2, 2.75f), 0.001f)
        assertEquals(5.5f, CapsuleBarMath.externalIconOffsetPx(4, 2.75f), 0.001f)
        assertEquals(-13.75f, CapsuleBarMath.externalIconOffsetPx(-3, 2.75f), 0.001f)
        assertEquals(11f, CapsuleBarMath.externalIconOffsetPx(6, 2.75f), 0.001f)
        assertEquals(-22f, CapsuleBarMath.externalIconOffsetPx(-6, 2.75f), 0.001f)
        // 越界输入先按声明范围夹紧再叠加渲染偏移。
        assertEquals(11f, CapsuleBarMath.externalIconOffsetPx(20, 2.75f), 0.001f)
        assertEquals(-22f, CapsuleBarMath.externalIconOffsetPx(-20, 2.75f), 0.001f)
    }

    @Test fun horizontalOffsetPlanMovesCapsuleAndKeepsIconGap() {
        val opticalInset = -2.75f

        val zero = CapsuleBarMath.planHorizontalOffsets(0, opticalInset, 2.75f)
        assertEquals(-2.75f, zero.capsuleTranslationPx, 0.001f)
        assertEquals(0f, zero.extraLeftIconShiftPx, 0.001f)

        // 正向偏移移动胶囊自身，不推动左侧图标组。
        val right = CapsuleBarMath.planHorizontalOffsets(6, opticalInset, 2.75f)
        assertEquals(13.75f, right.capsuleTranslationPx, 0.001f)
        assertEquals(0f, right.extraLeftIconShiftPx, 0.001f)

        // 负向偏移移动胶囊自身，并把等量左移转给左侧图标组保持间距。
        val left = CapsuleBarMath.planHorizontalOffsets(-8, opticalInset, 2.75f)
        assertEquals(-24.75f, left.capsuleTranslationPx, 0.001f)
        assertEquals(22f, left.extraLeftIconShiftPx, 0.001f)

        val clamped = CapsuleBarMath.planHorizontalOffsets(40, opticalInset, 2.75f)
        assertEquals(63.25f, clamped.capsuleTranslationPx, 0.001f)
        assertEquals(0f, clamped.extraLeftIconShiftPx, 0.001f)
    }

    @Test fun capsuleRightTranslationClampsToHostRightEdge() {
        assertEquals(0f, CapsuleBarMath.maxCapsuleTranslationPx(1000, 1000), 0.001f)
        assertEquals(22f, CapsuleBarMath.maxCapsuleTranslationPx(1080, 1058), 0.001f)
        assertEquals(13.75f, CapsuleBarMath.clampCapsuleTranslationPx(13.75f, 22f), 0.001f)
        assertEquals(0f, CapsuleBarMath.clampCapsuleTranslationPx(13.75f, 0f), 0.001f)
        assertEquals(-24.75f, CapsuleBarMath.clampCapsuleTranslationPx(-24.75f, 0f), 0.001f)
        assertEquals(
            13.75f,
            CapsuleBarMath.clampCapsuleTranslationPx(13.75f, Float.POSITIVE_INFINITY),
            0.001f,
        )
    }

    @Test fun shiftedExternalIconOffsetCombinesLeftIconSettingAndCapsuleShift() {
        assertEquals(-5.5f, CapsuleBarMath.shiftedExternalIconOffsetPx(0, 0f, 2.75f), 0.001f)
        assertEquals(-22f, CapsuleBarMath.shiftedExternalIconOffsetPx(0, 16.5f, 2.75f), 0.001f)
        assertEquals(-8.25f, CapsuleBarMath.shiftedExternalIconOffsetPx(-1, 0f, 2.75f), 0.001f)
        assertEquals(-24.75f, CapsuleBarMath.shiftedExternalIconOffsetPx(-1, 16.5f, 2.75f), 0.001f)
    }
}
