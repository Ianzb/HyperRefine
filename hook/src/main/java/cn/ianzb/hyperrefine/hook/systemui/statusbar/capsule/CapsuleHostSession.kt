package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

/**
 * 一个已验证原生宿主（HOME / KEYGUARD / QS / QS_FAKE）的胶囊会话。
 *
 * 胶囊是 `MiuiBatteryMeterView` 的真实直接子 View：位置、父级 alpha / scale / translation /
 * 转场动画都继承原生电池。由于原生电池的 onMeasure/onLayout 是 final 且不调用 super，
 * 胶囊由 after-hook 重新测量，电池尺寸由反射覆盖为「原生尺寸与胶囊尺寸的较大值」。
 * 任何结构校验失败都保持未接管状态，原生图标继续显示（fail-closed）；
 * 测量/布局异常会通过 [CapsuleTakeoverEngine] 完整回滚并停止重试。
 */
class CapsuleHostSession(
    val host: View,
    val location: CapsuleLocation,
    val battery: ViewGroup,
    val iconContainer: ViewGroup,
) {

    private val takeover = CapsuleTakeoverEngine(CapsuleViewClipChain.shared)
    private val takeoverTarget = AndroidTakeoverTarget()

    private var capsuleView: CircularStatusView? = null
    private var destroyed = false
    private var lastTint = 0
    private var externalIconOffsetDp = CapsuleBarKeys.DEFAULT_LEFT_ICON_OFFSET
    private var structureErrorLogged = false
    private val batteryRect = Rect()

    val hostClassName: String = host.javaClass.name
    val batteryClassName: String = battery.javaClass.name
    val containerClassName: String = iconContainer.javaClass.name

    fun isTakeoverActive(): Boolean = !destroyed && takeover.isActive()

    fun isDestroyed(): Boolean = destroyed

    fun capsuleViewOrNull(): CircularStatusView? = if (destroyed) null else capsuleView

    fun updateConfig(cfg: CapsuleConfig) {
        if (destroyed) return
        externalIconOffsetDp = CapsuleBarKeys.clampLeftIconOffset(cfg.leftIconOffsetDp)
        capsuleView?.applyVisualConfig(cfg)
        syncHorizontalLimit()
        if (takeover.isActive()) syncExternalIconOffset()
    }

    fun applyState(state: CapsuleState) {
        if (!isTakeoverActive()) return
        runCatching { state.applySnapshotToView(capsuleView ?: return) }
            .onFailure { HookHelper.log("CapsuleBar session apply state failed @ $location", it) }
    }

    /**
     * 接管宿主：添加胶囊、把三个原生电池子 View 归零、关闭祖先裁剪并触发重新布局。
     * 返回 false 时原生电池状态保持不变或已由回滚完整恢复。
     */
    fun activate(cfg: CapsuleConfig, state: CapsuleState): Boolean {
        if (destroyed) return false
        externalIconOffsetDp = CapsuleBarKeys.clampLeftIconOffset(cfg.leftIconOffsetDp)
        if (takeover.isActive()) {
            capsuleView?.applyVisualConfig(cfg)
            syncHorizontalLimit()
            syncExternalIconOffset()
            applyState(state)
            return true
        }
        val capsule = capsuleView ?: createCapsule().also { capsuleView = it }
        capsule.applyVisualConfig(cfg)
        runCatching { state.applySnapshotToView(capsule) }
            .onFailure {
                HookHelper.log("CapsuleBar session state apply failed @ $location", it)
                return false
            }
        if (!takeover.activate(takeoverTarget) { syncTintFromFields() }) return false
        runCatching { CapsuleSlotIconManager.syncContainer(iconContainer, CapsuleBarRuntime.config) }
            .onFailure { HookHelper.log("CapsuleBar session slot sync failed @ $location", it) }
        HookHelper.log(
            "CapsuleBar session activated @ $location host=$hostClassName " +
                "battery=$batteryClassName icons=$containerClassName"
        )
        return true
    }

    fun deactivate() {
        if (destroyed && !takeover.isActive()) return
        if (takeover.deactivate(takeoverTarget)) {
            capsuleView?.applyHorizontalTranslationLimit(Float.POSITIVE_INFINITY)
            runCatching { CapsuleSlotIconManager.restoreContainer(iconContainer) }
                .onFailure { HookHelper.log("CapsuleBar session slot restore failed @ $location", it) }
            HookHelper.log("CapsuleBar session deactivated @ $location")
        }
    }

    fun destroy() {
        if (destroyed) return
        deactivate()
        runCatching { CapsuleSlotIconManager.restoreContainer(iconContainer) }
        resetExternalIconOffset()
        capsuleView = null
        destroyed = true
    }

    /** 原生电池 onMeasure 之后：测量胶囊并覆盖电池的 measured 尺寸；失败则回滚整个接管。 */
    fun afterMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!isTakeoverActive()) return
        takeover.afterMeasure(takeoverTarget)
    }

    /** 原生电池 onLayout 之后：把胶囊放在电池内容区中心；失败则回滚整个接管。 */
    fun afterLayout() {
        if (!isTakeoverActive()) return
        takeover.afterLayout(takeoverTarget)
        if (isTakeoverActive()) {
            syncHorizontalLimit()
            syncExternalIconOffset()
        }
    }

    fun requestLayout() {
        if (!isTakeoverActive()) return
        battery.forceLayout()
        battery.requestLayout()
    }

    /** 宿主电池容器即将测量：强制原生电池重新测量，避免复用缓存的旧宽度。 */
    fun prepareBatteryMeasure() {
        if (!isTakeoverActive()) return
        battery.forceLayout()
    }

    /** 胶囊水平正偏移不得超过宿主右边界；负偏移不受右侧限制。 */
    private fun syncHorizontalLimit() {
        val capsule = capsuleView ?: return
        if (!isTakeoverActive()) return
        if (host.width <= 0 || battery.width <= 0 || capsule.width <= 0) return
        val hostGroup = host as? ViewGroup ?: return
        // offsetDescendantRectToMyCoords 会把传入 rect 当作 battery 本地坐标再叠加祖先偏移，复用前必须清零。
        batteryRect.setEmpty()
        hostGroup.offsetDescendantRectToMyCoords(battery, batteryRect)
        val baseRight = batteryRect.left + capsule.right
        capsule.applyHorizontalTranslationLimit(
            CapsuleBarMath.maxCapsuleTranslationPx(host.width, baseRight)
        )
    }

    /** 同步左侧图标组水平位移；胶囊向左偏移时同步左移避免重叠，向右偏移不移动图标组。 */
    fun syncExternalIconOffset() {
        if (destroyed) {
            resetExternalIconOffset()
            return
        }
        val desired = if (takeover.isActive()) {
            val density = iconContainer.resources.displayMetrics.density
            CapsuleBarMath.shiftedExternalIconOffsetPx(
                offsetDp = externalIconOffsetDp,
                capsuleExtraLeftShiftPx = capsuleView?.extraLeftIconShiftPx ?: 0f,
                density = density,
            )
        } else {
            0f
        }
        if (iconContainer.translationX != desired) iconContainer.translationX = desired
    }

    private fun resetExternalIconOffset() {
        if (iconContainer.translationX != 0f) iconContainer.translationX = 0f
    }

    /** 从原生电池字段读取颜色状态，等价于 MiuiBatteryMeterView.updateLightDarkTint 的决策。 */
    fun syncTintFromFields() {
        if (!isTakeoverActive()) return
        val capsule = capsuleView ?: return
        val useTint = Reflect.getObjectField(battery, "mUseTint") as? Boolean ?: return
        val tintColor = Reflect.getObjectField(battery, "mTintColor") as? Int ?: return
        val lightColor = Reflect.getObjectField(battery, "mLightColor") as? Int ?: return
        val darkColor = Reflect.getObjectField(battery, "mDarkColor") as? Int ?: return
        val darkIntensity = Reflect.getObjectField(battery, "mDarkIntensity") as? Float ?: return
        val areas = Reflect.getObjectField(battery, "mTintAreas") as? Collection<*> ?: emptyList<Any>()
        val inArea = isInAreas(areas)
        val color = CapsuleTint.resolve(
            useTint = useTint,
            inDarkArea = inArea,
            darkIntensity = darkIntensity,
            tintColor = tintColor,
            lightColor = lightColor,
            darkColor = darkColor,
        )
        if (color == lastTint) return
        lastTint = color
        capsule.updateTint(color)
    }

    private fun isInAreas(areas: Collection<*>): Boolean {
        if (areas.isEmpty()) return true
        if (battery.width <= 0) return false
        val loc = IntArray(2)
        battery.getLocationOnScreen(loc)
        for (area in areas) {
            if (area !is Rect) continue
            if (CapsuleTint.isInArea(loc[0], battery.width, area.left, area.right, area.top)) {
                return true
            }
        }
        return false
    }

    private fun createCapsule(): CircularStatusView {
        val view = CircularStatusView(battery.context)
        view.tag = CapsuleBarSlots.capsuleTag(location)
        view.setOnClickListener { CapsuleBarRuntime.handleTap(it.context) }
        view.setOnLongClickListener { CapsuleBarRuntime.handleLongPress(it.context) }
        return view
    }

    private fun resolveBatteryChildren(): List<View>? {
        val names = listOf("mBatteryDigitalView", "mBatteryChargingView", "mBatteryPercentContainer")
        val resolved = ArrayList<View>(names.size)
        val missing = ArrayList<String>()
        for (name in names) {
            val view = runCatching { Reflect.getObjectField(battery, name) as? View }.getOrNull()
            if (view == null) missing.add(name) else resolved.add(view)
        }
        if (missing.isNotEmpty()) {
            logStructure("native battery children missing: ${missing.joinToString()}")
            return null
        }
        return resolved
    }

    private fun logStructure(message: String) {
        if (structureErrorLogged) return
        structureErrorLogged = true
        HookHelper.log("CapsuleBar session skipped @ $location host=$hostClassName: $message")
    }

    private inner class AndroidTakeoverTarget : CapsuleTakeoverTarget<ViewGroup> {

        override fun resolveNativeChildren(): List<Any>? {
            val children = resolveBatteryChildren() ?: return null
            for (child in children) {
                if (child.parent !== battery) {
                    logStructure("native child ${child.javaClass.simpleName} is not a battery child")
                    return null
                }
            }
            return children
        }

        override fun saveChildLayoutParams(child: Any): Any? = (child as View).layoutParams

        override fun zeroChildLayoutParams(child: Any) {
            // MiuiBatteryMeterView.onMeasure calls measureChildWithMargins before our after-hook.
            (child as View).layoutParams = ViewGroup.MarginLayoutParams(0, 0)
        }

        override fun restoreChildLayoutParams(child: Any, saved: Any?) {
            val view = child as? View ?: return
            val params = saved as? ViewGroup.LayoutParams ?: return
            if (view.parent === battery) view.layoutParams = params
        }

        override fun attachCapsule(): Boolean {
            val capsule = capsuleView ?: return false
            return when {
                capsule.parent == null -> {
                    capsule.layoutParams = ViewGroup.MarginLayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    battery.addView(capsule)
                    true
                }
                capsule.parent === battery -> true
                else -> {
                    logStructure("capsule has unexpected parent ${capsule.parent}")
                    false
                }
            }
        }

        override fun detachCapsule() {
            val capsule = capsuleView ?: return
            if (capsule.parent === battery) battery.removeView(capsule)
        }

        override fun clipContainers(): List<ViewGroup> {
            // 胶囊和左侧图标组会跨出电池容器左右边界：收集电池到宿主之间原生开启裁剪的容器
            //（如控制中心 status_bar_area），关闭并引用计数恢复；不触碰 iconContainer 自身裁剪，
            // 避免其内部依赖裁剪隐藏的零尺寸视图越界；不越过宿主。
            val containers = ArrayList<ViewGroup>(4)
            fun addIfNeeded(container: ViewGroup) {
                if (container === iconContainer) return
                if (!CapsuleResidualPolicy.needsClipDisable(container.clipChildren, container.clipToPadding)) return
                if (containers.none { it === container }) containers.add(container)
            }
            addIfNeeded(battery)
            var current = battery.parent as? ViewGroup
            var depth = 0
            while (current != null && depth < 32) {
                addIfNeeded(current)
                if (current === host) break
                current = current.parent as? ViewGroup
                depth++
            }
            val scope = if (containers.isEmpty()) {
                "none"
            } else {
                containers.joinToString(",") { it.javaClass.simpleName }
            }
            HookHelper.log("CapsuleBar session clip scope @ $location: $scope")
            return containers
        }

        override fun measureCapsule(): CapsuleSize {
            val capsule = capsuleView ?: throw IllegalStateException("capsule missing")
            capsule.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            return CapsuleSize(capsule.measuredWidth, capsule.measuredHeight)
        }

        override fun capsuleMeasuredSize(): CapsuleSize {
            val capsule = capsuleView ?: throw IllegalStateException("capsule missing")
            return CapsuleSize(capsule.measuredWidth, capsule.measuredHeight)
        }

        override fun batteryMeasuredSize(): CapsuleSize =
            CapsuleSize(battery.measuredWidth, battery.measuredHeight)

        override fun batteryLayoutSize(): CapsuleSize = CapsuleSize(battery.width, battery.height)

        override fun batteryPadding(): CapsuleInsets = CapsuleInsets(
            battery.paddingLeft,
            battery.paddingTop,
            battery.paddingRight,
            battery.paddingBottom,
        )

        override fun setBatteryMeasuredSize(size: CapsuleSize) {
            setMeasuredDimension(battery, size.width, size.height)
        }

        override fun layoutCapsule(left: Int, top: Int, width: Int, height: Int) {
            val capsule = capsuleView ?: throw IllegalStateException("capsule missing")
            capsule.layout(left, top, left + width, top + height)
        }

        override fun syncTint() = syncTintFromFields()

        override fun requestBatteryLayout() {
            // 清除 measure cache 并强制布局，使容器本轮 onMeasure/onLayout 读到胶囊宽度。
            battery.forceLayout()
            battery.requestLayout()
        }

        override fun onTakeoverChanged(active: Boolean) {
            if (active) syncHorizontalLimit()
            syncExternalIconOffset()
            HookHelper.log(
                "CapsuleBar session takeover=${if (active) "active" else "released"} @ $location"
            )
        }

        override fun logMeasureFailure(error: Throwable) {
            HookHelper.log("CapsuleBar session measure failed, takeover rolled back @ $location", error)
        }

        override fun logLayoutFailure(error: Throwable) {
            HookHelper.log("CapsuleBar session layout failed, takeover rolled back @ $location", error)
        }

        override fun logActivationFailure(error: Throwable) {
            HookHelper.log("CapsuleBar session activation failed @ $location", error)
        }

        override fun logCleanupFailure(stage: String, error: Throwable) {
            HookHelper.log("CapsuleBar session rollback $stage failed @ $location", error)
        }
    }

    private companion object {
        @Suppress("DiscouragedPrivateApi")
        val setMeasuredDimensionMethod = runCatching {
            View::class.java
                .getDeclaredMethod("setMeasuredDimension", java.lang.Integer.TYPE, java.lang.Integer.TYPE)
                .apply { isAccessible = true }
        }.getOrNull()

        fun setMeasuredDimension(view: View, width: Int, height: Int) {
            val method = setMeasuredDimensionMethod
                ?: throw NoSuchMethodException("View#setMeasuredDimension")
            method.invoke(view, width, height)
        }
    }
}
