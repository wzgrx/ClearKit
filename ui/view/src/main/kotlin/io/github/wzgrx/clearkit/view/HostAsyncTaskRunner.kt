package io.github.wzgrx.clearkit.view

import android.app.Activity
import java.lang.ref.WeakReference
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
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
        fun postDelivery(token: Any, action: () -> Unit)
        fun cancelDelivery(token: Any)
        fun postCleanup(action: () -> Unit)
        fun scheduleTimeout(token: Any, timeoutMs: Long, action: () -> Unit)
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

        override fun postDelivery(token: Any, action: () -> Unit) {
            HostCallbackScheduler.postOnMain(token = token, delayMs = 0L, action = action)
        }

        override fun cancelDelivery(token: Any) {
            HostCallbackScheduler.cancelToken(token)
        }

        override fun postCleanup(action: () -> Unit) {
            if (HostCallbackScheduler.isMainThread()) {
                action()
            } else {
                HostCallbackScheduler.postOnMain(token = null, delayMs = 0L, action = action)
            }
        }

        override fun scheduleTimeout(token: Any, timeoutMs: Long, action: () -> Unit) {
            HostCallbackScheduler.postOnMain(token = token, delayMs = timeoutMs, action = action)
        }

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
        private val resourcesReleased = AtomicBoolean(false)

        private val workRef = AtomicReference<((HostTaskScope) -> T)?>(work)
        private val successRef = AtomicReference<((T) -> Unit)?>(onSuccess)
        private val failureRef = AtomicReference<((Throwable) -> Unit)?>(onFailure)
        private val progressRef = AtomicReference<ProgressTokenOwner?>(null)
        private val unwatchRef = AtomicReference<(() -> Unit)?>(null)
        private val futureRef = AtomicReference<FutureTask<T>?>(null)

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

            val selfRef = WeakReference(this)
            val unwatch = env.watchDestroy(activity) {
                selfRef.get()?.terminateDestroyed()
            }
            unwatchRef.set(unwatch)

            val owner = env.openProgress(activity, colors, label, tone)
            progressRef.set(owner)

            val task = object : FutureTask<T>(Callable { executeWork() }) {
                override fun setException(t: Throwable) {
                    super.setException(t)
                    if (t is VirtualMachineError || t is ThreadDeath) {
                        terminateFatalError()
                        throw t
                    }
                    // 兜底保障任何意外未入终态的异常均不会把状态机永久卡死在 QUEUED/RUNNING（B1-P1-06）
                    if (!stateMachine.isDone && stateMachine.state != HostTaskStateMachine.State.RESULT_PENDING) {
                        if (stateMachine.markResultPending()) {
                            dispatchFailureResult(t)
                        } else {
                            releaseResourcesOnCleanupChannel()
                        }
                    }
                }

                override fun done() {
                    if (isCancelled) {
                        terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                    }
                }
            }
            futureRef.set(task)

            // B1-P1-05：由有界超时调度强锚定控制器（控制器本身仍弱持有 Activity），
            // 确保即使外部 Executor 静默丢弃任务且调用方未保存句柄，超时回调与进度清理仍 100% 必达；
            // 任意终态释放路径均取消 timeoutToken 立即解除锚定。
            env.scheduleTimeout(timeoutToken, timeoutMs) {
                terminateTimeout(timeoutMs)
            }

            try {
                executor.execute(task)
            } catch (e: VirtualMachineError) {
                terminateFatalError()
                throw e
            } catch (e: ThreadDeath) {
                terminateFatalError()
                throw e
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
            } catch (e: Exception) {
                terminateRejected(e)
            } catch (e: Error) {
                terminateRejected(e)
            }
        }

        private fun executeWork(): T {
            // 禁止在主线程执行后台任务（拦截直接执行器或 CallerRunsPolicy）
            if (env.isMainThread()) {
                val err = IllegalStateException("HostAsyncTaskRunner 禁止在主线程执行后台任务（请勿使用直接执行器或 CallerRunsPolicy）")
                dispatchFailureResult(err)
                throw err
            }
            if (!stateMachine.markRunning()) {
                releaseResourcesOnCleanupChannel()
                throw CancellationException("任务在启动前已终止")
            }
            val fn = workRef.getAndSet(null)
            if (fn == null || stateMachine.isDone) {
                releaseResourcesOnCleanupChannel()
                throw CancellationException("任务已终止")
            }
            return try {
                val result = fn(scope)
                if (Thread.currentThread().isInterrupted) {
                    terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                    throw CancellationException("任务执行期间线程被中断")
                }
                if (stateMachine.markResultPending()) {
                    dispatchSuccessResult(result)
                } else {
                    releaseResourcesOnCleanupChannel()
                }
                result
            } catch (e: VirtualMachineError) {
                terminateFatalError()
                throw e
            } catch (e: ThreadDeath) {
                terminateFatalError()
                throw e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                throw CancellationException("任务被中断").apply { initCause(e) }
            } catch (e: CancellationException) {
                terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterrupt = false)
                throw e
            } catch (e: Exception) {
                if (stateMachine.markResultPending()) {
                    dispatchFailureResult(e)
                } else {
                    releaseResourcesOnCleanupChannel()
                }
                throw e
            } catch (e: Error) {
                // 非致命 Error（如 AssertionError / LinkageError）明确推进状态机进入失败投递，绝不悬挂或误归类为超时（B1-P1-06）
                if (stateMachine.markResultPending()) {
                    dispatchFailureResult(e)
                } else {
                    releaseResourcesOnCleanupChannel()
                }
                throw e
            }
        }

        private fun dispatchSuccessResult(value: T) {
            env.postDelivery(deliveryToken) {
                val act = activityRef.get()
                if (!env.isActivityAlive(act)) {
                    terminateDestroyed()
                    return@postDelivery
                }
                if (!stateMachine.tryComplete(HostTaskStateMachine.State.SUCCESS)) {
                    releaseResourcesOnCleanupChannel()
                    return@postDelivery
                }
                val callback = clearCallbacksAndTakeSuccess()
                releaseResourcesDirect()
                if (callback != null) {
                    try {
                        callback(value)
                    } catch (e: VirtualMachineError) {
                        throw e
                    } catch (e: ThreadDeath) {
                        throw e
                    } catch (e: Exception) {
                        env.onCallbackError(e)
                    }
                }
            }
        }

        private fun dispatchFailureResult(error: Throwable) {
            env.postDelivery(deliveryToken) {
                val act = activityRef.get()
                if (!env.isActivityAlive(act)) {
                    terminateDestroyed()
                    return@postDelivery
                }
                if (!stateMachine.tryComplete(HostTaskStateMachine.State.FAILURE)) {
                    releaseResourcesOnCleanupChannel()
                    return@postDelivery
                }
                val callback = clearCallbacksAndTakeFailure()
                releaseResourcesDirect()
                if (callback != null) {
                    try {
                        callback(error)
                    } catch (e: VirtualMachineError) {
                        throw e
                    } catch (e: ThreadDeath) {
                        throw e
                    } catch (e: Exception) {
                        env.onCallbackError(e)
                    }
                }
            }
        }

        private fun terminateRejected(error: Throwable) {
            if (!stateMachine.tryComplete(HostTaskStateMachine.State.REJECTED)) {
                releaseResourcesDirect()
                return
            }
            futureRef.getAndSet(null)?.cancel(false)
            val callback = clearCallbacksAndTakeFailure()
            releaseResourcesDirect()
            if (callback != null && env.isActivityAlive(activityRef.get())) {
                try {
                    callback(error)
                } catch (e: VirtualMachineError) {
                    throw e
                } catch (e: ThreadDeath) {
                    throw e
                } catch (e: Exception) {
                    env.onCallbackError(e)
                }
            }
        }

        private fun terminateTimeout(timeoutMs: Long) {
            if (!stateMachine.tryComplete(HostTaskStateMachine.State.TIMEOUT)) return
            futureRef.getAndSet(null)?.cancel(true)
            env.cancelDelivery(deliveryToken)
            val callback = clearCallbacksAndTakeFailure()
            releaseResourcesOnCleanupChannel()
            if (callback != null && env.isActivityAlive(activityRef.get())) {
                val err = TimeoutException("宿主异步任务超时（${timeoutMs}ms）")
                env.postCleanup {
                    if (!env.isActivityAlive(activityRef.get())) return@postCleanup
                    try {
                        callback(err)
                    } catch (e: VirtualMachineError) {
                        throw e
                    } catch (e: ThreadDeath) {
                        throw e
                    } catch (e: Exception) {
                        env.onCallbackError(e)
                    }
                }
            }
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
                releaseResourcesOnCleanupChannel()
            }
            return won
        }

        override fun cancel(mayInterruptIfRunning: Boolean): Boolean =
            terminateWithoutCallback(HostTaskStateMachine.State.CANCELLED, mayInterruptIfRunning)

        override fun close() {
            cancel(mayInterruptIfRunning = true)
        }

        private fun clearCallbacksAndTakeSuccess(): ((T) -> Unit)? {
            workRef.set(null)
            failureRef.set(null)
            return successRef.getAndSet(null)
        }

        private fun clearCallbacksAndTakeFailure(): ((Throwable) -> Unit)? {
            workRef.set(null)
            successRef.set(null)
            return failureRef.getAndSet(null)
        }

        private fun terminateFatalError() {
            stateMachine.tryComplete(HostTaskStateMachine.State.FAILURE)
            releaseResourcesMinimal()
        }

        private fun releaseResourcesOnCleanupChannel() {
            futureRef.set(null)
            if (!resourcesReleased.compareAndSet(false, true)) return
            val owner = progressRef.getAndSet(null)
            val unwatch = unwatchRef.getAndSet(null)
            env.cancelTimeout(timeoutToken)
            env.postCleanup {
                try {
                    owner?.close()
                } catch (_: Exception) {
                    // 清理隔离普通异常。
                }
                try {
                    unwatch?.invoke()
                } catch (_: Exception) {
                    // 清理隔离普通异常。
                }
            }
        }

        private fun releaseResourcesDirect() {
            futureRef.set(null)
            if (!resourcesReleased.compareAndSet(false, true)) return
            val owner = progressRef.getAndSet(null)
            val unwatch = unwatchRef.getAndSet(null)
            env.cancelTimeout(timeoutToken)
            try {
                owner?.close()
            } catch (_: Exception) {
                // 清理隔离普通异常。
            }
            try {
                unwatch?.invoke()
            } catch (_: Exception) {
                // 清理隔离普通异常。
            }
        }

        private fun releaseResourcesMinimal() {
            workRef.set(null)
            successRef.set(null)
            failureRef.set(null)
            futureRef.set(null)
            if (!resourcesReleased.compareAndSet(false, true)) return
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
