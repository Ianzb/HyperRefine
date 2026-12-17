package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleTileBridge
import org.junit.Assert.assertEquals
import org.junit.Test

class CapsuleTilePickerTest {

    @Test fun summaryFallsBackSmoothlyForLegacyAndEmptyValues() {
        assertEquals("未选择", capsuleTileSummary("", "", "未选择"))
        assertEquals("未选择", capsuleTileSummary("   ", "  ", "未选择"))
        assertEquals("wifi", capsuleTileSummary("wifi", "", "未选择"))
        assertEquals("旧版标签", capsuleTileSummary("", "旧版标签", "未选择"))
        assertEquals("wifi", capsuleTileSummary("wifi", "wifi", "未选择"))
        assertEquals("WLAN · wifi", capsuleTileSummary("wifi", "WLAN", "未选择"))
        assertEquals("MyTile · custom(com.example/.MyTile)", capsuleTileSummary(" custom(com.example/.MyTile) ", " MyTile ", "未选择"))
    }

    @Test fun manualSelectionTrimsEmptyInput() {
        val entries = listOf(
            CapsuleTileBridge.TileEntry("wifi", "WLAN", "com.android.systemui.qs.tiles.WifiTile"),
            CapsuleTileBridge.TileEntry("flashlight", "手电筒", "com.android.systemui.qs.tiles.FlashlightTile"),
        )
        assertEquals("" to "", resolveManualTileSelection("", entries))
        assertEquals("" to "", resolveManualTileSelection("   ", entries))
    }

    @Test fun manualSelectionPrefersExactSpecAndReusesKnownLabel() {
        val entries = listOf(
            CapsuleTileBridge.TileEntry("WIFI", "upper", "UpperTile"),
            CapsuleTileBridge.TileEntry("wifi", "WLAN", "com.android.systemui.qs.tiles.WifiTile"),
            CapsuleTileBridge.TileEntry("flashlight", "手电筒", "com.android.systemui.qs.tiles.FlashlightTile"),
        )
        assertEquals("wifi" to "WLAN", resolveManualTileSelection(" wifi ", entries))
        assertEquals("WIFI" to "upper", resolveManualTileSelection("WIFI", entries))
        // 标签忽略大小写匹配已有条目并附带其标签用于展示（写入仍保留用户输入）。
        assertEquals("手电筒" to "手电筒", resolveManualTileSelection("手电筒", entries))
        // Spec 忽略大小写匹配（多个大小写变体时取列表中首个）。
        assertEquals("WiFi" to "upper", resolveManualTileSelection("WiFi", entries))
        assertEquals("FlashLight" to "手电筒", resolveManualTileSelection("FlashLight", entries))
    }

    @Test fun manualSelectionKeepsUnknownKeywordAsSpec() {
        val entries = listOf(
            CapsuleTileBridge.TileEntry("wifi", "WLAN", "WifiTile"),
        )
        assertEquals("custom(com.example/.MyTile)" to "", resolveManualTileSelection(" custom(com.example/.MyTile) ", entries))
        assertEquals("bluetooth" to "", resolveManualTileSelection("bluetooth", entries))
        assertEquals("手电筒" to "", resolveManualTileSelection("手电筒", entries))
    }
}
