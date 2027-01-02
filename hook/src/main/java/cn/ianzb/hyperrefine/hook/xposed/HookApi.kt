@file:Suppress("unused")

package cn.ianzb.hyperrefine.hook.xposed

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method

/**
 * 传递给 hook 回调的参数包装。
 */
class HookParam(
    val executable: Any?,
    val thisObject: Any?,
    args: List<Any?>,
) {
    private val originalArgs: List<Any?> = args
    private var mutableArgs: MutableList<Any?>? = null

    /** 当前参数（可被 [setArg] 修改）。 */
    val args: List<Any?> get() = mutableArgs ?: originalArgs

    /** 参数是否被 [setArg] 修改：修改后 [HookHelper.hookBefore] 会以新参数继续原调用。 */
    var argsModified: Boolean = false
        private set

    var result: Any? = null
    var hasResult: Boolean = false
    var throwable: Throwable? = null

    /**
     * 替换第 [index] 个参数。
     *
     * 仅在 [HookHelper.hookBefore] 中生效（`hookAfter` 时原方法已执行完毕）。
     */
    fun setArg(index: Int, value: Any?) {
        val list = mutableArgs ?: originalArgs.toMutableList().also { mutableArgs = it }
        list[index] = value
        argsModified = true
    }

    fun setResultValue(value: Any?) {
        result = value
        hasResult = true
    }
}

typealias BeforeHook = (HookParam) -> Unit
typealias AfterHook = (HookParam) -> Unit
typealias ReplaceHook = (HookParam) -> Any?

/**
 * libxposed [Hooker] 的具名实现。
 *
 * `XposedInterface` 是 compileOnly 的框架接口，若直接用 Kotlin Lambda 做 SAM 转换，会被编译成
 * invokedynamic（`$$ExternalSyntheticLambda`），R8 无法用 keep 规则匹配，进而破坏 `intercept`
 * 实现（`AbstractMethodError`，所有 hook 失效）。这里改为普通类，交由 `-keep` 规则保留。
 */
private class ChainHooker(
    private val callback: (XposedInterface.Chain) -> Any?,
) : Hooker {
    override fun intercept(chain: XposedInterface.Chain): Any? = callback(chain)
}

/**
 * libxposed API 102 的二次封装门面。
 *
 * - 统一挂载入口（before / after / replace / intercept / 批量）
 * - 所有 [HookHandle] 自动登记到 [HookRegistry]，便于统一卸载
 */
object HookHelper {

    private const val LOG_TAG = "MiuixTemplate"
    private val callbackErrorLogged = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private lateinit var xposed: XposedInterface

    @Volatile
    private var moduleApkPath: String? = null

    fun init(module: XposedInterface) {
        xposed = module
        moduleApkPath = runCatching { module.moduleApplicationInfo.sourceDir }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    /** 模块 APK 的绝对路径；供目标进程 Hook 读取模块内 assets。 */
    fun moduleApkPath(): String? = moduleApkPath

    internal fun openRemoteFile(name: String): android.os.ParcelFileDescriptor = xposed.openRemoteFile(name)

    /**
     * 对方法 / 构造器去优化，确保被内联调用的 hook 点能真正命中。
     * 返回是否成功；未初始化或框架不支持时静默返回 false。
     */
    fun deoptimize(executable: Executable): Boolean =
        if (::xposed.isInitialized) runCatching { xposed.deoptimize(executable) }.getOrDefault(false) else false

    fun log(message: String) {
        try {
            if (::xposed.isInitialized) xposed.log(4, LOG_TAG, message)
        } catch (_: Throwable) {
        }
    }

    fun log(message: String, throwable: Throwable) {
        try {
            if (::xposed.isInitialized) xposed.log(6, LOG_TAG, message, throwable)
        } catch (_: Throwable) {
        }
    }

    private fun logCallbackError(executable: Executable, phase: String, t: Throwable) {
        val owner = executable.declaringClass.name
        logCallbackError("$owner#${executable.name}", phase, t)
    }

    private fun logCallbackError(target: String, phase: String, t: Throwable) {
        val key = "$target#$phase"
        if (callbackErrorLogged.add(key)) {
            log("hook callback error [$phase] $target", t)
        }
    }

    // ---------------- 基础挂载 ----------------

    fun intercept(
        executable: Executable,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
        mode: ExceptionMode = ExceptionMode.DEFAULT,
        hooker: (XposedInterface.Chain) -> Any?,
    ): HookHandle {
        val handle = xposed.hook(executable)
            .setPriority(priority)
            .setExceptionMode(mode)
            .intercept(ChainHooker(hooker))
        HookRegistry.register(handle)
        return handle
    }

    fun hookBefore(
        executable: Executable,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
        callback: BeforeHook,
    ): HookHandle = intercept(executable, priority) { chain ->
        val param = HookParam(executable, chain.thisObject, chain.args)
        val completed = try {
            callback(param)
            true
        } catch (t: Throwable) {
            logCallbackError(executable, "before", t)
            false
        }
        if (!completed) {
            chain.proceed()
        } else {
            when {
                param.hasResult -> param.result
                param.argsModified -> chain.proceed(param.args.toTypedArray())
                else -> chain.proceed()
            }
        }
    }

    fun hookAfter(
        executable: Executable,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
        callback: AfterHook,
    ): HookHandle = intercept(executable, priority) { chain ->
        val original = chain.proceed()
        val param = HookParam(executable, chain.thisObject, chain.args)
        param.result = original
        param.hasResult = true
        try {
            callback(param)
            param.result
        } catch (t: Throwable) {
            logCallbackError(executable, "after", t)
            original
        }
    }

    fun hookReplace(
        executable: Executable,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
        callback: ReplaceHook,
    ): HookHandle = intercept(executable, priority) { chain ->
        val param = HookParam(executable, chain.thisObject, chain.args)
        try {
            callback(param)
        } catch (t: Throwable) {
            logCallbackError(executable, "replace", t)
            chain.proceed()
        }
    }

    fun hookClassInitializer(
        clazz: Class<*>,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
        callback: BeforeHook,
    ): HookHandle {
        val handle = xposed.hookClassInitializer(clazz)
            .setPriority(priority)
            .intercept(ChainHooker { chain ->
                val param = HookParam(clazz, null, emptyList())
                try {
                    callback(param)
                } catch (t: Throwable) {
                    logCallbackError("${clazz.name}#<clinit>", phase = "clinit", t = t)
                }
                chain.proceed()
            })
        HookRegistry.register(handle)
        return handle
    }

    // ---------------- 查找并挂载 ----------------

    fun findAndHookMethod(
        clazz: Class<*>,
        methodName: String,
        vararg parameterTypes: Class<*>,
        callback: BeforeHook,
    ): HookHandle = hookBefore(clazz.findMethod(methodName, parameterTypes), callback = callback)

    fun findAndHookMethodAfter(
        clazz: Class<*>,
        methodName: String,
        vararg parameterTypes: Class<*>,
        callback: AfterHook,
    ): HookHandle = hookAfter(clazz.findMethod(methodName, parameterTypes), callback = callback)

    fun findAndHookMethodReplace(
        clazz: Class<*>,
        methodName: String,
        vararg parameterTypes: Class<*>,
        callback: ReplaceHook,
    ): HookHandle = hookReplace(clazz.findMethod(methodName, parameterTypes), callback = callback)

    fun findAndHookMethod(
        className: String,
        classLoader: ClassLoader?,
        methodName: String,
        vararg parameterTypes: Class<*>,
        callback: BeforeHook,
    ): HookHandle = findAndHookMethod(
        Reflect.findClass(className, classLoader), methodName, *parameterTypes, callback = callback
    )

    fun findAndHookConstructor(
        clazz: Class<*>,
        vararg parameterTypes: Class<*>,
        callback: BeforeHook,
    ): HookHandle = hookBefore(clazz.findConstructor(parameterTypes), callback = callback)

    fun findAndHookConstructorAfter(
        clazz: Class<*>,
        vararg parameterTypes: Class<*>,
        callback: AfterHook,
    ): HookHandle = hookAfter(clazz.findConstructor(parameterTypes), callback = callback)

    fun hookAllMethods(
        clazz: Class<*>,
        methodName: String,
        callback: BeforeHook,
    ): List<HookHandle> = clazz.declaredMethods
        .filter { it.name == methodName }
        .map { hookBefore(it, callback = callback) }

    fun hookAllConstructors(
        clazz: Class<*>,
        callback: BeforeHook,
    ): List<HookHandle> = clazz.declaredConstructors
        .map { hookBefore(it, callback = callback) }

    // ---------------- 调用原方法 ----------------

    /** 绕过所有 hook 直接调用原方法实现，供 hook 回调内部调用已被拦截的方法（防递归）。 */
    fun invokeOrigin(method: Method, thisObject: Any?, vararg args: Any?): Any? {
        if (!::xposed.isInitialized) {
            method.isAccessible = true
            return method.invoke(thisObject, *args)
        }
        return try {
            xposed.getInvoker(method).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(thisObject, *args)
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.cause ?: e
        }
    }

    fun invokeOriginal(method: Method, thisObject: Any?, vararg args: Any?): Any? {
        method.isAccessible = true
        return method.invoke(thisObject, *args)
    }

    fun invokeOriginal(constructor: Constructor<*>, vararg args: Any?): Any? {
        constructor.isAccessible = true
        return constructor.newInstance(*args)
    }

    // ---------------- 内部辅助 ----------------

    private fun Class<*>.findMethod(name: String, parameterTypes: Array<out Class<*>>): Method {
        val method = getDeclaredMethod(name, *parameterTypes)
        method.isAccessible = true
        return method
    }

    private fun Class<*>.findConstructor(parameterTypes: Array<out Class<*>>): Constructor<*> {
        val constructor = getDeclaredConstructor(*parameterTypes)
        constructor.isAccessible = true
        return constructor
    }
}

/**
 * 统一登记 HookHandle，供卸载使用。
 */
object HookRegistry {
    private val handles = java.util.concurrent.CopyOnWriteArrayList<HookHandle>()

    fun register(handle: HookHandle) {
        handles.add(handle)
    }

    fun unhookAll() {
        handles.forEach {
            try {
                it.unhook()
            } catch (_: Throwable) {
            }
        }
        handles.clear()
    }

    fun size(): Int = handles.size
}
