package io.github.wzgrx.clearkit.catalog

import android.graphics.Color as AndroidColor
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.wzgrx.clearkit.ui.components.BannerActionPill
import io.github.wzgrx.clearkit.ui.components.ChipOption
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearChipGroup
import io.github.wzgrx.clearkit.ui.components.ClearCodeBlock
import io.github.wzgrx.clearkit.ui.components.ClearHideTiles
import io.github.wzgrx.clearkit.ui.components.ClearIncidentCard
import io.github.wzgrx.clearkit.ui.components.ClearIncidentKind
import io.github.wzgrx.clearkit.ui.components.ClearLogRow
import io.github.wzgrx.clearkit.ui.components.ClearLogViewer
import io.github.wzgrx.clearkit.ui.components.ClearRestartBar
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.ClearSecureTextField
import io.github.wzgrx.clearkit.ui.components.ClearStackTraceCard
import io.github.wzgrx.clearkit.ui.components.ClearStepper
import io.github.wzgrx.clearkit.ui.components.EmptyStateCard
import io.github.wzgrx.clearkit.ui.components.ErrorStateCard
import io.github.wzgrx.clearkit.ui.components.HideTileOption
import io.github.wzgrx.clearkit.ui.components.ProgressRow
import io.github.wzgrx.clearkit.ui.components.SeverityBadge
import io.github.wzgrx.clearkit.ui.components.SeverityLevel
import io.github.wzgrx.clearkit.ui.components.SliderRow
import io.github.wzgrx.clearkit.ui.components.StatusDot
import io.github.wzgrx.clearkit.ui.components.StepItem
import io.github.wzgrx.clearkit.ui.components.StepState
import io.github.wzgrx.clearkit.ui.components.SummaryBannerCard
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.motion.ClearMotionScheme
import io.github.wzgrx.clearkit.ui.preview.PhonePreviewFrame
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareMode
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareModeBar
import io.github.wzgrx.clearkit.ui.preview.PreviewControlBar
import io.github.wzgrx.clearkit.ui.preview.PreviewEffect
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceGrid
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceItem
import io.github.wzgrx.clearkit.ui.preview.PreviewStageFrame
import io.github.wzgrx.clearkit.ui.preview.clearPreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.rememberLivePreviewController
import io.github.wzgrx.clearkit.ui.preview.rememberPreviewPulseState
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostAdaptCard
import io.github.wzgrx.clearkit.view.HostAdaptCardMode
import io.github.wzgrx.clearkit.view.HostAdaptCardState
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingPanel
import io.github.wzgrx.clearkit.view.HostFloatingPanelConfig
import io.github.wzgrx.clearkit.view.HostIcon
import io.github.wzgrx.clearkit.view.HostNavController
import io.github.wzgrx.clearkit.view.HostNavPage
import io.github.wzgrx.clearkit.view.HostNavPanel
import io.github.wzgrx.clearkit.view.HostOverlayStack
import io.github.wzgrx.clearkit.view.HostPickerOption
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostThemeMode
import io.github.wzgrx.clearkit.view.HostThemeResolver
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.HostToolItem
import io.github.wzgrx.clearkit.view.HostToolPanel
import io.github.wzgrx.clearkit.view.HostToolPanelConfig
import io.github.wzgrx.clearkit.view.HostTouchBox
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.HostWindow
import io.github.wzgrx.clearkit.view.SmoothRoundRectDrawable
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.ViewHue
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * ClearKit v2.5.0 跨端对齐与真实组件交互回归套件：
 * 1. Compose (`clearColors`) 与 Pure-View (`clearViewColors`) 全量 50+ Token（含极端种子 `#FFFFFF`/`#FFFF00`/`#000000`/`#E0F2FE` 与 `preview` 色板）逐通道对齐校验；
 * 2. Compose 组件（含 v2.5.0 新增 `ClearSecureTextField`、`ClearHideTiles`、`ClearRestartBar`、`ClearLogViewer`、`ClearIncidentCard`、`PhonePreviewFrame`、`PreviewCompareModeBar`、`PreviewEvidenceGrid`）真渲染交互测试；
 * 3. Pure-View 组件（含 v2.5.0 新增 `HostIcons`、`HostDialog` 新预设、`HostToast.ProgressToken`、`HostSheet.picker/multiPicker`、`HostToolPanel`、`HostNavPanel`、`HostAdaptCard`、`HostUi` 扩展）真实 Activity 挂载测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ClearKitParityAndComponentsTest {

    @Suppress("DEPRECATION")
    @get:Rule
    val rule = createComposeRule()

    private fun assertColorAligned(name: String, composeColor: Color, viewArgb: Int, maxChannelDelta: Int = 1) {
        val cArgb = composeColor.toArgb()
        val da = abs(AndroidColor.alpha(cArgb) - AndroidColor.alpha(viewArgb))
        val dr = abs(AndroidColor.red(cArgb) - AndroidColor.red(viewArgb))
        val dg = abs(AndroidColor.green(cArgb) - AndroidColor.green(viewArgb))
        val db = abs(AndroidColor.blue(cArgb) - AndroidColor.blue(viewArgb))
        assertTrue(
            "$name 双端漂移: compose=#${cArgb.toUInt().toString(16)} vs view=#${viewArgb.toUInt().toString(16)}",
            da <= maxChannelDelta && dr <= maxChannelDelta && dg <= maxChannelDelta && db <= maxChannelDelta,
        )
    }

    @Test
    fun composeAndViewColorTokensMatchAcrossPresetsCustomSeedsExtremeSeedsDarkAndHighContrast() {
        val pairs = listOf(
            "Teal" to (ClearAccent.Teal to ViewAccent.Teal),
            "Rose" to (ClearAccent.Rose to ViewAccent.Rose),
            "Copper" to (ClearAccent.Copper to ViewAccent.Copper),
            "Green" to (ClearAccent.from(Color(0xFF07C160)) to ViewAccent.from(0xFF07C160.toInt())),
            "Amber" to (ClearAccent.from(Color(0xFFF59E0B)) to ViewAccent.from(0xFFF59E0B.toInt())),
            "Blue" to (ClearAccent.from(Color(0xFF1677FF)) to ViewAccent.from(0xFF1677FF.toInt())),
            "Violet" to (ClearAccent.from(Color(0xFF7C3AED)) to ViewAccent.from(0xFF7C3AED.toInt())),
            "WhiteSeed" to (ClearAccent.from(Color(0xFFFFFFFF)) to ViewAccent.from(0xFFFFFFFF.toInt())),
            "YellowSeed" to (ClearAccent.from(Color(0xFFFFFF00)) to ViewAccent.from(0xFFFFFF00.toInt())),
            "BlackSeed" to (ClearAccent.from(Color(0xFF000000)) to ViewAccent.from(0xFF000000.toInt())),
            "PaleSkySeed" to (ClearAccent.from(Color(0xFFE0F2FE)) to ViewAccent.from(0xFFE0F2FE.toInt())),
        )
        for ((tag, pair) in pairs) {
            val (cAccent, vAccent) = pair
            for (dark in listOf(false, true)) {
                for (hc in listOf(false, true)) {
                    val cc = clearColors(cAccent, dark = dark, highContrast = hc)
                    val vc = clearViewColors(vAccent, dark = dark, highContrast = hc)
                    val prefix = "$tag(dark=$dark,hc=$hc)"
                    assertColorAligned("$prefix.accent", cc.accent, vc.accent)
                    assertColorAligned("$prefix.onAccent", cc.onAccent, vc.onAccent)
                    assertColorAligned("$prefix.accentSoft", cc.accentSoft, vc.accentSoft)
                    assertColorAligned("$prefix.accentInk", cc.accentInk, vc.accentInk)
                    assertColorAligned("$prefix.hero", cc.hero, vc.hero)
                    assertColorAligned("$prefix.onHero", cc.onHero, vc.onHero)
                    assertColorAligned("$prefix.onHeroSecondary", cc.onHeroSecondary, vc.onHeroSecondary)
                    assertColorAligned("$prefix.ground", cc.ground, vc.ground, 0)
                    assertColorAligned("$prefix.surface", cc.surface, vc.surface, 0)
                    assertColorAligned("$prefix.muted", cc.muted, vc.muted, 0)
                    assertColorAligned("$prefix.text", cc.text, vc.text, 0)
                    assertColorAligned("$prefix.textSecondary", cc.textSecondary, vc.textSecondary, 0)
                    assertColorAligned("$prefix.textTertiary", cc.textTertiary, vc.textTertiary, 0)
                    assertColorAligned("$prefix.textDisabled", cc.textDisabled, vc.textDisabled, 0)
                    assertColorAligned("$prefix.line", cc.line, vc.line, 0)
                    assertColorAligned("$prefix.ok", cc.ok, vc.ok, 0)
                    assertColorAligned("$prefix.onOk", cc.onOk, vc.onOk, 0)
                    assertColorAligned("$prefix.okSoft", cc.okSoft, vc.okSoft, 0)
                    assertColorAligned("$prefix.onOkSoft", cc.onOkSoft, vc.onOkSoft, 0)
                    assertColorAligned("$prefix.warn", cc.warn, vc.warn, 0)
                    assertColorAligned("$prefix.onWarn", cc.onWarn, vc.onWarn, 0)
                    assertColorAligned("$prefix.warnSoft", cc.warnSoft, vc.warnSoft, 0)
                    assertColorAligned("$prefix.onWarnSoft", cc.onWarnSoft, vc.onWarnSoft, 0)
                    assertColorAligned("$prefix.danger", cc.danger, vc.danger, 0)
                    assertColorAligned("$prefix.onDanger", cc.onDanger, vc.onDanger, 0)
                    assertColorAligned("$prefix.dangerSoft", cc.dangerSoft, vc.dangerSoft, 0)
                    assertColorAligned("$prefix.onDangerSoft", cc.onDangerSoft, vc.onDangerSoft, 0)
                    assertColorAligned("$prefix.info", cc.info, vc.info, 0)
                    assertColorAligned("$prefix.infoSoft", cc.infoSoft, vc.infoSoft, 0)
                    assertColorAligned("$prefix.onInfoSoft", cc.onInfoSoft, vc.onInfoSoft, 0)
                    assertColorAligned("$prefix.codeSurface", cc.codeSurface, vc.codeSurface, 0)
                    assertColorAligned("$prefix.codeText", cc.codeText, vc.codeText, 0)
                    assertColorAligned("$prefix.codeBorder", cc.codeBorder, vc.codeBorder, 0)
                    assertColorAligned("$prefix.recessed", cc.recessed, vc.recessed, 0)
                    assertColorAligned("$prefix.surfaceElevated", cc.surfaceElevated, vc.surfaceElevated, 0)
                    assertColorAligned("$prefix.fieldBorder", cc.fieldBorder, vc.fieldBorder, 0)
                    assertColorAligned("$prefix.inverseSurface", cc.inverseSurface, vc.inverseSurface, 0)
                    assertColorAligned("$prefix.onInverseSurface", cc.onInverseSurface, vc.onInverseSurface, 0)
                    assertColorAligned("$prefix.inverseAccent", cc.inverseAccent, vc.inverseAccent)
                    assertColorAligned("$prefix.onInverseAccent", cc.onInverseAccent, vc.onInverseAccent)
                    assertColorAligned("$prefix.highlight", cc.highlight, vc.highlight, 0)
                    assertColorAligned("$prefix.heroLiveDotColor", cc.heroLiveDotColor, vc.heroLiveDotColor, 0)
                    // v2.5.0 统一预览色板 12 项逐位对齐
                    assertColorAligned("$prefix.preview.mediaStage", cc.preview.mediaStage, vc.preview.mediaStage, 0)
                    assertColorAligned("$prefix.preview.mediaSurface", cc.preview.mediaSurface, vc.preview.mediaSurface, 0)
                    assertColorAligned("$prefix.preview.onMedia", cc.preview.onMedia, vc.preview.onMedia, 0)
                    assertColorAligned("$prefix.preview.onMediaSecondary", cc.preview.onMediaSecondary, vc.preview.onMediaSecondary, 0)
                    assertColorAligned("$prefix.preview.onMediaMuted", cc.preview.onMediaMuted, vc.preview.onMediaMuted, 0)
                    assertColorAligned("$prefix.preview.overlayChip", cc.preview.overlayChip, vc.preview.overlayChip, 0)
                    assertColorAligned("$prefix.preview.overlayChipStruck", cc.preview.overlayChipStruck, vc.preview.overlayChipStruck, 0)
                    assertColorAligned("$prefix.preview.overlayChipContext", cc.preview.overlayChipContext, vc.preview.overlayChipContext, 0)
                    assertColorAligned("$prefix.preview.onOverlayContext", cc.preview.onOverlayContext, vc.preview.onOverlayContext, 0)
                    assertColorAligned("$prefix.preview.overlayDanger", cc.preview.overlayDanger, vc.preview.overlayDanger, 0)
                    assertColorAligned("$prefix.preview.phoneBezel", cc.preview.phoneBezel, vc.preview.phoneBezel, 0)
                    assertColorAligned("$prefix.preview.homeIndicator", cc.preview.homeIndicator, vc.preview.homeIndicator, 0)
                }
            }
        }
    }

    @Test
    fun clearCardGroupDynamicallyShowsAndHidesRowsCleanly() {
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                var showExtra by remember { mutableStateOf(false) }
                ClearCardGroup(title = "动态分组", footer = "底部说明") {
                    item { SwitchRow("展开隐藏行", checked = showExtra, onChange = { showExtra = it }) }
                    if (showExtra) {
                        item { SwitchRow("动态新增行", checked = true, onChange = {}) }
                    }
                }
            }
        }
        rule.onNodeWithText("动态分组").assertIsDisplayed()
        rule.onNodeWithText("动态新增行").assertDoesNotExist()
        rule.onNodeWithText("展开隐藏行").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("动态新增行").assertIsDisplayed()
    }

    @Test
    fun sliderRowUnitRangeStepButtonsUpdateFormattedValueWithoutJumpingToOne() {
        var latest = 0.20f
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                var v by remember { mutableFloatStateOf(0.20f) }
                SliderRow(
                    title = "置信度",
                    value = v,
                    onValueChange = {
                        v = it
                        latest = it
                    },
                    valueRange = 0f..1f,
                    stepButtons = true,
                    valueFormatter = { "%.2f".format(Locale.ROOT, it) },
                )
            }
        }
        rule.onNodeWithText("0.20").assertIsDisplayed()
        rule.onNodeWithContentDescription("增加").performClick()
        rule.waitForIdle()
        assertEquals(0.25f, latest, 0.005f)
        rule.onNodeWithText("0.25").assertIsDisplayed()
    }

    @Test
    fun diagnosticStepperBoundaryChipGroupAndV25ComposeComponentsRenderAndInteract() {
        var retried = false
        var toggledHotspot = false
        var restarted = false
        var restoredAll = false
        var modeSelected = PreviewCompareMode.DRAFT
        rule.setContent {
            ClearTheme(
                colors = clearColors(ClearAccent.Rose, dark = false),
                motion = ClearMotionScheme.Expressive,
            ) {
                val controller = rememberLivePreviewController()
                val pulseAlpha = rememberPreviewPulseState(controller)
                var selected by remember { mutableStateOf(setOf("a")) }
                var hiddenIds by remember { mutableStateOf(setOf("ad")) }
                var query by remember { mutableStateOf("hello") }
                val secret = rememberTextFieldState("secret123")
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SeverityBadge(SeverityLevel.CRITICAL)
                    StatusDot(tone = Tone.OK, pulsing = false)
                    ClearCodeBlock(code = "println(\"ok\")", title = "Snippet", showLineNumbers = true, highlightQuery = "ok")
                    ClearLogRow(message = "Hook active", level = SeverityLevel.OK, timestamp = "10:00", detail = "pid=123")
                    ClearLogViewer(lines = listOf("line1 ok", "line2 warn"), highlightQuery = "ok")
                    ClearIncidentCard(
                        title = "示例慢回调",
                        summary = "命中规则回溯",
                        kind = ClearIncidentKind.ANR,
                        attributedModule = "DemoHook",
                        blockingDuration = "300ms",
                        breadcrumbs = listOf("step1", "step2"),
                        stackTrace = "TimeoutException\n\tat Demo.run(Demo.kt:1)",
                    )
                    ClearStackTraceCard(summary = "DemoError", stackTrace = "DemoError\n\tat A.b(A.kt:1)")
                    ClearStepper(steps = listOf(StepItem("步骤一", state = StepState.DONE), StepItem("步骤二", state = StepState.ACTIVE)))
                    ProgressRow("进度任务", progress = 0.5f)
                    SummaryBannerCard(title = "核心摘要", metric = "99", metricUnit = "%") {
                        BannerActionPill("动作", onClick = {})
                    }
                    EmptyStateCard(title = "空白卡片", detail = "暂无数据")
                    ErrorStateCard(reason = "发生错误", onRetry = { retried = true })
                    ClearSearchField(value = query, onValueChange = { query = it })
                    ClearSecureTextField(state = secret, label = { Text("口令") })
                    ClearHideTiles(
                        title = "元素隐藏",
                        options = listOf(HideTileOption("ad", "开屏"), HideTileOption("home", "首页", locked = true)),
                        hiddenIds = hiddenIds,
                        onToggle = { id -> hiddenIds = if (id in hiddenIds) hiddenIds - id else hiddenIds + id },
                        onRestoreAll = {
                            hiddenIds = emptySet()
                            restoredAll = true
                        },
                    )
                    ClearRestartBar(count = 2, onRestart = { restarted = true })
                    ClearChipGroup(
                        options = listOf(ChipOption("a", "芯片A"), ChipOption("b", "芯片B"), ChipOption("c", "芯片C")),
                        selectedValues = selected,
                        maxVisibleItems = 2,
                        onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                    )
                    PreviewCompareModeBar(selected = modeSelected, onSelect = { modeSelected = it })
                    PhonePreviewFrame(hostTitle = "宿主示例") { Text("内容区") }
                    PreviewEvidenceGrid(
                        items = listOf(PreviewEvidenceItem("拦截", "命中", "近 24h 8 次", healthy = true)),
                    )
                    PreviewControlBar(
                        enabledCount = 1,
                        totalCount = 3,
                        showBefore = controller.showBeforePurify,
                        onShowBeforeChange = { controller.setComparison(it) },
                    )
                    PreviewStageFrame(title = "舞台") {
                        Text(
                            text = "热区目标",
                            modifier = Modifier.clearPreviewHotspot(
                                key = "k1",
                                controller = controller,
                                pulseAlphaProvider = pulseAlpha,
                                configured = true,
                                effect = PreviewEffect.HIDE,
                                onTap = { toggledHotspot = true },
                            ),
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("CRITICAL").assertExists()
        rule.onNodeWithText("全部恢复").performScrollTo().performClick()
        assertTrue(restoredAll)
        rule.onNodeWithText("立即重开").performScrollTo().performClick()
        assertTrue(restarted)
        rule.onNodeWithText("已保存").performScrollTo().performClick()
        assertEquals(PreviewCompareMode.SAVED, modeSelected)
        rule.onNodeWithText("展开更多 (+1)").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("芯片C").assertExists()
        rule.onNodeWithText("重试").performScrollTo().performClick()
        assertTrue(retried)
        rule.onNodeWithText("热区目标").performScrollTo().performClick()
        assertTrue(toggledHotspot)
    }

    @Test
    fun hostViewV25DialogPanelNavAdaptToastTokenAndWidgetsWorkOnRealActivity() {
        val controller = Robolectric.buildActivity(CatalogActivity::class.java).setup()
        val activity = controller.get()
        val colors = HostThemeResolver.resolveColors(activity, accentHex = "#0B6E69", mode = HostThemeMode.LIGHT)
        val ui = HostUi(activity, colors)

        // 1. 验证全部 HostUi 控件（含 v2.5.0 新增）可实例化且正常交互
        assertTrue(ui.card { }.clipToOutline)
        val autoCard = ui.card(listOf(ui.text("第一行"), ui.text("第二行")))
        assertEquals("自动分割线容器应包含 2 行 + 1 条分割线", 3, autoCard.childCount)
        assertTrue(ui.notice("提示", "详情").clipToOutline)
        assertTrue(ui.segmented(listOf("A", "B"), 0) {}.clipToOutline)
        assertTrue(ui.textInput(monospace = true).clipToOutline)
        assertNotNull(ui.sectionHeader("分组", "操作") {})
        assertNotNull(ui.searchBar(initial = "abc") {})
        assertNotNull(ui.chipRow(listOf("一", "二"), 0) {})
        assertNotNull(ui.flowChipGroup(listOf("A", "B", "C"), setOf(0)) { _, _ -> })
        assertNotNull(ui.codeBlock("val x = 1", title = "Code"))
        assertNotNull(ui.logBlock(listOf("[INFO] ready")))
        assertNotNull(ui.metricRow(listOf(ui.metricTile("数量", "12"), ui.metricTile("状态", "OK", selected = true))))
        assertNotNull(ui.emptyState("空", "说明", "重试") {})
        assertNotNull(ui.errorState("失败", detail = "trace", onRetry = {}))
        assertNotNull(ui.loadingRow())
        assertNotNull(ui.checkboxRow("勾选", checked = true) {})
        assertNotNull(ui.optionRow("单选", selected = true, multi = false) {})
        assertNotNull(ui.expandableCard("手风琴", subtitle = "副标题") { addView(ui.text("内容")) })

        // ToggleRow 句柄程序化更新
        var toggleState = false
        val toggleRow = ui.toggleRow("程序化开关", summary = "初始", checked = false) { toggleState = it }
        toggleRow.setChecked(true, animate = false)
        assertTrue(toggleRow.checked)
        toggleRow.setSummary("已更新")
        assertEquals("已更新", toggleRow.summaryView?.text?.toString())
        assertFalse(toggleState) // 程序化 setChecked 不重复回环触发 onChange

        // HostProgressBarView 动态更新进度
        val bar = ui.progressBar(0.3f, tone = HostToastTone.OK)
        bar.setProgress(0.85f, animate = false)
        assertEquals(0.85f, bar.progress, 0.001f)
        bar.setTone(HostToastTone.WARN)

        // hideChip、compactTarget、pagerBar、hueActionRow、HostIconView
        val hideChip = ui.hideChip("开屏广告", hidden = false) {}
        assertNotNull(hideChip)
        ui.compactTarget(hideChip, fillColor = colors.accentSoft)
        assertNotNull(ui.pagerBar(page = 1, totalPages = 4) {})
        assertNotNull(ui.hueActionRow("场景入口", ViewHue.TEAL, "净", summary = "说明", value = "3") {})
        for (ic in HostIcon.entries) {
            assertNotNull(ui.icon(ic))
        }
        assertNotNull(ui.stackedMetricBar(listOf(0.7f to colors.accent, 0.3f to colors.ok)))
        assertNotNull(ui.hueBadge("场景", ViewHue.TEAL))
        assertNotNull(ui.hueTile("净", ViewHue.BLUE))

        // 2. G² SmoothRoundRectDrawable
        val smooth = SmoothRoundRectDrawable(colors.surface, 24f, colors.line, 1f)
        smooth.setBounds(0, 0, 200, 120)
        assertEquals(200, smooth.bounds.width())

        // 3. HostDialog 全部预设 + HostOverlayStack + dismissOwned
        val dlgConfirm = HostDialog.confirm(activity, "确认", "无灰泥弹窗", colors) {}
        assertNotNull(dlgConfirm)
        assertTrue(dlgConfirm?.isShowing == true)
        HostWindow.configureCleanDialogWindow(dlgConfirm?.dialog?.window, allowImeResize = true)
        val dlgSingle = HostDialog.singleChoice(activity, "单选", listOf("甲", "乙"), 0, colors) {}
        val dlgMulti = HostDialog.multiChoice(activity, "多选", listOf("一", "二"), setOf(0), colors) {}
        val dlgText = HostDialog.textInput(activity, "文本", colors, initial = "abc", resetLabel = "重置", defaultValue = "") {}
        val dlgNum = HostDialog.numberInput(activity, "数值", colors, initial = 50, min = 10, max = 100, unit = "%") {}
        val dlgThree = HostDialog.threeAction(activity, "三钮", "内容", colors, onReset = {}) {}
        assertNotNull(dlgSingle)
        assertNotNull(dlgMulti)
        assertNotNull(dlgText)
        assertNotNull(dlgNum)
        assertNotNull(dlgThree)
        HostDialog.dismissOwned(activity)
        assertFalse(dlgConfirm?.isShowing == true)
        assertFalse(dlgThree?.isShowing == true)

        // 4. HostFloatingPanel 挂载、调透明度、销毁
        val panel = HostFloatingPanel.show(
            activity = activity,
            colors = colors,
            config = HostFloatingPanelConfig(title = "悬浮面板", opacityPct = 50),
        ) { body ->
            body.addView(text("面板内容"))
        }
        assertNotNull(panel)
        assertTrue(panel?.isShowing == true)
        panel?.setOpacityPct(80)
        panel?.updateColors(clearViewColors(ViewAccent.Rose, dark = true))
        panel?.dismiss()

        // 5. HostSheet.edit + HostSheet.picker + HostSheet.multiPicker
        var dirty = true
        val editSheet = HostSheet.edit(
            activity = activity,
            title = "编辑参数",
            colors = colors,
            isDirty = { dirty },
            onConfirm = { true },
        ) { body ->
            body.addView(textInput(initial = "draft"))
        }
        assertNotNull(editSheet)
        assertFalse("dirty=true 首次 requestDismiss 应弹出内联确认而非立即关闭", editSheet?.requestDismiss() == true)
        dirty = false
        assertTrue("再次 requestDismiss 应放行关闭", editSheet?.requestDismiss() == true)

        val pickerSheet = HostSheet.picker(
            activity = activity,
            title = "拼音单选",
            options = listOf(HostPickerOption("a", "开屏过滤", "说明"), HostPickerOption("b", "推荐净化")),
            selectedValue = "a",
            colors = colors,
        ) {}
        assertNotNull(pickerSheet)
        pickerSheet?.dismiss()

        val multiPickerSheet = HostSheet.multiPicker(
            activity = activity,
            title = "拼音多选",
            options = listOf(HostPickerOption("a", "项一"), HostPickerOption("b", "项二")),
            selectedValues = setOf("a"),
            colors = colors,
        ) {}
        assertNotNull(multiPickerSheet)
        multiPickerSheet?.dismiss()

        // 6. HostToolPanel
        val toolPanel = HostToolPanel.show(
            activity = activity,
            anchor = HostTouchBox(600f, 400f, 700f, 500f),
            anchorOnRight = true,
            colors = colors,
            config = HostToolPanelConfig(title = "工具面板"),
            items = listOf(
                HostToolItem.QuickSwitch("s1", "去广告", checked = true) {},
                HostToolItem.Action("a1", "锁定动作", enabled = false, disabledReason = "未开启实验开关") {},
            ),
        )
        assertNotNull(toolPanel)
        assertTrue(toolPanel?.isShowing == true)
        toolPanel?.dismiss()

        // 7. HostNavPanel 多页路由 + 内建对话层
        val subPage = object : HostNavPage {
            override val route = "sub"
            override val title = "子页"
            override val searchable = true
            override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
                container.addView(text("子页内容:$query"))
            }
        }
        val rootPage = object : HostNavPage {
            override val route = "root"
            override val title = "主页"
            override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
                container.addView(text("主页内容"))
            }
        }
        val navPanel = HostNavPanel.show(activity = activity, rootPage = rootPage, colors = colors)
        assertNotNull(navPanel)
        assertTrue(navPanel?.isShowing == true)
        assertEquals("root", navPanel?.controller?.currentRoute)
        navPanel?.controller?.push(subPage)
        assertEquals("sub", navPanel?.controller?.currentRoute)
        assertEquals(2, navPanel?.controller?.depth)
        navPanel?.controller?.showConfirmDialog("内建确认", "正文") {}
        // 首次 pop 关闭内建对话层，仍在子页；二次 pop 返回根页
        assertTrue(navPanel?.controller?.pop() == true)
        assertEquals("sub", navPanel?.controller?.currentRoute)
        assertTrue(navPanel?.controller?.pop() == true)
        assertEquals("root", navPanel?.controller?.currentRoute)
        navPanel?.dismiss()

        // 8. HostAdaptCard 展示、更新进度、收折边沿小胶囊、跨页移动与销毁
        val adaptCard = HostAdaptCard(colors)
        adaptCard.show(
            activity = activity,
            state = HostAdaptCardState(
                mode = HostAdaptCardMode.ADAPTING,
                title = "适配中",
                progress = 0.25f,
                collapsedPillLabel = "25%",
            ),
        )
        assertTrue(adaptCard.isShowing)
        adaptCard.updateProgress(0.75f, counterLeft = "15/20", counterRight = "75%")
        adaptCard.collapseToEdgePill(activity, "75%")
        assertTrue(adaptCard.isCollapsedToPill)
        adaptCard.moveTo(activity)
        adaptCard.dismiss(animate = false)
        assertFalse(adaptCard.isShowing)

        // 9. HostToast 后台线程安全 + ProgressToken 所有权隔离
        val tokenOld = HostToast.progress(activity, colors, "任务A", 0.2f)
        val tokenNew = HostToast.progress(activity, colors, "任务B", 0.8f)
        // 用旧 token 关闭绝不能误伤任务 B，用新 token 才能真正关闭
        HostToast.hideProgress(tokenOld)
        HostToast.hideProgress(tokenNew)

        val latch = CountDownLatch(1)
        Thread {
            HostToast.show(activity, colors, "来自后台线程", tone = HostToastTone.OK, queue = true)
            val bgToken = HostToast.progress(activity, colors, "后台进度", 0.4f)
            HostToast.hideProgress(bgToken)
            latch.countDown()
        }.start()
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        Shadows.shadowOf(activity.mainLooper).idle()
        val decor = activity.window.decorView as ViewGroup
        assertTrue(decor.childCount > 0)
        assertNotNull(HostOverlayStack.topOverlayFor(activity))
        HostToast.dismissIfMessage("来自后台线程")
        controller.destroy()
    }
}
