package io.github.wzgrx.clearkit.catalog

import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.BackEventCompat
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wzgrx.clearkit.ui.components.BannerActionPill
import io.github.wzgrx.clearkit.ui.components.ChipOption
import io.github.wzgrx.clearkit.ui.components.ClearBeforeAfterCard
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearChipGroup
import io.github.wzgrx.clearkit.ui.components.ClearCodeBlock
import io.github.wzgrx.clearkit.ui.components.ClearColorPicker
import io.github.wzgrx.clearkit.ui.components.ClearDiffHighlightCard
import io.github.wzgrx.clearkit.ui.components.ClearEditSheet
import io.github.wzgrx.clearkit.ui.components.ClearEvidenceBarCard
import io.github.wzgrx.clearkit.ui.components.ClearHeroBarTile
import io.github.wzgrx.clearkit.ui.components.ClearHeroRankTile
import io.github.wzgrx.clearkit.ui.components.ClearHideTiles
import io.github.wzgrx.clearkit.ui.components.ClearIncidentCard
import io.github.wzgrx.clearkit.ui.components.ClearIncidentKind
import io.github.wzgrx.clearkit.ui.components.ClearLogRow
import io.github.wzgrx.clearkit.ui.components.ClearLogViewer
import io.github.wzgrx.clearkit.ui.components.ClearOrderChipPicker
import io.github.wzgrx.clearkit.ui.components.ClearProblemHeroCard
import io.github.wzgrx.clearkit.ui.components.ClearReorderableActionCard
import io.github.wzgrx.clearkit.ui.components.ClearRestartBar
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.ClearSecureTextField
import io.github.wzgrx.clearkit.ui.components.ClearStackTraceCard
import io.github.wzgrx.clearkit.ui.components.ClearStepper
import io.github.wzgrx.clearkit.ui.components.ClearTimelineCard
import io.github.wzgrx.clearkit.ui.components.ColorSwatch
import io.github.wzgrx.clearkit.ui.components.DiffTextSegment
import io.github.wzgrx.clearkit.ui.components.EmptyStateCard
import io.github.wzgrx.clearkit.ui.components.ErrorStateCard
import io.github.wzgrx.clearkit.ui.components.EvidenceBarItem
import io.github.wzgrx.clearkit.ui.components.HideTileOption
import io.github.wzgrx.clearkit.ui.components.InputDialog
import io.github.wzgrx.clearkit.ui.components.OrderOption
import io.github.wzgrx.clearkit.ui.components.ProgressRow
import io.github.wzgrx.clearkit.ui.components.ReorderOp
import io.github.wzgrx.clearkit.ui.components.SeverityBadge
import io.github.wzgrx.clearkit.ui.components.SeverityLevel
import io.github.wzgrx.clearkit.ui.components.SliderRow
import io.github.wzgrx.clearkit.ui.components.StatusDot
import io.github.wzgrx.clearkit.ui.components.StepItem
import io.github.wzgrx.clearkit.ui.components.StepState
import io.github.wzgrx.clearkit.ui.components.SummaryBannerCard
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.TimelineStep
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.applyReorderOp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearMotionScheme
import io.github.wzgrx.clearkit.ui.preview.CapsulePreviewShape
import io.github.wzgrx.clearkit.ui.preview.ClearCapsulePreviewBox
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
import io.github.wzgrx.clearkit.ui.shell.AdaptiveListDetail
import io.github.wzgrx.clearkit.ui.shell.ClearShell
import io.github.wzgrx.clearkit.ui.shell.LocalTabReselect
import io.github.wzgrx.clearkit.ui.shell.PageStack
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.shell.rememberClearShellController
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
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
import io.github.wzgrx.clearkit.view.HostPreviewBlock
import io.github.wzgrx.clearkit.view.HostPreviewEffect
import io.github.wzgrx.clearkit.view.HostPreviewPage
import io.github.wzgrx.clearkit.view.HostPreviewStyle
import io.github.wzgrx.clearkit.view.HostPreviewView
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostTapObserver
import io.github.wzgrx.clearkit.view.HostThemeMode
import io.github.wzgrx.clearkit.view.HostThemeResolver
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.HostToolItem
import io.github.wzgrx.clearkit.view.HostToolPanel
import io.github.wzgrx.clearkit.view.HostToolPanelConfig
import io.github.wzgrx.clearkit.view.HostTouchBox
import io.github.wzgrx.clearkit.view.HostTouchGate
import io.github.wzgrx.clearkit.view.HostTouchTarget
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
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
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
            "MidGray77Seed" to (ClearAccent.from(Color(0xFF777777)) to ViewAccent.from(0xFF777777.toInt())),
            "MidGray75Seed" to (ClearAccent.from(Color(0xFF757575)) to ViewAccent.from(0xFF757575.toInt())),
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
                    if (tag.endsWith("Seed")) {
                        assertTrue("$prefix onAccent/accent 对比度必须 ≥ 4.5", contrastRatio(cc.onAccent, cc.accent) >= 4.5)
                        assertTrue("$prefix onHero/hero 对比度必须 ≥ 4.5", contrastRatio(cc.onHero, cc.hero) >= 4.5)
                        assertTrue("$prefix onHeroSecondary/hero 对比度必须 ≥ 4.5", contrastRatio(cc.onHeroSecondary, cc.hero) >= 4.5)
                        assertTrue("$prefix accent/surface 非文字对比度必须 ≥ 3.0", contrastRatio(cc.accent, cc.surface) >= 3.0)
                    }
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
    fun astraP02ClearShellHandlesEmptyShrinkingAndReorderingTabsWithoutCrash() {
        val tabA = ShellTab("a", "页签甲", ClearIcons.Home)
        val tabB = ShellTab("b", "页签乙", ClearIcons.Grid)
        lateinit var setTabs: (List<ShellTab>) -> Unit
        rule.setContent {
            var tabs by remember { mutableStateOf<List<ShellTab>>(emptyList()) }
            setTabs = { tabs = it }
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                ClearShell(
                    tabs = tabs,
                    tabOf = { key -> tabs.indexOfFirst { it.key == key }.takeIf { it >= 0 } },
                    tab = { t -> Text("正文:${t.label}") },
                    page = { r -> Text("子页:$r") },
                )
            }
        }
        rule.waitForIdle()
        // 动态加载 [A, B]
        rule.runOnUiThread { setTabs(listOf(tabA, tabB)) }
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签甲").assertExists()

        // 切到 B 让 B 进入 visited，再缩减为 [A]（此前会重复注册 tab:a 崩溃）
        rule.onNodeWithText("页签乙").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签乙").assertExists()

        rule.runOnUiThread { setTabs(listOf(tabA)) }
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签甲").assertExists()

        // 重排 [B, A] 再清空
        rule.runOnUiThread { setTabs(listOf(tabB, tabA)) }
        rule.waitForIdle()
        rule.runOnUiThread { setTabs(emptyList()) }
        rule.waitForIdle()
    }

    @Test
    fun astraP04ClearEditSheetNeverBypassesDirtyGuardOnRepeatedClose() {
        var dismissCount = 0
        var discardCount = 0
        lateinit var setDirty: (Boolean) -> Unit
        rule.setContent {
            var dirty by remember { mutableStateOf(true) }
            setDirty = { dirty = it }
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                ClearEditSheet(
                    title = "编辑测试",
                    onDismiss = { dismissCount++ },
                    onConfirm = {},
                    dirty = dirty,
                    onDiscard = { discardCount++ },
                ) {
                    Text("草稿正文")
                }
            }
        }
        rule.waitForIdle()
        // 连续 3 次点普通关闭或取消，绝不能绕过确认条静默关闭
        repeat(3) {
            rule.onNodeWithContentDescription("关闭").performClick()
            rule.waitForIdle()
        }
        assertEquals("dirty=true 多次关闭绝不能放行 onDismiss", 0, dismissCount)
        assertEquals("dirty=true 多次关闭绝不能误触 onDiscard", 0, discardCount)
        rule.onNodeWithText("放弃修改").assertIsDisplayed()

        // dirty 恢复为 false 时确认条自动复位消失
        rule.runOnUiThread { setDirty(false) }
        rule.waitForIdle()
        rule.onNodeWithText("放弃修改").assertDoesNotExist()

        // 再次变脏 -> 点关闭出确认条 -> 显式点击“放弃修改”才真正放弃并关闭
        rule.runOnUiThread { setDirty(true) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitForIdle()
        assertEquals(1, discardCount)
        assertEquals(1, dismissCount)
    }

    @Test
    fun astraP111InputDialogImeDoneValidatesLatestInputSnapshot() {
        var confirmed: String? = null
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                InputDialog(
                    title = "输入校验回归",
                    initialValue = "ok",
                    validate = { text -> if (text.isBlank()) "不能为空" else null },
                    onDismiss = {},
                    onConfirm = { confirmed = it },
                )
            }
        }
        rule.waitForIdle()
        // 清空合法文本后直接触发 IME Done（修复前会误用过期 error=null 直接提交空串）
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()
        assertEquals(null, confirmed)
        rule.onNodeWithText("不能为空").assertIsDisplayed()

        // 输入合法值并通过 IME Done 提交
        rule.onNode(hasSetTextAction()).performTextInput("valid_rule")
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()
        assertEquals("valid_rule", confirmed)
    }

    @Test
    fun ck23NewComposeComponentsRenderAndInteractCleanly() {
        var pickedHex = "#0B6E69"
        var orderList = listOf("a")
        var cardOrder = listOf("first", "second")
        var problemClicked = false
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                var hex by remember { mutableStateOf(pickedHex) }
                var order by remember { mutableStateOf(orderList) }
                var cards by remember { mutableStateOf(cardOrder) }
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ClearProblemHeroCard(
                        tone = Tone.DANGER,
                        label = "测试异常",
                        title = "未就绪标题",
                        body = "异常详情说明",
                        action = "去修复",
                        onAction = { problemClicked = true },
                    )
                    ClearHeroRankTile("排行项", "88 次", 0.88f, rankBadge = "1")
                    ClearHeroBarTile("模块占比", "60%", 0.6f, detail = "测试")
                    ClearDiffHighlightCard(
                        title = "差异高亮",
                        segments = listOf(DiffTextSegment("https://example.invalid"), DiffTextSegment("?track=1", removed = true)),
                        active = true,
                        caption = "说明",
                    )
                    ClearBeforeAfterCard(
                        title = "前后对照",
                        beforeText = "before",
                        afterText = "after",
                        active = true,
                    )
                    ClearEvidenceBarCard(
                        title = "生效证据",
                        totalLabel = "共 10 次",
                        items = listOf(EvidenceBarItem("项甲", 6), EvidenceBarItem("项乙", 4)),
                    )
                    ClearTimelineCard(
                        title = "处理链路",
                        steps = listOf(TimelineStep("步骤1", "详情1", emphasized = true, badge = "完成")),
                    )
                    ClearColorPicker(
                        valueHex = hex,
                        onValueChange = {
                            hex = it
                            pickedHex = it
                        },
                    )
                    ClearOrderChipPicker(
                        title = "芯片排序",
                        options = listOf(OrderOption("a", "甲"), OrderOption("b", "乙")),
                        selectedOrder = order,
                        onOrderChange = {
                            order = it
                            orderList = it
                        },
                    )
                    cards.forEachIndexed { idx, id ->
                        ClearReorderableActionCard(
                            title = "动作-$id",
                            summary = "描述",
                            index = idx,
                            total = cards.size,
                            onPinTop = {
                                cards = applyReorderOp(cards, id, ReorderOp.PIN_TOP)
                                cardOrder = cards
                            },
                            onMoveUp = {
                                cards = applyReorderOp(cards, id, ReorderOp.MOVE_UP)
                                cardOrder = cards
                            },
                            onMoveDown = {
                                cards = applyReorderOp(cards, id, ReorderOp.MOVE_DOWN)
                                cardOrder = cards
                            },
                        )
                    }
                    ClearCapsulePreviewBox(shape = CapsulePreviewShape.CIRCLE)
                }
            }
        }
        rule.onNodeWithText("去修复").performScrollTo().performClick()
        assertTrue(problemClicked)
        rule.onNodeWithText("玫红 #D6336C").assertDoesNotExist()
        rule.onNodeWithContentDescription("玫红 #D6336C").performScrollTo().performClick()
        assertEquals("#D6336C", pickedHex)
        rule.onNodeWithText("乙").performScrollTo().performClick()
        assertEquals(listOf("a", "b"), orderList)
        rule.onNodeWithText("恢复原顺序").performScrollTo().performClick()
        assertTrue(orderList.isEmpty())
        rule.onNodeWithContentDescription("悬浮胶囊预览，展开态").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("悬浮胶囊预览，贴边收折态").assertExists()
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

        // 5. HostSheet.edit + HostSheet.picker + HostSheet.multiPicker（含 Astra P0-5 多次关闭防绕过回归）
        val dirty = true
        var discardCalled = 0
        val editSheet = HostSheet.edit(
            activity = activity,
            title = "编辑参数",
            colors = colors,
            isDirty = { dirty },
            onDiscard = { discardCalled++ },
            onConfirm = { true },
        ) { body ->
            body.addView(textInput(initial = "draft"))
        }
        assertNotNull(editSheet)
        assertFalse("dirty=true 首次 requestDismiss 应弹出内联确认而非立即关闭", editSheet?.requestDismiss() == true)
        assertFalse("P0-5: dirty=true 二次 requestDismiss 绝不能绕过确认条静默关闭", editSheet?.requestDismiss() == true)
        assertFalse("P0-5: dirty=true 三次 requestDismiss 仍须拦截", editSheet?.requestDismiss() == true)
        assertEquals("未点击显式放弃前不得误调 onDiscard", 0, discardCalled)
        // 查找并点击显式“放弃修改”按钮，验证回调 onDiscard 并关闭
        val decorRoot = activity.window.decorView as ViewGroup
        val discardBtn = findTextViewByText(decorRoot, "放弃修改")
        assertNotNull("应渲染内联放弃确认条按钮", discardBtn)
        discardBtn?.performClick()
        assertEquals("点击显式放弃后必须调用 onDiscard 一次", 1, discardCalled)

        // 5b. P0-6: HostSheet 关闭退场期间 SheetOverlayLayout 必须消费 ACTION_DOWN 防穿透到底层宿主按钮
        var hostButtonClicks = 0
        val hostBtn = Button(activity).apply {
            text = "底层宿主按钮"
            setOnClickListener { hostButtonClicks++ }
        }
        decorRoot.addView(hostBtn, ViewGroup.LayoutParams(400, 400))
        val sheetForTouch = HostSheet.show(activity, title = "退场防穿透测试", colors = colors) { body ->
            body.addView(text("正文"))
        }
        assertNotNull(sheetForTouch)
        val overlayBeforeClose = decorRoot.getChildAt(decorRoot.childCount - 1)
        sheetForTouch?.dismiss()
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        val up = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, 50f, 50f, 0)
        assertTrue("P0-6: 关闭动画期间 overlay 必须消费 ACTION_DOWN", overlayBeforeClose.dispatchTouchEvent(down))
        overlayBeforeClose.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
        decorRoot.removeView(hostBtn)
        assertEquals(0, hostButtonClicks)

        // 5c. CK-2.3 HostPreviewView 纯 View 渲染、点击回调与热更新主题
        var tappedBlockId: String? = null
        val previewView = HostPreviewView(activity, colors)
        previewView.render(
            page = HostPreviewPage(
                title = "宿主预览",
                changedCount = 1,
                blocks = listOf(
                    HostPreviewBlock(
                        id = "media",
                        label = "焦点区",
                        style = HostPreviewStyle.MEDIA,
                        effect = HostPreviewEffect.CONTEXT,
                        children = listOf(
                            HostPreviewBlock("ad", "开屏广告", style = HostPreviewStyle.OVERLAY, effect = HostPreviewEffect.HIDE, active = true),
                        ),
                    ),
                ),
            ),
            onTapBlock = { tappedBlockId = it.id },
        )
        assertTrue("HostPreviewView 应渲染子视图", previewView.childCount > 0)
        val adBlockView = findClickableByText(previewView, "开屏广告")
        assertNotNull("应可定位可点击的预览图块", adBlockView)
        adBlockView?.performClick()
        assertEquals("ad", tappedBlockId)
        previewView.updateColors(clearViewColors(ViewAccent.Rose, dark = true))
        assertTrue(previewView.childCount > 0)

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

    @Test
    fun astraFinalP1_01_pageStackSameFramePredictiveBackCancelRecoversInteractionAndLifecycle() {
        var topOwner: LifecycleOwner? = null
        var clickCount = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        rule.setContent {
            val owner = LocalOnBackPressedDispatcherOwner.current
            dispatcher = owner?.onBackPressedDispatcher
            val stack = remember { mutableStateListOf("detail") }
            val saved = rememberSaveableStateHolder()
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                PageStack(
                    stack = stack,
                    saved = saved,
                    gestureEnabled = true,
                    onBack = {
                        // 刻意不弹栈，覆盖手势取消与返回被拦截两条路径
                    },
                    base = { Text("底座页面") },
                    page = { route ->
                        topOwner = LocalLifecycleOwner.current
                        Box(Modifier.fillMaxSize()) {
                            Text(
                                text = "顶层按钮:$route",
                                modifier = Modifier.clickable { clickCount++ },
                            )
                        }
                    },
                )
            }
        }
        rule.waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, topOwner?.lifecycle?.currentState)
        rule.onNodeWithText("顶层按钮:detail").performClick()
        assertEquals(1, clickCount)

        // 1. 同一 UI 线程帧内发送 start -> 非零 progress -> cancel（重组尚未介入，布尔 gesture 会被合并）
        val backDispatcher = checkNotNull(dispatcher)
        rule.runOnUiThread {
            backDispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            backDispatcher.dispatchOnBackProgressed(BackEventCompat(220f, 100f, 0.55f, BackEventCompat.EDGE_LEFT))
            backDispatcher.dispatchOnBackCancelled()
        }
        rule.waitForIdle()
        assertEquals("同帧预测返回取消后栈顶生命周期必须恢复 RESUMED", Lifecycle.State.RESUMED, topOwner?.lifecycle?.currentState)
        rule.onNodeWithText("顶层按钮:detail").performClick()
        assertEquals("同帧预测返回取消后栈顶按钮必须恢复可点击", 2, clickCount)

        // 2. 同帧内拖动后松手提交，但 onBack 拦截未弹栈，同样必须重新归位并恢复交互
        rule.runOnUiThread {
            backDispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            backDispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 100f, 0.50f, BackEventCompat.EDGE_LEFT))
            backDispatcher.onBackPressed()
        }
        rule.waitForIdle()
        assertEquals("返回被拦截后栈顶生命周期必须恢复 RESUMED", Lifecycle.State.RESUMED, topOwner?.lifecycle?.currentState)
        rule.onNodeWithText("顶层按钮:detail").performClick()
        assertEquals("返回被拦截后栈顶按钮必须恢复可点击", 3, clickCount)
    }

    @Test
    fun astraFinalP1_02_and_P2_01_clearShellSupportsInPlaceSnapshotStateListAndSameFrameSelectTab() {
        val tabA = ShellTab("a", "页签甲", ClearIcons.Home)
        val tabB = ShellTab("b", "页签乙", ClearIcons.Grid)
        val tabC = ShellTab("c", "页签丙", ClearIcons.Search)
        val tabCUpdated = ShellTab("c", "页签丙-新版", ClearIcons.Search)
        val liveTabs = mutableStateListOf(tabA, tabB)
        var reselectCountA = 0
        var reselectCountB = 0
        lateinit var shellController: io.github.wzgrx.clearkit.ui.shell.ClearShellController

        rule.setContent {
            val ctrl = rememberClearShellController()
            shellController = ctrl
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                ClearShell(
                    tabs = liveTabs,
                    tabOf = { key -> liveTabs.indexOfFirst { it.key == key }.takeIf { it >= 0 } },
                    controller = ctrl,
                    tab = { t ->
                        val reselect = LocalTabReselect.current
                        if (t.key == "a") reselectCountA = reselect
                        if (t.key == "b") reselectCountB = reselect
                        Text("正文:${t.label}")
                    },
                    page = { r -> Text("子页:$r") },
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签甲").assertIsDisplayed()

        // P2-01：当前为 0，同一帧连续 selectTab(1) -> selectTab(0)，第二次不得误判为重选而停在 1
        rule.runOnUiThread {
            shellController.selectTab(1)
            shellController.selectTab(0)
        }
        rule.waitForIdle()
        assertEquals("同帧 0 -> 1 -> 0 最终必须回到 0", 0, shellController.currentTabIndex)
        assertEquals("同帧回到 0 不得误记为重选", 0, reselectCountA)
        rule.onNodeWithText("正文:页签甲").assertIsDisplayed()

        // 同帧 0 -> 1 -> 1：切换到 1 并对 1 计一次重选
        rule.runOnUiThread {
            shellController.selectTab(1)
            shellController.selectTab(1)
        }
        rule.waitForIdle()
        assertEquals(1, shellController.currentTabIndex)
        assertEquals(1, reselectCountB)
        rule.runOnUiThread { shellController.selectTab(0) }
        rule.waitForIdle()

        // P1-02：原地替换 SnapshotStateList 元素（[A, B] -> [C, B]）不得空白
        rule.runOnUiThread { liveTabs[0] = tabC }
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签丙").assertIsDisplayed()
        assertEquals("c", shellController.activeTabKey)

        // 同键原地更新对象（[C, B] -> [C-新版, B]）必须展示新配置而非旧缓存
        rule.runOnUiThread { liveTabs[0] = tabCUpdated }
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签丙-新版").assertIsDisplayed()

        // 同列表实例执行插入、重排与删除
        rule.runOnUiThread {
            liveTabs.add(tabA)
            val last = liveTabs.removeAt(liveTabs.lastIndex)
            liveTabs.add(0, last)
        }
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签甲").assertIsDisplayed()
        rule.runOnUiThread { liveTabs.removeAt(0) }
        rule.waitForIdle()
        rule.onNodeWithText("正文:页签丙-新版").assertIsDisplayed()
    }

    @Test
    fun astraFinalP2_05_adaptiveListDetailPreservesLruEvictionAcrossStateRestoration() {
        val restorationTester = StateRestorationTester(rule)
        var selectFn: ((String) -> Unit)? = null
        var activeDetailText = ""

        restorationTester.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                Box(Modifier.fillMaxSize()) {
                    AdaptiveListDetail(
                        id = "rules",
                        list = { select ->
                            selectFn = select
                            Text("左侧列表")
                        },
                        detail = { key, _ ->
                            var marker by rememberSaveable { mutableIntStateOf(0) }
                            activeDetailText = "$key:$marker"
                            Text(
                                text = "详情-$key-$marker",
                                modifier = Modifier.clickable { marker++ },
                            )
                        },
                        openFull = {},
                        minTwoPaneWidthDp = 300,
                    )
                }
            }
        }
        rule.waitForIdle()

        // 依次访问 1..16 并修改每项的 saveable 状态
        for (i in 1..16) {
            rule.runOnUiThread { selectFn?.invoke("$i") }
            rule.waitForIdle()
            rule.onNodeWithText("详情-$i-0").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("详情-$i-1").assertIsDisplayed()
        }

        // 模拟配置变更 / 进程恢复，recentKeys 与 SaveableStateHolder 一并恢复
        restorationTester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals("16:1", activeDetailText)

        // 打开第 17 项：由于重建保留了 1..16 的 LRU 记录，最旧的 "1" 必须立即被淘汰
        rule.runOnUiThread { selectFn?.invoke("17") }
        rule.waitForIdle()
        rule.onNodeWithText("详情-17-0").assertIsDisplayed()

        // 重新切回 "1"，确认其旧状态已被淘汰复位为 0，而较新的 "16" 仍保留为 1
        rule.runOnUiThread { selectFn?.invoke("1") }
        rule.waitForIdle()
        rule.onNodeWithText("详情-1-0").assertIsDisplayed()
        rule.runOnUiThread { selectFn?.invoke("16") }
        rule.waitForIdle()
        rule.onNodeWithText("详情-16-1").assertIsDisplayed()
    }

    @Test
    fun astraFinalP2_07_colorPickerEnforcesAlphaConsistencyAcrossSwatchesAndValidation() {
        // 1. allowAlpha = true：同 RGB 不同 Alpha 绝不同时选中
        var alphaHex = "#800B6E69"
        var opaqueHex = "#0B6E69"
        val customSwatches = listOf(
            ColorSwatch("半透青", "#800B6E69"),
            ColorSwatch("实心青", "#FF0B6E69"),
            ColorSwatch("标准青", "#0B6E69"),
        )
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                var h1 by remember { mutableStateOf(alphaHex) }
                var h2 by remember { mutableStateOf(opaqueHex) }
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ClearColorPicker(
                        valueHex = h1,
                        onValueChange = {
                            h1 = it
                            alphaHex = it
                        },
                        swatches = customSwatches,
                        allowAlpha = true,
                        fieldLabel = "透明色输入",
                    )
                    ClearColorPicker(
                        valueHex = h2,
                        onValueChange = {
                            h2 = it
                            opaqueHex = it
                        },
                        swatches = listOf(
                            ColorSwatch("八位禁选", "#800B6E69"),
                            ColorSwatch("六位可选", "#D6336C"),
                        ),
                        allowAlpha = false,
                        fieldLabel = "不透明色输入",
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("半透青 #800B6E69").assertIsSelected()
        rule.onNodeWithContentDescription("实心青 #FF0B6E69").assertIsNotSelected()
        rule.onNodeWithContentDescription("标准青 #0B6E69").assertIsNotSelected()

        // allowAlpha = false：自定义八位色块不渲染且不会回传八位值触发错误，六位色块回传六位且无错误
        rule.onNodeWithContentDescription("八位禁选 #800B6E69").assertDoesNotExist()
        rule.onNodeWithContentDescription("六位可选 #D6336C").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("#D6336C", opaqueHex)
        rule.onNodeWithText("格式应为 6 位十六进制色值（例如 #0B6E69）").assertDoesNotExist()
    }

    @Test
    fun astraFinalP1_03_hostTouchGateSurvivesThreeMigrationsAndGcOfIntermediateGate() {
        val controller = Robolectric.buildActivity(CatalogActivity::class.java).setup()
        val activity = controller.get()
        val window = activity.window

        var cb0Events = 0
        var cb1Events = 0
        var cb2Events = 0
        fun trackingCallback(onTouch: () -> Unit): Window.Callback = Proxy.newProxyInstance(
            Window.Callback::class.java.classLoader,
            arrayOf(Window.Callback::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "dispatchTouchEvent" -> {
                    onTouch()
                    true
                }
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            }
        } as Window.Callback

        window.callback = trackingCallback { cb0Events++ }

        var target1Hits = 0
        val target1 = object : HostTouchTarget {
            override fun claims(x: Float, y: Float, eventTime: Long): Boolean = true
            override fun deliver(event: MotionEvent) { target1Hits++ }
        }
        var observer1EligibleHits = 0
        val observer1 = object : HostTapObserver {
            override fun eligible(x: Float, y: Float): Boolean {
                observer1EligibleHits++
                return true
            }
            override fun onTap(x: Float, y: Float): (() -> Unit)? = {}
        }
        val target2 = object : HostTouchTarget {
            override fun claims(x: Float, y: Float, eventTime: Long): Boolean = false
            override fun deliver(event: MotionEvent) {}
        }
        val target3 = object : HostTouchTarget {
            override fun claims(x: Float, y: Float, eventTime: Long): Boolean = false
            override fun deliver(event: MotionEvent) {}
        }

        // 第 1 次安装 -> 持有最早句柄 gateA
        val gateA = HostTouchGate.register(window, target1)
        assertNotNull(gateA)
        HostTouchGate.observe(window, observer1)

        // 第 2 次独立替换 Callback -> 仅保留中间闸门 B 的弱引用，模拟 B 被 GC 回收
        fun installMiddleGate(): WeakReference<HostTouchGate> {
            window.callback = trackingCallback { cb1Events++ }
            val gateB = HostTouchGate.register(window, target2)
            assertNotNull(gateB)
            return WeakReference(gateB)
        }
        val weakB = installMiddleGate()

        // 第 3 次独立替换 Callback -> 安装最终闸门 C
        window.callback = trackingCallback { cb2Events++ }
        val gateC = HostTouchGate.register(window, target3)
        assertNotNull(gateC)

        // 强制触发 GC 回收中间闸门 B，验证旧句柄 A 不依赖弱链 A -> B -> C
        var attempt = 0
        while (weakB.get() != null && attempt < 15) {
            val pressure = ByteArray(1024 * 1024)
            if (pressure.isNotEmpty()) System.gc()
            System.runFinalization()
            Thread.sleep(15)
            attempt++
        }
        assertTrue("中间闸门 B 应已被 GC 回收以验证无迁移链断裂", weakB.get() == null)

        // 通过最早句柄 gateA 注销 target1 与 observer1，并清理其余目标
        gateA?.remove(target1)
        gateA?.removeObserver(observer1)
        gateC?.remove(target2)
        gateC?.remove(target3)

        // 分发触摸：target1 与 observer1 不得再触发，事件直接交还当前最新宿主回调 cb2
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 20f, 20f, 0)
        val up = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, 20f, 20f, 0)
        try {
            window.callback.dispatchTouchEvent(down)
            window.callback.dispatchTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        assertEquals("已通过最早句柄 A 注销的 target1 绝不得继续拦截", 0, target1Hits)
        assertEquals("已通过最早句柄 A 注销的 observer1 绝不得继续响应", 0, observer1EligibleHits)
        assertEquals("事件应交还最新宿主回调 cb2", 2, cb2Events)
        assertEquals(0, cb0Events)
        assertEquals(0, cb1Events)

        // 通过最早句柄 A 调用 replayTap：仍应转发至最新闸门 C 的宿主回调 cb2，而非过期的 cb0
        gateA?.replayTap(40f, 50f)
        assertEquals("replayTap 必须转发到最新 cb2（累计 2 + 2 = 4）", 4, cb2Events)
        assertEquals("replayTap 不得回退到已过期的 cb0", 0, cb0Events)

        controller.destroy()
    }

    @Test
    fun astraFinalP2_06_hostPreviewViewBindsRowInteractionAndPreservesOriginalMediaChildModel() {
        val controller = Robolectric.buildActivity(CatalogActivity::class.java).setup()
        val activity = controller.get()
        val colors = clearViewColors(ViewAccent.Teal, dark = false)
        val previewView = HostPreviewView(activity, colors)

        val tappedBlocks = ArrayList<HostPreviewBlock>()
        val longPressedBlocks = ArrayList<HostPreviewBlock>()
        val labeledRow = HostPreviewBlock(
            id = "row_labeled",
            label = "快捷操作行",
            style = HostPreviewStyle.ROW,
            effect = HostPreviewEffect.HIDE,
            active = false,
        )
        val unlabeledRow = HostPreviewBlock(
            id = "row_unlabeled",
            label = "",
            style = HostPreviewStyle.ROW,
            effect = HostPreviewEffect.HIDE,
            active = false,
            children = listOf(
                HostPreviewBlock("ctx_child", "辅助文案", style = HostPreviewStyle.PLAIN, effect = HostPreviewEffect.CONTEXT),
            ),
        )
        val plainInMedia = HostPreviewBlock(
            id = "plain_media_child",
            label = "画质角标",
            style = HostPreviewStyle.PLAIN,
            effect = HostPreviewEffect.HIDE,
            active = false,
        )
        val mediaParent = HostPreviewBlock(
            id = "media_stage",
            label = "播放器",
            style = HostPreviewStyle.MEDIA,
            effect = HostPreviewEffect.CONTEXT,
            children = listOf(plainInMedia),
        )

        previewView.render(
            page = HostPreviewPage(
                title = "交互回归",
                blocks = listOf(labeledRow, unlabeledRow, mediaParent),
            ),
            onTapBlock = { tappedBlocks += it },
            onLongPressBlock = { longPressedBlocks += it },
        )

        // 1. 带标题的 ROW 绑定点击与长按，并回调原始模型
        val labeledRowView = findClickableByText(previewView, "快捷操作行")
        assertNotNull("带标题的 ROW 必须可点击", labeledRowView)
        assertTrue(labeledRowView?.isClickable == true)
        labeledRowView?.performClick()
        labeledRowView?.performLongClick()
        assertEquals(listOf(labeledRow), tappedBlocks)
        assertEquals(listOf(labeledRow), longPressedBlocks)

        // 2. 无标题的 ROW 同样绑定点击与长按
        val unlabeledRowView = findClickableByText(previewView, "辅助文案")
        assertNotNull("无标题 ROW 应作为可点击父容器响应点击", unlabeledRowView)
        assertTrue(unlabeledRowView?.isClickable == true)
        unlabeledRowView?.performClick()
        unlabeledRowView?.performLongClick()
        assertEquals(unlabeledRow, tappedBlocks.last())
        assertEquals(unlabeledRow, longPressedBlocks.last())

        // 3. MEDIA 中的 PLAIN 子项点击与长按必须返回原始 PLAIN 模型（不可被篡改为 OVERLAY）
        val mediaChildView = findClickableByText(previewView, "画质角标")
        assertNotNull(mediaChildView)
        mediaChildView?.performClick()
        mediaChildView?.performLongClick()
        assertEquals("MEDIA 内 PLAIN 子项点击回调必须保持原始模型", plainInMedia, tappedBlocks.last())
        assertEquals(HostPreviewStyle.PLAIN, tappedBlocks.last().style)
        assertEquals("MEDIA 内 PLAIN 子项长按回调必须保持原始模型", plainInMedia, longPressedBlocks.last())
        assertEquals(HostPreviewStyle.PLAIN, longPressedBlocks.last().style)

        controller.destroy()
    }

    private fun findTextViewByText(root: View, text: String): View? {
        if (root is TextView && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextViewByText(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }

    private fun findClickableByText(root: View, text: String): View? {
        if (root is TextView && root.text?.toString()?.contains(text) == true) {
            var cur: View? = root
            while (cur != null) {
                if (cur.isClickable) return cur
                cur = cur.parent as? View
            }
            return root
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findClickableByText(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }
}
