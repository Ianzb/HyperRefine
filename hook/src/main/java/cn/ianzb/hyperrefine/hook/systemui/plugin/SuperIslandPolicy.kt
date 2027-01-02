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
package cn.ianzb.hyperrefine.hook.systemui.plugin

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 超级岛插件侧白名单解锁策略。
 *
 * 仅负责方法签名校验与开关结果判定，不访问 Android 运行时或目标插件类，供 Hook 与单测共用。
 */
internal object SuperIslandPolicy {

    const val SIGNATURE_CHECKER_CLASS = "miui.systemui.notification.focus.SignatureChecker"
    const val SETTINGS_MANAGER_CLASS = "miui.systemui.notification.NotificationSettingsManager"

    const val CHECK_SIGNATURES = "checkSignatures"
    const val CAN_SHOW_FOCUS = "canShowFocus"
    const val CAN_CUSTOM_FOCUS = "canCustomFocus"
    const val MEDIA_ISLAND_SUPPORT_MINI_WINDOW = "mediaIslandSupportMiniWindow"

    const val ISLAND_CONTENT_CLASS = "miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView"
    const val ISLAND_UPDATER_CLASS = "miui.systemui.dynamicisland.anim.ui.animator.IslandPropertyUpdater"
    const val UPDATER_VIEW_FIELD = "view"
    const val ISLAND_ANIM_PROPERTIES_CLASS = "miui.systemui.dynamicisland.anim.model.IslandAnimProperties"
    const val ISLAND_STATE_CLASS = "miui.systemui.dynamicisland.event.DynamicIslandState"
    const val BIG_ISLAND_STATE_CLASS = "$ISLAND_STATE_CLASS\$BigIsland"
    const val SHOW_ONCE_BIG_ISLAND_STATE_CLASS = "$ISLAND_STATE_CLASS\$ShowOnceBigIsland"
    const val UPDATE_BACKGROUND_BG = "updateBackgroundBg"
    const val UPDATE_CONTAINER = "updateContainer"
    const val GET_STATE = "getState"
    const val GET_CONTAINER = "getContainer"
    const val GET_FAKE_CONTAINER = "getFakeContainer"
    const val BLUR_COMPAT_CLASS = "miui.systemui.util.MiBlurCompat"
    const val BACKGROUND_STYLE_CLASS = "miui.systemui.util.MiBackgroundStyle"
    const val SET_BACKGROUND_BLEND_COLORS = "setMiBackgroundBlendColors"
    const val CLEAR_BACKGROUND_BLEND_COLOR = "clearMiBackgroundBlendColorCompat"
    const val GET_BACKGROUND_MATERIAL_OPENED = "getBackgroundMaterialOpened"
    const val SET_VIEW_BLUR_MODE = "setMiViewBlurModeCompat"
    const val CLEAR_BIONICS_MATERIAL = "clearBionicsMaterial"
    const val BIONICS_ACTIVE = "isBionicsActive"
    const val PLUGIN_DRAWABLE_R_CLASS = "miui.systemui.dynamicisland.R\$drawable"
    const val DEFAULT_ISLAND_BACKGROUND = "dynamic_island_background"
    const val BASE_SYSTEMUI_PACKAGE = "com.android.systemui"
    const val HEADS_UP_COLOR_1 = "notification_element_blend_headsUp_color_1"
    const val HEADS_UP_COLOR_2 = "notification_element_blend_headsUp_color_2"
    const val HEADS_UP_MODE_1 = "notification_element_blend_headsUp_mode_1"
    const val HEADS_UP_MODE_2 = "notification_element_blend_headsUp_mode_2"

    const val PARAM_STRING = "java.lang.String"
    const val PARAM_CONTEXT = "android.content.Context"
    const val PARAM_VIEW = "android.view.View"
    const val PARAM_INT_ARRAY = "[I"
    const val PARAM_FLOAT = "float"
    const val PARAM_INT = "int"
    const val PARAM_FRAME_LAYOUT = "android.widget.FrameLayout"
    const val RETURN_BOOLEAN = "boolean"
    const val RETURN_VOID = "void"

    fun isMethodSignature(
        method: Method?,
        expectedName: String,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean {
        if (method == null || method.name != expectedName) return false
        if (method.returnType.name != expectedReturnTypeName) return false
        return method.parameterTypes.map { it.name } == expectedParamTypeNames
    }

    fun isPublicMethodSignature(
        method: Method?,
        expectedName: String,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean = method != null && Modifier.isPublic(method.modifiers) &&
        isMethodSignature(method, expectedName, expectedParamTypeNames, expectedReturnTypeName)

    /**
     * `SignatureChecker` 同时存在私有 3 参重载，只接受公开的单 String 参数、返回 boolean 的重载。
     */
    fun isSignatureCheckMethod(method: Method?): Boolean = isPublicMethodSignature(
        method,
        CHECK_SIGNATURES,
        listOf(PARAM_STRING),
        RETURN_BOOLEAN,
    )

    fun isCanShowFocusMethod(method: Method?): Boolean = isMethodSignature(
        method,
        CAN_SHOW_FOCUS,
        listOf(PARAM_CONTEXT, PARAM_STRING),
        RETURN_BOOLEAN,
    )

    fun isCanCustomFocusMethod(method: Method?): Boolean = isMethodSignature(
        method,
        CAN_CUSTOM_FOCUS,
        listOf(PARAM_STRING),
        RETURN_BOOLEAN,
    )

    fun isMediaIslandSupportMiniWindowMethod(method: Method?): Boolean = isMethodSignature(
        method,
        MEDIA_ISLAND_SUPPORT_MINI_WINDOW,
        listOf(PARAM_STRING),
        RETURN_BOOLEAN,
    )

    /** 开关开启时把白名单判定覆盖为 true；关闭时返回 null，放行官方原逻辑。 */
    fun overrideWhitelistResult(enabled: Boolean): Boolean? = if (enabled) true else null

    fun isUpdateBackgroundBgMethod(method: Method?): Boolean = method != null &&
        Modifier.isPublic(method.modifiers) &&
        isMethodSignature(
            method,
            UPDATE_BACKGROUND_BG,
            listOf(PARAM_VIEW, RETURN_BOOLEAN),
            RETURN_VOID,
        )

    fun isSetBackgroundBlendColorsMethod(method: Method?): Boolean = method != null &&
        Modifier.isPublic(method.modifiers) &&
        Modifier.isStatic(method.modifiers) &&
        isMethodSignature(
            method,
            SET_BACKGROUND_BLEND_COLORS,
            listOf(PARAM_VIEW, PARAM_INT_ARRAY, PARAM_FLOAT),
            RETURN_VOID,
        )

    fun isClearBackgroundBlendColorMethod(method: Method?): Boolean = method != null &&
        Modifier.isPublic(method.modifiers) &&
        Modifier.isStatic(method.modifiers) &&
        isMethodSignature(
            method,
            CLEAR_BACKGROUND_BLEND_COLOR,
            listOf(PARAM_VIEW),
            RETURN_BOOLEAN,
        )

    fun isGetBackgroundMaterialOpenedMethod(method: Method?): Boolean = method != null &&
        Modifier.isPublic(method.modifiers) &&
        Modifier.isStatic(method.modifiers) &&
        isMethodSignature(
            method,
            GET_BACKGROUND_MATERIAL_OPENED,
            listOf(PARAM_CONTEXT),
            RETURN_BOOLEAN,
        )

    fun isSetViewBlurModeMethod(method: Method?): Boolean = method != null &&
        Modifier.isPublic(method.modifiers) &&
        Modifier.isStatic(method.modifiers) &&
        isMethodSignature(
            method,
            SET_VIEW_BLUR_MODE,
            listOf(PARAM_VIEW, PARAM_INT),
            RETURN_BOOLEAN,
        )

    fun isClearBionicsMaterialMethod(method: Method?): Boolean = method != null &&
        Modifier.isPublic(method.modifiers) &&
        Modifier.isStatic(method.modifiers) &&
        isMethodSignature(
            method,
            CLEAR_BIONICS_MATERIAL,
            listOf(PARAM_VIEW),
            RETURN_VOID,
        )

    fun isBigIslandStateName(name: String?): Boolean =
        name == BIG_ISLAND_STATE_CLASS || name == SHOW_ONCE_BIG_ISLAND_STATE_CLASS
}
