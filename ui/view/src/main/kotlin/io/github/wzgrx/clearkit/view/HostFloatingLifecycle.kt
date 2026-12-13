package io.github.wzgrx.clearkit.view

import android.os.Handler
import android.os.Looper
import java.util.WeakHashMap

/**
 * 悬浮胶囊与宿主浮层的 Activity 世代状态机（v2.5.0，100% JVM 可单测）：
 * 维护 `DETACHED` / `PENDING_ATTACH` / `ATTACHED` 三态与单调递增 `generation` 令牌，
 * 彻底防止延迟冷启/重连回调在 Activity 已暂停或销毁后误附着导致 `WindowLeaked` 或串页。
 */
class HostFloatingLifecycleTracker<K : Any> {
    enum class State {
        DETACHED,
        PENDING_ATTACH,
        ATTACHED,
    }

    private data class Slot(
        var state: State = State.DETACHED,
        var generation: Long = 0L,
    )

    private val slots = WeakHashMap<K, Slot>()
    private var nextGen = 0L

    /** 申请附着：切入 [State.PENDING_ATTACH] 并返回最新世代号；同页旧世代回调自动失效。 */
    fun requestAttach(key: K): Long {
        val gen = ++nextGen
        val slot = slots.getOrPut(key) { Slot() }
        slot.state = State.PENDING_ATTACH
        slot.generation = gen
        return gen
    }

    /** 确认附着完成：仅当 [generation] 与当前世代匹配且未离窗时切入 [State.ATTACHED] 并返回 true。 */
    fun confirmAttached(key: K, generation: Long): Boolean {
        val slot = slots[key] ?: return false
        if (slot.generation != generation || slot.state == State.DETACHED) return false
        slot.state = State.ATTACHED
        return true
    }

    /** 标记目标已暂停/销毁：推进世代号并切回 [State.DETACHED]，作废一切滞后回调。 */
    fun detach(key: K): Long {
        val gen = ++nextGen
        val slot = slots.getOrPut(key) { Slot() }
        slot.state = State.DETACHED
        slot.generation = gen
        return gen
    }

    /** 校验 [generation] 是否仍为 [key] 的当前有效世代。 */
    fun isGenerationCurrent(key: K, generation: Long): Boolean {
        val slot = slots[key] ?: return false
        return slot.generation == generation && slot.state != State.DETACHED
    }

    fun stateOf(key: K): State = slots[key]?.state ?: State.DETACHED

    fun generationOf(key: K): Long = slots[key]?.generation ?: 0L

    fun remove(key: K) {
        slots.remove(key)
    }

    fun clear() {
        slots.clear()
    }
}

/**
 * 宿主冷启动扫表与窗口 Token 就绪重试调度器（v2.5.0，纯策略可 JVM 单测）：
 * 应对 OEM 开屏页替换 `DecorView`、`windowToken` 延迟就绪与 `onWindowFocusChanged` 竞争，
 * 配合 [HostFloatingLifecycleTracker] 世代令牌确保已离页任务自动短路。
 */
class HostFloatingColdStart<K : Any> @JvmOverloads constructor(
    private val tracker: HostFloatingLifecycleTracker<K>,
    private val scheduleDelay: (delayMs: Long, task: () -> Unit) -> Unit = { delayMs, task ->
        val h = Handler(Looper.getMainLooper())
        if (delayMs <= 0L) h.post(task) else h.postDelayed(task, delayMs)
    },
) {
    /**
     * 触发冷启多点扫表（默认 `[0, 250, 800, 1800]ms`）：
     * [tryAttach] 返回 `true`（已成功挂载）后自动确认并终止后续重试。
     */
    fun sweep(
        key: K,
        delaysMs: LongArray = COLD_SWEEP_MS,
        tryAttach: (generation: Long) -> Boolean,
    ): Long {
        val gen = tracker.requestAttach(key)
        for (delay in delaysMs) {
            scheduleDelay(delay) {
                if (!tracker.isGenerationCurrent(key, gen)) return@scheduleDelay
                if (tracker.stateOf(key) == HostFloatingLifecycleTracker.State.ATTACHED) return@scheduleDelay
                if (tryAttach(gen)) {
                    tracker.confirmAttached(key, gen)
                }
            }
        }
        return gen
    }

    /**
     * 当 `DecorView` 尚无有效 `windowToken` 时执行有界指数退避重试（默认 `[80, 250, 650]ms`）。
     */
    fun retryForWindowToken(
        key: K,
        generation: Long,
        delaysMs: LongArray = TOKEN_RETRY_DELAYS_MS,
        isReady: () -> Boolean,
        onReady: () -> Unit,
    ) {
        if (!tracker.isGenerationCurrent(key, generation)) return
        if (isReady()) {
            onReady()
            tracker.confirmAttached(key, generation)
            return
        }
        var dispatched = false
        for (delay in delaysMs) {
            scheduleDelay(delay) {
                if (dispatched || !tracker.isGenerationCurrent(key, generation)) return@scheduleDelay
                if (isReady()) {
                    dispatched = true
                    onReady()
                    tracker.confirmAttached(key, generation)
                }
            }
        }
    }

    companion object {
        val COLD_SWEEP_MS = longArrayOf(0L, 250L, 800L, 1800L)
        val TOKEN_RETRY_DELAYS_MS = longArrayOf(80L, 250L, 650L)
    }
}

/**
 * 宿主页面级异步结果投递守卫（v2.5.0）：
 * 每次页面 `onResume` 绑定独立令牌；页面离开时调用 [cancel] 立即撤销该页面所有在途 `Handler` 回调，
 * 杜绝慢 IO/网络结果在用户切页后误弹抽屉或弹窗。
 */
class HostPageDelivery(
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private val token = Any()

    @Volatile
    private var active: Boolean = true

    val isActive: Boolean get() = active

    fun post(delayMs: Long = 0L, action: () -> Unit): Boolean {
        if (!active) return false
        val runnable = Runnable {
            if (active) action()
        }
        return if (delayMs <= 0L) {
            handler.postAtTime(runnable, token, android.os.SystemClock.uptimeMillis())
        } else {
            handler.postAtTime(runnable, token, android.os.SystemClock.uptimeMillis() + delayMs)
        }
    }

    fun cancel() {
        active = false
        handler.removeCallbacksAndMessages(token)
    }
}
