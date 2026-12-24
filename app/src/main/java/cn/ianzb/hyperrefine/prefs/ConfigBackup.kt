package cn.ianzb.hyperrefine.prefs

import android.content.Context
import cn.ianzb.hyperrefine.AppSettings
import cn.ianzb.hyperrefine.BottomBarStyle
import cn.ianzb.hyperrefine.RailStyle
import cn.ianzb.hyperrefine.xposed.SafeModeReader
import cn.ianzb.hyperrefine.xposed.HookStatusStore
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger

/**
 * 统一配置导出 / 导入（JSON）。
 *
 * 导入时先完整解析并按 [ConfigBackupValidator] 校验、归一化，全部通过后才写入本地 / 远程偏好，
 * 避免异常备份造成部分写入或启动读取类型崩溃。
 */
object ConfigBackup {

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
            .put(VERSION_KEY, ConfigBackupValidator.FORMAT_VERSION)
            .put(APP_SETTINGS, AppSettings.load(context).toJsonObject())
            .put(FEATURE_SETTINGS, features)
            .put(SAFE_MODE_PACKAGES, JSONArray(SafeModeReader.backupEnabledPackages().sorted()))
            .toString(2)
    }

    /**
     * 在后台线程完成 JSON 解析与完整校验；不修改任何持久化状态。
     * 返回 `null` 表示备份非法或不受支持。
     */
    fun parseJson(
        json: String,
        specs: Map<String, OptionSpec>,
    ): ConfigBackupValidator.ValidatedBackup? = try {
        require(json.length <= ConfigBackupValidator.MAX_JSON_CHARS) { "backup too large" }
        require(!ConfigBackupValidator.exceedsNestingDepth(json)) { "backup nesting too deep" }
        val root = JSONObject(json)
        val raw = if (root.has(VERSION_KEY)) {
            val appSettings = root.opt(APP_SETTINGS) as? JSONObject
                ?: throw IllegalArgumentException("app settings must be an object")
            val features = root.opt(FEATURE_SETTINGS) as? JSONObject
                ?: throw IllegalArgumentException("feature settings must be an object")
            val safePackages = root.opt(SAFE_MODE_PACKAGES) as? JSONArray
                ?: throw IllegalArgumentException("safe mode packages must be an array")
            ConfigBackupValidator.RawBackup(
                hasVersion = true,
                version = plainValue(root.get(VERSION_KEY)),
                appSettings = appSettings.toPlainMap(),
                features = features.toPlainMap(),
                safeModePackages = safePackages.toPlainList(),
            )
        } else {
            // 旧版只导出平铺功能偏好，按原语义合并。
            ConfigBackupValidator.RawBackup(
                hasVersion = false,
                version = null,
                appSettings = null,
                features = root.toPlainMap(),
                safeModePackages = null,
            )
        }
        ConfigBackupValidator.validate(raw, specs)
    } catch (_: Exception) {
        null
    }

    /** 写入已通过完整校验的备份；应在主线程调用以同步更新 Compose 状态。 */
    fun applyValidated(
        context: Context,
        validated: ConfigBackupValidator.ValidatedBackup,
    ): Boolean = try {
        val before = PrefsStore.getAll().filterKeys(PrefsStore::isBackupKey)
        val affected = if (validated.versioned) before.keys + validated.features.keys else validated.features.keys
        val undoPrefs = PrefsStore.prepareUndo(affected)
        RestoreTransaction().execute {
            if (validated.versioned) {
                val settings = requireNotNull(validated.appSettings).toAppSettings()
                val previous = AppSettings.load(context)
                step({ AppSettings.save(context, previous) }) { AppSettings.save(context, settings) }
            }
            step(undoPrefs) { PrefsStore.restoreBackup(validated.features, replace = validated.versioned) }
            if (validated.versioned) {
                step(SafeModeReader.prepareRestoreUndo()) {
                    SafeModeReader.restoreEnabledPackages(requireNotNull(validated.safeModePackages))
                }
            }
            ConfigState.reload()
            HookStatusStore.invalidate(affected.filter { before[it] != ConfigState.get(it) })
        }
        true
    } catch (e: Exception) {
        android.util.Log.e("ConfigBackup", "Restore failed, rollback errors: "+e.suppressed.size, e)
        ConfigState.reload()
        false
    }

    fun importJson(context: Context, json: String): Boolean {
        val validated = parseJson(json, OptionRegistry.all().associateBy { it.key }) ?: return false
        return applyValidated(context, validated)
    }

    private fun JSONObject.toPlainMap(): Map<String, Any?> {
        require(length() <= ConfigBackupValidator.MAX_KEYS) { "too many keys" }
        val out = LinkedHashMap<String, Any?>(length())
        val iterator = keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            out[key] = plainValue(get(key))
        }
        return out
    }

    private fun JSONArray.toPlainList(): List<Any?> {
        require(length() <= ConfigBackupValidator.MAX_LIST_ITEMS) { "too many list items" }
        return List(length()) { index ->
            when (val value = get(index)) {
                null, JSONObject.NULL -> null
                is String, is Number, is Boolean -> value
                else -> throw IllegalArgumentException("nested list value is not supported")
            }
        }
    }

    private fun plainValue(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is Boolean, is String, is Int, is Long, is Float, is Double, is BigInteger, is BigDecimal -> value
        is Number -> value
        is JSONArray -> value.toPlainList()
        else -> throw IllegalArgumentException("nested or unsupported preference value")
    }

    private fun ConfigBackupValidator.ValidatedAppSettings.toAppSettings(): AppSettings = AppSettings(
        themeMode = themeMode,
        bottomBarStyle = BottomBarStyle.fromValue(bottomBarStyle),
        railStyle = RailStyle.fromValue(railStyle),
        isBlurEnabled = isBlurEnabled,
        checkUpdateOnLaunch = checkUpdateOnLaunch,
        language = language,
        hideLauncherIcon = hideLauncherIcon,
        monetColor = monetColor,
        hideUninstalledFeatures = hideUninstalledFeatures,
    )
}
