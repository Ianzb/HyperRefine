package cn.ianzb.hyperrefine.hook.mms

/**
 * 验证码识别与去重策略（纯 JVM，便于单元测试）。
 *
 * 原则：只写入验证码本身，绝不把整条短信内容写入剪贴板；无法可靠识别时返回 null，
 * 保留原有 PendingIntent 与剪贴板行为。
 */
object VerificationCodePolicy {
    const val EXTRA_TEXT = "extra_text"
    const val EXTRA_IS_VERIFICATION_CODE = "is_verification_code"
    const val EXTRA_FUNCTION_TYPE = "function_type"
    const val FUNCTION_COPY = "function_copy"
    const val COPY_RECEIVER = "com.android.mms.transaction.VerificationCodeCopyReceiver"
    const val CLIP_LABEL = "verification_code"
    const val CLIP_EXTRA = "mms_is_ververification_code"
    const val DEDUPE_WINDOW_MS = 60_000L

    private const val MIN_CODE_LENGTH = 4
    private const val MAX_CODE_LENGTH = 8
    private const val MAX_KEYWORD_DISTANCE = 32

    private val KEYWORDS = listOf(
        "verification code",
        "verify code",
        "one-time code",
        "one time code",
        "one-time password",
        "one time password",
        "passcode",
        "otp",
        "pin",
        "验证码",
        "驗證碼",
        "验证代码",
        "驗證代碼",
        "校验码",
        "校驗碼",
        "动态码",
        "動態碼",
        "确认码",
        "確認碼",
        "安全码",
        "安全碼",
        "动态密码",
        "動態密碼",
        "code",
    )

    private val CONTIGUOUS_TOKEN =
        Regex("(?<![A-Za-z0-9])[A-Za-z0-9]{$MIN_CODE_LENGTH,$MAX_CODE_LENGTH}(?![A-Za-z0-9])")
    private val HYPHEN_GROUPED =
        Regex("(?<![A-Za-z0-9])[A-Za-z0-9]{2,4}(?:-[A-Za-z0-9]{2,4}){1,2}(?![A-Za-z0-9])")
    private val SPACE_GROUPED_DIGITS =
        Regex("(?<![A-Za-z0-9])[0-9]{2,4}(?: [0-9]{2,4}){1,2}(?![A-Za-z0-9])")

    private data class Candidate(val value: String, val start: Int, val end: Int)

    fun isMarkedVerificationIntent(
        isVerificationCodeExtra: Boolean,
        functionType: String?,
        componentClassName: String?,
    ): Boolean =
        isVerificationCodeExtra ||
            FUNCTION_COPY.equals(functionType) ||
            COPY_RECEIVER.equals(componentClassName)

    /**
     * 从 intent 的 extra_text 提取验证码。
     *
     * @param marked 是否带验证码标记（extra / function_type / 目标接收器）
     * @param strict 广播与服务型 PendingIntent 必须带标记；Activity 型允许纯验证码文本
     */
    fun extractCode(rawText: String?, marked: Boolean, strict: Boolean): String? {
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (strict && !marked) return null

        val standalone = standaloneCode(text)
        if (standalone != null) return standalone
        if (!marked) return null
        return extractEmbeddedCode(text)
    }

    fun isDuplicate(
        lastCode: String?,
        lastAtMillis: Long,
        code: String,
        nowMillis: Long,
        windowMillis: Long = DEDUPE_WINDOW_MS,
    ): Boolean {
        if (lastCode?.equals(code) != true) return false
        val elapsed = nowMillis - lastAtMillis
        return elapsed >= 0L && elapsed < windowMillis
    }

    private fun standaloneCode(text: String): String? {
        if (containsProseToken(text)) return null
        val compact = compact(text)
        return compact.takeIf(::isCodeValue)
    }

    private fun containsProseToken(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            while (index < text.length && text[index].isWhitespace()) index++
            val start = index
            while (index < text.length && !text[index].isWhitespace()) index++
            if (index <= start) continue
            val token = text.substring(start, index)
            if (token.length >= 3 && token.all { it in 'A'..'Z' || it in 'a'..'z' }) {
                return true
            }
        }
        return false
    }

    private fun extractEmbeddedCode(text: String): String? {
        val candidates = collectCandidates(text)
        if (candidates.isEmpty()) return null
        val keywordRanges = keywordRanges(text.lowercase())
        if (keywordRanges.isEmpty()) return null

        val nearestByValue = linkedMapOf<String, Int>()
        candidates.forEach { candidate ->
            val distance = keywordRanges.minOf { rangeDistance(candidate, it) }
            if (distance <= MAX_KEYWORD_DISTANCE) {
                val previous = nearestByValue[candidate.value]
                if (previous == null || distance < previous) {
                    nearestByValue[candidate.value] = distance
                }
            }
        }
        if (nearestByValue.isEmpty()) return null

        val minDistance = nearestByValue.values.minOrNull() ?: return null
        val best = nearestByValue.filterValues { it == minDistance }.keys
        return best.singleOrNull()
    }

    private fun collectCandidates(text: String): List<Candidate> {
        val raw = mutableListOf<Candidate>()
        CONTIGUOUS_TOKEN.findAll(text).forEach { match ->
            addCandidate(raw, match)
        }
        HYPHEN_GROUPED.findAll(text).forEach { match ->
            addCandidate(raw, match)
        }
        SPACE_GROUPED_DIGITS.findAll(text).forEach { match ->
            addCandidate(raw, match)
        }
        return raw
            .filterNot { candidate ->
                raw.any { other ->
                    other !== candidate &&
                        other.start <= candidate.start &&
                        other.end >= candidate.end &&
                        other.end - other.start > candidate.end - candidate.start
                }
            }
            .distinctBy { "${it.value}:${it.start}:${it.end}" }
    }

    private fun addCandidate(target: MutableList<Candidate>, match: MatchResult) {
        val value = compact(match.value)
        if (!isCodeValue(value)) return
        target.add(Candidate(value, match.range.first, match.range.last + 1))
    }

    private fun keywordRanges(lowerText: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        KEYWORDS.forEach { keyword ->
            var index = lowerText.indexOf(keyword)
            while (index >= 0) {
                val end = index + keyword.length
                if (!isAsciiKeyword(keyword) || hasWordBoundaries(lowerText, index, end)) {
                    ranges.add(index until end)
                }
                index = lowerText.indexOf(keyword, index + 1)
            }
        }
        return ranges
    }

    private fun isAsciiKeyword(keyword: String): Boolean = keyword.all { it.code < 128 }

    private fun hasWordBoundaries(text: String, start: Int, end: Int): Boolean {
        val beforeOk = start == 0 || !isAsciiLetterOrDigit(text[start - 1])
        val afterOk = end >= text.length || !isAsciiLetterOrDigit(text[end])
        return beforeOk && afterOk
    }

    private fun rangeDistance(candidate: Candidate, keywordRange: IntRange): Int {
        val keywordStart = keywordRange.first
        val keywordEnd = keywordRange.last + 1
        return when {
            candidate.end <= keywordStart -> keywordStart - candidate.end
            candidate.start >= keywordEnd -> candidate.start - keywordEnd
            else -> 0
        }
    }

    private fun compact(text: String): String = buildString(text.length) {
        text.forEach { ch ->
            if (ch != '-' && !ch.isWhitespace()) append(ch)
        }
    }

    private fun isCodeValue(value: String): Boolean {
        if (value.length !in MIN_CODE_LENGTH..MAX_CODE_LENGTH) return false
        var hasDigit = false
        value.forEach { ch ->
            if (!isAsciiLetterOrDigit(ch)) return false
            if (ch in '0'..'9') hasDigit = true
        }
        return hasDigit
    }

    private fun isAsciiLetterOrDigit(ch: Char): Boolean =
        ch in '0'..'9' || ch in 'A'..'Z' || ch in 'a'..'z'
}
