/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.powerkeeper

import android.content.Context
import android.os.Binder
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

@Suppress("UNCHECKED_CAST")
class BlockRevertBatteryPolicyHook : BaseHook() {

    override val key: String get() = PowerKeeperKeys.BLOCK_REVERT_BATTERY_POLICY

    private lateinit var getPowerSaveAppConfigureMethod: Method
    private lateinit var storeListMethod: Method
    private lateinit var getInterfaceConfigureValueMethod: Method
    private lateinit var getUserConfigureHelperByPkgMethod: Method
    private lateinit var getBgControlMethod: Method
    private lateinit var getIdMethod: Method
    private lateinit var getUserIdMethod: Method
    private lateinit var contextField: Field
    private lateinit var userConfigureHelperField: Field
    private lateinit var hasVisitedField: Field

    private val failureLogged = AtomicBoolean(false)

    override fun init() {
        val loader = target.classLoader
        val managerClass = findClassOrNull(MANAGER_CLASS, loader)
            ?: throw IllegalStateException("$tag: $MANAGER_CLASS not found")
        val helperClass = findClassOrNull(HELPER_CLASS, loader)
            ?: throw IllegalStateException("$tag: $HELPER_CLASS not found")
        val userHandleClass = findClassOrNull(USER_HANDLE_CLASS, loader)
            ?: throw IllegalStateException("$tag: $USER_HANDLE_CLASS not found")

        getPowerSaveAppConfigureMethod = requireMethod(
            managerClass,
            "getPowerSaveAppConfigure",
            Int::class.javaPrimitiveType!!,
            listOf(Bundle::class.java, Bundle::class.java),
            static = false,
        )
        storeListMethod = requireMethod(managerClass, "storeList", Void.TYPE, emptyList(), static = true)
        getInterfaceConfigureValueMethod = requireMethod(
            managerClass,
            "getInterfaceConfigureValue",
            String::class.java,
            listOf(String::class.java),
            static = false,
        )
        contextField = requireField(managerClass, "mContext", Context::class.java, static = false)
        userConfigureHelperField = requireField(
            managerClass,
            "mUserConfigureHelper",
            helperClass,
            static = false,
        )
        hasVisitedField = requireField(managerClass, "sHasVisited", Set::class.java, static = true)

        getUserConfigureHelperByPkgMethod = requireMethod(
            helperClass,
            "getUserConfigureHelperByPkg",
            helperClass,
            listOf(Context::class.java, Int::class.javaPrimitiveType!!, String::class.java),
            static = true,
        )
        getBgControlMethod = requireMethod(
            helperClass,
            "getBgControl",
            String::class.java,
            emptyList(),
            static = false,
        )
        getIdMethod = requireMethod(
            helperClass,
            "getId",
            Long::class.javaPrimitiveType!!,
            emptyList(),
            static = false,
        )
        getUserIdMethod = requireMethod(
            userHandleClass,
            "getUserId",
            Int::class.javaPrimitiveType!!,
            listOf(Int::class.javaPrimitiveType!!),
            static = true,
        )

        HookHelper.hookBefore(getPowerSaveAppConfigureMethod) { param ->
            try {
                handleGetPowerSaveAppConfigure(param)
            } catch (t: Throwable) {
                if (failureLogged.compareAndSet(false, true)) {
                    HookHelper.log("$tag: getPowerSaveAppConfigure failed", t)
                }
                param.setResultValue(-1)
            }
        }
    }

    private fun handleGetPowerSaveAppConfigure(param: HookParam) {
        val input = param.args.getOrNull(0) as? Bundle
        val output = param.args.getOrNull(1) as? Bundle
        val manager = param.thisObject
        if (input == null || output == null || manager == null) {
            param.setResultValue(-1)
            return
        }
        val pkg = input.getString(KEY_APP, null)
        val userId: Int? = if (input.containsKey(KEY_USER_ID)) {
            input.getInt(KEY_USER_ID)
        } else {
            getUserIdMethod.invoke(null, Binder.getCallingUid()) as? Int
        }
        val context = contextField.get(manager) as? Context
        if (pkg == null || userId == null || context == null) {
            param.setResultValue(-1)
            return
        }
        val helper = getUserConfigureHelperByPkgMethod.invoke(null, context, userId, pkg)
        userConfigureHelperField.set(manager, helper)
        if (helper == null) {
            param.setResultValue(-1)
            return
        }
        val id = getIdMethod.invoke(helper) as? Long
        if (id == null || id < 0L) {
            param.setResultValue(-1)
            return
        }
        val bgControl = getBgControlMethod.invoke(helper) as? String
        if (bgControl == null) {
            param.setResultValue(-1)
            return
        }
        val visited = hasVisitedField.get(null)
        if (visited is MutableSet<*>) {
            val visitedSet = visited as MutableSet<Any?>
            if (visitedSet.add("$userId$pkg")) {
                storeListMethod.invoke(null)
            }
        }
        val configure = getInterfaceConfigureValueMethod.invoke(manager, bgControl) as? String
        if (configure == null) {
            param.setResultValue(-1)
            return
        }
        output.putString(KEY_APP_CONFIGURE, configure)
        param.setResultValue(0)
    }

    private fun requireMethod(
        clazz: Class<*>,
        name: String,
        returnType: Class<*>,
        parameterTypes: List<Class<*>>,
        static: Boolean,
    ): Method {
        val method = clazz.methodOrNull(name, *parameterTypes.toTypedArray())
            ?: throw NoSuchMethodException("$tag: ${clazz.name}#$name not found")
        check(method.returnType == returnType) {
            "$tag: unexpected return type for ${clazz.name}#$name: ${method.returnType.name}"
        }
        check(Modifier.isStatic(method.modifiers) == static) {
            "$tag: unexpected static modifier for ${clazz.name}#$name"
        }
        check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
            "$tag: unhookable method ${clazz.name}#$name"
        }
        check(!method.isBridge && !method.isSynthetic) {
            "$tag: unexpected bridge or synthetic method ${clazz.name}#$name"
        }
        method.isAccessible = true
        return method
    }

    private fun requireField(
        clazz: Class<*>,
        name: String,
        type: Class<*>,
        static: Boolean,
    ): Field {
        val field = clazz.fieldOrNull(name)
            ?: throw NoSuchFieldException("$tag: ${clazz.name}#$name not found")
        check(field.type == type) {
            "$tag: unexpected type for ${clazz.name}#$name: ${field.type.name}"
        }
        check(Modifier.isStatic(field.modifiers) == static) {
            "$tag: unexpected static modifier for ${clazz.name}#$name"
        }
        field.isAccessible = true
        return field
    }

    private companion object {
        const val MANAGER_CLASS = "com.miui.powerkeeper.provider.PowerSaveConfigureManager"
        const val HELPER_CLASS = "com.miui.powerkeeper.provider.UserConfigureHelper"
        const val USER_HANDLE_CLASS = "android.os.UserHandle"
        const val KEY_APP = "App"
        const val KEY_USER_ID = "UserId"
        const val KEY_APP_CONFIGURE = "AppConfigure"
    }
}
