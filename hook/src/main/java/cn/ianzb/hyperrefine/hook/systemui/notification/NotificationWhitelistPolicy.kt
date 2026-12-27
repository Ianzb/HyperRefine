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

internal object NotificationWhitelistPolicy {
    const val TARGET_CLASS = "com.miui.systemui.notification.NotificationSettingsManager"
    const val WHITELIST_FIELD = "USE_WHITE_LISTS"
    const val INTERNATIONAL_BUILD_CLASS = "miui.os.Build"
    const val INTERNATIONAL_BUILD_FIELD = "IS_INTERNATIONAL_BUILD"

    fun shouldActivate(enabled: Boolean, isInternational: Boolean): Boolean =
        enabled && !isInternational

    /** 挂载判定：开关关闭时短路，不解析构建标记；开启时仅在非国际版挂载。 */
    fun shouldMount(enabled: Boolean, isInternational: () -> Boolean): Boolean =
        enabled && shouldActivate(enabled, isInternational())

    /** 当前配置下应写入 `USE_WHITE_LISTS` 的值：启用时关闭白名单，停用时恢复原值。 */
    fun targetValue(enabled: Boolean, isInternational: Boolean, originalValue: Boolean): Boolean =
        if (shouldActivate(enabled, isInternational)) false else originalValue

    fun isValidField(isStatic: Boolean, isBoolean: Boolean): Boolean = isStatic && isBoolean
}
