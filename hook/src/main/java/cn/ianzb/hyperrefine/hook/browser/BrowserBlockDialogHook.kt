/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.browser

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 屏蔽浏览器内的推荐 / 引导 / 推广弹窗。
 *
 * 覆盖 `Controller` 的 6 个弹窗入口、AI 搜索引导弹窗、浮动弹窗管理器，
 * 以及当前版本被混淆的推荐卡片弹窗开关与推送弹窗检查；按类逐项可选挂载，
 * 若全部锚点均未命中则安装失败（fail-closed）。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserBlockDialogHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.BLOCK_DIALOG

    override fun useDexKit(): Boolean = true

    private var recPopupCardSwitchMethod: Method? = null
    private var prefPushPopDialogMethod: Method? = null

    override fun initDexKit(): Boolean {
        recPopupCardSwitchMethod = optionalMember<Method>("block_dialog_rec_popup_card_switch") { bridge ->
            BrowserPrefLookup.findBooleanGetter(bridge, PREF_REC_POPUP_CARD_SWITCH)
                ?: throw NoSuchMethodException("$tag: $PREF_REC_POPUP_CARD_SWITCH getter not found")
        }?.takeIf {
            it.returnType == Boolean::class.javaPrimitiveType && it.parameterCount == 0 && !Modifier.isAbstract(it.modifiers)
        }
        prefPushPopDialogMethod = optionalMember<Method>("block_dialog_pref_push_pop_dialog") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings(PREF_PUSH_POP_DIALOG)
                    addUsingString(PREF_PUSH_POP_ACTIVITY, StringMatchType.Equals)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: $PREF_PUSH_POP_DIALOG method not found")
        }?.takeIf { it.returnType == Void.TYPE && !Modifier.isAbstract(it.modifiers) }
        return true
    }

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        val controller = findClassOrNull(CONTROLLER_CLASS, loader)
        if (controller != null) {
            for (methodName in CONTROLLER_DIALOG_METHODS) {
                controller.methodsNamed(methodName)
                    .filter { method ->
                        method.returnType == Void.TYPE && !Modifier.isAbstract(method.modifiers) &&
                            !method.isBridge && !method.isSynthetic
                    }
                    .forEach { method ->
                        try {
                            HookHelper.hookBefore(method) { param ->
                                try {
                                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
                                } catch (t: Throwable) {
                                    HookHelper.log("$tag: $methodName failed", t)
                                }
                            }
                            mounted++
                        } catch (t: Throwable) {
                            HookHelper.log("$tag: hook Controller.$methodName failed", t)
                        }
                    }
            }
        }

        val aiSearchScan = findClassOrNull(AI_SEARCH_SCAN_CLASS, loader)
        if (aiSearchScan != null) {
            aiSearchScan.methodsNamed("showScanScanGuideDialog")
                .filter { method ->
                    method.returnType == Void.TYPE && !Modifier.isAbstract(method.modifiers) &&
                        !method.isBridge && !method.isSynthetic
                }
                .forEach { method ->
                    try {
                        HookHelper.hookBefore(method) { param ->
                            try {
                                if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
                            } catch (t: Throwable) {
                                HookHelper.log("$tag: showScanScanGuideDialog failed", t)
                            }
                        }
                        mounted++
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: hook showScanScanGuideDialog failed", t)
                    }
                }
        }

        val floatingDialog = findClassOrNull(FLOATING_DIALOG_MANAGER_CLASS, loader)
        if (floatingDialog != null) {
            val onTaskCheckEnd = floatingDialog.methodsNamed("onTaskCheckEnd")
                .filter { method ->
                    method.parameterTypes.isEmpty() && !Modifier.isAbstract(method.modifiers) &&
                        !method.isBridge && !method.isSynthetic
                }
                .singleOrNull()
            val showFloatingDialog = floatingDialog.methodsNamed("showFloatingDialog")
                .filter { method ->
                    method.returnType == Void.TYPE && !Modifier.isAbstract(method.modifiers) &&
                        !method.isBridge && !method.isSynthetic
                }
                .singleOrNull()
            if (showFloatingDialog != null) {
                try {
                    HookHelper.hookBefore(showFloatingDialog) { param ->
                        try {
                            if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                            if (onTaskCheckEnd != null) {
                                runCatching { onTaskCheckEnd.invoke(param.thisObject) }
                                    .onFailure { HookHelper.log("$tag: onTaskCheckEnd failed", it) }
                            }
                            param.setResultValue(null)
                        } catch (t: Throwable) {
                            HookHelper.log("$tag: showFloatingDialog failed", t)
                        }
                    }
                    mounted++
                } catch (t: Throwable) {
                    HookHelper.log("$tag: hook showFloatingDialog failed", t)
                }
            }
        }

        recPopupCardSwitchMethod?.let { method ->
            try {
                HookHelper.hookBefore(method) { param ->
                    try {
                        if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: $PREF_REC_POPUP_CARD_SWITCH failed", t)
                    }
                }
                mounted++
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook $PREF_REC_POPUP_CARD_SWITCH failed", t)
            }
        }

        prefPushPopDialogMethod?.let { method ->
            try {
                HookHelper.hookBefore(method) { param ->
                    try {
                        if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: $PREF_PUSH_POP_DIALOG failed", t)
                    }
                }
                mounted++
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook $PREF_PUSH_POP_DIALOG failed", t)
            }
        }

        if (mounted == 0) {
            throw IllegalStateException("$tag: no dialog hooks mounted")
        }
        HookHelper.log("$tag: mounted $mounted dialog hooks")
    }

    private companion object {
        const val CONTROLLER_CLASS = "com.android.browser.Controller"
        const val AI_SEARCH_SCAN_CLASS = "com.android.browser.util.AiSearchScanUtil"
        const val FLOATING_DIALOG_MANAGER_CLASS =
            "com.android.browser.operation.floatingdialog.FloatingDialogManager"
        const val PREF_REC_POPUP_CARD_SWITCH = "rec_popup_card_switch"
        const val PREF_PUSH_POP_DIALOG = "pref_push_pop_dialog"
        const val PREF_PUSH_POP_ACTIVITY = "activity"

        val CONTROLLER_DIALOG_METHODS = listOf(
            "showHotListWidgetAddDialog",
            "showChildProtectDialog",
            "showShortcutDialog",
            "showCommonWidgetAddDialog",
            "showContinuationReadWidgetAddDialog",
            "showHotSearchWidgetAddDialog",
        )
    }
}
