package io.github.wzgrx.clearkit.view

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 宿主纯 View 模块共享主线程消息调度工具（v2.8.0，CK28-05，零 Compose/AndroidX 依赖）：
 * - 全进程复用单个主线程 [Handler]，消除高频延迟调度重复分配；
 * - 统一提供饱和时间戳计算 [safeUptime]，彻底杜绝 `uptimeMillis() + Long.MAX_VALUE` 负溢出；
 * - 为每个任务/世代签发可清空句柄 [ScheduledHandle]，取消后不仅移除主线程队列消息，
 *   还立即置空业务闭包引用，防止自定义不可取消调度器强持有失效 Activity/View。
 */
internal object HostCallbackScheduler {
    private val mainHandler: Handler by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Handler(Looper.getMainLooper())
    }

    /** 饱和加法计算目标 uptime：负延迟按立即执行处理，正溢出饱和至 [Long.MAX_VALUE]。 */
    fun safeUptime(nowMs: Long, delayMs: Long): Long {
        if (delayMs <= 0L) return nowMs
        return if (nowMs > Long.MAX_VALUE - delayMs) Long.MAX_VALUE else nowMs + delayMs
    }

    /** 判断当前线程是否为主线程（纯 JVM 单测下 `Looper.getMainLooper()` 返回 `null` 时返回 `false`）。 */
    fun isMainThread(): Boolean {
        val main = Looper.getMainLooper() ?: return false
        return Looper.myLooper() === main
    }

    /** 投递至主线程执行（若当前已在主线程则直接执行）。 */
    fun runOnMain(action: () -> Unit) {
        if (isMainThread()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    /** 始终排队至主线程消息队列（用于独立清理通道，避免与结果投递 token 互相误删）。 */
    fun postOnMain(token: Any? = null, delayMs: Long = 0L, action: () -> Unit): Boolean {
        return postClearable(token, delayMs, ClearableTask(action))
    }

    /** 撤销主线程队列中关联指定 [token] 的全部待执行消息。 */
    fun cancelToken(token: Any) {
        mainHandler.removeCallbacksAndMessages(token)
    }

    /** 可幂等取消且立即释放业务闭包引用的延迟任务包装。 */
    class ClearableTask(
        action: () -> Unit,
    ) : Runnable {
        @Volatile
        private var callback: (() -> Unit)? = action
        private val cancelled = AtomicBoolean(false)

        val isCancelled: Boolean get() = cancelled.get()

        fun clear() {
            cancelled.set(true)
            callback = null
        }

        override fun run() {
            if (cancelled.get()) {
                callback = null
                return
            }
            val fn = callback ?: return
            if (cancelled.get()) {
                callback = null
                return
            }
            callback = null
            fn()
        }
    }

    /** 供冷启扫表/重试使用的弱键任务容器：世代失效后立即释放 key 与业务闭包引用。 */
    class WeakKeyTask<K : Any>(
        key: K,
        action: (K) -> Unit,
    ) : Runnable {
        private val keyRef = WeakReference(key)

        @Volatile
        private var callback: ((K) -> Unit)? = action
        private val cancelled = AtomicBoolean(false)

        fun clear() {
            cancelled.set(true)
            callback = null
        }

        override fun run() {
            if (cancelled.get()) {
                callback = null
                return
            }
            val fn = callback ?: return
            val target = keyRef.get()
            callback = null
            if (target == null || cancelled.get()) return
            fn(target)
        }
    }

    fun postClearable(token: Any?, delayMs: Long, task: Runnable): Boolean {
        val uptime = safeUptime(SystemClock.uptimeMillis(), delayMs)
        val accepted = when {
            token != null -> mainHandler.postAtTime(task, token, uptime)
            delayMs > 0L -> mainHandler.postAtTime(task, uptime)
            else -> mainHandler.post(task)
        }
        if (!accepted) {
            when (task) {
                is ClearableTask -> task.clear()
                is WeakKeyTask<*> -> task.clear()
            }
        }
        return accepted
    }
}
