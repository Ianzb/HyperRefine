package cn.ianzb.hyperrefine.hook.mms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VerificationCodePolicyTest {

    @Test
    fun detectsVerificationIntentMarks() {
        assertTrue(
            VerificationCodePolicy.isMarkedVerificationIntent(
                isVerificationCodeExtra = true,
                functionType = null,
                componentClassName = null,
            )
        )
        assertTrue(
            VerificationCodePolicy.isMarkedVerificationIntent(
                isVerificationCodeExtra = false,
                functionType = String("function_copy".toCharArray()),
                componentClassName = null,
            )
        )
        assertTrue(
            VerificationCodePolicy.isMarkedVerificationIntent(
                isVerificationCodeExtra = false,
                functionType = null,
                componentClassName = String(
                    "com.android.mms.transaction.VerificationCodeCopyReceiver".toCharArray(),
                ),
            )
        )
        assertFalse(
            VerificationCodePolicy.isMarkedVerificationIntent(
                isVerificationCodeExtra = false,
                functionType = "function_delete",
                componentClassName = "com.android.mms.OtherReceiver",
            )
        )
        assertFalse(
            VerificationCodePolicy.isMarkedVerificationIntent(
                isVerificationCodeExtra = false,
                functionType = null,
                componentClassName = null,
            )
        )
    }

    @Test
    fun rejectsUnmarkedStrictFactories() {
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = "123456",
                marked = false,
                strict = true,
            )
        )
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = "【银行】验证码：123456",
                marked = false,
                strict = true,
            )
        )
    }

    @Test
    fun acceptsStandaloneCodeForNonStrictFactory() {
        assertEquals(
            "123456",
            VerificationCodePolicy.extractCode(" 123-456 ", marked = false, strict = false),
        )
        assertEquals(
            "A1B2C3",
            VerificationCodePolicy.extractCode("A1B2C3", marked = false, strict = false),
        )
        assertEquals(
            "12345678",
            VerificationCodePolicy.extractCode("1234-5678", marked = false, strict = false),
        )
        assertEquals(
            "123456",
            VerificationCodePolicy.extractCode("12345 6", marked = false, strict = false),
        )
        assertNull(
            VerificationCodePolicy.extractCode("123", marked = false, strict = false),
        )
        assertNull(
            VerificationCodePolicy.extractCode("123456789", marked = false, strict = false)
        )
        assertNull(
            VerificationCodePolicy.extractCode("abcdef", marked = false, strict = false)
        )
        assertNull(
            VerificationCodePolicy.extractCode("验证码123456", marked = false, strict = false)
        )
        assertNull(
            VerificationCodePolicy.extractCode("Your code is 123456", marked = false, strict = false)
        )
    }

    @Test
    fun extractsOnlyCodeFromMarkedChineseSms() {
        assertEquals(
            "123456",
            VerificationCodePolicy.extractCode(
                rawText = "【银行】验证码：123456，5分钟内有效，请勿泄露。",
                marked = true,
                strict = true,
            )
        )
        assertEquals(
            "A1B2C3",
            VerificationCodePolicy.extractCode(
                rawText = "尊敬的用户，您的登录验证码为：A1B2C3，10分钟内有效。",
                marked = true,
                strict = true,
            )
        )
        assertEquals(
            "123456",
            VerificationCodePolicy.extractCode(
                rawText = "验证码：123-456",
                marked = true,
                strict = true,
            )
        )
        assertEquals(
            "12345678",
            VerificationCodePolicy.extractCode(
                rawText = "您的验证码为 1234 5678",
                marked = true,
                strict = true,
            )
        )
    }

    @Test
    fun extractsOnlyCodeFromMarkedEnglishSms() {
        assertEquals(
            "482913",
            VerificationCodePolicy.extractCode(
                rawText = "Your verification code is 482913.",
                marked = true,
                strict = true,
            )
        )
        assertEquals(
            "1234",
            VerificationCodePolicy.extractCode(
                rawText = "PIN 1234",
                marked = true,
                strict = true,
            )
        )
    }

    @Test
    fun keepsOriginalBehaviorWhenParseFailsOrAmbiguous() {
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = "验证码123456，备用验证码654321",
                marked = true,
                strict = true,
            )
        )
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = "订单编号 123456 已生成",
                marked = true,
                strict = true,
            )
        )
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = "您的验证码已发送，请查收",
                marked = true,
                strict = true,
            )
        )
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = "验证码通知",
                marked = true,
                strict = true,
            )
        )
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = null,
                marked = true,
                strict = true,
            )
        )
        assertNull(
            VerificationCodePolicy.extractCode(
                rawText = "   ",
                marked = true,
                strict = true,
            )
        )
    }

    @Test
    fun keepsSingleCodeWhenSameCodeRepeatedInSms() {
        assertEquals(
            "123456",
            VerificationCodePolicy.extractCode(
                rawText = "验证码123456，请再次输入验证码123456",
                marked = true,
                strict = true,
            )
        )
    }

    @Test
    fun dedupesEqualCodeWithinWindowUsingEquals() {
        val previous = String(charArrayOf('1', '2', '3', '4', '5', '6'))
        val incoming = "123456"
        assertNotSame(previous, incoming)
        assertTrue(
            VerificationCodePolicy.isDuplicate(
                lastCode = previous,
                lastAtMillis = 10_000L,
                code = incoming,
                nowMillis = 69_999L,
            )
        )
        assertFalse(
            VerificationCodePolicy.isDuplicate(
                lastCode = previous,
                lastAtMillis = 10_000L,
                code = incoming,
                nowMillis = 70_000L,
            )
        )
        assertFalse(
            VerificationCodePolicy.isDuplicate(
                lastCode = previous,
                lastAtMillis = 10_000L,
                code = incoming,
                nowMillis = 70_001L,
            )
        )
    }

    @Test
    fun doesNotTreatDifferentOrMissingOrOutOfOrderCodeAsDuplicate() {
        assertFalse(
            VerificationCodePolicy.isDuplicate(
                lastCode = "123456",
                lastAtMillis = 10_000L,
                code = "654321",
                nowMillis = 10_001L,
            )
        )
        assertFalse(
            VerificationCodePolicy.isDuplicate(
                lastCode = null,
                lastAtMillis = 0L,
                code = "123456",
                nowMillis = 10_000L,
            )
        )
        assertFalse(
            VerificationCodePolicy.isDuplicate(
                lastCode = "123456",
                lastAtMillis = 10_000L,
                code = "123456",
                nowMillis = 9_999L,
            )
        )
    }
}
