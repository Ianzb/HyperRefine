package cn.ianzb.hyperrefine.hook.glass

import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.graphics.Point
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.EnumMap
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** HyperLight SFG v1. Only views explicitly registered by a material owner are intercepted. */
object HyperLightGlass {
    enum class Scene(val key: String) {
        DEFAULT("default"), NOTIFICATION("default"), LOCKSCREEN("lockscreen"), AOD("aod"),
        PIN_KEY("pin_key"), HEADS_UP("heads_up"), VOLUME("volume"), APP_VAULT("app_vault"),
        SIDEBAR("sidebar"), VIDEO("sidebar_video"), GAME("sidebar_game"),
    }

    enum class Tint { NONE, NOTIFICATION, CONTROL_CENTER_OFF }

    private enum class Property(val setter: String, vararg val types: Class<*>) {
        GLASS_BLUR("setMiGlassBlurRadius", Integer.TYPE, Integer.TYPE),
        BG_BLUR("setMiBackgroundBlurRadius", Integer.TYPE),
        BLEND("setMiBackgroundBlendColors", IntArray::class.java, java.lang.Float.TYPE),
        BLEND_POINTS("setMiBackgroundBlendColors", ArrayList::class.java),
        GLASS("setMiGlass", FloatArray::class.java),
    }

    private class Material(var scene: Scene, var tint: Tint, var keepZero: Boolean, var preserveNative: Boolean) {
        val original = EnumMap<Property, Array<Any?>>(Property::class.java)
        var appliedGlass: FloatArray? = null
        var tagged = false
        var writing = false
    }

    private class Snapshot(val data: Bundle, val offsets: FloatArray, val base: FloatArray) {
        val active = data.getBoolean("soft_glass_enabled") && !data.getBoolean("liquid_glass_enabled")
        val revision = data.getLong("revision")
        val version = data.getInt("hl_version_code")
        val scene = data.getBundle("scene_brightness") ?: Bundle.EMPTY
        val unify = data.getBoolean("unify_enabled")
        val mask = data.getLong("slot_mask", 0x0000001FFFFFC4FFL)
        val materialActive = data.getBoolean("material_active")
        val glassPercent = data.getInt("glass_blur_percent", 100)
        val backgroundPercent = data.getInt("background_blur_percent", 100)
        val notificationTint = data.getBundle("tint_notification")
        val controlCenterTint = data.getBundle("tint_cc_off")
    }

    private const val SLOT_COUNT = 42
    private const val EXTERNAL_TAG = 0x484C5347
    private val endpoint = Uri.parse("content://com.kiminonawa.HyperLight.provider.softglass")
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val views = WeakHashMap<View, Material>()
    private val methods = EnumMap<Property, Method>(Property::class.java)
    private var started = false
    private var settersInstalled = false
    @Volatile private var snapshot: Snapshot? = null

    fun manage(
        view: View,
        scene: Scene,
        tint: Tint = Tint.NONE,
        keepZero: Boolean = false,
        preserveNative: Boolean = false,
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        start(view.context)
        if (!settersInstalled) {
            settersInstalled = true
            installSetters()
        }
        val current = views.getOrPut(view) { Material(scene, tint, keepZero, preserveNative) }
        if (current.scene != scene || current.tint != tint || current.keepZero != keepZero ||
            current.preserveNative != preserveNative
        ) {
            current.appliedGlass = null
        }
        current.scene = scene
        current.tint = tint
        current.keepZero = keepZero
        current.preserveNative = preserveNative
        mark(view, current, snapshot?.active == true && methods.containsKey(Property.GLASS))
    }

    fun release(view: View) {
        views.remove(view)?.let { mark(view, it, false) }
    }

    private fun start(context: Context) {
        if (started) return
        started = true
        val resolver = (context.applicationContext ?: context).contentResolver
        val identity = Bundle().apply {
            putString("client_package", "cn.ianzb.hyperrefine")
            putString("client_name", "HyperRefine")
            putString("client_process", Application.getProcessName())
        }
        val refresh = object : Runnable {
            private var pending = false
            private var running = false

            override fun run() {
                if (running) {
                    pending = true
                    return
                }
                running = true
                worker.execute {
                    val next = runCatching {
                        resolver.call(endpoint, "get_snapshot", null, identity)?.let(::decode)
                    }.getOrNull()
                    main.post {
                        running = false
                        update(next)
                        if (pending) {
                            pending = false
                            main.removeCallbacks(this)
                            main.post(this)
                        }
                    }
                }
            }
        }
        runCatching {
            resolver.registerContentObserver(Uri.withAppendedPath(endpoint, "snapshot"), false,
                object : ContentObserver(main) {
                    override fun onChange(selfChange: Boolean) {
                        main.removeCallbacks(refresh)
                        main.post(refresh)
                    }
                },
            )
        }
        main.post(refresh)
    }

    private fun decode(data: Bundle): Snapshot? {
        if (data.getInt("api_version") != 1) return null
        val offsets = data.getFloatArray("slot_offsets") ?: return null
        val base = data.getFloatArray("unified_base_params") ?: return null
        if (offsets.size != SLOT_COUNT || base.size != SLOT_COUNT ||
            !offsets.all(Float::isFinite) || !base.all(Float::isFinite)
        ) return null
        return Snapshot(data, offsets, base)
    }

    private fun update(next: Snapshot?) {
        val previous = snapshot
        if (previous == null && next == null) return
        if (previous != null && next != null && previous.revision == next.revision &&
            previous.version == next.version && previous.active == next.active
        ) return
        snapshot = next
        if (previous?.active != next?.active || previous?.version != next?.version) {
            HookHelper.log("HyperLight SFG: active=${next?.active == true}, provider=${next?.version ?: 0}")
        }
        for ((view, material) in views.toList()) {
            material.appliedGlass = null
            mark(view, material, snapshot?.active == true && methods.containsKey(Property.GLASS))
            for ((property, args) in material.original.toMap()) {
                runCatching { methods[property]?.invoke(view, *args) }
                    .onFailure { HookHelper.log("HyperLight SFG: refresh ${property.setter} failed", it) }
            }
        }
    }

    private fun mark(view: View, material: Material, active: Boolean) {
        if (active) {
            if (view.getTag(EXTERNAL_TAG) != true) {
                view.setTag(EXTERNAL_TAG, true)
                material.tagged = true
            }
        } else if (material.tagged) {
            view.setTag(EXTERNAL_TAG, null)
            material.tagged = false
        }
    }

    private fun installSetters() {
        for (property in Property.entries) {
            runCatching {
                val method = View::class.java.getDeclaredMethod(property.setter, *property.types)
                    .apply { isAccessible = true }
                HookHelper.intercept(method, priority = XposedInterface.PRIORITY_HIGHEST) { chain ->
                    val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                    if (Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
                    val material = views[view] ?: return@intercept chain.proceed()
                    if (material.writing) return@intercept chain.proceed()
                    val original = chain.args.toTypedArray()
                    when (val value = original[0]) {
                        is FloatArray -> original[0] = value.copyOf()
                        is IntArray -> original[0] = value.copyOf()
                        is ArrayList<*> -> original[0] = ArrayList(value)
                    }
                    material.original[property] = original
                    // Keep the conflict tag for native active tokens as well, so neither side
                    // can replace the host's white overlay with the unified neutral glass base.
                    if (material.preserveNative) return@intercept chain.proceed()
                    val state = snapshot?.takeIf { it.active && material.tagged } ?: return@intercept chain.proceed()
                    val tuned = tune(view, property, original, material, state)
                    if (tuned == null) {
                        if (property == Property.GLASS) material.appliedGlass = null
                        return@intercept chain.proceed()
                    }
                    if (property == Property.GLASS) {
                        val params = tuned[0] as FloatArray
                        if (method.returnType == Void.TYPE && material.appliedGlass?.contentEquals(params) == true) {
                            return@intercept null
                        }
                        val result = chain.proceed(tuned)
                        material.appliedGlass = params
                        return@intercept result
                    }
                    material.writing = true
                    try {
                        chain.proceed(tuned)
                    } finally {
                        material.writing = false
                    }
                }
                methods[property] = method
            }
        }
    }

    private fun tune(view: View, property: Property, args: Array<Any?>, material: Material, s: Snapshot): Array<Any?>? =
        when (property) {
            Property.GLASS -> (args[0] as? FloatArray)?.takeIf { it.size == SLOT_COUNT }
                ?.let { arrayOf(tuneGlass(it, material, s, lightBackground(view))) }
            Property.GLASS_BLUR -> args.map { value ->
                val radius = value as Int
                when {
                    s.glassPercent == 0 || (material.keepZero && radius == 0) -> 0
                    s.glassPercent == 100 -> radius
                    else -> (radius * (s.glassPercent / 100f)).let(Math::round).coerceAtLeast(1)
                }
            }.toTypedArray()
            Property.BG_BLUR -> arrayOf((args[0] as Int).let { (it * (s.backgroundPercent / 100f)).toInt() })
            Property.BLEND -> {
                val tint = tint(material, s)
                val colors = args[0] as? IntArray
                if (tint == null || colors == null) null
                else arrayOf(IntArray(colors.size) { blend(colors[it], tint) }, args[1])
            }
            Property.BLEND_POINTS -> {
                val tint = tint(material, s)
                val colors = args[0] as? ArrayList<*>
                if (tint == null || colors == null || colors.any { it !is Point }) null
                else arrayOf(colors.mapTo(ArrayList(colors.size)) {
                    val point = it as Point
                    Point(blend(point.x, tint), point.y)
                })
            }
        }

    @Suppress("DEPRECATION")
    private fun lightBackground(view: View): Boolean =
        ((view.windowSystemUiVisibility or view.systemUiVisibility) and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) != 0

    private fun tuneGlass(original: FloatArray, material: Material, s: Snapshot, light: Boolean): FloatArray {
        val base = if (s.unify) s.base else original
        val tuned = base.copyOf()
        if (s.materialActive) {
            for (i in tuned.indices) if (((s.mask ushr i) and 1L) != 0L) {
                tuned[i] = offset(base[i], s.offsets[i])
            }
        }
        val brightness = s.scene.getFloat(material.scene.key, when (material.scene) {
            Scene.DEFAULT, Scene.NOTIFICATION -> s.offsets[34]
            Scene.GAME -> -0.5f
            else -> 0f
        })
        tuned[34] = when (material.scene) {
            Scene.DEFAULT, Scene.NOTIFICATION -> offset(base[34], brightness)
            Scene.LOCKSCREEN, Scene.AOD -> brightness + if (s.unify) s.scene.getFloat("offset_lockscreen", 0.48f) else 0f
            Scene.PIN_KEY -> if (brightness == 0f) tuned[34] + s.scene.getFloat("offset_pin_key_fallback", 1f)
                else brightness + if (s.unify) s.scene.getFloat("offset_lockscreen", 0.48f) else 0f
            Scene.HEADS_UP -> brightness + s.scene.getFloat("offset_heads_up", 0.2f)
            Scene.VOLUME -> brightness + s.scene.getFloat("offset_volume", 0.3f)
            else -> brightness + if (s.unify) s.scene.getFloat("offset_side_panel", 0.6f) else 0f
        }
        if (light && s.scene.getBoolean("auto_enabled") &&
            material.scene in adaptiveBrightnessScenes
        ) {
            tuned[34] -= s.scene.getFloat("auto_darken", 0.3f)
        }
        tint(material, s)?.let {
            val color = it.getInt("color")
            val strength = it.getFloat("strength").coerceIn(0f, 1f)
            for (channel in 0..2) {
                val component = (color ushr (16 - 8 * channel)) and 255
                tuned[11 + channel] = mix(tuned[11 + channel], component / 255f, strength)
            }
            tuned[15] = mix(tuned[15], 0f, strength)
            tuned[16] = mix(tuned[16], 1f, strength)
        }
        return tuned
    }

    private fun tint(material: Material, s: Snapshot): Bundle? = when (material.tint) {
        Tint.NOTIFICATION -> s.notificationTint
        Tint.CONTROL_CENTER_OFF -> s.controlCenterTint
        Tint.NONE -> null
    }?.takeIf { it.getBoolean("enabled") && it.getFloat("strength") > 0f }

    private fun blend(color: Int, tint: Bundle): Int {
        val target = tint.getInt("color") or 0xff000000.toInt()
        val strength = tint.getFloat("strength").coerceIn(0f, 1f)
        var out = 0
        for (shift in 0..24 step 8) {
            val a = (color ushr shift) and 255
            val b = (target ushr shift) and 255
            out = out or (Math.round(mix(a.toFloat(), b.toFloat(), strength)) shl shift)
        }
        return out
    }

    private fun offset(base: Float, adjustment: Float) =
        if (base == 0f) adjustment else base * (1f + adjustment / 10f)

    private fun mix(a: Float, b: Float, amount: Float) = a + (b - a) * amount

    private val adaptiveBrightnessScenes = setOf(Scene.DEFAULT, Scene.NOTIFICATION, Scene.VOLUME)
}
