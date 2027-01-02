package cn.ianzb.hyperrefine.camera

import cn.ianzb.hyperrefine.hook.camera.M10rPackage
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Collections
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M10rDownloadTest {
    @Test
    fun pinnedReleaseConstantsMatchUpstreamPackage() {
        assertEquals(M10rPackage.VERSION, M10rDownload.VERSION)
        assertEquals(2, M10rDownload.VERSION)
        assertEquals(74920872L, M10rDownload.SIZE)
        assertTrue(M10rDownload.URL_APK.startsWith("https://github.com/"))
        assertTrue(M10rDownload.URL_APK.contains("/releases/download/"))
        assertTrue(M10rDownload.URL_APK.endsWith(".apk"))
        assertTrue(M10rDownload.SHA256.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun digestMatchesChecksSizeAndHash() {
        withTempDir { dir ->
            val file = File(dir, "payload.bin")
            file.writeText("abc")
            val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
            assertTrue(M10rDownload.digestMatches(file, sha))
            assertTrue(M10rDownload.digestMatches(file, sha.uppercase()))
            assertFalse(M10rDownload.digestMatches(file, "0".repeat(64)))
            assertFalse(M10rDownload.digestMatches(File(dir, "missing"), sha))
            assertTrue(M10rDownload.verified(file, 3, sha))
            assertFalse(M10rDownload.verified(file, 4, sha))
            assertFalse(M10rDownload.verified(file, 3, "0".repeat(64)))
        }
    }

    @Test
    fun pathsStayInsideCacheDirectory() {
        val cache = File("cache-root")
        assertEquals(File(cache, "m10r/M10R-Model.apk"), M10rDownload.apk(cache))
        assertEquals(File(cache, "m10r/m10r-${M10rDownload.VERSION}.part"), M10rDownload.part(cache))
    }

    @Test
    fun downloadsAndVerifiesWithProgress() = runBlocking {
        val payload = payload()
        val sha = sha256(payload)
        val server = serve(payload)
        try {
            withTempDir { dir ->
                val progress = Collections.synchronizedList(mutableListOf<Int>())
                val ok = M10rDownload.download(
                    dir,
                    server.url(1),
                    payload.size.toLong(),
                    sha,
                ) { progress.add(it) }
                assertTrue(ok)
                val target = M10rDownload.apk(dir)
                assertArrayEquals(payload, target.readBytes())
                assertFalse(M10rDownload.part(dir).exists())
                assertTrue(progress.last() == 100)
                assertTrue(progress.zipWithNext().all { (a, b) -> a <= b })
                assertTrue(server.ranges.all { it == null })
            }
        } finally {
            server.server.stop(0)
        }
    }

    @Test
    fun resumesPartialDownload() = runBlocking {
        val payload = payload()
        val sha = sha256(payload)
        val offset = 50_000
        val server = serve(payload)
        try {
            withTempDir { dir ->
                val part = M10rDownload.part(dir)
                part.parentFile?.mkdirs()
                part.writeBytes(payload.copyOfRange(0, offset))
                val ok = M10rDownload.download(dir, server.url(2), payload.size.toLong(), sha)
                assertTrue(ok)
                assertArrayEquals(payload, M10rDownload.apk(dir).readBytes())
                assertEquals(listOf("bytes=$offset-"), server.ranges)
            }
        } finally {
            server.server.stop(0)
        }
    }

    @Test
    fun restartsWhenServerIgnoresRange() = runBlocking {
        val payload = payload()
        val sha = sha256(payload)
        val server = serve(payload)
        try {
            withTempDir { dir ->
                val part = M10rDownload.part(dir)
                part.parentFile?.mkdirs()
                part.writeBytes(ByteArray(1000) { 0x7F })
                val ok = M10rDownload.download(dir, server.url(3), payload.size.toLong(), sha)
                assertTrue(ok)
                assertArrayEquals(payload, M10rDownload.apk(dir).readBytes())
                assertEquals(listOf("bytes=1000-"), server.ranges)
            }
        } finally {
            server.server.stop(0)
        }
    }

    @Test
    fun hashMismatchDeletesPartialFile() = runBlocking {
        val payload = payload()
        val server = serve(payload)
        try {
            withTempDir { dir ->
                val ok = M10rDownload.download(
                    dir,
                    server.url(4),
                    payload.size.toLong(),
                    "0".repeat(64),
                )
                assertFalse(ok)
                assertFalse(M10rDownload.part(dir).exists())
                assertFalse(M10rDownload.apk(dir).exists())
            }
        } finally {
            server.server.stop(0)
        }
    }

    @Test
    fun verifiedTargetSkipsNetwork() = runBlocking {
        val payload = payload()
        val sha = sha256(payload)
        val server = serve(payload)
        try {
            withTempDir { dir ->
                val target = M10rDownload.apk(dir)
                target.parentFile?.mkdirs()
                target.writeBytes(payload)
                val progress = mutableListOf<Int>()
                val ok = M10rDownload.download(
                    dir,
                    server.url(5),
                    payload.size.toLong(),
                    sha,
                ) { progress.add(it) }
                assertTrue(ok)
                assertEquals(listOf(100), progress)
                assertTrue(server.ranges.isEmpty())
            }
        } finally {
            server.server.stop(0)
        }
    }

    private class TestServer(val server: HttpServer, val ranges: MutableList<String?>) {
        fun url(portPath: Int): String =
            "http://127.0.0.1:${server.address.port}/release/$portPath"
    }

    private fun serve(payload: ByteArray): TestServer {
        val ranges = Collections.synchronizedList(mutableListOf<String?>())
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/release/") { exchange ->
            try {
                val range = exchange.requestHeaders.getFirst("Range")
                ranges.add(range)
                if (exchange.requestURI.path.endsWith("/3") && range != null) {
                    exchange.sendResponseHeaders(200, payload.size.toLong())
                    exchange.responseBody.use { it.write(payload) }
                    return@createContext
                }
                val offset = range?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull()
                if (offset != null && offset in 1 until payload.size) {
                    val remaining = payload.copyOfRange(offset, payload.size)
                    exchange.responseHeaders.add(
                        "Content-Range",
                        "bytes $offset-${payload.size - 1}/${payload.size}",
                    )
                    exchange.sendResponseHeaders(206, remaining.size.toLong())
                    exchange.responseBody.use { it.write(remaining) }
                } else {
                    exchange.sendResponseHeaders(200, payload.size.toLong())
                    exchange.responseBody.use { it.write(payload) }
                }
            } finally {
                exchange.close()
            }
        }
        server.start()
        return TestServer(server, ranges)
    }

    private fun payload(): ByteArray = ByteArray(200_000) { (it % 251).toByte() }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private inline fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("hyperrefine-m10r-").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }
}
