/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.packageinstaller

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.view.Menu
import android.view.View
import android.widget.CheckBox
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

class PackageInstallerRemoveElementHook : BaseHook() {

    override val key: String get() = PackageInstallerAdditionalKeys.REMOVE_ELEMENT

    override fun useDexKit(): Boolean = true

    private var menuMethod: Method? = null
    private var guidanceClass: Class<*>? = null
    private var showPopupMethod: Method? = null
    private var cancelClickMethod: Method? = null
    private var enhanceDialogMethod: Method? = null

    private val callbackFailureLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        menuMethod = optionalMember<Method>("remove_element_menu") { bridge ->
            val classData = bridge.findClass {
                matcher {
                    addUsingString("FullSafeStrategyType", StringMatchType.Contains)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: menu class not found")
            bridge.findMethod {
                matcher {
                    declaredClass(classData.name, StringMatchType.Equals)
                    name("onCreateOptionsMenu", StringMatchType.Equals)
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: onCreateOptionsMenu not found")
        }
        guidanceClass = optionalMember<Class<*>>("remove_element_guide_class") { bridge ->
            bridge.findClass {
                matcher {
                    usingEqStrings(
                        IPAGE_CAST_STRING,
                        SAFE_MODE_GUIDANCE_POPUP,
                        SAFE_MODE_GUIDANCE_OPEN,
                        SAFE_MODE_GUIDANCE_CANCEL,
                    )
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: safe mode guidance class not found")
        }
        showPopupMethod = optionalMember<Method>("remove_element_show_popup") { bridge ->
            val guide = guidanceClass
                ?: throw IllegalStateException("$tag: safe mode guidance class unavailable")
            bridge.findMethod {
                matcher {
                    declaredClass(guide.name, StringMatchType.Equals)
                    usingEqStrings(
                        IPAGE_CAST_STRING,
                        SAFE_MODE_GUIDANCE_POPUP,
                        SAFE_MODE_GUIDANCE_OPEN,
                        SAFE_MODE_GUIDANCE_CANCEL,
                    )
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: show popup method not found")
        }
        cancelClickMethod = optionalMember<Method>("remove_element_cancel_click") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("pure_mode_guide_dialog_day_finish", StringMatchType.Equals)
                    addUsingString("is_remember", StringMatchType.Equals)
                    addUsingString(SAFE_MODE_GUIDANCE_CANCEL, StringMatchType.Equals)
                    modifiers(Modifier.STATIC)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: cancel click method not found")
        }
        enhanceDialogMethod = optionalMember<Method>("remove_element_enhance_dialog") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("enhance_dialog_already_pop_sum", StringMatchType.Equals)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: show enhance dialog method not found")
        }
        return true
    }

    override fun init() {
        val loader = target.classLoader
        var mounted = 0
        runCatching { installMenuHook() }
            .onSuccess { if (it) mounted++ }
            .onFailure { HookHelper.log("$tag: menu hook failed", it) }
        runCatching { installSafeModeTipHook(loader) }
            .onSuccess { if (it) mounted++ }
            .onFailure { HookHelper.log("$tag: safe mode tip hook failed", it) }
        runCatching { installSafeModeGuidanceHook() }
            .onSuccess { if (it) mounted++ }
            .onFailure { HookHelper.log("$tag: safe mode guidance hook failed", it) }
        runCatching { installEnhanceDialogHook() }
            .onSuccess { if (it) mounted++ }
            .onFailure { HookHelper.log("$tag: enhance dialog hook failed", it) }
        if (mounted == 0) {
            throw IllegalStateException("$tag: no remove element anchor mounted")
        }
    }

    private fun installMenuHook(): Boolean {
        val method = menuMethod ?: return false
        check(
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterCount == 1
        ) { "$tag: unexpected onCreateOptionsMenu signature" }
        method.isAccessible = true
        HookHelper.hookAfter(method) { param ->
            try {
                val menu = param.args.getOrNull(0) as? Menu ?: return@hookAfter
                val context = param.thisObject as? Context ?: return@hookAfter
                val feedbackId = context.resources.getIdentifier(
                    FEEDBACK_RESOURCE,
                    "id",
                    PackageInstallerAdditionalKeys.TARGET_PACKAGE,
                )
                if (feedbackId != 0) {
                    menu.findItem(feedbackId)?.setVisible(false)
                } else {
                    logCallbackFailure("feedback menu id not found")
                }
            } catch (t: Throwable) {
                logCallbackFailure("hide feedback menu failed", t)
            }
        }
        return true
    }

    private fun installSafeModeTipHook(loader: ClassLoader?): Boolean {
        val viewObjectClass = findClassOrNull(SAFE_MODE_TIP_VIEW_OBJECT, loader) ?: return false
        val viewHolderClass = findClassOrNull(SAFE_MODE_TIP_VIEW_HOLDER, loader) ?: return false
        val getContentView = viewHolderClass.methodOrNull("getClContentView")
            ?: throw NoSuchMethodException("$tag: getClContentView not found")
        check(
            !Modifier.isStatic(getContentView.modifiers) &&
                !Modifier.isAbstract(getContentView.modifiers) &&
                !Modifier.isNative(getContentView.modifiers) &&
                getContentView.parameterCount == 0 &&
                View::class.java.isAssignableFrom(getContentView.returnType)
        ) { "$tag: unexpected getClContentView signature" }
        getContentView.isAccessible = true
        val bindMethods = PackageInstallerAdditionalReflection.hierarchyMethods(viewObjectClass).filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                Modifier.isPublic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                !method.isBridge &&
                !method.isSynthetic &&
                method.parameterCount == 1 &&
                method.parameterTypes[0] == viewHolderClass &&
                method.returnType == Void.TYPE
        }
        check(bindMethods.isNotEmpty()) { "$tag: safe mode tip bind method not found" }
        bindMethods.forEach { method ->
            method.isAccessible = true
            HookHelper.hookAfter(method) { param ->
                try {
                    val viewHolder = param.args.getOrNull(0) ?: return@hookAfter
                    val contentView = getContentView.invoke(viewHolder) as? View ?: return@hookAfter
                    if (contentView.visibility != View.GONE) {
                        contentView.visibility = View.GONE
                    }
                } catch (t: Throwable) {
                    logCallbackFailure("hide safe mode tip failed", t)
                }
            }
        }
        return true
    }

    private fun installSafeModeGuidanceHook(): Boolean {
        val guide = guidanceClass ?: return false
        val showPopup = showPopupMethod ?: return false
        check(
            !Modifier.isStatic(showPopup.modifiers) &&
                !Modifier.isAbstract(showPopup.modifiers) &&
                !Modifier.isNative(showPopup.modifiers) &&
                showPopup.parameterCount == 0 &&
                showPopup.returnType == Void.TYPE
        ) { "$tag: unexpected show popup signature" }
        showPopup.isAccessible = true
        val fields = PackageInstallerAdditionalReflection.hierarchyFields(guide)
            .filter { !Modifier.isStatic(it.modifiers) }
        val contextField = fields.firstOrNull { it.type == Context::class.java }
            ?: throw IllegalStateException("$tag: safe mode guidance context field not found")
        val dialogField = fields.firstOrNull { Dialog::class.java.isAssignableFrom(it.type) }
            ?: throw IllegalStateException("$tag: safe mode guidance dialog field not found")
        contextField.isAccessible = true
        dialogField.isAccessible = true
        val cancelMethod = cancelClickMethod?.takeIf { method ->
            method.isAccessible = true
            val valid = Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterCount == 4 &&
                method.parameterTypes[0] == guide &&
                method.parameterTypes[1] == CheckBox::class.java &&
                method.parameterTypes[2] == DialogInterface::class.java &&
                method.parameterTypes[3] == Int::class.javaPrimitiveType
            if (!valid) {
                HookHelper.log("$tag: unexpected cancel click signature")
            }
            valid
        }
        HookHelper.hookBefore(showPopup) { param ->
            try {
                val self = param.thisObject ?: return@hookBefore
                val dialog = dialogField.get(self) as? Dialog ?: return@hookBefore
                val context = contextField.get(self) as? Context ?: return@hookBefore
                if (cancelMethod == null) {
                    dialog.dismiss()
                } else {
                    val checkBox = CheckBox(context)
                    checkBox.isChecked = true
                    cancelMethod.invoke(null, self, checkBox, dialog, -2)
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                logCallbackFailure("hide safe mode guidance popup failed", t)
            }
        }
        return true
    }

    private fun installEnhanceDialogHook(): Boolean {
        val method = enhanceDialogMethod ?: return false
        check(
            !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                method.returnType == Void.TYPE
        ) { "$tag: unexpected show enhance dialog signature" }
        method.isAccessible = true
        HookHelper.hookBefore(method) { param ->
            param.setResultValue(null)
        }
        return true
    }

    private fun logCallbackFailure(message: String, throwable: Throwable? = null) {
        if (!callbackFailureLogged.compareAndSet(false, true)) return
        if (throwable == null) {
            HookHelper.log("$tag: $message")
        } else {
            HookHelper.log("$tag: $message", throwable)
        }
    }

    private companion object {
        const val IPAGE_CAST_STRING =
            "null cannot be cast to non-null type com.miui.packageInstaller.analytics.IPage"
        const val SAFE_MODE_GUIDANCE_POPUP = "safe_mode_guidance_popup"
        const val SAFE_MODE_GUIDANCE_OPEN = "safe_mode_guidance_popup_open_btn"
        const val SAFE_MODE_GUIDANCE_CANCEL = "safe_mode_guidance_popup_cancel_btn"
        const val FEEDBACK_RESOURCE = "feedback"
        const val SAFE_MODE_TIP_VIEW_OBJECT =
            "com.miui.packageInstaller.ui.listcomponets.SafeModeTipViewObject"
        const val SAFE_MODE_TIP_VIEW_HOLDER =
            "com.miui.packageInstaller.ui.listcomponets.SafeModeTipViewObject\$ViewHolder"
    }
}
