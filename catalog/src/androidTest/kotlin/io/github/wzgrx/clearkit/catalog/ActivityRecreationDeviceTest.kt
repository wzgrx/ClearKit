package io.github.wzgrx.clearkit.catalog

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CK28-13 真机 Activity 重建（配置变更/旋转模拟）全浮层无泄漏回归测试。
 */
@OptIn(ClearExperimentalApi::class)
@RunWith(AndroidJUnit4::class)
class ActivityRecreationDeviceTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun allowHostActivityLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    private val colors = clearViewColors(ViewAccent.Copper, dark = false)

    @Test
    fun recreateActivityWithOverlaysNeverLeaksAndRemountsCleanly() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            var oldDialog: HostDialog? = null
            var oldCapsule: HostFloatingCapsule? = null
            var oldOwner: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null

            scenario.onActivity { act ->
                oldCapsule = HostFloatingCapsule(colors = colors, onTap = { _, _ -> }).also { it.attach(act) }
                HostSheet.show(act, title = "重建前抽屉", colors = colors) { c ->
                    c.addView(sectionLabel("重建前内容"))
                }
                oldDialog = HostDialog.confirm(act, "重建前弹窗", "重建后应自动释放", colors) {}
                oldOwner = HostToast.openProgress(act, colors, "重建前进度", 0.5f)
            }
            assertTrue(oldCapsule?.isAttached == true)

            // 触发真实 Activity 重建
            scenario.recreate()

            assertFalse("重建后旧弹窗应已自动关闭", oldDialog?.isShowing == true)

            // 新 Activity 上重新挂载悬浮胶囊与进度胶囊均正常
            var newCapsule: HostFloatingCapsule? = null
            var newOwner: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
            scenario.onActivity { newAct ->
                newCapsule = HostFloatingCapsule(colors = colors, onTap = { _, _ -> }).also { it.attach(newAct) }
                newOwner = HostToast.openProgress(newAct, colors, "重建后进度", 0.8f)
            }
            assertTrue("重建后新悬浮胶囊应正常挂载", newCapsule?.isAttached == true)
            assertTrue("重建后新进度所有权应活跃", newOwner?.isActive == true)
            scenario.onActivity {
                newCapsule?.detach()
                newOwner?.close()
                oldOwner?.close()
            }
        }
    }
}
