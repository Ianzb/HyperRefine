package cn.ianzb.hyperrefine.hook.phone

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 解锁「智能双卡切换」入口。
 *
 * 只在已插入双卡时覆盖显示判定；单卡设备保持系统原始路径，避免触碰未初始化的
 * 副卡相关逻辑。回调异常时记录日志并保留原结果。
 */
class SmartDualSimHook : BaseHook() {

    override val key: String = PhoneKeys.SMART_DUAL_SIM

    override fun init() {
        val clazz = Reflect.findClass("com.android.phone.MiuiPhoneUtils", target.classLoader)
        val hideMethod = Reflect.findMethod(clazz, "shouldHideSmartDualSimButton")
        check(
            Modifier.isStatic(hideMethod.modifiers) &&
                hideMethod.returnType == Boolean::class.javaPrimitiveType &&
                hideMethod.parameterTypes.isEmpty()
        ) { "$tag: unexpected shouldHideSmartDualSimButton signature" }
        val countMethod = Reflect.findMethod(clazz, "getInsertedSimCount")
        check(
            Modifier.isStatic(countMethod.modifiers) &&
                countMethod.returnType == Int::class.javaPrimitiveType &&
                countMethod.parameterTypes.isEmpty()
        ) { "$tag: unexpected getInsertedSimCount signature" }

        HookHelper.hookBefore(hideMethod) { param ->
            try {
                val enabled = HookPrefs.getBoolean(key, false)
                if (!enabled) return@hookBefore
                val simCount = countMethod.invoke(null) as? Int
                if (PhonePolicy.shouldOverrideSmartDualSimHidden(enabled, simCount)) {
                    param.setResultValue(false)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: shouldHideSmartDualSimButton failed", t)
            }
        }
    }
}
