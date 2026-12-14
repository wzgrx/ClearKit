package io.github.wzgrx.clearkit.view

import kotlin.math.abs

/** 屏幕/容器坐标系中的矩形触控锚框（左上含、右下不含，与 View 命中规则一致）。 */
data class HostTouchBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

/** 宿主悬浮胶囊预设尺寸。 */
enum class HostCapsuleSize(val visualWidthDp: Int, val visualHeightDp: Int) {
    SMALL(34, 44),
    MEDIUM(40, 50),
    LARGE(46, 56),
}

/**
 * 宿主边缘悬浮胶囊尺寸与触控区规则（纯函数，可 JVM 单测）：
 * 视觉部分紧凑贴边，触控容器始终 ≥ 48dp，即使折叠为 6dp 边缘把手仍易点击展开。
 */
object HostCapsuleMetrics {
    const val HANDLE_WIDTH_DP = 6
    const val HANDLE_HEIGHT_DP = 44
    const val TOUCH_MIN_DP = 48

    fun visualDp(size: HostCapsuleSize, collapsed: Boolean): Pair<Int, Int> =
        if (collapsed) HANDLE_WIDTH_DP to HANDLE_HEIGHT_DP else size.visualWidthDp to size.visualHeightDp

    fun touchDp(size: HostCapsuleSize, collapsed: Boolean): Pair<Int, Int> {
        val (vw, vh) = visualDp(size, collapsed)
        return maxOf(TOUCH_MIN_DP, vw + 12) to maxOf(TOUCH_MIN_DP, vh + 12)
    }

    /** 根据当前水平中心与横向甩动速度判定停靠左侧还是右侧。 */
    fun snapToRightEdge(centerX: Float, velocityX: Float, containerWidth: Float): Boolean {
        if (containerWidth <= 0f) return true
        val projected = HostSpringPhysics.project(centerX, velocityX, decay = 0.985f)
        return projected >= containerWidth / 2f
    }
}

/**
 * 宿主悬浮工具盘 / 弹出面板定位纯函数：
 * 胶囊在右侧时贴其左侧展开，在左侧时贴其右侧展开，纵向居中并严格约束在避开状态栏/导航栏/输入法的安全区内。
 */
object HostPanelPlacement {
    fun place(
        anchor: HostTouchBox,
        anchorOnRight: Boolean,
        width: Int,
        height: Int,
        screenWidth: Int,
        safeTop: Int,
        safeBottom: Int,
        gap: Int,
        margin: Int,
    ): Pair<Int, Int> {
        val wantedX = if (anchorOnRight) anchor.left.toInt() - gap - width else anchor.right.toInt() + gap
        val maxX = (screenWidth - margin - width).coerceAtLeast(margin)
        val x = wantedX.coerceIn(margin, maxX)
        val centerY = ((anchor.top + anchor.bottom) / 2f).toInt()
        val maxY = (safeBottom - height).coerceAtLeast(safeTop)
        val y = (centerY - height / 2).coerceIn(safeTop, maxY)
        return x to y
    }
}

/**
 * 宿主底部抽屉拖拽阻尼与关闭判定（纯函数，可 JVM 单测）：
 * 向下拖 1:1 跟手，向上过拉带非线性橡皮筋阻力；松手按位移占比与向下速度投射综合决定关闭或回弹。
 */
object HostSheetDragMath {
    /** 将原始纵向拖拽量映射为视觉位移（向下 >= 0 线性跟手，向上 < 0 柔性阻力）。 */
    fun visualOffset(rawDy: Float, sheetHeight: Float): Float {
        if (rawDy >= 0f) return rawDy
        val h = sheetHeight.coerceAtLeast(1f)
        val pull = abs(rawDy)
        val damped = (0.22f * pull * h) / (h + 0.22f * pull)
        return -damped.coerceAtMost(h * 0.12f)
    }

    /** 判断松手后是否应关闭抽屉。 */
    fun shouldDismiss(
        offsetY: Float,
        velocityY: Float,
        sheetHeight: Float,
        dismissFraction: Float = 0.34f,
        flingVelocityThresholdPxPerSec: Float = 1200f,
    ): Boolean {
        val h = sheetHeight.coerceAtLeast(1f)
        if (offsetY <= 0f) return false
        if (velocityY >= flingVelocityThresholdPxPerSec && offsetY > h * 0.08f) return true
        val projected = HostSpringPhysics.project(offsetY, velocityY.coerceAtLeast(0f), decay = 0.985f)
        return offsetY >= h * dismissFraction || projected >= h * (dismissFraction + 0.12f)
    }
}

/**
 * 宿主提示条超时计算纯函数：兼顾带动作按钮的最小阅读时间与系统无障碍推荐操作时间。
 */
object HostToastTiming {
    const val MIN_DURATION_MS = 1800L
    const val MIN_ACTION_DURATION_MS = 4000L
    const val AFTER_RELEASE_MIN_MS = 1500L
    internal const val MAX_DURATION_MS = 600_000L

    fun timeout(requestedMs: Long, hasAction: Boolean, accessibilityRecommendedMs: Long? = null): Long {
        val floor = if (hasAction) MIN_ACTION_DURATION_MS else MIN_DURATION_MS
        val safeRequested = requestedMs.coerceIn(0L, MAX_DURATION_MS)
        val base = maxOf(safeRequested, floor)
        val safeAccessibility = accessibilityRecommendedMs?.coerceIn(0L, MAX_DURATION_MS)
        return if (safeAccessibility != null) maxOf(base, safeAccessibility) else base
    }

    /** 用户按住提示阅读后松手，确保至少留出 [AFTER_RELEASE_MIN_MS] 避免立刻消失。 */
    fun afterRelease(remainingMs: Long): Long =
        remainingMs.coerceIn(0L, MAX_DURATION_MS).coerceAtLeast(AFTER_RELEASE_MIN_MS)
}

/**
 * 宿主底部抽屉高度与安全视口几何纯函数（100% JVM 可单测）：
 * - 抽屉总高默认封顶在屏幕可视高度的 86%（[MAX_HEIGHT_FRACTION]），同时严格扣除顶部状态栏/挖孔与安全余量；
 * - 确保 28dp 顶圆角与上方遮罩在任何机型（含横屏、分屏、弹软键盘）下始终完整可见。
 */
object HostSheetMetrics {
    const val MAX_HEIGHT_FRACTION = 0.86f
    const val TOP_CLEARANCE_DP = 24
    const val MIN_SCROLL_HEIGHT_DP = 96

    /** 计算底部抽屉允许的最大像素高度（同时满足 `<= decorHeight * maxFraction` 与不撞顶部安全区）。 */
    fun maxSheetHeightPx(
        decorHeightPx: Int,
        safeTopPx: Int,
        topClearancePx: Int,
        maxFraction: Float = MAX_HEIGHT_FRACTION,
    ): Int {
        if (decorHeightPx <= 0) return 0
        val safeFraction = maxFraction.coerceIn(0.40f, 0.95f)
        val byFraction = (decorHeightPx * safeFraction).toInt()
        val bySafeTop = (decorHeightPx - safeTopPx.coerceAtLeast(0) - topClearancePx.coerceAtLeast(0)).coerceAtLeast(1)
        return minOf(byFraction, bySafeTop).coerceAtLeast(1)
    }

    /** 计算抽屉内可滚动内容区最大像素高度（扣除顶部标题、底部固定操作栏与安全底距，绝不超过实际可用高度）。 */
    fun maxScrollBodyHeightPx(
        maxSheetHeightPx: Int,
        headerHeightPx: Int,
        footerHeightPx: Int,
        verticalPaddingPx: Int,
        minBodyHeightPx: Int = 0,
    ): Int {
        if (maxSheetHeightPx <= 0) return 0
        val available = (
            maxSheetHeightPx.toLong() -
                headerHeightPx.coerceAtLeast(0).toLong() -
                footerHeightPx.coerceAtLeast(0).toLong() -
                verticalPaddingPx.coerceAtLeast(0).toLong()
            ).coerceAtLeast(0L).toInt()
        val effectiveMin = minOf(minBodyHeightPx.coerceAtLeast(0), available)
        return available.coerceAtLeast(effectiveMin)
    }
}

/** 宿主进程四边安全内边距快照（px，纯数据结构便于单测与跨控件传递）。 */
data class HostEdgeInsets(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    /** 由全窗尺寸与系统四边安全区计算安全可用视口矩形 `(left, top, right, bottom)`。 */
    fun safeBounds(
        windowWidth: Int,
        windowHeight: Int,
        minWidth: Int = 0,
        minHeight: Int = 0,
    ): HostTouchBox {
        val safeL = left.coerceAtLeast(0)
        val safeT = top.coerceAtLeast(0)
        val safeR = (windowWidth - right.coerceAtLeast(0)).coerceAtLeast(safeL + minWidth.coerceAtLeast(0))
        val safeB = (windowHeight - bottom.coerceAtLeast(0)).coerceAtLeast(safeT + minHeight.coerceAtLeast(0))
        return HostTouchBox(safeL.toFloat(), safeT.toFloat(), safeR.toFloat(), safeB.toFloat())
    }
}
