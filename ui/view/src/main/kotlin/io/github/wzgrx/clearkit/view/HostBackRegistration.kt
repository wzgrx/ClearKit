package io.github.wzgrx.clearkit.view

import android.view.Window
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 预测返回生命周期状态机（v2.8.0，CK28-11 / B1-P1-12-R1，100% 纯 JVM 可单测，零 AndroidX 依赖）：
 * ```text
 * IDLE -> STARTED -> PROGRESS -> CANCELLED / INVOKED --(超过短时防重窗口)--> IDLE
 *                                    \_________/---(new onStarted)---> STARTED
 * ```
 * - `CANCELLED` / `INVOKED` 终态具有有界滞后防重窗口（默认 250ms）：
 *   - 窗口内严格拒绝 `CANCELLED -> INVOKED`（取消后滞后提交）、重复 `INVOKED -> INVOKED` 与滞后 `onProgress()`；
 *   - 超窗后自动归回 `IDLE`，确保同一注册存活期间后续缺少 `onBackStarted` 的合法独立返回正常放行；
 * - 独立非预测返回（如 API 33 `OnBackInvokedCallback`）走 [onStandaloneInvoked]，在未解绑前提下持续保持合法独立提交能力；
 * - `dispose()` 永久拒绝后续一切回调（不受窗口复位影响）。
 */
internal class HostPredictiveBackStateMachine(
    private val clockNanos: () -> Long = { System.nanoTime() },
    terminalGuardWindowMs: Long = DEFAULT_TERMINAL_GUARD_WINDOW_MS,
) {
    enum class Phase {
        IDLE,
        STARTED,
        PROGRESS,
        CANCELLED,
        INVOKED,
    }

    private val lock = Any()
    private val terminalGuardWindowNs: Long = terminalGuardWindowMs.coerceAtLeast(0L) * 1_000_000L
    private var phase: Phase = Phase.IDLE
    private var terminalEnteredAtNs: Long = 0L
    private var hasTerminalTimestamp: Boolean = false
    private var disposed: Boolean = false

    private fun expireTerminalPhaseIfElapsedLocked() {
        if (disposed) return
        if ((phase == Phase.CANCELLED || phase == Phase.INVOKED) && hasTerminalTimestamp) {
            val elapsedNs = clockNanos() - terminalEnteredAtNs
            if (elapsedNs >= 0L && elapsedNs >= terminalGuardWindowNs) {
                phase = Phase.IDLE
                hasTerminalTimestamp = false
            }
        }
    }

    val currentPhase: Phase
        get() = synchronized(lock) {
            expireTerminalPhaseIfElapsedLocked()
            phase
        }

    fun onStarted(): Boolean = synchronized(lock) {
        if (disposed) return@synchronized false
        phase = Phase.STARTED
        hasTerminalTimestamp = false
        true
    }

    fun onProgress(rawProgress: Float): Float? = synchronized(lock) {
        if (disposed) return@synchronized null
        expireTerminalPhaseIfElapsedLocked()
        if (phase == Phase.CANCELLED || phase == Phase.INVOKED) return@synchronized null
        phase = Phase.PROGRESS
        hasTerminalTimestamp = false
        if (rawProgress.isFinite()) rawProgress.coerceIn(0f, 1f) else 0f
    }

    fun onCancelled(): Boolean = synchronized(lock) {
        if (disposed) return@synchronized false
        expireTerminalPhaseIfElapsedLocked()
        if (phase != Phase.STARTED && phase != Phase.PROGRESS) return@synchronized false
        phase = Phase.CANCELLED
        terminalEnteredAtNs = clockNanos()
        hasTerminalTimestamp = true
        true
    }

    /** 预测手势或受控单次提交：仅允许 IDLE / STARTED / PROGRESS -> INVOKED，窗口内拒绝 CANCELLED 与重复 INVOKE。 */
    fun onInvoked(): Boolean = synchronized(lock) {
        if (disposed) return@synchronized false
        expireTerminalPhaseIfElapsedLocked()
        if (phase != Phase.IDLE && phase != Phase.STARTED && phase != Phase.PROGRESS) {
            return@synchronized false
        }
        phase = Phase.INVOKED
        terminalEnteredAtNs = clockNanos()
        hasTerminalTimestamp = true
        true
    }

    /**
     * 共享 `OnBackAnimationCallback.onBackInvoked()` 统一入口（B1-P1-12-R1）：
     * - 若处于 `STARTED` / `PROGRESS`，进入有界防重终态 `INVOKED` 并放行（拦截窗口内重复提交）；
     * - 若处于 `CANCELLED` / `INVOKED` 且未超防重窗口，拦截迟到/重复提交；
     * - 若处于 `IDLE`（从未开始预测手势，或上一预测周期终态已超防重窗口自动复位），作为合法独立返回放行并保持 `IDLE`（由既有 `HostBackDedup` 处理连续独立去重）。
     */
    fun onAnimationCallbackInvoked(): Boolean = synchronized(lock) {
        if (disposed) return@synchronized false
        expireTerminalPhaseIfElapsedLocked()
        when (phase) {
            Phase.IDLE -> true
            Phase.STARTED, Phase.PROGRESS -> {
                phase = Phase.INVOKED
                terminalEnteredAtNs = clockNanos()
                hasTerminalTimestamp = true
                true
            }
            Phase.CANCELLED, Phase.INVOKED -> false
        }
    }

    /** 非预测独立返回提交（API 33 或明确无预测动画通道）：未解绑前提下保持可连续合法提交。 */
    fun onStandaloneInvoked(): Boolean = synchronized(lock) {
        if (disposed) return@synchronized false
        phase = Phase.IDLE
        hasTerminalTimestamp = false
        true
    }

    fun dispose(): Boolean = synchronized(lock) {
        if (disposed) return@synchronized false
        val wasActive = phase == Phase.STARTED || phase == Phase.PROGRESS
        disposed = true
        phase = Phase.IDLE
        hasTerminalTimestamp = false
        wasActive
    }

    companion object {
        const val DEFAULT_TERMINAL_GUARD_WINDOW_MS = 250L
    }
}

/**
 * View 侧统一预测返回注册入口（v2.8.0，CK28-11，纯平台 API 零 AndroidX）：
 * 返回幂等 [Closeable] 句柄，关闭时立即终止状态机并解绑系统 `OnBackInvokedDispatcher` 回调。
 */
internal fun registerHostBack(
    window: Window,
    onStarted: () -> Unit,
    onProgress: (Float) -> Unit,
    onCancelled: () -> Unit,
    onInvoked: () -> Unit,
): Closeable {
    val sm = HostPredictiveBackStateMachine()
    val startedNotified = AtomicBoolean(false)
    val decor = window.decorView
    val unregister = HostBackDispatcherCompat.register(
        targetView = decor,
        onProgress = { progress, _ ->
            if (startedNotified.compareAndSet(false, true)) {
                if (sm.onStarted()) onStarted()
            }
            val safe = sm.onProgress(progress)
            if (safe != null) onProgress(safe)
        },
        onCancel = {
            startedNotified.set(false)
            if (sm.onCancelled()) onCancelled()
        },
        onBack = {
            startedNotified.set(false)
            if (sm.onAnimationCallbackInvoked()) onInvoked()
        },
    )
    val closed = AtomicBoolean(false)
    return Closeable {
        if (!closed.compareAndSet(false, true)) return@Closeable
        sm.dispose()
        startedNotified.set(false)
        unregister()
    }
}
