package cn.ianzb.hyperrefine.hook.cloudservice

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 应用数据云同步补全：跳过按区域能力裁剪云同步应用列表的过滤步骤，
 * 保留列表原有条目。
 */
class CompleteAppDataSyncHook : BaseHook() {

    override val key: String = CloudServiceKeys.COMPLETE_APP_DATA_SYNC

    override fun useDexKit(): Boolean = true

    private var filterMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("cloud_sync_app_filter") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("support_google_csp_sync")
                    paramTypes(Context::class.java, List::class.java)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: cloud sync app filter not found")
        }
        filterMethod = method
        return true
    }

    override fun init() {
        val method = filterMethod ?: error("$tag: cloud sync app filter not initialized")
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Context::class.java &&
                method.parameterTypes[1] == List::class.java
        ) { "$tag: unexpected cloud sync app filter signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                val args = param.args
                if (args.size != 2) {
                    HookHelper.log("$tag: unexpected cloud sync filter arg count=${args.size}")
                    return@hookBefore
                }
                val context = args[0]
                val entries = args[1]
                if (context !is Context || entries !is List<*>) {
                    HookHelper.log("$tag: unexpected cloud sync filter argument types")
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: cloud sync app filter failed", t)
            }
        }
    }
}
