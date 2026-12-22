package cn.ianzb.hyperrefine.hook.barrage

object BarragePolicy {
    private val newlines = Regex("(\\r\\n|\\r|\\n|\\n\\r)")

    fun normalizeNewlines(value: String): String = value.replace(newlines, "")

    fun oemClip(value: String, limit: Int): String =
        if (value.length <= limit) value else value.substring(0, limit) + "..."

    fun selectedClip(value: String, limit: Int): String {
        if (value.length <= limit) return value
        var end = limit.coerceAtLeast(0)
        if (end > 0 && end < value.length &&
            Character.isHighSurrogate(value[end - 1]) &&
            Character.isLowSurrogate(value[end])
        ) {
            end--
        }
        return value.substring(0, end) + "..."
    }

    fun notificationText(title: String, body: String): String =
        normalizeNewlines("$title: $body")

    fun notificationExpected(title: String, body: String, orientation: Int): String =
        oemClip(notificationText(title, body), if (orientation == 2) 31 else 11)

    fun isCustomLengthEnabled(limit: Int): Boolean =
        limit in BarrageKeys.MIN_LENGTH..BarrageKeys.MAX_LENGTH && limit != BarrageKeys.DEFAULT_LENGTH
}
