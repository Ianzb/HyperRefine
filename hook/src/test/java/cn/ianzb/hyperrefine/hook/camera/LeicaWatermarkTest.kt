package cn.ianzb.hyperrefine.hook.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LeicaWatermarkTest {
    private val red = (0xFF shl 24) or (200 shl 16) or (30 shl 8) or 40

    @Test
    fun rotatedRegionHandlesAllOrientations() {
        assertEquals(PixelRect(10, 20, 40, 35), LeicaWatermark.rotatedRegion(10, 20, 30, 15, 0, 100, 80))
        assertEquals(PixelRect(65, 10, 80, 40), LeicaWatermark.rotatedRegion(10, 20, 30, 15, 90, 100, 80))
        assertEquals(PixelRect(60, 45, 90, 60), LeicaWatermark.rotatedRegion(10, 20, 30, 15, 180, 100, 80))
        assertEquals(PixelRect(20, 40, 35, 70), LeicaWatermark.rotatedRegion(10, 20, 30, 15, 270, 100, 80))
        assertNull(LeicaWatermark.rotatedRegion(10, 20, 30, 15, 45, 100, 80))
        assertNull(LeicaWatermark.rotatedRegion(90, 20, 30, 15, 0, 100, 80))
        assertNull(LeicaWatermark.rotatedRegion(10, 70, 30, 15, 0, 100, 80))
        assertNull(LeicaWatermark.rotatedRegion(10, 20, 0, 15, 0, 100, 80))
    }

    @Test
    fun locateBadgeFindsCircularRedMark() {
        val region = PixelRect(10, 20, 50, 60)
        val badge = LeicaWatermark.locateBadge(region) { y, out ->
            for (i in out.indices) {
                val x = region.left + i + 0.5f
                val cy = y + 0.5f
                val dx = x - 30f
                val dy = cy - 40f
                out[i] = if (dx * dx + dy * dy <= 100f) red else 0
            }
        }
        assertNotNull(badge)
        assertEquals(20, badge!!.width)
        assertEquals(20, badge.height)
        assertEquals(20, badge.left)
        assertEquals(30, badge.top)
        assertEquals(40, badge.right)
        assertEquals(50, badge.bottom)
    }

    @Test
    fun locateBadgeRejectsNonCircularOrMissingMark() {
        val region = PixelRect(0, 0, 20, 20)
        val square = LeicaWatermark.locateBadge(region) { _, out ->
            out.fill(red)
        }
        assertNull(square)

        val empty = LeicaWatermark.locateBadge(region) { _, out ->
            out.fill(0)
        }
        assertNull(empty)

        val darkRed = LeicaWatermark.locateBadge(region) { _, out ->
            out.fill((0xFF shl 24) or (165 shl 16) or (25 shl 8) or 25)
        }
        assertNull(darkRed)

        val line = LeicaWatermark.locateBadge(region) { _, out ->
            out.fill(0)
            out[10] = red
        }
        assertNull(line)

        assertNull(LeicaWatermark.locateBadge(PixelRect(0, 0, 0, 10)) { _, _ -> })
    }

    @Test
    fun pixelRectReportsEmptyAndSizes() {
        val rect = PixelRect(5, 6, 15, 20)
        assertEquals(10, rect.width)
        assertEquals(14, rect.height)
        assertFalse(rect.isEmpty)
        assertTrue(PixelRect(5, 6, 5, 20).isEmpty)
        assertTrue(PixelRect(5, 6, 15, 6).isEmpty)
    }
}
