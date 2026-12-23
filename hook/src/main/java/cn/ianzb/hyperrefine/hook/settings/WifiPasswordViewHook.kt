/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object WifiPasswordPolicy {
    const val BUTTON_TEXT: String = "查看密码"
    const val BUTTON_CLOSE: String = "关闭"
    const val BUTTON_COPY: String = "复制"
    const val DIALOG_DEFAULT_TITLE: String = "Wi-Fi 密码"
    const val EMPTY_PASSWORD_TEXT: String = "无密码或系统未提供明文密码"
    const val TOAST_NO_PASSWORD: String = "无可复制密码"
    const val TOAST_COPIED: String = "密码已复制"
    const val TOAST_READ_FAILED: String = "未能读取密码"

    /** 与系统去双引号行为一致但不因单引号长度不足抛异常的安全版本。 */
    fun stripOuterDoubleQuotes(raw: String?): String? {
        if (raw.isNullOrEmpty()) return raw
        val start = if (raw[0] == '"') 1 else 0
        val end = if (raw.length > 1 && raw[raw.length - 1] == '"') raw.length - 1 else raw.length
        return if (end >= start) raw.substring(start, end) else ""
    }

    fun displayPasswordText(password: String?): String =
        if (password.isNullOrBlank()) EMPTY_PASSWORD_TEXT else password

    fun dialogTitle(ssid: String?): String =
        ssid?.trim()?.takeIf { it.isNotEmpty() } ?: DIALOG_DEFAULT_TITLE

    fun isPasswordCopyable(password: String?): Boolean = !password.isNullOrBlank()
}

/** 相关功能：把已保存 Wi-Fi 项的删除按钮替换为只读「查看密码」按钮，绝不触发删除网络。 */
class WifiPasswordViewHook : BaseHook() {
    override val key: String = SettingsExtraKeys.WIFI_PASSWORD_VIEW

    override fun init() {
        val loader = target.classLoader
        val prefClass = findClassOrNull("com.android.settings.wifi.SavedAccessPointPreference", loader)
            ?: throw ClassNotFoundException("com.android.settings.wifi.SavedAccessPointPreference")
        val holderClass = findClassOrNull("androidx.preference.PreferenceViewHolder", loader)
            ?: throw ClassNotFoundException("androidx.preference.PreferenceViewHolder")

        val bindMethod = prefClass.methodOrNull("onBindViewHolder", holderClass)
            ?: throw NoSuchMethodException("onBindViewHolder(PreferenceViewHolder)")
        check(
            bindMethod.parameterTypes.size == 1 &&
                bindMethod.returnType == Void.TYPE &&
                !Modifier.isStatic(bindMethod.modifiers) &&
                !Modifier.isAbstract(bindMethod.modifiers),
        ) { "unexpected onBindViewHolder signature" }

        val mViewField = prefClass.fieldOrNull("mView")
            ?: throw NoSuchFieldException("mView")
        check(View::class.java.isAssignableFrom(mViewField.type)) { "unexpected mView type" }

        val mWifiEntryField = prefClass.fieldOrNull("mWifiEntry")
            ?: throw NoSuchFieldException("mWifiEntry")
        val wifiEntryClass = mWifiEntryField.type

        val wifiDppClass = findClassOrNull("com.android.settings.wifi.dpp.WifiDppUtils", loader)
            ?: throw ClassNotFoundException("com.android.settings.wifi.dpp.WifiDppUtils")
        val getPskMethod = wifiDppClass.methodOrNull(
            "getPresharedKey",
            WifiManager::class.java,
            WifiConfiguration::class.java,
        ) ?: throw NoSuchMethodException("WifiDppUtils.getPresharedKey")
        check(
            Modifier.isStatic(getPskMethod.modifiers) &&
                getPskMethod.returnType == String::class.java,
        ) { "unexpected getPresharedKey signature" }

        val stripQuotesMethod = wifiDppClass.methodOrNull("removeFirstAndLastDoubleQuotes", String::class.java)
            ?: throw NoSuchMethodException("WifiDppUtils.removeFirstAndLastDoubleQuotes")
        check(
            Modifier.isStatic(stripQuotesMethod.modifiers) &&
                stripQuotesMethod.returnType == String::class.java,
        ) { "unexpected removeFirstAndLastDoubleQuotes signature" }

        val getConfigMethod = wifiEntryClass.methodOrNull("getWifiConfiguration")
            ?: throw NoSuchMethodException("WifiEntry.getWifiConfiguration")
        check(
            getConfigMethod.parameterTypes.isEmpty() &&
                WifiConfiguration::class.java.isAssignableFrom(getConfigMethod.returnType),
        ) { "unexpected getWifiConfiguration signature" }

        val getSsidMethod = wifiEntryClass.methodOrNull("getSsid")?.takeIf {
            it.parameterTypes.isEmpty() && it.returnType == String::class.java
        }

        val rIdField = findClassOrNull("com.android.settings.R\$id", loader)?.fieldOrNull("btn_delete")
        val resolvedBtnId = runCatching {
            if (rIdField != null && Modifier.isStatic(rIdField.modifiers)) rIdField.getInt(null) else 0
        }.getOrDefault(0)

        safeAfter(bindMethod, label = "hook") { param ->
            val pref = param.thisObject ?: return@safeAfter
            val rootView = mViewField.get(pref) as? View ?: return@safeAfter
            val wifiEntry = mWifiEntryField.get(pref) ?: return@safeAfter
            val btnId = if (resolvedBtnId != 0) {
                resolvedBtnId
            } else {
                rootView.resources.getIdentifier("btn_delete", "id", "com.android.settings")
            }
            if (btnId == 0) return@safeAfter
            val button = rootView.findViewById(btnId) as? Button ?: return@safeAfter
            button.text = WifiPasswordPolicy.BUTTON_TEXT
            button.setOnClickListener { view ->
                try {
                    showPasswordSafely(
                        view.context,
                        wifiEntry,
                        getConfigMethod,
                        getPskMethod,
                        stripQuotesMethod,
                        getSsidMethod,
                    )
                } catch (_: Throwable) {
                    toast(view.context, WifiPasswordPolicy.TOAST_READ_FAILED)
                }
            }
        }
    }

    private fun showPasswordSafely(
        context: Context,
        wifiEntry: Any,
        getConfigMethod: Method,
        getPskMethod: Method,
        stripQuotesMethod: Method,
        getSsidMethod: Method?,
    ) {
        val read = runCatching {
            val wifiManager = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val config = getConfigMethod.invoke(wifiEntry) as? WifiConfiguration
            val rawKey = if (wifiManager != null && config != null) {
                getPskMethod.invoke(null, wifiManager, config) as? String
            } else {
                null
            }
            val password = if (rawKey != null) {
                runCatching { stripQuotesMethod.invoke(null, rawKey) as? String }.getOrNull()
                    ?: WifiPasswordPolicy.stripOuterDoubleQuotes(rawKey)
            } else {
                null
            }
            val rawSsid = getSsidMethod?.let {
                runCatching { it.invoke(wifiEntry) as? String }.getOrNull()
            } ?: config?.SSID
            Pair(WifiPasswordPolicy.stripOuterDoubleQuotes(rawSsid), password)
        }
        if (read.isFailure) {
            toast(context, WifiPasswordPolicy.TOAST_READ_FAILED)
            return
        }
        val (ssid, password) = read.getOrThrow()
        val dialogContext = findActivityContext(context) ?: context
        val density = dialogContext.resources.displayMetrics.density
        val padH = (20 * density).toInt()
        val padV = (12 * density).toInt()
        val contentView = TextView(dialogContext).apply {
            text = WifiPasswordPolicy.displayPasswordText(password)
            setTextIsSelectable(true)
            setPadding(padH, padV, padH, padV)
        }
        AlertDialog.Builder(dialogContext)
            .setTitle(WifiPasswordPolicy.dialogTitle(ssid))
            .setView(contentView)
            .setNegativeButton(WifiPasswordPolicy.BUTTON_CLOSE, null)
            .setPositiveButton(WifiPasswordPolicy.BUTTON_COPY) { _, _ ->
                try {
                    copyPassword(dialogContext, password)
                } catch (_: Throwable) {
                    toast(dialogContext, WifiPasswordPolicy.TOAST_NO_PASSWORD)
                }
            }
            .show()
    }

    private fun copyPassword(context: Context, password: String?) {
        if (!WifiPasswordPolicy.isPasswordCopyable(password) || password == null) {
            toast(context, WifiPasswordPolicy.TOAST_NO_PASSWORD)
            return
        }
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        if (clipboard != null) {
            clipboard.setPrimaryClip(
                ClipData.newPlainText(WifiPasswordPolicy.DIALOG_DEFAULT_TITLE, password),
            )
            toast(context, WifiPasswordPolicy.TOAST_COPIED)
        } else {
            toast(context, WifiPasswordPolicy.TOAST_READ_FAILED)
        }
    }

    private fun toast(context: Context, message: String) {
        try {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            // 提示失败不崩宿主。
        }
    }

    private tailrec fun findActivityContext(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivityContext(context.baseContext)
        else -> null
    }
}
