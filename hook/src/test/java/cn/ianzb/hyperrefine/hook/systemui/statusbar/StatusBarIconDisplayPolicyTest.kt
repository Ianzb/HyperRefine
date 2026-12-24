package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarIconDisplayPolicyTest {

    private val wifi = StatusBarIconRegistry.byId(StatusBarIconRegistry.WIFI)!!
    private val clock = StatusBarIconRegistry.byId(StatusBarIconRegistry.CLOCK)!!

    @Test
    fun effectiveDisplayPrefersUnifiedDisplayThenCustomConditionThenMode() {
        assertEquals(
            "hidden",
            StatusBarIconDisplayPolicy.effectiveDisplay(
                StatusBarIconComponentConfig(display = "hidden", mode = StatusBarIconMode.ALWAYS),
            ),
        )
        assertEquals(
            "condition:data_on",
            StatusBarIconDisplayPolicy.effectiveDisplay(
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.DATA_ON,
                    mode = StatusBarIconMode.HIDDEN,
                ),
            ),
        )
        assertEquals(
            "cc_only_show",
            StatusBarIconDisplayPolicy.effectiveDisplay(
                StatusBarIconComponentConfig(mode = StatusBarIconMode.CC_ONLY_SHOW),
            ),
        )
        assertEquals(
            "system",
            StatusBarIconDisplayPolicy.effectiveDisplay(
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.NONE,
                ),
            ),
        )
    }

    @Test
    fun leftHostNormalizesControlCenterOnlyDisplayWhileRightHostKeepsIt() {
        val ccOnly = StatusBarIconComponentConfig(display = "cc_only_show")
        assertEquals(
            "system",
            StatusBarIconDisplayPolicy.effectiveDisplay(clock, ccOnly),
        )
        assertEquals(
            "system",
            StatusBarIconDisplayPolicy.effectiveDisplay(clock, ccOnly.copy(display = "cc_only_hide")),
        )
        assertEquals(
            "cc_only_show",
            StatusBarIconDisplayPolicy.effectiveDisplay(wifi, ccOnly),
        )
        assertEquals(
            "cc_only_hide",
            StatusBarIconDisplayPolicy.effectiveDisplay(wifi, ccOnly.copy(display = "cc_only_hide")),
        )
        assertEquals(
            "hidden",
            StatusBarIconDisplayPolicy.effectiveDisplay(wifi, ccOnly.copy(display = "hidden")),
        )
    }

    @Test
    fun customDisplayFlagDetectsNonDefaultConfiguration() {
        assertFalse(StatusBarIconDisplayPolicy.hasCustomDisplay(StatusBarIconComponentConfig()))
        assertFalse(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                StatusBarIconComponentConfig(display = "system"),
            ),
        )
        assertTrue(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                StatusBarIconComponentConfig(display = "always"),
            ),
        )
        assertTrue(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                StatusBarIconComponentConfig(mode = StatusBarIconMode.HIDDEN),
            ),
        )
        assertFalse(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                StatusBarIconComponentConfig(logic = StatusBarIconLogic.INVERTED),
            ),
        )
        assertFalse(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.NONE,
                ),
            ),
        )
        assertTrue(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.CONNECTED,
                ),
            ),
        )
        assertFalse(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                clock,
                StatusBarIconComponentConfig(display = "cc_only_show"),
            ),
        )
        assertTrue(
            StatusBarIconDisplayPolicy.hasCustomDisplay(
                wifi,
                StatusBarIconComponentConfig(display = "cc_only_show"),
            ),
        )
    }

    @Test
    fun explicitSystemDisplayIgnoresLegacyModeAndLogicOverrides() {
        val config = StatusBarIconComponentConfig(
            display = "system",
            mode = StatusBarIconMode.ALWAYS,
            condition = StatusBarIconCondition.CONNECTED,
            logic = StatusBarIconLogic.CUSTOM,
        )
        assertEquals("system", StatusBarIconDisplayPolicy.effectiveDisplay(config))
        assertFalse(StatusBarIconDisplayPolicy.hasCustomDisplay(config))
    }

    @Test
    fun displayClassificationHelpersRecognizeConditionAndControlCenterModes() {
        assertTrue(StatusBarIconDisplayPolicy.isControlCenterOnlyMode("cc_only_show"))
        assertTrue(StatusBarIconDisplayPolicy.isControlCenterOnlyMode("cc_only_hide"))
        assertFalse(StatusBarIconDisplayPolicy.isControlCenterOnlyMode("hidden"))
        assertTrue(StatusBarIconDisplayPolicy.isConditionDisplay("condition:connected"))
        assertFalse(StatusBarIconDisplayPolicy.isConditionDisplay("hidden"))
        assertEquals(
            StatusBarIconCondition.DATA_ON,
            StatusBarIconDisplayPolicy.conditionOf("condition:data_on"),
        )
        assertEquals(
            StatusBarIconCondition.NONE,
            StatusBarIconDisplayPolicy.conditionOf("condition:unknown"),
        )
    }

    @Test
    fun nativeDefaultBlockedSlotsFollowRightBlockListMembership() {
        listOf(
            StatusBarIconRegistry.MUTE,
            StatusBarIconRegistry.MICPHONE,
            StatusBarIconRegistry.HEADSET,
            StatusBarIconRegistry.MIKEY,
            StatusBarIconRegistry.PRIVACY_MODE,
            StatusBarIconRegistry.GPS,
            StatusBarIconRegistry.MISSED_CALL,
            StatusBarIconRegistry.CAST,
            StatusBarIconRegistry.BLUETOOTH_BATTERY,
            StatusBarIconRegistry.ETHERNET,
            StatusBarIconRegistry.NFC,
            StatusBarIconRegistry.TTY,
            StatusBarIconRegistry.STEALTH,
            StatusBarIconRegistry.SECOND_SPACE,
        ).forEach { id ->
            assertTrue(
                id,
                StatusBarIconDisplayPolicy.isBlockedByNativeDefault(
                    StatusBarIconRegistry.byId(id)!!,
                ),
            )
        }
        assertFalse(
            StatusBarIconDisplayPolicy.isBlockedByNativeDefault(
                StatusBarIconRegistry.byId(StatusBarIconRegistry.WIFI)!!,
            ),
        )
        assertFalse(
            StatusBarIconDisplayPolicy.isBlockedByNativeDefault(
                StatusBarIconRegistry.byId(StatusBarIconRegistry.BATTERY)!!,
            ),
        )
    }

    @Test
    fun hiddenForCoversStaticModesAndControlCenterHostState() {
        val alwaysTrue: (StatusBarIconCondition, Int) -> Boolean? = { _, _ -> true }
        assertEquals(
            true,
            StatusBarIconDisplayPolicy.hiddenFor("hidden", false, alwaysTrue),
        )
        assertEquals(
            false,
            StatusBarIconDisplayPolicy.hiddenFor("always", true, alwaysTrue),
        )
        assertEquals(
            true,
            StatusBarIconDisplayPolicy.hiddenFor("cc_only_show", false, alwaysTrue),
        )
        assertEquals(
            false,
            StatusBarIconDisplayPolicy.hiddenFor("cc_only_show", true, alwaysTrue),
        )
        assertEquals(
            true,
            StatusBarIconDisplayPolicy.hiddenFor("cc_only_hide", true, alwaysTrue),
        )
        assertEquals(
            false,
            StatusBarIconDisplayPolicy.hiddenFor("cc_only_hide", false, alwaysTrue),
        )
        assertEquals(
            false,
            StatusBarIconDisplayPolicy.hiddenFor("system", true, alwaysTrue),
        )
    }

    @Test
    fun conditionResultDrivesVisibilityAndUnknownKeepsSystemBehavior() {
        var seenCondition: StatusBarIconCondition? = null
        var seenAlarm: Int? = null
        val hidden = StatusBarIconDisplayPolicy.hiddenFor(
            display = "condition:connected",
            centerHost = false,
            conditionResult = { condition, alarm ->
                seenCondition = condition
                seenAlarm = alarm
                false
            },
            alarmWithinHours = 12,
        )
        assertTrue(hidden)
        assertEquals(StatusBarIconCondition.CONNECTED, seenCondition)
        assertEquals(12, seenAlarm)

        assertFalse(
            StatusBarIconDisplayPolicy.hiddenFor(
                display = "condition:connected",
                centerHost = false,
                conditionResult = { _, _ -> true },
            ),
        )
        assertFalse(
            StatusBarIconDisplayPolicy.hiddenFor(
                display = "condition:connected",
                centerHost = false,
                conditionResult = { _, _ -> null },
            ),
        )
        assertFalse(
            StatusBarIconDisplayPolicy.hiddenFor(
                display = "condition:none",
                centerHost = false,
                conditionResult = { _, _ -> false },
            ),
        )
    }
}
