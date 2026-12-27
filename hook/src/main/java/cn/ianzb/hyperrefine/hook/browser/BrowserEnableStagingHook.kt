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
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 启用浏览器预发环境。
 *
 * 当前版本的环境标志由无参静态方法从 `environment_flag_file` 读取
 * `environment_flag_1`，默认值为 `"0"`（生产环境）；环境选择逻辑按标志值切换：
 * `"0"` 生产、`"1"` 预发/预览、`"2"` 预发测试、`"3"` 预览默认、`"4"` 预发。
 *
 * 目标方法通过 DexKit 以精确字符串 `environment_flag_file`、返回 `String` 且无参数锚定，
 * 并校验为公开静态方法；锚点缺失或签名不符时抛出异常、不安装回调（fail-closed）。
 * 开关开启时仅在原结果为默认值（`null`/空串/`"0"`）时替换为 `"1"`，
 * 用户或宿主显式设置的其他环境值保持不变；关闭时保持原值。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserEnableStagingHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.ENABLE_STAGING

    override fun useDexKit(): Boolean = true

    private var environmentFlagGetter: Method? = null
    private var environmentFlagSetter: Method? = null

    private val appliedLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("environment_flag_getter") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString(PREF_FILE_ENVIRONMENT_FLAG, StringMatchType.Equals)
                    returnType(String::class.java)
                    paramCount(0)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: environment flag getter not found")
        }
        verifyEnvironmentGetter(method)
        environmentFlagGetter = method

        val setter = optionalMember<Method>("environment_flag_setter") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString(PREF_FILE_ENVIRONMENT_FLAG, StringMatchType.Equals)
                    addUsingString(ENVIRONMENT_FLAG_PREFIX, StringMatchType.StartsWith)
                    addUsingString(SETTER_FLAG_MARKER, StringMatchType.Equals)
                    returnType(Void.TYPE)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: environment flag setter not found")
        }
        if (setter != null && isValidEnvironmentSetter(setter)) {
            environmentFlagSetter = setter
            HookHelper.log("$tag: resolved optional ${setter.declaringClass.name}.${setter.name}(String)")
        } else if (setter != null) {
            HookHelper.log("$tag: ignore unexpected environment flag setter signature")
        }

        HookHelper.log("$tag: resolved ${method.declaringClass.name}.${method.name}()Ljava/lang/String;")
        return true
    }

    override fun init() {
        val method = environmentFlagGetter ?: return
        try {
            HookHelper.hookAfter(method) { param ->
                try {
                    val original = when (val raw = param.result) {
                        null -> null
                        is String -> raw
                        else -> return@hookAfter
                    }
                    val resolved = resolveEnvironmentFlag(original, HookPrefs.getBoolean(key, false))
                    if (resolved != original) {
                        param.result = resolved
                        if (appliedLogged.compareAndSet(false, true)) {
                            HookHelper.log("$tag: environment flag promoted to $resolved")
                        }
                    }
                } catch (t: Throwable) {
                    HookHelper.log("$tag: environment flag override failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook ${method.declaringClass.name}.${method.name} failed", t)
        }

        val setter = environmentFlagSetter
        if (setter != null) {
            try {
                HookHelper.hookBefore(setter) { param ->
                    try {
                        if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                        if (param.args.isEmpty()) return@hookBefore
                        param.setArg(0, FLAG_PREVIEW)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: environment flag setter override failed", t)
                    }
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook ${setter.declaringClass.name}.${setter.name} failed", t)
            }
        }
    }

    companion object {
        internal const val PREF_FILE_ENVIRONMENT_FLAG = "environment_flag_file"
        internal const val FLAG_PRODUCTION = "0"
        internal const val FLAG_PREVIEW = "1"
        private const val ENVIRONMENT_FLAG_PREFIX = "environment_flag"
        private const val SETTER_FLAG_MARKER = "3"

        /** 开启时把默认生产环境提升为预发环境，保留显式设置的其他环境值。 */
        internal fun resolveEnvironmentFlag(original: String?, enabled: Boolean): String? {
            if (!enabled) return original
            return if (original.isNullOrEmpty() || original == FLAG_PRODUCTION) FLAG_PREVIEW else original
        }

        internal fun verifyEnvironmentGetter(method: Method) {
            require(method.returnType == String::class.java) {
                "unexpected return type ${method.returnType.name}"
            }
            require(method.parameterCount == 0) {
                "unexpected parameter count ${method.parameterCount}"
            }
            require(Modifier.isPublic(method.modifiers) && Modifier.isStatic(method.modifiers)) {
                "unexpected modifiers 0x${Integer.toHexString(method.modifiers)}"
            }
        }

        private fun isValidEnvironmentSetter(method: Method): Boolean =
            method.returnType == Void.TYPE &&
                method.parameterCount == 1 &&
                method.parameterTypes[0] == String::class.java &&
                Modifier.isStatic(method.modifiers)
    }
}
