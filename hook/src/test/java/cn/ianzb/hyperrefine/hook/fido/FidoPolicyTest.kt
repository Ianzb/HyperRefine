package cn.ianzb.hyperrefine.hook.fido

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class FidoPolicyTest {

    @Test
    fun `assetlink verify url requires path marker`() {
        assertTrue(FidoPolicy.isAssetlinkVerifyUrl("https://dsp.example.com/pass/verify/assetlink"))
        assertTrue(FidoPolicy.isAssetlinkVerifyUrl("https://dsp.example.com/pass/verify/assetlink/"))
        assertFalse(FidoPolicy.isAssetlinkVerifyUrl("https://dsp.example.com/pass/verify/other"))
        assertFalse(FidoPolicy.isAssetlinkVerifyUrl("http://dsp.example.com/pass/verify/assetlink"))
        assertFalse(FidoPolicy.isAssetlinkVerifyUrl("https://dsp.example.com/x?p=/pass/verify/assetlink"))
        assertFalse(FidoPolicy.isAssetlinkVerifyUrl("https://user@dsp.example.com/pass/verify/assetlink"))
        assertFalse(FidoPolicy.isAssetlinkVerifyUrl(null))
    }

    @Test
    fun `fingerprint normalization strips separators and uppercases`() {
        assertEquals(
            "A1B2C3D4E5F6",
            FidoPolicy.normalizeFingerprint(" a1:b2:c3 d4:e5:f6 "),
        )
        assertEquals("", FidoPolicy.normalizeFingerprint(null))
    }

    @Test
    fun `rewrite origin canonicalizes padded base64 to unpadded url safe`() {
        val bytes = byteArrayOf(0xFB.toByte(), 0xFF.toByte(), 0x00, 0x10, 0x20)
        val canonical = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val paddedStandard = Base64.getEncoder().encodeToString(bytes)
        assertTrue(paddedStandard.contains("+") || paddedStandard.contains("/"))
        assertTrue(paddedStandard.endsWith("="))
        assertEquals(
            FidoPolicy.APK_KEY_HASH_PREFIX + canonical,
            FidoPolicy.rewriteOrigin(FidoPolicy.APK_KEY_HASH_PREFIX + paddedStandard, null),
        )
    }

    @Test
    fun `rewrite origin returns null for canonical or unrelated or invalid input`() {
        val bytes = ByteArray(32) { it.toByte() }
        val canonical = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        assertNull(
            FidoPolicy.rewriteOrigin(FidoPolicy.APK_KEY_HASH_PREFIX + canonical, null),
        )
        assertNull(FidoPolicy.rewriteOrigin("https://example.com", null))
        assertNull(FidoPolicy.rewriteOrigin("android:apk-key-hash:%%%", null))
        assertNull(FidoPolicy.rewriteOrigin(null, null))
        assertNull(FidoPolicy.rewriteOrigin("", null))
    }

    @Test
    fun `fix client data rewrites only origin and keeps other fields`() {
        val bytes = byteArrayOf(0xFB.toByte(), 0xFF.toByte(), 0x01)
        val canonical = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val paddedStandard = Base64.getEncoder().encodeToString(bytes)
        val source = JSONObject()
            .put("type", "webauthn.get")
            .put("challenge", "YWJj")
            .put("origin", FidoPolicy.APK_KEY_HASH_PREFIX + paddedStandard)
            .put("androidPackageName", "com.example")
            .toString()

        val fixed = FidoPolicy.fixClientData(source, null)!!

        val json = JSONObject(fixed)
        assertEquals(FidoPolicy.APK_KEY_HASH_PREFIX + canonical, json.getString("origin"))
        assertEquals("webauthn.get", json.getString("type"))
        assertEquals("YWJj", json.getString("challenge"))
        assertEquals("com.example", json.getString("androidPackageName"))
    }

    @Test
    fun `fix client data returns null when origin unchanged or json invalid`() {
        val canonical = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32))
        val unchanged = JSONObject()
            .put("origin", FidoPolicy.APK_KEY_HASH_PREFIX + canonical)
            .toString()
        assertNull(FidoPolicy.fixClientData(unchanged, null))
        assertNull(FidoPolicy.fixClientData("not-json", null))
        assertNull(FidoPolicy.fixClientData("{}", null))
    }

    @Test
    fun `find web rp in object is null when rp list is empty`() {
        val nested = arrayOf("example.com", object {
            @Suppress("unused")
            val rp = "https://login.example.com"
        })
        assertNull(FidoPolicy.findWebRpInObject(nested, 3))
        assertNull(FidoPolicy.findWebRpInObject(null, 3))
    }
}
