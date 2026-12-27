package cn.ianzb.hyperrefine.hook.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCorePolicyTest {

    @Test
    fun googleHeaderPolicyMatchesByIdComponentOrTitle() {
        val candidate = HeaderInfo(1001L, "Google", "com.google.android.gms.app.settings.GoogleSettings", "com.google.android.gms")
        assertTrue(GoogleHeaderPolicy.isSameHeaderEntry(candidate.copy(id = 0L), candidate))
        assertTrue(
            GoogleHeaderPolicy.isSameHeaderEntry(
                HeaderInfo(0L, null, candidate.componentClass, null),
                candidate,
            ),
        )
        assertTrue(
            GoogleHeaderPolicy.isSameHeaderEntry(
                HeaderInfo(0L, "  Google  ", null, null),
                candidate,
            ),
        )
        assertFalse(
            GoogleHeaderPolicy.isSameHeaderEntry(
                HeaderInfo(2002L, "Other", "com.example.Settings", "com.example"),
                candidate,
            ),
        )
        assertFalse(
            GoogleHeaderPolicy.isSameHeaderEntry(
                HeaderInfo(0L, null, candidate.componentClass, "com.other.pkg"),
                candidate,
            ),
        )
        assertTrue(
            GoogleHeaderPolicy.isSameHeaderEntry(
                HeaderInfo(0L, null, candidate.componentClass, "com.other.pkg"),
                candidate.copy(componentPackage = null),
            ),
        )
    }

    @Test
    fun googleHeaderPolicyAddDecisionCoversEmptyAndOverlapCases() {
        val google = HeaderInfo(1001L, "Google", "com.google.Settings", "com.google.android.gms")
        val other = HeaderInfo(2002L, "About", "com.android.settings.About", "com.android.settings")
        assertFalse(GoogleHeaderPolicy.shouldAddGoogleHeaders(listOf(other), emptyList()))
        assertTrue(GoogleHeaderPolicy.shouldAddGoogleHeaders(emptyList(), listOf(google)))
        assertTrue(GoogleHeaderPolicy.shouldAddGoogleHeaders(listOf(other), listOf(google)))
        assertFalse(GoogleHeaderPolicy.shouldAddGoogleHeaders(listOf(other, google), listOf(google)))
    }

    @Test
    fun notificationPrefsVisibilityPolicyAvoidsImportanceConflict() {
        for (key in listOf("badge", "setting_badge", "allow_keyguard")) {
            assertTrue(NotificationPrefsPolicy.shouldRestoreVisibility(key, hrImportanceEnabled = true))
            assertTrue(NotificationPrefsPolicy.shouldRestoreVisibility(key, hrImportanceEnabled = false))
        }
        assertTrue(NotificationPrefsPolicy.shouldRestoreVisibility("importance", hrImportanceEnabled = false))
        assertFalse(NotificationPrefsPolicy.shouldRestoreVisibility("importance", hrImportanceEnabled = true))
        assertFalse(NotificationPrefsPolicy.shouldRestoreVisibility("priority", hrImportanceEnabled = false))
        assertFalse(NotificationPrefsPolicy.shouldRestoreVisibility("main_category", hrImportanceEnabled = true))
        assertFalse(NotificationPrefsPolicy.shouldRestoreVisibility(null, hrImportanceEnabled = false))
    }

    @Test
    fun wifiPasswordQuoteStrippingAndFallbackTexts() {
        assertEquals("abc123", WifiPasswordPolicy.stripOuterDoubleQuotes("\"abc123\""))
        assertEquals("abc123", WifiPasswordPolicy.stripOuterDoubleQuotes("abc123"))
        assertEquals("abc", WifiPasswordPolicy.stripOuterDoubleQuotes("\"abc"))
        assertEquals("abc", WifiPasswordPolicy.stripOuterDoubleQuotes("abc\""))
        assertEquals("", WifiPasswordPolicy.stripOuterDoubleQuotes("\"\""))
        assertEquals("", WifiPasswordPolicy.stripOuterDoubleQuotes("\""))
        assertEquals("", WifiPasswordPolicy.stripOuterDoubleQuotes(""))
        assertNull(WifiPasswordPolicy.stripOuterDoubleQuotes(null))

        assertEquals(WifiPasswordPolicy.EMPTY_PASSWORD_TEXT, WifiPasswordPolicy.displayPasswordText(null))
        assertEquals(WifiPasswordPolicy.EMPTY_PASSWORD_TEXT, WifiPasswordPolicy.displayPasswordText("  "))
        assertEquals("p@ss\"word", WifiPasswordPolicy.displayPasswordText("p@ss\"word"))

        assertEquals("MiHome_5G", WifiPasswordPolicy.dialogTitle("MiHome_5G"))
        assertEquals(WifiPasswordPolicy.DIALOG_DEFAULT_TITLE, WifiPasswordPolicy.dialogTitle(""))
        assertEquals(WifiPasswordPolicy.DIALOG_DEFAULT_TITLE, WifiPasswordPolicy.dialogTitle(null))

        assertTrue(WifiPasswordPolicy.isPasswordCopyable("abc"))
        assertFalse(WifiPasswordPolicy.isPasswordCopyable(""))
        assertFalse(WifiPasswordPolicy.isPasswordCopyable("   "))
        assertFalse(WifiPasswordPolicy.isPasswordCopyable(null))
    }

    @Test
    fun overlayDirectPolicyChecksActionSchemeAndSsp() {
        val action = OverlayDirectPolicy.OVERLAY_ACTION
        assertTrue(OverlayDirectPolicy.shouldRedirectOverlay(action, "package", "com.example.app", action))
        assertFalse(OverlayDirectPolicy.shouldRedirectOverlay("android.settings.SETTINGS", "package", "com.example.app", action))
        assertFalse(OverlayDirectPolicy.shouldRedirectOverlay(action, "http", "com.example.app", action))
        assertFalse(OverlayDirectPolicy.shouldRedirectOverlay(action, "package", "", action))
        assertFalse(OverlayDirectPolicy.shouldRedirectOverlay(action, "package", "   ", action))
        assertFalse(OverlayDirectPolicy.shouldRedirectOverlay(action, "package", null, action))
        assertFalse(OverlayDirectPolicy.shouldRedirectOverlay(null, "package", "com.example.app", action))
    }

    @Test
    fun unknownSourcesDirectPolicyChecksActionSchemeAndSsp() {
        val action = OverlayDirectPolicy.UNKNOWN_SOURCES_ACTION
        assertEquals("android.settings.MANAGE_UNKNOWN_APP_SOURCES", action)
        assertTrue(OverlayDirectPolicy.shouldRedirectUnknownSources(action, "package", "com.example.app"))
        assertTrue(OverlayDirectPolicy.shouldRedirectUnknownSources(action, "package", "com.example.app", action))
        assertFalse(OverlayDirectPolicy.shouldRedirectUnknownSources("android.settings.SETTINGS", "package", "com.example.app"))
        assertFalse(OverlayDirectPolicy.shouldRedirectUnknownSources(action, "http", "com.example.app"))
        assertFalse(OverlayDirectPolicy.shouldRedirectUnknownSources(action, "package", "   "))
        assertFalse(OverlayDirectPolicy.shouldRedirectOverlay(action, "package", "com.example.app"))
        assertFalse(OverlayDirectPolicy.shouldRedirectUnknownSources(OverlayDirectPolicy.OVERLAY_ACTION, "package", "com.example.app"))
    }

    @Test
    fun linkTurboThirdPartyFlagPolicy() {
        assertTrue(LinkTurboPolicy.isThirdPartyFlags(0, flagSystemMask = 1))
        assertFalse(LinkTurboPolicy.isThirdPartyFlags(1, flagSystemMask = 1))
        assertTrue(LinkTurboPolicy.isThirdPartyFlags(0x80 or 0x4, flagSystemMask = 1))
        assertFalse(LinkTurboPolicy.isThirdPartyFlags(0x80, flagSystemMask = 0x80))
        assertFalse(LinkTurboPolicy.isThirdPartyFlags(0, flagSystemMask = 0))
    }

    @Test
    fun linkTurboCacheFreshnessAndPackageDedupe() {
        assertTrue(LinkTurboPolicy.isCacheFresh(1_001L, 1_000L, 60_000L))
        assertTrue(LinkTurboPolicy.isCacheFresh(60_999L, 1_000L, 60_000L))
        assertFalse(LinkTurboPolicy.isCacheFresh(61_000L, 1_000L, 60_000L))
        assertFalse(LinkTurboPolicy.isCacheFresh(999L, 1_000L, 60_000L))
        assertFalse(LinkTurboPolicy.isCacheFresh(1_000L, 0L, 60_000L))
        assertFalse(LinkTurboPolicy.isCacheFresh(2_000L, 1_000L, 0L))

        assertEquals(
            listOf("com.a", "com.b"),
            LinkTurboPolicy.dedupePackageNames(listOf("com.a", null, "", " ", "com.b", "com.a")),
        )
    }

    @Test
    fun vpnLegacyTypeSetAndPositionMappingRoundTrip() {
        for (type in 0..5) assertTrue(VpnTypesPolicy.isAllowedLegacyType(type))
        for (type in listOf(-1, 6, 7, 8, 9, 100)) assertFalse(VpnTypesPolicy.isAllowedLegacyType(type))

        for (position in 0..8) {
            val type = VpnTypesPolicy.typeAtIndex(position)
            assertEquals(position, type)
            assertEquals(position, VpnTypesPolicy.indexOfType(type))
        }
        assertNull(VpnTypesPolicy.typeAtIndex(-1))
        assertNull(VpnTypesPolicy.typeAtIndex(9))
        assertEquals(-1, VpnTypesPolicy.indexOfType(9))
        assertEquals(-1, VpnTypesPolicy.indexOfType("6"))
        assertEquals(-1, VpnTypesPolicy.indexOfType(null))
    }

    @Test
    fun vpnLabelsAndOldSelectionStayAligned() {
        assertEquals(9, VpnTypesPolicy.EXTENDED_VPN_TYPES.size)
        assertEquals(9, VpnTypesPolicy.DEFAULT_VPN_LABELS.size)
        assertEquals("PPTP", VpnTypesPolicy.DEFAULT_VPN_LABELS[0])
        assertEquals("IKEv2/IPSec MSCHAPv2", VpnTypesPolicy.DEFAULT_VPN_LABELS[6])

        val localizedTail = listOf("IKE A", "IKE B", "IKE C")
        val merged = VpnTypesPolicy.buildLabels(localizedTail)
        assertEquals(9, merged.size)
        assertEquals(VpnTypesPolicy.DEFAULT_VPN_LABELS.take(6), merged.take(6))
        assertEquals(localizedTail, merged.drop(6))

        assertEquals(VpnTypesPolicy.DEFAULT_VPN_LABELS, VpnTypesPolicy.buildLabels(emptyList()))
        assertEquals(VpnTypesPolicy.DEFAULT_VPN_LABELS, VpnTypesPolicy.buildLabels(listOf("only one", null, "")))

        assertEquals(6, VpnTypesPolicy.mapOldSelection(0, 3))
        assertEquals(7, VpnTypesPolicy.mapOldSelection(1, 3))
        assertEquals(8, VpnTypesPolicy.mapOldSelection(2, 3))
        assertEquals(4, VpnTypesPolicy.mapOldSelection(4, 9))
        assertEquals(-1, VpnTypesPolicy.mapOldSelection(-1, 3))
        assertEquals(-1, VpnTypesPolicy.mapOldSelection(9, 9))
    }

    @Test
    fun enhanceOverrideValueOnlyForPrimitiveBooleanAndKeysMapped() {
        assertEquals(true, EnhancePredicatePolicy.overrideResultOrNull(java.lang.Boolean.TYPE))
        for (otherType in listOf(
            Integer.TYPE,
            java.lang.Long.TYPE,
            java.lang.Void.TYPE,
            String::class.java,
            Int::class.javaObjectType,
            Boolean::class.javaObjectType,
        )) {
            assertNull(EnhancePredicatePolicy.overrideResultOrNull(otherType))
        }
        assertNull(EnhancePredicatePolicy.overrideResultOrNull(null))

        val keys = listOf(
            SettingsExtraKeys.DISPLAY_ENHANCE_AI,
            SettingsExtraKeys.DISPLAY_ENHANCE_MEMC,
            SettingsExtraKeys.DISPLAY_ENHANCE_SR,
        )
        for (key in keys) {
            val target = EnhancePredicatePolicy.targetMethodNames(key)
            val core = EnhancePredicatePolicy.coreMethodNames(key)
            assertTrue(core.isNotEmpty())
            assertTrue(target.containsAll(core))
        }
        assertEquals(6, EnhancePredicatePolicy.targetMethodNames(SettingsExtraKeys.DISPLAY_ENHANCE_SR).size)
        assertTrue(EnhancePredicatePolicy.targetMethodNames("unknown").isEmpty())
        assertTrue(EnhancePredicatePolicy.coreMethodNames("unknown").isEmpty())
    }

    @Test
    fun devAvailabilityOverrideMatchesRealReturnTypeStrictly() {
        val boolTrue = DevEntryPolicy.availabilityOverrideOrNull("isAvailable", java.lang.Boolean.TYPE)
        assertTrue(boolTrue is Boolean && boolTrue)
        val intZero = DevEntryPolicy.availabilityOverrideOrNull("getAvailabilityStatus", Integer.TYPE)
        assertTrue(intZero is Int && intZero == 0)

        assertNull(DevEntryPolicy.availabilityOverrideOrNull("isAvailable", Integer.TYPE))
        assertNull(DevEntryPolicy.availabilityOverrideOrNull("isAvailable", Boolean::class.javaObjectType))
        assertNull(DevEntryPolicy.availabilityOverrideOrNull("getAvailabilityStatus", java.lang.Boolean.TYPE))
        assertNull(DevEntryPolicy.availabilityOverrideOrNull("getAvailabilityStatus", Int::class.javaObjectType))
        assertNull(DevEntryPolicy.availabilityOverrideOrNull("getAvailabilityStatus", null))

        for (key in listOf(
            SettingsExtraKeys.DEV_FREEZER_SHOW,
            SettingsExtraKeys.DEV_SPEED_MODE_SHOW,
            SettingsExtraKeys.DEV_PEAK_FPS_SHOW,
        )) {
            assertNotNull(DevEntryPolicy.controllerClassName(key))
            assertTrue(DevEntryPolicy.methodNamesForKey(key).isNotEmpty())
        }
        assertNull(DevEntryPolicy.controllerClassName("unknown"))
        assertTrue(DevEntryPolicy.methodNamesForKey("unknown").isEmpty())
    }

    @Test
    fun neverTimeoutPolicyRequiresSingleValidMaxEntry() {
        val validEntries = listOf("15 秒", "30 秒", "永不")
        val validValues = listOf("15000", "30000", "2147483647")
        assertTrue(NeverTimeoutPolicy.hasNeverTimeoutEntry(validEntries, validValues))
        assertFalse(
            NeverTimeoutPolicy.hasNeverTimeoutEntry(
                listOf("15 秒", "永不", "永不"),
                listOf("15000", "2147483647", "2147483647"),
            ),
        )
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(listOf("永不"), listOf("2147483646")))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(validEntries, listOf("15000", "0", "2147483647")))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(validEntries, listOf("-1", "30000", "2147483647")))
        assertFalse(
            NeverTimeoutPolicy.hasNeverTimeoutEntry(
                validEntries,
                listOf("3000000000", "30000", "2147483647"),
            ),
        )
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(validEntries, listOf("abc", "30000", "2147483647")))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(validEntries, listOf("15000")))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(null, validValues))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(validEntries, null))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(listOf(null), listOf("2147483647")))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(listOf("永不"), listOf(null)))
        assertFalse(NeverTimeoutPolicy.hasNeverTimeoutEntry(emptyList(), emptyList()))
    }
}
