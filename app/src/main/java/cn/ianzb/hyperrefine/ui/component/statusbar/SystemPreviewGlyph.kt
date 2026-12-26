package cn.ianzb.hyperrefine.ui.component.statusbar

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Animatable
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry as Slot
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal const val PRIVACY_DOT = "system_animation_ongoing_dot"

/** Resource names only. Never persist foreign resource IDs or load SystemUI code. */
internal fun systemPreviewIcon(id: String, state: StatusBarPreviewConditions): String? = when (id) {
    Slot.WIFI -> when {
        !state.enabled -> "ic_signal_wifi_off"
        !state.connected -> "stat_sys_wifi_signal_unavailable_3"
        else -> "stat_sys_wifi_signal_3"
    }
    Slot.MOBILE -> if (state.enabled) "stat_sys_signal_4" else "stat_sys_signal_null"
    Slot.BLUETOOTH -> if (state.connected) "stat_sys_data_bluetooth_connected" else "stat_sys_data_bluetooth"
    Slot.BLUETOOTH_BATTERY -> "stat_sys_bluetooth_handsfree_battery_4"
    Slot.ALARM -> "stat_sys_alarm"
    Slot.LOCATION -> "ic_privacy_icon_location"
    Slot.GPS -> "stat_sys_gps_on"
    Slot.HEADSET -> "stat_sys_headset"
    Slot.VPN -> "stat_sys_vpn"
    Slot.ZEN -> "stat_sys_quiet_mode"
    Slot.MUTE -> "stat_notify_call_mute"
    Slot.VOLUME -> "stat_sys_ringer_silent"
    Slot.AIRPLANE -> "stat_sys_signal_flightmode"
    Slot.HOTSPOT -> "stat_sys_hotspot"
    Slot.ETHERNET -> "stat_sys_ethernet_fully"
    Slot.NFC -> "stat_sys_nfc"
    Slot.CAST -> "stat_sys_cast"
    Slot.IME -> "ic_keyboard"
    Slot.MANAGED_PROFILE -> "stat_sys_managed_profile_status"
    Slot.STEALTH -> "stat_sys_stealth_mode"
    Slot.TTY -> "stat_sys_tty_mode"
    Slot.SOUND_BOX_GROUP -> "stat_sys_house_play"
    Slot.MICPHONE, Slot.STEREO, Slot.SOUND_BOX_SCREEN, Slot.SOUND_BOX, Slot.WIRELESS_HEADSET,
    Slot.DIST_COMPUTE, Slot.CAMERA, Slot.GLASSES, Slot.CAR, Slot.TV, Slot.PC, Slot.PAD,
    Slot.PHONE, Slot.NO_SIM -> "stat_sys_$id"
    else -> null
}

internal fun previewActivity(id: String, state: StatusBarPreviewConditions): String? {
    if (!state.enabled || !state.traffic || !state.connected) return null
    return when (id) {
        Slot.WIFI -> "stat_sys_wifi_inout"
        Slot.MOBILE -> if (state.dataOn) "stat_sys_signal_inout_left" else null
        else -> null
    }
}

internal fun previewLayers(name: String): List<String> = when (name) {
    "battery" -> listOf("battery_meter_bg", "battery_meter_progress_normal")
    "charging" -> listOf("battery_meter_bg_charge", "battery_meter_progress_charging")
    else -> listOf(name)
}

internal fun previewResourceNames(name: String): List<String> =
    if (name.startsWith("stat_")) listOf("${name}_tint", name, "${name}_darkmode") else listOf(name)

private data class Artwork(val layers: List<Bitmap>)
private object SystemArtwork {
    val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private data class CacheKey(val config: Configuration, val name: String)

    // Serialize misses, including negative lookups. Settings lists and the live strip share masks.
    private val cache = object : LruCache<CacheKey, Artwork>(4 * 1024 * 1024) {
        override fun sizeOf(key: CacheKey, value: Artwork) = 1 + value.layers.sumOf { it.allocationByteCount }
    }
    private var current: Configuration? = null
    private var resources: Resources? = null

    fun cached(config: Configuration, name: String) = cache.get(CacheKey(config, name))

    fun read(context: Context, config: Configuration, name: String): Artwork {
        if (current != config) {
            current = config
            cache.evictAll()
            resources = runCatching { context.packageManager.getResourcesForApplication(StatusBarKeys.TARGET) }.getOrNull()
        }
        cached(config, name)?.let { return it }
        val res = resources
        val names = previewLayers(name)
        val layers = if (res == null) emptyList() else names.mapNotNull { layer ->
            previewResourceNames(layer).firstNotNullOfOrNull { candidate ->
                runCatching { render(res, candidate) }.getOrNull()
            }
        }
        // Never show a partial battery when a firmware lacks one of its layers.
        return Artwork(if (layers.size == names.size) layers else emptyList()).also { cache.put(CacheKey(config, name), it) }
    }

    private fun render(res: Resources, name: String): Bitmap? {
        val id = res.getIdentifier(name, "drawable", StatusBarKeys.TARGET)
        if (id == 0) return null
        val icon = res.getDrawable(id, null).mutate()
        if (icon is Animatable || icon.intrinsicHeight <= 0) return null
        val ratio = icon.intrinsicWidth.toFloat() / icon.intrinsicHeight
        if (ratio !in 0.2f..3f) return null
        val h = (40 * res.displayMetrics.density).roundToInt().coerceIn(64, 192)
        val w = (ratio * h).roundToInt()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            icon.setBounds(0, 0, w, h)
            icon.draw(Canvas(it))
        }
    }
}

@Composable
internal fun SystemPreviewGlyph(
    name: String, height: Dp, color: Color?, description: String?, fallback: @Composable () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val config = LocalConfiguration.current
    key(name, config) {
        val snapshot = remember { Configuration(config) }
        val initial = remember { SystemArtwork.cached(snapshot, name) }
        val artwork by produceState(initial) {
            if (value != null) return@produceState
            value = withContext(SystemArtwork.dispatcher) { SystemArtwork.read(context, snapshot, name) }
        }
        val layers = artwork?.layers
        if (layers == null) {
            Box(Modifier.size(height * when {
                description == null -> 0.3f
                name == "battery" || name == "charging" -> 1.4f
                else -> 1f
            }, height))
        } else if (layers.isEmpty()) {
            fallback()
        } else {
            val ratio = layers.first().width.toFloat() / layers.first().height
            Box(Modifier.size(height * ratio, height)) {
                layers.forEachIndexed { index, bitmap ->
                    val progress = index == 1
                    val tint = if (progress && name == "charging") Color(0xFF1DCD3A) else color
                    Image(
                        bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                        contentDescription = if (index == 0) description else null,
                        colorFilter = tint?.let { ColorFilter.tint(it) },
                        modifier = Modifier.matchParentSize().then(
                            if (!progress) Modifier else Modifier.drawWithContent {
                                // OS4 battery viewport is 28 wide, the fill spans approximately x=5..23.
                                clipRect(right = size.width * (5f + 18f * STATUS_BAR_PREVIEW_BATTERY_LEVEL) / 28f) {
                                    this@drawWithContent.drawContent()
                                }
                            },
                        ),
                    )
                }
            }
        }
    }
}
