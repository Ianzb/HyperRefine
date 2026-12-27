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
package cn.ianzb.hyperrefine.hook.systemui.notification

import android.service.notification.StatusBarNotification
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 置顶应用通知排序：在官方通知排序比较器之后按置顶规则覆盖结果，
 * 标签、警告、焦点与原生顺序均按既有优先级保留。
 *
 * 规则映射由偏好监听刷新为不可变快照；未开启或规则为空时直接沿用原比较结果。
 */
class PinAppNotificationsHook : BaseHook() {
    override val key: String = NotificationExtraKeys.PINNED_APPS_ENABLED

    @Volatile
    private var rules: Map<String, Int> = emptyMap()

    private class Extractor(
        val pipelineEntryClass: Class<*>,
        val listEntryClass: Class<*>,
        val notificationEntryClass: Class<*>,
        val expandedClass: Class<*>,
        val asListEntry: Method,
        val getRepresentativeEntry: Method,
        val mSbn: Field,
        val mIsFocusNotification: Field,
        val mIsSystemApp: Field,
    ) {
        fun sbnOf(arg: Any?): StatusBarNotification? {
            if (arg == null || !pipelineEntryClass.isInstance(arg)) return null
            val listEntry = asListEntry.invoke(arg) ?: return null
            if (!listEntryClass.isInstance(listEntry)) return null
            val representative = getRepresentativeEntry.invoke(listEntry) ?: return null
            if (!notificationEntryClass.isInstance(representative)) return null
            val sbnObj = mSbn.get(representative) ?: return null
            if (!expandedClass.isInstance(sbnObj)) return null
            return sbnObj as? StatusBarNotification
        }

        fun infoOf(sbn: StatusBarNotification?, priority: Int): PinEntryInfo {
            if (sbn == null) return PinEntryInfo(pinnedPriority = priority)
            val extras = sbn.notification?.extras
            return PinEntryInfo(
                isShowAtTail = extras?.getBoolean(EXTRA_SHOW_AT_TAIL, false) == true,
                isSystemWarning = mIsSystemApp.getBoolean(sbn) &&
                    extras?.getBoolean(EXTRA_SYSTEM_WARNINGS, false) == true,
                isFocus = mIsFocusNotification.getBoolean(sbn),
                pinnedPriority = priority,
            )
        }
    }

    override fun init() {
        val loader = target.classLoader
        val comparatorClass = findClassOrNull(COMPARATOR_CLASS, loader)
            ?: throw IllegalStateException("$tag: miuiRankingComparator not found")
        val compareMethods = comparatorClass.methodsNamed("compare") { method ->
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                !method.isBridge &&
                !method.isSynthetic &&
                method.parameterTypes.size == 2 &&
                method.returnType == Int::class.javaPrimitiveType
        }
        check(compareMethods.isNotEmpty()) { "$tag: miuiRankingComparator.compare not found" }

        val extractor = resolveExtractor(loader)
        rules = loadRules()
        HookPrefs.registerForKeys(
            setOf(
                NotificationExtraKeys.PINNED_APPS_ENABLED,
                NotificationExtraKeys.PINNED_APPS_RULES,
            ),
        ) {
            try {
                rules = loadRules()
            } catch (t: Throwable) {
                HookHelper.log("$tag: rule snapshot update failed", t)
            }
        }

        compareMethods.forEach { method ->
            safeAfter(method, label = "pinAppCompare") { param ->
                val currentRules = rules
                if (currentRules.isEmpty()) return@safeAfter
                val original = param.result as? Int ?: return@safeAfter
                val first: PinEntryInfo
                val second: PinEntryInfo
                try {
                    val sbnA = extractor.sbnOf(param.args.getOrNull(0))
                    val sbnB = extractor.sbnOf(param.args.getOrNull(1))
                    val priorityA = sbnA?.let { currentRules[it.packageName] } ?: Int.MAX_VALUE
                    val priorityB = sbnB?.let { currentRules[it.packageName] } ?: Int.MAX_VALUE
                    // 两侧都不在置顶规则内时结果与原比较器一致，跳过后续读取与对象分配。
                    if (priorityA == Int.MAX_VALUE && priorityB == Int.MAX_VALUE) return@safeAfter
                    first = extractor.infoOf(sbnA, priorityA)
                    second = extractor.infoOf(sbnB, priorityB)
                } catch (_: Throwable) {
                    return@safeAfter
                }
                val result = PinNotificationPolicy.compare(first, second, original)
                if (result != original) {
                    param.setResultValue(result)
                }
            }
        }
    }

    private fun loadRules(): Map<String, Int> {
        if (!HookPrefs.getBoolean(NotificationExtraKeys.PINNED_APPS_ENABLED, false)) {
            return emptyMap()
        }
        val raw = HookPrefs.getString(NotificationExtraKeys.PINNED_APPS_RULES, "") ?: ""
        if (raw.isEmpty()) return emptyMap()
        return PinnedNotificationRuleCodec.parseMap(raw)
    }

    private fun resolveExtractor(loader: ClassLoader?): Extractor {
        val pipelineClass = findClassOrNull(PIPELINE_ENTRY_CLASS, loader)
            ?: throw IllegalStateException("$tag: PipelineEntry not found")
        val listEntryClass = findClassOrNull(LIST_ENTRY_CLASS, loader)
            ?: throw IllegalStateException("$tag: ListEntry not found")
        val notificationEntryClass = findClassOrNull(NOTIFICATION_ENTRY_CLASS, loader)
            ?: throw IllegalStateException("$tag: NotificationEntry not found")
        val expandedClass = findClassOrNull(EXPANDED_NOTIFICATION_CLASS, loader)
            ?: throw IllegalStateException("$tag: ExpandedNotification not found")

        val asListEntry = pipelineClass.methodOrNull("asListEntry")
            ?: throw IllegalStateException("$tag: PipelineEntry.asListEntry not found")
        check(isCompatibleNoArgMethod(asListEntry, listEntryClass)) {
            "$tag: PipelineEntry.asListEntry signature mismatch"
        }
        val getRepresentativeEntry = listEntryClass.methodOrNull("getRepresentativeEntry")
            ?: throw IllegalStateException("$tag: ListEntry.getRepresentativeEntry not found")
        check(isCompatibleNoArgMethod(getRepresentativeEntry, notificationEntryClass)) {
            "$tag: ListEntry.getRepresentativeEntry signature mismatch"
        }
        val mSbn = notificationEntryClass.fieldOrNull("mSbn")
            ?: throw IllegalStateException("$tag: NotificationEntry.mSbn not found")
        check(
            !Modifier.isStatic(mSbn.modifiers) &&
                (StatusBarNotification::class.java.isAssignableFrom(mSbn.type) ||
                    expandedClass.isAssignableFrom(mSbn.type))
        ) { "$tag: NotificationEntry.mSbn field mismatch" }
        val mIsFocusNotification = expandedClass.fieldOrNull("mIsFocusNotification")
            ?: throw IllegalStateException("$tag: ExpandedNotification.mIsFocusNotification not found")
        check(
            !Modifier.isStatic(mIsFocusNotification.modifiers) &&
                mIsFocusNotification.type == Boolean::class.javaPrimitiveType
        ) { "$tag: ExpandedNotification.mIsFocusNotification field mismatch" }
        val mIsSystemApp = expandedClass.fieldOrNull("mIsSystemApp")
            ?: throw IllegalStateException("$tag: ExpandedNotification.mIsSystemApp not found")
        check(
            !Modifier.isStatic(mIsSystemApp.modifiers) &&
                mIsSystemApp.type == Boolean::class.javaPrimitiveType
        ) { "$tag: ExpandedNotification.mIsSystemApp field mismatch" }

        return Extractor(
            pipelineEntryClass = pipelineClass,
            listEntryClass = listEntryClass,
            notificationEntryClass = notificationEntryClass,
            expandedClass = expandedClass,
            asListEntry = asListEntry,
            getRepresentativeEntry = getRepresentativeEntry,
            mSbn = mSbn,
            mIsFocusNotification = mIsFocusNotification,
            mIsSystemApp = mIsSystemApp,
        )
    }

    private fun isCompatibleNoArgMethod(method: Method, returnClass: Class<*>): Boolean {
        if (Modifier.isStatic(method.modifiers)) return false
        if (method.parameterTypes.isNotEmpty()) return false
        if (method.returnType == Void.TYPE) return false
        return returnClass.isAssignableFrom(method.returnType) ||
            method.returnType.isAssignableFrom(returnClass)
    }

    private companion object {
        const val COMPARATOR_CLASS =
            "com.android.systemui.statusbar.notification.collection.legacy.NotificationRankingManagerInjectorImplKt\$miuiRankingComparator\$1"
        const val PIPELINE_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.PipelineEntry"
        const val LIST_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.ListEntry"
        const val NOTIFICATION_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.NotificationEntry"
        const val EXPANDED_NOTIFICATION_CLASS =
            "com.android.systemui.statusbar.notification.ExpandedNotification"
        const val EXTRA_SHOW_AT_TAIL = "miui.showAtTail"
        const val EXTRA_SYSTEM_WARNINGS = "miui.systemWarnings"
    }
}
