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
 * 隐藏首页语音按钮：拦截 `PressVoiceButtonView.show` 直接返回。
 *
 * 类缺失时安装失败（fail-closed）；部分机型镜像已移除该类，属预期。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserHideVoiceButtonHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.HIDE_VOICE_BUTTON

    override fun init() {
        val loader = target.classLoader
        val viewClass = findClassOrNull(VOICE_BUTTON_VIEW_CLASS, loader)
            ?: throw ClassNotFoundException(VOICE_BUTTON_VIEW_CLASS)
        val showMethod = viewClass.methodsNamed("show").firstOrNull()
            ?: throw NoSuchMethodException("$VOICE_BUTTON_VIEW_CLASS.show")
        try {
            HookHelper.hookBefore(showMethod) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: hide voice button failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook $VOICE_BUTTON_VIEW_CLASS.show failed", t)
        }
    }

    private companion object {
        const val VOICE_BUTTON_VIEW_CLASS =
            "com.android.browser.homepage.premium.view.PressVoiceButtonView"
    }
}
