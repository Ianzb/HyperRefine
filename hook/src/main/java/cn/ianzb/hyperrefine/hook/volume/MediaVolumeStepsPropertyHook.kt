/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.volume

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object MediaVolumeStepsPolicy {
    const val PROPERTY_MEDIA_VOL_STEPS: String = "ro.config.media_vol_steps"

    private val SUPPORTED_PLUGIN_COMPONENTS: Set<String> = setOf(
        "miui.systemui.volume.VolumeDialogPlugin",
        "miui.systemui.quicksettings.LocalMiuiQSTilePlugin",
        "miui.systemui.controlcenter.MiuiControlCenter",
    )

    fun isSupportedPluginComponent(componentClassName: String?): Boolean =
        componentClassName != null && componentClassName in SUPPORTED_PLUGIN_COMPONENTS

    /**
     * 与参考 `VolumeMediaSteps` 一致：只匹配属性名且设定阶数 `steps > 15`，不检查 `defaultValue`（args[1]）。
     */
    fun shouldOverrideProperty(propKey: String?, steps: Int): Boolean =
        propKey == PROPERTY_MEDIA_VOL_STEPS && steps > MediaVolumeStepsKeys.MIN_STEPS

    fun isGetIntPropertyMethod(method: Method?): Boolean =
        method != null &&
            method.name == "getInt" &&
            Modifier.isStatic(method.modifiers) &&
            method.returnType.name == "int" &&
            method.parameterTypes.map { it.name } == listOf("java.lang.String", "int")

    fun isGetMediaStepsMethod(method: Method?): Boolean =
        method != null &&
            method.name == "getMEDIA_VOL_STEPS" &&
            method.returnType.name == "int" &&
            method.parameterTypes.isEmpty()
}

/**
 * 在目标进程拦截 `android.os.SystemProperties.getInt(String, int)`，为 `ro.config.media_vol_steps`
 * 返回当前设定阶数。挂载前只校验静态方法签名（兼容 `system_server` 与 SystemUI，不使用 DexKit）。
 * 开关与阶数在回调中实时读取 `MediaVolumeStepsKeys.isEnabled()` / `currentSteps()`，不反射写任何静态字段。
 */
class MediaVolumeStepsPropertyHook : BaseHook() {

    override val key: String = MediaVolumeStepsKeys.MASTER

    override fun init() {
        val sysPropCls = findClassOrNull(SYSTEM_PROPERTIES_CLASS, target.classLoader)
            ?: findClassOrNull(SYSTEM_PROPERTIES_CLASS, null)
            ?: throw ClassNotFoundException(SYSTEM_PROPERTIES_CLASS)
        val getIntMethod = sysPropCls.methodOrNull(
            "getInt",
            String::class.java,
            Int::class.javaPrimitiveType!!,
        ) ?: throw NoSuchMethodException("$tag: SystemProperties.getInt(String, int) missing")
        check(MediaVolumeStepsPolicy.isGetIntPropertyMethod(getIntMethod)) {
            "$tag: unexpected SystemProperties.getInt signature"
        }

        safeBefore(getIntMethod, "$tag.SystemProperties.getInt") { param ->
            if (!MediaVolumeStepsKeys.isEnabled()) return@safeBefore
            val propKey = param.args.getOrNull(0) as? String
            val steps = MediaVolumeStepsKeys.currentSteps()
            if (MediaVolumeStepsPolicy.shouldOverrideProperty(propKey, steps)) {
                param.setResultValue(steps)
            }
        }
    }

    companion object {
        private const val SYSTEM_PROPERTIES_CLASS = "android.os.SystemProperties"
    }
}
