package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarIconRegistryTest {

    @Test
    fun componentsHaveUniqueIdsAndSlots() {
        assertEquals(46, StatusBarIconRegistry.components.size)
        val ids = StatusBarIconRegistry.components.map { it.id }
        assertEquals(StatusBarIconRegistry.components.size, ids.size)
        assertEquals(ids.size, ids.toSet().size)
        val slots = StatusBarIconRegistry.components.mapNotNull { it.slot }
        assertEquals(slots.size, slots.toSet().size)
    }

    @Test
    fun componentsUseStablePurposeGroups() {
        assertEquals(
            listOf(
                StatusBarIconGroup.TIME_TEXT,
                StatusBarIconGroup.NETWORK_CONNECTIVITY,
                StatusBarIconGroup.BATTERY_CHARGING,
                StatusBarIconGroup.SYSTEM_STATUS,
                StatusBarIconGroup.PRIVACY_PROMPT,
            ),
            StatusBarIconGroup.entries,
        )
        val expectedByGroup = mapOf(
            StatusBarIconGroup.TIME_TEXT to listOf(
                "operator", "clock", "pad_clock", "network_speed",
            ),
            StatusBarIconGroup.NETWORK_CONNECTIVITY to listOf(
                "nfc", "cast", "vpn", "ethernet", "bluetooth", "hotspot",
                "airplane", "mobile", "mobile_type", "no_sim", "wifi",
            ),
            StatusBarIconGroup.BATTERY_CHARGING to listOf(
                "bluetooth_handsfree_battery", "battery",
            ),
            StatusBarIconGroup.SYSTEM_STATUS to listOf(
                "mute", "headset", "mikey", "managed_profile", "second_space",
                "stealth", "tty", "alarm", "sound_box_group", "stereo",
                "sound_box_screen", "sound_box", "wireless_headset", "zen",
                "volume", "dist_compute", "glasses", "car", "tv", "pc", "pad", "phone",
            ),
            StatusBarIconGroup.PRIVACY_PROMPT to listOf(
                "notifications", "micphone", "privacy_mode", "gps",
                "location", "camera", "privacy",
            ),
        )
        expectedByGroup.forEach { (group, expectedIds) ->
            assertEquals(
                group.name,
                expectedIds,
                StatusBarIconRegistry.components.filter { it.group == group }.map { it.id },
            )
        }
        assertEquals(
            StatusBarIconRegistry.components.map { it.id }.toSet(),
            expectedByGroup.values.flatten().toSet(),
        )
    }

    @Test
    fun reorderableOrderKeepsKnownOrderAndAppendsMissing() {
        val snapshot = StatusBarIconSnapshot(
            enabled = true,
            order = listOf("mobile", "not-a-component", "wifi", "mobile"),
            configs = emptyMap(),
        )
        val order = snapshot.reorderableOrder()
        assertEquals(listOf("mobile", "mobile_type", "wifi"), order.take(3))
        assertTrue("clock" !in order)
        assertTrue("battery" !in order)
        assertTrue("location" in order)
        assertEquals(order.size, order.toSet().size)

        val custom = StatusBarIconSnapshot(
            enabled = true,
            order = listOf("wifi", "mobile_type", "mobile"),
            configs = emptyMap(),
        ).reorderableOrder()
        assertEquals(listOf("wifi", "mobile_type", "mobile"), custom.take(3))
    }

    @Test
    fun sidesFollowInstalledStatusBarLayout() {
        assertEquals(
            listOf("operator", "clock", "pad_clock", "notifications"),
            StatusBarIconRegistry.left.map { it.id },
        )
        val right = StatusBarIconRegistry.right.map { it.id }
        assertEquals(42, right.size)
        assertEquals("network_speed", right.first())
        assertEquals(
            listOf(
                "network_speed",
                "mute",
                "micphone",
                "headset",
                "mikey",
                "privacy_mode",
                "nfc",
                "gps",
                "managed_profile",
                "second_space",
                "cast",
                "location",
                "stealth",
                "tty",
                "alarm",
                "vpn",
                "ethernet",
                "bluetooth",
            ),
            right.take(18),
        )
        assertEquals("wifi", right[right.lastIndex - 2])
        assertEquals("battery", right[right.lastIndex - 1])
        assertEquals("privacy", right.last())
    }

    @Test
    fun independentNativeSlotsKeepOrderAndRetiredSlotsAreIgnored() {
        // config_statusBarIcons 中除 handle/handle_battery 与 demo 槽外的可见图标。
        val nativeSlots = listOf(
            "network_speed", "mute", "micphone", "headset", "mikey", "privacy_mode",
            "nfc", "gps", "missed_call", "managed_profile", "second_space", "cast",
            "location", "stealth", "tty", "alarm_clock", "vpn", "ethernet",
            "bluetooth", "bluetooth_handsfree_battery", "hotspot", "sound_box_group",
            "stereo", "sound_box_screen", "sound_box", "wireless_headset", "zen",
            "volume", "dist_compute", "camera", "glasses", "car", "tv", "pc", "pad",
            "phone", "hd", "airplane", "mobile", "no_sim", "wifi",
        )
        assertEquals(
            nativeSlots.filterNot { it == "hd" || it == "missed_call" },
            StatusBarIconRegistry.right.filterNot { it.synthetic }.mapNotNull { it.slot },
        )
        for (legacy in listOf("hd", "missed_call")) {
            assertEquals(null, StatusBarIconRegistry.byId(legacy))
            assertEquals(null, StatusBarIconRegistry.bySlot[legacy])
        }
        val synthetic = StatusBarIconRegistry.right.single { it.synthetic }
        assertEquals(StatusBarIconRegistry.MOBILE_TYPE, synthetic.id)
        assertEquals("mobile_type", synthetic.slot)
        assertEquals(
            listOf("mobile", "mobile_type", "no_sim"),
            StatusBarIconRegistry.right
                .filter { it.id in listOf("mobile", "mobile_type", "no_sim") }
                .map { it.id },
        )
        assertTrue(synthetic.reorderable)
        assertTrue(synthetic.textual)
    }

    @Test
    fun modeOrderMatchesVisibilitySemantics() {
        assertEquals(
            listOf("system", "always", "cc_only_hide", "cc_only_show", "hidden"),
            StatusBarIconMode.entries.map { it.value },
        )
    }

    @Test
    fun unifiedDisplayDrivesRuntimeMode() {
        assertEquals(
            StatusBarIconMode.ALWAYS,
            normalizedMode("always", StatusBarIconMode.SYSTEM),
        )
        assertEquals(
            StatusBarIconMode.HIDDEN,
            normalizedMode("hidden", StatusBarIconMode.ALWAYS),
        )
        assertEquals(
            StatusBarIconMode.SYSTEM,
            normalizedMode("condition:connected", StatusBarIconMode.ALWAYS),
        )
        assertEquals(
            StatusBarIconMode.SYSTEM,
            normalizedMode("", StatusBarIconMode.SYSTEM),
        )
    }

    @Test
    fun modeAndLogicFallBackToSafeDefaults() {
        assertEquals(StatusBarIconMode.SYSTEM, StatusBarIconMode.from("broken"))
        assertEquals(StatusBarIconLogic.DEFAULT, StatusBarIconLogic.from(null))
        assertEquals(StatusBarIconCondition.NONE, StatusBarIconCondition.from("broken"))
    }

    @Test
    fun mobileTypeUsesHalfStepRecommendedFontSize() {
        assertEquals(13.5f, StatusBarIconRegistry.recommendedFontSizeFloat(StatusBarIconRegistry.MOBILE_TYPE))
        assertEquals(14f, StatusBarIconRegistry.recommendedFontSizeFloat(StatusBarIconRegistry.CLOCK))
    }
}
