/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.ArrayList

/** 宏黑名单改写的纯签名安全判定。 */
internal object MacroPolicy {
    fun isSafeListProvider(returnType: Class<*>, paramCount: Int): Boolean =
        paramCount == 0 && returnType.isAssignableFrom(ArrayList::class.java)

    fun isSafeBooleanChecker(returnType: Class<*>, isAbstract: Boolean): Boolean =
        returnType == Boolean::class.javaPrimitiveType && !isAbstract
}

/**
 * 狂暴模式/极致性能解锁：hook `isSupportWildMode()` 入口方法（含 `isSupportWildMode call stack:` 日志），
 * 同时兜底读取 `support_wild_boost` FeatureParser 属性的布尔方法。
 */
class GameWildModeHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_GAME_WILD_MODE

    override fun useDexKit(): Boolean = true

    private var wildModeEntryMethod: Method? = null
    private var wildBoostPropMethod: Method? = null

    override fun initDexKit(): Boolean {
        wildModeEntryMethod = optionalMember<Method>("wild_mode_entry") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings(WILD_ENTRY_MARKER)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: wild mode entry not unique")
        }?.takeIf { isZeroParamBool(it) }
        wildBoostPropMethod = optionalMember<Method>("wild_boost_prop") { bridge ->
            bridge.findMethod {
                matcher {
                    addEqString(WILD_PROP_MARKER)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: wild boost prop method not unique")
        }?.takeIf { isZeroParamBool(it) }
        return wildModeEntryMethod != null || wildBoostPropMethod != null
    }

    override fun init() {
        var mounted = 0
        wildModeEntryMethod?.let { method ->
            safeBefore(method, "wild_mode_entry") { param -> param.setResultValue(true) }
            mounted++
        }
        wildBoostPropMethod?.let { method ->
            safeBefore(method, "wild_boost_prop") { param -> param.setResultValue(true) }
            mounted++
        }
        if (mounted == 0) throw IllegalStateException("$tag: no wild mode method mounted")
    }

    private fun isZeroParamBool(method: Method): Boolean =
        SignaturePolicy.isZeroParamBoolean(method.returnType, method.parameterTypes.size, Modifier.isAbstract(method.modifiers))

    companion object {
        private const val WILD_ENTRY_MARKER = "isSupportWildMode call stack:"
        private const val WILD_PROP_MARKER = "support_wild_boost"
    }
}

/**
 * 移除宏黑名单：仅保留参考前两段安全规则（读取黑名单列表返回空 ArrayList、判定方法返回 false）。
 * 剔除参考第 3 段对 2/3 参方法无差别返回 true 的粗暴改写，避免非 boolean 方法拆箱/类型转换崩溃。
 */
class MacroBlacklistRemoveHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_MACRO_BLACKLIST_REMOVE

    override fun useDexKit(): Boolean = true

    private var blacklistListMethod: Method? = null
    private var blacklistCheckMethod: Method? = null

    override fun initDexKit(): Boolean {
        blacklistListMethod = optionalMember<Method>("macro_black_list_reader") { bridge ->
            bridge.findMethod {
                matcher {
                    addEqString(MACRO_BLACKLIST_PREF)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: macro blacklist list reader not unique")
        }?.takeIf { MacroPolicy.isSafeListProvider(it.returnType, it.parameterTypes.size) }
        blacklistCheckMethod = optionalMember<Method>("macro_black_list_checker") { bridge ->
            bridge.findMethod {
                matcher {
                    returnType(Boolean::class.javaPrimitiveType!!)
                    addInvoke {
                        addEqString(MACRO_BLACKLIST_PREF)
                        paramCount(0)
                    }
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: macro blacklist checker not unique")
        }?.takeIf { MacroPolicy.isSafeBooleanChecker(it.returnType, Modifier.isAbstract(it.modifiers)) }
        return blacklistListMethod != null && blacklistCheckMethod != null
    }

    override fun init() {
        var mounted = 0
        blacklistListMethod?.let { method ->
            safeBefore(method, "macro_black_list_reader") { param ->
                param.setResultValue(ArrayList<String>())
            }
            mounted++
        }
        blacklistCheckMethod?.let { method ->
            safeBefore(method, "macro_black_list_checker") { param ->
                param.setResultValue(false)
            }
            mounted++
        }
        if (mounted == 0) throw IllegalStateException("$tag: no macro blacklist method mounted")
    }

    companion object {
        private const val MACRO_BLACKLIST_PREF = "pref_gb_unsupport_macro_apps"
    }
}

/** 准星辅助解锁：`CollimatorUtils` 中唯一的 `boolean(String)` 支持判定方法返回 true。 */
class GameCrosshairHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_GAME_CROSSHAIR

    override fun useDexKit(): Boolean = true

    private var crosshairSupportMethod: Method? = null

    override fun initDexKit(): Boolean {
        crosshairSupportMethod = optionalMember<Method>("crosshair_support_method") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        addEqString(CROSSHAIR_CLASS_MARKER)
                    }
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramTypes("java.lang.String")
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: crosshair support method not unique")
        }?.takeIf {
            SignaturePolicy.isSingleStringParamBoolean(it.returnType, it.parameterTypes.toList(), Modifier.isAbstract(it.modifiers))
        }
        return crosshairSupportMethod != null
    }

    override fun init() {
        val method = crosshairSupportMethod ?: throw IllegalStateException("$tag: crosshair method missing")
        safeBefore(method, "crosshair_support_method") { param -> param.setResultValue(true) }
    }

    companion object {
        private const val CROSSHAIR_CLASS_MARKER = "gb_game_collimator_status"
    }
}

/**
 * 禁止移除息屏挂机：`remove_screen_off_hold_on` FeatureParser 开关为 true 时工具箱会移除息屏挂机入口，
 * 因此让该标志读取方法返回 false（保留息屏挂机功能），非 true。
 */
class ScreenHoldOnKeepHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_SCREEN_HOLD_ON

    override fun useDexKit(): Boolean = true

    private var removeFlagMethod: Method? = null

    override fun initDexKit(): Boolean {
        removeFlagMethod = optionalMember<Method>("screen_off_hold_on_flag") { bridge ->
            bridge.findMethod {
                matcher {
                    addEqString(SCREEN_HOLD_ON_PROP)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: screen hold on remove flag not unique")
        }?.takeIf {
            SignaturePolicy.isZeroParamBoolean(it.returnType, it.parameterTypes.size, Modifier.isAbstract(it.modifiers))
        }
        return removeFlagMethod != null
    }

    override fun init() {
        val method = removeFlagMethod ?: throw IllegalStateException("$tag: screen hold on flag missing")
        safeBefore(method, "screen_off_hold_on_flag") { param -> param.setResultValue(false) }
    }

    companion object {
        private const val SCREEN_HOLD_ON_PROP = "remove_screen_off_hold_on"
    }
}
