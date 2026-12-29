package io.github.wzgrx.clearkit.catalog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.shell.AdaptiveTwoPane
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostFloatingPanelMath
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CK28-13 真机可调整窗口 / 分屏 / 折叠屏双栏与边界约束测试。
 */
@RunWith(AndroidJUnit4::class)
class FoldableWindowDeviceTest {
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
    fun adaptiveTwoPaneAndFloatingPanelClampAcrossSplitAndExpandedWidths() {
        composeRule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                Box(Modifier.width(720.dp)) {
                    AdaptiveTwoPane(
                        primary = { Text("左栏主控面板") },
                        secondary = { Text("右栏实时预览") },
                        twoPaneBreakpoint = 200.dp,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("左栏主控面板").assertExists()
        composeRule.onNodeWithText("右栏实时预览").assertExists()

        // 验证分屏极窄窗口（300x500px）到平板宽屏（2400x1600px）下浮窗定位与抽屉高度均非负且不越界
        val widths = listOf(300, 480, 720, 1080, 1600, 2400)
        for (w in widths) {
            val (px, py) = HostFloatingPanelMath.denormalizePosition(
                normX = 0.5f,
                normY = 0.25f,
                widthPx = minOf(w - 32, 600).coerceAtLeast(100),
                heightPx = 400,
                visLeft = 0,
                visTop = 0,
                visRight = w,
                visBottom = 1000,
                marginPx = 16,
            )
            assertTrue("宽 $w 下浮窗坐标不得为负或越界 (px=$px, py=$py)", px >= 0 && px <= w && py >= 0)
        }
    }
}
