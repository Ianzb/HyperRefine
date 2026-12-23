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
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData

/** 视频工具箱能力查询方法的两跳调用特征匹配（纯 Kotlin 泛型实现，可 JVM 单测）。 */
internal object VideoCapabilityPolicy {
    /**
     * 判断起点方法是否通过「起点 -> 一跳方法 h -> 二跳方法 g」引用 [needle] 字符串，
     * 其中 h 自身不直接以字符串字面量持有 [needle]（排除仅做列表读取的一层包装方法，只取外层能力判定）。
     */
    fun <T> matchesTwoHopStringReader(
        directNodes: Iterable<T>,
        childrenOf: (T) -> Iterable<T>,
        stringsOf: (T) -> Collection<String>,
        nodeKeyOf: (T) -> Any,
        needle: String,
    ): Boolean {
        val seenFirst = HashSet<Any>()
        for (first in directNodes) {
            val key = nodeKeyOf(first)
            if (!seenFirst.add(key)) continue
            if (needle in stringsOf(first)) {
                // 一跳节点自身直接引用字符串属于列表读取包装层，继续由其它一跳分支判断
                continue
            }
            for (second in childrenOf(first)) {
                if (needle in stringsOf(second)) return true
            }
        }
        return false
    }
}

private object FrcCapabilityResolver {
    const val FRC_CLASS_STRING = "ro.vendor.media.video.frc.support"
    const val AIS_SUPPORT_STRING = "debug.config.media.video.ais.support"
    const val FRC_APPS_PREF = "pref_vtb_support_frc_apps"
    const val VPP_APPS_PREF = "pref_vtb_support_vpp_apps"
    const val DIVISION_APPS_PREF = "pref_vtb_support_division_apps"

    fun findCapabilityByAppList(bridge: DexKitBridge, listPrefKey: String): MethodData? {
        val candidates = bridge.findMethod {
            matcher {
                declaredClass {
                    addEqString(FRC_CLASS_STRING)
                }
                returnType(Boolean::class.javaPrimitiveType!!)
                paramTypes("java.lang.String")
                paramCount(1)
            }
        }
        val matches = candidates.filter { md ->
            !Modifier.isAbstract(md.modifiers) && VideoCapabilityPolicy.matchesTwoHopStringReader(
                directNodes = md.invokes,
                childrenOf = { it.invokes },
                stringsOf = { it.usingStrings },
                nodeKeyOf = { it.descriptor },
                needle = listPrefKey,
            )
        }
        return matches.singleOrNull()
    }

    fun findAisSupportMethod(bridge: DexKitBridge): MethodData? {
        val candidates = bridge.findMethod {
            matcher {
                declaredClass {
                    addEqString(FRC_CLASS_STRING)
                }
                usingEqStrings(AIS_SUPPORT_STRING)
                returnType(Boolean::class.javaPrimitiveType!!)
                paramCount(0)
            }
        }
        return candidates.filter { !Modifier.isAbstract(it.modifiers) }.singleOrNull()
    }
}

/** 新版视频工具箱/影院自定义模式支持判定（`TheatreModeUtils` 中引用常量 32 的唯一 `boolean` 方法）。 */
class VideoNewToolboxHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_VIDEO_NEW_TOOLBOX

    override fun useDexKit(): Boolean = true

    private var theatreSupportMethod: Method? = null

    override fun initDexKit(): Boolean {
        theatreSupportMethod = optionalMember<Method>("vb_video_mode_method") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings("TheatreModeUtils")
                    usingNumbers(32)
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: TheatreModeUtils support method not unique")
        }?.takeIf {
            SignaturePolicy.isZeroParamBoolean(it.returnType, it.parameterTypes.size, Modifier.isAbstract(it.modifiers))
        }
        return theatreSupportMethod != null
    }

    override fun init() {
        val method = theatreSupportMethod ?: throw IllegalStateException("$tag: theatre support method missing")
        safeBefore(method, "vb_video_mode_method") { param -> param.setResultValue(true) }
    }
}

/** 动态画面补偿（MEMC / FRC）：定位 FRC 工具类中按 `pref_vtb_support_frc_apps` 列表判定的两跳能力方法返回 true。 */
class VideoMemcHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_VIDEO_MEMC

    override fun useDexKit(): Boolean = true

    private var memcSupportMethod: Method? = null

    override fun initDexKit(): Boolean {
        memcSupportMethod = optionalMember<Method>("memc_frc_app_support") { bridge ->
            FrcCapabilityResolver.findCapabilityByAppList(bridge, FrcCapabilityResolver.FRC_APPS_PREF)
                ?: throw IllegalStateException("$tag: MEMC capability method not unique")
        }?.takeIf {
            SignaturePolicy.isSingleStringParamBoolean(it.returnType, it.parameterTypes.toList(), Modifier.isAbstract(it.modifiers))
        }
        return memcSupportMethod != null
    }

    override fun init() {
        val method = memcSupportMethod ?: throw IllegalStateException("$tag: MEMC method missing")
        safeBefore(method, "memc_frc_app_support") { param -> param.setResultValue(true) }
    }
}

/** 影像轮廓增强（VPP）：定位 FRC/VPP 工具类中按 `pref_vtb_support_vpp_apps` 列表判定的两跳能力方法返回 true。 */
class VideoContourHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_VIDEO_CONTOUR

    override fun useDexKit(): Boolean = true

    private var contourSupportMethod: Method? = null

    override fun initDexKit(): Boolean {
        contourSupportMethod = optionalMember<Method>("contour_vpp_app_support") { bridge ->
            FrcCapabilityResolver.findCapabilityByAppList(bridge, FrcCapabilityResolver.VPP_APPS_PREF)
                ?: throw IllegalStateException("$tag: contour VPP capability method not unique")
        }?.takeIf {
            SignaturePolicy.isSingleStringParamBoolean(it.returnType, it.parameterTypes.toList(), Modifier.isAbstract(it.modifiers))
        }
        return contourSupportMethod != null
    }

    override fun init() {
        val method = contourSupportMethod ?: throw IllegalStateException("$tag: contour method missing")
        safeBefore(method, "contour_vpp_app_support") { param -> param.setResultValue(true) }
    }
}

/**
 * 极清播放（VideoDivision / AIS）：`ultra_clear_playback_switch` 列表项模型可见性查询设备 AIS 支持方法、
 * 列表收录查询按 `pref_vtb_support_division_apps` 判定的两跳能力方法，两者都改为 true。
 */
class VideoUltraClearHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_VIDEO_ULTRA_CLEAR

    override fun useDexKit(): Boolean = true

    private var ultraAppSupportMethod: Method? = null
    private var ultraAisSupportMethod: Method? = null

    override fun initDexKit(): Boolean {
        ultraAppSupportMethod = optionalMember<Method>("ultra_clear_division_app_support") { bridge ->
            FrcCapabilityResolver.findCapabilityByAppList(bridge, FrcCapabilityResolver.DIVISION_APPS_PREF)
                ?: throw IllegalStateException("$tag: ultra clear app support method not unique")
        }?.takeIf {
            SignaturePolicy.isSingleStringParamBoolean(it.returnType, it.parameterTypes.toList(), Modifier.isAbstract(it.modifiers))
        }
        ultraAisSupportMethod = optionalMember<Method>("ultra_clear_ais_support") { bridge ->
            FrcCapabilityResolver.findAisSupportMethod(bridge)
                ?: throw IllegalStateException("$tag: AIS support method not unique")
        }?.takeIf {
            SignaturePolicy.isZeroParamBoolean(it.returnType, it.parameterTypes.size, Modifier.isAbstract(it.modifiers))
        }
        return ultraAppSupportMethod != null && ultraAisSupportMethod != null
    }

    override fun init() {
        val appMethod = ultraAppSupportMethod ?: throw IllegalStateException("$tag: ultra app method missing")
        val aisMethod = ultraAisSupportMethod ?: throw IllegalStateException("$tag: AIS method missing")
        safeBefore(appMethod, "ultra_clear_division_app_support") { param -> param.setResultValue(true) }
        safeBefore(aisMethod, "ultra_clear_ais_support") { param -> param.setResultValue(true) }
    }
}
