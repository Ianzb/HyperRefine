/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget

/**
 * 电量与性能（`com.miui.powerkeeper`）GMS Doze 修复独立 Load（主会话注册）。
 */
class PowerKeeperGmsDozeLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf("com.miui.powerkeeper")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != "com.miui.powerkeeper" || target.isSystemServer) return
        initHook(
            GmsDozePowerKeeperHook(),
            GmsDozeFixKeys.isPowerKeeperEnabled(),
        )
    }
}
