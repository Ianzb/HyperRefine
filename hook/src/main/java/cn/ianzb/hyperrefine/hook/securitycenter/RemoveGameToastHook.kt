/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

/** 游戏模式提示 Toast 方法槽位纯校验。 */
internal object GameToastPolicy {
    const val SLOT_SHOW = 1
    const val SLOT_CANCEL = 2

    fun isSlotMethod(slot: Int, returnType: Class<*>, paramCount: Int): Boolean =
        returnType == Void.TYPE &&
            when (slot) {
                SLOT_SHOW -> paramCount == 0
                SLOT_CANCEL -> paramCount == 4
                else -> false
            }
}

/**
 * 移除游戏模式提示 Toast。
 *
 * 当前 13.8.0 DEX 核实：`"showWildModeToastView: "` 唯一命中 `Lub/a1;->X()V`，
 * `"cancel game toast , isCanceled : "` 唯一命中 `Lub/a1;->L(String, m1, int, l0)V`（4 参私有 void）。
 * 两个查询相互独立解析，非空且签名校验通过的逐个 void 跳过；都未找到时 fail-closed。
 */
class RemoveGameToastHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_GAME_TOAST_REMOVE

    override fun useDexKit(): Boolean = true

    private var showMethod: Method? = null
    private var cancelMethod: Method? = null

    override fun initDexKit(): Boolean {
        val show = optionalMemberList<Method>("game_toast_1") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings("showWildModeToastView: ")
                    returnType(Void.TYPE)
                }
            }
        }.filter {
            GameToastPolicy.isSlotMethod(GameToastPolicy.SLOT_SHOW, it.returnType, it.parameterCount)
        }.singleOrNull()

        val cancel = optionalMemberList<Method>("game_toast_2") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings("cancel game toast , isCanceled : ")
                    returnType(Void.TYPE)
                }
            }
        }.filter {
            GameToastPolicy.isSlotMethod(GameToastPolicy.SLOT_CANCEL, it.returnType, it.parameterCount)
        }.singleOrNull()

        showMethod = show
        cancelMethod = cancel
        return show != null || cancel != null
    }

    override fun init() {
        val targets = listOfNotNull(showMethod, cancelMethod)
        if (targets.isEmpty()) {
            throw IllegalStateException("$tag: no game toast method found")
        }
        for (method in targets) {
            check(method.returnType == Void.TYPE) { "$tag: toast target must return void" }
            safeBefore(
                method,
                label = "game_toast_${method.name}_${method.parameterCount}",
            ) { param ->
                param.setResultValue(null)
            }
        }
    }
}
