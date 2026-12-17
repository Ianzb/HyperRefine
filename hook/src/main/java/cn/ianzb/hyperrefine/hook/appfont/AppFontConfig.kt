package cn.ianzb.hyperrefine.hook.appfont

import java.util.Locale
import kotlin.math.abs

/** 单个应用的字体配置：大小倍率与字重（100–900）。 */
data class AppFontEntry(
    val packageName: String,
    val scale: Float = AppFontKeys.DEFAULT_SCALE,
    val weight: Int = AppFontKeys.DEFAULT_WEIGHT,
)

/**
 * 按应用字体配置的纯 Kotlin 编解码（App 侧与 Hook 侧共用，不依赖 Android API）。
 *
 * 存储格式：每行 `package|scale|weight`。解析时忽略非法行、越界值夹取到合法区间，
 * 同包名后者覆盖前者；任何异常输入都不会导致整体解析失败。
 */
object AppFontConfig {

    fun sanitizePackageName(raw: String?): String? {
        val name = raw?.trim().orEmpty()
        if (name.isEmpty() || name.length > 255) return null
        if (name.any { it == '|' || it.isWhitespace() }) return null
        return name
    }

    fun sanitizeScale(raw: Float): Float {
        if (!raw.isFinite()) return AppFontKeys.DEFAULT_SCALE
        return raw.coerceIn(AppFontKeys.MIN_SCALE, AppFontKeys.MAX_SCALE)
    }

    fun sanitizeWeight(raw: Int): Int =
        raw.coerceIn(AppFontKeys.MIN_WEIGHT, AppFontKeys.MAX_WEIGHT)

    fun sanitize(entry: AppFontEntry): AppFontEntry =
        entry.copy(
            scale = sanitizeScale(entry.scale),
            weight = sanitizeWeight(entry.weight),
        )

    fun isDefault(entry: AppFontEntry): Boolean =
        abs(entry.scale - AppFontKeys.DEFAULT_SCALE) < 0.0005f &&
            entry.weight == AppFontKeys.DEFAULT_WEIGHT

    fun encode(entries: Collection<AppFontEntry>): String {
        val merged = LinkedHashMap<String, AppFontEntry>()
        entries.forEach { raw ->
            val pkg = sanitizePackageName(raw.packageName) ?: return@forEach
            merged[pkg] = sanitize(raw.copy(packageName = pkg))
        }
        return merged.values.joinToString("\n") { entry ->
            String.format(
                Locale.US,
                "%s|%.2f|%d",
                entry.packageName,
                entry.scale,
                entry.weight,
            )
        }
    }

    fun parse(raw: String?): LinkedHashMap<String, AppFontEntry> {
        val result = LinkedHashMap<String, AppFontEntry>()
        raw?.lineSequence()?.forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val parts = trimmed.split('|')
            if (parts.size != 3) return@forEach
            val pkg = sanitizePackageName(parts[0]) ?: return@forEach
            val scale = parts[1].trim().toFloatOrNull() ?: return@forEach
            val weight = parts[2].trim().toIntOrNull() ?: return@forEach
            if (!scale.isFinite()) return@forEach
            result.remove(pkg)
            result[pkg] = AppFontEntry(
                packageName = pkg,
                scale = sanitizeScale(scale),
                weight = sanitizeWeight(weight),
            )
        }
        return result
    }

    fun entryFor(raw: String?, packageName: String): AppFontEntry? {
        val pkg = sanitizePackageName(packageName) ?: return null
        return parse(raw)[pkg]
    }
}
