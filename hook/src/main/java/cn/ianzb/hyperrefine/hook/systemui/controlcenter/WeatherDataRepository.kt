package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.util.WeakHashMap
import java.util.concurrent.Executors

internal object WeatherDataRepository {

    private val subscribers = WeakHashMap<WeatherTextView, Boolean>()
    private var appContext: Context? = null
    private var observer: ContentObserver? = null
    private var pendingRefresh: Runnable? = null
    private var generation = 0L
    private var hasSnapshot = false
    private var latestSnapshot: ControlCenterWeatherPolicy.Snapshot? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val weatherExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HR-WeatherQuery").apply { isDaemon = true }
    }

    fun subscribe(view: WeatherTextView, context: Context) {
        val wasEmpty = subscribers.isEmpty()
        appContext = context.applicationContext ?: context
        if (subscribers.put(view, true) != null) {
            view.renderWeatherSnapshot(if (hasSnapshot) latestSnapshot else null)
            return
        }
        if (wasEmpty) {
            generation++
            hasSnapshot = false
            latestSnapshot = null
            registerObserver()
            scheduleRefresh(0L)
        }
        view.renderWeatherSnapshot(if (hasSnapshot) latestSnapshot else null)
    }

    fun unsubscribe(view: WeatherTextView) {
        if (subscribers.remove(view) == null) return
        if (subscribers.isEmpty()) {
            generation++
            hasSnapshot = false
            latestSnapshot = null
            cancelPendingRefresh()
            unregisterObserver()
        }
    }

    fun currentSnapshot(): ControlCenterWeatherPolicy.Snapshot? =
        if (hasSnapshot) latestSnapshot else null

    private fun registerObserver() {
        if (observer != null) return
        val context = appContext ?: return
        val contentObserver = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                scheduleRefresh()
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleRefresh()
            }
        }
        val registered = runCatching {
            context.contentResolver.registerContentObserver(
                Uri.parse(ControlCenterWeatherPolicy.QUERY_URI),
                true,
                contentObserver,
            )
        }.onFailure {
            HookHelper.log("WeatherDataRepository: register observer failed", it)
        }.isSuccess
        if (registered) observer = contentObserver
    }

    private fun unregisterObserver() {
        val contentObserver = observer ?: return
        observer = null
        try {
            appContext?.contentResolver?.unregisterContentObserver(contentObserver)
        } catch (_: Throwable) {
        }
    }

    private fun cancelPendingRefresh() {
        pendingRefresh?.let(mainHandler::removeCallbacks)
        pendingRefresh = null
    }

    private fun scheduleRefresh(delayMs: Long = ControlCenterWeatherPolicy.REFRESH_DEBOUNCE_MS) {
        if (subscribers.isEmpty()) return
        generation++
        cancelPendingRefresh()
        val task = Runnable {
            pendingRefresh = null
            queryWeather()
        }
        pendingRefresh = task
        mainHandler.postDelayed(task, delayMs)
    }

    private fun queryWeather() {
        if (subscribers.isEmpty()) return
        val context = appContext ?: return
        val resolver = context.contentResolver
        val requestGeneration = generation
        val handler = mainHandler
        weatherExecutor.execute {
            val snapshot = runCatching {
                resolver.query(
                    Uri.parse(ControlCenterWeatherPolicy.QUERY_URI),
                    null,
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    ControlCenterWeatherPolicy.Snapshot(
                        city = cursor.stringOrNull("city_name"),
                        description = cursor.stringOrNull("description"),
                        temperature = cursor.stringOrNull("temperature"),
                    )
                }
            }.onFailure {
                HookHelper.log("WeatherDataRepository: query failed", it)
            }.getOrNull()
            handler.post {
                if (!ControlCenterWeatherPolicy.canConsumeWeatherResult(
                        requestGeneration = requestGeneration,
                        currentGeneration = generation,
                        hasActiveSubscribers = subscribers.isNotEmpty(),
                    )
                ) {
                    return@post
                }
                hasSnapshot = true
                latestSnapshot = snapshot
                subscribers.keys.toList().forEach { it.renderWeatherSnapshot(snapshot) }
            }
        }
    }

}

private fun Cursor.stringOrNull(column: String): String? {
    val index = getColumnIndex(column)
    return if (index >= 0 && !isNull(index)) getString(index) else null
}
