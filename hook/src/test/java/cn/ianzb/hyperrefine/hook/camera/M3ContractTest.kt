package cn.ianzb.hyperrefine.hook.camera

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class M3ContractTest {
    @Test
    fun withinLimitKeepsDimensionsAndSwappedOrientation() {
        assertEquals(4000 to 3000, M3Contract.renderSize(4000, 3000))
        assertTrue(M3Contract.acceptsOutputSize(4000, 3000, 4000, 3000))
        assertTrue(M3Contract.acceptsOutputSize(4000, 3000, 3000, 4000))
        assertFalse(M3Contract.acceptsOutputSize(4000, 3000, 4000, 2999))
        assertFalse(M3Contract.acceptsOutputSize(4000, 3000, 3000, 2999))
    }

    @Test
    fun oversizedOriginalAcceptsScaledOutputAndOrientationSwap() {
        val target = M3Contract.renderSize(8192, 6144) ?: error("expected scaled size")
        assertEquals(4163 to 3122, target)
        assertTrue(target.first.toLong() * target.second <= 13_000_000L)
        assertEquals(3122 to 4163, M3Contract.renderSize(6144, 8192))
        assertTrue(M3Contract.acceptsOutputSize(8192, 6144, 4163, 3122))
        assertTrue(M3Contract.acceptsOutputSize(6144, 8192, 4163, 3122))
        assertTrue(M3Contract.acceptsOutputSize(8192, 6144, 3122, 4163))
        assertFalse(M3Contract.acceptsOutputSize(8192, 6144, 4164, 3122))
        assertFalse(M3Contract.acceptsOutputSize(8192, 6144, 4096, 4096))
        assertFalse(M3Contract.acceptsOutputSize(8192, 6144, 8192, 6144))
    }

    @Test
    fun invalidDimensionsNeverMatch() {
        assertNull(M3Contract.renderSize(0, 3000))
        assertNull(M3Contract.renderSize(4000, -1))
        assertFalse(M3Contract.acceptsOutputSize(0, 3000, 0, 3000))
        assertFalse(M3Contract.acceptsOutputSize(8192, 6144, 0, 0))
        assertFalse(M3Contract.acceptsOriginalSize(0, 3000, 0, 3000))
    }

    @Test
    fun originalSizeMatchesExactOrSwappedOnly() {
        assertTrue(M3Contract.acceptsOriginalSize(8192, 6144, 8192, 6144))
        assertTrue(M3Contract.acceptsOriginalSize(8192, 6144, 6144, 8192))
        assertFalse(M3Contract.acceptsOriginalSize(8192, 6144, 4163, 3122))
        assertFalse(M3Contract.acceptsOriginalSize(8192, 6144, 8192, 6143))
    }

    @Test
    fun filmIdentifiersAndModuleProtocolMatchHyperRefine() {
        assertEquals("M3", M3Contract.FILM_M3)
        assertEquals("M9", M3Contract.FILM_M9)
        assertEquals("M10R", M3Contract.FILM_M10R)
        assertEquals("cn.ianzb.hyperrefine", M3Contract.MODULE_PACKAGE)
        assertEquals("cn.ianzb.hyperrefine.action.M3_RENDER", M3Contract.ACTION)
        assertEquals("HyperRefine.M3", M3Contract.TAG)
    }

    @Test
    fun replacementWritesAcceptedOversizedOutput() {
        withTempDir { dir ->
            val original = File(dir, "photo.jpg")
            val temp = File(dir, ".photo.tmp")
            val originalBytes = ByteArray(4096) { 1 }
            val processedBytes = ByteArray(2048) { 2 }
            original.writeBytes(originalBytes)
            assertTrue(original.setLastModified(1_700_000_000_000L))
            temp.writeBytes(processedBytes)
            val lastModified = original.lastModified()
            val length = original.length()

            M3Contract.replaceIfUnchanged(original, temp, lastModified, length) {
                if (!M3Contract.acceptsOutputSize(8192, 6144, 4163, 3122)) {
                    throw IOException("M3 dimensions changed")
                }
            }

            assertArrayEquals(processedBytes, original.readBytes())
            assertFalse(temp.exists())
        }
    }

    @Test
    fun replacementKeepsOriginalWhenOutputRejected() {
        withTempDir { dir ->
            val original = File(dir, "photo.jpg")
            val temp = File(dir, ".photo.tmp")
            val originalBytes = ByteArray(4096) { 3 }
            original.writeBytes(originalBytes)
            temp.writeBytes(ByteArray(2048) { 4 })
            val lastModified = original.lastModified()
            val length = original.length()

            val error = assertThrows(IOException::class.java) {
                M3Contract.replaceIfUnchanged(original, temp, lastModified, length) {
                    if (!M3Contract.acceptsOutputSize(8192, 6144, 4000, 3000)) {
                        throw IOException("M3 dimensions changed")
                    }
                }
            }

            assertEquals("M3 dimensions changed", error.message)
            assertArrayEquals(originalBytes, original.readBytes())
            assertFalse(temp.exists())
        }
    }

    @Test
    fun replacementKeepsOriginalWhenSourceChanges() {
        withTempDir { dir ->
            val original = File(dir, "photo.jpg")
            val temp = File(dir, ".photo.tmp")
            val originalBytes = ByteArray(4096) { 5 }
            original.writeBytes(originalBytes)
            temp.writeBytes(ByteArray(2048) { 6 })
            val lastModified = original.lastModified()
            val length = original.length()

            val error = assertThrows(IOException::class.java) {
                M3Contract.replaceIfUnchanged(original, temp, lastModified, length) {
                    original.appendBytes(byteArrayOf(7))
                }
            }

            assertEquals("Original changed or replacement denied", error.message)
            assertEquals(originalBytes.size.toLong() + 1, original.length())
            assertFalse(temp.exists())
        }
    }

    private inline fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("hyperrefine-m3-").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }
}
