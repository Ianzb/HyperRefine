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
package cn.ianzb.hyperrefine.hook.systemui.statusbar

import android.content.Context
import android.os.SystemClock
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 状态栏空白区域单击 / 双击自定义动作。
 *
 * 锚点 `StatusBarClickTool.invokeInputManager(boolean)` 由 SystemUI 原生空白区域点击路径调用；
 * 仅当动态岛未在显示、读取到动态岛命令队列的禁用状态流且未被系统禁用掩码拦截并通过防抖后才接管，
 * 其余情况完整放行原生点击行为。
 */
class StatusBarTapActionHook : BaseHook() {
    override val key: String = StatusBarExtraKeys.SINGLE_TAP_ACTION
    override val keys: List<String> = listOf(
        StatusBarExtraKeys.SINGLE_TAP_ACTION,
        StatusBarExtraKeys.DOUBLE_TAP_ACTION,
    )

    private var currentApplicationMethod: Method? = null

    override fun init() {
        val loader = target.classLoader
        val toolClass = findClassOrNull(
            "com.miui.systemui.statusbar.StatusBarClickTool",
            loader,
        ) ?: throw IllegalStateException("StatusBarClickTool not found")

        val clickMethod = toolClass.methodOrNull("invokeInputManager", Boolean::class.javaPrimitiveType!!)
            ?: throw IllegalStateException("StatusBarClickTool.invokeInputManager(boolean) not found")
        if (Modifier.isStatic(clickMethod.modifiers) ||
            clickMethod.parameterTypes.size != 1 ||
            clickMethod.parameterTypes[0] != Boolean::class.javaPrimitiveType ||
            clickMethod.returnType != Void.TYPE
        ) {
            throw IllegalStateException("StatusBarClickTool.invokeInputManager signature mismatch")
        }

        val commandQueueField = toolClass.fieldOrNull("commandQueue")
            ?: throw IllegalStateException("StatusBarClickTool.commandQueue not found")
        if (Modifier.isStatic(commandQueueField.modifiers)) {
            throw IllegalStateException("StatusBarClickTool.commandQueue must be an instance field")
        }
        val repositoryClass = findClassOrNull(COMMAND_QUEUE_REPOSITORY_CLASS, loader)
        val disableStateField = repositoryClass?.fieldOrNull(DISABLE_STATE_FIELD)
            ?.takeIf { !Modifier.isStatic(it.modifiers) }
            ?: commandQueueField.type.fieldOrNull(DISABLE_STATE_FIELD)
                ?.takeIf { !Modifier.isStatic(it.modifiers) }
            ?: throw IllegalStateException(
                "${repositoryClass?.name ?: commandQueueField.type.name}.$DISABLE_STATE_FIELD not found"
            )
        val disableStateReader = StatusBarTapValueReader.FlowAccessor(disableStateField.type)

        // 超级岛状态锚点：与原生一致，超级岛正在显示时点击不接管。
        val islandField = toolClass.fieldOrNull(ISLAND_FIELD)
            ?.takeIf { !Modifier.isStatic(it.modifiers) }
            ?: throw IllegalStateException("StatusBarClickTool.$ISLAND_FIELD not found")
        val islandLazyGet = islandField.type.methodOrNull("get")
            ?.takeIf { it.parameterTypes.isEmpty() && !Modifier.isStatic(it.modifiers) }
            ?: throw IllegalStateException("${islandField.type.name}.get() not found")
        val islandControllerClass = findClassOrNull(ISLAND_CONTROLLER_CLASS, loader)
            ?: throw IllegalStateException("$ISLAND_CONTROLLER_CLASS not found")
        val registerFlowField = islandControllerClass.fieldOrNull(REGISTER_FLOW_FIELD)
            ?.takeIf { !Modifier.isStatic(it.modifiers) }
            ?: throw IllegalStateException("$ISLAND_CONTROLLER_CLASS.$REGISTER_FLOW_FIELD not found")
        val registerFlowReader = StatusBarTapValueReader.FlowAccessor(registerFlowField.type)

        currentApplicationMethod = runCatching {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication")
        }.getOrNull()

        val lastClicks: MutableMap<Any, Long> = Collections.synchronizedMap(WeakHashMap<Any, Long>())

        safeBefore(clickMethod, label = "statusBarTapAction") { param ->
            val tool = param.thisObject?.takeIf { toolClass.isInstance(it) } ?: return@safeBefore
            val isDoubleTap = param.args.firstOrNull() as? Boolean ?: return@safeBefore

            val action = StatusBarTapActionPolicy.resolveAction(
                isDoubleTap = isDoubleTap,
                single = HookPrefs.getString(
                    StatusBarExtraKeys.SINGLE_TAP_ACTION,
                    StatusBarExtraKeys.ACTION_DEFAULT,
                ),
                double = HookPrefs.getString(
                    StatusBarExtraKeys.DOUBLE_TAP_ACTION,
                    StatusBarExtraKeys.ACTION_DEFAULT,
                ),
            )
            if (action == StatusBarExtraKeys.ACTION_DEFAULT) return@safeBefore

            // 超级岛显示中或状态未知时放行原生（原生同样会忽略此次点击）。
            val islandShowing = readIslandShowing(
                tool,
                islandField,
                islandLazyGet,
                registerFlowField,
                registerFlowReader,
            )
            if (islandShowing != false) return@safeBefore

            val disableState = readDisableState(tool, commandQueueField, disableStateField, disableStateReader)
            val now = SystemClock.elapsedRealtime()
            val decision = synchronized(lastClicks) {
                val lastClick = lastClicks[tool]
                val result = StatusBarTapActionPolicy.decide(
                    action = action,
                    disableState = disableState,
                    flowAvailable = disableState != null,
                    lastClickMs = lastClick,
                    nowMs = now,
                )
                if (result == TapDecision.HANDLE) lastClicks[tool] = now
                result
            }
            when (decision) {
                TapDecision.PROCEED -> return@safeBefore
                TapDecision.SWALLOW -> param.setResultValue(null)
                TapDecision.HANDLE -> {
                    if (action != StatusBarExtraKeys.ACTION_DISABLED) {
                        runTapAction(action)
                    }
                    param.setResultValue(null)
                }
            }
        }
    }

    private fun readIslandShowing(
        tool: Any,
        islandField: Field,
        lazyGet: Method,
        registerFlowField: Field,
        flowReader: StatusBarTapValueReader.FlowAccessor,
    ): Boolean? {
        return try {
            val lazy = islandField.get(tool) ?: return null
            val controller = lazyGet.invoke(lazy) ?: return null
            if (!registerFlowField.declaringClass.isInstance(controller)) return null
            val flow = registerFlowField.get(controller) ?: return null
            StatusBarTapValueReader.readFlow(flowReader, flow) as? Boolean
        } catch (_: Throwable) {
            null
        }
    }

    /** 读取动态岛命令队列的禁用状态位；任一环节缺失或解析失败一律视为不可用并放行原生。 */
    private fun readDisableState(
        tool: Any,
        commandQueueField: Field,
        disableStateField: Field,
        flowReader: StatusBarTapValueReader.FlowAccessor,
    ): Int? {
        val queue = runCatching { commandQueueField.get(tool) }.getOrNull() ?: return null
        val stateFlow = runCatching { disableStateField.get(queue) }.getOrNull()
            ?: runCatching {
                queue.javaClass.fieldOrNull(DISABLE_STATE_FIELD)?.get(queue)
            }.getOrNull()
            ?: return null
        val value = StatusBarTapValueReader.readFlow(flowReader, stateFlow) ?: return null
        return StatusBarTapValueReader.extractFirstInt(value)
    }

    private fun runTapAction(action: String) {
        val context = currentApplicationContext()
        if (context == null) {
            HookHelper.log("${javaClass.simpleName}: context unavailable action=$action")
            return
        }
        runCatching { StatusBarTapActionExecutor.execute(context, action) }
            .onFailure { HookHelper.log("${javaClass.simpleName}: action failed action=$action", it) }
    }

    private fun currentApplicationContext(): Context? {
        val method = currentApplicationMethod ?: return null
        return runCatching { method.invoke(null) as? Context }.getOrNull()
    }

    private companion object {
        const val COMMAND_QUEUE_REPOSITORY_CLASS =
            "com.android.systemui.statusbar.notification.data.repository.DynamicIslandCommandQueueRepository"
        const val DISABLE_STATE_FIELD = "disableState"
        const val ISLAND_FIELD = "statusBarIsland"
        const val ISLAND_CONTROLLER_CLASS =
            "com.android.systemui.statusbar.StatusBarIslandControllerImpl"
        const val REGISTER_FLOW_FIELD = "registerFlow"
    }
}
