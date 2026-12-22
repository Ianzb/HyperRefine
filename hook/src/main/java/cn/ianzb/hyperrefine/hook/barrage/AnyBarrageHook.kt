package cn.ianzb.hyperrefine.hook.barrage

import android.app.Notification
import android.service.notification.StatusBarNotification
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

class AnyBarrageHook : BaseHook() {

    override val key: String = BarrageKeys.ALLOW_ALL_APPS

    override fun init() {
        val service = Reflect.findClass("com.xiaomi.barrage.service.NotificationMonitorService", target.classLoader)
        val filterNotification = Reflect.findMethod(service, "filterNotification", StatusBarNotification::class.java)
        check(
            !Modifier.isStatic(filterNotification.modifiers) &&
                filterNotification.returnType == Boolean::class.javaPrimitiveType
        ) {
            "$tag: unexpected filterNotification signature"
        }
        val packageListField = Reflect.findField(service, "mBarragePackageList")
        check(List::class.java.isAssignableFrom(packageListField.type)) {
            "$tag: unexpected mBarragePackageList field"
        }
        val cache = NotificationCache()

        HookHelper.hookBefore(filterNotification) { param ->
            val notification = param.args.getOrNull(0) as? StatusBarNotification ?: return@hookBefore
            val serviceObject = param.thisObject ?: return@hookBefore
            val packageName = notification.packageName ?: return@hookBefore
            val added = runCatching {
                @Suppress("UNCHECKED_CAST")
                val list = packageListField.get(
                    if (Modifier.isStatic(packageListField.modifiers)) null else serviceObject
                ) as? MutableList<String> ?: error("mBarragePackageList is not a mutable list")
                synchronized(list) {
                    if (!list.contains(packageName)) list.add(packageName)
                }
                true
            }.onFailure { error ->
                HookHelper.log("$tag: add barrage package failed", error)
            }.getOrDefault(false)
            if (!added) return@hookBefore

            val shouldFilter = runCatching {
                val extras = notification.notification.extras
                val key = "${extras.getCharSequence("android.title")}: ${extras.getCharSequence("android.text")}"
                val isGroupSummary =
                    notification.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
                !notification.isClearable || isGroupSummary || !cache.check(key)
            }.onFailure { error ->
                HookHelper.log("$tag: evaluate notification failed", error)
            }.getOrDefault(false)
            if (shouldFilter) param.setResultValue(true)
        }
    }

    private class NotificationCache {
        private val keys = LinkedHashSet<String>()

        @Synchronized
        fun check(value: String): Boolean {
            val added = keys.add(value)
            if (keys.size > MAX_SIZE) {
                keys.remove(keys.first())
            }
            return added
        }

        private companion object {
            const val MAX_SIZE = 100
        }
    }
}
