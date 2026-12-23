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

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object ExtraDimIconPolicy {
    const val TILE_CLASS = "com.android.systemui.qs.tiles.ReduceBrightColorsTile"
    const val QSTILE_STATE_CLASS = "com.android.systemui.plugins.qs.QSTile\$State"
    const val EXPANDABLE_CLASS = "com.android.systemui.animation.Expandable"
    const val DRAWABLE_ICON_CLASS = "com.android.systemui.qs.tileimpl.QSTileImpl\$DrawableIcon"
    const val ICON_TYPE_NAME = "com.android.systemui.plugins.qs.QSTile\$Icon"
    const val CONTEXT_TYPE_NAME = "android.content.Context"
    const val DRAWABLE_TYPE_NAME = "android.graphics.drawable.Drawable"
    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"
    const val DRAWABLE_NAME = "ic_reduce_bright_colors"
    const val CLICK_REFRESH_DELAY_MS = 50L

    fun isInstanceMethod(
        method: Method?,
        expectedName: String,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean =
        method != null &&
            method.name == expectedName &&
            !Modifier.isStatic(method.modifiers) &&
            method.returnType.name == expectedReturnTypeName &&
            method.parameterTypes.map { it.name } == expectedParamTypeNames

    fun isReadableInstanceField(field: Field?, expectedName: String, expectedTypeName: String): Boolean =
        field != null &&
            field.name == expectedName &&
            field.type.name == expectedTypeName &&
            !Modifier.isStatic(field.modifiers)

    fun isWritableIconField(field: Field?, expectedTypeName: String): Boolean =
        isReadableInstanceField(field, "icon", expectedTypeName) &&
            field != null && !Modifier.isFinal(field.modifiers)

    fun isDrawableIconConstructor(
        ctor: Constructor<*>,
        expectedParamTypeName: String,
        iconFieldType: Class<*>,
    ): Boolean =
        !Modifier.isAbstract(ctor.declaringClass.modifiers) &&
            !ctor.declaringClass.isInterface &&
            ctor.parameterTypes.size == 1 &&
            ctor.parameterTypes[0].name == expectedParamTypeName &&
            iconFieldType.isAssignableFrom(ctor.declaringClass)

    fun isUsableIcon(iconFieldType: Class<*>, candidate: Any?): Boolean =
        candidate != null && iconFieldType.isInstance(candidate)
}

/**
 * 将控制中心「极暗」（`reduce_brightness`）磁贴的原生动态图标替换为静态矢量图标，避免动态图标显示异常。
 *
 * 图标在 `handleUpdateState` 回调中懒加载并经官方 `QSTileImpl$DrawableIcon(Drawable)` 包装后写入
 * `QSTile$State.icon`（本 ROM `State.icon` 类型为 `QSTile$Icon`，不能用 `ResourceIcon.get` 跨包 id）；
 * 点击后延迟 50 ms 补一次 `refreshState()` 与原生状态切换对齐。`init()` 不触碰 Context 或目标类实例。
 */
class ExtraDimIconFixHook : BaseHook() {

    override val key: String = ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX

    @Volatile
    private var cachedIcon: Any? = null

    @Volatile
    private var iconUnavailableLogged = false

    override fun init() {
        val cl = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")

        val tileCls = findClassOrNull(ExtraDimIconPolicy.TILE_CLASS, cl)
            ?: throw ClassNotFoundException(ExtraDimIconPolicy.TILE_CLASS)
        val qstileStateCls = findClassOrNull(ExtraDimIconPolicy.QSTILE_STATE_CLASS, cl)
            ?: throw ClassNotFoundException(ExtraDimIconPolicy.QSTILE_STATE_CLASS)
        val expandableCls = findClassOrNull(ExtraDimIconPolicy.EXPANDABLE_CLASS, cl)
            ?: throw ClassNotFoundException(ExtraDimIconPolicy.EXPANDABLE_CLASS)
        val drawableIconCls = findClassOrNull(ExtraDimIconPolicy.DRAWABLE_ICON_CLASS, cl)
            ?: throw ClassNotFoundException(ExtraDimIconPolicy.DRAWABLE_ICON_CLASS)

        val handleUpdateStateMethod = tileCls.methodOrNull(
            "handleUpdateState",
            qstileStateCls,
            Any::class.java,
        ) ?: throw NoSuchMethodException("$tag: handleUpdateState(State, Object) missing")
        val handleClickMethod = tileCls.methodOrNull("handleClick", expandableCls)
            ?: throw NoSuchMethodException("$tag: handleClick(Expandable) missing")
        val refreshStateMethod = tileCls.methodOrNull("refreshState")
            ?: throw NoSuchMethodException("$tag: refreshState() missing")

        val contextField = tileCls.fieldOrNull("mContext")
            ?: throw NoSuchFieldException("$tag: mContext missing")
        val iconField = qstileStateCls.fieldOrNull("icon")
            ?: throw NoSuchFieldException("$tag: State.icon missing")
        val drawableIconCtor = drawableIconCls.constructors.firstOrNull {
            ExtraDimIconPolicy.isDrawableIconConstructor(it, ExtraDimIconPolicy.DRAWABLE_TYPE_NAME, iconField.type)
        } ?: throw NoSuchMethodException("$tag: DrawableIcon(Drawable) constructor missing or incompatible")

        check(
            ExtraDimIconPolicy.isInstanceMethod(
                handleUpdateStateMethod,
                "handleUpdateState",
                listOf(qstileStateCls.name, "java.lang.Object"),
                "void",
            ) && handleUpdateStateMethod.declaringClass == tileCls
        )
        check(
            ExtraDimIconPolicy.isInstanceMethod(
                handleClickMethod,
                "handleClick",
                listOf(expandableCls.name),
                "void",
            ) && handleClickMethod.declaringClass == tileCls
        )
        check(ExtraDimIconPolicy.isInstanceMethod(refreshStateMethod, "refreshState", emptyList(), "void"))
        check(ExtraDimIconPolicy.isReadableInstanceField(contextField, "mContext", ExtraDimIconPolicy.CONTEXT_TYPE_NAME))
        check(ExtraDimIconPolicy.isWritableIconField(iconField, ExtraDimIconPolicy.ICON_TYPE_NAME))

        safeAfter(handleUpdateStateMethod, "$tag.handleUpdateState") { param ->
            if (!HookPrefs.getBoolean(key, false)) return@safeAfter
            val tile = param.thisObject ?: return@safeAfter
            val state = param.args.getOrNull(0) ?: return@safeAfter
            if (!qstileStateCls.isInstance(state)) return@safeAfter
            val context = contextField.get(tile) as? Context ?: return@safeAfter
            val iconObj = cachedIcon ?: createModuleIcon(context, drawableIconCtor)?.also { cachedIcon = it }
            if (!ExtraDimIconPolicy.isUsableIcon(iconField.type, iconObj)) {
                if (!iconUnavailableLogged) {
                    iconUnavailableLogged = true
                    HookHelper.log("$tag: replacement icon unavailable")
                }
                return@safeAfter
            }
            iconField.set(state, iconObj)
        }

        safeAfter(handleClickMethod, "$tag.handleClick") { param ->
            if (!HookPrefs.getBoolean(key, false)) return@safeAfter
            val tile = param.thisObject ?: return@safeAfter
            try {
                Handler(Looper.getMainLooper()).postDelayed(
                    {
                        try {
                            if (HookPrefs.getBoolean(key, false)) {
                                refreshStateMethod.invoke(tile)
                            }
                        } catch (_: Throwable) {
                        }
                    },
                    ExtraDimIconPolicy.CLICK_REFRESH_DELAY_MS,
                )
            } catch (t: Throwable) {
                HookHelper.log("$tag: post refreshState failed", t)
            }
        }
    }

    private fun createModuleIcon(context: Context, ctor: Constructor<*>): Any? = runCatching {
        val pkg = ExtraDimIconPolicy.MODULE_PACKAGE
        val module = context.createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY)
        val id = module.resources.getIdentifier(ExtraDimIconPolicy.DRAWABLE_NAME, "drawable", pkg)
        if (id == 0) return@runCatching null
        val drawable: Drawable = module.getDrawable(id) ?: return@runCatching null
        ctor.newInstance(drawable)
    }.getOrNull()
}
