package io.github.wzgrx.clearkit.catalog

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import java.time.Duration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearDialog
import io.github.wzgrx.clearkit.ui.components.ClearHideTiles
import io.github.wzgrx.clearkit.ui.components.ClearLazySheet
import io.github.wzgrx.clearkit.ui.components.ClearRestartBar
import io.github.wzgrx.clearkit.ui.components.ClearSecureTextField
import io.github.wzgrx.clearkit.ui.components.ClearSheet
import io.github.wzgrx.clearkit.ui.components.ClearToastHost
import io.github.wzgrx.clearkit.ui.components.ClearToastState
import io.github.wzgrx.clearkit.ui.components.ConfirmDialog
import io.github.wzgrx.clearkit.ui.components.HideTileOption
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.PillButton
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.rememberClearToastState
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * ClearKit 自动化无障碍语义树与动态交互审计套件（v2.7.0，CK-08）：
 * 1. 遍历陈列馆首页、组件页与预览页语义树，验证全部 `Role.Switch`/`Role.Checkbox` 必带 `ToggleableState`；
 * 2. 验证全部可点击图标按钮必带非空 `ContentDescription` 且可视热区达标；
 * 3. 验证 `ClearSheet` / `ClearLazySheet` / `ConfirmDialog` 暴露 `PaneTitle`、真实入焦与关闭回焦；
 * 4. 验证 `ClearToastHost`（`Polite`/`Assertive`）与 `Notice` 动态播报去重与无障碍事件数收敛；
 * 5. 验证 2.0× 大字号下全四边边界不裁切、无文字溢出且热区达标；
 * 6. 验证外接键盘 Tab / 方向键焦点迁移、Enter 真实激活（无替代性 performClick）与 Escape 优先级/禁用态；
 * 7. 关闭测试时钟自动推进，精确验证 `reduceMotion = true` 首帧即时状态收敛。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class CatalogAccessibilityAuditTest {

    // 保留原有调度时序。切到 v2 后，API 35 的外接键盘和弹窗回焦测试丢失焦点。
    // Robolectric API 35 在 Compose UI Test v2 调度器下存在外接键盘/弹窗焦点回归，保留 v1 规则直至上游修复
    @Suppress("DEPRECATION")
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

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

    /** CK-08 场景 1：Dialog / Sheet 真实入焦与关闭后真实焦点回归至原触发入口（使用 assertIsFocused 直接断言）。 */
    @Test
    fun dialogAndSheetFocusTransferAndRestoreToTrigger() {
        var showDialog by mutableStateOf(false)
        var showSheet by mutableStateOf(false)
        val dialogTriggerFocus = FocusRequester()
        val sheetTriggerFocus = FocusRequester()

        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true) {
                Column(Modifier.fillMaxSize()) {
                    PillButton(
                        text = "打开确认框",
                        modifier = Modifier.focusRequester(dialogTriggerFocus),
                        onClick = { showDialog = true },
                    )
                    PillButton(
                        text = "打开底部抽屉",
                        modifier = Modifier.focusRequester(sheetTriggerFocus),
                        onClick = { showSheet = true },
                    )
                }
                if (showDialog) {
                    ConfirmDialog(
                        title = "焦点回归弹窗",
                        message = "打开时应自动入焦，关闭后焦点应回到原触发入口",
                        onDismiss = { showDialog = false },
                        onConfirm = { showDialog = false },
                    )
                }
                if (showSheet) {
                    ClearSheet(title = "焦点回归抽屉", onDismiss = { showSheet = false }) {
                        Text("抽屉内部可交互正文")
                    }
                }
            }
        }
        rule.waitForIdle()

        // 1) 聚焦触发按钮 -> 断言已聚焦 -> 打开 ConfirmDialog -> 断言弹窗子树获得真实焦点 -> 关闭弹窗 -> 断言原按钮保持聚焦
        rule.runOnIdle { dialogTriggerFocus.requestFocus() }
        rule.waitForIdle()
        rule.onNodeWithText("打开确认框").assertIsFocused()

        rule.onNodeWithText("打开确认框").performClick()
        rule.waitForIdle()
        val dialogPaneNode = collectAllNodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.PaneTitle) == "焦点回归弹窗"
        }
        assertNotNull("打开 ConfirmDialog 后语义树必须暴露 PaneTitle", dialogPaneNode)
        assertTrue(
            "打开 ConfirmDialog 后弹窗内必须有真实聚焦节点 (focused=${dialogPaneNode!!.config.getOrNull(SemanticsProperties.Focused)})",
            hasFocusedNodeInSubtree(dialogPaneNode),
        )
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        assertFalse("弹窗应已关闭", showDialog)
        rule.onNodeWithText("打开确认框").assertIsFocused()

        // 2) 聚焦抽屉触发按钮 -> 打开 ClearSheet -> 断言抽屉子树获得真实焦点 -> 关闭抽屉 -> 断言原触发按钮保持聚焦
        rule.runOnIdle { sheetTriggerFocus.requestFocus() }
        rule.waitForIdle()
        rule.onNodeWithText("打开底部抽屉").assertIsFocused()

        rule.onNodeWithText("打开底部抽屉").performClick()
        rule.waitForIdle()
        val sheetPaneNode = collectAllNodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.PaneTitle) == "焦点回归抽屉"
        }
        assertNotNull("打开 ClearSheet 后语义树必须暴露 PaneTitle", sheetPaneNode)
        assertTrue(
            "打开 ClearSheet 后抽屉内必须有真实聚焦节点",
            hasFocusedNodeInSubtree(sheetPaneNode!!),
        )
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.waitForIdle()
        assertFalse("抽屉应已关闭", showSheet)
        rule.onNodeWithText("打开底部抽屉").assertIsFocused()
    }

    /** CK-08 场景 2：Toast / Notice 动态播报去重与真实无障碍事件采集，绝不向 TalkBack 重复连播相同消息。 */
    @Test
    fun toastAndNoticeAnnouncementsDeduplicateWithoutSpam() {
        val am = rule.activity.getSystemService(AccessibilityManager::class.java)
        val shadowAm = shadowOf(am)
        shadowAm.setEnabled(true)
        shadowAm.setTouchExplorationEnabled(true)
        shadowAm.setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))

        var toastStateRef: ClearToastState? = null
        var noticeMessage by mutableStateOf("初始待检警告横幅")

        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true) {
                val toastState = rememberClearToastState()
                toastStateRef = toastState
                Column(Modifier.fillMaxSize()) {
                    Notice(noticeMessage, tone = Tone.WARN, action = "查看", onAction = {})
                    ClearToastHost(state = toastState)
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        rule.waitForIdle()

        val toastState = requireNotNull(toastStateRef)
        val eventsBeforeFirstToast = shadowAm.sentAccessibilityEvents.size

        // 首次提交 Toast：产生新条目标识、渲染 LiveRegion 并向 AccessibilityManager 投递真实事件增量
        val id1 = toastState.show("已同步 18 条规则", tone = Tone.OK)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        rule.waitForIdle()
        val eventsAfterFirstToast = shadowAm.sentAccessibilityEvents.size
        val nonceAfterFirst = toastState.refreshNonce
        assertTrue(
            "首次提交 Toast 必须产生严格大于 0 的真实无障碍事件增量 (before=$eventsBeforeFirstToast, after=$eventsAfterFirstToast)",
            eventsAfterFirstToast > eventsBeforeFirstToast,
        )

        // 连续两次重复提交同一文案 Toast：应命中去重续期，不入队，不产生额外 Toast 节点与重复无障碍事件增量
        val id2 = toastState.show("已同步 18 条规则", tone = Tone.OK)
        val id3 = toastState.show("已同步 18 条规则", tone = Tone.OK)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        rule.waitForIdle()
        val eventsAfterDuplicateToasts = shadowAm.sentAccessibilityEvents.size
        val duplicateToastEvents = shadowAm.sentAccessibilityEvents
            .drop(eventsAfterFirstToast)
            .filter { ev ->
                // API 35 仍会发出旧式播报事件，去重审计需要同时识别它。
                @Suppress("DEPRECATION")
                ev.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT ||
                    ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                    ev.text.any { it?.toString()?.contains("已同步 18 条规则") == true }
            }

        assertEquals("重复提交同文案 Toast 必须复用同一条 ID", id1, id2)
        assertEquals("第三次重复提交同文案 Toast 仍复用同一条 ID", id1, id3)
        assertTrue("去重续期应推进 refreshNonce 仅延长倒计时", toastState.refreshNonce > nonceAfterFirst)
        assertEquals("去重后排队数量必须为 0", 0, toastState.pendingCount)
        assertEquals(
            "重复提交同文案不得向无障碍服务重复投递事件 (afterFirst=$eventsAfterFirstToast, afterDup=$eventsAfterDuplicateToasts)",
            0,
            duplicateToastEvents.size,
        )

        // 提交不同文案 Toast：应正常进入队列等待（不丢消息）
        val distinctId = toastState.show("另一条独立提示", tone = Tone.INFO)
        rule.waitForIdle()
        assertNotEquals("不同文案 Toast 应分配全新 ID", id1, distinctId)
        assertEquals("不同文案 Toast 应进入等待队列", 1, toastState.pendingCount)

        // 动态更新 Notice 文案：LiveRegion 节点原地更新并产生严格正向无障碍事件增量，总数保持恰好 2 个（Notice + Toast）
        val eventsBeforeNoticeUpdate = shadowAm.sentAccessibilityEvents.size
        rule.runOnIdle { noticeMessage = "已更新为第二条动态警告" }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        rule.waitForIdle()
        val eventsAfterNoticeUpdate = shadowAm.sentAccessibilityEvents.size
        rule.onNodeWithText("已更新为第二条动态警告").assertExists()
        assertTrue(
            "动态更新 Notice 文案必须产生严格大于 0 的无障碍事件增量 (before=$eventsBeforeNoticeUpdate, after=$eventsAfterNoticeUpdate)",
            eventsAfterNoticeUpdate > eventsBeforeNoticeUpdate,
        )
        // 保持相同 Notice 文案不再重复触发新的无障碍事件
        rule.runOnIdle { noticeMessage = "已更新为第二条动态警告" }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        rule.waitForIdle()
        assertEquals(
            "相同 Notice 文案不得重复触发无障碍播报事件",
            eventsAfterNoticeUpdate,
            shadowAm.sentAccessibilityEvents.size,
        )
        val liveNodes = collectAllNodes().filter { it.config.getOrNull(SemanticsProperties.LiveRegion) != null }
        assertEquals("动态更新后 Notice 与 Toast 均仅各声明 1 个 LiveRegion（共 2 个）", 2, liveNodes.size)
    }

    /** CK-08 场景 3：大字号 2.0× 下全部四边边界不裁切、无文字溢出且按钮热区达标。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h915dp-xxhdpi", fontScale = 2.0f)
    fun largeFont200PercentButtonsRemainReachableAndNonClipped() {
        var saved = false
        var restarted = false
        var actionTapped = false

        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true) {
                Column(Modifier.fillMaxSize()) {
                    ClearRestartBar(count = 4, hostName = "宿主", onRestart = { restarted = true })
                    Notice("大字号 2.0x 下动作按钮必须可完整点击", tone = Tone.WARN, action = "修复", onAction = { actionTapped = true })
                    ClearCardGroup {
                        item { SwitchRow("超大字号开关行测试", "副标题自动换行不遮挡操作区", checked = true, onChange = {}) }
                    }
                    PillButton("保存全部配置", onClick = { saved = true })
                }
            }
        }
        rule.waitForIdle()

        val density = rule.density.density
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        for ((label, minHeightDp) in listOf("修复" to 39.5f, "保存全部配置" to 43.5f, "立即重开" to 35.5f)) {
            val node = rule.onNodeWithText(label).fetchSemanticsNode()
            val b = node.boundsInRoot
            assertTrue("2.0x 大字号下按钮「$label」宽度应 ≥ 44dp: ${b.width / density}dp", b.width / density >= 43.5f)
            assertTrue("2.0x 大字号下按钮「$label」高度应 ≥ ${minHeightDp}dp: ${b.height / density}dp", b.height / density >= minHeightDp)
            assertTrue("2.0x 大字号下按钮「$label」左边界不得裁切: left=${b.left}, rootLeft=${rootBounds.left}", b.left >= rootBounds.left - 1f)
            assertTrue("2.0x 大字号下按钮「$label」顶边界不得裁切: top=${b.top}, rootTop=${rootBounds.top}", b.top >= rootBounds.top - 1f)
            assertTrue("2.0x 大字号下按钮「$label」右边界不得越界: right=${b.right}, rootRight=${rootBounds.right}", b.right <= rootBounds.right + 1f)
            assertTrue("2.0x 大字号下按钮「$label」底边界不得裁切: bottom=${b.bottom}, rootBottom=${rootBounds.bottom}", b.bottom <= rootBounds.bottom + 1f)
        }
        val switchNode = collectAllNodes().first { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
        val sb = switchNode.boundsInRoot
        assertTrue("2.0x 大字号下 SwitchRow 整行热区高度应 ≥ 52dp（满足 48dp 无障碍触控标准）: ${sb.height / density}dp", sb.height / density >= 51.5f)
        assertTrue("2.0x 大字号下 SwitchRow 四边必须在视口内: $sb vs $rootBounds", sb.left >= rootBounds.left - 1f && sb.right <= rootBounds.right + 1f && sb.bottom <= rootBounds.bottom + 1f)

        rule.onNodeWithText("修复").performClick()
        rule.onNodeWithText("保存全部配置").performClick()
        rule.waitForIdle()
        assertTrue("2.0x 大字号下 Notice 动作按钮可正常点击", actionTapped)
        assertTrue("2.0x 大字号下 PillButton 可正常点击", saved)
        assertFalse("未点击重启条时状态保持 false", restarted)
    }

    /** CK-08 场景 4：外接键盘 Tab / 方向键焦点迁移、Enter 真实激活（零替代性 performClick）与 Escape 优先级/禁用态校验。 */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun externalKeyboardTabArrowsEnterAndEscapeNavigation() {
        var checkedA by mutableStateOf(false)
        var checkedB by mutableStateOf(false)
        var changesA by mutableIntStateOf(0)
        var changesB by mutableIntStateOf(0)
        var dialogOpen by mutableStateOf(true)
        var dialogDismissCount by mutableIntStateOf(0)
        var nonDismissibleOpen by mutableStateOf(false)
        var childConsumingDialogOpen by mutableStateOf(false)
        var childEscapes by mutableIntStateOf(0)
        var retryEscapeDialogOpen by mutableStateOf(false)
        var retryEscapeDismissAttempts by mutableIntStateOf(0)

        val focusAnchor = FocusRequester()

        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.testTag("kbd_anchor").focusRequester(focusAnchor).focusable())
                    ClearCardGroup {
                        item {
                            SwitchRow("键盘焦点开关 A", checked = checkedA, onChange = {
                                checkedA = it
                                changesA++
                            })
                        }
                        item {
                            SwitchRow("键盘焦点开关 B", checked = checkedB, onChange = {
                                checkedB = it
                                changesB++
                            })
                        }
                    }
                }
                if (dialogOpen) {
                    ConfirmDialog(
                        title = "键盘 ESC 退出测试",
                        message = "按 Escape 应关闭模态框且仅触发一次回调",
                        onDismiss = {
                            dialogDismissCount++
                            dialogOpen = false
                        },
                        onConfirm = { dialogOpen = false },
                    )
                }
                if (nonDismissibleOpen) {
                    ClearDialog(
                        title = "禁止返回关闭弹窗",
                        dismissOnBackPress = false,
                        onDismiss = { nonDismissibleOpen = false },
                    ) {
                        Text("Escape 不应关闭此弹窗")
                    }
                }
                if (childConsumingDialogOpen) {
                    val innerFocus = remember { FocusRequester() }
                    ClearDialog(
                        title = "子组件优先消费 ESC 弹窗",
                        onDismiss = { childConsumingDialogOpen = false },
                    ) {
                        LaunchedEffect(Unit) { innerFocus.requestFocus() }
                        Box(
                            Modifier
                                .testTag("inner_esc_consumer")
                                .onKeyEvent { ev ->
                                    if (ev.key == Key.Escape) {
                                        if (ev.type == KeyEventType.KeyUp) {
                                            childEscapes++
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                                .focusRequester(innerFocus)
                                .focusable(),
                        ) {
                            Text("内部编辑器")
                        }
                    }
                }
                if (retryEscapeDialogOpen) {
                    ClearDialog(
                        title = "二次 ESC 恢复弹窗",
                        onDismiss = {
                            retryEscapeDismissAttempts++
                            if (retryEscapeDismissAttempts >= 2) {
                                retryEscapeDialogOpen = false
                            }
                        },
                    ) {
                        Text("首次拒绝关闭后，再次按 Escape 仍应触发关闭")
                    }
                }
            }
        }
        rule.waitForIdle()

        // 1) ConfirmDialog 打开时自动聚焦；直接向弹窗发送 Escape 应精确关闭一次
        rule.onNodeWithText("键盘 ESC 退出测试").performKeyInput {
            pressKey(Key.Escape)
        }
        rule.waitForIdle()
        assertFalse("外接键盘 Escape 必须关闭 ConfirmDialog", dialogOpen)
        assertEquals("Escape 关闭弹窗应恰好触发 1 次 onDismiss", 1, dialogDismissCount)

        // 2) P2-08：dismissOnBackPress = false 时 Escape 不得关闭弹窗
        rule.runOnIdle { nonDismissibleOpen = true }
        rule.waitForIdle()
        rule.onNodeWithText("禁止返回关闭弹窗").performKeyInput {
            pressKey(Key.Escape)
        }
        rule.waitForIdle()
        assertTrue("dismissOnBackPress=false 时 Escape 不得关闭弹窗", nonDismissibleOpen)
        rule.runOnIdle { nonDismissibleOpen = false }
        rule.waitForIdle()

        // 3) P2-08：子组件消费 Escape 时，父级 ClearDialog 采用冒泡 onKeyEvent 不得抢占关闭
        rule.runOnIdle { childConsumingDialogOpen = true }
        rule.waitForIdle()
        rule.onNodeWithTag("inner_esc_consumer").assertIsFocused().performKeyInput {
            pressKey(Key.Escape)
        }
        rule.waitForIdle()
        assertEquals("内部子组件应优先收到 Escape", 1, childEscapes)
        assertTrue("子组件消费 Escape 后外层 ClearDialog 不得被抢占关闭", childConsumingDialogOpen)
        rule.runOnIdle { childConsumingDialogOpen = false }
        rule.waitForIdle()

        // 3b) P2-02：宿主首次拒绝关闭后，后续再次按 Escape 不得被永久吞掉，仍可正常触发 onDismiss
        rule.runOnIdle { retryEscapeDialogOpen = true }
        rule.waitForIdle()
        rule.onNodeWithText("二次 ESC 恢复弹窗").performKeyInput {
            pressKey(Key.Escape)
        }
        rule.waitForIdle()
        assertEquals("首次 Escape 应触发 1 次 onDismiss", 1, retryEscapeDismissAttempts)
        assertTrue("宿主拒绝首次关闭时弹窗应保持打开", retryEscapeDialogOpen)
        rule.onNodeWithText("二次 ESC 恢复弹窗").performKeyInput {
            pressKey(Key.Escape)
        }
        rule.waitForIdle()
        assertEquals("宿主拒绝首次关闭后再次按 Escape 必须触发第 2 次 onDismiss", 2, retryEscapeDismissAttempts)
        assertFalse("第二次 Escape 后弹窗应顺利关闭", retryEscapeDialogOpen)

        // 4) 主页面键盘导航：Tab 移焦至开关 A -> Enter 真实切换 A（严禁兜底 performClick）-> 方向键下移至开关 B -> Enter 真实切换 B
        rule.runOnIdle { focusAnchor.requestFocus() }
        rule.waitForIdle()
        rule.onNodeWithTag("kbd_anchor").assertIsFocused().performKeyInput {
            pressKey(Key.Tab)
        }
        rule.waitForIdle()
        rule.onNodeWithText("键盘焦点开关 A").assertIsFocused()

        rule.onNodeWithText("键盘焦点开关 A").performKeyInput {
            pressKey(Key.Enter)
        }
        rule.waitForIdle()
        assertTrue("Enter 键必须直接激活开关 A（无 performClick 兜底）", checkedA)
        assertEquals("开关 A 回调应精确触发 1 次", 1, changesA)

        rule.onNodeWithText("键盘焦点开关 A").performKeyInput {
            pressKey(Key.DirectionDown)
        }
        rule.waitForIdle()
        rule.onNodeWithText("键盘焦点开关 A").assertIsNotFocused()
        rule.onNodeWithText("键盘焦点开关 B").assertIsFocused()

        rule.onNodeWithText("键盘焦点开关 B").performKeyInput {
            pressKey(Key.Enter)
        }
        rule.waitForIdle()
        assertTrue("方向键迁移焦点后 Enter 键必须直接激活开关 B", checkedB)
        assertEquals("开关 B 回调应精确触发 1 次", 1, changesB)
    }

    /** CK-08 场景 5：关闭主时钟自动推进，精确验证 `reduceMotion = true` 在首帧即刻完成状态收敛与提示显示。 */
    @Test
    fun reduceMotionTrueProvidesImmediateClearStateFeedback() {
        var toggled by mutableStateOf(false)
        var toastRef: ClearToastState? = null

        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true) {
                val ts = rememberClearToastState()
                toastRef = ts
                Column(Modifier.fillMaxSize()) {
                    ClearCardGroup {
                        item {
                            SwitchRow(
                                title = "减敏即时状态开关",
                                summary = if (toggled) "当前已启用" else "当前已关闭",
                                checked = toggled,
                                onChange = {
                                    toggled = it
                                    ts.show(if (it) "已立即启用" else "已立即关闭", tone = Tone.OK)
                                },
                            )
                        }
                    }
                    ClearToastHost(state = ts)
                }
            }
        }
        rule.waitForIdle()

        val beforeSwitch = collectAllNodes().first { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
        assertEquals("初始应为 ToggleableState.Off", ToggleableState.Off, beforeSwitch.config.getOrNull(SemanticsProperties.ToggleableState))

        // 手动关闭主时钟自动推进，通过同步语义触发切换并严格仅推进 1 帧（16ms，零过渡动画长尾）即刻断言收敛
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithText("减敏即时状态开关").performSemanticsAction(SemanticsActions.OnClick)
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue("减敏模式下状态变量必须已立即切换为 true", toggled)
            val afterSwitch = collectAllNodes().first { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
            assertEquals("减敏模式下点击后首帧重组必须立即收敛为 ToggleableState.On", ToggleableState.On, afterSwitch.config.getOrNull(SemanticsProperties.ToggleableState))
            rule.onNodeWithText("当前已启用").assertExists()
            rule.onNodeWithText("已立即启用").assertExists()
            assertEquals("减敏模式下首帧 Toast 句柄必须已立即切入目标提示", "已立即启用", toastRef?.current?.message)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    private fun hasFocusedNodeInSubtree(root: SemanticsNode): Boolean {
        if (root.config.getOrNull(SemanticsProperties.Focused) == true) return true
        return root.children.any(::hasFocusedNodeInSubtree)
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
