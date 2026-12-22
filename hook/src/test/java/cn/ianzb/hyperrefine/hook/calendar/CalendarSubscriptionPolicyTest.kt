package cn.ianzb.hyperrefine.hook.calendar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarSubscriptionPolicyTest {

    @Test
    fun forcesExactlyTheSubscriptionFeatureKeys() {
        listOf(
            "key_subscription_display",
            "key_import_todo",
            "key_chinese_almanac_pref",
            "key_weather_display",
            "key_ai_time_parse",
        ).forEach { key ->
            assertTrue(key, CalendarSubscriptionPolicy.shouldForceEnabled(key))
        }
    }

    @Test
    fun leavesUnrelatedPreferencesUntouched() {
        assertFalse(CalendarSubscriptionPolicy.shouldForceEnabled(null))
        assertFalse(CalendarSubscriptionPolicy.shouldForceEnabled(""))
        assertFalse(CalendarSubscriptionPolicy.shouldForceEnabled("key_subscription_display_extra"))
        assertFalse(CalendarSubscriptionPolicy.shouldForceEnabled("key_weather_display_other"))
        assertFalse(CalendarSubscriptionPolicy.shouldForceEnabled("some_other_preference"))
    }
}
