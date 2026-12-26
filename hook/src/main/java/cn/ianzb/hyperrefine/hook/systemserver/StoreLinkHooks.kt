/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import android.content.Intent
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

internal data class StoreLinkDecision(
    val scheme: String?,
    val path: String?,
    val clearPackage: Boolean,
    val clearResetFlag: Boolean,
    val wrapChooser: Boolean,
)

/** 商店链接与下载页跳转改写纯策略：只输出 URI/Intent 属性变更决策，不直接操作 Intent。 */
internal object StoreLinkPolicy {
    private const val ACTION_VIEW = "android.intent.action.VIEW"
    private const val ACTION_CHOOSER = "android.intent.action.CHOOSER"
    private const val ACTION_VIEW_DOWNLOADS = "android.intent.action.VIEW_DOWNLOADS"
    const val FLAG_ACTIVITY_RESET_TASK_IF_NEEDED: Int = 0x00200000

    fun isStoreView(action: String?, scheme: String?): Boolean =
        action == ACTION_VIEW && (scheme == "market" || scheme == "mimarket")

    private fun isMarketDetailsHost(scheme: String?, host: String?): Boolean =
        scheme == "market" && host == "details"

    private fun isMarketDetailsUri(scheme: String?, host: String?, path: String?): Boolean {
        if (!isMarketDetailsHost(scheme, host)) return false
        return path.isNullOrEmpty() || path == "/" || path == "/detailmini"
    }

    /**
     * 对应 BypassForceMiAppStore 中两个独立子开关的纯判定：
     * - enabledBypass：market://details?id=... 去包名、去 RESET_TASK_IF_NEEDED 并包装选择器；mimarket 改 market。
     * - enabledMini：商店详情链接改写为 /detailmini 小窗详情页，去包名与 RESET_TASK_IF_NEEDED（参考原生实现），不包选择器。
     * 返回 null 表示无需修改，保证重复执行幂等。
     */
    fun decideStoreLink(
        action: String?,
        scheme: String?,
        host: String?,
        path: String?,
        hasIdParam: Boolean,
        hasPackage: Boolean,
        hasResetFlag: Boolean,
        enabledBypass: Boolean,
        enabledMini: Boolean,
    ): StoreLinkDecision? {
        if (!enabledBypass && !enabledMini) return null
        if (!isStoreView(action, scheme)) return null

        val newScheme = if (scheme == "mimarket") "market" else scheme
        val marketHost = isMarketDetailsHost(newScheme, host)
        val newPath = if (enabledMini && marketHost && (path.isNullOrEmpty() || path == "/")) {
            "/detailmini"
        } else {
            path
        }

        val touchDetails = isMarketDetailsUri(newScheme, host, newPath) && hasIdParam
        val clearPackage = touchDetails && hasPackage
        val clearResetFlag = touchDetails && hasResetFlag
        val wrapChooser = touchDetails && enabledBypass

        if (newScheme == scheme && newPath == path && !clearPackage && !clearResetFlag && !wrapChooser) {
            return null
        }
        return StoreLinkDecision(newScheme, newPath, clearPackage, clearResetFlag, wrapChooser)
    }

    /** 仅处理 VIEW_DOWNLOADS，显式排除 CHOOSER 防止重复包装选择器。 */
    fun shouldBypassDownloadUi(action: String?): Boolean {
        if (action == null || action == ACTION_CHOOSER) return false
        return action == ACTION_VIEW_DOWNLOADS
    }
}

private fun resolveStartActivityTargets(
    loader: ClassLoader?,
    className: String,
    methodName: String,
): List<Pair<Method, Int>> {
    val clazz = findClassOrNull(className, loader) ?: throw ClassNotFoundException(className)
    val result = ArrayList<Pair<Method, Int>>()
    for (m in clazz.methodsNamed(methodName, declaredOnly = true) { m ->
        !m.isSynthetic &&
            m.returnType == Int::class.javaPrimitiveType &&
            m.parameterTypes.contains(Intent::class.java)
    }) {
        val intentIndex = m.parameterTypes.indexOfFirst { it == Intent::class.java }
        if (intentIndex >= 0) {
            result.add(m to intentIndex)
        }
    }
    if (result.isEmpty()) {
        throw IllegalStateException("No matching $className.$methodName overload with Intent and int return")
    }
    return result
}

private fun applyStoreLinkDecision(
    param: HookParam,
    intent: Intent,
    intentIndex: Int,
    enabledBypass: Boolean,
    enabledMini: Boolean,
) {
    val data = intent.data
    val scheme = data?.scheme
    val path = data?.path
    val decision = StoreLinkPolicy.decideStoreLink(
        action = intent.action,
        scheme = scheme,
        host = data?.host,
        path = path,
        hasIdParam = data?.isHierarchical == true && data.getQueryParameter("id") != null,
        hasPackage = intent.`package` != null,
        hasResetFlag = (intent.flags and StoreLinkPolicy.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) != 0,
        enabledBypass = enabledBypass,
        enabledMini = enabledMini,
    ) ?: return

    val copy = Intent(intent)
    if (data != null && (decision.scheme != scheme || decision.path != path)) {
        val builder = data.buildUpon()
        if (decision.scheme != null && decision.scheme != scheme) builder.scheme(decision.scheme)
        if (decision.path != null && decision.path != path) builder.path(decision.path)
        val newUri = builder.build()
        val type = copy.type
        if (type != null) copy.setDataAndType(newUri, type) else copy.setData(newUri)
    }
    if (decision.clearPackage) copy.setPackage(null)
    if (decision.clearResetFlag) copy.removeFlags(StoreLinkPolicy.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    val finalIntent = if (decision.wrapChooser) Intent.createChooser(copy, null) else copy
    param.setArg(intentIndex, finalIntent)
}

/**
 * 商店链接改写（强制选择器与详情小窗共用一次挂载）。
 *
 * 两个开关在回调内实时读取并按固定顺序写回复制后的 Intent：先把 mimarket 改为 market，
 * 可选把详情根路径改为 /detailmini，再决定是否清除包名与 RESET_TASK_IF_NEEDED 并包装选择器，
 * 因此同时开启时选择器内层 Intent 仍保留 /detailmini。
 */
class StoreLinkHook(
    private val enabledKeys: List<String>,
) : BaseHook() {
    override val key: String get() = enabledKeys.first()

    override val keys: List<String> get() = enabledKeys

    override fun init() {
        require(enabledKeys.isNotEmpty() && enabledKeys.all { it in SUPPORTED_KEYS }) {
            "Unsupported store link keys: $enabledKeys"
        }
        val targets = resolveStartActivityTargets(
            target.classLoader,
            "com.android.server.wm.ActivityTaskManagerService",
            "startActivity",
        )
        for ((method, intentIndex) in targets) {
            safeBefore(method, label = "store_link_startActivity") { param ->
                val intent = param.args.getOrNull(intentIndex) as? Intent ?: return@safeBefore
                if (!StoreLinkPolicy.isStoreView(intent.action, intent.scheme)) return@safeBefore
                val enabledBypass = HookPrefs.getBoolean(
                    SystemServerExtraKeys.FORCE_MI_STORE_BYPASS,
                    false,
                )
                val enabledMini = HookPrefs.getBoolean(
                    SystemServerExtraKeys.MARKET_OPEN_FREEFORM,
                    false,
                )
                applyStoreLinkDecision(
                    param,
                    intent,
                    intentIndex,
                    enabledBypass = enabledBypass,
                    enabledMini = enabledMini,
                )
            }
        }
    }

    companion object {
        val SUPPORTED_KEYS: List<String> = listOf(
            SystemServerExtraKeys.FORCE_MI_STORE_BYPASS,
            SystemServerExtraKeys.MARKET_OPEN_FREEFORM,
        )
    }
}

/** 下载管理页不再强制指定小米下载管理器（K.FORCE_DOWNLOADUI_BYPASS）。 */
class ForceDownloadUiBypassHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.FORCE_DOWNLOADUI_BYPASS

    override fun init() {
        val targets = resolveStartActivityTargets(
            target.classLoader,
            "com.android.server.wm.ActivityStartController",
            "startActivityInPackage",
        )
        for ((method, intentIndex) in targets) {
            safeBefore(method, label = "${key}_startActivityInPackage") { param ->
                val intent = param.args.getOrNull(intentIndex) as? Intent ?: return@safeBefore
                if (!StoreLinkPolicy.shouldBypassDownloadUi(intent.action)) return@safeBefore
                val copy = Intent(intent)
                copy.setPackage(null)
                param.setArg(intentIndex, Intent.createChooser(copy, null))
            }
        }
    }
}
