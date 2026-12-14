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

    private val lock = Any()
    private val slots = WeakHashMap<K, Slot>()
    private var nextGen = 0L

    /** 申请附着：切入 [State.PENDING_ATTACH] 并返回最新世代号；同页旧世代回调自动失效（全状态迁移统一互斥加锁）。 */
    fun requestAttach(key: K): Long = synchronized(lock) {
        val gen = ++nextGen
        val slot = slots.getOrPut(key) { Slot() }
        slot.state = State.PENDING_ATTACH
        slot.generation = gen
        gen
    }

    /**
     * 一次性消费待挂载令牌：仅当 [generation] 与当前世代匹配且仍处于 [State.PENDING_ATTACH] 时
     * 在互斥锁内原子切入 [State.ATTACHED] 并返回 `true`，彻底避免跨线程并发或重复重试触发双挂载。
     */
    fun claimAttach(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        if (slot.generation != generation || slot.state != State.PENDING_ATTACH) return@synchronized false
        slot.state = State.ATTACHED
        true
    }

    /** 挂载失败时在同世代内原子回退为 [State.PENDING_ATTACH]，允许后续重试重新认领。 */
    fun releaseAttachClaim(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        if (slot.generation != generation || slot.state != State.ATTACHED) return@synchronized false
        slot.state = State.PENDING_ATTACH
        true
    }

    /** 确认附着完成：仅当 [generation] 与当前世代匹配且未离窗时切入 [State.ATTACHED] 并返回 true。 */
    fun confirmAttached(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        if (slot.generation != generation || slot.state == State.DETACHED) return@synchronized false
        slot.state = State.ATTACHED
        true
    }

    /** 标记目标已暂停/销毁：推进世代号并切回 [State.DETACHED]，作废一切滞后回调。 */
    fun detach(key: K): Long = synchronized(lock) {
        val gen = ++nextGen
        val slot = slots.getOrPut(key) { Slot() }
        slot.state = State.DETACHED
        slot.generation = gen
        gen
    }

    /** 校验 [generation] 是否仍为 [key] 的当前有效世代。 */
    fun isGenerationCurrent(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        slot.generation == generation && slot.state != State.DETACHED
    }

    fun stateOf(key: K): State = synchronized(lock) { slots[key]?.state ?: State.DETACHED }

    fun generationOf(key: K): Long = synchronized(lock) { slots[key]?.generation ?: 0L }

    fun remove(key: K) {
        synchronized(lock) {
            slots.remove(key)
        }
    }

    fun clear() {
        synchronized(lock) {
            slots.clear()
        }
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
     * 当 `DecorView` 尚无有效 `windowToken` 时执行有界指数退避重试（默认 `[80, 250, 650]ms`）：
     * 即时与延迟路径均经由 [HostFloatingLifecycleTracker.claimAttach] 一次性消费，杜绝同代双挂载。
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
            if (tracker.claimAttach(key, generation)) {
                try {
                    onReady()
                } catch (e: RuntimeException) {
                    tracker.releaseAttachClaim(key, generation)
                    throw e
                }
            }
            return
        }
        for (delay in delaysMs) {
            scheduleDelay(delay) {
                if (tracker.stateOf(key) != HostFloatingLifecycleTracker.State.PENDING_ATTACH) return@scheduleDelay
                if (!tracker.isGenerationCurrent(key, generation)) return@scheduleDelay
                if (isReady() && tracker.claimAttach(key, generation)) {
                    try {
                        onReady()
                    } catch (e: RuntimeException) {
                        tracker.releaseAttachClaim(key, generation)
                        throw e
                    }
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
    private val lock = Any()
    private val token = Any()

    @Volatile
    private var active: Boolean = true

    val isActive: Boolean get() = active

    fun post(delayMs: Long = 0L, action: () -> Unit): Boolean = synchronized(lock) {
        if (!active) return@synchronized false
        val runnable = Runnable {
            if (active) action()
        }
        val uptime = if (delayMs <= 0L) {
            android.os.SystemClock.uptimeMillis()
        } else {
            android.os.SystemClock.uptimeMillis() + delayMs
        }
        handler.postAtTime(runnable, token, uptime)
    }

    fun cancel() = synchronized(lock) {
        active = false
        handler.removeCallbacksAndMessages(token)
    }
}
