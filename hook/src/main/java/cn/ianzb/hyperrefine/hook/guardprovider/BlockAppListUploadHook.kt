package cn.ianzb.hyperrefine.hook.guardprovider

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 阻止自动上传已安装应用列表：仅跳过自动触发的全量应用列表上报，
 * 保留显式上报路径以及本地病毒检测、单应用查杀。
 */
class BlockAppListUploadHook : BaseHook() {

    override val key: String = GuardProviderKeys.BLOCK_APP_LIST_UPLOAD

    override fun useDexKit(): Boolean = true

    private var uploadMethod: Method? = null
    private var engineCaller: Method? = null
    private var virusTaskCaller: Method? = null

    private val automaticUpload = ThreadLocal<Boolean>()

    override fun initDexKit(): Boolean {
        val upload = requiredMember<Method>("app_list_upload") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("AntiDefraudAppManager", "updateAllDetectApps error, ")
                    paramTypes(Context::class.java)
                    returnType(Void.TYPE)
                    addCaller(
                        MethodMatcher().declaredClass("com.miui.guardprovider.engine.mi.MiEngineNG")
                    )
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: app list upload method not found")
        }
        validateUploadMethod(upload)

        val uploadDescriptor =
            "L${upload.declaringClass.name.replace('.', '/')};->${upload.name}(Landroid/content/Context;)V"
        val engine = requiredMember<Method>("app_list_upload_engine_caller") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass("com.miui.guardprovider.engine.mi.MiEngineNG")
                    addInvoke(uploadDescriptor)
                    paramCount(1)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: engine upload caller not found")
        }
        check(
            !Modifier.isStatic(engine.modifiers) &&
                engine.returnType == Void.TYPE &&
                engine.parameterTypes.size == 1
        ) { "$tag: unexpected engine upload caller signature" }

        val virusTask = requiredMember<Method>("app_list_upload_virus_task") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("https://api.sec.miui.com/antivirus/viruses")
                    addInvoke(uploadDescriptor)
                    paramCount(0)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: virus task upload caller not found")
        }
        check(
            !Modifier.isStatic(virusTask.modifiers) &&
                virusTask.returnType == Void.TYPE &&
                virusTask.parameterTypes.isEmpty() &&
                Runnable::class.java.isAssignableFrom(virusTask.declaringClass)
        ) { "$tag: unexpected virus task upload caller signature" }

        uploadMethod = upload
        engineCaller = engine
        virusTaskCaller = virusTask
        return true
    }

    override fun init() {
        val upload = uploadMethod ?: error("$tag: upload method not initialized")
        val engine = engineCaller ?: error("$tag: engine caller not initialized")
        val virusTask = virusTaskCaller ?: error("$tag: virus task caller not initialized")

        HookHelper.hookBefore(upload) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected upload arg count=${args.size}")
                    return@hookBefore
                }
                val context = args[0]
                if (context != null && context !is Context) {
                    HookHelper.log("$tag: unexpected upload arg type=${context.javaClass.name}")
                    return@hookBefore
                }
                if (automaticUpload.get() == true) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: upload hook failed", t)
            }
        }

        listOf(engine, virusTask).forEach { caller ->
            HookHelper.intercept(caller) { chain ->
                val previous = automaticUpload.get()
                automaticUpload.set(true)
                try {
                    chain.proceed()
                } finally {
                    if (previous == null) {
                        automaticUpload.remove()
                    } else {
                        automaticUpload.set(previous)
                    }
                }
            }
        }
    }

    private fun validateUploadMethod(method: Method) {
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == Context::class.java
        ) { "$tag: unexpected app list upload signature" }
    }
}
