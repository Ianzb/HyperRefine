/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package cn.ianzb.hyperrefine.hook.market

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class MarketDisablePushDialogHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_PUSH_DIALOG

    override fun init() {
        val loader = target.classLoader
        val booleanType = Boolean::class.javaPrimitiveType!!

        val recallController = MarketReflection.requireClass(
            "com.xiaomi.market.data.NotificationRecallController",
            loader,
        )
        val baseActivityClass = MarketReflection.requireClass(
            "com.xiaomi.market.ui.BaseActivity",
            loader,
        )
        val tryShowRecallDialog = MarketReflection.requireMethod(
            recallController,
            "tryShowDialog",
            booleanType,
            listOf(baseActivityClass, Int::class.javaPrimitiveType!!),
            static = true,
        )
        val checkAndTryShowDialog = MarketReflection.requireMethod(
            recallController,
            "checkAndTryShowDialog",
            booleanType,
            emptyList(),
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
    }
}
