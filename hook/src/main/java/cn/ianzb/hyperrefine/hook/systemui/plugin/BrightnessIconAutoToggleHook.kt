/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

internal object BrightnessIconPolicy {
    const val AUTOBRIGHTNESS_SPEC: String = "autobrightness"
    const val ICON_VIEW_CLASS_NAME: String = "android.view.View"

    private val SUPPORTED_COMPONENTS: Set<String> = setOf(
        "miui.systemui.quicksettings.LocalMiuiQSTilePlugin",
        "miui.systemui.controlcenter.MiuiControlCenter",
    )

    fun isSupportedPluginComponent(componentClassName: String?): Boolean =
        componentClassName != null && componentClassName in SUPPORTED_COMPONENTS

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

    fun isInstanceFieldNamed(field: Field?, expectedName: String): Boolean =
        field != null && field.name == expectedName && !Modifier.isStatic(field.modifiers)

    const val ICON_ACTION_NONE: Int = 0
    const val ICON_ACTION_ATTACH: Int = 1
    const val ICON_ACTION_DETACH: Int = 2

    fun shouldAttachClickListener(enabled: Boolean, alreadyBound: Boolean): Boolean =
        enabled && !alreadyBound

    /** 同步点击监听动作：仅在开启且未绑定时挂载，仅在关闭且仍由本模块绑定时移除，其余不动。 */
    fun iconAction(enabled: Boolean, alreadyBound: Boolean): Int = when {
        shouldAttachClickListener(enabled, alreadyBound) -> ICON_ACTION_ATTACH
        !enabled && alreadyBound -> ICON_ACTION_DETACH
        else -> ICON_ACTION_NONE
    }

    /** 异步清理任务执行前重新检查开关：仍关闭才允许清理，已重新开启则跳过过期任务。 */
    fun shouldRunPendingDetach(enabledNow: Boolean): Boolean = !enabledNow

    /**
     * 记录并恢复绑定前原始 `isClickable` 的点击监听绑定器（与具体 View 类型解耦）。
     * 解绑时先清监听再恢复原始 `isClickable`（`setOnClickListener(null)` 本身不会还原 clickable 标志）。
     */
    internal class ClickListenerBinder<T>(
        private val setListener: (T, (() -> Unit)?) -> Unit,
        private val getClickable: (T) -> Boolean,
        private val setClickable: (T, Boolean) -> Unit,
    ) {
        private val lock = Any()
        private val originalClickable = WeakHashMap<T, Boolean>()

        fun isBound(target: T): Boolean = synchronized(lock) {
            originalClickable.containsKey(target)
        }

        fun bind(target: T, listener: () -> Unit) {
            synchronized(lock) {
                if (!originalClickable.containsKey(target)) {
                    originalClickable[target] = getClickable(target)
                }
            }
            setListener(target, listener)
        }

        fun unbind(target: T) {
            val original = synchronized(lock) {
                if (!originalClickable.containsKey(target)) return
                originalClickable.remove(target) ?: false
            }
            setListener(target, null)
            setClickable(target, original)
        }

        fun unbindAll() {
            val targets = synchronized(lock) { originalClickable.keys.filterNotNull() }
            for (target in targets) unbind(target)
        }
    }

    internal class SessionScope<T>(
        val loader: Any,
        val binder: ClickListenerBinder<T>,
        private val activeCheck: () -> Boolean,
    ) {
        fun isActive(): Boolean = activeCheck()
    }

    /**
     * 插件会话监听与绑定生命周期管理（与具体偏好框架解耦，便于释放与复用校验）：
     * - 同一 [loader] 已有活动会话时直接返回 false，不重复执行方法挂载与监听注册；
     * - 新 [loader]（插件重载）替换会话后释放旧会话：注销旧偏好监听、解除强引用并恢复旧 View 原始 `isClickable`；
     * - 任何时刻最多保留一个活动会话监听；旧会话回调和过期异步清理均先检查 `isActive()` 与当前开关状态。
     */
    internal class PluginSessionController<T>(
        private val createBinder: () -> ClickListenerBinder<T>,
        private val registerPrefListener: (onChange: () -> Unit) -> Any?,
        private val unregisterPrefListener: (handle: Any?) -> Unit,
        private val readEnabled: () -> Boolean,
        private val postToMain: (action: () -> Unit) -> Unit,
    ) {
        private class ActiveSession<T>(
            val loader: Any,
            val token: Any,
            val scope: SessionScope<T>,
            @Volatile var prefHandle: Any? = null,
        )

        private val lock = Any()
        private var current: ActiveSession<T>? = null

        fun activeScope(): SessionScope<T>? = synchronized(lock) { current?.scope }

        /** 显式释放当前会话：注销偏好监听、解除强引用并恢复所有绑定 View 原始交互属性。 */
        fun releaseCurrent() {
            val session = synchronized(lock) {
                val old = current
                current = null
                old
            } ?: return
            cleanupSession(session)
        }

        /**
         * 为 [loader] 安装会话（先挂方法回调再注册偏好监听），随后释放被替换的旧会话。
         * 返回 false 表示 [loader] 已是当前活动会话，未发生任何重复注册；挂载失败回滚到原会话并向上抛出。
         */
        fun install(loader: Any, setupHooks: (SessionScope<T>) -> Unit): Boolean {
            val token = Any()
            val session: ActiveSession<T>
            val previous: ActiveSession<T>?
            synchronized(lock) {
                if (current?.loader === loader) return false
                session = ActiveSession(loader, token, SessionScope(loader, createBinder()) {
                    synchronized(lock) { current?.token === token }
                }, null)
                previous = current
                current = session
            }
            try {
                setupHooks(session.scope)
                val handle = registerPrefListener {
                    if (session.scope.isActive() && !readEnabled()) {
                        postToMain {
                            if (session.scope.isActive() && shouldRunPendingDetach(readEnabled())) {
                                session.scope.binder.unbindAll()
                            }
                        }
                    }
                }
                session.prefHandle = handle
                if (!session.scope.isActive()) cleanupSession(session)
            } catch (t: Throwable) {
                synchronized(lock) {
                    if (current === session) current = previous
                }
                cleanupSession(session)
                throw t
            }
            if (previous != null) cleanupSession(previous)
            return true
        }

        private fun cleanupSession(session: ActiveSession<T>) {
            synchronized(session) {
                val handle = session.prefHandle
                session.prefHandle = null
                try {
                    unregisterPrefListener(handle)
                } catch (_: Throwable) {
                }
                try {
                    session.scope.binder.unbindAll()
                } catch (_: Throwable) {
                }
            }
        }
    }
}

/**
 * 点击控制中心亮度图标切换自动亮度（不新增角标 / 悬浮 View）。
 *
 * 当前插件 `BrightnessSliderController` 的亮度图标（`ToggleSliderViewHolder.getIcon()`）
 * 官方从不设置 `OnClickListener`（拖动与长按监听器都挂在 `slider` 上），给图标设置点击监听
 * 不会覆盖滑条拖动或长按。点击后沿用官方链路：
 * `brightnessPanelController.get().getDelegate().tilesDelegate.getQSTile("autobrightness")`
 * 再调用接口 `QSTile.click(Expandable)`（传 null），由官方 `AutoBrightnessTile` 处理切换。
 * 所有必需类 / 字段 / 方法先解析校验，任一不符则不挂载（fail-closed）。
 * 开关关闭时移除监听并恢复绑定前的原始 `isClickable`，让图标回到原生交互状态；主线程异步清理
 * 执行前重新读取开关状态并确认会话仍活动，快速关闭再开启时跳过过期清理任务，不误删重新开启后的监听。
 * 偏好监听按插件会话持有可注销句柄：同一插件 ClassLoader 不重复注册；插件重载产生新 ClassLoader 时
 * 先建立新会话再注销旧监听、释放旧 View 绑定，任何时刻最多保留一个活动偏好监听；解析失败不替换现有会话。
 */
class BrightnessIconAutoToggleHook : BaseHook() {

    override val key: String = ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE

    override fun init() {
        val loader = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val registered = SystemUiPluginBridge.register(
            loader = loader,
            key = "a2_brightness_icon_auto_toggle",
            componentMatcher = { BrightnessIconPolicy.isSupportedPluginComponent(it) },
            oncePerLoader = true,
            action = { _, pluginCl -> installInPlugin(pluginCl) },
        )
        if (!registered) throw IllegalStateException("$tag: SystemUiPluginBridge register failed")
    }

    private fun installInPlugin(pluginCl: ClassLoader) {
        val controllerCls = findClassOrNull(BRIGHTNESS_CONTROLLER_CLASS, pluginCl) ?: return
        val getSliderHolder = controllerCls.methodOrNull("getSliderHolder")
            ?: throw NoSuchMethodException("$tag: getSliderHolder missing")
        val holderCls = getSliderHolder.returnType
        val getIcon = holderCls.methodOrNull("getIcon")
            ?: throw NoSuchMethodException("$tag: ToggleSliderViewHolder.getIcon missing")
        val onBind = controllerCls.methodOrNull("onBindViewHolder")
            ?: throw NoSuchMethodException("$tag: onBindViewHolder missing")
        val onCreate = controllerCls.methodOrNull("onCreate")
            ?: throw NoSuchMethodException("$tag: onCreate missing")
        val updateIconProgress = controllerCls.methodOrNull(
            "updateIconProgress",
            Boolean::class.javaPrimitiveType!!,
        ) ?: throw NoSuchMethodException("$tag: updateIconProgress(boolean) missing")

        val providerField = controllerCls.fieldOrNull("brightnessPanelController")
            ?: throw NoSuchFieldException("$tag: brightnessPanelController missing")
        val providerGet = providerField.type.methodOrNull("get")
            ?: throw NoSuchMethodException("$tag: panel provider get() missing")
        val panelCls = findClassOrNull(BRIGHTNESS_PANEL_CONTROLLER_CLASS, pluginCl)
            ?: throw ClassNotFoundException(BRIGHTNESS_PANEL_CONTROLLER_CLASS)
        val getDelegate = panelCls.methodOrNull("getDelegate")
            ?: throw NoSuchMethodException("$tag: BrightnessPanelController.getDelegate missing")
        val delegateCls = getDelegate.returnType
        val tilesDelegateField = delegateCls.fieldOrNull("tilesDelegate")
            ?: throw NoSuchFieldException("$tag: tilesDelegate missing")
        val getQSTile = tilesDelegateField.type.methodOrNull("getQSTile", String::class.java)
            ?: throw NoSuchMethodException("$tag: BrightnessPanelTilesDelegate.getQSTile(String) missing")
        val qstileIface = getQSTile.returnType
        val expandableCls = findClassOrNull(EXPANDABLE_CLASS, qstileIface.classLoader)
            ?: throw ClassNotFoundException(EXPANDABLE_CLASS)
        val clickMethod = qstileIface.methodOrNull("click", expandableCls)
            ?: throw NoSuchMethodException("$tag: QSTile.click(Expandable) missing")

        check(BrightnessIconPolicy.isMethodSignature(getSliderHolder, "getSliderHolder", emptyList(), holderCls.name))
        check(BrightnessIconPolicy.isMethodSignature(getIcon, "getIcon", emptyList(), BrightnessIconPolicy.ICON_VIEW_CLASS_NAME))
        check(BrightnessIconPolicy.isMethodSignature(onBind, "onBindViewHolder", emptyList(), "void"))
        check(BrightnessIconPolicy.isMethodSignature(onCreate, "onCreate", emptyList(), "void"))
        check(BrightnessIconPolicy.isMethodSignature(updateIconProgress, "updateIconProgress", listOf("boolean"), "void"))
        check(BrightnessIconPolicy.isInstanceFieldNamed(providerField, "brightnessPanelController"))
        check(BrightnessIconPolicy.isMethodSignature(providerGet, "get", emptyList(), "java.lang.Object"))
        check(BrightnessIconPolicy.isMethodSignature(getDelegate, "getDelegate", emptyList(), delegateCls.name))
        check(BrightnessIconPolicy.isInstanceFieldNamed(tilesDelegateField, "tilesDelegate"))
        check(BrightnessIconPolicy.isMethodSignature(getQSTile, "getQSTile", listOf("java.lang.String"), qstileIface.name))
        check(BrightnessIconPolicy.isMethodSignature(clickMethod, "click", listOf(expandableCls.name), "void"))
        check(qstileIface.isInterface)

        sessionController().install(pluginCl) { scope ->
            val prefKey = ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE
            val clickBinder = scope.binder
            val syncIcon: (Any) -> Unit = sync@{ controller ->
                if (!scope.isActive()) return@sync
                val holder = getSliderHolder.invoke(controller)
                val iconView = if (holder != null) getIcon.invoke(holder) as? View else null
                if (iconView != null) {
                    val action = BrightnessIconPolicy.iconAction(
                        HookPrefs.getBoolean(prefKey, false),
                        clickBinder.isBound(iconView),
                    )
                    when (action) {
                        BrightnessIconPolicy.ICON_ACTION_ATTACH -> {
                            clickBinder.bind(iconView) iconClick@{
                                if (!scope.isActive() || !HookPrefs.getBoolean(prefKey, false)) return@iconClick
                                try {
                                    val provider = providerField.get(controller) ?: return@iconClick
                                    val panel = providerGet.invoke(provider) ?: return@iconClick
                                    if (!panelCls.isInstance(panel)) return@iconClick
                                    val delegate = getDelegate.invoke(panel) ?: return@iconClick
                                    val tilesDelegate = tilesDelegateField.get(delegate) ?: return@iconClick
                                    val tile = getQSTile.invoke(
                                        tilesDelegate,
                                        BrightnessIconPolicy.AUTOBRIGHTNESS_SPEC,
                                    ) ?: return@iconClick
                                    clickMethod.invoke(tile, null)
                                } catch (t: Throwable) {
                                    HookHelper.log("$tag: toggle auto brightness failed", t)
                                }
                            }
                        }
                        BrightnessIconPolicy.ICON_ACTION_DETACH -> {
                            clickBinder.unbind(iconView)
                        }
                        else -> Unit
                    }
                }
            }

            safeAfter(onCreate, "$tag.onCreate") { param ->
                val owner = param.thisObject ?: return@safeAfter
                syncIcon(owner)
            }
            safeAfter(onBind, "$tag.onBindViewHolder") { param ->
                val owner = param.thisObject ?: return@safeAfter
                syncIcon(owner)
            }
            safeAfter(updateIconProgress, "$tag.updateIconProgress") { param ->
                val owner = param.thisObject ?: return@safeAfter
                syncIcon(owner)
            }
        }
    }

    companion object {
        private const val BRIGHTNESS_CONTROLLER_CLASS =
            "miui.systemui.controlcenter.panel.main.brightness.BrightnessSliderController"
        private const val BRIGHTNESS_PANEL_CONTROLLER_CLASS =
            "miui.systemui.controlcenter.panel.secondary.brightness.BrightnessPanelController"
        private const val EXPANDABLE_CLASS = "com.android.systemui.animation.Expandable"

        private val sessionControllerLock = Any()

        @Volatile
        private var sessionControllerInstance: BrightnessIconPolicy.PluginSessionController<View>? = null

        private fun sessionController(): BrightnessIconPolicy.PluginSessionController<View> {
            sessionControllerInstance?.let { return it }
            return synchronized(sessionControllerLock) {
                sessionControllerInstance ?: createSessionController().also { sessionControllerInstance = it }
            }
        }

        private fun createSessionController(): BrightnessIconPolicy.PluginSessionController<View> {
            val mainHandler = Handler(Looper.getMainLooper())
            return BrightnessIconPolicy.PluginSessionController(
                createBinder = {
                    BrightnessIconPolicy.ClickListenerBinder<View>(
                        setListener = { view, callback ->
                            try {
                                view.setOnClickListener(callback?.let { action -> View.OnClickListener { action() } })
                            } catch (_: Throwable) {
                            }
                        },
                        getClickable = { view -> runCatching { view.isClickable }.getOrDefault(true) },
                        setClickable = { view, clickable ->
                            try {
                                view.isClickable = clickable
                            } catch (_: Throwable) {
                            }
                        },
                    )
                },
                registerPrefListener = { onChange -> HookPrefs.registerListenerHandle(onChange) },
                unregisterPrefListener = { handle ->
                    HookPrefs.unregisterListener(handle as? SharedPreferences.OnSharedPreferenceChangeListener)
                },
                readEnabled = {
                    HookPrefs.getBoolean(ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE, false)
                },
                postToMain = { action -> mainHandler.post { action() } },
            )
        }
    }
}
