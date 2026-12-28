/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package cn.ianzb.hyperrefine.hook.market

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import org.json.JSONArray
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

internal data class MarketTabFilterConfig(
    val enabled: Boolean,
    val ignoreRestrict: Boolean,
    val showHome: Boolean,
    val showGame: Boolean,
    val showRank: Boolean,
    val showAgent: Boolean,
    val showAppAssemble: Boolean,
    val showMiniGame: Boolean,
    val showMine: Boolean,
    val showOthers: Boolean,
)

internal enum class MarketTabFilterAction { NONE, HIDE, RESTORE }

/** 底部标签过滤与容器显隐的纯策略，不依赖 Android / 宿主类。 */
internal object MarketTabFilterPolicy {

    fun shouldKeepTag(tag: String?, config: MarketTabFilterConfig): Boolean {
        // 标签读取失败或 null 时无法识别，保守保留。
        if (tag == null) return true
        return when {
            tag.startsWith("native_market_home") -> !config.ignoreRestrict || config.showHome
            tag.startsWith("native_market_game") -> config.showGame
            tag.startsWith("native_market_rank") -> config.showRank
            tag.startsWith("native_market_agent") -> config.showAgent
            tag.startsWith("native_app_assemble") || tag.startsWith("native_market_video") -> config.showAppAssemble
            tag.startsWith("native_market_quick_game") -> config.showMiniGame
            tag.startsWith("native_market_mine") -> !config.ignoreRestrict || config.showMine
            else -> config.showOthers
        }
    }

    /**
     * 返回需要替换的新列表；功能关闭、无需过滤或过滤后为空（非空列表兜底）时返回 null，
     * 由调用方保持宿主原列表。
     */
    fun <T> filter(
        items: List<T>,
        config: MarketTabFilterConfig,
        tagOf: (T) -> String?,
    ): List<T>? {
        if (!config.enabled || items.isEmpty()) return null
        val kept = ArrayList<T>(items.size)
        var removed = false
        for (item in items) {
            if (shouldKeepTag(tagOf(item), config)) {
                kept.add(item)
            } else {
                removed = true
            }
        }
        if (!removed || kept.isEmpty()) return null
        return kept
    }

    fun shouldHideTabContainer(config: MarketTabFilterConfig, visibleTabCount: Int): Boolean =
        config.enabled && config.ignoreRestrict && visibleTabCount == 1

    fun containerAction(
        config: MarketTabFilterConfig,
        visibleTabCount: Int,
        hiddenByHook: Boolean,
    ): MarketTabFilterAction {
        val shouldHide = shouldHideTabContainer(config, visibleTabCount)
        return when {
            shouldHide && !hiddenByHook -> MarketTabFilterAction.HIDE
            shouldHide -> MarketTabFilterAction.NONE
            hiddenByHook -> MarketTabFilterAction.RESTORE
            else -> MarketTabFilterAction.NONE
        }
    }
}

class MarketFilterTabsHook : BaseHook() {
    override val key: String get() = MarketKeys.FILTER_TAB_ENABLE

    private class ContainerBinding(
        val wrapper: WeakReference<Any>,
        val getTabCount: java.lang.reflect.Method?,
    )

    private val knownContainers: MutableMap<View, ContainerBinding> =
        Collections.synchronizedMap(WeakHashMap<View, ContainerBinding>())
    private val hiddenContainerVisibility: MutableMap<View, Int> =
        Collections.synchronizedMap(WeakHashMap<View, Int>())
    private val latestVisibleTabCount = AtomicInteger(0)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    override fun init() {
        val loader = target.classLoader
        val tabInfoClass = MarketReflection.requireClass(TAB_INFO_CLASS, loader)
        val fromJson = tabInfoClass.methodsNamed("fromJSON")
            .filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == JSONArray::class.java &&
                    List::class.java.isAssignableFrom(method.returnType) &&
                    !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
            }
            .singleOrNull()
            ?: throw IllegalStateException(
                "missing or ambiguous anchor method: $TAB_INFO_CLASS#fromJSON(JSONArray):List",
            )
        val tagField = tabInfoClass.fieldOrNull("tag")
            ?: throw IllegalStateException("missing anchor field: $TAB_INFO_CLASS#tag")
        check(!Modifier.isStatic(tagField.modifiers) && tagField.type == String::class.java) {
            "unexpected tag field: ${tagField.type.name}"
        }

        safeAfter(fromJson, label = "$tag#TabInfo.fromJSON") { param ->
            val list = param.result as? List<*> ?: return@safeAfter
            @Suppress("UNCHECKED_CAST")
            val items = list as List<Any?>
            val config = readConfig()
            val filtered = MarketTabFilterPolicy.filter(items, config) { item ->
                item?.let { runCatching { tagField.get(it) as? String }.getOrNull() }
            }
            val visible = filtered ?: items
            if (filtered != null) param.setResultValue(filtered)
            latestVisibleTabCount.set(visible.size)
            updateKnownContainers(config, visible.size)
        }

        installTabContainerHook(loader)
        HookPrefs.registerForKeys(CONFIG_KEYS) { onTabConfigChanged() }
    }

    private fun readConfig(): MarketTabFilterConfig = MarketTabFilterConfig(
        enabled = HookPrefs.getBoolean(MarketKeys.FILTER_TAB_ENABLE, false),
        ignoreRestrict = HookPrefs.getBoolean(MarketKeys.FILTER_TAB_IGNORE_RESTRICT, false),
        showHome = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_HOME, false),
        showGame = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_GAME, false),
        showRank = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_RANK, false),
        showAgent = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_AGENT, false),
        showAppAssemble = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_APP_ASSEMBLE, false),
        showMiniGame = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_MINI_GAME, false),
        showMine = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_MINE, false),
        showOthers = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_OTHERS, false),
    )

    private fun onTabConfigChanged() {
        updateKnownContainers(readConfig())
    }

    private fun updateKnownContainers(config: MarketTabFilterConfig, forcedCount: Int? = null) {
        val bindings = synchronized(knownContainers) {
            knownContainers.entries.map { it.key to it.value }
        }
        bindings.forEach { (container, binding) ->
            applyContainerVisibility(container, binding, config, forcedCount)
        }
    }

    private fun applyContainerVisibility(
        container: View,
        binding: ContainerBinding,
        config: MarketTabFilterConfig,
        forcedCount: Int? = null,
    ) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyContainerVisibilityOnMain(container, binding, config, forcedCount)
        } else {
            mainHandler.post {
                applyContainerVisibilityOnMain(container, binding, config, forcedCount)
            }
        }
    }

    private fun applyContainerVisibilityOnMain(
        container: View,
        binding: ContainerBinding,
        config: MarketTabFilterConfig,
        forcedCount: Int?,
    ) {
        val visibleCount = forcedCount ?: readVisibleTabCount(binding)
        val hiddenByHook = synchronized(hiddenContainerVisibility) {
            hiddenContainerVisibility.containsKey(container)
        }
        when (MarketTabFilterPolicy.containerAction(config, visibleCount, hiddenByHook)) {
            MarketTabFilterAction.HIDE -> {
                synchronized(hiddenContainerVisibility) {
                    if (!hiddenContainerVisibility.containsKey(container)) {
                        hiddenContainerVisibility[container] = container.visibility
                    }
                }
                if (container.visibility != View.GONE) container.visibility = View.GONE
            }
            MarketTabFilterAction.RESTORE -> {
                val original = synchronized(hiddenContainerVisibility) {
                    hiddenContainerVisibility.remove(container)
                }
                if (original != null && container.visibility != original) {
                    container.visibility = original
                }
            }
            MarketTabFilterAction.NONE -> Unit
        }
    }

    private fun readVisibleTabCount(binding: ContainerBinding): Int {
        val fallback = latestVisibleTabCount.get()
        val wrapper = binding.wrapper.get() ?: return fallback
        val method = binding.getTabCount ?: return fallback
        return runCatching { method.invoke(wrapper) as? Int }.getOrNull() ?: fallback
    }

    private fun installTabContainerHook(loader: ClassLoader?) {
        runCatching {
            val wrapper = findClassOrNull(WRAPPER_CLASS, loader) ?: return@runCatching
            val setTabContainer = wrapper.methodsNamed("setTabContainer")
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.parameterTypes.isEmpty() &&
                        method.returnType == Void.TYPE &&
                        !Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers) &&
                        !method.isBridge && !method.isSynthetic
                }
                .singleOrNull() ?: return@runCatching
            val activityField = wrapper.fieldOrNull("mActivity")
                ?.takeIf { !Modifier.isStatic(it.modifiers) && Activity::class.java.isAssignableFrom(it.type) }
                ?: return@runCatching
            val getTabCount = wrapper.methodsNamed("getTabCount")
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.parameterTypes.isEmpty() &&
                        method.returnType == Int::class.javaPrimitiveType &&
                        !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
                }
                .singleOrNull()
            var containerId = 0
            safeAfter(setTabContainer, label = "$tag#setTabContainer") { param ->
                val self = param.thisObject ?: return@safeAfter
                val activity = runCatching { activityField.get(self) as? Activity }.getOrNull()
                    ?: return@safeAfter
                if (containerId == 0) {
                    containerId = activity.resources.getIdentifier(
                        "tab_container_layout",
                        "id",
                        MarketKeys.TARGET_PACKAGE,
                    )
                }
                if (containerId == 0) return@safeAfter
                val container = activity.findViewById<View>(containerId) ?: return@safeAfter
                val binding = ContainerBinding(WeakReference(self), getTabCount)
                synchronized(knownContainers) { knownContainers[container] = binding }
                val config = readConfig()
                applyContainerVisibility(container, binding, config)
            }
        }.onFailure {
            HookHelper.log("$tag: optional setTabContainer hook failed", it)
        }
    }

    private companion object {
        const val TAB_INFO_CLASS = "com.xiaomi.market.model.TabInfo"
        const val WRAPPER_CLASS = "com.xiaomi.market.ui.DoubleTabProxyActivityWrapper"

        val CONFIG_KEYS: Set<String> = setOf(
            MarketKeys.FILTER_TAB_ENABLE,
            MarketKeys.FILTER_TAB_IGNORE_RESTRICT,
            MarketKeys.HIDE_TAB_HOME,
            MarketKeys.HIDE_TAB_GAME,
            MarketKeys.HIDE_TAB_RANK,
            MarketKeys.HIDE_TAB_AGENT,
            MarketKeys.HIDE_TAB_APP_ASSEMBLE,
            MarketKeys.HIDE_TAB_MINI_GAME,
            MarketKeys.HIDE_TAB_MINE,
            MarketKeys.HIDE_TAB_OTHERS,
        )
    }
}
