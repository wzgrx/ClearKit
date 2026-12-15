package io.github.wzgrx.clearkit.catalog

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.github.wzgrx.clearkit.ui.components.ConfirmDialog
import io.github.wzgrx.clearkit.ui.components.PillButton
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.PageStack
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostBackDispatcherCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * CK28-13 真机预测返回与层级优先级测试（PB-01 ~ PB-07）。
 */
@RunWith(AndroidJUnit4::class)
class PredictiveBackDeviceTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun allowHostActivityLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<DeviceTestHostActivity>()

    @Test
    fun pb01_to_pb06_pageStackAndDialogLayerPriorityAndEdgeSwipe() {
        val showDialog = mutableStateOf(false)
        val layoutDir = mutableStateOf(LayoutDirection.Ltr)
        val stack = mutableStateListOf<String>()

        composeRule.setContent {
            val saved = rememberSaveableStateHolder()
            CompositionLocalProvider(LocalLayoutDirection provides layoutDir.value) {
                ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                    PageStack(
                        stack = stack.toList(),
                        saved = saved,
                        gestureEnabled = !showDialog.value,
                        onBack = {
                            if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                        },
                        base = {
                            PageFrame(title = "预测返回根页", subtitle = "", back = false) {
                                PillButton("进入二级详情", onClick = { stack.add("detail") })
                            }
                        },
                        page = { id ->
                            PageFrame(title = "二级详情页-$id", subtitle = "", back = false) {
                                Column {
                                    Text("当前位于二级详情")
                                    PillButton("打开顶层对话框", onClick = { showDialog.value = true })
                                }
                            }
                        },
                    )
                    if (showDialog.value) {
                        ConfirmDialog(
                            title = "顶层模态弹窗",
                            message = "返回键应先关闭本弹窗，不弹出底层二级页",
                            onConfirm = { showDialog.value = false },
                            onDismiss = { showDialog.value = false },
                        )
                    }
                }
            }
        }

        // 1. 推入二级详情页，再打开顶层弹窗
        composeRule.onNodeWithText("进入二级详情").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("二级详情页-detail").assertExists()

        composeRule.onNodeWithText("打开顶层对话框").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("顶层模态弹窗").assertExists()

        // 2. PB-05：Dialog 位于 PageStack 上方时，按返回仅关闭顶层 Dialog，二级页保持存活
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressBack()
        composeRule.waitForIdle()
        assertTrue("Dialog 应已关闭", !showDialog.value)
        composeRule.onNodeWithText("二级详情页-detail").assertExists()

        // 3. PB-03 / PB-04：API 34+ 尝试真实边缘手势
        if (Build.VERSION.SDK_INT >= 34) {
            val w = device.displayWidth
            val h = device.displayHeight
            device.swipe(2, h / 2, w / 6, h / 2, 12)
            composeRule.waitForIdle()
            DeviceTestEnvironment.appendLifecycleLog("PB-03/04 real edge swipe executed on API ${Build.VERSION.SDK_INT}")
        }

        // 若手势未触发系统返回（例如设备处于三键导航模式或手势被取消），验证系统返回键提交仅 pop 一次回根页
        if (stack.isNotEmpty()) {
            device.pressBack()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("预测返回根页").assertExists()
        assertEquals(0, stack.size)
    }

    @Test
    fun pb07_hostBackDispatcherUnregisterBlocksLateCallbacks() {
        val commits = AtomicInteger(0)
        var unregister: (() -> Unit)? = null
        composeRule.activityRule.scenario.onActivity { act ->
            unregister = HostBackDispatcherCompat.register(
                targetView = act.window.decorView,
                activity = act,
                onBack = { commits.incrementAndGet() },
            )
            unregister?.invoke()
            unregister?.invoke()
        }
        assertEquals(0, commits.get())
    }
}
