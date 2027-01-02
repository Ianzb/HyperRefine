/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: strict per-host classification for the four verified HyperOS 4 hosts,
 * shared view predicates and fail-closed unknown-host handling.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.View
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class CapsuleLocation { HOME, KEYGUARD, QS, QS_FAKE }

/** 状态栏胶囊的宿主位置与视图识别。 */
object CapsuleBarSlots {

    /** 已验证的四类原生宿主；未命中的宿主一律安全跳过。 */
    const val HOST_HOME = "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView"
    const val HOST_KEYGUARD = "com.android.systemui.statusbar.phone.MiuiKeyguardStatusBarView"
    const val HOST_QS = "com.android.systemui.controlcenter.phone.widget.ControlCenterStatusBarIcon"
    const val HOST_QS_FAKE = "com.android.systemui.controlcenter.phone.widget.ControlCenterFakeStatusIcons"

    val HOST_CLASSES: List<String> = listOf(HOST_HOME, HOST_KEYGUARD, HOST_QS, HOST_QS_FAKE)

    private const val CAPSULE_TAG_PREFIX = "hyperrefine_capsule_"

    private val idNames = ConcurrentHashMap<Int, String>()

    /** 控制中心过渡用的 fake 状态栏图标宿主；class 名判定用于诊断与测试。 */
    fun isFakeControlCenterClassName(className: String?): Boolean =
        className?.lowercase(Locale.US)?.contains("controlcenterfakestatusicons") == true

    /** `StatusBarLocation.QS_FAKE` 等 fake 图标管理器位置。 */
    fun isFakeManagerLocation(locationName: String?): Boolean =
        locationName?.uppercase(Locale.US)?.contains("FAKE") == true

    /** 严格的宿主类名映射；未验证的类名返回 null，调用方必须跳过。 */
    fun locationOfHostClass(className: String?): CapsuleLocation? = when (className) {
        HOST_HOME -> CapsuleLocation.HOME
        HOST_KEYGUARD -> CapsuleLocation.KEYGUARD
        HOST_QS -> CapsuleLocation.QS
        HOST_QS_FAKE -> CapsuleLocation.QS_FAKE
        else -> null
    }

    /** 沿 superclass 链识别具体实例的宿主位置（Miui 类可能是基础类的子类）。 */
    fun locationOfHost(view: View?): CapsuleLocation? {
        var current: Class<*>? = view?.javaClass
        while (current != null) {
            locationOfHostClass(current.name)?.let { return it }
            current = current.superclass
        }
        return null
    }

    /**
     * `StatusBarLocation` 枚举名 → 胶囊宿主位置；仅接受已验证的精确名称。
     * `SHADE_CARRIER_GROUP`、null 与未来新增位置都返回 null。
     */
    fun locationOfManager(locationName: String?): CapsuleLocation? {
        val name = locationName
            ?.trim()
            ?.substringAfterLast('.')
            ?.uppercase(Locale.US)
            ?: return null
        return when (name) {
            "HOME" -> CapsuleLocation.HOME
            "KEYGUARD" -> CapsuleLocation.KEYGUARD
            "QS" -> CapsuleLocation.QS
            "QS_FAKE" -> CapsuleLocation.QS_FAKE
            else -> null
        }
    }

    /** 沿祖先链找到已验证的胶囊宿主；未知宿主返回 null。 */
    fun locationOfView(view: View?): CapsuleLocation? {
        var current: Any? = view
        var depth = 0
        while (current is View && depth < 24) {
            locationOfHost(current)?.let { return it }
            current = current.parent
            depth++
        }
        return null
    }

    fun isCapsuleView(view: View?): Boolean =
        view?.tag is String && (view.tag as String).startsWith(CAPSULE_TAG_PREFIX)

    fun capsuleTag(location: CapsuleLocation): String =
        CAPSULE_TAG_PREFIX + location.name.lowercase(Locale.US)

    /** 控制中心插件顶栏的独立胶囊标签。 */
    fun pluginHeaderTag(): String = CAPSULE_TAG_PREFIX + "plugin_header"

    fun isPluginHeaderCapsule(view: View?): Boolean = view?.tag == pluginHeaderTag()

    fun isMiuiBatteryView(view: View?): Boolean =
        hasClassInHierarchy(view, "com.android.systemui.statusbar.views.MiuiBatteryMeterView")

    fun isStatusIconContainer(view: View?): Boolean =
        hasClassInHierarchy(view, "com.android.systemui.statusbar.views.MiuiStatusIconContainer")

    fun isStatusBatteryContainer(view: View?): Boolean =
        hasClassInHierarchy(view, "com.android.systemui.statusbar.views.MiuiStatusBatteryContainer")

    private fun hasClassInHierarchy(view: View?, target: String): Boolean {
        var current: Class<*>? = view?.javaClass
        while (current != null) {
            if (current.name == target) return true
            current = current.superclass
        }
        return false
    }

    fun resourceEntryName(view: View, id: Int): String? {
        val cached = idNames[id]
        if (cached != null) return cached.ifEmpty { null }
        val name = runCatching { view.resources.getResourceEntryName(id) }.getOrNull().orEmpty()
        idNames[id] = name
        return name.ifEmpty { null }
    }
}
