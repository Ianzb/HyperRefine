package cn.ianzb.hyperrefine.hook.assistant

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 负一屏打开 / 关闭应用动画的纯策略逻辑（不依赖 Android 运行时，便于单元测试）。
 */
internal object AssistantAnimPolicy {

    /** 系统圆角缩放动画类型（`ActivityOptions` 102 / 103 → Shell 202 / 203）。 */
    const val ANIM_TYPE_ROUNDED = 102

    /** MAML 启动时宿主附带在 Intent 上的整视图屏幕矩形键。 */
    const val MAML_RECT_EXTRA = "maml_view_location_on_screen"

    /** 圆角缩放过渡数据中的来源标记：由 system_server 写入，Shell 据此跳过桌面远程过渡过滤。 */
    const val SCALE_SOURCE_MARKER = "hyperrefine_assistant_scale"

    /** 圆角半径上限：应用图标近方形，HyperOS 图标圆角约为边长的 22.5%。 */
    private const val ICON_RADIUS_RATIO = 0.225f

    /** 图标与卡片的分界（dp）：小于该边长的按图标处理，否则按卡片 16dp 圆角处理。 */
    private const val ICON_MAX_SIDE_DP = 96f
    private const val CARD_RADIUS_DP = 16f

    enum class Crop {
        /** 直接绘制点击的源视图。 */
        VIEW_FULL,

        /** 从源视图中裁剪出 MAML 视图区域。 */
        VIEW_REGION,

        /** 从根视图中裁剪出 MAML 视图区域（触摸来源是 MAML 内部子视图时）。 */
        ROOT_REGION,
    }

    /**
     * 快照裁剪几何。
     *
     * [crop*] 为相对裁剪视图的本地坐标；[screen*] 为动画起始屏幕矩形。
     */
    data class Geometry(
        val crop: Crop,
        val cropLeft: Int,
        val cropTop: Int,
        val cropRight: Int,
        val cropBottom: Int,
        val screenLeft: Int,
        val screenTop: Int,
        val screenRight: Int,
        val screenBottom: Int,
    ) {
        val width: Int get() = cropRight - cropLeft
        val height: Int get() = cropBottom - cropTop
    }

    /** 目标包名为负一屏自身时跳过动画（内部页面，不消费点击源）。 */
    fun shouldSkipTarget(targetPackage: String?): Boolean = targetPackage == AssistantKeys.TARGET_PACKAGE

    /** 仅缓存的点击源有效期判断。 */
    fun isArmedFresh(ageMs: Long, windowMs: Long): Boolean = ageMs in 0..windowMs

    /**
     * 解析动画起点矩形：
     * - 有合法 MAML 视图矩形且落在点击视图内 → 从点击视图裁剪该区域；
     * - 点击视图只是 MAML 内部子视图 → 从根视图裁剪 MAML 区域；
     * - 其余情况使用点击视图整个区域。
     */
    fun resolveGeometry(
        viewLeft: Int,
        viewTop: Int,
        viewRight: Int,
        viewBottom: Int,
        rootLeft: Int,
        rootTop: Int,
        rootRight: Int,
        rootBottom: Int,
        screenWidth: Int,
        screenHeight: Int,
        mamlLeft: Int,
        mamlTop: Int,
        mamlRight: Int,
        mamlBottom: Int,
        hasMamlRect: Boolean,
    ): Geometry {
        val viewWidth = viewRight - viewLeft
        val viewHeight = viewBottom - viewTop
        if (hasMamlRect &&
            mamlRight > mamlLeft && mamlBottom > mamlTop &&
            mamlLeft >= 0 && mamlTop >= 0 &&
            mamlRight <= screenWidth && mamlBottom <= screenHeight
        ) {
            val insideView = mamlLeft >= viewLeft && mamlTop >= viewTop &&
                mamlRight <= viewRight && mamlBottom <= viewBottom
            if (insideView) {
                return Geometry(
                    Crop.VIEW_REGION,
                    mamlLeft - viewLeft,
                    mamlTop - viewTop,
                    mamlRight - viewLeft,
                    mamlBottom - viewTop,
                    mamlLeft,
                    mamlTop,
                    mamlRight,
                    mamlBottom,
                )
            }
            val rootValid = rootRight > rootLeft && rootBottom > rootTop
            val insideRoot = rootValid &&
                mamlLeft >= rootLeft && mamlTop >= rootTop &&
                mamlRight <= rootRight && mamlBottom <= rootBottom
            if (insideRoot) {
                return Geometry(
                    Crop.ROOT_REGION,
                    mamlLeft - rootLeft,
                    mamlTop - rootTop,
                    mamlRight - rootLeft,
                    mamlBottom - rootTop,
                    mamlLeft,
                    mamlTop,
                    mamlRight,
                    mamlBottom,
                )
            }
        }
        return Geometry(
            Crop.VIEW_FULL,
            0,
            0,
            viewWidth,
            viewHeight,
            viewLeft,
            viewTop,
            viewRight,
            viewBottom,
        )
    }

    /** 圆角半径：优先采用视图轮廓圆角，其次图标比例 / 卡片 16dp，最后夹到半边长以内。 */
    fun cornerRadius(width: Int, height: Int, outlineRadiusPx: Float, density: Float): Int {
        val minSide = min(width, height)
        if (minSide <= 0) return 0
        val raw = when {
            outlineRadiusPx > 0f && outlineRadiusPx.isFinite() -> outlineRadiusPx
            minSide <= ICON_MAX_SIDE_DP * density -> minSide * ICON_RADIUS_RATIO
            else -> CARD_RADIUS_DP * density
        }
        return raw.roundToInt().coerceIn(0, minSide / 2)
    }

    /** 触摸位移是否仍在点击阈值内（抬手判定点击用）。 */
    fun isWithinTouchSlop(dx: Float, dy: Float, slop: Int): Boolean =
        abs(dx) <= slop && abs(dy) <= slop

    /**
     * 关闭应用时，是否把进入页（桌面）关联到退出应用：
     * - 仅处理进入页是桌面、退出应用由负一屏（无来源 Activity）圆角缩放启动的场景；
     * - 进入页已有原生关联时不改写，方向不一致不关联。
     */
    fun shouldLinkCloseScale(
        enterIsHome: Boolean,
        enterOrientation: Int,
        exitOrientation: Int,
        alreadyLinkedToExit: Boolean,
        exitRounded: Boolean,
        exitHasSourceActivity: Boolean,
    ): Boolean {
        if (!enterIsHome) return false
        if (!exitRounded || exitHasSourceActivity) return false
        if (alreadyLinkedToExit) return false
        if (enterOrientation < 0 || exitOrientation < 0) return false
        return enterOrientation == exitOrientation
    }

    /** 是否由系统圆角缩放（102 / 103）启动。 */
    fun isRoundedAnimationType(type: Int): Boolean = type == ANIM_TYPE_ROUNDED || type == 103

    fun matchesScaleData(optionsType: Int, open: Boolean, animation: Int, type: Int): Boolean =
        isRoundedAnimationType(optionsType) && animation == optionsType + 100 &&
            type == (if (open) 101 else 102)

    // Shell 准备背景层时只接受 OPEN/CLOSE，已有任务对应 TO_FRONT/TO_BACK。
    fun prepareMode(type: Int, mode: Int): Int? = when {
        type == 101 && mode == 3 -> 1
        type == 102 && mode == 4 -> 2
        else -> null
    }
}
