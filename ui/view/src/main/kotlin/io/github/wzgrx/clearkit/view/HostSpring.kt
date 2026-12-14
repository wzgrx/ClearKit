package io.github.wzgrx.clearkit.view

import android.animation.TimeInterpolator
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.ulp

/**
 * 宿主进程零 AndroidX 依赖的弹簧物理纯函数（100% JVM 可单测）：
 * 质量 = 1，固定 1/240s 半隐式欧拉微步积分，在 60Hz/90Hz/120Hz/掉帧下都保持数值稳定。
 */
object HostSpringPhysics {
    private const val STEP_D = 1.0 / 240.0
    internal const val MIN_THRESHOLD = 1e-4f
    private const val DEFAULT_STIFFNESS_D = 420.0
    private const val DEFAULT_DAMPING_RATIO_D = 0.86

    data class State(val value: Float, val velocity: Float)

    /** 内部双精度微步积分（写入 `out[0]=value`, `out[1]=velocity`），避免 Float ULP 精度不足导致大坐标停滞。 */
    internal fun advanceDouble(
        value: Double,
        velocity: Double,
        target: Double,
        stiffness: Double,
        dampingRatio: Double,
        seconds: Double,
        out: DoubleArray,
    ) {
        val safeTarget = if (target.isFinite()) target else 0.0
        if (!value.isFinite() || !velocity.isFinite()) {
            out[0] = safeTarget
            out[1] = 0.0
            return
        }
        val k = (if (stiffness.isFinite()) stiffness else DEFAULT_STIFFNESS_D).coerceAtLeast(1.0)
        val z = (if (dampingRatio.isFinite()) dampingRatio else DEFAULT_DAMPING_RATIO_D).coerceAtLeast(0.05)
        var x = value
        var v = velocity
        val c = 2.0 * z * sqrt(k)
        var left = if (seconds.isFinite()) seconds.coerceIn(0.0, 0.05) else 0.0
        while (left > 0.0) {
            val h = minOf(STEP_D, left)
            val nextV = v + (-k * (x - safeTarget) - c * v) * h
            val nextX = x + nextV * h
            if (!nextX.isFinite() || !nextV.isFinite()) {
                out[0] = safeTarget
                out[1] = 0.0
                return
            }
            if (nextX == x && nextV == v) {
                // 双精度微步亦无状态变化时直接收敛至终点，杜绝停滞死循环。
                out[0] = safeTarget
                out[1] = 0.0
                return
            }
            v = nextV
            x = nextX
            left -= h
        }
        out[0] = x
        out[1] = v
    }

    /** 内部双精度收敛判定：有效阈值不低于当前坐标尺度的 Float ULP，防止大数值场景永远无法达到过小阈值。 */
    internal fun settledDouble(value: Double, velocity: Double, target: Double, threshold: Double): Boolean {
        if (!value.isFinite() || !velocity.isFinite() || !target.isFinite()) {
            return true
        }
        val safeThreshold = if (threshold.isFinite() && threshold > 0.0) threshold else MIN_THRESHOLD.toDouble()
        val scaleUlp = maxOf(abs(value.toFloat()).ulp, abs(target.toFloat()).ulp).toDouble()
        val effectiveThreshold = maxOf(safeThreshold, scaleUlp)
        return abs(value - target) < effectiveThreshold && abs(velocity) < effectiveThreshold * 20.0
    }

    fun advance(
        state: State,
        target: Float,
        stiffness: Float,
        dampingRatio: Float,
        seconds: Float,
    ): State {
        val safeTarget = if (target.isFinite()) target else 0f
        if (!state.value.isFinite() || !state.velocity.isFinite()) {
            return State(safeTarget, 0f)
        }
        val buf = DoubleArray(2)
        advanceDouble(
            value = state.value.toDouble(),
            velocity = state.velocity.toDouble(),
            target = safeTarget.toDouble(),
            stiffness = stiffness.toDouble(),
            dampingRatio = dampingRatio.toDouble(),
            seconds = seconds.toDouble(),
            out = buf,
        )
        val outX = buf[0].toFloat()
        val outV = buf[1].toFloat()
        if (!outX.isFinite() || !outV.isFinite()) {
            return State(safeTarget, 0f)
        }
        // 单步在 Double 中已朝目标前移但回转为 Float 被半个 ULP 吞掉，且速度幅值不再增大（已落入单调衰减支），
        // 则推进 1 个 Float ULP 或直接收敛，彻底防止公开 State(Float, Float) 循环步进在慢流形上无限停滞。
        if (seconds.isFinite() && seconds > 0f && outX == state.value && state.value != safeTarget) {
            val movingTowardTarget = (buf[0] - state.value.toDouble()) * (safeTarget.toDouble() - state.value.toDouble()) > 0.0
            val notAccelerating = abs(outV) <= abs(state.velocity)
            if (movingTowardTarget && notAccelerating && seconds >= 1e-4f) {
                if (abs(safeTarget - state.value) <= maxOf(abs(state.value).ulp, abs(safeTarget).ulp)) {
                    return State(safeTarget, 0f)
                }
                val nudged = Math.nextAfter(state.value, safeTarget.toDouble())
                val crossedTarget = (safeTarget - state.value) * (nudged - safeTarget) > 0f
                return State(if (crossedTarget) safeTarget else nudged, outV)
            }
            if (outV == state.velocity && buf[0] == state.value.toDouble() && buf[1] == state.velocity.toDouble()) {
                return State(safeTarget, 0f)
            }
        }
        return State(outX, outV)
    }

    /** 离目标不到 [threshold] 且速度低于收敛阈值时算停稳；非有限状态或低于 ULP 停滞直接视为已收敛以防死循环。 */
    fun settled(state: State, target: Float, threshold: Float): Boolean =
        settledDouble(state.value.toDouble(), state.velocity.toDouble(), target.toDouble(), threshold.toDouble())

    /**
     * 松手惯性投射（iOS UIScrollView 衰减公式）：
     * 根据位置与速度（px/s）推算自然停靠点，用于悬浮球甩动贴边与抽屉甩动关闭判定。
     */
    fun project(value: Float, velocity: Float, decay: Float = 0.99f): Float {
        if (!value.isFinite()) return 0f
        if (!velocity.isFinite()) return value
        val d = (if (decay.isFinite()) decay else 0.99f).coerceIn(0.01f, 0.9995f)
        val projected = value + velocity / 1000f * d / (1f - d)
        return if (projected.isFinite()) projected else value
    }
}

/**
 * 宿主进程 120Hz `Choreographer` 弹簧驱动器（不依赖 `androidx.dynamicanimation`）：
 * 支持带手指初速度起跳，动画途中改目标自动延续当前速度，绝不生硬跳变；
 * 默认接入 [HostMotionPolicy.isReduceMotion]，在系统减敏模式下零帧瞬达终点。
 */
class HostViewSpring(
    private val stiffness: Float = 420f,
    private val dampingRatio: Float = 0.86f,
    private val threshold: Float = 0.5f,
    private val onUpdate: (Float) -> Unit,
) : Choreographer.FrameCallback {
    /** 是否遵守系统动效减敏策略（开启时减敏模式零帧瞬达终点）。 */
    var respectReduceMotion: Boolean = true

    constructor(
        stiffness: Float = 420f,
        dampingRatio: Float = 0.86f,
        threshold: Float = 0.5f,
        respectReduceMotion: Boolean,
        onUpdate: (Float) -> Unit,
    ) : this(stiffness, dampingRatio, threshold, onUpdate) {
        this.respectReduceMotion = respectReduceMotion
    }

    private val safeStiffness: Float = (if (stiffness.isFinite()) stiffness else 420f).coerceAtLeast(1f)
    private val safeDampingRatio: Float = (if (dampingRatio.isFinite()) dampingRatio else 0.86f).coerceAtLeast(0.05f)
    private val safeThreshold: Float = if (threshold.isFinite() && threshold > 0f) threshold else HostSpringPhysics.MIN_THRESHOLD
    private val maxAnimationSeconds: Double = 30.0

    // 跨帧保持 Double 内部积分状态，彻底消除每帧回转 Float 造成的半 ULP 停滞与永不收敛。
    private var stateValue: Double = 0.0
    private var stateVelocity: Double = 0.0
    private var targetValue: Double = 0.0
    private var elapsedSeconds: Double = 0.0
    private val stepScratch = DoubleArray(2)
    private var lastNanos = 0L
    private var onEnd: (() -> Unit)? = null

    var running: Boolean = false
        private set

    val velocity: Float get() = if (running) stateVelocity.toFloat() else 0f

    fun animate(from: Float, to: Float, velocity: Float = this.velocity, end: (() -> Unit)? = null) {
        val nonFiniteInput = !from.isFinite() || !to.isFinite() || !velocity.isFinite()
        val safeTo = when {
            to.isFinite() -> to
            from.isFinite() -> from
            else -> 0f
        }
        val safeFrom = if (from.isFinite()) from else safeTo
        val safeVelocity = if (velocity.isFinite()) velocity else 0f
        val shouldSettleImmediately = nonFiniteInput ||
            (respectReduceMotion && HostMotionPolicy.isReduceMotion()) ||
            HostSpringPhysics.settledDouble(
                value = safeFrom.toDouble(),
                velocity = safeVelocity.toDouble(),
                target = safeTo.toDouble(),
                threshold = safeThreshold.toDouble(),
            )
        if (shouldSettleImmediately) {
            if (running) {
                running = false
                removeFrameCallbackSafely()
            }
            stateValue = safeTo.toDouble()
            stateVelocity = 0.0
            targetValue = safeTo.toDouble()
            elapsedSeconds = 0.0
            onEnd = null
            onUpdate(safeTo)
            end?.invoke()
            return
        }
        stateValue = safeFrom.toDouble()
        stateVelocity = safeVelocity.toDouble()
        targetValue = safeTo.toDouble()
        elapsedSeconds = 0.0
        onEnd = end
        if (!running) {
            running = true
            lastNanos = 0L
            if (!postFrameCallbackSafely()) {
                // Choreographer 不可用时安全退化为即时收敛，避免永久占用 running 状态。
                val savedOnEnd = onEnd
                onEnd = null
                running = false
                stateValue = safeTo.toDouble()
                stateVelocity = 0.0
                elapsedSeconds = 0.0
                onUpdate(safeTo)
                savedOnEnd?.invoke()
            }
        }
    }

    fun cancel() {
        if (!running) return
        running = false
        elapsedSeconds = 0.0
        removeFrameCallbackSafely()
        onEnd = null
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastNanos == 0L) 1.0 / 120.0 else ((frameTimeNanos - lastNanos) / 1e9).coerceIn(0.0, 0.05)
        lastNanos = frameTimeNanos
        elapsedSeconds += dt
        HostSpringPhysics.advanceDouble(
            value = stateValue,
            velocity = stateVelocity,
            target = targetValue,
            stiffness = safeStiffness.toDouble(),
            dampingRatio = safeDampingRatio.toDouble(),
            seconds = dt,
            out = stepScratch,
        )
        val nextX = stepScratch[0]
        val nextV = stepScratch[1]
        val stalled = dt > 0.0 && nextX == stateValue && nextV == stateVelocity
        val timedOut = elapsedSeconds >= maxAnimationSeconds
        if (!nextX.isFinite() || !nextV.isFinite() || stalled || timedOut ||
            HostSpringPhysics.settledDouble(nextX, nextV, targetValue, safeThreshold.toDouble())
        ) {
            // 先保存并清空旧结束回调再触发外部回调，防止 onUpdate 内启动的新动画结束回调被提前执行。
            val finalValue = targetValue.toFloat()
            val savedOnEnd = onEnd
            onEnd = null
            running = false
            stateValue = targetValue
            stateVelocity = 0.0
            elapsedSeconds = 0.0
            onUpdate(finalValue)
            savedOnEnd?.invoke()
            return
        }
        stateValue = nextX
        stateVelocity = nextV
        try {
            onUpdate(stateValue.toFloat())
        } catch (e: Exception) {
            running = false
            elapsedSeconds = 0.0
            onEnd = null
            throw e
        }
        if (running && !postFrameCallbackSafely()) {
            val finalValue = targetValue.toFloat()
            val savedOnEnd = onEnd
            onEnd = null
            running = false
            stateValue = targetValue
            stateVelocity = 0.0
            elapsedSeconds = 0.0
            onUpdate(finalValue)
            savedOnEnd?.invoke()
        }
    }

    /** 供纯 JVM 单测在无系统 Choreographer 环境下步进验证内部收敛与重入逻辑。 */
    internal fun startWithoutChoreographerForTest(
        from: Float,
        to: Float,
        velocity: Float = 0f,
        end: (() -> Unit)? = null,
    ) {
        stateValue = from.toDouble()
        stateVelocity = velocity.toDouble()
        targetValue = to.toDouble()
        elapsedSeconds = 0.0
        onEnd = end
        running = true
        lastNanos = 0L
    }

    private fun postFrameCallbackSafely(): Boolean = try {
        Choreographer.getInstance().postFrameCallback(this)
        true
    } catch (_: Exception) {
        false
    }

    private fun removeFrameCallbackSafely() {
        try {
            Choreographer.getInstance().removeFrameCallback(this)
        } catch (_: Exception) {
            // 纯 JVM 环境下 Choreographer 不可用时忽略。
        }
    }
}

/** 宿主面板 / 抽屉 / 提示条用的归一化弹簧曲线（支持欠阻尼、临界阻尼与过阻尼全区间零 NaN）。 */
class HostSpringInterpolator(
    private val dampingRatio: Float = 0.92f,
    private val settle: Float = 9f,
) : TimeInterpolator {
    private val safeW = (if (settle.isFinite()) settle else 9f).coerceAtLeast(1f)
    private val safeZ = (if (dampingRatio.isFinite()) dampingRatio else 0.92f).coerceAtLeast(0.05f)
    private val end = curve(1f).takeIf { it.isFinite() && it > 1e-5f } ?: 1f

    override fun getInterpolation(input: Float): Float {
        if (!input.isFinite() || input <= 0f) return 0f
        if (input >= 1f) return 1f
        val y = curve(input) / end
        return if (y.isFinite()) y.coerceIn(0f, 1.06f) else 1f
    }

    private fun curve(t: Float): Float = when {
        abs(safeZ - 1f) < 1e-4f -> 1f - (1f + safeW * t) * exp(-safeW * t)
        safeZ > 1f -> {
            val s = sqrt(safeZ * safeZ - 1f)
            val r1 = -safeW * (safeZ - s)
            val r2 = -safeW * (safeZ + s)
            1f - (r2 * exp(r1 * t) - r1 * exp(r2 * t)) / (r2 - r1)
        }
        else -> {
            val wd = safeW * sqrt(1f - safeZ * safeZ)
            1f - exp(-safeZ * safeW * t) * (cos(wd * t) + safeZ * safeW / wd * sin(wd * t))
        }
    }
}
