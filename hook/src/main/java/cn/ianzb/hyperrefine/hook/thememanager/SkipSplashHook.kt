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
package cn.ianzb.hyperrefine.hook.thememanager

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/**
 * 跳过主题管理开屏广告：拦截 `trySplash` 流程方法直接返回。
 *
 * 目标方法通过 DexKit 以三个日志特征串定位，缺失时安装失败（fail-closed）。
 *
 * 目标进程：`com.android.thememanager`。
 */
class SkipSplashHook : BaseHook() {

    override val key: String = ThemeManagerKeys.SKIP_SPLASH

    override fun useDexKit(): Boolean = true

    private var tryAdSplashMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("theme_skip_splash") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString(SPLASH_CALLING_PACKAGE_MARKER, StringMatchType.Equals)
                    addUsingString(SPLASH_START_MARKER, StringMatchType.Equals)
                    addUsingString(SPLASH_END_MARKER, StringMatchType.Equals)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: trySplash method not found")
        }
        tryAdSplashMethod = method
        HookHelper.log("$tag: resolved ${method.declaringClass.name}.${method.name}")
        return true
    }

    override fun init() {
        val method = tryAdSplashMethod ?: return
        try {
            HookHelper.hookBefore(method) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: skip splash failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook ${method.declaringClass.name}.${method.name} failed", t)
        }
    }

    private companion object {
        const val SPLASH_CALLING_PACKAGE_MARKER = "trySplash: calling package = "
        const val SPLASH_START_MARKER = "tryAdSplash : start"
        const val SPLASH_END_MARKER = "tryAdSplash : end"
    }
}
