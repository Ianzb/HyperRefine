/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2023 HowieHChen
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
package cn.ianzb.hyperrefine.hook.systemui.notification

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.passkey.UnsafeField
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import java.lang.reflect.Modifier

internal fun isInternationalBuild(loader: ClassLoader?): Boolean {
    val buildClass = findClassOrNull(NotificationWhitelistPolicy.INTERNATIONAL_BUILD_CLASS, loader)
        ?: return false
    val field = buildClass.fieldOrNull(NotificationWhitelistPolicy.INTERNATIONAL_BUILD_FIELD)
        ?: return false
    if (!Modifier.isStatic(field.modifiers) || field.type != Boolean::class.javaPrimitiveType) return false
    return runCatching { field.getBoolean(null) }.getOrDefault(false)
}

/**
 * 关闭通知白名单限制：将 `NotificationSettingsManager.USE_WHITE_LISTS` 置为 `false`，
 * 停用配置时恢复原值；国际版构建不挂载、不修改字段。
 */
class NotificationWhitelistHook : BaseHook() {
    override val key: String = NotificationExtraKeys.DISABLE_WHITELIST

    override fun init() {
        val loader = target.classLoader
        if (isInternationalBuild(loader)) {
            throw IllegalStateException("$tag: international build not supported")
        }
        val managerClass = findClassOrNull(NotificationWhitelistPolicy.TARGET_CLASS, loader)
            ?: throw IllegalStateException("$tag: NotificationSettingsManager not found")
        val field = managerClass.fieldOrNull(NotificationWhitelistPolicy.WHITELIST_FIELD)
            ?: throw IllegalStateException("$tag: NotificationSettingsManager.USE_WHITE_LISTS not found")
        if (!NotificationWhitelistPolicy.isValidField(
                isStatic = Modifier.isStatic(field.modifiers),
                isBoolean = field.type == Boolean::class.javaPrimitiveType,
            )
        ) {
            throw IllegalStateException("$tag: USE_WHITE_LISTS is not static boolean")
        }

        val originalValue = field.getBoolean(null)
        if (NotificationWhitelistPolicy.shouldActivate(
                HookPrefs.getBoolean(NotificationExtraKeys.DISABLE_WHITELIST, false),
                false,
            )
        ) {
            if (!UnsafeField.setBoolean(field, null, false)) {
                throw IllegalStateException("$tag: failed to write USE_WHITE_LISTS=false")
            }
        }

        HookPrefs.registerForKeys(setOf(NotificationExtraKeys.DISABLE_WHITELIST)) {
            try {
                val enabled = HookPrefs.getBoolean(NotificationExtraKeys.DISABLE_WHITELIST, false)
                val target = NotificationWhitelistPolicy.targetValue(
                    enabled = enabled,
                    isInternational = false,
                    originalValue = originalValue,
                )
                if (!UnsafeField.setBoolean(field, null, target)) {
                    HookHelper.log("$tag: failed to write USE_WHITE_LISTS=$target")
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: preference listener failed", t)
            }
        }
    }
}
