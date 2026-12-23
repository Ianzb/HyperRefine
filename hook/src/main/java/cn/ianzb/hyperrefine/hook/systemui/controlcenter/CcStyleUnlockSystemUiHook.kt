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
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Modifier

/** 仅 SystemUI 侧：构造 ControlCenterSettingsRepositoryImpl 后将实例 forceUseControlCenter 置 false。 */
class CcStyleUnlockSystemUiHook : BaseHook() {
    override val key: String = ControlCenterExtraKeys.STYLE_UNLOCK

    override fun init() {
        val repoClass = findClassOrNull(
            "com.miui.systemui.controlcenter.data.repository.ControlCenterSettingsRepositoryImpl",
            target.classLoader,
        ) ?: throw IllegalStateException("ControlCenterSettingsRepositoryImpl not found")

        val field = repoClass.fieldOrNull("forceUseControlCenter")
            ?: throw IllegalStateException("forceUseControlCenter field not found")
        // dexdump 实测为 0x0011（public final 实例字段，非 static）；只写实例字段，绝不写 static final。
        require(
            field.type == Boolean::class.javaPrimitiveType &&
                !Modifier.isStatic(field.modifiers) &&
                field.declaringClass == repoClass
        ) { "forceUseControlCenter is not an instance boolean on repository" }
        field.isAccessible = true

        val constructors = repoClass.declaredConstructors
        require(constructors.isNotEmpty()) { "No constructors on ControlCenterSettingsRepositoryImpl" }

        for (constructor in constructors) {
            safeAfter(constructor, label = "ccStyleUnlockCtor") { param ->
                val instance = param.thisObject ?: return@safeAfter
                try {
                    if (field.getBoolean(instance)) {
                        field.setBoolean(instance, false)
                    }
                } catch (_: Throwable) {
                    // 字段反射写失败不影响构造器正常返回。
                }
            }
        }
    }
}
