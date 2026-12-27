/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import android.app.Activity
import android.content.pm.PackageInfo
import android.view.View
import android.widget.ImageView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import org.luckypray.dexkit.query.enums.StringMatchType

class SecuritySkipSplashHook : BaseHook() {
    override val key: String = SecurityCenterExtraKeys.SC_SKIP_SPLASH
    override fun useDexKit(): Boolean = true
    private var screenAdClass: Class<*>? = null

    override fun initDexKit(): Boolean {
        screenAdClass = optionalMember<Class<*>>("screen_ad_class") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("ScreenAdUtils", StringMatchType.Equals)
                    addUsingString("content://com.miui.systemAdSolution", StringMatchType.StartsWith)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: ScreenAdUtils class not unique")
        }
        return screenAdClass != null
    }

    override fun init() {
        val clazz = screenAdClass ?: throw IllegalStateException("$tag: ScreenAdUtils missing")
        val boolMethod = clazz.declaredMethods.filter {
            !Modifier.isAbstract(it.modifiers) &&
                it.parameterCount == 2 &&
                it.returnType == Boolean::class.javaPrimitiveType
        }.singleOrNull() ?: throw IllegalStateException("$tag: ScreenAdUtils boolean method not unique")
        val voidMethod = clazz.declaredMethods.filter {
            !Modifier.isAbstract(it.modifiers) &&
                it.parameterCount == 3 &&
                it.returnType == Void.TYPE
        }.singleOrNull() ?: throw IllegalStateException("$tag: ScreenAdUtils void method not unique")
        safeBefore(boolMethod, "sc_skip_splash_bool") { it.setResultValue(true) }
        safeBefore(voidMethod, "sc_skip_splash_void") { param ->
            if (param.args.size >= 3) param.setArg(2, true)
        }
    }
}

class SecurityClickIconOpenHook : BaseHook() {
    override val key: String = SecurityCenterExtraKeys.SC_CLICK_ICON_OPEN
    private val packageNames = WeakHashMap<Any, String>()

    override fun init() {
        val loader = target.classLoader
        val fragmentClass = findClassOrNull(FRAGMENT_CLASS, loader)
            ?: throw ClassNotFoundException(FRAGMENT_CLASS)
        val prefClass = findClassOrNull(PREF_CLASS, loader)
            ?: throw ClassNotFoundException(PREF_CLASS)

        val titleField = fragmentClass.declaredFields.firstOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == prefClass
        }?.apply { isAccessible = true } ?: throw IllegalStateException("$tag: title field not unique")
        val packageInfoField = fragmentClass.declaredFields.firstOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == PackageInfo::class.java
        }?.apply { isAccessible = true } ?: throw IllegalStateException("$tag: PackageInfo field not unique")

        val initView = fragmentClass.methodsNamed("initView") {
            it.parameterCount == 0 && it.returnType == Void.TYPE && !Modifier.isAbstract(it.modifiers)
        }.singleOrNull() ?: throw IllegalStateException("$tag: initView not unique")
        val notifyChanged = prefClass.methodsNamed("notifyChanged") {
            it.parameterCount == 0 && !Modifier.isAbstract(it.modifiers)
        }.firstOrNull()

        val imageViewField = prefClass.declaredFields.firstOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == ImageView::class.java
        }?.apply { isAccessible = true } ?: throw IllegalStateException("$tag: ImageView field not unique")
        val onBind = prefClass.methodsNamed("onBindViewHolder") {
            it.parameterCount == 1 && it.returnType == Void.TYPE && !Modifier.isAbstract(it.modifiers)
        }.singleOrNull() ?: throw IllegalStateException("$tag: onBindViewHolder not unique")

        safeAfter(initView, "sc_click_icon_init_view") { param ->
            val self = param.thisObject ?: return@safeAfter
            val title = titleField.get(self) ?: return@safeAfter
            val info = packageInfoField.get(self) as? PackageInfo ?: return@safeAfter
            packageNames[title] = info.packageName
            runCatching { notifyChanged?.invoke(title) }
        }
        safeAfter(onBind, "sc_click_icon_bind") { param ->
            val self = param.thisObject ?: return@safeAfter
            val pkg = packageNames[self] ?: return@safeAfter
            val imageView = imageViewField.get(self) as? ImageView ?: return@safeAfter
            imageView.setOnClickListener {
                try {
                    val context = imageView.context
                    context.packageManager.getLaunchIntentForPackage(pkg)?.let { context.startActivity(it) }
                } catch (t: Throwable) {
                    HookHelper.log("$tag: launch failed", t)
                }
            }
        }
    }

    private companion object {
        const val FRAGMENT_CLASS = "com.miui.appmanager.fragment.ApplicationsDetailsFragment"
        const val PREF_CLASS = "com.miui.appmanager.widget.AppDetailTitlePreference"
    }
}

class SecurityLinkStartAutoApproveHook : BaseHook() {
    override val key: String = SecurityCenterExtraKeys.SC_LINK_START_AUTO_APPROVE

    override fun init() {
        val clazz = findClassOrNull(CLASS_NAME, target.classLoader)
            ?: throw ClassNotFoundException(CLASS_NAME)
        val onDialogCreated = clazz.methodsNamed("onDialogCreated") {
            it.parameterCount == 1 && it.returnType == Void.TYPE && !Modifier.isAbstract(it.modifiers)
        }.singleOrNull() ?: throw IllegalStateException("$tag: onDialogCreated not unique")
        val onClick = clazz.methodsNamed("onClick", declaredOnly = true) {
            it.parameterCount == 1 &&
                it.returnType == Void.TYPE &&
                it.parameterTypes[0] == View::class.java &&
                !Modifier.isAbstract(it.modifiers)
        }.singleOrNull() ?: throw IllegalStateException("$tag: onClick(View) not unique")

        safeBefore(onDialogCreated, "sc_link_start_approve") { param ->
            val activity = param.thisObject as? Activity ?: return@safeBefore
            onClick.invoke(activity, View(activity).apply { id = 2 })
            param.setResultValue(null)
        }
    }

    private companion object {
        const val CLASS_NAME = "com.miui.wakepath.ui.ConfirmStartActivity"
    }
}

class HomeCommonSimplifyHook : BaseHook() {
    override val key: String = SecurityCenterExtraKeys.SC_HIDE_HOME_COMMON

    override fun init() {
        val adapterClass = findClassOrNull(ADAPTER_CLASS, target.classLoader)
            ?: throw ClassNotFoundException(ADAPTER_CLASS)
        val names = COMMON_CLASSES.filter {
            findClassOrNull(it, target.classLoader) != null
        }
        if (names.isEmpty()) throw ClassNotFoundException("Common card models missing")

        val addAll = adapterClass.declaredMethods.filter {
            !Modifier.isAbstract(it.modifiers) &&
                it.name == "addAll" &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(List::class.java))
        }.singleOrNull()
        val setModelList = adapterClass.declaredMethods.filter {
            !Modifier.isAbstract(it.modifiers) &&
                it.name == "setModelList" &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(ArrayList::class.java))
        }.singleOrNull()
        if (addAll == null && setModelList == null) throw IllegalStateException("$tag: adapter methods missing")

        fun filter(raw: Any?): ArrayList<Any?>? {
            val list = raw as? List<*> ?: return null
            val out = ArrayList<Any?>()
            list.forEach { item ->
                if (item == null || item.javaClass.name !in names) out.add(item)
            }
            return out
        }
        addAll?.let { method ->
            safeBefore(method, "sc_home_common_add_all") { param ->
                filter(param.args.getOrNull(0))?.let { param.setArg(0, it) }
            }
        }
        setModelList?.let { method ->
            safeBefore(method, "sc_home_common_set_list") { param ->
                filter(param.args.getOrNull(0))?.let { param.setArg(0, it) }
            }
        }
    }

    private companion object {
        const val ADAPTER_CLASS = "com.miui.common.card.CardViewRvAdapter"
        val COMMON_CLASSES = setOf(
            "com.miui.common.card.models.CommonlyUsedFunctionCardModel",
            "com.miui.common.card.models.CommonlyUsedFunctionCardModelNew",
            "com.miui.common.card.models.CommonlyUsedFunctionCardTitleModel",
        )
    }
}

class SecurityHideRedDotHook : BaseHook() {
    override val key: String = SecurityCenterExtraKeys.SC_HIDE_HOME_RED_DOT

    override fun init() {
        val clazz = findClassOrNull(CLASS_NAME, target.classLoader)
            ?: throw ClassNotFoundException(CLASS_NAME)
        val methods = listOf(
            "refreshAntiSpam", "refreshAppManager", "refreshCleanMaster", "refreshDeepClean",
            "refreshNetworkAssist", "refreshOptimizemanage", "refreshPowerCenter", "refreshSecurityScan",
        ).flatMap { name ->
            clazz.methodsNamed(name, declaredOnly = true) {
                !Modifier.isAbstract(it.modifiers) &&
                    it.parameterCount >= 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }
        }
        if (methods.isEmpty()) throw IllegalStateException("$tag: refresh methods missing")
        methods.forEach { method ->
            safeBefore(method, "sc_hide_red_dot_${method.name}") { param ->
                param.setArg(0, true)
            }
        }
    }

    private companion object {
        const val CLASS_NAME = "com.miui.common.card.models.FuncGrid6CardModel\$FuncGrid6ViewHolder"
    }
}

class SecurityRemoveReportHook : BaseHook() {
    override val key: String = SecurityCenterExtraKeys.SC_REMOVE_REPORT
    override fun useDexKit(): Boolean = true
    private var reportMethod: Method? = null

    override fun initDexKit(): Boolean {
        reportMethod = optionalMember<Method>("remove_report_method") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("android.intent.action.VIEW", "com.xiaomi.market")
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: report method not unique")
        }
        return reportMethod != null
    }

    override fun init() {
        val method = reportMethod ?: throw IllegalStateException("$tag: report method missing")
        safeBefore(method, "sc_remove_report") { it.setResultValue(false) }
    }
}

class SecurityDisableRiskScanHook : BaseHook() {
    override val key: String = SecurityCenterExtraKeys.SC_DISABLE_RISK_SCAN
    override fun useDexKit(): Boolean = true
    private var riskIntercept: Method? = null
    private var malwareIntercept: Method? = null
    private var trackData: Method? = null

    override fun initDexKit(): Boolean {
        riskIntercept = optionalMember<Method>("risk_intercept") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("addStartupBlockedPackage", StringMatchType.Equals)
                    addUsingString("isSupportRiskAppIntercept", StringMatchType.Contains)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: risk intercept not unique")
        }
        malwareIntercept = optionalMember<Method>("malware_intercept") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("malware_startup_intercept", StringMatchType.Equals)
                    paramCount(1)
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: malware intercept not unique")
        }
        trackData = optionalMember<Method>("track_antivirus") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("miui.intent.action.TRACK_ANTIVURS_DATA")
                    paramTypes("android.content.Context")
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: track antivirus not unique")
        }
        return true
    }

    override fun init() {
        val scanService = findClassOrNull("com.miui.antivirus.service.VirusScanJobService", target.classLoader)
        val scanMethods = scanService?.methodsNamed("onStartJob") {
            it.returnType == Boolean::class.javaPrimitiveType && !Modifier.isAbstract(it.modifiers)
        }.orEmpty()
        val notifyMethods = scanService?.declaredMethods?.filter {
            !Modifier.isAbstract(it.modifiers) &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.size == 6 &&
                it.parameterTypes[0] == List::class.java &&
                it.parameterTypes.drop(1).all { p -> p == Int::class.javaPrimitiveType }
        }.orEmpty()
        val anchors = scanMethods.size + notifyMethods.size +
            listOfNotNull(riskIntercept, malwareIntercept, trackData).size
        if (anchors == 0) throw IllegalStateException("$tag: no risk scan anchor found")

        scanMethods.forEach { method ->
            safeBefore(method, "sc_risk_scan_stop") { it.setResultValue(false) }
        }
        notifyMethods.forEach { method ->
            safeBefore(method, "sc_risk_scan_notify") { it.setResultValue(null) }
        }
        riskIntercept?.let { method ->
            safeBefore(method, "sc_risk_intercept") { it.setResultValue(false) }
        }
        malwareIntercept?.let { method ->
            safeBefore(method, "sc_malware_intercept") { it.setResultValue(false) }
        }
        trackData?.let { method ->
            safeBefore(method, "sc_track_antivirus") { it.setResultValue(null) }
        }
    }
}
