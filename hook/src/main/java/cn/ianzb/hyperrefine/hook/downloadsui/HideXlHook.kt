/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.downloadsui

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 隐藏下载管理页的「迅雷」入口。
 *
 * - 在 `DownloadListDelegate` 的 ActionBar 初始化方法中把传入的 XL `ImageView` 置为 `null`，
 *   并移除已绑定的 XL `TextView`；
 * - 在混淆后的首页 Fragment 的 ActionBar 绑定方法后隐藏对应图标并取消点击。
 *
 * 主要锚点通过 DexKit 定位，缺失时安装失败（fail-closed）。
 *
 * 目标进程：`com.android.providers.downloads.ui`。
 */
class HideXlHook : BaseHook() {

    override val key: String = DownloadsUiKeys.HIDE_XL

    override fun useDexKit(): Boolean = true

    private var fragmentClass: Class<*>? = null
    private var actionBarInitMethod: Method? = null
    private var xlTextViewField: Field? = null
    private var iconField: Field? = null
    private var actionBarMethod: Method? = null

    override fun initDexKit(): Boolean {
        fragmentClass = requiredMember<Class<*>>("hide_xl_fragment_class") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString(FRAGMENT_TAB_INDEX, StringMatchType.Equals)
                    addUsingString(FRAGMENT_ALT_ENTER, StringMatchType.Equals)
                    superClass(FRAGMENT_SUPERCLASS)
                }
            }.singleOrNull() ?: throw ClassNotFoundException("$tag: home fragment class not found")
        }
        actionBarInitMethod = requiredMember<Method>("hide_xl_action_bar_init") { bridge ->
            val delegate = bridge.getClassData(DOWNLOAD_LIST_DELEGATE_CLASS)
                ?: throw ClassNotFoundException(DOWNLOAD_LIST_DELEGATE_CLASS)
            bridge.findMethod {
                searchInClass(listOf(delegate))
                matcher {
                    returnType(Void.TYPE)
                    paramCount(4)
                    paramTypes(
                        "android.app.Activity",
                        "android.view.Window",
                        "miuix.appcompat.app.ActionBar",
                        "android.widget.ImageView",
                    )
                    addUsingString(ACTION_BAR_CONTAINER_MARKER, StringMatchType.Equals)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: action bar init method not found")
        }
        return true
    }

    override fun init() {
        val fragment = checkNotNull(fragmentClass) { "$tag: fragment class not resolved" }
        val actionBarInit = checkNotNull(actionBarInitMethod) { "$tag: action bar init not resolved" }
        val loader = target.classLoader
        val delegate = findClassOrNull(DOWNLOAD_LIST_DELEGATE_CLASS, loader)
            ?: throw ClassNotFoundException(DOWNLOAD_LIST_DELEGATE_CLASS)

        xlTextViewField = findFieldByType(delegate, TextView::class.java).also {
            if (it == null) HookHelper.log("$tag: XL TextView field not found")
        }
        iconField = findFieldByType(fragment, ImageView::class.java).also {
            if (it == null) HookHelper.log("$tag: fragment ImageView field not found")
        }
        actionBarMethod = findActionBarMethod(fragment).also {
            if (it == null) HookHelper.log("$tag: fragment ActionBar method not found")
        }

        HookHelper.intercept(actionBarInit) { chain ->
            val enabled = runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(false)
            if (!enabled) {
                chain.proceed()
            } else {
                val args = chain.args.toTypedArray()
                val changed = args.size > XL_ARG_INDEX
                if (changed) args[XL_ARG_INDEX] = null
                val result = if (changed) chain.proceed(args) else chain.proceed()
                runCatching { removeXlTextView(chain.thisObject) }
                    .onFailure { HookHelper.log("$tag: remove XL view failed", it) }
                result
            }
        }

        actionBarMethod?.let { method ->
            try {
                HookHelper.hookAfter(method) { param ->
                    try {
                        if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                        val owner = param.thisObject ?: return@hookAfter
                        val field = iconField ?: return@hookAfter
                        val icon = field.get(owner) as? ImageView ?: return@hookAfter
                        icon.isClickable = false
                        icon.visibility = View.GONE
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: hide XL icon failed", t)
                    }
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook fragment ActionBar method failed", t)
            }
        }
    }

    private fun removeXlTextView(owner: Any?) {
        if (owner == null) return
        val field = xlTextViewField ?: return
        val view = field.get(owner) as? TextView ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        field.set(owner, null)
    }

    private fun findFieldByType(clazz: Class<*>, type: Class<*>): Field? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val match = current.declaredFields.firstOrNull {
                !Modifier.isStatic(it.modifiers) && !it.isSynthetic && it.type == type
            }
            if (match != null) {
                runCatching { match.isAccessible = true }
                return match
            }
            current = current.superclass
        }
        return null
    }

    private fun findActionBarMethod(clazz: Class<*>): Method? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val match = current.declaredMethods.firstOrNull {
                !Modifier.isStatic(it.modifiers) &&
                    !it.isBridge &&
                    !it.isSynthetic &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0].name == ACTION_BAR_CLASS
            }
            if (match != null) {
                runCatching { match.isAccessible = true }
                return match
            }
            current = current.superclass
        }
        return null
    }

    private companion object {
        const val DOWNLOAD_LIST_DELEGATE_CLASS =
            "com.android.providers.downloads.ui.DownloadListDelegate"
        const val FRAGMENT_SUPERCLASS = "miuix.appcompat.app.Fragment"
        const val FRAGMENT_TAB_INDEX = "tab_index"
        const val FRAGMENT_ALT_ENTER = "Alt+Enter"
        const val ACTION_BAR_CONTAINER_MARKER = "not found ACTION_BAR_MOVABLE_CONTAINER "
        const val ACTION_BAR_CLASS = "miuix.appcompat.app.ActionBar"
        const val XL_ARG_INDEX = 3
    }
}
