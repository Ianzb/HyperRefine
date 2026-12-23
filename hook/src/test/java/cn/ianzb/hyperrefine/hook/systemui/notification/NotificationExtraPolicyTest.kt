package cn.ianzb.hyperrefine.hook.systemui.notification

import cn.ianzb.hyperrefine.hook.xposed.parsePackageSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationExtraPolicyTest {

    @Test
    fun channelMenuPolicy_requiresPackageAndRealChannelId() {
        assertTrue(ChannelMenuRedirectPolicy.shouldRedirect("com.example.app", "chat_messages"))
        assertFalse(ChannelMenuRedirectPolicy.shouldRedirect(null, "chat_messages"))
        assertFalse(ChannelMenuRedirectPolicy.shouldRedirect("  ", "chat_messages"))
        assertFalse(ChannelMenuRedirectPolicy.shouldRedirect("com.example.app", null))
        assertFalse(ChannelMenuRedirectPolicy.shouldRedirect("com.example.app", ""))
        assertFalse(ChannelMenuRedirectPolicy.shouldRedirect("com.example.app", " \t "))
        assertFalse(ChannelMenuRedirectPolicy.shouldRedirect("com.example.app", ChannelMenuRedirectPolicy.NULL_CHANNEL_PLACEHOLDER))
    }

    @Test
    fun freeformAndMutePolicies_coverScreenAndZenBranches() {
        assertTrue(FreeformSlidePolicy.shouldForceCanSlide(true, false))
        assertFalse(FreeformSlidePolicy.shouldForceCanSlide(true, true))
        assertFalse(FreeformSlidePolicy.shouldForceCanSlide(false, false))

        assertEquals(NotificationMutePolicy.MODE_SCREEN_ON, NotificationMutePolicy.modeForKey(NotificationExtraKeys.SCREEN_ON_SILENT))
        assertEquals(NotificationMutePolicy.MODE_ZEN_FILTER, NotificationMutePolicy.modeForKey(NotificationExtraKeys.ZEN_SOUND_FIX))
        assertEquals(NotificationMutePolicy.MODE_NONE, NotificationMutePolicy.modeForKey("unknown_mute_key"))

        assertTrue(NotificationMutePolicy.shouldSuppressScreenOn(true))
        assertFalse(NotificationMutePolicy.shouldSuppressScreenOn(false))

        assertFalse(NotificationMutePolicy.shouldSuppressZenFilter(0))
        assertFalse(NotificationMutePolicy.shouldSuppressZenFilter(1))
        assertTrue(NotificationMutePolicy.shouldSuppressZenFilter(2))
        assertTrue(NotificationMutePolicy.shouldSuppressZenFilter(3))
        assertTrue(NotificationMutePolicy.shouldSuppressZenFilter(4))
    }

    @Test
    fun defaultExpandPolicy_gatesOnEnabledPackageKeyguardAndSummary() {
        val targets = setOf("com.example.chat", "com.example.mail")
        assertTrue(DefaultExpandPolicy.shouldExpand(true, "com.example.chat", false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpand(false, "com.example.chat", false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpand(true, "com.other.app", false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpand(true, "com.example.chat", false, false, emptySet()))
        assertFalse(DefaultExpandPolicy.shouldExpand(true, null, false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpand(true, "", false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpand(true, "com.example.chat", true, false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpand(true, "com.example.chat", false, true, targets))

        // 与 PACKAGE_LIST 解析函数集成：中英文逗号/分号/空白分隔与去重均生效。
        val parsed = parsePackageSet("com.a.one, com.b.two；com.c.three，com.a.one")
        assertEquals(setOf("com.a.one", "com.b.two", "com.c.three"), parsed)
        assertTrue(DefaultExpandPolicy.shouldExpand(true, "com.b.two", false, false, parsed))
        assertTrue(DefaultExpandPolicy.shouldExpand(true, "com.c.three", false, false, parsed))
        assertFalse(DefaultExpandPolicy.shouldExpand(true, "com.d.four", false, false, parsed))
    }

    @Test
    fun defaultExpandPolicy_paramUnlockAndHeadsUpBranches() {
        val targets = setOf("com.example.app")
        assertTrue(DefaultExpandPolicy.shouldChangeSystemExpandedParam(false, true, "com.example.app", false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldChangeSystemExpandedParam(true, true, "com.example.app", false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldChangeSystemExpandedParam(false, false, "com.example.app", false, false, targets))

        assertTrue(DefaultExpandPolicy.shouldExpandAfterKeyguardChange(false, false, false, true, "com.example.app", false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpandAfterKeyguardChange(true, false, false, true, "com.example.app", false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpandAfterKeyguardChange(false, true, false, true, "com.example.app", false, targets))
        assertFalse(DefaultExpandPolicy.shouldExpandAfterKeyguardChange(false, false, true, true, "com.example.app", false, targets))

        assertTrue(DefaultExpandPolicy.shouldPerformHeadsUpExpand(true, "com.example.app", false, false, true, false, true, targets))
        assertFalse(DefaultExpandPolicy.shouldPerformHeadsUpExpand(true, "com.example.app", false, false, false, false, true, targets))
        assertFalse(DefaultExpandPolicy.shouldPerformHeadsUpExpand(true, "com.example.app", false, false, true, true, true, targets))
        assertFalse(DefaultExpandPolicy.shouldPerformHeadsUpExpand(true, "com.example.app", false, false, true, false, false, targets))
        assertFalse(DefaultExpandPolicy.shouldPerformHeadsUpExpand(true, "com.example.app", true, false, true, false, true, targets))
    }

    @Test
    fun headsUpPolicy_checksConditionsAndClampsDelayRange() {
        assertTrue(HeadsUpAutoCollapsePolicy.shouldAutoDismiss(true, true, true, false, false))
        assertFalse(HeadsUpAutoCollapsePolicy.shouldAutoDismiss(false, true, true, false, false))
        assertFalse(HeadsUpAutoCollapsePolicy.shouldAutoDismiss(true, false, true, false, false))
        assertFalse(HeadsUpAutoCollapsePolicy.shouldAutoDismiss(true, true, false, false, false))
        assertFalse(HeadsUpAutoCollapsePolicy.shouldAutoDismiss(true, true, true, true, false))
        assertFalse(HeadsUpAutoCollapsePolicy.shouldAutoDismiss(true, true, true, false, true))

        assertEquals(1, HeadsUpAutoCollapsePolicy.MIN_DELAY_SECONDS)
        assertEquals(60, HeadsUpAutoCollapsePolicy.MAX_DELAY_SECONDS)
        assertEquals(5, HeadsUpAutoCollapsePolicy.DEFAULT_DELAY_SECONDS)
        assertEquals(1, HeadsUpAutoCollapsePolicy.clampDelaySeconds(0))
        assertEquals(1, HeadsUpAutoCollapsePolicy.clampDelaySeconds(-15))
        assertEquals(1, HeadsUpAutoCollapsePolicy.clampDelaySeconds(1))
        assertEquals(5, HeadsUpAutoCollapsePolicy.clampDelaySeconds(5))
        assertEquals(60, HeadsUpAutoCollapsePolicy.clampDelaySeconds(60))
        assertEquals(60, HeadsUpAutoCollapsePolicy.clampDelaySeconds(61))
        assertEquals(60, HeadsUpAutoCollapsePolicy.clampDelaySeconds(Int.MAX_VALUE))
    }

    @Test
    fun mediaPolicy_swapGateAndNotificationKeysAreDistinct() {
        assertTrue(MediaCustomActionsPolicy.canSwapLists(true, true, true))
        assertFalse(MediaCustomActionsPolicy.canSwapLists(false, true, true))
        assertFalse(MediaCustomActionsPolicy.canSwapLists(true, false, true))
        assertFalse(MediaCustomActionsPolicy.canSwapLists(true, true, false))

        val mountedKeys = setOf(
            NotificationExtraKeys.CHANNEL_MENU_REDIRECT,
            NotificationExtraKeys.FREE_FORM_SLIDE,
            NotificationExtraKeys.SCREEN_ON_SILENT,
            NotificationExtraKeys.ZEN_SOUND_FIX,
            NotificationExtraKeys.DEFAULT_EXPAND,
            NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE,
            NotificationExtraKeys.MEDIA_CUSTOM_ACTIONS_UNLOCK,
        )
        assertEquals(7, mountedKeys.size)
        assertFalse(NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES in mountedKeys)
        assertFalse(NotificationExtraKeys.HEADS_UP_COLLAPSE_DELAY in mountedKeys)
        assertTrue(NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES != NotificationExtraKeys.DEFAULT_EXPAND)
        assertTrue(NotificationExtraKeys.HEADS_UP_COLLAPSE_DELAY != NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE)
    }
}
