/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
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
 */
package cn.ianzb.hyperrefine.hook.intentresolver

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

internal object SharePanelStylePolicy {

    /** 返回 true / false 覆盖官方结果；null 表示保留官方结果。 */
    fun resolveOverride(style: String?): Boolean? = when (style) {
        IntentResolverKeys.STYLE_AOSP -> true
        IntentResolverKeys.STYLE_MIUI -> false
        else -> null
    }
}

/** 分享面板使用 AOSP 或 MIUI 样式；回调内实时读取配置。 */
class SharePanelStyleHook : BaseHook() {

    override val key: String = IntentResolverKeys.SHARE_PANEL_STYLE

    override fun init() {
        val loader = target.classLoader
            ?: throw IllegalStateException("$tag: intentresolver classLoader is null")
        val stubClass = findClassOrNull(STUB_CLASS, loader)
            ?: throw IllegalStateException("$tag: $STUB_CLASS not found")
        val useAospVersion = stubClass.methodOrNull(USE_AOSP_VERSION_METHOD)
            ?: throw IllegalStateException("$tag: $STUB_CLASS.$USE_AOSP_VERSION_METHOD not found")
        check(
            useAospVersion.parameterTypes.isEmpty() &&
                useAospVersion.returnType == Boolean::class.javaPrimitiveType &&
                !Modifier.isAbstract(useAospVersion.modifiers)
        ) {
            "$tag: unexpected $USE_AOSP_VERSION_METHOD signature"
        }

        safeBefore(useAospVersion, "$tag.$USE_AOSP_VERSION_METHOD") { param ->
            val style = HookPrefs.getString(
                IntentResolverKeys.SHARE_PANEL_STYLE,
                IntentResolverKeys.STYLE_DEFAULT,
            )
            SharePanelStylePolicy.resolveOverride(style)?.let { param.setResultValue(it) }
        }
    }

    companion object {
        private const val STUB_CLASS = "com.android.intentresolver.ApplicationStubImpl"
        private const val USE_AOSP_VERSION_METHOD = "useAospVersion"
    }
}
