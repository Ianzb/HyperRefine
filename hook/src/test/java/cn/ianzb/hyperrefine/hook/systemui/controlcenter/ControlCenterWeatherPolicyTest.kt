package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCenterWeatherPolicyTest {

    @Test
    fun weatherFormattingHonorsCityToggleAndSkipsBlankParts() {
        val snapshot = ControlCenterWeatherPolicy.Snapshot(
            city = "  Beijing ",
            description = " Sunny ",
            temperature = " 25° ",
        )
        assertEquals("Beijing Sunny 25°", ControlCenterWeatherPolicy.formatWeather(snapshot, showCity = true))
        assertEquals("Sunny 25°", ControlCenterWeatherPolicy.formatWeather(snapshot, showCity = false))
        assertEquals(
            "Beijing",
            ControlCenterWeatherPolicy.formatWeather(ControlCenterWeatherPolicy.Snapshot(city = "Beijing"), true),
        )
        assertEquals(
            "Sunny",
            ControlCenterWeatherPolicy.formatWeather(ControlCenterWeatherPolicy.Snapshot(description = "Sunny"), true),
        )
        assertEquals(
            "Sunny 25°",
            ControlCenterWeatherPolicy.formatWeather(
                ControlCenterWeatherPolicy.Snapshot(city = " ", description = "Sunny", temperature = "25°"),
                true,
            ),
        )
        assertEquals(ControlCenterWeatherPolicy.PLACEHOLDER, ControlCenterWeatherPolicy.formatWeather(null, true))
        assertEquals(
            ControlCenterWeatherPolicy.PLACEHOLDER,
            ControlCenterWeatherPolicy.formatWeather(
                ControlCenterWeatherPolicy.Snapshot(city = " ", description = "", temperature = null),
                true,
            ),
        )
    }

    @Test
    fun orientationVisibilityPolicyMatchesHostModes() {
        assertTrue(ControlCenterWeatherPolicy.shouldShowPortrait(verticalMode = true))
        assertFalse(ControlCenterWeatherPolicy.shouldShowPortrait(verticalMode = false))
        assertTrue(ControlCenterWeatherPolicy.shouldShowClassicPortrait(orientation = 1))
        assertFalse(ControlCenterWeatherPolicy.shouldShowClassicPortrait(orientation = 2))
        assertFalse(ControlCenterWeatherPolicy.shouldShowClassicPortrait(orientation = -1))
    }

    @Test
    fun weatherActivationRequiresAttachedEnabledAndVisible() {
        assertTrue(
            ControlCenterWeatherPolicy.shouldActivateWeather(
                attached = true,
                enabled = true,
                componentVisible = true,
            ),
        )
        assertFalse(
            ControlCenterWeatherPolicy.shouldActivateWeather(
                attached = false,
                enabled = true,
                componentVisible = true,
            ),
        )
        assertFalse(
            ControlCenterWeatherPolicy.shouldActivateWeather(
                attached = true,
                enabled = false,
                componentVisible = true,
            ),
        )
        assertFalse(
            ControlCenterWeatherPolicy.shouldActivateWeather(
                attached = true,
                enabled = true,
                componentVisible = false,
            ),
        )
    }

    @Test
    fun staleWeatherResultsAreRejectedByGenerationAndActiveSubscribers() {
        assertTrue(
            ControlCenterWeatherPolicy.canConsumeWeatherResult(
                requestGeneration = 4L,
                currentGeneration = 4L,
                hasActiveSubscribers = true,
            ),
        )
        assertFalse(
            "生命周期变化后旧请求代次的结果必须丢弃",
            ControlCenterWeatherPolicy.canConsumeWeatherResult(
                requestGeneration = 4L,
                currentGeneration = 5L,
                hasActiveSubscribers = true,
            ),
        )
        assertFalse(
            "关闭天气或离开窗口后不得回写旧结果",
            ControlCenterWeatherPolicy.canConsumeWeatherResult(
                requestGeneration = 4L,
                currentGeneration = 4L,
                hasActiveSubscribers = false,
            ),
        )
    }
}
