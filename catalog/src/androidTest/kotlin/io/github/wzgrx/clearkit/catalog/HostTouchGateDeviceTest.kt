package io.github.wzgrx.clearkit.catalog

import android.os.SystemClock
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.SearchEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostTapObserver
import io.github.wzgrx.clearkit.view.HostTouchGate
import io.github.wzgrx.clearkit.view.HostTouchTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.util.concurrent.atomic.AtomicInteger

/**
 * CK28-13 真机 HostTouchGate 手势吞尾、窗口关闭防延迟触发与回调替换测试（HT-05 ~ HT-08）。
 */
@OptIn(ClearExperimentalApi::class)
@RunWith(AndroidJUnit4::class)
class HostTouchGateDeviceTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun allowHostActivityLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    @Test
    fun ht05_unregisterTargetAfterDownSwallowsTailWithoutHostClick() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            val hostClicks = AtomicInteger(0)
            val targetCancelCount = AtomicInteger(0)
            var btnCenterX = 200f
            var btnCenterY = 200f

            scenario.onActivity { act ->
                val btn = Button(act).apply {
                    text = "宿主底层按钮"
                    setOnClickListener { hostClicks.incrementAndGet() }
                }
                act.rootContainer.addView(btn, FrameLayout.LayoutParams(400, 200))
            }
            assertTrue(DeviceTestEnvironment.waitUntil {
                var ready = false
                scenario.onActivity { act ->
                    val btn = act.rootContainer.getChildAt(0)
                    if (btn != null && btn.width > 0 && btn.height > 0) {
                        val loc = IntArray(2)
                        btn.getLocationInWindow(loc)
                        btnCenterX = loc[0] + btn.width / 2f
                        btnCenterY = loc[1] + btn.height / 2f
                        ready = true
                    }
                }
                ready
            })

            scenario.onActivity { act ->
                var handle: Closeable? = null
                val target = object : HostTouchTarget {
                    override val layer: Int = 50
                    override fun claims(x: Float, y: Float, eventTimeMs: Long): Boolean = true
                    override fun deliver(event: MotionEvent) {
                        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                            targetCancelCount.incrementAndGet()
                        }
                    }
                }
                handle = HostTouchGate.registerHandle(act.window, target)
                assertNotNull(handle)

                val now = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, btnCenterX, btnCenterY, 0)
                val move = MotionEvent.obtain(now, now + 10L, MotionEvent.ACTION_MOVE, btnCenterX, btnCenterY, 0)
                val up = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, btnCenterX, btnCenterY, 0)
                try {
                    act.window.callback.dispatchTouchEvent(down)
                    // 手势中途注销目标：应向目标发送 ACTION_CANCEL 并吞掉后续 MOVE/UP
                    handle?.close()
                    act.window.callback.dispatchTouchEvent(move)
                    act.window.callback.dispatchTouchEvent(up)
                } finally {
                    down.recycle()
                    move.recycle()
                    up.recycle()
                }
                assertEquals("手势中途注销不得点穿底层宿主按钮", 0, hostClicks.get())
                assertEquals("注销中的活跃目标应收到一次合成 CANCEL", 1, targetCancelCount.get())
                assertNull("全部句柄关闭且手势结束后应自动解包恢复宿主 Window.Callback", HostTouchGate.of(act.window))
            }
        }
    }

    @Test
    fun ht06_destroyWindowImmediatelyAfterTapCancelsPendingAction() {
        val scenario = ActivityScenario.launch(DeviceTestHostActivity::class.java)
        val fired = AtomicInteger(0)
        var handle: Closeable? = null

        scenario.onActivity { act ->
            val observer = object : HostTapObserver {
                override fun eligible(x: Float, y: Float): Boolean = true
                override fun onTap(x: Float, y: Float): (() -> Unit) = {
                    fired.incrementAndGet()
                }
            }
            handle = HostTouchGate.observeHandle(act.window, observer)
            assertNotNull(handle)
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 120f, 120f, 0)
            val up = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, 120f, 120f, 0)
            try {
                act.window.callback.dispatchTouchEvent(down)
                act.window.callback.dispatchTouchEvent(up)
            } finally {
                down.recycle()
                up.recycle()
            }
            // 立即注销并销毁窗口
            handle?.close()
        }
        scenario.close()
        Thread.sleep(150)
        assertEquals("窗口销毁或观察者注销后延迟单击动作绝不得执行", 0, fired.get())
    }

    @Test
    fun ht07_and_ht08_callbackReplacementAndMultiTouchStaySafe() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            scenario.onActivity { act ->
                val tapCount = AtomicInteger(0)
                val observer = object : HostTapObserver {
                    override fun eligible(x: Float, y: Float): Boolean = true
                    override fun onTap(x: Float, y: Float): (() -> Unit) = {
                        tapCount.incrementAndGet()
                    }
                }
                val h1 = HostTouchGate.observeHandle(act.window, observer)
                assertNotNull(h1)

                // HT-08：双指落下（ACTION_POINTER_DOWN）必须取消单击观察，防止误触发
                val now = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
                val ptrDown = MotionEvent.obtain(now, now + 5L, MotionEvent.ACTION_POINTER_DOWN, 150f, 150f, 0)
                val up = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, 100f, 100f, 0)
                try {
                    act.window.callback.dispatchTouchEvent(down)
                    act.window.callback.dispatchTouchEvent(ptrDown)
                    act.window.callback.dispatchTouchEvent(up)
                } finally {
                    down.recycle()
                    ptrDown.recycle()
                    up.recycle()
                }

                // HT-07：模拟宿主用第三方 Wrapper 包装当前 callback，旧句柄关闭依然安全不崩溃
                val wrapped = SimpleCallbackWrapper(act.window.callback)
                act.window.callback = wrapped
                h1?.close()
                // 第三方包装器保持原样不被粗暴覆盖
                assertTrue(act.window.callback === wrapped)
                assertEquals("多指手势不得误触发单击观察者", 0, tapCount.get())
            }
        }
    }

    private class SimpleCallbackWrapper(private val base: Window.Callback) : Window.Callback by base
}
