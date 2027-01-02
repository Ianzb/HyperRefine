/*
 * Adapted from HyperOSKeyboardFix 1.6.0 (https://github.com/HMQYHM/HyperOSKeyboardFix)
 * Copyright (C) 2026 HMQYHM
 * Modified for HyperRefine in 2027-01. See NOTICE.md and LICENSES/HyperOSKeyboardFix.txt.
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package cn.ianzb.hyperrefine.hook.keyboard

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * HyperOS 键盘助手 system_server 侧总入口。
 *
 * 主开关在系统服务启动时决定是否安装；按键模式、白名单、输入法衔接与通知设置由
 * 偏好监听实时刷新，修改后无需重启 system_server。
 */
class KeyboardAssistantHook : BaseHook() {
    override val key: String = KeyboardKeys.ENABLED

    override fun init() {
        KeyboardRuntime.setClassLoader(target.classLoader)
        KeyboardConfig.start()
        val directInstalled = KeyboardDirectHook.install()
        val compatibilityInstalled = KeyboardPolicyHook.install()
        if (!directInstalled && !compatibilityInstalled) {
            throw IllegalStateException(
                "$tag: no keyboard assistant hook installed (direct=$directInstalled, compatibility=$compatibilityInstalled)",
            )
        }
        AutoImeController.initialize()
        HookHelper.log(
            "$tag: installed direct=$directInstalled compatibility=$compatibilityInstalled",
        )
    }
}
