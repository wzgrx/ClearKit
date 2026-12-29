package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 返回事件去重纯逻辑（100% JVM 可单测）：
 * 防止 Android 13–16 同时触发 `OnBackInvokedCallback` 与历史 `KEYCODE_BACK` 导致连续关闭两层浮层。
 */
class HostBackDedup(private val windowMs: Long = DEFAULT_WINDOW_MS) {
    private var lastHandledMs: Long = Long.MIN_VALUE

    // 未接入分发器时仍可单独去重。接入后，按键兜底只在有活跃注册时放行。
    private var registrations: MutableSet<AtomicBoolean>? = null

    @Synchronized
    internal fun setActive(invalidated: AtomicBoolean, active: Boolean) {
        val flags = registrations ?: mutableSetOf<AtomicBoolean>().also { registrations = it }
        if (active && !invalidated.get()) flags.add(invalidated) else flags.remove(invalidated)
    }

    /** 注册已失效或在去重窗口内重复到达时返回 true，调用方应忽略本次返回。 */
    @Synchronized
    fun isRepeated(nowMs: Long): Boolean {
        if (registrations?.all { it.get() } == true) return true
        val prev = lastHandledMs
        if (prev != Long.MIN_VALUE && nowMs - prev in 0L until windowMs) {
            return true
        }
        lastHandledMs = nowMs
        return false
    }

    @Synchronized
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
 * - API 33+ 注册 `OnBackInvokedCallback(PRIORITY_OVERLAY)`，优先绑定目标视图所属窗口（含 Dialog）的 `OnBackInvokedDispatcher`；
 * - 内置 [HostBackDedup] 去重保护，解绑回调幂等安全。
 */
object HostBackDispatcherCompat {
    const val EDGE_LEFT = 0
    const val EDGE_RIGHT = 1

    /**
     * 向 [activity] 的 `OnBackInvokedDispatcher` 注册高优先级浮层返回回调，返回幂等解绑函数。
     * 低版本（API 28–32）仅由宿主浮层的 `dispatchKeyEvent(KEYCODE_BACK)` 兜底。
     */
    @JvmOverloads
    fun register(
        activity: Activity,
        dedup: HostBackDedup? = null,
        onProgress: ((progress: Float, swipeEdge: Int) -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
        onBack: () -> Unit,
    ): () -> Unit = HostBackRegistration(dedup, onProgress, onCancel, onBack).register(null, activity)

    /**
     * 向 [targetView] 实际所属窗口（如顶层 Dialog 的 `DecorView`）的 `OnBackInvokedDispatcher` 注册高优先级浮层返回回调：
     * - API 33+ 优先使用 `targetView.findOnBackInvokedDispatcher()`，仅当取不到时回退至 [activity]；
     * - 离窗时解绑旧分发器，再次附着时重新查找所属窗口，直到显式注销。
     */
    @JvmOverloads
    fun register(
        targetView: View,
        activity: Activity? = null,
        dedup: HostBackDedup? = null,
        onProgress: ((progress: Float, swipeEdge: Int) -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
        onBack: () -> Unit,
    ): () -> Unit = HostBackRegistration(dedup, onProgress, onCancel, onBack).register(targetView, activity)
}

/** 一份注册跨越多次挂窗，每个窗口独享手势状态机。 */
internal class HostBackRegistration(
    private val dedup: HostBackDedup?,
    private val onProgress: ((Float, Int) -> Unit)?,
    private val onCancel: (() -> Unit)?,
    private val onBack: () -> Unit,
    private val onStarted: (() -> Unit)? = null,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
) {
    private val invalidated = AtomicBoolean(false)
    private var activeCleanup: (() -> Unit)? = null

    fun register(
        targetView: View?,
        activity: Activity?,
        runOnMain: (() -> Unit) -> Unit = HostCallbackScheduler::runOnMain,
    ): () -> Unit {
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = bind(v, activity)

            override fun onViewDetachedFromWindow(v: View) {
                dedup?.setActive(invalidated, false)
                unbind()
            }
        }
        targetView?.addOnAttachStateChangeListener(listener)
        if (targetView == null || targetView.isAttachedToWindow) {
            bind(targetView, activity)
        } else {
            dedup?.setActive(invalidated, false)
        }

        return {
            if (invalidated.compareAndSet(false, true)) {
                dedup?.setActive(invalidated, false)
                runOnMain {
                    unbind()
                    targetView?.removeOnAttachStateChangeListener(listener)
                }
            }
        }
    }

    private fun unbind() {
        val cleanup = activeCleanup
        activeCleanup = null
        cleanup?.invoke()
    }

    @SuppressLint("UseRequiresApi")
    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private fun bind(targetView: View?, activity: Activity?) {
        if (invalidated.get() || activeCleanup != null) return
        dedup?.setActive(invalidated, true)
        if (sdkInt < Build.VERSION_CODES.TIRAMISU) return
        val dispatcher = try {
            targetView?.findOnBackInvokedDispatcher()
        } catch (_: Exception) {
            null
        } ?: try {
            activity?.onBackInvokedDispatcher
        } catch (_: Exception) {
            null
        } ?: return

        val sm = HostPredictiveBackStateMachine()
        fun invokeBack(predictive: Boolean) {
            if (invalidated.get()) return
            val accepted = if (predictive) sm.onAnimationCallbackInvoked() else sm.onStandaloneInvoked()
            if (!accepted || dedup?.isRepeated(SystemClock.uptimeMillis()) == true) return
            if (!invalidated.get()) onBack()
        }

        val callback: OnBackInvokedCallback =
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && (onProgress != null || onCancel != null)) {
                createAnimationCallback(sm, ::invokeBack)
            } else {
                OnBackInvokedCallback { invokeBack(predictive = false) }
            }

        try {
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        } catch (_: Exception) {
            sm.dispose()
            return
        }
        activeCleanup = {
            sm.dispose()
            try {
                dispatcher.unregisterOnBackInvokedCallback(callback)
            } catch (_: Exception) {
                // 宿主页面或弹窗可能已销毁。
            }
        }
    }

    @SuppressLint("UseRequiresApi")
    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun createAnimationCallback(
        sm: HostPredictiveBackStateMachine,
        invokeBack: (Boolean) -> Unit,
    ): OnBackInvokedCallback = object : OnBackAnimationCallback {
        override fun onBackStarted(backEvent: BackEvent) {
            if (invalidated.get() || !sm.onStarted()) return
            onBackProgressed(backEvent)
        }

        override fun onBackProgressed(backEvent: BackEvent) {
            if (invalidated.get()) return
            val first = onStarted != null && sm.currentPhase != HostPredictiveBackStateMachine.Phase.PROGRESS
            val p = sm.onProgress(backEvent.progress) ?: return
            if (first) {
                if (invalidated.get()) return
                onStarted()
                // onStarted 可能同步触发离窗，旧窗口的进度到此为止。
                if (sm.currentPhase != HostPredictiveBackStateMachine.Phase.PROGRESS) return
            }
            if (!invalidated.get()) onProgress?.invoke(p, backEvent.swipeEdge)
        }

        override fun onBackInvoked() = invokeBack(true)

        override fun onBackCancelled() {
            if (invalidated.get() || !sm.onCancelled()) return
            if (!invalidated.get()) onCancel?.invoke()
        }
    }
}
