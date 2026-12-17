package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleTintTest {

    @Test fun useTintInDarkAreaFollowsNativeTint() {
        assertEquals(
            0xFF112233.toInt(),
            CapsuleTint.resolve(
                useTint = true,
                inDarkArea = true,
                darkIntensity = 0f,
                tintColor = 0xFF112233.toInt(),
                lightColor = Color.BLACK,
                darkColor = Color.WHITE,
            ),
        )
    }

    @Test fun useTintOutsideAreaFallsBackToWhite() {
        assertEquals(
            Color.WHITE,
            CapsuleTint.resolve(
                useTint = true,
                inDarkArea = false,
                darkIntensity = 1f,
                tintColor = 0xFF112233.toInt(),
                lightColor = Color.BLACK,
                darkColor = Color.WHITE,
            ),
        )
    }

    @Test fun noTintUsesNativeLightDarkColorsWithoutThresholdHack() {
        // 原生规则是 darkIntensity > 0 即取深色，没有 0.5 阈值。
        assertEquals(
            Color.WHITE,
            CapsuleTint.resolve(
                useTint = false,
                inDarkArea = true,
                darkIntensity = 0.1f,
                tintColor = 0,
                lightColor = Color.BLACK,
                darkColor = Color.WHITE,
            ),
        )
        assertEquals(
            Color.BLACK,
            CapsuleTint.resolve(
                useTint = false,
                inDarkArea = true,
                darkIntensity = 0f,
                tintColor = 0,
                lightColor = Color.BLACK,
                darkColor = Color.WHITE,
            ),
        )
        assertEquals(
            Color.WHITE,
            CapsuleTint.resolve(
                useTint = false,
                inDarkArea = true,
                darkIntensity = 1f,
                tintColor = 0,
                lightColor = Color.BLACK,
                darkColor = Color.WHITE,
            ),
        )
        assertEquals(
            Color.BLACK,
            CapsuleTint.resolve(
                useTint = false,
                inDarkArea = false,
                darkIntensity = 1f,
                tintColor = 0,
                lightColor = Color.BLACK,
                darkColor = Color.WHITE,
            ),
        )
    }

    @Test fun transparentOrMissingColorsFallBackToWhite() {
        assertEquals(
            Color.WHITE,
            CapsuleTint.resolve(true, true, 0f, 0, Color.BLACK, Color.WHITE),
        )
        assertEquals(
            Color.WHITE,
            CapsuleTint.resolve(true, true, 0f, 0x00112233, Color.BLACK, Color.WHITE),
        )
        assertEquals(
            Color.WHITE,
            CapsuleTint.resolve(false, true, 1f, 0, 0, 0),
        )
    }

    @Test fun areaRuleRequiresHalfWidthOverlapAndTopAnchoredRect() {
        assertTrue(CapsuleTint.isInArea(viewX = 100, viewWidth = 40, areaLeft = 0, areaRight = 200, areaTop = 0))
        assertFalse(CapsuleTint.isInArea(viewX = 100, viewWidth = 40, areaLeft = 0, areaRight = 119, areaTop = 0))
        assertFalse(CapsuleTint.isInArea(viewX = 100, viewWidth = 40, areaLeft = 0, areaRight = 200, areaTop = 10))
        assertFalse(CapsuleTint.isInArea(viewX = 0, viewWidth = 0, areaLeft = 0, areaRight = 200, areaTop = 0))
    }
}
