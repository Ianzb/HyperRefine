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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 解锁浏览器开发者选项。
 *
 * 设置页通过无参布尔偏好读取方法决定入口是否可见：
 * - `pref_key_debug_mode_200803900`：版本化调试模式开关（`getDebugMode`）；
 * - `pref_key_debug_mode_formal`：正式调试模式开关（`getFormalDebugMode`）；
 * - `pref_key_debug_mode`：旧阅读器环境调试模式开关（`isInDeveloperMode`）。
 * 当前版本已不存在更早的 `pref_key_debug_mode_new`。
 *
 * 三个方法都通过 DexKit 以精确偏好键字符串锚定并校验签名；
 * 任意锚点缺失或签名不符时抛出异常、不安装回调（fail-closed）。
 * 开关开启时在回调中把读取结果短路为 `true`，关闭时保持宿主原逻辑。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserUnlockDeveloperOptionsHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS

    override fun useDexKit(): Boolean = true

    private var debugModeGetters: List<Method> = emptyList()

    private val forcedLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        val versioned = requiredBooleanGetter(KEY_DEBUG_MODE_VERSIONED, PREF_DEBUG_MODE_VERSIONED)
        val formal = requiredBooleanGetter(KEY_DEBUG_MODE_FORMAL, PREF_DEBUG_MODE_FORMAL)
        val legacy = requiredBooleanGetter(KEY_DEBUG_MODE_LEGACY, PREF_DEBUG_MODE_LEGACY)
        val getters = listOf(versioned, formal, legacy)
        getters.forEach { verifyBooleanGetter(it) }
        require(getters.toSet().size == getters.size) {
            "$tag: debug mode getters resolved to duplicates"
        }
        debugModeGetters = getters
        HookHelper.log("$tag: resolved debug mode getters ${getters.joinToString { "${it.declaringClass.name}.${it.name}()Z" }}")
        return true
    }

    override fun init() {
        if (debugModeGetters.isEmpty()) return
        for (method in debugModeGetters) {
            hookGetter(method)
        }
        mountDirectDebugMode()
    }

    private fun hookGetter(method: Method) {
        try {
            HookHelper.hookBefore(method) { param ->
                try {
                    val forced = forcedDebugValue(HookPrefs.getBoolean(key, false))
                    if (forced != null) {
                        param.setResultValue(forced)
                        if (forcedLogged.compareAndSet(false, true)) {
                            HookHelper.log("$tag: developer options unlocked")
                        }
                    }
                } catch (t: Throwable) {
                    HookHelper.log("$tag: debug mode override failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook ${method.declaringClass.name}.${method.name} failed", t)
        }
    }

    /** 额外尝试直接挂载 `com.android.browser.BrowserSettings.getDebugMode()`；缺失不影响既有三项。 */
    private fun mountDirectDebugMode() {
        runCatching {
            val loader = target.classLoader
            val settingsClass = findClassOrNull(BROWSER_SETTINGS_CLASS, loader) ?: return@runCatching
            val method = settingsClass.methodsNamed("getDebugMode")
                .firstOrNull {
                    it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType
                }
                ?: return@runCatching
            verifyBooleanGetter(method)
            if (debugModeGetters.none { it == method }) {
                hookGetter(method)
                HookHelper.log("$tag: mounted BrowserSettings.getDebugMode directly")
            }
        }.onFailure {
            HookHelper.log("$tag: direct BrowserSettings.getDebugMode mount skipped", it)
        }
    }

    private fun requiredBooleanGetter(memberKey: String, preferenceKey: String): Method =
        requiredMember<Method>(memberKey) { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString(preferenceKey, StringMatchType.Equals)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: debug mode getter for $preferenceKey not found")
        }

    companion object {
        internal const val PREF_DEBUG_MODE_VERSIONED = "pref_key_debug_mode_200803900"
        internal const val PREF_DEBUG_MODE_FORMAL = "pref_key_debug_mode_formal"
        internal const val PREF_DEBUG_MODE_LEGACY = "pref_key_debug_mode"
        private const val BROWSER_SETTINGS_CLASS = "com.android.browser.BrowserSettings"

        private const val KEY_DEBUG_MODE_VERSIONED = "debug_mode_getter_versioned"
        private const val KEY_DEBUG_MODE_FORMAL = "debug_mode_getter_formal"
        private const val KEY_DEBUG_MODE_LEGACY = "debug_mode_getter_legacy"

        /** 开关开启时强制返回 true；关闭时返回 null 表示不干预。 */
        internal fun forcedDebugValue(enabled: Boolean): Boolean? = if (enabled) true else null

        internal fun verifyBooleanGetter(method: Method) {
            require(method.returnType == Boolean::class.javaPrimitiveType) {
                "unexpected return type ${method.returnType.name}"
            }
            require(method.parameterCount == 0) {
                "unexpected parameter count ${method.parameterCount}"
            }
            require(Modifier.isPublic(method.modifiers) && !Modifier.isStatic(method.modifiers)) {
                "unexpected modifiers 0x${Integer.toHexString(method.modifiers)}"
            }
            require(!method.declaringClass.isInterface) {
                "unexpected interface declaring class ${method.declaringClass.name}"
            }
        }
    }
}
