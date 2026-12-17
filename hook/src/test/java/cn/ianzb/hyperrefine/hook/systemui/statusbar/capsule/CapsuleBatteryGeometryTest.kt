package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Test

class CapsuleBatteryGeometryTest {

    @Test fun measuredDimensionKeepsNativeSizeWhenCapsuleFits() {
        assertEquals(40, CapsuleBatteryGeometry.measuredDimension(40, 24, 2, 2))
    }

    @Test fun measuredDimensionExpandsForCapsuleAndPadding() {
        assertEquals(44, CapsuleBatteryGeometry.measuredDimension(40, 40, 2, 2))
    }

    @Test fun childIsCenteredInsideContentArea() {
        assertEquals(10, CapsuleBatteryGeometry.childLeft(4, 30, 18))
        assertEquals(4, CapsuleBatteryGeometry.childLeft(4, 10, 18))
        assertEquals(6, CapsuleBatteryGeometry.childTop(3, 20, 14))
        assertEquals(3, CapsuleBatteryGeometry.childTop(3, 8, 14))
    }
}
