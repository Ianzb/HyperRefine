package cn.ianzb.hyperrefine.hook.systemui.statusbar

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * 状态栏移动网络类型独立显示的运行时。
 *
 * 通过官方 StatusBarIconController 注入合成 slot，文字由独立 Drawable 绘制；
 * 原生移动网络类型图像/文字/特殊 5G 的显示 Flow 由本运行时镜像后再按需置为 false，
 * 关闭独立显示或注入失败时保持原生表现。
 */
internal object MobileTypeRuntime {
    private const val SLOT = MobileTypePolicy.SLOT
    private const val CELL_CLASS =
        "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MiuiCellularIconVM"
    private const val READONLY_STATE_FLOW = "kotlinx.coroutines.flow.ReadonlyStateFlow"
    private val TYPE_FIELDS = listOf(
        "mobileTypeVisible",
        "mobileTypeImageVisible",
        "mobileTypeSingleVisible",
        "showSpecial5GIcon",
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val guard = StatusBarGuard("MobileTypeRuntime")
    private val lock = Any()
    private val cells = ArrayList<CellRecord>()
    private val roots = ArrayList<RootRecord>()
    private val drawables = WeakHashMap<View, MobileTypeTextDrawable>()
    private val refreshPending = AtomicBoolean(false)
    private val warned = AtomicBoolean(false)
    private val flows = DualSimFlowObserver()

    @Volatile private var hooksReady = false
    @Volatile private var rendererInstalled = false
    @Volatile private var syntheticReady = false
    @Volatile private var currentGaText = false
    @Volatile private var currentText = ""
    @Volatile private var currentConfig = StatusBarIconComponentConfig()
    @Volatile private var standaloneActive = false
    @Volatile private var typeAvailable = false
    @Volatile private var holderControlOk = false

    private var flowHelper: StatusBarFlows? = null
    private var controllerRef: WeakReference<Any>? = null
    private var setIcon3: Method? = null
    private var setIcon3Class: Class<*>? = null
    private var setterMethod: Method? = null
    private var setterClass: Class<*>? = null
    private var metrics: DisplayMetrics? = null
    private var metricsDensityDpi = Int.MIN_VALUE
    private var metricsWidthPixels = Int.MIN_VALUE
    private var metricsHeightPixels = Int.MIN_VALUE
    private var metricsScreenWidthDp = Int.MIN_VALUE
    private var metricsSmallestWidthDp = Int.MIN_VALUE
    private var metricsFontScale = Float.NaN
    private var iconHeightPx = 0
    private var dataSubId = -1
    private var holderApplied: Boolean? = null
    @Volatile private var currentSpec = MobileTypeRenderSpec()
    private val suppressRevisionScope =
        HookPrefs.revisionScope(keys = setOf(StatusBarKeys.HIDE_TYPE))
    @Volatile private var suppressRevision = Long.MIN_VALUE
    @Volatile private var suppressValue = false

    fun install(loader: ClassLoader?, iconViewClass: Class<*>?) {
        guard.run {
            flowHelper = StatusBarFlows(loader)
            val rendererOk = iconViewClass?.let(::installRenderer) == true
            if (!rendererOk) {
                warn("StatusBarIconView.getIcon unavailable")
                return@run
            }
            val cellClass = Reflect.findClassIfExists(CELL_CLASS, loader)
            val cellFieldsOk = cellClass != null && runCatching {
                TYPE_FIELDS.all {
                    StatusBarMembers.field(cellClass, it).type.name == READONLY_STATE_FLOW
                } &&
                    runCatching { StatusBarMembers.field(cellClass, "showName") }.isSuccess &&
                    runCatching { StatusBarMembers.field(cellClass, "isVisible") }.isSuccess
            }.getOrDefault(false)
            if (!cellFieldsOk) {
                warn("cellular view model fields unavailable")
                return@run
            }
            val helper = flowHelper ?: return@run
            if (!setFlowValue(helper.mutable(false), true)) {
                warn("host MutableStateFlow setter unavailable")
                return@run
            }
            val installs = ArrayList<() -> io.github.libxposed.api.XposedInterface.HookHandle>()
            val factory = Reflect.findClassIfExists(
                "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MiuiMobileIconVMImpl\$\$ExternalSyntheticLambda0",
                loader,
            )
            var cellOk = false
            if (factory != null) {
                val creates = StatusBarMembers.methods(factory, "invoke") {
                    it.parameterCount == 0 && it.returnType == Any::class.java
                }
                creates.forEach { method ->
                    installs += {
                        StatusBarMembers.after(method) { param ->
                            guard.run { param.result?.let(::installCell) }
                        }
                    }
                }
                cellOk = creates.isNotEmpty()
            }

            val binder = Reflect.findClassIfExists(StatusBarViews.MOBILE_BINDER, loader)
            var bindOk = false
            if (binder != null) {
                val binds = StatusBarMembers.methods(binder, "bind") {
                    it.parameterCount == 4 &&
                        ViewGroup::class.java.isAssignableFrom(it.parameterTypes[0]) &&
                        it.parameterTypes[1].name == "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.LocationBasedMobileViewModel" &&
                        it.parameterTypes[2].name == "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MiuiMobileIconViewModel" &&
                        it.parameterTypes[3].name == "com.android.systemui.statusbar.pipeline.mobile.ui.MobileViewLogger"
                }
                binds.forEach { method ->
                    installs += {
                        StatusBarMembers.after(method) { param ->
                            guard.run {
                                val root = param.args.getOrNull(0) as? ViewGroup ?: return@run
                                val viewModel = param.args.getOrNull(2) ?: return@run
                                if (StatusBarViews.isStatusBarMobile(root, viewModel)) {
                                    bindRoot(root, viewModel)
                                }
                            }
                        }
                    }
                }
                bindOk = binds.isNotEmpty()
            }

            val adapter = Reflect.findClassIfExists(
                "com.android.systemui.statusbar.pipeline.mobile.ui.MobileUiAdapter",
                loader,
            )
            var startOk = false
            if (adapter != null) {
                val starts = StatusBarMembers.methods(adapter, "start") { it.parameterCount == 0 }
                starts.forEach { method ->
                    installs += {
                        StatusBarMembers.after(method) { param ->
                            guard.run { param.thisObject?.let(::attachAdapter) }
                        }
                    }
                }
                startOk = starts.isNotEmpty()
            }

            if (!cellOk || !bindOk || !startOk) {
                warn("mobile view model hooks unavailable")
                return@run
            }
            StatusBarMembers.install(installs)
            hooksReady = true
            requestRefresh()
        }
    }

    fun ensureSyntheticSlot(controller: Any): Boolean {
        if (!hooksReady) return false
        controllerRef = WeakReference(controller)
        var newlyInjected = false
        val list = runCatching { Reflect.getObjectField(controller, "mStatusBarIconList") }.getOrNull() ?: return false
        val slots = runCatching { Reflect.getObjectField(list, "mSlots") as? List<*> }.getOrNull().orEmpty()
        val existingSlot = slots.firstOrNull { slotName(it) == SLOT }
        val hasHolder = existingSlot?.let {
            runCatching { Reflect.getObjectField(it, "mHolder") != null }.getOrDefault(false)
        } == true
        if (!hasHolder) {
            val context = runCatching { Reflect.getObjectField(controller, "mContext") as? Context }.getOrNull()
                ?: return false
            updateMetrics(context.resources)
            val resId = placeholderRes(context) ?: run {
                warn("placeholder drawable resource unavailable")
                return false
            }
            val method = findSetIcon3(controller.javaClass) ?: run {
                warn("StatusBarIconControllerImpl.setIcon unavailable")
                return false
            }
            val result = runCatching { method.invoke(controller, "", SLOT, resId) }
            if (result.isFailure) {
                warn("synthetic slot injection failed", result.exceptionOrNull())
                return false
            }
            newlyInjected = true
        }
        val currentSlots = runCatching { Reflect.getObjectField(list, "mSlots") as? List<*> }.getOrNull()
            ?: return if (newlyInjected) cleanupInjection(controller) else false
        val slotObj = currentSlots.firstOrNull { slotName(it) == SLOT }
            ?: return if (newlyInjected) cleanupInjection(controller) else false
        val viewSlots = runCatching { Reflect.getObjectField(list, "mViewOnlySlots") as? List<*> }.getOrNull()
            ?: return if (newlyInjected) cleanupInjection(controller) else false
        if (viewSlots.none { slotName(it) == SLOT }) {
            val field = runCatching { Reflect.findField(list.javaClass, "mViewOnlySlots") }.getOrNull()
                ?: return if (newlyInjected) cleanupInjection(controller) else false
            val merged = ArrayList<Any>(viewSlots.filterIsInstance<Any>()).apply { add(slotObj) }
            val written = runCatching { field.set(list, merged) }
            if (written.isFailure) {
                warn("synthetic mViewOnlySlots update failed", written.exceptionOrNull())
                return if (newlyInjected) cleanupInjection(controller) else false
            }
        }
        if (newlyInjected) {
            val hidden = runCatching { Reflect.callMethod(controller, "setIconVisibility", SLOT, false) }
            if (hidden.isFailure) {
                warn("synthetic slot initial hide failed", hidden.exceptionOrNull())
                return cleanupInjection(controller)
            }
            holderApplied = false
            holderControlOk = true
        } else {
            holderApplied = null
            holderControlOk = true
        }
        syntheticReady = true
        if (newlyInjected) requestRefresh()
        return true
    }

    private fun cleanupInjection(controller: Any): Boolean {
        try {
            Reflect.callMethod(controller, "removeAllIconsForSlot", SLOT, false)
        } catch (_: Throwable) {
        }
        holderApplied = null
        holderControlOk = false
        syntheticReady = false
        return false
    }

    fun onPreferencesChanged() {
        requestRefresh()
    }

    fun isGaText(): Boolean = currentGaText

    fun isStandaloneActive(): Boolean = standaloneActive

    fun isTypeAvailable(): Boolean = typeAvailable

    fun requestRefresh() {
        if (!refreshPending.compareAndSet(false, true)) return
        mainHandler.post {
            refreshPending.set(false)
            guard.run { refresh() }
        }
    }

    private fun refresh() {
        if (!hooksReady) return
        val snapshot = runCatching { StatusBarIconConfigReader.load() }.getOrNull() ?: return
        val config = snapshot.config(StatusBarIconRegistry.MOBILE_TYPE)
        currentConfig = config
        val hideType = HookPrefs.getBoolean(StatusBarKeys.HIDE_TYPE, false)
        val controller = controllerRef?.get() ?: StatusBarIconRuntime.controller()
        if (controller != null) {
            controllerRef = WeakReference(controller)
        }
        if (!snapshot.enabled) {
            clearSynthetic(controller)
            applySuppression(hideType)
            currentText = ""
            currentGaText = false
            applySpec(buildSpec("", config))
            val stateChanged = standaloneActive || typeAvailable
            standaloneActive = false
            typeAvailable = false
            if (stateChanged) StatusBarIconRuntime.refreshSoon()
            return
        }
        if (controller == null) {
            if (syntheticReady) {
                syntheticReady = false
                holderApplied = null
                holderControlOk = false
            }
            applySuppression(hideType)
            currentText = ""
            currentGaText = false
            applySpec(buildSpec("", config))
            val stateChanged = standaloneActive || typeAvailable
            standaloneActive = false
            typeAvailable = false
            if (stateChanged) StatusBarIconRuntime.refreshSoon()
            return
        }
        if (!syntheticReady) {
            ensureSyntheticSlot(controller)
        }

        val desiredStandalone = snapshot.enabled &&
            config.standalone &&
            hooksReady &&
            syntheticReady
        if (holderApplied != desiredStandalone) {
            val changed = runCatching {
                Reflect.callMethod(controller, "setIconVisibility", SLOT, desiredStandalone)
            }
            if (changed.isSuccess) {
                holderApplied = desiredStandalone
                holderControlOk = true
            } else {
                holderApplied = null
                holderControlOk = false
                warn("set synthetic slot visibility failed", changed.exceptionOrNull())
            }
        }
        val standaloneActiveNow = desiredStandalone && holderControlOk
        val selected = selectSelected()
        val text = selected?.text.orEmpty()
        currentText = text
        currentGaText = MobileTypePolicy.isGaText(text)
        val available = selected != null && text.isNotBlank() && selected.visible
        applySuppression(hideType)
        val stateChanged = standaloneActive != standaloneActiveNow ||
            typeAvailable != available
        standaloneActive = standaloneActiveNow
        typeAvailable = available
        if (stateChanged) StatusBarIconRuntime.refreshSoon()
        applySpec(buildSpec(text, config))
    }

    private fun applySpec(spec: MobileTypeRenderSpec) {
        currentSpec = spec
        updateDrawables(spec)
    }

    private fun updateDrawables(spec: MobileTypeRenderSpec) {
        drawables.entries.toList().forEach { (view, drawable) ->
            when (drawable.update(spec)) {
                MobileTypeDrawableUpdate.NONE -> Unit
                MobileTypeDrawableUpdate.REDRAW -> view.invalidate()
                MobileTypeDrawableUpdate.RELAYOUT -> {
                    view.invalidate()
                    view.requestLayout()
                }
            }
        }
    }

    private fun buildSpec(text: String, config: StatusBarIconComponentConfig): MobileTypeRenderSpec {
        val dm = metrics ?: return MobileTypeRenderSpec(text = text)
        val fontSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            MobileTypePolicy.effectiveFontSize(config),
            dm,
        )
        val subscriptPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            MobileTypePolicy.effectiveSubscriptSize(config),
            dm,
        )
        val dropPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            MobileTypePolicy.effectiveSubscriptDrop(config),
            dm,
        )
        return MobileTypeRenderSpec(
            text = text,
            textSizePx = fontSizePx,
            subscriptSizePx = subscriptPx,
            subscriptDropPx = dropPx,
            weight = MobileTypePolicy.effectiveFontWeight(config),
        )
    }

    private fun clearSynthetic(controller: Any?) {
        if (!syntheticReady) return
        syntheticReady = false
        holderApplied = null
        val target = controller ?: controllerRef?.get()
        if (target == null) {
            holderControlOk = false
            drawables.clear()
            return
        }
        val removed = runCatching {
            Reflect.callMethod(target, "removeAllIconsForSlot", SLOT, false)
        }
        if (removed.isSuccess) {
            holderControlOk = true
            drawables.clear()
            return
        }
        warn("synthetic slot cleanup failed", removed.exceptionOrNull())
        val hidden = runCatching { Reflect.callMethod(target, "setIconVisibility", SLOT, false) }
        if (hidden.isSuccess) {
            holderApplied = false
            holderControlOk = true
            drawables.clear()
        } else {
            holderControlOk = false
        }
    }

    private fun selectSelected(): Selected? {
        val live = synchronized(lock) {
            roots.filter { it.root.get() != null && it.cell.ref.get() != null }.toList()
        }
        val real = live.filter { !it.demo }
        if (real.isEmpty()) return null
        val preferred = synchronized(lock) { dataSubId }
        val chosenRoot = real.firstOrNull {
            preferred >= 0 && it.subId == preferred &&
                it.cellularActive && it.cell.rootVisible && it.cell.showName.isNotBlank()
        } ?: real.firstOrNull {
            it.cellularActive && it.cell.rootVisible && it.cell.showName.isNotBlank()
        } ?: real.firstOrNull { it.cellularActive } ?: real.first()
        val cell = chosenRoot.cell
        val text = cell.showName
        val visible = text.isNotBlank() &&
            chosenRoot.cellularActive &&
            cell.rootVisible &&
            !cell.satelliteVisible
        return Selected(
            text = text,
            visible = visible,
        )
    }

    private fun installCell(cell: Any) {
        if (findCell(cell) != null) return
        val helper = flowHelper ?: return
        if (!cell.javaClass.name.contains("MiuiCellularIconVM")) return
        val fields = ArrayList<java.lang.reflect.Field>()
        val originals = ArrayList<Any>()
        val initials = ArrayList<Boolean>()
        TYPE_FIELDS.forEach { name ->
            val field = runCatching { StatusBarMembers.field(cell.javaClass, name) }.getOrNull() ?: return
            val original = runCatching { field.get(cell) }.getOrNull() ?: return
            fields += field
            originals += original
            initials += readBooleanFlow(original) ?: false
        }
        val showField = runCatching { StatusBarMembers.field(cell.javaClass, "showName") }.getOrNull() ?: return
        val showFlow = runCatching { showField.get(cell) }.getOrNull() ?: return
        val visField = runCatching { StatusBarMembers.field(cell.javaClass, "isVisible") }.getOrNull() ?: return
        val visFlow = runCatching { visField.get(cell) }.getOrNull() ?: return
        val satField = runCatching { StatusBarMembers.field(cell.javaClass, "satelliteVisible") }.getOrNull()
        val satFlow = satField?.let { runCatching { it.get(cell) }.getOrNull() }

        val record = CellRecord(cell)
        val exposed = ArrayList<Any>()
        TYPE_FIELDS.forEachIndexed { index, name ->
            val flow = runCatching { helper.mutable(initials[index]) }.getOrNull() ?: return
            exposed += flow
            record.originals[name] = originals[index]
            record.exposed[name] = flow
            record.originalBools[name] = initials[index]
            record.exposedValues[name] = initials[index]
        }
        fields.forEachIndexed { index, field ->
            val result = runCatching { helper.replace(cell, field, exposed[index]) }
            if (result.isFailure) {
                for (i in 0 until index) {
                    try {
                        fields[i].set(cell, originals[i])
                    } catch (_: Throwable) {
                    }
                }
                warn("mobile type flow replacement failed", result.exceptionOrNull())
                return
            }
        }
        record.showName = readFlowValue(showFlow)?.toString().orEmpty()
        record.rootVisible = readVisibility(visFlow).root
        record.satelliteVisible = satFlow?.let { readBooleanFlow(it) ?: false } ?: false

        TYPE_FIELDS.forEach { name ->
            val flow = record.originals[name] ?: return@forEach
            flows.observe(flow) { value ->
                val bool = value as? Boolean ?: false
                mainHandler.post { onCellTypeValue(record, name, bool) }
            }
        }
        flows.observe(showFlow) { value ->
            val text = value?.toString().orEmpty()
            mainHandler.post {
                record.showName = text
                requestRefresh()
            }
        }
        flows.observe(visFlow) { value ->
            val visibility = StatusBarMembers.mobileVisibility(value) ?: return@observe
            mainHandler.post {
                record.rootVisible = visibility.root
                requestRefresh()
            }
        }
        if (satFlow != null) {
            flows.observe(satFlow) { value ->
                val satellite = value as? Boolean ?: return@observe
                mainHandler.post {
                    record.satelliteVisible = satellite
                    requestRefresh()
                }
            }
        }
        synchronized(lock) {
            cells.removeAll { it.ref.get() == null }
            cells += record
        }
        applySuppressionTo(record, shouldSuppressNow())
        requestRefresh()
    }

    private fun onCellTypeValue(record: CellRecord, name: String, value: Boolean) {
        record.originalBools[name] = value
        if (!shouldSuppressNow()) {
            val exposed = record.exposed[name] ?: return
            if (record.exposedValues[name] != value && setFlowValue(exposed, value)) {
                record.exposedValues[name] = value
            }
        }
        requestRefresh()
    }

    private fun shouldSuppressNow(): Boolean {
        if (!hooksReady) return false
        val revision = suppressRevisionScope.get()
        if (suppressRevision != revision) {
            suppressValue = HookPrefs.getBoolean(StatusBarKeys.HIDE_TYPE, false)
            suppressRevision = revision
        }
        return suppressValue
    }

    private fun applySuppression(suppress: Boolean) {
        val snapshot = synchronized(lock) {
            cells.removeAll { it.ref.get() == null }
            cells.toList()
        }
        snapshot.forEach { applySuppressionTo(it, suppress) }
    }

    private fun applySuppressionTo(record: CellRecord, suppress: Boolean) {
        TYPE_FIELDS.forEach { name ->
            val exposed = record.exposed[name] ?: return@forEach
            val target = if (suppress) false else record.originalBools[name] ?: false
            if (record.exposedValues[name] == target) return@forEach
            if (setFlowValue(exposed, target)) {
                record.exposedValues[name] = target
            } else {
                warn("mobile type flow update failed")
            }
        }
    }

    private fun bindRoot(root: ViewGroup, viewModel: Any) {
        val cell = runCatching { Reflect.callMethod(viewModel, "getCellProvider") }.getOrNull()
            ?: viewModel.takeIf {
                runCatching { StatusBarMembers.field(it.javaClass, "mobileTypeSingleVisible") }.isSuccess
            }
            ?: return
        installCell(cell)
        val record = findCell(cell) ?: return
        val subId = runCatching { Reflect.getObjectField(root, "subId") as? Int }.getOrNull() ?: -1
        val slot = runCatching { Reflect.getObjectField(root, "slot") as? String }.getOrNull().orEmpty()
        val demo = isDemoRoot(root) || slot == "demo_mobile"
        val rootRecord = RootRecord(WeakReference(root), subId, slot, demo, record)
        val providerFlow = runCatching { Reflect.getObjectField(viewModel, "vmProvider") }.getOrNull()
        if (providerFlow != null) {
            rootRecord.cellularActive = runCatching { flows.value(providerFlow) === cell }.getOrDefault(true)
            flows.observe(providerFlow) { value ->
                val active = value === cell
                mainHandler.post {
                    rootRecord.cellularActive = active
                    requestRefresh()
                }
            }
        }
        synchronized(lock) {
            roots.removeAll { it.root.get() == null || it.root.get() === root }
            roots += rootRecord
        }
        requestRefresh()
    }

    private fun isDemoRoot(root: ViewGroup): Boolean {
        var current: Any? = root
        var depth = 0
        while (current is View && depth++ < 16) {
            if (current.javaClass.name.contains("DemoStatus")) return true
            current = current.parent
        }
        return false
    }

    private fun attachAdapter(adapter: Any) {
        val hdController = Reflect.getObjectField(adapter, "hdController") ?: error("No mobile HD controller")
        val javaAdapter = Reflect.getObjectField(hdController, "javaAdapter") ?: error("No mobile JavaAdapter")
        flows.attach(javaAdapter)
        val provider = Reflect.getObjectField(adapter, "mobileIconsViewModel") ?: error("No mobile model provider")
        val model = Reflect.callMethod(provider, "get") ?: error("No mobile icons model")
        val interactor = runCatching {
            Reflect.callMethod(Reflect.getObjectField(model, "miuiIntsLazy")!!, "get")
        }.getOrNull() ?: Reflect.getObjectField(model, "miuiInt") ?: error("No mobile interactor")
        val repository = Reflect.getObjectField(interactor, "mobileConnectionsRepo") ?: error("No mobile repository")
        val source = Reflect.getObjectField(repository, "activeMobileDataSubscriptionId") ?: error("No active SIM flow")
        val initial = flows.value(source) as? Int ?: -1
        synchronized(lock) { dataSubId = initial }
        flows.observe(source) { value ->
            val subId = value as? Int ?: return@observe
            mainHandler.post {
                synchronized(lock) { dataSubId = subId }
                requestRefresh()
            }
        }
        requestRefresh()
    }

    private fun installRenderer(iconViewClass: Class<*>): Boolean {
        val getIcon = iconViewClass.declaredMethods.singleOrNull {
            it.name == "getIcon" &&
                it.parameterTypes.singleOrNull()?.name == "com.android.internal.statusbar.StatusBarIcon" &&
                Drawable::class.java.isAssignableFrom(it.returnType)
        } ?: return false
        val getSlot = runCatching {
            StatusBarMembers.methods(iconViewClass, "getSlot") { it.parameterCount == 0 }.firstOrNull()
        }.getOrNull() ?: return false
        val installed = runCatching {
            HookHelper.deoptimize(getIcon)
            HookHelper.hookAfter(getIcon) { param ->
                val view = param.thisObject as? View ?: return@hookAfter
                val slot = runCatching { getSlot.invoke(view) as? String }.getOrNull() ?: return@hookAfter
                if (slot != SLOT) return@hookAfter
                param.setResultValue(drawableFor(view))
            }
        }
        rendererInstalled = installed.isSuccess
        if (installed.isFailure) {
            warn("StatusBarIconView.getIcon hook failed", installed.exceptionOrNull())
        }
        return rendererInstalled
    }

    private fun drawableFor(view: View): Drawable {
        if (updateMetrics(view.resources)) {
            currentSpec = buildSpec(currentText, currentConfig)
        }
        val spec = currentSpec
        val existing = drawables[view]
        val drawable = if (existing != null && existing.getIntrinsicHeight() == iconHeight()) {
            existing
        } else {
            MobileTypeTextDrawable(iconHeight()).also { drawables[view] = it }
        }
        drawable.update(spec)
        return drawable
    }

    private fun iconHeight(): Int {
        if (iconHeightPx > 0) return iconHeightPx
        val dm = metrics
        return ((dm?.density ?: 1f) * 20f).roundToInt().coerceAtLeast(1)
    }

    private fun updateMetrics(resources: Resources): Boolean {
        val dm = resources.displayMetrics
        val config = resources.configuration
        if (metrics != null &&
            metricsDensityDpi == dm.densityDpi &&
            metricsWidthPixels == dm.widthPixels &&
            metricsHeightPixels == dm.heightPixels &&
            metricsScreenWidthDp == config.screenWidthDp &&
            metricsSmallestWidthDp == config.smallestScreenWidthDp &&
            metricsFontScale == config.fontScale
        ) {
            return false
        }
        metrics = DisplayMetrics().also { it.setTo(dm) }
        metricsDensityDpi = dm.densityDpi
        metricsWidthPixels = dm.widthPixels
        metricsHeightPixels = dm.heightPixels
        metricsScreenWidthDp = config.screenWidthDp
        metricsSmallestWidthDp = config.smallestScreenWidthDp
        metricsFontScale = config.fontScale
        val id = resources.getIdentifier("status_bar_icon_height", "dimen", StatusBarIconKeys.TARGET)
        val height = if (id != 0) {
            runCatching { resources.getDimensionPixelSize(id) }.getOrDefault(0)
        } else {
            0
        }
        iconHeightPx = if (height > 0) height else (20f * dm.density).roundToInt().coerceAtLeast(1)
        return true
    }

    private fun placeholderRes(context: Context): Int? {
        val names = listOf("stat_sys_no_sim", "stat_sys_signal_0", "stat_sys_wifi_signal_0")
        names.forEach { name ->
            val id = context.resources.getIdentifier(name, "drawable", context.packageName)
            if (id != 0) return id
        }
        val fallback = context.resources.getIdentifier("stat_sys_warning", "drawable", "android")
        return fallback.takeIf { it != 0 }
    }

    private fun findSetIcon3(type: Class<*>): Method? {
        setIcon3?.let { if (setIcon3Class?.isAssignableFrom(type) == true) return it }
        var current: Class<*>? = type
        while (current != null) {
            val method = current.declaredMethods.firstOrNull {
                it.name == "setIcon" &&
                    it.parameterCount == 3 &&
                    it.parameterTypes[0] == CharSequence::class.java &&
                    it.parameterTypes[1] == String::class.java &&
                    it.parameterTypes[2] == Int::class.javaPrimitiveType
            }
            if (method != null) {
                method.isAccessible = true
                setIcon3 = method
                setIcon3Class = current
                return method
            }
            current = current.superclass
        }
        return null
    }

    private fun setFlowValue(flow: Any, value: Any?): Boolean {
        val type = flow.javaClass
        val method = setterMethod?.takeIf { setterClass === type } ?: run {
            val found = runCatching {
                type.methods.firstOrNull {
                    it.name == "setValue" && it.parameterCount == 1
                }?.apply { isAccessible = true }
            }.getOrNull() ?: return false
            setterMethod = found
            setterClass = type
            found
        }
        return runCatching {
            method.invoke(flow, value)
            true
        }.getOrDefault(false)
    }

    private fun readFlowValue(flow: Any): Any? = runCatching { Reflect.callMethod(flow, "getValue") }.getOrNull()

    private fun readBooleanFlow(flow: Any): Boolean? = readFlowValue(flow) as? Boolean

    private fun readVisibility(flow: Any): StatusBarPolicy.Visibility {
        val value = readFlowValue(flow)
        return StatusBarMembers.mobileVisibility(value) ?: StatusBarPolicy.Visibility(false, false)
    }

    private fun findCell(cell: Any): CellRecord? = synchronized(lock) {
        cells.firstOrNull { it.ref.get() === cell }
    }

    private fun slotName(slot: Any?): String? =
        runCatching { Reflect.getObjectField(slot ?: return null, "mName") as? String }.getOrNull()
            ?: runCatching { Reflect.getObjectField(slot ?: return null, "name") as? String }.getOrNull()

    private fun warn(message: String, error: Throwable? = null) {
        if (!warned.compareAndSet(false, true)) return
        if (error != null) HookHelper.log("MobileTypeRuntime: $message", error)
        else HookHelper.log("MobileTypeRuntime: $message")
    }

    private data class Selected(
        val text: String,
        val visible: Boolean,
    )

    private class CellRecord(val cell: Any) {
        val ref = WeakReference(cell)
        val originals = HashMap<String, Any>()
        val exposed = HashMap<String, Any>()
        val originalBools = HashMap<String, Boolean>()
        val exposedValues = HashMap<String, Boolean>()
        @Volatile var showName: String = ""
        @Volatile var rootVisible: Boolean = false
        @Volatile var satelliteVisible: Boolean = false
    }

    private class RootRecord(
        val root: WeakReference<ViewGroup>,
        val subId: Int,
        val slot: String,
        val demo: Boolean,
        val cell: CellRecord,
    ) {
        @Volatile var cellularActive: Boolean = true
    }
}
