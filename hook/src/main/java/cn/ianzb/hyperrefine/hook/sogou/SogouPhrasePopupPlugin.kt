package cn.ianzb.hyperrefine.hook.sogou

import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 系统常用语插件在输入法进程内由独立类加载器加载，弹窗显示方法可能被调用方内联；
 * 在插件类加载后对其显示入口去优化，保证弹窗显示 Hook 能命中。
 */
internal object SogouPhrasePopupPlugin {

    private const val TAG = "SogouPhrasePopupPlugin"
    private const val MODULE_MANAGER = "android.inputmethodservice.InputMethodModuleManager"
    private const val INJECTOR = "android.inputmethodservice.InputMethodServiceInjector"
    internal const val POPUP_CLASS = "com.miui.inputmethod.InputMethodClipboardPhrasePopupView"

    private val processed = Collections.synchronizedMap(WeakHashMap<Class<*>, Boolean>())
    private var monitorInstalled = false

    @Volatile
    private var injectorLoaderField: Field? = null

    fun install(hostLoader: ClassLoader?) {
        synchronized(this) {
            if (!monitorInstalled) {
                monitorInstalled = true
                val installed = runCatching {
                    val manager = loadFrameworkClass(MODULE_MANAGER, hostLoader)
                        ?: throw IllegalStateException("InputMethodModuleManager not found")
                    injectorLoaderField = loadFrameworkClass(INJECTOR, hostLoader)
                        ?.fieldOrNull("sClassLoader")
                    val loadDexMethods = manager.declaredMethods.filter { method ->
                        method.name == "loadDex" &&
                            method.parameterCount >= 1 &&
                            method.parameterTypes[0] == ClassLoader::class.java &&
                            method.returnType == Void.TYPE &&
                            !Modifier.isAbstract(method.modifiers)
                    }
                    check(loadDexMethods.isNotEmpty()) { "loadDex(ClassLoader, ...) not found" }
                    loadDexMethods.forEach { method ->
                        HookHelper.hookAfter(method) { param ->
                            val fromArgs = param.args.firstOrNull() as? ClassLoader
                            if (fromArgs != null) deoptimizeFrom(fromArgs)
                            val fromStatic = readStaticLoader()
                            if (fromStatic != null && fromStatic !== fromArgs) {
                                deoptimizeFrom(fromStatic)
                            }
                        }
                    }
                    true
                }.getOrElse {
                    HookHelper.log("$TAG: unable to monitor plugin load", it)
                    false
                }
                if (!installed) monitorInstalled = false
            }
        }
        readStaticLoader()?.let(::deoptimizeFrom)
    }

    private fun loadFrameworkClass(name: String, hostLoader: ClassLoader?): Class<*>? =
        runCatching { hostLoader?.loadClass(name) }.getOrNull()
            ?: runCatching { Class.forName(name, false, null) }.getOrNull()
            ?: runCatching { Class.forName(name) }.getOrNull()

    private fun readStaticLoader(): ClassLoader? {
        val field = injectorLoaderField ?: return null
        if (!Modifier.isStatic(field.modifiers)) return null
        return runCatching { field.get(null) as? ClassLoader }.getOrNull()
    }

    private fun deoptimizeFrom(loader: ClassLoader?) {
        if (loader == null) return
        val clazz = runCatching { loader.loadClass(POPUP_CLASS) }.getOrNull() ?: return
        synchronized(processed) {
            if (processed.containsKey(clazz)) return
            val methods = clazz.declaredMethods.filter { it.name == "initPopupWindow" }
            if (methods.isEmpty()) return
            processed[clazz] = true
            for (method in methods) {
                val ok = runCatching { HookHelper.deoptimize(method) }.getOrDefault(false)
                HookHelper.log("$TAG: deoptimize initPopupWindow/${method.parameterTypes.size}=$ok")
            }
        }
    }
}
