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
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package cn.ianzb.hyperrefine.hook.market

import android.app.Activity
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MarketDisableUpdatePushHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_UPDATE_PUSH

    override fun init() {
        val loader = target.classLoader
        val pushDialogManager = MarketReflection.requireClass(
            "com.xiaomi.market.ui.update.UpdatePushDialogManager",
            loader,
        )
        val refInfoClass = MarketReflection.requireClass(
            "com.xiaomi.market.model.RefInfo",
            loader,
        )
        val tryShowPushDialog = MarketReflection.requireMethod(
            pushDialogManager,
            "tryShowDialog",
            Void.TYPE,
            listOf(Activity::class.java, refInfoClass),
            static = false,
        )
        HookHelper.hookBefore(tryShowPushDialog) { param ->
            try {
                if (param.args.size != 2 || !Activity::class.java.isInstance(param.args[0])) {
                    return@hookBefore
                }
                val refInfo = param.args[1]
                if (refInfo != null && !refInfoClass.isInstance(refInfo)) return@hookBefore
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: update push dialog hook failed", t)
            }
        }

        runCatching {
            val adapter = findClassOrNull("com.xiaomi.market.ui.UpdateListRvAdapter", loader)
                ?: return@runCatching
            adapter.methodsNamed("shouldAddAutoUpdateItem").forEach { method ->
                safeBefore(method, label = "$tag#UpdateListRvAdapter.shouldAddAutoUpdateItem") { param ->
                    param.setResultValue(false)
                }
            }
        }.onFailure {
            HookHelper.log("$tag: optional auto update hook failed", it)
        }
    }
}
