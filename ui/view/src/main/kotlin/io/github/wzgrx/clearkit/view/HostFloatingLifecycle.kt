package io.github.wzgrx.clearkit.view

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.Closeable
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/** 捕获默认参数 Lambda 的运行时单例/类身份：R8 混淆改名后仍 100% 精确识别默认调度器。 */
private val DEFAULT_FLOATING_SCHEDULER_REF: Any by lazy {
    HostFloatingColdStart(HostFloatingLifecycleTracker<Any>()).defaultSchedulerProbe()
}

/**
 * 悬浮胶囊与宿主浮层的 Activity 世代状态机（v2.8.0，CK28-05 强化版，100% JVM 可单测）：
 * - 维护 `DETACHED` / `PENDING_ATTACH` / `ATTACHED` 三态与单调递增 `generation` 令牌；
 * - 新增同 key/generation 独占尝试协议（[beginAttempt] / [finishAttempt]），兼顾旧调用方在 `tryAttach`
 *   内部继续调用 [claimAttach] / [retryForWindowToken] 的同线程重入；
 * - 所有生命周期迁移（新世代申请、detach、remove、clear、成功挂载）自动触发关联待执行任务的统一取消。
 */
class HostFloatingLifecycleTracker<K : Any> {
    enum class State {
        DETACHED,
        PENDING_ATTACH,
        ATTACHED,
    }

    private class Slot(
        var state: State = State.DETACHED,
        var generation: Long = 0L,
        var attemptingThread: Thread? = null,
        var tentativeClaim: Boolean = false,
        val cancelHooks: MutableList<() -> Unit> = ArrayList(),
    )

    private val lock = Any()
    private val slots = WeakHashMap<K, Slot>()
    private var nextGen = 0L

    private fun drainCancelHooksLocked(slot: Slot): List<() -> Unit> {
        if (slot.cancelHooks.isEmpty()) return emptyList()
        val copy = ArrayList(slot.cancelHooks)
        slot.cancelHooks.clear()
        return copy
    }

    private fun runCancelHooks(hooks: List<() -> Unit>) {
        for (i in hooks.indices) {
            try {
                hooks[i].invoke()
            } catch (_: Exception) {
                // 取消清理隔离普通异常，继续完成剩余回收。
            }
        }
    }

    /** 绑定在 [key] 的当前 [generation] 失效或挂载完成时执行的取消钩子；若已失效则立即触发。 */
    internal fun registerCancelHook(key: K, generation: Long, hook: () -> Unit): Boolean {
        val registered = synchronized(lock) {
            val slot = slots[key]
            if (slot != null && slot.generation == generation && slot.state == State.PENDING_ATTACH) {
                slot.cancelHooks.add(hook)
                true
            } else {
                false
            }
        }
        if (!registered) {
            try {
                hook()
            } catch (_: Exception) {
                // 忽略清理异常。
            }
        }
        return registered
    }

    internal fun unregisterCancelHook(key: K, generation: Long, hook: () -> Unit) {
        synchronized(lock) {
            val slot = slots[key]
            if (slot?.generation == generation) slot.cancelHooks.remove(hook)
        }
    }

    internal fun cancelHookCountForTest(key: K): Int = synchronized(lock) {
        slots[key]?.cancelHooks?.size ?: 0
    }

    /** 申请附着：切入 [State.PENDING_ATTACH] 并返回最新世代号，自动取消同 key 旧世代在途回调。 */
    fun requestAttach(key: K): Long {
        val hooks: List<() -> Unit>
        val gen = synchronized(lock) {
            val next = ++nextGen
            val slot = slots.getOrPut(key) { Slot() }
            hooks = drainCancelHooksLocked(slot)
            slot.state = State.PENDING_ATTACH
            slot.generation = next
            slot.attemptingThread = null
            slot.tentativeClaim = false
            next
        }
        runCancelHooks(hooks)
        return gen
    }

    /**
     * 为冷启扫表建立同 (key, generation) 独占尝试权（B1-P1-11-R1）：
     * - 仅当处于 [State.PENDING_ATTACH]、世代匹配且当前无任何在途尝试（禁止同线程嵌套 `beginAttempt`）时返回 `true`；
     * - 正在执行的尝试内部仍可在同线程调用 [claimAttach] / [retryForWindowToken]；
     * - 所有真实挂载在锁外执行，完成后通过 [finishAttempt] 结算并按需取消剩余重试。
     */
    internal fun beginAttempt(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        if (slot.generation != generation || slot.state != State.PENDING_ATTACH) return@synchronized false
        if (slot.attemptingThread != null) return@synchronized false
        slot.attemptingThread = Thread.currentThread()
        true
    }

    /**
     * 结束一次独占尝试（B1-P1-11-R1）：
     * - 释放尝试权前严格校验世代与当前持有线程/所有者，防止旧尝试干扰新世代；
     * - 若 [attached] 为 `true` 且世代与所有者匹配，则确认切入 [State.ATTACHED] 并取消剩余重试；
     * - 若 [attached] 为 `true` 但世代已被推进/离窗或所有者不匹配，返回 `false` 通知调用方立即回滚刚挂载的浮层；
     * - 若 [attached] 为 `false`，释放独占尝试权，允许后续重试继续。
     */
    internal fun finishAttempt(key: K, generation: Long, attached: Boolean): Boolean {
        val hooks: List<() -> Unit>
        val result = synchronized(lock) {
            val slot = slots[key]
            if (slot == null) {
                hooks = emptyList()
                return@synchronized false
            }
            val isCurrentGen = slot.generation == generation
            val isOwner = isCurrentGen && slot.attemptingThread === Thread.currentThread()
            if (isOwner) {
                slot.attemptingThread = null
                if (!attached && slot.tentativeClaim) slot.state = State.PENDING_ATTACH
                slot.tentativeClaim = false
            }
            if (!attached) {
                hooks = emptyList()
                return@synchronized (isCurrentGen && slot.state != State.DETACHED)
            }
            if (!isCurrentGen || slot.state == State.DETACHED || !isOwner) {
                hooks = emptyList()
                return@synchronized false
            }
            slot.state = State.ATTACHED
            hooks = drainCancelHooksLocked(slot)
            true
        }
        runCancelHooks(hooks)
        return result
    }

    /**
     * 一次性占位待挂载令牌（B1-P1-10）：
     * - 仅当 [generation] 与当前世代匹配且仍处于 [State.PENDING_ATTACH] 时原子切入 [State.ATTACHED] 并返回 `true`；
     * - 临时认领阶段不提前撤销世代剩余重试队列，调用 [releaseAttachClaim] 回退后仍保留后续自动重试恢复能力；
     * - 真正挂载成功后由 [confirmAttached] 或 [finishAttempt] 统一撤销剩余待执行重试。
     */
    fun claimAttach(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        if (slot.generation != generation || slot.state != State.PENDING_ATTACH) {
            return@synchronized false
        }
        val holder = slot.attemptingThread
        if (holder != null && holder !== Thread.currentThread()) {
            return@synchronized false
        }
        slot.tentativeClaim = true
        slot.state = State.ATTACHED
        true
    }

    /** 挂载失败时在同世代内原子回退为 [State.PENDING_ATTACH]，允许后续重试重新认领。 */
    fun releaseAttachClaim(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        if (slot.generation != generation || !slot.tentativeClaim) return@synchronized false
        slot.tentativeClaim = false
        slot.state = State.PENDING_ATTACH
        true
    }

    /** 确认附着完成：仅当 [generation] 与当前世代匹配且未离窗时切入 [State.ATTACHED] 并取消剩余重试。 */
    fun confirmAttached(key: K, generation: Long): Boolean {
        val hooks: List<() -> Unit>
        val confirmed = synchronized(lock) {
            val slot = slots[key]
            if (slot == null || slot.generation != generation || slot.state == State.DETACHED) {
                hooks = emptyList()
                return@synchronized false
            }
            slot.tentativeClaim = false
            slot.state = State.ATTACHED
            hooks = drainCancelHooksLocked(slot)
            true
        }
        runCancelHooks(hooks)
        return confirmed
    }

    /** 标记目标已暂停/销毁：推进世代号、切回 [State.DETACHED] 并主动撤销全部待执行回调。 */
    fun detach(key: K): Long {
        val hooks: List<() -> Unit>
        val gen = synchronized(lock) {
            val next = ++nextGen
            val slot = slots.getOrPut(key) { Slot() }
            hooks = drainCancelHooksLocked(slot)
            slot.state = State.DETACHED
            slot.generation = next
            slot.attemptingThread = null
            slot.tentativeClaim = false
            next
        }
        runCancelHooks(hooks)
        return gen
    }

    /** 校验 [generation] 是否仍为 [key] 的当前有效世代。 */
    fun isGenerationCurrent(key: K, generation: Long): Boolean = synchronized(lock) {
        val slot = slots[key] ?: return@synchronized false
        slot.generation == generation && slot.state != State.DETACHED
    }

    fun stateOf(key: K): State = synchronized(lock) { slots[key]?.state ?: State.DETACHED }

    fun generationOf(key: K): Long = synchronized(lock) { slots[key]?.generation ?: 0L }

    fun remove(key: K) {
        val hooks = synchronized(lock) {
            val slot = slots.remove(key) ?: return@synchronized emptyList()
            drainCancelHooksLocked(slot)
        }
        runCancelHooks(hooks)
    }

    fun clear() {
        val hooks = synchronized(lock) {
            val collected = ArrayList<() -> Unit>()
            for (slot in slots.values) {
                collected.addAll(drainCancelHooksLocked(slot))
            }
            slots.clear()
            collected
        }
        runCancelHooks(hooks)
    }
}

/**
 * 宿主冷启动扫表与窗口 Token 就绪重试调度器（v2.8.0，CK28-05 强化版，纯策略可 JVM 单测）：
 * - 默认调度路径走单 [Handler] 共享通道 [HostCallbackScheduler] 与世代级 token 撤销，零重复 Handler 分配；
 * - `sweep` 对同 `(key, generation)` 建立原子独占尝试，并发回调仅挂载一次；
 * - 延迟任务弱持有 `key` 并在世代失效时立即清空业务闭包，自定义不可取消调度器亦不泄漏 Activity；
 * - 公开默认数组 getter 每次返回新副本，彻底杜绝外部写入污染默认策略。
 */
class HostFloatingColdStart<K : Any> @JvmOverloads constructor(
    private val tracker: HostFloatingLifecycleTracker<K>,
    private val scheduleDelay: (delayMs: Long, task: () -> Unit) -> Unit = { delayMs, task ->
        val h = Handler(Looper.getMainLooper())
        if (delayMs <= 0L) h.post(task) else h.postDelayed(task, delayMs)
    },
) {
    internal fun defaultSchedulerProbe(): Any = scheduleDelay

    /** 通过默认 Lambda 单例/类身份精确识别是否使用默认调度器（不受 R8 混淆类名变更影响）。 */
    private val usesDefaultScheduler: Boolean
        get() = scheduleDelay === DEFAULT_FLOATING_SCHEDULER_REF ||
            scheduleDelay.javaClass === DEFAULT_FLOATING_SCHEDULER_REF.javaClass

    private fun scheduleWithLifecycle(
        key: K,
        generation: Long,
        delaysSnapshot: LongArray,
        body: (K) -> Unit,
    ) {
        if (delaysSnapshot.isEmpty()) return
        val cancelToken = Any()
        val tasks = ArrayList<HostCallbackScheduler.WeakKeyTask<K>>(delaysSnapshot.size)
        val remaining = AtomicInteger(delaysSnapshot.size)
        val cancel: () -> Unit = {
            for (task in tasks) task.clear()
            if (usesDefaultScheduler) HostCallbackScheduler.cancelToken(cancelToken)
        }
        val runAttempt: (K) -> Unit = { target ->
            try {
                body(target)
            } finally {
                if (remaining.decrementAndGet() == 0) tracker.unregisterCancelHook(target, generation, cancel)
            }
        }
        for (i in delaysSnapshot.indices) {
            tasks.add(HostCallbackScheduler.WeakKeyTask(key, runAttempt))
        }
        if (!tracker.registerCancelHook(key, generation, cancel)) return

        var scheduled = false
        try {
            for (i in delaysSnapshot.indices) {
                val task = tasks[i]
                val delay = delaysSnapshot[i].coerceAtLeast(0L)
                if (usesDefaultScheduler) {
                    if (!HostCallbackScheduler.postClearable(cancelToken, delay, task)) return
                } else {
                    scheduleDelay(delay) { task.run() }
                }
            }
            scheduled = true
        } finally {
            if (!scheduled) {
                tracker.unregisterCancelHook(key, generation, cancel)
                cancel()
            }
        }
    }

    /**
     * 触发冷启多点扫表（默认 `[0, 250, 800, 1800]ms`）：
     * [tryAttach] 通过同世代独占尝试执行；返回 `true` 后自动确认并取消剩余待执行重试。
     * 若需在挂载期间发生并发 `detach`/换代时自动定向回滚已创建的浮层实例，请使用 [sweepManaged]。
     */
    fun sweep(
        key: K,
        delaysMs: LongArray = COLD_SWEEP_MS,
        tryAttach: (generation: Long) -> Boolean,
    ): Long = sweepWithRollback(
        key = key,
        delaysMs = delaysMs,
        onStaleAttach = null,
        tryAttach = tryAttach,
    )

    /**
     * 带精确实例回滚能力的冷启扫表（B1-P1-11）：
     * [tryAttach] 挂载成功时返回绑定到本次浮层实例的 [Closeable] 句柄（失败返回 `null`）；
     * 若挂载期间发生 `detach` 或换代导致 [HostFloatingLifecycleTracker.finishAttempt] 返回 `false`，
     * 立即关闭本次创建的具体实例，绝不残留孤儿浮层，也绝不误伤后续世代的新浮层。
     */
    @ClearExperimentalApi
    fun sweepManaged(
        key: K,
        delaysMs: LongArray = COLD_SWEEP_MS,
        tryAttach: (generation: Long) -> Closeable?,
    ): Long {
        val snapshot = delaysMs.copyOf()
        val gen = tracker.requestAttach(key)
        scheduleWithLifecycle(key, gen, snapshot) { target ->
            if (!tracker.beginAttempt(target, gen)) return@scheduleWithLifecycle
            var handle: Closeable? = null
            try {
                handle = tryAttach(gen)
            } finally {
                val committed = tracker.finishAttempt(target, gen, attached = handle != null)
                if (handle != null && !committed) {
                    try {
                        handle.close()
                    } catch (_: Exception) {
                        // 隔离回滚清理普通异常。
                    }
                }
            }
        }
        return gen
    }

    internal fun sweepWithRollback(
        key: K,
        delaysMs: LongArray = COLD_SWEEP_MS,
        onStaleAttach: ((generation: Long) -> Unit)?,
        tryAttach: (generation: Long) -> Boolean,
    ): Long {
        val snapshot = delaysMs.copyOf()
        val gen = tracker.requestAttach(key)
        scheduleWithLifecycle(key, gen, snapshot) { target ->
            if (!tracker.beginAttempt(target, gen)) return@scheduleWithLifecycle
            var attached = false
            try {
                attached = tryAttach(gen)
            } finally {
                val committed = tracker.finishAttempt(target, gen, attached)
                if (attached && !committed) {
                    try {
                        onStaleAttach?.invoke(gen)
                    } catch (_: Exception) {
                        // 隔离回滚清理普通异常。
                    }
                }
            }
        }
        return gen
    }

    /**
     * 当 `DecorView` 尚无有效 `windowToken` 时执行有界指数退避重试（默认 `[80, 250, 650]ms`）：
     * - 即时与延迟路径均先通过 [HostFloatingLifecycleTracker.claimAttach] 占位（不提前销毁重试队列，B1-P1-10）；
     * - [onReady] 成功返回后调用 [HostFloatingLifecycleTracker.confirmAttached] 正式确认并撤销剩余队列；
     * - 若 [onReady] 抛出异常则调用 [HostFloatingLifecycleTracker.releaseAttachClaim] 回退并完整保留后续重试能力。
     */
    fun retryForWindowToken(
        key: K,
        generation: Long,
        delaysMs: LongArray = TOKEN_RETRY_DELAYS_MS,
        isReady: () -> Boolean,
        onReady: () -> Unit,
    ) {
        retryWhenReady(key, generation, delaysMs, isReady, onReady) {}
    }

    /** 返回本次挂载的句柄，返回 null 可继续重试。挂载期间若已换代，仅关闭本次创建的实例。 */
    @ClearExperimentalApi
    fun retryForWindowTokenManaged(
        key: K,
        generation: Long,
        delaysMs: LongArray = TOKEN_RETRY_DELAYS_MS,
        isReady: () -> Boolean,
        onReady: () -> Closeable?,
    ) {
        retryWhenReady(key, generation, delaysMs, isReady, onReady) { it.close() }
    }

    private fun <T : Any> retryWhenReady(
        key: K,
        generation: Long,
        delaysMs: LongArray,
        isReady: () -> Boolean,
        onReady: () -> T?,
        rollback: (T) -> Unit,
    ) {
        fun attach(target: K): Boolean {
            if (!tracker.claimAttach(target, generation)) return true
            var instance: T? = null
            try {
                instance = onReady()
            } finally {
                if (instance == null) {
                    tracker.releaseAttachClaim(target, generation)
                } else if (!tracker.confirmAttached(target, generation)) {
                    rollback(instance)
                }
            }
            return instance != null
        }

        if (!tracker.isGenerationCurrent(key, generation)) return
        if (isReady() && attach(key)) return
        scheduleWithLifecycle(key, generation, delaysMs.copyOf()) { target ->
            if (tracker.stateOf(target) != HostFloatingLifecycleTracker.State.PENDING_ATTACH) return@scheduleWithLifecycle
            if (tracker.isGenerationCurrent(target, generation) && isReady()) attach(target)
        }
    }

    companion object {
        val COLD_SWEEP_MS
            get() = longArrayOf(0L, 250L, 800L, 1800L)
        val TOKEN_RETRY_DELAYS_MS
            get() = longArrayOf(80L, 250L, 650L)
    }
}

/**
 * 宿主页面级异步结果投递守卫（v2.8.0，CK28-05 强化版）：
 * - 每次页面 `onResume` 绑定独立令牌；[cancel] 立即作废一切尚未进入执行阶段的回调并移除待执行消息；
 * - 延迟时间戳经由 [HostCallbackScheduler.safeUptime] 饱和计算，防止大延迟溢出为负数；
 * - 取消后主动清空未执行任务闭包引用，消除 Handler 队列残留强引用。
 */
class HostPageDelivery(
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private val lock = Any()
    private val token = Any()
    private val pendingTasks = ArrayList<WeakReference<HostCallbackScheduler.ClearableTask>>()

    @Volatile
    private var active: Boolean = true

    val isActive: Boolean get() = active

    fun post(delayMs: Long = 0L, action: () -> Unit): Boolean = synchronized(lock) {
        if (!active) return@synchronized false
        prunePendingLocked()
        val task = HostCallbackScheduler.ClearableTask {
            if (active) action()
        }
        pendingTasks.add(WeakReference(task))
        val uptime = HostCallbackScheduler.safeUptime(SystemClock.uptimeMillis(), delayMs)
        val posted = handler.postAtTime(task, token, uptime)
        if (!posted) {
            task.clear()
        }
        posted
    }

    fun cancel() {
        val toClear = synchronized(lock) {
            active = false
            val copy = ArrayList<HostCallbackScheduler.ClearableTask>(pendingTasks.size)
            for (i in pendingTasks.indices) {
                pendingTasks[i].get()?.let { copy.add(it) }
            }
            pendingTasks.clear()
            handler.removeCallbacksAndMessages(token)
            copy
        }
        for (i in toClear.indices) {
            toClear[i].clear()
        }
    }

    private fun prunePendingLocked() {
        if (pendingTasks.size < 16) return
        pendingTasks.removeAll { it.get() == null || it.get()?.isCancelled == true }
    }
}
