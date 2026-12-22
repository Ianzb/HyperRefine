package cn.ianzb.hyperrefine.hook.camera

/**
 * 自定义水印文本的纯 JVM 校验策略。
 *
 * 去除首尾空白、将连续空白/控制字符折叠为单个空格，并按码点截断到
 * [MAX_TEXT_LENGTH]；任一字段为空时返回 null，调用方应保持宿主原始水印。
 */
object CameraWatermarkPolicy {
    const val MAX_TEXT_LENGTH = 32

    data class WatermarkText(val brand: String, val model: String)

    fun resolve(brand: String?, model: String?): WatermarkText? {
        val sanitizedBrand = sanitize(brand) ?: return null
        val sanitizedModel = sanitize(model) ?: return null
        return WatermarkText(sanitizedBrand, sanitizedModel)
    }

    fun sanitize(raw: String?): String? {
        if (raw == null) return null
        val builder = StringBuilder()
        var pendingSpace = false
        var count = 0
        var index = 0
        while (index < raw.length && count < MAX_TEXT_LENGTH) {
            val codePoint = raw.codePointAt(index)
            index += Character.charCount(codePoint)
            if (Character.isWhitespace(codePoint) ||
                Character.isISOControl(codePoint) ||
                Character.isSpaceChar(codePoint)
            ) {
                if (builder.isNotEmpty()) pendingSpace = true
                continue
            }
            if (pendingSpace && count < MAX_TEXT_LENGTH) {
                builder.append(' ')
                count++
            }
            pendingSpace = false
            if (count < MAX_TEXT_LENGTH) {
                builder.appendCodePoint(codePoint)
                count++
            }
        }
        val text = builder.toString().trim()
        return text.ifEmpty { null }
    }
}
