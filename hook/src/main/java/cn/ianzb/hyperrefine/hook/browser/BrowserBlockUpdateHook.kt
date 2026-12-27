/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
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
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.browser

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed

/**
 * 屏蔽浏览器内置的检查更新任务。
 *
 * `XiaomiUpdateAgent$CheckUpdateTask.doInBackground` 固定返回 `1`（无更新），
 * `onPostExecute` 直接返回；类或目标方法缺失时安装失败（fail-closed）。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserBlockUpdateHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.BLOCK_UPDATE

    override fun init() {
        val loader = target.classLoader
        val taskClass = findClassOrNull(CHECK_UPDATE_TASK_CLASS, loader)
            ?: throw ClassNotFoundException(CHECK_UPDATE_TASK_CLASS)
        val doInBackground = taskClass.methodsNamed("doInBackground")
            .firstOrNull { it.returnType == Int::class.javaObjectType }
            ?: throw NoSuchMethodException("$CHECK_UPDATE_TASK_CLASS.doInBackground(): Integer")
        val onPostExecute = taskClass.methodsNamed("onPostExecute")
            .firstOrNull {
                it.parameterCount == 1 && it.parameterTypes[0] == Int::class.javaObjectType
            }
            ?: throw NoSuchMethodException("$CHECK_UPDATE_TASK_CLASS.onPostExecute(Integer)")

        try {
            HookHelper.hookBefore(doInBackground) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(1)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: doInBackground failed", t)
                }
            }
            HookHelper.hookBefore(onPostExecute) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: onPostExecute failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook $CHECK_UPDATE_TASK_CLASS failed", t)
        }
    }

    private companion object {
        const val CHECK_UPDATE_TASK_CLASS =
            "com.market.sdk.XiaomiUpdateAgent\$CheckUpdateTask"
    }
}
