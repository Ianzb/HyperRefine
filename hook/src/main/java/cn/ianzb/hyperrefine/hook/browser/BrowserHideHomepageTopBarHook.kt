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

import android.view.View
import android.widget.RelativeLayout
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import java.lang.reflect.Modifier

/**
 * 隐藏浏览器简洁版首页顶部栏。
 *
 * 在 `SimpleVersionHomeLayout` 构造完成后把 `mRlSimplePageTopView` 设为 `INVISIBLE`
 * 并清空字段引用；类或字段缺失时安装失败（fail-closed）。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserHideHomepageTopBarHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.HIDE_HOMEPAGE_TOP_BAR

    override fun init() {
        val loader = target.classLoader
        val layoutClass = findClassOrNull(HOMEPAGE_LAYOUT_CLASS, loader)
            ?: throw ClassNotFoundException(HOMEPAGE_LAYOUT_CLASS)
        val topViewField = layoutClass.fieldOrNull(FIELD_TOP_VIEW)
            ?: throw NoSuchFieldException("$HOMEPAGE_LAYOUT_CLASS#$FIELD_TOP_VIEW")
        check(
            !Modifier.isStatic(topViewField.modifiers) &&
                topViewField.type == RelativeLayout::class.java
        ) { "$tag: unexpected $FIELD_TOP_VIEW field" }

        val constructors = layoutClass.declaredConstructors
        check(constructors.isNotEmpty()) { "$tag: $HOMEPAGE_LAYOUT_CLASS has no constructor" }
        constructors.forEach { constructor ->
            try {
                HookHelper.hookAfter(constructor) { param ->
                    try {
                        if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                        val owner = param.thisObject ?: return@hookAfter
                        val topView = runCatching { topViewField.get(owner) as? View }.getOrNull()
                        if (topView != null) topView.visibility = View.INVISIBLE
                        runCatching { topViewField.set(owner, null) }
                            .onFailure { HookHelper.log("$tag: clear top view field failed", it) }
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: hide homepage top bar failed", t)
                    }
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook $HOMEPAGE_LAYOUT_CLASS constructor failed", t)
            }
        }
    }

    private companion object {
        const val HOMEPAGE_LAYOUT_CLASS = "com.android.browser.homepage.SimpleVersionHomeLayout"
        const val FIELD_TOP_VIEW = "mRlSimplePageTopView"
    }
}
