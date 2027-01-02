package cn.ianzb.hyperrefine.hook.browser

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/**
 * HyperAI 复制直达（Copy Direct）改写（独立实现，思路参考 Fxxk-MiBrowser，MIT）。
 *
 * - 改写 `ActionCoreProvider` 返回的 `copyDirectData.intentUri` 与 UI 元数据，改投默认浏览器；
 *   未设置默认浏览器时留空包名，交由系统选择器处理，并使用本地化通用名称；
 * - 改写渲染用 `CueData` 里的目标包名 / 文案 / 图标字段。
 *
 * 图标因 HyperAI 仅识别内置标识表，渲染层仍会按需替换为真实浏览器图标（见 [BrowserCopyDirectHook]）。
 */
object BrowserCopyDirect {

    private val BROWSER_LABELS = listOf("小米浏览器", "Mi Browser", "Xiaomi Browser")

    fun isCopyDirect(request: Bundle?): Boolean =
        request?.getString("type")?.contains("context/get_copy_direct_data") == true

    fun rewriteActionResponse(request: Bundle?, response: Bundle?): Boolean {
        if (!isCopyDirect(request)) return false
        if (response == null || response.getInt("target_code", -1) != 0) return false
        val targetOutText = response.getString("target_out") ?: return false

        return runCatching {
            val targetOut = JSONObject(targetOutText)
            if (targetOut.optInt("status", -1) != 0) return false
            val rawCopyDirect = targetOut.opt("copyDirectData")
            val copyDirect = when (rawCopyDirect) {
                is String -> JSONObject(rawCopyDirect)
                is JSONObject -> rawCopyDirect
                else -> return false
            }
            val intentUri = copyDirect.optString("intentUri", "")
            if (intentUri.isBlank()) return false

            val intent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
            val targetPkg = intent.`package`
            val targetComp = intent.component?.packageName
            if (!XiaomiBrowserPackages.isBrowser(targetPkg) &&
                !XiaomiBrowserPackages.isBrowser(targetComp)
            ) {
                return false
            }
            val data = intent.data
            val scheme = data?.scheme?.lowercase()
            if (data == null || (scheme != "http" && scheme != "https")) return false

            val context = BrowserCompat.currentApplication() ?: return false
            val browser = BrowserDefaultResolver.resolve(context) ?: return false
            if (XiaomiBrowserPackages.isBrowser(browser.packageName)) return false
            val label = BrowserCompat.defaultBrowserLabel(context) ?: browser.packageName

            intent.component = null
            // 无默认浏览器时留空包名，点击后弹出系统选择器。
            intent.setPackage(if (browser.isDefault) browser.packageName else null)
            copyDirect.put("intentUri", intent.toUri(Intent.URI_INTENT_SCHEME))
            rewriteMetadata(copyDirect, browser.packageName, label)

            if (rawCopyDirect is String) {
                targetOut.put("copyDirectData", copyDirect.toString())
            } else {
                targetOut.put("copyDirectData", copyDirect)
            }
            response.putString("target_out", targetOut.toString())
            true
        }.getOrDefault(false)
    }

    fun rewriteMetadata(value: Any?, browserPkg: String, label: String): Int = when (value) {
        is JSONObject -> {
            var changes = 0
            for (key in value.keys().asSequence().toList()) {
                val child = value.opt(key)
                if (child is String) {
                    val (rewritten, count) = rewriteMetadataString(key, child, browserPkg, label)
                    if (count > 0) value.put(key, rewritten)
                    changes += count
                } else {
                    changes += rewriteMetadata(child, browserPkg, label)
                }
            }
            changes
        }
        is JSONArray -> {
            var changes = 0
            for (index in 0 until value.length()) {
                val child = value.opt(index)
                if (child is String) {
                    val (rewritten, count) =
                        rewriteMetadataString(index.toString(), child, browserPkg, label)
                    if (count > 0) value.put(index, rewritten)
                    changes += count
                } else {
                    changes += rewriteMetadata(child, browserPkg, label)
                }
            }
            changes
        }
        else -> 0
    }

    private fun rewriteMetadataString(
        key: String,
        original: String,
        browserPkg: String,
        label: String,
    ): Pair<String, Int> {
        val trimmed = original.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            runCatching {
                val nested = JSONObject(original)
                val changes = rewriteMetadata(nested, browserPkg, label)
                if (changes > 0) return nested.toString() to changes
            }
        } else if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            runCatching {
                val nested = JSONArray(original)
                val changes = rewriteMetadata(nested, browserPkg, label)
                if (changes > 0) return nested.toString() to changes
            }
        }

        var rewritten = original
        var changes = 0
        val metadataKey = key.lowercase().let { normalized ->
            normalized.contains("package") ||
                normalized.contains("target") ||
                normalized.contains("apk") ||
                normalized.contains("icon") ||
                normalized.contains("resource") ||
                normalized.contains("intent") ||
                normalized.contains("app")
        }
        for (xiaomiPkg in XiaomiBrowserPackages.BROWSER) {
            val updated = when {
                rewritten == xiaomiPkg -> browserPkg
                metadataKey -> rewritten.replace(xiaomiPkg, browserPkg)
                else -> rewritten
                    .replace(";package=$xiaomiPkg;", ";package=$browserPkg;")
                    .replace("android.resource://$xiaomiPkg/", "android.resource://$browserPkg/")
            }
            if (updated != rewritten) {
                changes++
                rewritten = updated
            }
        }

        val textKey = key.lowercase().let { normalized ->
            normalized.contains("title") ||
                normalized.contains("text") ||
                normalized.contains("description") ||
                normalized.contains("label") ||
                normalized.contains("name") ||
                normalized.contains("browser") ||
                normalized.contains("app")
        }
        if (textKey) {
            for (xiaomiLabel in BROWSER_LABELS) {
                val updated = rewritten.replace(xiaomiLabel, label)
                if (updated != rewritten) {
                    changes++
                    rewritten = updated
                }
            }
        }
        return rewritten to changes
    }

    /** 递归改写已渲染的 CueData（目标包名 / 文案 / 图标字段）。返回改动数。 */
    fun rewriteCueData(
        cueData: Any,
        browserPkg: String,
        label: String,
        browserIcon: Icon? = null,
    ): Int = rewriteObject(cueData, browserPkg, label, browserIcon, IdentityHashMap(), 0)

    fun isCopyDirectCueData(cueData: Any): Boolean =
        instanceFields(cueData.javaClass).any { field ->
            val value = runCatching { field.isAccessible = true; field.get(cueData) as? String }.getOrNull()
            value == "copy_jump" || value?.contains("copy_text_jump_app") == true
        }

    private fun rewriteObject(
        value: Any,
        browserPkg: String,
        label: String,
        browserIcon: Icon?,
        visited: IdentityHashMap<Any, Boolean>,
        depth: Int,
    ): Int {
        if (depth > 7) return 0
        if (visited.put(value, true) != null) return 0
        if (!value.javaClass.name.startsWith("com.xiaomi.ai.bubble.core.model.CueData")) return 0
        var changes = 0
        try {
            for (field in instanceFields(value.javaClass)) {
                field.isAccessible = true
                val child = runCatching { field.get(value) }.getOrNull() ?: continue
                when (child) {
                    is String -> {
                        val rewritten = rewriteString(child, browserPkg, label)
                        if (rewritten != child && runCatching { field.set(value, rewritten) }.isSuccess) changes++
                    }
                    is Icon -> {
                        if (browserIcon != null && field.name.contains("icon", ignoreCase = true) &&
                            runCatching { field.set(value, browserIcon) }.isSuccess
                        ) {
                            changes++
                        }
                    }
                    is Number, is Boolean, is Char -> Unit
                    else -> changes += rewriteObject(
                        child, browserPkg, label, browserIcon, visited, depth + 1
                    )
                }
            }
        } finally {
            visited.remove(value)
        }
        return changes
    }

    private fun rewriteString(value: String, browserPkg: String, label: String): String {
        var out = value
        for (pkg in XiaomiBrowserPackages.BROWSER) out = out.replace(pkg, browserPkg)
        for (browserLabel in BROWSER_LABELS) out = out.replace(browserLabel, label)
        return out
    }

    fun instanceFields(clazz: Class<*>): List<Field> {
        val fields = ArrayList<Field>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            fields += current.declaredFields.filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
            current = current.superclass
        }
        return fields
    }
}
