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
import java.lang.reflect.Method

/**
 * 显示搜索建议开关入口：将 `pref_show_sug_switch_view` 读取结果短路为 `true`。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserShowSugSwitchHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.SHOW_SUG_SWITCH_ENTRY

    override fun useDexKit(): Boolean = true

    private var sugSwitchGetter: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("show_sug_switch_entry_getter") { bridge ->
            BrowserPrefLookup.findBooleanGetter(bridge, PREF_SHOW_SUG_SWITCH_VIEW)
                ?: throw NoSuchMethodException("$tag: $PREF_SHOW_SUG_SWITCH_VIEW getter not found")
        }
        check(
            method.returnType == Boolean::class.javaPrimitiveType && method.parameterCount == 0
        ) { "$tag: unexpected $PREF_SHOW_SUG_SWITCH_VIEW getter signature" }
        sugSwitchGetter = method
        HookHelper.log("$tag: resolved ${method.declaringClass.name}.${method.name}()Z")
        return true
    }

    override fun init() {
        val method = sugSwitchGetter ?: return
        try {
            HookHelper.hookBefore(method) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(true)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: show sug switch failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook ${method.declaringClass.name}.${method.name} failed", t)
        }
    }

    private companion object {
        const val PREF_SHOW_SUG_SWITCH_VIEW = "pref_show_sug_switch_view"
    }
}
