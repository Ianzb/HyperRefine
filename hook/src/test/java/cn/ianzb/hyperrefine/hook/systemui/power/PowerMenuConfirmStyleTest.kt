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
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerMenuConfirmStyleTest {

    @Test
    fun largeScreenMatchesMiuixBreakpoint() {
        assertFalse(PowerMenuConfirmStyle.isLargeScreen(839f, 480f))
        assertFalse(PowerMenuConfirmStyle.isLargeScreen(840f, 479f))
        assertFalse(PowerMenuConfirmStyle.isLargeScreen(600f, 900f))
        assertTrue(PowerMenuConfirmStyle.isLargeScreen(840f, 480f))
        assertTrue(PowerMenuConfirmStyle.isLargeScreen(1000f, 700f))
    }

    @Test
    fun cornerRadiusMatchesMiuixDialogRules() {
        assertEquals(32f, PowerMenuConfirmStyle.cornerRadiusDp(0f, largeScreen = false), 0.001f)
        assertEquals(32f, PowerMenuConfirmStyle.cornerRadiusDp(40f, largeScreen = false), 0.001f)
        assertEquals(36f, PowerMenuConfirmStyle.cornerRadiusDp(48f, largeScreen = false), 0.001f)
        assertEquals(48f, PowerMenuConfirmStyle.cornerRadiusDp(80f, largeScreen = false), 0.001f)
        assertEquals(32f, PowerMenuConfirmStyle.cornerRadiusDp(80f, largeScreen = true), 0.001f)
        assertEquals(32f, PowerMenuConfirmStyle.cornerRadiusDp(0f, largeScreen = true), 0.001f)
    }

    @Test
    fun cardWidthIsCappedAt420Dp() {
        assertEquals(1260, PowerMenuConfirmStyle.cardWidthPx(2000, 3f))
        assertEquals(1008, PowerMenuConfirmStyle.cardWidthPx(1008, 3f))
        assertEquals(387, PowerMenuConfirmStyle.cardWidthPx(387, 1f))
        assertEquals(0, PowerMenuConfirmStyle.cardWidthPx(0, 3f))
        assertEquals(0, PowerMenuConfirmStyle.cardWidthPx(-1, 3f))
        assertEquals(0, PowerMenuConfirmStyle.cardWidthPx(100, 0f))
    }
}
