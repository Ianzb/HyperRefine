package cn.ianzb.hyperrefine.hook.mediaeditor

/**
 * 媒体编辑 hook 的纯 JVM 开关判定与文本清洗策略。
 */
object MediaEditorPolicy {
    /** 单个水印字段（品牌 / 型号）按码点截断的最大长度。 */
    const val MAX_WATERMARK_PART_LENGTH = 32

    /** 品牌 + 空格 + 型号拼接后的最大长度。 */
    const val MAX_WATERMARK_TEXT_LENGTH = MAX_WATERMARK_PART_LENGTH * 2 + 1

    /** 主开关与子开关同时开启时才生效（自定义画框 / 迪士尼角色）。 */
    fun isSubSwitchActive(master: Boolean, sub: Boolean): Boolean = master && sub

    /** 仅拦截 JSON 中的 limitation 相关字段（如 limitation、name_length_limitation）。 */
    fun isWatermarkLimitationKey(key: String?): Boolean =
        key != null && key.contains("limitation", ignoreCase = true)

    /**
     * 生成媒体编辑自定义水印文本：品牌与型号均需清洗后非空（与相机自定义水印策略一致），
     * 以单个空格拼接；任一字段为空时返回 null，调用方应保持宿主原水印。
     */
    fun buildWatermarkText(brand: String?, model: String?): String? {
        val sanitizedBrand = sanitizeWatermarkPart(brand) ?: return null
        val sanitizedModel = sanitizeWatermarkPart(model) ?: return null
        return "$sanitizedBrand $sanitizedModel"
    }

    /**
     * 清洗单个水印字段：去除首尾空白，将连续空白 / 控制字符折叠为单个空格，
     * 并按码点截断到 [maxLength]；空白或仅含控制字符时返回 null。
     */
    fun sanitizeWatermarkPart(
        raw: String?,
        maxLength: Int = MAX_WATERMARK_PART_LENGTH,
    ): String? {
        if (raw == null || maxLength <= 0) return null
        val builder = StringBuilder()
        var pendingSpace = false
        var count = 0
        var index = 0
        while (index < raw.length && count < maxLength) {
            val codePoint = raw.codePointAt(index)
            index += Character.charCount(codePoint)
            if (Character.isWhitespace(codePoint) ||
                Character.isISOControl(codePoint) ||
                Character.isSpaceChar(codePoint)
            ) {
                if (builder.isNotEmpty()) pendingSpace = true
                continue
            }
            if (pendingSpace && count < maxLength) {
                builder.append(' ')
                count++
            }
            pendingSpace = false
            if (count < maxLength) {
                builder.appendCodePoint(codePoint)
                count++
            }
        }
        val text = builder.toString().trim()
        return text.ifEmpty { null }
    }
}
