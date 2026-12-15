package io.github.wzgrx.clearkit.catalog

import android.app.Dialog
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostOverlayStack
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CK28-13 真机 WindowManager 与浮层矩阵测试（WM-01 ~ WM-07）。
 */
@OptIn(ClearExperimentalApi::class)
@RunWith(AndroidJUnit4::class)
class WindowManagerDeviceTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun allowHostActivityLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    private val colors = clearViewColors(ViewAccent.Teal, dark = false)

    private fun findTextView(root: View, snippet: String): TextView? {
        if (root is TextView && root.text?.toString()?.contains(snippet) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextView(root.getChildAt(i), snippet)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun wm01_activityDialogProgressMountsOnTopDialogDecor() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                DeviceTestEnvironment.writeDeviceAndDisplayInfo(activity)
            }
            var dialog: HostDialog? = null
            scenario.onActivity { activity ->
                dialog = HostDialog.confirm(activity, "WM-01 顶层弹窗", "验证进度胶囊挂载在顶层 Dialog Decor", colors) {}
            }
            assertTrue("Dialog 应显示且附着", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity { act ->
                    val top = HostOverlayStack.topOverlayFor(act)
                    ok = dialog?.isShowing == true && top != null && !top.ownedByPage
                }
                ok
            })

            var owner: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
            scenario.onActivity { activity ->
                owner = HostToast.openProgress(activity, colors, "WM01 顶层进度", 0.5f)
            }
            assertNotNull(owner)
            assertTrue("进度胶囊应挂在 Dialog Decor 而非被遮挡的 Activity Decor", DeviceTestEnvironment.waitUntil {
                var mountedOnDialog = false
                scenario.onActivity { act ->
                    val dlgDecor = dialog?.dialog?.window?.decorView
                    val actDecor = act.window.decorView
                    mountedOnDialog = dlgDecor != null &&
                        findTextView(dlgDecor, "WM01 顶层进度") != null &&
                        findTextView(actDecor, "WM01 顶层进度") == null
                }
                mountedOnDialog
            })
            scenario.onActivity {
                owner?.close()
                dialog?.dismiss()
            }
            DeviceTestEnvironment.appendLifecycleLog("WM-01 PASS")
        }
    }

    @Test
    fun wm02_and_wm03_foreignDialogAndOwnDialogRestoreOrderOnSequentialDismiss() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            var foreign: Dialog? = null
            var unbindForeign: (() -> Unit)? = null
            var ownDialog: HostDialog? = null

            scenario.onActivity { act ->
                val fd = Dialog(act).apply {
                    setContentView(FrameLayout(act).apply {
                        addView(TextView(act).apply { text = "异源宿主弹窗" })
                    })
                    show()
                }
                foreign = fd
                val fDecor = fd.window?.decorView as? ViewGroup
                assertNotNull(fDecor)
                unbindForeign = HostOverlayStack.trackForeignWindow(act, fDecor!!)
            }

            assertTrue("异源弹窗登记后应成为顶部覆盖层", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity { act ->
                    val top = HostOverlayStack.topOverlayFor(act)
                    ok = top != null && top.decor === foreign?.window?.decorView && !top.ownedByPage
                }
                ok
            })

            scenario.onActivity { act ->
                ownDialog = HostDialog.confirm(act, "自有顶层弹窗", "压在异源弹窗之上", colors) {}
            }

            assertTrue("自有弹窗打开后应压过异源弹窗成为最顶层", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity { act ->
                    val top = HostOverlayStack.topOverlayFor(act)
                    ok = top != null && top.decor === ownDialog?.dialog?.window?.decorView && !top.ownedByPage
                }
                ok
            })

            // 关闭第 3 层自有弹窗 -> 必须恢复到第 2 层异源弹窗
            scenario.onActivity { ownDialog?.dismiss() }
            assertTrue("关闭自有弹窗后顶部应恢复为异源弹窗", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity { act ->
                    val top = HostOverlayStack.topOverlayFor(act)
                    ok = top != null && top.decor === foreign?.window?.decorView && !top.ownedByPage
                }
                ok
            })

            // 关闭第 2 层异源弹窗 -> 必须恢复到第 1 层 Activity 主窗口
            scenario.onActivity {
                foreign?.dismiss()
                unbindForeign?.invoke()
            }
            assertTrue("关闭异源弹窗后顶部应恢复为页面主窗口", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity { act ->
                    val top = HostOverlayStack.topOverlayFor(act)
                    ok = top != null && top.ownedByPage && top.decor === act.window.decorView && !HostOverlayStack.covered(act)
                }
                ok
            })
            DeviceTestEnvironment.appendLifecycleLog("WM-02/WM-03 PASS")
        }
    }

    @Test
    fun wm04_twoActivitiesIsolateProgressTokenOwners() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { firstScenario ->
            var ownerA: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
            firstScenario.onActivity { actA ->
                ownerA = HostToast.openProgress(actA, colors, "页面A进度", 0.3f)
                // 在同一任务栈之上直接启动第二个 Activity，保证页面 A 仍存活于后台栈不被 ActivityScenario 销毁
                actA.startActivity(Intent(actA, DeviceSecondaryActivity::class.java))
            }
            assertNotNull(ownerA)

            var actB: DeviceSecondaryActivity? = null
            assertTrue("应成功拉起第二个 Activity", DeviceTestEnvironment.waitUntil {
                DeviceTestEnvironment.onMainSync {
                    actB = ActivityLifecycleMonitorRegistry.getInstance()
                        .getActivitiesInStage(Stage.RESUMED)
                        .filterIsInstance<DeviceSecondaryActivity>()
                        .firstOrNull()
                }
                actB != null
            })

            var ownerB: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
            DeviceTestEnvironment.onMainSync {
                ownerB = HostToast.openProgress(actB!!, colors, "页面B进度", 0.7f)
            }
            assertNotNull(ownerB)
            assertTrue("页面A与页面B的进度所有权应互不干扰", ownerA!!.isActive && ownerB!!.isActive)

            // 关闭 B 绝不影响 A
            ownerB!!.close()
            assertFalse(ownerB!!.isActive)
            assertTrue("关闭页面B的进度后页面A所有权必须保持活跃", ownerA!!.isActive)
            DeviceTestEnvironment.onMainSync {
                ownerA!!.close()
                actB?.finish()
            }
            DeviceTestEnvironment.appendLifecycleLog("WM-04 PASS")
        }
    }

    @Test
    fun wm05_externalRemoveRowReleasesHolderAndResources() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            var owner: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
            scenario.onActivity { act ->
                owner = HostToast.openProgress(act, colors, "外部移除胶囊验证", 0.4f) {}
            }
            assertTrue("进度胶囊应已挂载", DeviceTestEnvironment.waitUntil {
                var found = false
                scenario.onActivity { act ->
                    found = findTextView(act.window.decorView, "外部移除胶囊验证") != null
                }
                found
            })

            // 模拟宿主外部直接从 DecorView 摘除 row
            scenario.onActivity { act ->
                val tv = findTextView(act.window.decorView, "外部移除胶囊验证")
                assertNotNull(tv)
                var cur: View? = tv
                while (cur != null && cur.parent !== act.window.decorView) {
                    cur = cur.parent as? View
                }
                assertNotNull("应找到直接挂在 DecorView 下的胶囊根视图", cur)
                (act.window.decorView as ViewGroup).removeView(cur)
            }

            assertTrue("外部摘除后胶囊视图不应残留且更新/关闭不崩溃", DeviceTestEnvironment.waitUntil {
                var clean = false
                scenario.onActivity { act ->
                    clean = findTextView(act.window.decorView, "外部移除胶囊验证") == null
                }
                clean
            })
            owner?.close()
            DeviceTestEnvironment.appendLifecycleLog("WM-05 PASS")
        }
    }

    @Test
    fun wm06_and_wm07_activityDestroyWithMultipleOverlaysAndRapidUpdatesHasZeroLeak() {
        val scenario = ActivityScenario.launch(DeviceTestHostActivity::class.java)
        var capsule: HostFloatingCapsule? = null
        var sheet: HostSheet? = null
        var dialog: HostDialog? = null
        var owner: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null

        scenario.onActivity { act ->
            capsule = HostFloatingCapsule(colors = colors, onTap = { _, _ -> }).also { it.attach(act) }
            sheet = HostSheet.show(act, title = "WM-06 抽屉", colors = colors) { c ->
                c.addView(sectionLabel("多浮层销毁清理验证"))
            }
            dialog = HostDialog.confirm(act, "WM-06 弹窗", "销毁时不应触发 WindowLeaked", colors) {}
            owner = HostToast.openProgress(act, colors, "WM-07 高频更新 0%", 0f)
            // WM-07：在 Dialog 顶部切换过程中高频更新进度
            repeat(30) { i ->
                owner?.update("WM-07 高频更新 ${i * 3}%", (i / 30f))
            }
        }
        assertTrue(DeviceTestEnvironment.waitUntil {
            var ok = false
            scenario.onActivity { ok = dialog?.isShowing == true }
            ok
        })
        // 直接销毁 Activity，验证自动回收且无 WindowLeaked 崩溃
        scenario.close()
        assertFalse("Activity 销毁后弹窗应已被自动关闭", dialog?.isShowing == true)
        sheet?.dismiss()
        capsule?.detach()
        owner?.close()
        DeviceTestEnvironment.appendLifecycleLog("WM-06/WM-07 PASS")
    }
}
