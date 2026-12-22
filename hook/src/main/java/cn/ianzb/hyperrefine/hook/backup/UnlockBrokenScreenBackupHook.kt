package cn.ianzb.hyperrefine.hook.backup

import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁碎屏数据备份：打开备份设置页前清除国际版标志，避免入口被隐藏。
 */
class UnlockBrokenScreenBackupHook : BaseHook() {

    override val key: String = BackupKeys.UNLOCK_BROKEN_SCREEN_BACKUP

    private var onCreatePreferences: Method? = null
    private var internationalFlag: Field? = null

    override fun init() {
        val fragment = Reflect.findClass(
            "com.miui.backup.settings.MoreSettingsFragment",
            target.classLoader,
        )
        val method = Reflect.findMethod(
            fragment,
            "onCreatePreferences",
            Bundle::class.java,
            String::class.java,
        )
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Bundle::class.java &&
                method.parameterTypes[1] == String::class.java
        ) { "$tag: unexpected onCreatePreferences signature" }

        val field = BackupFieldPolicy.selectInternationalFlag(fragment)
            ?: throw IllegalStateException("$tag: writable static international flag not found")
        field.isAccessible = true

        onCreatePreferences = method
        internationalFlag = field
        HookHelper.hookBefore(method) { param ->
            try {
                val args = param.args
                if (args.size != 2) {
                    HookHelper.log("$tag: unexpected onCreatePreferences arg count=${args.size}")
                    return@hookBefore
                }
                val bundle = args[0]
                val key = args[1]
                if ((bundle != null && bundle !is Bundle) || (key != null && key !is String)) {
                    HookHelper.log("$tag: unexpected onCreatePreferences argument types")
                    return@hookBefore
                }
                field.setBoolean(null, false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: reset international flag failed", t)
            }
        }
    }
}
