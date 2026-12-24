package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleBarSlotsTest {

    @Test fun fixedBlockSlotsMatchCoveredSystemUiSlots() {
        assertEquals(listOf("wifi", "mobile", "vpn"), CapsuleBarSlots.FIXED_BLOCK_SLOTS)
    }

    @Test fun targetHiddenSlotRejectsBlankAndQualifiedNames() {
        assertFalse(CapsuleBarSlots.isTargetHiddenSlot(null))
        assertFalse(CapsuleBarSlots.isTargetHiddenSlot(""))
        assertFalse(CapsuleBarSlots.isTargetHiddenSlot("   "))
        assertFalse(CapsuleBarSlots.isTargetHiddenSlot("com.android.systemui.wifi"))
        assertFalse(CapsuleBarSlots.isTargetHiddenSlot("statusbar/wifi"))
    }

    @Test fun targetHiddenSlotMatchesKnownExactNamesCaseInsensitively() {
        val exact = listOf(
            "wifi", "slave_wifi", "wifi_slave", "dual_wifi",
            "vpn",
            "nosim", "no_sim",
            "mobile", "mobile2", "mobile_2",
            "stacked",
            "5g", "fiveg", "network_type", "mobile_type", "mobile_network_type",
        )
        for (slot in exact) {
            assertTrue(slot, CapsuleBarSlots.isTargetHiddenSlot(slot))
            assertTrue(slot.uppercase(), CapsuleBarSlots.isTargetHiddenSlot(slot.uppercase()))
        }
        assertTrue(CapsuleBarSlots.isTargetHiddenSlot("  Mobile  "))
        assertTrue(CapsuleBarSlots.isTargetHiddenSlot("VPN"))
    }

    @Test fun targetHiddenSlotMatchesPrefixAndSuffixVariants() {
        listOf(
            "wifi_foo", "foo_wifi", "mobile_foo", "foo_mobile", "stacked_foo",
            "5g_foo", "foo_5g", "network_type_foo", "mobile_type_foo",
        ).forEach {
            assertTrue(it, CapsuleBarSlots.isTargetHiddenSlot(it))
        }
        listOf("wifi2", "bluetooth", "foo", "stackedx", "xmobiles", "mobile2x").forEach {
            assertFalse(it, CapsuleBarSlots.isTargetHiddenSlot(it))
        }
    }

    @Test fun hostClassesAreExactlyTheFourVerifiedHyperOsHosts() {
        assertEquals(
            listOf(
                CapsuleBarSlots.HOST_HOME,
                CapsuleBarSlots.HOST_KEYGUARD,
                CapsuleBarSlots.HOST_QS,
                CapsuleBarSlots.HOST_QS_FAKE,
            ),
            CapsuleBarSlots.HOST_CLASSES,
        )
        assertEquals(CapsuleLocation.HOME, CapsuleBarSlots.locationOfHostClass(CapsuleBarSlots.HOST_HOME))
        assertEquals(CapsuleLocation.KEYGUARD, CapsuleBarSlots.locationOfHostClass(CapsuleBarSlots.HOST_KEYGUARD))
        assertEquals(CapsuleLocation.QS, CapsuleBarSlots.locationOfHostClass(CapsuleBarSlots.HOST_QS))
        assertEquals(CapsuleLocation.QS_FAKE, CapsuleBarSlots.locationOfHostClass(CapsuleBarSlots.HOST_QS_FAKE))
        assertEquals(null, CapsuleBarSlots.locationOfHostClass(null))
        assertEquals(null, CapsuleBarSlots.locationOfHostClass(""))
        assertEquals(
            null,
            CapsuleBarSlots.locationOfHostClass("com.android.systemui.statusbar.phone.PhoneStatusBarView"),
        )
        assertEquals(
            null,
            CapsuleBarSlots.locationOfHostClass("com.android.systemui.statusbar.phone.KeyguardStatusBarView"),
        )
        assertTrue(
            CapsuleBarSlots.isFakeControlCenterClassName(
                "com.android.systemui.controlcenter.phone.widget.ControlCenterFakeStatusIcons",
            ),
        )
    }

    @Test fun locationOfManagerAcceptsOnlyExactVerifiedNames() {
        assertEquals(CapsuleLocation.KEYGUARD, CapsuleBarSlots.locationOfManager("KEYGUARD"))
        assertEquals(CapsuleLocation.KEYGUARD, CapsuleBarSlots.locationOfManager("com.android.systemui.statusbar.phone.StatusBarLocation.KEYGUARD"))
        assertEquals(CapsuleLocation.QS, CapsuleBarSlots.locationOfManager("QS"))
        assertEquals(CapsuleLocation.QS_FAKE, CapsuleBarSlots.locationOfManager("QS_FAKE"))
        assertEquals(CapsuleLocation.HOME, CapsuleBarSlots.locationOfManager("HOME"))
        assertEquals(CapsuleLocation.HOME, CapsuleBarSlots.locationOfManager("home"))
        assertNull(CapsuleBarSlots.locationOfManager(null))
        assertNull(CapsuleBarSlots.locationOfManager(""))
        assertNull(CapsuleBarSlots.locationOfManager("   "))
        assertNull(CapsuleBarSlots.locationOfManager("SHADE_CARRIER_GROUP"))
        assertNull(CapsuleBarSlots.locationOfManager("keyguard_status_bar"))
        assertNull(CapsuleBarSlots.locationOfManager("shade"))
        assertNull(CapsuleBarSlots.locationOfManager("CONTROL_CENTER"))
        assertNull(CapsuleBarSlots.locationOfManager("MiuiControlCenter"))
    }

    @Test fun tileSpecFallbackFormatsCustomTiles() {
        assertEquals("MyTile", CapsuleTileBridge.prettySpecFallback("custom(com.example/.MyTile)"))
        assertEquals("comexampleMyTile", CapsuleTileBridge.prettySpecFallback("custom(com.example/com.example.MyTile)"))
        assertEquals("wifi", CapsuleTileBridge.prettySpecFallback("wifi"))
        assertEquals("custom()", CapsuleTileBridge.prettySpecFallback("custom()"))
        assertEquals("custom(abc", CapsuleTileBridge.prettySpecFallback("custom(abc"))
        assertEquals("custom(abc/)", CapsuleTileBridge.prettySpecFallback("custom(abc/)"))
    }

    private fun matched(entries: List<CapsuleTileBridge.TileEntry>, query: String): CapsuleTileBridge.TileEntry? =
        (CapsuleTileBridge.matchTile(entries, query) as? CapsuleTileBridge.TileMatchResult.Matched)?.entry

    @Test fun matchTilePrefersAndFallsBackAcrossSpecLabelAndClass() {
        val entries = listOf(
            CapsuleTileBridge.TileEntry("wifi", "WLAN", "com.android.systemui.qs.tiles.WifiTile"),
            CapsuleTileBridge.TileEntry("flashlight", "手电筒", "com.android.systemui.qs.tiles.FlashlightTile"),
            CapsuleTileBridge.TileEntry("mobile", "移动数据", "com.android.systemui.qs.tiles.MobileTile"),
        )
        assertEquals(CapsuleTileBridge.TileMatchResult.EmptyQuery, CapsuleTileBridge.matchTile(entries, ""))
        assertEquals(CapsuleTileBridge.TileMatchResult.EmptyQuery, CapsuleTileBridge.matchTile(entries, "   "))
        assertEquals(CapsuleTileBridge.TileMatchResult.NotFound, CapsuleTileBridge.matchTile(entries, "bluetooth"))

        // 精确 spec 优先于忽略大小写匹配。
        val mixed = listOf(
            CapsuleTileBridge.TileEntry("WIFI", "upper", "UpperTile"),
            CapsuleTileBridge.TileEntry("wifi", "lower", "LowerTile"),
        )
        assertEquals("lower", matched(mixed, "wifi")?.label)
        // 查询忽略大小写但精确命中多个 spec 时拒绝擅自选择。
        assertEquals(
            listOf("WIFI", "wifi"),
            (CapsuleTileBridge.matchTile(mixed, "WiFi") as? CapsuleTileBridge.TileMatchResult.Ambiguous)
                ?.candidates?.map { it.spec },
        )

        // 精确 spec 命中单个后不再落入更宽的模糊匹配。
        val exactWithNeighbor = listOf(
            CapsuleTileBridge.TileEntry("wifi", "WLAN", "WifiTile"),
            CapsuleTileBridge.TileEntry("wifi_direct", "Wi-Fi Direct", "WifiDirectTile"),
        )
        assertEquals("wifi", matched(exactWithNeighbor, "wifi")?.spec)

        // 去空格后匹配。
        assertEquals("wifi", matched(entries, "  wifi  ")?.spec)
        // spec 忽略大小写。
        assertEquals("wifi", matched(entries, "WIFI")?.spec)
        // label 精确忽略大小写。
        assertEquals("flashlight", matched(entries, "手电筒")?.spec)
        assertEquals("wifi", matched(entries, "wlan")?.spec)
        // 完整类名 / 简单类名精确匹配。
        assertEquals("wifi", matched(entries, "com.android.systemui.qs.tiles.WifiTile")?.spec)
        assertEquals("flashlight", matched(entries, "FlashlightTile")?.spec)
        // 子串匹配 spec / label / 类名。
        assertEquals("flashlight", matched(entries, "light")?.spec)
        assertEquals("flashlight", matched(entries, "手电")?.spec)
        assertEquals("mobile", matched(entries, "MobileTile")?.spec)
    }

    @Test fun matchTileRefusesAmbiguousLabelAndFuzzyCandidates() {
        val entries = listOf(
            CapsuleTileBridge.TileEntry("flashlight1", "手电筒", "com.example.TileA"),
            CapsuleTileBridge.TileEntry("flashlight2", "手电筒", "com.example.TileB"),
            CapsuleTileBridge.TileEntry("wifi", "WLAN", "com.android.systemui.qs.tiles.WifiTile"),
        )
        val labelAmbiguous = CapsuleTileBridge.matchTile(entries, "手电筒")
        assertTrue(labelAmbiguous is CapsuleTileBridge.TileMatchResult.Ambiguous)
        assertEquals(
            listOf("flashlight1", "flashlight2"),
            (labelAmbiguous as CapsuleTileBridge.TileMatchResult.Ambiguous).candidates.map { it.spec },
        )

        // 子串同时命中多个类名时返回 Ambiguous，不再取第一项。
        val fuzzy = CapsuleTileBridge.matchTile(entries, "example")
        assertTrue(fuzzy is CapsuleTileBridge.TileMatchResult.Ambiguous)
        assertEquals(2, (fuzzy as CapsuleTileBridge.TileMatchResult.Ambiguous).candidates.size)

        // 仅一个模糊命中仍可执行。
        assertEquals("wifi", matched(entries, "WLAN")?.spec)
        assertEquals("flashlight1", matched(entries, "flashlight1")?.spec)

        val message = CapsuleTileBridge.ambiguousMessage("手电筒", labelAmbiguous.candidates)
        assertTrue(message.contains("多个"))
        assertTrue(message.contains("手电筒"))
        assertTrue(message.contains("重新选择"))
    }

    @Test fun contractReplyMergesLiveTilesAndFallbackSetting() {
        val live = listOf(
            CapsuleTileBridge.TileEntry("wifi", "WLAN", "com.android.systemui.qs.tiles.WifiTile"),
            CapsuleTileBridge.TileEntry("flashlight", "手电筒", "com.android.systemui.qs.tiles.FlashlightTile"),
            CapsuleTileBridge.TileEntry("wifi", "duplicate", "DupTile"),
        )
        val merged = CapsuleTileContract.buildTileReplyEntries(
            live,
            "wifi, mobile , custom(com.example/.MyTile), , mobile",
        )
        assertEquals(listOf("wifi", "flashlight", "mobile", "custom(com.example/.MyTile)"), merged.map { it.spec })
        assertEquals(listOf("WLAN", "手电筒", "mobile", "MyTile"), merged.map { it.label })
        assertEquals("com.android.systemui.qs.tiles.FlashlightTile", merged[1].className)
        assertEquals("", merged[3].className)
        // 过长/空白的系统设置项被丢弃。
        assertTrue(
            CapsuleTileContract.buildTileReplyEntries(emptyList(), "ok,${"x".repeat(300)}").map { it.spec } == listOf("ok"),
        )
        assertTrue(CapsuleTileContract.buildTileReplyEntries(emptyList(), null).isEmpty())
    }

    @Test fun contractEntriesFromExtrasAndSearchFilter() {
        val entries = CapsuleTileContract.buildEntriesFromExtras(
            listOf("wifi", "mobile", "wifi", "", "custom(com.example/.MyTile)"),
            listOf("WLAN", "移动数据", "dup", "empty", ""),
            listOf("WifiTile", "MobileTile", "DupTile", "EmptyTile", "CustomTile"),
        )
        assertEquals(listOf("wifi", "mobile", "custom(com.example/.MyTile)"), entries.map { it.spec })
        assertEquals(listOf("WLAN", "移动数据", "MyTile"), entries.map { it.label })
        assertEquals("CustomTile", entries[2].className)
        assertTrue(CapsuleTileContract.buildEntriesFromExtras(null, null, null).isEmpty())

        assertEquals(entries, CapsuleTileContract.filterTileEntries(entries, ""))
        assertEquals(entries, CapsuleTileContract.filterTileEntries(entries, "   "))
        assertEquals(listOf("wifi"), CapsuleTileContract.filterTileEntries(entries, "wlan").map { it.spec })
        assertEquals(listOf("mobile"), CapsuleTileContract.filterTileEntries(entries, "MOBILETILE").map { it.spec })
        assertEquals(listOf("custom(com.example/.MyTile)"), CapsuleTileContract.filterTileEntries(entries, "mytile").map { it.spec })
        assertTrue(CapsuleTileContract.filterTileEntries(entries, "bluetooth").isEmpty())
    }

    @Test fun contractSenderTrustUsesUidPackagesBeforeDeclaredExtra() {
        assertTrue(
            CapsuleTileContract.isTrustedSender(
                1000, listOf("com.android.systemui"), CapsuleTileContract.TARGET_PACKAGE, null,
            ),
        )
        assertTrue(
            CapsuleTileContract.isTrustedSender(
                10123, listOf("cn.ianzb.hyperrefine"), CapsuleTileContract.MODULE_PACKAGE, null,
            ),
        )
        // UID 可解析出其他包名时，显式声明的来源包不能覆盖校验。
        assertFalse(
            CapsuleTileContract.isTrustedSender(
                10124, listOf("com.example.evil"), CapsuleTileContract.TARGET_PACKAGE,
                CapsuleTileContract.TARGET_PACKAGE,
            ),
        )
        // UID/包名不可用时必须拒绝，不采信显式声明的来源包 extra。
        assertFalse(
            CapsuleTileContract.isTrustedSender(
                -1, null, CapsuleTileContract.TARGET_PACKAGE, " com.android.systemui ",
            ),
        )
        assertFalse(
            CapsuleTileContract.isTrustedSender(
                -1, listOf(CapsuleTileContract.TARGET_PACKAGE), CapsuleTileContract.TARGET_PACKAGE,
                CapsuleTileContract.TARGET_PACKAGE,
            ),
        )
        // 身份可用但声明来源不一致时同样拒绝。
        assertFalse(
            CapsuleTileContract.isTrustedSender(
                1000, listOf(CapsuleTileContract.TARGET_PACKAGE), CapsuleTileContract.TARGET_PACKAGE,
                "cn.ianzb.hyperrefine",
            ),
        )
        assertFalse(
            CapsuleTileContract.isTrustedSender(
                -1, null, CapsuleTileContract.TARGET_PACKAGE, "com.example.evil",
            ),
        )
        assertFalse(
            CapsuleTileContract.isTrustedSender(
                1000, emptyList(), CapsuleTileContract.TARGET_PACKAGE, null,
            ),
        )
    }

    @Test fun officialTileRouteMapsFixedToggleActionsAndRejectsOthers() {
        val expected = mapOf(
            CapsuleBarKeys.ACTION_MOBILE_DATA to "cell",
            CapsuleBarKeys.ACTION_POWER_SAVE to "batterysaver",
            CapsuleBarKeys.ACTION_WIFI to "wifi",
            CapsuleBarKeys.ACTION_BLUETOOTH to "bt",
            CapsuleBarKeys.ACTION_FLASHLIGHT to "flashlight",
            CapsuleBarKeys.ACTION_AUTO_ROTATE to "rotation",
            CapsuleBarKeys.ACTION_DND to "quietmode",
            CapsuleBarKeys.ACTION_AIRPLANE to "airplane",
        )
        assertEquals(8, expected.size)
        for ((action, spec) in expected) {
            assertEquals(spec, CapsuleTileContract.officialTileSpec(action))
            assertTrue(CapsuleTileContract.usesOfficialTile(action))
        }
        // qs_tile 使用用户配置的 Spec，不走固定映射。
        assertNull(CapsuleTileContract.officialTileSpec(CapsuleBarKeys.ACTION_QS_TILE))
        assertTrue(CapsuleTileContract.usesOfficialTile(CapsuleBarKeys.ACTION_QS_TILE))

        for (action in listOf(
            null,
            CapsuleBarKeys.ACTION_NONE,
            CapsuleBarKeys.ACTION_RINGER_MODE,
            CapsuleBarKeys.ACTION_LOCK_SCREEN,
            CapsuleBarKeys.ACTION_SCREENSHOT,
            CapsuleBarKeys.ACTION_EXPAND_NOTIF,
            CapsuleBarKeys.ACTION_EXPAND_QS,
            "unknown",
        )) {
            assertNull(CapsuleTileContract.officialTileSpec(action))
            assertFalse(CapsuleTileContract.usesOfficialTile(action))
        }
    }

    @Test fun tileBridgeAndPickerPredicatesFollowGestureActions() {
        assertFalse(CapsuleTileContract.needsTileBridge(false, CapsuleBarKeys.ACTION_MOBILE_DATA, CapsuleBarKeys.ACTION_POWER_SAVE))
        assertFalse(CapsuleTileContract.needsTilePicker(false, CapsuleBarKeys.ACTION_QS_TILE, CapsuleBarKeys.ACTION_QS_TILE))

        assertTrue(CapsuleTileContract.needsTileBridge(true, CapsuleBarKeys.ACTION_MOBILE_DATA, CapsuleBarKeys.ACTION_SCREENSHOT))
        assertFalse(CapsuleTileContract.needsTilePicker(true, CapsuleBarKeys.ACTION_MOBILE_DATA, CapsuleBarKeys.ACTION_SCREENSHOT))

        assertTrue(CapsuleTileContract.needsTileBridge(true, CapsuleBarKeys.ACTION_NONE, CapsuleBarKeys.ACTION_QS_TILE))
        assertTrue(CapsuleTileContract.needsTilePicker(true, CapsuleBarKeys.ACTION_NONE, CapsuleBarKeys.ACTION_QS_TILE))
        assertTrue(CapsuleTileContract.needsTilePicker(true, CapsuleBarKeys.ACTION_QS_TILE, CapsuleBarKeys.ACTION_NONE))
        assertFalse(CapsuleTileContract.needsTilePicker(true, CapsuleBarKeys.ACTION_WIFI, CapsuleBarKeys.ACTION_DND))

        assertFalse(CapsuleTileContract.needsTileBridge(true, CapsuleBarKeys.ACTION_NONE, CapsuleBarKeys.ACTION_RINGER_MODE))
        assertFalse(CapsuleTileContract.needsTileBridge(true, CapsuleBarKeys.ACTION_SCREENSHOT, CapsuleBarKeys.ACTION_LOCK_SCREEN))
        assertFalse(CapsuleTileContract.needsTilePicker(true, CapsuleBarKeys.ACTION_NONE, CapsuleBarKeys.ACTION_RINGER_MODE))
    }

    @Test fun toggleQsTileValidatesQueryBeforeTouchingAndroidRuntime() {
        assertEquals("尚未设置目标快捷磁贴", CapsuleTileBridge.toggleQsTile(null, null))
        assertEquals("尚未设置目标快捷磁贴", CapsuleTileBridge.toggleQsTile(null, ""))
        assertEquals("尚未设置目标快捷磁贴", CapsuleTileBridge.toggleQsTile(null, "   "))
        assertEquals(
            "未捕获到活体磁贴（请先下拉一次控制中心）",
            CapsuleTileBridge.toggleQsTile(null, "wifi"),
        )
    }
}
