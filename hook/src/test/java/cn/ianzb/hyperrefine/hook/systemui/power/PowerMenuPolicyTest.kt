/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.systemui.power

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerMenuPolicyTest {

    @Test
    fun leftSliderMapsUpToRecoveryAndDownToBootloader() {
        assertEquals("recovery", PowerMenuPolicy.reasonFor(PowerMenuSlider.LEFT, 0))
        assertEquals("bootloader", PowerMenuPolicy.reasonFor(PowerMenuSlider.LEFT, 1))
        assertNull(PowerMenuPolicy.reasonFor(PowerMenuSlider.LEFT, -1))
        assertNull(PowerMenuPolicy.reasonFor(PowerMenuSlider.LEFT, 2))
        assertNull(PowerMenuPolicy.reasonFor(PowerMenuSlider.LEFT, Int.MAX_VALUE))
    }

    @Test
    fun rightSliderUpMapsToFastbootdAndDownMapsToEdl() {
        assertEquals("fastboot", PowerMenuPolicy.reasonFor(PowerMenuSlider.RIGHT, 0))
        assertEquals("edl", PowerMenuPolicy.reasonFor(PowerMenuSlider.RIGHT, 1))
        assertNull(PowerMenuPolicy.reasonFor(PowerMenuSlider.RIGHT, -1))
        assertNull(PowerMenuPolicy.reasonFor(PowerMenuSlider.RIGHT, 2))
    }

    @Test
    fun onlyExpectedRebootReasonsAreProduced() {
        val reasons = mutableSetOf<String>()
        for (slider in listOf(PowerMenuSlider.LEFT, PowerMenuSlider.RIGHT)) {
            for (mode in -2..2) {
                PowerMenuPolicy.reasonFor(slider, mode)?.let(reasons::add)
            }
        }
        assertEquals(setOf("recovery", "bootloader", "fastboot", "edl"), reasons)
    }

    @Test
    fun everyAvailableReasonRequiresConfirmation() {
        var availableCount = 0
        for (slider in listOf(PowerMenuSlider.LEFT, PowerMenuSlider.RIGHT)) {
            for (mode in 0..1) {
                val reason = PowerMenuPolicy.reasonFor(slider, mode)
                if (reason != null) {
                    availableCount++
                    assertTrue(PowerMenuPolicy.requiresConfirmation(reason))
                }
            }
        }
        assertEquals(4, availableCount)
        assertFalse(PowerMenuPolicy.requiresConfirmation(null))
    }

    @Test
    fun labelsMatchSliderDirections() {
        assertEquals("Recovery", PowerMenuPolicy.labelFor(PowerMenuSlider.LEFT, 0))
        assertEquals("Fastboot", PowerMenuPolicy.labelFor(PowerMenuSlider.LEFT, 1))
        assertEquals("Fastbootd", PowerMenuPolicy.labelFor(PowerMenuSlider.RIGHT, 0))
        assertEquals("EDL", PowerMenuPolicy.labelFor(PowerMenuSlider.RIGHT, 1))
        assertNull(PowerMenuPolicy.labelFor(PowerMenuSlider.LEFT, 2))
        assertNull(PowerMenuPolicy.labelFor(PowerMenuSlider.RIGHT, -1))
    }

    @Test
    fun onlyWhitelistedReasonsAreAcceptedForRebootBridge() {
        assertEquals(
            setOf("recovery", "bootloader", "fastboot", "edl"),
            PowerMenuPolicy.SUPPORTED_REASONS,
        )
        PowerMenuPolicy.SUPPORTED_REASONS.forEach { reason ->
            assertTrue("expected valid reason: $reason", PowerMenuPolicy.isValidReason(reason))
        }
        listOf(
            null,
            "",
            "REBOOT",
            "shutdown",
            "recovery; reboot",
            "edl\nreboot",
            "recovery --prompt_and_wipe_data",
        ).forEach { reason ->
            assertFalse("expected invalid reason: $reason", PowerMenuPolicy.isValidReason(reason))
        }
    }
}
