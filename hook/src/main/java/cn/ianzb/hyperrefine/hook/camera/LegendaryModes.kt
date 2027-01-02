package cn.ianzb.hyperrefine.hook.camera

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

internal fun selectedLegendaryFilm(context: Context?): String? {
    if (context == null) return null
    return context.getSharedPreferences("camera_settings_simple_mode_local_0", Context.MODE_PRIVATE)
        .getString("pref_legendary_mode_key", null)
}

/** 缓存已解析的徕卡预览配置，避免重复读取模块 assets。 */
internal object LegendProfiles {
    private val cache = ConcurrentHashMap<String, LegendProfile>()

    fun load(asset: String): LegendProfile {
        cache[asset]?.let { return it }
        val bytes = ModuleAssets.read(asset) ?: throw java.io.IOException("Missing $asset")
        val profile = LegendProfile(bytes)
        return cache.putIfAbsent(asset, profile) ?: profile
    }
}
