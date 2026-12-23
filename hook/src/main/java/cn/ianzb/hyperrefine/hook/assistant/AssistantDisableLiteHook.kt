/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.assistant

import android.app.Application
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 精简版开关字段纯校验与写入（仅操作非 final 的 public static boolean 字段）。 */
internal object DisableLitePolicy {
    fun isWritableStaticBooleanField(modifiers: Int, type: Class<*>): Boolean =
        Modifier.isPublic(modifiers) &&
            Modifier.isStatic(modifiers) &&
            !Modifier.isFinal(modifiers) &&
            type == Boolean::class.javaPrimitiveType

    /** 在候选字段中筛出属于指定声明类的唯一可写非 final boolean 字段；多候选或零候选均返回 null。 */
    fun selectUniqueWritableField(fields: List<Field>, declaringClass: Class<*>): Field? =
        fields.filter { field ->
            field.declaringClass == declaringClass &&
                isWritableStaticBooleanField(field.modifiers, field.type)
        }.singleOrNull()

    /** 严格校验非 final static boolean 后写 false；字段不合格返回 false 而不写入。 */
    fun writeStaticBooleanFalse(field: Field): Boolean {
        val modifiers = field.modifiers
        if (!Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers)) return false
        if (field.type != Boolean::class.javaPrimitiveType) return false
        return try {
            field.isAccessible = true
            field.setBoolean(null, false)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * 智能助理「禁止使用精简版」。
 *
 * 已核对当前 `25.41.97.00` personalassistant DEX 与字节码：
 * - 特征串 `"getDeviceLevel # physical-memory: "` 唯一定位到 `com.miui.personalassistant.utils.s.d()I`
 *   （返回 `int`，仅取 `declaringClass` = `com.miui.personalassistant.utils.s`，本身不 hook）；
 * - 该 `declaringClass` 有 5 个 `public static boolean` 非 final 字段（`i/j/k/s/t`），
 *   其中只有 `s.i:Z` 被 `SettingDBManager` 唯一无参返回 Map 的方法 `getOldServiceStatus()Ljava/util/Map;`
 *   通过 `sget-boolean` 直接读取（当前版本该方法无参考旧版的注解条件，故不加注解过滤、改由
 *   `addReadMethod` 的 `declaredClass/returnType(Map)/paramCount(0)` 匹配后用 Kotlin 严格筛唯一候选）；
 * - `PAApplication.onCreate()V` 内部在 `0x00b0` 执行 `sput-boolean ... s.i:Z` 重算该标志，
 *   因此按参考 `init()` 逻辑：挂载 `PAApplication` 自身声明的 `onCreate` after 写 false，并立即写 false。
 * 两处核心解析（字段唯一候选、PAApplication.onCreate）任一失败都 fail-closed。
 */
class AssistantDisableLiteHook : BaseHook() {

    override val key: String = AssistantExtraKeys.DISABLE_LITE

    override fun useDexKit(): Boolean = true

    private var liteFlagField: Field? = null

    override fun initDexKit(): Boolean {
        val deviceLevelMethod = requiredMember<Method>("device_level_method") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings(DEVICE_LEVEL_STRING)
                    returnType(Int::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: getDeviceLevel method not unique")
        }

        val ownerClass = deviceLevelMethod.declaringClass
        val candidates = optionalMemberList<Field>("lite_flag_field_candidates") { bridge ->
            bridge.findField {
                matcher {
                    declaredClass(ownerClass)
                    type(Boolean::class.javaPrimitiveType!!)
                    modifiers(Modifier.PUBLIC)
                    addReadMethod {
                        declaredClass(SETTING_DB_MANAGER_CLASS)
                        returnType(Map::class.java)
                        paramCount(0)
                    }
                }
            }
        }

        val field = DisableLitePolicy.selectUniqueWritableField(candidates, ownerClass)
            ?: return false
        liteFlagField = field
        HookHelper.log("$tag: resolved lite flag field ${field.declaringClass.name}#${field.name}")
        return true
    }

    override fun init() {
        val field = liteFlagField
            ?: throw IllegalStateException("$tag: lite flag field unresolved")
        check(DisableLitePolicy.isWritableStaticBooleanField(field.modifiers, field.type)) {
            "$tag: lite field modifiers/type not writable non-final boolean"
        }

        val loader = target.classLoader ?: field.declaringClass.classLoader
        val appClass = findClassOrNull(PA_APPLICATION_CLASS, loader)
            ?: throw IllegalStateException("$tag: PAApplication class not found")
        check(Application::class.java.isAssignableFrom(appClass)) {
            "$tag: PAApplication is not an Application"
        }

        val onCreate = appClass.methodOrNull("onCreate")
            ?: throw IllegalStateException("$tag: PAApplication.onCreate not found")
        check(
            onCreate.declaringClass == appClass &&
                onCreate.parameterCount == 0 &&
                onCreate.returnType == Void::class.javaPrimitiveType &&
                !Modifier.isAbstract(onCreate.modifiers),
        ) { "$tag: PAApplication.onCreate must be declared on PAApplication with ()V signature" }

        // 先挂 PAApplication.onCreate after 再立即写字段（参考会在 onCreate 内重算并覆盖该字段）。
        safeAfter(onCreate, label = "pa_disable_lite_on_create") {
            DisableLitePolicy.writeStaticBooleanFalse(field)
        }
        if (!DisableLitePolicy.writeStaticBooleanFalse(field)) {
            throw IllegalStateException("$tag: initial write to lite flag failed")
        }
    }

    private companion object {
        const val DEVICE_LEVEL_STRING = "getDeviceLevel # physical-memory: "
        const val SETTING_DB_MANAGER_CLASS =
            "com.miui.personalassistant.database.oldsettings.SettingDBManager"
        const val PA_APPLICATION_CLASS = "com.miui.personalassistant.PAApplication"
    }
}
