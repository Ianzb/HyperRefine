/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: reads CapsuleConfig, caches resolved colors/resource ids and reuses draw objects;
 * the visual offset is a pure local translation so the view stays inside the native battery layout.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewParent
import android.view.animation.DecelerateInterpolator
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 状态栏胶囊 / 圆环绘制视图，含两套样式、电量进度、Wi-Fi / 流量 / 信号点阵与手势防劫持。 */
class CircularStatusView(context: Context) : View(context) {

    var batteryLevel = 91
    var isCharging: Boolean = false
        private set
    var wifiConnected = false
    var wifiLevel = 0
    var cellularDataActive = false
    var sim1Level = -1
    var sim2Level = -1
    var sim1Is5G = false
    var sim2Is5G = false
    var sim1Roam = false
    var sim2Roam = false
    var sim1NetGen = "4G"
    var sim2NetGen = "4G"
    var dataSlot = -1
    var isPowerSaveMode = false
    var lowBattThreshold = CapsuleBarKeys.DEFAULT_LOW_BATT_THRESHOLD
    var vpnOnWifi = false
    var vpnCellularSlot = -1

    var style = CapsuleBarKeys.STYLE_CAPSULE
        private set
    var scalePercent = CapsuleBarKeys.DEFAULT_SCALE
        private set
    var offsetXdp = CapsuleBarKeys.DEFAULT_OFFSET_X
        private set
    var offsetYdp = CapsuleBarKeys.DEFAULT_OFFSET_Y
        private set
    /** 胶囊水平负偏移转给外部左侧图标组的额外左移像素。 */
    var extraLeftIconShiftPx = 0f
        private set
    private var desiredTranslationX = 0f
    private var maxRightTranslationX = Float.POSITIVE_INFINITY
    var colorMode = CapsuleBarKeys.COLOR_MODE_MONET
        private set
    private var customChargeColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_CHARGE_COLOR)!!
    private var customLowBattColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_LOW_BATT_COLOR)!!
    private var customPowerSaveColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_POWER_SAVE_COLOR)!!
    private var customVpnColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_VPN_COLOR)!!
    private var innerGapDp = CapsuleBarKeys.DEFAULT_INNER_GAP
    private var cellDisplayMode = CapsuleBarKeys.DEFAULT_CELL_DISPLAY
    private var capsuleFillEnabled = CapsuleBarKeys.DEFAULT_FILL_ENABLED
    private var capsuleFillColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_FILL_COLOR)!!
    private var capsuleFillAlpha = CapsuleBarKeys.DEFAULT_FILL_ALPHA
    var hapticEnabled = CapsuleBarKeys.DEFAULT_HAPTIC_ENABLED
    var hasGestureActive = true
    var hasTapAction = true
    var hasLongPressAction = true
    private var suppressSystemHaptic = false

    var tintColor: Int = Color.WHITE
        private set

    private var chargeAnimFraction = 1f
    private var chargeAnimator: ValueAnimator? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var passedToShade = false
    private val touchSlop: Int

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        isFakeBoldText = true
    }

    private val ccwPath = Path()
    private val progressPath = Path()
    private val pathMeasure = PathMeasure()
    private val arcRect = RectF()
    private val leftArcRect = RectF()
    private val rightArcRect = RectF()
    private val wifiArcRect = RectF()
    private val inkRect = Rect()
    private val tmpRect = Rect()
    private val fontMetrics = Paint.FontMetrics()
    private val hsvBuf = FloatArray(3)
    private val topGroup = FloatArray(5)
    private val botGroup = FloatArray(5)

    // 每次绘制在 4 种主题色间切换；仅在 tint / 颜色配置 / 主题变化时重算
    private var colorsValid = false
    private var cacheTint = 0
    private var cacheMode = ""
    private var cacheCharge = 0
    private var cacheLowBatt = 0
    private var cachePowerSave = 0
    private var cacheVpn = 0
    private var colorVpnAccent = Color.WHITE
    private var colorLowBatt = Color.WHITE
    private var colorPowerSave = Color.WHITE
    private var colorCharge = Color.WHITE

    private var drawErrorLogged = false

    init {
        touchSlop = maxOf(8, ViewConfiguration.get(context).scaledTouchSlop)
    }

    fun applyVisualConfig(cfg: CapsuleConfig) {
        val oldStyle = style
        val oldScale = scalePercent
        val oldOffsetX = offsetXdp
        val oldOffsetY = offsetYdp
        val oldColorMode = colorMode
        val oldCharge = customChargeColor
        val oldLow = customLowBattColor
        val oldPower = customPowerSaveColor
        val oldVpn = customVpnColor
        val oldFillEnabled = capsuleFillEnabled
        val oldFillColor = capsuleFillColor
        val oldFillAlpha = capsuleFillAlpha
        val oldGap = innerGapDp
        val oldDisplay = cellDisplayMode
        val oldThreshold = lowBattThreshold
        val oldHaptic = hapticEnabled
        val oldGesture = hasGestureActive

        style = CapsuleBarKeys.styleOf(cfg.style)
        scalePercent = CapsuleBarKeys.clampScale(cfg.scalePercent)
        offsetXdp = CapsuleBarKeys.clampOffsetX(cfg.offsetXdp)
        offsetYdp = CapsuleBarKeys.clampOffsetY(cfg.offsetYdp)
        lowBattThreshold = CapsuleBarKeys.clampThreshold(cfg.lowBattThreshold)
        colorMode = CapsuleBarKeys.colorModeOf(cfg.colorMode)
        customChargeColor = cfg.customChargeColor
        customLowBattColor = cfg.customLowBattColor
        customPowerSaveColor = cfg.customPowerSaveColor
        customVpnColor = cfg.customVpnColor
        innerGapDp = CapsuleBarKeys.clampInnerGap(cfg.innerGapDp)
        cellDisplayMode = CapsuleBarKeys.cellDisplayOf(cfg.cellDisplayMode)
        capsuleFillEnabled = cfg.fillEnabled
        capsuleFillColor = cfg.fillColor
        capsuleFillAlpha = CapsuleBarKeys.clampFillAlpha(cfg.fillAlpha)
        hapticEnabled = cfg.hapticEnabled
        hasGestureActive = cfg.hasAnyGesture
        hasTapAction = cfg.hasTapAction
        hasLongPressAction = cfg.hasLongPressAction

        val colorsChanged = oldColorMode != colorMode || oldCharge != customChargeColor ||
            oldLow != customLowBattColor || oldPower != customPowerSaveColor ||
            oldVpn != customVpnColor
        if (colorsChanged) colorsValid = false

        val offsetChanged = oldOffsetX != offsetXdp
        if (offsetChanged || oldOffsetY != offsetYdp) {
            syncOffsetTranslation()
        }
        if (oldStyle != style || oldScale != scalePercent) {
            requestLayout()
        }
        val visualChanged = colorsChanged || offsetChanged || oldOffsetY != offsetYdp ||
            oldFillEnabled != capsuleFillEnabled || oldFillColor != capsuleFillColor ||
            oldFillAlpha != capsuleFillAlpha || oldGap != innerGapDp ||
            oldDisplay != cellDisplayMode || oldThreshold != lowBattThreshold ||
            oldHaptic != hapticEnabled || oldGesture != hasGestureActive
        if (visualChanged) invalidate()
    }

    fun updateTint(color: Int) {
        if (tintColor == color) return
        tintColor = color
        colorsValid = false
        invalidate()
    }

    private fun syncOffsetTranslation() {
        // 原生电池槽位紧贴容器边缘，胶囊描边比原生图标更满；默认向屏幕内侧收 1dp 做视觉对齐。
        val inset = dp2px(OPTICAL_INSET_DP)
        val opticalInset = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) inset else -inset
        val plan = CapsuleBarMath.planHorizontalOffsets(
            offsetXdp = offsetXdp,
            opticalInsetPx = opticalInset,
            density = resources.displayMetrics.density,
        )
        desiredTranslationX = plan.capsuleTranslationPx
        extraLeftIconShiftPx = plan.extraLeftIconShiftPx
        applyClampedTranslationX()
        translationY = dp2px(offsetYdp.toFloat())
    }

    /** 托管会话按宿主右边界限制胶囊正向位移；预览/默认不限制。 */
    fun applyHorizontalTranslationLimit(maxRightPx: Float) {
        if (maxRightTranslationX == maxRightPx) return
        maxRightTranslationX = maxRightPx
        applyClampedTranslationX()
    }

    private fun applyClampedTranslationX() {
        val clamped = CapsuleBarMath.clampCapsuleTranslationPx(desiredTranslationX, maxRightTranslationX)
        if (translationX != clamped) translationX = clamped
    }

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        syncOffsetTranslation()
    }

    private fun dp2px(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)

    fun setChargingState(charging: Boolean) {
        if (isCharging == charging) return
        isCharging = charging
        if (charging) startChargeAnimationOnce() else stopChargeAnimation()
        invalidate()
    }

    private fun startChargeAnimationOnce() {
        stopChargeAnimation()
        chargeAnimFraction = 0f
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = 1100
        anim.repeatCount = 0
        anim.interpolator = DecelerateInterpolator(1.6f)
        anim.addUpdateListener { a ->
            chargeAnimFraction = a.animatedValue as Float
            invalidate()
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                chargeAnimFraction = 1f
                chargeAnimator = null
                invalidate()
            }
        })
        chargeAnimator = anim
        anim.start()
    }

    private fun stopChargeAnimation() {
        chargeAnimator?.let {
            it.cancel()
            chargeAnimator = null
        }
        chargeAnimFraction = 1f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncOffsetTranslation()
        if (isCharging && chargeAnimFraction < 1f && chargeAnimator == null) {
            startChargeAnimationOnce()
        }
    }

    override fun onDetachedFromWindow() {
        chargeAnimator?.let {
            it.cancel()
            chargeAnimator = null
        }
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncOffsetTranslation()
        colorsValid = false
        invalidate()
    }

    private fun ensureColorCache() {
        if (colorsValid && cacheTint == tintColor && cacheMode == colorMode &&
            cacheCharge == customChargeColor && cacheLowBatt == customLowBattColor &&
            cachePowerSave == customPowerSaveColor && cacheVpn == customVpnColor
        ) {
            return
        }
        colorCharge = resolveChargeBarColorRaw()
        colorVpnAccent = resolveVpnAccentColorRaw()
        colorLowBatt = resolveLowBattColorRaw()
        colorPowerSave = resolvePowerSaveColorRaw()
        cacheTint = tintColor
        cacheMode = colorMode
        cacheCharge = customChargeColor
        cacheLowBatt = customLowBattColor
        cachePowerSave = customPowerSaveColor
        cacheVpn = customVpnColor
        colorsValid = true
    }

    private fun isCustomColorMode(): Boolean = colorMode == CapsuleBarKeys.COLOR_MODE_CUSTOM

    private fun isAccentDisabled(): Boolean = colorMode == CapsuleBarKeys.COLOR_MODE_OFF

    private fun resolveChargeBarColorRaw(): Int {
        if (isAccentDisabled()) return tintColor
        if (isCustomColorMode()) return customChargeColor
        val col = lookupSystemColor(
            arrayOf("system_accent1_200", "system_accent1_300", "system_accent1_100")
        )
        if (col != 0) return col
        val tv = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.colorAccent, tv, true)) {
            return tv.data
        }
        return CapsuleColorUtils.parse("#60A5FA")!!
    }

    private fun resolveVpnAccentColorRaw(): Int {
        if (isAccentDisabled()) return tintColor
        if (isCustomColorMode()) return customVpnColor
        val isDarkIcons = CapsuleColorUtils.isDark(tintColor)
        val names = if (isDarkIcons) {
            arrayOf("system_accent1_500", "system_accent1_400", "system_accent1_600")
        } else {
            arrayOf("system_accent1_300", "system_accent1_400", "system_accent1_200")
        }
        val col = lookupSystemColor(names)
        if (col != 0) return col
        val base = resolveChargeBarColorRaw()
        Color.colorToHSV(base, hsvBuf)
        hsvBuf[1] = minOf(1f, hsvBuf[1] * 1.15f)
        hsvBuf[2] = maxOf(0.40f, hsvBuf[2] * (if (isDarkIcons) 0.78f else 0.88f))
        return Color.HSVToColor(hsvBuf)
    }

    private fun resolveLowBattColorRaw(): Int {
        if (isAccentDisabled()) return tintColor
        if (isCustomColorMode()) return customLowBattColor
        val isDarkIcons = CapsuleColorUtils.isDark(tintColor)
        val names = if (isDarkIcons) {
            arrayOf("system_error_600", "system_error_500")
        } else {
            arrayOf("system_error_300", "system_error_200")
        }
        val col = lookupSystemColor(names)
        if (col != 0) return col
        return if (isDarkIcons) CapsuleColorUtils.parse("#BA1A1A")!!
        else CapsuleColorUtils.parse("#FF897D")!!
    }

    private fun resolvePowerSaveColorRaw(): Int {
        if (isAccentDisabled()) return tintColor
        if (isCustomColorMode()) return customPowerSaveColor
        val isDarkIcons = CapsuleColorUtils.isDark(tintColor)
        return if (isDarkIcons) CapsuleColorUtils.parse("#B87D00")!!
        else CapsuleColorUtils.parse("#FDD663")!!
    }

    private fun lookupSystemColor(names: Array<String>): Int {
        val res = resources
        for (name in names) {
            val id = colorResId(res, name)
            if (id != 0) {
                try {
                    return res.getColor(id, context.theme)
                } catch (_: Throwable) {
                }
            }
        }
        return 0
    }

    private fun resolveActiveBatteryBarColor(): Int {
        ensureColorCache()
        val isLowBattRed = lowBattThreshold > 0 && batteryLevel <= lowBattThreshold
        return if (isCharging) {
            colorCharge
        } else if (isLowBattRed) {
            colorLowBatt
        } else if (isPowerSaveMode) {
            colorPowerSave
        } else {
            tintColor
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val scale = scalePercent / 100f
        val isRing = style == CapsuleBarKeys.STYLE_RING
        val baseW = if (isRing) BASE_RING_WIDTH_DP else BASE_CAPSULE_WIDTH_DP
        val baseH = if (isRing) BASE_RING_HEIGHT_DP else BASE_HEIGHT_DP
        val wPx = maxOf(1, Math.round(dp2px(baseW * scale)))
        val hPx = maxOf(1, Math.round(dp2px(baseH * scale)))
        setMeasuredDimension(wPx, hPx)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        try {
            ensureColorCache()
            if (style == CapsuleBarKeys.STYLE_RING) {
                drawRingStyle(canvas, w, h)
            } else {
                drawCapsuleStyle(canvas, w, h)
            }
        } catch (t: Throwable) {
            if (!drawErrorLogged) {
                drawErrorLogged = true
                HookHelper.log("CapsuleBar draw error", t)
            }
        }
    }

    private fun drawRingStyle(canvas: Canvas, w: Float, h: Float) {
        val minDim = minOf(w, h)
        val strokeW = minDim * 0.072f
        val pad = strokeW * 0.85f
        val cx = w / 2f
        val radius = (minDim - pad * 2f) / 2f
        val cy = pad + radius

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        if (capsuleFillEnabled) {
            drawInteriorFill(canvas, arcRect, radius, true)
        }
        val startAngle = 148f
        val totalSweep = 244f

        strokePaint.strokeWidth = strokeW
        strokePaint.color = CapsuleColorUtils.adjustAlpha(tintColor, 0.25f)
        canvas.drawArc(arcRect, startAngle, totalSweep, false, strokePaint)

        val clampedPct = maxOf(0f, minOf(1f, batteryLevel / 100f))
        val sweep = totalSweep * clampedPct * if (isCharging) chargeAnimFraction else 1f
        if (sweep > 0f) {
            strokePaint.color = resolveActiveBatteryBarColor()
            canvas.drawArc(arcRect, startAngle, sweep, false, strokePaint)
        }

        val vpnAccentColor = if (vpnOnWifi || vpnCellularSlot >= 0) colorVpnAccent else tintColor

        val iconSize = radius * 0.78f
        val iconCy = cy - radius * 0.16f
        if (wifiConnected) {
            drawWifiIcon(canvas, cx, iconCy, iconSize, true, wifiLevel, vpnAccentColor, strokeW)
        } else if (cellularDataActive) {
            val vpnOnData = vpnCellularSlot >= 0 && !vpnOnWifi
            val cellCol = if (vpnOnData) vpnAccentColor else tintColor
            if (cellDisplayMode == CapsuleBarKeys.CELL_DISPLAY_GEN) {
                drawCellularGenText(canvas, cx, iconCy, radius * 0.72f, resolveActiveCellularGen(), cellCol)
            } else {
                drawCellularDataIcon(canvas, cx, iconCy, iconSize * 0.88f, cellCol, strokeW)
            }
        } else {
            drawWifiIcon(canvas, cx, iconCy, iconSize, false, 0, vpnAccentColor, strokeW)
        }

        val hasSim1 = sim1Level >= 0
        val hasSim2 = sim2Level >= 0
        val dualSim = hasSim1 && hasSim2

        val dotRadius = maxOf(1.2f, minDim * 0.040f)
        val maxSpanW = radius * 1.34f

        if (dualSim) {
            val topRowY = cy + radius * 0.46f
            val botRowY = minOf(h - dotRadius * 1.3f, topRowY + dotRadius * 3.0f)
            drawCenteredRingDots(
                canvas, cx, topRowY, maxSpanW, sim1Level, if (sim1Is5G) 5 else 4,
                vpnCellularSlot == 0 && !vpnOnWifi, vpnAccentColor, dotRadius
            )
            drawCenteredRingDots(
                canvas, cx, botRowY, maxSpanW, sim2Level, if (sim2Is5G) 5 else 4,
                vpnCellularSlot == 1 && !vpnOnWifi, vpnAccentColor, dotRadius
            )
        } else {
            val singleRowY = minOf(h - dotRadius * 1.3f, cy + radius * 0.62f)
            val lvl = if (hasSim1) sim1Level else if (hasSim2) sim2Level else 0
            val cnt = if (hasSim1) (if (sim1Is5G) 5 else 4)
            else if (hasSim2) (if (sim2Is5G) 5 else 4) else 4
            val vpn = (hasSim1 && vpnCellularSlot == 0 && !vpnOnWifi) ||
                (hasSim2 && vpnCellularSlot == 1 && !vpnOnWifi)
            drawCenteredRingDots(canvas, cx, singleRowY, maxSpanW, lvl, cnt, vpn, vpnAccentColor, dotRadius)
        }
    }

    private fun drawCenteredRingDots(
        canvas: Canvas,
        cx: Float,
        rowY: Float,
        maxSpanW: Float,
        level: Int,
        dotCount: Int,
        vpnActive: Boolean,
        vpnAccentColor: Int,
        dotRadius: Float,
    ) {
        val spacing = if (dotCount > 1) minOf(dotRadius * 4.2f, maxSpanW / (dotCount - 1)) else 0f
        val totalSpan = (dotCount - 1) * spacing
        val startX = cx - totalSpan / 2f
        val litColor = if (vpnActive) vpnAccentColor else tintColor
        val litCount = CapsuleBarMath.litDotCount(level, dotCount)

        for (i in 0 until dotCount) {
            fillPaint.color = if (i < litCount) litColor else CapsuleColorUtils.adjustAlpha(tintColor, 0.25f)
            canvas.drawCircle(startX + i * spacing, rowY, dotRadius, fillPaint)
        }
    }

    private fun drawCapsuleStyle(canvas: Canvas, w: Float, h: Float) {
        val strokeW = h * 0.085f
        val pad = strokeW * 0.78f
        val left = pad
        val top = pad
        val right = w - pad
        val bottom = h - pad
        val radius = (bottom - top) / 2f
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f

        if (capsuleFillEnabled) {
            arcRect.set(left, top, right, bottom)
            drawInteriorFill(canvas, arcRect, radius, false)
        }

        val dotRadius = maxOf(1.5f, strokeW * 0.70f)
        val dotSpacing = w * 0.092f
        val metaTextSize = h * 0.24f
        val straightLeft = left + radius
        val straightRight = right - radius

        val hasSim1 = sim1Level >= 0
        val hasSim2 = sim2Level >= 0
        val dualSim = hasSim1 && hasSim2
        val hasTopDots = dualSim

        val topLevel = sim1Level
        val topDotCount = if (sim1Is5G) 5 else 4
        val topRoam = sim1Roam
        val topVpn = dualSim && (vpnCellularSlot == 0 && !vpnOnWifi)

        val botLevel: Int
        val botDotCount: Int
        val botRoam: Boolean
        val botVpn: Boolean
        if (dualSim) {
            botLevel = sim2Level
            botDotCount = if (sim2Is5G) 5 else 4
            botRoam = sim2Roam
            botVpn = vpnCellularSlot == 1 && !vpnOnWifi
        } else if (hasSim1) {
            botLevel = sim1Level
            botDotCount = if (sim1Is5G) 5 else 4
            botRoam = sim1Roam
            botVpn = vpnCellularSlot == 0 && !vpnOnWifi
        } else if (hasSim2) {
            botLevel = sim2Level
            botDotCount = if (sim2Is5G) 5 else 4
            botRoam = sim2Roam
            botVpn = vpnCellularSlot == 1 && !vpnOnWifi
        } else {
            botLevel = 0
            botDotCount = 4
            botRoam = false
            botVpn = false
        }

        if (hasTopDots) {
            rowGroup(straightLeft, straightRight, topDotCount, topRoam, dotSpacing, dotRadius, metaTextSize, topGroup)
        }
        rowGroup(straightLeft, straightRight, botDotCount, botRoam, dotSpacing, dotRadius, metaTextSize, botGroup)

        val botGapLeft = botGroup[0]
        val botGapRight = botGroup[1]
        val topGapLeft = if (hasTopDots) topGroup[0] else straightLeft
        val topGapRight = if (hasTopDots) topGroup[1] else straightRight

        ccwPath.reset()
        ccwPath.moveTo(botGapLeft, bottom)
        if (botGapLeft > left + radius) {
            ccwPath.lineTo(left + radius, bottom)
        }
        leftArcRect.set(left, top, left + 2f * radius, bottom)
        ccwPath.arcTo(leftArcRect, 90f, 180f, false)

        if (hasTopDots) {
            if (topGapLeft > left + radius) {
                ccwPath.lineTo(topGapLeft, top)
            }
            ccwPath.moveTo(topGapRight, top)
        }
        if (right - radius > (if (hasTopDots) topGapRight else left + radius)) {
            ccwPath.lineTo(right - radius, top)
        }
        rightArcRect.set(right - 2f * radius, top, right, bottom)
        ccwPath.arcTo(rightArcRect, -90f, 180f, false)

        if (right - radius > botGapRight) {
            ccwPath.lineTo(botGapRight, bottom)
        }

        strokePaint.strokeWidth = strokeW
        strokePaint.color = CapsuleColorUtils.adjustAlpha(tintColor, 0.25f)
        canvas.drawPath(ccwPath, strokePaint)

        pathMeasure.setPath(ccwPath, false)
        val seg1Len = pathMeasure.length
        var seg2Len = 0f
        if (pathMeasure.nextContour()) {
            seg2Len = pathMeasure.length
        }
        val totalLen = seg1Len + seg2Len

        val clampedPct = maxOf(0f, minOf(1f, batteryLevel / 100f))
        val targetLen = totalLen * clampedPct
        val activeBarColor = resolveActiveBatteryBarColor()
        val drawLen = if (isCharging) targetLen * chargeAnimFraction else targetLen

        if (drawLen > 0f) {
            strokePaint.color = activeBarColor
            pathMeasure.setPath(ccwPath, false)
            progressPath.reset()
            val firstDraw = minOf(drawLen, seg1Len)
            if (firstDraw > 0f) {
                pathMeasure.getSegment(0f, firstDraw, progressPath, true)
                canvas.drawPath(progressPath, strokePaint)
            }
            if (drawLen > seg1Len && pathMeasure.nextContour()) {
                progressPath.reset()
                val secondDraw = minOf(drawLen - seg1Len, seg2Len)
                if (secondDraw > 0f) {
                    pathMeasure.getSegment(0f, secondDraw, progressPath, true)
                    canvas.drawPath(progressPath, strokePaint)
                }
            }
        }

        val vpnAccentColor = if (vpnOnWifi || vpnCellularSlot >= 0) colorVpnAccent else tintColor

        if (hasTopDots) {
            drawSignalDots(
                canvas, top, topGroup, topLevel, topDotCount,
                topVpn, vpnAccentColor, topRoam, dotSpacing, dotRadius, metaTextSize
            )
        }
        drawSignalDots(
            canvas, bottom, botGroup, botLevel, botDotCount,
            botVpn, vpnAccentColor, botRoam, dotSpacing, dotRadius, metaTextSize
        )

        val batText = batteryLevel.toString()
        val batTextSize = h * 0.49f
        textPaint.style = Paint.Style.FILL
        textPaint.strokeWidth = 0f
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = batTextSize
        inkRect.set(0, 0, 0, 0)
        try {
            textPaint.getTextBounds(batText, 0, batText.length, inkRect)
        } catch (_: Throwable) {
            inkRect.set(0, 0, 0, 0)
        }
        val batW = textPaint.measureText(batText)
        val batHalfW = (if (inkRect.width() > 0) inkRect.width().toFloat() else batW) * 0.5f

        val useGenText = !wifiConnected && cellularDataActive &&
            cellDisplayMode == CapsuleBarKeys.CELL_DISPLAY_GEN
        val genText = if (useGenText) resolveActiveCellularGen() else null
        val genTextSize = h * 0.46f
        val iconHalfW: Float
        if (useGenText && genText != null) {
            textPaint.textSize = genTextSize
            val genStroke = maxOf(0.8f, genTextSize * 0.045f)
            iconHalfW = textPaint.measureText(genText) * 0.5f + genStroke * 0.5f
        } else {
            iconHalfW = capsuleIconHalfWidth(h, wifiConnected || !cellularDataActive)
        }

        val baseHalfDist = (right - left) * 0.235f
        val effectiveGapDp = CapsuleBarKeys.effectiveInnerGapDp(innerGapDp)
        val deltaHalf = dp2px(effectiveGapDp * (scalePercent / 100f)) * 0.5f
        val innerHalfSpan = (right - left) * 0.5f - strokeW * 0.5f
        val halfDist = CapsuleBarMath.capsuleHalfDistance(
            baseHalfDist = baseHalfDist,
            deltaHalf = deltaHalf,
            iconHalfWidth = iconHalfW,
            batteryHalfWidth = batHalfW,
            innerHalfSpan = innerHalfSpan,
            edgeMargin = strokeW * 0.5f,
            minGap = dp2px(0.75f),
        )

        val netIconCx = cx - halfDist
        val batCenterX = cx + halfDist

        if (wifiConnected) {
            drawWifiIcon(canvas, netIconCx, cy, h * 0.48f, true, wifiLevel, vpnAccentColor, strokeW)
        } else if (cellularDataActive) {
            val vpnOnData = vpnCellularSlot >= 0 && !vpnOnWifi
            val cellCol = if (vpnOnData) vpnAccentColor else tintColor
            if (useGenText && genText != null) {
                drawCellularGenText(canvas, netIconCx, cy, genTextSize, genText, cellCol)
            } else {
                drawCellularDataIcon(canvas, netIconCx, cy, h * 0.44f, cellCol, strokeW)
            }
        } else {
            drawWifiIcon(canvas, netIconCx, cy, h * 0.48f, false, 0, vpnAccentColor, strokeW)
        }

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = tintColor
        textPaint.textSize = batTextSize
        val batX = if (inkRect.width() > 0) {
            batCenterX - (inkRect.left + inkRect.right) * 0.5f
        } else {
            batCenterX - batW * 0.5f
        }

        val textBaseline = if (inkRect.height() > 0) {
            CapsuleBarMath.centeredGlyphBaseline(cy, inkRect.top, inkRect.bottom)
        } else {
            textPaint.getFontMetrics(fontMetrics)
            cy - (fontMetrics.ascent + fontMetrics.descent) / 2f
        }
        canvas.drawText(batText, batX, textBaseline, textPaint)
    }

    /** capsule 样式内网络图标的实际水平半宽（含描边圆帽），用于收紧内部间距且不重叠。 */
    private fun capsuleIconHalfWidth(h: Float, wifiStyle: Boolean): Float {
        val size = h * if (wifiStyle) 0.48f else 0.44f
        val stroke = maxOf(1.8f, size * 0.165f)
        return if (wifiStyle) {
            size * 0.74f * 0.70710678f + stroke * 0.70710678f
        } else {
            size * 0.28f + size * 0.22f + stroke * 0.5f
        }
    }

    private fun resolveActiveCellularGen(): String = CapsuleBarMath.resolveActiveCellularGen(
        dataSlot, sim1Level, sim2Level, sim1NetGen, sim2NetGen, sim1Is5G, sim2Is5G
    )

    private fun drawCellularGenText(canvas: Canvas, cx: Float, cy: Float, textSize: Float, gen: String?, color: Int) {
        val genText = if (gen.isNullOrEmpty()) "4G" else gen
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = color
        textPaint.textSize = textSize
        textPaint.style = Paint.Style.FILL_AND_STROKE
        textPaint.strokeWidth = maxOf(0.8f, textSize * 0.045f)
        textPaint.strokeJoin = Paint.Join.ROUND
        tmpRect.set(0, 0, 0, 0)
        try {
            textPaint.getTextBounds(genText, 0, genText.length, tmpRect)
        } catch (_: Throwable) {
            tmpRect.set(0, 0, 0, 0)
        }
        val tw = textPaint.measureText(genText)
        val x = if (tmpRect.width() > 0) cx - (tmpRect.left + tmpRect.right) * 0.5f else cx - tw * 0.5f
        textPaint.getFontMetrics(fontMetrics)
        val baseline = cy - (fontMetrics.ascent + fontMetrics.descent) * 0.5f
        canvas.drawText(genText, x, baseline, textPaint)
        textPaint.style = Paint.Style.FILL
        textPaint.strokeWidth = 0f
    }

    private fun drawWifiIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        size: Float,
        connected: Boolean,
        level: Int,
        vpnAccentColor: Int,
        restoreStrokeW: Float,
    ) {
        val activeCol = if (connected) (if (vpnOnWifi) vpnAccentColor else tintColor) else CapsuleColorUtils.adjustAlpha(tintColor, 0.38f)
        val dimCol = CapsuleColorUtils.adjustAlpha(tintColor, 0.38f)

        val arcCenterY = cy + size * 0.34f
        val dotY = arcCenterY - size * 0.04f
        fillPaint.color = if (connected && level >= 1) activeCol else dimCol
        canvas.drawCircle(cx, dotY, size * 0.145f, fillPaint)

        strokePaint.strokeWidth = maxOf(1.8f, size * 0.165f)
        val r0 = size * 0.43f
        val r1 = size * 0.74f
        wifiArcRect.set(cx - r0, arcCenterY - r0, cx + r0, arcCenterY + r0)
        strokePaint.color = if (connected && level >= 2) activeCol else dimCol
        canvas.drawArc(wifiArcRect, -135f, 90f, false, strokePaint)
        wifiArcRect.set(cx - r1, arcCenterY - r1, cx + r1, arcCenterY + r1)
        strokePaint.color = if (connected && level >= 4) activeCol else dimCol
        canvas.drawArc(wifiArcRect, -135f, 90f, false, strokePaint)
        strokePaint.strokeWidth = restoreStrokeW
    }

    private fun drawCellularDataIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        size: Float,
        color: Int,
        restoreStrokeW: Float,
    ) {
        val sw = maxOf(1.8f, size * 0.165f)
        strokePaint.strokeWidth = sw
        strokePaint.color = color

        val dx = size * 0.28f
        val topY = cy - size * 0.38f
        val botY = cy + size * 0.38f
        val head = size * 0.22f

        val lx = cx - dx
        canvas.drawLine(lx, botY, lx, topY, strokePaint)
        canvas.drawLine(lx - head, topY + head, lx, topY, strokePaint)
        canvas.drawLine(lx + head, topY + head, lx, topY, strokePaint)

        val rx = cx + dx
        canvas.drawLine(rx, topY, rx, botY, strokePaint)
        canvas.drawLine(rx - head, botY - head, rx, botY, strokePaint)
        canvas.drawLine(rx + head, botY - head, rx, botY, strokePaint)

        strokePaint.strokeWidth = restoreStrokeW
    }

    private fun rowGroup(
        straightLeft: Float,
        straightRight: Float,
        dotCount: Int,
        roam: Boolean,
        spacing: Float,
        dotRadius: Float,
        metaTextSize: Float,
        out: FloatArray,
    ) {
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = metaTextSize
        val rW = if (roam) textPaint.measureText("R") else 0f
        val rGapMin = dotRadius * 1.8f
        val edgePad = dotRadius * 1.9f
        var dotsSpan = (dotCount - 1) * spacing
        val availW = straightRight - straightLeft

        val totalNeed = dotsSpan + dotRadius * 2f + (if (roam) rGapMin + rW else 0f) + edgePad * 2f
        var effSpacing = spacing
        if (totalNeed > availW && dotCount > 1) {
            val maxSpan = maxOf(
                dotRadius * 2f,
                availW - dotRadius * 2f - (if (roam) rGapMin + rW else 0f) - edgePad * 2f
            )
            effSpacing = maxSpan / (dotCount - 1)
            dotsSpan = (dotCount - 1) * effSpacing
        }

        val center = (straightLeft + straightRight) / 2f
        val groupW = dotsSpan + dotRadius * 2f + (if (roam) rGapMin + rW else 0f)
        val startX = center - groupW / 2f
        val dotsStart = startX + dotRadius
        val rLeftX = if (roam) dotsStart + dotsSpan + dotRadius + rGapMin else -1f

        out[0] = maxOf(straightLeft, startX - edgePad)
        out[1] = minOf(straightRight, startX + groupW + edgePad)
        out[2] = dotsStart
        out[3] = rLeftX
        out[4] = effSpacing
    }

    private fun drawSignalDots(
        canvas: Canvas,
        rowY: Float,
        group: FloatArray,
        level: Int,
        dotCount: Int,
        vpnActive: Boolean,
        vpnAccentColor: Int,
        roam: Boolean,
        fallbackSpacing: Float,
        dotRadius: Float,
        metaTextSize: Float,
    ) {
        val litColor = if (vpnActive) vpnAccentColor else tintColor
        val dotsStartX = group[2]
        val spacing = if (group.size > 4) group[4] else fallbackSpacing

        val litCount = CapsuleBarMath.litDotCount(level, dotCount)

        for (i in 0 until dotCount) {
            fillPaint.color = if (i < litCount) litColor else CapsuleColorUtils.adjustAlpha(tintColor, 0.25f)
            canvas.drawCircle(dotsStartX + i * spacing, rowY, dotRadius, fillPaint)
        }
        if (roam && group[3] >= 0f) {
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = metaTextSize
            textPaint.getFontMetrics(fontMetrics)
            val metaBaseline = rowY - (fontMetrics.ascent + fontMetrics.descent) / 2f
            textPaint.color = CapsuleColorUtils.adjustAlpha(tintColor, 0.75f)
            canvas.drawText("R", group[3], metaBaseline, textPaint)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!hasGestureActive) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                passedToShade = false
                val p: ViewParent? = parent
                p?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_MOVE -> if (!passedToShade) {
                val dx = kotlin.math.abs(ev.rawX - downRawX)
                val dy = kotlin.math.abs(ev.rawY - downRawY)
                if (dy > touchSlop * 0.5f || dx > touchSlop) {
                    passedToShade = true
                    cancelLongPress()
                    isPressed = false
                    val cancel = MotionEvent.obtain(ev)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    val p: ViewParent? = parent
                    p?.requestDisallowInterceptTouchEvent(false)
                    return false
                }
            }
            else -> if (passedToShade) return false
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun triggerHaptic(isLongPress: Boolean) {
        if (!hapticEnabled) return
        try {
            val code = if (isLongPress) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK
            if (!performHapticFeedback(code)) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        } catch (_: Throwable) {
        }
    }

    override fun performClick(): Boolean {
        if (!CapsuleHaptics.shouldHandleClick(hasTapAction, passedToShade)) return false
        val handled = super.performClick()
        if (CapsuleHaptics.shouldTriggerClickFeedback(handled, hasTapAction, hapticEnabled)) {
            triggerHaptic(false)
        }
        return handled
    }

    override fun performLongClick(): Boolean {
        if (!CapsuleHaptics.shouldHandleLongPress(hasLongPressAction, passedToShade)) return false
        // View.performLongClick() 在 handled 时会自行触发系统 LONG_PRESS 触感；
        // 先抑制它，再由本视图按 hapticEnabled 统一触发一次，避免重复或关闭后仍震动。
        suppressSystemHaptic = true
        val handled = try {
            super.performLongClick()
        } finally {
            suppressSystemHaptic = false
        }
        if (CapsuleHaptics.shouldTriggerLongPressFeedback(handled, hasLongPressAction, hapticEnabled)) {
            triggerHaptic(true)
        }
        return handled
    }

    override fun performHapticFeedback(feedbackConstant: Int): Boolean {
        if (CapsuleHaptics.shouldSuppressSystemHaptic(suppressSystemHaptic)) return false
        return super.performHapticFeedback(feedbackConstant)
    }

    override fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
        if (CapsuleHaptics.shouldSuppressSystemHaptic(suppressSystemHaptic)) return false
        return super.performHapticFeedback(feedbackConstant, flags)
    }

    private fun drawInteriorFill(canvas: Canvas, rect: RectF, radius: Float, isCircle: Boolean) {
        val baseAlpha = maxOf(0, minOf(255, Math.round(255f * (capsuleFillAlpha / 100f))))
        if (baseAlpha <= 0) return
        fillPaint.color = CapsuleColorUtils.argb(
            baseAlpha,
            CapsuleColorUtils.red(capsuleFillColor),
            CapsuleColorUtils.green(capsuleFillColor),
            CapsuleColorUtils.blue(capsuleFillColor),
        )
        if (isCircle) {
            canvas.drawCircle(rect.centerX(), rect.centerY(), radius, fillPaint)
        } else {
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
        }
    }

    companion object {
        private const val OPTICAL_INSET_DP = 1f
        private const val BASE_CAPSULE_WIDTH_DP = 50f
        private const val BASE_RING_WIDTH_DP = 28f
        private const val BASE_RING_HEIGHT_DP = 26f
        private const val BASE_HEIGHT_DP = 22.5f

        private val colorIdCache = HashMap<String, Int>()

        private fun colorResId(res: Resources, name: String): Int {
            synchronized(colorIdCache) {
                colorIdCache[name]?.let { return it }
            }
            val id = res.getIdentifier(name, "color", "android")
            synchronized(colorIdCache) { colorIdCache[name] = id }
            return id
        }
    }
}
