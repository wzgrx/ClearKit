package io.github.wzgrx.clearkit.view

import kotlin.math.abs

/** 屏幕/容器坐标系中的矩形触控锚框。 */
data class HostTouchBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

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

    fun timeout(requestedMs: Long, hasAction: Boolean, accessibilityRecommendedMs: Long? = null): Long {
        val floor = if (hasAction) MIN_ACTION_DURATION_MS else MIN_DURATION_MS
        val base = maxOf(requestedMs, floor)
        return if (accessibilityRecommendedMs != null) maxOf(base, accessibilityRecommendedMs) else base
    }

    /** 用户按住提示阅读后松手，确保至少留出 [AFTER_RELEASE_MIN_MS] 避免立刻消失。 */
    fun afterRelease(remainingMs: Long): Long = maxOf(remainingMs, AFTER_RELEASE_MIN_MS)
}
