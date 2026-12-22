package cn.ianzb.hyperrefine.hook.passwords

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordsTotpPolicyTest {

    @Test
    fun `build payload encodes marker and default digits`() {
        val payload = PasswordsTotpPolicy.buildPayload("SECRET", "", null, null)!!
        val json = JSONObject(payload)
        assertEquals(1, json.getInt(PasswordsTotpPolicy.PAYLOAD_MARKER))
        assertEquals("SECRET", json.getString("s"))
        assertFalse(json.has("a"))
        assertFalse(json.has("i"))
        assertEquals(6, json.getInt("d"))
    }

    @Test
    fun `build payload keeps optional fields and rejects empty secret`() {
        val payload = PasswordsTotpPolicy.buildPayload("SECRET", "SHA1", "issuer", 8)!!
        val json = JSONObject(payload)
        assertEquals("SHA1", json.getString("a"))
        assertEquals("issuer", json.getString("i"))
        assertEquals(8, json.getInt("d"))
        assertNull(PasswordsTotpPolicy.buildPayload("", "SHA1", "issuer", 8))
    }

    @Test
    fun `extract payload round trips optional columns`() {
        val payload = PasswordsTotpPolicy.buildPayload("SECRET", "SHA256", "ACME", 8)!!
        val parsed = PasswordsTotpPolicy.extractPayload(payload)!!
        assertEquals("SECRET", parsed.secret)
        assertEquals("SHA256", parsed.algorithm)
        assertEquals("ACME", parsed.issuer)
        assertEquals(8, parsed.digits)
    }

    @Test
    fun `extract payload omits absent optional columns`() {
        val payload = JSONObject()
            .put(PasswordsTotpPolicy.PAYLOAD_MARKER, 1)
            .put("s", "SECRET")
            .toString()
        val parsed = PasswordsTotpPolicy.extractPayload(payload)!!
        assertEquals("SECRET", parsed.secret)
        assertNull(parsed.algorithm)
        assertNull(parsed.issuer)
        assertEquals(6, parsed.digits)
    }

    @Test
    fun `extract payload rejects invalid marker secret or json`() {
        assertNull(PasswordsTotpPolicy.extractPayload("not-json"))
        assertNull(PasswordsTotpPolicy.extractPayload(""))
        assertNull(
            PasswordsTotpPolicy.extractPayload(
                JSONObject().put("s", "SECRET").toString(),
            ),
        )
        assertNull(
            PasswordsTotpPolicy.extractPayload(
                JSONObject()
                    .put(PasswordsTotpPolicy.PAYLOAD_MARKER, 2)
                    .put("s", "SECRET")
                    .toString(),
            ),
        )
        assertNull(
            PasswordsTotpPolicy.extractPayload(
                JSONObject()
                    .put(PasswordsTotpPolicy.PAYLOAD_MARKER, 1)
                    .put("s", "")
                    .toString(),
            ),
        )
    }

    @Test
    fun `put envelope merges totp key into blob`() {
        val updated = PasswordsTotpPolicy.putEnvelope(
            """{"encryptedPassword":"cipher","recordIV":"iv"}""",
            """{"encryptedPassword":"totp"}""",
        )!!
        val json = JSONObject(updated)
        assertEquals("cipher", json.getString("encryptedPassword"))
        assertEquals("iv", json.getString("recordIV"))
        assertEquals("""{"encryptedPassword":"totp"}""", json.getString("t"))
        assertTrue(PasswordsTotpPolicy.hasTotpEnvelope(updated))
        assertFalse(PasswordsTotpPolicy.hasTotpEnvelope("""{"encryptedPassword":"cipher"}"""))
    }

    @Test
    fun `put envelope returns null for malformed blob`() {
        assertNull(PasswordsTotpPolicy.putEnvelope("not-json", "{}"))
        assertFalse(PasswordsTotpPolicy.hasTotpEnvelope("not-json"))
    }
}
