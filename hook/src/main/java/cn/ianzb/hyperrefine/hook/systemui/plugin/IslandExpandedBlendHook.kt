package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 超级岛展开态与大岛背景混色同步普通悬浮通知。
 *
 * 插件 `DynamicIslandBaseContentView.updateBackgroundBg(View, boolean)` 在高级材质开启时给展开态应用
 * 经典磨砂或玻璃材质；手机端大岛（`BigIsland` / `ShowOnceBigIsland`）的容器背景固定为黑色，不走该材质。
 * 开启后在原方法执行后读取基础系统界面 `com.android.systemui` 的
 * `notification_element_blend_headsUp_*` 颜色与模式，清除原生展开态混色后以两组混色覆盖该背景；
 * 并在 `IslandPropertyUpdater.updateContainer` 更新大岛时，把大岛容器交给插件原生
 * `updateBackgroundBg` 应用当前经典/玻璃材质后写入同一组混色，同时保留插件原生的大岛轮廓裁剪。
 * 经典与玻璃模式均生效；玻璃参数、非高级材质兜底路径与官方原逻辑保持。锚点缺失、资源缺失或
 * 调用失败时保持原生外观，不回退或破坏原有背景。回调实时读取开关。
 */
class IslandExpandedBlendHook : BaseHook() {

    override val key: String = SuperIslandKeys.HEADS_UP_BLEND

    private val loggedErrors = ConcurrentHashMap.newKeySet<String>()
    private val installedLoaders =
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())
    private val styledContainers =
        Collections.synchronizedMap(WeakHashMap<View, StyledContainer>())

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
        val clearBlend = blurCls?.methodOrNull(
            SuperIslandPolicy.CLEAR_BACKGROUND_BLEND_COLOR,
            View::class.java,
        )?.takeIf { SuperIslandPolicy.isClearBackgroundBlendColorMethod(it) }
        if (!SuperIslandPolicy.isSetBackgroundBlendColorsMethod(setBlend)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.SET_BACKGROUND_BLEND_COLORS} signature, skip")
            return
        }
        if (!SuperIslandPolicy.isGetBackgroundMaterialOpenedMethod(materialOpened)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.GET_BACKGROUND_MATERIAL_OPENED} signature, skip")
            return
        }
        if (clearBlend == null) {
            logOnce(
                "${SuperIslandPolicy.CLEAR_BACKGROUND_BLEND_COLOR} unavailable, sync blend without clearing",
                null,
            )
        }
        runCatching {
            hookAfterExpandBackground(update!!, setBlend!!, clearBlend, materialOpened!!)
        }.onSuccess {
            HookHelper.log("$tag: expanded island blend sync hook installed")
        }.onFailure { logOnce("Could not install expanded island blend sync", it) }
        runCatching {
            hookAfterBigIslandContainer(pluginCl, contentCls, update!!, setBlend!!, clearBlend, materialOpened!!)
        }.onFailure { logOnce("Could not install big island blend sync", it) }
    }

    private fun hookAfterExpandBackground(
        update: Method,
        setBlend: Method,
        clearBlend: Method?,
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
            val blend = readBlend(context) ?: return@safeAfter
            applyBlend(view, blend, clearBlend, setBlend)
        }
    }

    private fun hookAfterBigIslandContainer(
        pluginCl: ClassLoader,
        contentCls: Class<*>,
        updateBackgroundBg: Method,
        setBlend: Method,
        clearBlend: Method?,
        materialOpened: Method,
    ) {
        if (clearBlend == null) {
            logOnce("Clear blend unavailable, skip big island blend sync", null)
            return
        }
        val updaterCls = findClassOrNull(SuperIslandPolicy.ISLAND_UPDATER_CLASS, pluginCl)
        if (updaterCls == null) {
            logOnce("${SuperIslandPolicy.ISLAND_UPDATER_CLASS} not found, skip big island blend sync", null)
            return
        }
        val propsCls = findClassOrNull(SuperIslandPolicy.ISLAND_ANIM_PROPERTIES_CLASS, pluginCl)
        if (propsCls == null) {
            logOnce("${SuperIslandPolicy.ISLAND_ANIM_PROPERTIES_CLASS} not found, skip big island blend sync", null)
            return
        }
        val updateContainer = updaterCls.methodOrNull(SuperIslandPolicy.UPDATE_CONTAINER, propsCls)
        if (!SuperIslandPolicy.isPublicMethodSignature(
                updateContainer,
                SuperIslandPolicy.UPDATE_CONTAINER,
                listOf(SuperIslandPolicy.ISLAND_ANIM_PROPERTIES_CLASS),
                SuperIslandPolicy.RETURN_VOID,
            )
        ) {
            logOnce("Unexpected ${SuperIslandPolicy.UPDATE_CONTAINER} signature, skip big island blend sync", null)
            return
        }
        val viewField = updaterCls.fieldOrNull(SuperIslandPolicy.UPDATER_VIEW_FIELD)
        if (viewField == null || viewField.type.name != SuperIslandPolicy.ISLAND_CONTENT_CLASS) {
            logOnce("Unexpected updater view field, skip big island blend sync", null)
            return
        }
        val getState = contentCls.methodOrNull(SuperIslandPolicy.GET_STATE)
        if (!SuperIslandPolicy.isPublicMethodSignature(
                getState,
                SuperIslandPolicy.GET_STATE,
                emptyList(),
                SuperIslandPolicy.ISLAND_STATE_CLASS,
            )
        ) {
            logOnce("Unexpected ${SuperIslandPolicy.GET_STATE} signature, skip big island blend sync", null)
            return
        }
        val getContainer = contentCls.methodOrNull(SuperIslandPolicy.GET_CONTAINER)
        if (!SuperIslandPolicy.isPublicMethodSignature(
                getContainer,
                SuperIslandPolicy.GET_CONTAINER,
                emptyList(),
                SuperIslandPolicy.PARAM_FRAME_LAYOUT,
            )
        ) {
            logOnce("Unexpected ${SuperIslandPolicy.GET_CONTAINER} signature, skip big island blend sync", null)
            return
        }
        val getFakeContainer = contentCls.methodOrNull(SuperIslandPolicy.GET_FAKE_CONTAINER)
            ?.takeIf {
                SuperIslandPolicy.isPublicMethodSignature(
                    it,
                    SuperIslandPolicy.GET_FAKE_CONTAINER,
                    emptyList(),
                    SuperIslandPolicy.PARAM_FRAME_LAYOUT,
                )
            }
        val blurCls = findClassOrNull(SuperIslandPolicy.BLUR_COMPAT_CLASS, pluginCl)
        val setViewBlurMode = blurCls?.methodOrNull(
            SuperIslandPolicy.SET_VIEW_BLUR_MODE,
            View::class.java,
            Int::class.javaPrimitiveType!!,
        )
        if (!SuperIslandPolicy.isSetViewBlurModeMethod(setViewBlurMode)) {
            logOnce("Unexpected ${SuperIslandPolicy.SET_VIEW_BLUR_MODE} signature, skip big island blend sync", null)
            return
        }
        val styleCls = findClassOrNull(SuperIslandPolicy.BACKGROUND_STYLE_CLASS, pluginCl)
        val clearBionicsMaterial = styleCls?.methodOrNull(
            SuperIslandPolicy.CLEAR_BIONICS_MATERIAL,
            View::class.java,
        )
        if (!SuperIslandPolicy.isClearBionicsMaterialMethod(clearBionicsMaterial)) {
            logOnce("Unexpected ${SuperIslandPolicy.CLEAR_BIONICS_MATERIAL} signature, skip big island blend sync", null)
            return
        }
        val bionicsActive = styleCls?.methodOrNull(
            SuperIslandPolicy.BIONICS_ACTIVE,
            Context::class.java,
        )?.takeIf {
            SuperIslandPolicy.isPublicMethodSignature(
                it,
                SuperIslandPolicy.BIONICS_ACTIVE,
                listOf(SuperIslandPolicy.PARAM_CONTEXT),
                SuperIslandPolicy.RETURN_BOOLEAN,
            )
        }
        val defaultBackgroundRes = runCatching {
            val rDrawable = findClassOrNull(SuperIslandPolicy.PLUGIN_DRAWABLE_R_CLASS, pluginCl)
                ?: return@runCatching null
            rDrawable.getDeclaredField(SuperIslandPolicy.DEFAULT_ISLAND_BACKGROUND).getInt(null)
        }.getOrNull()?.takeIf { it != 0 }
        val targets = BigIslandSyncTargets(
            updateContainer = updateContainer!!,
            getState = getState!!,
            getContainer = getContainer!!,
            getFakeContainer = getFakeContainer,
            updateBackgroundBg = updateBackgroundBg,
            setBlend = setBlend,
            clearBlend = clearBlend,
            materialOpened = materialOpened,
            setViewBlurMode = setViewBlurMode!!,
            clearBionicsMaterial = clearBionicsMaterial!!,
            bionicsActive = bionicsActive,
            defaultBackgroundRes = defaultBackgroundRes,
        )
        safeAfter(targets.updateContainer, "$tag.${targets.updateContainer.name}") { param ->
            val updater = param.thisObject ?: return@safeAfter
            val contentView = Reflect.getObjectField(updater, SuperIslandPolicy.UPDATER_VIEW_FIELD) as? View
                ?: return@safeAfter
            val container = resolveBigIslandContainer(contentView, targets) ?: return@safeAfter
            val state = runCatching { targets.getState.invoke(contentView) }.getOrNull()
            if (!SuperIslandPolicy.isBigIslandStateName(state?.javaClass?.name)) {
                restoreStyledContainer(container, targets)
                return@safeAfter
            }
            if (!HookPrefs.getBoolean(key, false)) {
                restoreStyledContainer(container, targets)
                return@safeAfter
            }
            val context = contentView.context ?: return@safeAfter
            val opened = runCatching { targets.materialOpened.invoke(null, context) as? Boolean }
                .getOrNull() ?: false
            if (!opened) {
                restoreStyledContainer(container, targets)
                return@safeAfter
            }
            if (container.parent == null) {
                restoreStyledContainer(container, targets)
                return@safeAfter
            }
            val glass = targets.bionicsActive?.let { method ->
                runCatching { method.invoke(null, context) as? Boolean }.getOrNull() ?: false
            } ?: false
            val current = styledContainers[container]
            if (current != null && current.glass == glass) {
                // 官方实时活动大岛每帧可能重建容器背景，保持大岛材质背景透明。
                if (container.background != null) container.background = null
                return@safeAfter
            }
            val blend = readBlend(context) ?: return@safeAfter
            if (current != null) restoreStyledContainer(container, targets)
            styleBigIslandContainer(contentView, container, context, glass, blend, targets)
        }
        HookHelper.log("$tag: big island container blend sync hook installed")
    }

    private fun resolveBigIslandContainer(contentView: View, targets: BigIslandSyncTargets): View? {
        val container = runCatching { targets.getContainer.invoke(contentView) as? View }.getOrNull()
        if (container != null) return container
        return targets.getFakeContainer?.let {
            runCatching { it.invoke(contentView) as? View }.getOrNull()
        }
    }

    private fun styleBigIslandContainer(
        contentView: View,
        container: View,
        context: Context,
        glass: Boolean,
        blend: IntArray,
        targets: BigIslandSyncTargets,
    ) {
        val fallbackBackground = container.background
        val savedOutline = container.outlineProvider
        val savedClipToOutline = container.clipToOutline
        try {
            targets.updateBackgroundBg.invoke(contentView, container, false)
            applyBlend(container, blend, targets.clearBlend, targets.setBlend)
            container.background = null
        } catch (failure: Throwable) {
            logOnce("Could not apply big island material or blend", failure)
            resetContainerStyle(container, context, targets, fallbackBackground)
            container.background = fallbackBackground
            return
        } finally {
            // 插件可能在改写轮廓后抛错，正常与失败路径都要恢复展开动画裁剪。
            container.outlineProvider = savedOutline
            container.clipToOutline = savedClipToOutline
        }
        styledContainers[container] = StyledContainer(glass, fallbackBackground)
        logOnce("big island container blend sync applied (glass=$glass)", null)
    }

    private fun restoreStyledContainer(container: View, targets: BigIslandSyncTargets) {
        val record = styledContainers.remove(container) ?: return
        val context = container.context ?: return
        resetContainerStyle(container, context, targets, record.fallbackBackground)
    }

    private fun resetContainerStyle(
        container: View,
        context: Context,
        targets: BigIslandSyncTargets,
        fallbackBackground: Drawable?,
    ) {
        runCatching { targets.clearBlend.invoke(null, container) }
            .onFailure { logOnce("Could not clear big island blend on restore", it) }
        runCatching { targets.setViewBlurMode.invoke(null, container, 0) }
            .onFailure { logOnce("Could not reset big island blur mode", it) }
        runCatching { targets.clearBionicsMaterial.invoke(null, container) }
            .onFailure { logOnce("Could not clear big island material", it) }
        if (container.background == null) {
            val restored = runCatching {
                targets.defaultBackgroundRes?.let { context.getDrawable(it) }
            }.getOrNull() ?: fallbackBackground
            if (restored != null) container.background = restored
        }
    }

    private fun readBlend(context: Context): IntArray? {
        val source = blendSource ?: resolveBlendSource(context)?.also { blendSource = it }
            ?: return null
        return readHeadsUpBlend(source)
    }

    private fun applyBlend(view: View, blend: IntArray, clearBlend: Method?, setBlend: Method) {
        clearBlend?.let { clear ->
            runCatching { clear.invoke(null, view) }
                .onFailure { logOnce("Could not clear native island blend before sync", it) }
        }
        setBlend.invoke(null, view, blend, 1.0f)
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

    private class StyledContainer(
        val glass: Boolean,
        val fallbackBackground: Drawable?,
    )

    private class BigIslandSyncTargets(
        val updateContainer: Method,
        val getState: Method,
        val getContainer: Method,
        val getFakeContainer: Method?,
        val updateBackgroundBg: Method,
        val setBlend: Method,
        val clearBlend: Method,
        val materialOpened: Method,
        val setViewBlurMode: Method,
        val clearBionicsMaterial: Method,
        val bionicsActive: Method?,
        val defaultBackgroundRes: Int?,
    )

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
