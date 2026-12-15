package io.github.wzgrx.clearkit.view

import android.app.Activity
import android.app.Dialog
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CK28-06 `HostWindowLifetime` / `HostDialog` 异常隔离清理、测量契约与并发释放回归单测。
 */
class HostOverlayAndDialogCleanupTest {
    @Test
    fun hostWindowLifetimeIsolatesStepExceptionAndRunsRemainingStepsIdempotently() {
        val lifetime = HostWindowLifetime()
        val executed = ArrayList<String>()

        lifetime.addCleanup("step1") { executed.add("step1") }
        lifetime.addCleanup("boom") {
            executed.add("boom")
            throw IllegalStateException("cleanup failure")
        }
        lifetime.addCleanup("step3") { executed.add("step3") }

        val errors = lifetime.dispose()
        assertEquals(listOf("step1", "boom", "step3"), executed)
        assertEquals(1, errors.size)
        assertTrue(lifetime.isDisposed)
        assertEquals(HostWindowLifetime.State.DISPOSED, lifetime.state)

        // 重复 dispose 幂等无副作用
        assertTrue(lifetime.dispose().isEmpty())
        assertEquals(3, executed.size)

        // 已 dispose 后再追加清理步骤会立即补执行一次
        lifetime.addCleanup("late") { executed.add("late") }
        assertEquals(listOf("step1", "boom", "step3", "late"), executed)
    }

    @Test
    fun hostDialogDismissCompletesEvenWhenCleanupThrows() {
        var dismissCalled = 0
        val fakeDialog = object : Dialog(Activity()) {
            private var showing = true
            override fun isShowing(): Boolean = showing
            override fun dismiss() {
                showing = false
                dismissCalled++
            }
        }
        val hostDialog = HostDialog.createForCleanupTest(fakeDialog) {
            throw RuntimeException("simulated cleanup failure")
        }

        hostDialog.dismiss()
        assertEquals("即使清理函数抛出普通异常也必须调用底层 dialog.dismiss()", 1, dismissCalled)
        assertFalse(hostDialog.isShowing)

        // 重复 dismiss 幂等
        hostDialog.dismiss()
        assertEquals(1, dismissCalled)
    }

    @Test
    fun maxHeightCardLayoutPreservesParentMeasureSpecContract() {
        val maxH = 600
        // UNSPECIFIED -> AT_MOST maxH
        assertEquals(
            View.MeasureSpec.AT_MOST to 600,
            HostDialog.resolveCardHeightModeAndSize(View.MeasureSpec.UNSPECIFIED, 0, maxH),
        )

        // AT_MOST 900 -> AT_MOST 600
        assertEquals(
            View.MeasureSpec.AT_MOST to 600,
            HostDialog.resolveCardHeightModeAndSize(View.MeasureSpec.AT_MOST, 900, maxH),
        )

        // AT_MOST 400 -> AT_MOST 400
        assertEquals(
            View.MeasureSpec.AT_MOST to 400,
            HostDialog.resolveCardHeightModeAndSize(View.MeasureSpec.AT_MOST, 400, maxH),
        )

        // EXACTLY 800 -> 服从父级 EXACTLY 契约，不篡改为 AT_MOST
        assertEquals(
            View.MeasureSpec.EXACTLY to 800,
            HostDialog.resolveCardHeightModeAndSize(View.MeasureSpec.EXACTLY, 800, maxH),
        )
    }
}
