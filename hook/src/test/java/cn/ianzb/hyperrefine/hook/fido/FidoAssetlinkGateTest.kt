package cn.ianzb.hyperrefine.hook.fido

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FidoAssetlinkGateTest {

    private val fingerprint = "AA:BB:CC:DD:EE:FF"
    private val canonicalFingerprint = "AA:BB:CC:DD:EE:FF"

    private fun declaration(
        pkg: String,
        fingerprintValue: String = canonicalFingerprint,
        relation: String = "delegate_permission/common.get_login_creds",
        namespace: String = "android_app",
    ): JSONArray = JSONArray().put(
        JSONObject()
            .put("relation", JSONArray().put(relation))
            .put(
                "target",
                JSONObject()
                    .put("namespace", namespace)
                    .put("package_name", pkg)
                    .put("sha256_cert_fingerprints", JSONArray().put(fingerprintValue)),
            ),
    )

    private fun form(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { "${it.first}=${it.second}" }

    @Test
    fun `listed package with matching fingerprint passes`() {
        val fetched = mutableListOf<String>()
        val gate = FidoAssetlinkGate { url ->
            fetched.add(url)
            declaration("com.example.app", fingerprintValue = "aa bb cc dd ee ff 00").toString()
        }
        val body = form(
            "rp" to "example.com",
            "packageName" to "com.example.app",
            "fingerprints" to "AA:BB:CC:DD:EE:FF:00",
        )
        assertEquals(FidoPolicy.FORGED_ASSETLINK_BODY, gate.forgeResponse(body))
        assertEquals(listOf("https://example.com/.well-known/assetlinks.json"), fetched)
    }

    @Test
    fun `fingerprint mismatch returns fingerprint deny body`() {
        val gate = FidoAssetlinkGate { declaration("com.example.app", "11:22:33").toString() }
        val verdict = gate.check("example.com", "com.example.app", fingerprint, null, false)
        assertEquals(FidoAssetlinkGate.DENY_FINGERPRINT, verdict)
        val body = gate.forgeResponse(
            form(
                "rp" to "example.com",
                "packageName" to "com.example.app",
                "fingerprints" to fingerprint,
            ),
        )
        assertTrue(body.contains("\"code\":210003"))
        assertTrue(body.contains("fingerprints not match"))
    }

    @Test
    fun `unlisted package returns faithful deny body`() {
        val gate = FidoAssetlinkGate { declaration("com.other.app").toString() }
        val verdict = gate.check("example.com", "com.example.app", fingerprint, null, false)
        assertEquals(FidoAssetlinkGate.DENY_UNLISTED, verdict)
        val body = gate.forgeResponse(
            form(
                "rp" to "example.com",
                "packageName" to "com.example.app",
                "fingerprints" to fingerprint,
            ),
        )
        assertTrue(body.contains("\"code\":210003"))
        assertTrue(body.contains("asset_not_support"))
        assertTrue(body.contains("cannot be fount packagename:com.example.app"))
    }

    @Test
    fun `browser namespace passes without fetching or package`() {
        var fetchCalls = 0
        val gate = FidoAssetlinkGate {
            fetchCalls++
            null
        }
        val body = gate.forgeResponse(form("rp" to "example.com", "namespace" to "web"))
        assertEquals(FidoPolicy.FORGED_ASSETLINK_BODY, body)
        assertEquals(0, fetchCalls)
        assertEquals(
            FidoAssetlinkGate.PASS,
            gate.check("example.com", null, null, null, isBrowser = true),
        )
    }

    @Test
    fun `empty rp or empty package is denied`() {
        val gate = FidoAssetlinkGate { JSONArray().toString() }
        assertEquals(
            FidoAssetlinkGate.DENY_UNLISTED,
            gate.check("", "com.example.app", fingerprint, null, false),
        )
        assertEquals(
            FidoAssetlinkGate.DENY_UNLISTED,
            gate.check("example.com", null, fingerprint, null, false),
        )
        assertEquals(
            FidoAssetlinkGate.DENY_UNLISTED,
            gate.check("example.com", "", fingerprint, null, false),
        )
    }

    @Test
    fun `assetlink url list only accepts https same or subdomain addresses`() {
        val fetched = mutableListOf<String>()
        val declarations = declaration("com.example.app").toString()
        val gate = FidoAssetlinkGate { url ->
            fetched.add(url)
            when (url) {
                "https://sub.example.com/assetlinks.json" -> declarations
                "https://evil.com/assetlinks.json" -> declarations
                "http://sub.example.com/assetlinks.json" -> declarations
                else -> null
            }
        }
        val urlList = JSONArray()
            .put("https://evil.com/assetlinks.json")
            .put("http://sub.example.com/assetlinks.json")
            .put("https://sub.example.com/assetlinks.json")
            .toString()
        val verdict = gate.check("example.com", "com.example.app", fingerprint, urlList, false)
        assertEquals(FidoAssetlinkGate.PASS, verdict)
        assertEquals(
            listOf(
                "https://example.com/.well-known/assetlinks.json",
                "https://sub.example.com/assetlinks.json",
            ),
            fetched,
        )
    }

    @Test
    fun `assetlink url list rejects external declarations even when fallback missing`() {
        val fetched = mutableListOf<String>()
        val gate = FidoAssetlinkGate { url ->
            fetched.add(url)
            if (url.contains("evil.com")) declaration("com.example.app").toString() else null
        }
        val verdict = gate.check(
            "example.com",
            "com.example.app",
            fingerprint,
            JSONArray().put("https://evil.com/assetlinks.json").toString(),
            false,
        )
        assertEquals(FidoAssetlinkGate.DENY_UNLISTED, verdict)
        assertEquals(listOf("https://example.com/.well-known/assetlinks.json"), fetched)
    }

    @Test
    fun `relation and namespace must match android app login creds`() {
        val declarations = JSONArray()
            .put(declaration("com.example.app", relation = "delegate_permission/common.handle_all_urls").getJSONObject(0))
            .put(declaration("com.example.app", namespace = "web").getJSONObject(0))
        val gate = FidoAssetlinkGate { declarations.toString() }
        assertEquals(
            FidoAssetlinkGate.DENY_UNLISTED,
            gate.check("example.com", "com.example.app", fingerprint, null, false),
        )
    }

    @Test
    fun `successful declaration fetch is cached per url`() {
        var fetchCalls = 0
        val gate = FidoAssetlinkGate {
            fetchCalls++
            declaration("com.example.app").toString()
        }
        repeat(3) {
            assertEquals(
                FidoAssetlinkGate.PASS,
                gate.check("example.com", "com.example.app", fingerprint, null, false),
            )
        }
        assertEquals(1, fetchCalls)
    }

    @Test
    fun `fetch failure is not cached`() {
        var fetchCalls = 0
        val gate = FidoAssetlinkGate {
            fetchCalls++
            null
        }
        repeat(2) {
            assertEquals(
                FidoAssetlinkGate.DENY_UNLISTED,
                gate.check("example.com", "com.example.app", fingerprint, null, false),
            )
        }
        assertEquals(2, fetchCalls)
    }

    @Test
    fun `url encoded form fields are decoded before verification`() {
        val fetched = mutableListOf<String>()
        val declaration = declaration("com.example.app").toString()
        val gate = FidoAssetlinkGate { url ->
            fetched.add(url)
            when (url) {
                "https://example.com/.well-known/assetlinks.json" -> "[]"
                "https://sub.example.com/assetlinks.json" -> declaration
                else -> null
            }
        }
        val body = form(
            "rp" to "example.com",
            "packageName" to "com.example.app",
            "fingerprints" to "AA%3ABB%3ACC%3ADD%3AEE%3AFF",
            "assetlinkUrlList" to java.net.URLEncoder.encode(
                JSONArray().put("https://sub.example.com/assetlinks.json").toString(),
                "UTF-8",
            ),
        )
        assertEquals(FidoPolicy.FORGED_ASSETLINK_BODY, gate.forgeResponse(body))
        assertEquals(
            listOf(
                "https://example.com/.well-known/assetlinks.json",
                "https://sub.example.com/assetlinks.json",
            ),
            fetched,
        )
    }

    @Test
    fun `cache only check never fetches and warm preserves verification`() {
        var fetchCalls = 0
        val gate = FidoAssetlinkGate { _ ->
            fetchCalls++
            declaration("com.example.app").toString()
        }
        val body = form(
            "rp" to "example.com",
            "packageName" to "com.example.app",
            "fingerprints" to fingerprint,
        )
        assertEquals(
            FidoAssetlinkGate.DENY_UNLISTED,
            gate.check("example.com", "com.example.app", fingerprint, null, false, allowNetwork = false),
        )
        val denied = gate.forgeResponse(body, allowNetwork = false)
        assertTrue(denied.contains("\"code\":210003"))
        assertEquals(0, fetchCalls)

        gate.warmFromForm(body)
        assertEquals(1, fetchCalls)
        assertEquals(FidoPolicy.FORGED_ASSETLINK_BODY, gate.forgeResponse(body, allowNetwork = false))
        assertEquals(
            FidoAssetlinkGate.PASS,
            gate.check("example.com", "com.example.app", fingerprint, null, false, allowNetwork = false),
        )
        assertEquals(1, fetchCalls)
    }

    @Test
    fun `declaration cache is bounded and expires after ttl`() {
        var now = 0L
        val cache = FidoAssetlinkCache(maxEntries = 2, ttlMs = 1_000L, clock = { now })
        val first = JSONArray().put("first")
        val second = JSONArray().put("second")
        val third = JSONArray().put("third")
        cache.put("a", first)
        cache.put("b", second)
        assertSame(first, cache.get("a"))
        cache.put("c", third)
        assertSame(first, cache.get("a"))
        assertNull(cache.get("b"))
        assertEquals(2, cache.size())
        now = 1_001L
        assertNull(cache.get("a"))
        assertNull(cache.get("c"))
        assertEquals(0, cache.size())
    }

    @Test
    fun `expired cache entry is refetched`() {
        var now = 0L
        var fetchCalls = 0
        val cache = FidoAssetlinkCache(maxEntries = 4, ttlMs = 1_000L, clock = { now })
        val gate = FidoAssetlinkGate(cache = cache) { _ ->
            fetchCalls++
            declaration("com.example.app").toString()
        }
        assertEquals(
            FidoAssetlinkGate.PASS,
            gate.check("example.com", "com.example.app", fingerprint, null, false),
        )
        now = 1_000L
        assertEquals(
            FidoAssetlinkGate.PASS,
            gate.check("example.com", "com.example.app", fingerprint, null, false),
        )
        assertEquals(1, fetchCalls)
        now = 1_001L
        assertEquals(
            FidoAssetlinkGate.PASS,
            gate.check("example.com", "com.example.app", fingerprint, null, false),
        )
        assertEquals(2, fetchCalls)
    }

    @Test
    fun `rp pattern rejects malformed host`() {
        var fetchCalls = 0
        val gate = FidoAssetlinkGate {
            fetchCalls++
            declaration("com.example.app").toString()
        }
        assertEquals(
            FidoAssetlinkGate.DENY_UNLISTED,
            gate.check("https://example.com/", "com.example.app", fingerprint, null, false),
        )
        assertEquals(0, fetchCalls)
    }
}
