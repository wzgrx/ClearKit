package io.github.wzgrx.clearkit.view

import android.animation.TimeInterpolator
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 宿主进程零 AndroidX 依赖的弹簧物理纯函数（100% JVM 可单测）：
 * 质量 = 1，固定 1/240s 半隐式欧拉微步积分，在 60Hz/90Hz/120Hz/掉帧下都保持数值稳定。
 */
object HostSpringPhysics {
    private const val STEP = 1f / 240f

    data class State(val value: Float, val velocity: Float)

    fun advance(
        state: State,
        target: Float,
        stiffness: Float,
        dampingRatio: Float,
        seconds: Float,
    ): State {
        val k = stiffness.coerceAtLeast(1f)
        val z = dampingRatio.coerceAtLeast(0.05f)
        var x = state.value
        var v = state.velocity
        val c = 2f * z * sqrt(k)
        var left = seconds.coerceIn(0f, 0.05f)
        while (left > 0f) {
            val h = minOf(STEP, left)
            v += (-k * (x - target) - c * v) * h
            x += v * h
            left -= h
        }
        return State(x, v)
    }

    /** 离目标不到 [threshold] 且速度低于收敛阈值时算停稳。 */
    fun settled(state: State, target: Float, threshold: Float): Boolean =
        abs(state.value - target) < threshold && abs(state.velocity) < threshold * 20f

    /**
     * 松手惯性投射（iOS UIScrollView 衰减公式）：
     * 根据位置与速度（px/s）推算自然停靠点，用于悬浮球甩动贴边与抽屉甩动关闭判定。
     */
    fun project(value: Float, velocity: Float, decay: Float = 0.99f): Float {
        val d = decay.coerceIn(0.01f, 0.9995f)
        return value + velocity / 1000f * d / (1f - d)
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
    private var state = HostSpringPhysics.State(0f, 0f)
    private var target = 0f
    private var lastNanos = 0L
    private var onEnd: (() -> Unit)? = null

    var running: Boolean = false
        private set

    val velocity: Float get() = if (running) state.velocity else 0f

    fun animate(from: Float, to: Float, velocity: Float = this.velocity, end: (() -> Unit)? = null) {
        if (respectReduceMotion && HostMotionPolicy.isReduceMotion()) {
            if (running) {
                running = false
                try {
                    Choreographer.getInstance().removeFrameCallback(this)
                } catch (_: Exception) {
                    // 纯 JVM 环境下 Choreographer 不可用时忽略。
                }
            }
            state = HostSpringPhysics.State(to, 0f)
            target = to
            onEnd = null
            onUpdate(to)
            end?.invoke()
            return
        }
        state = HostSpringPhysics.State(from, velocity)
        target = to
        onEnd = end
        if (!running) {
            running = true
            lastNanos = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun cancel() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        onEnd = null
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastNanos == 0L) 1f / 120f else ((frameTimeNanos - lastNanos) / 1e9f).coerceIn(0f, 0.05f)
        lastNanos = frameTimeNanos
        state = HostSpringPhysics.advance(state, target, stiffness, dampingRatio, dt)
        if (HostSpringPhysics.settled(state, target, threshold)) {
            running = false
            onUpdate(target)
            onEnd?.also { onEnd = null }?.invoke()
            return
        }
        onUpdate(state.value)
        Choreographer.getInstance().postFrameCallback(this)
    }
}

/** 宿主面板 / 抽屉 / 提示条用的归一化弹簧曲线（支持欠阻尼、临界阻尼与过阻尼全区间零 NaN）。 */
class HostSpringInterpolator(
    private val dampingRatio: Float = 0.92f,
    private val settle: Float = 9f,
) : TimeInterpolator {
    private val safeW = settle.coerceAtLeast(1f)
    private val safeZ = dampingRatio.coerceAtLeast(0.05f)
    private val end = curve(1f).takeIf { it > 1e-5f } ?: 1f

    override fun getInterpolation(input: Float): Float {
        if (input <= 0f) return 0f
        if (input >= 1f) return 1f
        return (curve(input) / end).coerceIn(0f, 1.06f)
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
