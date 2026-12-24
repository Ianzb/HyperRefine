package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed

internal class WeatherTextView(context: Context) : TextView(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var attached = false
    private var componentVisible = true
    private var lastShowCity: Boolean? = null
    private var lastEnabled: Boolean? = null

    init {
        id = View.generateViewId()
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        maxLines = 1
        text = ControlCenterWeatherPolicy.PLACEHOLDER
        setOnClickListener { openWeatherApp() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        registerPrefListener()
        lastShowCity = currentShowCity()
        lastEnabled = currentShowWeatherEnabled()
        syncActiveState()
    }

    override fun onDetachedFromWindow() {
        attached = false
        unregisterPrefListener()
        mainHandler.removeCallbacksAndMessages(null)
        WeatherDataRepository.unsubscribe(this)
        text = ControlCenterWeatherPolicy.PLACEHOLDER
        super.onDetachedFromWindow()
    }

    fun setComponentVisible(visible: Boolean) {
        runOnMain {
            if (componentVisible != visible) {
                componentVisible = visible
                syncActiveState()
            }
        }
    }

    internal fun renderWeatherSnapshot(snapshot: ControlCenterWeatherPolicy.Snapshot?) {
        if (!isWeatherActive()) {
            if (text.toString() != ControlCenterWeatherPolicy.PLACEHOLDER) {
                text = ControlCenterWeatherPolicy.PLACEHOLDER
            }
            return
        }
        val formatted = ControlCenterWeatherPolicy.formatWeather(snapshot, currentShowCity())
        if (text.toString() != formatted) text = formatted
    }

    private fun isWeatherActive(): Boolean = ControlCenterWeatherPolicy.shouldActivateWeather(
        attached = attached,
        enabled = currentShowWeatherEnabled(),
        componentVisible = componentVisible,
    )

    private fun syncActiveState() {
        if (isWeatherActive()) {
            WeatherDataRepository.subscribe(this, context)
        } else {
            WeatherDataRepository.unsubscribe(this)
            renderWeatherSnapshot(null)
        }
    }

    private fun currentShowWeatherEnabled(): Boolean =
        HookPrefs.getBoolean(ControlCenterExtraKeys.SHOW_WEATHER, false)

    private fun currentShowCity(): Boolean =
        HookPrefs.getBoolean(ControlCenterExtraKeys.SHOW_WEATHER_CITY, false)

    private fun registerPrefListener() {
        if (prefListener != null) return
        prefListener = HookPrefs.registerForKeys(setOf(ControlCenterExtraKeys.SHOW_WEATHER, ControlCenterExtraKeys.SHOW_WEATHER_CITY)) {
            val enabled = currentShowWeatherEnabled()
            val showCity = currentShowCity()
            val enabledChanged = lastEnabled != enabled
            val cityChanged = lastShowCity != showCity
            if (enabledChanged || cityChanged) {
                lastEnabled = enabled
                lastShowCity = showCity
                runOnMain {
                    if (attached) {
                        if (enabledChanged) {
                            syncActiveState()
                        } else if (enabled && cityChanged) {
                            if (isWeatherActive()) {
                                renderWeatherSnapshot(WeatherDataRepository.currentSnapshot())
                            }
                        }
                    }
                }
            }
        }
    }

    private fun unregisterPrefListener() {
        val listener = prefListener ?: return
        prefListener = null
        HookPrefs.unregisterListener(listener)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun openWeatherApp() {
        val appContext = context.applicationContext ?: context
        val intent = Intent().apply {
            component = ComponentName(
                ControlCenterWeatherPolicy.WEATHER_PACKAGE,
                ControlCenterWeatherPolicy.WEATHER_ACTIVITY,
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startViaActivityStarter(appContext, intent)) return
        val started = runCatching { appContext.startActivity(intent) }.isSuccess
        if (!started) HookHelper.log("WeatherTextView: open weather app failed")
    }

    private fun startViaActivityStarter(context: Context, intent: Intent): Boolean {
        val implManager = findClassWithLoaders(context, IMPL_MANAGER_CLASS) ?: return false
        val starterApi = findClassOrNull(STARTER_API_CLASS, implManager.classLoader)
            ?: findClassWithLoaders(context, STARTER_API_CLASS)
            ?: return false
        return runCatching {
            val starter = Reflect.callStaticMethod(implManager, "getImpl", starterApi) ?: return false
            val method = starterApi.methodsNamed("startActivity", declaredOnly = false) {
                it.parameterCount == 2 &&
                    it.parameterTypes[0] == Intent::class.java &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }.firstOrNull() ?: starter.javaClass.methods.firstOrNull {
                it.name == "startActivity" &&
                    it.parameterCount == 2 &&
                    it.parameterTypes[0] == Intent::class.java &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            if (method != null) {
                method.isAccessible = true
                method.invoke(starter, intent, true)
            } else {
                Reflect.callMethod(starter, "startActivity", intent, true)
            }
            true
        }.onFailure {
            HookHelper.log("WeatherTextView: ActivityStarter launch failed", it)
        }.getOrDefault(false)
    }

    private fun findClassWithLoaders(context: Context, className: String): Class<*>? {
        val loaders = listOfNotNull(
            context.applicationContext?.classLoader,
            context.classLoader,
            javaClass.classLoader,
            Thread.currentThread().contextClassLoader,
        ).distinct()
        for (loader in loaders) {
            findClassOrNull(className, loader)?.let { return it }
        }
        return null
    }

    private companion object {
        const val IMPL_MANAGER_CLASS = "com.miui.systemui.interfacesmanager.InterfacesImplManager"
        const val STARTER_API_CLASS = "com.android.systemui.plugins.ActivityStarter"
    }
}
