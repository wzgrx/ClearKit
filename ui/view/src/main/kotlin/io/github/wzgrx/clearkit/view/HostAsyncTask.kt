package io.github.wzgrx.clearkit.view

import java.io.Closeable

/**
 * 宿主非协程异步任务控制句柄（v2.8.0，CK28-02，零 Compose / 零 AndroidX 依赖）：
 * - [isDone] 在任务进入任意终态（成功、失败、拒绝、超时、取消、页面销毁）后变为 `true`；
 * - [isCancelled] 在任务被显式取消或因中断/取消异常终止后变为 `true`；
 * - [cancel] 与 [close] 均严格幂等且支持任意线程调用，可即时收起进度胶囊并阻止结果回调投递。
 */
@ClearExperimentalApi
interface HostAsyncTask : Closeable {
    val isDone: Boolean

    val isCancelled: Boolean

    fun cancel(
        mayInterruptIfRunning: Boolean,
    ): Boolean

    override fun close()
}
