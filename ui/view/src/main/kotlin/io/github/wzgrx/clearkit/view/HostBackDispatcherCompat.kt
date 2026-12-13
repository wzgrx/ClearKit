package io.github.wzgrx.clearkit.view

import android.app.Activity
import android.os.Build
import android.os.SystemClock
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * 返回事件去重纯逻辑（100% JVM 可单测）：
 * 防止 Android 13–16 同时触发 `OnBackInvokedCallback` 与历史 `KEYCODE_BACK` 导致连续关闭两层浮层。
 */
class HostBackDedup(private val windowMs: Long = DEFAULT_WINDOW_MS) {
    private var lastHandledMs: Long = Long.MIN_VALUE

    /** 记录一次返回消费；若在去重窗口内重复到达则返回 true（调用方应忽略）。 */
    fun isRepeated(nowMs: Long): Boolean {
        val prev = lastHandledMs
        if (prev != Long.MIN_VALUE && nowMs - prev in 0L until windowMs) {
            return true
        }
        lastHandledMs = nowMs
        return false
    }

    fun reset() {
        lastHandledMs = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 140L
    }
}

/**
 * 宿主进程 Android 13–16 预测式返回兼容分发器（v2.5.0，零 AndroidX 依赖）：
 * - API 34+ 且提供 [onProgress] / [onCancel] 时注册 `OnBackAnimationCallback(PRIORITY_OVERLAY)`，支持跟手预测返回预览；
 * - API 33+ 注册 `OnBackInvokedCallback(PRIORITY_OVERLAY)`，修复启用 `enableOnBackInvokedCallback` 宿主直接退出 Activity 的问题；
 * - 内置 [HostBackDedup] 去重保护，解绑回调幂等安全。
 */
object HostBackDispatcherCompat {
    const val EDGE_LEFT = 0
    const val EDGE_RIGHT = 1

    /**
     * 向 [activity] 的 `OnBackInvokedDispatcher` 注册高优先级浮层返回回调，返回幂等解绑函数。
     * 低版本（API 28–32）返回空解绑函数，由宿主浮层的 `dispatchKeyEvent(KEYCODE_BACK)` 兜底。
     */
    @JvmOverloads
    fun register(
        activity: Activity,
        dedup: HostBackDedup? = null,
        onProgress: ((progress: Float, swipeEdge: Int) -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
        onBack: () -> Unit,
    ): () -> Unit {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return {}
        val dispatcher = try {
            activity.onBackInvokedDispatcher
        } catch (_: Exception) {
            null
        } ?: return {}

        fun invokeSafely() {
            if (dedup != null && dedup.isRepeated(SystemClock.uptimeMillis())) return
            onBack()
        }

        val callback: OnBackInvokedCallback =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && (onProgress != null || onCancel != null)) {
                object : OnBackAnimationCallback {
                    override fun onBackStarted(backEvent: BackEvent) {
                        onProgress?.invoke(backEvent.progress.coerceIn(0f, 1f), backEvent.swipeEdge)
                    }

                    override fun onBackProgressed(backEvent: BackEvent) {
                        onProgress?.invoke(backEvent.progress.coerceIn(0f, 1f), backEvent.swipeEdge)
                    }

                    override fun onBackInvoked() {
                        invokeSafely()
                    }

                    override fun onBackCancelled() {
                        onCancel?.invoke()
                    }
                }
            } else {
                OnBackInvokedCallback { invokeSafely() }
            }

        return try {
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
            var unregistered = false
            {
                if (!unregistered) {
                    unregistered = true
                    try {
                        dispatcher.unregisterOnBackInvokedCallback(callback)
                    } catch (_: Exception) {
                        // 宿主页面已销毁时静默忽略。
                    }
                }
            }
        } catch (_: Exception) {
            {}
        }
    }
}
