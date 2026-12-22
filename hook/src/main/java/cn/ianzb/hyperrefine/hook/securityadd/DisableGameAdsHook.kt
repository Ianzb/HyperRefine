package cn.ianzb.hyperrefine.hook.securityadd

import android.app.Activity
import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 禁用游戏中心广告。
 *
 * 只挂载两个窄入口，不全局拦截 `JSONObject.put(String, boolean)`：
 * - `SysInfoUtil.getConfigrationJson(Context)` 返回的配置中已有布尔型
 *   `is_international` 时改为 true（不修改 `gpu_enable` 等其余字段）；
 * - `XunyouNewUserDialogHelper.showXunyouNewUserDialog(Activity)` 直接跳过，
 *   不显示迅游新用户隐私弹窗。
 */
class DisableGameAdsHook : BaseHook() {

    override val key: String = SecurityAddKeys.DISABLE_GAME_ADS

    override fun init() {
        val loader = target.classLoader

        val sysInfoClass = Reflect.findClass("com.miui.gamebooster.SysInfoUtil", loader)
        val configMethod = Reflect.findMethod(
            sysInfoClass,
            "getConfigrationJson",
            Context::class.java,
        )
        check(
            Modifier.isStatic(configMethod.modifiers) &&
                configMethod.returnType == String::class.java &&
                configMethod.parameterCount == 1 &&
                configMethod.parameterTypes[0] == Context::class.java
        ) { "$tag: unexpected SysInfoUtil.getConfigrationJson signature" }

        val dialogHelperClass = Reflect.findClass(
            "com.miui.gamebooster.xunyou.XunyouNewUserDialogHelper",
            loader,
        )
        val dialogMethod = Reflect.findMethod(
            dialogHelperClass,
            "showXunyouNewUserDialog",
            Activity::class.java,
        )
        check(
            !Modifier.isStatic(dialogMethod.modifiers) &&
                dialogMethod.returnType == Void.TYPE &&
                dialogMethod.parameterCount == 1 &&
                dialogMethod.parameterTypes[0] == Activity::class.java
        ) { "$tag: unexpected XunyouNewUserDialogHelper.showXunyouNewUserDialog signature" }

        // 两个锚点都校验通过后再安装回调，避免出现部分挂载。
        HookHelper.hookAfter(configMethod) { param ->
            try {
                val rewritten = SecurityAddAdPolicy.forceInternationalConfig(
                    param.result as? String,
                    HookPrefs.getBoolean(key, false),
                )
                if (rewritten != null) param.setResultValue(rewritten)
            } catch (t: Throwable) {
                HookHelper.log("$tag: rewrite configuration failed", t)
            }
        }

        HookHelper.hookBefore(dialogMethod) { param ->
            try {
                if (SecurityAddAdPolicy.shouldSuppressXunyouNewUserDialog(
                        HookPrefs.getBoolean(key, false),
                    )
                ) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: suppress Xunyou dialog failed", t)
            }
        }
    }
}
