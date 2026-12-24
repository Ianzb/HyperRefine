package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.status.HookStatusReporter
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

class ControlCenterWeatherHook : BaseHook() {
    override val key: String = ControlCenterExtraKeys.SHOW_WEATHER

    override val keys: List<String>
        get() = buildList {
            add(key)
            if (HookPrefs.getBoolean(ControlCenterExtraKeys.SHOW_WEATHER_CITY, false)) {
                add(ControlCenterExtraKeys.SHOW_WEATHER_CITY)
            }
        }

    private enum class HeaderKind { NOTIFICATION, CLASSIC }

    private class WeatherAttachment(
        portraitView: WeatherTextView?,
        landscapeView: WeatherTextView?,
        portraitFolme: Any?,
        landscapeFolme: Any?,
        val kind: HeaderKind,
    ) {
        private val portraitRef = portraitView?.let { WeakReference(it) }
        private val landscapeRef = landscapeView?.let { WeakReference(it) }
        private val portraitFolmeRef = portraitFolme?.let { WeakReference(it) }
        private val landscapeFolmeRef = landscapeFolme?.let { WeakReference(it) }

        val portrait: WeatherTextView? get() = portraitRef?.get()
        val landscape: WeatherTextView? get() = landscapeRef?.get()
        val portraitFolme: Any? get() = portraitFolmeRef?.get()
        val landscapeFolme: Any? get() = landscapeFolmeRef?.get()
    }

    private val lock = Any()
    private val attachments = WeakHashMap<ViewGroup, WeatherAttachment>()
    private val sourceBindings = WeakHashMap<TextView, MutableList<WeakReference<WeatherTextView>>>()

    @Volatile
    private var lastMainEnabled = false

    @Volatile
    private var lastCityEnabled = false

    @Volatile
    private var classicOrientationField: Field? = null

    @Volatile
    private var miuiConfigsVerticalMethod: Method? = null

    @Volatile
    private var miuiConfigsResolved = false

    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    override fun init() {
        val loader = target.classLoader ?: throw IllegalStateException("$tag: no classloader")
        hookClockTintSync(loader)
        val notification = hookNotificationHeader(loader)
        val classic = hookClassicHeader(loader)
        if (notification + classic == 0) {
            throw IllegalStateException("$tag: no control center weather hook installed")
        }
        lastMainEnabled = HookPrefs.getBoolean(key, false)
        lastCityEnabled = HookPrefs.getBoolean(ControlCenterExtraKeys.SHOW_WEATHER_CITY, false)
        runCatching { HookPrefs.registerForKeys(setOf(ControlCenterExtraKeys.SHOW_WEATHER, ControlCenterExtraKeys.SHOW_WEATHER_CITY)) { onPreferencesChanged() } }
            .onFailure { HookHelper.log("$tag: register prefs listener failed", it) }
        HookHelper.log("$tag: weather hooked (notification=$notification, classic=$classic)")
    }

    private fun instanceMethod(clazz: Class<*>, name: String, predicate: (Method) -> Boolean = { true }): Method? =
        clazz.methodsNamed(name, declaredOnly = false) {
            !Modifier.isStatic(it.modifiers) && predicate(it)
        }.firstOrNull()

    private fun noArgVoidMethod(clazz: Class<*>, name: String): Method? =
        instanceMethod(clazz, name) { it.parameterCount == 0 && it.returnType == Void.TYPE }

    private fun hookNotificationHeader(loader: ClassLoader): Int {
        val combinedCls = findClassOrNull(
            "com.android.systemui.controlcenter.shade.CombinedHeaderController",
            loader,
        ) ?: return 0
        val headerCls = findClassOrNull("com.android.systemui.qs.MiuiNotificationHeaderView", loader) ?: return 0
        val expandCls = findClassOrNull(
            "com.android.systemui.controlcenter.shade.NotificationHeaderExpandController",
            loader,
        ) ?: return 0

        val headerViewField = combinedCls.fieldOrNull("notificationHeaderView")
            ?.takeIf { ViewGroup::class.java.isAssignableFrom(it.type) } ?: return 0
        val dateField = combinedCls.fieldOrNull("notificationDateTime")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return 0
        val horizontalField = combinedCls.fieldOrNull("notificationHorizontalTime")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return 0
        val dateSourceField = headerCls.fieldOrNull("mDateView")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return 0
        val landSourceField = headerCls.fieldOrNull("mLandClock")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return 0

        val switchMethod = instanceMethod(combinedCls, "onSwitchProgressChanged") {
            it.parameterCount == 1 &&
                it.parameterTypes[0] == Float::class.javaPrimitiveType &&
                it.returnType == Void.TYPE
        } ?: return 0
        val updateLayout = noArgVoidMethod(headerCls, "updateLayout") ?: return 0
        val updateStyle = noArgVoidMethod(headerCls, "updateHeaderResources")
            ?: noArgVoidMethod(headerCls, "updateResources") ?: return 0
        val updateUiResources = noArgVoidMethod(headerCls, "updateResources\$16")
        val themeChanged = noArgVoidMethod(headerCls, "themeChanged")

        val callbackField = expandCls.fieldOrNull("notificationCallback") ?: return 0
        val callbackCls = callbackField.type
        val ownerField = callbackCls.declaredFields.firstOrNull { expandCls.isAssignableFrom(it.type) }
            ?.apply { isAccessible = true } ?: return 0
        val headerControllerField = expandCls.fieldOrNull("headerController") ?: return 0
        val onAppearance = instanceMethod(callbackCls, "onAppearanceChanged") {
            it.parameterCount == 2 &&
                it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                it.returnType == Void.TYPE
        } ?: return 0
        val onExpansion = instanceMethod(callbackCls, "onExpansionChanged") {
            it.parameterCount == 1 &&
                it.parameterTypes[0] == Float::class.javaPrimitiveType &&
                it.returnType == Void.TYPE
        } ?: return 0
        val folmeClass = findClassOrNull("miuix.animation.Folme", loader)
        val folmeAlpha = expandCls.methodsNamed("access\$startFolmeAnimationAlpha", declaredOnly = true) {
            Modifier.isStatic(it.modifiers) && it.parameterCount == 5
        }.firstOrNull()
        if (combinedCls.declaredConstructors.isEmpty()) return 0

        combinedCls.declaredConstructors.forEach { ctor ->
            safeAfter(ctor, "$tag.notificationCtor") { param ->
                if (!HookPrefs.getBoolean(key, false)) return@safeAfter
                val controller = param.thisObject ?: return@safeAfter
                val header = headerViewField.get(controller) as? ViewGroup ?: return@safeAfter
                val date = dateField.get(controller) as? TextView ?: return@safeAfter
                val horizontal = horizontalField.get(controller) as? TextView ?: return@safeAfter
                attachNotificationWeather(header, date, horizontal, folmeClass)
            }
        }

        safeAfter(switchMethod, "$tag.switchProgress") { param ->
            val controller = param.thisObject ?: return@safeAfter
            val header = headerViewField.get(controller) as? ViewGroup ?: return@safeAfter
            val attachment = attachmentOf(header) ?: return@safeAfter
            if (!HookPrefs.getBoolean(key, false)) {
                setAttachmentVisibility(header, attachment, false)
                return@safeAfter
            }
            (dateField.get(controller) as? View)?.let { syncTranslation(it, attachment.portrait) }
            (horizontalField.get(controller) as? View)?.let { syncTranslation(it, attachment.landscape) }
        }

        safeAfter(onAppearance, "$tag.appearance") { param ->
            val callback = param.thisObject ?: return@safeAfter
            val expand = ownerField.get(callback) ?: return@safeAfter
            val controller = headerControllerOf(expand, headerControllerField) ?: return@safeAfter
            val header = headerViewField.get(controller) as? ViewGroup ?: return@safeAfter
            val attachment = attachmentOf(header) ?: return@safeAfter
            val appearance = param.args.getOrNull(0) as? Boolean ?: return@safeAfter
            val animate = param.args.getOrNull(1) as? Boolean ?: return@safeAfter
            val targetAlpha = if (appearance) 1f else 0f
            animateWeatherAlpha(expand, attachment.portrait, attachment.portraitFolme, targetAlpha, animate, folmeAlpha)
            animateWeatherAlpha(expand, attachment.landscape, attachment.landscapeFolme, targetAlpha, animate, folmeAlpha)
        }

        safeAfter(onExpansion, "$tag.expansion") { param ->
            val callback = param.thisObject ?: return@safeAfter
            val expand = ownerField.get(callback) ?: return@safeAfter
            val controller = headerControllerOf(expand, headerControllerField) ?: return@safeAfter
            val header = headerViewField.get(controller) as? ViewGroup ?: return@safeAfter
            val attachment = attachmentOf(header) ?: return@safeAfter
            (dateField.get(controller) as? View)?.let { syncTranslation(it, attachment.portrait) }
            (horizontalField.get(controller) as? View)?.let { syncTranslation(it, attachment.landscape) }
        }

        safeAfter(updateStyle, "$tag.headerStyle") { param ->
            val header = param.thisObject as? ViewGroup ?: return@safeAfter
            val attachment = attachmentOf(header) ?: return@safeAfter
            syncNotificationStyles(header, attachment, dateSourceField, landSourceField)
        }

        safeAfter(updateLayout, "$tag.headerLayout") { param ->
            val header = param.thisObject as? ViewGroup ?: return@safeAfter
            val attachment = attachmentOf(header) ?: return@safeAfter
            setAttachmentVisibility(header, attachment, HookPrefs.getBoolean(key, false))
        }

        updateUiResources?.let { method ->
            safeAfter(method, "$tag.headerUiResources") { param ->
                val header = param.thisObject as? ViewGroup ?: return@safeAfter
                val attachment = attachmentOf(header) ?: return@safeAfter
                syncNotificationStyles(header, attachment, dateSourceField, landSourceField)
            }
        }

        themeChanged?.let { method ->
            safeAfter(method, "$tag.themeChanged") { param ->
                val header = param.thisObject as? ViewGroup ?: return@safeAfter
                val attachment = attachmentOf(header) ?: return@safeAfter
                syncNotificationStyles(header, attachment, dateSourceField, landSourceField)
            }
        }
        return 1
    }

    private fun attachNotificationWeather(
        header: ViewGroup,
        date: TextView,
        horizontal: TextView,
        folmeClass: Class<*>?,
    ) {
        if (attachmentOf(header) != null) return
        val context = header.context
        val portrait = WeatherTextView(context)
        val landscape = WeatherTextView(context)
        val portraitParent = addAfterTarget(header, date, portrait)
        constrainWeatherAfter(portraitParent, portrait, date)
        val landscapeParent = addAfterTarget(header, horizontal, landscape)
        constrainWeatherAfter(landscapeParent, landscape, horizontal)

        syncTextStyle(portrait, date)
        syncTextStyle(landscape, horizontal)
        portrait.alpha = date.alpha
        portrait.translationX = date.translationX
        portrait.translationY = date.translationY
        landscape.alpha = horizontal.alpha
        landscape.translationX = horizontal.translationX
        landscape.translationY = horizontal.translationY

        val attachment = WeatherAttachment(
            portraitView = portrait,
            landscapeView = landscape,
            portraitFolme = createFolme(folmeClass, portrait),
            landscapeFolme = createFolme(folmeClass, landscape),
            kind = HeaderKind.NOTIFICATION,
        )
        synchronized(lock) { attachments[header] = attachment }
        registerSourceBinding(date, portrait)
        registerSourceBinding(horizontal, landscape)
        setAttachmentVisibility(header, attachment, HookPrefs.getBoolean(key, false))
    }

    private fun addAfterTarget(header: ViewGroup, target: View, child: View): ViewGroup {
        val parent = target.parent as? ViewGroup ?: header
        val index = parent.indexOfChild(target)
        if (index >= 0) parent.addView(child, index + 1) else parent.addView(child)
        return parent
    }

    private fun constrainWeatherAfter(parent: ViewGroup, child: View, target: View) {
        val loader = parent.javaClass.classLoader
        val constraintLayoutClass = findClassOrNull(
            "androidx.constraintlayout.widget.ConstraintLayout",
            loader,
        ) ?: return
        if (!constraintLayoutClass.isInstance(parent)) return
        val constraintSetClass = findClassOrNull(
            "androidx.constraintlayout.widget.ConstraintSet",
            loader,
        ) ?: return
        runCatching {
            val intType = Int::class.javaPrimitiveType
            val constraintSet = constraintSetClass.getDeclaredConstructor()
                .apply { isAccessible = true }
                .newInstance()
            constraintSetClass.getMethod("clone", constraintLayoutClass)
                .apply { isAccessible = true }
                .invoke(constraintSet, parent)
            constraintSetClass.getMethod("clear", intType)
                .apply { isAccessible = true }
                .invoke(constraintSet, child.id)
            constraintSetClass.getMethod("constrainWidth", intType, intType)
                .apply { isAccessible = true }
                .invoke(constraintSet, child.id, ViewGroup.LayoutParams.WRAP_CONTENT)
            constraintSetClass.getMethod("constrainHeight", intType, intType)
                .apply { isAccessible = true }
                .invoke(constraintSet, child.id, ViewGroup.LayoutParams.WRAP_CONTENT)
            constraintSetClass.getMethod("connect", intType, intType, intType, intType, intType)
                .apply { isAccessible = true }
                .invoke(constraintSet, child.id, START, target.id, END, dp(parent.context, 5f))
            constraintSetClass.getMethod("connect", intType, intType, intType, intType)
                .apply { isAccessible = true }
                .invoke(constraintSet, child.id, TOP, target.id, TOP)
            constraintSetClass.getMethod("connect", intType, intType, intType, intType)
                .apply { isAccessible = true }
                .invoke(constraintSet, child.id, BOTTOM, target.id, BOTTOM)
            constraintSetClass.getMethod("applyTo", constraintLayoutClass)
                .apply { isAccessible = true }
                .invoke(constraintSet, parent)
        }.onFailure {
            HookHelper.log("$tag: constrain weather failed", it)
        }
    }

    private fun hookClassicHeader(loader: ClassLoader): Int {
        val cls = findClassOrNull("com.android.systemui.qs.MiuiQSHeaderView", loader) ?: return 0
        val onFinish = noArgVoidMethod(cls, "onFinishInflate") ?: return 0
        val updateLayout = noArgVoidMethod(cls, "updateLayout") ?: return 0
        val updateStyle = noArgVoidMethod(cls, "updateResources\$17")
            ?: noArgVoidMethod(cls, "updateResources") ?: return 0
        val dateField = cls.fieldOrNull("mDateView")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return 0
        val horizontalField = cls.fieldOrNull("mHorizontalDateView")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return 0
        val shortcutField = cls.fieldOrNull("mShortCut")
            ?.takeIf { View::class.java.isAssignableFrom(it.type) } ?: return 0
        val orientationField = cls.fieldOrNull("mOrientation")
            ?.takeIf { it.type == Int::class.javaPrimitiveType }
        classicOrientationField = orientationField

        safeAfter(onFinish, "$tag.classicFinish") { param ->
            if (!HookPrefs.getBoolean(key, false)) return@safeAfter
            val header = param.thisObject as? ViewGroup ?: return@safeAfter
            attachClassicWeather(header, dateField, horizontalField, shortcutField, orientationField)
        }

        safeAfter(updateLayout, "$tag.classicLayout") { param ->
            val header = param.thisObject as? ViewGroup ?: return@safeAfter
            val attachment = attachmentOf(header) ?: return@safeAfter
            val enabled = HookPrefs.getBoolean(key, false)
            setAttachmentVisibility(header, attachment, enabled)
            if (enabled) syncClassicStyles(header, attachment, dateField, horizontalField)
        }

        safeAfter(updateStyle, "$tag.classicStyle") { param ->
            val header = param.thisObject as? ViewGroup ?: return@safeAfter
            val attachment = attachmentOf(header) ?: return@safeAfter
            syncClassicStyles(header, attachment, dateField, horizontalField)
        }
        return 1
    }

    private fun attachClassicWeather(
        header: ViewGroup,
        dateField: Field,
        horizontalField: Field,
        shortcutField: Field,
        @Suppress("UNUSED_PARAMETER") orientationField: Field?,
    ) {
        if (attachmentOf(header) != null) return
        val context = header.context
        val date = dateField.get(header) as? TextView
        val horizontal = horizontalField.get(header) as? TextView
        val shortcut = shortcutField.get(header) as? View

        var portrait: WeatherTextView? = null
        var landscape: WeatherTextView? = null

        if (shortcut != null) {
            val row = shortcut.parent as? ViewGroup
            if (row != null) {
                val weather = WeatherTextView(context)
                val index = row.indexOfChild(shortcut).let { if (it >= 0) it else row.childCount }
                if (row is LinearLayout) {
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        marginEnd = dp(context, 8f)
                    }
                    row.addView(weather, index, lp)
                } else {
                    row.addView(weather, index)
                }
                portrait = weather
            }
        }

        if (horizontal != null) {
            val row = horizontal.parent as? ViewGroup
            if (row != null) {
                val weather = WeatherTextView(context)
                val childIndex = row.indexOfChild(horizontal)
                val index = if (childIndex >= 0) childIndex + 1 else row.childCount
                if (row is LinearLayout) {
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        marginStart = dp(context, 8f)
                    }
                    row.addView(weather, index, lp)
                } else {
                    row.addView(weather, index)
                }
                landscape = weather
            }
        }

        if (portrait == null && landscape == null) return
        portrait?.let { view ->
            date?.let { source ->
                syncTextStyle(view, source)
                registerSourceBinding(source, view)
            }
        }
        landscape?.let { view ->
            horizontal?.let { source ->
                syncTextStyle(view, source)
                registerSourceBinding(source, view)
            }
        }
        val attachment = WeatherAttachment(
            portraitView = portrait,
            landscapeView = landscape,
            portraitFolme = null,
            landscapeFolme = null,
            kind = HeaderKind.CLASSIC,
        )
        synchronized(lock) { attachments[header] = attachment }
        setAttachmentVisibility(header, attachment, HookPrefs.getBoolean(key, false))
    }

    private fun hookClockTintSync(loader: ClassLoader) {
        val clockCls = findClassOrNull("com.android.systemui.statusbar.views.MiuiClock", loader) ?: return
        val darkChanged = instanceMethod(clockCls, "onDarkChanged") { it.parameterCount == 3 }
        val tintChanged = instanceMethod(clockCls, "onLightDarkTintChanged") { it.parameterCount == 3 }
        darkChanged?.let { method ->
            safeAfter(method, "$tag.clockDarkChanged") { param ->
                (param.thisObject as? TextView)?.let(::syncBoundTargets)
            }
        }
        tintChanged?.let { method ->
            safeAfter(method, "$tag.clockTintChanged") { param ->
                (param.thisObject as? TextView)?.let(::syncBoundTargets)
            }
        }
    }

    private fun registerSourceBinding(source: TextView, target: WeatherTextView) {
        synchronized(lock) {
            val list = sourceBindings.getOrPut(source) { ArrayList() }
            list.removeAll { it.get() == null }
            if (list.none { it.get() === target }) list.add(WeakReference(target))
        }
    }

    private fun syncBoundTargets(source: TextView) {
        val targets = synchronized(lock) {
            sourceBindings[source]?.mapNotNull { it.get() }.orEmpty()
        }
        targets.forEach { syncTextStyle(it, source) }
    }

    private fun syncNotificationStyles(
        header: ViewGroup,
        attachment: WeatherAttachment,
        dateField: Field,
        landField: Field,
    ) {
        syncTextStyle(attachment.portrait, dateField.get(header) as? TextView)
        syncTextStyle(attachment.landscape, landField.get(header) as? TextView)
    }

    private fun syncClassicStyles(
        header: ViewGroup,
        attachment: WeatherAttachment,
        dateField: Field,
        horizontalField: Field,
    ) {
        syncTextStyle(attachment.portrait, dateField.get(header) as? TextView)
        syncTextStyle(attachment.landscape, horizontalField.get(header) as? TextView)
    }

    private fun syncTextStyle(target: WeatherTextView?, source: TextView?) {
        if (target == null || source == null) return
        runCatching {
            val size = source.textSize
            if (target.textSize != size) target.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            if (target.typeface !== source.typeface) target.typeface = source.typeface
            if (target.letterSpacing != source.letterSpacing) target.letterSpacing = source.letterSpacing
            if (target.includeFontPadding != source.includeFontPadding) {
                target.includeFontPadding = source.includeFontPadding
            }
            val color = source.currentTextColor
            if (target.currentTextColor != color) target.setTextColor(color)
        }.onFailure { HookHelper.log("$tag: sync text style failed", it) }
    }

    private fun syncTranslation(source: View, target: WeatherTextView?) {
        if (target == null) return
        if (target.translationX != source.translationX) target.translationX = source.translationX
        if (target.translationY != source.translationY) target.translationY = source.translationY
    }

    private fun headerControllerOf(expand: Any, headerControllerField: Field): Any? {
        val lazy = runCatching { headerControllerField.get(expand) }.getOrNull() ?: return null
        return runCatching { Reflect.callMethod(lazy, "get") }.getOrNull()
    }

    private fun createFolme(folmeClass: Class<*>?, view: View): Any? {
        if (folmeClass == null) return null
        val method = folmeClass.declaredMethods.firstOrNull { m ->
            m.name == "useAt" && Modifier.isStatic(m.modifiers) && m.parameterCount == 1 &&
                (View::class.java.isAssignableFrom(m.parameterTypes[0]) || m.parameterTypes[0].isArray)
        } ?: return null
        return runCatching {
            method.isAccessible = true
            val paramType = method.parameterTypes[0]
            if (paramType.isArray) {
                val componentType = paramType.componentType ?: return null
                val array = java.lang.reflect.Array.newInstance(componentType, 1)
                java.lang.reflect.Array.set(array, 0, view)
                method.invoke(null, array)
            } else {
                method.invoke(null, view)
            }
        }.onFailure { HookHelper.log("$tag: create Folme failed", it) }.getOrNull()
    }

    private fun animateWeatherAlpha(
        expand: Any,
        view: WeatherTextView?,
        folme: Any?,
        targetAlpha: Float,
        animate: Boolean,
        alphaMethod: Method?,
    ) {
        if (view == null) return
        val applied = if (alphaMethod != null && folme != null) {
            runCatching {
                alphaMethod.isAccessible = true
                alphaMethod.invoke(null, expand, view, folme, targetAlpha, animate)
                true
            }.onFailure { HookHelper.log("$tag: animate alpha failed", it) }.getOrDefault(false)
        } else {
            false
        }
        if (applied) return
        try {
            view.animate().cancel()
            if (animate) {
                view.animate().alpha(targetAlpha).setDuration(200L).start()
            } else {
                view.alpha = targetAlpha
            }
        } catch (_: Throwable) {
        }
    }

    private fun attachmentOf(header: ViewGroup): WeatherAttachment? {
        synchronized(lock) {
            val existing = attachments[header]
            if (existing != null && (existing.portrait != null || existing.landscape != null)) return existing
            if (existing != null) attachments.remove(header)
            return null
        }
    }

    private fun setAttachmentVisibility(header: ViewGroup, attachment: WeatherAttachment, enabled: Boolean) {
        val portrait = attachment.portrait
        val landscape = attachment.landscape
        if (!enabled) {
            portrait?.visibility = View.GONE
            landscape?.visibility = View.GONE
            portrait?.setComponentVisible(false)
            landscape?.setComponentVisible(false)
            return
        }
        val showPortrait = when (attachment.kind) {
            HeaderKind.NOTIFICATION -> ControlCenterWeatherPolicy.shouldShowPortrait(isVerticalMode(header.context))
            HeaderKind.CLASSIC -> ControlCenterWeatherPolicy.shouldShowClassicPortrait(classicOrientation(header))
        }
        portrait?.visibility = if (showPortrait) View.VISIBLE else View.GONE
        landscape?.visibility = if (showPortrait) View.GONE else View.VISIBLE
        portrait?.setComponentVisible(showPortrait)
        landscape?.setComponentVisible(!showPortrait)
    }

    private fun classicOrientation(header: ViewGroup): Int {
        val fieldValue = runCatching { classicOrientationField?.getInt(header) ?: -1 }.getOrDefault(-1)
        return if (fieldValue > 0) fieldValue else header.context.resources.configuration.orientation
    }

    private fun isVerticalMode(context: Context): Boolean {
        if (!miuiConfigsResolved) {
            synchronized(lock) {
                if (!miuiConfigsResolved) {
                    val loader = target.classLoader ?: context.javaClass.classLoader
                    val cls = findClassOrNull("com.miui.utils.configs.MiuiConfigs", loader)
                    miuiConfigsVerticalMethod = cls?.methodsNamed("isVerticalMode", declaredOnly = false) {
                        Modifier.isStatic(it.modifiers) && it.parameterCount == 1 &&
                            it.parameterTypes[0] == Context::class.java
                    }?.firstOrNull()
                    miuiConfigsResolved = true
                }
            }
        }
        val method = miuiConfigsVerticalMethod
        if (method != null) {
            runCatching { method.invoke(null, context) as? Boolean }.getOrNull()?.let { return it }
        }
        return context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    }

    private fun onPreferencesChanged() {
        val enabled = HookPrefs.getBoolean(key, false)
        val city = HookPrefs.getBoolean(ControlCenterExtraKeys.SHOW_WEATHER_CITY, false)
        val mainChanged = enabled != lastMainEnabled
        val cityChanged = city != lastCityEnabled
        if (!mainChanged && !cityChanged) return
        lastMainEnabled = enabled
        lastCityEnabled = city
        runCatching {
            mainHandler.post { applyPreferenceState(enabled) }
        }.onFailure { HookHelper.log("$tag: post pref update failed", it) }
        runCatching {
            HookStatusReporter.publishUpdate(target.packageName, target.processName, key, enabled)
            HookStatusReporter.publishUpdate(
                target.packageName,
                target.processName,
                ControlCenterExtraKeys.SHOW_WEATHER_CITY,
                enabled && city,
            )
        }.onFailure { HookHelper.log("$tag: publish status failed", it) }
    }

    private fun applyPreferenceState(enabled: Boolean) {
        val snapshot = synchronized(lock) {
            attachments.entries.map { it.key to it.value }
        }
        snapshot.forEach { (header, attachment) ->
            runCatching { setAttachmentVisibility(header, attachment, enabled) }
                .onFailure { HookHelper.log("$tag: apply pref visibility failed", it) }
        }
    }

    private fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        private const val START = 6
        private const val END = 7
        private const val TOP = 3
        private const val BOTTOM = 4
    }
}
