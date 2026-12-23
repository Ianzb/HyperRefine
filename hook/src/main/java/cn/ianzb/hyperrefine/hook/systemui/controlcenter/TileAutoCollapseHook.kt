/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Modifier

internal object TileAutoCollapsePolicy {
    fun shouldCollapse(enabled: Boolean, state: Int, tileSpec: String?): Boolean =
        enabled && state != 0 && tileSpec != "edit"
}

/** 点击可用态且非编辑态磁贴后调用官方 QSHost.collapsePanels 收起面板。 */
class TileAutoCollapseHook : BaseHook() {
    override val key: String = ControlCenterExtraKeys.TILE_AUTO_COLLAPSE

    override fun init() {
        val loader = target.classLoader
        val tileClass = findClassOrNull("com.android.systemui.qs.tileimpl.QSTileImpl", loader)
            ?: throw IllegalStateException("QSTileImpl not found")
        val expandableClass = findClassOrNull("com.android.systemui.animation.Expandable", loader)
            ?: throw IllegalStateException("Expandable class not found")
        val miuiQsHostClass = findClassOrNull("com.android.systemui.plugins.miui.qs.MiuiQSHost", loader)
            ?: throw IllegalStateException("MiuiQSHost interface not found")

        val clickMethod = tileClass.methodOrNull("click", expandableClass)
            ?: throw IllegalStateException("QSTileImpl.click(Expandable) not found")
        require(clickMethod.returnType == Void.TYPE && !Modifier.isStatic(clickMethod.modifiers)) {
            "QSTileImpl.click return type mismatch"
        }

        val getStateMethod = tileClass.methodOrNull("getState")
            ?: throw IllegalStateException("QSTileImpl.getState not found")
        val getTileSpecMethod = tileClass.methodOrNull("getTileSpec")
            ?: throw IllegalStateException("QSTileImpl.getTileSpec not found")
        require(getStateMethod.returnType != Void.TYPE && getTileSpecMethod.returnType == String::class.java) {
            "Tile getter signature mismatch"
        }

        val stateField = getStateMethod.returnType.fieldOrNull("state")
            ?: throw IllegalStateException("QSTile.State.state not found")
        require(stateField.type == Int::class.javaPrimitiveType && !Modifier.isStatic(stateField.modifiers)) {
            "QSTile.State.state is not instance int"
        }

        val hostField = tileClass.fieldOrNull("mHost")
            ?: throw IllegalStateException("QSTileImpl.mHost not found")
        require(miuiQsHostClass.isAssignableFrom(hostField.type) && !Modifier.isStatic(hostField.modifiers)) {
            "QSTileImpl.mHost does not implement MiuiQSHost"
        }

        val collapseMethod = miuiQsHostClass.methodOrNull("collapsePanels")
            ?: throw IllegalStateException("MiuiQSHost.collapsePanels not found")
        require(
            collapseMethod.returnType == Void.TYPE &&
                collapseMethod.declaringClass.isAssignableFrom(hostField.type)
        ) { "collapsePanels signature mismatch" }

        safeAfter(clickMethod, label = "tileAutoCollapse") { param ->
            val self = param.thisObject ?: return@safeAfter
            if (!tileClass.isInstance(self)) return@safeAfter
            val enabled = HookPrefs.getBoolean(ControlCenterExtraKeys.TILE_AUTO_COLLAPSE, false)
            val stateObj = getStateMethod.invoke(self) ?: return@safeAfter
            val stateInt = stateField.getInt(stateObj)
            val tileSpec = getTileSpecMethod.invoke(self) as? String
            if (TileAutoCollapsePolicy.shouldCollapse(enabled, stateInt, tileSpec)) {
                val host = hostField.get(self) ?: return@safeAfter
                try {
                    collapseMethod.invoke(host)
                } catch (_: Throwable) {
                    // 收起失败不影响磁贴点击结果。
                }
            }
        }
    }
}
