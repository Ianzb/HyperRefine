/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.assistant

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 智能助理「禁止使用精简版」独立 Load（主会话注册到 `HookEntryRegistry`）。
 */
class AssistantDisableLiteLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf("com.miui.personalassistant")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != "com.miui.personalassistant" || target.isSystemServer) return
        initHook(
            AssistantDisableLiteHook(),
            HookPrefs.getBoolean(AssistantExtraKeys.DISABLE_LITE, false),
        )
    }
}
