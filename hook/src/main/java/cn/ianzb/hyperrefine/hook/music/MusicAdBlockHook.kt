/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package cn.ianzb.hyperrefine.hook.music

import android.os.SystemClock
import android.view.View
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 加载更多预加载的纯判定与回滚策略，不依赖 Android / 宿主类。
 */
internal object MusicLoadMorePolicy {
    data class RollbackPlan(
        val restoreOriginalLoading: Boolean,
        val restoreFooterStatus: Boolean,
        val clearPreloadedMarker: Boolean,
    )

    /** 调度前检查：锚点齐全、Fragment 存活且宿主处于可开始加载的状态。 */
    fun canStartPreload(
        anchorsReady: Boolean,
        homeFragmentAvailable: Boolean,
        noMore: Boolean?,
        loading: Boolean?,
    ): Boolean = anchorsReady && homeFragmentAvailable && noMore == false && loading == false

    /** 已投递任务执行前复查，额外确认 Footer 仍附着且宿主状态未变化。 */
    fun canExecutePostedPreload(
        anchorsReady: Boolean,
        homeFragmentAvailable: Boolean,
        footerAttached: Boolean,
        noMore: Boolean?,
        loading: Boolean?,
    ): Boolean = footerAttached &&
        canStartPreload(anchorsReady, homeFragmentAvailable, noMore, loading)

    /** 失败时按已写入的状态生成回滚动作，并始终释放预加载占位标记。 */
    fun rollbackPlan(loadingWritten: Boolean, footerStatusWritten: Boolean): RollbackPlan =
        RollbackPlan(
            restoreOriginalLoading = loadingWritten,
            restoreFooterStatus = footerStatusWritten,
            clearPreloadedMarker = true,
        )
}

class MusicAdBlockHook : BaseHook() {
    override val key: String get() = MusicKeys.AD_BLOCKER

    private val footerHomeFragment: MutableMap<View, WeakReference<Any>> =
        Collections.synchronizedMap(WeakHashMap())
    private val footerPreloaded: MutableMap<View, Boolean> =
        Collections.synchronizedMap(WeakHashMap())
    private val lastFixUptime: MutableMap<View, Long> =
        Collections.synchronizedMap(WeakHashMap())
    private var mounted = 0

    private class LoadMoreAnchors(
        val noMoreField: Field,
        val loadingField: Field,
        val getViewModel: Method,
        val viewModelClass: Class<*>,
        val loadMore: Method,
        val setStatus: Method,
        val statusLoadMore: Any,
        val statusLoading: Any,
    )

    override fun init() {
        mounted = 0
        optional("home") { handleHomePage() }
        optional("player") { handlePlayerPage() }
        optional("search") { handleSearch() }
        optional("popup") { handlePopup() }
        optional("vip") { handleVIPCard() }
        optional("common") { handleCommon() }
        check(mounted > 0) { "missing music ad anchors" }
    }

    private fun findClazz(name: String): Class<*>? = findClassOrNull(name, target.classLoader)

    private fun optional(label: String, block: () -> Unit) {
        runCatching(block).onFailure {
            HookHelper.log("$tag: optional ad group failed: $label", it)
        }
    }

    private fun installBefore(
        clazz: Class<*>?,
        methodName: String,
        predicate: (Method) -> Boolean = { true },
        callback: (HookParam) -> Unit,
    ) {
        if (clazz == null) return
        clazz.methodsNamed(methodName).filter(predicate).forEach { method ->
            safeBefore(method, label = "$tag#${clazz.simpleName}.$methodName") { param -> callback(param) }
            mounted++
        }
    }

    private fun installAfter(
        clazz: Class<*>?,
        methodName: String,
        predicate: (Method) -> Boolean = { true },
        callback: (HookParam) -> Unit,
    ) {
        if (clazz == null) return
        clazz.methodsNamed(methodName).filter(predicate).forEach { method ->
            safeAfter(method, label = "$tag#${clazz.simpleName}.$methodName") { param -> callback(param) }
            mounted++
        }
    }

    private fun installResult(
        clazz: Class<*>?,
        methodName: String,
        value: Any?,
        predicate: (Method) -> Boolean = { true },
    ) {
        installBefore(clazz, methodName, predicate) { param -> param.setResultValue(value) }
    }

    private fun readObject(field: Field?, target: Any): Any? =
        field?.let { f -> runCatching { f.get(target) }.getOrNull() }

    private fun readInt(field: Field?, target: Any): Int? =
        (readObject(field, target) as? Number)?.toInt()

    private fun handleCommon() {
        optional("AppConfig") {
            val clazz = findClazz("com.tencent.config.AppConfig") ?: return@optional
            installResult(clazz, "isNeedAd", false)
        }
        optional("ConciseModeManager") {
            val clazz = findClazz("com.tencent.qqmusiclite.util.ConciseModeManager") ?: return@optional
            installResult(clazz, "isEnabled", true)
        }
    }

    private fun handleHomePage() {
        optional("HomeVipEntryRepo") {
            val clazz = findClazz("com.tencent.qqmusiclite.business.main.vipentry.data.HomeVipEntryRepo")
                ?: return@optional
            installResult(clazz, "requestHomeVipEntryInfo", null)
        }
        optional("MinibarBubbleManager") {
            val clazz = findClazz("com.tencent.qqmusiclite.ui.minibar.MinibarBubbleManager")
                ?: return@optional
            installResult(clazz, "tryShowBubble", null)
        }
        optional("HomeAdapter") {
            val clazz = findClazz("com.tencent.qqmusiclite.fragment.home.adapter.HomeAdapter")
                ?: return@optional
            val shelfClass = findClazz("com.tencent.qqmusiclite.model.shelfcard.Shelf")
            val shelfIdField = shelfClass?.fieldOrNull("id")
            val shelfIdBlacklist = setOf(10001, 10002)
            val booleanType = Boolean::class.javaPrimitiveType!!
            installBefore(
                clazz,
                "update",
                predicate = { method ->
                    method.parameterTypes.size == 3 &&
                        List::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                        method.parameterTypes[1] == booleanType &&
                        method.parameterTypes[2] == booleanType
                },
            ) { param ->
                val list = param.args.getOrNull(0) as? List<*>
                if (list != null) {
                    val filtered = list.filterNot { item ->
                        item != null &&
                            shelfClass?.isInstance(item) == true &&
                            readInt(shelfIdField, item)?.let { it in shelfIdBlacklist } == true
                    }
                    param.setArg(0, filtered)
                }
            }
            installBefore(clazz, "refreshAd") { param ->
                if (param.args.isNotEmpty()) param.setArg(0, null)
            }
        }
        optional("HomeFragment") {
            val clazz = findClazz("com.tencent.qqmusiclite.fragment.home.HomeFragment") ?: return@optional
            val footerField = clazz.fieldOrNull("mFooterView")
                ?.takeIf { !Modifier.isStatic(it.modifiers) && View::class.java.isAssignableFrom(it.type) }
            if (footerField == null) return@optional
            installAfter(clazz, "onCreateView") { param ->
                val self = param.thisObject ?: return@installAfter
                val footer = readObject(footerField, self) as? View ?: return@installAfter
                footerHomeFragment[footer] = WeakReference(self)
            }
        }
        optional("LoadMoreFooterView") { hookLoadMoreFooterView() }
        optional("RefreshableRecyclerViewNew") { hookRefreshableRecyclerView() }
    }

    private fun hookLoadMoreFooterView() {
        val anchors = resolveLoadMoreAnchors() ?: run {
            HookHelper.log("$tag: LoadMoreFooterView anchors unavailable, skip")
            return
        }
        safeAfter(anchors.setStatus, label = "$tag#LoadMoreFooterView.setStatus") { param ->
            val footer = param.thisObject as? View ?: return@safeAfter
            if (param.args.getOrNull(0) != anchors.statusLoadMore) return@safeAfter
            val preloaded = synchronized(footerPreloaded) { footerPreloaded[footer] == true }
            if (preloaded) return@safeAfter

            val homeRef = footerHomeFragment[footer] ?: return@safeAfter
            val homeFragment = homeRef.get() ?: run {
                footerHomeFragment.remove(footer)
                return@safeAfter
            }
            val noMore = readObject(anchors.noMoreField, homeFragment) as? Boolean
            val loading = readObject(anchors.loadingField, homeFragment) as? Boolean
            if (!MusicLoadMorePolicy.canStartPreload(
                    anchorsReady = true,
                    homeFragmentAvailable = true,
                    noMore = noMore,
                    loading = loading,
                )
            ) return@safeAfter
            if (!reserveFooterPreload(footer)) return@safeAfter

            val posted = runCatching {
                footer.post { executePreload(footer, homeRef, anchors) }
            }.getOrDefault(false)
            if (!posted) {
                clearFooterPreload(footer)
                HookHelper.log("$tag: LoadMoreFooterView post failed")
            }
        }
        mounted++
    }

    private fun resolveLoadMoreAnchors(): LoadMoreAnchors? {
        val clazz = findClazz(LOAD_MORE_FOOTER_VIEW_CLASS) ?: return null
        val homeFragmentClass = findClazz(HOME_FRAGMENT_CLASS) ?: return null
        val noMoreField = homeFragmentClass.fieldOrNull("noMoreRecommend")
            ?.takeIf { !Modifier.isStatic(it.modifiers) && isBooleanType(it.type) }
            ?: return null
        val loadingField = homeFragmentClass.fieldOrNull("isLoadingMore")
            ?.takeIf {
                !Modifier.isStatic(it.modifiers) && !Modifier.isFinal(it.modifiers) && isBooleanType(it.type)
            }
            ?: return null
        val getViewModel = homeFragmentClass.methodsNamed("getViewModel")
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.parameterTypes.isEmpty() &&
                    method.returnType != Void.TYPE &&
                    !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
            }
            .singleOrNull()
            ?: return null
        val viewModelClass = findClazz(HOME_VIEW_MODEL_CLASS) ?: return null
        val loadMore = viewModelClass.methodsNamed("loadMore")
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.parameterTypes.isEmpty() &&
                    !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
            }
            .singleOrNull()
            ?: return null
        val statusEnum = findClazz("$LOAD_MORE_FOOTER_VIEW_CLASS\$Status") ?: return null
        val valueOf = statusEnum.methodOrNull("valueOf", String::class.java)
            ?.takeIf { Modifier.isStatic(it.modifiers) && statusEnum.isAssignableFrom(it.returnType) }
            ?: return null
        val statusLoadMore = runCatching { valueOf.invoke(null, "LOAD_MORE") }.getOrNull()
            ?.takeIf { statusEnum.isInstance(it) }
            ?: return null
        val statusLoading = runCatching { valueOf.invoke(null, "LOADING") }.getOrNull()
            ?.takeIf { statusEnum.isInstance(it) && it != statusLoadMore }
            ?: return null
        val setStatus = clazz.methodsNamed("setStatus")
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0].isAssignableFrom(statusEnum)
            }
            .singleOrNull()
            ?: return null
        return LoadMoreAnchors(
            noMoreField = noMoreField,
            loadingField = loadingField,
            getViewModel = getViewModel,
            viewModelClass = viewModelClass,
            loadMore = loadMore,
            setStatus = setStatus,
            statusLoadMore = statusLoadMore,
            statusLoading = statusLoading,
        )
    }

    private fun executePreload(footer: View, homeRef: WeakReference<Any>, anchors: LoadMoreAnchors) {
        val homeFragment = homeRef.get()
        if (homeFragment == null) {
            footerHomeFragment.remove(footer)
            clearFooterPreload(footer)
            return
        }
        val noMore = readObject(anchors.noMoreField, homeFragment) as? Boolean
        val loading = readObject(anchors.loadingField, homeFragment) as? Boolean
        if (!MusicLoadMorePolicy.canExecutePostedPreload(
                anchorsReady = true,
                homeFragmentAvailable = true,
                footerAttached = footer.isAttachedToWindow,
                noMore = noMore,
                loading = loading,
            )
        ) {
            clearFooterPreload(footer)
            return
        }
        val originalLoading = loading == true

        val viewModel = runCatching { anchors.getViewModel.invoke(homeFragment) }.getOrNull()
        if (viewModel == null || !anchors.viewModelClass.isInstance(viewModel)) {
            clearFooterPreload(footer)
            return
        }

        var loadingWritten = false
        var footerStatusWritten = false
        try {
            if (!writeBooleanField(anchors.loadingField, homeFragment, true)) {
                throw IllegalStateException("isLoadingMore write failed")
            }
            loadingWritten = true
            footerStatusWritten = true
            anchors.setStatus.invoke(footer, anchors.statusLoading)
            anchors.loadMore.invoke(viewModel)
        } catch (t: Throwable) {
            val plan = MusicLoadMorePolicy.rollbackPlan(
                loadingWritten = loadingWritten,
                footerStatusWritten = footerStatusWritten,
            )
            if (plan.restoreFooterStatus) {
                runCatching { anchors.setStatus.invoke(footer, anchors.statusLoadMore) }
                    .onFailure { HookHelper.log("$tag: restore LoadMoreFooterView status failed", it) }
            }
            if (plan.restoreOriginalLoading &&
                !writeBooleanField(anchors.loadingField, homeFragment, originalLoading)
            ) {
                HookHelper.log("$tag: restore HomeFragment isLoadingMore failed")
            }
            if (plan.clearPreloadedMarker) clearFooterPreload(footer)
            HookHelper.log("$tag: LoadMoreFooterView preload failed", t)
        }
    }

    private fun reserveFooterPreload(footer: View): Boolean = synchronized(footerPreloaded) {
        if (footerPreloaded[footer] == true) return@synchronized false
        footerPreloaded[footer] = true
        true
    }

    private fun clearFooterPreload(footer: View) {
        synchronized(footerPreloaded) { footerPreloaded.remove(footer) }
    }

    private fun isBooleanType(type: Class<*>): Boolean =
        type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java

    private fun writeBooleanField(field: Field, target: Any, value: Boolean): Boolean =
        runCatching {
            if (field.type == Boolean::class.javaPrimitiveType) {
                field.setBoolean(target, value)
            } else {
                field.set(target, value)
            }
            true
        }.getOrDefault(false)

    private fun hookRefreshableRecyclerView() {
        val clazz = findClazz("com.tencent.qqmusic.business.timeline.ui.refreshable.RefreshableRecyclerViewNew")
            ?: return
        val homeRecyclerView = findClazz("com.tencent.qqmusiclite.fragment.home.view.HomeRecyclerView")
        val statusField = clazz.fieldOrNull("mStatus")
        clazz.methodsNamed("setRefreshHeaderContainerHeight").forEach { method ->
            safeAfter(method, label = "$tag#RefreshableRecyclerViewNew.setRefreshHeaderContainerHeight") { param ->
                val self = param.thisObject ?: return@safeAfter
                val rv = self as? View ?: return@safeAfter
                val newHeight = (param.args.getOrNull(0) as? Number)?.toInt() ?: 0
                val status = readInt(statusField, self)
                if (status == 3 && homeRecyclerView?.isInstance(self) == true) {
                    val last = lastFixUptime[rv] ?: 0L
                    if (SystemClock.uptimeMillis() - last > 32 || newHeight == 0) {
                        var top: View = rv
                        var parent = top.parent
                        while (parent is View) {
                            top = parent
                            parent = top.parent
                        }
                        top.requestLayout()
                        top.invalidate()
                    }
                    lastFixUptime[rv] = SystemClock.uptimeMillis()
                }
            }
            mounted++
        }
    }

    private fun handlePlayerPage() {
        optional("PlayerSongFragment") {
            val clazz = findClazz("com.tencent.qqmusiclite.activity.player.song.PlayerSongFragment")
                ?: return@optional
            listOf(
                "refreshPlayTipsImpl",
                "buildingBlocks",
                "setProgressBarFixedEntrance",
            ).forEach { methodName ->
                installResult(clazz, methodName, null)
            }
        }
    }

    private fun handleSearch() {
        optional("SearchManager") {
            val clazz = findClazz("com.tencent.qqmusiclite.manager.search.SearchManager")
                ?: return@optional
            installResult(clazz, "preLoadHintKey", null)
            installResult(clazz, "startHintCarousel", null)
        }
        optional("SearchViewModel") {
            val clazz = findClazz("com.tencent.qqmusiclite.fragment.search.model.SearchViewModel")
                ?: return@optional
            installResult(clazz, "requestKgHotWordNew", null)
        }
        optional("SearchHotWordRespGson") {
            val clazz = findClazz("com.tencent.qqmusic.core.find.SearchHotWordRespGson")
                ?: return@optional
            installResult(clazz, "getBusinessNameList", null)
        }
    }

    private fun handlePopup() {
        optional("HippyManager") {
            val clazz = findClazz("com.tencent.qqmusiccommon.hippy.HippyManager") ?: return@optional
            val entryClass = findClazz("com.tencent.qqmusiccommon.hybrid.HybridViewEntry")
            val getHippyPageEntry = entryClass?.methodsNamed("getHippyPageEntry")?.firstOrNull()
            val popupEntries = setOf(
                "PayoffPopup",
                "FeePopup",
                "CommonPopup",
                "FreemodePopup",
                "ReplayPopup",
                "LaunchPopup",
                "DaySignAdDialog",
                "QualityguidePopup",
                "QualityexpiredPopup",
                "DtsPopup",
            )
            clazz.methodsNamed("runHippyActivity")
                .filter { it.parameterTypes.size == 3 || it.parameterTypes.size == 4 }
                .forEach { method ->
                    safeBefore(method, label = "$tag#HippyManager.runHippyActivity") { param ->
                        val entry = param.args.getOrNull(1) ?: return@safeBefore
                        val pageEntry = getHippyPageEntry?.let { getter ->
                            runCatching { getter.invoke(entry) as? String }.getOrNull()
                        }
                        if (pageEntry != null && pageEntry in popupEntries) {
                            param.setResultValue(null)
                        }
                    }
                    mounted++
                }
        }
        optional("DtsEffectManager") {
            val clazz = findClazz("com.tencent.qqmusiclite.business.supersound.DtsEffectManager")
                ?: return@optional
            installResult(clazz, "showPlayerDtsPopup", false)
            installResult(clazz, "showHsPlayerDtsPopup", false)
        }
        optional("OperationDialogLauncher") {
            val clazz = findClazz(
                "com.tencent.qqmusiclite.activity.main.usecase.operation.OperationDialogLauncher",
            ) ?: return@optional
            val dialogResultClass = findClazz("com.tencent.qqmusiclite.dialog.DialogResult")
            val constructor = dialogResultClass?.declaredConstructors?.firstOrNull { ctor ->
                ctor.parameterTypes.size == 2 &&
                    ctor.parameterTypes[0] == String::class.java &&
                    (ctor.parameterTypes[1] == Boolean::class.javaPrimitiveType ||
                        ctor.parameterTypes[1] == java.lang.Boolean::class.java)
            }?.apply { isAccessible = true }
            installBefore(clazz, "checkAndShowDialog") { param ->
                param.setResultValue(runCatching { constructor?.newInstance(null, false) }.getOrNull())
            }
        }
        optional("MiniBarController") {
            val clazz = findClazz("com.tencent.qqmusiclite.ui.minibar.MiniBarController")
                ?: return@optional
            installBefore(clazz, "setMinibarBubbleVisibility") { param ->
                if (param.args.isNotEmpty()) param.setArg(0, false)
            }
        }
        optional("DeviceFrequency") {
            val clazz = findClazz("com.tencent.qqmusiclite.business.bluetooth.headphone.DeviceFrequency")
                ?: return@optional
            installResult(clazz, "canShowHeadPhoneDialog", false)
        }
        optional("MainPromoteRepo") {
            val clazz = findClazz("com.tencent.qqmusiclite.business.main.promote.data.MainPromoteRepo")
                ?: return@optional
            installResult(clazz, "requestMainPromoteInfo", null)
        }
    }

    private fun handleVIPCard() {
        optional("AccountInfo") {
            val clazz = findClazz("com.tencent.qqmusiclite.fragment.my.AccountInfo") ?: return@optional
            installAfter(clazz, "getVipText") { param ->
                val strList = (param.result as? Array<*>)?.filterIsInstance<String>()
                val expireDate = strList?.firstOrNull { it.contains("/") }
                    ?: strList?.firstOrNull { it.contains("到期") }
                    ?: strList?.firstOrNull { !it.contains("升级") && !it.contains("音效") && !it.contains("特权") }
                    ?: ""
                param.setResultValue(arrayOf(expireDate))
            }
        }
        optional("LoginLayoutViewHolder") {
            val clazz = findClazz("com.tencent.qqmusiclite.ui.LoginLayoutViewHolder") ?: return@optional
            val getVipBuyLabel = clazz.methodsNamed("getVipBuyLabel").firstOrNull()
            val booleanType = Boolean::class.javaPrimitiveType!!
            val intType = Int::class.javaPrimitiveType!!
            installBefore(
                clazz,
                "setBackgroundByVipLevel",
                predicate = { method ->
                    method.parameterTypes.contentEquals(arrayOf(intType, booleanType, booleanType))
                },
            ) { param ->
                val level = (param.args.getOrNull(0) as? Number)?.toInt() ?: 0
                val isSvip = param.args.getOrNull(1) == true
                val isVip = param.args.getOrNull(2) == true
                if (!isVip && !isSvip) param.setArg(2, true)
                if (level !in 1..10) param.setArg(0, 10)
            }
            installBefore(clazz, "setAutoPlayFlag") { param ->
                if (param.args.isNotEmpty()) param.setArg(0, false)
            }
            installBefore(clazz, "setVipBuy") { param ->
                runCatching { getVipBuyLabel?.invoke(param.thisObject) as? TextView }
                    .getOrNull()
                    ?.let { it.visibility = View.GONE }
                param.setResultValue(null)
            }
            listOf(
                "showNextAction",
                "startShakeAndShimmerAnimation",
                "startVipUpgradeAnimation",
            ).forEach { methodName ->
                installResult(clazz, methodName, null)
            }
            installResult(clazz, "canShowMineCoinAreaByLocalState", false)
        }
        optional("VipLabelView") {
            val clazz = findClazz("com.tencent.qqmusiclite.ui.VipLabelView") ?: return@optional
            installBefore(clazz, "setSuffixText") { param ->
                if (param.args.isNotEmpty()) param.setArg(0, "")
            }
        }
        optional("MyVipDunningView") {
            val clazz = findClazz("com.tencent.qqmusiclite.ui.MyVipDunningView") ?: return@optional
            installBefore(
                clazz,
                "show",
                predicate = { method ->
                    method.parameterTypes.size == 1 &&
                        (method.parameterTypes[0] == Boolean::class.javaPrimitiveType ||
                            method.parameterTypes[0] == java.lang.Boolean::class.java)
                },
            ) { param ->
                param.setResultValue(null)
            }
        }
    }

    private companion object {
        const val LOAD_MORE_FOOTER_VIEW_CLASS =
            "com.tencent.qqmusic.business.timeline.ui.refreshable.LoadMoreFooterView"
        const val HOME_FRAGMENT_CLASS = "com.tencent.qqmusiclite.fragment.home.HomeFragment"
        const val HOME_VIEW_MODEL_CLASS = "com.tencent.qqmusiclite.fragment.home.HomeViewModel"
    }
}
