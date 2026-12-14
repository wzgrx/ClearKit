package io.github.wzgrx.clearkit.ui.motion

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * 120Hz 橡皮筋回弹（替换系统的拉伸效果）：
 * - 拖到头继续拉，内容跟着走但越拉越费劲（iOS 阻尼曲线 `(1 - 1 / (x·c / d + 1))·d`，d 是可视区的长度）；
 *   往回拖时先收回拉出去的部分，再正常滚动。
 * - 严格遵守 Jetpack Compose `OverscrollEffect.applyToFling` 契约：`performFling(velocity)` 返回的是
 *   **列表已消费的速度**，撞边剩余冲击速度 = `velocity - consumed`，避免中段惯性滑动后误触反向回弹。
 * - 内置 0.5px 亚像素舍入死区（防止 `ScrollState` 整像素取整残余误触发越界或吞掉惯性）、边界反向拨回即时透传、
 *   1.15× 主轴跨轴隔离，以及静止态（`x == 0 && y == 0`）零 `placeWithLayer` 离屏层开销。
 */
class RubberBandOverscroll : OverscrollEffect {
    private var x by mutableFloatStateOf(0f)
    private var y by mutableFloatStateOf(0f)
    private var animating by mutableIntStateOf(0)
    private var width = 1f
    private var height = 1f
    /** 手势世代号：新拖动或新 fling 到来时递增，阻止旧协程在收尾或 finally 中误清零新拖动的偏移量。 */
    private var gesture = 0L

    override val isInProgress: Boolean get() = x != 0f || y != 0f || animating != 0

    override val node: DelegatableNode = OffsetNode()

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        if (source != NestedScrollSource.UserInput) return performScroll(delta)
        if (delta != Offset.Zero) gesture++

        // 1. 往回拖：先收回已经拉出去的部分，余量交给真实滚动容器
        var dx = delta.x
        var dy = delta.y
        var takenX = 0f
        var takenY = 0f
        if (x != 0f && dx != 0f && sign(dx) != sign(x)) {
            val raw = Rubber.raw(x, width)
            val next = raw + dx
            if (sign(next) == sign(raw)) {
                x = clampPull(Rubber.shown(next, width), width)
                takenX = dx
                dx = 0f
            } else {
                x = 0f
                takenX = -raw
                dx = next
            }
        }
        if (y != 0f && dy != 0f && sign(dy) != sign(y)) {
            val raw = Rubber.raw(y, height)
            val next = raw + dy
            if (sign(next) == sign(raw)) {
                y = clampPull(Rubber.shown(next, height), height)
                takenY = dy
                dy = 0f
            } else {
                y = 0f
                takenY = -raw
                dy = next
            }
        }

        // 2. 剩下的交给列表滚动
        val consumed = performScroll(Offset(dx, dy))

        // 3. 滚到头没用完的部分：仅在主方向轴且超过亚像素取整死区时进入越界拉伸，不抢垂直/横向嵌套容器的手势
        val leftX = dx - consumed.x
        val leftY = dy - consumed.y
        val significantLeftX = abs(leftX) >= SUBPIXEL_DEADZONE
        val significantLeftY = abs(leftY) >= SUBPIXEL_DEADZONE
        val allowX = x != 0f || (significantLeftX && abs(delta.x) > abs(delta.y) * CROSS_AXIS_RATIO)
        val allowY = y != 0f || (significantLeftY && abs(delta.y) >= abs(delta.x) * CROSS_AXIS_RATIO)

        val stretchX = if (allowX && (x != 0f || significantLeftX) && leftX != 0f) {
            x = clampPull(Rubber.shown(Rubber.raw(x, width) + leftX, width), width)
            leftX
        } else {
            0f
        }
        val stretchY = if (allowY && (y != 0f || significantLeftY) && leftY != 0f) {
            y = clampPull(Rubber.shown(Rubber.raw(y, height) + leftY, height), height)
            leftY
        } else {
            0f
        }
        return Offset(takenX + consumed.x + stretchX, takenY + consumed.y + stretchY)
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        val owner = ++gesture
        try {
            val stretchedX = x != 0f
            val stretchedY = y != 0f
            if (stretchedX || stretchedY) {
                // 按轴拆分：反向拨回的轴立即清零拉伸并转发速度；同向拉伸轴清零转发速度并弹簧回弹，
                // 确保任何路径严格执行一次 performFling，不丢失垂直/水平另一轴惯性。
                val reversingX = stretchedX && velocity.x != 0f && sign(velocity.x) != sign(x)
                val reversingY = stretchedY && velocity.y != 0f && sign(velocity.y) != sign(y)
                if (reversingX) x = 0f
                if (reversingY) y = 0f

                val forwarded = Velocity(
                    x = if (stretchedX && !reversingX) 0f else velocity.x,
                    y = if (stretchedY && !reversingY) 0f else velocity.y,
                )
                val consumed = performFling(forwarded)
                if (gesture != owner) return

                val left = forwarded - consumed
                val vx = when {
                    stretchedX && !reversingX -> velocity.x * RELEASE_VELOCITY_FACTOR
                    abs(left.x) >= EDGE_MIN_VELOCITY -> left.x * EDGE_VELOCITY_FACTOR
                    else -> 0f
                }
                val vy = when {
                    stretchedY && !reversingY -> velocity.y * RELEASE_VELOCITY_FACTOR
                    abs(left.y) >= EDGE_MIN_VELOCITY -> left.y * EDGE_VELOCITY_FACTOR
                    else -> 0f
                }
                if (vx != 0f || vy != 0f || x != 0f || y != 0f) {
                    settle(owner, vx, vy)
                }
                return
            }

            // Compose 契约：performFling 返回已消费速度，撞边剩余速度 = velocity - consumed
            val consumed = performFling(velocity)
            if (gesture != owner) return
            settleIfBoundary(owner, velocity - consumed)
        } finally {
            if (gesture == owner) {
                x = 0f
                y = 0f
            }
        }
    }

    private suspend fun settleIfBoundary(owner: Long, left: Velocity) {
        val vx = if (abs(left.x) >= EDGE_MIN_VELOCITY) left.x * EDGE_VELOCITY_FACTOR else 0f
        val vy = if (abs(left.y) >= EDGE_MIN_VELOCITY) left.y * EDGE_VELOCITY_FACTOR else 0f
        if (vx != 0f || vy != 0f || x != 0f || y != 0f) {
            settle(owner, vx, vy)
        }
    }

    private suspend fun settle(owner: Long, vx: Float, vy: Float) = coroutineScope {
        if (x != 0f || vx != 0f) launch { animateAxis(owner, x, vx) { x = it } }
        if (y != 0f || vy != 0f) launch { animateAxis(owner, y, vy) { y = it } }
    }

    private suspend fun animateAxis(owner: Long, from: Float, velocity: Float, set: (Float) -> Unit) {
        animating++
        try {
            AnimationState(from, velocity).animateTo(0f, SettleSpring, sequentialAnimation = false) {
                if (owner == gesture) set(value) else cancelAnimation()
            }
            if (owner == gesture) set(0f)
        } finally {
            // 被新的拖动打断时 gesture 已递增，停在当前位置由拖动接管，不跳回 0
            animating--
        }
    }

    private fun clampPull(shown: Float, dimension: Float): Float {
        if (shown == 0f) return 0f
        val limit = (dimension.coerceAtLeast(1f) * MAX_PULL_RATIO).coerceAtLeast(1f)
        return shown.coerceIn(-limit, limit)
    }

    private inner class OffsetNode : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val p = measurable.measure(constraints)
            width = p.width.toFloat().coerceAtLeast(1f)
            height = p.height.toFloat().coerceAtLeast(1f)
            return layout(p.width, p.height) {
                val ox = x
                val oy = y
                if (ox == 0f && oy == 0f) {
                    p.place(0, 0)
                } else {
                    p.placeWithLayer(0, 0) {
                        translationX = ox
                        translationY = oy
                    }
                }
            }
        }
    }

    private companion object {
        const val SUBPIXEL_DEADZONE = 0.5f
        const val CROSS_AXIS_RATIO = 1.15f
        const val MAX_PULL_RATIO = 0.28f
        /** 惯性撞边速度下限（低于此值不触发多余的微抖回弹）。 */
        const val EDGE_MIN_VELOCITY = 220f
        /** 惯性撞到边界时用多少剩余速度冲出去（全用会冲得太远）。 */
        const val EDGE_VELOCITY_FACTOR = 0.22f
        /** 边缘拖出松手时带入弹簧的手指速度比例。 */
        const val RELEASE_VELOCITY_FACTOR = 0.35f
        /** 弹回：临界阻尼，不来回晃，响应干脆。 */
        val SettleSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 380f, visibilityThreshold = 0.5f)
    }
}

/** 阻尼曲线和它的反函数：手指拉了 [raw] 像素，内容显示移动多少；反过来由显示位移推手指距离。 */
object Rubber {
    private const val C = 0.55f

    fun shown(raw: Float, dimension: Float): Float {
        if (raw == 0f) return 0f
        val d = dimension.coerceAtLeast(1f)
        return sign(raw) * (1f - 1f / (abs(raw) * C / d + 1f)) * d
    }

    fun raw(shown: Float, dimension: Float): Float {
        if (shown == 0f) return 0f
        val d = dimension.coerceAtLeast(1f)
        val s = (abs(shown) / d).coerceAtMost(0.999f)
        return sign(shown) * (1f / (1f - s) - 1f) * d / C
    }
}

/** 全局的回弹效果（在根部 `LocalOverscrollFactory provides` 它）。 */
data object RubberBandOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = RubberBandOverscroll()
}
