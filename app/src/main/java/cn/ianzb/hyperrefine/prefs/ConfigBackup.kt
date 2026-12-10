package cn.ianzb.hyperrefine.prefs

import android.content.Context
import cn.ianzb.hyperrefine.AppSettings
import cn.ianzb.hyperrefine.xposed.SafeModeReader
import org.json.JSONArray
import org.json.JSONObject

/**
 * 统一配置导出 / 导入（JSON）。
 */
object ConfigBackup {

    private const val FORMAT_VERSION = 1
    private const val VERSION_KEY = "backupVersion"
    private const val APP_SETTINGS = "appSettings"
    private const val FEATURE_SETTINGS = "featureSettings"
    private const val SAFE_MODE_PACKAGES = "safeModePackages"

    fun exportJson(context: Context): String {
        val features = JSONObject()
        PrefsStore.getAll().forEach { (key, value) ->
            if (!PrefsStore.isBackupKey(key)) return@forEach
            features.put(key, if (value is Set<*>) JSONArray(value) else value)
        }
        return JSONObject()
            .put(VERSION_KEY, FORMAT_VERSION)
            .put(APP_SETTINGS, AppSettings.load(context).toJsonObject())
            .put(FEATURE_SETTINGS, features)
            .put(SAFE_MODE_PACKAGES, JSONArray(SafeModeReader.backupEnabledPackages().sorted()))
            .toString(2)
    }

    fun importJson(context: Context, json: String): Boolean = try {
        val root = JSONObject(json)
        if (root.has(VERSION_KEY)) {
            require(root.getInt(VERSION_KEY) == FORMAT_VERSION)
            val settings = AppSettings.fromJsonObject(root.getJSONObject(APP_SETTINGS))
            val features = readFeatureSettings(root.getJSONObject(FEATURE_SETTINGS))
            val safePackages = root.getJSONArray(SAFE_MODE_PACKAGES).stringSet()

            AppSettings.save(context, settings)
            PrefsStore.restoreBackup(features, replace = true)
            SafeModeReader.restoreEnabledPackages(safePackages)
        } else {
            // 旧版只导出平铺功能偏好，按原语义合并。
            PrefsStore.restoreBackup(readFeatureSettings(root), replace = false)
        }
        ConfigState.reload()
        true
    } catch (_: Exception) {
        false
    }

    private fun readFeatureSettings(json: JSONObject): Map<String, Any?> =
        json.keys().asSequence().filter(PrefsStore::isBackupKey).associateWith { key ->
            when (val value = json.get(key)) {
                JSONObject.NULL -> null
                is JSONArray -> value.stringSet()
                is String, is Boolean, is Int, is Long, is Double -> value
                else -> throw IllegalArgumentException("Unsupported preference value")
            }
        }

    private fun JSONArray.stringSet(): Set<String> = (0 until length()).map { get(it) as String }.toSet()
}
