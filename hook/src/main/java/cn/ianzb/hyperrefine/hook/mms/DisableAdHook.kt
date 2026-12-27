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
package cn.ianzb.hyperrefine.hook.mms

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁用短信应用内的推广入口（菜单推广模式、消息项隐藏按钮与卡片广告按钮）。
 *
 * 核心锚点（`setHideButton` 与 `BottomMenu.allowMenuMode`）缺失或签名不符时在安装阶段抛出异常，
 * 由加载器标记失败并保持应用原样；卡片广告与理解按钮相关锚点可选挂载，缺失不影响核心逻辑。
 */
class DisableAdHook : BaseHook() {

    override val key: String = MmsKeys.DISABLE_AD

    override fun useDexKit(): Boolean = true

    private var hideButtonMethods: List<Method> = emptyList()
    private var isType11Method: Method? = null

    override fun initDexKit(): Boolean {
        val found = requiredMemberList<Method>("mms_set_hide_button") { bridge ->
            bridge.findMethod {
                matcher {
                    name("setHideButton", StringMatchType.Equals)
                }
            }
        }
        val concrete = found.filterNot { Modifier.isAbstract(it.modifiers) }
        check(concrete.isNotEmpty()) { "$tag: no concrete setHideButton methods" }
        concrete.forEach { method ->
            check(
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == Boolean::class.javaPrimitiveType
            ) { "$tag: unexpected setHideButton signature" }
        }
        hideButtonMethods = concrete

        isType11Method = optionalMember<Method>("mms_is_type_11") { bridge ->
            val messageClasses = bridge.findClass {
                matcher {
                    addUsingString(MESSAGE_TYPE_MARKER, StringMatchType.Equals)
                }
            }
            if (messageClasses.isEmpty()) {
                throw NoSuchElementException("$tag: message item class not found")
            }
            bridge.findMethod {
                searchInClass(messageClasses)
                matcher {
                    returnType(Boolean::class.javaPrimitiveType!!)
                    usingNumbers(MESSAGE_TYPE_11)
                }
            }.firstOrNull() ?: throw NoSuchMethodException("$tag: message type 11 predicate not found")
        }
        isType11Method?.let { method ->
            if (method.returnType != Boolean::class.javaPrimitiveType) {
                HookHelper.log("$tag: ignore unexpected isType11 signature")
                isType11Method = null
            }
        }
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val bottomMenu = Reflect.findClass("com.miui.smsextra.ui.BottomMenu", loader)
        val allowMenuMode = Reflect.findMethod(bottomMenu, "allowMenuMode", Context::class.java)
        check(
            Modifier.isStatic(allowMenuMode.modifiers) &&
                allowMenuMode.returnType == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected allowMenuMode signature" }

        // 所有锚点与成员校验通过后再安装回调。
        HookHelper.hookBefore(allowMenuMode) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: allowMenuMode failed", t)
            }
        }
        hideButtonMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    if (param.args.isEmpty()) return@hookBefore
                    param.setArg(0, true)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: setHideButton failed", t)
                }
            }
        }

        runCatching { mountOptionalAdHooks(loader) }
            .onFailure { HookHelper.log("$tag: optional ad hooks setup failed", it) }
    }

    private fun mountOptionalAdHooks(loader: ClassLoader?) {
        isType11Method?.let { method ->
            runCatching {
                HookHelper.hookBefore(method) { param ->
                    try {
                        if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: isType11 failed", t)
                    }
                }
            }.onFailure { HookHelper.log("$tag: hook isType11 failed", it) }
        }

        val understandButton = findClassOrNull(UNDERSTAND_BUTTON_CLASS, loader) ?: return
        understandButton.methodsNamed("requestADInAdvance").forEach { method ->
            runCatching {
                HookHelper.hookBefore(method) { param ->
                    try {
                        if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: requestADInAdvance failed", t)
                    }
                }
            }.onFailure { HookHelper.log("$tag: hook requestADInAdvance failed", it) }
        }

        val adPredicates = (
            understandButton.methodsNamed("needRequestAD") +
                understandButton.methodsNamed("requestAD")
        ).filter { it.returnType == Boolean::class.javaPrimitiveType }
            .distinct()
        adPredicates.forEach { method ->
            runCatching {
                HookHelper.hookBefore(method) { param ->
                    try {
                        if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: ${method.name} failed", t)
                    }
                }
            }.onFailure { HookHelper.log("$tag: hook ${method.name} failed", it) }
        }
    }

    private companion object {
        const val MESSAGE_TYPE_MARKER = "Unknown type of the message: "
        const val MESSAGE_TYPE_11 = 11
        const val UNDERSTAND_BUTTON_CLASS = "com.miui.smsextra.ui.UnderstandButton"
    }
}
