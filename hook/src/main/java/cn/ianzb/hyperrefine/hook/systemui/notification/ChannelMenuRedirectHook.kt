/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object ChannelMenuRedirectPolicy {
    const val NULL_CHANNEL_PLACEHOLDER = "null"

    fun shouldRedirect(packageName: String?, channelId: String?): Boolean =
        !packageName.isNullOrBlank() &&
            !channelId.isNullOrBlank() &&
            channelId != NULL_CHANNEL_PLACEHOLDER
}

/** 长按通知菜单点设置直达通知渠道页：拦截 startAppNotificationSettings 并替换跳转 Intent。 */
class ChannelMenuRedirectHook : BaseHook() {
    override val key: String = NotificationExtraKeys.CHANNEL_MENU_REDIRECT

    override fun init() {
        val helperClass = findClassOrNull(
            "com.miui.systemui.notification.NotificationSettingsHelper",
            target.classLoader,
        ) ?: findClassOrNull(
            "com.android.systemui.statusbar.notification.NotificationSettingsHelper",
            target.classLoader,
        ) ?: throw IllegalStateException("NotificationSettingsHelper not found")

        val method = helperClass.methodOrNull(
            "startAppNotificationSettings",
            Context::class.java,
            String::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            String::class.java,
        ) ?: throw IllegalStateException("startAppNotificationSettings method not found")
        require(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 5
        ) { "startAppNotificationSettings signature mismatch" }

        // startActivityAsUser 为隐藏 API，通过反射调用；CURRENT UserHandle 同样经反射读取。
        val startAsUserMethod = Context::class.java.methodOrNull(
            "startActivityAsUser",
            Intent::class.java,
            UserHandle::class.java,
        ) ?: throw IllegalStateException("Context.startActivityAsUser not found")
        val currentUserField = UserHandle::class.java.fieldOrNull("CURRENT")
            ?: throw IllegalStateException("UserHandle.CURRENT not found")
        require(currentUserField.type == UserHandle::class.java && Modifier.isStatic(currentUserField.modifiers)) {
            "UserHandle.CURRENT field mismatch"
        }

        safeBefore(method, label = "channelMenuRedirect") { param ->
            val context = param.args.getOrNull(0) as? Context ?: return@safeBefore
            val pkg = param.args.getOrNull(1) as? String
            val uid = param.args.getOrNull(3) as? Int ?: return@safeBefore
            val channelId = param.args.getOrNull(4) as? String
            if (!ChannelMenuRedirectPolicy.shouldRedirect(pkg, channelId)) return@safeBefore
            val pkgName = pkg ?: return@safeBefore
            val channel = channelId ?: return@safeBefore

            val intent = buildChannelSettingsIntent(pkgName, channel, uid)
            val launched = launchSettings(context, intent, startAsUserMethod, currentUserField)
            if (launched) {
                // 仅成功跳转后才跳过原应用通知页调用；原调用方随后自行执行 modal 退出与面板收起。
                param.setResultValue(null)
            }
        }
    }

    private fun buildChannelSettingsIntent(pkgName: String, channelId: String, uid: Int): Intent {
        val fragmentArgs = Bundle().apply {
            putString("package", pkgName)
            putString("packageName", pkgName)
            putString(Settings.EXTRA_APP_PACKAGE, pkgName)
            putString(Settings.EXTRA_CHANNEL_ID, channelId)
            putInt("uid", uid)
            putInt("app_uid", uid)
        }
        return Intent(Intent.ACTION_MAIN).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            setClassName("com.android.settings", "com.android.settings.SubSettings")
            putExtra(":android:show_fragment", "com.android.settings.notification.ChannelNotificationSettings")
            putExtra(Settings.EXTRA_APP_PACKAGE, pkgName)
            putExtra("packageName", pkgName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            putExtra("highlight_channel_id", channelId)
            putExtra("app_uid", uid)
            putExtra("uid", uid)
            putExtra(":settings:show_fragment_args", fragmentArgs)
        }
    }

    private fun launchSettings(
        context: Context,
        intent: Intent,
        startAsUserMethod: Method,
        currentUserField: java.lang.reflect.Field,
    ): Boolean {
        val startedAsUser = runCatching {
            val userHandle = currentUserField.get(null) as? UserHandle ?: Process.myUserHandle()
            startAsUserMethod.invoke(context, intent, userHandle)
            true
        }.getOrDefault(false)
        if (startedAsUser) return true
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
