package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCenterTileExtraPolicyTest {

    private data class Box(val value: Int)

    private class StateFields {
        @JvmField
        var state: Int = 1

        @JvmField
        val label: String = "fixed"

        companion object {
            @JvmField
            var staticState: Int = 0
        }
    }

    private class InstanceMethods {
        fun click(expandable: String?) {
            if (expandable == null) return
        }
        fun get(value: Int): String = value.toString()
    }

    private class StaticMethods {
        companion object {
            @JvmStatic
            fun get(value: Int): String = value.toString()
        }
    }

    @Test
    fun gmsPackagesAndEnabledState_rules() {
        assertEquals(10, GmsTilePolicy.GMS_PACKAGES.size)
        assertEquals(10, GmsTilePolicy.GMS_PACKAGES.distinct().size)
        assertTrue(GmsTilePolicy.isGmsPackage("com.google.android.gms"))
        assertTrue(GmsTilePolicy.isGmsPackage("com.google.android.gsf"))
        assertTrue(GmsTilePolicy.isGmsPackage("com.android.vending"))
        assertFalse(GmsTilePolicy.isGmsPackage("com.android.systemui"))
        assertFalse(GmsTilePolicy.isGmsPackage(null))
        assertFalse(GmsTilePolicy.isGmsPackage(""))

        assertTrue(GmsTilePolicy.isGmsEnabledState(0))
        assertTrue(GmsTilePolicy.isGmsEnabledState(1))
        assertFalse(GmsTilePolicy.isGmsEnabledState(2))
        assertFalse(GmsTilePolicy.isGmsEnabledState(3))
        assertFalse(GmsTilePolicy.isGmsEnabledState(4))
        assertFalse(GmsTilePolicy.isGmsEnabledState(-1))

        assertEquals(2, GmsTilePolicy.nextPackageEnabledState(currentlyEnabled = true))
        assertEquals(1, GmsTilePolicy.nextPackageEnabledState(currentlyEnabled = false))
        assertEquals(GmsTilePolicy.ENABLED_STATE_DISABLED_USER, 3)
        assertTrue(GmsTilePolicy.nextPackageEnabledState(true) != GmsTilePolicy.ENABLED_STATE_DISABLED_USER)

        assertEquals(GmsTilePolicy.STATE_ACTIVE, GmsTilePolicy.tileStateForGms(true))
        assertEquals(GmsTilePolicy.STATE_INACTIVE, GmsTilePolicy.tileStateForGms(false))
        assertEquals(2, GmsTilePolicy.STATE_ACTIVE)
        assertEquals(1, GmsTilePolicy.STATE_INACTIVE)
    }

    @Test
    fun gmsMergeAndStockMerge_preserveOrderCustomsAndCompose() {
        val original = "wifi,bt, custom_GMS ,custom_foo,wifi,, bt"
        val mergedGms = GmsTilePolicy.mergeTileSpec(original, GmsTilePolicy.TILE_SPEC)
        assertEquals("wifi,bt,custom_GMS,custom_foo", mergedGms)
        assertEquals("custom_GMS", GmsTilePolicy.mergeTileSpec(null, "custom_GMS"))
        assertEquals("custom_GMS", GmsTilePolicy.mergeTileSpec("   , ,", "custom_GMS"))

        val stock = StockTilesPolicy.mergeStockTiles(original, listOf("nfc", "wifi", " bt ", "airplane"))
        assertEquals("wifi,bt,custom_GMS,custom_foo,nfc,airplane", stock)

        val orderA = StockTilesPolicy.mergeStockTiles(
            GmsTilePolicy.mergeTileSpec("wifi,bt", "custom_GMS"),
            listOf("nfc", "custom_GMS"),
        )
        val orderB = GmsTilePolicy.mergeTileSpec(
            StockTilesPolicy.mergeStockTiles("wifi,bt", listOf("nfc", "custom_GMS")),
            "custom_GMS",
        )
        assertEquals(orderA.split(",").toSet(), orderB.split(",").toSet())
        assertEquals(4, orderA.split(",").size)
        assertTrue(orderA.startsWith("wifi,bt"))

        assertEquals(GmsLongClickAction.LAUNCH_SETTINGS, GmsTilePolicy.longClickAction(true))
        assertEquals(GmsLongClickAction.SHOW_TOAST, GmsTilePolicy.longClickAction(false))
        assertEquals("GMS 开关", GmsTilePolicy.TILE_LABEL)
    }

    @Test
    fun gmsInstanceTrackingAndReflectionValidators() {
        val first = Box(1)
        val equalCopy = Box(1)
        assertTrue(GmsTilePolicy.isTrackedInstance(listOf(first), first))
        assertFalse(GmsTilePolicy.isTrackedInstance(listOf(first), equalCopy))
        assertFalse(GmsTilePolicy.isTrackedInstance(listOf(first), null))
        assertFalse(GmsTilePolicy.isTrackedInstance(emptyList(), first))
        assertTrue(GmsTilePolicy.isTrackedInstance(listOf(Box(2), first), first))

        val stateField = StateFields::class.java.getDeclaredField("state")
        val labelField = StateFields::class.java.getDeclaredField("label")
        val staticStateField = StateFields::class.java.getDeclaredField("staticState")
        assertTrue(GmsTilePolicy.isWritableInstanceField(stateField, "state", "int"))
        assertFalse(GmsTilePolicy.isWritableInstanceField(labelField, "label", "java.lang.String"))
        assertTrue(GmsTilePolicy.isReadableInstanceField(labelField, "label", "java.lang.String"))
        assertFalse(GmsTilePolicy.isReadableInstanceField(stateField, "state", "java.lang.String"))
        assertFalse(GmsTilePolicy.isWritableInstanceField(staticStateField, "staticState", "int"))
        assertFalse(GmsTilePolicy.isWritableInstanceField(null, "state", "int"))

        val instanceGet = InstanceMethods::class.java.getDeclaredMethod("get", Int::class.javaPrimitiveType!!)
        val staticGet = StaticMethods::class.java.getDeclaredMethod("get", Int::class.javaPrimitiveType!!)
        assertTrue(GmsTilePolicy.isMethodSignature(instanceGet, "get", listOf("int"), "java.lang.String"))
        assertFalse(GmsTilePolicy.isStaticMethodSignature(instanceGet, "get", listOf("int"), "java.lang.String"))
        assertTrue(GmsTilePolicy.isStaticMethodSignature(staticGet, "get", listOf("int"), "java.lang.String"))
        assertFalse(GmsTilePolicy.isStaticMethodSignature(staticGet, "get", listOf("java.lang.Integer"), "java.lang.String"))

        val handleLong = InstanceMethods::class.java.getDeclaredMethod("click", String::class.java)
        assertTrue(GmsTilePolicy.isMethodSignature(handleLong, "click", listOf("java.lang.String"), "void"))
        assertFalse(GmsTilePolicy.isMethodSignature(handleLong, "click", listOf("int"), "void"))
    }

    @Test
    fun stockFactoryWhitelistCandidatesAndMerge() {
        assertEquals(41, StockTilesPolicy.FACTORY_BUILTIN_SPECS.size)
        assertTrue("wifi" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertTrue("bt" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertTrue("screenlock" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertTrue("work" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertTrue("cameratoggle" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertFalse("custom(" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertFalse("custom_GMS" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertFalse("scanner" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertFalse("dtmdtm" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)
        assertFalse("MiuiQSFactory" in StockTilesPolicy.FACTORY_BUILTIN_SPECS)

        assertEquals(listOf("a", "b"), StockTilesPolicy.parseSpecList(" a, ,b,a,, "))
        assertFalse(StockTilesPolicy.isPadSmallestWidth(599))
        assertTrue(StockTilesPolicy.isPadSmallestWidth(600))
        assertTrue(StockTilesPolicy.isPadSmallestWidth(1280))

        val phoneExtras = StockTilesPolicy.selectSupportedExtras(StockTilesPolicy.STOCK_CANDIDATES_PHONE)
        assertTrue(phoneExtras.isNotEmpty())
        assertTrue(phoneExtras.all { it in StockTilesPolicy.FACTORY_BUILTIN_SPECS })
        assertFalse("scanner" in phoneExtras)
        assertFalse("dtmdtm" in phoneExtras)
        assertEquals(phoneExtras.distinct(), phoneExtras)

        val padExtras = StockTilesPolicy.selectSupportedExtras(StockTilesPolicy.STOCK_CANDIDATES_PAD)
        assertFalse("workmode" in padExtras)
        assertFalse("custom_GMS" in StockTilesPolicy.selectSupportedExtras(listOf("custom_GMS", "custom(wifi)", "wifi", "wifi")))
        assertEquals(listOf("wifi"), StockTilesPolicy.selectSupportedExtras(listOf("custom_GMS", "custom(wifi)", "wifi", "wifi")))

        assertEquals("nfc,bt,wifi", StockTilesPolicy.mergeStockTiles("nfc,bt", listOf("bt", "wifi", "")))
        assertEquals("wifi", StockTilesPolicy.mergeStockTiles(null, listOf("wifi")))
        assertEquals("", StockTilesPolicy.mergeStockTiles(null, emptyList()))
        assertEquals("custom_x,wifi", StockTilesPolicy.mergeStockTiles(" custom_x , ", listOf("wifi", "custom_x")))
    }
}
