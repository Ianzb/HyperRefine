package cn.ianzb.hyperrefine.hook.trustservice

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁用风险检测（MRM）。
 *
 * 定位信任服务中初始化 MRM 服务并返回状态的方法，固定返回未就绪，
 * 避免向 `vendor.xiaomi.hardware.mrm.IMrm/default` 查询风险状态。
 */
class TrustServiceDisableMrmHook : BaseHook() {

    override val key: String = TrustServiceKeys.DISABLE_MRM

    override fun useDexKit(): Boolean = true

    private var statusMethod: Method? = null

    override fun initDexKit(): Boolean {
        statusMethod = requiredMember<Method>("mrm_status") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings(
                        "MiTrustService/statusEventHandle",
                        "vendor.xiaomi.hardware.mrm.IMrm/default",
                    )
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("MRM status method not found")
        }
        return true
    }

    override fun init() {
        val method = statusMethod ?: error("$tag: MRM status method not resolved")
        check(!Modifier.isStatic(method.modifiers)) { "$tag: unexpected static MRM status method" }
        check(method.returnType == Boolean::class.javaPrimitiveType) {
            "$tag: unexpected MRM status return type"
        }
        check(method.parameterTypes.isEmpty()) { "$tag: unexpected MRM status parameters" }
        method.isAccessible = true

        HookHelper.hookBefore(method) { param ->
            try {
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: failed to short-circuit MRM status", t)
            }
        }
    }
}
