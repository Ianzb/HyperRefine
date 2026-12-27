/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.lbe

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class LbeLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(LbeKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            LbeClipboardToastHook(),
            HookPrefs.getBoolean(LbeKeys.TOAST_CLIPBOARD_USAGE, false),
        )
        initHook(
            BlockRemoveAutoStartHook(),
            HookPrefs.getBoolean(LbeKeys.BLOCK_REMOVE_AUTO_STARTUP, false),
        )
    }
}
