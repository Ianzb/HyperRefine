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
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

class MusicAdBlockHook : BaseHook() {
    override val key: String get() = MusicKeys.AD_BLOCKER

    private val footerHomeFragment: MutableMap<View, Any> =
        Collections.synchronizedMap(WeakHashMap<View, Any>())
    private val footerPreloaded: MutableMap<View, Boolean> =
        Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val lastFixUptime: MutableMap<View, Long> =
        Collections.synchronizedMap(WeakHashMap<View, Long>())
    private var mounted = 0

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
            installAfter(clazz, "onCreateView") { param ->
                val self = param.thisObject ?: return@installAfter
                val footer = readObject(footerField, self) as? View ?: return@installAfter
                footerHomeFragment[footer] = self
            }
        }
        optional("LoadMoreFooterView") { hookLoadMoreFooterView() }
        optional("RefreshableRecyclerViewNew") { hookRefreshableRecyclerView() }
    }

    private fun hookLoadMoreFooterView() {
        val clazz = findClazz("com.tencent.qqmusic.business.timeline.ui.refreshable.LoadMoreFooterView")
            ?: return
        val homeFragmentClass = findClazz("com.tencent.qqmusiclite.fragment.home.HomeFragment")
        val noMoreField = homeFragmentClass?.fieldOrNull("noMoreRecommend")
        val loadingField = homeFragmentClass?.fieldOrNull("isLoadingMore")
        val getViewModel = homeFragmentClass?.methodsNamed("getViewModel")?.firstOrNull()
        val loadMore = findClazz("com.tencent.qqmusiclite.fragment.home.HomeViewModel")
            ?.methodsNamed("loadMore")?.firstOrNull()
        val statusEnum = findClazz(
            "com.tencent.qqmusic.business.timeline.ui.refreshable.LoadMoreFooterView\$Status",
        )
        val valueOf = statusEnum?.methodOrNull("valueOf", String::class.java)
        val statusLoadMore = valueOf?.let { method ->
            runCatching { method.invoke(null, "LOAD_MORE") }.getOrNull()
        }
        val statusLoading = valueOf?.let { method ->
            runCatching { method.invoke(null, "LOADING") }.getOrNull()
        }
        clazz.methodsNamed("setStatus").filter { it.parameterTypes.size == 1 }.forEach { setStatus ->
            safeAfter(setStatus, label = "$tag#LoadMoreFooterView.setStatus") { param ->
                val footer = param.thisObject as? View ?: return@safeAfter
                val status = param.args.getOrNull(0)
                val homeFragment = footerHomeFragment[footer] ?: return@safeAfter
                val preloaded = footerPreloaded[footer] == true
                if (status != null && status == statusLoadMore && !preloaded) {
                    val noMore = readObject(noMoreField, homeFragment) as? Boolean ?: true
                    val loading = readObject(loadingField, homeFragment) as? Boolean ?: true
                    if (!noMore && !loading) {
                        footer.post {
                            footerPreloaded[footer] = true
                            runCatching { loadingField?.set(homeFragment, true) }
                            runCatching { setStatus.invoke(footer, statusLoading) }
                            runCatching {
                                val viewModel = getViewModel?.invoke(homeFragment)
                                if (viewModel != null) loadMore?.invoke(viewModel)
                            }
                        }
                    }
                }
            }
            mounted++
        }
    }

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
                val isVip = param.args.getOrNull(1) == true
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
}
