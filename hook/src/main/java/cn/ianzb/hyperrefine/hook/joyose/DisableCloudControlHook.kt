package cn.ianzb.hyperrefine.hook.joyose

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁用云控：跳过 Joyose 本地云控配置同步任务。
 */
class DisableCloudControlHook : BaseHook() {

    override val key: String = JoyoseKeys.DISABLE_CLOUD_CONTROL

    override fun useDexKit(): Boolean = true

    private var syncTaskMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("cloud_config_sync") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("job exist, sync local...")
                    returnType(Void.TYPE)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: cloud config sync task not found")
        }
        syncTaskMethod = method
        return true
    }

    override fun init() {
        val method = syncTaskMethod ?: error("$tag: cloud config sync task not initialized")
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.isEmpty()
        ) { "$tag: unexpected cloud config sync signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                if (param.args.isNotEmpty()) {
                    HookHelper.log("$tag: unexpected sync task args")
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: cloud config sync failed", t)
            }
        }
    }
}
