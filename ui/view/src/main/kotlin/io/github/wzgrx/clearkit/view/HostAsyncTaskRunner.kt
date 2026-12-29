package io.github.wzgrx.clearkit.view

import android.app.Activity
import java.lang.ref.WeakReference
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

/**
 * 宿主进程统一非协程异步任务执行器（v2.8.0，CK28-02，零 Compose / 零 AndroidX 依赖）：
 * - 统一收口 [Executor] 提交、`RejectedExecutionException`、未启动取消、运行期中断、超时兜底、
 *   [ProgressTokenOwner] 进度所有权与 `Activity` 销毁自动回收；
 * - 清理通道与结果投递通道严格分离，取消投递绝不会误取消进度胶囊收起与监听注销；
 * - 内部仅弱持有 `Activity`，终态立即清空所有业务回调闭包引用；
 * - 后台执行入口显式拒绝在主线程运行阻塞任务（拦截直接执行器或 `CallerRunsPolicy`）。
 */
@ClearExperimentalApi
object HostAsyncTaskRunner {
    /** 供测试注入的可替换运行环境（生产默认走主线程 Handler、`HostToast.openProgress` 与 `HostActivityDestroyWatcher`）。 */
    internal interface Environment {
        fun isMainThread(): Boolean
        fun isActivityAlive(activity: Activity?): Boolean
        fun openProgress(
            activity: Activity,
            colors: ClearViewColors,
            label: String,
            tone: HostToastTone,
        ): ProgressTokenOwner?

        fun watchDestroy(activity: Activity, onDestroy: () -> Unit): () -> Unit
        fun postDelivery(token: Any, task: HostCallbackScheduler.ClearableTask): Boolean
        fun cancelDelivery(token: Any)
        fun postCleanup(action: () -> Unit): Boolean
        fun scheduleTimeout(token: Any, timeoutMs: Long, action: () -> Unit): Boolean
        fun cancelTimeout(token: Any)
        fun onCallbackError(error: Throwable)
    }

    private object AndroidEnvironment : Environment {
        override fun isMainThread(): Boolean = HostCallbackScheduler.isMainThread()

        override fun isActivityAlive(activity: Activity?): Boolean =
            activity != null && !activity.isFinishing && !activity.isDestroyed

        override fun openProgress(
            activity: Activity,
            colors: ClearViewColors,
            label: String,
            tone: HostToastTone,
        ): ProgressTokenOwner? = HostToast.openProgress(
            activity = activity,
            colors = colors,
            label = label,
            fraction = 0f,
            tone = tone,
        )

        override fun watchDestroy(activity: Activity, onDestroy: () -> Unit): () -> Unit =
            HostActivityDestroyWatcher.watch(activity, onDestroy)

        override fun postDelivery(token: Any, task: HostCallbackScheduler.ClearableTask): Boolean =
            HostCallbackScheduler.postClearable(token, 0L, task)

        override fun cancelDelivery(token: Any) {
            HostCallbackScheduler.cancelToken(token)
        }

        override fun postCleanup(action: () -> Unit): Boolean =
            HostCallbackScheduler.postOnMain(action = action)

        override fun scheduleTimeout(token: Any, timeoutMs: Long, action: () -> Unit): Boolean =
            HostCallbackScheduler.postOnMain(token = token, delayMs = timeoutMs, action = action)

        override fun cancelTimeout(token: Any) {
            HostCallbackScheduler.cancelToken(token)
        }

        override fun onCallbackError(error: Throwable) {
            // 隔离结果回调自身的普通异常，避免二次触发 onFailure 或崩溃宿主主线程。
        }
    }

    /**
     * 在主线程提交带统一进度胶囊、超时兜底与 Activity 生命周期回收的后台任务：
     * - 必须在主线程调用；
     * - [timeoutMs] 必须为正数，同时覆盖排队等待与实际执行阶段；
     * - 业务 [work] 请勿强捕获 `Activity` 或页面 `View`（需长期跨越页面生命周期的工作应使用应用级管理）。
     */
    fun <T> submit(
        activity: Activity,
        executor: Executor,
        colors: ClearViewColors,
        label: String,
        timeoutMs: Long,
        work: (HostTaskScope) -> T,
        onSuccess: (T) -> Unit,
        onFailure: (Throwable) -> Unit,
        tone: HostToastTone = HostToastTone.INFO,
    ): HostAsyncTask = submitInternal(
        activity = activity,
        executor = executor,
        colors = colors,
        label = label,
        timeoutMs = timeoutMs,
        work = work,
        onSuccess = onSuccess,
        onFailure = onFailure,
        tone = tone,
        env = AndroidEnvironment,
    )

    internal fun <T> submitInternal(
        activity: Activity,
        executor: Executor,
        colors: ClearViewColors,
        label: String,
        timeoutMs: Long,
        work: (HostTaskScope) -> T,
        onSuccess: (T) -> Unit,
        onFailure: (Throwable) -> Unit,
        tone: HostToastTone = HostToastTone.INFO,
        env: Environment = AndroidEnvironment,
    ): HostAsyncTask {
        require(timeoutMs > 0L) { "timeoutMs 必须大于 0，实得 $timeoutMs" }
        check(env.isMainThread()) { "HostAsyncTaskRunner.submit() 必须在主线程调用" }

        if (!env.isActivityAlive(activity)) {
            return AlreadyDestroyedTask
        }

        val controller = TaskController(
            activity = activity,
            work = work,
            onSuccess = onSuccess,
            onFailure = onFailure,
            env = env,
        )
        controller.start(
            activity = activity,
            executor = executor,
            colors = colors,
            label = label,
            timeoutMs = timeoutMs,
            tone = tone,
        )
        return controller
    }

    private object AlreadyDestroyedTask : HostAsyncTask {
        override val isDone: Boolean = true
        override val isCancelled: Boolean = false
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
        override fun close() = Unit
    }

    private class TaskController<T>(
        activity: Activity,
        work: (HostTaskScope) -> T,
        onSuccess: (T) -> Unit,
        onFailure: (Throwable) -> Unit,
        private val env: Environment,
    ) : HostAsyncTask {
        private val stateMachine = HostTaskStateMachine()
        private val activityRef = WeakReference(activity)
        private val deliveryToken = Any()
        private val timeoutToken = Any()

        private val workRef = AtomicReference<((HostTaskScope) -> T)?>(work)
        private val successRef = AtomicReference<((T) -> Unit)?>(onSuccess)
        private val failureRef = AtomicReference<((Throwable) -> Unit)?>(onFailure)
        private val progressRef = AtomicReference<ProgressTokenOwner?>(null)
        private val unwatchRef = AtomicReference<(() -> Unit)?>(null)
        private val futureRef = AtomicReference<FutureTask<Unit>?>(null)

        private val scope = object : HostTaskScope {
            override val isCancelled: Boolean
                get() = stateMachine.isDone || stateMachine.isStopRequested || Thread.currentThread().isInterrupted

            override fun throwIfCancelled() {
                if (Thread.currentThread().isInterrupted) {
                    throw CancellationException("任务线程已被中断")
                }
                if (stateMachine.isDone || stateMachine.isStopRequested) {
                    throw CancellationException("任务已取消或页面已销毁")
                }
            }

            override fun reportProgress(label: String, fraction: Float): Boolean {
                if (stateMachine.isDone || stateMachine.isStopRequested) return false
                val owner = progressRef.get() ?: return false
                return owner.update(label, fraction)
            }
        }

        override val isDone: Boolean
            get() = stateMachine.isDone

        override val isCancelled: Boolean
            get() = stateMachine.isCancelledState

        fun start(
            activity: Activity,
            executor: Executor,
            colors: ClearViewColors,
            label: String,
            timeoutMs: Long,
            tone: HostToastTone,
        ) {
            stateMachine.markQueued()

            try {
                val selfRef = WeakReference(this)
                unwatchRef.set(env.watchDestroy(activity) { selfRef.get()?.terminateDestroyed() })
                // 注册或挂载期间可能同步触发销毁，终态清理此时还拿不到刚返回的资源。
                if (isDone) {
                    unwatchRef.getAndSet(null)?.invoke()
                    return
                }
                progressRef.set(env.openProgress(activity, colors, label, tone))
                if (isDone) {
                    progressRef.getAndSet(null)?.close()
                    return
                }

                val task = object : FutureTask<Unit>(Callable { executeWork() }) {
                    override fun setException(t: Throwable) {
                        super.setException(t)
                        if (t is VirtualMachineError || t is ThreadDeath) {
                            terminateFatalError()
                            throw t
                        }
                        terminateWithoutCallback(HostTaskStateMachine.State.FAILURE, mayInterrupt = false)
                    }

                    override fun done() {
                        if (isCancelled) {
                            terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                        }
                    }
                }
                futureRef.set(task)
                if (isDone) {
                    futureRef.getAndSet(null)?.cancel(false)
                    return
                }

                // 有界超时强持有控制器，即使执行器静默丢弃任务也能回收进度。
                val scheduled = env.scheduleTimeout(timeoutToken, timeoutMs) { terminateTimeout(timeoutMs) }
                if (isDone) {
                    env.cancelTimeout(timeoutToken)
                    return
                }
                if (!scheduled) throw RejectedExecutionException("主线程拒绝调度任务超时")
                executor.execute(task)
            } catch (e: Throwable) {
                when (e) {
                    is VirtualMachineError, is ThreadDeath -> {
                        terminateFatalError()
                        throw e
                    }
                    is InterruptedException -> {
                        Thread.currentThread().interrupt()
                        terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                    }
                    else -> terminateRejected(e)
                }
            }
        }

        private fun executeWork() {
            if (!stateMachine.markRunning()) return
            val fn = workRef.getAndSet(null) ?: return
            if (isDone) return
            val result = try {
                check(!env.isMainThread()) {
                    "HostAsyncTaskRunner 禁止在主线程执行后台任务（请勿使用直接执行器或 CallerRunsPolicy）"
                }
                Result.success(fn(scope))
            } catch (e: Throwable) {
                when (e) {
                    is VirtualMachineError, is ThreadDeath -> throw e
                    is InterruptedException, is CancellationException -> {
                        if (e is InterruptedException) Thread.currentThread().interrupt()
                        terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                        return
                    }
                    else -> Result.failure(e)
                }
            }
            if (Thread.currentThread().isInterrupted) {
                terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                return
            }

            val delivery = HostCallbackScheduler.ClearableTask { deliverResult(result) }
            if (!stateMachine.markResultPending(delivery)) return
            var accepted = false
            try {
                accepted = env.postDelivery(deliveryToken, delivery)
            } finally {
                if (!accepted) {
                    terminateWithoutCallback(HostTaskStateMachine.State.REJECTED, mayInterrupt = false)
                } else if (isDone) {
                    // 取消可能早于实际入队，此时消息的闭包已由状态机清空。
                    env.cancelDelivery(deliveryToken)
                }
            }
        }

        private fun deliverResult(result: Result<T>) {
            if (!env.isActivityAlive(activityRef.get())) {
                terminateDestroyed()
                return
            }
            val terminal = if (result.isSuccess) HostTaskStateMachine.State.SUCCESS else HostTaskStateMachine.State.FAILURE
            if (stateMachine.tryComplete(terminal)) finishWithResult(result)
        }

        private fun finishWithResult(result: Result<T>) {
            workRef.set(null)
            val success = successRef.getAndSet(null)
            val failure = failureRef.getAndSet(null)
            releaseResources()
            fun notifyResult() {
                if (!env.isActivityAlive(activityRef.get())) return
                try {
                    val error = result.exceptionOrNull()
                    if (error == null) success?.invoke(result.getOrThrow()) else failure?.invoke(error)
                } catch (e: Exception) {
                    env.onCallbackError(e)
                }
            }
            if (env.isMainThread()) {
                notifyResult()
            } else {
                val delivery = HostCallbackScheduler.ClearableTask(::notifyResult)
                if (!env.postDelivery(deliveryToken, delivery)) delivery.clear()
            }
        }

        private fun terminateRejected(error: Throwable) {
            if (!stateMachine.tryComplete(HostTaskStateMachine.State.REJECTED)) return
            futureRef.getAndSet(null)?.cancel(false)
            env.cancelDelivery(deliveryToken)
            finishWithResult(Result.failure(error))
        }

        private fun terminateTimeout(timeoutMs: Long) {
            if (!stateMachine.tryComplete(HostTaskStateMachine.State.TIMEOUT)) return
            futureRef.getAndSet(null)?.cancel(true)
            env.cancelDelivery(deliveryToken)
            finishWithResult(Result.failure(TimeoutException("宿主异步任务超时（${timeoutMs}ms）")))
        }

        private fun terminateDestroyed() {
            terminateWithoutCallback(HostTaskStateMachine.State.DESTROYED, mayInterrupt = true)
        }

        private fun terminateWithoutCallback(
            terminal: HostTaskStateMachine.State,
            mayInterrupt: Boolean,
        ): Boolean {
            val won = stateMachine.tryComplete(terminal)
            if (won) {
                workRef.set(null)
                successRef.set(null)
                failureRef.set(null)
                env.cancelDelivery(deliveryToken)
                futureRef.getAndSet(null)?.cancel(mayInterrupt)
                releaseResources()
            }
            return won
        }

        override fun cancel(mayInterruptIfRunning: Boolean): Boolean =
            terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterruptIfRunning)

        override fun close() {
            cancel(mayInterruptIfRunning = true)
        }

        private fun terminateFatalError() {
            if (stateMachine.tryComplete(HostTaskStateMachine.State.FAILURE)) releaseResourcesMinimal()
        }

        private fun releaseResources() {
            futureRef.set(null)
            env.cancelTimeout(timeoutToken)
            val owner = progressRef.getAndSet(null)
            val unwatch = unwatchRef.getAndSet(null)
            fun cleanup() {
                try {
                    owner?.close()
                } catch (_: Exception) {
                    // 进度关闭失败也要注销监听。
                }
                try {
                    unwatch?.invoke()
                } catch (_: Exception) {
                    // 清理隔离普通异常。
                }
            }
            if (env.isMainThread()) {
                cleanup()
            } else {
                var accepted = false
                try {
                    accepted = env.postCleanup(::cleanup)
                } finally {
                    if (!accepted) cleanup()
                }
            }
        }

        private fun releaseResourcesMinimal() {
            workRef.set(null)
            successRef.set(null)
            failureRef.set(null)
            futureRef.getAndSet(null)?.cancel(false)
            try {
                env.cancelDelivery(deliveryToken)
            } catch (_: Exception) {
                // 致命错误最小清理。
            }
            try {
                env.cancelTimeout(timeoutToken)
            } catch (_: Exception) {
                // 致命错误最小清理。
            }
            try {
                progressRef.getAndSet(null)?.close()
            } catch (_: Exception) {
                // 致命错误最小清理。
            }
            try {
                unwatchRef.getAndSet(null)?.invoke()
            } catch (_: Exception) {
                // 致命错误最小清理。
            }
        }
    }
}
