package cn.ianzb.hyperrefine.hook.miuix

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap

/**
 * 为录音机播放页的提示横幅接入内置的 MIUIX 材质控制器。
 *
 * 横幅自带背景是半透明纯色（深色 #24FFFFFF、浅色 #0F000000），移除重复渐变遮罩后，
 * 下层转写文字会透出。这里复用 FilterSortView 已创建的材质配置，为横幅单独创建
 * `miuix.view.o`，材质不可用时将横幅背景合成为同色不透明兜底。
 */
internal object SoundRecorderBannerMaterial {

    private const val TIP_VIEW_ID = "tip_view_default"
    private const val TABS_ID = "text_page_tabs"
    private const val MATERIAL_INTERFACE = "miuix.view.n"
    private const val MATERIAL_CONTROLLER = "miuix.view.o"

    private val states: MutableMap<View, Any> =
        Collections.synchronizedMap(WeakHashMap())

    private val detachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) {
            v.removeOnAttachStateChangeListener(this)
            val controller = states.remove(v) ?: return
            runCatching { invokeBoolean(controller, "c", false) }
            runCatching { invokeBoolean(controller, "f", false) }
            v.background?.setAlpha(255)
        }
    }

    fun apply(root: View) {
        val banner = findByIdName(root, TIP_VIEW_ID) ?: return
        val tabs = findByIdName(root, TABS_ID) ?: return
        val existing = states[banner]
        if (existing == null) {
            val delegate = findMaterialDelegate(tabs)
            if (delegate == null) {
                applyOpaqueFallback(banner)
                return
            }
            val loader = banner.javaClass.classLoader ?: return
            val nClass = runCatching { Class.forName(MATERIAL_INTERFACE, false, loader) }.getOrNull()
            val oClass = runCatching { Class.forName(MATERIAL_CONTROLLER, false, loader) }.getOrNull()
            if (nClass == null || oClass == null) {
                applyOpaqueFallback(banner)
                return
            }
            val callback = runCatching { createCallback(nClass, banner, delegate) }.getOrNull()
            val controller = callback?.let { createController(oClass, nClass, banner, it) }
            if (controller == null) {
                applyOpaqueFallback(banner)
                return
            }
            banner.addOnAttachStateChangeListener(detachListener)
            states[banner] = controller
        }
        refresh(banner, states[banner] ?: return)
    }

    private fun refresh(banner: View, controller: Any) {
        runCatching {
            setControllerActive(controller)
            invokeBoolean(controller, "f", true)
            invokeNoArg(controller, "d")
            val requested = readBoolean(controller, REQUESTED_FIELD)
            when (requested) {
                true -> invokeNoArg(controller, "e")
                false -> invokeBoolean(controller, "c", true)
                null -> {
                    invokeBoolean(controller, "c", true)
                    invokeNoArg(controller, "e")
                }
            }
        }.onFailure { HookHelper.log("$TAG: material refresh failed", it) }
        if (banner.background?.alpha != 0) applyOpaqueFallback(banner)
    }

    private fun createCallback(nClass: Class<*>, banner: View, delegate: Any): Any {
        val handler = InvocationHandler { proxy, method, args ->
            when (method.name) {
                "a", "c", "d", "u" -> method.invoke(delegate, *(args ?: emptyArray()))
                "f" -> {
                    val enabled = args?.getOrNull(0) as? Boolean ?: false
                    banner.background?.setAlpha(if (enabled) 0 else 255)
                    null
                }
                "getBackground" -> null
                "g" -> 0
                "equals" -> proxy === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "SoundRecorderBannerMaterialCallback"
                else -> method.invoke(delegate, *(args ?: emptyArray()))
            }
        }
        return Proxy.newProxyInstance(nClass.classLoader, arrayOf(nClass), handler)
    }

    private fun createController(
        oClass: Class<*>,
        nClass: Class<*>,
        banner: View,
        callback: Any,
    ): Any? = runCatching {
        val constructor = oClass.getDeclaredConstructor(Context::class.java, View::class.java, nClass)
        constructor.isAccessible = true
        constructor.newInstance(banner.context, banner, callback)
    }.getOrNull()

    private fun findMaterialDelegate(tabs: View): Any? {
        val controller = findFieldValueByType(tabs, MATERIAL_CONTROLLER) ?: return null
        return findFieldValueByType(controller, MATERIAL_INTERFACE)
    }

    private fun findFieldValueByType(instance: Any, typeName: String): Any? {
        var current: Class<*>? = instance.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers) || field.type.name != typeName) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.get(instance)
                }.getOrNull()
                if (value != null) return value
            }
            current = current.superclass
        }
        return null
    }

    private fun setControllerActive(controller: Any) {
        val fields = allFields(controller.javaClass).filter {
            !Modifier.isStatic(it.modifiers) && it.type == Boolean::class.javaPrimitiveType
        }
        val field = fields.firstOrNull { it.name == "f" }
            ?: fields.firstOrNull { !Modifier.isFinal(it.modifiers) }
        runCatching {
            field?.isAccessible = true
            if (field != null) field.setBoolean(controller, true)
        }
    }

    private fun allFields(clazz: Class<*>): List<java.lang.reflect.Field> {
        val result = ArrayList<java.lang.reflect.Field>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            result.addAll(current.declaredFields)
            current = current.superclass
        }
        return result
    }

    private fun readBoolean(controller: Any, name: String): Boolean? {
        val field = allFields(controller.javaClass).firstOrNull {
            !Modifier.isStatic(it.modifiers) &&
                it.name == name &&
                it.type == Boolean::class.javaPrimitiveType
        } ?: return null
        return runCatching {
            field.isAccessible = true
            field.getBoolean(controller)
        }.getOrNull()
    }

    private fun invokeBoolean(instance: Any, name: String, value: Boolean) {
        instance.javaClass.getMethod(name, java.lang.Boolean.TYPE).invoke(instance, value)
    }

    private fun invokeNoArg(instance: Any, name: String) {
        instance.javaClass.getMethod(name).invoke(instance)
    }

    private fun applyOpaqueFallback(view: View) {
        val background = view.background as? GradientDrawable ?: return
        val color = runCatching { background.color?.defaultColor }.getOrNull() ?: return
        if (alphaOf(color) == 255) return
        val opaque = blendOverOpaque(color, pageBackgroundColor(view.context))
        runCatching {
            background.mutate()
            background.setColor(opaque)
            background.alpha = 255
        }
    }

    private fun pageBackgroundColor(context: Context): Int {
        val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground))
        val color = runCatching { attrs.getColor(0, 0) }.getOrDefault(0)
        attrs.recycle()
        if (alphaOf(color) == 255) return color
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) Color.BLACK else Color.WHITE
    }

    internal fun blendOverOpaque(foreground: Int, background: Int): Int {
        val alpha = alphaOf(foreground)
        if (alpha == 255) return foreground
        if (alpha == 0) return background
        val inverse = 255 - alpha
        val red = (redOf(foreground) * alpha + redOf(background) * inverse) / 255
        val green = (greenOf(foreground) * alpha + greenOf(background) * inverse) / 255
        val blue = (blueOf(foreground) * alpha + blueOf(background) * inverse) / 255
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    private fun alphaOf(color: Int): Int = (color ushr 24) and 0xFF

    private fun redOf(color: Int): Int = (color ushr 16) and 0xFF

    private fun greenOf(color: Int): Int = (color ushr 8) and 0xFF

    private fun blueOf(color: Int): Int = color and 0xFF

    private fun findByIdName(root: View, name: String): View? {
        val id = root.resources.getIdentifier(name, "id", root.context.packageName)
        return if (id == 0) null else root.findViewById(id)
    }

    private const val REQUESTED_FIELD = "i"
    private const val TAG = "SoundRecorderBannerMaterial"
}
