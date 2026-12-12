package io.github.wzgrx.clearkit.catalog

import android.graphics.Color as AndroidColor
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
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
import io.github.wzgrx.clearkit.ui.components.ClearLogRow
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.ClearStackTraceCard
import io.github.wzgrx.clearkit.ui.components.ClearStepper
import io.github.wzgrx.clearkit.ui.components.EmptyStateCard
import io.github.wzgrx.clearkit.ui.components.ErrorStateCard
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
import io.github.wzgrx.clearkit.ui.preview.PreviewControlBar
import io.github.wzgrx.clearkit.ui.preview.PreviewEffect
import io.github.wzgrx.clearkit.ui.preview.PreviewStageFrame
import io.github.wzgrx.clearkit.ui.preview.clearPreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.rememberLivePreviewController
import io.github.wzgrx.clearkit.ui.preview.rememberPreviewPulseState
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingPanel
import io.github.wzgrx.clearkit.view.HostFloatingPanelConfig
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostThemeMode
import io.github.wzgrx.clearkit.view.HostThemeResolver
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * ClearKit v2.3.0 跨端对齐与真实组件交互回归套件：
 * 1. Compose (`clearColors`) 与 Pure-View (`clearViewColors`) 全量 38+ Token 逐位对齐校验；
 * 2. 新增 Compose 组件（ClearCardGroup、Slider 0..1 步进、诊断日志、步骤条、边界卡、流式芯片、SchematicKit）真渲染交互测试；
 * 3. 新增 Pure-View 组件（HostWindow、HostDialog、HostFloatingPanel、HostSheet.edit、HostToast 后台线程安全、SmoothRoundRectDrawable、HostUi 全控件）真挂载测试。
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
    fun composeAndViewColorTokensMatchAcrossPresetsCustomSeedsDarkAndHighContrast() {
        val pairs = listOf(
            ClearAccent.Teal to ViewAccent.Teal,
            ClearAccent.Rose to ViewAccent.Rose,
            ClearAccent.Copper to ViewAccent.Copper,
            ClearAccent.from(Color(0xFF07C160)) to ViewAccent.from(0xFF07C160.toInt()),
            ClearAccent.from(Color(0xFFF59E0B)) to ViewAccent.from(0xFFF59E0B.toInt()),
            ClearAccent.from(Color(0xFF1677FF)) to ViewAccent.from(0xFF1677FF.toInt()),
            ClearAccent.from(Color(0xFF7C3AED)) to ViewAccent.from(0xFF7C3AED.toInt()),
        )
        for ((cAccent, vAccent) in pairs) {
            for (dark in listOf(false, true)) {
                for (hc in listOf(false, true)) {
                    val cc = clearColors(cAccent, dark = dark, highContrast = hc)
                    val vc = clearViewColors(vAccent, dark = dark, highContrast = hc)
                    assertColorAligned("accent", cc.accent, vc.accent)
                    assertColorAligned("onAccent", cc.onAccent, vc.onAccent)
                    assertColorAligned("accentSoft", cc.accentSoft, vc.accentSoft)
                    assertColorAligned("accentInk", cc.accentInk, vc.accentInk)
                    assertColorAligned("ground", cc.ground, vc.ground, 0)
                    assertColorAligned("surface", cc.surface, vc.surface, 0)
                    assertColorAligned("muted", cc.muted, vc.muted, 0)
                    assertColorAligned("text", cc.text, vc.text, 0)
                    assertColorAligned("textSecondary", cc.textSecondary, vc.textSecondary, 0)
                    assertColorAligned("textTertiary", cc.textTertiary, vc.textTertiary, 0)
                    assertColorAligned("textDisabled", cc.textDisabled, vc.textDisabled, 0)
                    assertColorAligned("line", cc.line, vc.line, 0)
                    assertColorAligned("ok", cc.ok, vc.ok, 0)
                    assertColorAligned("onOk", cc.onOk, vc.onOk, 0)
                    assertColorAligned("okSoft", cc.okSoft, vc.okSoft, 0)
                    assertColorAligned("onOkSoft", cc.onOkSoft, vc.onOkSoft, 0)
                    assertColorAligned("warn", cc.warn, vc.warn, 0)
                    assertColorAligned("onWarn", cc.onWarn, vc.onWarn, 0)
                    assertColorAligned("warnSoft", cc.warnSoft, vc.warnSoft, 0)
                    assertColorAligned("onWarnSoft", cc.onWarnSoft, vc.onWarnSoft, 0)
                    assertColorAligned("danger", cc.danger, vc.danger, 0)
                    assertColorAligned("onDanger", cc.onDanger, vc.onDanger, 0)
                    assertColorAligned("dangerSoft", cc.dangerSoft, vc.dangerSoft, 0)
                    assertColorAligned("onDangerSoft", cc.onDangerSoft, vc.onDangerSoft, 0)
                    assertColorAligned("info", cc.info, vc.info, 0)
                    assertColorAligned("infoSoft", cc.infoSoft, vc.infoSoft, 0)
                    assertColorAligned("onInfoSoft", cc.onInfoSoft, vc.onInfoSoft, 0)
                    assertColorAligned("codeSurface", cc.codeSurface, vc.codeSurface, 0)
                    assertColorAligned("codeText", cc.codeText, vc.codeText, 0)
                    assertColorAligned("codeBorder", cc.codeBorder, vc.codeBorder, 0)
                    assertColorAligned("recessed", cc.recessed, vc.recessed, 0)
                    assertColorAligned("surfaceElevated", cc.surfaceElevated, vc.surfaceElevated, 0)
                    assertColorAligned("fieldBorder", cc.fieldBorder, vc.fieldBorder, 0)
                    assertColorAligned("inverseSurface", cc.inverseSurface, vc.inverseSurface, 0)
                    assertColorAligned("onInverseSurface", cc.onInverseSurface, vc.onInverseSurface, 0)
                    assertColorAligned("inverseAccent", cc.inverseAccent, vc.inverseAccent)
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
                    valueFormatter = { "%.2f".format(it) },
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
    fun diagnosticStepperBoundaryChipGroupAndSchematicComponentsRenderAndInteract() {
        var retried = false
        var toggledHotspot = false
        rule.setContent {
            ClearTheme(colors = clearColors(ClearAccent.Rose, dark = false)) {
                val controller = rememberLivePreviewController()
                val pulseAlpha = rememberPreviewPulseState(controller)
                var selected by remember { mutableStateOf(setOf("a")) }
                var query by remember { mutableStateOf("hello") }
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SeverityBadge(SeverityLevel.CRITICAL)
                    StatusDot(tone = Tone.OK, pulsing = false)
                    ClearCodeBlock(code = "println(\"ok\")", title = "Snippet", showLineNumbers = true)
                    ClearLogRow(message = "Hook active", level = SeverityLevel.OK, timestamp = "10:00", detail = "pid=123")
                    ClearStackTraceCard(summary = "DemoError", stackTrace = "DemoError\n\tat A.b(A.kt:1)")
                    ClearStepper(steps = listOf(StepItem("步骤一", state = StepState.DONE), StepItem("步骤二", state = StepState.ACTIVE)))
                    ProgressRow("进度任务", progress = 0.5f)
                    SummaryBannerCard(title = "核心摘要", metric = "99", metricUnit = "%") {
                        BannerActionPill("动作", onClick = {})
                    }
                    EmptyStateCard(title = "空白卡片", detail = "暂无数据")
                    ErrorStateCard(reason = "发生错误", onRetry = { retried = true })
                    ClearSearchField(value = query, onValueChange = { query = it })
                    ClearChipGroup(
                        options = listOf(ChipOption("a", "芯片A"), ChipOption("b", "芯片B"), ChipOption("c", "芯片C")),
                        selectedValues = selected,
                        maxVisibleItems = 2,
                        onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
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
        rule.onNodeWithText("展开更多 (+1)").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("芯片C").assertExists()
        rule.onNodeWithText("重试").performScrollTo().performClick()
        assertTrue(retried)
        rule.onNodeWithText("热区目标").performScrollTo().performClick()
        assertTrue(toggledHotspot)
    }

    @Test
    fun hostViewV23DialogPanelEditSheetToastAndWidgetsWorkOnRealActivity() {
        val controller = Robolectric.buildActivity(CatalogActivity::class.java).setup()
        val activity = controller.get()
        val colors = HostThemeResolver.resolveColors(activity, accentHex = "#0B6E69", mode = HostThemeMode.LIGHT)
        val ui = HostUi(activity, colors)

        // 1. 验证全部新增 HostUi 控件可实例化并保持 clipToOutline
        assertTrue(ui.card { }.clipToOutline)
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
        assertNotNull(ui.progressBar(0.6f, tone = HostToastTone.OK))
        assertNotNull(ui.stackedMetricBar(listOf(0.7f to colors.accent, 0.3f to colors.ok)))
        assertNotNull(ui.hueBadge("场景", ViewHue.TEAL))
        assertNotNull(ui.hueTile("净", ViewHue.BLUE))

        // 2. G² SmoothRoundRectDrawable
        val smooth = SmoothRoundRectDrawable(colors.surface, 24f, colors.line, 1f)
        smooth.setBounds(0, 0, 200, 120)
        assertEquals(200, smooth.bounds.width())

        // 3. HostDialog 干净无灰泥窗
        val dlg = HostDialog.confirm(activity, "确认", "无灰泥弹窗", colors) {}
        assertNotNull(dlg)
        assertTrue(dlg!!.isShowing)
        HostWindow.configureCleanDialogWindow(dlg.dialog.window, allowImeResize = true)
        dlg.dismiss()
        assertFalse(dlg.isShowing)

        // 4. HostFloatingPanel 挂载、调透明度、销毁
        val panel = HostFloatingPanel.show(
            activity = activity,
            colors = colors,
            config = HostFloatingPanelConfig(title = "悬浮面板", opacityPct = 50),
        ) { body ->
            body.addView(text("面板内容"))
        }
        assertNotNull(panel)
        assertTrue(panel!!.isShowing)
        panel.setOpacityPct(80)
        panel.updateColors(clearViewColors(ViewAccent.Rose, dark = true))
        panel.dismiss()

        // 5. HostSheet.edit 未保存拦截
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
        assertFalse("dirty=true 首次 requestDismiss 应弹出内联确认而非立即关闭", editSheet!!.requestDismiss())
        dirty = false
        assertTrue("再次 requestDismiss 应放行关闭", editSheet.requestDismiss())

        // 6. HostToast 后台线程安全调用
        val latch = CountDownLatch(1)
        Thread {
            HostToast.show(activity, colors, "来自后台线程", tone = HostToastTone.OK, queue = true)
            HostToast.progress(activity, colors, "后台进度", 0.4f)
            HostToast.hideProgress()
            latch.countDown()
        }.start()
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        Shadows.shadowOf(activity.mainLooper).idle()
        val decor = activity.window.decorView as ViewGroup
        assertTrue(decor.childCount > 0)
        HostToast.dismissIfMessage("来自后台线程")
        controller.destroy()
    }
}
