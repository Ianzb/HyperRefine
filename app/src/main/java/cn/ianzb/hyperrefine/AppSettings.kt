package cn.ianzb.hyperrefine

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

/**
 * 底部悬浮导航栏样式。
 *
 * 应用只提供悬浮胶囊底栏（没有贴底的经典底栏）：
 * - [HyperOS]：HyperOS 4 玻璃胶囊（`GlassNavigationBar`），默认样式
 * - [IOS]：iOS 液态玻璃胶囊（`IosLiquidGlassNavigationBar`）
 */
enum class BottomBarStyle(val value: Int) {
    HyperOS(1),
    IOS(2);

    companion object {
        fun fromValue(value: Int): BottomBarStyle = entries.firstOrNull { it.value == value } ?: HyperOS
    }
}

/**
 * 宽屏侧边导航栏样式（`GlassNavigationRail`）。
 *
 * 侧栏只在宽屏生效，窄屏始终显示底部悬浮胶囊。
 * - [None]：不使用侧栏，宽屏也用底部悬浮胶囊
 * - [Top]：进入宽屏时停在顶部折叠胶囊
 * - [Left]：进入宽屏时停在左侧展开面板
 *
 * 运行时仍可点击胶囊上的按钮在「折叠胶囊 ⇄ 展开面板」之间切换。
 */
enum class RailStyle(val value: Int) {
    None(0),
    Top(1),
    Left(2);

    /** 是否启用侧栏。 */
    val isEnabled: Boolean get() = this != None

    companion object {
        val Default = Left

        fun fromValue(value: Int): RailStyle = entries.firstOrNull { it.value == value } ?: Default
    }
}

/** 应用设置快照，同时用于 SharedPreferences 与 JSON 配置备份。 */
data class AppSettings(
    val themeMode: String = "System",
    val bottomBarStyle: BottomBarStyle = BottomBarStyle.HyperOS,
    val railStyle: RailStyle = RailStyle.Default,
    val isBlurEnabled: Boolean = true,
    val checkUpdateOnLaunch: Boolean = true,
    val language: String = "",
    val hideLauncherIcon: Boolean = false,
    val monetColor: Int? = null,
    val hideUninstalledFeatures: Boolean = false,
) {
    fun toJson(): String = toJsonObject().toString(2)

    internal fun toJsonObject(): JSONObject {
        val json = JSONObject()
        json.put("themeMode", themeMode)
        json.put("monetColor", monetColor ?: JSONObject.NULL)
        json.put("bottomBarStyle", bottomBarStyle.value)
        json.put("railStyle", railStyle.value)
        json.put("isBlurEnabled", isBlurEnabled)
        json.put("checkUpdateOnLaunch", checkUpdateOnLaunch)
        json.put("language", language)
        json.put("hideLauncherIcon", hideLauncherIcon)
        json.put("hideUninstalledFeatures", hideUninstalledFeatures)
        return json
    }

    companion object {
        private const val PREFS_NAME = "app_settings"

        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_MONET_COLOR = "monet_color"
        private const val KEY_BOTTOM_BAR_STYLE = "bottom_bar_style"
        private const val KEY_RAIL_STYLE = "rail_style"
        private const val KEY_BLUR_ENABLED = "blur_enabled"
        private const val KEY_CHECK_UPDATE_ON_LAUNCH = "check_update_on_launch"
        private const val KEY_HIDE_LAUNCHER_ICON = "hide_launcher_icon"
        private const val KEY_HIDE_UNINSTALLED_FEATURES = "hide_uninstalled_features"

        private fun legacyBottomBarStyle(floating: Boolean, liquid: Boolean): BottomBarStyle =
            if (floating && liquid) BottomBarStyle.IOS else BottomBarStyle.HyperOS

        fun fromJson(json: String): AppSettings = try {
            fromJsonObject(JSONObject(json))
        } catch (_: Exception) {
            AppSettings()
        }

        internal fun fromJsonObject(obj: JSONObject): AppSettings =
            AppSettings(
                themeMode = obj.optString("themeMode", "System"),
                monetColor = (obj.opt("monetColor") as? Number)?.toInt(),
                bottomBarStyle = BottomBarStyle.fromValue(
                    obj.optInt(
                        "bottomBarStyle",
                        legacyBottomBarStyle(
                            obj.optBoolean("isFloatingNavbar"),
                            obj.optBoolean("isLiquidGlass"),
                        ).value,
                    )
                ),
                railStyle = RailStyle.fromValue(obj.optInt("railStyle", RailStyle.Default.value)),
                isBlurEnabled = obj.optBoolean("isBlurEnabled", true),
                checkUpdateOnLaunch = obj.optBoolean("checkUpdateOnLaunch", true),
                language = obj.optString("language", ""),
                hideLauncherIcon = obj.optBoolean("hideLauncherIcon", false),
                hideUninstalledFeatures = obj.optBoolean("hideUninstalledFeatures", false),
            )

        private fun <T> safePrefsRead(defaultValue: T, read: () -> T): T =
            try {
                read()
            } catch (_: ClassCastException) {
                defaultValue
            }

        fun load(context: Context): AppSettings {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return AppSettings(
                themeMode = safePrefsRead("System") {
                    prefs.getString(KEY_THEME_MODE, "System") ?: "System"
                },
                monetColor = if (prefs.contains(KEY_MONET_COLOR)) {
                    safePrefsRead<Int?>(null) { prefs.getInt(KEY_MONET_COLOR, 0) }
                } else {
                    null
                },
                bottomBarStyle = BottomBarStyle.fromValue(
                    safePrefsRead(BottomBarStyle.HyperOS.value) {
                        prefs.getInt(
                            KEY_BOTTOM_BAR_STYLE,
                            legacyBottomBarStyle(
                                safePrefsRead(false) { prefs.getBoolean("floating_navbar", false) },
                                safePrefsRead(false) { prefs.getBoolean("liquid_glass", false) },
                            ).value,
                        )
                    }
                ),
                railStyle = RailStyle.fromValue(
                    safePrefsRead(RailStyle.Default.value) {
                        prefs.getInt(KEY_RAIL_STYLE, RailStyle.Default.value)
                    }
                ),
                isBlurEnabled = safePrefsRead(true) { prefs.getBoolean(KEY_BLUR_ENABLED, true) },
                checkUpdateOnLaunch = safePrefsRead(true) {
                    prefs.getBoolean(KEY_CHECK_UPDATE_ON_LAUNCH, true)
                },
                language = LocaleHelper.getSavedLanguage(context).code,
                hideLauncherIcon = safePrefsRead(false) {
                    prefs.getBoolean(KEY_HIDE_LAUNCHER_ICON, false)
                },
                hideUninstalledFeatures = safePrefsRead(false) {
                    prefs.getBoolean(KEY_HIDE_UNINSTALLED_FEATURES, false)
                },
            )
        }

        fun save(context: Context, settings: AppSettings) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putString(KEY_THEME_MODE, settings.themeMode)
                val color = settings.monetColor
                if (color == null) remove(KEY_MONET_COLOR) else putInt(KEY_MONET_COLOR, color)
                putInt(KEY_BOTTOM_BAR_STYLE, settings.bottomBarStyle.value)
                putInt(KEY_RAIL_STYLE, settings.railStyle.value)
                putBoolean(KEY_BLUR_ENABLED, settings.isBlurEnabled)
                putBoolean(KEY_CHECK_UPDATE_ON_LAUNCH, settings.checkUpdateOnLaunch)
                putBoolean(KEY_HIDE_LAUNCHER_ICON, settings.hideLauncherIcon)
                putBoolean(KEY_HIDE_UNINSTALLED_FEATURES, settings.hideUninstalledFeatures)
            }
            val language = LocaleHelper.Language.entries
                .firstOrNull { it.code == settings.language }
                ?: LocaleHelper.Language.SYSTEM
            LocaleHelper.setLanguage(context, language)
        }

        fun importFromJson(context: Context, json: String): AppSettings {
            val settings = fromJson(json)
            save(context, settings)
            return settings
        }
    }
}
