/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 更多电池信息：保留被设备分支移除的官方循环/日期行，并补充容量、电压、电流等参数行。
 *
 * 与 [BatteryHealthHook] 解耦：不修改 `reference_battery_health` 文本，避免两个子开关同时开启时互相覆盖。
 * 所有 sysfs、Binder 属性与官方 getter 读取均放到后台线程，主线程只做 `findPreference` 与文本/可见性写入。
 */
class BatteryMoreInfoHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BATTERY_MORE_INFO

    override fun useDexKit(): Boolean = true

    private var manufacturingDateMethod: Method? = null
    private var firstUsageDateMethod: Method? = null
    private var fullCapacityMethod: Method? = null
    private var designCapacityMethod: Method? = null
    private var voltageMethod: Method? = null

    private val refreshInFlight = AtomicBoolean(false)
    private val errorLogged = AtomicBoolean(false)
    @Volatile
    private var lastComputeAt: Long = 0L

    @Volatile
    private var lastValues: Map<String, String?> = emptyMap()

    private var mainHandler: Handler? = null
    private var fragmentRef: WeakReference<Any>? = null
    private var categoryRef: WeakReference<Any>? = null

    private lateinit var preferenceClass: Class<*>
    private lateinit var categoryClass: Class<*>
    private lateinit var textPrefClass: Class<*>
    private lateinit var textPrefConstructor: Constructor<*>
    private lateinit var setKeyMethod: Method
    private lateinit var setTitleMethod: Method
    private lateinit var setOrderMethod: Method
    private lateinit var setSummaryMethod: Method
    private lateinit var setTextMethod: Method
    private lateinit var setVisibleMethod: Method
    private lateinit var getKeyMethod: Method
    private lateinit var getContextMethod: Method
    private lateinit var addPreferenceMethod: Method
    private lateinit var findInGroupMethod: Method
    private lateinit var findOnFragmentMethod: Method

    override fun initDexKit(): Boolean {
        manufacturingDateMethod = resolveStaticZeroArgStringGetter(
            "mfg_date",
            "manufacturing_date",
        )
        firstUsageDateMethod = resolveStaticZeroArgStringGetter(
            "first_use_date",
            "first_usage_date",
        )
        fullCapacityMethod = resolveStaticIntGetter(
            "charge_full",
            "getBatteryChargeFull",
            "getFCC: ",
        )
        designCapacityMethod = resolveStaticIntGetter(
            "charge_full_design",
            "/sys/class/power_supply/battery/charge_full_design",
            "getFullCapacity:",
        )
        voltageMethod = resolveStaticIntGetter(
            "battery_voltage",
            "getBatteryVbat",
            "getVoltaNow: ",
        )
        return true
    }

    private fun resolveStaticZeroArgStringGetter(memberKey: String, eqString: String): Method? =
        optionalMemberList<Method>(memberKey) { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings(eqString)
                    returnType(String::class.java)
                    paramCount(0)
                }
            }
        }.filter {
            Modifier.isStatic(it.modifiers) &&
                it.returnType == String::class.java &&
                it.parameterTypes.isEmpty()
        }.singleOrNull()?.apply { isAccessible = true }

    private fun resolveStaticIntGetter(memberKey: String, s1: String, s2: String): Method? =
        optionalMemberList<Method>(memberKey) { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings(s1, s2)
                    returnType(Int::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.filter {
            Modifier.isStatic(it.modifiers) &&
                it.returnType == Int::class.javaPrimitiveType &&
                it.parameterTypes.isEmpty()
        }.singleOrNull()?.apply { isAccessible = true }

    override fun init() {
        val loader = target.classLoader
        val fragmentClass = Class.forName(CHARGE_FRAGMENT_CLASS, false, loader)
        val handlerClass = Class.forName(CHARGE_HANDLER_CLASS, false, loader)

        val onCreatePrefs = fragmentClass.getDeclaredMethod(
            "onCreatePreferences",
            Bundle::class.java,
            String::class.java,
        )
        check(onCreatePrefs.returnType == Void.TYPE && !Modifier.isAbstract(onCreatePrefs.modifiers))

        preferenceClass = Class.forName("androidx.preference.Preference", false, loader)
        categoryClass = Class.forName("androidx.preference.PreferenceCategory", false, loader)
        groupClass = Class.forName("androidx.preference.PreferenceGroup", false, loader)
        textPrefClass = Class.forName("miuix.preference.TextPreference", false, loader)
        check(
            preferenceClass.isAssignableFrom(categoryClass) &&
                preferenceClass.isAssignableFrom(textPrefClass),
        )

        val onPreferenceClick = fragmentClass.getDeclaredMethod(
            "onPreferenceClick",
            preferenceClass,
        )
        check(
            onPreferenceClick.returnType == Boolean::class.javaPrimitiveType &&
                !Modifier.isAbstract(onPreferenceClick.modifiers),
        )

        val handleMessage = runCatching {
            handlerClass.getDeclaredMethod("handleMessage", Message::class.java)
        }.getOrNull()?.takeIf {
            it.returnType == Void.TYPE && !Modifier.isAbstract(it.modifiers)
        }

        val removePreference = groupClass.methodOrNull("removePreference", preferenceClass)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: removePreference missing")

        textPrefConstructor = textPrefClass.getConstructor(Context::class.java)
        setKeyMethod = requireVoid(preferenceClass, "setKey", String::class.java)
        setTitleMethod = requireVoid(preferenceClass, "setTitle", CharSequence::class.java)
        setOrderMethod = requireVoid(
            preferenceClass,
            "setOrder",
            Int::class.javaPrimitiveType!!,
        )
        setSummaryMethod = requireVoid(
            preferenceClass,
            "setSummary",
            CharSequence::class.java,
        )
        setTextMethod = textPrefClass.methodOrNull("setText", String::class.java)
            ?.takeIf { it.returnType == Void.TYPE }
            ?: throw IllegalStateException("$tag: TextPreference.setText missing")
        setVisibleMethod = requireVoid(
            preferenceClass,
            "setVisible",
            Boolean::class.javaPrimitiveType!!,
        )
        getKeyMethod = preferenceClass.methodOrNull("getKey")
            ?.takeIf { it.returnType == String::class.java }
            ?: throw IllegalStateException("$tag: getKey missing")
        getContextMethod = preferenceClass.methodOrNull("getContext")
            ?.takeIf { Context::class.java.isAssignableFrom(it.returnType) }
            ?: throw IllegalStateException("$tag: getContext missing")
        addPreferenceMethod = groupClass.methodOrNull("addPreference", preferenceClass)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: addPreference missing")
        findInGroupMethod = groupClass.methodOrNull(
            "findPreference",
            CharSequence::class.java,
        ) ?: throw IllegalStateException("$tag: group findPreference missing")
        findOnFragmentMethod = fragmentClass.methodOrNull(
            "findPreference",
            CharSequence::class.java,
        ) ?: throw IllegalStateException("$tag: fragment findPreference missing")

        mainHandler = Handler(Looper.getMainLooper())

        safeBefore(removePreference, label = "battery_more_info_keep") { param ->
            val pref = param.args.getOrNull(0) ?: return@safeBefore
            val key = runCatching { getKeyMethod.invoke(pref) as? String }.getOrNull()
            if (MoreBatteryInfoPolicy.keepOfficialKey(key)) {
                param.setResultValue(false)
            }
        }

        safeAfter(onCreatePrefs, label = "battery_more_info_create") { param ->
            param.thisObject?.let { scheduleRefresh(it, force = true) }
        }

        safeAfter(onPreferenceClick, label = "battery_more_info_click") { param ->
            param.thisObject?.let { scheduleRefresh(it, force = false) }
        }

        if (handleMessage != null) {
            safeAfter(handleMessage, label = "battery_more_info_handler") { _ ->
                fragmentRef?.get()?.let { scheduleRefresh(it, force = false) }
            }
        }
    }

    private lateinit var groupClass: Class<*>

    private fun requireVoid(cls: Class<*>, name: String, vararg params: Class<*>): Method =
        cls.methodOrNull(name, *params)?.takeIf { it.returnType == Void.TYPE }
            ?: throw IllegalStateException("$tag: void method $name missing")

    private fun scheduleRefresh(fragment: Any, force: Boolean) {
        fragmentRef = WeakReference(fragment)
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runCatching { mainHandler?.post { scheduleRefresh(fragment, force) } }
                .onFailure { logError("post refresh failed", it) }
            return
        }
        runCatching { scheduleRefreshOnMain(fragment, force) }
            .onFailure { logError("scheduleRefresh failed", it) }
    }

    private fun scheduleRefreshOnMain(fragment: Any, force: Boolean) {
        val category = findCategory(fragment) ?: return
        categoryRef = WeakReference(category)
        val context = getContextMethod.invoke(category) as? Context ?: return

        ensureRows(category, context)
        val now = System.currentTimeMillis()
        if (!force && now - lastComputeAt in 0 until MIN_REFRESH_INTERVAL_MS) {
            applyValuesMap(lastValues)
            return
        }
        if (!refreshInFlight.compareAndSet(false, true)) return

        val started = runCatching {
            Thread({
                try {
                    val values = computeValues(context.applicationContext ?: context)
                    lastValues = values
                    lastComputeAt = System.currentTimeMillis()
                    val handler = mainHandler
                    if (handler != null) {
                        val posted = handler.post {
                            try {
                                runCatching { applyValuesMap(values) }
                                    .onFailure { logError("applyValuesMap failed", it) }
                            } finally {
                                refreshInFlight.set(false)
                            }
                        }
                        if (!posted) refreshInFlight.set(false)
                    } else {
                        refreshInFlight.set(false)
                    }
                } catch (t: Throwable) {
                    logError("compute values failed", t)
                    refreshInFlight.set(false)
                }
            }, "battery-more-info").apply { isDaemon = true }.start()
        }.isSuccess
        if (!started) {
            refreshInFlight.set(false)
            logError("refresh thread start failed", IllegalStateException("battery-more-info"))
        }
    }

    private fun logError(message: String, t: Throwable) {
        if (errorLogged.compareAndSet(false, true)) {
            HookHelper.log("$tag: $message", t)
        }
    }

    private fun findCategory(fragment: Any): Any? {
        val found = runCatching {
            findOnFragmentMethod.invoke(fragment, BATTERY_INFO_CATEGORY_KEY)
        }.getOrNull()
        return found?.takeIf { categoryClass.isInstance(it) }
    }

    private fun ensureRows(category: Any, context: Context) {
        MoreBatteryInfoPolicy.customRowSpecs().forEachIndexed { index, spec ->
            runCatching {
                val existing = findInGroupMethod.invoke(category, spec.key)
                val pref = if (existing != null) {
                    existing
                } else {
                    val created = textPrefConstructor.newInstance(context)
                    setKeyMethod.invoke(created, spec.key)
                    setTitleMethod.invoke(created, spec.title)
                    setOrderMethod.invoke(created, CUSTOM_ORDER_BASE + index)
                    setVisibleMethod.invoke(created, false)
                    addPreferenceMethod.invoke(category, created)
                    created
                }
                if (existing != null) {
                    setTitleMethod.invoke(pref, spec.title)
                }
            }.onFailure { logError("ensureRows failed: ${spec.key}", it) }
        }
    }

    private fun applyValuesMap(values: Map<String, String?>) {
        if (values.isEmpty()) return
        val category = categoryRef?.get() ?: return
        val allKeys = MoreBatteryInfoPolicy.customRowSpecs().map { it.key } + listOf(
            MoreBatteryInfoPolicy.OFFICIAL_CYCLE_KEY,
            MoreBatteryInfoPolicy.OFFICIAL_PRODUCTION_KEY,
            MoreBatteryInfoPolicy.OFFICIAL_FIRST_USE_KEY,
        )
        for (key in allKeys) {
            runCatching {
                val pref = findInGroupMethod.invoke(category, key) ?: return@runCatching
                val text = values[key]
                if (text != null) {
                    setVisibleMethod.invoke(pref, true)
                    writePrefText(pref, text)
                } else {
                    setVisibleMethod.invoke(pref, false)
                }
            }.onFailure { logError("apply value failed: $key", it) }
        }
    }

    private fun writePrefText(pref: Any, text: String) {
        if (textPrefClass.isInstance(pref)) {
            setTextMethod.invoke(pref, text)
        } else if (preferenceClass.isInstance(pref)) {
            setSummaryMethod.invoke(pref, text)
        }
    }

    private fun computeValues(context: Context): Map<String, String?> {
        val result = HashMap<String, String?>()

        val batteryIntent: Intent? = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val batteryManager = runCatching {
            context.getSystemService(BatteryManager::class.java)
        }.getOrNull()

        val design = readRawCapacity(designCapacityMethod, DESIGN_CAPACITY_PATHS)
        val full = readRawCapacity(fullCapacityMethod, FULL_CAPACITY_PATHS)

        result[MoreBatteryInfoPolicy.KEY_DESIGN] = MoreBatteryInfoPolicy.capacityMahText(design)
        result[MoreBatteryInfoPolicy.KEY_FULL] = MoreBatteryInfoPolicy.capacityMahText(full)
        result[MoreBatteryInfoPolicy.KEY_MAX_PERCENT] = MoreBatteryInfoPolicy.percentText(
            MoreBatteryInfoPolicy.maxCapacityPercent(design, full),
        )

        val rawVoltage = (voltageMethod?.let { callStaticInt(it) } ?: 0).takeIf { it > 0 }
            ?: batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
            ?: readFirstSysfsPositiveLong(VOLTAGE_PATHS)?.let {
                if (it > 100000L) (it / 1000L).toInt() else it.toInt()
            }
        result[MoreBatteryInfoPolicy.KEY_VOLTAGE] = MoreBatteryInfoPolicy.voltageText(rawVoltage)

        val rawCurrent = readCurrentRaw(batteryManager)
        result[MoreBatteryInfoPolicy.KEY_CURRENT] = MoreBatteryInfoPolicy.currentText(rawCurrent)

        val statusCode = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        result[MoreBatteryInfoPolicy.KEY_STATUS] = MoreBatteryInfoPolicy.batteryStatusText(statusCode)
            ?: MoreBatteryInfoPolicy.nonBlankOrNull(
                readFirstSysfsLine(listOf("$BATTERY_SYSFS/status", "$BMS_SYSFS/status")),
            )

        val tech = MoreBatteryInfoPolicy.nonBlankOrNull(
            batteryIntent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY),
        ) ?: MoreBatteryInfoPolicy.nonBlankOrNull(
            readFirstSysfsLine(listOf("$BATTERY_SYSFS/technology", "$BMS_SYSFS/technology")),
        )
        result[MoreBatteryInfoPolicy.KEY_TECHNOLOGY] = tech

        result[MoreBatteryInfoPolicy.OFFICIAL_CYCLE_KEY] = MoreBatteryInfoPolicy.cycleText(
            resolveCycleCount(batteryIntent, batteryManager),
        )
        result[MoreBatteryInfoPolicy.OFFICIAL_PRODUCTION_KEY] = resolveDateText(
            manufacturingDateMethod,
            7,
            listOf("$BATTERY_SYSFS/manufacturing_date", "$BATTERY_SYSFS/production_date"),
            context,
        )
        result[MoreBatteryInfoPolicy.OFFICIAL_FIRST_USE_KEY] = resolveDateText(
            firstUsageDateMethod,
            8,
            listOf("$BATTERY_SYSFS/first_usage_date", "$BMS_SYSFS/first_usage_date"),
            context,
        )
        return result
    }

    private fun readRawCapacity(method: Method?, sysfsPaths: List<String>): Long? {
        val raw = (method?.let { callStaticInt(it) }?.takeIf { v -> v > 0 }?.toLong())
            ?: readFirstSysfsPositiveLong(sysfsPaths)
        return raw?.takeIf { it > 0L }
    }

    private fun callStaticInt(method: Method): Int? = runCatching {
        when (val value = method.invoke(null)) {
            is Int -> value
            is Number -> value.toInt()
            else -> null
        }
    }.getOrNull()

    private fun callStaticString(method: Method): String? =
        runCatching { method.invoke(null) as? String }.getOrNull()

    private fun readCurrentRaw(batteryManager: BatteryManager?): Int? {
        val fromManager = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()
        if (fromManager != null && fromManager != 0 && fromManager != Int.MIN_VALUE) {
            return fromManager
        }
        return readFirstSysfsLine(listOf("$BATTERY_SYSFS/current_now", "$BMS_SYSFS/current_now"))
            ?.toIntOrNull()
    }

    private fun resolveCycleCount(batteryIntent: Intent?, batteryManager: BatteryManager?): Int? {
        val miCharge = runCatching {
            val cls = Class.forName("miui.util.IMiCharge")
            val instance = cls.getMethod("getInstance").invoke(null)
            val raw = instance.javaClass.getMethod("getBatteryCycleCount").invoke(instance) as? Int
            raw?.takeIf { it >= 0 }
        }.getOrNull()
        if (miCharge != null) return miCharge

        val bmCycles = runCatching { batteryManager?.getIntProperty(10) }.getOrNull()
        if (bmCycles != null && bmCycles >= 0) return bmCycles

        for (key in listOf("android.os.extra.CYCLE_COUNT", "cycle_count")) {
            val c = batteryIntent?.getIntExtra(key, -1) ?: -1
            if (c >= 0) return c
        }

        return readFirstSysfsLine(CYCLE_PATHS)?.toIntOrNull()?.takeIf { it >= 0 }
    }

    private fun resolveDateText(
        officialMethod: Method?,
        fallbackProperty: Int,
        sysfsPaths: List<String>,
        context: Context,
    ): String? {
        MoreBatteryInfoPolicy.formatBatteryDate(officialMethod?.let { callStaticString(it) })
            ?.let { return it }
        val seconds = runCatching {
            val bm = context.getSystemService(BatteryManager::class.java)
            val v = bm?.getLongProperty(fallbackProperty) ?: 0L
            if (v > 0L) v else null
        }.getOrNull()
        val fromSeconds = MoreBatteryInfoPolicy.secondsToYyyyMmDd(seconds ?: 0L)
        MoreBatteryInfoPolicy.formatBatteryDate(fromSeconds)?.let { return it }
        return MoreBatteryInfoPolicy.formatBatteryDate(
            readFirstSysfsLine(sysfsPaths),
        )
    }

    private companion object {
        const val CHARGE_FRAGMENT_CLASS = "com.miui.powercenter.nightcharge.ChargeProtectFragment"
        const val CHARGE_HANDLER_CLASS =
            "com.miui.powercenter.nightcharge.ChargeProtectFragment\$d"
        const val MIN_REFRESH_INTERVAL_MS = 3000L
        const val CUSTOM_ORDER_BASE = 200

        const val BATTERY_SYSFS = "/sys/class/power_supply/battery"
        const val BMS_SYSFS = "/sys/class/power_supply/bms"

        val DESIGN_CAPACITY_PATHS = listOf(
            "$BATTERY_SYSFS/charge_full_design",
            "$BMS_SYSFS/charge_full_design",
        )
        val FULL_CAPACITY_PATHS = listOf(
            "$BATTERY_SYSFS/charge_full",
            "$BMS_SYSFS/charge_full",
        )
        val VOLTAGE_PATHS = listOf(
            "$BATTERY_SYSFS/voltage_now",
            "$BMS_SYSFS/voltage_now",
        )
        val CYCLE_PATHS = listOf(
            "$BATTERY_SYSFS/cycle_count",
            "$BMS_SYSFS/cycle_count",
            "/sys/class/power_supply/mtk-gauge/cycle_count",
        )
    }
}
