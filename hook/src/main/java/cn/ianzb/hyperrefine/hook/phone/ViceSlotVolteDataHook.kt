package cn.ianzb.hyperrefine.hook.phone

import android.content.Context
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 解锁「副卡 VoLTE 通话时可联网」入口。仅在双卡设备上写全局开关并覆盖入口隐藏判定，异常时保持原行为。
 */
class ViceSlotVolteDataHook : BaseHook() {

    override val key: String = PhoneKeys.VICE_SLOT_VOLTE_DATA

    @Volatile
    private var settingApplied = false

    override fun init() {
        val clazz = Reflect.findClass("com.android.phone.MiuiPhoneUtils", target.classLoader)
        val hideMethod = Reflect.findMethod(clazz, "shouldHideViceSlotVolteDataButton")
        check(
            Modifier.isStatic(hideMethod.modifiers) &&
                hideMethod.returnType == Boolean::class.javaPrimitiveType &&
                hideMethod.parameterTypes.isEmpty()
        ) { "$tag: unexpected shouldHideViceSlotVolteDataButton signature" }
        val countMethod = Reflect.findMethod(clazz, "getInsertedSimCount")
        check(
            Modifier.isStatic(countMethod.modifiers) &&
                countMethod.returnType == Int::class.javaPrimitiveType &&
                countMethod.parameterTypes.isEmpty()
        ) { "$tag: unexpected getInsertedSimCount signature" }

        // onPackageReady 早于 Application/Context 创建，只能在回调里调 getInsertedSimCount：提前触发 <clinit> 失败会永久损坏电话类。
        HookHelper.hookBefore(hideMethod) { param ->
            try {
                val enabled = HookPrefs.getBoolean(key, false)
                if (!enabled) return@hookBefore
                val simCount = countMethod.invoke(null) as? Int
                if (!PhonePolicy.shouldOverrideViceSlotVolteHidden(enabled, simCount)) {
                    return@hookBefore
                }
                if (!ensureSettingEnabled()) return@hookBefore
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: shouldHideViceSlotVolteDataButton failed", t)
            }
        }
    }

    private fun ensureSettingEnabled(): Boolean {
        if (settingApplied) return true
        val context = currentApplication() ?: return false
        val applied = Settings.Global.putInt(
            context.contentResolver,
            PhonePolicy.VICE_SLOT_VOLTE_DATA_ENABLED,
            1,
        )
        if (!applied) {
            HookHelper.log("$tag: failed to enable vice slot volte data setting")
            return false
        }
        settingApplied = true
        return true
    }

    private fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Context
    }.getOrNull()
}
