package io.github.wzgrx.clearkit.catalog

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.ChipOption
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearChipGroup
import io.github.wzgrx.clearkit.ui.components.ClearCodeBlock
import io.github.wzgrx.clearkit.ui.components.ClearConfigDiffPreview
import io.github.wzgrx.clearkit.ui.components.ClearEditSheet
import io.github.wzgrx.clearkit.ui.components.ClearEvidenceBarCard
import io.github.wzgrx.clearkit.ui.components.ClearHeroRankTile
import io.github.wzgrx.clearkit.ui.components.ClearIncidentCard
import io.github.wzgrx.clearkit.ui.components.ClearIncidentKind
import io.github.wzgrx.clearkit.ui.components.ClearLogViewer
import io.github.wzgrx.clearkit.ui.components.ClearRestartBar
import io.github.wzgrx.clearkit.ui.components.ClearRuleListEditor
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.ClearSheet
import io.github.wzgrx.clearkit.ui.components.ClearStepper
import io.github.wzgrx.clearkit.ui.components.ClearTextField
import io.github.wzgrx.clearkit.ui.components.ConfigDiffEntry
import io.github.wzgrx.clearkit.ui.components.ConfirmDialog
import io.github.wzgrx.clearkit.ui.components.EmptyStateCard
import io.github.wzgrx.clearkit.ui.components.EntryCard
import io.github.wzgrx.clearkit.ui.components.ErrorStateCard
import io.github.wzgrx.clearkit.ui.components.EvidenceBarItem
import io.github.wzgrx.clearkit.ui.components.ExpandableCard
import io.github.wzgrx.clearkit.ui.components.FilterPills
import io.github.wzgrx.clearkit.ui.components.HeroBentoTile
import io.github.wzgrx.clearkit.ui.components.HeroCard
import io.github.wzgrx.clearkit.ui.components.HeroStatStrip
import io.github.wzgrx.clearkit.ui.components.MetricSegment
import io.github.wzgrx.clearkit.ui.components.MetricTile
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.PillButton
import io.github.wzgrx.clearkit.ui.components.PillStyle
import io.github.wzgrx.clearkit.ui.components.ProgressRow
import io.github.wzgrx.clearkit.ui.components.RuleEntry
import io.github.wzgrx.clearkit.ui.components.SearchBar
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.SeverityBadge
import io.github.wzgrx.clearkit.ui.components.SeverityLevel
import io.github.wzgrx.clearkit.ui.components.SheetOption
import io.github.wzgrx.clearkit.ui.components.SliderRow
import io.github.wzgrx.clearkit.ui.components.StackedMetricBar
import io.github.wzgrx.clearkit.ui.components.StatusDot
import io.github.wzgrx.clearkit.ui.components.StepItem
import io.github.wzgrx.clearkit.ui.components.StepState
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.preview.LivePreviewCanvas
import io.github.wzgrx.clearkit.ui.preview.PhonePreviewFrame
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareMode
import io.github.wzgrx.clearkit.ui.preview.PreviewEffect
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceGrid
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceItem
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspotChip
import io.github.wzgrx.clearkit.ui.preview.PreviewMediaStage
import io.github.wzgrx.clearkit.ui.preview.PreviewSectionBox
import io.github.wzgrx.clearkit.ui.preview.rememberLivePreviewController
import io.github.wzgrx.clearkit.ui.shell.AdaptiveListDetail
import io.github.wzgrx.clearkit.ui.shell.ClearShell
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearColors
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostMotionPolicy
import io.github.wzgrx.clearkit.view.HostNavController
import io.github.wzgrx.clearkit.view.HostNavPage
import io.github.wzgrx.clearkit.view.HostNavPanel
import io.github.wzgrx.clearkit.view.HostPreviewBlock
import io.github.wzgrx.clearkit.view.HostPreviewEffect
import io.github.wzgrx.clearkit.view.HostPreviewPage
import io.github.wzgrx.clearkit.view.HostPreviewStyle
import io.github.wzgrx.clearkit.view.HostPreviewView
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.HostToolItem
import io.github.wzgrx.clearkit.view.HostToolPanel
import io.github.wzgrx.clearkit.view.HostToolPanelConfig
import io.github.wzgrx.clearkit.view.HostTouchBox
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * CK-02 确定性像素级黄金图视觉回归测试套件（v2.7.0，共 44 张高价值基准图）：
 * - 基于 Robolectric Native Graphics 固定字体、密度（xhdpi 2x）、视口、语言与无动效时钟；
 * - 默认运行在**严格比对模式**（绝不自动覆盖黄金图，缺图或像素差异超阈即报错，并将 actual + diff PNG 写入 `catalog/build/reports/goldens-diff/` 供 CI 归档）；
 * - 仅在维护者显式传入 `-Pclearkit.recordGoldens=true` 时录制更新 `catalog/src/test/resources/goldens/<name>.png`；
 * - 同步执行几何边界/裁切校验，保留原 `CatalogVisualRegressionTest` 作为轻量快速烟雾检查。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CatalogGoldenScreenshotTest {

    @Suppress("DEPRECATION")
    @get:Rule
    val rule = createComposeRule()

    private val recordMode: Boolean
        get() = System.getProperty("clearkit.recordGoldens").equals("true", ignoreCase = true)

    /** 可选精准录制过滤名单（`-Pclearkit.recordOnly=24_...,45_...`），未指定则录制当前测试命中的黄金图。 */
    private val recordOnlySet: Set<String> by lazy {
        System.getProperty("clearkit.recordOnly")
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
    }

    private fun shouldRecordGolden(name: String): Boolean =
        recordMode && (recordOnlySet.isEmpty() || name in recordOnlySet || recordOnlySet.any { name.startsWith(it) })

    private val catalogRootDir: File by lazy {
        val prop = System.getProperty("clearkit.projectDir")
        if (!prop.isNullOrBlank()) {
            File(prop)
        } else {
            listOf(File("catalog"), File(".")).first { File(it, "src/test").isDirectory }
        }
    }

    private val goldensDir: File get() = File(catalogRootDir, "src/test/resources/goldens")
    private val diffReportDir: File get() = File(catalogRootDir, "build/reports/goldens-diff")

    private lateinit var prevLocale: Locale

    @Before
    fun setUp() {
        prevLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        HostMotionPolicy.reduceMotionOverride = true
    }

    @After
    fun tearDown() {
        HostMotionPolicy.reduceMotionOverride = null
        Locale.setDefault(prevLocale)
    }

    /** 组 1（8 张）：设计基础色板（浅/深/高对比/中灰 #777777/极端种子）与 G² 圆角/字阶/场景色。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h732dp-xhdpi")
    fun group01_designFoundationsPalettesAndCorners() {
        val scenes = listOf(
            "01_foundation_palette_light_teal" to GoldenScene(
                anchorText = "Teal 浅色基线",
                content = {
                    PaletteSpecimen(
                        title = "Teal 浅色基线",
                        colors = clearColors(ClearAccent.Teal, dark = false),
                    )
                },
            ),
            "02_foundation_palette_dark_teal" to GoldenScene(
                anchorText = "Teal 深色基线",
                content = {
                    PaletteSpecimen(
                        title = "Teal 深色基线",
                        colors = clearColors(ClearAccent.Teal, dark = true),
                    )
                },
            ),
            "03_foundation_palette_light_high_contrast" to GoldenScene(
                anchorText = "高对比浅色模式",
                content = {
                    PaletteSpecimen(
                        title = "高对比浅色模式",
                        colors = clearColors(ClearAccent.Rose, dark = false, highContrast = true),
                    )
                },
            ),
            "04_foundation_palette_dark_high_contrast" to GoldenScene(
                anchorText = "高对比深色模式",
                content = {
                    PaletteSpecimen(
                        title = "高对比深色模式",
                        colors = clearColors(ClearAccent.Rose, dark = true, highContrast = true),
                    )
                },
            ),
            "05_foundation_palette_midgray_777777_light" to GoldenScene(
                anchorText = "中灰 #777777 浅色",
                content = {
                    PaletteSpecimen(
                        title = "中灰 #777777 浅色",
                        colors = clearColors(ClearAccent.from(Color(0xFF777777)), dark = false),
                    )
                },
            ),
            "06_foundation_palette_midgray_777777_dark" to GoldenScene(
                anchorText = "中灰 #777777 深色",
                content = {
                    PaletteSpecimen(
                        title = "中灰 #777777 深色",
                        colors = clearColors(ClearAccent.from(Color(0xFF777777)), dark = true),
                    )
                },
            ),
            "07_foundation_palette_extreme_seeds" to GoldenScene(
                anchorText = "极端种子对比闭环",
                content = { ExtremeSeedsSpecimen() },
            ),
            "08_foundation_corners_and_typography" to GoldenScene(
                anchorText = "G² 圆角与字阶矩阵",
                content = { CornersAndTypographySpecimen() },
            ),
        )
        runComposeGoldenBatch(scenes)
    }

    /** 组 2（10 张）：高频控件（SwitchRow / SliderRow / ChipGroup / CardGroup / Notice / Steppers）。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h732dp-xhdpi")
    fun group02_highFrequencyControls() {
        val scenes = listOf(
            "09_control_switch_rows_light" to GoldenScene("核心功能开关") { SwitchRowsSpecimen(dark = false) },
            "10_control_switch_rows_dark" to GoldenScene("核心功能开关") { SwitchRowsSpecimen(dark = true) },
            "11_control_slider_rows_light" to GoldenScene("悬浮球不透明度") { SliderRowsSpecimen(dark = false) },
            "12_control_slider_rows_dark" to GoldenScene("悬浮球不透明度") { SliderRowsSpecimen(dark = true) },
            "13_control_chip_group_and_filters_light" to GoldenScene("正则匹配") { ChipsAndFiltersSpecimen(dark = false) },
            "14_control_chip_group_and_filters_dark" to GoldenScene("正则匹配") { ChipsAndFiltersSpecimen(dark = true) },
            "15_control_card_group_and_metrics_light" to GoldenScene("已验证符号") { CardGroupAndMetricsSpecimen() },
            "16_control_notices_all_tones_light" to GoldenScene("提示与状态徽标") { NoticesSpecimen(dark = false) },
            "17_control_notices_all_tones_dark" to GoldenScene("提示与状态徽标") { NoticesSpecimen(dark = true) },
            "18_control_steppers_and_empty_error_states" to GoldenScene("步骤与边界态") { SteppersAndStatesSpecimen() },
        )
        runComposeGoldenBatch(scenes)
    }

    /** 组 3（6 张）：编辑交互与弹层（ClearDialog / ClearSheet / ClearEditSheet 脏态 / 规则与差异预览）。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h732dp-xhdpi")
    fun group03_modalsAndEditingInteractions() {
        val scenes = listOf(
            "19_modal_clear_dialog_confirm_light" to GoldenScene("高危操作确认", captureDialog = true) {
                ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
                    ConfirmDialog(
                        title = "高危操作确认",
                        message = "将清空全部自定义规则并恢复默认基线，确认继续？",
                        confirmText = "确认重置",
                        danger = true,
                        onDismiss = {},
                        onConfirm = {},
                    )
                }
            },
            "20_modal_clear_dialog_confirm_dark" to GoldenScene("高危操作确认", captureDialog = true) {
                ClearTheme(colors = clearColors(ClearAccent.Copper, dark = true), reduceMotion = true, glass = false) {
                    ConfirmDialog(
                        title = "高危操作确认",
                        message = "深色模式下验证危险按钮与描边对比度达标。",
                        confirmText = "继续执行",
                        danger = true,
                        onDismiss = {},
                        onConfirm = {},
                    )
                }
            },
            "21_modal_clear_sheet_light" to GoldenScene("选择净化策略", captureDialog = true) {
                ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
                    ClearSheet(title = "选择净化策略", subtitle = "立即作用于首页与详情流", onDismiss = {}) {
                        SheetOption("标准净化", selected = true, multi = false, detail = "保留正文与推荐，仅去推广") {}
                        SheetOption("极简纯净", selected = false, multi = false, detail = "隐藏全部横幅、悬浮角标与热搜") {}
                        SheetOption("仅诊断记录", selected = false, multi = false, detail = "不修改视图，仅输出命中日志") {}
                    }
                }
            },
            "22_modal_clear_edit_sheet_dirty_light" to GoldenScene("编辑屏蔽规则", captureDialog = true) {
                EditSheetDirtySpecimen(dark = false)
            },
            "23_modal_clear_edit_sheet_dirty_dark" to GoldenScene("编辑屏蔽规则", captureDialog = true) {
                EditSheetDirtySpecimen(dark = true)
            },
            "24_modal_rule_editor_and_diff_preview" to GoldenScene("规则管理与差异预览") {
                RuleEditorAndDiffSpecimen()
            },
        )
        runComposeGoldenBatch(scenes)
    }

    /** 组 4（5 张）：复杂壳层与实物预览（ClearShell / LazyPage / LivePreviewCanvas 净化与原貌对比）。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h732dp-xhdpi")
    fun group04_shellsAndLivePreview() {
        val scenes = listOf(
            "25_shell_clear_shell_compact_light" to GoldenScene("总览") { CompactShellSpecimen(dark = false) },
            "26_shell_clear_shell_compact_dark" to GoldenScene("总览") { CompactShellSpecimen(dark = true) },
            "28_shell_lazy_page_diagnostics_light" to GoldenScene("诊断日志中心") { LazyPageDiagnosticsSpecimen() },
            "29_shell_live_preview_purified" to GoldenScene("宿主首页预览") { LivePreviewSpecimen(mode = PreviewCompareMode.DRAFT) },
            "30_shell_live_preview_original" to GoldenScene("宿主首页预览") { LivePreviewSpecimen(mode = PreviewCompareMode.ORIGINAL) },
        )
        runComposeGoldenBatch(scenes)
    }

    /** 组 5（1 张）：平板宽屏 `AdaptiveListDetail` 双栏布局（840x600dp，主动选中右栏详情并断言展开）。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w840dp-h600dp-xhdpi")
    fun group05_adaptiveListDetailTabletExpanded() {
        runComposeGoldenBatch(
            listOf(
                "27_shell_adaptive_list_detail_expanded" to GoldenScene(
                    anchorText = "当前右侧详情栏已展开（feed）",
                    beforeCapture = {
                        rule.onNodeWithText("信息流规则").performClick()
                        rule.waitForIdle()
                    },
                ) {
                    ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
                        AdaptiveListDetail(
                            id = "golden_tablet",
                            list = { select ->
                                PageFrame(title = "规则分类", subtitle = "", back = false) {
                                    ClearCardGroup {
                                        item { SwitchRow("开屏与弹窗净化", "已拦截 128 次", checked = true, onChange = {}) }
                                        item { NavRow("信息流规则", value = "24 条", onClick = { select("feed") }) }
                                        item { NavRow("详情页净化", value = "12 条", divider = false, onClick = { select("detail") }) }
                                    }
                                }
                            },
                            detail = { key, _ ->
                                PageFrame(title = "详情 · $key", subtitle = "", back = false) {
                                    Notice("当前右侧详情栏已展开（$key）", tone = Tone.OK)
                                }
                            },
                            openFull = {},
                        )
                    }
                },
            ),
        )
    }

    /** 组 6（8 张）：宿主纯 View 组件（HostDialog / HostSheet / HostNavPanel / HostToolPanel / HostPreviewView）。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h732dp-xhdpi")
    fun group06_hostPureViewComponents() {
        val failures = ArrayList<String>()
        val controller = Robolectric.buildActivity(GoldenHostActivity::class.java).setup()
        val activity = controller.get()
        val decor = activity.window.decorView as ViewGroup
        val widthPx = 824  // 412dp * 2
        val heightPx = 1464 // 732dp * 2
        layoutExact(decor, widthPx, heightPx)

        val lightColors = clearViewColors(ViewAccent.Teal, dark = false)
        val darkColors = clearViewColors(ViewAccent.Copper, dark = true)
        val darkHcColors = clearViewColors(ViewAccent.Rose, dark = true, highContrast = true)

        try {
            // 31 & 32: HostDialog light & dark
            listOf("31_host_view_dialog_light" to lightColors, "32_host_view_dialog_dark" to darkColors).forEach { (name, c) ->
                val dlg = HostDialog.confirm(
                    activity = activity,
                    title = "宿主弹窗视觉基线",
                    message = "剥离系统灰泥底，验证圆角、双按钮热区与文字对比度。",
                    colors = c,
                    confirmLabel = "应用配置",
                    cancelLabel = "取消",
                    onConfirm = {},
                )!!
                val dlgDecor = dlg.dialog.window!!.decorView
                val bmp = renderViewToBitmap(dlgDecor, widthPx, heightPx, if (c.dark) 0xFF0E0F10.toInt() else 0xFFF6F6F3.toInt())
                assertRichViewHierarchy(name, dlgDecor, "宿主弹窗视觉基线")
                verifyOrRecordGolden(name, bmp, failures)
                dlg.dismiss()
                shadowOf(Looper.getMainLooper()).idle()
            }

            // 33 & 34: HostSheet light & dark
            listOf("33_host_view_sheet_light" to lightColors, "34_host_view_sheet_dark" to darkColors).forEach { (name, c) ->
                val before = decor.childCount
                val sheet = HostSheet.show(
                    activity = activity,
                    title = "宿主底部抽屉基线",
                    subtitle = "零 Compose · 零 AndroidX · 零 R.*",
                    colors = c,
                    footer = { bar ->
                        bar.addView(pillButton("保存更改", primary = true) {})
                    },
                ) { body ->
                    body.addView(sectionLabel("核心选项"))
                    body.addView(
                        card {
                            addView(switchRow("去除信息流推广", summary = "实时过滤广告卡片", checked = true) {})
                            addView(sliderRow("悬浮球不透明度", min = 30, max = 100, value = 80, format = { "$it%" }) {})
                        },
                    )
                }!!
                val overlay = decor.getChildAt(before)
                val bmp = renderViewToBitmap(overlay, widthPx, heightPx, c.ground)
                assertRichViewHierarchy(name, overlay, "宿主底部抽屉基线")
                verifyOrRecordGolden(name, bmp, failures)
                sheet.dismiss()
                shadowOf(Looper.getMainLooper()).idle()
            }

            // 35: HostNavPanel light
            run {
                val before = decor.childCount
                val nav = HostNavPanel.show(
                    activity = activity,
                    rootPage = object : HostNavPage {
                        override val route = "root"
                        override val title = "宿主多页导航面板"
                        override val subtitle = "支持拼音检索与子页视差栈"
                        override val searchable = true
                        override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
                            container.addView(sectionLabel("快捷净化开关"))
                            container.addView(
                                card {
                                    addView(switchRow("开屏广告自动跳过", checked = true) {})
                                    addView(actionRow("高级规则管理", summary = "已启用 18 条规则", value = "进入") {})
                                },
                            )
                        }
                    },
                    colors = lightColors,
                )!!
                val overlay = decor.getChildAt(before)
                val bmp = renderViewToBitmap(overlay, widthPx, heightPx, lightColors.ground)
                assertRichViewHierarchy("35_host_view_nav_panel_light", overlay, "宿主多页导航面板")
                verifyOrRecordGolden("35_host_view_nav_panel_light", bmp, failures)
                nav.dismiss()
                shadowOf(Looper.getMainLooper()).idle()
            }

            // 36: HostToolPanel light
            run {
                val before = decor.childCount
                val tool = HostToolPanel.show(
                    activity = activity,
                    anchor = HostTouchBox(700f, 520f, 800f, 640f),
                    anchorOnRight = true,
                    colors = lightColors,
                    config = HostToolPanelConfig(title = "快捷工具盘", subtitle = "2 列锚定模式"),
                    items = listOf(
                        HostToolItem.QuickSwitch("s1", "去广告", checked = true) {},
                        HostToolItem.QuickSwitch("s2", "净链接", checked = false) {},
                        HostToolItem.Action("a1", "复制诊断", badge = "NEW") {},
                        HostToolItem.Action("a2", "隐藏水印", enabled = false, disabledReason = "当前页不可用") {},
                    ),
                )!!
                val overlay = decor.getChildAt(before)
                val bmp = renderViewToBitmap(overlay, widthPx, heightPx, lightColors.ground)
                assertRichViewHierarchy("36_host_view_tool_panel_light", overlay, "快捷工具盘")
                verifyOrRecordGolden("36_host_view_tool_panel_light", bmp, failures)
                tool.dismiss()
                shadowOf(Looper.getMainLooper()).idle()
            }

            // 37 & 38: HostPreviewView light & dark high-contrast
            val samplePage = HostPreviewPage(
                title = "宿主界面实物预览",
                note = "点选图块即可切换对应净化规则",
                changedCount = 2,
                blocks = listOf(
                    HostPreviewBlock("banner", "顶部开屏焦点横幅", style = HostPreviewStyle.MEDIA, effect = HostPreviewEffect.HIDE, active = true, changed = true),
                    HostPreviewBlock(
                        "feed",
                        "推荐信息流分组",
                        style = HostPreviewStyle.GROUP,
                        effect = HostPreviewEffect.CONTEXT,
                        children = listOf(
                            HostPreviewBlock("ad1", "推广商品卡片", style = HostPreviewStyle.ROW, effect = HostPreviewEffect.HIDE, active = true, changed = true),
                            HostPreviewBlock("normal", "正常内容卡片", style = HostPreviewStyle.ROW, effect = HostPreviewEffect.CONTEXT),
                        ),
                    ),
                    HostPreviewBlock("tabs", "底栏快捷入口", style = HostPreviewStyle.TABS, effect = HostPreviewEffect.MARK, active = true, mark = "精简"),
                ),
            )
            listOf("37_host_view_preview_view_light" to lightColors, "38_host_view_preview_view_dark" to darkHcColors).forEach { (name, c) ->
                val wrapper = FrameLayout(activity).apply {
                    setBackgroundColor(c.ground)
                    setPadding(32, 32, 32, 32)
                    val pv = HostPreviewView(activity, c).apply {
                        render(samplePage)
                    }
                    addView(pv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
                val bmp = renderViewToBitmap(wrapper, widthPx, 1080, c.ground)
                assertRichViewHierarchy(name, wrapper, "宿主界面实物预览")
                verifyOrRecordGolden(name, bmp, failures)
            }
        } finally {
            controller.destroy()
        }
        assertNoGoldenFailures(failures)
    }

    /** 组 7（3 张）：大字号 `1.5×` 适配（控件浅/深 + 编辑抽屉脏态，验证不裁切不溢出）。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h732dp-xhdpi", fontScale = 1.5f)
    fun group07_largeFont150Percent() {
        val scenes = listOf(
            "39_a11y_large_font_1_5x_controls_light" to GoldenScene("核心功能开关") { SwitchRowsSpecimen(dark = false) },
            "40_a11y_large_font_1_5x_controls_dark" to GoldenScene("提示与状态徽标") { NoticesSpecimen(dark = true) },
            "41_a11y_large_font_1_5x_edit_sheet" to GoldenScene("编辑屏蔽规则", captureDialog = true) {
                EditSheetDirtySpecimen(dark = false)
            },
        )
        runComposeGoldenBatch(scenes)
    }

    /** 组 8（3 张）：RTL 镜像回归（显式驱动 `LayoutDirection.Rtl` 并验证真实镜像坐标 + 宿主纯 View 抽屉）。 */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-ldrtl-w412dp-h732dp-xhdpi")
    fun group08_rtlMirroringComposeAndHostView() {
        runComposeGoldenBatch(
            listOf(
                "42_a11y_rtl_shell_and_controls_light" to GoldenScene(
                    anchorText = "总览",
                    beforeCapture = {
                        // 断言 RTL 真正发生坐标镜像：首 Tab「总览」在右侧，末 Tab「诊断」在左侧
                        val firstTabBounds = rule.onNodeWithText("总览").fetchSemanticsNode().boundsInRoot
                        val lastTabBounds = rule.onNodeWithText("诊断").fetchSemanticsNode().boundsInRoot
                        assertTrue(
                            "42 RTL 模式下首标签「总览」应位于末标签「诊断」右侧 (first=$firstTabBounds, last=$lastTabBounds)",
                            firstTabBounds.left > lastTabBounds.left,
                        )
                    },
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        CompactShellSpecimen(dark = false)
                    }
                },
                "43_a11y_rtl_evidence_and_hero_dark" to GoldenScene("拦截分类证据") {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        RtlEvidenceAndHeroSpecimen()
                    }
                },
            ),
        )

        // 44: RTL 纯 View HostSheet
        val failures = ArrayList<String>()
        val controller = Robolectric.buildActivity(GoldenHostActivity::class.java).setup()
        val activity = controller.get()
        val decor = activity.window.decorView as ViewGroup
        layoutExact(decor, 824, 1464)
        val c = clearViewColors(ViewAccent.Teal, dark = false)
        try {
            val before = decor.childCount
            val sheet = HostSheet.show(activity, title = "RTL 镜像宿主抽屉", subtitle = "验证开关滑块与行尾箭头镜像", colors = c) { body ->
                body.addView(sectionLabel("RTL 控件检查"))
                body.addView(
                    card {
                        addView(switchRow("启用镜像布局适配", summary = "右侧起点与滑块方向一致", checked = true) {})
                        addView(actionRow("更多规则选项", value = "已开") {})
                    },
                )
            }!!
            val overlay = decor.getChildAt(before)
            overlay.layoutDirection = View.LAYOUT_DIRECTION_RTL
            val bmp = renderViewToBitmap(overlay, 824, 1464, c.ground)
            assertRichViewHierarchy("44_a11y_rtl_host_view_sheet_light", overlay, "RTL 镜像宿主抽屉")
            verifyOrRecordGolden("44_a11y_rtl_host_view_sheet_light", bmp, failures)
            sheet.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.destroy()
        }
        assertNoGoldenFailures(failures)
    }

    /**
     * 组 8（14 张，CK28-07）：HeroBentoTile(4) / HeroStatStrip(3) / EntryCard(2) / ExpandableCard(2) / HeroCard(3)
     * 覆盖窄宽、高 DPI、大字号 1.5x 与双元素自动换行重排，并同步校验 `TextLayoutResult` 零省略零溢出。
     */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h740dp-xhdpi")
    fun group08_v28AdaptiveCardsAndNarrowHighDpi() {
        val scenes = listOf(
            "45_v28_bento_narrow_144dp_light" to GoldenScene(
                anchorText = "今日拦截总计",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.0f) {
                        HeroSpecimenContainer {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HeroBentoTile(
                                    label = "今日拦截总计",
                                    value = "12,480",
                                    unit = "次请求",
                                    detail = "开屏与信息流净化稳定运行",
                                    modifier = Modifier.weight(1f),
                                )
                                HeroBentoTile(
                                    label = "规则命中率",
                                    value = "99.4",
                                    unit = "%",
                                    detail = "零歧义自动匹配",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                },
            ),
            "46_v28_bento_narrow_144dp_dark" to GoldenScene(
                anchorText = "内存节省估算",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = true, fontScale = 1.0f) {
                        HeroSpecimenContainer {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HeroBentoTile(
                                    label = "内存节省估算",
                                    value = "348",
                                    unit = "MB",
                                    detail = "减少商业组件常驻开销",
                                    modifier = Modifier.weight(1f),
                                )
                                HeroBentoTile(
                                    label = "悬浮窗帧率",
                                    value = "120",
                                    unit = "Hz",
                                    detail = "零多余布局测量",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                },
            ),
            "47_v28_bento_fontscale_1_5x" to GoldenScene(
                anchorText = "大字号窄卡指标",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.5f) {
                        HeroSpecimenContainer {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HeroBentoTile(
                                    label = "大字号窄卡指标",
                                    value = "491",
                                    unit = "条规则",
                                    detail = "自动增高绝不裁切",
                                    modifier = Modifier.weight(1f),
                                )
                                HeroBentoTile(
                                    label = "本机验证通过",
                                    value = "100",
                                    unit = "%",
                                    detail = "完整可读零省略",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                },
            ),
            "48_v28_bento_unit_stacked_long_value" to GoldenScene(
                anchorText = "超长数值自动换行",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.25f) {
                        HeroSpecimenContainer {
                            Box(Modifier.width(164.dp)) {
                                HeroBentoTile(
                                    label = "超长数值自动换行",
                                    value = "1,284,960",
                                    unit = "次累计拦截",
                                    detail = "单位在窄宽下自动折至下一行完整展示",
                                )
                            }
                        }
                    }
                },
            ),
            "49_v28_stat_strip_narrow_light" to GoldenScene(
                anchorText = "宿主适配进度概览",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.0f) {
                        HeroSpecimenContainer {
                            HeroStatStrip(
                                title = "宿主适配进度概览",
                                stat = "491 / 491",
                                detail = "全量符号校验通过且缓存命中耗时低于 12ms",
                            )
                        }
                    }
                },
            ),
            "50_v28_stat_strip_dark_long_stat" to GoldenScene(
                anchorText = "深色长指标自动重排",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = true, fontScale = 1.0f) {
                        HeroSpecimenContainer {
                            Box(Modifier.width(220.dp)) {
                                HeroStatStrip(
                                    title = "深色长指标自动重排",
                                    stat = "已启用 248 项净化策略",
                                    detail = "标题与统计值放不下时自动上下分行，保持完整可读",
                                )
                            }
                        }
                    }
                },
            ),
            "51_v28_stat_strip_fontscale_1_5x" to GoldenScene(
                anchorText = "大字号统计条",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.5f) {
                        HeroSpecimenContainer {
                            HeroStatStrip(
                                title = "大字号统计条",
                                stat = "98.6% 健康",
                                detail = "支持多行自然折行不省略关键状态说明",
                            )
                        }
                    }
                },
            ),
            "52_v28_entry_card_multiline_light" to GoldenScene(
                anchorText = "核心规则入口卡片",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.0f) {
                        EntryCard(
                            icon = ClearIcons.Shield,
                            title = "核心规则入口卡片",
                            subtitle = "支持多行业务说明在窄屏与高 DPI 下完整展开，不再被硬性截断为省略号",
                            onClick = {},
                        )
                    }
                },
            ),
            "53_v28_entry_card_multiline_fontscale_1_5x" to GoldenScene(
                anchorText = "大字号入口说明",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = true, fontScale = 1.5f) {
                        EntryCard(
                            icon = ClearIcons.Tune,
                            title = "大字号入口说明",
                            subtitle = "放大字号 1.5x 时主标题与副标题均自然折行并保持清晰层级",
                            onClick = {},
                        )
                    }
                },
            ),
            "54_v28_expandable_card_badge_collapsed_expanded" to GoldenScene(
                anchorText = "高级过滤与正则策略",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.0f) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ExpandableCard(
                                title = "高级过滤与正则策略",
                                subtitle = "包含开屏、信息流与直播间推广净化子项",
                                badge = "已启用 12 项",
                                icon = ClearIcons.Regex,
                                hue = ClearHue.TEAL,
                                expanded = false,
                                onExpandedChange = {},
                            ) {}
                            ExpandableCard(
                                title = "宿主防污染保护详情",
                                subtitle = "展开后显示完整配置与无障碍状态语义",
                                badge = "运行正常",
                                icon = ClearIcons.Shield,
                                hue = ClearHue.BLUE,
                                expanded = true,
                                onExpandedChange = {},
                            ) {
                                SwitchRow("隔离宿主主题与字体倍率", checked = true, onChange = {})
                            }
                        }
                    }
                },
            ),
            "55_v28_expandable_card_narrow_fontscale_1_5x" to GoldenScene(
                anchorText = "窄宽大字号折叠卡",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = true, fontScale = 1.5f) {
                        Box(Modifier.width(260.dp)) {
                            ExpandableCard(
                                title = "窄宽大字号折叠卡",
                                subtitle = "徽章自动下移换行避免挤压主标题",
                                badge = "v2.8.0 推荐",
                                expanded = false,
                                onExpandedChange = {},
                            ) {}
                        }
                    }
                },
            ),
            "56_v28_hero_card_standard_light" to GoldenScene(
                anchorText = "ClearKit 引擎已激活",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.0f) {
                        HeroCard(
                            status = "ClearKit 引擎已激活",
                            action = "查看诊断",
                            onAction = {},
                            line = "v2.8.0 · 宿主版本 8.0.54 · 全部 491 条符号已校验通过",
                        )
                    }
                },
            ),
            "57_v28_hero_card_narrow_stacked_action" to GoldenScene(
                anchorText = "宿主环境检测到新版本待适配",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.15f) {
                        Box(Modifier.width(240.dp)) {
                            HeroCard(
                                status = "宿主环境检测到新版本待适配",
                                action = "立即开始本机适配",
                                onAction = {},
                                line = "状态文案与操作按钮在窄宽下自动分层排布，绝不挤压截断按钮文字",
                            )
                        }
                    }
                },
            ),
            "58_v28_hero_card_fontscale_1_5x_dark" to GoldenScene(
                anchorText = "深色大字号顶卡状态",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = true, fontScale = 1.5f) {
                        HeroCard(
                            status = "深色大字号顶卡状态",
                            action = "重新检测",
                            onAction = {},
                            line = "高对比与 1.5x 字号下版本行完整展示不截断",
                        )
                    }
                },
            ),
        )
        runComposeGoldenBatch(scenes)
    }

    /**
     * 组 9（4 张，CK28-08）：SearchBar 与 ClearSearchField 常规/长文案/大字号 1.5x 解除死高与 48dp 无障碍触控热区。
     */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h740dp-xhdpi")
    fun group09_v28SearchAndLargeFontAdaptive() {
        val scenes = listOf(
            "59_v28_search_bar_standard_light" to GoldenScene(
                anchorText = "搜索全部 665 项净化规则或拼音首字母…",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.0f) {
                        SearchBar(hint = "搜索全部 665 项净化规则或拼音首字母…", onClick = {})
                        ClearSearchField(value = "", onValueChange = {}, placeholder = "输入关键词或拼音检索…")
                    }
                },
            ),
            "60_v28_search_bar_long_query_1_5x" to GoldenScene(
                anchorText = "搜索开屏广告、信息流推广、悬浮球与实验功能配置项",
                assertNoTextOverflow = true,
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.5f) {
                        Text("大字号搜索与输入框排版", style = Clear.type.title, color = Clear.colors.text)
                        SearchBar(hint = "搜索开屏广告、信息流推广、悬浮球与实验功能配置项", onClick = {})
                        ClearCardGroup(title = "命中示例") {
                            item { ValueRow("开屏广告过滤", value = "已开启", divider = false) }
                        }
                    }
                },
            ),
            "61_v28_clear_search_field_dark_with_clear" to GoldenScene(
                anchorText = "去开屏广告",
                content = {
                    AdaptiveSpecimenSurface(dark = true, fontScale = 1.0f) {
                        ClearSearchField(
                            value = "去开屏广告",
                            onValueChange = {},
                            placeholder = "搜索净化规则…",
                            trailingActions = {
                                PillButton("筛选", onClick = {}, style = PillStyle.Tonal, height = 34.dp)
                            },
                        )
                    }
                },
            ),
            "62_v28_clear_search_field_narrow_1_5x" to GoldenScene(
                anchorText = "输入规则名称或拼音检索",
                content = {
                    AdaptiveSpecimenSurface(dark = false, fontScale = 1.5f) {
                        Box(Modifier.width(260.dp)) {
                            ClearSearchField(
                                value = "",
                                onValueChange = {},
                                placeholder = "输入规则名称或拼音检索",
                            )
                        }
                    }
                },
            ),
        )
        runComposeGoldenBatch(scenes)
    }

    /**
     * 组 10（6 张，CK28-08 & CK28-06）：HostToast 进度胶囊长标签/可点击/1.5x 与 HostDialog 限高/IME 黄金图。
     */
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h740dp-xhdpi")
    fun group10_v28HostToastCapsuleAndDialogMaxHeight() {
        val failures = ArrayList<String>()
        val w = 720
        val h = 1480
        val controller = Robolectric.buildActivity(GoldenHostActivity::class.java).setup()
        try {
            val activity = controller.get()
            val decor = activity.window.decorView as ViewGroup
            // 为宿主页面底图填入真实宿主卡片背景，既贴近真机视觉也满足富渲染前景覆盖守卫
            val light = clearViewColors(ViewAccent.Teal, dark = false)
            val hostUi = HostUi(activity, light)
            val backdropContent = LinearLayout(hostUi.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(hostUi.dp(16), hostUi.dp(96), hostUi.dp(16), hostUi.dp(16))
                addView(hostUi.sectionLabel("宿主页面实时预览"))
                addView(
                    hostUi.card(
                        listOf(
                            hostUi.actionRow("去除开屏广告", summary = "悬浮进度胶囊叠加于顶部状态区", value = "生效") {},
                            hostUi.actionRow("信息流净化引擎", summary = "高 DPI 与大字号完整展示不裁切", value = "v2.8.0") {},
                        ),
                    ),
                )
            }
            activity.setContentView(backdropContent)
            layoutExact(decor, w, h)

            // 63: HostToast 长标签浅色进度胶囊 + 校验非截断多行
            val t1 = HostToast.progress(activity, light, "正在校验宿主高版本 491 项核心符号映射关系（第 18/25 组）", 0.72f)
            shadowOf(Looper.getMainLooper()).idle()
            assertRichViewHierarchy("63_v28_host_toast_progress_long_label_light", decor, "491 项核心符号")
            verifyOrRecordGolden("63_v28_host_toast_progress_long_label_light", renderViewToBitmap(decor, w, h, light.ground), failures)
            HostToast.hideProgress(t1)
            shadowOf(Looper.getMainLooper()).idle()

            // 64: HostToast 可点击深色进度胶囊（验证 48dp 无障碍点击热区高度）
            val dark = clearViewColors(ViewAccent.Rose, dark = true)
            val t2 = HostToast.progress(activity, dark, "宿主适配进行中（点按查看明细）", 0.45f, tone = HostToastTone.INFO) {}
            shadowOf(Looper.getMainLooper()).idle()
            assertRichViewHierarchy("64_v28_host_toast_progress_clickable_dark", decor, "点按查看明细")
            verifyOrRecordGolden("64_v28_host_toast_progress_clickable_dark", renderViewToBitmap(decor, w, h, dark.ground), failures)
            HostToast.hideProgress(t2)
            shadowOf(Looper.getMainLooper()).idle()

            // 65: HostToast 1.5x 大字号配置进度胶囊
            val prevScale = activity.resources.configuration.fontScale
            activity.resources.configuration.fontScale = 1.5f
            try {
                val t3 = HostToast.progress(activity, light, "大字号 1.5x 进度胶囊完整显示", 0.88f, tone = HostToastTone.OK)
                shadowOf(Looper.getMainLooper()).idle()
                assertRichViewHierarchy("65_v28_host_toast_progress_fontscale_1_5x", decor, "大字号 1.5x")
                verifyOrRecordGolden("65_v28_host_toast_progress_fontscale_1_5x", renderViewToBitmap(decor, w, h, light.ground), failures)
                HostToast.hideProgress(t3)
                shadowOf(Looper.getMainLooper()).idle()
            } finally {
                activity.resources.configuration.fontScale = prevScale
            }

            // 66: HostDialog 超长内容限高可滚动（浅色）
            val longItems = (1..24).map { "可滚动限高规则配置条目 #$it — 支持高 DPI 与超长清单" }
            val dlgLight = requireNotNull(
                HostDialog.singleChoice(activity, "限高滚动单选弹窗（浅色）", longItems, 2, light) {},
            )
            shadowOf(Looper.getMainLooper()).idle()
            val dlgLightDecor = dlgLight.dialog.window!!.decorView
            verifyOrRecordGolden("66_v28_host_dialog_max_height_scrollable_light", renderViewToBitmap(dlgLightDecor, w, h, light.ground), failures)
            dlgLight.dismiss()
            shadowOf(Looper.getMainLooper()).idle()

            // 67: HostDialog 超长内容限高可滚动（深色）
            val dlgDark = requireNotNull(
                HostDialog.multiChoice(activity, "限高滚动多选弹窗（深色）", longItems, setOf(0, 3), dark) {},
            )
            shadowOf(Looper.getMainLooper()).idle()
            val dlgDarkDecor = dlgDark.dialog.window!!.decorView
            verifyOrRecordGolden("67_v28_host_dialog_max_height_dark", renderViewToBitmap(dlgDarkDecor, w, h, dark.ground), failures)
            dlgDark.dismiss()
            shadowOf(Looper.getMainLooper()).idle()

            // 68: HostDialog IME 输入弹窗在压缩高度下输入框与确认按钮可见
            val dlgIme = requireNotNull(
                HostDialog.textInput(
                    activity = activity,
                    title = "IME 键盘态输入弹窗",
                    colors = light,
                    initial = "ClearKit v2.8.0",
                    subtitle = "键盘弹出缩高后输入框与确认按钮仍保持可见",
                    resetLabel = "恢复默认",
                    defaultValue = "默认规则",
                ) {},
            )
            shadowOf(Looper.getMainLooper()).idle()
            val dlgImeDecor = dlgIme.dialog.window!!.decorView
            verifyOrRecordGolden("68_v28_host_dialog_ime_text_input", renderViewToBitmap(dlgImeDecor, w, 920, light.ground), failures)
            dlgIme.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            HostDialog.dismissOwned(controller.get())
            controller.destroy()
        }
        assertNoGoldenFailures(failures)
    }
    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h732dp-xhdpi")
    fun comparatorAndBaselineGuardsRejectBlankIconLossTextLossAndColorDrift() {
        val w = 824
        val h = 1464
        val bg = AndroidColor.argb(255, 246, 246, 243)

        // 1. 退化基线拦截测试：纯白 / 全透明 / 单色暗底 / 仅微弱噪点均必须被 validateRichRenderedBitmap 拒绝
        val pureWhite = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.WHITE) }
        assertTrue("纯白图必须被基线守卫拦截", validateRichRenderedBitmap("synthetic_white", pureWhite) != null)

        val pureTransparent = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.TRANSPARENT) }
        assertTrue("全透明图必须被基线守卫拦截", validateRichRenderedBitmap("synthetic_transparent", pureTransparent) != null)

        val singleDark = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.argb(255, 18, 20, 22)) }
        assertTrue("纯单色暗底必须被基线守卫拦截", validateRichRenderedBitmap("synthetic_dark", singleDark) != null)

        val tinyDot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(bg)
            for (y in 20 until 24) for (x in 20 until 24) setPixel(x, y, AndroidColor.BLACK)
        }
        assertTrue("仅含 4x4 噪点的退化图必须被基线守卫拦截", validateRichRenderedBitmap("synthetic_tiny_dot", tinyDot) != null)

        // 2. 构造合法富渲染基准图（模拟卡片 + 强调色块 + 图标 + 多行色带）
        val baseline = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(bg)
            val canvas = Canvas(this)
            val paint = android.graphics.Paint()
            val palette = intArrayOf(
                AndroidColor.argb(255, 11, 110, 105),
                AndroidColor.argb(255, 255, 255, 255),
                AndroidColor.argb(255, 24, 24, 27),
                AndroidColor.argb(255, 220, 38, 38),
                AndroidColor.argb(255, 217, 119, 6),
                AndroidColor.argb(255, 22, 163, 74),
                AndroidColor.argb(255, 37, 99, 235),
                AndroidColor.argb(255, 124, 58, 237),
                AndroidColor.argb(255, 219, 39, 119),
            )
            palette.forEachIndexed { i, col ->
                paint.color = col
                val top = 40f + i * 140f
                canvas.drawRect(40f, top, w - 40f, top + 90f, paint)
            }
            // 在 (100, 100) 放一个 24x24 图标，在 (200, 350) 放一条 48x14 文本条
            paint.color = AndroidColor.argb(255, 255, 220, 40)
            canvas.drawRect(100f, 100f, 124f, 124f, paint)
            paint.color = AndroidColor.argb(255, 30, 30, 35)
            canvas.drawRect(200f, 350f, 248f, 364f, paint)
        }
        assertTrue("合法富渲染基准图应通过基线守卫", validateRichRenderedBitmap("synthetic_valid", baseline) == null)

        // 3. 完全一致 & 3 个边缘像素抗锯齿微差（delta=2）应通过严格比对
        val identical = baseline.copy(Bitmap.Config.ARGB_8888, true)
        assertTrue("完全一致图像应通过比对", compareBitmapsStrict(baseline, identical).failureReason == null)
        for (k in 0 until 3) {
            val px = identical.getPixel(40 + k, 40)
            identical.setPixel(40 + k, 40, AndroidColor.argb(255, (AndroidColor.red(px) + 2).coerceAtMost(255), AndroidColor.green(px), AndroidColor.blue(px)))
        }
        assertTrue("3 像素 delta=2 边缘抗锯齿应通过比对", compareBitmapsStrict(baseline, identical).failureReason == null)

        // 4. 仅抹除单个 24×24px 图标（全局差异占比仅 0.047% < 0.05%，但局部 16×16 窗口差异达 100%）必须被局部滑窗捕获！
        val missingIcon = baseline.copy(Bitmap.Config.ARGB_8888, true)
        for (y in 100 until 124) for (x in 100 until 124) {
            missingIcon.setPixel(x, y, AndroidColor.argb(255, 11, 110, 105))
        }
        val iconDiff = compareBitmapsStrict(baseline, missingIcon)
        assertTrue("单个 24x24px 图标消失必须被局部块阈值拦截: $iconDiff", iconDiff.failureReason != null)

        // 5. 仅抹除一条 48×14px 局部文字区域必须被局部滑窗捕获！
        val missingText = baseline.copy(Bitmap.Config.ARGB_8888, true)
        for (y in 350 until 364) for (x in 200 until 248) {
            missingText.setPixel(x, y, AndroidColor.argb(255, 24, 24, 27))
        }
        val textDiff = compareBitmapsStrict(baseline, missingText)
        assertTrue("局部 48x14px 文字缺失必须被局部块阈值拦截: $textDiff", textDiff.failureReason != null)

        // 6. 全图仅做均匀 +2 RGB 偏移（逐像素都在 CHANNEL_TOLERANCE=2 内）必须被均值漂移阈值捕获！
        val drifted = baseline.copy(Bitmap.Config.ARGB_8888, true)
        val pxBuf = IntArray(w * h)
        drifted.getPixels(pxBuf, 0, w, 0, 0, w, h)
        for (i in pxBuf.indices) {
            val p = pxBuf[i]
            val r = (AndroidColor.red(p) + 2).coerceAtMost(255)
            val g = (AndroidColor.green(p) + 2).coerceAtMost(255)
            val b = (AndroidColor.blue(p) + 2).coerceAtMost(255)
            pxBuf[i] = AndroidColor.argb(AndroidColor.alpha(p), r, g, b)
        }
        drifted.setPixels(pxBuf, 0, w, 0, 0, w, h)
        val colorDriftDiff = compareBitmapsStrict(baseline, drifted)
        assertTrue("全图均匀 +2 通道偏移必须被均值漂移阈值拦截: $colorDriftDiff", colorDriftDiff.failureReason != null)
    }

    // ==================== 场景构件 ====================

    private data class GoldenScene(
        val anchorText: String,
        val captureDialog: Boolean = false,
        val assertNoTextOverflow: Boolean = false,
        val beforeCapture: (() -> Unit)? = null,
        val content: @Composable () -> Unit,
    )

    private fun runComposeGoldenBatch(scenes: List<Pair<String, GoldenScene>>) {
        val activeIdx = mutableStateOf(0)
        rule.setContent {
            val idx = activeIdx.value
            val (name, scene) = scenes[idx]
            key(name) {
                scene.content()
            }
        }
        val failures = ArrayList<String>()
        for (i in scenes.indices) {
            val (name, scene) = scenes[i]
            rule.runOnIdle { activeIdx.value = i }
            rule.waitForIdle()
            scene.beforeCapture?.invoke()
            rule.waitForIdle()

            // 几何边界与可见性校验：关键锚点文案必须存在、位于可视根边界内，且语义树包含多个有效节点
            val anchorNodes = rule.onAllNodesWithText(scene.anchorText, substring = true).fetchSemanticsNodes()
            assertTrue("$name 未找到预期锚点文案「${scene.anchorText}」", anchorNodes.isNotEmpty())
            val target = if (scene.captureDialog) {
                rule.onAllNodes(isDialog()).onFirst()
            } else {
                rule.onRoot()
            }
            val targetBounds = target.fetchSemanticsNode().boundsInRoot
            val firstBounds = anchorNodes.first().boundsInRoot
            assertTrue(
                "$name 锚点文案几何尺寸异常（疑似裁切）：$firstBounds",
                firstBounds.width > 1f && firstBounds.height > 1f,
            )
            assertTrue(
                "$name 锚点文案越出可视根边界：anchor=$firstBounds, target=$targetBounds",
                firstBounds.right > targetBounds.left && firstBounds.left < targetBounds.right &&
                    firstBounds.bottom > targetBounds.top && firstBounds.top < targetBounds.bottom,
            )
            val visibleNodeCount = countVisibleSemanticsNodes(target.fetchSemanticsNode())
            assertTrue("$name 可见语义节点过少（疑似空树）：$visibleNodeCount", visibleNodeCount >= 2)
            if (scene.assertNoTextOverflow) {
                assertNoVisualTextOverflow(name, target.fetchSemanticsNode())
            }

            val bitmap = target.captureToImage().asAndroidBitmap()
            verifyOrRecordGolden(name, bitmap, failures, allowTranslucentBackdrop = scene.captureDialog)
        }
        assertNoGoldenFailures(failures)
    }

    private fun countVisibleSemanticsNodes(root: SemanticsNode): Int {
        var count = 0
        fun walk(n: SemanticsNode) {
            if (n.boundsInRoot.width > 1f && n.boundsInRoot.height > 1f) count++
            n.children.forEach(::walk)
        }
        walk(root)
        return count
    }

    /** 遍历语义树真实 `TextLayoutResult`，断言所有业务文案零视觉溢出、零省略截断（CK28-07 / CK28-08）。 */
    private fun assertNoVisualTextOverflow(sceneName: String, root: SemanticsNode) {
        val overflows = ArrayList<String>()
        fun walk(node: SemanticsNode) {
            val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)
            if (action != null) {
                val results = ArrayList<TextLayoutResult>()
                val _ = action.action?.invoke(results)
                for (r in results) {
                    val ellipsized = (0 until r.lineCount).any { line -> r.isLineEllipsized(line) }
                    val maxLineW = (0 until r.lineCount).maxOfOrNull { line -> r.getLineRight(line) - r.getLineLeft(line) } ?: 0f
                    val realHeightOverflow = r.didOverflowHeight && (r.multiParagraph.height - r.size.height > 2f)
                    val realWidthOverflow = maxLineW - r.size.width > 2f
                    if (ellipsized || realHeightOverflow || realWidthOverflow) {
                        overflows += "「${r.layoutInput.text.text}」(lines=${r.lineCount}, maxLines=${r.layoutInput.maxLines}, ellipsis=$ellipsized, lineW=$maxLineW, boxW=${r.size.width}, dh=${r.multiParagraph.height - r.size.height})"
                    }
                }
            }
            node.children.forEach(::walk)
        }
        walk(root)
        assertTrue("$sceneName 存在文字视觉溢出或省略截断：${overflows.joinToString(", ")}", overflows.isEmpty())
    }

    @Composable
    private fun HeroSpecimenContainer(content: @Composable () -> Unit) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Clear.shapes.hero)
                .background(Clear.colors.hero)
                .padding(14.dp),
        ) {
            content()
        }
    }

    @Composable
    private fun AdaptiveSpecimenSurface(
        dark: Boolean,
        fontScale: Float,
        content: @Composable () -> Unit,
    ) {
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale)) {
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = dark), reduceMotion = true, glass = false) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Clear.colors.ground)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    content()
                }
            }
        }
    }

    @Composable
    private fun PaletteSpecimen(title: String, colors: ClearColors) {
        ClearTheme(colors = colors, reduceMotion = true, glass = false) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Clear.colors.ground)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(title, style = Clear.type.title, color = Clear.colors.text)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(Clear.shapes.hero)
                        .background(Clear.colors.hero)
                        .padding(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Hero 状态卡主标题", style = Clear.type.section, color = Clear.colors.onHero)
                        Text("WCAG AA 对比度自动闭环保障", style = Clear.type.caption, color = Clear.colors.onHeroSecondary)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SwatchCell("Accent", Clear.colors.accent, Clear.colors.onAccent, Modifier.weight(1f))
                    SwatchCell("Soft", Clear.colors.accentSoft, Clear.colors.accentInk, Modifier.weight(1f))
                    SwatchCell("Inverse", Clear.colors.inverseSurface, Clear.colors.inverseAccent, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SwatchCell("OK", Clear.colors.okSoft, Clear.colors.onOkSoft, Modifier.weight(1f))
                    SwatchCell("WARN", Clear.colors.warnSoft, Clear.colors.onWarnSoft, Modifier.weight(1f))
                    SwatchCell("DANGER", Clear.colors.dangerSoft, Clear.colors.onDangerSoft, Modifier.weight(1f))
                    SwatchCell("INFO", Clear.colors.infoSoft, Clear.colors.onInfoSoft, Modifier.weight(1f))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(Clear.shapes.card)
                        .background(Clear.colors.surface)
                        .border(1.dp, Clear.colors.line, Clear.shapes.card)
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Surface 主文字", style = Clear.type.itemStrong, color = Clear.colors.text)
                        Text("Secondary 说明文案 · Tertiary 12:00", style = Clear.type.caption, color = Clear.colors.textSecondary)
                    }
                    PillButton("主按钮", onClick = {}, height = 38.dp)
                }
            }
        }
    }

    @Composable
    private fun SwatchCell(label: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
        Box(
            modifier
                .height(54.dp)
                .clip(Clear.shapes.small)
                .background(bg)
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = Clear.type.label, color = fg)
        }
    }

    @Composable
    private fun ExtremeSeedsSpecimen() {
        val seeds = listOf(
            "#FFFFFF 纯白" to ClearAccent.from(Color.White),
            "#FFFF00 极黄" to ClearAccent.from(Color.Yellow),
            "#000000 纯黑" to ClearAccent.from(Color.Black),
            "#E0F2FE 浅天蓝" to ClearAccent.from(Color(0xFFE0F2FE)),
        )
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("极端种子对比闭环", style = Clear.type.title, color = Clear.colors.text)
                seeds.forEach { (label, accent) ->
                    val lc = clearColors(accent, dark = false)
                    val dc = clearColors(accent, dark = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.weight(1f).clip(Clear.shapes.small).background(lc.accent).padding(10.dp),
                        ) {
                            Text("浅 · $label", style = Clear.type.label, color = lc.onAccent)
                        }
                        Box(
                            Modifier.weight(1f).clip(Clear.shapes.small).background(dc.accent).padding(10.dp),
                        ) {
                            Text("深 · $label", style = Clear.type.label, color = dc.onAccent)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun CornersAndTypographySpecimen() {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("G² 圆角与字阶矩阵", style = Clear.type.pageTitle, color = Clear.colors.text)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("8dp" to Clear.shapes.block, "12dp" to Clear.shapes.icon, "20dp" to Clear.shapes.card, "28dp" to Clear.shapes.hero).forEach { (tag, shape) ->
                        Box(
                            Modifier.weight(1f).height(52.dp).clip(shape).background(Clear.colors.surface).border(1.dp, Clear.colors.outline, shape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(tag, style = Clear.type.label, color = Clear.colors.text)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClearHue.entries.take(6).forEach { hue ->
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(Clear.shapes.icon).background(hue.bg(false)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(hue.name.take(2), style = Clear.type.micro, color = hue.fg(false))
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().clip(Clear.shapes.card).background(Clear.colors.surface).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("46sp Display 128", style = Clear.type.display, color = Clear.colors.accent)
                    Text("20sp Title 二级页标题", style = Clear.type.title, color = Clear.colors.text)
                    Text("15sp Item 设置行标题", style = Clear.type.item, color = Clear.colors.text)
                    Text("14sp Body 正文说明文字", style = Clear.type.body, color = Clear.colors.textSecondary)
                    Text("13sp Mono 0xFF0B6E69 elapsed=12ms", style = Clear.type.mono, color = Clear.colors.codeText)
                    Text("11sp Micro 最低允许字阶", style = Clear.type.micro, color = Clear.colors.textTertiary)
                }
            }
        }
    }

    @Composable
    private fun SwitchRowsSpecimen(dark: Boolean) {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = dark), reduceMotion = true, glass = false) {
            Column(Modifier.fillMaxSize().background(Clear.colors.ground).padding(vertical = 16.dp)) {
                ClearCardGroup(title = "核心功能开关", footer = "全部开关满足 48dp 行热区与 ToggleableState 无障碍语义") {
                    item { SwitchRow("去除开屏广告", "启动时自动跳过倒计时页", checked = true, onChange = {}) }
                    item { SwitchRow("隐藏推荐流推广", "过滤信息流商业推广卡片", checked = false, onChange = {}) }
                    item { SwitchRow("高刷新率缓冲节流", "120Hz 滚动期间暂停背景取景", checked = true, onChange = {}) }
                    item { ValueRow("当前引擎指纹", value = "dexkit-2.3.1", divider = false) }
                }
            }
        }
    }

    @Composable
    private fun SliderRowsSpecimen(dark: Boolean) {
        ClearTheme(colors = clearColors(ClearAccent.Copper, dark = dark), reduceMotion = true, glass = false) {
            Column(Modifier.fillMaxSize().background(Clear.colors.ground).padding(vertical = 16.dp)) {
                ClearCardGroup(title = "数值与浮点滑块") {
                    item {
                        SliderRow(
                            title = "悬浮球不透明度",
                            summary = "支持步进微调与快捷预设",
                            value = 72f,
                            onValueChange = {},
                            valueFormatter = { "${it.toInt()}%" },
                            valueRange = 20f..100f,
                            steps = 7,
                            stepButtons = true,
                            presets = listOf(40f, 70f, 95f),
                            presetLabel = { "${it.toInt()}%" },
                            changed = true,
                        )
                    }
                    item {
                        SliderRow(
                            title = "置信度阈值 (0..1)",
                            value = 0.65f,
                            onValueChange = {},
                            valueFormatter = { "%.2f".format(Locale.ROOT, it) },
                            valueRange = 0f..1f,
                            stepSize = 0.05f,
                            stepButtons = true,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun ChipsAndFiltersSpecimen(dark: Boolean) {
        ClearTheme(colors = clearColors(ClearAccent.Rose, dark = dark), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilterPills(
                    items = listOf("全部", "已启用", "广告规则", "实验能力"),
                    selected = 1,
                    counts = listOf("48", "18", "22", "8"),
                ) {}
                ClearChipGroup(
                    options = listOf(
                        ChipOption("regex", "正则匹配"),
                        ChipOption("ad", "拦截广告 SDK"),
                        ChipOption("g2", "G² 平滑圆角"),
                        ChipOption("120hz", "120Hz 缓冲"),
                        ChipOption("rtl", "RTL 镜像"),
                    ),
                    selectedValues = setOf("regex", "g2"),
                    onToggle = {},
                )
            }
        }
    }

    @Composable
    private fun CardGroupAndMetricsSpecimen() {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile("已验证符号", "491", sub = "0 歧义", selected = true, modifier = Modifier.weight(1f))
                    MetricTile("Release Lint", "0", sub = "全模块清零", modifier = Modifier.weight(1f))
                }
                StackedMetricBar(
                    segments = listOf(
                        MetricSegment(0.55f, Clear.colors.accent, "Compose"),
                        MetricSegment(0.30f, Clear.colors.ok, "HostView"),
                        MetricSegment(0.15f, Clear.colors.warn, "Preview"),
                    ),
                )
                ClearCardGroup(title = "声明式卡片组") {
                    item { ValueRow("双端契约", value = "v2.7.0") }
                    item { ValueRow("ABI 校验", value = "0 BREAKING", divider = false) }
                }
            }
        }
    }

    @Composable
    private fun NoticesSpecimen(dark: Boolean) {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = dark), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("提示与状态徽标", style = Clear.type.title, color = Clear.colors.text)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(tone = Tone.OK, pulsing = false)
                    SeverityBadge(SeverityLevel.OK)
                    SeverityBadge(SeverityLevel.INFO)
                    SeverityBadge(SeverityLevel.WARN)
                    SeverityBadge(SeverityLevel.ERROR)
                    SeverityBadge(SeverityLevel.CRITICAL)
                }
                Notice("常规信息提示（INFO）", tone = Tone.INFO)
                Notice("所有符号校验通过（OK）", tone = Tone.OK)
                Notice("修改配置后需重启宿主生效（WARN）", tone = Tone.WARN, action = "重启", onAction = {})
                Notice("检测到签名冲突，已自动回滚（DANGER）", tone = Tone.DANGER)
            }
        }
    }

    @Composable
    private fun SteppersAndStatesSpecimen() {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("步骤与边界态", style = Clear.type.title, color = Clear.colors.text)
                ClearStepper(
                    steps = listOf(
                        StepItem("提取宿主 APK", "6 个 Split 校验通过", StepState.DONE),
                        StepItem("并行符号解析", "进度 78%", StepState.ACTIVE),
                        StepItem("生成本地快照", "等待写入", StepState.PENDING),
                    ),
                )
                ProgressRow("离线索引构建", progress = 0.78f, subtitle = "并行解析 18 个 DEX", tone = Tone.OK)
                EmptyStateCard(title = "暂无匹配规则", detail = "更换关键词或点击右上角新增", action = "新增规则", onAction = {}, applyGutter = false)
                ErrorStateCard(reason = "签名校验不通过", title = "读取快照失败", detail = "请重新导出或修复配置文件", retryText = "重新加载", onRetry = {}, applyGutter = false)
            }
        }
    }

    @Composable
    private fun EditSheetDirtySpecimen(dark: Boolean) {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = dark), reduceMotion = true, glass = false) {
            ClearEditSheet(
                title = "编辑屏蔽规则",
                subtitle = "草稿已修改，关闭前受未保存守卫保护",
                dirty = true,
                onDismiss = {},
                onConfirm = {},
                onReset = {},
            ) {
                ClearTextField(
                    value = "^(推广|广告|直播带货).*",
                    onValueChange = {},
                    label = { Text("正则表达式") },
                )
                Spacer(Modifier.height(8.dp))
                Notice("当前草稿存在未保存改动（dirty = true）", tone = Tone.WARN)
            }
        }
    }

    @Composable
    private fun RuleEditorAndDiffSpecimen() {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("规则管理与差异预览", style = Clear.type.title, color = Clear.colors.text)
                ClearRestartBar(count = 2, hostName = "示例宿主", onRestart = {})
                ClearRuleListEditor(
                    title = "关键词黑名单",
                    rules = listOf(
                        RuleEntry("推广卡片", hitCount = 34),
                        RuleEntry("热门直播", hitCount = 12),
                    ),
                    onRulesChange = {},
                )
                ClearConfigDiffPreview(
                    changes = listOf(
                        ConfigDiffEntry("hide_splash", "去除开屏广告", "关闭", "开启", group = "首页"),
                        ConfigDiffEntry("opacity", "悬浮球不透明度", "90%", "75%", group = "浮窗"),
                    ),
                )
            }
        }
    }

    @Composable
    private fun CompactShellSpecimen(dark: Boolean) {
        val tabs = remember {
            listOf(
                ShellTab("home", "总览", ClearIcons.Home),
                ShellTab("rules", "规则", ClearIcons.Shield),
                ShellTab("diag", "诊断", ClearIcons.Bug),
            )
        }
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = dark), reduceMotion = true, glass = false) {
            ClearShell(
                tabs = tabs,
                tabOf = { key -> tabs.indexOfFirst { it.key == key }.takeIf { it >= 0 } },
                adaptive = false,
                tab = { _ ->
                    PageFrame(title = "ClearShell 黄金基线", subtitle = "v2.7.0 · 紧凑模式", back = false) {
                        ClearCardGroup(title = "核心状态") {
                            item { SwitchRow("引擎已激活", "运行时契约一致", checked = true, onChange = {}) }
                            item { ValueRow("已命中符号", value = "491 / 491", divider = false) }
                        }
                    }
                },
                page = { PageFrame(title = it, subtitle = "") {} },
            )
        }
    }

    @Composable
    private fun LazyPageDiagnosticsSpecimen() {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
            LazyPageFrame(title = "诊断日志中心", subtitle = "虚拟化列表 + 堆栈归因", back = false) {
                item(key = "code") {
                    ClearCodeBlock(
                        code = "val c = clearColors(ClearAccent.Teal, dark = false)\nClearCardGroup { item { SwitchRow(...) } }",
                        title = "ClearKit v2.7.0",
                        language = "Kotlin",
                        showLineNumbers = true,
                    )
                }
                item(key = "log") {
                    ClearLogViewer(
                        lines = listOf(
                            "12:00:01.010 I/DexAdapt: 并行扫描 6 个 Split APK",
                            "12:00:01.088 I/ClearKit: 双端契约校验 100% 通过",
                        ),
                        title = "实时日志流",
                        maxHeight = 120.dp,
                    )
                }
                item(key = "inc") {
                    ClearIncidentCard(
                        title = "示例慢回调归因",
                        summary = "展示归因模块与耗时摘要",
                        kind = ClearIncidentKind.ANR,
                        attributedModule = "FeedAdPurifier",
                        timestamp = "12:00:02",
                        blockingDuration = "320ms",
                    )
                }
            }
        }
    }

    @Composable
    private fun LivePreviewSpecimen(mode: PreviewCompareMode) {
        ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false), reduceMotion = true, glass = false) {
            val ctrl = rememberLivePreviewController(initialMode = mode)
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PhonePreviewFrame(hostTitle = "宿主首页预览") {
                    LivePreviewCanvas(
                        title = "宿主首页预览",
                        note = if (mode == PreviewCompareMode.ORIGINAL) "原貌透视模式" else "已净化态",
                        modifiedCount = 2,
                        controller = ctrl,
                    ) {
                        PreviewMediaStage(title = "焦点横幅") {
                            PreviewHotspotChip(
                                PreviewHotspot("splash", "开屏广告", active = true, effect = PreviewEffect.HIDE, overlay = true),
                                onTap = {},
                            )
                        }
                        PreviewSectionBox(title = "推荐流", key = "feed", hidden = false, onToggleHide = {}) {
                            PreviewHotspotChip(PreviewHotspot("banner", "推广条", active = true), onTap = {})
                        }
                    }
                }
                PreviewEvidenceGrid(
                    items = listOf(
                        PreviewEvidenceItem("开屏广告", "已隐藏", detail = "启动倒计时页跳过", healthy = true),
                        PreviewEvidenceItem("推广横条", "已拦截", detail = "信息流推广位净化", healthy = true),
                    ),
                )
            }
        }
    }

    @Composable
    private fun RtlEvidenceAndHeroSpecimen() {
        ClearTheme(colors = clearColors(ClearAccent.Copper, dark = true), reduceMotion = true, glass = false) {
            Column(
                Modifier.fillMaxSize().background(Clear.colors.ground).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ClearEvidenceBarCard(
                    title = "拦截分类证据",
                    items = listOf(
                        EvidenceBarItem("开屏与弹窗", 128, "128 次"),
                        EvidenceBarItem("信息流推广", 74, "74 次"),
                        EvidenceBarItem("详情角标", 32, "32 次"),
                    ),
                )
                ClearHeroRankTile(title = "最高频拦截规则", valueText = "128 次", progress = 0.84f, rankBadge = "1")
                ClearStepper(
                    steps = listOf(
                        StepItem("加载配置", "已完成", StepState.DONE),
                        StepItem("应用镜像", "进行中", StepState.ACTIVE),
                    ),
                )
            }
        }
    }

    // ==================== 渲染、录制与像素级严格比对 ====================

    private fun layoutExact(view: View, widthPx: Int, heightPx: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
    }

    private fun renderViewToBitmap(view: View, widthPx: Int, heightPx: Int, bgArgb: Int): Bitmap {
        layoutExact(view, widthPx, heightPx)
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgArgb)
        view.draw(canvas)
        return bmp
    }

    private data class DiffSummary(
        val mismatchedPixels: Int,
        val totalPixels: Int,
        val globalRatio: Double,
        val maxBlockRatio: Double,
        val meanChannelDrift: Double,
        val maxDelta: Int,
        val failureReason: String?,
    )

    /** 纯 View 黄金图渲染前校验：必须存在多个非零可见子 View，且包含预期锚点文案。 */
    private fun assertRichViewHierarchy(name: String, root: View, expectedText: String) {
        var visibleViews = 0
        var anchorFound = false
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v.width > 1 && v.height > 1) visibleViews++
            if (v is TextView && v.text?.toString()?.contains(expectedText) == true && v.width > 1 && v.height > 1) {
                anchorFound = true
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    walk(v.getChildAt(i))
                }
            }
        }
        walk(root)
        assertTrue("$name 纯 View 层次可见节点过少（疑似未渲染）：$visibleViews", visibleViews >= 3)
        assertTrue("$name 纯 View 层次未找到可见锚点文案「$expectedText」", anchorFound)
    }

    /**
     * 录制与校验共用入口的富渲染防退化守卫（P1-05）：
     * 拦截过小图、全透明图、纯白/纯黑/纯单色图、低方差退化图以及仅含极小局部像素的伪基线。
     */
    private fun validateRichRenderedBitmap(
        name: String,
        bmp: Bitmap,
        allowTranslucentBackdrop: Boolean = false,
    ): String? {
        val w = bmp.width
        val h = bmp.height
        if (w < 100 || h < 100) {
            return "$name: 尺寸异常 ${w}x${h}"
        }
        val total = w * h
        val px = IntArray(total)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        var opaqueCount = 0
        // 使用原始 IntArray(32768) 零装箱统计 15-bit 量化色直方图，避免 120 万像素循环装箱 GC
        val bucketCounts = IntArray(32768)
        var distinctBuckets = 0
        var dominantBucket = 0
        var dominantCount = 0
        var lumSum = 0.0
        var lumSqSum = 0.0
        for (p in px) {
            val a = (p ushr 24) and 0xFF
            if (a >= 200) opaqueCount++
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val bucket = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            val nextCnt = bucketCounts[bucket] + 1
            if (nextCnt == 1) distinctBuckets++
            bucketCounts[bucket] = nextCnt
            if (nextCnt > dominantCount) {
                dominantCount = nextCnt
                dominantBucket = bucket
            }
            val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
            lumSum += lum
            lumSqSum += lum * lum
        }
        val opaqueRatio = opaqueCount.toDouble() / total
        val minOpaque = if (allowTranslucentBackdrop) MIN_MODAL_OPAQUE_RATIO else MIN_OPAQUE_RATIO
        if (opaqueRatio < minOpaque) {
            return "$name: 非透明像素占比过低 (${"%.2f".format(Locale.ROOT, opaqueRatio * 100)}% < ${minOpaque * 100}%)，疑似空白透明图"
        }

        // 以主背景色（最常见量化色）作为背景基准，统计前景覆盖率与空间分布跨度
        val bgR = ((dominantBucket shr 10) and 0x1F) shl 3
        val bgG = ((dominantBucket shr 5) and 0x1F) shl 3
        val bgB = (dominantBucket and 0x1F) shl 3
        var fgCount = 0
        var minFx = w
        var maxFx = -1
        var minFy = h
        var maxFy = -1
        for (idx in 0 until total) {
            val p = px[idx]
            val delta = maxOf(
                abs(((p ushr 16) and 0xFF) - bgR),
                abs(((p ushr 8) and 0xFF) - bgG),
                abs((p and 0xFF) - bgB),
            )
            if (delta > FOREGROUND_BG_DELTA) {
                fgCount++
                val x = idx % w
                val y = idx / w
                if (x < minFx) minFx = x
                if (x > maxFx) maxFx = x
                if (y < minFy) minFy = y
                if (y > maxFy) maxFy = y
            }
        }
        val fgRatio = fgCount.toDouble() / total
        if (fgRatio < MIN_FOREGROUND_RATIO) {
            return "$name: 前景有效像素占比过低 (${"%.2f".format(Locale.ROOT, fgRatio * 100)}% < ${MIN_FOREGROUND_RATIO * 100}%)，疑似仅背景退化图"
        }
        if (distinctBuckets < MIN_DISTINCT_COLOR_BUCKETS) {
            return "$name: 色彩丰富度不足（仅 $distinctBuckets 种量化色 < $MIN_DISTINCT_COLOR_BUCKETS），疑似单色/退化图"
        }
        val meanLum = lumSum / total
        val stdLum = sqrt((lumSqSum / total - meanLum * meanLum).coerceAtLeast(0.0))
        if (stdLum < MIN_LUMINANCE_STDDEV) {
            return "$name: 亮度标准差过低 (${"%.2f".format(Locale.ROOT, stdLum)} < $MIN_LUMINANCE_STDDEV)，疑似近纯色退化图"
        }
        val spanW = if (maxFx >= minFx) (maxFx - minFx + 1).toDouble() / w else 0.0
        val spanH = if (maxFy >= minFy) (maxFy - minFy + 1).toDouble() / h else 0.0
        if (spanW < MIN_FOREGROUND_WIDTH_SPAN || spanH < MIN_FOREGROUND_HEIGHT_SPAN) {
            return "$name: 前景空间跨度过小 (spanW=${"%.2f".format(Locale.ROOT, spanW)}, spanH=${"%.2f".format(Locale.ROOT, spanH)})，疑似局部点状伪渲染"
        }
        return null
    }

    /**
     * 严控像素与局部块比对器（P1-06）：
     * 1. 单像素通道容差收紧至 `CHANNEL_TOLERANCE = 2`；
     * 2. 全局超阈像素比例上限 `MAX_MISMATCH_RATIO = 0.0005`（0.05%）；
     * 3. 16×16 像素（步长 8，50% 重叠滑窗）局部块差异上限 `MAX_BLOCK_MISMATCH_RATIO = 0.08`，确保单个 24×24/40×40 图标或局部文字消失必红；
     * 4. 全图通道均值漂移上限 `MAX_MEAN_CHANNEL_DRIFT = 0.35`，杜绝全图均匀偏色静默放行。
     */
    private fun compareBitmapsStrict(expected: Bitmap, actual: Bitmap): DiffSummary {
        val w = expected.width
        val h = expected.height
        val total = w * h
        val expPx = IntArray(total)
        val actPx = IntArray(total)
        expected.getPixels(expPx, 0, w, 0, 0, w, h)
        actual.getPixels(actPx, 0, w, 0, 0, w, h)

        val mismatchMask = ByteArray(total)
        var mismatched = 0
        var maxDelta = 0
        var totalChannelAbsSum = 0L
        for (idx in 0 until total) {
            val e = expPx[idx]
            val a = actPx[idx]
            if (e == a) continue
            val dr = abs(AndroidColor.red(e) - AndroidColor.red(a))
            val dg = abs(AndroidColor.green(e) - AndroidColor.green(a))
            val db = abs(AndroidColor.blue(e) - AndroidColor.blue(a))
            val da = abs(AndroidColor.alpha(e) - AndroidColor.alpha(a))
            totalChannelAbsSum += (dr + dg + db + da).toLong()
            val d = maxOf(dr, dg, db, da)
            if (d > maxDelta) maxDelta = d
            if (d > CHANNEL_TOLERANCE) {
                mismatchMask[idx] = 1
                mismatched++
            }
        }
        val globalRatio = mismatched.toDouble() / total.toDouble()
        val meanChannelDrift = totalChannelAbsSum.toDouble() / (total.toDouble() * 4.0)

        // 16×16 像素、步长 8 的 50% 重叠滑窗局部差异扫描
        var maxBlockRatio = 0.0
        if (mismatched > 0) {
            var y0 = 0
            while (y0 < h) {
                val yEnd = minOf(y0 + BLOCK_SIZE, h)
                var x0 = 0
                while (x0 < w) {
                    val xEnd = minOf(x0 + BLOCK_SIZE, w)
                    var blockDiff = 0
                    val blockPixels = (xEnd - x0) * (yEnd - y0)
                    for (y in y0 until yEnd) {
                        val rowOff = y * w
                        for (x in x0 until xEnd) {
                            if (mismatchMask[rowOff + x].toInt() != 0) blockDiff++
                        }
                    }
                    if (blockDiff > 0) {
                        val r = blockDiff.toDouble() / blockPixels.toDouble()
                        if (r > maxBlockRatio) maxBlockRatio = r
                    }
                    x0 += BLOCK_STRIDE
                }
                y0 += BLOCK_STRIDE
            }
        }

        val reasons = ArrayList<String>()
        if (globalRatio > MAX_MISMATCH_RATIO) {
            reasons += "global=${"%.4f".format(Locale.ROOT, globalRatio * 100)}%>${"%.4f".format(Locale.ROOT, MAX_MISMATCH_RATIO * 100)}%"
        }
        if (maxBlockRatio > MAX_BLOCK_MISMATCH_RATIO) {
            reasons += "localBlock16x16=${"%.2f".format(Locale.ROOT, maxBlockRatio * 100)}%>${"%.2f".format(Locale.ROOT, MAX_BLOCK_MISMATCH_RATIO * 100)}%"
        }
        if (meanChannelDrift > MAX_MEAN_CHANNEL_DRIFT) {
            reasons += "meanChannelDrift=${"%.4f".format(Locale.ROOT, meanChannelDrift)}>$MAX_MEAN_CHANNEL_DRIFT"
        }
        return DiffSummary(
            mismatchedPixels = mismatched,
            totalPixels = total,
            globalRatio = globalRatio,
            maxBlockRatio = maxBlockRatio,
            meanChannelDrift = meanChannelDrift,
            maxDelta = maxDelta,
            failureReason = if (reasons.isEmpty()) null else reasons.joinToString(", "),
        )
    }

    private fun verifyOrRecordGolden(
        name: String,
        actual: Bitmap,
        failures: MutableList<String>,
        allowTranslucentBackdrop: Boolean = false,
    ) {
        // 1. 录制与校验共用入口强制执行富渲染防退化守卫（杜绝纯白/全透明/仅背景图混入基线）
        val richErr = validateRichRenderedBitmap(name, actual, allowTranslucentBackdrop)
        if (richErr != null) {
            writeDiffArtifact(name, actual, null)
            failures += richErr
            return
        }
        val goldenFile = File(goldensDir, "$name.png")

        if (shouldRecordGolden(name)) {
            goldensDir.mkdirs()
            val tmpFile = File(goldensDir, ".$name.png.tmp")
            val compressed = FileOutputStream(tmpFile).use { fos ->
                actual.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            if (!compressed || !tmpFile.isFile || tmpFile.length() == 0L) {
                tmpFile.delete()
                failures += "$name: PNG 编码录制失败"
                return
            }
            val tmpBytes = tmpFile.readBytes()
            val decoded = BitmapFactory.decodeByteArray(tmpBytes, 0, tmpBytes.size)
            if (decoded == null || decoded.width != actual.width || decoded.height != actual.height) {
                tmpFile.delete()
                failures += "$name: 录制后回读解码失败或尺寸异常"
                return
            }
            replaceGoldenSafely(tmpFile, goldenFile)
            return
        }

        // 2. 严格校验模式：缺失黄金图立即失败，绝不静默覆盖
        if (!goldenFile.isFile) {
            writeDiffArtifact(name, actual, null)
            failures += "$name: 缺少黄金基线图 ${goldenFile.path}（默认严格模式绝不自动录制，请显式执行 -Pclearkit.recordGoldens=true）"
            return
        }

        val expBytes = goldenFile.readBytes()
        val expected = BitmapFactory.decodeByteArray(expBytes, 0, expBytes.size)
        if (expected == null) {
            writeDiffArtifact(name, actual, null)
            failures += "$name: 无法解码黄金基线图 ${goldenFile.path}"
            return
        }

        val expRichErr = validateRichRenderedBitmap("$name(baseline)", expected, allowTranslucentBackdrop)
        if (expRichErr != null) {
            writeDiffArtifact(name, actual, expected)
            failures += "仓库基线图本身已退化 -> $expRichErr"
            return
        }

        if (expected.width != actual.width || expected.height != actual.height) {
            writeDiffArtifact(name, actual, expected)
            failures += "$name: 分辨率不一致 expected=${expected.width}x${expected.height} actual=${actual.width}x${actual.height}"
            return
        }

        val summary = compareBitmapsStrict(expected, actual)
        if (summary.failureReason != null) {
            writeDiffArtifact(name, actual, expected)
            failures += "$name: 像素严格校验失败 (${summary.failureReason}, mismatched=${summary.mismatchedPixels}/${summary.totalPixels}, maxDelta=${summary.maxDelta})，差异图已写入 ${diffReportDir.path}"
        }
    }

    private fun replaceGoldenSafely(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: FileSystemException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun writeDiffArtifact(name: String, actual: Bitmap, expected: Bitmap?) {
        diffReportDir.mkdirs()
        FileOutputStream(File(diffReportDir, "${name}_actual.png")).use { fos ->
            actual.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        if (expected != null && expected.width == actual.width && expected.height == actual.height) {
            val w = actual.width
            val h = actual.height
            val diff = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val expPx = IntArray(w * h)
            val actPx = IntArray(w * h)
            val outPx = IntArray(w * h)
            expected.getPixels(expPx, 0, w, 0, 0, w, h)
            actual.getPixels(actPx, 0, w, 0, 0, w, h)
            for (i in expPx.indices) {
                val e = expPx[i]
                val a = actPx[i]
                val d = maxOf(
                    abs(AndroidColor.red(e) - AndroidColor.red(a)),
                    abs(AndroidColor.green(e) - AndroidColor.green(a)),
                    abs(AndroidColor.blue(e) - AndroidColor.blue(a)),
                    abs(AndroidColor.alpha(e) - AndroidColor.alpha(a)),
                )
                outPx[i] = if (d > CHANNEL_TOLERANCE) {
                    AndroidColor.argb(255, 255, 0, 255)
                } else {
                    AndroidColor.argb(
                        255,
                        AndroidColor.red(e) / 3,
                        AndroidColor.green(e) / 3,
                        AndroidColor.blue(e) / 3,
                    )
                }
            }
            diff.setPixels(outPx, 0, w, 0, 0, w, h)
            FileOutputStream(File(diffReportDir, "${name}_diff.png")).use { fos ->
                diff.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
        }
    }

    private fun assertNoGoldenFailures(failures: List<String>) {
        assertTrue(
            "黄金图像素回归校验失败（共 ${failures.size} 项）：\n" + failures.joinToString("\n") { "  - $it" },
            failures.isEmpty(),
        )
    }

    class GoldenHostActivity : Activity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(FrameLayout(this))
        }
    }

    companion object {
        /** 富渲染非透明像素最低比例（拦截全透明/空画布）；模态弹层窗口含半透明遮罩，单独要求卡片区 ≥ 12%。 */
        private const val MIN_OPAQUE_RATIO = 0.95
        private const val MIN_MODAL_OPAQUE_RATIO = 0.12
        /** 与主背景色判定为前景像素的最小通道差。 */
        private const val FOREGROUND_BG_DELTA = 12
        /** 富渲染前景有效像素最低占比（拦截仅背景单色退化图）。 */
        private const val MIN_FOREGROUND_RATIO = 0.02
        /** 富渲染最低量化色彩种类数。 */
        private const val MIN_DISTINCT_COLOR_BUCKETS = 8
        /** 富渲染最低亮度标准差。 */
        private const val MIN_LUMINANCE_STDDEV = 6.0
        /** 前景空间覆盖最小宽高占比（拦截角落极小噪点伪渲染）。 */
        private const val MIN_FOREGROUND_WIDTH_SPAN = 0.12
        private const val MIN_FOREGROUND_HEIGHT_SPAN = 0.08

        /** 严控单像素通道容差（≤ 2/255），仅容忍极微跨平台抗锯齿舍入。 */
        private const val CHANNEL_TOLERANCE = 2
        /** 严控全局超阈像素占比红线（0.05%）。 */
        private const val MAX_MISMATCH_RATIO = 0.0005
        /** 局部重叠滑窗尺寸（16×16px，步长 8px）与块内最大允许差异比例（8%），拦截单个图标/文字消失。 */
        private const val BLOCK_SIZE = 16
        private const val BLOCK_STRIDE = 8
        private const val MAX_BLOCK_MISMATCH_RATIO = 0.08
        /** 全图四通道平均绝对偏移上限，拦截均匀 +1/+2 整体偏色。 */
        private const val MAX_MEAN_CHANNEL_DRIFT = 0.35
    }
}
