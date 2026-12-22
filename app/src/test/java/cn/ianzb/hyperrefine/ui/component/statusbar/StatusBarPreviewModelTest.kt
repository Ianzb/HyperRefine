package cn.ianzb.hyperrefine.ui.component.statusbar

import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponentConfig
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconCondition
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconGroup
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconLogic
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconMode
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarPreviewModelTest {

    private val wifi = StatusBarIconRegistry.byId(StatusBarIconRegistry.WIFI)!!
    private val clock = StatusBarIconRegistry.byId(StatusBarIconRegistry.CLOCK)!!
    private val networkSpeed = StatusBarIconRegistry.byId(StatusBarIconRegistry.NETWORK_SPEED)!!

    private val rightOther = StatusBarIconComponent(
        id = "cast",
        slot = "cast",
        side = StatusBarIconSide.RIGHT,
        group = StatusBarIconGroup.SYSTEM_STATUS,
        reorderable = true,
    )

    @Test
    fun hiddenAndControlCenterOnlyModesAreNotShownInStatusBarPreview() {
        assertFalse(isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "hidden")))
        assertFalse(
            isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "cc_only_show")),
        )
        assertFalse(
            isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(mode = StatusBarIconMode.HIDDEN)),
        )
        assertTrue(isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "system")))
        assertTrue(isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "always")))
        assertTrue(
            isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "cc_only_hide")),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                rightOther,
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.CONNECTED,
                ),
            ),
        )
    }

    @Test
    fun leftComponentsNormalizeControlCenterOnlyDisplayToStatusBarVisible() {
        assertTrue(
            isStatusBarPreviewVisible(clock, StatusBarIconComponentConfig(display = "cc_only_show")),
        )
        assertTrue(
            isStatusBarPreviewVisible(clock, StatusBarIconComponentConfig(display = "cc_only_hide")),
        )
    }

    @Test
    fun clockPreviewUsesSampleFallbacksAndCustomPattern() {
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, false, "HH:mm:ss"))
        assertEquals("10/24", clockPreviewText(StatusBarIconRegistry.PAD_CLOCK, false, "HH:mm:ss"))
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, true, ""))
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, true, "   "))
        assertEquals("12:30:45", clockPreviewText(StatusBarIconRegistry.CLOCK, true, "HH:mm:ss"))
        assertEquals("10/24 12:30", clockPreviewText(StatusBarIconRegistry.PAD_CLOCK, true, "MM/dd HH:mm"))
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, true, "'"))
    }

    @Test
    fun previewTextSizeHonorsSingleLineDefaultAndManualOverrides() {
        assertEquals(7f, statusBarPreviewTextSize(StatusBarIconRegistry.NETWORK_SPEED, StatusBarIconComponentConfig()))
        assertEquals(
            14f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.NETWORK_SPEED,
                StatusBarIconComponentConfig(speedStyle = "single_line"),
            ),
        )
        assertEquals(
            10f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.NETWORK_SPEED,
                StatusBarIconComponentConfig(
                    speedStyle = "single_line",
                    fontSizeEnabled = true,
                    speedFontSize = 10f,
                    fontSize = 20f,
                ),
            ),
        )
        assertEquals(
            14f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.CLOCK,
                StatusBarIconComponentConfig(fontSizeEnabled = false, fontSize = 22f),
            ),
        )
        assertEquals(
            18f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.CLOCK,
                StatusBarIconComponentConfig(fontSizeEnabled = true, fontSize = 18f),
            ),
        )
    }

    @Test
    fun networkSpeedPreviewFollowsStyleUnitAndArrowOptions() {
        assertEquals(
            listOf("1.23 MB/s"),
            networkSpeedPreviewLines(StatusBarIconComponentConfig()),
        )
        assertEquals(
            listOf("1.23MB/s"),
            networkSpeedPreviewLines(StatusBarIconComponentConfig(speedStyle = "single_line")),
        )
        assertEquals(
            listOf("1.23"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "single_line", speedUnitStyle = "none"),
            ),
        )
        assertEquals(
            listOf("1.23M"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "single_line", speedUnitStyle = "k"),
            ),
        )
        assertEquals(
            listOf("1.23Mb/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "single_line", speedUnitStyle = "kbit_s"),
            ),
        )
        assertEquals(
            listOf("1.23"),
            networkSpeedPreviewLines(StatusBarIconComponentConfig(speedStyle = "number_only")),
        )
        assertEquals(
            listOf("↑\u2009856 KB/s", "↓\u20091.23 MB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "dual_line", speedDualUploadFirst = true),
            ),
        )
        assertEquals(
            listOf("↓\u20091.23 MB/s", "↑\u2009856 KB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "dual_line", speedDualUploadFirst = false),
            ),
        )
        assertEquals(
            listOf("1.23 MB/s\u2009▼", "856 KB/s\u2009▲"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(
                    speedStyle = "dual_line",
                    speedDualUploadFirst = false,
                    speedDualArrowStyle = "triangle",
                    speedDualArrowPosition = "right",
                ),
            ),
        )
        assertEquals(
            listOf("856 KB/s", "1.23 MB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(
                    speedStyle = "dual_line",
                    speedDualUploadFirst = true,
                    speedDualArrowStyle = "none",
                ),
            ),
        )
    }
}
