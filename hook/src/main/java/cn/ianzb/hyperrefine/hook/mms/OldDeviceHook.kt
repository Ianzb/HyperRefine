package cn.ianzb.hyperrefine.hook.mms

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 让短信应用始终按旧设备处理，避免触发新设备引导或迁移入口。
 */
class OldDeviceHook : BaseHook() {

    override val key: String = MmsKeys.OLD_DEVICE

    override fun init() {
        val clazz = Reflect.findClass("com.android.mms.storage.DevicesUtil", target.classLoader)
        val isOldDevice = Reflect.findMethod(clazz, "isOldDevice")
        check(
            Modifier.isStatic(isOldDevice.modifiers) &&
                isOldDevice.returnType == Boolean::class.javaPrimitiveType &&
                isOldDevice.parameterTypes.isEmpty()
        ) { "$tag: unexpected isOldDevice signature" }

        HookHelper.hookBefore(isOldDevice) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: isOldDevice failed", t)
            }
        }
    }
}
