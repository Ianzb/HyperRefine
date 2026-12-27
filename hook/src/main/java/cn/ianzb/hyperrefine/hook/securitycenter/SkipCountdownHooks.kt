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

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 跳过倒计时与直接跳过警告页纯逻辑。 */
internal object SkipCountdownPolicy {
    const val STEP_COUNT_KEY = "KET_STEP_COUNT"
    const val ALLOW_ENABLE_KEY = "KEY_ALLOW_ENABLE"
    const val STEP_COUNT_ZERO = 0
    const val ALLOW_ENABLE_TRUE = true
    const val DIRECT_RESULT_OK_FLAG = true

    fun stepCountValue(): Int = STEP_COUNT_ZERO

    fun allowEnableValue(): Boolean = ALLOW_ENABLE_TRUE

    fun isDirectSkipMethod(
        returnType: Class<*>,
        paramTypes: Array<Class<*>>,
        modifiers: Int,
    ): Boolean =
        !Modifier.isAbstract(modifiers) &&
            returnType == Void.TYPE &&
            paramTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType!!))

    fun isInflateViewMethod(
        returnType: Class<*>,
        paramTypes: Array<Class<*>>,
        expectedTypes: Array<Class<*>>,
    ): Boolean = returnType != Void.TYPE && paramTypes.contentEquals(expectedTypes)
}

/**
 * 跳过安全确认倒计时（主开关）。
 *
 * 当前 13.8.0 DEX 核实（注意包名含 `.model`）：
 * - `InterceptBaseActivity.onCreate(Bundle)` 直接执行 `this.d = arg0`，`y0()` 返回该字段；
 * - `InterceptBaseFragment.onCreate` 从 `((InterceptBaseActivity)activity).y0()` 读取
 *   `getInt("KET_STEP_COUNT", g0())` 写入倒计时 handler；`InterceptPermissionFragment` 读取
 *   `getBoolean("KEY_ALLOW_ENABLE", false)`；
 * - 子类 `f0()` 返回 `0` 时 `if-lez` 直接进入分支设置无倒计时确认文案并 `setEnabled(...)`。
 * 在 `InterceptBaseActivity.onCreate` before 将两个键写入（或新建）Bundle 并 `setArg(0, ...)` 回填。
 */
class SkipCountdownHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_SKIP_COUNTDOWN

    override fun init() {
        val activityClass = Class.forName(INTERCEPT_ACTIVITY_CLASS, false, target.classLoader)
        val onCreate = activityClass.getDeclaredMethod("onCreate", Bundle::class.java)
        check(
            onCreate.declaringClass == activityClass &&
                onCreate.returnType == Void.TYPE &&
                !Modifier.isAbstract(onCreate.modifiers),
        ) { "$tag: InterceptBaseActivity.onCreate invalid" }
        val y0 = activityClass.methodOrNull("y0")
        check(y0 != null && y0.returnType == Bundle::class.java) { "$tag: y0() Bundle missing" }

        safeBefore(onCreate, label = "sc_skip_countdown") { param ->
            val bundle = (param.args.getOrNull(0) as? Bundle) ?: Bundle()
            bundle.putInt(SkipCountdownPolicy.STEP_COUNT_KEY, SkipCountdownPolicy.stepCountValue())
            bundle.putBoolean(
                SkipCountdownPolicy.ALLOW_ENABLE_KEY,
                SkipCountdownPolicy.allowEnableValue(),
            )
            param.setArg(0, bundle)
        }
    }

    private companion object {
        const val INTERCEPT_ACTIVITY_CLASS =
            "com.miui.permcenter.privacymanager.model.InterceptBaseActivity"
    }
}

/**
 * 直接跳过警告确认页（子开关，独立于主开关解析，失败绝不拖垮主开关）。
 *
 * 当前 13.8.0 核实：`InterceptBaseFragment`（抽象基类，子类直接继承）声明 `public void e0(boolean)`，
 * 方法体为 `getAppCompatActivity().setResult(if (arg) -1 else 0); finish()`，传 `true` 即以
 * `RESULT_OK (-1)` 关闭警告页；`onInflateView(LayoutInflater, ViewGroup, Bundle): View` 非抽象声明在基类。
 */
class SkipWarningDirectHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_SKIP_WARNING_DIRECT

    override fun useDexKit(): Boolean = true

    private var skipMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = optionalMemberList<Method>("direct_skip_method") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass { usingStrings("KET_STEP_COUNT") }
                    returnType(Void.TYPE)
                    paramTypes(Boolean::class.javaPrimitiveType!!)
                    paramCount(1)
                }
            }
        }.filter {
            it.declaringClass.name == INTERCEPT_FRAGMENT_CLASS &&
                SkipCountdownPolicy.isDirectSkipMethod(it.returnType, it.parameterTypes, it.modifiers)
        }.singleOrNull() ?: return false

        skipMethod = method
        return true
    }

    override fun init() {
        val skip = skipMethod
            ?: throw IllegalStateException("$tag: direct skip method unresolved")
        val fragmentClass = Class.forName(INTERCEPT_FRAGMENT_CLASS, false, target.classLoader)
        check(
            skip.declaringClass == fragmentClass &&
                SkipCountdownPolicy.isDirectSkipMethod(skip.returnType, skip.parameterTypes, skip.modifiers),
        ) { "$tag: skip method signature mismatch" }

        val expectedParams = arrayOf(
            LayoutInflater::class.java,
            ViewGroup::class.java,
            Bundle::class.java,
        )
        val onInflateView = fragmentClass.getDeclaredMethod("onInflateView", *expectedParams)
        check(
            onInflateView.declaringClass == fragmentClass &&
                View::class.java.isAssignableFrom(onInflateView.returnType) &&
                SkipCountdownPolicy.isInflateViewMethod(
                    onInflateView.returnType,
                    onInflateView.parameterTypes,
                    expectedParams,
                ) &&
                !Modifier.isAbstract(onInflateView.modifiers),
        ) { "$tag: onInflateView signature invalid" }

        safeAfter(onInflateView, label = "sc_skip_warning_direct") { param ->
            val fragment = param.thisObject ?: return@safeAfter
            skip.invoke(fragment, SkipCountdownPolicy.DIRECT_RESULT_OK_FLAG)
        }
        runCatching { hookAdbInputApply() }
            .onFailure { HookHelper.log("$tag: optional ADB input hooks skipped", it) }
    }

    private fun hookAdbInputApply() {
        val loader = target.classLoader
        val activityClass = findClassOrNull(ADB_INPUT_ACTIVITY, loader) ?: return
        val verifyClass = findClassOrNull(ADB_VERIFY_ACTIVITY, loader) ?: return
        val handlerField = activityClass.declaredFields.firstOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == Handler::class.java
        }?.apply { isAccessible = true }
        val onCreate = activityClass.methodsNamed("onCreate") {
            it.parameterCount == 1 &&
                it.parameterTypes[0] == Bundle::class.java &&
                it.returnType == Void.TYPE
        }.firstOrNull()
        val onClick = activityClass.methodsNamed("onClick") {
            it.parameterCount == 1 &&
                it.parameterTypes[0] == View::class.java &&
                it.returnType == Void.TYPE
        }.firstOrNull()
        onCreate?.let { method ->
            safeAfter(method, label = "sc_adb_input_on_create") { param ->
                val activity = param.thisObject as? Activity ?: return@safeAfter
                val res = activity.resources
                val pkg = activity.packageName.takeIf {
                    res.getIdentifier("accept", "id", it) != 0
                } ?: "com.miui.securitycenter"
                val warningId = res.getIdentifier("warning_info", "id", pkg)
                val acceptId = res.getIdentifier("accept", "id", pkg)
                val acceptTextId = res.getIdentifier("button_text_accept", "string", pkg)
                val steps = listOf(
                    "usb_adb_input_apply_step_1",
                    "usb_adb_input_apply_step_2",
                    "usb_adb_input_apply_step_3",
                ).map { res.getIdentifier(it, "string", pkg) }
                activity.findViewById<TextView>(warningId)?.let { view ->
                    val text = steps.mapNotNull { id -> id.takeIf { it != 0 }?.let(res::getString) }
                    if (text.isNotEmpty()) view.text = text.joinToString("\n\n")
                }
                activity.findViewById<Button>(acceptId)?.let { button ->
                    if (acceptTextId != 0) button.text = res.getString(acceptTextId)
                    button.isEnabled = true
                }
            }
        }
        onClick?.let { method ->
            safeBefore(method, label = "sc_adb_input_accept") { param ->
                val activity = param.thisObject as? Activity ?: return@safeBefore
                val view = param.args.getOrNull(0) as? View ?: return@safeBefore
                val res = activity.resources
                val pkg = activity.packageName.takeIf {
                    res.getIdentifier("accept", "id", it) != 0
                } ?: "com.miui.securitycenter"
                if (view.id != res.getIdentifier("accept", "id", pkg)) return@safeBefore
                handlerField?.let { field ->
                    (field.get(activity) as? Handler)?.removeMessages(100)
                }
                val intent = Intent(activity, verifyClass).putExtra("is_input", true)
                activity.startActivityForResult(intent, 3)
                param.setResultValue(null)
            }
        }
        findClassOrNull("$ADB_INPUT_ACTIVITY\$a", loader)?.methodsNamed("handleMessage") {
            it.parameterCount == 1 && it.returnType == Void.TYPE
        }?.forEach { method ->
            safeBefore(method, label = "sc_adb_input_message") { it.setResultValue(null) }
        }
    }

    private companion object {
        const val INTERCEPT_FRAGMENT_CLASS =
            "com.miui.permcenter.privacymanager.InterceptBaseFragment"
        const val ADB_INPUT_ACTIVITY = "com.miui.permcenter.install.AdbInputApplyActivity"
        const val ADB_VERIFY_ACTIVITY = "com.miui.permcenter.install.AdbInstallVerifyActivity"
    }
}
