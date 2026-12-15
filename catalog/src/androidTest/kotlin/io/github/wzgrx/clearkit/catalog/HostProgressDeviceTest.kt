package io.github.wzgrx.clearkit.catalog

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostAsyncTaskRunner
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.ProgressTokenOwner
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * CK28-13 真机异步任务与进度胶囊所有权测试（HT-01 ~ HT-04）。
 */
@OptIn(ClearExperimentalApi::class)
@RunWith(AndroidJUnit4::class)
class HostProgressDeviceTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun allowHostActivityLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    private val colors = clearViewColors(ViewAccent.Teal, dark = false)

    private fun hasText(root: View, snippet: String): Boolean {
        if (root is TextView && root.text?.toString()?.contains(snippet) == true) return true
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                if (hasText(root.getChildAt(i), snippet)) return true
            }
        }
        return false
    }

    @Test
    fun ht01_submitThenImmediateCancelLeavesZeroCapsule() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
                val successCount = AtomicInteger(0)
                scenario.onActivity { act ->
                    val task = HostAsyncTaskRunner.submit(
                        activity = act,
                        executor = pool,
                        colors = colors,
                        label = "HT01 立即取消任务",
                        timeoutMs = 5_000L,
                        work = { scope ->
                            Thread.sleep(200)
                            scope.throwIfCancelled()
                            "done"
                        },
                        onSuccess = { successCount.incrementAndGet() },
                        onFailure = {},
                    )
                    task.cancel(true)
                    assertTrue(task.isCancelled)
                }
                assertTrue("取消后 DecorView 不得残留胶囊", DeviceTestEnvironment.waitUntil {
                    var clean = false
                    scenario.onActivity { act ->
                        clean = !hasText(act.window.decorView, "HT01 立即取消任务")
                    }
                    clean
                })
                assertEquals(0, successCount.get())
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun ht02_rejectedExecutorFailsOnceAndCleansUi() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            val failCount = AtomicInteger(0)
            val errRef = AtomicReference<Throwable?>()
            val rejectingExecutor = Executor { throw RejectedExecutionException("pool full") }
            scenario.onActivity { act ->
                val task = HostAsyncTaskRunner.submit(
                    activity = act,
                    executor = rejectingExecutor,
                    colors = colors,
                    label = "HT02 拒绝任务",
                    timeoutMs = 3_000L,
                    work = { "never" },
                    onSuccess = {},
                    onFailure = { e ->
                        failCount.incrementAndGet()
                        errRef.set(e)
                    },
                )
                assertTrue(task.isDone)
            }
            assertTrue("拒绝后应精确触发一次 onFailure 且无残留胶囊", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity { act ->
                    ok = failCount.get() == 1 &&
                        errRef.get() is RejectedExecutionException &&
                        !hasText(act.window.decorView, "HT02 拒绝任务")
                }
                ok
            })
        }
    }

    @Test
    fun ht03_frozenWorkAcrossActivityRecreateNeverDeliversToOldActivity() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
                val entered = CountDownLatch(1)
                val release = CountDownLatch(1)
                val oldDeliveries = AtomicInteger(0)

                scenario.onActivity { act ->
                    HostAsyncTaskRunner.submit(
                        activity = act,
                        executor = pool,
                        colors = colors,
                        label = "HT03 跨重建任务",
                        timeoutMs = 10_000L,
                        work = {
                            entered.countDown()
                            release.await(3, TimeUnit.SECONDS)
                            "stale-result"
                        },
                        onSuccess = { oldDeliveries.incrementAndGet() },
                        onFailure = { oldDeliveries.incrementAndGet() },
                    )
                }
                assertTrue("后台任务应已进入执行", entered.await(3, TimeUnit.SECONDS))
                // 真实 Activity 重建（模拟旋转/配置变更）
                scenario.recreate()
                release.countDown()
                Thread.sleep(250)
                assertEquals("旧页面销毁后绝不得投递任何业务结果", 0, oldDeliveries.get())
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun ht04_concurrentCancelAAndCreateBPreservesB() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            var ownerA: ProgressTokenOwner? = null
            var ownerB: ProgressTokenOwner? = null
            scenario.onActivity { act ->
                ownerA = HostToast.openProgress(act, colors, "HT04 任务A", 0.2f)
                ownerB = HostToast.openProgress(act, colors, "HT04 任务B", 0.6f)
                // 旧任务 A 延迟关闭，绝不得误关新任务 B
                ownerA?.close()
            }
            assertNotNull(ownerB)
            assertTrue("任务 B 必须保留且可见", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity { act ->
                    ok = ownerB!!.isActive && hasText(act.window.decorView, "HT04 任务B")
                }
                ok
            })
            ownerB?.close()
        }
    }
}
