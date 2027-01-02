package cn.ianzb.hyperrefine.hook.camera

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LegendProfileTest {
    @Test
    fun selectsTableAndInterpolatesLuxAndColor() {
        val profile = LegendProfile(validProfile())

        assertUniform(0x10, profile.select(50f, 1000))
        assertUniform(0x20, profile.select(250f, 1000))
        assertUniform(0x18, profile.select(150f, 1000))
        assertUniform(0x28, profile.select(250f, 2500))
        assertUniform(0x30, profile.select(500f, 7000))
        assertEquals(LegendProfile.CUBE_BYTES, profile.select(50f, 1000).size)
    }

    @Test
    fun exposesPinnedAssetNamesAndCubeSize() {
        assertEquals("leica_filter_param_m10r_preview.bin", LegendProfile.M10R)
        assertEquals("leica_filter_param_m9_preview.bin", LegendProfile.M9)
        assertEquals(17, LegendProfile.EDGE)
        assertEquals(17 * 17 * 17 * 3, LegendProfile.CUBE_BYTES)
    }

    @Test
    fun rejectsMalformedProfiles() {
        val valid = validProfile()
        assertThrows(IOException::class.java) { LegendProfile(ByteArray(0)) }
        assertThrows(IOException::class.java) { LegendProfile(ByteArray(9)) }

        val noScene = valid.copyOf().apply {
            this[0] = 0
            this[1] = 0
        }
        assertThrows(IOException::class.java) { LegendProfile(noScene) }

        val badEdge = valid.copyOf().apply {
            this[8] = 16
            this[9] = 0
        }
        assertThrows(IOException::class.java) { LegendProfile(badEdge) }

        val noCommon = valid.copyOf().apply { this[10] = 'x'.code.toByte() }
        assertThrows(IOException::class.java) { LegendProfile(noCommon) }

        val badDirectory = valid.copyOf().apply {
            this[4] = 0xFF.toByte()
            this[5] = 0xFF.toByte()
        }
        assertThrows(IOException::class.java) { LegendProfile(badDirectory) }

        assertThrows(IOException::class.java) { LegendProfile(valid.copyOf(80)) }
        assertThrows(IOException::class.java) { LegendProfile(valid.copyOf(valid.size - 100)) }
    }

    private fun assertUniform(expected: Int, bytes: ByteArray) {
        assertEquals(LegendProfile.CUBE_BYTES, bytes.size)
        assertArrayEquals(ByteArray(LegendProfile.CUBE_BYTES) { expected.toByte() }, bytes)
    }

    private fun validProfile(): ByteArray {
        val bands = ByteArrayOutputStream()
        writeU16(bands, 2)
        writeU16(bands, 0)
        writeU16(bands, 100)
        writeU16(bands, 1)
        writeU16(bands, 0)
        writeU16(bands, 5000)
        writeU16(bands, 0)
        writeU16(bands, 200)
        writeU16(bands, 400)
        writeU16(bands, 2)
        writeU16(bands, 0)
        writeU16(bands, 2000)
        writeU16(bands, 1)
        writeU16(bands, 3000)
        writeU16(bands, 6000)
        writeU16(bands, 2)

        val headerSize = 10
        val directory = headerSize
        val bandsOffset = directory + 64
        val tablesOffset = bandsOffset + bands.size()
        val out = ByteArrayOutputStream()
        writeU16(out, 1)
        out.write(byteArrayOf(0, 0))
        writeU16(out, directory)
        writeU16(out, tablesOffset)
        writeU16(out, LegendProfile.EDGE)
        val name = ByteArray(64)
        "common".toByteArray(StandardCharsets.US_ASCII).copyInto(name)
        out.write(name)
        out.write(bands.toByteArray())
        out.write(ByteArray(LegendProfile.CUBE_BYTES) { 0x10 })
        out.write(ByteArray(LegendProfile.CUBE_BYTES) { 0x20 })
        out.write(ByteArray(LegendProfile.CUBE_BYTES) { 0x30 })
        return out.toByteArray()
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
