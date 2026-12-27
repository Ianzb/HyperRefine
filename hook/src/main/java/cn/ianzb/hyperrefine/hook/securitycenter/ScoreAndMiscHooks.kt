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

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.luckypray.dexkit.query.enums.StringMatchType

/**
 * 安全体检分数锁定纯逻辑：
 * 经 dexdump 核实当前版本 `ScoreManager` 仅公开 0 参 int 分数读取方法 `s()`（首页/结果页 `ScoreTextView.setScore` 数据源）
 * 与 `j()`（增量扫描分数，`100 - deduction` 语义，`zi/z.p0` 持久化分数）返回 100；
 * `q()` 为私有扣分计算（`s()` 内部已短路不再调用），`f/l/r/w/y/z` 等其余 `()I` 方法一律不动。
 */
internal object ScoreLockPolicy {
    fun returnValueForMethod(name: String): Int? = when (name) {
        "s", "j" -> 100
        else -> null
    }

    fun isEligibleScoreMethod(name: String, isIntReturn: Boolean, paramCount: Int, isAbstract: Boolean): Boolean =
        isIntReturn && paramCount == 0 && !isAbstract && returnValueForMethod(name) != null
}

/**
 * 安全体检锁 100 分：严格只 hook `ScoreManager.s()` 与 `j()`。
 * 安全红线：绝不挂载首页视图任何点击监听方法（避免首页无法点击）。
 * 每个子方法独立 `runCatching` 挂载，至少成功一个，否则抛 `IllegalStateException` 交由 `BaseLoad` 标记失败。
 */
class LockHundredScoreHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.LOCK_HUNDRED_SCORE

    override fun useDexKit(): Boolean = true

    private var minusPredictMethod: Method? = null
    private var scoreMemoryGet: Method? = null
    private var scoreMemorySet: Method? = null
    private var restartSetTextMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        minusPredictMethod = optionalMember<Method>("score_minus_predict") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(SCORE_MANAGER_CLASS)
                    returnType(Int::class.javaPrimitiveType!!)
                    addUsingString("getMinusPredictScore", StringMatchType.StartsWith)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: getMinusPredictScore not unique")
        }
        scoreMemoryGet = optionalMember<Method>("score_memory_get") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("key_score_in_security")
                    returnType(Int::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: score memory getter not unique")
        }
        scoreMemorySet = optionalMember<Method>("score_memory_set") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("key_score_in_security")
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: score memory setter not unique")
        }
        restartSetTextMethods = optionalMemberList<Method>("score_restart_text") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass("com.miui.securityscan.MainFragment")
                    returnType(Void.TYPE)
                    modifiers(Modifier.PRIVATE)
                    addInvoke { name("setActionButtonText") }
                }
            }
        }
        return true
    }

    override fun init() {
        val scoreManagerClass = findClassOrNull(SCORE_MANAGER_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: ScoreManager not found")

        var mounted = 0
        for (methodName in SCORE_METHOD_NAMES) {
            try {
                val methods = scoreManagerClass.declaredMethods.filter { method ->
                    ScoreLockPolicy.isEligibleScoreMethod(
                        name = method.name,
                        isIntReturn = method.returnType == Int::class.javaPrimitiveType,
                        paramCount = method.parameterTypes.size,
                        isAbstract = Modifier.isAbstract(method.modifiers),
                    )
                }
                for (method in methods) {
                    val value = ScoreLockPolicy.returnValueForMethod(method.name) ?: continue
                    method.isAccessible = true
                    safeBefore(method, "score_lock_$methodName") { param -> param.setResultValue(value) }
                    mounted++
                }
            } catch (_: Throwable) {}
        }
        if (mounted == 0) throw IllegalStateException("$tag: failed to mount any ScoreManager score method")

        minusPredictMethod?.let { method ->
            if (method.returnType == Int::class.javaPrimitiveType) {
                safeBefore(method, "score_lock_minus_predict") { it.setResultValue(0) }
            }
        }
        scoreMemoryGet?.let { method ->
            if (method.returnType == Int::class.javaPrimitiveType) {
                safeBefore(method, "score_lock_memory_get") { it.setResultValue(100) }
            }
        }
        scoreMemorySet?.takeIf { it.returnType == Void.TYPE }?.let { method ->
            safeBefore(method, "score_lock_memory_set") { it.setResultValue(null) }
        }
        restartSetTextMethods.forEach { method ->
            safeBefore(method, "score_lock_restart_text") { it.setResultValue(null) }
        }
        findClassOrNull("com.miui.securityscan.job.ScanJobService", target.classLoader)
            ?.methodsNamed("onStartJob") {
                it.returnType == Boolean::class.javaPrimitiveType && !Modifier.isAbstract(it.modifiers)
            }
            ?.forEach { method ->
                safeBefore(method, "score_lock_scan_job") { it.setResultValue(false) }
            }
    }

    companion object {
        private const val SCORE_MANAGER_CLASS = "com.miui.securityscan.scanner.ScoreManager"
        private val SCORE_METHOD_NAMES = listOf("s", "j")
    }
}

/**
 * SimLock 流程小米账号校验绕过：
 * 锚定 `SimLockUtils` 中唯一调用 `ExtraAccountManager.getXiaomiAccount(Context)` 的 `(Context)boolean` 方法（当前混淆名为 `m`）。
 * 参考返回常量 true 的方向一致（true 表示已登录小米账号，使设置流程继续下一步）；
 * 显式指定方法名与参数谓词，绝不靠列表顺序取末尾元素碰运气。
 */
class SimLockMiAccountBypassHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SIMLOCK_MI_ACCOUNT_BYPASS

    override fun useDexKit(): Boolean = true

    private var accountCheckMethod: Method? = null

    override fun initDexKit(): Boolean {
        accountCheckMethod = optionalMember<Method>("simlock_mi_account_check_method") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass("com.miui.simlock.SimLockUtils")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramTypes("android.content.Context")
                    addInvoke {
                        declaredClass("miui.accounts.ExtraAccountManager")
                        name("getXiaomiAccount")
                        paramTypes("android.content.Context")
                    }
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: simlock miaccount method not unique")
        }?.takeIf {
            it.returnType == Boolean::class.javaPrimitiveType &&
                it.parameterTypes.contentEquals(arrayOf(Context::class.java)) &&
                !Modifier.isAbstract(it.modifiers)
        }
        return accountCheckMethod != null
    }

    override fun init() {
        val method = accountCheckMethod ?: throw IllegalStateException("$tag: simlock method missing")
        safeBefore(method, "simlock_mi_account_true") { param -> param.setResultValue(true) }
    }
}

/**
 * 关闭支付安全自动扫描开关读取：
 * DexKit 匹配引用 `key_safepay_auto_scan_state` 的 0 参方法，仅筛出 `boolean` 返回（非抽象）的方法返回 false，
 * 找不到合规方法时 `initDexKit` 返回 false fail-closed。
 */
class SafepayAutoScanDisableHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SAFEPAY_AUTO_SCAN_DISABLE

    override fun useDexKit(): Boolean = true

    private var stateMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        val candidates = optionalMemberList<Method>("safepay_auto_scan_state_candidates") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings("key_safepay_auto_scan_state")
                    paramCount(0)
                }
            }
        }
        stateMethods = candidates.filter { method ->
            SignaturePolicy.isZeroParamBoolean(
                returnType = method.returnType,
                paramCount = method.parameterTypes.size,
                isAbstract = Modifier.isAbstract(method.modifiers),
            )
        }
        return stateMethods.isNotEmpty()
    }

    override fun init() {
        var mounted = 0
        for (method in stateMethods) {
            if (method.returnType != Boolean::class.javaPrimitiveType) continue
            safeBefore(method, "safepay_auto_scan_false") { param -> param.setResultValue(false) }
            mounted++
        }
        if (mounted == 0) throw IllegalStateException("$tag: failed to mount safepay auto scan method")
    }
}
