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
package cn.ianzb.hyperrefine.hook.systemui.lockscreen

import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/**
 * 锁屏常驻显示左上角启动容器。
 *
 * 目标：`MiuiKeyguardStatusBarView.animateKeyguardLeftSideContainer(boolean)`，原逻辑会在
 * 进入 / 退出锁屏时动画隐藏左侧容器。开关开启时在动画调用前把 `mKeyguardLeftSide`
 * 置为可见并恢复不透明，同时吞掉原动画调用；开关关闭时放行原逻辑。
 */
class KeepStartContainerHook : BaseHook() {
    override val key: String = LockScreenExtraKeys.KEEP_START_CONTAINER

    override fun init() {
        val clazz = findClassOrNull(STATUS_BAR_VIEW_CLASS, target.classLoader)
            ?: throw IllegalStateException("$STATUS_BAR_VIEW_CLASS not found")
        val leftSideField = clazz.fieldOrNull("mKeyguardLeftSide")
            ?: throw IllegalStateException("mKeyguardLeftSide field not found")
        if (Modifier.isStatic(leftSideField.modifiers) ||
            !View::class.java.isAssignableFrom(leftSideField.type)
        ) {
            throw IllegalStateException("mKeyguardLeftSide is not an instance View")
        }
        val animateMethods = clazz.methodsNamed("animateKeyguardLeftSideContainer").filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                method.returnType == Void.TYPE
        }
        if (animateMethods.isEmpty()) {
            throw IllegalStateException("animateKeyguardLeftSideContainer not found")
        }

        animateMethods.forEach { animateMethod ->
            safeBefore(animateMethod, label = "keepStartContainer") { param ->
                if (!HookPrefs.getBoolean(key, false)) return@safeBefore
                val self = param.thisObject ?: return@safeBefore
                val leftSide = leftSideField.get(self) as? View ?: return@safeBefore
                leftSide.visibility = View.VISIBLE
                leftSide.alpha = 1f
                param.setResultValue(null)
            }
        }
    }

    private companion object {
        const val STATUS_BAR_VIEW_CLASS =
            "com.android.systemui.statusbar.phone.MiuiKeyguardStatusBarView"
    }
}
