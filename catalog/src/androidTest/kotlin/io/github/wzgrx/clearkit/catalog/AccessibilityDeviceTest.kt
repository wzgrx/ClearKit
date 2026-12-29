package io.github.wzgrx.clearkit.catalog

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.ui.components.ExpandableCard
import io.github.wzgrx.clearkit.ui.components.SearchBar
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CK28-13 真机无障碍语义与触控热区审计测试。
 */
@OptIn(ClearExperimentalApi::class)
@RunWith(AndroidJUnit4::class)
class AccessibilityDeviceTest {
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
    fun searchBarMeets48dpTouchTargetAndExpandableCardExposesStateDescription() {
        composeRule.setContent {
            var expanded by remember { mutableStateOf(false) }
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                Column(Modifier.padding(16.dp)) {
                    SearchBar(hint = "无障碍搜索入口", onClick = {})
                    ExpandableCard(
                        title = "无障碍展开卡片",
                        subtitle = "测试已收起与已展开语义",
                        expanded = expanded,
                        onExpandedChange = { expanded = it },
                    ) {}
                }
            }
        }
        composeRule.waitForIdle()

        val density = composeRule.activity.resources.displayMetrics.density
        val searchBounds = composeRule.onNodeWithText("无障碍搜索入口").fetchSemanticsNode().boundsInRoot
        val searchHeightDp = searchBounds.height / density
        assertTrue("SearchBar 高度必须满足 >=48dp 无障碍触控热区，实得 ${searchHeightDp}dp", searchHeightDp >= 47.5f)

        val collapsedDesc = composeRule.onNodeWithText("无障碍展开卡片").fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.StateDescription)
        assertEquals("已收起", collapsedDesc)

        composeRule.onNodeWithText("无障碍展开卡片").performClick()
        composeRule.waitForIdle()
        val expandedDesc = composeRule.onNodeWithText("无障碍展开卡片").fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.StateDescription)
        assertEquals("已展开", expandedDesc)
    }

    @Test
    fun nonClickableHostToastCapsuleExposesNoClickActionWhileClickableMeets48dp() {
        val colors = clearViewColors(ViewAccent.Teal, dark = false)
        var ownerNonClickable: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
        composeRule.activityRule.scenario.onActivity { act ->
            ownerNonClickable = HostToast.openProgress(act, colors, "不可点击进度胶囊", 0.3f, onTap = null)
        }
        var nonClickRow: View? = null
        assertTrue(DeviceTestEnvironment.waitUntil {
            composeRule.activityRule.scenario.onActivity { act ->
                nonClickRow = findParentRow(act.window.decorView, "不可点击进度胶囊")
            }
            nonClickRow != null
        })
        composeRule.activityRule.scenario.onActivity {
            @Suppress("DEPRECATION")
            val info = AccessibilityNodeInfo.obtain()
            try {
                nonClickRow!!.onInitializeAccessibilityNodeInfo(info)
                assertFalse("无点击动作的进度胶囊不得声明 clickable", info.isClickable)
                assertFalse(
                    "无点击动作的进度胶囊不得暴露 ACTION_CLICK",
                    info.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK },
                )
            } finally {
                @Suppress("DEPRECATION")
                info.recycle()
            }
            ownerNonClickable?.close()
        }

        // 可点击胶囊必须暴露 clickable 且高度 >= 48dp
        var ownerClickable: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
        composeRule.activityRule.scenario.onActivity { act ->
            ownerClickable = HostToast.openProgress(act, colors, "可点击进度胶囊", 0.7f, onTap = {})
        }
        var clickRow: View? = null
        assertTrue(DeviceTestEnvironment.waitUntil {
            composeRule.activityRule.scenario.onActivity { act ->
                clickRow = findParentRow(act.window.decorView, "可点击进度胶囊")
            }
            val r = clickRow
            r != null && r.isClickable && !r.isLayoutRequested && r.height > 0
        })
        composeRule.activityRule.scenario.onActivity { act ->
            val density = act.resources.displayMetrics.density
            val row = clickRow!!
            assertNotNull(row)
            assertTrue("可点击进度胶囊高度必须 >=48dp，实得 ${row.height / density}dp", row.height / density >= 47.5f)
            assertTrue("可点击进度胶囊必须声明 clickable", row.isClickable)
            ownerClickable?.close()
        }
    }

    private fun findParentRow(root: View, snippet: String): View? {
        if (root is TextView && root.text?.toString()?.contains(snippet) == true) {
            return root.parent as? View
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findParentRow(root.getChildAt(i), snippet)?.let { return it }
            }
        }
        return null
    }
}
