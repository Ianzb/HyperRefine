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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal enum class GmsLongClickAction {
    LAUNCH_SETTINGS,
    SHOW_TOAST,
}

internal object GmsTilePolicy {
    const val TILE_SPEC: String = "custom_GMS"
    const val CHECK_PACKAGE: String = "com.google.android.gms"
    const val TILE_LABEL: String = "GMS 开关"
    const val STATE_INACTIVE: Int = 1
    const val STATE_ACTIVE: Int = 2
    const val ENABLED_STATE_DEFAULT: Int = 0
    const val ENABLED_STATE_ENABLED: Int = 1
    const val ENABLED_STATE_DISABLED: Int = 2
    const val ENABLED_STATE_DISABLED_USER: Int = 3

    val GMS_PACKAGES: List<String> = listOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.google.android.syncadapters.contacts",
        "com.google.android.backuptransport",
        "com.google.android.onetimeinitializer",
        "com.google.android.partnersetup",
        "com.google.android.configupdater",
        "com.google.android.ext.shared",
        "com.google.android.printservice.recommendation",
    )

    fun isGmsPackage(pkg: String?): Boolean = pkg != null && pkg in GMS_PACKAGES

    fun mergeTileSpec(original: String?, specToAdd: String): String {
        val merged = LinkedHashSet<String>()
        appendSpecPart(merged, original)
        if (specToAdd.trim().isNotEmpty()) merged.add(specToAdd.trim())
        return merged.joinToString(",")
    }

    private fun appendSpecPart(target: MutableSet<String>, raw: String?) {
        if (raw.isNullOrBlank()) return
        for (part in raw.split(',')) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty()) target.add(trimmed)
        }
    }

    /** 与 MIUI 谷歌基础服务开关一致：DEFAULT(0) 或 ENABLED(1) 视为开启，DISABLED(2)/DISABLED_USER(3) 等视为关闭。 */
    fun isGmsEnabledState(packageEnabledState: Int): Boolean =
        packageEnabledState == ENABLED_STATE_DEFAULT || packageEnabledState == ENABLED_STATE_ENABLED

    /** MIUI 谷歌服务页只认 COMPONENT_ENABLED_STATE_DISABLED(2)，用 DISABLED_USER(3) 会显示仍为开启。 */
    fun nextPackageEnabledState(currentlyEnabled: Boolean): Int =
        if (currentlyEnabled) ENABLED_STATE_DISABLED else ENABLED_STATE_ENABLED

    fun tileStateForGms(currentlyEnabled: Boolean): Int =
        if (currentlyEnabled) STATE_ACTIVE else STATE_INACTIVE

    /** 按引用（===）而非 equals 判定实例集合，避免宿主 equals 实现干扰。 */
    fun isTrackedInstance(trackedInstances: Collection<Any>, candidate: Any?): Boolean {
        if (candidate == null) return false
        for (item in trackedInstances) {
            if (item === candidate) return true
        }
        return false
    }

    fun longClickAction(settingsResolvable: Boolean): GmsLongClickAction =
        if (settingsResolvable) GmsLongClickAction.LAUNCH_SETTINGS else GmsLongClickAction.SHOW_TOAST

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

    fun isStaticMethodSignature(
        method: Method?,
        expectedName: String,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean =
        isMethodSignature(method, expectedName, expectedParamTypeNames, expectedReturnTypeName) &&
            method != null && Modifier.isStatic(method.modifiers)

    fun isReadableInstanceField(field: Field?, expectedName: String, expectedTypeName: String): Boolean =
        field != null &&
            field.name == expectedName &&
            field.type.name == expectedTypeName &&
            !Modifier.isStatic(field.modifiers)

    fun isWritableInstanceField(field: Field?, expectedName: String, expectedTypeName: String): Boolean =
        isReadableInstanceField(field, expectedName, expectedTypeName) &&
            field != null && !Modifier.isFinal(field.modifiers)
}

/**
 * 新增控制中心「GMS 开关」自定义磁贴（`custom_GMS`），同步挂载在 SystemUI 主 ClassLoader。
 *
 * 机制与边界：
 * - `MiuiQSHostAdapter.getStockTiles()String` after 把 `custom_GMS` 增量合并进逗号分隔规格串
 *   （保留原顺序、去重、不改原字符串，可与补全磁贴列表叠加互不覆盖）；
 * - `MiuiQSFactory.createTile(String)` before 仅对 `custom_GMS` 用官方 `screenLockTileProvider.get()`
 *   获取新的 `ScreenLockTile` 实例，`setTileSpec("custom_GMS")` 后短路返回；实例用弱引用记录，
 *   所有模板方法回调第一行先判实例在自定义集合内，原生 `screenlock` 磁贴完全不受影响；
 * - 点击拦截 `handleClick` 避免原生锁屏（`goToSleep`），批量切换 GMS 包启用状态并刷新；
 * - 长按拦截 `QSTileImpl.handleLongClick` 跳 GMS 设置页（先 `resolveActivity` 判可解析），失败只弹 Toast；
 * - 图标用 `android.R.drawable` 内置资源经官方 `QSTileImpl$ResourceIcon.get(int)` 生成，不用模块 R；
 * - 所有必需类 / 字段 / 方法先全部解析并校验通过，再统一挂载；任一失败直接抛异常，不往列表加 `custom_GMS`。
 */
class GmsTileHook : BaseHook() {

    override val key: String = ControlCenterExtraKeys.GMS_TILE

    private val tileLock = Any()
    private val customTileRefs = ArrayList<WeakReference<Any>>()

    override fun init() {
        val cl = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")

        val hostAdapterCls = findClassOrNull(HOST_ADAPTER_CLASS, cl)
            ?: throw ClassNotFoundException(HOST_ADAPTER_CLASS)
        val getStockTilesMethod = hostAdapterCls.methodOrNull("getStockTiles")
            ?: throw NoSuchMethodException("$tag: getStockTiles missing")
        val factoryCls = findClassOrNull(QS_FACTORY_CLASS, cl)
            ?: throw ClassNotFoundException(QS_FACTORY_CLASS)
        val createTileMethod = factoryCls.methodOrNull("createTile", String::class.java)
            ?: throw NoSuchMethodException("$tag: MiuiQSFactory.createTile(String) missing")
        val providerField = factoryCls.fieldOrNull("screenLockTileProvider")
            ?: throw NoSuchFieldException("$tag: screenLockTileProvider missing")
        val providerGetMethod = providerField.type.methodOrNull("get")
            ?: throw NoSuchMethodException("$tag: Provider.get() missing")

        val tileCls = findClassOrNull(SCREEN_LOCK_TILE_CLASS, cl)
            ?: throw ClassNotFoundException(SCREEN_LOCK_TILE_CLASS)
        val qstileImplCls = findClassOrNull(QSTILE_IMPL_CLASS, cl)
            ?: throw ClassNotFoundException(QSTILE_IMPL_CLASS)
        val expandableCls = findClassOrNull(EXPANDABLE_CLASS, cl)
            ?: throw ClassNotFoundException(EXPANDABLE_CLASS)
        val qstileStateCls = findClassOrNull(QSTILE_STATE_CLASS, cl)
            ?: throw ClassNotFoundException(QSTILE_STATE_CLASS)
        val resourceIconCls = findClassOrNull(RESOURCE_ICON_CLASS, cl)
            ?: throw ClassNotFoundException(RESOURCE_ICON_CLASS)

        val setTileSpecMethod = qstileImplCls.methodOrNull("setTileSpec", String::class.java)
            ?: throw NoSuchMethodException("$tag: setTileSpec(String) missing")
        val refreshStateMethod = qstileImplCls.methodOrNull("refreshState")
            ?: throw NoSuchMethodException("$tag: refreshState() missing")
        val isAvailableMethod = tileCls.methodOrNull("isAvailable")
            ?: throw NoSuchMethodException("$tag: isAvailable() missing")
        val getTileLabelMethod = tileCls.methodOrNull("getTileLabel")
            ?: throw NoSuchMethodException("$tag: getTileLabel() missing")
        val handleClickMethod = tileCls.methodOrNull("handleClick", expandableCls)
            ?: throw NoSuchMethodException("$tag: handleClick(Expandable) missing")
        val handleUpdateStateMethod = tileCls.methodOrNull(
            "handleUpdateState",
            qstileStateCls,
            Any::class.java,
        ) ?: throw NoSuchMethodException("$tag: handleUpdateState(State, Object) missing")
        val handleLongClickMethod = qstileImplCls.methodOrNull("handleLongClick", expandableCls)
            ?: throw NoSuchMethodException("$tag: handleLongClick(Expandable) missing")

        val contextField = qstileImplCls.fieldOrNull("mContext")
            ?: throw NoSuchFieldException("$tag: mContext missing")
        val stateField = qstileStateCls.fieldOrNull("state")
            ?: throw NoSuchFieldException("$tag: State.state missing")
        val labelField = qstileStateCls.fieldOrNull("label")
            ?: throw NoSuchFieldException("$tag: State.label missing")
        val iconField = qstileStateCls.fieldOrNull("icon")
            ?: throw NoSuchFieldException("$tag: State.icon missing")
        val iconGetMethod = resourceIconCls.methodOrNull("get", Int::class.javaPrimitiveType!!)
            ?: throw NoSuchMethodException("$tag: ResourceIcon.get(int) missing")

        check(GmsTilePolicy.isMethodSignature(getStockTilesMethod, "getStockTiles", emptyList(), "java.lang.String"))
        check(
            GmsTilePolicy.isMethodSignature(
                createTileMethod,
                "createTile",
                listOf("java.lang.String"),
                "com.android.systemui.plugins.qs.QSTile",
            )
        )
        check(GmsTilePolicy.isReadableInstanceField(providerField, "screenLockTileProvider", "javax.inject.Provider"))
        check(GmsTilePolicy.isMethodSignature(providerGetMethod, "get", emptyList(), "java.lang.Object"))
        check(GmsTilePolicy.isMethodSignature(setTileSpecMethod, "setTileSpec", listOf("java.lang.String"), "void"))
        check(GmsTilePolicy.isMethodSignature(refreshStateMethod, "refreshState", emptyList(), "void"))
        check(GmsTilePolicy.isMethodSignature(isAvailableMethod, "isAvailable", emptyList(), "boolean"))
        check(GmsTilePolicy.isMethodSignature(getTileLabelMethod, "getTileLabel", emptyList(), "java.lang.CharSequence"))
        check(GmsTilePolicy.isMethodSignature(handleClickMethod, "handleClick", listOf(expandableCls.name), "void"))
        check(
            GmsTilePolicy.isMethodSignature(
                handleUpdateStateMethod,
                "handleUpdateState",
                listOf(qstileStateCls.name, "java.lang.Object"),
                "void",
            )
        )
        check(GmsTilePolicy.isMethodSignature(handleLongClickMethod, "handleLongClick", listOf(expandableCls.name), "void"))
        check(GmsTilePolicy.isReadableInstanceField(contextField, "mContext", "android.content.Context"))
        check(GmsTilePolicy.isWritableInstanceField(stateField, "state", "int"))
        check(GmsTilePolicy.isWritableInstanceField(labelField, "label", "java.lang.CharSequence"))
        check(
            iconField.name == "icon" &&
                !Modifier.isStatic(iconField.modifiers) &&
                !Modifier.isFinal(iconField.modifiers) &&
                iconField.type.isAssignableFrom(iconGetMethod.returnType)
        )
        check(
            GmsTilePolicy.isStaticMethodSignature(
                iconGetMethod,
                "get",
                listOf("int"),
                iconGetMethod.returnType.name,
            )
        )

        safeAfter(getStockTilesMethod, "$tag.getStockTiles") { param ->
            val current = param.result as? String
            param.result = GmsTilePolicy.mergeTileSpec(current, GmsTilePolicy.TILE_SPEC)
        }

        safeBefore(createTileMethod, "$tag.createTile") { param ->
            val requested = param.args.getOrNull(0) as? String ?: return@safeBefore
            if (requested != GmsTilePolicy.TILE_SPEC) return@safeBefore
            val factory = param.thisObject ?: return@safeBefore
            val provider = providerField.get(factory) ?: return@safeBefore
            val tile = providerGetMethod.invoke(provider) ?: return@safeBefore
            if (!tileCls.isInstance(tile)) return@safeBefore
            markCustomTile(tile)
            setTileSpecMethod.invoke(tile, GmsTilePolicy.TILE_SPEC)
            param.setResultValue(tile)
        }

        safeBefore(isAvailableMethod, "$tag.isAvailable") { param ->
            if (!isCustomTile(param.thisObject)) return@safeBefore
            param.setResultValue(true)
        }

        safeBefore(getTileLabelMethod, "$tag.getTileLabel") { param ->
            if (!isCustomTile(param.thisObject)) return@safeBefore
            param.setResultValue(GmsTilePolicy.TILE_LABEL)
        }

        safeAfter(handleUpdateStateMethod, "$tag.handleUpdateState") { param ->
            if (!isCustomTile(param.thisObject)) return@safeAfter
            val state = param.args.getOrNull(0) ?: return@safeAfter
            if (!qstileStateCls.isInstance(state)) return@safeAfter
            val tile = param.thisObject ?: return@safeAfter
            val context = contextField.get(tile) as? Context ?: return@safeAfter
            val enabled = isGmsEnabled(context.packageManager)
            stateField.setInt(state, GmsTilePolicy.tileStateForGms(enabled))
            labelField.set(state, GmsTilePolicy.TILE_LABEL)
            val iconResId = if (enabled) ICON_ON_RES_ID else ICON_OFF_RES_ID
            val iconObj = iconGetMethod.invoke(null, iconResId)
            if (iconObj != null && iconField.type.isInstance(iconObj)) {
                iconField.set(state, iconObj)
            }
        }

        safeBefore(handleClickMethod, "$tag.handleClick") { param ->
            val tile = param.thisObject ?: return@safeBefore
            if (!isCustomTile(tile)) return@safeBefore
            // 必须先短路，阻止 ScreenLockTile 原生锁屏（goToSleep）。
            param.setResultValue(null)
            val context = contextField.get(tile) as? Context ?: return@safeBefore
            val pm = context.packageManager
            val newState = GmsTilePolicy.nextPackageEnabledState(isGmsEnabled(pm))
            for (pkg in GmsTilePolicy.GMS_PACKAGES) {
                try {
                    pm.setApplicationEnabledSetting(pkg, newState, 0)
                } catch (_: IllegalArgumentException) {
                    // 未安装的 GMS 组件包直接跳过，不影响其它包。
                } catch (e: SecurityException) {
                    HookHelper.log("$tag: permission denied toggling $pkg", e)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: failed toggling $pkg", t)
                }
            }
            try {
                Handler(Looper.getMainLooper()).post {
                    try {
                        refreshStateMethod.invoke(tile)
                    } catch (_: Throwable) {
                    }
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: post refreshState failed", t)
            }
        }

        safeBefore(handleLongClickMethod, "$tag.handleLongClick") { param ->
            val tile = param.thisObject ?: return@safeBefore
            if (!isCustomTile(tile)) return@safeBefore
            param.setResultValue(null)
            val context = contextField.get(tile) as? Context ?: return@safeBefore
            openGmsSettings(context)
        }
    }

    private fun markCustomTile(tile: Any) {
        synchronized(tileLock) {
            val snapshot = liveCustomTilesLocked()
            if (!GmsTilePolicy.isTrackedInstance(snapshot, tile)) {
                customTileRefs.add(WeakReference(tile))
            }
        }
    }

    private fun isCustomTile(tile: Any?): Boolean {
        if (tile == null) return false
        synchronized(tileLock) {
            return GmsTilePolicy.isTrackedInstance(liveCustomTilesLocked(), tile)
        }
    }

    private fun liveCustomTilesLocked(): List<Any> {
        val live = ArrayList<Any>(customTileRefs.size)
        val iterator = customTileRefs.iterator()
        while (iterator.hasNext()) {
            val ref = iterator.next().get()
            if (ref == null) iterator.remove() else live.add(ref)
        }
        return live
    }

    private fun isGmsEnabled(pm: PackageManager): Boolean {
        val state = try {
            pm.getApplicationEnabledSetting(GmsTilePolicy.CHECK_PACKAGE)
        } catch (_: Throwable) {
            GmsTilePolicy.ENABLED_STATE_DEFAULT
        }
        return GmsTilePolicy.isGmsEnabledState(state)
    }

    private fun openGmsSettings(context: Context) {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(GMS_SETTINGS_PACKAGE, GMS_SETTINGS_ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        val resolvable = try {
            context.packageManager.resolveActivity(
                intent,
                PackageManager.ResolveInfoFlags.of(0L),
            ) != null
        } catch (_: Throwable) {
            false
        }
        if (GmsTilePolicy.longClickAction(resolvable) == GmsLongClickAction.SHOW_TOAST) {
            showLongClickToast(context)
            return
        }
        try {
            context.startActivity(intent)
        } catch (t: Throwable) {
            HookHelper.log("$tag: start GMS settings failed", t)
            showLongClickToast(context)
        }
    }

    private fun showLongClickToast(context: Context) {
        try {
            Toast.makeText(context, "GMS 设置入口不可用（未安装谷歌基础服务）", Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val HOST_ADAPTER_CLASS =
            "com.android.systemui.qs.pipeline.domain.adapter.MiuiQSHostAdapter"
        private const val QS_FACTORY_CLASS = "com.android.systemui.qs.tileimpl.MiuiQSFactory"
        private const val QSTILE_IMPL_CLASS = "com.android.systemui.qs.tileimpl.QSTileImpl"
        private const val SCREEN_LOCK_TILE_CLASS = "com.android.systemui.qs.tiles.ScreenLockTile"
        private const val EXPANDABLE_CLASS = "com.android.systemui.animation.Expandable"
        private const val QSTILE_STATE_CLASS = "com.android.systemui.plugins.qs.QSTile\$State"
        private const val RESOURCE_ICON_CLASS =
            "com.android.systemui.qs.tileimpl.QSTileImpl\$ResourceIcon"
        private const val GMS_SETTINGS_PACKAGE = "com.miui.securitycenter"
        private const val GMS_SETTINGS_ACTIVITY = "com.miui.googlebase.ui.GmsCoreSettings"

        private const val ICON_ON_RES_ID = android.R.drawable.ic_menu_compass
        private const val ICON_OFF_RES_ID = android.R.drawable.ic_menu_close_clear_cancel
    }
}
