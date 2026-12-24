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

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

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
