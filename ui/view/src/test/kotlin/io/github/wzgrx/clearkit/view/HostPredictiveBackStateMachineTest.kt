package io.github.wzgrx.clearkit.view

import android.app.Activity
import android.os.SystemClock
import android.view.View
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CK28-11 预测返回状态机防重复提交、取消复位与解绑阻断单测。
 */
class HostPredictiveBackStateMachineTest {
    private class Dispatcher : OnBackInvokedDispatcher {
        var callback: OnBackInvokedCallback? = null
        override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
            check(this.callback == null)
            this.callback = callback
        }
        override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
            check(this.callback === callback)
            this.callback = null
        }
    }

    private class BackView : View(Activity()) {
        var dispatcher = Dispatcher()
        val activity = object : Activity() {
            override fun getOnBackInvokedDispatcher() = dispatcher
        }
        var listener: OnAttachStateChangeListener? = null
        override fun isAttachedToWindow() = true
        override fun addOnAttachStateChangeListener(listener: OnAttachStateChangeListener) {
            this.listener = listener
        }
        override fun removeOnAttachStateChangeListener(listener: OnAttachStateChangeListener) {
            check(this.listener === listener)
            this.listener = null
        }
    }

    @Test
    fun reattachReplacesDispatcherAndRejectsLateCallbacks() {
        val view = BackView()
        val old = view.dispatcher
        var backs = 0
        val unregister = HostBackRegistration(null, null, null, { backs++ }, sdkInt = 33)
            .register(view, view.activity) { it() }
        val stale = old.callback!!
        view.listener!!.onViewDetachedFromWindow(view)
        assertNull(old.callback)
        view.dispatcher = Dispatcher()
        view.listener!!.onViewAttachedToWindow(view)
        stale.onBackInvoked()
        view.dispatcher.callback!!.onBackInvoked()
        assertEquals(1, backs)
        unregister()
        assertNull(view.listener)
        assertNull(view.dispatcher.callback)
    }

    @Test
    fun backgroundUnregisterDuringStartBlocksProgressAndQueuedEventsBeforeCleanup() {
        val view = BackView()
        val dedup = HostBackDedup()
        lateinit var cleanup: () -> Unit
        lateinit var unregister: () -> Unit
        var calls = 0
        unregister = HostBackRegistration(
            dedup, { _, _ -> calls++ }, { calls++ }, { calls++ },
            onStarted = { Thread(unregister).apply { start() }.join() }, sdkInt = 34,
        ).register(view, view.activity) { cleanup = it }
        val callback = view.dispatcher.callback as OnBackAnimationCallback
        val event = BackEvent(0f, 0f, 0.4f, BackEvent.EDGE_LEFT)
        callback.onBackStarted(event)
        callback.onBackProgressed(event)
        callback.onBackCancelled()
        callback.onBackInvoked()
        assertTrue(dedup.isRepeated(SystemClock.uptimeMillis()))
        assertEquals(0, calls)
        cleanup()
        assertNull(view.dispatcher.callback)
    }

    @Test
    fun predictiveAndLegacyBackShareOneWindowInEitherOrder() {
        val view = BackView()
        val dedup = HostBackDedup()
        var backs = 0
        val unregister = HostBackRegistration(dedup, null, {}, { backs++ }, sdkInt = 34)
            .register(view, view.activity) { it() }
        val callback = view.dispatcher.callback as OnBackAnimationCallback
        callback.onBackInvoked()
        assertTrue(dedup.isRepeated(SystemClock.uptimeMillis()))
        dedup.reset()
        assertFalse(dedup.isRepeated(SystemClock.uptimeMillis()))
        callback.onBackInvoked()
        assertEquals(1, backs)
        unregister()
    }

    @Test
    fun stateMachineEnforcesCancelRestoreAndSingleCommit() {
        val sm = HostPredictiveBackStateMachine()
        assertEquals(HostPredictiveBackStateMachine.Phase.IDLE, sm.currentPhase)

        assertTrue(sm.onStarted())
        assertEquals(HostPredictiveBackStateMachine.Phase.STARTED, sm.currentPhase)

        assertEquals(0.5f, sm.onProgress(0.5f) ?: -1f, 0.001f)
        assertEquals(0f, sm.onProgress(Float.NaN) ?: -1f, 0.001f)
        assertEquals(1f, sm.onProgress(2.5f) ?: -1f, 0.001f)
        assertEquals(HostPredictiveBackStateMachine.Phase.PROGRESS, sm.currentPhase)

        // 取消后进入 CANCELLED，二次取消幂等返回 false；拒绝滞后 INVOKE 与 PROGRESS（B1-P1-12）
        assertTrue(sm.onCancelled())
        assertEquals(HostPredictiveBackStateMachine.Phase.CANCELLED, sm.currentPhase)
        assertFalse(sm.onCancelled())
        assertFalse("START -> CANCEL -> INVOKE 必须拒绝滞后提交（B1-P1-12）", sm.onInvoked())
        assertNull("START -> CANCEL -> PROGRESS 必须拒绝滞后进度（B1-P1-12）", sm.onProgress(0.4f))

        // 新一轮 START -> PROGRESS -> INVOKE 仅允许提交一次，重复 INVOKE 必须拒绝（B1-P1-12）
        assertTrue(sm.onStarted())
        assertEquals(HostPredictiveBackStateMachine.Phase.STARTED, sm.currentPhase)
        assertEquals(0.8f, sm.onProgress(0.8f) ?: -1f, 0.001f)
        assertTrue(sm.onInvoked())
        assertEquals(HostPredictiveBackStateMachine.Phase.INVOKED, sm.currentPhase)
        assertFalse("同轮重复 INVOKE 必须被拒绝（B1-P1-12）", sm.onInvoked())
        assertNull("已提交后滞后 PROGRESS 必须被拒绝", sm.onProgress(0.9f))
        assertFalse("已提交后滞后 CANCEL 必须被拒绝", sm.onCancelled())

        // IDLE 直接 INVOKE 仅允许一次，重复 INVOKE 拒绝
        val idleSm = HostPredictiveBackStateMachine()
        assertTrue("IDLE -> INVOKED 允许单次提交", idleSm.onInvoked())
        assertFalse("IDLE -> INVOKED 后重复 INVOKE 必须拒绝", idleSm.onInvoked())

        // 非预测独立返回（API 33 / 无动画实体返回键）支持连续合法返回直至解绑
        val standaloneSm = HostPredictiveBackStateMachine()
        assertTrue(standaloneSm.onStandaloneInvoked())
        assertTrue(standaloneSm.onStandaloneInvoked())
        standaloneSm.dispose()
        assertFalse(standaloneSm.onStandaloneInvoked())

        // 解绑后拒绝一切滞后回调
        sm.dispose()
        assertFalse(sm.onStarted())
        assertNull(sm.onProgress(0.3f))
        assertFalse(sm.onCancelled())
        assertFalse(sm.onInvoked())
        assertFalse(sm.onStandaloneInvoked())
        assertFalse(sm.onAnimationCallbackInvoked())
    }

    @Test
    fun boundedTerminalGuardWindowBlocksLateOrDuplicateInvokeThenAllowsSubsequentStandaloneBack() {
        // B1-P1-12-R1 完整验收矩阵：使用可控单调时钟精确验证防重窗口内外行为与 dispose 永久拒绝
        var nowNs = 1_000_000_000L
        val sm = HostPredictiveBackStateMachine(
            clockNanos = { nowNs },
            terminalGuardWindowMs = 250L,
        )

        // 1. Started -> Cancelled -> 窗口内滞后 Invoke -> 拒绝
        assertTrue(sm.onStarted())
        assertEquals(0.4f, sm.onProgress(0.4f) ?: -1f, 0.001f)
        assertTrue(sm.onCancelled())
        assertEquals(HostPredictiveBackStateMachine.Phase.CANCELLED, sm.currentPhase)
        nowNs += 50_000_000L // +50ms (< 250ms)
        assertFalse("窗口内 Cancelled 后滞后 onAnimationCallbackInvoked 必须拒绝", sm.onAnimationCallbackInvoked())
        assertFalse("窗口内 Cancelled 后滞后 onInvoked 必须拒绝", sm.onInvoked())

        // 2. Started -> Cancelled -> 超过防重窗口 -> 自动归 IDLE 并放行后续合法独立返回
        nowNs += 250_000_000L // 累计 +300ms (>= 250ms)
        assertEquals("超窗后应自动复位回 IDLE", HostPredictiveBackStateMachine.Phase.IDLE, sm.currentPhase)
        assertTrue("超窗后无 onBackStarted 的合法独立返回必须放行", sm.onAnimationCallbackInvoked())
        assertEquals("独立返回放行后保持 IDLE，支持连续合法独立返回", HostPredictiveBackStateMachine.Phase.IDLE, sm.currentPhase)
        assertTrue("连续合法独立返回必须继续放行（由 HostBackDedup 负责去重）", sm.onAnimationCallbackInvoked())

        // 3. Started -> Invoke -> 窗口内重复 Invoke -> 仅提交一次
        assertTrue(sm.onStarted())
        assertEquals(0.9f, sm.onProgress(0.9f) ?: -1f, 0.001f)
        assertTrue(sm.onAnimationCallbackInvoked())
        assertEquals(HostPredictiveBackStateMachine.Phase.INVOKED, sm.currentPhase)
        nowNs += 80_000_000L // +80ms (< 250ms)
        assertFalse("窗口内重复 Invoke 必须拒绝", sm.onAnimationCallbackInvoked())
        assertFalse("窗口内重复 onInvoked 必须拒绝", sm.onInvoked())

        // 4. Started -> Invoke -> 超过防重窗口 -> 自动归 IDLE 并放行后续合法独立返回
        nowNs += 220_000_000L // 累计 +300ms (>= 250ms)
        assertEquals(HostPredictiveBackStateMachine.Phase.IDLE, sm.currentPhase)
        assertTrue("提交终态超窗后后续独立返回必须放行", sm.onAnimationCallbackInvoked())

        // 5. Dispose -> 即使超窗后任意回调仍永久拒绝
        sm.dispose()
        nowNs += 1_000_000_000L // +1000ms
        assertFalse(sm.onStarted())
        assertNull(sm.onProgress(0.5f))
        assertFalse(sm.onCancelled())
        assertFalse(sm.onInvoked())
        assertFalse(sm.onStandaloneInvoked())
        assertFalse(sm.onAnimationCallbackInvoked())
    }
}
