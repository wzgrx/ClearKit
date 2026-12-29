package io.github.wzgrx.clearkit.view

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * CK28-02 `HostAsyncTaskRunner` 与 `HostTaskStateMachine` 纯 JVM 单测套件。
 */
@OptIn(ClearExperimentalApi::class)
class HostAsyncTaskRunnerTest {
    private val colors = clearViewColors(ViewAccent.Teal, dark = false)

    private class FakeOwner(override val token: ProgressToken = ProgressToken(1L)) : ProgressTokenOwner {
        val updates = ArrayList<Pair<String, Float>>()
        val closeCount = AtomicInteger(0)
        private val activeFlag = AtomicBoolean(true)

        override val isActive: Boolean get() = activeFlag.get()

        override fun update(label: String, fraction: Float): Boolean {
            if (!activeFlag.get()) return false
            synchronized(updates) { updates.add(label to fraction) }
            return true
        }

        override fun close() {
            activeFlag.set(false)
            closeCount.incrementAndGet()
        }
    }

    private class TestEnv(
        private val uiThread: Thread = Thread.currentThread(),
    ) : HostAsyncTaskRunner.Environment {
        var alive: Boolean = true
        val openedOwners = ArrayList<FakeOwner>()
        val unwatchCount = AtomicInteger(0)
        val callbackErrors = ArrayList<Throwable>()
        var destroyTrigger: (() -> Unit)? = null
        var onWatch: () -> Unit = {}
        var onOpen: () -> Unit = {}
        var onSchedule: () -> Boolean = { true }
        var rejectPosts = false
        var lastDelivery: HostCallbackScheduler.ClearableTask? = null

        private val deliveryQueue = ArrayDeque<Pair<Any, () -> Unit>>()
        private val cleanupQueue = ArrayDeque<() -> Unit>()
        private val timeoutQueue = ArrayDeque<Pair<Any, () -> Unit>>()
        private val qLock = Any()

        override fun isMainThread(): Boolean = Thread.currentThread() === uiThread

        override fun isActivityAlive(activity: Activity?): Boolean = alive && activity != null

        override fun openProgress(
            activity: Activity,
            colors: ClearViewColors,
            label: String,
            tone: HostToastTone,
        ): ProgressTokenOwner {
            val owner = FakeOwner(ProgressToken((openedOwners.size + 1).toLong()))
            openedOwners.add(owner)
            onOpen()
            return owner
        }

        override fun watchDestroy(activity: Activity, onDestroy: () -> Unit): () -> Unit {
            destroyTrigger = onDestroy
            onWatch()
            val once = AtomicBoolean(false)
            return {
                if (once.compareAndSet(false, true)) {
                    unwatchCount.incrementAndGet()
                    destroyTrigger = null
                }
            }
        }

        override fun postDelivery(token: Any, task: HostCallbackScheduler.ClearableTask): Boolean {
            lastDelivery = task
            if (rejectPosts) return false
            synchronized(qLock) { deliveryQueue.addLast(token to task::run) }
            return true
        }

        override fun cancelDelivery(token: Any) {
            synchronized(qLock) { deliveryQueue.removeAll { it.first === token } }
        }

        override fun postCleanup(action: () -> Unit): Boolean {
            if (rejectPosts) return false
            synchronized(qLock) { cleanupQueue.addLast(action) }
            return true
        }

        override fun scheduleTimeout(token: Any, timeoutMs: Long, action: () -> Unit): Boolean {
            if (!onSchedule()) return false
            synchronized(qLock) { timeoutQueue.addLast(token to action) }
            return true
        }

        override fun cancelTimeout(token: Any) {
            synchronized(qLock) { timeoutQueue.removeAll { it.first === token } }
        }

        override fun onCallbackError(error: Throwable) {
            synchronized(callbackErrors) { callbackErrors.add(error) }
        }

        fun drainMain() {
            while (true) {
                val next: (() -> Unit)? = synchronized(qLock) {
                    when {
                        cleanupQueue.isNotEmpty() -> cleanupQueue.removeFirst()
                        deliveryQueue.isNotEmpty() -> deliveryQueue.removeFirst().second
                        else -> null
                    }
                }
                if (next == null) break
                next.invoke()
            }
        }

        fun fireTimeouts() {
            val copy = synchronized(qLock) {
                val list = timeoutQueue.map { it.second }
                timeoutQueue.clear()
                list
            }
            copy.forEach { it.invoke() }
        }

        fun pendingMessageCount(): Int = synchronized(qLock) {
            deliveryQueue.size + cleanupQueue.size + timeoutQueue.size
        }
    }

    @Test
    fun stateMachineGrantsAtMostOneTerminalState() {
        val sm = HostTaskStateMachine()
        assertTrue(sm.markQueued())
        assertTrue(sm.markRunning())
        assertTrue(sm.markResultPending(HostCallbackScheduler.ClearableTask {}))
        assertTrue(sm.tryComplete(HostTaskStateMachine.State.SUCCESS))
        assertFalse(sm.tryComplete(HostTaskStateMachine.State.FAILURE))
        assertFalse(sm.tryComplete(HostTaskStateMachine.State.CANCELLED))
        assertFalse(sm.tryComplete(HostTaskStateMachine.State.DESTROYED))
        assertTrue(sm.isDone)
    }

    @Test
    fun destroyDuringStartupReleasesEvenResourcesReturnedAfterDestroy() {
        repeat(3) { stage ->
            val env = TestEnv()
            val destroy = { env.destroyTrigger!!.invoke() }
            when (stage) {
                0 -> env.onWatch = destroy
                1 -> env.onOpen = destroy
                else -> env.onSchedule = { destroy(); true }
            }
            var submitted = false
            val task = HostAsyncTaskRunner.submitInternal(
                Activity(), Executor { submitted = true }, colors, "启动", 500L,
                work = {}, onSuccess = { error("不应成功") }, onFailure = { error("不应失败") }, env = env,
            )
            assertTrue(task.isDone)
            assertFalse(submitted)
            assertNull(env.destroyTrigger)
            assertEquals(1, env.unwatchCount.get())
            assertEquals(if (stage == 0) 0 else 1, env.openedOwners.size)
            env.openedOwners.forEach { assertEquals(1, it.closeCount.get()) }
            assertEquals(0, env.pendingMessageCount())
            assertTrue(env.callbackErrors.isEmpty())
        }
    }

    @Test
    fun startupFailureRollsBackWatcherAndProgressOnce() {
        for (throws in listOf(false, true)) {
            val env = TestEnv()
            env.onSchedule = { if (throws) error("调度异常") else false }
            val failures = mutableListOf<Throwable>()
            val task = HostAsyncTaskRunner.submitInternal(
                Activity(), Executor { throw AssertionError("不应提交") }, colors, "启动", 500L,
                work = {}, onSuccess = {}, onFailure = { failures.add(it) }, env = env,
            )
            assertTrue(task.isDone)
            assertTrue(if (throws) failures.single() is IllegalStateException else failures.single() is RejectedExecutionException)
            assertEquals(1, env.unwatchCount.get())
            assertEquals(1, env.openedOwners.single().closeCount.get())
            assertEquals(0, env.pendingMessageCount())
        }
    }

    @Test
    fun rejectedDeliverySettlesSuccessAndFailureEvenIfCleanupPostFails() {
        for (fail in listOf(false, true)) {
            val env = TestEnv().apply { rejectPosts = true }
            var callbacks = 0
            val task = HostAsyncTaskRunner.submitInternal(
                Activity(), Executor { Thread(it).apply { start(); join() } }, colors, "拒绝", 500L,
                work = { if (fail) error("失败") else 42 },
                onSuccess = { callbacks++ }, onFailure = { callbacks++ }, env = env,
            )
            assertTrue(task.isDone)
            assertTrue(env.lastDelivery!!.isCancelled)
            assertEquals(0, callbacks)
            assertEquals(1, env.unwatchCount.get())
            assertEquals(1, env.openedOwners.single().closeCount.get())
            assertEquals(0, env.pendingMessageCount())
        }
    }

    @Test
    fun cancelledDeliveryReleasesPayloadEvenIfQueueRetainsMessage() {
        val env = TestEnv()
        lateinit var payload: WeakReference<ByteArray>
        val task = HostAsyncTaskRunner.submitInternal(
            Activity(), Executor { Thread(it).apply { start(); join() } }, colors, "取消", 500L,
            work = { ByteArray(1024 * 1024).also { payload = WeakReference(it) } },
            onSuccess = {}, onFailure = {}, env = env,
        )
        val retained = env.lastDelivery!!
        assertNotNull(payload.get())
        assertTrue(task.cancel(false))
        repeat(4) { if (payload.get() != null) System.gc() }
        assertNull(payload.get())
        assertTrue(retained.isCancelled)
    }

    @Test
    fun resetPreservesIdentitiesAndFailedFlushOnlyRollsBackItsOwnPost() {
        val coordinator = HostProgressCoordinator<String>()
        fun reserve() = coordinator.reserve("窗口", "任务", 0f, colors, HostToastTone.INFO, null, false)
        val old = reserve()
        val holder = coordinator.nextHolderIdentity()
        coordinator.reset()
        val fresh = reserve()
        assertTrue(fresh.token.id > old.token.id && fresh.generation > old.generation)
        assertTrue(coordinator.nextHolderIdentity() > holder)
        assertFalse(coordinator.closeByToken(old.token).first)
        fun update() = coordinator.update(fresh.token, "更新", 0.5f).third
        assertFalse(coordinator.postFlush("窗口") { false })
        assertTrue(update())
        val failed = runCatching { coordinator.postFlush("窗口") { error("拒绝") } }
        assertTrue(failed.exceptionOrNull() is IllegalStateException)
        assertTrue(update())
        assertFalse(coordinator.postFlush("窗口") {
            assertTrue(coordinator.beginFlush("窗口") is HostProgressCoordinator.FlushPlan.Apply)
            assertTrue(update())
            false
        })
        assertFalse(update())
    }

    @Test
    fun submit_success() {
        val env = TestEnv()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val doneLatch = CountDownLatch(1)
            val successVal = AtomicReference<String?>()
            val failures = AtomicInteger(0)
            var capturedScope: HostTaskScope? = null
            val task = HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "执行中",
                timeoutMs = 5_000L,
                work = { scope ->
                    capturedScope = scope
                    assertTrue(scope.reportProgress("50%", 0.5f))
                    doneLatch.countDown()
                    "OK-VALUE"
                },
                onSuccess = { successVal.set(it) },
                onFailure = { failures.incrementAndGet() },
                env = env,
            )
            assertTrue(doneLatch.await(3, TimeUnit.SECONDS))
            Thread.sleep(40)
            env.drainMain()
            assertTrue(task.isDone)
            assertFalse(task.isCancelled)
            assertEquals("OK-VALUE", successVal.get())
            assertEquals(0, failures.get())
            assertEquals(1, env.openedOwners.single().closeCount.get())
            assertEquals(1, env.unwatchCount.get())
            assertFalse("终态后 reportProgress 必须返回 false", capturedScope!!.reportProgress("late", 1f))
            assertEquals(0, env.pendingMessageCount())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun submit_businessException() {
        val env = TestEnv()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val failRef = AtomicReference<Throwable?>()
            val successCount = AtomicInteger(0)
            val ran = CountDownLatch(1)
            val task = HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "处理中",
                timeoutMs = 5_000L,
                work = {
                    ran.countDown()
                    throw IllegalArgumentException("bad input")
                },
                onSuccess = { successCount.incrementAndGet() },
                onFailure = { failRef.set(it) },
                env = env,
            )
            assertTrue(ran.await(3, TimeUnit.SECONDS))
            Thread.sleep(40)
            env.drainMain()
            assertTrue(task.isDone)
            assertEquals(0, successCount.get())
            assertTrue(failRef.get() is IllegalArgumentException)
            assertEquals(1, env.openedOwners.single().closeCount.get())
            assertEquals(0, env.pendingMessageCount())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun submit_rejectedExecution() {
        val env = TestEnv()
        val failRef = AtomicReference<Throwable?>()
        val rejecting = Executor { throw RejectedExecutionException("queue full") }
        val task = HostAsyncTaskRunner.submitInternal(
            activity = Activity(),
            executor = rejecting,
            colors = colors,
            label = "提交中",
            timeoutMs = 5_000L,
            work = { "never" },
            onSuccess = { throw AssertionError("不应成功") },
            onFailure = { failRef.set(it) },
            env = env,
        )
        env.drainMain()
        assertTrue(task.isDone)
        assertTrue(failRef.get() is RejectedExecutionException)
        assertEquals(1, env.openedOwners.single().closeCount.get())
        assertEquals(1, env.unwatchCount.get())
        assertEquals(0, env.pendingMessageCount())
    }

    @Test
    fun submit_cancelBeforeStart() {
        val env = TestEnv()
        val queued = ArrayDeque<Runnable>()
        val manualExecutor = Executor { queued.addLast(it) }
        val workRan = AtomicInteger(0)
        val callbacks = AtomicInteger(0)
        val task = HostAsyncTaskRunner.submitInternal(
            activity = Activity(),
            executor = manualExecutor,
            colors = colors,
            label = "排队中",
            timeoutMs = 5_000L,
            work = { workRan.incrementAndGet(); "v" },
            onSuccess = { callbacks.incrementAndGet() },
            onFailure = { callbacks.incrementAndGet() },
            env = env,
        )
        assertTrue(task.cancel(true))
        assertFalse("重复取消应返回 false", task.cancel(true))
        // 即使队列随后被拉起执行，work 也绝不执行
        while (queued.isNotEmpty()) queued.removeFirst().run()
        env.drainMain()
        assertTrue(task.isDone)
        assertTrue(task.isCancelled)
        assertEquals(0, workRan.get())
        assertEquals(0, callbacks.get())
        assertEquals(1, env.openedOwners.single().closeCount.get())
        assertEquals(0, env.pendingMessageCount())
    }

    @Test
    fun submit_cancelWhileRunning() {
        val env = TestEnv()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val started = CountDownLatch(1)
            val finished = CountDownLatch(1)
            val interruptedSeen = AtomicBoolean(false)
            val callbacks = AtomicInteger(0)
            val task = HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "运行中",
                timeoutMs = 5_000L,
                work = { scope ->
                    started.countDown()
                    try {
                        Thread.sleep(5_000L)
                    } catch (e: InterruptedException) {
                        interruptedSeen.set(true)
                        throw e
                    } finally {
                        assertFalse(scope.reportProgress("late", 0.9f))
                        finished.countDown()
                    }
                },
                onSuccess = { callbacks.incrementAndGet() },
                onFailure = { callbacks.incrementAndGet() },
                env = env,
            )
            assertTrue(started.await(3, TimeUnit.SECONDS))
            assertTrue(task.cancel(true))
            assertTrue(finished.await(3, TimeUnit.SECONDS))
            env.drainMain()
            assertTrue(interruptedSeen.get())
            assertEquals(0, callbacks.get())
            assertEquals(1, env.openedOwners.single().closeCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun submit_cancelAfterResultBeforeDelivery() {
        val env = TestEnv()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val done = CountDownLatch(1)
            val callbacks = AtomicInteger(0)
            val task = HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "计算中",
                timeoutMs = 5_000L,
                work = { "result".also { done.countDown() } },
                onSuccess = { callbacks.incrementAndGet() },
                onFailure = { callbacks.incrementAndGet() },
                env = env,
            )
            assertTrue(done.await(3, TimeUnit.SECONDS))
            Thread.sleep(40)
            // 结果尚未在主线程投递前显式取消
            assertTrue(task.cancel(true))
            env.drainMain()
            assertTrue(task.isCancelled)
            assertEquals(0, callbacks.get())
            assertEquals(1, env.openedOwners.single().closeCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun submit_destroyBeforeStart_duringWork_andBeforeDelivery() {
        // 1. destroyBeforeStart
        run {
            val env = TestEnv()
            val queued = ArrayDeque<Runnable>()
            val workRan = AtomicInteger(0)
            val callbacks = AtomicInteger(0)
            val task = HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = Executor { queued.addLast(it) },
                colors = colors,
                label = "d1",
                timeoutMs = 5_000L,
                work = { workRan.incrementAndGet() },
                onSuccess = { callbacks.incrementAndGet() },
                onFailure = { callbacks.incrementAndGet() },
                env = env,
            )
            env.alive = false
            env.destroyTrigger?.invoke()
            while (queued.isNotEmpty()) queued.removeFirst().run()
            env.drainMain()
            assertTrue(task.isDone)
            assertEquals(0, workRan.get())
            assertEquals(0, callbacks.get())
            assertEquals(1, env.openedOwners.single().closeCount.get())
        }

        // 2. destroyDuringWork & destroyBeforeDelivery
        val pool = Executors.newSingleThreadExecutor()
        try {
            val env = TestEnv()
            val done = CountDownLatch(1)
            val callbacks = AtomicInteger(0)
            val task = HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "d2",
                timeoutMs = 5_000L,
                work = { "ok".also { done.countDown() } },
                onSuccess = { callbacks.incrementAndGet() },
                onFailure = { callbacks.incrementAndGet() },
                env = env,
            )
            assertTrue(done.await(3, TimeUnit.SECONDS))
            Thread.sleep(40)
            env.alive = false
            env.destroyTrigger?.invoke()
            env.drainMain()
            assertTrue(task.isDone)
            assertEquals(0, callbacks.get())
            assertEquals(1, env.openedOwners.single().closeCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun submit_interruptedRestoresFlagAndCancelsWithoutCallback() {
        val env = TestEnv()
        val flagRestored = AtomicBoolean(false)
        val finished = CountDownLatch(1)
        val callbacks = AtomicInteger(0)
        val threadExecutor = Executor { r ->
            Thread {
                try {
                    r.run()
                    flagRestored.set(Thread.currentThread().isInterrupted)
                } finally {
                    Thread.interrupted() // 清理测试线程中断位
                    finished.countDown()
                }
            }.start()
        }
        val task = HostAsyncTaskRunner.submitInternal(
            activity = Activity(),
            executor = threadExecutor,
            colors = colors,
            label = "中断测试",
            timeoutMs = 5_000L,
            work = { throw InterruptedException("worker interrupted") },
            onSuccess = { callbacks.incrementAndGet() },
            onFailure = { callbacks.incrementAndGet() },
            env = env,
        )
        assertTrue(finished.await(3, TimeUnit.SECONDS))
        env.drainMain()
        assertTrue("InterruptedException 后必须恢复工作线程中断标志", flagRestored.get())
        assertTrue(task.isCancelled)
        assertEquals(0, callbacks.get())
        assertEquals(1, env.openedOwners.single().closeCount.get())
    }

    @Test
    fun submit_timeoutWhileQueuedAndSilentlyDiscardedExecutor() {
        val env = TestEnv()
        val failRef = AtomicReference<Throwable?>()
        val discardingExecutor = Executor { /* 静默丢弃任务，永不执行 */ }
        val task = HostAsyncTaskRunner.submitInternal(
            activity = Activity(),
            executor = discardingExecutor,
            colors = colors,
            label = "静默丢弃",
            timeoutMs = 500L,
            work = { "never" },
            onSuccess = { throw AssertionError("不应成功") },
            onFailure = { failRef.set(it) },
            env = env,
        )
        env.fireTimeouts()
        env.drainMain()
        assertTrue(task.isDone)
        assertTrue(failRef.get() is TimeoutException)
        assertEquals(1, env.openedOwners.single().closeCount.get())
        assertEquals(0, env.pendingMessageCount())
    }

    @Test
    fun submit_directExecutorRejectsRunningWorkOnUiThread() {
        val env = TestEnv()
        val workRan = AtomicInteger(0)
        val failRef = AtomicReference<Throwable?>()
        val directExecutor = Executor { it.run() }
        val task = HostAsyncTaskRunner.submitInternal(
            activity = Activity(),
            executor = directExecutor,
            colors = colors,
            label = "直接执行器",
            timeoutMs = 5_000L,
            work = { workRan.incrementAndGet(); "bad" },
            onSuccess = { throw AssertionError("主线程直接执行器不得成功") },
            onFailure = { failRef.set(it) },
            env = env,
        )
        env.drainMain()
        assertTrue(task.isDone)
        assertEquals("禁止在主线程执行 work", 0, workRan.get())
        assertTrue(failRef.get() is IllegalStateException)
        assertEquals(1, env.openedOwners.single().closeCount.get())
    }

    @Test
    fun submit_successAndFailureCallbacksThrowingAreIsolatedWithoutDoubleCallback() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            // 1. onSuccess 抛异常：不二次调用 onFailure
            val env1 = TestEnv()
            val failCount1 = AtomicInteger(0)
            val done1 = CountDownLatch(1)
            HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "s1",
                timeoutMs = 5_000L,
                work = { "v".also { done1.countDown() } },
                onSuccess = { throw RuntimeException("ui boom") },
                onFailure = { failCount1.incrementAndGet() },
                env = env1,
            )
            assertTrue(done1.await(3, TimeUnit.SECONDS))
            Thread.sleep(40)
            env1.drainMain()
            assertEquals(0, failCount1.get())
            assertEquals(1, env1.callbackErrors.size)
            assertEquals(1, env1.openedOwners.single().closeCount.get())

            // 2. onFailure 抛异常：隔离且不崩溃
            val env2 = TestEnv()
            val done2 = CountDownLatch(1)
            HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "s2",
                timeoutMs = 5_000L,
                work = { done2.countDown(); throw IllegalStateException("work boom") },
                onSuccess = {},
                onFailure = { throw RuntimeException("failure callback boom") },
                env = env2,
            )
            assertTrue(done2.await(3, TimeUnit.SECONDS))
            Thread.sleep(40)
            env2.drainMain()
            assertEquals(1, env2.callbackErrors.size)
            assertEquals(1, env2.openedOwners.single().closeCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun submit_concurrentCancelAndCompleteAlwaysProducesAtMostOneCallbackAndOneClose() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            repeat(50) {
                val env = TestEnv()
                val totalCallbacks = AtomicInteger(0)
                val gate = CountDownLatch(1)
                val task = HostAsyncTaskRunner.submitInternal(
                    activity = Activity(),
                    executor = pool,
                    colors = colors,
                    label = "race-$it",
                    timeoutMs = 5_000L,
                    work = {
                        gate.await(1, TimeUnit.SECONDS)
                        "ok"
                    },
                    onSuccess = { totalCallbacks.incrementAndGet() },
                    onFailure = { totalCallbacks.incrementAndGet() },
                    env = env,
                )
                gate.countDown()
                task.cancel(true)
                Thread.sleep(10)
                env.drainMain()
                assertTrue(task.isDone)
                assertTrue("业务回调合计不得超过 1 次", totalCallbacks.get() <= 1)
                assertEquals("owner 必须且仅关闭 1 次", 1, env.openedOwners.single().closeCount.get())
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun submit_silentDropExecutorAndDiscardedHandleStillTriggersTimeoutAndCleanup() {
        val env = TestEnv()
        val failRef = AtomicReference<Throwable?>()
        val failCount = AtomicInteger(0)
        val silentDropExecutor = Executor { /* 静默丢弃任务，不保留任何引用 */ }

        // 调用方刻意不保存返回句柄，验证有界超时调度强锚定控制器（B1-P1-05）
        fun submitWithoutRetainingHandle() {
            HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = silentDropExecutor,
                colors = colors,
                label = "静默丢弃",
                timeoutMs = 500L,
                work = { "never runs" },
                onSuccess = { throw AssertionError("不应成功") },
                onFailure = {
                    failRef.set(it)
                    failCount.incrementAndGet()
                },
                env = env,
            )
        }

        val activity = Activity()
        // 使用存活的 activity 引用（仅不持有 task 句柄）
        HostAsyncTaskRunner.submitInternal(
            activity = activity,
            executor = silentDropExecutor,
            colors = colors,
            label = "静默丢弃",
            timeoutMs = 500L,
            work = { "never runs" },
            onSuccess = { throw AssertionError("不应成功") },
            onFailure = {
                failRef.set(it)
                failCount.incrementAndGet()
            },
            env = env,
        )
        // 触发多轮 GC，若超时调度仅弱引用控制器则会被提前回收
        repeat(4) {
            System.gc()
            System.runFinalization()
        }
        env.fireTimeouts()
        env.drainMain()

        assertEquals("超时失败回调必须准确执行 1 次（B1-P1-05）", 1, failCount.get())
        assertTrue(failRef.get() is TimeoutException)
        assertEquals("ProgressTokenOwner 必须被配对关闭 1 次", 1, env.openedOwners.single().closeCount.get())
        assertEquals("Activity 销毁监听必须配对注销 1 次", 1, env.unwatchCount.get())
        assertEquals(0, env.pendingMessageCount())
    }

    private class TestVirtualMachineError(msg: String) : VirtualMachineError(msg)

    @Test
    fun submit_virtualMachineErrorPropagatesOutOfFutureTaskAndLeavesTerminalState() {
        val env = TestEnv()
        val capturedRunnable = AtomicReference<Runnable?>()
        val manualExecutor = Executor { capturedRunnable.set(it) }
        val callbacks = AtomicInteger(0)
        val task = HostAsyncTaskRunner.submitInternal(
            activity = Activity(),
            executor = manualExecutor,
            colors = colors,
            label = "vme",
            timeoutMs = 5_000L,
            work = { throw TestVirtualMachineError("simulated fatal vme") },
            onSuccess = { callbacks.incrementAndGet() },
            onFailure = { callbacks.incrementAndGet() },
            env = env,
        )

        val workerThrowable = AtomicReference<Throwable?>()
        val done = CountDownLatch(1)
        val worker = Thread {
            try {
                capturedRunnable.get()!!.run()
            } catch (t: Throwable) {
                workerThrowable.set(t)
            } finally {
                done.countDown()
            }
        }
        worker.start()
        assertTrue(done.await(3, TimeUnit.SECONDS))
        env.drainMain()

        assertTrue("VirtualMachineError 必须传播出 FutureTask 而非被吞噬（B1-P1-06）", workerThrowable.get() is TestVirtualMachineError)
        assertTrue("致命异常后任务必须进入终态而非卡死在 RUNNING（B1-P1-06）", task.isDone)
        assertEquals("致命异常不走业务回调", 0, callbacks.get())
        assertEquals("进度所有权必须最小清理 1 次", 1, env.openedOwners.single().closeCount.get())
        assertEquals("销毁监听必须最小清理 1 次", 1, env.unwatchCount.get())
        assertEquals("超时与投递队列必须清空", 0, env.pendingMessageCount())
    }

    @Test
    fun submit_nonFatalAssertionErrorReachesFailureTerminalInsteadOfHanging() {
        val env = TestEnv()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val failRef = AtomicReference<Throwable?>()
            val ran = CountDownLatch(1)
            val task = HostAsyncTaskRunner.submitInternal(
                activity = Activity(),
                executor = pool,
                colors = colors,
                label = "assertion",
                timeoutMs = 5_000L,
                work = {
                    ran.countDown()
                    throw AssertionError("invariant failed")
                },
                onSuccess = { throw AssertionError("不应成功") },
                onFailure = { failRef.set(it) },
                env = env,
            )
            assertTrue(ran.await(3, TimeUnit.SECONDS))
            Thread.sleep(40)
            env.drainMain()
            assertTrue("非致命 Error 必须明确推进至终态（B1-P1-06）", task.isDone)
            assertTrue("onFailure 应收到原始 AssertionError 而非超时", failRef.get() is AssertionError)
            assertEquals(1, env.openedOwners.single().closeCount.get())
            assertEquals(1, env.unwatchCount.get())
            assertEquals(0, env.pendingMessageCount())
        } finally {
            pool.shutdownNow()
        }
    }
}
