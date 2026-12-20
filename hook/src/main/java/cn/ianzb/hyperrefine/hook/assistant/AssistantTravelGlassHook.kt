package cn.ianzb.hyperrefine.hook.assistant

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewOutlineProvider
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.glass.HyperLightGlass
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负一屏出行助手卡片柔光玻璃。
 *
 * 出行卡片（`TravelCardView`）的当前行程 / 临近行程卡片，以及授权提示卡片
 * （`TravelCardViewAssistant` / `TravelCardViewIncomplete`）共用纯色半透明底
 * `pa_travel_current_view_background_color`。开启后在这些卡片 inflate 完成及深浅色切换时：
 * 1. 先向 [HyperLightGlass] 登记 `APP_VAULT` 场景；
 * 2. 调用负一屏官方 `GlassEffectUtil.e(view, GlassEffectUtil.c())` 套用系统柔光玻璃；
 * 3. 把卡片自身底色改为透明，保留官方 `i6.b` 圆角轮廓与裁剪，内部胶囊 / 天气 / 按钮不变。
 *
 * 能力判定沿用负一屏官方玻璃路径：`miuix.core.util.m.f()`（背景模糊与 bionic 材质支持）、
 * 系统背景模糊开关 `background_blur_enable` 与高级材质开关 `material_style`。任一不满足或
 * 官方 API 解析失败时保持原背景不变。
 *
 * 目标进程：`com.miui.personalassistant`。
 */
class AssistantTravelGlassHook : BaseHook() {

    override val key: String = AssistantKeys.TRAVEL_GLASS

    private val logCount = AtomicInteger(0)
    private val failureCount = AtomicInteger(0)
    private val unavailableLogged = AtomicBoolean(false)
    private val surfaces = WeakHashMap<View, Int>()

    @Volatile
    private var api: GlassApi? = null

    override fun init() {
        val loader = target.classLoader ?: return
        val resolved = resolveApi(loader)
        if (resolved == null) {
            HookHelper.log("$tag: travel glass API unavailable")
            return
        }
        api = resolved

        var hooked = 0
        for (className in CARD_CLASSES) {
            val clazz = Reflect.findClassIfExists(className, loader) ?: continue
            val method = Reflect.findMethodIfExists(clazz, "onFinishInflate") ?: continue
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    if (Looper.myLooper() != Looper.getMainLooper()) return@hookAfter
                    val root = param.thisObject as? View ?: return@hookAfter
                    applyRoot(root)
                }
                hooked++
            }.onFailure { failure("hook ${clazz.name}.onFinishInflate", it) }
        }

        val container = Reflect.findClassIfExists(CONTAINER_CLASS, loader)
        val configChanged = container?.let {
            Reflect.findMethodIfExists(it, "onConfigurationChanged", Configuration::class.java)
        }
        if (configChanged != null) {
            runCatching {
                HookHelper.hookAfter(configChanged) { param ->
                    if (Looper.myLooper() != Looper.getMainLooper()) return@hookAfter
                    val configuration = param.args.firstOrNull() as? Configuration ?: return@hookAfter
                    refreshAll(nightModeOf(configuration.uiMode))
                }
                hooked++
            }.onFailure { failure("hook ${container.name}.onConfigurationChanged", it) }
        }

        if (hooked == 0) {
            HookHelper.log("$tag: no travel card target resolved")
            return
        }
        HookHelper.log("$tag: installed on $hooked targets")
    }

    private fun applyRoot(root: View) {
        if (!HookPrefs.getBoolean(key, false)) return
        val resolved = api ?: return
        for (name in SURFACE_IDS) {
            val id = resolveId(root, name) ?: continue
            val surface = root.findViewById<View>(id) ?: continue
            applySurface(surface, nightModeOf(surface.resources.configuration.uiMode), resolved)
        }
    }

    private fun refreshAll(nightMode: Int) {
        if (!HookPrefs.getBoolean(key, false)) return
        val resolved = api ?: return
        val views = surfaces.keys.toList()
        for (view in views) {
            if (!view.isAttachedToWindow) continue
            applySurface(view, nightMode, resolved)
        }
    }

    private fun applySurface(view: View, nightMode: Int, resolved: GlassApi) {
        if (!HookPrefs.getBoolean(key, false)) return
        if (Looper.myLooper() != Looper.getMainLooper()) return
        val stored = surfaces[view]
        if (!shouldReapply(stored, nightMode, isTransparentBackground(view))) return
        if (!canPreserveOutline(view.clipToOutline, view.outlineProvider === ViewOutlineProvider.BACKGROUND)) return
        val supported = resolved.isSupported()
        if (!supported) {
            noteUnavailable()
            return
        }
        val resolvedBlurring = systemSetting(view, "background_blur_enable", 0) == 1
        val materialStyle = systemSetting(view, "material_style", -1) == 1
        if (!canApplyGlass(supported = supported, blurEnabled = resolvedBlurring, materialStyleEnabled = materialStyle)) {
            noteUnavailable()
            return
        }
        val token = resolved.token() ?: return
        val name = resourceName(view)
        runCatching {
            HyperLightGlass.manage(view, HyperLightGlass.Scene.APP_VAULT)
            try {
                resolved.apply(view, token)
            } catch (error: Throwable) {
                HyperLightGlass.release(view)
                throw error
            }
            view.setBackgroundColor(Color.TRANSPARENT)
            surfaces[view] = nightMode
            if (logCount.getAndIncrement() == 0) {
                HookHelper.log("$tag: glass applied to $name")
            }
        }.onFailure { failure("apply glass to $name", it) }
    }

    private fun resolveId(root: View, name: String): Int? = runCatching {
        root.resources.getIdentifier(name, "id", target.packageName)
    }.getOrNull()?.takeIf { it != 0 }

    private fun resourceName(view: View): String =
        runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault("view#${view.id}")

    private fun systemSetting(view: View, name: String, default: Int): Int = runCatching {
        Settings.Secure.getInt(view.context.contentResolver, name, default)
    }.getOrDefault(default)

    private fun isTransparentBackground(view: View): Boolean {
        val background = view.background as? ColorDrawable ?: return false
        return background.color == Color.TRANSPARENT
    }

    private fun noteUnavailable() {
        if (unavailableLogged.compareAndSet(false, true)) {
            HookHelper.log("$tag: system glass unavailable or disabled, keeping original background")
        }
    }

    private fun failure(stage: String, error: Throwable) {
        if (failureCount.getAndIncrement() < 3) {
            HookHelper.log("$tag: $stage failed", error)
        }
    }

    private class GlassApi(
        private val supported: Method,
        private val token: Method,
        private val apply: Method,
    ) {
        fun isSupported(): Boolean = runCatching { supported.invoke(null) == true }.getOrDefault(false)

        fun token(): Any? = runCatching { token.invoke(null) }.getOrNull()

        fun apply(view: View, token: Any) {
            apply.invoke(null, view, token)
        }
    }

    companion object {
        internal const val SURFACE_CURRENT = "travel_current_travel_view"
        internal const val SURFACE_NEAR = "travel_near_travel_view"
        internal const val SURFACE_BIND_TIP = "travel_bind_account_tip_view"
        internal val SURFACE_IDS = listOf(SURFACE_CURRENT, SURFACE_NEAR, SURFACE_BIND_TIP)

        internal fun canApplyGlass(
            supported: Boolean,
            blurEnabled: Boolean,
            materialStyleEnabled: Boolean,
        ): Boolean = supported && blurEnabled && materialStyleEnabled

        internal fun canPreserveOutline(clipToOutline: Boolean, backgroundOutline: Boolean): Boolean =
            clipToOutline && !backgroundOutline

        internal fun shouldReapply(
            storedNightMode: Int?,
            currentNightMode: Int,
            transparentBackground: Boolean,
        ): Boolean = storedNightMode == null ||
            storedNightMode != currentNightMode ||
            !transparentBackground

        internal fun nightModeOf(uiMode: Int): Int = uiMode and Configuration.UI_MODE_NIGHT_MASK

        private fun resolveApi(loader: ClassLoader): GlassApi? {
            if (!hasNativeViewApi()) return null
            val utils = Reflect.findClassIfExists(GLASS_UTIL, loader) ?: return null
            val capability = Reflect.findClassIfExists(CAPABILITY, loader) ?: return null
            val supported = Reflect.findMethodIfExists(capability, "f")
                ?.takeIf {
                    Modifier.isStatic(it.modifiers) &&
                        it.parameterCount == 0 &&
                        it.returnType == Boolean::class.javaPrimitiveType
                }
                ?: return null
            val token = Reflect.findMethodIfExists(utils, "c")
                ?.takeIf {
                    Modifier.isStatic(it.modifiers) &&
                        it.parameterCount == 0 &&
                        !it.returnType.isPrimitive
                }
                ?: return null
            val apply = Reflect.findMethodIfExists(utils, "e", View::class.java, token.returnType)
                ?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE }
                ?: return null
            return GlassApi(supported, token, apply)
        }

        private fun hasNativeViewApi(): Boolean {
            val int = Int::class.javaPrimitiveType!!
            return listOf(
                runCatching { View::class.java.getMethod("setMiBackgroundBlurMode", int) },
                runCatching { View::class.java.getMethod("setMiViewBlurMode", int) },
                runCatching { View::class.java.getMethod("setMiViewMaterialType", int) },
                runCatching { View::class.java.getMethod("setMiGlassBlurRadius", int, int) },
                runCatching { View::class.java.getMethod("setMiGlass", FloatArray::class.java) },
            ).all { it.isSuccess }
        }

        private const val GLASS_UTIL = "com.miui.personalassistant.homepage.utils.o"
        private const val CAPABILITY = "miuix.core.util.m"
        private const val CONTAINER_CLASS =
            "com.miui.personalassistant.homepage.travel.view.TravelCardViewContainer"
        private val CARD_CLASSES = listOf(
            "com.miui.personalassistant.homepage.travel.view.TravelCardView",
            "com.miui.personalassistant.homepage.travel.view.TravelCardViewAssistant",
            "com.miui.personalassistant.homepage.travel.view.TravelCardViewIncomplete",
        )
    }
}
