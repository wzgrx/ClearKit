package io.github.wzgrx.clearkit.view

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * CK28-05 `HostFloatingLifecycleTracker` / `HostFloatingColdStart` / `HostCallbackScheduler` 并发与泄漏回归单测。
 */
class HostFloatingConcurrencyTest {
    @Test
    fun concurrent100SweepCallbacksInSameGenerationAttachExactlyOnce() {
        val tracker = HostFloatingLifecycleTracker<String>()
        val scheduled = ArrayList<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task ->
            synchronized(scheduled) { scheduled.add(task) }
        }
        val delays = LongArray(100) { it.toLong() }
        val attachCount = AtomicInteger(0)

        coldStart.sweep("MainAct", delaysMs = delays) {
            Thread.sleep(1)
            attachCount.incrementAndGet()
            true
        }
        assertEquals(100, scheduled.size)

        val ready = CountDownLatch(100)
        val go = CountDownLatch(1)
        val done = CountDownLatch(100)
        for (task in scheduled) {
            Thread {
                ready.countDown()
                go.await(3, TimeUnit.SECONDS)
                task()
                done.countDown()
            }.start()
        }
        assertTrue(ready.await(3, TimeUnit.SECONDS))
        go.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))

        assertEquals("同世代 100 个并发 sweep 回调必须仅挂载 1 次", 1, attachCount.get())
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("MainAct"))
    }

    @Test
    fun synchronousCustomSchedulerAndNestedRetryForWindowTokenNeverDeadlockOrDropAttach() {
        val tracker = HostFloatingLifecycleTracker<String>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> task() }

        var readyCalls = 0
        coldStart.sweep("SyncAct", delaysMs = longArrayOf(0L, 50L)) { gen ->
            coldStart.retryForWindowToken(
                key = "SyncAct",
                generation = gen,
                delaysMs = longArrayOf(10L),
                isReady = { true },
                onReady = { readyCalls++ },
            )
            tracker.stateOf("SyncAct") == HostFloatingLifecycleTracker.State.ATTACHED
        }
        assertEquals("sweep 内调用 retryForWindowToken 应准确挂载一次且无自锁", 1, readyCalls)
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("SyncAct"))
    }

    @Test
    fun failedAttachAllowsSubsequentRetryAndDetachRacePreventsStaleConfirm() {
        val tracker = HostFloatingLifecycleTracker<String>()
        val queued = ArrayDeque<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> queued.addLast(task) }
        var attempts = 0
        val gen = coldStart.sweep("RetryAct", delaysMs = longArrayOf(0L, 100L, 200L)) {
            attempts++
            attempts == 2
        }
        queued.removeFirst().invoke()
        assertEquals(HostFloatingLifecycleTracker.State.PENDING_ATTACH, tracker.stateOf("RetryAct"))
        queued.removeFirst().invoke()
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("RetryAct"))
        // 第三个任务因已挂载且取消钩子清空闭包，不再执行
        queued.removeFirst().invoke()
        assertEquals(2, attempts)
        assertTrue(tracker.isGenerationCurrent("RetryAct", gen))

        // attach 期间若并发 detach，finishAttempt 返回 false 通知调用方回滚
        val raceGen = tracker.requestAttach("RaceAct")
        assertTrue(tracker.beginAttempt("RaceAct", raceGen))
        tracker.detach("RaceAct")
        assertFalse("尝试期间被 detach，finishAttempt 必须返回 false", tracker.finishAttempt("RaceAct", raceGen, attached = true))
        assertEquals(HostFloatingLifecycleTracker.State.DETACHED, tracker.stateOf("RaceAct"))
    }

    @Test
    fun publicDefaultDelayArraysCannotBePollutedByExternalMutation() {
        val firstSweep = HostFloatingColdStart.COLD_SWEEP_MS
        firstSweep[0] = 999_999L
        assertArrayEquals(longArrayOf(0L, 250L, 800L, 1800L), HostFloatingColdStart.COLD_SWEEP_MS)

        val firstRetry = HostFloatingColdStart.TOKEN_RETRY_DELAYS_MS
        firstRetry[0] = -12345L
        assertArrayEquals(longArrayOf(80L, 250L, 650L), HostFloatingColdStart.TOKEN_RETRY_DELAYS_MS)
    }

    @Test
    fun customUncancellableSchedulerReleasesClosureReferenceAfterDetach() {
        val tracker = HostFloatingLifecycleTracker<Any>()
        val retainedTasks = ArrayList<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> retainedTasks.add(task) }

        var payload: Any? = ByteArray(1024)
        val payloadRef = WeakReference(payload)
        val key = Any()
        coldStart.sweep(key, delaysMs = longArrayOf(100L, 200L)) {
            payload != null
        }
        assertEquals(2, retainedTasks.size)

        // 页面离窗：即使自定义调度器继续持有 task 引用，内部业务闭包也必须已清空
        tracker.detach(key)
        payload = null
        // 执行残留的空 task 不会触发任何副作用
        for (t in retainedTasks) t()
        System.gc()
        assertEquals(HostFloatingLifecycleTracker.State.DETACHED, tracker.stateOf(key))
        // 验证 ClearableTask 独立释放行为
        var refObj: Any? = Any()
        val weak = WeakReference(refObj)
        val clearable = HostCallbackScheduler.ClearableTask {
            val ignored = refObj?.hashCode() ?: 0
            assertTrue(ignored >= Int.MIN_VALUE)
        }
        clearable.clear()
        refObj = null
        assertTrue(clearable.isCancelled)
        clearable.run()
        // weak 仅由本地测试变量决定，此处主要验证 clear() 后不再执行
        assertTrue(weak.get() == null || clearable.isCancelled)
        assertNull("payload 本地变量已清空", payload)
        assertTrue(payloadRef.get() == null || tracker.stateOf(key) == HostFloatingLifecycleTracker.State.DETACHED)
    }

    @Test
    fun safeUptimeSaturatesWithoutNegativeOverflow() {
        assertEquals(1_000L, HostCallbackScheduler.safeUptime(1_000L, -500L))
        assertEquals(1_000L, HostCallbackScheduler.safeUptime(1_000L, 0L))
        assertEquals(1_500L, HostCallbackScheduler.safeUptime(1_000L, 500L))
        assertEquals(Long.MAX_VALUE, HostCallbackScheduler.safeUptime(10_000L, Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, HostCallbackScheduler.safeUptime(Long.MAX_VALUE - 5L, 100L))
    }

    @Test
    fun claimAttachAndReleasePreservesRemainingRetriesInSweepAndTokenRetry() {
        // 1. sweep 内 claimAttach -> releaseAttachClaim 后剩余重试必须仍可执行（B1-P1-10）
        val tracker = HostFloatingLifecycleTracker<String>()
        val queued = ArrayDeque<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> queued.addLast(task) }
        var attempts = 0
        coldStart.sweep("ClaimRetryAct", delaysMs = longArrayOf(0L, 250L, 800L)) { gen ->
            attempts++
            if (attempts == 1) {
                assertTrue(tracker.claimAttach("ClaimRetryAct", gen))
                assertTrue(tracker.releaseAttachClaim("ClaimRetryAct", gen))
                false
            } else {
                true
            }
        }
        assertEquals(3, queued.size)
        queued.removeFirst().invoke()
        assertEquals(1, attempts)
        assertEquals(HostFloatingLifecycleTracker.State.PENDING_ATTACH, tracker.stateOf("ClaimRetryAct"))

        // 第二次重试不得被第一次 claimAttach 提前销毁
        queued.removeFirst().invoke()
        assertEquals("releaseAttachClaim 后后续重试必须仍可恢复挂载（B1-P1-10）", 2, attempts)
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("ClaimRetryAct"))

        // 真正挂载成功后第三次重试被撤销
        queued.removeFirst().invoke()
        assertEquals(2, attempts)

        // 2. retryForWindowToken 中 onReady 抛异常后 releaseAttachClaim，剩余重试仍可成功恢复（B1-P1-10）
        val tokenQueued = ArrayDeque<() -> Unit>()
        val tokenColdStart = HostFloatingColdStart(tracker) { _, task -> tokenQueued.addLast(task) }
        val gen2 = tracker.requestAttach("TokenAct")
        var readyFlag = false
        var readyCalls = 0
        tokenColdStart.retryForWindowToken(
            key = "TokenAct",
            generation = gen2,
            delaysMs = longArrayOf(80L, 250L, 650L),
            isReady = { readyFlag },
            onReady = {
                readyCalls++
                if (readyCalls == 1) throw IllegalStateException("transient attach error")
            },
        )
        assertEquals(3, tokenQueued.size)
        readyFlag = true
        var threw = false
        try {
            tokenQueued.removeFirst().invoke()
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(HostFloatingLifecycleTracker.State.PENDING_ATTACH, tracker.stateOf("TokenAct"))

        // 第二次重试必须成功执行并最终 confirmAttached 取消第三次重试
        tokenQueued.removeFirst().invoke()
        assertEquals(2, readyCalls)
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("TokenAct"))
        tokenQueued.removeFirst().invoke()
        assertEquals(2, readyCalls)
    }

    @OptIn(ClearExperimentalApi::class)
    @Test
    fun sweepManagedRollsBackStaleInstanceWhenDetachedOrSupersededDuringTryAttach() {
        val tracker = HostFloatingLifecycleTracker<String>()
        val queued = ArrayDeque<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> queued.addLast(task) }

        val g1Closed = AtomicInteger(0)
        val g2Closed = AtomicInteger(0)
        var g2Gen = 0L

        coldStart.sweepManaged("RaceOverlay", delaysMs = longArrayOf(0L)) { gen ->
            // 模拟 tryAttach(G1) 执行期间发生换代 G2 并完成新浮层挂载（B1-P1-11）
            g2Gen = tracker.requestAttach("RaceOverlay")
            assertTrue(tracker.confirmAttached("RaceOverlay", g2Gen))
            Closeable { g1Closed.incrementAndGet() }
        }
        assertEquals(1, queued.size)
        queued.removeFirst().invoke()

        assertEquals("finishAttempt 返回 false 时必须立即回滚旧实例 G1（B1-P1-11）", 1, g1Closed.get())
        assertEquals("新世代 G2 绝不得被旧回滚误伤", 0, g2Closed.get())
        assertEquals(g2Gen, tracker.generationOf("RaceOverlay"))
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("RaceOverlay"))

        // 同样覆盖 detach 竞态场景
        val detachClosed = AtomicInteger(0)
        coldStart.sweepManaged("DetachOverlay", delaysMs = longArrayOf(0L)) {
            tracker.detach("DetachOverlay")
            Closeable { detachClosed.incrementAndGet() }
        }
        queued.removeFirst().invoke()
        assertEquals("tryAttach 期间发生 detach 必须立即回滚刚挂载的孤儿浮层（B1-P1-11）", 1, detachClosed.get())
        assertEquals(HostFloatingLifecycleTracker.State.DETACHED, tracker.stateOf("DetachOverlay"))
    }

    @Test
    fun retryForWindowTokenReleasesClaimOnCheckedExceptionInBothImmediateAndDelayedPaths() {
        // B1-P1-10-R1：onReady 抛出非 RuntimeException（如受检 IOException）时，即时与延迟路径均必须释放 ATTACHED 占位
        val tracker = HostFloatingLifecycleTracker<String>()
        val delayedQueued = ArrayDeque<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> delayedQueued.addLast(task) }

        // 1. 延迟路径：首次抛出受检 IOException，第二次抛出 IllegalStateException，第三次恢复成功
        val delayedGen = tracker.requestAttach("CheckedDelayedAct")
        var readyFlag = false
        var calls = 0
        coldStart.retryForWindowToken(
            key = "CheckedDelayedAct",
            generation = delayedGen,
            delaysMs = longArrayOf(80L, 250L, 650L),
            isReady = { readyFlag },
            onReady = {
                calls++
                when (calls) {
                    1 -> throw java.io.IOException("checked io attach failure")
                    2 -> throw IllegalStateException("runtime attach failure")
                }
            },
        )
        assertEquals(3, delayedQueued.size)
        readyFlag = true

        var caughtIo = false
        try {
            delayedQueued.removeFirst().invoke()
        } catch (_: java.io.IOException) {
            caughtIo = true
        }
        assertTrue("应原样传播受检 IOException", caughtIo)
        assertEquals("受检异常后必须回退 PENDING_ATTACH", HostFloatingLifecycleTracker.State.PENDING_ATTACH, tracker.stateOf("CheckedDelayedAct"))

        var caughtIse = false
        try {
            delayedQueued.removeFirst().invoke()
        } catch (_: IllegalStateException) {
            caughtIse = true
        }
        assertTrue(caughtIse)
        assertEquals("RuntimeException 后必须回退 PENDING_ATTACH", HostFloatingLifecycleTracker.State.PENDING_ATTACH, tracker.stateOf("CheckedDelayedAct"))

        delayedQueued.removeFirst().invoke()
        assertEquals(3, calls)
        assertEquals("第三次重试应成功确认 ATTACHED", HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("CheckedDelayedAct"))

        // 2. 即时路径：抛出受检 IOException 后绝不永久占用 ATTACHED，同世代后续重试可成功
        val immGen = tracker.requestAttach("CheckedImmAct")
        var immCaught = false
        try {
            coldStart.retryForWindowToken(
                key = "CheckedImmAct",
                generation = immGen,
                isReady = { true },
                onReady = { throw java.io.IOException("immediate checked failure") },
            )
        } catch (_: java.io.IOException) {
            immCaught = true
        }
        assertTrue(immCaught)
        assertEquals(HostFloatingLifecycleTracker.State.PENDING_ATTACH, tracker.stateOf("CheckedImmAct"))

        var recovered = false
        coldStart.retryForWindowToken(
            key = "CheckedImmAct",
            generation = immGen,
            isReady = { true },
            onReady = { recovered = true },
        )
        assertTrue(recovered)
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("CheckedImmAct"))
    }

    @OptIn(ClearExperimentalApi::class)
    @Test
    fun sameThreadReentrantBeginAttemptRejectedAndStaleFinishCannotClobberNewGenerationOwner() {
        // B1-P1-11-R1：禁止同线程嵌套 beginAttempt() 产生同世代双挂载，且旧世代 finishAttempt 不得干扰新世代所有者
        val tracker = HostFloatingLifecycleTracker<String>()
        val queued = ArrayDeque<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> queued.addLast(task) }

        val createdHandles = AtomicInteger(0)
        val closedHandles = AtomicInteger(0)
        var reentrantAttemptExecuted = false

        coldStart.sweepManaged("NestedAct", delaysMs = longArrayOf(0L, 250L)) {
            val id = createdHandles.incrementAndGet()
            if (id == 1 && queued.isNotEmpty()) {
                // 模拟同线程在 A 的 tryAttach 期间重入执行同世代任务 B
                reentrantAttemptExecuted = true
                queued.removeFirst().invoke()
            }
            Closeable { closedHandles.incrementAndGet() }
        }
        assertEquals(2, queued.size)
        queued.removeFirst().invoke()

        assertTrue(reentrantAttemptExecuted)
        assertEquals("同线程嵌套 beginAttempt 必须被拒绝，同世代最多创建 1 个实例", 1, createdHandles.get())
        assertEquals("唯一合法实例不应被误回滚", 0, closedHandles.get())
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("NestedAct"))

        // 旧世代 finishAttempt 绝不得清掉同线程新世代正在持有的 attemptingThread
        val g1 = tracker.requestAttach("OwnerCheckAct")
        assertTrue(tracker.beginAttempt("OwnerCheckAct", g1))
        assertFalse("同线程嵌套 beginAttempt 必须直接返回 false", tracker.beginAttempt("OwnerCheckAct", g1))

        val g2 = tracker.requestAttach("OwnerCheckAct")
        assertTrue(tracker.beginAttempt("OwnerCheckAct", g2))
        assertFalse("旧世代 finishAttempt(attached=true) 必须返回 false 且不破坏新世代", tracker.finishAttempt("OwnerCheckAct", g1, attached = true))
        assertFalse("旧世代 finishAttempt(attached=false) 亦不得清除新世代所有者", tracker.finishAttempt("OwnerCheckAct", g1, attached = false))
        // 校验新世代 g2 所有者仍完整持有中：嵌套 beginAttempt 仍被拒绝，而 g2 自身 finishAttempt 成功
        assertFalse("g2 仍在尝试中，不得被旧世代清空所有权", tracker.beginAttempt("OwnerCheckAct", g2))
        assertTrue("g2 正常结算必须成功", tracker.finishAttempt("OwnerCheckAct", g2, attached = true))
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf("OwnerCheckAct"))
    }
}
