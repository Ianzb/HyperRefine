package cn.ianzb.hyperrefine.hook.market

import android.text.SpannableStringBuilder
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Modifier
import java.util.ArrayList

class B3ForceSecurityExcellentHook : BaseHook() {
    override val key: String get() = MarketKeys.FORCE_SECURITY_EXCELLENT

    override fun init() {
        val loader = target.classLoader
        val intType = Int::class.javaPrimitiveType!!

        val totalResultClass = B3MarketReflection.requireClass(TOTAL_RESULT_CLASS, loader)
        val excellentFieldName = MarketRiskPolicy.forcedTotalResultField("getTotalResult")
            ?: throw IllegalStateException("missing forced total result mapping")
        val excellentField = runCatching { totalResultClass.getDeclaredField(excellentFieldName) }.getOrElse {
            throw IllegalStateException("missing anchor field: $TOTAL_RESULT_CLASS#$excellentFieldName", it)
        }
        check(Modifier.isStatic(excellentField.modifiers)) {
            "excellent result field is not static"
        }
        check(excellentField.type == totalResultClass) {
            "unexpected excellent result field type: ${excellentField.type.name}"
        }
        excellentField.isAccessible = true
        val totalExcellent = excellentField.get(null)
            ?: throw IllegalStateException("excellent result field is null")
        check(totalResultClass.isInstance(totalExcellent)) {
            "unexpected excellent result value: ${totalExcellent.javaClass.name}"
        }

        val resultClass = B3MarketReflection.requireClass(RESULT_CLASS, loader)
        val getTotalResult = B3MarketReflection.requireMethod(
            resultClass,
            "getTotalResult",
            totalResultClass,
            emptyList(),
            static = false,
        )
        val getRiskAppResult = B3MarketReflection.requireMethod(
            resultClass,
            "getRiskAppResult",
            intType,
            emptyList(),
            static = false,
        )

        val rulesClass = B3MarketReflection.requireClass(RULES_CLASS, loader)
        val companionClass = B3MarketReflection.requireClass(COMPANION_CLASS, loader)
        val companionGetTotalResult = B3MarketReflection.requireMethod(
            companionClass,
            "getTotalResult",
            totalResultClass,
            listOf(rulesClass, intType, intType, intType),
            static = false,
        )
        val companionGetRiskAppResult = B3MarketReflection.requireMethod(
            companionClass,
            "getRiskAppResult",
            intType,
            listOf(rulesClass, java.util.List::class.java),
            static = false,
        )

        val managerClass = B3MarketReflection.requireClass(MANAGER_CLASS, loader)
        val riskResultTxtByMine = B3MarketReflection.requireMethod(
            managerClass,
            "getRiskResultTxtByMine",
            SpannableStringBuilder::class.java,
            listOf(intType, intType),
            static = false,
        )
        val securityResultTxtByPage = B3MarketReflection.requireMethod(
            managerClass,
            "getSecurityResultTxtByPage",
            SpannableStringBuilder::class.java,
            listOf(totalResultClass, intType, intType),
            static = false,
        )

        val riskViewClass = B3MarketReflection.requireClass(RISK_VIEW_CLASS, loader)
        val riskModelListField = B3MarketReflection.requireField(
            riskViewClass,
            "riskModelList",
            ArrayList::class.java,
        )
        val updateResultStatus = B3MarketReflection.requireMethod(
            riskViewClass,
            "updateResultStatus",
            Void.TYPE,
            listOf(intType, java.util.List::class.java),
            static = false,
        )
        val setListOpenImageStatus = B3MarketReflection.requireMethod(
            riskViewClass,
            "setListOpenImageStatus",
            Void.TYPE,
            emptyList(),
            static = false,
        )
        val updateRiskAppList = B3MarketReflection.requireMethod(
            riskViewClass,
            "updateRiskAppList",
            Void.TYPE,
            listOf(java.util.List::class.java),
            static = false,
        )

        HookHelper.hookBefore(getTotalResult) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                param.setResultValue(totalExcellent)
            } catch (t: Throwable) {
                HookHelper.log("$tag: total result getter hook failed", t)
            }
        }

        HookHelper.hookBefore(getRiskAppResult) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                param.setResultValue(MarketRiskPolicy.FORCED_RISK_RESULT)
            } catch (t: Throwable) {
                HookHelper.log("$tag: risk result getter hook failed", t)
            }
        }

        HookHelper.hookBefore(companionGetTotalResult) { param ->
            try {
                if (param.args.size != 4 || !rulesClass.isInstance(param.args[0]) ||
                    param.args[1] !is Int || param.args[2] !is Int || param.args[3] !is Int
                ) {
                    return@hookBefore
                }
                param.setResultValue(totalExcellent)
            } catch (t: Throwable) {
                HookHelper.log("$tag: companion total result hook failed", t)
            }
        }

        HookHelper.hookBefore(companionGetRiskAppResult) { param ->
            try {
                if (param.args.size != 2 || !rulesClass.isInstance(param.args[0]) ||
                    param.args[1] !is List<*>
                ) {
                    return@hookBefore
                }
                param.setResultValue(MarketRiskPolicy.FORCED_RISK_RESULT)
            } catch (t: Throwable) {
                HookHelper.log("$tag: companion risk result hook failed", t)
            }
        }

        HookHelper.hookBefore(riskResultTxtByMine) { param ->
            try {
                if (param.args.size != 2 || param.args[0] !is Int || param.args[1] !is Int) {
                    return@hookBefore
                }
                val forced = MarketRiskPolicy.forcedRiskResultValue("getRiskResultTxtByMine")
                    ?: MarketRiskPolicy.FORCED_RISK_RESULT
                param.setArg(1, forced)
            } catch (t: Throwable) {
                HookHelper.log("$tag: risk result text hook failed", t)
            }
        }

        HookHelper.hookBefore(securityResultTxtByPage) { param ->
            try {
                if (param.args.size != 3 || !totalResultClass.isInstance(param.args[0]) ||
                    param.args[1] !is Int || param.args[2] !is Int
                ) {
                    return@hookBefore
                }
                param.setArg(0, totalExcellent)
                val forcedError = MarketRiskPolicy.forcedErrorCount("getSecurityResultTxtByPage")
                    ?: MarketRiskPolicy.FORCED_ERROR_COUNT
                param.setArg(2, forcedError)
            } catch (t: Throwable) {
                HookHelper.log("$tag: security result text hook failed", t)
            }
        }

        HookHelper.hookBefore(updateResultStatus) { param ->
            try {
                if (param.args.size != 2 || param.args[0] !is Int || param.args[1] !is List<*>) {
                    return@hookBefore
                }
                param.setArg(0, MarketRiskPolicy.EXCELLENT_ORDINAL)
                param.setArg(1, ArrayList<Any>())
            } catch (t: Throwable) {
                HookHelper.log("$tag: risk view status hook failed", t)
            }
        }

        HookHelper.hookBefore(setListOpenImageStatus) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                val self = param.thisObject ?: return@hookBefore
                riskModelListField.set(self, ArrayList<Any>())
            } catch (t: Throwable) {
                HookHelper.log("$tag: risk view image status hook failed", t)
            }
        }

        HookHelper.hookBefore(updateRiskAppList) { param ->
            try {
                if (param.args.size != 1 || param.args[0] !is List<*>) return@hookBefore
                param.setArg(0, ArrayList<Any>())
            } catch (t: Throwable) {
                HookHelper.log("$tag: risk list hook failed", t)
            }
        }
    }

    private companion object {
        const val TOTAL_RESULT_CLASS =
            "com.xiaomi.market.common.component.componentbeans.TotalResult"
        const val RESULT_CLASS =
            "com.xiaomi.market.common.component.componentbeans.AppSecurityCheckResult"
        const val RULES_CLASS =
            "com.xiaomi.market.common.component.componentbeans.AppSecurityCheckRules"
        const val COMPANION_CLASS =
            "com.xiaomi.market.common.component.componentbeans.AppSecurityCheckRules\$Companion"
        const val MANAGER_CLASS =
            "com.xiaomi.market.business_ui.main.mine.app_security.AppSecurityCheckManager"
        const val RISK_VIEW_CLASS =
            "com.xiaomi.market.business_ui.main.mine.app_security.check_page.risk_app.AppSecurityRiskAppView"
    }
}
