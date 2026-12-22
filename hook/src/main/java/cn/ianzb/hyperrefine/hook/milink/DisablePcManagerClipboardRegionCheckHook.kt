package cn.ianzb.hyperrefine.hook.milink

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 关闭剪贴板跨设备同步的地区校验。
 *
 * 对两个剪贴板实现类中的地区判断方法返回本机/中国区结果；
 * 参数缺失或包名为空时保留原逻辑。
 */
class DisablePcManagerClipboardRegionCheckHook : BaseHook() {

    override val key: String = MiLinkKeys.DISABLE_PC_MANAGER_CLIPBOARD_REGION_CHECK

    override fun init() {
        val loader = target.classLoader
        val targets = listOf(
            "com.xiaomi.dist.universalclipboardservice.utils.LyraUtil",
            "com.xiaomi.dist.file.service.utils.LyraUtil",
        ).map { className ->
            val clazz = Reflect.findClass(className, loader)
            val sameRegion = Reflect.findMethod(
                clazz,
                "isSameRegionWithLocal",
                Context::class.java,
                String::class.java,
            )
            check(
                Modifier.isStatic(sameRegion.modifiers) &&
                    sameRegion.returnType == Boolean::class.javaPrimitiveType
            ) {
                "$tag: unexpected $className.isSameRegionWithLocal signature"
            }
            val deviceRegion = Reflect.findMethod(
                clazz,
                "getDeviceRegion",
                Context::class.java,
                String::class.java,
            )
            check(
                Modifier.isStatic(deviceRegion.modifiers) &&
                    deviceRegion.returnType == String::class.java
            ) {
                "$tag: unexpected $className.getDeviceRegion signature"
            }
            sameRegion to deviceRegion
        }

        targets.forEach { (sameRegion, deviceRegion) ->
            hookRegionMethod(sameRegion, true)
            hookRegionMethod(deviceRegion, "cn")
        }
    }

    private fun hookRegionMethod(method: Method, result: Any) {
        HookHelper.hookBefore(method) { param ->
            runCatching {
                val context = param.args.getOrNull(0) as? Context
                val peer = param.args.getOrNull(1) as? String
                if (context != null && !peer.isNullOrBlank()) {
                    param.setResultValue(result)
                }
            }.onFailure { HookHelper.log("$tag: ${method.name} hook failed", it) }
        }
    }
}
