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
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.round

/** 电池健康度 SOH 纯解析与格式化。 */
internal object BatteryHealthPolicy {
    fun parseSoh(value: Any?): Int? {
        val parsed = when (value) {
            is Int -> value
            is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else return null
            is String -> value.trim().toIntOrNull() ?: return null
            else -> return null
        }
        return parsed.takeIf { it in 1..100 }
    }

    fun ratioSoh(design: Long?, full: Long?): Int? {
        if (design == null || design <= 0L || full == null || full <= 0L) return null
        val rounded = round(full.toDouble() / design.toDouble() * 100.0).toInt()
        return if (rounded > 100) 100 else rounded.takeIf { it >= 1 }
    }

    fun formatSohText(soh: Int?): String? =
        soh?.takeIf { it in 1..100 }?.let { "$it%" }

    fun isSohReportMethod(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == Void.TYPE &&
            paramTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType!!))
}

/** SOH 后台兜底读取的重试预算：次数与间隔双重上限，失败后保持宿主原展示。 */
internal object BatteryHealthFallbackPolicy {
    const val MAX_ATTEMPTS = 3
    const val RETRY_INTERVAL_MS = 10_000L

    fun shouldAttempt(
        attempts: Int,
        nowMs: Long,
        lastAttemptAtMs: Long,
        inFlight: Boolean,
        hasCachedSoh: Boolean,
    ): Boolean {
        if (hasCachedSoh || inFlight) return false
        if (attempts >= MAX_ATTEMPTS) return false
        if (attempts > 0 && lastAttemptAtMs > 0L && nowMs - lastAttemptAtMs in 0 until RETRY_INTERVAL_MS) {
            return false
        }
        return true
    }
}

internal data class BatteryRowSpec(
    val key: String,
    val title: String,
)

/** 更多电池信息纯格式化与保护名单判定。 */
internal object MoreBatteryInfoPolicy {
    private val officialKeepKeys = setOf(
        "reference_cycle_count",
        "reference_production_date",
        "reference_first_use_date",
    )

    const val OFFICIAL_CYCLE_KEY = "reference_cycle_count"
    const val OFFICIAL_PRODUCTION_KEY = "reference_production_date"
    const val OFFICIAL_FIRST_USE_KEY = "reference_first_use_date"

    const val KEY_DESIGN = "hr_batt_design_capacity"
    const val KEY_FULL = "hr_batt_full_capacity"
    const val KEY_MAX_PERCENT = "hr_batt_max_capacity"
    const val KEY_VOLTAGE = "hr_batt_voltage"
    const val KEY_CURRENT = "hr_batt_current_now"
    const val KEY_STATUS = "hr_batt_status"
    const val KEY_TECHNOLOGY = "hr_batt_technology"

    private val customSpecs = listOf(
        BatteryRowSpec(KEY_DESIGN, "设计容量"),
        BatteryRowSpec(KEY_FULL, "当前满充容量"),
        BatteryRowSpec(KEY_MAX_PERCENT, "最大容量比"),
        BatteryRowSpec(KEY_VOLTAGE, "电池电压"),
        BatteryRowSpec(KEY_CURRENT, "当前电流"),
        BatteryRowSpec(KEY_STATUS, "充电状态"),
        BatteryRowSpec(KEY_TECHNOLOGY, "电池技术"),
    )

    fun customRowSpecs(): List<BatteryRowSpec> = customSpecs

    fun keepOfficialKey(key: String?): Boolean = key != null && key in officialKeepKeys

    fun capacityMahText(raw: Long?): String? =
        if (raw != null && raw > 0L) "${raw / 1000L} mAh" else null

    fun maxCapacityPercent(design: Long?, full: Long?): Int? {
        if (design == null || design <= 0L || full == null || full <= 0L) return null
        val rounded = round(full.toDouble() / design.toDouble() * 100.0).toInt()
        return if (rounded > 100) 100 else rounded.takeIf { it >= 1 }
    }

    fun percentText(percent: Int?): String? =
        percent?.takeIf { it in 1..100 }?.let { "$it%" }

    fun voltageText(mv: Int?): String? =
        if (mv != null && mv > 0) "$mv mV" else null

    fun normalizeCurrentMilliAmp(raw: Int): Int =
        if (abs(raw.toLong()) >= 10000L) raw / 1000 else raw

    fun currentText(raw: Int?): String =
        "${normalizeCurrentMilliAmp(raw ?: 0)} mA"

    fun batteryStatusText(status: Int): String? = when (status) {
        2 -> "充电中"
        3 -> "放电中"
        4 -> "未在充电"
        5 -> "已充满"
        else -> null
    }

    fun healthStatusText(health: Int?): String? = when (health) {
        2 -> "良好"
        3 -> "过热"
        4 -> "损坏"
        5 -> "电压过高"
        6 -> "故障"
        7 -> "过冷"
        else -> null
    }

    fun isValidBatteryDate(candidate: String?): Boolean {
        val value = candidate?.trim() ?: return false
        if (value.length != 8 || !value.all { it in '0'..'9' }) return false
        if (value == "00000000" || value == "99999999") return false
        return runCatching {
            val sdf = SimpleDateFormat("yyyyMMdd", Locale.US).apply { isLenient = false }
            val parsed = sdf.parse(value) ?: return false
            sdf.format(parsed) == value
        }.getOrDefault(false)
    }

    fun formatBatteryDate(candidate: String?): String? {
        val value = candidate?.trim() ?: return null
        if (!isValidBatteryDate(value)) return null
        return runCatching {
            val parsed = SimpleDateFormat("yyyyMMdd", Locale.US).apply { isLenient = false }
                .parse(value) ?: return null
            val cal = Calendar.getInstance().apply { time = parsed }
            "${cal.get(Calendar.YEAR)}年${cal.get(Calendar.MONTH) + 1}月"
        }.getOrNull()
    }

    fun secondsToYyyyMmDd(seconds: Long): String? {
        if (seconds <= 0L) return null
        return runCatching {
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(seconds * 1000L))
        }.getOrNull()
    }

    fun cycleText(cycles: Int?): String? =
        cycles?.takeIf { it >= 0 }?.toString()

    fun nonBlankOrNull(text: String?): String? =
        text?.trim()?.takeIf { it.isNotEmpty() }
}

private const val BATTERY_INFO_CATEGORY_KEY = "preference_key_category_battery_info"
private const val BATTERY_HEALTH_KEY = "reference_battery_health"

private fun readSysfsLine(path: String): String? = runCatching {
    val file = File(path)
    if (!file.isFile || !file.canRead()) return null
    file.bufferedReader().use { it.readLine()?.trim()?.takeIf { line -> line.isNotEmpty() } }
}.getOrNull()

private fun readFirstSysfsLine(paths: List<String>): String? {
    for (path in paths) {
        readSysfsLine(path)?.let { return it }
    }
    return null
}

private fun readFirstSysfsPositiveLong(paths: List<String>): Long? {
    for (path in paths) {
        val v = readSysfsLine(path)?.toLongOrNull()
        if (v != null && v > 0L) return v
    }
    return null
}

/**
 * 电池页面健康度显示具体 SOH 百分比。
 *
 * 当前 13.8.0 DEX 核实：
 * - `"battery_health_soh"` 唯一位于 `Lpg/a;->x(I)V`（上报 SOH int），捕获该参数为精确 SOH；
 * - `ChargeProtectFragment` 声明 `onCreatePreferences(Bundle, String)`，内部 handler 类
 *   `ChargeProtectFragment$d` 声明 `handleMessage(Message)`；字段 `d` 对应 `reference_battery_health`，
 *   在健康度接口返回 false 时会从 `preference_key_category_battery_info` 移除该行。
 * 因此在保留行容器的前提下按已知 SOH 重新挂载并写入 `setText(String)`；SOH 未知时在后台线程
 * 通过 IMiCharge / sysfs / 满充设计容量比兜底计算，主线程只负责文本写入。
 */
class BatteryHealthHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BATTERY_HEALTH

    override fun useDexKit(): Boolean = true

    @Volatile
    private var cachedSoh: Int? = null

    @Volatile
    private var lastAppliedText: String? = null

    private val fallbackInFlight = AtomicBoolean(false)
    private val errorLogged = AtomicBoolean(false)
    private var fallbackAttempts = 0
    private var lastFallbackAttemptAt = 0L
    private var sohReportMethod: Method? = null
    private var mainHandler: Handler? = null
    private var healthPrefRef: WeakReference<Any>? = null
    private var categoryRef: WeakReference<Any>? = null
    private var fragmentRef: WeakReference<Any>? = null

    private lateinit var preferenceClass: Class<*>
    private lateinit var textPrefClass: Class<*>
    private lateinit var groupClass: Class<*>
    private lateinit var setTextMethod: Method
    private lateinit var setVisibleMethod: Method
    private lateinit var getParentMethod: Method
    private lateinit var addPreferenceMethod: Method
    private lateinit var findPreferenceMethod: Method

    override fun initDexKit(): Boolean {
        val method = optionalMemberList<Method>("soh_report") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("battery_health_soh")
                    returnType(Void.TYPE)
                    paramCount(1)
                }
            }
        }.filter {
            BatteryHealthPolicy.isSohReportMethod(it.returnType, it.parameterTypes) &&
                !Modifier.isAbstract(it.modifiers)
        }.singleOrNull() ?: return false

        sohReportMethod = method
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val fragmentClass = Class.forName(CHARGE_FRAGMENT_CLASS, false, loader)
        val handlerClass = Class.forName(CHARGE_HANDLER_CLASS, false, loader)
        val sohMethod = sohReportMethod
            ?: throw IllegalStateException("$tag: soh report method unresolved")
        check(BatteryHealthPolicy.isSohReportMethod(sohMethod.returnType, sohMethod.parameterTypes))

        val onCreatePrefs = fragmentClass.getDeclaredMethod(
            "onCreatePreferences",
            Bundle::class.java,
            String::class.java,
        )
        check(onCreatePrefs.returnType == Void.TYPE && !Modifier.isAbstract(onCreatePrefs.modifiers))

        val handleMessage = handlerClass.getDeclaredMethod("handleMessage", Message::class.java)
        check(handleMessage.returnType == Void.TYPE && !Modifier.isAbstract(handleMessage.modifiers))

        preferenceClass = Class.forName("androidx.preference.Preference", false, loader)
        textPrefClass = Class.forName("miuix.preference.TextPreference", false, loader)
        groupClass = Class.forName("androidx.preference.PreferenceGroup", false, loader)
        check(preferenceClass.isAssignableFrom(textPrefClass) && preferenceClass.isAssignableFrom(groupClass))

        setTextMethod = textPrefClass.methodOrNull("setText", String::class.java)
            ?.takeIf { it.returnType == Void.TYPE }
            ?: throw IllegalStateException("$tag: TextPreference.setText(String) missing")
        setVisibleMethod = preferenceClass.methodOrNull(
            "setVisible",
            Boolean::class.javaPrimitiveType!!,
        )?.takeIf { it.returnType == Void.TYPE }
            ?: throw IllegalStateException("$tag: Preference.setVisible missing")
        getParentMethod = preferenceClass.methodOrNull("getParent")
            ?.takeIf { groupClass.isAssignableFrom(it.returnType) }
            ?: throw IllegalStateException("$tag: Preference.getParent missing")
        addPreferenceMethod = groupClass.methodOrNull("addPreference", preferenceClass)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: PreferenceGroup.addPreference missing")
        findPreferenceMethod = fragmentClass.methodOrNull(
            "findPreference",
            CharSequence::class.java,
        )?.takeIf { it.returnType == preferenceClass || preferenceClass.isAssignableFrom(it.returnType) }
            ?: throw IllegalStateException("$tag: fragment.findPreference missing")

        mainHandler = Handler(Looper.getMainLooper())

        safeAfter(sohMethod, label = "battery_health_soh_report") { param ->
            BatteryHealthPolicy.parseSoh(param.args.getOrNull(0))?.let { value ->
                cachedSoh = value
                postApply()
            }
        }

        safeAfter(onCreatePrefs, label = "battery_health_create_prefs") { param ->
            val fragment = param.thisObject ?: return@safeAfter
            fragmentRef = WeakReference(fragment)
            captureViews(fragment)
            applyOnMain()
        }

        safeAfter(handleMessage, label = "battery_health_handle_message") { _ ->
            applyOnMain()
        }
    }

    private fun captureViews(fragment: Any) {
        val category = runCatching {
            findPreferenceMethod.invoke(fragment, BATTERY_INFO_CATEGORY_KEY)
        }.getOrNull()
        if (category != null && groupClass.isInstance(category)) {
            categoryRef = WeakReference(category)
        }
        val pref = runCatching {
            findPreferenceMethod.invoke(fragment, BATTERY_HEALTH_KEY)
        }.getOrNull()
        if (pref != null && preferenceClass.isInstance(pref)) {
            healthPrefRef = WeakReference(pref)
        }
    }

    private fun postApply() {
        val handler = mainHandler ?: return
        runCatching { handler.post { applyOnMain() } }
            .onFailure { logError("post apply failed", it) }
    }

    private fun applyOnMain() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            postApply()
            return
        }
        runCatching {
            var pref = healthPrefRef?.get()
            if (pref == null) {
                fragmentRef?.get()?.let { fragment ->
                    captureViews(fragment)
                    pref = healthPrefRef?.get()
                }
            }
            val sohText = BatteryHealthPolicy.formatSohText(cachedSoh)
            if (sohText == null) {
                startFallbackOnce()
                return@runCatching
            }
            val targetPref = pref ?: return@runCatching
            val category = categoryRef?.get()
            if (getParentMethod.invoke(targetPref) == null && category != null) {
                addPreferenceMethod.invoke(category, targetPref)
                lastAppliedText = null
            }
            setVisibleMethod.invoke(targetPref, true)
            if (textPrefClass.isInstance(targetPref) && sohText != lastAppliedText) {
                setTextMethod.invoke(targetPref, sohText)
                lastAppliedText = sohText
            }
        }.onFailure { logError("applyOnMain failed", it) }
    }

    private fun startFallbackOnce() {
        val now = System.currentTimeMillis()
        if (!BatteryHealthFallbackPolicy.shouldAttempt(
                attempts = fallbackAttempts,
                nowMs = now,
                lastAttemptAtMs = lastFallbackAttemptAt,
                inFlight = fallbackInFlight.get(),
                hasCachedSoh = cachedSoh != null,
            )
        ) {
            return
        }
        if (!fallbackInFlight.compareAndSet(false, true)) return
        fallbackAttempts++
        lastFallbackAttemptAt = now
        val handler = mainHandler
        if (handler == null) {
            fallbackInFlight.set(false)
            return
        }
        val started = runCatching {
            Thread({
                try {
                    val resolved = runCatching { readFallbackSoh() }.getOrNull()
                    if (resolved != null) {
                        cachedSoh = resolved
                        handler.post { applyOnMain() }
                    }
                } catch (t: Throwable) {
                    logError("fallback failed", t)
                } finally {
                    fallbackInFlight.set(false)
                }
            }, "battery-soh-fallback").apply { isDaemon = true }.start()
        }.isSuccess
        if (!started) {
            fallbackInFlight.set(false)
            logError("fallback thread start failed", IllegalStateException("battery-soh-fallback"))
        }
    }

    private fun logError(message: String, t: Throwable) {
        if (errorLogged.compareAndSet(false, true)) {
            HookHelper.log("$tag: $message", t)
        }
    }

    private fun readFallbackSoh(): Int? {
        val miCharge = runCatching {
            val cls = Class.forName("miui.util.IMiCharge")
            val instance = cls.getMethod("getInstance").invoke(null)
            BatteryHealthPolicy.parseSoh(
                instance.javaClass.getMethod("getBatterySoh").invoke(instance),
            )
        }.getOrNull()
        if (miCharge != null) return miCharge

        val sohPaths = listOf(
            "/sys/class/power_supply/battery/soh",
            "/sys/class/power_supply/mtk-gauge/soh",
            "/sys/class/power_supply/bms/soh",
        )
        for (path in sohPaths) {
            BatteryHealthPolicy.parseSoh(readSysfsLine(path)?.toIntOrNull())?.let { return it }
        }

        val design = readFirstSysfsPositiveLong(
            listOf(
                "/sys/class/power_supply/battery/charge_full_design",
                "/sys/class/power_supply/bms/charge_full_design",
            ),
        )
        val full = readFirstSysfsPositiveLong(
            listOf(
                "/sys/class/power_supply/battery/charge_full",
                "/sys/class/power_supply/bms/charge_full",
            ),
        )
        return BatteryHealthPolicy.ratioSoh(design, full)
    }

    private companion object {
        const val CHARGE_FRAGMENT_CLASS = "com.miui.powercenter.nightcharge.ChargeProtectFragment"
        const val CHARGE_HANDLER_CLASS =
            "com.miui.powercenter.nightcharge.ChargeProtectFragment\$d"
    }
}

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
