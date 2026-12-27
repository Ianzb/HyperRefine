package cn.ianzb.hyperrefine.hook.systemui.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationWhitelistPolicyTest {

    @Test
    fun shouldActivate_onlyOnNonInternationalWithEnabledPref() {
        assertTrue(NotificationWhitelistPolicy.shouldActivate(true, false))
        assertFalse(NotificationWhitelistPolicy.shouldActivate(false, false))
        assertFalse(NotificationWhitelistPolicy.shouldActivate(true, true))
        assertFalse(NotificationWhitelistPolicy.shouldActivate(false, true))
    }

    @Test
    fun targetValue_disablesWhenActiveAndRestoresOriginalOtherwise() {
        assertFalse(NotificationWhitelistPolicy.targetValue(true, false, true))
        assertFalse(NotificationWhitelistPolicy.targetValue(true, false, false))
        assertTrue(NotificationWhitelistPolicy.targetValue(false, false, true))
        assertFalse(NotificationWhitelistPolicy.targetValue(false, false, false))
        // international build never activated -> keeps original
        assertTrue(NotificationWhitelistPolicy.targetValue(true, true, true))
        assertFalse(NotificationWhitelistPolicy.targetValue(true, true, false))
    }

    @Test
    fun shouldMount_shortCircuitsBuildCheckWhenDisabled() {
        var queried = false
        assertFalse(
            NotificationWhitelistPolicy.shouldMount(false) {
                queried = true
                true
            },
        )
        assertFalse(queried)
        assertTrue(NotificationWhitelistPolicy.shouldMount(true) { false })
        assertFalse(NotificationWhitelistPolicy.shouldMount(true) { true })
    }

    @Test
    fun fieldValidation_requiresStaticBoolean() {
        assertTrue(NotificationWhitelistPolicy.isValidField(isStatic = true, isBoolean = true))
        assertFalse(NotificationWhitelistPolicy.isValidField(isStatic = false, isBoolean = true))
        assertFalse(NotificationWhitelistPolicy.isValidField(isStatic = true, isBoolean = false))
        assertFalse(NotificationWhitelistPolicy.isValidField(isStatic = false, isBoolean = false))
    }
}
