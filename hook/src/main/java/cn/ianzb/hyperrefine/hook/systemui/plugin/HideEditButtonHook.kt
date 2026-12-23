/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.os.Handler
import android.os.Looper
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method
import java.util.WeakHashMap

internal object EditButtonPolicy {
    private val SUPPORTED_COMPONENTS: Set<String> = setOf(
        "miui.systemui.quicksettings.LocalMiuiQSTilePlugin",
        "miui.systemui.controlcenter.MiuiControlCenter",
    )

    fun isSupportedPluginComponent(componentClassName: String?): Boolean =
        componentClassName != null && componentClassName in SUPPORTED_COMPONENTS

    fun isMethodSignature(
        method: Method?,
        expectedName: String,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean {
        if (method == null || method.name != expectedName) return false
        if (method.returnType.name != expectedReturnTypeName) return false
        return method.parameterTypes.map { it.name } == expectedParamTypeNames
    }

    const val VISIBILITY_NONE: Int = 0
    const val VISIBILITY_HIDE: Int = 1
    const val VISIBILITY_RESTORE: Int = 2

    fun resolveAvailable(enabled: Boolean, originalAvailable: Boolean): Boolean =
        if (enabled) false else originalAvailable

    fun buttonVisibilityAction(enabled: Boolean, hiddenByUs: Boolean): Int = when {
        enabled && !hiddenByUs -> VISIBILITY_HIDE
        !enabled && hiddenByUs -> VISIBILITY_RESTORE
        else -> VISIBILITY_NONE
    }
}

/**
 * 隐藏控制中心「编辑」按钮。
 *
 * 当前插件 `EditButtonController` 仅有 `available(Z)Z`（供面板分配时决定 item 是否可用），
 * `onBindViewHolder()` 会把官方 `getEditButton()` 视图绑定到列表项；先校验全部签名再挂载：
 * - `available` after：开启时把官方可用性结果改为 false，阻止分配/展示；
 * - `onBindViewHolder` after：开启时对官方已有编辑按钮 View 设 `GONE` 兜底（不新建 View）。
 */
class HideEditButtonHook : BaseHook() {

    override val key: String = ControlCenterExtraKeys.HIDE_EDIT_BUTTON

    override fun init() {
        val loader = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val registered = SystemUiPluginBridge.register(
            loader = loader,
            key = "a2_hide_edit_button",
            componentMatcher = { EditButtonPolicy.isSupportedPluginComponent(it) },
            oncePerLoader = true,
            action = { _, pluginCl -> installInPlugin(pluginCl) },
        )
        if (!registered) throw IllegalStateException("$tag: SystemUiPluginBridge register failed")
    }

    private fun installInPlugin(pluginCl: ClassLoader) {
        val controllerCls = findClassOrNull(EDIT_CONTROLLER_CLASS, pluginCl) ?: return
        val availableMethod = controllerCls.methodOrNull("available", Boolean::class.javaPrimitiveType!!)
            ?: throw NoSuchMethodException("$tag: available(boolean) missing")
        val onBindMethod = controllerCls.methodOrNull("onBindViewHolder")
            ?: throw NoSuchMethodException("$tag: onBindViewHolder missing")
        val getButtonMethod = controllerCls.methodOrNull("getEditButton")
            ?: throw NoSuchMethodException("$tag: getEditButton missing")

        check(EditButtonPolicy.isMethodSignature(availableMethod, "available", listOf("boolean"), "boolean")) {
            "$tag: unexpected available signature"
        }
        check(EditButtonPolicy.isMethodSignature(onBindMethod, "onBindViewHolder", emptyList(), "void")) {
            "$tag: unexpected onBindViewHolder signature"
        }
        check(
            getButtonMethod.parameterTypes.isEmpty() &&
                View::class.java.isAssignableFrom(getButtonMethod.returnType)
        ) { "$tag: unexpected getEditButton signature" }

        safeAfter(availableMethod, "$tag.available") { param ->
            val original = param.result as? Boolean ?: true
            param.result = EditButtonPolicy.resolveAvailable(
                HookPrefs.getBoolean(ControlCenterExtraKeys.HIDE_EDIT_BUTTON, false),
                original,
            )
        }
        val prefKey = ControlCenterExtraKeys.HIDE_EDIT_BUTTON
        val hiddenLock = Any()
        val hiddenViews = WeakHashMap<View, Boolean>()
        val mainHandler = Handler(Looper.getMainLooper())

        val restoreAllHidden: () -> Unit = {
            val views = synchronized(hiddenLock) {
                val list = hiddenViews.keys.filterNotNull().toList()
                hiddenViews.clear()
                list
            }
            for (view in views) {
                try {
                    if (view.visibility == View.GONE) view.visibility = View.VISIBLE
                } catch (_: Throwable) {
                }
            }
        }

        HookPrefs.registerListener {
            if (!HookPrefs.getBoolean(prefKey, false)) {
                mainHandler.post { restoreAllHidden() }
            }
        }

        safeAfter(onBindMethod, "$tag.onBindViewHolder") { param ->
            val owner = param.thisObject ?: return@safeAfter
            val button = getButtonMethod.invoke(owner) as? View ?: return@safeAfter
            val action = synchronized(hiddenLock) {
                val next = EditButtonPolicy.buttonVisibilityAction(
                    HookPrefs.getBoolean(prefKey, false),
                    hiddenViews.containsKey(button),
                )
                when (next) {
                    EditButtonPolicy.VISIBILITY_HIDE -> hiddenViews[button] = true
                    EditButtonPolicy.VISIBILITY_RESTORE -> hiddenViews.remove(button)
                }
                next
            }
            when (action) {
                EditButtonPolicy.VISIBILITY_HIDE -> if (button.visibility != View.GONE) button.visibility = View.GONE
                EditButtonPolicy.VISIBILITY_RESTORE -> if (button.visibility == View.GONE) button.visibility = View.VISIBLE
            }
        }
    }

    companion object {
        private const val EDIT_CONTROLLER_CLASS =
            "miui.systemui.controlcenter.panel.main.qs.EditButtonController"
    }
}
