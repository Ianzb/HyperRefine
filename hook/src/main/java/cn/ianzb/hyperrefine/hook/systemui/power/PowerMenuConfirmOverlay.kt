/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.systemui.power

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * 电源菜单额外滑条的重启确认浮层。
 *
 * 所有重启动作都必须先经过用户确认：直接向 `MiuiGlobalActionsDialog.mRoot` 追加程序化 View
 * 覆盖层（不创建新的 Window / Dialog / Compose），遮罩消费底层触摸；确认后先调用
 * `PowerManager.reboot(String)`，被系统权限拒绝时交由 HyperRefine App 的 Root 桥接执行
 * 白名单重启命令，失败只记录日志并在主线程 Toast 提示。
 *
 * 视觉按项目 Miuix `GlassDialog` / `OverlayDialog` 规范用原生 View 还原：手机底部贴边、
 * 大屏居中，420dp 最大宽度、24dp 内边距、32–48dp 圆角、Miuix 深浅色 token，以及
 * 16dp 圆角、50dp 最小高度的等宽胶囊按钮；不引入 Compose / Miuix 运行时到系统界面进程。
 */
internal object PowerMenuConfirmOverlay {

    /** 对话框无动画关闭原因（与 `MiuiGlobalActionsDialog.dismiss(2)` 的语义一致）。 */
    private const val DISMISS_REASON_SCREEN_OFF = 2

    private val warnings = ConcurrentHashMap.newKeySet<String>()

    /**
     * 在 [root] 上展示确认浮层，返回新增的遮罩视图（失败时返回 null）。
     *
     * @param dialog 目标对话框实例，确认时通过 [dismissDialog] 传参关闭。
     * @param reason `PowerManager.reboot` 使用的重启原因。
     * @param dismissDialog 对话框 `dismiss(int)` 方法（可为空，缺失时仅启动重启流程）。
     * @param onCancel 用户点击取消或遮罩后、浮层已移除时回调，用于恢复宿主原生菜单状态。
     */
    fun showConfirmation(
        root: FrameLayout,
        dialog: Any,
        reason: String,
        context: Context,
        dismissDialog: Method?,
        onCancel: (() -> Unit)? = null,
    ): View? {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            warnOnce("thread", "PowerMenuConfirmOverlay: showConfirmation must run on main thread", null)
            return null
        }
        return runCatching {
            buildAndShow(root, dialog, reason, context, dismissDialog, onCancel)
        }.onFailure {
            warnOnce("show", "PowerMenuConfirmOverlay: show failed for reason=$reason", it)
        }.getOrNull()
    }

    /** 从父容器移除浮层视图；可重复调用。 */
    fun remove(overlay: View?) {
        if (overlay == null) return
        runCatching {
            (overlay.parent as? ViewGroup)?.removeView(overlay)
        }.onFailure {
            warnOnce("remove", "PowerMenuConfirmOverlay: remove failed", it)
        }
    }

    private fun buildAndShow(
        root: FrameLayout,
        dialog: Any,
        reason: String,
        context: Context,
        dismissDialog: Method?,
        onCancel: (() -> Unit)?,
    ): View {
        val density = context.resources.displayMetrics.density
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val zh = isChinese()
        val modeName = modeDisplayName(reason, zh)
        val titleText = if (zh) "进入${modeName}？" else "Enter $modeName?"
        val messageText = if (zh) {
            if (reason == "edl") {
                "设备将重启并进入 EDL（9008）刷机模式，屏幕会保持黑屏，通常需要长按电源键或借助刷机工具才能退出。\n此操作无法撤销，是否继续？"
            } else {
                "设备将重启并进入${modeName}。\n此操作无法撤销，是否继续？"
            }
        } else {
            if (reason == "edl") {
                "Your device will reboot into EDL (9008) flashing mode and the screen will stay black. You will usually need to long-press the power button or use flashing tools to exit.\nThis cannot be undone. Continue?"
            } else {
                "Your device will reboot into $modeName.\nThis cannot be undone. Continue?"
            }
        }

        val palette = palette(night)
        val cancelLabel = context.getString(android.R.string.cancel)
        val confirmLabel = context.getString(android.R.string.ok)

        val fallbackWidth = context.resources.displayMetrics.widthPixels
        val fallbackHeight = context.resources.displayMetrics.heightPixels
        val rootWidth = root.width.takeIf { it > 0 } ?: fallbackWidth
        val rootHeight = root.height.takeIf { it > 0 } ?: fallbackHeight
        val largeScreen = PowerMenuConfirmStyle.isLargeScreen(
            widthDp = rootWidth / density,
            heightDp = rootHeight / density,
        )
        val outsideMargin = dp(density, PowerMenuConfirmStyle.OUTSIDE_MARGIN_DP.toFloat())
        val insideMargin = dp(density, PowerMenuConfirmStyle.INSIDE_MARGIN_DP.toFloat())
        val cornerRadiusPx = dp(
            density,
            PowerMenuConfirmStyle.cornerRadiusDp(
                screenCornerRadiusDp = screenCornerRadiusDp(root, context, density),
                largeScreen = largeScreen,
            ),
        )

        val safeTop = root.rootWindowInsets?.getInsets(
            WindowInsets.Type.statusBars() or
                WindowInsets.Type.captionBar() or
                WindowInsets.Type.displayCutout(),
        )?.top ?: 0
        val safeBottom = root.rootWindowInsets?.getInsets(
            WindowInsets.Type.navigationBars() or
                WindowInsets.Type.captionBar() or
                WindowInsets.Type.ime(),
        )?.bottom ?: 0

        val scrim = FrameLayout(context).apply {
            setBackgroundColor(palette.scrim)
            isClickable = true
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val handled = AtomicBoolean(false)
        val removeOverlay: () -> Unit = {
            (scrim.parent as? ViewGroup)?.removeView(scrim)
        }
        val cancel: () -> Unit = {
            if (handled.compareAndSet(false, true)) {
                removeOverlay()
                runCatching { onCancel?.invoke() }
                    .onFailure { warnOnce("cancel", "PowerMenuConfirmOverlay: cancel callback failed", it) }
            }
        }
        scrim.setOnClickListener { cancel() }

        val contentContainer = FrameLayout(context).apply {
            setPadding(outsideMargin, safeTop, outsideMargin, safeBottom + outsideMargin)
        }
        scrim.addView(
            contentContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(insideMargin, insideMargin, insideMargin, insideMargin)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerRadiusPx.toFloat()
                setColor(palette.surface)
                setStroke(
                    maxOf(1, (0.8f * density).roundToInt()),
                    palette.surfaceStroke,
                )
            }
            isClickable = true
            isFocusable = false
            isSoundEffectsEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnClickListener { }
        }

        val titleView = TextView(context).apply {
            text = titleText
            setTextColor(palette.title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, PowerMenuConfirmStyle.TITLE_FONT_SIZE_SP.toFloat())
            typeface = Typeface.create(Typeface.DEFAULT, 500, false)
            gravity = Gravity.CENTER
        }
        card.addView(
            titleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(density, PowerMenuConfirmStyle.TITLE_BOTTOM_MARGIN_DP.toFloat())
            },
        )

        val messageView = TextView(context).apply {
            text = messageText
            setTextColor(palette.summary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, PowerMenuConfirmStyle.SUMMARY_FONT_SIZE_SP.toFloat())
            setLineSpacing(0f, 1.2f)
            gravity = Gravity.CENTER
        }
        card.addView(
            messageView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(density, PowerMenuConfirmStyle.SUMMARY_BOTTOM_MARGIN_DP.toFloat())
            },
        )

        val cancelButton = createDialogButton(
            context = context,
            label = cancelLabel,
            contentColor = palette.buttonNormalContent,
            tonalColor = palette.buttonTonal,
            pressedColor = palette.buttonPressed,
            density = density,
        )
        val confirmButton = createDialogButton(
            context = context,
            label = confirmLabel,
            contentColor = palette.destructiveContent,
            tonalColor = palette.buttonTonal,
            pressedColor = palette.buttonPressed,
            density = density,
        )
        cancelButton.setOnClickListener { cancel() }
        confirmButton.setOnClickListener {
            if (!handled.compareAndSet(false, true)) return@setOnClickListener
            removeOverlay()
            runCatching { dismissDialog?.invoke(dialog, DISMISS_REASON_SCREEN_OFF) }
                .onFailure { warnOnce("dismiss", "PowerMenuConfirmOverlay: dismiss dialog failed", it) }
            rebootWithReason(context, reason) { failure -> showFailureToast(context, failure) }
        }

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        buttonRow.addView(
            cancelButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        buttonRow.addView(
            confirmButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(density, PowerMenuConfirmStyle.BUTTON_SPACING_DP.toFloat())
            },
        )
        card.addView(
            buttonRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(density, PowerMenuConfirmStyle.BUTTON_ROW_TOP_MARGIN_DP.toFloat())
            },
        )

        val cardWidth = PowerMenuConfirmStyle.cardWidthPx(
            availableWidthPx = rootWidth - outsideMargin * 2,
            density = density,
        )
        val cardGravity = if (largeScreen) {
            Gravity.CENTER
        } else {
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        contentContainer.addView(
            card,
            FrameLayout.LayoutParams(
                cardWidth.takeIf { it > 0 } ?: ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                cardGravity,
            ),
        )

        root.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        return scrim
    }

    private fun createDialogButton(
        context: Context,
        label: String,
        contentColor: Int,
        tonalColor: Int,
        pressedColor: Int,
        density: Float,
    ): TextView {
        val buttonCornerRadius = dp(density, PowerMenuConfirmStyle.BUTTON_CORNER_RADIUS_DP.toFloat())
        val contentShape = GradientDrawable().apply {
            setColor(tonalColor)
            cornerRadius = buttonCornerRadius.toFloat()
        }
        val rippleMask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = buttonCornerRadius.toFloat()
        }
        val horizontalPadding = dp(
            density,
            PowerMenuConfirmStyle.BUTTON_HORIZONTAL_PADDING_DP.toFloat(),
        )
        return TextView(context).apply {
            text = label
            setTextColor(contentColor)
            typeface = Typeface.DEFAULT
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minHeight = dp(density, PowerMenuConfirmStyle.BUTTON_MIN_HEIGHT_DP.toFloat())
            maxLines = 1
            setPadding(horizontalPadding, 0, horizontalPadding, 0)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, PowerMenuConfirmStyle.BUTTON_FONT_SIZE_SP.toFloat())
            setAutoSizeTextTypeUniformWithConfiguration(
                PowerMenuConfirmStyle.BUTTON_MIN_FONT_SIZE_SP,
                PowerMenuConfirmStyle.BUTTON_FONT_SIZE_SP,
                1,
                TypedValue.COMPLEX_UNIT_SP,
            )
            background = RippleDrawable(
                ColorStateList.valueOf(pressedColor),
                contentShape,
                rippleMask,
            )
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun screenCornerRadiusDp(root: View, context: Context, density: Float): Float {
        val radiusPx = runCatching {
            root.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius
        }.getOrNull()?.takeIf { it > 0 } ?: runCatching {
            val id = context.resources.getIdentifier(
                "rounded_corner_radius_bottom",
                "dimen",
                "android",
            )
            if (id > 0) context.resources.getDimensionPixelSize(id) else 0
        }.getOrDefault(0)
        return if (radiusPx > 0 && density > 0f) radiusPx / density else 0f
    }

    private fun showFailureToast(context: Context, failure: RebootFailure) {
        val zh = isChinese()
        val message = when {
            failure == RebootFailure.ROOT_UNAVAILABLE && zh ->
                "重启失败，请先在 HyperRefine 中授予 Root 权限"
            failure == RebootFailure.ROOT_UNAVAILABLE ->
                "Restart failed. Grant root access in HyperRefine first."
            zh -> "重启失败"
            else -> "Restart failed"
        }
        val appContext = context.applicationContext ?: context
        runCatching {
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                }.onFailure {
                    warnOnce("toast", "PowerMenuConfirmOverlay: toast failed", it)
                }
            }
        }.onFailure {
            warnOnce("toast-post", "PowerMenuConfirmOverlay: toast post failed", it)
        }
    }

    /**
     * Miuix 默认深浅色 token 子集（不依赖 Compose / Miuix 运行时）：
     * scrim 使用 `windowDimming`，卡片背景 `background`，标题 `onBackground`，
     * 说明 `onSurfaceSecondary`，按钮底色按 `GlassDialogButton` 的 `Normal`/`Destructive`
     * 规则取 `onBackground` 透明层，确认按钮文字使用 `error`。
     */
    private fun palette(night: Boolean): Palette = if (night) {
        Palette(
            scrim = 0x99000000.toInt(),
            surface = 0xFF242424.toInt(),
            surfaceStroke = 0x0DFFFFFF.toInt(),
            title = 0xE6FFFFFF.toInt(),
            summary = 0xCCFFFFFF.toInt(),
            buttonTonal = 0x24FFFFFF.toInt(),
            buttonPressed = 0x24FFFFFF.toInt(),
            buttonNormalContent = 0xCCFFFFFF.toInt(),
            destructiveContent = 0xFFF12522.toInt(),
        )
    } else {
        Palette(
            scrim = 0x4D000000.toInt(),
            surface = 0xFFFFFFFF.toInt(),
            surfaceStroke = 0x0DFFFFFF.toInt(),
            title = 0xFF000000.toInt(),
            summary = 0xCC000000.toInt(),
            buttonTonal = 0x0F000000.toInt(),
            buttonPressed = 0x1F000000.toInt(),
            buttonNormalContent = 0xE6000000.toInt(),
            destructiveContent = 0xFFE94634.toInt(),
        )
    }

    private data class Palette(
        val scrim: Int,
        val surface: Int,
        val surfaceStroke: Int,
        val title: Int,
        val summary: Int,
        val buttonTonal: Int,
        val buttonPressed: Int,
        val buttonNormalContent: Int,
        val destructiveContent: Int,
    )

    private fun isChinese(): Boolean = Locale.getDefault().language == "zh"

    private fun modeDisplayName(reason: String, zh: Boolean): String = when (reason) {
        "recovery" -> if (zh) "Recovery 模式" else "Recovery mode"
        "bootloader" -> if (zh) "Fastboot 模式" else "Fastboot mode"
        "fastboot" -> if (zh) "Fastbootd 模式" else "Fastbootd mode"
        "edl" -> if (zh) "EDL 模式" else "EDL mode"
        else -> reason
    }

    private fun dp(density: Float, value: Float): Int = (value * density).roundToInt()

    private fun warnOnce(label: String, message: String, error: Throwable?) {
        if (!warnings.add(label)) return
        if (error != null) HookHelper.log(message, error) else HookHelper.log(message)
    }
}
