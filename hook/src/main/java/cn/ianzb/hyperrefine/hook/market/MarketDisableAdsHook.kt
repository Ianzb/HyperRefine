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
import android.os.Bundle
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.passkey.UnsafeField
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import org.json.JSONObject

class MarketDisableAdsHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_ADS

    override fun init() {
        val loader = target.classLoader
        val booleanType = Boolean::class.javaPrimitiveType!!

        val appDetail = MarketReflection.requireClass(
            "com.xiaomi.market.common.network.retrofit.response.bean.AppDetailV3",
            loader,
        )
        val appDetailHooks = MarketAdPolicy.APP_DETAIL_OVERRIDES.map { (methodName, expected) ->
            val method = MarketReflection.requireMethod(
                appDetail,
                methodName,
                booleanType,
                emptyList(),
                static = false,
            )
            method to expected
        }

        val splashManager = MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.SplashManager",
            loader,
        )
        val needShowSplash = MarketReflection.requireMethod(
            splashManager,
            "needShowSplash",
            booleanType,
            listOf(Activity::class.java),
            static = false,
        )
        val tryAdSplash = MarketReflection.requireMethod(
            splashManager,
            "tryAdSplash",
            Void.TYPE,
            listOf(Activity::class.java, String::class.java),
            static = false,
        )

        val detailSplash = MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.DetailSplashAdManager",
            loader,
        )
        val envClass = MarketReflection.requireClass(
            "com.xiaomi.market.ui.splash.DetailSplashAdManager\$Env",
            loader,
        )
        val baseActivityClass = MarketReflection.requireClass(
            "com.xiaomi.market.ui.BaseActivity",
            loader,
        )
        check(Activity::class.java.isAssignableFrom(baseActivityClass)) {
            "unexpected BaseActivity class: ${baseActivityClass.name}"
        }
        val canRequestSplashAd = MarketReflection.requireMethod(
            detailSplash,
            "canRequestSplashAd",
            booleanType,
            listOf(envClass),
            static = true,
        )
        val isRequesting = MarketReflection.requireMethod(
            detailSplash,
            "isRequesting",
            booleanType,
            emptyList(),
            static = true,
        )
        val tryToRequestSplashAd = MarketReflection.requireMethod(
            detailSplash,
            "tryToRequestSplashAd",
            Void.TYPE,
            listOf(baseActivityClass, Runnable::class.java, Runnable::class.java),
            static = true,
        )

        appDetailHooks.forEach { (method, expected) ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (param.args.isNotEmpty()) return@hookBefore
                    param.setResultValue(expected)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: AppDetailV3 ad method failed", t)
                }
            }
        }

        HookHelper.hookBefore(needShowSplash) { param ->
            try {
                if (param.args.size != 1 || !Activity::class.java.isInstance(param.args[0])) {
                    return@hookBefore
                }
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: splash decision hook failed", t)
            }
        }

        HookHelper.hookBefore(tryAdSplash) { param ->
            try {
                if (param.args.size != 2 || !Activity::class.java.isInstance(param.args[0]) ||
                    param.args[1] !is String
                ) {
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: ad splash hook failed", t)
            }
        }

        HookHelper.hookBefore(canRequestSplashAd) { param ->
            try {
                if (param.args.size != 1 || !envClass.isInstance(param.args[0])) return@hookBefore
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: splash request gate hook failed", t)
            }
        }

        HookHelper.hookBefore(isRequesting) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: splash requesting hook failed", t)
            }
        }

        HookHelper.hookBefore(tryToRequestSplashAd) { param ->
            try {
                if (param.args.size != 3 || !baseActivityClass.isInstance(param.args[0])) {
                    return@hookBefore
                }
                val firstCallback = param.args[1]
                val secondCallback = param.args[2]
                if ((firstCallback != null && firstCallback !is Runnable) ||
                    (secondCallback != null && secondCallback !is Runnable)
                ) {
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: detail splash request hook failed", t)
            }
        }

        hookOptionalAdGroups()
    }

    private val classLoader: ClassLoader? get() = target.classLoader

    private fun optional(name: String, block: () -> Unit) {
        runCatching(block).onFailure {
            HookHelper.log("$tag: optional ad hook group failed: $name", it)
        }
    }

    private fun hookOptionalAdGroups() {
        optional("ui_utils") { hookUiUtils() }
        optional("experiment_manager") { hookExperimentManager() }
        optional("search_page_utils") { hookSearchPageUtils() }
        optional("search_suggestions") { hookSearchSuggestions() }
        optional("search_result") { hookSearchResult() }
        optional("search_guide") { hookSearchGuide() }
        optional("orchard") { hookOrchard() }
        optional("update_list") { hookUpdateList() }
        optional("download_list") { hookDownloadList() }
        optional("mine_update") { hookMineUpdate() }
        optional("entrance") { hookEntranceManager() }
        optional("tab_widgets") { hookTabWidgets() }
        optional("market_tab_activity") { hookMarketTabActivity() }
        optional("float_web") { hookFloatWebActivity() }
        optional("quick_second") { hookQuickSecond() }
        optional("pager_tabs") { hookPagerTabsInfo() }
        optional("base_detail") { hookBaseDetailActivity() }
        optional("app_detail_extra") { hookAppDetailExtra() }
        optional("bottom_mini_source") { hookBottomMiniSourceFile() }
        optional("detail_card") { hookAppDetailCardActivity() }
    }

    private fun hookUiUtils() {
        val uiUtils = findClassOrNull("com.xiaomi.market.util.UIUtils", classLoader) ?: return
        val booleanType = Boolean::class.javaPrimitiveType!!
        val setDark = uiUtils.methodsNamed("setStatusBarDarkMode").firstOrNull { method ->
            Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.contentEquals(arrayOf(Activity::class.java, booleanType))
        } ?: return
        uiUtils.methodsNamed("setStatusBarDarkModeV2").forEach { method ->
            safeBefore(method, label = "$tag#setStatusBarDarkModeV2") { param ->
                val activity = param.args.getOrNull(0) as? Activity ?: return@safeBefore
                val dark = param.args.getOrNull(1) as? Boolean ?: return@safeBefore
                setDark.invoke(null, activity, dark)
                param.setResultValue(null)
            }
        }
    }

    private fun hookExperimentManager() {
        val companion = findClassOrNull(EXPERIMENT_COMPANION, classLoader) ?: return
        companion.methodsNamed("isEnableScheduleRiskNotification").forEach { method ->
            safeBefore(method, label = "$tag#isEnableScheduleRiskNotification") { param ->
                param.setResultValue(false)
            }
        }
        companion.methodsNamed("getMineAdRecommendGroup").forEach { method ->
            safeBefore(method, label = "$tag#getMineAdRecommendGroup") { param ->
                param.setResultValue(0)
            }
        }
        companion.methodsNamed("isEnableQuickSecond").forEach { method ->
            safeBefore(method, label = "$tag#isEnableQuickSecond") { param ->
                param.setResultValue(false)
            }
        }
    }

    private fun hookSearchPageUtils() {
        val utils = findClassOrNull("com.xiaomi.market.ui.search_v2.SearchPageUtils", classLoader) ?: return
        val normalStyle = enumConstant("com.xiaomi.market.ui.search_v2.SearchPageStyle", "NORMAL_SEARCH_STYLE")
        utils.methodsNamed("getSearchActivityInstanceStyle").forEach { method ->
            safeBefore(method, label = "$tag#getSearchActivityInstanceStyle") { param ->
                if (normalStyle != null) param.setResultValue(normalStyle)
            }
        }
        listOf("isUseAiConversation", "isUseSearchPageV2", "isUseSearchPageV3").forEach { name ->
            utils.methodsNamed(name).filter { it.parameterTypes.isEmpty() }.forEach { method ->
                safeBefore(method, label = "$tag#$name") { param -> param.setResultValue(false) }
            }
        }
    }

    private fun hookSearchSuggestions() {
        val fragment = findClassOrNull("com.xiaomi.market.business_ui.search.NativeSearchSugFragment", classLoader)
            ?: return
        fragment.methodsNamed("getRequestParams").forEach { method ->
            safeAfter(method, label = "$tag#NativeSearchSugFragment.getRequestParams") { param ->
                @Suppress("UNCHECKED_CAST")
                val original = param.result as? Map<Any?, Any?> ?: return@safeAfter
                val copy = LinkedHashMap<Any?, Any?>(original)
                copy["adFlag"] = 0
                param.setResultValue(copy)
            }
        }
    }

    private fun hookSearchResult() {
        val listApp = findClassOrNull(
            "com.xiaomi.market.common.component.componentbeans.ListAppComponent",
            classLoader,
        )
        val downloadLow = findClassOrNull(
            "com.xiaomi.market.common.component.componentbeans.AladdinDownloadBottomLowComponent",
            classLoader,
        )
        val recommend = findClassOrNull(
            "com.xiaomi.market.common.component.componentbeans.RecommendCollectionComponent",
            classLoader,
        )
        if (listApp == null && downloadLow == null && recommend == null) return
        val fragment = findClassOrNull("com.xiaomi.market.business_ui.search.NativeSearchResultFragment", classLoader)
            ?: return
        fragment.methodsNamed("parseResponseData").forEach { method ->
            safeAfter(method, label = "$tag#NativeSearchResultFragment.parseResponseData") { param ->
                val list = (param.result as? List<*>)?.toMutableList() ?: return@safeAfter
                list.retainAll { item ->
                    listApp?.isInstance(item) == true ||
                        downloadLow?.isInstance(item) == true ||
                        recommend?.isInstance(item) == true
                }
                param.setResultValue(list)
            }
        }
    }

    private fun hookSearchGuide() {
        val fragment = findClassOrNull("com.xiaomi.market.business_ui.search.NativeSearchGuideFragment", classLoader)
            ?: return
        val historyClass = findClassOrNull(
            "com.xiaomi.market.common.component.componentbeans.SearchHistoryComponent",
            classLoader,
        )
        val parseResponseData = fragment.superclass?.methodsNamed("parseResponseData")
            ?.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    List::class.java.isAssignableFrom(method.returnType) &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[0] == JSONObject::class.java &&
                    method.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                    !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
            }
            ?.singleOrNull()
        if (parseResponseData != null && historyClass != null) {
            safeAfter(parseResponseData, label = "$tag#NativeSearchGuideFragment.parseResponseData") { param ->
                if (!fragment.isInstance(param.thisObject)) return@safeAfter
                val list = (param.result as? List<*>)?.toMutableList() ?: return@safeAfter
                list.retainAll { historyClass.isInstance(it) }
                param.setResultValue(list)
            }
        }
        fragment.methodsNamed("isLoadMoreEndGone").forEach { method ->
            safeBefore(method, label = "$tag#isLoadMoreEndGone") { param -> param.setResultValue(true) }
        }
    }

    private fun hookOrchard() {
        val settings = findClassOrNull("com.xiaomi.market.util.SettingsUtils", classLoader)
        val isOrchardEnabled = settings?.methodsNamed("isOrchardEnabled")?.firstOrNull()
        if (isOrchardEnabled != null) {
            safeBefore(isOrchardEnabled, label = "$tag#SettingsUtils.isOrchardEnabled") { param ->
                param.setResultValue(false)
            }
            return
        }
        val upgrade = findClassOrNull("com.xiaomi.market.util.UpgradeGuideConfigManager", classLoader) ?: return
        upgrade.methodsNamed("isOrchardExperiment").forEach { method ->
            safeBefore(method, label = "$tag#isOrchardExperiment") { param -> param.setResultValue(false) }
        }
    }

    private fun hookUpdateList() {
        val adapter = findClassOrNull("com.xiaomi.market.ui.UpdateListRvAdapter", classLoader) ?: return
        val forceExpanded = adapter.fieldOrNull("forceExpanded")
        val foldButtonVisible = adapter.fieldOrNull("foldButtonVisible")
        val pageCollapseState = adapter.fieldOrNull("pageCollapseState")
        val expand = enumConstant("com.xiaomi.market.ui.UpdateListRvAdapter\$PageCollapseState", "Expand")
        adapter.declaredConstructors.filterNot { it.isSynthetic }.forEach { constructor ->
            safeAfter(constructor, label = "$tag#UpdateListRvAdapter<init>") { param ->
                val self = param.thisObject ?: return@safeAfter
                setFieldValue(forceExpanded, self, true)
                setFieldValue(foldButtonVisible, self, false)
                if (expand != null) setFieldValue(pageCollapseState, self, expand)
            }
        }
        adapter.methodsNamed("generateRecommendGroupItems").forEach { method ->
            safeBefore(method, label = "$tag#generateRecommendGroupItems") { param -> param.setResultValue(null) }
        }
    }

    private fun hookDownloadList() {
        val fragment = findClassOrNull("com.xiaomi.market.ui.DownloadListFragment", classLoader) ?: return
        fragment.methodsNamed("parseRecommendGroupResult").forEach { method ->
            safeBefore(method, label = "$tag#parseRecommendGroupResult") { param -> param.setResultValue(null) }
        }
    }

    private fun hookMineUpdate() {
        val view = findClassOrNull("com.xiaomi.market.business_ui.main.mine.view.MineUpdateView", classLoader) ?: return
        val updateLayout = view.fieldOrNull("updateLayout")
        val apply = view.methodsNamed("applyEmptyViewOrchardState")
            .firstOrNull { it.parameterTypes.size == 1 && isBooleanType(it.parameterTypes[0]) } ?: return
        var resId = 0
        safeAfter(apply, label = "$tag#MineUpdateView.applyEmptyViewOrchardState") { param ->
            val self = param.thisObject ?: return@safeAfter
            val layout = updateLayout?.get(self) as? View ?: return@safeAfter
            if (resId == 0) {
                resId = layout.context.resources.getIdentifier("mine_update_bg", "drawable", MarketKeys.TARGET_PACKAGE)
            }
            if (resId != 0) layout.setBackgroundResource(resId)
        }
    }

    private fun hookEntranceManager() {
        val clazz = findClassOrNull("com.xiaomi.market.util.EntranceManager", classLoader) ?: return
        clazz.methodsNamed("getEntranceConfig").forEach { method ->
            safeBefore(method, label = "$tag#EntranceManager.getEntranceConfig") { param -> param.setResultValue(null) }
        }
    }

    private fun hookTabWidgets() {
        val tabView = findClassOrNull("com.xiaomi.market.widget.TabView", classLoader)
        if (tabView != null) {
            listOf("setNumber", "showNewMessageTag").forEach { name ->
                tabView.methodsNamed(name).forEach { method ->
                    safeBefore(method, label = "$tag#TabView.$name") { param -> param.setResultValue(null) }
                }
            }
        }
        val controller = findClassOrNull("com.xiaomi.market.widget.Miux4TabController", classLoader)
        if (controller != null) {
            controller.methodsNamed("setNumber").forEach { method ->
                safeBefore(method, label = "$tag#Miux4TabController.setNumber") { param -> param.setResultValue(null) }
            }
            controller.methodsNamed("showDot").forEach { method ->
                safeBefore(method, label = "$tag#Miux4TabController.showDot") { param ->
                    if (param.args.isNotEmpty()) param.setArg(0, false)
                }
            }
        }
    }

    private fun hookMarketTabActivity() {
        val activity = findClassOrNull("com.xiaomi.market.business_ui.main.MarketTabActivity", classLoader) ?: return
        listOf("tryShowRecommend", "tryShowRecallReCommend", "fetchSearchHotList").forEach { name ->
            activity.methodsNamed(name).forEach { method ->
                safeBefore(method, label = "$tag#MarketTabActivity.$name") { param -> param.setResultValue(null) }
            }
        }
    }

    private fun hookFloatWebActivity() {
        val clazz = findClassOrNull("com.xiaomi.market.ui.FloatWebActivity", classLoader) ?: return
        val onCreate = clazz.superclass?.methodsNamed("onCreate")
            ?.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == Bundle::class.java &&
                    !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
            }
            ?.singleOrNull()
            ?: return
        safeAfter(onCreate, label = "$tag#FloatWebActivity.onCreate") { param ->
            if (clazz.isInstance(param.thisObject)) {
                (param.thisObject as? Activity)?.finish()
            }
        }
    }

    private fun hookQuickSecond() {
        val helper = findClassOrNull("com.xiaomi.market.common.component.quick_item.QuickSecondHelper", classLoader)
            ?: return
        helper.methodsNamed("shouldHideSecond").forEach { method ->
            safeBefore(method, label = "$tag#QuickSecondHelper.shouldHideSecond") { param ->
                param.setResultValue(true)
            }
        }
    }

    private fun hookPagerTabsInfo() {
        val clazz = findClassOrNull("com.xiaomi.market.ui.PagerTabsInfo", classLoader) ?: return
        val urlsField = clazz.fieldOrNull("urls")
        val titlesField = clazz.fieldOrNull("titles")
        val tagsField = clazz.fieldOrNull("tags")
        val abNormalsField = clazz.fieldOrNull("abNormals")
        if (urlsField != null && titlesField != null && tagsField != null && abNormalsField != null) {
            clazz.declaredConstructors
                .filter { it.parameterTypes.size == 0 || it.parameterTypes.size == 1 }
                .forEach { constructor ->
                    safeAfter(constructor, label = "$tag#PagerTabsInfo<init>") { param ->
                        filterTabs(param.thisObject, urlsField, titlesField, tagsField, abNormalsField)
                    }
                }
            listOf("fromJSON", "fromTabInfo", "fromNativeTabs").forEach { name ->
                clazz.methodsNamed(name).forEach { method ->
                    safeAfter(method, label = "$tag#PagerTabsInfo.$name") { param ->
                        filterTabs(param.result, urlsField, titlesField, tagsField, abNormalsField)
                    }
                }
            }
        }
        clazz.methodsNamed("setAbNormals").forEach { method ->
            safeBefore(method, label = "$tag#PagerTabsInfo.setAbNormals") { param -> param.setResultValue(null) }
        }
    }

    private fun filterTabs(
        info: Any?,
        urlsField: Field,
        titlesField: Field,
        tagsField: Field,
        abNormalsField: Field,
    ) {
        if (info == null) return
        val urls = (runCatching { urlsField.get(info) }.getOrNull() as? List<*>)?.toMutableList() ?: return
        val titles = (runCatching { titlesField.get(info) }.getOrNull() as? List<*>)?.toMutableList() ?: return
        val tags = (runCatching { tagsField.get(info) }.getOrNull() as? List<*>)?.toMutableList() ?: return
        val abNormals = (runCatching { abNormalsField.get(info) }.getOrNull() as? List<*>)?.toMutableList() ?: return
        if (urls.isNotEmpty() && urls.size == titles.size && urls.size == tags.size) {
            val removeIndex = mutableSetOf<Int>()
            urls.forEachIndexed { index, url ->
                if ((url as? String)?.startsWith("http") == true) removeIndex.add(index)
            }
            tags.forEachIndexed { index, tag ->
                if ((tag as? String)?.startsWith("native_app_assemble_home") == true) removeIndex.add(index)
            }
            removeIndex.sortedDescending().forEach { index ->
                if (index in urls.indices) urls.removeAt(index)
                if (index in titles.indices) titles.removeAt(index)
                if (index in tags.indices) tags.removeAt(index)
                if (index in abNormals.indices) abNormals.removeAt(index)
            }
        }
        for (i in abNormals.indices) abNormals[i] = false
        setFieldValue(urlsField, info, urls)
        setFieldValue(titlesField, info, titles)
        setFieldValue(tagsField, info, tags)
        setFieldValue(abNormalsField, info, abNormals)
    }

    private fun hookBaseDetailActivity() {
        val detailTypeClass = findClassOrNull("com.xiaomi.market.business_ui.detail.DetailType", classLoader) ?: return
        val v3 = enumConstant(detailTypeClass, "V3") ?: return
        val v4 = enumConstant(detailTypeClass, "V4") ?: return
        val activity = findClassOrNull("com.xiaomi.market.ui.detail.BaseDetailActivity", classLoader) ?: return
        val detailType = activity.fieldOrNull("detailType") ?: return
        val initParams = activity.methodsNamed("initParams")
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Bundle::class.java &&
                    method.parameterTypes.isEmpty() &&
                    !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
            }
            .singleOrNull()
            ?: return
        safeAfter(initParams, label = "$tag#BaseDetailActivity.initParams") { param ->
            val self = param.thisObject ?: return@safeAfter
            if (detailType.get(self) == v3) {
                setFieldValue(detailType, self, v4)
            }
        }
    }

    private fun hookAppDetailExtra() {
        val appDetail = findClassOrNull(
            "com.xiaomi.market.common.network.retrofit.response.bean.AppDetailV3",
            classLoader,
        ) ?: return
        val showOpenScreenAd = appDetail.fieldOrNull("showOpenScreenAd")
        val showAssemble = appDetail.fieldOrNull("showAssemble")
        if (showOpenScreenAd != null || showAssemble != null) {
            val constructor = appDetail.declaredConstructors
                .filter { it.parameterTypes.isNotEmpty() && !it.isSynthetic }
                .minByOrNull { it.parameterTypes.size }
            if (constructor != null) {
                safeAfter(constructor, label = "$tag#AppDetailV3<init>") { param ->
                    val self = param.thisObject ?: return@safeAfter
                    setFieldValue(showOpenScreenAd, self, false)
                    setFieldValue(showAssemble, self, false)
                }
            }
        }
        appDetail.methodsNamed("getLayoutType").forEach { method ->
            safeAfter(method, label = "$tag#AppDetailV3.getLayoutType") { param ->
                if (param.result == "bottomMultiButton") {
                    param.setResultValue("bottomSingleButton")
                }
            }
        }
    }

    private fun hookBottomMiniSourceFile() {
        val fragment = findClassOrNull(
            "com.xiaomi.market.business_ui.directmail.BottomMiniSourceFileFragment",
            classLoader,
        ) ?: return
        fragment.methodsNamed("needShowAdList").forEach { method ->
            safeBefore(method, label = "$tag#needShowAdList") { param -> param.setResultValue(false) }
        }
        fragment.methodsNamed("ensureRiskLayout").forEach { method ->
            safeBefore(method, label = "$tag#ensureRiskLayout") { param -> param.setResultValue(null) }
        }
    }

    private fun hookAppDetailCardActivity() {
        val bottomWithSourceFile = enumConstant("com.xiaomi.market.business_ui.detail.DetailType", "BOTTOM_WITH_SOURCE_FILE")
            ?: return
        val onlySourceFile = enumConstant("com.xiaomi.market.business_ui.detail.DetailType", "ONLY_SOURCE_FILE_DOWNLOAD")
            ?: return
        val clazz = findClassOrNull("com.xiaomi.market.ui.detail.AppDetailCardActivity", classLoader) ?: return
        clazz.methodsNamed("showDetailFragment").forEach { method ->
            safeBefore(method, label = "$tag#AppDetailCardActivity.showDetailFragment") { param ->
                if (param.args.isNotEmpty() && param.args[0] == bottomWithSourceFile) {
                    param.setArg(0, onlySourceFile)
                }
            }
        }
    }

    private fun enumConstant(className: String, constant: String): Any? =
        findClassOrNull(className, classLoader)?.let { enumConstant(it, constant) }

    private fun enumConstant(clazz: Class<*>, constant: String): Any? {
        val valueOf = clazz.methodOrNull("valueOf", String::class.java) ?: return null
        return runCatching { valueOf.invoke(null, constant) }.getOrNull()
    }

    private fun isBooleanType(type: Class<*>): Boolean =
        type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java

    private fun setFieldValue(field: Field?, target: Any, value: Any?): Boolean {
        if (field == null || !field.declaringClass.isInstance(target)) return false
        if (runCatching { field.set(target, value); true }.getOrDefault(false)) return true
        return when {
            field.type == Boolean::class.javaPrimitiveType && value is Boolean ->
                UnsafeField.setBoolean(field, target, value)
            field.type == Int::class.javaPrimitiveType && value is Int ->
                UnsafeField.setInt(field, target, value)
            else -> UnsafeField.setObject(field, target, value)
        }
    }

    private companion object {
        const val EXPERIMENT_COMPANION =
            "com.xiaomi.market.common.analytics.onetrack.ExperimentManager\$Companion"
    }
}
