package cn.ianzb.hyperrefine.prefs

import cn.ianzb.hyperrefine.hook.appfont.AppFontConfig
import cn.ianzb.hyperrefine.hook.appfont.AppFontKeys
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleColorUtils
import java.math.BigDecimal
import java.math.BigInteger

/**
 * 配置备份的纯 Kotlin 校验策略（不依赖 Android API，便于单测）。
 *
 * 所有值在写入前一次性完成校验并归一化；任何非法值都拒绝整份备份，避免部分写入。
 */
object ConfigBackupValidator {

    const val FORMAT_VERSION = 1

    /** 导入文件大小上限（字符数，约 2 MiB）。 */
    const val MAX_JSON_CHARS = 2 * 1024 * 1024
    const val MAX_JSON_NESTING_DEPTH = 16

    const val MAX_KEYS = 4096
    const val MAX_APP_SETTINGS_KEYS = 32
    const val MAX_STRING_LENGTH = 4096
    const val MAX_APP_FONT_CONFIG_LENGTH = 64 * 1024
    private const val MAX_PACKAGE_LIST_CHARS = 256 * 1024
    const val MAX_LIST_ITEMS = 512
    const val MAX_SAFE_MODE_PACKAGES = 128

    private const val MAX_KEY_LENGTH = 160
    private val KEY_REGEX = Regex("[A-Za-z0-9_.-]+")
    private val PACKAGE_REGEX = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val COMPONENT_REGEX = Regex("[A-Za-z0-9_.$]+")
    private val PACKAGE_SPLIT_REGEX = Regex("[,\\s;，；]+")
    private val CHOICE_VALUE_REGEX = Regex("[A-Za-z0-9_.#:/+\\-]{0,128}")

    private val THEME_MODES = setOf("System", "Light", "Dark", "MonetSystem", "MonetLight", "MonetDark")
    private val LANGUAGES = setOf("", "zh-CN", "en")
    private val DEVICE_TYPES = setOf(
        DeviceType.OVERRIDE_AUTO,
        DeviceType.PHONE.key,
        DeviceType.PAD.key,
        DeviceType.FOLD.key,
    )
    private val LEGACY_SPEED_STYLES = setOf("inline", "number_top", "unit_top", "unit_only")
    private val LEGACY_FONT_WEIGHTS = mapOf(
        "light" to 300,
        "normal" to 400,
        "medium" to 500,
        "semibold" to 600,
        "bold" to 700,
        "black" to 900,
    )

    data class RawBackup(
        val hasVersion: Boolean,
        val version: Any?,
        val appSettings: Map<String, Any?>?,
        val features: Map<String, Any?>?,
        val safeModePackages: List<Any?>?,
    )

    data class ValidatedAppSettings(
        val themeMode: String,
        val bottomBarStyle: Int,
        val railStyle: Int,
        val isBlurEnabled: Boolean,
        val checkUpdateOnLaunch: Boolean,
        val language: String,
        val hideLauncherIcon: Boolean,
        val monetColor: Int?,
        val hideUninstalledFeatures: Boolean,
    )

    data class ValidatedBackup(
        val versioned: Boolean,
        val appSettings: ValidatedAppSettings?,
        val features: Map<String, Any?>,
        val safeModePackages: Set<String>?,
    )

    fun validate(raw: RawBackup, specs: Map<String, OptionSpec>): ValidatedBackup {
        if (!raw.hasVersion) {
            val features = validateFeatures(raw.features ?: fail("missing feature settings"), specs)
            return ValidatedBackup(
                versioned = false,
                appSettings = null,
                features = features,
                safeModePackages = null,
            )
        }
        val version = integralLong(raw.version) ?: fail("invalid backup version")
        require(version == FORMAT_VERSION.toLong()) { "unsupported backup version: $version" }
        val appSettings = validateAppSettings(raw.appSettings ?: fail("missing app settings"))
        val features = validateFeatures(raw.features ?: fail("missing feature settings"), specs)
        val safePackages = validateSafeModePackages(raw.safeModePackages ?: fail("missing safe mode packages"))
        return ValidatedBackup(
            versioned = true,
            appSettings = appSettings,
            features = features,
            safeModePackages = safePackages,
        )
    }

    fun isValidPackageName(value: String): Boolean = value.length <= 255 && PACKAGE_REGEX.matches(value)

    /** 解析前扫描嵌套深度，避免恶意深层 JSON 触发解析器递归溢出。 */
    fun exceedsNestingDepth(json: String, maxDepth: Int = MAX_JSON_NESTING_DEPTH): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        for (ch in json) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    if (depth > maxDepth) return true
                }
                '}', ']' -> if (depth > 0) depth--
            }
        }
        return false
    }

    private fun validateAppSettings(raw: Map<String, Any?>): ValidatedAppSettings {
        require(raw.size <= MAX_APP_SETTINGS_KEYS) { "too many app settings" }
        val themeMode = raw.stringOr("themeMode", "System")
        require(themeMode in THEME_MODES) { "invalid theme mode" }
        val monetColor = when (val value = raw["monetColor"]) {
            null -> null
            is Number -> {
                require(!isFloatingPoint(value)) { "invalid monet color" }
                val long = integralLong(value) ?: fail("invalid monet color")
                require(long in Int.MIN_VALUE..Int.MAX_VALUE) { "invalid monet color" }
                long.toInt()
            }
            else -> fail("invalid monet color")
        }
        val legacyBottom = legacyBottomBarStyle(
            raw.booleanOr("isFloatingNavbar", false),
            raw.booleanOr("isLiquidGlass", false),
        )
        val bottomBarStyle = if (raw.containsKey("bottomBarStyle")) {
            val value = integralLong(raw["bottomBarStyle"]) ?: fail("invalid bottom bar style")
            require(value in 1L..2L) { "invalid bottom bar style" }
            value.toInt()
        } else {
            legacyBottom
        }
        val railStyle = if (raw.containsKey("railStyle")) {
            val value = integralLong(raw["railStyle"]) ?: fail("invalid rail style")
            require(value in 0L..2L) { "invalid rail style" }
            value.toInt()
        } else {
            2
        }
        val language = raw.stringOr("language", "")
        require(language in LANGUAGES) { "invalid language" }
        return ValidatedAppSettings(
            themeMode = themeMode,
            bottomBarStyle = bottomBarStyle,
            railStyle = railStyle,
            isBlurEnabled = raw.booleanOr("isBlurEnabled", true),
            checkUpdateOnLaunch = raw.booleanOr("checkUpdateOnLaunch", true),
            language = language,
            hideLauncherIcon = raw.booleanOr("hideLauncherIcon", false),
            monetColor = monetColor,
            hideUninstalledFeatures = raw.booleanOr("hideUninstalledFeatures", false),
        )
    }

    private fun validateFeatures(
        raw: Map<String, Any?>,
        specs: Map<String, OptionSpec>,
    ): Map<String, Any?> {
        require(raw.size <= MAX_KEYS) { "too many preference keys" }
        val out = LinkedHashMap<String, Any?>(raw.size)
        raw.forEach { (key, value) ->
            validateKey(key)
            out[key] = validateFeatureValue(key, value, specs[key])
        }
        return out
    }

    private fun validateKey(key: String) {
        require(key.isNotEmpty() && key.length <= MAX_KEY_LENGTH) { "invalid preference key length" }
        require(KEY_REGEX.matches(key)) { "invalid preference key" }
        require(!key.startsWith("runtime_")) { "runtime preference cannot be imported" }
        require(!key.startsWith(PrefsStore.KEY_PREFIX)) { "prefixed preference key is invalid" }
    }

    private fun validateFeatureValue(key: String, value: Any?, spec: OptionSpec?): Any? {
        if (value == null) return null
        if (key == DeviceContextKey) {
            val text = value as? String ?: fail("invalid device type")
            require(text in DEVICE_TYPES) { "invalid device type" }
            return text
        }
        if (spec == null) return validateUnknownValue(key, value)
        return when (spec.type) {
            OptionType.SWITCH, OptionType.CHECKBOX ->
                value as? Boolean ?: fail("expected boolean for $key")

            OptionType.ARROW -> validateArrowValue(key, value, spec)

            OptionType.SLIDER -> validateSlider(key, value, spec)
            OptionType.DROPDOWN, OptionType.SPINNER, OptionType.RADIO ->
                validateChoice(key, value, spec)
            OptionType.TEXT -> validateText(key, value, spec)
            OptionType.PACKAGE_LIST -> validatePackageList(key, value, spec)
            OptionType.MULTI_SELECT -> fail("group option cannot be imported for $key")
        }
    }

    private fun validateArrowValue(key: String, value: Any?, spec: OptionSpec): Any {
        if (!spec.defaultString.startsWith("#")) {
            return value as? Boolean ?: fail("expected boolean for $key")
        }
        val text = value as? String ?: fail("expected color string for $key")
        return CapsuleColorUtils.normalize(validateString(text)) ?: fail("invalid color for $key")
    }

    private fun validateSlider(key: String, value: Any?, spec: OptionSpec): Float {
        val numeric: Double = when {
            value is Number && !isBoolean(value) -> value.toDouble()
            value is String -> {
                val trimmed = value.trim()
                if (key.endsWith("_font_weight")) {
                    LEGACY_FONT_WEIGHTS[trimmed]?.toDouble()
                        ?: trimmed.toDoubleOrNull()
                        ?: fail("invalid font weight for $key")
                } else {
                    trimmed.toDoubleOrNull() ?: fail("expected number for $key")
                }
            }
            else -> fail("expected number for $key")
        }
        require(numeric.isFinite()) { "non-finite slider value for $key" }
        require(numeric >= spec.sliderMin.toDouble() && numeric <= spec.sliderMax.toDouble()) {
            "slider value out of range for $key"
        }
        val result = numeric.toFloat()
        require(result.isFinite()) { "slider value overflow for $key" }
        return result
    }

    private fun validateChoice(key: String, value: Any?, spec: OptionSpec): String {
        val normalized = when {
            value is String -> when {
                value in spec.entryValues -> value
                key == AppVolumeKeys.SIDE_LONGPRESS && value in setOf(
                    AppVolumeKeys.SIDE_MODE_OFF,
                    AppVolumeKeys.SIDE_MODE_HIDE,
                    AppVolumeKeys.SIDE_MODE_LONG_PRESS,
                ) -> value
                value in LEGACY_SPEED_STYLES && "system" in spec.entryValues -> "system"
                else -> value
            }
            value is Boolean && key == AppVolumeKeys.SIDE_LONGPRESS -> {
                if (value) AppVolumeKeys.SIDE_MODE_LONG_PRESS else AppVolumeKeys.SIDE_MODE_OFF
            }
            else -> fail("expected string choice for $key")
        }
        if (spec.entryValues.isNotEmpty()) {
            require(normalized in spec.entryValues) { "unsupported choice value for $key" }
        } else {
            require(CHOICE_VALUE_REGEX.matches(normalized)) { "invalid choice value for $key" }
        }
        return normalized
    }

    private fun validateText(key: String, value: Any?, spec: OptionSpec): String {
        val text = value as? String ?: fail("expected string for $key")
        val normalized = if (key == AppFontKeys.CONFIGS) normalizeAppFontConfig(text) else validateString(text)
        if (spec.textValidator != null) {
            require(spec.textValidator.invoke(normalized)) { "text validator rejected $key" }
        }
        return normalized
    }

    private fun normalizeAppFontConfig(text: String): String {
        require(text.length <= MAX_APP_FONT_CONFIG_LENGTH) { "app font config too long" }
        require(!hasForbiddenControlChars(text)) { "invalid control characters in app font config" }
        val parsed = AppFontConfig.parse(text)
        return AppFontConfig.encode(parsed.values)
    }

    private fun validatePackageList(key: String, value: Any?, spec: OptionSpec): String {
        val packages = linkedSetOf<String>()
        var length = 0
        fun append(raw: String) {
            for (part in PACKAGE_SPLIT_REGEX.splitToSequence(raw)) {
                val token = part.trim()
                if (token.isEmpty() || token in packages) continue
                require(packages.size < MAX_LIST_ITEMS) { "package list too large for $key" }
                length += token.length + if (packages.isEmpty()) 0 else 1
                require(length <= MAX_PACKAGE_LIST_CHARS) { "package list too long for $key" }
                val pkg = token.substringBefore('/')
                require(isValidPackageName(pkg)) { "invalid package name for $key" }
                if (pkg.length != token.length) {
                    require(COMPONENT_REGEX.matches(token.substring(pkg.length + 1))) {
                        "invalid package component for $key"
                    }
                }
                packages.add(token)
            }
        }
        when (value) {
            is String -> {
                require(value.length <= MAX_PACKAGE_LIST_CHARS) { "package list too long for $key" }
                append(value)
            }
            is List<*>, is Set<*> -> {
                val items = value
                require(items.size <= MAX_LIST_ITEMS) { "package list too large for $key" }
                for (item in items) append(validateString(item as? String ?: fail("expected string package for $key")))
            }
            else -> fail("expected package list for $key")
        }
        val normalized = packages.joinToString("\n")
        if (spec.textValidator != null) {
            require(spec.textValidator.invoke(normalized)) { "package list validator rejected $key" }
        }
        return normalized
    }

    private fun validateUnknownValue(key: String, value: Any?): Any? = when (value) {
        null -> null
        is Boolean -> value
        is Number -> {
            if (isFloatingPoint(value)) {
                val d = value.toDouble()
                require(d.isFinite() && kotlin.math.abs(d) <= Float.MAX_VALUE) { "invalid number for $key" }
                val f = d.toFloat()
                require(f.isFinite()) { "invalid number for $key" }
                f
            } else {
                val l = integralLong(value) ?: fail("invalid integer for $key")
                if (l in Int.MIN_VALUE..Int.MAX_VALUE) l.toInt() else l
            }
        }
        is String -> {
            if (key == AppFontKeys.CONFIGS) {
                normalizeAppFontConfig(value)
            } else {
                validateString(value)
            }
        }
        is List<*> -> {
            require(value.size <= MAX_LIST_ITEMS) { "list too large for $key" }
            value.mapTo(LinkedHashSet()) { item ->
                val text = item as? String ?: fail("expected string list for $key")
                validateString(text)
            }
        }
        is Set<*> -> {
            require(value.size <= MAX_LIST_ITEMS) { "list too large for $key" }
            value.mapTo(LinkedHashSet()) { item ->
                val text = item as? String ?: fail("expected string list for $key")
                validateString(text)
            }
        }
        else -> fail("unsupported value for $key")
    }

    private fun validateString(value: String): String {
        require(value.length <= MAX_STRING_LENGTH) { "string value too long" }
        require(!hasForbiddenControlChars(value)) { "invalid control characters" }
        return value
    }

    private fun hasForbiddenControlChars(value: String): Boolean =
        value.any { ch -> ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t' }

    private fun validateSafeModePackages(raw: List<Any?>): Set<String> {
        require(raw.size <= MAX_SAFE_MODE_PACKAGES) { "too many safe mode packages" }
        val out = LinkedHashSet<String>()
        raw.forEach { item ->
            val text = item as? String ?: fail("invalid safe mode package")
            val trimmed = text.trim()
            require(trimmed.length in 1..255) { "invalid safe mode package" }
            val canonical = if (trimmed == "android") "system" else trimmed
            require(canonical == "system" || isValidPackageName(canonical)) { "invalid safe mode package" }
            out.add(canonical)
        }
        return out
    }

    private fun Map<String, Any?>.stringOr(key: String, default: String): String = when (val value = this[key]) {
        null -> default
        is String -> value
        else -> fail("expected string for app setting $key")
    }

    private fun Map<String, Any?>.booleanOr(key: String, default: Boolean): Boolean =
        when (val value = this[key]) {
            null -> default
            is Boolean -> value
            else -> fail("expected boolean for app setting $key")
        }

    private fun isBoolean(value: Any): Boolean = value is Boolean

    private fun isFloatingPoint(value: Number): Boolean =
        value is Float || value is Double || value is BigDecimal

    private fun integralLong(value: Any?): Long? = when (value) {
        is Boolean -> null
        is Byte -> value.toLong()
        is Short -> value.toLong()
        is Int -> value.toLong()
        is Long -> value
        is BigInteger -> runCatching { value.longValueExact() }.getOrNull()
        is BigDecimal -> runCatching { value.longValueExact() }.getOrNull()
        else -> null
    }

    private fun legacyBottomBarStyle(floating: Boolean, liquid: Boolean): Int =
        if (floating && liquid) 2 else 1

    private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

    private const val DeviceContextKey = "device_type"
}
