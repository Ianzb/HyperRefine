/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Modifier

internal object FreeformSlidePolicy {
    fun shouldForceCanSlide(enabled: Boolean, currentCanSlide: Boolean): Boolean =
        enabled && !currentCanSlide
}

/** 下拉小窗解锁：在 updateMiniWindowBar 后把非 final 字段 canSlide 置 true，启用官方下拉小窗分支。 */
class NotificationFreeformSlideHook : BaseHook() {
    override val key: String = NotificationExtraKeys.FREE_FORM_SLIDE

    override fun init() {
        val injectorClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRowInjector",
            target.classLoader,
        ) ?: throw IllegalStateException("ExpandableNotificationRowInjector not found")

        val updateMethod = injectorClass.methodOrNull("updateMiniWindowBar")
            ?: throw IllegalStateException("updateMiniWindowBar method not found")
        require(updateMethod.returnType == Void.TYPE && updateMethod.parameterTypes.isEmpty()) {
            "updateMiniWindowBar signature mismatch"
        }

        val canSlideField = injectorClass.fieldOrNull("canSlide")
            ?: throw IllegalStateException("canSlide field not found")
        require(
            canSlideField.type == Boolean::class.javaPrimitiveType &&
                !Modifier.isFinal(canSlideField.modifiers) &&
                !Modifier.isStatic(canSlideField.modifiers)
        ) { "canSlide is not a non-final instance boolean" }

        safeAfter(updateMethod, label = "freeformSlide") { param ->
            val self = param.thisObject ?: return@safeAfter
            if (!injectorClass.isInstance(self)) return@safeAfter
            val enabled = HookPrefs.getBoolean(NotificationExtraKeys.FREE_FORM_SLIDE, false)
            if (FreeformSlidePolicy.shouldForceCanSlide(enabled, canSlideField.getBoolean(self))) {
                canSlideField.setBoolean(self, true)
            }
        }
    }
}
