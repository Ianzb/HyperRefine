package cn.ianzb.hyperrefine.hook.systemui.controlcenter

internal object ControlCenterWeatherPolicy {
    const val QUERY_URI = "content://weather/weather"
    const val WEATHER_PACKAGE = "com.miui.weather2"
    const val WEATHER_ACTIVITY = "com.miui.weather2.ActivityWeatherMain"
    const val REFRESH_DEBOUNCE_MS = 200L
    const val PLACEHOLDER = " "

    data class Snapshot(
        val city: String? = null,
        val description: String? = null,
        val temperature: String? = null,
    )

    fun formatWeather(snapshot: Snapshot?, showCity: Boolean): String {
        if (snapshot == null) return PLACEHOLDER
        val parts = ArrayList<String>(3)
        if (showCity) parts.add(snapshot.city?.trim().orEmpty())
        parts.add(snapshot.description?.trim().orEmpty())
        parts.add(snapshot.temperature?.trim().orEmpty())
        val text = parts.filter { it.isNotEmpty() }.joinToString(" ")
        return if (text.isEmpty()) PLACEHOLDER else text
    }

    fun shouldShowPortrait(verticalMode: Boolean): Boolean = verticalMode

    fun shouldShowClassicPortrait(orientation: Int): Boolean = orientation == 1

    fun shouldActivateWeather(
        attached: Boolean,
        enabled: Boolean,
        componentVisible: Boolean,
    ): Boolean = attached && enabled && componentVisible

    fun canConsumeWeatherResult(
        requestGeneration: Long,
        currentGeneration: Long,
        hasActiveSubscribers: Boolean,
    ): Boolean = hasActiveSubscribers && requestGeneration == currentGeneration
}
