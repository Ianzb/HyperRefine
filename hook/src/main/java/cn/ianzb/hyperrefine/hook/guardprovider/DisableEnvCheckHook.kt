/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.guardprovider

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 禁用环境检查：仅拦截 root 管理器检测结果，固定返回未发现。
 */
class DisableEnvCheckHook : BaseHook() {

    override val key: String = GuardProviderKeys.DISABLE_ENV_CHECK

    override fun useDexKit(): Boolean = true

    private var envCheckMethod: Method? = null
    private var deviceStateReporterClass: Class<*>? = null
    private var suCheckClasses: List<Class<*>> = emptyList()
    private val callbackFailureLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("root_manager_check") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("root manager found: ")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(1)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: root manager check not found")
        }
        envCheckMethod = method
        deviceStateReporterClass = optionalMember<Class<*>>("device_state_reporter") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("device_state.xml", StringMatchType.Equals)
                    addUsingString("DeviceStateReporter", StringMatchType.Equals)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: DeviceStateReporter class not found")
        }
        suCheckClasses = optionalMemberList<Class<*>>("su_check_classes") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("/data/local/su", StringMatchType.Equals)
                    addUsingString("/system/bin/su", StringMatchType.Equals)
                    addUsingString("/system/xbin/su", StringMatchType.Equals)
                }
            }
        }
        return true
    }

    override fun init() {
        val method = envCheckMethod ?: error("$tag: env check method not initialized")
        val guardApplication = Reflect.findClass(
            "com.miui.guardprovider.GuardApplication",
            target.classLoader,
        )
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == guardApplication
        ) { "$tag: unexpected root manager check signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected root check arg count=${args.size}")
                    return@hookBefore
                }
                val application = args[0]
                if (application != null && !guardApplication.isInstance(application)) {
                    HookHelper.log("$tag: unexpected root check arg type=${application.javaClass.name}")
                    return@hookBefore
                }
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: root manager check failed", t)
            }
        }

        runCatching { installDeviceStateReporterHook() }
            .onFailure { HookHelper.log("$tag: optional device state reporter hook failed", it) }
        runCatching { installSuPathHook() }
            .onFailure { HookHelper.log("$tag: optional su path patch failed", it) }
    }

    private fun installDeviceStateReporterHook() {
        val reporterClass = deviceStateReporterClass ?: return
        val typeField = hierarchyFields(reporterClass).firstOrNull { field ->
            !Modifier.isStatic(field.modifiers) &&
                Modifier.isFinal(field.modifiers) &&
                field.type == Int::class.javaPrimitiveType
        } ?: throw NoSuchFieldException("$tag: DeviceStateReporter type field not found")
        typeField.isAccessible = true
        val runMethod = reporterClass.methodOrNull("run")
            ?: throw NoSuchMethodException("$tag: DeviceStateReporter.run not found")
        check(
            !Modifier.isStatic(runMethod.modifiers) &&
                !Modifier.isAbstract(runMethod.modifiers) &&
                !Modifier.isNative(runMethod.modifiers) &&
                runMethod.parameterCount == 0 &&
                runMethod.returnType == Void.TYPE
        ) { "$tag: unexpected DeviceStateReporter.run signature" }
        runMethod.isAccessible = true
        HookHelper.hookBefore(runMethod) { param ->
            try {
                val reporter = param.thisObject ?: return@hookBefore
                if (typeField.getInt(reporter) == 6) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                if (callbackFailureLogged.compareAndSet(false, true)) {
                    HookHelper.log("$tag: device state reporter hook failed", t)
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun installSuPathHook() {
        for (clazz in suCheckClasses) {
            runCatching {
                val field = hierarchyFields(clazz).firstOrNull { candidate ->
                    Modifier.isStatic(candidate.modifiers) &&
                        candidate.type == Array<String>::class.java
                } ?: return@runCatching
                field.isAccessible = true
                val paths = field.get(null) as? Array<String> ?: return@runCatching
                for (index in paths.indices) {
                    paths[index] = INVALID_SU_PATH
                }
            }.onFailure {
                HookHelper.log("$tag: patch su paths failed for ${clazz.name}", it)
            }
        }
    }

    private fun hierarchyFields(clazz: Class<*>): List<Field> {
        val fields = ArrayList<Field>()
        var current: Class<*>? = clazz
        while (current != null) {
            fields += current.declaredFields
            current = current.superclass
        }
        return fields
    }

    private companion object {
        const val INVALID_SU_PATH = "/invalid/path/to/su"
    }
}
