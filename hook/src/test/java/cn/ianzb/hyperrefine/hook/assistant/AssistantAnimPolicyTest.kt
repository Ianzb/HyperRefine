package cn.ianzb.hyperrefine.hook.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull

class AssistantAnimPolicyTest {

    @Test
    fun geometryWithoutMamlRectUsesWholeSourceView() {
        val geometry = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 100, viewTop = 200, viewRight = 400, viewBottom = 500,
            rootLeft = 0, rootTop = 0, rootRight = 1200, rootBottom = 2608,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 0, mamlTop = 0, mamlRight = 0, mamlBottom = 0,
            hasMamlRect = false,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_FULL, geometry.crop)
        assertEquals(0, geometry.cropLeft)
        assertEquals(0, geometry.cropTop)
        assertEquals(300, geometry.width)
        assertEquals(300, geometry.height)
        assertEquals(100, geometry.screenLeft)
        assertEquals(200, geometry.screenTop)
        assertEquals(400, geometry.screenRight)
        assertEquals(500, geometry.screenBottom)
    }

    @Test
    fun mamlRectInsideSourceViewCropsSourceView() {
        val geometry = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 100, viewTop = 200, viewRight = 700, viewBottom = 800,
            rootLeft = 0, rootTop = 0, rootRight = 1200, rootBottom = 2608,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 140, mamlTop = 260, mamlRight = 660, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_REGION, geometry.crop)
        assertEquals(40, geometry.cropLeft)
        assertEquals(60, geometry.cropTop)
        assertEquals(520, geometry.width)
        assertEquals(440, geometry.height)
        assertEquals(140, geometry.screenLeft)
        assertEquals(260, geometry.screenTop)
        assertEquals(660, geometry.screenRight)
        assertEquals(700, geometry.screenBottom)
    }

    @Test
    fun mamlRectFromInnerChildCropsRootView() {
        val geometry = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 160, viewTop = 280, viewRight = 360, viewBottom = 480,
            rootLeft = 0, rootTop = 0, rootRight = 1200, rootBottom = 2608,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 140, mamlTop = 260, mamlRight = 660, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.ROOT_REGION, geometry.crop)
        assertEquals(140, geometry.cropLeft)
        assertEquals(260, geometry.cropTop)
        assertEquals(520, geometry.width)
        assertEquals(440, geometry.height)
    }

    @Test
    fun mamlRectFromInnerChildUsesNonZeroRootOriginAndCropOffsets() {
        val geometry = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 260, viewTop = 380, viewRight = 360, viewBottom = 480,
            rootLeft = 100, rootTop = 120, rootRight = 1300, rootBottom = 2728,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 140, mamlTop = 260, mamlRight = 660, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.ROOT_REGION, geometry.crop)
        assertEquals(40, geometry.cropLeft)
        assertEquals(140, geometry.cropTop)
        assertEquals(520, geometry.width)
        assertEquals(440, geometry.height)
        assertEquals(140, geometry.screenLeft)
        assertEquals(260, geometry.screenTop)
    }

    @Test
    fun invalidOrOutOfRootMamlRectFallsBackToWholeView() {
        val zero = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 100, viewTop = 200, viewRight = 400, viewBottom = 500,
            rootLeft = 0, rootTop = 0, rootRight = 1200, rootBottom = 2608,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 140, mamlTop = 260, mamlRight = 140, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_FULL, zero.crop)

        val offscreen = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 100, viewTop = 200, viewRight = 400, viewBottom = 500,
            rootLeft = 0, rootTop = 0, rootRight = 1200, rootBottom = 2608,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 140, mamlTop = 260, mamlRight = 1400, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_FULL, offscreen.crop)

        val negativeLeft = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 100, viewTop = 200, viewRight = 400, viewBottom = 500,
            rootLeft = 0, rootTop = 0, rootRight = 1200, rootBottom = 2608,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = -10, mamlTop = -20, mamlRight = 700, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_FULL, negativeLeft.crop)

        val outsideRoot = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 100, viewTop = 200, viewRight = 400, viewBottom = 500,
            rootLeft = 0, rootTop = 0, rootRight = 300, rootBottom = 300,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 400, mamlTop = 400, mamlRight = 700, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_FULL, outsideRoot.crop)

        // 源视图即根视图（根矩形未取到）且 MAML 矩形落在视图内时仍从视图裁剪。
        val rootIsView = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 0, viewTop = 0, viewRight = 1200, viewBottom = 2608,
            rootLeft = 0, rootTop = 0, rootRight = 0, rootBottom = 0,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 140, mamlTop = 260, mamlRight = 660, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_REGION, rootIsView.crop)
        assertEquals(140, rootIsView.cropLeft)
        assertEquals(260, rootIsView.cropTop)

        // 源视图即根视图且 MAML 矩形不在视图内、根矩形无效时回退整视图。
        val rootIsViewFallback = AssistantAnimPolicy.resolveGeometry(
            viewLeft = 0, viewTop = 0, viewRight = 300, viewBottom = 300,
            rootLeft = 0, rootTop = 0, rootRight = 0, rootBottom = 0,
            screenWidth = 1200, screenHeight = 2608,
            mamlLeft = 400, mamlTop = 400, mamlRight = 700, mamlBottom = 700,
            hasMamlRect = true,
        )
        assertEquals(AssistantAnimPolicy.Crop.VIEW_FULL, rootIsViewFallback.crop)
    }

    @Test
    fun cornerRadiusPrefersOutlineThenIconRatioThenCardDefault() {
        assertEquals(48, AssistantAnimPolicy.cornerRadius(300, 300, 48f, 3f))
        // 200px 图标不超过 96dp * 3 = 288px，按 22.5% 比例得到 45px。
        assertEquals(45, AssistantAnimPolicy.cornerRadius(200, 200, 0f, 3f))
        // 400px 超过图标阈值，按卡片 16dp * 3 = 48px 圆角。
        assertEquals(48, AssistantAnimPolicy.cornerRadius(400, 400, 0f, 3f))
        assertEquals(48, AssistantAnimPolicy.cornerRadius(800, 400, -1f, 3f))
        assertEquals(10, AssistantAnimPolicy.cornerRadius(20, 20, 15f, 3f))
        assertEquals(0, AssistantAnimPolicy.cornerRadius(0, 20, 15f, 3f))
    }

    @Test
    fun internalTargetIsSkippedAndExternalIsAnimated() {
        assertTrue(AssistantAnimPolicy.shouldSkipTarget(AssistantKeys.TARGET_PACKAGE))
        assertFalse(AssistantAnimPolicy.shouldSkipTarget("com.miui.home"))
        assertFalse(AssistantAnimPolicy.shouldSkipTarget("com.android.quicksearchbox"))
        assertFalse(AssistantAnimPolicy.shouldSkipTarget(null))
    }

    @Test
    fun armedWindowRespectsBounds() {
        assertTrue(AssistantAnimPolicy.isArmedFresh(0, 2500))
        assertTrue(AssistantAnimPolicy.isArmedFresh(2500, 2500))
        assertFalse(AssistantAnimPolicy.isArmedFresh(2501, 2500))
        assertFalse(AssistantAnimPolicy.isArmedFresh(-1, 2500))
    }

    @Test
    fun touchSlopDistinguishesClickFromScroll() {
        assertTrue(AssistantAnimPolicy.isWithinTouchSlop(0f, 0f, 24))
        assertTrue(AssistantAnimPolicy.isWithinTouchSlop(24f, -24f, 24))
        assertFalse(AssistantAnimPolicy.isWithinTouchSlop(25f, 0f, 24))
        assertFalse(AssistantAnimPolicy.isWithinTouchSlop(0f, -25f, 24))
    }

    @Test
    fun closeScaleLinkRequiresHomeEnterAndSourcelessRoundedExit() {
        assertTrue(AssistantAnimPolicy.shouldLinkCloseScale(true, 1, 1, false, true, false))
        assertFalse(AssistantAnimPolicy.shouldLinkCloseScale(false, 1, 1, false, true, false))
        assertFalse(AssistantAnimPolicy.shouldLinkCloseScale(true, 1, 1, true, true, false))
        assertFalse(AssistantAnimPolicy.shouldLinkCloseScale(true, 1, 2, false, true, false))
        assertFalse(AssistantAnimPolicy.shouldLinkCloseScale(true, -1, 1, false, true, false))
        assertFalse(AssistantAnimPolicy.shouldLinkCloseScale(true, 1, -1, false, true, false))
        assertFalse(AssistantAnimPolicy.shouldLinkCloseScale(true, 1, 1, false, false, false))
        assertFalse(AssistantAnimPolicy.shouldLinkCloseScale(true, 1, 1, false, true, true))
        assertTrue(AssistantAnimPolicy.isRoundedAnimationType(102))
        assertTrue(AssistantAnimPolicy.isRoundedAnimationType(103))
        assertFalse(AssistantAnimPolicy.isRoundedAnimationType(2))
        assertFalse(AssistantAnimPolicy.isRoundedAnimationType(104))
    }

    private open class Container(private val mDisplayContent: Int, private val launchedFromPackage: String)
    private class Record(pkg: String) : Container(42, pkg)

    @Test
    fun inheritedDisplayFieldAndCallerAreResolved() {
        val record = Record("com.miui.personalassistant")
        assertEquals(42, Record::class.java.fieldOrNull("mDisplayContent")?.get(record))
        assertTrue(isAssistantCaller(record))
        assertFalse(isAssistantCaller(Record("com.miui.home")))
    }

    @Test
    fun scaleDataMustMatchNativeDirectionAndOptions() {
        assertTrue(AssistantAnimPolicy.matchesScaleData(102, true, 202, 101))
        assertTrue(AssistantAnimPolicy.matchesScaleData(103, false, 203, 102))
        assertFalse(AssistantAnimPolicy.matchesScaleData(102, true, 202, 102))
        assertFalse(AssistantAnimPolicy.matchesScaleData(102, false, 203, 102))
        assertFalse(AssistantAnimPolicy.matchesScaleData(101, true, 201, 101))
    }

    @Test
    fun onlyNormalizeMatchingWarmTaskDirection() {
        assertEquals(1, AssistantAnimPolicy.prepareMode(101, 3))
        assertEquals(2, AssistantAnimPolicy.prepareMode(102, 4))
        for (mode in 0..6) {
            if (mode != 3) assertEquals(null, AssistantAnimPolicy.prepareMode(101, mode))
            if (mode != 4) assertEquals(null, AssistantAnimPolicy.prepareMode(102, mode))
            assertEquals(null, AssistantAnimPolicy.prepareMode(121, mode))
        }
    }
}
