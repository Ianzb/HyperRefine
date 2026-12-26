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

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.Settings
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 更多电池信息：保留被设备分支移除的官方电池参数行，并补齐容量、循环、电压、电流、
 * 容量档位、充满剩余时间、定时满充倒计时等参数与点击调度弹窗。
 *
 * 与 [BatteryHealthHook] 解耦：仅在官方健康度文本为空或占位时回填，不覆盖已显示的 SOH 数值。
 * 所有 sysfs、Binder 属性、Secure 设置与官方 getter 读取均放到后台线程，主线程只做
 * `findPreference` 与文本 / 可见性 / 弹窗写入。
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
    private lateinit var groupClass: Class<*>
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

    private var setClickableMethod: Method? = null
    private var setSelectableMethod: Method? = null
    private var setShowRightArrowMethod: Method? = null
    private var setTouchAnimationMethod: Method? = null
    private var setClickListenerMethod: Method? = null
    private var preferenceClickListenerClass: Class<*>? = null
    private var getTextMethod: Method? = null
    private var getSummaryMethod: Method? = null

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
        val onPreferenceTreeClick = fragmentClass.methodOrNull("onPreferenceTreeClick", preferenceClass)
            ?.takeIf {
                it.returnType == Boolean::class.javaPrimitiveType && !Modifier.isAbstract(it.modifiers)
            }

        val handleMessage = runCatching {
            handlerClass.getDeclaredMethod("handleMessage", Message::class.java)
        }.getOrNull()?.takeIf {
            it.returnType == Void.TYPE && !Modifier.isAbstract(it.modifiers)
        }
        val handlerRefreshMethods = listOf("a", "b").mapNotNull { name ->
            handlerClass.methodOrNull(name)?.takeIf {
                it.parameterTypes.isEmpty() && it.returnType == Void.TYPE
            }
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

        val boolType = Boolean::class.javaPrimitiveType!!
        setClickableMethod = preferenceClass.methodOrNull("setClickable", boolType)
        setSelectableMethod = preferenceClass.methodOrNull("setSelectable", boolType)
        setShowRightArrowMethod = textPrefClass.methodOrNull("setShowRightArrow", boolType)
            ?: preferenceClass.methodOrNull("setShowRightArrow", boolType)
        setTouchAnimationMethod = textPrefClass.methodOrNull("setTouchAnimationEnable", boolType)
            ?: preferenceClass.methodOrNull("setTouchAnimationEnable", boolType)
        preferenceClickListenerClass = runCatching {
            Class.forName("androidx.preference.Preference\$OnPreferenceClickListener", false, loader)
        }.getOrNull()
        setClickListenerMethod = preferenceClickListenerClass?.let {
            preferenceClass.methodOrNull("setOnPreferenceClickListener", it)
        }
        getTextMethod = textPrefClass.methodOrNull("getText")?.takeIf {
            it.parameterTypes.isEmpty() && it.returnType != Void.TYPE
        }
        getSummaryMethod = preferenceClass.methodOrNull("getSummary")?.takeIf {
            it.parameterTypes.isEmpty() && it.returnType != Void.TYPE
        }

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

        safeBefore(onPreferenceClick, label = "battery_more_info_click") { param ->
            handleDaysClick(param)
        }
        safeAfter(onPreferenceClick, label = "battery_more_info_click") { param ->
            param.thisObject?.let { scheduleRefresh(it, force = false) }
        }
        if (onPreferenceTreeClick != null) {
            safeBefore(onPreferenceTreeClick, label = "battery_more_info_tree_click") { param ->
                handleDaysClick(param)
            }
        }

        if (handleMessage != null) {
            safeAfter(handleMessage, label = "battery_more_info_handler") { param ->
                val handler = param.thisObject
                if (handler != null) {
                    for (method in handlerRefreshMethods) {
                        invokeOptional(method, handler)
                    }
                }
                fragmentRef?.get()?.let { scheduleRefresh(it, force = false) }
            }
        }
    }

    private fun requireVoid(cls: Class<*>, name: String, vararg params: Class<*>): Method =
        cls.methodOrNull(name, *params)?.takeIf { it.returnType == Void.TYPE }
            ?: throw IllegalStateException("$tag: void method $name missing")

    private fun handleDaysClick(param: HookParam) {
        val pref = param.args.getOrNull(0) ?: return
        val key = runCatching { getKeyMethod.invoke(pref) as? String }.getOrNull()
        if (key != MoreBatteryInfoPolicy.OFFICIAL_DAYS_TO_FULL_KEY) return
        val fragment = fragmentRef?.get() ?: param.thisObject
        if (fragment != null && showScheduleFullChargeDialog(fragment)) {
            param.setResultValue(true)
        }
    }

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

        ensureRows(category, context, fragment)
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && lastComputeAt > 0L && now - lastComputeAt in 0 until MIN_REFRESH_INTERVAL_MS) {
            applyValuesMap(lastValues)
            return
        }
        if (!refreshInFlight.compareAndSet(false, true)) return

        val started = runCatching {
            Thread({
                try {
                    val values = computeValues(context.applicationContext ?: context)
                    lastValues = values
                    lastComputeAt = android.os.SystemClock.elapsedRealtime()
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

    private fun findPreference(category: Any, key: String): Any? {
        val fragment = fragmentRef?.get()
        if (fragment != null) {
            val found = runCatching { findOnFragmentMethod.invoke(fragment, key) }.getOrNull()
            if (found != null) return found
        }
        return runCatching { findInGroupMethod.invoke(category, key) }.getOrNull()
    }

    private fun ensureRows(category: Any, context: Context, fragment: Any?) {
        for (spec in MoreBatteryInfoPolicy.dynamicRowSpecs()) {
            runCatching {
                val existing = findPreference(category, spec.key)
                val pref = if (existing != null) {
                    existing
                } else {
                    val created = textPrefConstructor.newInstance(context)
                    setKeyMethod.invoke(created, spec.key)
                    setTitleMethod.invoke(created, spec.title)
                    setVisibleMethod.invoke(created, false)
                    addPreferenceMethod.invoke(category, created)
                    created
                }
                setOrderMethod.invoke(pref, spec.order)
                if (spec.key == MoreBatteryInfoPolicy.OFFICIAL_DAYS_TO_FULL_KEY) {
                    configureDaysRow(pref, fragment)
                } else {
                    configureInfoRow(pref)
                }
            }.onFailure { logError("ensureRows failed: ${spec.key}", it) }
        }
        reorderProtectedRow(category, MoreBatteryInfoPolicy.OFFICIAL_CURRENT_TEMP_KEY, 80)
        reorderProtectedRow(category, MoreBatteryInfoPolicy.OFFICIAL_TODAY_CHARGE_KEY, 120)
    }

    private fun configureInfoRow(pref: Any) {
        invokeOptional(setClickableMethod, pref, false)
        invokeOptional(setTouchAnimationMethod, pref, false)
    }

    private fun configureDaysRow(pref: Any, fragment: Any?) {
        invokeOptional(setClickableMethod, pref, true)
        invokeOptional(setSelectableMethod, pref, true)
        invokeOptional(setShowRightArrowMethod, pref, true)
        invokeOptional(setTouchAnimationMethod, pref, true)
        val listener = fragment ?: return
        val listenerClass = preferenceClickListenerClass ?: return
        if (!listenerClass.isInstance(listener)) return
        invokeOptional(setClickListenerMethod, pref, listener)
    }

    private fun invokeOptional(method: Method?, target: Any, vararg args: Any?) {
        if (method == null) return
        try {
            method.invoke(target, *args)
        } catch (_: Throwable) {
            // 可选偏好属性缺失或调用失败时保持宿主原行为。
        }
    }

    private fun reorderProtectedRow(category: Any, key: String, order: Int) {
        runCatching {
            val pref = findPreference(category, key) ?: return@runCatching
            setOrderMethod.invoke(pref, order)
        }.onFailure { logError("reorder failed: $key", it) }
    }

    private fun applyValuesMap(values: Map<String, String?>) {
        if (values.isEmpty()) return
        val category = categoryRef?.get() ?: return
        for (spec in MoreBatteryInfoPolicy.dynamicRowSpecs()) {
            runCatching {
                val pref = findPreference(category, spec.key) ?: return@runCatching
                val text = values[spec.key]
                if (text != null) {
                    setVisibleMethod.invoke(pref, true)
                    writePrefText(pref, text)
                } else {
                    setVisibleMethod.invoke(pref, false)
                }
            }.onFailure { logError("apply value failed: ${spec.key}", it) }
        }
        applyHealthFallback(category, values[MoreBatteryInfoPolicy.OFFICIAL_HEALTH_KEY])
    }

    private fun applyHealthFallback(category: Any, healthText: String?) {
        if (healthText.isNullOrBlank()) return
        runCatching {
            val pref = findPreference(
                category,
                MoreBatteryInfoPolicy.OFFICIAL_HEALTH_KEY,
            ) ?: return@runCatching
            val current = currentPrefText(pref)?.trim().orEmpty()
            val placeholder = current.isEmpty() ||
                current == "--" ||
                current.contains("null", ignoreCase = true) ||
                current.contains(" %")
            if (placeholder) {
                setVisibleMethod.invoke(pref, true)
                writePrefText(pref, healthText)
            }
        }.onFailure { logError("apply health failed", it) }
    }

    private fun currentPrefText(pref: Any): String? {
        val raw = (if (textPrefClass.isInstance(pref)) {
            getTextMethod?.let { runCatching { it.invoke(pref) }.getOrNull() }
        } else {
            null
        }) ?: getSummaryMethod?.let { runCatching { it.invoke(pref) }.getOrNull() }
        return (raw as? CharSequence)?.toString()
    }

    private fun writePrefText(pref: Any, text: String) {
        if (textPrefClass.isInstance(pref)) {
            setTextMethod.invoke(pref, text)
        } else if (preferenceClass.isInstance(pref)) {
            setSummaryMethod.invoke(pref, text)
        }
    }

    private fun showScheduleFullChargeDialog(fragment: Any): Boolean {
        val context = invokeNoArg(fragment, "getContext") as? Context
            ?: invokeNoArg(fragment, "requireContext") as? Context
            ?: return false
        val activity = invokeNoArg(fragment, "getActivity") as? Activity
            ?: invokeNoArg(fragment, "requireActivity") as? Activity
            ?: context as? Activity
            ?: return false
        val resolver = context.contentResolver
        val last = runCatching {
            Settings.Secure.getLong(
                resolver,
                MoreBatteryInfoPolicy.BATTERY_LAST_FULLY_CHARGE_TIME_KEY,
                0L,
            )
        }.getOrDefault(0L)
        val scheduled = MoreBatteryInfoPolicy.isNextFullChargeScheduled(
            last,
            System.currentTimeMillis(),
        )
        val title = if (scheduled) "取消定时满充" else "预约定时满充"
        val message = if (scheduled) {
            "当前已到达定时满充时间。取消后会从当前时间重新开始下一轮电池保护周期。"
        } else {
            "预约定时满充后，电池充满时会重新开始下一轮电池保护周期。"
        }
        val positive = if (scheduled) "取消定时满充" else "立即预约"
        val negative = if (scheduled) "保留定时满充" else "暂不预约"
        val toastText = if (scheduled) "已取消定时满充" else "已预约定时满充"
        return try {
            AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(positive) { _, _ ->
                    val value = MoreBatteryInfoPolicy.toggledLastFullyChargeTimeMs(
                        scheduled,
                        System.currentTimeMillis(),
                    )
                    val saved = runCatching {
                        Settings.Secure.putLong(
                            resolver,
                            MoreBatteryInfoPolicy.BATTERY_LAST_FULLY_CHARGE_TIME_KEY,
                            value,
                        )
                    }.getOrDefault(false)
                    if (saved) {
                        try {
                            Toast.makeText(context, toastText, Toast.LENGTH_SHORT).show()
                        } catch (_: Throwable) {
                            // Toast 失败不影响设置写入与界面刷新。
                        }
                    }
                    scheduleRefresh(fragment, force = true)
                }
                .setNegativeButton(negative, null)
                .show()
            true
        } catch (t: Throwable) {
            logError("show schedule dialog failed", t)
            false
        }
    }

    private fun invokeNoArg(target: Any, name: String): Any? =
        target.javaClass.methodOrNull(name)
            ?.takeIf { it.parameterTypes.isEmpty() }
            ?.let { runCatching { it.invoke(target) }.getOrNull() }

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

        val rawVoltage = listOf(
            voltageMethod?.let { callStaticInt(it) }?.toLong(),
            batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.toLong(),
            readFirstSysfsPositiveLong(VOLTAGE_PATHS),
        ).firstNotNullOfOrNull { MoreBatteryInfoPolicy.normalizeVoltageMilliVolt(it) }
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

        val health = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        result[MoreBatteryInfoPolicy.KEY_CAPACITY_LEVEL] = MoreBatteryInfoPolicy.capacityLevelText(
            readFirstSysfsLine(listOf("$BATTERY_SYSFS/capacity_level", "$BMS_SYSFS/capacity_level")),
            health,
        )
        val remainingMs = runCatching { batteryManager?.computeChargeTimeRemaining() }.getOrNull()
        result[MoreBatteryInfoPolicy.KEY_TIME_TO_FULL] =
            MoreBatteryInfoPolicy.timeToFullText(remainingMs)

        val protectMode = runCatching {
            Settings.Secure.getInt(
                context.contentResolver,
                MoreBatteryInfoPolicy.BATTERY_PROTECT_MODE_KEY,
                0,
            )
        }.getOrDefault(0)
        val lastFullCharge = runCatching {
            Settings.Secure.getLong(
                context.contentResolver,
                MoreBatteryInfoPolicy.BATTERY_LAST_FULLY_CHARGE_TIME_KEY,
                0L,
            )
        }.getOrDefault(0L)
        result[MoreBatteryInfoPolicy.KEY_DAYS_TO_FULL] =
            if (MoreBatteryInfoPolicy.isAlwaysProtectMode(protectMode)) {
                MoreBatteryInfoPolicy.daysToFullChargeText(
                    lastFullCharge,
                    System.currentTimeMillis(),
                )
            } else {
                null
            }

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
        result[MoreBatteryInfoPolicy.OFFICIAL_HEALTH_KEY] = MoreBatteryInfoPolicy.percentText(
            resolveHealthPercent(design, full),
        )
        return result
    }

    private fun resolveHealthPercent(design: Long?, full: Long?): Int? {
        val miCharge = runCatching {
            val cls = Class.forName("miui.util.IMiCharge")
            val instance = cls.getMethod("getInstance").invoke(null)
            val raw = instance.javaClass.getMethod("getBatterySoh").invoke(instance)
            when (raw) {
                is Int -> raw
                is Number -> raw.toInt()
                is String -> raw.trim().toIntOrNull()
                else -> null
            }
        }.getOrNull()?.takeIf { it in 1..100 }
        if (miCharge != null) return miCharge

        val sysfs = readFirstSysfsPositiveLong(
            listOf("$BATTERY_SYSFS/soh", "/sys/class/power_supply/mtk-gauge/soh", "$BMS_SYSFS/soh"),
        )?.toInt()?.takeIf { it in 1..100 }
        return sysfs ?: MoreBatteryInfoPolicy.maxCapacityPercent(design, full)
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
        val candidates = mutableListOf<Int>()
        fun add(value: Any?) {
            MoreBatteryInfoPolicy.parseCycleCount(value)?.let { candidates += it }
        }

        val miCharge = runCatching {
            val cls = Class.forName("miui.util.IMiCharge")
            val instance = cls.getMethod("getInstance").invoke(null)
            if (instance == null) null else cls to instance
        }.getOrNull()
        if (miCharge != null) {
            val (cls, instance) = miCharge
            add(runCatching { cls.getMethod("getBatteryCycleCount").invoke(instance) }.getOrNull())
            if (candidates.none { it > 0 }) {
                val pathMethod = runCatching {
                    cls.getMethod("getMiChargePath", String::class.java)
                }.getOrNull()
                if (pathMethod != null) {
                    for (key in listOf("fg1_cycle", "fg2_cycle")) {
                        add(runCatching { pathMethod.invoke(instance, key) }.getOrNull())
                        if (candidates.any { it > 0 }) break
                    }
                }
            }
        }

        if (candidates.none { it > 0 }) {
            add(runCatching { batteryManager?.getIntProperty(10) }.getOrNull()?.takeIf { it > 0 })
        }
        if (candidates.none { it > 0 }) {
            for (key in listOf(BatteryManager.EXTRA_CYCLE_COUNT, "cycle_count")) {
                add(batteryIntent?.getIntExtra(key, -1)?.takeIf { it >= 0 })
                if (candidates.any { it > 0 }) break
            }
        }
        if (candidates.none { it > 0 }) {
            for (path in CYCLE_PATHS) {
                add(readFirstSysfsLine(listOf(path)))
                if (candidates.any { it > 0 }) break
            }
        }
        return MoreBatteryInfoPolicy.selectCycleCount(candidates)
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
            "/sys/class/xm_power/fg_master/cyclecount",
            "/sys/class/xm_power/fg_slave/cyclecount",
            "/sys/class/power_supply/mtk-gauge/cycle_count",
        )
    }
}
