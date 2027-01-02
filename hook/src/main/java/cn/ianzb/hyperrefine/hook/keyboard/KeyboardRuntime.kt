/*
 * Adapted from HyperOSKeyboardFix 1.6.0 (https://github.com/HMQYHM/HyperOSKeyboardFix)
 * Copyright (C) 2026 HMQYHM
 * Modified for HyperRefine in 2027-01. See NOTICE.md and LICENSES/HyperOSKeyboardFix.txt.
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package cn.ianzb.hyperrefine.hook.keyboard

import android.content.Context
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 键盘助手在 system_server 内使用的类加载器与反射辅助。 */
internal object KeyboardRuntime {
    @Volatile
    private var systemServerLoader: ClassLoader? = null

    fun setClassLoader(loader: ClassLoader?) {
        systemServerLoader = loader
    }

    fun findClass(name: String): Class<*> =
        Class.forName(name, false, systemServerLoader ?: defaultClassLoader())

    fun findClassIfExists(name: String): Class<*>? = runCatching { findClass(name) }.getOrNull()

    private fun defaultClassLoader(): ClassLoader =
        Thread.currentThread().contextClassLoader ?: ClassLoader.getSystemClassLoader()

    fun callStaticMethod(type: Class<*>, name: String, vararg args: Any?): Any? =
        invoke(type.methods, null, type, name, args)

    fun callMethod(target: Any, name: String, vararg args: Any?): Any? =
        invoke(target.javaClass.methods, target, target.javaClass, name, args)

    private fun invoke(
        methods: Array<Method>,
        receiver: Any?,
        type: Class<*>,
        name: String,
        args: Array<out Any?>,
    ): Any? {
        val method = methods.firstOrNull { method ->
            method.name == name &&
                !Modifier.isAbstract(method.modifiers) &&
                method.parameterCount == args.size &&
                method.parameterTypes.withIndex().all { (index, parameterType) ->
                    accepts(parameterType, args[index])
                }
        } ?: throw NoSuchMethodException("${type.name}#$name")
        method.isAccessible = true
        return method.invoke(receiver, *args)
    }

    private fun accepts(parameterType: Class<*>, arg: Any?): Boolean {
        if (arg == null) return !parameterType.isPrimitive
        if (parameterType.isInstance(arg)) return true
        return when (parameterType) {
            Int::class.javaPrimitiveType -> arg is Int
            Long::class.javaPrimitiveType -> arg is Long
            Boolean::class.javaPrimitiveType -> arg is Boolean
            else -> false
        }
    }

    /** 获取 system_server 的 Context，用于读取设置与发送通知广播。 */
    fun obtainSystemContext(): Context? {
        val activityThread = findClassIfExists("android.app.ActivityThread") ?: return null
        val application = runCatching {
            callStaticMethod(activityThread, "currentApplication") as? Context
        }.getOrNull()
        if (application != null) return application.applicationContext ?: application
        val thread = runCatching {
            callStaticMethod(activityThread, "currentActivityThread")
        }.getOrNull() ?: return null
        return runCatching { callMethod(thread, "getSystemContext") as? Context }.getOrNull()
    }
}

/** 缓存 system_server Context，避免每秒重复反射。 */
internal object KeyboardContext {
    @Volatile
    private var cached: Context? = null

    fun obtain(): Context? {
        cached?.let { return it }
        val context = KeyboardRuntime.obtainSystemContext() ?: return null
        cached = context
        return context
    }
}
