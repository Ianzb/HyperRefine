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

/**
 * 美颜页解锁（三项独立子开关）：
 * - [BeautyFaceUnlockHook]：视频通话美颜支持判定（`BeautySettingsFragment` 移除 `category_key_beauty_face` 的谓词），
 *   含 `persist.vendor.vcb.ability` 与 `taoyao` 字符串的 0 参 boolean 方法。
 * - [BeautyPrivacyUnlockHook]：隐私替身摄像头支持判定（`category_key_beauty_privacy` 移除谓词链），
 *   0 参 boolean 调用方（`U()`）返回 true + `persist.sys.privacy_camera` setter（`Y0(boolean)`）首参强制 true。
 * - [BeautyPcUnlockHook]：人像居中/电脑美颜支持判定（`category_key_beauty_pc` 移除谓词），
 *   含 `persist.vendor.camera.facetracker.support` 的 0 参 boolean 方法（`e0()`）返回 true。
 *
 * `BEAUTY_LIGHT` 未落地：当前版本 `category_key_beauty_light` 支持谓词 `Lp8/i.P()Z` 已是硬编码 `const/4 1; return`，
 * 唯一控制 `preference_key_beauty_auto_light` 的 `taoyao` 判定是机型判断（`DeviceUtils` `Build.DEVICE == "taoyao"`），
 * 强改它会同时改变亮度算法分支并隐藏补光灯图标，无独立可靠的补光能力锚点。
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
