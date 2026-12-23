package cn.ianzb.hyperrefine.hook.systemserver

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.function.BiConsumer
import java.util.function.BiPredicate

/**
 * 允许截屏（含录屏 / 虚拟显示采集）。
 *
 * 目标为 `system_server`：保留窗口 Surface 创建时的 secure 标记，其余场景放行
 * `WindowState.isSecureLocked`；将 `ScreenCaptureInternal` 采集参数的安全内容策略置为可采集，
 * 并放开 MIUI 窗口/显示层的采集拦截以及媒体投影虚拟显示的 secure 标志。
 */
class FlagSecureHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.ALLOW_SCREEN_CAPTURE

    override fun init() {
        val loader = target.classLoader ?: throw IllegalStateException("$tag: no classloader")
        deoptimizeSystemServer(loader)
        var hooks = 0

        hooks += hookWindowState(loader)
        hooks += hookScreenCapture(loader)
        hooks += hookDisplayControl(loader)
        hooks += hookVirtualDisplayAdapter(loader)
        hooks += hookDetectionCallbacks(loader)
        hooks += hookMiuiCaptureGuards(loader)

        if (hooks == 0) {
            throw IllegalStateException("$tag: no supported capture hook installed")
        }
    }

    private fun deoptimizeSystemServer(loader: ClassLoader) {
        runCatching {
            findClassOrNull("com.android.server.wm.WindowStateAnimator", loader)
                ?.methodsNamed("createSurfaceLocked") { !Modifier.isAbstract(it.modifiers) }
                ?.forEach { HookHelper.deoptimize(it) }
            findClassOrNull("com.android.server.wm.WindowManagerService", loader)
                ?.methodsNamed("relayoutWindow") { !Modifier.isAbstract(it.modifiers) }
                ?.forEach { HookHelper.deoptimize(it) }
            for (i in 0 until 20) {
                findClassOrNull(
                    "com.android.server.wm.RootWindowContainer\$\$ExternalSyntheticLambda$i",
                    loader,
                )?.let { clazz ->
                    if (BiConsumer::class.java.isAssignableFrom(clazz)) {
                        clazz.methodsNamed("accept", declaredOnly = true)
                            .forEach { HookHelper.deoptimize(it) }
                    }
                }
                findClassOrNull("com.android.server.wm.DisplayContent${'$'}${i}", loader)?.let { clazz ->
                    if (BiPredicate::class.java.isAssignableFrom(clazz)) {
                        clazz.methodsNamed("test", declaredOnly = true)
                            .forEach { HookHelper.deoptimize(it) }
                    }
                }
            }
        }.onFailure { HookHelper.log("$tag: deoptimize system_server failed", it) }
    }

    private fun hookWindowState(loader: ClassLoader): Int {
        val clazz = findClassOrNull("com.android.server.wm.WindowState", loader) ?: return 0
        val methods = clazz.methodsNamed("isSecureLocked") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterCount == 0
        }
        for (method in methods) {
            safeBefore(method, label = "${tag}_isSecureLocked") { param ->
                if (!isSecureSurfaceCreationStack()) {
                    param.setResultValue(false)
                }
            }
        }
        return methods.size
    }

    private fun isSecureSurfaceCreationStack(): Boolean {
        val stack = Thread.currentThread().stackTrace
        val limit = minOf(stack.size, 24)
        for (i in 0 until limit) {
            val name = stack[i].methodName
            if (name == "setInitialSurfaceControlProperties" || name == "createSurfaceLocked") {
                return true
            }
        }
        return false
    }

    private fun hookScreenCapture(loader: ClassLoader): Int {
        val screenCapture = findClassOrNull("android.window.ScreenCaptureInternal", loader)
            ?: findClassOrNull("android.window.ScreenCapture", loader)
            ?: return 0
        val captureArgs = findClassOrNull(screenCapture.name + "\$CaptureArgs", loader) ?: return 0
        val secureField: Field
        val policyValue: Any
        when (val policy = captureArgs.fieldOrNull("mSecureContentPolicy")) {
            null -> {
                val legacy = captureArgs.fieldOrNull("mCaptureSecureLayers") ?: return 0
                secureField = legacy
                policyValue = true
            }
            else -> {
                secureField = policy
                policyValue = 1
            }
        }
        var installed = 0
        for (name in listOf("nativeCaptureDisplay", "nativeCaptureLayers")) {
            val methods = screenCapture.methodsNamed(name) { m ->
                Modifier.isStatic(m.modifiers) && m.parameterCount >= 1
            }
            for (method in methods) {
                safeBefore(method, label = "${tag}_$name") { param ->
                    val args = param.args.getOrNull(0) ?: return@safeBefore
                    if (!captureArgs.isInstance(args)) return@safeBefore
                    if (secureField.type == Int::class.javaPrimitiveType) {
                        secureField.setInt(args, 1)
                    } else if (secureField.type == Boolean::class.javaPrimitiveType) {
                        secureField.setBoolean(args, true)
                    } else {
                        secureField.set(args, policyValue)
                    }
                }
                installed++
            }
        }
        val builder = findClassOrNull(screenCapture.name + "\$CaptureArgs\$Builder", loader)
        if (builder != null) {
            val setError = builder.methodsNamed("setMiCaptureErrorCode") { m ->
                !Modifier.isAbstract(m.modifiers) &&
                    m.parameterCount == 1 &&
                    m.parameterTypes[0] == Int::class.javaPrimitiveType
            }
            for (method in setError) {
                safeBefore(method, label = "${tag}_setMiCaptureErrorCode") { param ->
                    if ((param.args.getOrNull(0) as? Int) == SECURE_DISPLAY_BLOCKED) {
                        param.setArg(0, 0)
                    }
                }
                installed++
            }
        }
        return installed
    }

    private fun hookDisplayControl(loader: ClassLoader): Int {
        val clazz = findClassOrNull("com.android.server.display.DisplayControl", loader) ?: return 0
        val methods = clazz.methodsNamed("createVirtualDisplay") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.parameterCount == 2 &&
                m.parameterTypes[0] == String::class.java &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }
        for (method in methods) {
            safeBefore(method, label = "${tag}_createVirtualDisplay") { param ->
                if (param.args.getOrNull(1) != true) param.setArg(1, true)
            }
        }
        return methods.size
    }

    private fun hookVirtualDisplayAdapter(loader: ClassLoader): Int {
        val clazz = findClassOrNull("com.android.server.display.VirtualDisplayAdapter", loader) ?: return 0
        val methods = clazz.methodsNamed("createVirtualDisplayLocked") { m ->
            !Modifier.isAbstract(m.modifiers) && m.parameterCount >= 4
        }
        for (method in methods) {
            safeBefore(method, label = "${tag}_createVirtualDisplayLocked") { param ->
                val caller = param.args.getOrNull(2) as? Int ?: return@safeBefore
                if (caller >= FIRST_APPLICATION_UID && param.args.getOrNull(1) == null) {
                    return@safeBefore
                }
                for (i in 3 until param.args.size) {
                    val value = param.args[i]
                    if (value is Int) {
                        param.setArg(i, value or VIRTUAL_DISPLAY_FLAG_SECURE)
                        return@safeBefore
                    }
                }
            }
        }
        return methods.size
    }

    private fun hookDetectionCallbacks(loader: ClassLoader): Int {
        var installed = 0
        findClassOrNull("com.android.server.wm.WindowManagerService", loader)?.let { clazz ->
            val methods = clazz.methodsNamed("registerScreenRecordingCallback") { m ->
                !Modifier.isAbstract(m.modifiers) &&
                    m.returnType == Boolean::class.javaPrimitiveType
            }
            for (method in methods) {
                safeBefore(method, label = "${tag}_registerScreenRecordingCallback") { param ->
                    param.setResultValue(false)
                }
                installed++
            }
        }
        findClassOrNull("com.android.server.wm.ActivityTaskManagerService", loader)?.let { clazz ->
            val methods = clazz.methodsNamed("registerScreenCaptureObserver") { m ->
                !Modifier.isAbstract(m.modifiers) && m.parameterCount >= 1
            }
            for (method in methods) {
                safeBefore(method, label = "${tag}_registerScreenCaptureObserver") { param ->
                    param.setResultValue(null)
                }
                installed++
            }
        }
        return installed
    }

    private fun hookMiuiCaptureGuards(loader: ClassLoader): Int {
        var installed = 0
        val classNames = listOf(
            "com.android.server.wm.WindowManagerServiceImpl",
            "com.miui.server.wm.WindowManagerServiceImpl",
            "com.android.server.wm.WindowManagerServiceStubImpl",
            "com.miui.server.wm.WindowManagerServiceStubImpl",
        )
        for (name in classNames) {
            val clazz = findClassOrNull(name, loader) ?: continue
            installed += hookNotAllowCaptureDisplay(clazz, "$tag@$name")
        }
        findClassOrNull("com.android.server.wm.WindowManagerServiceStub", loader)?.let { clazz ->
            installed += hookNotAllowCaptureDisplay(clazz, "$tag@Stub")
        }
        return installed
    }

    private fun hookNotAllowCaptureDisplay(clazz: Class<*>, label: String): Int {
        val methods = clazz.methodsNamed("notAllowCaptureDisplay") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType
        }
        for (method in methods) {
            safeBefore(method, label = "${label}_notAllowCaptureDisplay") { param ->
                param.setResultValue(false)
            }
        }
        return methods.size
    }

    private companion object {
        const val FIRST_APPLICATION_UID = 10000
        const val VIRTUAL_DISPLAY_FLAG_SECURE = 4
        const val SECURE_DISPLAY_BLOCKED = 2
    }
}
