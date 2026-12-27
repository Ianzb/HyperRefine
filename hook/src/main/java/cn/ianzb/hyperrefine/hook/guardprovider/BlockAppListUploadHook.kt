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

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 阻止自动上传已安装应用列表：仅跳过自动触发的全量应用列表上报，
 * 保留显式上报路径以及本地病毒检测、单应用查杀。
 */
class BlockAppListUploadHook : BaseHook() {

    override val key: String = GuardProviderKeys.BLOCK_APP_LIST_UPLOAD

    override fun useDexKit(): Boolean = true

    private var uploadMethod: Method? = null
    private var engineCaller: Method? = null
    private var virusTaskCaller: Method? = null
    private var reportAllUnSystemAppsMethod: Method? = null
    private var cloudScanRequestMethod: Method? = null
    private var reportStoreMethod: Method? = null
    private var enumResultClass: Class<*>? = null
    private var actionResultClass: Class<*>? = null

    private val automaticUpload = ThreadLocal<Boolean>()

    override fun initDexKit(): Boolean {
        val upload = requiredMember<Method>("app_list_upload") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("AntiDefraudAppManager", "updateAllDetectApps error, ")
                    paramTypes(Context::class.java)
                    returnType(Void.TYPE)
                    addCaller(
                        MethodMatcher().declaredClass("com.miui.guardprovider.engine.mi.MiEngineNG")
                    )
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: app list upload method not found")
        }
        validateUploadMethod(upload)

        val uploadDescriptor =
            "L${upload.declaringClass.name.replace('.', '/')};->${upload.name}(Landroid/content/Context;)V"
        val engine = requiredMember<Method>("app_list_upload_engine_caller") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass("com.miui.guardprovider.engine.mi.MiEngineNG")
                    addInvoke(uploadDescriptor)
                    paramCount(1)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: engine upload caller not found")
        }
        check(
            !Modifier.isStatic(engine.modifiers) &&
                engine.returnType == Void.TYPE &&
                engine.parameterTypes.size == 1
        ) { "$tag: unexpected engine upload caller signature" }

        val virusTask = requiredMember<Method>("app_list_upload_virus_task") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("https://api.sec.miui.com/antivirus/viruses")
                    addInvoke(uploadDescriptor)
                    paramCount(0)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: virus task upload caller not found")
        }
        check(
            !Modifier.isStatic(virusTask.modifiers) &&
                virusTask.returnType == Void.TYPE &&
                virusTask.parameterTypes.isEmpty() &&
                Runnable::class.java.isAssignableFrom(virusTask.declaringClass)
        ) { "$tag: unexpected virus task upload caller signature" }

        reportAllUnSystemAppsMethod = optionalMember<Method>("report_all_unsystem_apps") { bridge ->
            bridge.findMethod {
                matcher {
                    returnType(String::class.java)
                    addUsingString("AntiDefraudAppManager", StringMatchType.Equals)
                    addUsingString("getAllUnSystemAppsStatus", StringMatchType.StartsWith)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: getAllUnSystemAppsStatus method not found")
        }
        cloudScanRequestMethod = optionalMember<Method>("cloud_scan_request") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("CloudScanner", StringMatchType.Equals)
                    addUsingString("androidVersion", StringMatchType.Equals)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: cloud scan request method not found")
        }
        reportStoreMethod = optionalMember<Method>("report_store") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("ReportStore", StringMatchType.Equals)
                    addUsingString("apk file gone, drop", StringMatchType.Contains)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: report store method not found")
        }
        enumResultClass = optionalMember<Class<*>>("action_result_enum") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("Success", StringMatchType.Equals)
                    addUsingString("Permanent", StringMatchType.Equals)
                    addUsingString("Transient", StringMatchType.Equals)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: action result enum class not found")
        }
        actionResultClass = optionalMember<Class<*>>("action_result") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("ActionResult", StringMatchType.StartsWith)
                    addUsingString("message", StringMatchType.Contains)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: ActionResult class not found")
        }

        uploadMethod = upload
        engineCaller = engine
        virusTaskCaller = virusTask
        return true
    }

    override fun init() {
        val upload = uploadMethod ?: error("$tag: upload method not initialized")
        val engine = engineCaller ?: error("$tag: engine caller not initialized")
        val virusTask = virusTaskCaller ?: error("$tag: virus task caller not initialized")

        HookHelper.hookBefore(upload) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected upload arg count=${args.size}")
                    return@hookBefore
                }
                val context = args[0]
                if (context != null && context !is Context) {
                    HookHelper.log("$tag: unexpected upload arg type=${context.javaClass.name}")
                    return@hookBefore
                }
                if (automaticUpload.get() == true) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: upload hook failed", t)
            }
        }

        listOf(engine, virusTask).forEach { caller ->
            HookHelper.intercept(caller) { chain ->
                val previous = automaticUpload.get()
                automaticUpload.set(true)
                try {
                    chain.proceed()
                } finally {
                    if (previous == null) {
                        automaticUpload.remove()
                    } else {
                        automaticUpload.set(previous)
                    }
                }
            }
        }

        runCatching { installReportAllUnSystemAppsHook() }
            .onFailure { HookHelper.log("$tag: optional getAllUnSystemAppsStatus hook failed", it) }
        runCatching { installCloudScanHook() }
            .onFailure { HookHelper.log("$tag: optional cloud scan hook failed", it) }
        runCatching { installReportStoreHook() }
            .onFailure { HookHelper.log("$tag: optional report store hook failed", it) }
        runCatching { installCollectPackagesActionHook() }
            .onFailure { HookHelper.log("$tag: optional CollectPackagesAction hook failed", it) }
    }

    private fun installReportAllUnSystemAppsHook() {
        val method = reportAllUnSystemAppsMethod ?: return
        check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
            "$tag: getAllUnSystemAppsStatus not hookable"
        }
        method.isAccessible = true
        HookHelper.hookBefore(method) { param ->
            param.setResultValue(null)
        }
    }

    private fun installCloudScanHook() {
        val method = cloudScanRequestMethod ?: return
        check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
            "$tag: cloud scan request not hookable"
        }
        method.isAccessible = true
        HookHelper.hookBefore(method) { param ->
            param.setResultValue(null)
        }
    }

    private fun installReportStoreHook() {
        val method = reportStoreMethod ?: return
        val resultEnum = enumResultClass ?: return
        check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
            "$tag: report store method not hookable"
        }
        check(Enum::class.java.isAssignableFrom(resultEnum)) {
            "$tag: action result class is not an enum: ${resultEnum.name}"
        }
        val valueOf = resultEnum.getDeclaredMethod("valueOf", String::class.java).apply {
            isAccessible = true
        }
        check(Modifier.isStatic(valueOf.modifiers) && resultEnum.isAssignableFrom(valueOf.returnType)) {
            "$tag: unexpected enum valueOf signature"
        }
        val permanent = valueOf.invoke(null, "Permanent")
            ?: throw IllegalStateException("$tag: Permanent enum value not found")
        check(resultEnum.isInstance(permanent)) {
            "$tag: Permanent enum value has unexpected type"
        }
        check(method.returnType.isAssignableFrom(resultEnum)) {
            "$tag: unexpected report store return type: ${method.returnType.name}"
        }
        method.isAccessible = true
        HookHelper.hookBefore(method) { param ->
            param.setResultValue(permanent)
        }
    }

    private fun installCollectPackagesActionHook() {
        val resultClass = actionResultClass ?: return
        val actionClass = findClassOrNull(COLLECT_PACKAGES_ACTION_CLASS, target.classLoader) ?: return
        val factory = resultClass.declaredMethods.firstOrNull { method ->
            Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                method.parameterCount == 1 &&
                method.parameterTypes[0] == String::class.java &&
                method.returnType == resultClass
        } ?: throw NoSuchMethodException("$tag: ActionResult factory not found")
        factory.isAccessible = true
        val actionResult = factory.invoke(null, "Skipped")
            ?: throw IllegalStateException("$tag: ActionResult Skipped is null")
        resultClass.declaredFields.firstOrNull { field ->
            !Modifier.isStatic(field.modifiers) && field.type == Int::class.javaPrimitiveType
        }?.let { field ->
            field.isAccessible = true
            field.setInt(actionResult, 0)
        }
        val actionMethod = actionClass.declaredMethods.firstOrNull { method ->
            !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                method.parameterCount == 2 &&
                method.parameterTypes[0] == Context::class.java &&
                method.parameterTypes[1] == Any::class.java
        } ?: throw NoSuchMethodException("$tag: CollectPackagesAction method not found")
        check(actionMethod.returnType.isAssignableFrom(resultClass)) {
            "$tag: unexpected CollectPackagesAction return type: ${actionMethod.returnType.name}"
        }
        actionMethod.isAccessible = true
        HookHelper.hookBefore(actionMethod) { param ->
            param.setResultValue(actionResult)
        }
    }

    private fun validateUploadMethod(method: Method) {
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == Context::class.java
        ) { "$tag: unexpected app list upload signature" }
    }

    private companion object {
        const val COLLECT_PACKAGES_ACTION_CLASS =
            "com.miui.guardprovider.action.impl.CollectPackagesAction"
    }
}
