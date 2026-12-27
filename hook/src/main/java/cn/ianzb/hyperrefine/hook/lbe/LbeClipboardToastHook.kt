/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.lbe

import android.content.Context
import android.view.View
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier
import org.luckypray.dexkit.query.enums.StringMatchType

class LbeClipboardToastHook : BaseHook() {
    override val key: String = LbeKeys.TOAST_CLIPBOARD_USAGE
    override fun useDexKit(): Boolean = true
    private var toastClass: Class<*>? = null

    override fun initDexKit(): Boolean {
        toastClass = optionalMember<Class<*>>("clipboard_toast_class") { bridge ->
            bridge.findClass {
                matcher {
                    usingEqStrings("ToastUtil", "permission.intent.action.CLIPBOARD_CLOSE_TIP")
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: clipboard toast class not unique")
        }
        return toastClass != null
    }

    override fun init() {
        val clazz = toastClass ?: throw IllegalStateException("$tag: clipboard toast class missing")
        val contextField = clazz.declaredFields.firstOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == Context::class.java
        }?.apply { isAccessible = true } ?: throw IllegalStateException("$tag: context field missing")
        val showMethod = clazz.declaredMethods.filter {
            !Modifier.isAbstract(it.modifiers) &&
                it.parameterCount == 2 &&
                it.parameterTypes[0] == String::class.java &&
                it.parameterTypes[1] == Int::class.javaPrimitiveType &&
                it.returnType == View::class.java
        }.singleOrNull() ?: throw IllegalStateException("$tag: show method not unique")

        safeBefore(showMethod, "lbe_clipboard_toast") { param ->
            if (param.args.getOrNull(1) != 1) return@safeBefore
            val context = contextField.get(param.thisObject) as? Context ?: return@safeBefore
            val pkg = param.args.getOrNull(0) as? String ?: return@safeBefore
            val resPkg = if (context.resources.getIdentifier("overlay_read_clip_toast", "string", context.packageName) != 0) {
                context.packageName
            } else {
                "com.miui.securitycenter"
            }
            val resId = context.resources.getIdentifier("overlay_read_clip_toast", "string", resPkg)
            if (resId == 0) return@safeBefore
            val appLabel = runCatching {
                val pm = context.packageManager
                pm.getPackageInfo(pkg, 0).applicationInfo?.loadLabel(pm)?.toString()
            }.getOrNull() ?: return@safeBefore
            Toast.makeText(context, context.getString(resId, appLabel), Toast.LENGTH_SHORT).show()
            param.setResultValue(null)
        }
    }
}
