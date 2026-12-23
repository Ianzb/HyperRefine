package cn.ianzb.hyperrefine.hook.sogou

import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SogouImeExtraPolicyTest {

    private open class TrimSamples {
        @Suppress("unused")
        fun trimOne(item: String) {
            require(item.isNotEmpty())
        }

        @Suppress("unused")
        fun noArgTrim() {
            // 0 参数不匹配参考裁剪方法签名。
        }

        @Suppress("unused")
        fun listReturnTrim(item: String): List<String> = listOf(item)

        @Suppress("unused")
        fun goodListQuery(): List<String> = listOf("a")
    }

    @Test
    fun imeFullListClassLoaderExtraction() {
        val loaderA = object : ClassLoader(null) {}
        val loaderB = object : ClassLoader(null) {}

        assertEquals(loaderB, ImeFullListPolicy.extractClassLoader(loaderB, listOf(loaderA)))
        assertEquals(loaderA, ImeFullListPolicy.extractClassLoader(null, listOf("dexPath", loaderA, 3)))
        assertEquals(loaderA, ImeFullListPolicy.extractClassLoader("notLoader", listOf(42, loaderA)))
        assertNull(ImeFullListPolicy.extractClassLoader(null, listOf("dex", 1, null)))
        assertNull(ImeFullListPolicy.extractClassLoader(null, emptyList()))
    }

    @Test
    fun imePopupHeightCalculationAndCap() {
        assertEquals(4, ImeFullListPolicy.capImeItemCount(4, 10))
        assertEquals(10, ImeFullListPolicy.capImeItemCount(25, 10))
        assertEquals(0, ImeFullListPolicy.capImeItemCount(0, 10))
        assertEquals(0, ImeFullListPolicy.capImeItemCount(-3, 10))
        assertEquals(0, ImeFullListPolicy.capImeItemCount(5, 0))

        assertEquals(340, ImeFullListPolicy.computePopupListHeight(listOf(100, 110, 120), 5))
        assertEquals(100, ImeFullListPolicy.computePopupListHeight(listOf(100), 8))
        assertNull(ImeFullListPolicy.computePopupListHeight(emptyList(), 5))
    }

    @Test
    fun miuiBottomViewColorsAndFieldGuard() {
        assertNull(MiuiBottomStylePolicy.bottomViewColors(0))

        val colors = MiuiBottomStylePolicy.bottomViewColors(0xFF112233.toInt())
        assertEquals(3, colors?.size)
        assertEquals(0xFF112233.toInt(), colors?.get(0))
        assertEquals(0xFFEEDDCC.toInt(), colors?.get(1))
        assertEquals(0x66EEDDCC, colors?.get(2))

        val whiteColor = MiuiBottomStylePolicy.bottomViewColors(-1)
        assertEquals(-1, whiteColor?.get(0))
        assertEquals(0xFF000000.toInt(), whiteColor?.get(1))
        assertEquals(0x66000000, whiteColor?.get(2))

        val intType = Int::class.javaPrimitiveType!!
        val pubStatic = Modifier.PUBLIC or Modifier.STATIC
        assertTrue(MiuiBottomStylePolicy.isWritableSupportIntField(pubStatic, intType))
        assertFalse(
            MiuiBottomStylePolicy.isWritableSupportIntField(pubStatic or Modifier.FINAL, intType),
        )
        assertFalse(MiuiBottomStylePolicy.isWritableSupportIntField(Modifier.PUBLIC, intType))
        assertFalse(MiuiBottomStylePolicy.isWritableSupportIntField(pubStatic, Long::class.javaPrimitiveType!!))
    }

    @Test
    fun clipboardTrimBypassGuardsAndMethodValidation() {
        val listInterface = List::class.java
        val arrayListClass = ArrayList::class.java
        val intType = Int::class.javaPrimitiveType!!
        val booleanType = Boolean::class.javaPrimitiveType!!

        assertTrue(ClipboardLimitPolicy.shouldBypassTrimList(true, true, listInterface))
        assertTrue(ClipboardLimitPolicy.shouldBypassTrimList(true, true, arrayListClass))

        assertFalse(ClipboardLimitPolicy.shouldBypassTrimList(false, true, listInterface))
        assertFalse(ClipboardLimitPolicy.shouldBypassTrimList(true, false, listInterface))
        assertFalse(ClipboardLimitPolicy.shouldBypassTrimList(true, true, intType))
        assertFalse(ClipboardLimitPolicy.shouldBypassTrimList(true, true, booleanType))
        assertFalse(ClipboardLimitPolicy.shouldBypassTrimList(true, true, String::class.java))
        assertFalse(ClipboardLimitPolicy.shouldBypassTrimList(true, true, MutableSet::class.java))

        val validTrim = TrimSamples::class.java.getDeclaredMethod("trimOne", String::class.java)
        val zeroArg = TrimSamples::class.java.getDeclaredMethod("noArgTrim")
        val badReturn = TrimSamples::class.java.getDeclaredMethod("listReturnTrim", String::class.java)

        val goodList = TrimSamples::class.java.getDeclaredMethod("goodListQuery")

        assertTrue(ClipboardLimitPolicy.isValidTrimMethod(validTrim))
        assertFalse(ClipboardLimitPolicy.isValidTrimMethod(zeroArg))
        assertFalse(ClipboardLimitPolicy.isValidTrimMethod(badReturn))

        assertTrue(ClipboardLimitPolicy.isValidListMethod(goodList))
        assertFalse(ClipboardLimitPolicy.isValidListMethod(badReturn))
        assertFalse(ClipboardLimitPolicy.isValidListMethod(zeroArg))
    }
}
