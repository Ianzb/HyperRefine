package cn.ianzb.hyperrefine.hook.market

import android.app.Activity
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class B3DisablePushDialogHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_PUSH_DIALOG

    override fun init() {
        val loader = target.classLoader
        val booleanType = Boolean::class.javaPrimitiveType!!

        val recallController = B3MarketReflection.requireClass(
            "com.xiaomi.market.data.NotificationRecallController",
            loader,
        )
        val baseActivityClass = B3MarketReflection.requireClass(
            "com.xiaomi.market.ui.BaseActivity",
            loader,
        )
        val tryShowRecallDialog = B3MarketReflection.requireMethod(
            recallController,
            "tryShowDialog",
            booleanType,
            listOf(baseActivityClass, Int::class.javaPrimitiveType!!),
            static = true,
        )
        val checkAndTryShowDialog = B3MarketReflection.requireMethod(
            recallController,
            "checkAndTryShowDialog",
            booleanType,
            emptyList(),
            static = false,
        )

        val pushDialogManager = B3MarketReflection.requireClass(
            "com.xiaomi.market.ui.update.UpdatePushDialogManager",
            loader,
        )
        val refInfoClass = B3MarketReflection.requireClass(
            "com.xiaomi.market.model.RefInfo",
            loader,
        )
        val tryShowPushDialog = B3MarketReflection.requireMethod(
            pushDialogManager,
            "tryShowDialog",
            Void.TYPE,
            listOf(Activity::class.java, refInfoClass),
            static = false,
        )

        HookHelper.hookBefore(tryShowRecallDialog) { param ->
            try {
                if (param.args.size != 2 || !baseActivityClass.isInstance(param.args[0]) ||
                    param.args[1] !is Int
                ) {
                    return@hookBefore
                }
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: recall dialog hook failed", t)
            }
        }

        HookHelper.hookBefore(checkAndTryShowDialog) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: push check hook failed", t)
            }
        }

        HookHelper.hookBefore(tryShowPushDialog) { param ->
            try {
                if (param.args.size != 2 || !Activity::class.java.isInstance(param.args[0])) {
                    return@hookBefore
                }
                val refInfo = param.args[1]
                if (refInfo != null && !refInfoClass.isInstance(refInfo)) return@hookBefore
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: update push dialog hook failed", t)
            }
        }
    }
}
