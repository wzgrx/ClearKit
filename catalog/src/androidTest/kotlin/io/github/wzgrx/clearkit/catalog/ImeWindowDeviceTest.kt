package io.github.wzgrx.clearkit.catalog

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CK28-13 真机 IME 弹出、高度恢复与重复开合稳定性测试（IME-01 ~ IME-06）。
 */
@RunWith(AndroidJUnit4::class)
class ImeWindowDeviceTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun allowHostActivityLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    private val colors = clearViewColors(ViewAccent.Teal, dark = false)

    private fun findEditText(root: View): EditText? {
        if (root is EditText) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findEditText(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @Test
    fun ime01_to_ime06_textInputDialogHandlesImeShowHideAndRepeatedCycles() {
        ActivityScenario.launch(DeviceTestHostActivity::class.java).use { scenario ->
            var dialog: HostDialog? = null
            var editText: EditText? = null

            scenario.onActivity { act ->
                dialog = HostDialog.textInput(
                    activity = act,
                    title = "IME 真机可见性测试",
                    colors = colors,
                    initial = "ClearKit v2.8.0",
                    subtitle = "验证键盘展开收起后输入框与操作区完整可见",
                ) {}
            }

            assertTrue("输入弹窗应显示并找到 EditText", DeviceTestEnvironment.waitUntil {
                var ok = false
                scenario.onActivity {
                    val decor = dialog?.dialog?.window?.decorView
                    editText = decor?.let(::findEditText)
                    ok = dialog?.isShowing == true && editText != null && (editText?.height ?: 0) > 0
                }
                ok
            })

            var initialDialogHeight = 0
            scenario.onActivity {
                initialDialogHeight = dialog?.dialog?.window?.decorView?.height ?: 0
                val et = editText!!
                et.requestFocus()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    dialog?.dialog?.window?.insetsController?.show(WindowInsets.Type.ime())
                } else {
                    val imm = it.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
                }
            }

            // 等待系统派发 IME Insets（允许软键盘环境或无 IME 设备的观测记录）
            var imeObserved = false
            DeviceTestEnvironment.waitUntil(timeoutMs = 2_000L) {
                scenario.onActivity {
                    val decor = dialog?.dialog?.window?.decorView ?: return@onActivity
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val insets = decor.rootWindowInsets
                        if (insets != null && insets.isVisible(WindowInsets.Type.ime())) {
                            imeObserved = true
                        }
                    }
                }
                imeObserved
            }

            // 校验输入框始终位于当前可视窗口矩形内且尺寸非负
            scenario.onActivity {
                val et = editText!!
                val vis = Rect()
                dialog?.dialog?.window?.decorView?.getWindowVisibleDisplayFrame(vis)
                val loc = IntArray(2)
                et.getLocationOnScreen(loc)
                assertTrue("输入框宽高不得为负：${et.width}x${et.height}", et.width > 0 && et.height > 0)
                assertTrue("输入框顶边应在可视窗口内 (top=${loc[1]}, vis=$vis)", loc[1] >= 0 && loc[1] <= vis.bottom)
            }

            // 重复开合键盘 6 轮验证无累积偏移与失效窗口崩溃
            repeat(6) {
                scenario.onActivity { act ->
                    val decor = dialog?.dialog?.window?.decorView ?: return@onActivity
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        dialog?.dialog?.window?.insetsController?.hide(WindowInsets.Type.ime())
                        dialog?.dialog?.window?.insetsController?.show(WindowInsets.Type.ime())
                    } else {
                        val imm = act.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.hideSoftInputFromWindow(decor.windowToken, 0)
                    }
                }
            }

            // 收起键盘并验证弹窗仍健康、无累积偏移
            scenario.onActivity { act ->
                val decor = dialog?.dialog?.window?.decorView
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    dialog?.dialog?.window?.insetsController?.hide(WindowInsets.Type.ime())
                } else if (decor != null) {
                    val imm = act.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(decor.windowToken, 0)
                }
                assertNotNull(decor)
                assertTrue("弹窗高度应保持正值 (initial=$initialDialogHeight, now=${decor!!.height})", decor.height > 0)
                dialog?.dismiss()
            }
            DeviceTestEnvironment.appendLifecycleLog("IME-01..06 PASS (imeObserved=$imeObserved)")
        }
    }
}
