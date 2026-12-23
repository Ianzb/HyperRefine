/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import android.content.Context
import android.util.ArrayMap
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 气泡默认列表替换的纯逻辑：任何失败/空结果返回 null（调用方据此保留宿主原结果，绝不返回空表）。 */
internal object BubbleRelaxPolicy {
    fun <T> buildEntriesOrNull(
        rawItems: List<Any?>?,
        itemFactory: (String) -> T?,
    ): List<Pair<String, T>>? {
        if (rawItems.isNullOrEmpty()) return null
        val seen = LinkedHashSet<String>()
        val out = ArrayList<Pair<String, T>>()
        for (item in rawItems) {
            if (item !is String) continue
            val pkg = item.trim()
            if (pkg.isEmpty() || !seen.add(pkg)) continue
            val built = itemFactory(pkg) ?: return null
            out.add(pkg to built)
        }
        return if (out.isEmpty()) null else out
    }
}

/** 活动气泡字符串拼接纯逻辑：与原生一致的 `"包名:userId,"` 尾逗号格式；解析失败返回 null 走 fail-open。 */
internal object BubbleWhitelistPolicy {
    fun buildActiveBubblesString(
        bubbles: Iterable<Any?>?,
        extract: (Any?) -> Pair<String, Int>?,
    ): String? {
        if (bubbles == null) return null
        val builder = StringBuilder()
        for (bubble in bubbles) {
            val pair = extract(bubble) ?: return null
            if (pair.first.isBlank()) return null
            builder.append(pair.first).append(':').append(pair.second).append(',')
        }
        return builder.toString()
    }
}

/**
 * 放宽小窗/气泡设置项限制：在 `BubblesSettings.getDefaultBubbles()` 之后读取系统自由小窗推荐列表构造 `ArrayMap`。
 * 列表为空或任一步骤异常时不改动 `param.result`，完整保留原方法返回值。
 */
class BubbleSettingsRelaxHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BUBBLE_SETTINGS_RELAX

    override fun init() {
        val settingsClass = findClassOrNull(BUBBLES_SETTINGS_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: BubblesSettings not found")
        val defaultMethod = settingsClass.methodOrNull(METHOD_GET_DEFAULT_BUBBLES)
            ?.takeIf {
                it.parameterTypes.isEmpty() && ArrayMap::class.java.isAssignableFrom(it.returnType)
            }
            ?: throw IllegalStateException("$tag: getDefaultBubbles signature mismatch")
        val bubbleAppClass = findClassOrNull(BUBBLE_APP_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: BubbleApp not found")
        val ctor: Constructor<*> = bubbleAppClass.getConstructor(
            String::class.java,
            Int::class.javaPrimitiveType!!,
        )
        val setChecked: Method = bubbleAppClass.methodOrNull("setChecked", Boolean::class.javaPrimitiveType!!)
            ?: throw IllegalStateException("$tag: BubbleApp#setChecked missing")
        val contextField: Field = settingsClass.fieldOrNull("mContext")
            ?: throw IllegalStateException("$tag: mContext missing")
        val userIdField: Field = settingsClass.fieldOrNull("mCurrentUserId")
            ?: throw IllegalStateException("$tag: mCurrentUserId missing")
        val multiWindowClass = findClassOrNull(MULTI_WINDOW_UTILS_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: MiuiMultiWindowUtils not found")
        val suggestionMethod: Method = multiWindowClass.getMethod("getFreeformSuggestionList", Context::class.java)
        if (!Modifier.isStatic(suggestionMethod.modifiers) || !List::class.java.isAssignableFrom(suggestionMethod.returnType)) {
            throw IllegalStateException("$tag: getFreeformSuggestionList signature mismatch")
        }
        suggestionMethod.isAccessible = true

        safeAfter(defaultMethod, "bubble_default_relax") { param ->
            val thisObj = param.thisObject ?: return@safeAfter
            val entries = runCatching {
                val context = contextField.get(thisObj) as? Context ?: return@runCatching null
                val userId = userIdField.getInt(thisObj)
                val raw = suggestionMethod.invoke(null, context) as? List<*> ?: return@runCatching null
                BubbleRelaxPolicy.buildEntriesOrNull(raw) { pkg ->
                    val app = ctor.newInstance(pkg, userId) ?: return@buildEntriesOrNull null
                    setChecked.invoke(app, true)
                    app
                }
            }.getOrNull() ?: return@safeAfter

            val map = ArrayMap<String, Any?>()
            for ((pkg, value) in entries) {
                map[pkg] = value
            }
            param.result = map
        }
    }

    companion object {
        private const val BUBBLES_SETTINGS_CLASS = "com.miui.bubbles.settings.BubblesSettings"
        private const val BUBBLE_APP_CLASS = "com.miui.bubbles.settings.BubbleApp"
        private const val MULTI_WINDOW_UTILS_CLASS = "android.util.MiuiMultiWindowUtils"
        private const val METHOD_GET_DEFAULT_BUBBLES = "getDefaultBubbles"
    }
}

/**
 * 解锁活动气泡白名单判定：
 * 1. `isSbnBelongToActiveBubbleApp(String, int)` 返回 true；
 * 2. `getBubbleAppString()` 从 `mActiveBubbles` 读取 `"包名:userId,"` 字符串；
 * 字段或反射读取异常时 fail-open 保留原生返回结果。
 */
class BubbleActiveWhitelistHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BUBBLE_ACTIVE_WHITELIST

    override fun init() {
        val settingsClass = findClassOrNull(BUBBLES_SETTINGS_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: BubblesSettings not found")
        val belongMethod = settingsClass.methodOrNull(
            METHOD_IS_BELONG,
            String::class.java,
            Int::class.javaPrimitiveType!!,
        )?.takeIf { it.returnType == Boolean::class.javaPrimitiveType && !Modifier.isAbstract(it.modifiers) }
            ?: throw IllegalStateException("$tag: isSbnBelongToActiveBubbleApp signature mismatch")
        val bubbleStringMethod = settingsClass.methodOrNull(METHOD_GET_BUBBLE_APP_STRING)
            ?.takeIf { it.returnType == String::class.java && it.parameterTypes.isEmpty() }
            ?: throw IllegalStateException("$tag: getBubbleAppString signature mismatch")

        val activeBubblesField = settingsClass.fieldOrNull("mActiveBubbles")
            ?: throw IllegalStateException("$tag: mActiveBubbles missing")
        val bubbleClass = findClassOrNull(BUBBLE_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: Bubble class not found")
        val packageNameMethod = bubbleClass.methodOrNull("getPackageName")
            ?.takeIf { it.returnType == String::class.java && it.parameterTypes.isEmpty() }
            ?: throw IllegalStateException("$tag: Bubble#getPackageName missing")
        val userIdField = bubbleClass.fieldOrNull("userId")
            ?.takeIf { it.type == Int::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: Bubble#userId missing")

        safeBefore(belongMethod, "bubble_belong_true") { param ->
            param.setResultValue(true)
        }

        safeBefore(bubbleStringMethod, "bubble_app_string") { param ->
            val thisObj = param.thisObject ?: return@safeBefore
            val value = runCatching {
                val bubbles = activeBubblesField.get(thisObj) as? Iterable<*> ?: return@runCatching null
                BubbleWhitelistPolicy.buildActiveBubblesString(bubbles) { bubble ->
                    if (bubble == null) return@buildActiveBubblesString null
                    runCatching {
                        val pkg = packageNameMethod.invoke(bubble) as? String ?: return@runCatching null
                        val userId = userIdField.getInt(bubble)
                        if (pkg.isBlank()) null else (pkg to userId)
                    }.getOrNull()
                }
            }.getOrNull()
            if (value != null) {
                param.setResultValue(value)
            }
        }
    }

    companion object {
        private const val BUBBLES_SETTINGS_CLASS = "com.miui.bubbles.settings.BubblesSettings"
        private const val BUBBLE_CLASS = "com.miui.bubbles.Bubble"
        private const val METHOD_IS_BELONG = "isSbnBelongToActiveBubbleApp"
        private const val METHOD_GET_BUBBLE_APP_STRING = "getBubbleAppString"
    }
}
