package cn.ianzb.hyperrefine.hook.securitycenter

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.luckypray.dexkit.query.enums.MatchType

internal object MaliciousNotifyPolicy {
    const val NOTIFICATION_ID_MALICIOUS_APP_SCAN: Int = 20011

    fun shouldSkip(notificationId: Any?, enabled: Boolean): Boolean =
        enabled && notificationId == NOTIFICATION_ID_MALICIOUS_APP_SCAN
}

/**
 * 隐藏本机应用访问相机/麦克风/位置时的权限使用提醒。
 *
 * 13.8.0 中提示分发器 `rf.y` 以 `tf.c.m(Context)` 为总判断：返回 false 时清零本机提醒项，
 * 同时跳过方法体内部的 `PERMISSION_USE_WARNING` 自动回写；跨设备终端提醒（`isTerminal()`）不受影响。
 * 直接短路该判断而不改 `Settings.Secure`，关闭开关即恢复原逻辑，不残留系统设置修改。
 */
class PermissionUseTipHideHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_PERMISSION_USE_TIP_HIDE

    override fun useDexKit(): Boolean = true

    private var checkMethod: Method? = null

    override fun initDexKit(): Boolean {
        checkMethod = optionalMember<Method>("permission_use_tip_check") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("PERMISSION_USE_WARNING", "open PermissionUseWarning when check.")
                    paramTypes("android.content.Context")
                    paramCount(1)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC, MatchType.Equals)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: permission_use_tip_check not unique")
        }?.takeIf {
            it.returnType == Boolean::class.javaPrimitiveType &&
                it.parameterTypes.contentEquals(arrayOf(Context::class.java)) &&
                Modifier.isPublic(it.modifiers) &&
                Modifier.isStatic(it.modifiers) &&
                !Modifier.isAbstract(it.modifiers)
        }
        return checkMethod != null
    }

    override fun init() {
        val method = checkMethod ?: throw IllegalStateException("$tag: permission tip check missing")
        safeBefore(method, "permission_use_tip_hide") { param ->
            if (HookPrefs.getBoolean(key, false)) {
                param.setResultValue(false)
            }
        }
    }
}

/**
 * 拦截后台周期扫描发出的「发现恶意应用」通知（通知 id 20011）。
 *
 * `VirusScanJobService.x(List, int, int, int, int, int)` 第 6 个参数 `args[5]` 为通知 id：
 * 后台扫描「发现恶意应用」传 `20011`，无障碍拦截「已拦截恶意应用」传 `20012`。只按 `20011` 跳过，
 * 保留无障碍拦截与扫描记录本身。
 */
class MaliciousAppNotifyBlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_MALICIOUS_APP_NOTIFY_BLOCK

    override fun useDexKit(): Boolean = true

    private var sendNotifyMethod: Method? = null

    override fun initDexKit(): Boolean {
        sendNotifyMethod = optionalMember<Method>("virus_scan_notify_sender") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("key_auto_to_result_page", "key_risk_list")
                    paramTypes("java.util.List", "int", "int", "int", "int", "int")
                    paramCount(6)
                    returnType(Void.TYPE)
                    modifiers(Modifier.PRIVATE, MatchType.Equals)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: virus_scan_notify_sender not unique")
        }?.takeIf {
            it.returnType == Void.TYPE &&
                it.parameterTypes.size == 6 &&
                it.parameterTypes[0] == List::class.java &&
                it.parameterTypes.drop(1).all { p -> p == Int::class.javaPrimitiveType } &&
                !Modifier.isStatic(it.modifiers) &&
                !Modifier.isAbstract(it.modifiers)
        }
        return sendNotifyMethod != null
    }

    override fun init() {
        val method = sendNotifyMethod ?: throw IllegalStateException("$tag: virus scan notify sender missing")
        safeBefore(method, "malicious_app_notify_block") { param ->
            val notificationId = param.args.getOrNull(5)
            if (MaliciousNotifyPolicy.shouldSkip(notificationId, HookPrefs.getBoolean(key, false))) {
                param.setResultValue(null)
            }
        }
    }
}
