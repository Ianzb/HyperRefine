package cn.ianzb.hyperrefine.ui.util

import cn.ianzb.hyperrefine.ui.icons.AppIconPlaceholder
import cn.ianzb.hyperrefine.ui.screen.features.systemAppIconSizePx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppIconLoadingTest {

    @Test
    fun loadIconOrNullKeepsSuccessfulResult() {
        assertEquals("bitmap", loadIconOrNull { "bitmap" })
        assertNull(loadIconOrNull<String> { null })
    }

    @Test
    fun loadIconOrNullReturnsNullWhenIconDecodeThrows() {
        assertNull(
            loadIconOrNull<String> {
                throw IllegalArgumentException("unsupported adaptive icon drawable")
            },
        )
    }

    @Test
    fun singleIconFailureDoesNotAbortSiblingIcons() {
        val loaded = listOf("first", "broken", "last").map { packageName ->
            loadIconOrNull {
                if (packageName == "broken") error("drawable conversion failed")
                "bitmap-$packageName"
            }
        }
        assertEquals(listOf("bitmap-first", null, "bitmap-last"), loaded)
    }

    @Test
    fun placeholderIsComposeVector() {
        assertNotNull(AppIconPlaceholder)
    }

    @Test
    fun systemAppIconSizeScalesWithDensityAndHasFloor() {
        assertEquals(40, systemAppIconSizePx(0f))
        assertEquals(40, systemAppIconSizePx(0.5f))
        assertEquals(120, systemAppIconSizePx(3f))
    }
}
