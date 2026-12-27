/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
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
package cn.ianzb.hyperrefine.hook.intentresolver

import android.content.pm.ResolveInfo
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * 分享面板目标应用自定义排序。
 *
 * - 增强模式下拦截 AppLocationSortUtil.checkAppInstalled，阻止系统将「问小爱」和「贴背屏」移动到固定位置；
 * - 在 MiuiChooserGridAdapter.UpdateListTask.updateList 返回后按配置规则重排。
 *
 * 钩子常驻挂载，每次列表刷新实时读取模式、绝对位置与规则映射；关闭模式下保持原列表。
 */
class RerankTargetsHook : BaseHook() {

    override val key: String = IntentResolverKeys.RERANK_TARGETS

    override fun init() {
        val loader = target.classLoader
            ?: throw IllegalStateException("$tag: intentresolver classLoader is null")

        val sortUtilClass = findClassOrNull(APP_LOCATION_SORT_UTIL_CLASS, loader)
            ?: throw IllegalStateException("$tag: $APP_LOCATION_SORT_UTIL_CLASS not found")
        val checkAppInstalledMethods = sortUtilClass.methodsNamed(CHECK_APP_INSTALLED_METHOD) { method ->
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !method.isBridge &&
                !method.isSynthetic &&
                method.returnType == Boolean::class.javaPrimitiveType
        }
        check(checkAppInstalledMethods.isNotEmpty()) {
            "$tag: unexpected $CHECK_APP_INSTALLED_METHOD signature"
        }

        val updateListTaskClass = findClassOrNull(UPDATE_LIST_TASK_CLASS, loader)
            ?: throw IllegalStateException("$tag: $UPDATE_LIST_TASK_CLASS not found")
        val updateListMethods = updateListTaskClass.methodsNamed(UPDATE_LIST_METHOD) { method ->
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !method.isBridge &&
                !method.isSynthetic &&
                List::class.java.isAssignableFrom(method.returnType)
        }
        check(updateListMethods.isNotEmpty()) {
            "$tag: unexpected $UPDATE_LIST_METHOD signature"
        }

        val displayResolveInfoClass = findClassOrNull(DISPLAY_RESOLVE_INFO_CLASS, loader)
            ?: throw IllegalStateException("$tag: $DISPLAY_RESOLVE_INFO_CLASS not found")
        val resolveInfoField = displayResolveInfoClass.fieldOrNull(RESOLVE_INFO_FIELD)
            ?: throw IllegalStateException("$tag: $DISPLAY_RESOLVE_INFO_CLASS.$RESOLVE_INFO_FIELD not found")
        check(
            resolveInfoField.type == ResolveInfo::class.java &&
                !Modifier.isStatic(resolveInfoField.modifiers)
        ) {
            "$tag: unexpected $RESOLVE_INFO_FIELD field signature"
        }

        checkAppInstalledMethods.forEach { method ->
            safeBefore(method, "$tag.$CHECK_APP_INSTALLED_METHOD") { param ->
                if (RerankTargetsPolicy.shouldBlockRelocation(currentMode())) {
                    param.setResultValue(false)
                }
            }
        }

        updateListMethods.forEach { method ->
            safeAfter(method, "$tag.$UPDATE_LIST_METHOD") { param ->
                val mode = currentMode()
                if (!RerankTargetsPolicy.isActive(mode)) return@safeAfter
                val original = param.result as? List<*> ?: return@safeAfter
                val rules = ShareTargetRuleCodec.parseMap(
                    HookPrefs.getString(IntentResolverKeys.RERANK_MAP, "") ?: "",
                )
                val items: List<Any?> = original
                val transformed = RerankTargetsPolicy.transform(
                    items = items,
                    mode = mode,
                    strict = HookPrefs.getBoolean(IntentResolverKeys.RERANK_STRICT, false),
                    rules = rules,
                    packageOf = { item -> packageOf(item, displayResolveInfoClass, resolveInfoField) },
                ) ?: return@safeAfter
                param.result = ArrayList(transformed)
            }
        }
    }

    private fun currentMode(): String =
        HookPrefs.getString(
            IntentResolverKeys.RERANK_TARGETS,
            IntentResolverKeys.RERANK_DISABLED,
        ) ?: IntentResolverKeys.RERANK_DISABLED

    private fun packageOf(item: Any, displayClass: Class<*>, resolveInfoField: Field): String? {
        if (!displayClass.isInstance(item)) return null
        val resolveInfo = try {
            resolveInfoField.get(item) as? ResolveInfo
        } catch (_: Throwable) {
            null
        } ?: return null
        val activityPackage = try {
            resolveInfo.activityInfo?.packageName
        } catch (_: Throwable) {
            null
        }
        if (!activityPackage.isNullOrEmpty()) return activityPackage
        return try {
            resolveInfo.resolvePackageName?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val APP_LOCATION_SORT_UTIL_CLASS =
            "com.android.intentresolver.core.AppLocationSortUtil"
        private const val UPDATE_LIST_TASK_CLASS =
            "com.android.intentresolver.adapter.MiuiChooserGridAdapter\$UpdateListTask"
        private const val DISPLAY_RESOLVE_INFO_CLASS =
            "com.android.intentresolver.chooser.DisplayResolveInfo"
        private const val CHECK_APP_INSTALLED_METHOD = "checkAppInstalled"
        private const val UPDATE_LIST_METHOD = "updateList"
        private const val RESOLVE_INFO_FIELD = "mResolveInfo"
    }
}
