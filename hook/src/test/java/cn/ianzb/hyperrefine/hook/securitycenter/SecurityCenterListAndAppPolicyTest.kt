package cn.ianzb.hyperrefine.hook.securitycenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class SecurityCenterListAndAppPolicyTest {

    private class BannerStub
    private class PopularStub

    @Test
    fun homeSimplifyFiltersOnlyPromoModelsAndKeepsInputUntouched() {
        val banner = BannerStub()
        val popular = PopularStub()
        val coreEntry = "cleanup_entry"
        val original = listOf<Any?>(banner, coreEntry, popular, null)

        val filtered = HomeSimplifyPolicy.filterItems(original) { item ->
            item is BannerStub || item is PopularStub
        }

        assertEquals(listOf(coreEntry, null), filtered)
        assertEquals(4, original.size)
        assertEquals(banner, original[0])
        assertEquals(emptyList<Any?>(), HomeSimplifyPolicy.filterItems(emptyList()) { true })
        assertNull(HomeSimplifyPolicy.filterItems(null) { false })
    }

    @Test
    fun homeSimplifyAdapterSignatureRequiresVoidAddAllList() {
        val listParam = arrayOf<Class<*>>(List::class.java)
        assertTrue(HomeSimplifyPolicy.isTargetAdapterMethod("addAll", Void.TYPE, listParam))
        assertFalse(
            HomeSimplifyPolicy.isTargetAdapterMethod(
                "addAll",
                List::class.java,
                listParam,
            ),
        )
        assertFalse(HomeSimplifyPolicy.isTargetAdapterMethod("add", Void.TYPE, listParam))
        assertFalse(
            HomeSimplifyPolicy.isTargetAdapterMethod(
                "addAll",
                Void.TYPE,
                arrayOf(ArrayList::class.java),
            ),
        )
        assertFalse(HomeSimplifyPolicy.isTargetAdapterMethod("addAll", Void.TYPE, emptyArray()))
    }

    @Test
    fun appDetailsBuildsOrderedSixInfoItemsAndTwoShortcuts() {
        val items = AppMoreDetailsPolicy.allItems(
            versionCode = 123456789L,
            uid = 10234,
            dataDir = "/data/user/0/com.example",
            apkPath = "/data/app/~~abc/com.example/base.apk",
            minSdk = 26,
            targetSdk = 35,
        )
        assertEquals(8, items.size)
        assertEquals(8, items.map { it.key }.toSet().size)
        assertTrue(items.all { AppMoreDetailsPolicy.isOurKey(it.key) })

        assertEquals(AppMoreDetailsPolicy.KEY_VERSION_CODE, items[0].key)
        assertEquals("123456789", items[0].summary)
        assertEquals(AppMoreDetailsPolicy.KEY_UID, items[1].key)
        assertEquals("10234", items[1].summary)
        assertEquals("/data/user/0/com.example", items[2].summary)
        assertEquals(AppMoreDetailsPolicy.ACTION_COPY, items[2].action)
        assertEquals("/data/app/~~abc/com.example/base.apk", items[3].summary)
        assertEquals("26", items[4].summary)
        assertEquals("35", items[5].summary)

        assertEquals(AppMoreDetailsPolicy.KEY_OPEN_MARKET, items[6].key)
        assertEquals(AppMoreDetailsPolicy.ACTION_MARKET, items[6].action)
        assertEquals(AppMoreDetailsPolicy.KEY_LAUNCH_APP, items[7].key)
        assertEquals(AppMoreDetailsPolicy.ACTION_LAUNCH, items[7].action)
    }

    @Test
    fun appDetailsHandlesMissingPathsAndKeyPrefixBoundaries() {
        val items = AppMoreDetailsPolicy.buildInfoItems(
            versionCode = 1L,
            uid = 1000,
            dataDir = "   ",
            apkPath = null,
            minSdk = 35,
            targetSdk = 35,
        )
        assertEquals("未知", items[2].summary)
        assertEquals(AppMoreDetailsPolicy.ACTION_NONE, items[2].action)
        assertEquals("未知", items[3].summary)
        assertEquals(AppMoreDetailsPolicy.ACTION_NONE, items[3].action)
        assertEquals("未知", AppMoreDetailsPolicy.pathOrUnknown("  "))
        assertEquals("/a/b", AppMoreDetailsPolicy.pathOrUnknown(" /a/b "))

        assertTrue(AppMoreDetailsPolicy.isOurKey(AppMoreDetailsPolicy.KEY_PREFIX + "custom"))
        assertFalse(AppMoreDetailsPolicy.isOurKey("hr_extra_app"))
        assertFalse(AppMoreDetailsPolicy.isOurKey(null))
        assertFalse(AppMoreDetailsPolicy.isOurKey("am_info_pkgname"))
    }

    @Test
    fun appDetailsBuildsMarketAndWebUris() {
        assertEquals(
            "market://details?id=com.miui.securitycenter",
            AppMoreDetailsPolicy.marketUri("com.miui.securitycenter"),
        )
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.example.tool",
            AppMoreDetailsPolicy.playStoreWebUri("com.example.tool"),
        )
        assertEquals("使用应用商店打开", AppMoreDetailsPolicy.buildShortcutItems()[0].title)
        assertEquals("启动应用", AppMoreDetailsPolicy.buildShortcutItems()[1].title)
    }

    @Test
    fun appDefaultSortMapsDropdownOptionsAndRejectsInvalidValues() {
        assertNull(AppDefaultSortPolicy.sortExtrasForRaw("0"))
        assertEquals(
            mapOf("current_sory_type" to 0, "current_sort_type" to 0),
            AppDefaultSortPolicy.sortExtrasForRaw("1"),
        )
        assertEquals(
            mapOf("current_sory_type" to 1, "current_sort_type" to 1),
            AppDefaultSortPolicy.sortExtrasForRaw(" 2 "),
        )
        assertEquals(2, AppDefaultSortPolicy.sortValueFromRaw("3"))
        assertEquals(3, AppDefaultSortPolicy.sortValueFromRaw("4"))

        for (bad in listOf("5", "-1", "abc", "", "1.5")) {
            assertNull("raw=$bad", AppDefaultSortPolicy.sortExtrasForRaw(bad))
        }
        assertNull(AppDefaultSortPolicy.sortExtrasForRaw(null))
        assertNull(AppDefaultSortPolicy.parseOrder("xyz"))
    }

    @Test
    fun appRestrictRelaxesFlagsOnlyForTargetQueryAndIsIdempotent() {
        val flagsWithSystem = 0x0103
        val relaxed = AppRestrictPolicy.relaxFlags(flagsWithSystem, 128, 0)
        assertEquals(0x0102, relaxed)
        assertEquals(0, relaxed and AppRestrictPolicy.FLAG_SYSTEM_MASK)
        assertEquals(relaxed, AppRestrictPolicy.relaxFlags(relaxed, 128, 0))

        assertEquals(flagsWithSystem, AppRestrictPolicy.relaxFlags(flagsWithSystem, 129, 0))
        assertEquals(flagsWithSystem, AppRestrictPolicy.relaxFlags(flagsWithSystem, 128, 10))
        assertTrue(AppRestrictPolicy.shouldRelaxQuery(128, 0))
        assertFalse(AppRestrictPolicy.shouldRelaxQuery(0, 0))
    }

    @Test
    fun appRestrictChecksBooleanFieldAndQuerySignatures() {
        val boolType = Boolean::class.javaPrimitiveType!!
        assertTrue(AppRestrictPolicy.isWritableBooleanField(Modifier.PUBLIC, boolType))
        assertFalse(
            AppRestrictPolicy.isWritableBooleanField(
                Modifier.PUBLIC or Modifier.FINAL,
                boolType,
            ),
        )
        assertFalse(
            AppRestrictPolicy.isWritableBooleanField(
                Modifier.PUBLIC or Modifier.STATIC,
                boolType,
            ),
        )
        assertFalse(
            AppRestrictPolicy.isWritableBooleanField(
                Modifier.PUBLIC,
                Int::class.javaPrimitiveType!!,
            ),
        )
        assertFalse(
            AppRestrictPolicy.isWritableBooleanField(
                Modifier.PUBLIC,
                Boolean::class.javaObjectType,
            ),
        )

        val expectedParams = arrayOf(Any::class.java, Int::class.javaPrimitiveType!!)
        assertTrue(
            AppRestrictPolicy.isAppInfoQueryMethod(
                String::class.java,
                arrayOf(Any::class.java, Int::class.javaPrimitiveType!!),
                String::class.java,
                expectedParams,
            ),
        )
        assertFalse(
            AppRestrictPolicy.isAppInfoQueryMethod(
                Int::class.java,
                arrayOf(Any::class.java, Int::class.javaPrimitiveType!!),
                String::class.java,
                expectedParams,
            ),
        )
    }

    @Test
    fun lowBatteryPolicySeparatesIntAndStringOverrides() {
        assertEquals(1, LowBatteryDialogPolicy.intSettingOverride("low_battery_dialog_disabled"))
        assertNull(LowBatteryDialogPolicy.intSettingOverride("low_battery_sound"))
        assertNull(LowBatteryDialogPolicy.intSettingOverride(null))

        assertTrue(LowBatteryDialogPolicy.shouldNullSoundString("low_battery_sound"))
        assertFalse(LowBatteryDialogPolicy.shouldNullSoundString("low_battery_dialog_disabled"))
        assertFalse(LowBatteryDialogPolicy.shouldNullSoundString(null))

        assertTrue(LowBatteryDialogPolicy.isIntGetMethod(Int::class.javaPrimitiveType!!))
        assertFalse(LowBatteryDialogPolicy.isIntGetMethod(String::class.java))
        assertTrue(LowBatteryDialogPolicy.isStringGetMethod(String::class.java))
        assertFalse(LowBatteryDialogPolicy.isStringGetMethod(Int::class.javaPrimitiveType!!))
    }

    @Test
    fun privacyBlurBlocksAutomaticResetAndAllowsManualSettingsChanges() {
        val settings = PrivacyBlurPolicy.SETTINGS_ACTIVITY_CLASS
        val manualStacks = listOf(
            listOf("java.lang.Thread", settings, "android.app.Activity"),
            listOf("java.lang.Thread", "$settings\$a", settings),
            listOf("java.lang.Thread", "$settings\$\$Lambda\$123", settings),
        )
        for (stack in manualStacks) {
            assertFalse(PrivacyBlurPolicy.shouldBlockWrite(PrivacyBlurPolicy.BLUR_SETTING_KEY, stack))
        }

        val resetStack = listOf(
            "java.lang.Thread",
            "android.provider.Settings\$System",
            "com.miui.permcenter.privacyblur.ThumbnailBlurUtils",
        )
        assertTrue(PrivacyBlurPolicy.shouldBlockWrite(PrivacyBlurPolicy.BLUR_SETTING_KEY, resetStack))
        assertFalse(PrivacyBlurPolicy.shouldBlockWrite("other_setting_key", resetStack))
        assertFalse(PrivacyBlurPolicy.shouldBlockWrite(null, resetStack))

        assertFalse(PrivacyBlurPolicy.isFromSettingsActivityFrame("${settings}Other"))
        assertFalse(
            PrivacyBlurPolicy.isFromSettingsActivityFrame("com.example.$settings"),
        )

        val farAwayStack = mutableListOf<String>()
        repeat(120) { farAwayStack.add("com.example.ResetCaller$it") }
        farAwayStack.add(settings)
        assertTrue(PrivacyBlurPolicy.shouldBlockWrite(PrivacyBlurPolicy.BLUR_SETTING_KEY, farAwayStack))
    }
}
