package cn.ianzb.hyperrefine.hook.systemserver

import cn.ianzb.hyperrefine.hook.xposed.parsePackageSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuAndClipboardPolicyTest {

    @Test
    fun clipboardWhitelistRequiresEnabledAndValidArgIndex() {
        val whitelist = setOf("com.example.tool", "com.example.sync")
        assertTrue(
            ClipboardWhitelistPolicy.isWhitelistedAccess(true, "com.example.tool", true, whitelist),
        )
        assertFalse(
            ClipboardWhitelistPolicy.isWhitelistedAccess(true, "com.example.tool", false, whitelist),
        )
        assertFalse(
            ClipboardWhitelistPolicy.isWhitelistedAccess(false, "com.example.tool", true, whitelist),
        )
    }

    @Test
    fun clipboardWhitelistRejectsNullBlankAndOpStrings() {
        val whitelist = setOf("com.example.tool")
        assertFalse(ClipboardWhitelistPolicy.isWhitelistedAccess(true, null, true, whitelist))
        assertFalse(ClipboardWhitelistPolicy.isWhitelistedAccess(true, "", true, whitelist))
        assertFalse(ClipboardWhitelistPolicy.isWhitelistedAccess(true, "com.other.app", true, whitelist))
        assertFalse(
            ClipboardWhitelistPolicy.isWhitelistedAccess(true, "OP_READ_CLIPBOARD", true, whitelist),
        )
        assertFalse(
            ClipboardWhitelistPolicy.isWhitelistedAccess(true, "android:read_clipboard", true, whitelist),
        )
    }

    @Test
    fun clipboardSignatureValidationRejectsWrongParamOrderOrReturnType() {
        val intType = Int::class.javaPrimitiveType!!
        val boolType = Boolean::class.javaPrimitiveType!!
        val base6 = listOf(intType, String::class.java, String::class.java, intType, intType, intType)
        assertTrue(ClipboardWhitelistPolicy.isSupportedSignature(boolType, base6))
        assertTrue(ClipboardWhitelistPolicy.isSupportedSignature(boolType, base6 + boolType))
        assertTrue(ClipboardWhitelistPolicy.isSupportedSignature(boolType, base6 + listOf(boolType, boolType)))

        assertFalse(ClipboardWhitelistPolicy.isSupportedSignature(intType, base6))
        assertFalse(
            ClipboardWhitelistPolicy.isSupportedSignature(
                boolType,
                base6.subList(5, 6),
            ),
        )
        // 第 0 参若为 String op 而非 int op，判定不通过，避免拿 op 当包名
        assertFalse(
            ClipboardWhitelistPolicy.isSupportedSignature(
                boolType,
                listOf(String::class.java, String::class.java, String::class.java, intType, intType, intType),
            ),
        )
        // 第 1 参不是 String 时不通过
        assertFalse(
            ClipboardWhitelistPolicy.isSupportedSignature(
                boolType,
                listOf(intType, intType, String::class.java, intType, intType, intType),
            ),
        )
    }

    @Test
    fun cleanMenuShareIntentMatchingAndDataStringGuard() {
        val kind = AppMenuKind.SHARE
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.SEND", "text/plain", null, null))
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.SENDTO", null, null, null))
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.SEND_MULTIPLE", "*/*", null, "plain"))
        assertFalse(
            MenuPolicy.isIntentMatched(kind, "android.intent.action.SEND", "text/plain", null, "content://media/1"),
        )
        assertFalse(
            MenuPolicy.isIntentMatched(kind, "android.intent.action.SENDTO", null, null, "mailto:a@b.com"),
        )
        assertFalse(MenuPolicy.isIntentMatched(kind, "android.intent.action.VIEW", "text/plain", null, null))
        assertFalse(MenuPolicy.isIntentMatched(kind, null, "text/plain", null, null))
    }

    @Test
    fun cleanMenuOpenIntentMatchingByMimeOrScheme() {
        val kind = AppMenuKind.OPEN
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.VIEW", "image/png", null, null))
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.VIEW", null, "http", "http://a.b"))
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.VIEW", null, "https", null))
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.VIEW", null, "vnd.youtube", null))
        assertFalse(MenuPolicy.isIntentMatched(kind, "android.intent.action.VIEW", null, "market", "market://details"))
        assertFalse(MenuPolicy.isIntentMatched(kind, "android.intent.action.VIEW", null, null, null))
        assertFalse(MenuPolicy.isIntentMatched(kind, "android.intent.action.SEND", "text/plain", null, null))
    }

    @Test
    fun cleanMenuProcessTextIntentMatching() {
        val kind = AppMenuKind.PROCESS_TEXT
        assertTrue(MenuPolicy.isIntentMatched(kind, "android.intent.action.PROCESS_TEXT", null, null, null))
        assertFalse(MenuPolicy.isIntentMatched(kind, "android.intent.action.SEND", "text/plain", null, null))
        assertFalse(MenuPolicy.isIntentMatched(kind, null, null, null, null))
    }

    @Test
    fun cleanMenuShouldRemoveEntryProtectsResolverAndHonorsPackageSet() {
        val packages = setOf("com.target.app", "android", "android.miui", "com.x")
        assertTrue(
            MenuPolicy.shouldRemoveEntry("com.target.app", "com.target.app.MainActivity", packages),
        )
        assertFalse(
            MenuPolicy.shouldRemoveEntry("android", "com.android.internal.app.ResolverActivity", packages),
        )
        assertFalse(MenuPolicy.shouldRemoveEntry("android.miui", "miui.ResolverActivity", packages))
        assertFalse(MenuPolicy.shouldRemoveEntry("com.x", "com.x.ChooserActivity", packages))
        assertFalse(MenuPolicy.shouldRemoveEntry(null, "com.a.A", packages))
        assertFalse(MenuPolicy.shouldRemoveEntry("", "com.a.A", packages))
        assertFalse(MenuPolicy.shouldRemoveEntry("com.unlisted", "com.unlisted.A", packages))
        assertFalse(MenuPolicy.shouldRemoveEntry("com.target.app", "com.target.app.MainActivity", emptySet()))
    }

    @Test
    fun cleanMenuPackageListParsesUiDelimiters() {
        val packages = parsePackageSet("com.a, com.b，com.c;com.d\ncom.e\tcom.a")
        assertEquals(5, packages.size)
        assertTrue(MenuPolicy.shouldRemoveEntry("com.c", "com.c.Main", packages))
        assertFalse(MenuPolicy.shouldRemoveEntry("com.f", "com.f.Main", packages))
        val empty = parsePackageSet(" , ; \n ")
        assertFalse(MenuPolicy.shouldRemoveEntry("com.a", "com.a.Main", empty))
    }

    @Test
    fun cleanMenuKindsUseIndependentPackageLists() {
        val listKeys = AppMenuKind.entries.associateWith { MenuPolicy.packageListKey(it) }
        assertEquals("clean_share_menu_packages", listKeys[AppMenuKind.SHARE])
        assertEquals("clean_open_menu_packages", listKeys[AppMenuKind.OPEN])
        assertEquals("clean_process_text_menu_packages", listKeys[AppMenuKind.PROCESS_TEXT])
        assertEquals(listKeys.size, listKeys.values.toSet().size)
        assertTrue(
            listKeys.values.none {
                it in setOf(
                    SystemServerExtraKeys.CLEAN_SHARE_MENU,
                    SystemServerExtraKeys.CLEAN_OPEN_MENU,
                    SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU,
                )
            },
        )

        val stored = mapOf(
            SystemServerExtraKeys.CLEAN_SHARE_MENU_PACKAGES to "com.miui.packageinstaller",
            SystemServerExtraKeys.CLEAN_OPEN_MENU_PACKAGES to "",
            SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU_PACKAGES to "com.example.text",
        )
        fun packagesFor(kind: AppMenuKind): Set<String> =
            parsePackageSet(stored[MenuPolicy.packageListKey(kind)])

        assertTrue(
            MenuPolicy.shouldRemoveEntry(
                "com.miui.packageinstaller",
                "com.miui.packageinstaller.InstallActivity",
                packagesFor(AppMenuKind.SHARE),
            ),
        )
        assertFalse(
            MenuPolicy.shouldRemoveEntry(
                "com.miui.packageinstaller",
                "com.miui.packageinstaller.InstallActivity",
                packagesFor(AppMenuKind.OPEN),
            ),
        )
        assertFalse(
            MenuPolicy.shouldRemoveEntry("com.example.text", "com.example.text.Main", packagesFor(AppMenuKind.SHARE)),
        )
        assertTrue(
            MenuPolicy.shouldRemoveEntry(
                "com.example.text",
                "com.example.text.Main",
                packagesFor(AppMenuKind.PROCESS_TEXT),
            ),
        )
    }

    @Test
    fun volumeSafeModeOverrideAndHeadsetStateTransitions() {
        assertNull(VolumePolicy.safeVolumeOverrideIndex(SystemServerExtraKeys.SAFE_VOLUME_DEFAULT, true))
        assertEquals(
            VolumePolicy.SAFE_VOLUME_HIGH_INDEX,
            VolumePolicy.safeVolumeOverrideIndex(SystemServerExtraKeys.SAFE_VOLUME_ALL, false),
        )
        assertEquals(
            VolumePolicy.SAFE_VOLUME_HIGH_INDEX,
            VolumePolicy.safeVolumeOverrideIndex(SystemServerExtraKeys.SAFE_VOLUME_HEADSET, true),
        )
        assertNull(VolumePolicy.safeVolumeOverrideIndex(SystemServerExtraKeys.SAFE_VOLUME_HEADSET, false))
        assertNull(VolumePolicy.safeVolumeOverrideIndex("unknown", true))
        assertNull(VolumePolicy.safeVolumeOverrideIndex(null, true))
        assertEquals(Int.MAX_VALUE - 1, VolumePolicy.SAFE_VOLUME_HIGH_INDEX)

        assertTrue(VolumePolicy.nextHeadsetConnected("android.bluetooth.device.action.ACL_CONNECTED", null, false))
        assertFalse(VolumePolicy.nextHeadsetConnected("android.bluetooth.device.action.ACL_DISCONNECTED", null, true))
        assertTrue(VolumePolicy.nextHeadsetConnected("android.intent.action.HEADSET_PLUG", 1, false))
        assertFalse(VolumePolicy.nextHeadsetConnected("android.intent.action.HEADSET_PLUG", 0, true))
        assertTrue(VolumePolicy.nextHeadsetConnected("android.intent.action.HEADSET_PLUG", 2, true))
        assertTrue(VolumePolicy.nextHeadsetConnected("android.intent.action.HEADSET_PLUG", null, true))
        assertFalse(VolumePolicy.nextHeadsetConnected("android.intent.action.OTHER", 1, false))
        assertFalse(VolumePolicy.nextHeadsetConnected(null, 1, false))
    }

    @Test
    fun defaultVolumeStreamMapping() {
        assertNull(VolumePolicy.defaultStreamType(SystemServerExtraKeys.STREAM_DEFAULT))
        assertEquals(2, VolumePolicy.defaultStreamType(SystemServerExtraKeys.STREAM_RING))
        assertEquals(3, VolumePolicy.defaultStreamType(SystemServerExtraKeys.STREAM_MEDIA))
        assertEquals(5, VolumePolicy.defaultStreamType(SystemServerExtraKeys.STREAM_NOTIFICATION))
        assertNull(VolumePolicy.defaultStreamType("0"))
        assertNull(VolumePolicy.defaultStreamType(null))
    }
}
