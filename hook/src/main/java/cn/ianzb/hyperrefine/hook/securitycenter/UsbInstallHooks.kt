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
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.Executor

/** USB 安装校验绕过与拦截开关纯签名判定。 */
internal object UsbInstallPolicy {
    fun isAdbStartVerifyMethod(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == Void.TYPE && paramTypes.isEmpty()

    fun isAdbRequestMethod(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == String::class.java &&
            paramTypes.size == 1 &&
            paramTypes[0].isArray &&
            paramTypes[0].componentType == Void::class.java

    fun isInterceptEnabledGetter(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == Boolean::class.javaPrimitiveType && paramTypes.isEmpty()

    /** `permcenter_install_intercept_enabled` 返回 false 时关闭 USB 安装拦截。 */
    fun interceptEnabledOverride(): Boolean = false
}

/**
 * 绕过开启 USB 安装时的网络/服务器校验（参考 `BypassAdbInstallVerify`）。
 *
 * 当前 13.8.0 DEX 字节码核实完整闭环：
 * - `AdbInstallVerifyActivity.A0()V` 在联网时创建 `AdbInstallVerifyActivity$b` 赋给非 final 字段 `d`，
 *   并用 `AsyncTask.executeOnExecutor(THREAD_POOL_EXECUTOR, Void[0])` 执行，未联网则 Toast + finish；
 * - `$b` 的 `protected String a(Void[])` 由桥方法 `doInBackground` 调用返回 `String`；
 * - `onPostExecute` 调用 `$b.b(String)`：`if (result == null)` 分支调用 `z0()`（内部 `B0(true)` /
 *   `AdbInputApplyActivity.H0(true)` 开启 USB 安装）后 `finish()`，非 null 才 Toast 报错。
 *
 * 因此成对挂载（任一解析或字段校验失败整条 fail-closed 不挂载）：
 * `A0` before 中先成功创建任务并提交执行器（同时写入官方字段 `d`），成功后才 `setResultValue(null)`
 * 跳过原 `A0` 的联网预检；`$b.a(Void[])` before 返回 null 跳过 HTTP 请求，触发官方 `z0()` 开启流程。
 */
class UsbInstallBypassVerifyHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.USB_INSTALL_BYPASS_VERIFY

    override fun useDexKit(): Boolean = true

    private var startVerifyMethod: Method? = null
    private var requestMethod: Method? = null

    override fun initDexKit(): Boolean {
        val start = optionalMemberList<Method>("adb_start_verify") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass { usingStrings("https://srv.sec.miui.com/data/adb") }
                    usingStrings("connectivity")
                    returnType(Void.TYPE)
                    paramCount(0)
                }
            }
        }.filter {
            UsbInstallPolicy.isAdbStartVerifyMethod(it.returnType, it.parameterTypes)
        }.singleOrNull() ?: return false

        val request = optionalMemberList<Method>("adb_request") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("AdbInstallActivity", "start request for adb install!")
                    returnType(String::class.java)
                    paramCount(1)
                }
            }
        }.filter {
            UsbInstallPolicy.isAdbRequestMethod(it.returnType, it.parameterTypes)
        }.singleOrNull() ?: return false

        startVerifyMethod = start
        requestMethod = request
        return true
    }

    override fun init() {
        val start = startVerifyMethod
            ?: throw IllegalStateException("$tag: A0 method unresolved")
        val request = requestMethod
            ?: throw IllegalStateException("$tag: request method unresolved")
        check(UsbInstallPolicy.isAdbStartVerifyMethod(start.returnType, start.parameterTypes))
        check(UsbInstallPolicy.isAdbRequestMethod(request.returnType, request.parameterTypes))

        val loader = target.classLoader
        val activityClass = Class.forName(ADB_VERIFY_ACTIVITY_CLASS, false, loader)
        val asyncTaskClass = Class.forName("android.os.AsyncTask", false, loader)
        check(start.declaringClass == activityClass) { "$tag: A0 declaring class mismatch" }
        val taskClass = request.declaringClass
        check(asyncTaskClass.isAssignableFrom(taskClass)) { "$tag: request owner not AsyncTask" }

        val taskConstructor: Constructor<*> = taskClass.getDeclaredConstructor(activityClass)
            .apply { isAccessible = true }
        val taskField: Field = activityClass.declaredFields
            .filter {
                !Modifier.isStatic(it.modifiers) &&
                    !Modifier.isFinal(it.modifiers) &&
                    taskClass.isAssignableFrom(it.type)
            }
            .singleOrNull()
            ?.apply { isAccessible = true }
            ?: throw IllegalStateException("$tag: activity task field not unique non-final")

        val executorField = asyncTaskClass.getField("THREAD_POOL_EXECUTOR")
        check(Modifier.isStatic(executorField.modifiers)) { "$tag: THREAD_POOL_EXECUTOR not static" }
        val executor = executorField.get(null) as? Executor
            ?: throw IllegalStateException("$tag: THREAD_POOL_EXECUTOR value invalid")

        val executeMethod = asyncTaskClass.methodOrNull(
            "executeOnExecutor",
            Executor::class.java,
            Array<Any>::class.java,
        ) ?: throw IllegalStateException("$tag: executeOnExecutor missing")
        check(asyncTaskClass.isAssignableFrom(executeMethod.returnType)) {
            "$tag: executeOnExecutor return type invalid"
        }

        // 静态类型声明为 Any，避免 Kotlin vararg 展开歧义：作为单个 Void[] 实参传递。
        val emptyParams: Any = java.lang.reflect.Array.newInstance(Void::class.java, 0)

        safeBefore(request, label = "adb_request_null") { param ->
            param.setResultValue(null)
        }

        safeBefore(start, label = "adb_start_verify") { param ->
            val activity = param.thisObject ?: return@safeBefore
            val task = taskConstructor.newInstance(activity)
            taskField.set(activity, task)
            executeMethod.invoke(task, executor, emptyParams)
            // 任务成功提交后才跳过原 A0 的联网检查；若上面抛异常由 safeBefore 捕获并放行原逻辑。
            param.setResultValue(null)
        }
    }

    private companion object {
        const val ADB_VERIFY_ACTIVITY_CLASS =
            "com.miui.permcenter.install.AdbInstallVerifyActivity"
    }
}

/** 禁用 USB 安装拦截（`permcenter_install_intercept_enabled` 读取返回 false）。 */
class UsbInstallDisableInterceptHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.USB_INSTALL_DISABLE_INTERCEPT

    override fun useDexKit(): Boolean = true

    private var enabledGetter: Method? = null

    override fun initDexKit(): Boolean {
        val method = optionalMemberList<Method>("install_intercept_enabled") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("permcenter_install_intercept_enabled")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.filter {
            UsbInstallPolicy.isInterceptEnabledGetter(it.returnType, it.parameterTypes)
        }.singleOrNull() ?: return false
        enabledGetter = method
        return true
    }

    override fun init() {
        val method = enabledGetter
            ?: throw IllegalStateException("$tag: intercept getter unresolved")
        check(UsbInstallPolicy.isInterceptEnabledGetter(method.returnType, method.parameterTypes))
        safeBefore(method, label = "usb_install_disable_intercept") { param ->
            param.setResultValue(UsbInstallPolicy.interceptEnabledOverride())
        }
    }
}
