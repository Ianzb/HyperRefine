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
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.luckypray.dexkit.query.enums.MatchType

/**
 * 美颜页解锁（三项独立子开关）：
 * - [BeautyFaceUnlockHook]：视频通话美颜支持判定（`BeautySettingsFragment` 移除 `category_key_beauty_face` 的谓词），
 *   含 `persist.vendor.vcb.ability` 与 `taoyao` 字符串的 0 参 boolean 方法。
 * - [BeautyPrivacyUnlockHook]：隐私替身摄像头支持判定（`category_key_beauty_privacy` 移除谓词链），
 *   0 参 boolean 调用方（`U()`）返回 true + `persist.sys.privacy_camera` setter（`Y0(boolean)`）首参强制 true。
 * - [BeautyPcUnlockHook]：人像居中/电脑美颜支持判定（`category_key_beauty_pc` 移除谓词），
 *   含 `persist.vendor.camera.facetracker.support` 的 0 参 boolean 方法（`e0()`）返回 true。
 *
 * - [BeautyLightUnlockHook]：智能调节补光灯亮度解锁（[BeautyLightUnlockHook]）。补光智能调节门控 `w8.d.j()`
 *   原本返回 `isTaoyao && n()`，改为返回原生物理补光谓词 `n()`（含 `pref_support_front_light` 与当前应用补光能力位），
 *   并按 `preference_key_beauty_auto_light` 保留设置页原生复选框；不全局改机型判断，避免亮度公式与图标分支外溢。
 */

/** 隐私替身 setter 首参处理的纯逻辑：仅当首参确为 Boolean 时返回 true 供 `setArg(0, it)`。 */
internal object BeautyPrivacyPolicy {
    fun forcedBooleanArg(currentFirstArg: Any?): Boolean? =
        if (currentFirstArg is Boolean) true else null
}

class BeautyFaceUnlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BEAUTY_FACE

    override fun useDexKit(): Boolean = true

    private var faceSupportMethod: Method? = null

    override fun initDexKit(): Boolean {
        faceSupportMethod = optionalMember<Method>("beauty_face_support_method") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("persist.vendor.vcb.ability", "taoyao")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: beauty face support method not unique")
        }?.takeIf {
            SignaturePolicy.isZeroParamBoolean(
                returnType = it.returnType,
                paramCount = it.parameterTypes.size,
                isAbstract = Modifier.isAbstract(it.modifiers),
            )
        }
        return faceSupportMethod != null
    }

    override fun init() {
        val method = faceSupportMethod ?: throw IllegalStateException("$tag: beauty face method missing")
        safeBefore(method, "beauty_face_support") { param -> param.setResultValue(true) }
    }
}

class BeautyPrivacyUnlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BEAUTY_PRIVACY

    override fun useDexKit(): Boolean = true

    private var privacySupportGetter: Method? = null
    private var privacyPropSetter: Method? = null

    override fun initDexKit(): Boolean {
        privacySupportGetter = optionalMember<Method>("privacy_support_getter") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        usingEqStrings(PRIVACY_CAMERA_PROP)
                    }
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                    addInvoke {
                        returnType(Void.TYPE)
                        paramTypes("boolean")
                        addEqString(PRIVACY_CAMERA_PROP)
                    }
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: privacy support getter not unique")
        }?.takeIf {
            SignaturePolicy.isZeroParamBoolean(
                returnType = it.returnType,
                paramCount = it.parameterTypes.size,
                isAbstract = Modifier.isAbstract(it.modifiers),
            )
        }

        privacyPropSetter = optionalMember<Method>("privacy_prop_setter") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings(PRIVACY_CAMERA_PROP)
                    returnType(Void.TYPE)
                    paramTypes("boolean")
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: privacy prop setter not unique")
        }?.takeIf {
            it.returnType == Void.TYPE &&
                it.parameterTypes.size == 1 &&
                it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                !Modifier.isAbstract(it.modifiers)
        }

        // 两个方法缺一不可：保证要么全部挂载成功，要么 initDexKit 失败整项标记失败。
        return privacySupportGetter != null && privacyPropSetter != null
    }

    override fun init() {
        val getter = privacySupportGetter ?: throw IllegalStateException("$tag: privacy getter missing")
        val setter = privacyPropSetter ?: throw IllegalStateException("$tag: privacy setter missing")

        safeBefore(getter, "privacy_support_getter") { param ->
            param.setResultValue(true)
        }
        safeBefore(setter, "privacy_prop_setter") { param ->
            val forced = BeautyPrivacyPolicy.forcedBooleanArg(param.args.getOrNull(0))
            if (forced != null) {
                param.setArg(0, forced)
            }
        }
    }

    companion object {
        private const val PRIVACY_CAMERA_PROP = "persist.sys.privacy_camera"
    }
}

class BeautyPcUnlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BEAUTY_PC

    override fun useDexKit(): Boolean = true

    private var pcSupportMethod: Method? = null

    override fun initDexKit(): Boolean {
        pcSupportMethod = optionalMember<Method>("beauty_pc_support_method") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("persist.vendor.camera.facetracker.support")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: beauty pc support method not unique")
        }?.takeIf {
            SignaturePolicy.isZeroParamBoolean(
                returnType = it.returnType,
                paramCount = it.parameterTypes.size,
                isAbstract = Modifier.isAbstract(it.modifiers),
            )
        }
        return pcSupportMethod != null
    }

    override fun init() {
        val method = pcSupportMethod ?: throw IllegalStateException("$tag: beauty pc method missing")
        safeBefore(method, "beauty_pc_support") { param -> param.setResultValue(true) }
    }
}

internal object BeautyLightPolicy {
    const val AUTO_LIGHT_PREF_KEY = "preference_key_beauty_auto_light"
    const val SUPPORT_FRONT_LIGHT_PREF = "pref_support_front_light"

    fun shouldKeepRemovedPref(prefKey: String?, supportFrontLight: Boolean?, enabled: Boolean): Boolean =
        enabled && prefKey == AUTO_LIGHT_PREF_KEY && supportFrontLight == true
}

/**
 * 解锁原生「智能调节补光灯亮度」。
 *
 * 补光智能调节门控 `j()` 同时控制工具箱 `LightView` 中 `fl_auto_light` 行显隐与温度观察器启动条件 `p()`；
 * 将其返回值改为本实例物理补光谓词 `n()`，并拦截设置页移除 `preference_key_beauty_auto_light`（仅在
 * `pref_support_front_light` 为 true 时保留）。关闭开关时主动调用 `Q1()` 移除已在运行的 5 秒温度观察回调，
 * 不改动 `sp_auto_change_brightness` 等用户偏好。
 */
class BeautyLightUnlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BEAUTY_LIGHT

    override fun useDexKit(): Boolean = true

    private var gateMethod: Method? = null
    private var physicalSupportMethod: Method? = null
    private var prefBoolGetterMethod: Method? = null
    private var stopObserverMethod: Method? = null

    override fun initDexKit(): Boolean {
        gateMethod = findClassZeroBoolean("light_auto_gate_method", LIGHT_CLASS_ANCHOR) { caller ->
            caller.declaredClass { usingEqStrings(LIGHT_CLASS_ANCHOR) }
            caller.paramCount(0)
            caller.returnType(Boolean::class.javaPrimitiveType!!)
        }
        physicalSupportMethod = findClassZeroBoolean("light_physical_support_method", LIGHT_CLASS_ANCHOR) { caller ->
            caller.declaredClass { usingEqStrings(LIGHT_CLASS_ANCHOR) }
            caller.paramTypes("int")
            caller.paramCount(1)
            caller.returnType(Void.TYPE)
        }

        prefBoolGetterMethod = optionalMember<Method>("preference_store_bool_getter") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("default", "GET")
                    paramTypes("java.lang.String", "boolean")
                    paramCount(2)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC, MatchType.Equals)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: preference_store_bool_getter not unique")
        }?.takeIf {
            it.returnType == Boolean::class.javaPrimitiveType &&
                it.parameterTypes.contentEquals(arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!)) &&
                Modifier.isPublic(it.modifiers) &&
                Modifier.isStatic(it.modifiers) &&
                !Modifier.isAbstract(it.modifiers)
        }

        stopObserverMethod = optionalMember<Method>("conversation_stop_light_observer") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("never register temperature observer.")
                    paramCount(0)
                    returnType(Void.TYPE)
                    modifiers(Modifier.PUBLIC, MatchType.Equals)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: conversation_stop_light_observer not unique")
        }?.takeIf {
            it.returnType == Void.TYPE &&
                it.parameterTypes.isEmpty() &&
                Modifier.isPublic(it.modifiers) &&
                !Modifier.isStatic(it.modifiers) &&
                !Modifier.isAbstract(it.modifiers)
        }

        val gate = gateMethod
        val support = physicalSupportMethod
        return gate != null && support != null &&
            gate.declaringClass == support.declaringClass && gate != support &&
            prefBoolGetterMethod != null && stopObserverMethod != null
    }

    override fun init() {
        val gate = gateMethod ?: throw IllegalStateException("$tag: light auto gate missing")
        val physical = physicalSupportMethod ?: throw IllegalStateException("$tag: physical light support missing")
        val prefBoolGetter = prefBoolGetterMethod ?: throw IllegalStateException("$tag: pref bool getter missing")
        val stopObserver = stopObserverMethod ?: throw IllegalStateException("$tag: stop observer missing")

        val loader = target.classLoader
        val preferenceClass = Class.forName("androidx.preference.Preference", false, loader)
        val groupClass = Class.forName("androidx.preference.PreferenceGroup", false, loader)
        val removePreference = groupClass.methodOrNull("removePreference", preferenceClass)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType && !Modifier.isAbstract(it.modifiers) }
            ?: throw IllegalStateException("$tag: removePreference missing")
        val getKey = preferenceClass.methodOrNull("getKey")
            ?.takeIf { it.returnType == String::class.java }
            ?: throw IllegalStateException("$tag: Preference.getKey missing")

        val managerClass = stopObserver.declaringClass
        val managerGetter = managerClass.declaredMethods.filter {
            Modifier.isStatic(it.modifiers) && it.parameterTypes.isEmpty() && it.returnType == managerClass
        }.singleOrNull() ?: throw IllegalStateException("$tag: ConversationManager singleton getter missing")

        safeBefore(gate, "beauty_light_auto_gate") { param ->
            if (!HookPrefs.getBoolean(key, false)) return@safeBefore
            val receiver = param.thisObject ?: return@safeBefore
            val support = runCatching { physical.invoke(receiver) as? Boolean }.getOrNull()
                ?: return@safeBefore
            param.setResultValue(support)
        }

        safeBefore(removePreference, "beauty_light_keep_pref") { param ->
            if (!HookPrefs.getBoolean(key, false)) return@safeBefore
            val pref = param.args.getOrNull(0) ?: return@safeBefore
            val prefKey = runCatching { getKey.invoke(pref) as? String }.getOrNull()
            if (prefKey != BeautyLightPolicy.AUTO_LIGHT_PREF_KEY) return@safeBefore
            val supportFrontLight = runCatching {
                prefBoolGetter.invoke(null, BeautyLightPolicy.SUPPORT_FRONT_LIGHT_PREF, false) as? Boolean
            }.getOrNull()
            if (BeautyLightPolicy.shouldKeepRemovedPref(prefKey, supportFrontLight, true)) {
                param.setResultValue(false)
            }
        }

        runCatching {
            HookPrefs.registerListener {
                if (!HookPrefs.getBoolean(key, false)) {
                    runCatching {
                        val instance = managerGetter.invoke(null) ?: return@runCatching
                        stopObserver.invoke(instance)
                    }
                }
            }
        }
    }

    private fun findClassZeroBoolean(
        memberKey: String,
        anchorString: String,
        callerSpec: (org.luckypray.dexkit.query.matchers.MethodMatcher) -> Unit,
    ): Method? = optionalMember<Method>(memberKey) { bridge ->
        bridge.findMethod {
            matcher {
                declaredClass { usingEqStrings(anchorString) }
                paramCount(0)
                returnType(Boolean::class.javaPrimitiveType!!)
                modifiers(Modifier.PUBLIC or Modifier.FINAL, MatchType.Equals)
                addCaller(callerSpec)
            }
        }.singleOrNull() ?: throw IllegalStateException("$tag: $memberKey not unique")
    }?.takeIf {
        SignaturePolicy.isZeroParamBoolean(
            returnType = it.returnType,
            paramCount = it.parameterTypes.size,
            isAbstract = Modifier.isAbstract(it.modifiers),
        ) &&
            !Modifier.isStatic(it.modifiers) &&
            it.modifiers and Modifier.FINAL != 0 &&
            it.modifiers and Modifier.PUBLIC != 0
    }

    private companion object {
        const val LIGHT_CLASS_ANCHOR = "updatePhysicalLightEnhanceProp - open : "
    }
}
