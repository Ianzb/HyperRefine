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
import cn.ianzb.hyperrefine.hook.systemui.plugin.SystemUiPluginBridge
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter

/**
 * 插件侧 `miui.systemui.util.VolumeUtils.getMEDIA_VOL_STEPS()` after 兜底返回设定阶数。
 *
 * `MEDIA_VOL_STEPS` 与 `MEDIA_VOL_STEPS_IS_15` 在当前 ROM 均为 `static final`（`0x001a` / `0x0019`），
 * 严禁反射写入；由 SystemUI 进程 `SystemProperties.getInt` hook 在 `VolumeUtils.<clinit>` 首次加载前
 * 返回设定值，使其自然初始化为 `MEDIA_VOL_STEPS = steps`、`MEDIA_VOL_STEPS_IS_15 = (steps == 15)` = false。
 * 插件内 `getMEDIA_VOL_STEPS()` 实测无直接调用点，本方法仅作兜底，经插件桥在音量/磁贴/控制中心插件内挂载，
 * 回调实时读取开关与阶数，UI `showStatus=false`。
 */
class MediaVolumeStepsPluginHook : BaseHook() {

    override val key: String = MediaVolumeStepsKeys.MASTER

    override fun init() {
        val loader = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val registered = SystemUiPluginBridge.register(
            loader = loader,
            key = "a2_media_volume_steps_plugin",
            componentMatcher = { MediaVolumeStepsPolicy.isSupportedPluginComponent(it) },
            oncePerLoader = true,
            action = { _, pluginCl -> installInPlugin(pluginCl) },
        )
        if (!registered) throw IllegalStateException("$tag: SystemUiPluginBridge register failed")
    }

    private fun installInPlugin(pluginCl: ClassLoader) {
        val volumeUtilsCls = findClassOrNull(VOLUME_UTILS_CLASS, pluginCl) ?: return
        val getStepsMethod = volumeUtilsCls.methodOrNull("getMEDIA_VOL_STEPS")
            ?: throw NoSuchMethodException("$tag: VolumeUtils.getMEDIA_VOL_STEPS() missing")
        check(MediaVolumeStepsPolicy.isGetMediaStepsMethod(getStepsMethod)) {
            "$tag: unexpected getMEDIA_VOL_STEPS signature"
        }

        safeAfter(getStepsMethod, "$tag.getMEDIA_VOL_STEPS") { param ->
            if (!MediaVolumeStepsKeys.isEnabled()) return@safeAfter
            param.result = MediaVolumeStepsKeys.currentSteps()
        }
    }

    companion object {
        private const val VOLUME_UTILS_CLASS = "miui.systemui.util.VolumeUtils"
    }
}
