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
import java.lang.reflect.Modifier

/**
 * 关闭视频工具箱/游戏工具箱杜比音效弹窗：定位含 `checkMiGamePermission error` 的类中含 `dolby` 字符串的方法。
 * 当前版本精确命中 `DockWindowManagerService.p2()V`（构造并弹出 `"dolby"` 弹窗的 void 方法），
 * 仅对 void 跳过原调用、boolean 返回 false，其余返回类型不挂载。
 */
class VideoDolbyDialogCloseHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.VIDEO_DOLBY_DIALOG_CLOSE

    override fun useDexKit(): Boolean = true

    private var dolbyMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        dolbyMethods = optionalMemberList<Method>("dolby_dialog_methods") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        usingStrings("checkMiGamePermission error")
                    }
                    usingStrings("dolby")
                }
            }
        }
        return dolbyMethods.isNotEmpty()
    }

    override fun init() {
        var mounted = 0
        for (method in dolbyMethods) {
            if (Modifier.isAbstract(method.modifiers)) continue
            val action = SignaturePolicy.voidOrBooleanSkipAction(
                isVoid = method.returnType == Void.TYPE,
                isBoolean = method.returnType == Boolean::class.javaPrimitiveType,
            )
            when (action) {
                SignaturePolicy.VoidBooleanAction.SKIP_VOID -> {
                    safeBefore(method, "dolby_dialog_skip") { param -> param.setResultValue(null) }
                    mounted++
                }
                SignaturePolicy.VoidBooleanAction.RETURN_FALSE -> {
                    safeBefore(method, "dolby_dialog_false") { param -> param.setResultValue(false) }
                    mounted++
                }
                SignaturePolicy.VoidBooleanAction.DO_NOT_HOOK -> Unit
            }
        }
        if (mounted == 0) throw IllegalStateException("$tag: no hookable dolby dialog method")
    }
}

/** 温度读取纯签名判定：目标方法必须是 0 参 primitive float，绝不挂到 boolean 或 int 方法上。 */
internal object VideoTempPolicy {
    fun canHookTempReader(isFloatPrimitive: Boolean, paramCount: Int): Boolean =
        isFloatPrimitive && paramCount == 0
}

/**
 * 移除画质提升温度保护（用户已知过热风险并开启）：
 * `VideoToolboxTempMonitor` 每 5 秒读取主板温度方法 `q()F` 返回 0.0f（0°C），
 * 使监控始终处于正常温度分支，不触发 Overheat 禁用极清/画质增强逻辑。
 */
class VideoTempLimitRemoveHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.VIDEO_TEMP_LIMIT_REMOVE

    override fun useDexKit(): Boolean = true

    private var tempReaderMethod: Method? = null

    override fun initDexKit(): Boolean {
        tempReaderMethod = optionalMember<Method>("board_temp_reader") { bridge ->
            bridge.findMethod {
                matcher {
                    addEqString(TEMP_FAIL_MARKER)
                    returnType(Float::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: board temp reader not unique")
        }?.takeIf {
            VideoTempPolicy.canHookTempReader(
                isFloatPrimitive = it.returnType == Float::class.javaPrimitiveType,
                paramCount = it.parameterTypes.size,
            ) && !Modifier.isAbstract(it.modifiers)
        }
        return tempReaderMethod != null
    }

    override fun init() {
        val method = tempReaderMethod ?: throw IllegalStateException("$tag: board temp method missing")
        safeBefore(method, "board_temp_reader") { param -> param.setResultValue(0.0f) }
    }

    companion object {
        private const val TEMP_FAIL_MARKER = "read board temp fail, node="
    }
}
