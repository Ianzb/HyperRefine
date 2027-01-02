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

import android.content.ComponentName
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** 前台应用包名：1 秒缓存供直通模式热路径读取，策略模式按需实时查询。 */
internal object KeyboardForeground {
    @Volatile
    private var cachedPackage: String? = null

    @Volatile
    private var getServiceMethod: Method? = null

    @Volatile
    private var focusedRootTaskMethod: Method? = null

    private val reported = ConcurrentHashMap.newKeySet<String>()

    fun currentPackage(): String? = cachedPackage

    fun updatePackage(packageName: String?) {
        cachedPackage = packageName
    }

    fun lookupPackage(): String? = try {
        val activityTaskManager = KeyboardRuntime.findClass("android.app.ActivityTaskManager")
        val getService = getServiceMethod ?: activityTaskManager
            .getMethod("getService")
            .also { getServiceMethod = it }
        val service = getService.invoke(null) ?: return null
        val getFocusedRootTask = focusedRootTaskMethod ?: service.javaClass
            .getMethod("getFocusedRootTaskInfo")
            .also { focusedRootTaskMethod = it }
        val taskInfo = getFocusedRootTask.invoke(service) ?: return null
        (Reflect.getObjectField(taskInfo, "topActivity") as? ComponentName)?.packageName
    } catch (error: Throwable) {
        val key = error.javaClass.name
        if (reported.add(key)) {
            HookHelper.log("keyboard: foreground lookup failed", error)
        }
        null
    }
}
