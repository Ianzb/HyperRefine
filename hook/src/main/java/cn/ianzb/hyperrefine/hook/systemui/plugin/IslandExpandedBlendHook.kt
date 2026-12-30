package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.Context
import android.content.res.Resources
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 展开超级岛混色同步普通悬浮通知。
 *
 * 插件 `DynamicIslandBaseContentView.updateBackgroundBg(View, boolean)` 在展开态高级材质开启时，
 * 经典磨砂路径使用 `island_element_blend_shade_*`（普通 / 实时活动三组颜色），玻璃模式使用
 * `EXPANDED_GLASS_TOKEN` 且不设置背景混色。开启后在原方法执行后读取基础系统界面
 * `com.android.systemui` 的 `notification_element_blend_headsUp_*` 颜色与模式，以两组混色覆盖该背景，
 * 经典与玻璃模式均生效；玻璃参数、非高级材质兜底路径与官方原逻辑保持。锚点缺失、资源缺失或
 * 调用失败时保持原生展开态混色，不回退或破坏原有背景。回调实时读取开关。
 */
class IslandExpandedBlendHook : BaseHook() {

    override val key: String = SuperIslandKeys.HEADS_UP_BLEND

    private val loggedErrors = ConcurrentHashMap.newKeySet<String>()
    private val installedLoaders =
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())

    @Volatile
    private var blendSource: BlendSource? = null

    override fun init() {
        val systemCl = target.classLoader
        if (systemCl == null) {
            HookHelper.log("$tag: SystemUI classLoader is null, skip")
            return
        }
        PluginLoader.register(key, systemCl) { pluginCl -> install(pluginCl) }
    }

    private fun install(pluginCl: ClassLoader) {
        synchronized(installedLoaders) {
            if (!installedLoaders.add(pluginCl)) return
        }
        val contentCls = findClassOrNull(SuperIslandPolicy.ISLAND_CONTENT_CLASS, pluginCl)
        if (contentCls == null) {
            HookHelper.log("$tag: ${SuperIslandPolicy.ISLAND_CONTENT_CLASS} not found, skip")
            return
        }
        val update = contentCls.methodOrNull(
            SuperIslandPolicy.UPDATE_BACKGROUND_BG,
            View::class.java,
            Boolean::class.javaPrimitiveType!!,
        )
        if (!SuperIslandPolicy.isUpdateBackgroundBgMethod(update)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.UPDATE_BACKGROUND_BG} signature, skip")
            return
        }
        val blurCls = findClassOrNull(SuperIslandPolicy.BLUR_COMPAT_CLASS, pluginCl)
        val setBlend = blurCls?.methodOrNull(
            SuperIslandPolicy.SET_BACKGROUND_BLEND_COLORS,
            View::class.java,
            IntArray::class.java,
            Float::class.javaPrimitiveType!!,
        )
        val materialOpened = blurCls?.methodOrNull(
            SuperIslandPolicy.GET_BACKGROUND_MATERIAL_OPENED,
            Context::class.java,
        )
        if (!SuperIslandPolicy.isSetBackgroundBlendColorsMethod(setBlend)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.SET_BACKGROUND_BLEND_COLORS} signature, skip")
            return
        }
        if (!SuperIslandPolicy.isGetBackgroundMaterialOpenedMethod(materialOpened)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.GET_BACKGROUND_MATERIAL_OPENED} signature, skip")
            return
        }
        runCatching {
            hookAfterExpandBackground(update!!, setBlend!!, materialOpened!!)
        }.onFailure { logOnce("Could not install expanded island blend sync", it) }
    }

    private fun hookAfterExpandBackground(
        update: Method,
        setBlend: Method,
        materialOpened: Method,
    ) {
        val prefKey = key
        safeAfter(update, "$tag.${update.name}") { param ->
            if (!HookPrefs.getBoolean(prefKey, false)) return@safeAfter
            val view = param.args.getOrNull(0) as? View ?: return@safeAfter
            if (view.parent == null) return@safeAfter
            val context = view.context ?: return@safeAfter
            val opened = materialOpened.invoke(null, context) as? Boolean
                ?: return@safeAfter
            if (!opened) return@safeAfter
            val source = blendSource ?: resolveBlendSource(context)?.also { blendSource = it }
                ?: return@safeAfter
            val blend = readHeadsUpBlend(source) ?: return@safeAfter
            setBlend.invoke(null, view, blend, 1.0f)
        }
    }

    private fun resolveBlendSource(context: Context): BlendSource? {
        val candidates = ArrayList<Resources>(2)
        currentApplicationResources()?.let(candidates::add)
        runCatching {
            context.createPackageContext(SuperIslandPolicy.BASE_SYSTEMUI_PACKAGE, 0).resources
        }.getOrNull()?.let(candidates::add)
        for (resources in candidates) {
            val ids = resolveIds(resources) ?: continue
            return BlendSource(resources, ids)
        }
        logOnce("SystemUI heads-up blend resources not found, keep native island blend", null)
        return null
    }

    private fun currentApplicationResources(): Resources? = runCatching {
        val app = Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Context
        app?.resources
    }.getOrNull()

    private fun resolveIds(resources: Resources): BlendIds? {
        val color1 = resources.getIdentifier(
            SuperIslandPolicy.HEADS_UP_COLOR_1,
            "color",
            SuperIslandPolicy.BASE_SYSTEMUI_PACKAGE,
        )
        val color2 = resources.getIdentifier(
            SuperIslandPolicy.HEADS_UP_COLOR_2,
            "color",
            SuperIslandPolicy.BASE_SYSTEMUI_PACKAGE,
        )
        val mode1 = resources.getIdentifier(
            SuperIslandPolicy.HEADS_UP_MODE_1,
            "integer",
            SuperIslandPolicy.BASE_SYSTEMUI_PACKAGE,
        )
        val mode2 = resources.getIdentifier(
            SuperIslandPolicy.HEADS_UP_MODE_2,
            "integer",
            SuperIslandPolicy.BASE_SYSTEMUI_PACKAGE,
        )
        if (color1 == 0 || color2 == 0 || mode1 == 0 || mode2 == 0) return null
        return BlendIds(color1, color2, mode1, mode2)
    }

    private fun readHeadsUpBlend(source: BlendSource): IntArray? = try {
        val resources = source.resources
        intArrayOf(
            resources.getColor(source.ids.color1, null),
            resources.getInteger(source.ids.mode1),
            resources.getColor(source.ids.color2, null),
            resources.getInteger(source.ids.mode2),
        )
    } catch (t: Throwable) {
        logOnce("Could not read SystemUI heads-up blend values, keep native island blend", t)
        null
    }

    private fun logOnce(label: String, error: Throwable?) {
        if (loggedErrors.add(label)) {
            if (error == null) HookHelper.log("$tag: $label") else HookHelper.log("$tag: $label", error)
        }
    }

    private class BlendIds(
        val color1: Int,
        val color2: Int,
        val mode1: Int,
        val mode2: Int,
    )

    private class BlendSource(
        val resources: Resources,
        val ids: BlendIds,
    )
}
