package io.github.wzgrx.clearkit.catalog

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import io.github.wzgrx.clearkit.ui.components.ClearHideTiles
import io.github.wzgrx.clearkit.ui.components.ClearLazySheet
import io.github.wzgrx.clearkit.ui.components.ClearRestartBar
import io.github.wzgrx.clearkit.ui.components.ClearSecureTextField
import io.github.wzgrx.clearkit.ui.components.ClearSheet
import io.github.wzgrx.clearkit.ui.components.ClearToastHost
import io.github.wzgrx.clearkit.ui.components.ConfirmDialog
import io.github.wzgrx.clearkit.ui.components.HideTileOption
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.rememberClearToastState
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ClearKit 自动化无障碍语义树审计套件（v2.5.0）：
 * 1. 遍历陈列馆首页与组件页语义树，验证全部 `Role.Switch`/`Role.Checkbox` 必带 `ToggleableState`；
 * 2. 验证全部可点击图标按钮必带非空 `ContentDescription` 且可视热区达标；
 * 3. 验证 `ClearSheet` / `ClearLazySheet` / `ConfirmDialog` 暴露 `PaneTitle`；
 * 4. 验证 `ClearToastHost`（`Polite`/`Assertive`）与 `ClearRestartBar` 暴露 `LiveRegion`；
 * 5. 验证 `ClearSecureTextField` 显隐切换按钮热区 ≥ 44dp 且带语义标签，`ClearHideTiles` 暴露复选状态。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class CatalogAccessibilityAuditTest {

    @Suppress("DEPRECATION")
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun catalogHomeAndComponentsPagesPassSemanticsAudit() {
        rule.setContent {
            CatalogApp(initialDark = false, initialAccent = CatalogAccentPreset.TEAL, initialAdaptive = true)
        }
        rule.waitForIdle()
        auditCurrentTree("HomeTab")

        rule.onNodeWithText("组件").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("组件库").assertExists()
        auditCurrentTree("ComponentsTab")

        rule.onNodeWithText("预览").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("实物预览引擎").assertExists()
        auditCurrentTree("PreviewTab")
    }

    @Test
    fun sheetLazySheetAndDialogExposePaneTitleAndCloseSemantics() {
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                ClearSheet(title = "审计抽屉标题", onDismiss = {}) {
                    Text("抽屉正文")
                }
            }
        }
        rule.waitForIdle()
        val sheetNodes = collectAllNodes()
        assertTrue(
            "ClearSheet 必须声明 PaneTitle",
            sheetNodes.any { it.config.getOrNull(SemanticsProperties.PaneTitle) == "审计抽屉标题" },
        )
        val closeBounds = rule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot
        val density = rule.density.density
        assertTrue("ClearSheet 关闭按钮热区应 ≥ 44dp", closeBounds.width / density >= 43.5f && closeBounds.height / density >= 43.5f)
    }

    @Test
    fun lazySheetExposesPaneTitle() {
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                ClearLazySheet(title = "虚拟化抽屉标题", onDismiss = {}) {
                    item { Text("第 1 项") }
                }
            }
        }
        rule.waitForIdle()
        val nodes = collectAllNodes()
        assertTrue(
            "ClearLazySheet 必须声明 PaneTitle",
            nodes.any { it.config.getOrNull(SemanticsProperties.PaneTitle) == "虚拟化抽屉标题" },
        )
    }

    @Test
    fun confirmDialogExposesPaneTitle() {
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                ConfirmDialog(
                    title = "高危操作确认",
                    message = "确认继续执行？",
                    onDismiss = {},
                    onConfirm = {},
                )
            }
        }
        rule.waitForIdle()
        val nodes = collectAllNodes()
        assertTrue(
            "ConfirmDialog 必须通过 ClearDialog 声明 PaneTitle",
            nodes.any { it.config.getOrNull(SemanticsProperties.PaneTitle) == "高危操作确认" },
        )
    }

    @Test
    fun toastHostAndRestartBarExposeLiveRegionModes() {
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                val toastState = rememberClearToastState()
                var initialized by remember { mutableStateOf(false) }
                if (!initialized) {
                    initialized = true
                    toastState.show("发生异常", tone = Tone.DANGER)
                }
                ClearToastHost(state = toastState)
                ClearRestartBar(count = 2, onRestart = {})
            }
        }
        rule.waitForIdle()
        val nodes = collectAllNodes()
        val liveModes = nodes.mapNotNull { it.config.getOrNull(SemanticsProperties.LiveRegion) }
        assertTrue("DANGER Toast 应升级为 Assertive LiveRegion", LiveRegionMode.Assertive in liveModes)
        assertTrue("ClearRestartBar 应声明 Polite LiveRegion", LiveRegionMode.Polite in liveModes)
    }

    @Test
    fun secureTextFieldAndHideTilesMeetAccessibilityRequirements() {
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                val state = rememberTextFieldState("token_123")
                ClearSecureTextField(state = state, label = { Text("凭证") })
                ClearHideTiles(
                    title = "隐藏项",
                    options = listOf(HideTileOption("a", "开屏广告"), HideTileOption("b", "主页", locked = true)),
                    hiddenIds = setOf("a"),
                    onToggle = {},
                    onRestoreAll = {},
                )
            }
        }
        rule.waitForIdle()
        val toggleNode = rule.onNodeWithContentDescription("显示密文").fetchSemanticsNode()
        val density = rule.density.density
        assertTrue(
            "ClearSecureTextField 眼形开关热区应 ≥ 44dp",
            toggleNode.boundsInRoot.width / density >= 43.5f && toggleNode.boundsInRoot.height / density >= 43.5f,
        )
        assertTrue(rule.onAllNodesWithText("开屏广告").fetchSemanticsNodes().isNotEmpty())
        val hideNodes = collectAllNodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Checkbox }
        assertEquals("应包含 2 个 Checkbox 语义的隐藏芯片", 2, hideNodes.size)
        for (node in hideNodes) {
            assertNotNull("ClearHideTile 必带 ToggleableState", node.config.getOrNull(SemanticsProperties.ToggleableState))
            assertNotNull("ClearHideTile 必带 StateDescription", node.config.getOrNull(SemanticsProperties.StateDescription))
        }
    }

    private fun auditCurrentTree(screenName: String) {
        val nodes = collectAllNodes()
        assertTrue("$screenName 语义树不应为空", nodes.isNotEmpty())
        val density = rule.density.density
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot

        var switchOrCheckboxCount = 0
        for (node in nodes) {
            val role = node.config.getOrNull(SemanticsProperties.Role)
            if (role == Role.Switch || role == Role.Checkbox) {
                switchOrCheckboxCount++
                assertNotNull(
                    "$screenName 发现缺少 ToggleableState 的 $role 节点 (bounds=${node.boundsInRoot})",
                    node.config.getOrNull(SemanticsProperties.ToggleableState),
                )
            }

            val hasClick = node.config.getOrNull(SemanticsActions.OnClick) != null
            if (hasClick && role == Role.Button) {
                val hasText = hasSubtreeText(node)
                val desc = collectSubtreeDescriptions(node)
                assertTrue(
                    "$screenName 发现缺少可读文案/ContentDescription 的按钮节点 (bounds=${node.boundsInRoot})",
                    hasText || desc.isNotEmpty(),
                )
                // 对完全处于视口内的纯图标按钮验证触控热区 ≥ 36dp
                val b = node.boundsInRoot
                val fullyInsideViewport = b.top >= rootBounds.top + 4f &&
                    b.bottom <= rootBounds.bottom - 4f &&
                    b.left >= rootBounds.left + 4f &&
                    b.right <= rootBounds.right - 4f
                if (!hasText && fullyInsideViewport && b.width > 0f && b.height > 0f) {
                    val wDp = b.width / density
                    val hDp = b.height / density
                    assertTrue(
                        "$screenName 纯图标按钮($desc) 热区过小: ${wDp}x${hDp}dp",
                        wDp >= 35.5f && hDp >= 35.5f,
                    )
                }
            }
        }
        if (screenName == "HomeTab") {
            assertTrue("首页至少应审计到 5 个开关节点，实得 $switchOrCheckboxCount", switchOrCheckboxCount >= 5)
        }
    }

    private fun collectAllNodes(): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            out += node
            node.children.forEach(::walk)
        }
        rule.onAllNodes(isRoot(), useUnmergedTree = false).fetchSemanticsNodes().forEach(::walk)
        return out
    }

    private fun hasSubtreeText(node: SemanticsNode): Boolean {
        val texts = node.config.getOrNull(SemanticsProperties.Text)
        if (!texts.isNullOrEmpty() && texts.any { it.text.isNotBlank() }) return true
        val editable = node.config.getOrNull(SemanticsProperties.EditableText)
        if (editable != null && editable.text.isNotBlank()) return true
        return node.children.any(::hasSubtreeText)
    }

    private fun collectSubtreeDescriptions(node: SemanticsNode): List<String> {
        val out = ArrayList<String>()
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.filter { it.isNotBlank() }?.let(out::addAll)
        node.children.forEach { out.addAll(collectSubtreeDescriptions(it)) }
        return out
    }
}
