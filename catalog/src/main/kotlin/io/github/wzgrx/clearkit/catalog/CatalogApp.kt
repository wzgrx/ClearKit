package io.github.wzgrx.clearkit.catalog

import android.app.Activity
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.wzgrx.clearkit.ui.components.BannerActionPill
import io.github.wzgrx.clearkit.ui.components.BlockHeading
import io.github.wzgrx.clearkit.ui.components.Card
import io.github.wzgrx.clearkit.ui.components.CardSurface
import io.github.wzgrx.clearkit.ui.components.CategoryRow
import io.github.wzgrx.clearkit.ui.components.CheckboxRow
import io.github.wzgrx.clearkit.ui.components.ChipOption
import io.github.wzgrx.clearkit.ui.components.ClearBeforeAfterCard
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearChipGroup
import io.github.wzgrx.clearkit.ui.components.ClearCodeBlock
import io.github.wzgrx.clearkit.ui.components.ClearColorPicker
import io.github.wzgrx.clearkit.ui.components.ClearCompactField
import io.github.wzgrx.clearkit.ui.components.ClearConfirmSheet
import io.github.wzgrx.clearkit.ui.components.ClearDiffHighlightCard
import io.github.wzgrx.clearkit.ui.components.ClearEditSheet
import io.github.wzgrx.clearkit.ui.components.ClearEvidenceBarCard
import io.github.wzgrx.clearkit.ui.components.ClearHeroBarTile
import io.github.wzgrx.clearkit.ui.components.ClearHeroRankTile
import io.github.wzgrx.clearkit.ui.components.ClearHideTiles
import io.github.wzgrx.clearkit.ui.components.ClearIncidentCard
import io.github.wzgrx.clearkit.ui.components.ClearIncidentKind
import io.github.wzgrx.clearkit.ui.components.ClearLazySheet
import io.github.wzgrx.clearkit.ui.components.ClearLogRow
import io.github.wzgrx.clearkit.ui.components.ClearLogViewer
import io.github.wzgrx.clearkit.ui.components.ClearOrderChipPicker
import io.github.wzgrx.clearkit.ui.components.ClearProblemHeroCard
import io.github.wzgrx.clearkit.ui.components.ClearPullToRefresh
import io.github.wzgrx.clearkit.ui.components.ClearReorderableActionCard
import io.github.wzgrx.clearkit.ui.components.ClearRestartBar
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.ClearSearchablePicker
import io.github.wzgrx.clearkit.ui.components.ClearSecureTextField
import io.github.wzgrx.clearkit.ui.components.ClearSheet
import io.github.wzgrx.clearkit.ui.components.ClearStackTraceCard
import io.github.wzgrx.clearkit.ui.components.ClearStepper
import io.github.wzgrx.clearkit.ui.components.ClearTimelineCard
import io.github.wzgrx.clearkit.ui.components.ConfirmDialog
import io.github.wzgrx.clearkit.ui.components.DiffTextSegment
import io.github.wzgrx.clearkit.ui.components.EmptyStateCard
import io.github.wzgrx.clearkit.ui.components.ErrorStateCard
import io.github.wzgrx.clearkit.ui.components.EvidenceBarItem
import io.github.wzgrx.clearkit.ui.components.ExpandableCard
import io.github.wzgrx.clearkit.ui.components.FilterPills
import io.github.wzgrx.clearkit.ui.components.FloatingActionBar
import io.github.wzgrx.clearkit.ui.components.HeroBentoTile
import io.github.wzgrx.clearkit.ui.components.HeroCarousel
import io.github.wzgrx.clearkit.ui.components.HeroCarouselPage
import io.github.wzgrx.clearkit.ui.components.HeroStatStrip
import io.github.wzgrx.clearkit.ui.components.HideTileOption
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.InputDialog
import io.github.wzgrx.clearkit.ui.components.LocalClearToast
import io.github.wzgrx.clearkit.ui.components.MetricSegment
import io.github.wzgrx.clearkit.ui.components.MetricTile
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.OrderOption
import io.github.wzgrx.clearkit.ui.components.PickerOption
import io.github.wzgrx.clearkit.ui.components.PillButton
import io.github.wzgrx.clearkit.ui.components.PillStyle
import io.github.wzgrx.clearkit.ui.components.ProgressCard
import io.github.wzgrx.clearkit.ui.components.ProgressRow
import io.github.wzgrx.clearkit.ui.components.QuickEntry
import io.github.wzgrx.clearkit.ui.components.QuickGrid
import io.github.wzgrx.clearkit.ui.components.ReorderOp
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.Segmented
import io.github.wzgrx.clearkit.ui.components.SeverityBadge
import io.github.wzgrx.clearkit.ui.components.SeverityLevel
import io.github.wzgrx.clearkit.ui.components.SheetOption
import io.github.wzgrx.clearkit.ui.components.SkeletonRow
import io.github.wzgrx.clearkit.ui.components.SliderRow
import io.github.wzgrx.clearkit.ui.components.SplitButton
import io.github.wzgrx.clearkit.ui.components.SplitMenuAction
import io.github.wzgrx.clearkit.ui.components.StackedMetricBar
import io.github.wzgrx.clearkit.ui.components.StatusDot
import io.github.wzgrx.clearkit.ui.components.StepItem
import io.github.wzgrx.clearkit.ui.components.StepState
import io.github.wzgrx.clearkit.ui.components.SummaryBannerCard
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.TileGrid
import io.github.wzgrx.clearkit.ui.components.TimelineStep
import io.github.wzgrx.clearkit.ui.components.ToggleTile
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.components.applyReorderOp
import io.github.wzgrx.clearkit.ui.components.clearCardItems
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearMotionScheme
import io.github.wzgrx.clearkit.ui.preview.CapsulePreviewShape
import io.github.wzgrx.clearkit.ui.preview.ClearCapsulePreviewBox
import io.github.wzgrx.clearkit.ui.preview.LivePreviewCanvas
import io.github.wzgrx.clearkit.ui.preview.PhonePreviewFrame
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareMode
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareModeBar
import io.github.wzgrx.clearkit.ui.preview.PreviewControlBar
import io.github.wzgrx.clearkit.ui.preview.PreviewEffect
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceGrid
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceItem
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspotChip
import io.github.wzgrx.clearkit.ui.preview.PreviewMediaStage
import io.github.wzgrx.clearkit.ui.preview.PreviewSectionBox
import io.github.wzgrx.clearkit.ui.preview.PreviewStageFrame
import io.github.wzgrx.clearkit.ui.preview.clearPreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.rememberLivePreviewController
import io.github.wzgrx.clearkit.ui.preview.rememberPreviewPulseState
import io.github.wzgrx.clearkit.ui.shell.AdaptiveTwoPane
import io.github.wzgrx.clearkit.ui.shell.ClearShell
import io.github.wzgrx.clearkit.ui.shell.ClearWindowSizeClass
import io.github.wzgrx.clearkit.ui.shell.LazyCardGroup
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.shell.LocalWindowSizeClass
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.shell.UnsavedGuard
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.ClearViewColors
import io.github.wzgrx.clearkit.view.HostAdaptCard
import io.github.wzgrx.clearkit.view.HostAdaptCardMode
import io.github.wzgrx.clearkit.view.HostAdaptCardState
import io.github.wzgrx.clearkit.view.HostAsyncTask
import io.github.wzgrx.clearkit.view.HostAsyncTaskRunner
import io.github.wzgrx.clearkit.view.HostCapsuleConfig
import io.github.wzgrx.clearkit.view.HostCapsuleSize
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostFloatingPanel
import io.github.wzgrx.clearkit.view.HostFloatingPanelConfig
import io.github.wzgrx.clearkit.view.HostIcon
import io.github.wzgrx.clearkit.view.HostNavController
import io.github.wzgrx.clearkit.view.HostNavPage
import io.github.wzgrx.clearkit.view.HostNavPanel
import io.github.wzgrx.clearkit.view.HostPickerOption
import io.github.wzgrx.clearkit.view.HostPreviewBlock
import io.github.wzgrx.clearkit.view.HostPreviewEffect
import io.github.wzgrx.clearkit.view.HostPreviewPage
import io.github.wzgrx.clearkit.view.HostPreviewStyle
import io.github.wzgrx.clearkit.view.HostPreviewView
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.HostToolColumnMode
import io.github.wzgrx.clearkit.view.HostToolItem
import io.github.wzgrx.clearkit.view.HostToolPanel
import io.github.wzgrx.clearkit.view.HostToolPanelConfig
import io.github.wzgrx.clearkit.view.HostTouchBox
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.ProgressToken
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.ViewHue
import io.github.wzgrx.clearkit.view.clearViewColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val APP_VERSION = BuildConfig.VERSION_NAME
private const val APP_VERSION_TAG = "v$APP_VERSION"

enum class CatalogAccentPreset(val label: String, val compose: ClearAccent, val view: ViewAccent) {
    TEAL("青绿 Teal", ClearAccent.Teal, ViewAccent.Teal),
    ROSE("玫红 Rose", ClearAccent.Rose, ViewAccent.Rose),
    COPPER("暖铜 Copper", ClearAccent.Copper, ViewAccent.Copper),
    EMERALD("翠绿 Seed", ClearAccent.from(androidx.compose.ui.graphics.Color(0xFF1F8A5B)), ViewAccent.from(0xFF1F8A5B.toInt())),
}

@Composable
fun CatalogApp(
    activity: Activity? = null,
    initialDark: Boolean = false,
    initialAccent: CatalogAccentPreset = CatalogAccentPreset.TEAL,
    initialAdaptive: Boolean = true,
    onBindCapsule: (HostFloatingCapsule?) -> Unit = {},
    initialHighContrast: Boolean = false,
) {
    var dark by rememberSaveable(initialDark) { mutableStateOf(initialDark) }
    var highContrast by rememberSaveable(initialHighContrast) { mutableStateOf(initialHighContrast) }
    var preset by rememberSaveable(initialAccent) { mutableStateOf(initialAccent) }
    var compact by rememberSaveable { mutableStateOf(true) }
    var reduceMotion by rememberSaveable { mutableStateOf(false) }
    var expressiveMotion by rememberSaveable { mutableStateOf(false) }
    var glass by rememberSaveable { mutableStateOf(true) }
    var haptics by rememberSaveable { mutableStateOf(true) }
    var adaptive by rememberSaveable(initialAdaptive) { mutableStateOf(initialAdaptive) }

    val tabs = remember {
        listOf(
            ShellTab("home", "总览", ClearIcons.Home),
            ShellTab("components", "组件", ClearIcons.Grid),
            ShellTab("preview", "预览", ClearIcons.Eye),
            ShellTab("host", "宿主", ClearIcons.FloatingBall),
        )
    }

    ClearTheme(
        colors = clearColors(preset.compose, dark = dark, highContrast = highContrast),
        compact = compact,
        reduceMotion = reduceMotion,
        glass = glass,
        haptics = haptics,
        motion = if (expressiveMotion) ClearMotionScheme.Expressive else ClearMotionScheme.Standard,
    ) {
        ClearShell(
            tabs = tabs,
            tabOf = { key -> tabs.indexOfFirst { it.key == key }.takeIf { it >= 0 } },
            adaptive = adaptive,
            tab = { t ->
                when (t.key) {
                    "home" -> HomeCatalogTab(
                        dark = dark,
                        onDarkChange = { dark = it },
                        highContrast = highContrast,
                        onHighContrastChange = { highContrast = it },
                        preset = preset,
                        onPresetChange = { preset = it },
                        compact = compact,
                        onCompactChange = { compact = it },
                        reduceMotion = reduceMotion,
                        onReduceMotionChange = { reduceMotion = it },
                        expressiveMotion = expressiveMotion,
                        onExpressiveMotionChange = { expressiveMotion = it },
                        glass = glass,
                        onGlassChange = { glass = it },
                        haptics = haptics,
                        onHapticsChange = { haptics = it },
                        adaptive = adaptive,
                        onAdaptiveChange = { adaptive = it },
                    )
                    "components" -> ComponentsCatalogTab()
                    "preview" -> PreviewCatalogTab()
                    else -> HostViewCatalogTab(
                        activity = activity,
                        preset = preset,
                        dark = dark,
                        highContrast = highContrast,
                        onBindCapsule = onBindCapsule,
                    )
                }
            },
            page = { route ->
                when (route) {
                    "detail/editor" -> UnsavedDetailPage()
                    "detail/icons" -> IconsWallPage()
                    else -> PageFrame(title = "示例子页", subtitle = route) {
                        SectionLabel("HyperOS 物理转场子页")
                        ValueRow("当前路由", value = route, divider = false)
                    }
                }
            },
        )
    }
}

@Composable
private fun HomeCatalogTab(
    dark: Boolean,
    onDarkChange: (Boolean) -> Unit,
    highContrast: Boolean,
    onHighContrastChange: (Boolean) -> Unit,
    preset: CatalogAccentPreset,
    onPresetChange: (CatalogAccentPreset) -> Unit,
    compact: Boolean,
    onCompactChange: (Boolean) -> Unit,
    reduceMotion: Boolean,
    onReduceMotionChange: (Boolean) -> Unit,
    expressiveMotion: Boolean,
    onExpressiveMotionChange: (Boolean) -> Unit,
    glass: Boolean,
    onGlassChange: (Boolean) -> Unit,
    haptics: Boolean,
    onHapticsChange: (Boolean) -> Unit,
    adaptive: Boolean,
    onAdaptiveChange: (Boolean) -> Unit,
) {
    val nav = LocalNavigator.current
    val toast = LocalClearToast.current
    val sizeClass = LocalWindowSizeClass.current
    var quickA by remember { mutableStateOf(true) }
    var quickB by remember { mutableStateOf(false) }

    LazyPageFrame(
        title = "ClearKit 陈列馆",
        subtitle = "$APP_VERSION_TAG · G² 连续圆角 · 120Hz 虚拟化 · ${sizeClass.name}",
        back = false,
        actions = {
            IconButton(
                icon = if (dark) ClearIcons.Sun else ClearIcons.Moon,
                label = "切换深浅模式",
                onClick = { onDarkChange(!dark) },
                filled = true,
            )
        },
    ) {
        item(key = "hero") {
            HeroCarousel(
                liveOk = true,
                autoRotateMillis = 0L,
                pages = listOf(
                    HeroCarouselPage(
                        title = "ClearKit $APP_VERSION 概览",
                        badge = APP_VERSION_TAG,
                        action = "图标墙",
                        onAction = { nav.open("detail/icons") },
                    ) { jumpTo ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HeroBentoTile("渲染目标", "120", "Hz", "双轨弹簧物理", Modifier.weight(1f).fillMaxHeight()) { jumpTo(1) }
                            HeroBentoTile("双端引擎", "2", "套", "Compose + View", Modifier.weight(1f).fillMaxHeight()) {
                                toast?.show("App 端与宿主端 1:1 像素对齐", tone = Tone.OK)
                            }
                        }
                    },
                    HeroCarouselPage(
                        title = "自适应布局状态",
                        badge = sizeClass.name,
                        action = "子页测试",
                        onAction = { nav.open("detail/editor") },
                    ) { _ ->
                        HeroStatStrip(
                            title = "窗口断点分级",
                            stat = sizeClass.name,
                            detail = "自动切换悬浮玻璃底栏或侧边导航轨",
                            modifier = Modifier.weight(1f),
                        )
                    },
                    HeroCarouselPage(
                        title = "拦截排行与模块占比",
                        badge = "TOP",
                        action = "详情",
                        onAction = { toast?.show("ClearHeroRankTile / ClearHeroBarTile", tone = Tone.INFO) },
                    ) { _ ->
                        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ClearHeroRankTile(
                                title = "开屏与信息流广告",
                                valueText = "128 次",
                                progress = 0.82f,
                                rankBadge = "1",
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ClearHeroBarTile("Compose", "64%", 0.64f, modifier = Modifier.weight(1f))
                                ClearHeroBarTile("HostView", "36%", 0.36f, modifier = Modifier.weight(1f))
                            }
                        }
                    },
                ),
            )
        }
        item(key = "accent") {
            Segmented(
                items = CatalogAccentPreset.entries.map { it.label.substringBefore(' ') },
                selected = preset.ordinal,
                modifier = Modifier.padding(bottom = 10.dp),
            ) { idx -> onPresetChange(CatalogAccentPreset.entries[idx]) }
            ClearCardGroup(
                title = "实时主题调参（ClearCardGroup 声明式分组）",
                footer = "零 SideEffect · 自动管理相邻单分割线与 G² 20dp 外框",
            ) {
                item { SwitchRow("深色主题", "WCAG AA ≥ 4.5:1 自动对比度", checked = dark, onChange = onDarkChange) }
                item { SwitchRow("高对比度无障碍模式", "强化文字对比与控件边界清晰度", checked = highContrast, onChange = onHighContrastChange) }
                item { SwitchRow("高密度布局", "默认 52dp 行高，关闭为 60dp 宽松模式", checked = compact, onChange = onCompactChange) }
                item { SwitchRow("灵动表现物理轨（Expressive）", "ClearMotionScheme.Expressive 空间弹性过冲", checked = expressiveMotion, onChange = onExpressiveMotionChange) }
                item { SwitchRow("液态玻璃材质", "Android 12+ 实时背景模糊与透镜折射", checked = glass, onChange = onGlassChange) }
                item { SwitchRow("线性马达触觉", "开关、分段、滑块与底栏拖格分级触感", checked = haptics, onChange = onHapticsChange) }
                item { SwitchRow("大屏自适应壳层", "平板/折叠屏切换左侧玻璃导航轨", checked = adaptive, onChange = onAdaptiveChange) }
                item { SwitchRow("减少动效", "关闭弹簧、回弹与微光动画", checked = reduceMotion, onChange = onReduceMotionChange) }
            }
        }
        item(key = "tiles") {
            BlockHeading("常用快捷块", action = "弹出 Toast") {
                toast?.show("已触发队列化悬浮提示", detail = "按住可暂停消失", tone = Tone.OK, actionLabel = "撤销") {}
            }
            TileGrid(
                items = listOf("示例开关 A" to quickA, "示例开关 B" to quickB),
            ) { (name, checked), mod ->
                ToggleTile(
                    icon = if (name.endsWith("A")) ClearIcons.Shield else ClearIcons.Sparkle,
                    hue = if (name.endsWith("A")) ClearHue.TEAL else ClearHue.ORANGE,
                    title = name,
                    subtitle = if (checked) "已启用" else "未启用",
                    checked = checked,
                    modifier = mod,
                ) {
                    if (name.endsWith("A")) quickA = !quickA else quickB = !quickB
                }
            }
        }
        item(key = "quick") {
            QuickGrid(
                entries = listOf(
                    QuickEntry("icons", "图标墙", ClearIcons.Palette),
                    QuickEntry("editor", "守卫子页", ClearIcons.Edit),
                    QuickEntry("toast", "撤销条", ClearIcons.Undo),
                    QuickEntry("page", "普通子页", ClearIcons.Layers),
                ),
            ) { entry ->
                when (entry.key) {
                    "icons" -> nav.open("detail/icons")
                    "editor" -> nav.open("detail/editor")
                    "toast" -> toast?.show("已应用批量修改", actionLabel = "撤销", tone = Tone.INFO) {}
                    else -> nav.open("detail/sample")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComponentsCatalogTab() {
    val toast = LocalClearToast.current
    val scope = rememberCoroutineScope()
    var sliderVal by remember { mutableFloatStateOf(72f) }
    var floatRangeVal by remember { mutableFloatStateOf(0.55f) }
    var checkA by remember { mutableStateOf(true) }
    var checkB by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(true) }
    var filterIdx by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedChips by remember { mutableStateOf(setOf("regex", "ad")) }
    var hiddenTiles by remember { mutableStateOf(setOf("ad_banner", "hot_search")) }
    var customColorHex by remember { mutableStateOf("#0B6E69") }
    var selectedOrder by remember { mutableStateOf(listOf("feed", "splash")) }
    var actionOrder by remember { mutableStateOf(listOf("purify", "clean_url", "copy_diag")) }
    var hiddenActions by remember { mutableStateOf(emptySet<String>()) }
    val secretState = rememberTextFieldState("ck_live_demo_token_250")
    var restartCount by remember { mutableIntStateOf(3) }
    var restartWaiting by remember { mutableStateOf(false) }
    var restartCollapsed by remember { mutableStateOf(false) }
    var selectedVendor by remember { mutableStateOf<String?>("gemini") }
    var showConfirm by remember { mutableStateOf(false) }
    var showConfirmSheet by remember { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }
    var savedEditValue by rememberSaveable { mutableStateOf(APP_VERSION_TAG) }
    var editDraft by rememberSaveable { mutableStateOf(APP_VERSION_TAG) }
    var showPicker by remember { mutableStateOf(false) }
    var showLazySheet by remember { mutableStateOf(false) }
    var lazyQuery by remember { mutableStateOf("") }
    var showInput by remember { mutableStateOf(false) }
    var showSheet by remember { mutableStateOf(false) }
    var sheetPick by remember { mutableIntStateOf(0) }
    var showActionBar by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }

    val sampleLogs = remember {
        listOf(
            "12:04:18.012 I/DexAdapt: 并行扫描 6 个 Split APK",
            "12:04:18.089 I/DexAdapt: 命中 491/491 核心符号（0 歧义）",
            "12:04:18.145 W/HostGuard: 检测到宿主 AutoSize 密度偏移，已自动隔离",
            "12:04:18.210 I/TouchGate: 悬浮胶囊宽限盒 800ms 注册完成",
            "12:04:18.248 I/ClearKit: 宿主初始化完成，elapsed=236ms",
        )
    }

    Box(Modifier.fillMaxSize()) {
        ClearPullToRefresh(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    delay(650L)
                    refreshing = false
                    toast?.show("下拉刷新完成", tone = Tone.OK)
                }
            },
        ) {
            LazyPageFrame(
                title = "组件库",
                subtitle = "$APP_VERSION_TAG 全套声明式容器、诊断日志与表单控件",
                back = false,
            ) {
                item(key = "banner") {
                    SummaryBannerCard(
                        eyebrow = "ClearKit $APP_VERSION_TAG",
                        title = "双端零破坏升级",
                        metric = "100%",
                        metricUnit = "WCAG AA",
                        subtitle = "涵盖双轨动效、密文输入框、隐藏芯片组、待重启条、虚拟化长列表与事故诊断卡",
                        badge = "已就绪",
                    ) {
                        BannerActionPill("可搜选择器", onClick = { showPicker = true }, icon = ClearIcons.Search, emphasized = true)
                        BannerActionPill("虚拟化抽屉", onClick = { showLazySheet = true }, icon = ClearIcons.ListLines)
                    }
                }
                item(key = "search_and_chips") {
                    CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                        ClearSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "实时检索组件或规则关键词…",
                        )
                        Spacer(Modifier.height(10.dp))
                        ClearChipGroup(
                            options = listOf(
                                ChipOption("regex", "正则匹配"),
                                ChipOption("ad", "拦截广告 SDK"),
                                ChipOption("g2", "G² 平滑圆角"),
                                ChipOption("120hz", "120Hz 缓冲"),
                                ChipOption("diag", "诊断日志流"),
                                ChipOption("host", "纯 View 对齐"),
                            ),
                            selectedValues = selectedChips,
                            maxVisibleItems = 4,
                            onToggle = { id ->
                                selectedChips = if (id in selectedChips) selectedChips - id else selectedChips + id
                            },
                        )
                    }
                }
                item(key = "v25_inputs_and_hide") {
                    ClearCardGroup(title = "$APP_VERSION_TAG 新增表单与点选隐藏套件") {
                        item {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                ClearSecureTextField(
                                    state = secretState,
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("API 密钥（ClearSecureTextField）") },
                                    placeholder = { Text("输入密文凭证…") },
                                    supportingText = { Text("内置 44dp 眼形明密文切换与防截屏兼容") },
                                )
                            }
                        }
                        item {
                            ClearHideTiles(
                                title = "首页元素点选隐藏（ClearHideTiles）",
                                summary = "删除线 + ✕ 表示隐藏，支持锁定不可改项",
                                options = listOf(
                                    HideTileOption("ad_banner", "开屏横幅"),
                                    HideTileOption("hot_search", "热搜推荐"),
                                    HideTileOption("live_badge", "直播红点"),
                                    HideTileOption("home_tab", "首页（锁定）", locked = true),
                                ),
                                hiddenIds = hiddenTiles,
                                onToggle = { id ->
                                    hiddenTiles = if (id in hiddenTiles) hiddenTiles - id else hiddenTiles + id
                                },
                                onRestoreAll = { hiddenTiles = emptySet() },
                            )
                        }
                        item {
                            ClearOrderChipPicker(
                                title = "标签顺序编号排序（ClearOrderChipPicker）",
                                options = listOf(
                                    OrderOption("feed", "推荐流"),
                                    OrderOption("splash", "开屏页"),
                                    OrderOption("detail", "详情页"),
                                    OrderOption("search", "搜索页", hidden = true),
                                ),
                                selectedOrder = selectedOrder,
                                onOrderChange = { selectedOrder = it },
                            )
                        }
                    }
                }
                item(key = "v25_color_picker_and_hero") {
                    ClearProblemHeroCard(
                        tone = Tone.WARN,
                        label = "异常态大卡 · ClearProblemHeroCard",
                        title = "示例：宿主新版本尚未完成本机适配",
                        body = "采用 G² 28dp 连续圆角与语义柔底色，统一承载模块未激活、宿主升级或配置冲突提示。",
                        action = "立即验证",
                        onAction = { toast?.show("已触发问题卡主操作", tone = Tone.OK) },
                        secondaryAction = "查看说明",
                        onSecondaryAction = { toast?.show("次级说明动作", tone = Tone.INFO) },
                    )
                    CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                        Text("强调色选择器（ClearColorPicker）", style = Clear.type.itemStrong, color = Clear.colors.text)
                        Spacer(Modifier.height(8.dp))
                        ClearColorPicker(
                            valueHex = customColorHex,
                            onValueChange = { customColorHex = it },
                            allowAlpha = false,
                        )
                    }
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val actionTitles = mapOf(
                            "purify" to ("信息流净化" to "过滤推广卡片与横幅"),
                            "clean_url" to ("链接参数净化" to "剥离追踪参数与短链重定向"),
                            "copy_diag" to ("导出诊断快照" to "一键复制脱敏状态报告"),
                        )
                        actionOrder.forEachIndexed { idx, id ->
                            val (label, desc) = actionTitles[id] ?: (id to null)
                            ClearReorderableActionCard(
                                title = label,
                                summary = desc,
                                index = idx,
                                total = actionOrder.size,
                                hidden = id in hiddenActions,
                                showHideToggle = true,
                                onToggleHidden = {
                                    hiddenActions = if (id in hiddenActions) hiddenActions - id else hiddenActions + id
                                },
                                onPinTop = { actionOrder = applyReorderOp(actionOrder, id, ReorderOp.PIN_TOP) },
                                onMoveUp = { actionOrder = applyReorderOp(actionOrder, id, ReorderOp.MOVE_UP) },
                                onMoveDown = { actionOrder = applyReorderOp(actionOrder, id, ReorderOp.MOVE_DOWN) },
                            )
                        }
                    }
                }
                item(key = "v25_restart_bar") {
                    ClearRestartBar(
                        count = restartCount,
                        waiting = restartWaiting,
                        collapsed = restartCollapsed,
                        hostName = "示例宿主",
                        onCollapsedChange = { restartCollapsed = it },
                        onRestart = {
                            scope.launch {
                                restartWaiting = true
                                delay(600L)
                                restartWaiting = false
                                restartCount = 0
                                toast?.show("已向宿主派发重启指令", tone = Tone.OK)
                            }
                        },
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                item(key = "metrics") {
                    CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("已验证符号", "491", sub = "0 歧义", selected = true, modifier = Modifier.weight(1f))
                            MetricTile("Lint 告警", "0", sub = "Release 全绿", modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        StackedMetricBar(
                            segments = listOf(
                                MetricSegment(0.58f, Clear.colors.accent, "Compose"),
                                MetricSegment(0.28f, Clear.colors.ok, "HostView"),
                                MetricSegment(0.14f, Clear.colors.warn, "Preview"),
                            ),
                        )
                    }
                }
                item(key = "filters") {
                    FilterPills(
                        items = listOf("全部", "交互控件", "诊断日志", "边界状态"),
                        selected = filterIdx,
                        counts = listOf("24", "8", "8", "8"),
                    ) { filterIdx = it }
                    Spacer(Modifier.height(6.dp))
                }
                item(key = "slider_and_checks") {
                    ClearCardGroup(title = "滑块（含 0..1 浮点步进与实时格式化）与多选行") {
                        item {
                            SliderRow(
                                title = "悬浮球不透明度",
                                summary = "支持步进微调钮、快捷预设与缓冲提交",
                                value = sliderVal,
                                onValueChange = { sliderVal = it },
                                valueFormatter = { "${it.roundToInt()}%" },
                                valueRange = 20f..100f,
                                steps = 7,
                                stepButtons = true,
                                presets = listOf(40f, 70f, 95f),
                                presetLabel = { "${it.roundToInt()}%" },
                                changed = sliderVal.roundToInt() != 80,
                            )
                        }
                        item {
                            SliderRow(
                                title = "浮点阈值（0f..1f 步进回归）",
                                value = floatRangeVal,
                                onValueChange = { floatRangeVal = it },
                                valueFormatter = { "%.2f".format(Locale.ROOT, it) },
                                valueRange = 0f..1f,
                                stepSize = 0.05f,
                                stepButtons = true,
                            )
                        }
                        item { ProgressRow("离线符号索引构建", progress = 0.78f, subtitle = "并行解析 18 个 DEX", tone = Tone.OK) }
                        item { CheckboxRow("自动折叠边缘把手", checked = checkA, onCheckedChange = { checkA = it }, summary = "闲置 3.6 秒后缩为 6dp 边缘条") }
                        item {
                            CheckboxRow("启用批量悬浮工具栏", checked = checkB, onCheckedChange = {
                                checkB = it
                                showActionBar = it
                            }, summary = "勾选后在页底浮出液态玻璃批处理条")
                        }
                    }
                }
                item(key = "diagnostics") {
                    CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusDot(tone = Tone.OK, pulsing = true)
                            SeverityBadge(SeverityLevel.OK)
                            SeverityBadge(SeverityLevel.INFO)
                            SeverityBadge(SeverityLevel.WARN)
                            SeverityBadge(SeverityLevel.ERROR)
                            SeverityBadge(SeverityLevel.CRITICAL)
                        }
                        Spacer(Modifier.height(10.dp))
                        ClearCodeBlock(
                            code = "val colors = clearColors(ClearAccent.Teal, dark = false)\nClearCardGroup(title = \"诊断\") { item { SwitchRow(...) } }",
                            title = "ClearKit $APP_VERSION_TAG",
                            language = "Kotlin",
                            showLineNumbers = true,
                            highlightQuery = searchQuery.takeIf { it.isNotBlank() },
                        )
                        Spacer(Modifier.height(8.dp))
                        ClearLogViewer(
                            lines = sampleLogs,
                            title = "虚拟化运行日志（ClearLogViewer）",
                            highlightQuery = searchQuery.ifBlank { "DexAdapt" },
                            maxHeight = 160.dp,
                        )
                        Spacer(Modifier.height(8.dp))
                        ClearLogRow(
                            message = "DexIndex 并行扫描完成，命中 491/491 个核心符号",
                            level = SeverityLevel.OK,
                            timestamp = "12:04:18",
                            tag = "DexAdapt",
                            detail = "elapsed=248ms, splits=6, collisions=0",
                        )
                    }
                    ClearIncidentCard(
                        title = "示例主线程慢回调归因",
                        summary = "ClearIncidentCard 聚合归因模块、阻塞耗时、面包屑与可折叠完整堆栈。",
                        kind = ClearIncidentKind.ANR,
                        attributedModule = "FeedAdPurifier",
                        timestamp = "12:04:19",
                        blockingDuration = "420ms",
                        activeHooks = listOf("FeedAdapter.onBind", "AdBannerView.attach"),
                        breadcrumbs = listOf(
                            "12:04:18.500 进入主 Feed 列表",
                            "12:04:18.620 命中 3 条广告卡片特征",
                            "12:04:19.040 触发同步正则回溯超时告警",
                        ),
                        stackTrace = "java.util.concurrent.TimeoutException: FeedAdPurifier regex guard\n\tat io.github.wzgrx.clearkit.Demo.match(Demo.kt:88)",
                    ) {
                        PillButton("恢复计数", onClick = { restartCount = 3 }, style = PillStyle.Tonal, height = 36.dp)
                    }
                    ClearStackTraceCard(
                        summary = "IllegalStateException: Sample recoverable diagnostic trace",
                        stackTrace = "java.lang.IllegalStateException: Sample diagnostic\n\tat io.github.wzgrx.clearkit.Demo.run(Demo.kt:42)",
                    )
                }
                item(key = "stepper_and_states") {
                    CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                        ClearStepper(
                            steps = listOf(
                                StepItem("扫描宿主分包", "已识别 6 个 Split APK", StepState.DONE),
                                StepItem("验证符号特征", "正在比对 491 条规则", StepState.ACTIVE),
                                StepItem("写入离线缓存", "等待完成后原子提交", StepState.PENDING),
                            ),
                        )
                    }
                    EmptyStateCard(title = "暂无自定义过滤词", detail = "可在搜索栏输入或点击下方按钮快速新增", action = "新增词条", onAction = { showInput = true })
                    ErrorStateCard(reason = "示例网络超时（演示错误态标准卡）", detail = "SocketTimeoutException: connect timed out after 5000ms", onRetry = { toast?.show("已触发手动重试", tone = Tone.INFO) })
                }
                item(key = "accordion") {
                    ExpandableCard(
                        title = "可折叠高级规则组",
                        subtitle = "G² 圆角卡片 + 平滑展开与箭头旋转",
                        badge = APP_VERSION_TAG,
                        icon = ClearIcons.Tune,
                        hue = ClearHue.BLUE,
                        expanded = expanded,
                        onExpandedChange = { expanded = it },
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SplitButton(
                                text = "导出配置",
                                icon = ClearIcons.Export,
                                onPrimaryClick = { toast?.show("已导出默认配置", tone = Tone.OK) },
                                menuItems = listOf(
                                    SplitMenuAction("导出 JSON", ClearIcons.Code) { toast?.show("已导出 JSON") },
                                    SplitMenuAction("清空缓存", ClearIcons.Trash, danger = true) { showConfirmSheet = true },
                                ),
                            )
                            PillButton("输入弹窗", onClick = { showInput = true }, style = PillStyle.Tonal)
                        }
                    }
                }
                item(key = "dialogs_sheets") {
                    ClearCardGroup(title = "统一弹窗、虚拟化长列表与可搜选择器") {
                        item { NavRow("打开虚拟化抽屉（ClearLazySheet）", value = "30 项", icon = ClearIcons.ListLines, onClick = { showLazySheet = true }) }
                        item { NavRow("打开可搜选择器（ClearSearchablePicker）", value = selectedVendor ?: "未选", icon = ClearIcons.Search, onClick = { showPicker = true }) }
                        item { NavRow("打开表单编辑抽屉（ClearEditSheet）", value = editDraft, icon = ClearIcons.Edit, onClick = { showEditSheet = true }) }
                        item { NavRow("打开底部确认抽屉（ClearConfirmSheet）", value = "柔和危险态", icon = ClearIcons.Alert, onClick = { showConfirmSheet = true }) }
                        item { NavRow("打开确认弹窗（ConfirmDialog）", value = "居中弹窗", icon = ClearIcons.Shield, onClick = { showConfirm = true }) }
                        item { NavRow("打开底部抽屉（ClearSheet）", value = "选项 ${sheetPick + 1}", icon = ClearIcons.Menu, onClick = { showSheet = true }) }
                    }
                }
                item(key = "progress_skeleton") {
                    ProgressCard(
                        icon = ClearIcons.Download,
                        title = "正在同步规则集",
                        trailing = "76%",
                        line = "已完成 19 / 25 个目标校验",
                        progress = 0.76f,
                        action = "提示结果",
                        onAction = { toast?.show("规则同步校验完成", tone = Tone.OK) },
                    )
                    ClearCardGroup(title = "骨架屏占位（SkeletonRow）") {
                        item { SkeletonRow() }
                        item { SkeletonRow() }
                    }
                    Notice("支持下拉刷新、队列化 Toast、分裂按钮、虚拟化抽屉与大屏自适应布局。", tone = Tone.INFO)
                }
            }
        }
        FloatingActionBar(
            visible = showActionBar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 112.dp),
        ) {
            PillButton("全选", onClick = { toast?.show("已全选") }, style = PillStyle.Tonal, height = 36.dp)
            PillButton("完成", onClick = {
                checkB = false
                showActionBar = false
            }, style = PillStyle.Primary, height = 36.dp)
        }
    }

    if (showConfirm) {
        ConfirmDialog(
            title = "清空本地规则缓存？",
            message = "清空后下次进入将重新生成符号与缓存索引。",
            confirmText = "立即清空",
            danger = true,
            onDismiss = { showConfirm = false },
            onConfirm = {
                showConfirm = false
                toast?.show("已清空缓存", tone = Tone.WARN)
            },
        )
    }
    if (showConfirmSheet) {
        ClearConfirmSheet(
            title = "重置当前演示配置？",
            message = "底部确认抽屉采用 G² 28dp 圆角与单手拇指热区。",
            onDismiss = { showConfirmSheet = false },
            confirmText = "确认重置",
            onConfirm = {
                showConfirmSheet = false
                toast?.show("已重置配置", tone = Tone.OK)
            },
            confirmStyle = PillStyle.Danger,
            icon = ClearIcons.Alert,
            iconTone = Tone.DANGER,
        )
    }
    if (showEditSheet) {
        ClearEditSheet(
            title = "编辑参数草稿",
            subtitle = "内置未保存离开二次确认",
            onDismiss = { showEditSheet = false },
            onConfirm = {
                savedEditValue = editDraft
                showEditSheet = false
                toast?.show("已保存：$editDraft", tone = Tone.OK)
            },
            resetText = "恢复默认",
            onReset = { editDraft = APP_VERSION_TAG },
            dirty = editDraft != savedEditValue,
            onDiscard = { editDraft = savedEditValue },
        ) {
            ClearCompactField(
                value = editDraft,
                onValueChange = { editDraft = it },
                label = "目标版本标识",
                placeholder = "例如 $APP_VERSION_TAG",
            )
        }
    }
    if (showPicker) {
        ClearSearchablePicker(
            title = "选择推理模型厂商",
            options = listOf(
                PickerOption("gemini", "Google Gemini", detail = "支持多模态与长上下文", badge = "推荐", keywords = "google ai"),
                PickerOption("openai", "OpenAI", detail = "通用对话与结构化输出", keywords = "gpt"),
                PickerOption("local", "本地 Ollama / llama.cpp", detail = "完全离线运行", badge = "隐私", keywords = "offline qwen"),
            ),
            selectedValue = selectedVendor,
            onSelect = {
                selectedVendor = it
                toast?.show("已选择：$it", tone = Tone.OK)
            },
            onDismiss = { showPicker = false },
        )
    }
    if (showLazySheet) {
        val allRules = remember { (1..30).map { idx -> "规则项 #$idx · 信息流净化策略" } }
        val filtered = remember(lazyQuery) {
            if (lazyQuery.isBlank()) allRules else allRules.filter { it.contains(lazyQuery, ignoreCase = true) }
        }
        ClearLazySheet(
            title = "120Hz 虚拟化抽屉（ClearLazySheet）",
            subtitle = "吸顶搜索栏 + LazyColumn 虚拟化列表",
            onDismiss = { showLazySheet = false },
            topSticky = {
                ClearSearchField(
                    value = lazyQuery,
                    onValueChange = { lazyQuery = it },
                    placeholder = "筛选 30 条示例规则…",
                )
            },
            footer = {
                PillButton("完成", onClick = { showLazySheet = false }, modifier = Modifier.fillMaxWidth())
            },
        ) {
            clearCardItems(filtered, key = { it }) { item ->
                ValueRow(title = item, value = "已启用", divider = false)
            }
        }
    }
    if (showInput) {
        InputDialog(
            title = "新增关键词过滤",
            placeholder = "输入要屏蔽的词条或正则",
            subtitle = "内置实时校验，空文本不可提交",
            validate = { if (it.isBlank()) "关键词不能为空" else null },
            onDismiss = { showInput = false },
            onConfirm = { v ->
                showInput = false
                toast?.show("已添加：$v", tone = Tone.OK)
            },
        )
    }
    if (showSheet) {
        ClearSheet(title = "选择刷新策略", subtitle = "ClearSheet 统一 28dp 连续圆角", onDismiss = { showSheet = false }) {
            val opts = listOf("仅 Wi-Fi 自动更新", "移动网络与 Wi-Fi", "手动检查")
            opts.forEachIndexed { idx, label ->
                SheetOption(label = label, selected = sheetPick == idx, multi = false, divider = idx < opts.lastIndex) {
                    sheetPick = idx
                    showSheet = false
                }
            }
        }
    }
}

@Composable
private fun PreviewCatalogTab() {
    val controller = rememberLivePreviewController()
    var compareMode by rememberSaveable { mutableStateOf(PreviewCompareMode.DRAFT) }
    var hideSplash by remember { mutableStateOf(true) }
    var hideBanner by remember { mutableStateOf(true) }
    var hideRecommendGroup by remember { mutableStateOf(false) }
    var addDownload by remember { mutableStateOf(true) }
    val modified = listOf(hideSplash, hideBanner, hideRecommendGroup, addDownload).count { it }

    val previewBlock: @Composable () -> Unit = {
        LivePreviewCanvas(
            title = "示例宿主首页",
            note = "点图块即切换 · 可切原貌对比",
            modifiedCount = modified,
            controller = controller,
            inCardFlow = false,
        ) {
            PreviewMediaStage(title = "顶部焦点横幅", key = "stage") {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    PreviewHotspotChip(
                        PreviewHotspot("splash", "开屏横幅广告", active = hideSplash, effect = PreviewEffect.HIDE, overlay = true),
                        onTap = { hideSplash = !hideSplash },
                    )
                    PreviewHotspotChip(
                        PreviewHotspot("dl", "无水印保存", active = addDownload, effect = PreviewEffect.ADD, overlay = true),
                        onTap = { addDownload = !addDownload },
                    )
                }
            }
            PreviewSectionBox(
                title = "推荐信息流区块",
                key = "rec_group",
                hidden = hideRecommendGroup,
                onToggleHide = { hideRecommendGroup = !hideRecommendGroup },
            ) {
                PreviewHotspotChip(PreviewHotspot("ctx", "正文卡片", effect = PreviewEffect.CONTEXT))
                PreviewHotspotChip(
                    PreviewHotspot("banner", "推广横条", active = hideBanner, effect = PreviewEffect.HIDE),
                    onTap = { hideBanner = !hideBanner },
                )
                PreviewHotspotChip(
                    PreviewHotspot("mark", "防跳转", active = true, effect = PreviewEffect.MARK, mark = "已拦截摇一摇"),
                    onTap = { controller.pulse("mark") },
                )
            }
        }
    }

    val controlsBlock: @Composable () -> Unit = {
        LazyCardGroup {
            SectionLabel("联动配置（改开关即闪烁对应图块）")
            SwitchRow("去除开屏横幅广告", checked = hideSplash, onChange = {
                hideSplash = it
                controller.pulse("splash")
            })
            SwitchRow("隐藏信息流推广横条", checked = hideBanner, onChange = {
                hideBanner = it
                controller.pulse("banner")
            })
            SwitchRow("整块隐藏推荐区块", checked = hideRecommendGroup, onChange = {
                hideRecommendGroup = it
                controller.pulse("rec_group")
            })
            SwitchRow("新增无水印保存入口", checked = addDownload, divider = false, onChange = {
                addDownload = it
                controller.pulse("dl")
            })
        }
    }

    val pulseAlpha = rememberPreviewPulseState(controller)
    LazyPageFrame(
        title = "实物预览引擎",
        subtitle = "SchematicKit + LivePreviewCanvas v2 三态对比与拟真机框",
        back = false,
    ) {
        item(key = "schematic_bar") {
            PreviewControlBar(
                enabledCount = modified,
                totalCount = 4,
                showBefore = controller.showBeforePurify,
                onShowBeforeChange = { controller.setComparison(it) },
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        item(key = "adaptive_preview") {
            val isWide = LocalWindowSizeClass.current == ClearWindowSizeClass.EXPANDED
            AdaptiveTwoPane(
                primary = {
                    Column(Modifier.fillMaxWidth()) {
                        previewBlock()
                        Spacer(Modifier.height(12.dp))
                        CardSurface(applyGutter = true) {
                            Text("三态对比 + PhonePreviewFrame 拟真机框", style = Clear.type.itemStrong, color = Clear.colors.text)
                            Spacer(Modifier.height(8.dp))
                            PreviewCompareModeBar(selected = compareMode, onSelect = { compareMode = it })
                            Spacer(Modifier.height(10.dp))
                            PhonePreviewFrame(
                                hostTitle = "示例宿主",
                                hostSubtitle = "当前模式：${compareMode.label}",
                            ) {
                                Text(
                                    text = when (compareMode) {
                                        PreviewCompareMode.ORIGINAL -> "原始信息流（含开屏与推广横条）"
                                        PreviewCompareMode.SAVED -> "已保存规则：隐藏开屏 + 去水印"
                                        PreviewCompareMode.DRAFT -> "草稿预览：实时修改 $modified 处"
                                    },
                                    style = Clear.type.caption,
                                    color = Clear.colors.textSecondary,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        PreviewEvidenceGrid(
                            items = listOf(
                                PreviewEvidenceItem("开屏广告拦截", "已命中", "近 24h 跳过 14 次", healthy = true, badge = "Hook"),
                                PreviewEvidenceItem("宿主版本校验", "已适配", "DexAdapt 491/491", healthy = true, badge = APP_VERSION_TAG),
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                        ClearDiffHighlightCard(
                            title = "链接追踪参数净化（ClearDiffHighlightCard）",
                            segments = listOf(
                                DiffTextSegment("https://example.invalid/item/1024"),
                                DiffTextSegment("?spm_id_from=333.1007&vd_source=9f2a", removed = true),
                            ),
                            active = !controller.showBeforePurify,
                            caption = "原貌：包含追踪参数",
                            activeCaption = "已剥离 2 项追踪参数，保留干净短链",
                        )
                        Spacer(Modifier.height(10.dp))
                        ClearBeforeAfterCard(
                            title = "净化前后对照（ClearBeforeAfterCard）",
                            beforeText = "分享给你一个内容 https://example.invalid/s/abc?utm_source=app",
                            afterText = "https://example.invalid/item/1024",
                            active = !controller.showBeforePurify,
                            caption = "点击顶部对比开关可切换原貌视图",
                            activeCaption = "自动去冗余口令并保留纯净链接",
                        )
                        Spacer(Modifier.height(10.dp))
                        ClearEvidenceBarCard(
                            title = "近 7 日生效证据（ClearEvidenceBarCard）",
                            totalLabel = "共 162 次",
                            items = listOf(
                                EvidenceBarItem("开屏广告跳过", 68),
                                EvidenceBarItem("信息流推广过滤", 54),
                                EvidenceBarItem("追踪参数清理", 40),
                            ),
                        )
                        Spacer(Modifier.height(10.dp))
                        ClearTimelineCard(
                            title = "宿主适配与净化链路（ClearTimelineCard）",
                            steps = listOf(
                                TimelineStep("捕获宿主版本", "校验 Split APK 摘要并读取本地缓存", badge = "完成"),
                                TimelineStep("注入净化规则", "应用当前已启用的 $modified 项页面规则", emphasized = true, badge = "当前"),
                                TimelineStep("记录脱敏统计", "按类别累加本地生效次数，不记录账号", badge = "本地"),
                            ),
                        )
                        Spacer(Modifier.height(10.dp))
                        CardSurface(applyGutter = true) {
                            Text("悬浮胶囊交互沙盒（ClearCapsulePreviewBox）", style = Clear.type.itemStrong, color = Clear.colors.text)
                            Spacer(Modifier.height(8.dp))
                            ClearCapsulePreviewBox(
                                shape = CapsulePreviewShape.CIRCLE,
                                snapToEdge = true,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        PreviewStageFrame(
                            title = "SchematicKit G² 热区示例",
                            subtitle = "点击热区切换 · 脉冲光环严丝合缝贴合 G² 边界",
                            activeCount = modified,
                            totalCount = 4,
                            showBefore = controller.showBeforePurify,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp)
                                    .clearPreviewHotspot(
                                        key = "splash",
                                        controller = controller,
                                        pulseAlphaProvider = pulseAlpha,
                                        configured = hideSplash,
                                        effect = PreviewEffect.HIDE,
                                        onTap = { hideSplash = !hideSplash },
                                    )
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = if (hideSplash && !controller.showBeforePurify) "开屏横幅（已屏蔽 · 点按恢复）" else "开屏横幅（点按屏蔽）",
                                    style = Clear.type.body,
                                    color = Clear.colors.text,
                                )
                            }
                        }
                        if (!isWide) {
                            controlsBlock()
                        }
                    }
                },
                secondary = { controlsBlock() },
            )
        }
    }
}

@Composable
private fun HostViewCatalogTab(
    activity: Activity?,
    preset: CatalogAccentPreset,
    dark: Boolean,
    highContrast: Boolean,
    onBindCapsule: (HostFloatingCapsule?) -> Unit,
) {
    val toast = LocalClearToast.current
    val hostColors = remember(preset, dark, highContrast) { clearViewColors(preset.view, dark = dark, highContrast = highContrast) }
    var capsuleOn by remember { mutableStateOf(false) }
    var blurSheet by remember { mutableStateOf(true) }
    var latestProgressToken by remember { mutableStateOf<ProgressToken?>(null) }
    var adaptCardRef by remember { mutableStateOf<HostAdaptCard?>(null) }
    var hostHideSplash by remember { mutableStateOf(true) }
    var hostHideFeedAd by remember { mutableStateOf(true) }
    var hostAddSave by remember { mutableStateOf(false) }

    LazyPageFrame(
        title = "宿主 View 套件",
        subtitle = ":clearkit-view $APP_VERSION_TAG 零 Compose / 零资源依赖",
        back = false,
    ) {
        item(key = "host_icons_strip") {
            CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                Text("纯 Canvas 矢量图标（HostIcons · 零字体豆腐块）", style = Clear.type.itemStrong, color = Clear.colors.text)
                Spacer(Modifier.height(8.dp))
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { ctx ->
                        HorizontalScrollView(ctx).apply {
                            isHorizontalScrollBarEnabled = false
                        }
                    },
                    update = { hsv ->
                        hsv.removeAllViews()
                        val ui = HostUi(hsv.context, hostColors)
                        val row = LinearLayout(ui.viewContext).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        HostIcon.entries.forEachIndexed { idx, ic ->
                            val badge = LinearLayout(ui.viewContext).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER
                                background = ui.smoothRounded(hostColors.recessed, 10f)
                                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
                                addView(ui.icon(ic, tintColor = hostColors.accentInk, sizeDp = 18))
                            }
                            row.addView(
                                badge,
                                LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                ).apply {
                                    if (idx > 0) marginStart = ui.dp(6)
                                },
                            )
                        }
                        hsv.addView(row)
                    },
                )
            }
        }
        item(key = "host_preview_view") {
            CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                Text("纯 View 实物预览组件（HostPreviewView · 零 Compose）", style = Clear.type.itemStrong, color = Clear.colors.text)
                Spacer(Modifier.height(8.dp))
                val changedCount = listOf(hostHideSplash, hostHideFeedAd, hostAddSave).count { it }
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { ctx -> HostPreviewView(ctx, hostColors) },
                    update = { view ->
                        view.updateColors(hostColors)
                        view.render(
                            page = HostPreviewPage(
                                title = "宿主首页示意图",
                                note = "直接消费 ClearViewPreviewPalette，点击图块实时切换",
                                changedCount = changedCount,
                                blocks = listOf(
                                    HostPreviewBlock(
                                        id = "stage",
                                        label = "焦点媒体区",
                                        style = HostPreviewStyle.MEDIA,
                                        effect = HostPreviewEffect.CONTEXT,
                                        children = listOf(
                                            HostPreviewBlock(
                                                id = "splash",
                                                label = "开屏广告",
                                                style = HostPreviewStyle.OVERLAY,
                                                effect = HostPreviewEffect.HIDE,
                                                active = hostHideSplash,
                                            ),
                                            HostPreviewBlock(
                                                id = "save",
                                                label = "保存原图",
                                                style = HostPreviewStyle.OVERLAY,
                                                effect = HostPreviewEffect.ADD,
                                                active = hostAddSave,
                                            ),
                                        ),
                                    ),
                                    HostPreviewBlock(
                                        id = "feed_group",
                                        label = "信息流",
                                        style = HostPreviewStyle.GROUP,
                                        effect = HostPreviewEffect.CONTEXT,
                                        children = listOf(
                                            HostPreviewBlock(
                                                id = "ctx",
                                                label = "正文内容",
                                                effect = HostPreviewEffect.CONTEXT,
                                            ),
                                            HostPreviewBlock(
                                                id = "feed_ad",
                                                label = "推广横幅",
                                                effect = HostPreviewEffect.HIDE,
                                                active = hostHideFeedAd,
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                            onTapBlock = { block ->
                                when (block.id) {
                                    "splash" -> hostHideSplash = !hostHideSplash
                                    "feed_ad" -> hostHideFeedAd = !hostHideFeedAd
                                    "save" -> hostAddSave = !hostAddSave
                                }
                            },
                        )
                    },
                )
            }
        }
        item(key = "host_controls") {
            ClearCardGroup(title = "在当前窗口实时体验宿主纯 View 组件") {
                item {
                    SwitchRow(
                        title = "挂载免权限悬浮胶囊（HostFloatingCapsule）",
                        summary = "支持底部拖藏暂隐、撤销 Toast、IME 避让与 2×2 圆点图标",
                        checked = capsuleOn,
                        onChange = { next ->
                            capsuleOn = next
                            val act = activity
                            if (next && act != null) {
                                val cap = HostFloatingCapsule(
                                    colors = hostColors,
                                    config = HostCapsuleConfig(
                                        badgeText = "净",
                                        size = HostCapsuleSize.MEDIUM,
                                        showGridDotsIcon = true,
                                        enableDragToHide = true,
                                        activeIndicator = true,
                                    ),
                                    onTap = { anchor, onRight ->
                                        openSampleToolPanel(act, anchor, onRight, hostColors)
                                    },
                                    onLongPress = {
                                        HostToast.show(act, hostColors, "已触发悬浮胶囊长按快捷动作")
                                    },
                                )
                                cap.attach(act)
                                onBindCapsule(cap)
                            } else {
                                onBindCapsule(null)
                            }
                        },
                    )
                }
                item { SwitchRow("抽屉开启 Android 12+ 背景虚化", checked = blurSheet, onChange = { blurSheet = it }) }
                item {
                    NavRow("拉起宿主可拖拽抽屉（HostSheet）", value = "G² 圆角", icon = ClearIcons.Layers) {
                        val act = activity
                        if (act != null) openSampleHostSheet(act, hostColors, blurSheet)
                        else toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                    }
                }
                item {
                    NavRow("打开拼音可搜选择器（HostSheet.picker）", value = "ICU 拼音", icon = ClearIcons.Search) {
                        val act = activity
                        if (act != null) {
                            HostSheet.picker(
                                activity = act,
                                title = "宿主端拼音搜索选择",
                                options = listOf(
                                    HostPickerOption("ad", "信息流广告拦截", "支持拼音首字母 xxl", keywords = "feed ad"),
                                    HostPickerOption("splash", "开屏极速跳过", "支持拼音首字母 kp", keywords = "splash"),
                                    HostPickerOption("watermark", "无水印原图保存", "支持拼音首字母 wsy", keywords = "download"),
                                ),
                                selectedValue = "ad",
                                colors = hostColors,
                            ) { selected ->
                                HostToast.show(act, hostColors, "已选中：$selected", tone = HostToastTone.OK)
                            }
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开锚定工具面板（HostToolPanel）", value = "自动列数", icon = ClearIcons.Grid) {
                        val act = activity
                        if (act != null) {
                            openSampleToolPanel(act, HostTouchBox(700f, 520f, 820f, 640f), true, hostColors)
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开多页导航宿主面板（HostNavPanel）", value = "路由栈", icon = ClearIcons.Menu) {
                        val act = activity
                        if (act != null) openSampleNavPanel(act, hostColors)
                        else toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                    }
                }
                item {
                    NavRow("展示跨页适配顶卡（HostAdaptCard）", value = "可上滑收折", icon = ClearIcons.Refresh) {
                        val act = activity
                        if (act != null) {
                            val card = adaptCardRef ?: HostAdaptCard(hostColors).also { adaptCardRef = it }
                            card.show(
                                activity = act,
                                state = HostAdaptCardState(
                                    mode = HostAdaptCardMode.ADAPTING,
                                    title = "宿主版本本机适配中",
                                    subtitle = "支持上滑收折为边沿小胶囊，切页自动跟随",
                                    statusBadge = "适配中",
                                    tone = HostToastTone.INFO,
                                    progress = 0.68f,
                                    counterLeft = "已验证 17/25",
                                    counterRight = "68%",
                                    primaryActionLabel = "收折胶囊",
                                    onPrimaryAction = { card.collapseToEdgePill(act, "适配 68%") },
                                    secondaryActionLabel = "关闭",
                                    onSecondaryAction = { card.dismiss() },
                                    collapsedPillLabel = "适配 68%",
                                ),
                            )
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开数值输入校验弹窗（HostDialog.numberInput）", value = "区间校验", icon = ClearIcons.Shield) {
                        val act = activity
                        if (act != null) {
                            HostDialog.numberInput(
                                activity = act,
                                title = "悬浮球不透明度",
                                colors = hostColors,
                                initial = 88,
                                min = 30,
                                max = 100,
                                unit = "%",
                                subtitle = "内置无灰泥窗口、恢复默认与范围错误提示",
                                resetLabel = "恢复默认",
                                defaultValue = 90,
                            ) { v ->
                                HostToast.show(act, hostColors, "已设置不透明度：$v%", tone = HostToastTone.OK)
                            }
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开可拖可缩放悬浮面板（HostFloatingPanel）", value = "360° 拖拽", icon = ClearIcons.FloatingBall) {
                        val act = activity
                        if (act != null) {
                            HostFloatingPanel.show(
                                activity = act,
                                colors = hostColors,
                                config = HostFloatingPanelConfig(title = "宿主悬浮工具窗", subtitle = "拖顶栏移动 · 拖底角缩放"),
                            ) { body ->
                                body.addView(metricRow(listOf(metricTile("命中", "491"), metricTile("耗时", "248ms"))))
                                body.addView(flowChipGroup(listOf("正则", "广告", "G²圆角", "无灰泥"), selectedIndices = setOf(0, 2)) { _, _ -> })
                            }
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("弹出宿主提示条（HostToast）", value = "叠层感知", icon = ClearIcons.Bell) {
                        val act = activity
                        if (act != null) {
                            HostToast.show(act, hostColors, "已拦截 1 条宿主开屏请求", detail = "自动挂到最顶层叠窗 · 按住暂停", action = "撤销") {}
                        }
                    }
                }
                item {
                    NavRow("展示宿主顶部进度胶囊（ProgressToken）", value = "72%", icon = ClearIcons.Refresh) {
                        val act = activity
                        if (act != null) {
                            val token = HostToast.progress(
                                activity = act,
                                colors = hostColors,
                                label = "宿主本机适配 18/25（点按隐藏）",
                                fraction = 0.72f,
                                token = latestProgressToken,
                            ) {
                                HostToast.hideProgress(latestProgressToken)
                            }
                            latestProgressToken = token
                        }
                    }
                }
                item {
                    NavRow("悬浮窗实测沙盒（v2.8.0 异步任务 + 进度所有权）", value = "真机沙盒", icon = ClearIcons.Terminal) {
                        val act = activity
                        if (act != null) {
                            launchV28FloatingSandbox(act, hostColors)
                        } else {
                            toast?.show("需在真机 Activity 中打开悬浮窗实测沙盒")
                        }
                    }
                }
            }
        }
        item(key = "host_info") {
            Card {
                Text("为什么独立维护 :clearkit-view？", style = Clear.type.itemStrong, color = Clear.colors.text)
                Spacer(Modifier.height(6.dp))
                Text(
                    "LSPosed 模块运行在宿主进程内时，无法安全初始化 Compose 运行时或读取模块 R 资源。ClearKit $APP_VERSION_TAG 将宿主上下文防污染、动效与模糊降级、纯 Canvas 矢量图标、分层触摸闸门、多窗口叠层栈、锚定工具面板、多页导航面板与跨页适配顶卡全部沉淀为纯代码 View，一套设计同时覆盖 App 端与宿主端。",
                    style = Clear.type.body,
                    color = Clear.colors.textSecondary,
                )
            }
        }
    }
}

private fun openSampleToolPanel(
    activity: Activity,
    anchor: HostTouchBox,
    anchorOnRight: Boolean,
    colors: ClearViewColors,
) {
    HostToolPanel.show(
        activity = activity,
        anchor = anchor,
        anchorOnRight = anchorOnRight,
        colors = colors,
        config = HostToolPanelConfig(
            title = "宿主快捷工具箱",
            subtitle = "自动列数重排 · 拖底角缩放",
            columnMode = HostToolColumnMode.AUTO,
        ),
        items = listOf(
            HostToolItem.QuickSwitch("ad", "去开屏广告", checked = true, badge = "生效") { on ->
                HostToast.show(activity, colors, if (on) "已开启去开屏" else "已关闭去开屏")
            },
            HostToolItem.QuickSwitch("feed", "净化推荐流", checked = false) { on ->
                HostToast.show(activity, colors, if (on) "已开启推荐流净化" else "已关闭推荐流净化")
            },
            HostToolItem.Action("copy", "复制当前诊断", icon = HostIcon.Copy) {
                HostToast.show(activity, colors, "已复制诊断信息", tone = HostToastTone.OK)
            },
            HostToolItem.Action(
                id = "locked_act",
                title = "高级调试开关",
                icon = HostIcon.Lock,
                enabled = false,
                disabledReason = "需先在主应用开启实验模式",
            ) {},
        ),
        onFooterPrimary = { openSampleNavPanel(activity, colors) },
    )
}

private fun openSampleNavPanel(activity: Activity, colors: ClearViewColors) {
    val detailPage = object : HostNavPage {
        override val route: String = "detail"
        override val title: String = "过滤规则明细"
        override val subtitle: String = "支持 API 34+ 预测性跟手返回与内建对话层"
        override val searchable: Boolean = true
        override val searchHint: String = "搜索过滤规则…"

        override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
            val rules = listOf("开屏广告过滤", "推荐横幅净化", "摇一摇防误触", "隐私追踪拦截")
                .filter { query.isBlank() || it.contains(query, ignoreCase = true) }
            container.addView(
                card(
                    rules.map { rule ->
                        switchRow(rule, checked = true) {}
                    },
                ),
            )
            nav.setFooter { footerBox ->
                footerBox.addView(
                    pillButton("内建确认弹窗", primary = true) {
                        nav.showConfirmDialog(
                            title = "重置本页规则？",
                            message = "面板内建对话层不脱离宿主导航栈。",
                            danger = true,
                        ) {
                            HostToast.show(activity, colors, "已重置本页规则", tone = HostToastTone.OK)
                        }
                    },
                )
            }
        }
    }

    val rootPage = object : HostNavPage {
        override val route: String = "root"
        override val title: String = "宿主多页导航面板"
        override val subtitle: String = "HostNavPanel · 视差转场 + 滚动位置记忆"

        override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
            nav.setFooter(null)
            container.addView(
                card(
                    listOf(
                        actionRow("进入过滤规则明细", summary = "体验前进视差与返回滚动记忆", value = "4 条") {
                            nav.push(detailPage)
                        },
                        toggleRow("夜间自动跟随宿主", summary = "演示 ToggleRow 可控句柄", checked = colors.dark) {}.view,
                    ),
                ),
            )
        }
    }

    HostNavPanel.show(activity = activity, rootPage = rootPage, colors = colors)
}

private fun openSampleHostSheet(activity: Activity, colors: ClearViewColors, blur: Boolean) {
    var sheetRef: HostSheet? = null
    sheetRef = HostSheet.show(
        activity = activity,
        title = "宿主内快速净化面板",
        subtitle = "纯 View $APP_VERSION_TAG · G² 圆角 + 滚动顶线",
        colors = colors,
        blurBackdrop = blur,
    ) { container ->
        container.addView(sectionHeader("快捷控制", actionLabel = "更多") { HostToast.show(activity, colors, "点按了分组动作") })
        container.addView(searchBar(hint = "筛选宿主功能…") {})
        container.addView(
            card(
                listOf(
                    switchRow("去除信息流广告卡片", "修改立即在宿主生效", checked = true, badge = "推荐", changed = true) {},
                    sliderRow("悬浮球不透明度", min = 30, max = 100, value = 88, format = { "$it%" }) {},
                    actionRow("关闭当前面板", value = "点击或下拉", valueTone = HostToastTone.OK) { sheetRef?.dismiss() },
                ),
            ),
        )
        container.addView(hueBadge("ViewHue 场景标签", ViewHue.TEAL))
        container.addView(codeBlock("status=OK, mode=G2, dim=clean, ver=$APP_VERSION", title = "诊断快照"))
    }
}

@OptIn(ClearExperimentalApi::class)
private fun launchV28FloatingSandbox(activity: Activity, colors: ClearViewColors) {
    val sandboxPool = Executors.newSingleThreadExecutor()
    var activeTask: HostAsyncTask? = null
    HostSheet.show(
        activity = activity,
        title = "ClearKit v2.8.0 悬浮窗与异步实测沙盒",
        subtitle = "真机验证 ProgressTokenOwner · HostAsyncTaskRunner · Dialog 叠加",
        colors = colors,
        onDismiss = {
            activeTask?.cancel(true)
            sandboxPool.shutdownNow()
        },
    ) { container ->
        container.addView(
            card(
                listOf(
                    actionRow("运行 3 秒异步进度任务（HostAsyncTaskRunner）", value = "可中途取消") {
                        activeTask?.cancel(true)
                        activeTask = HostAsyncTaskRunner.submit(
                            activity = activity,
                            executor = sandboxPool,
                            colors = colors,
                            label = "正在同步宿主规则 0%",
                            timeoutMs = 10_000L,
                            work = { scope ->
                                for (step in 1..10) {
                                    scope.throwIfCancelled()
                                    Thread.sleep(250L)
                                    scope.reportProgress("正在同步宿主规则 ${step * 10}%", step / 10f)
                                }
                                "已完成 10/10 项规则校验"
                            },
                            onSuccess = { msg -> HostToast.show(activity, colors, msg, tone = HostToastTone.OK) },
                            onFailure = { err -> HostToast.show(activity, colors, "任务结束：${err.message ?: err.javaClass.simpleName}", tone = HostToastTone.WARN) },
                        )
                    },
                    actionRow("立即取消当前异步任务", value = "验证胶囊回收") {
                        activeTask?.cancel(true)
                    },
                    actionRow("叠加输入弹窗测试 IME 与限高", value = "HostDialog") {
                        HostDialog.textInput(
                            activity = activity,
                            title = "沙盒 IME 与限高实测",
                            colors = colors,
                            initial = "ClearKit v2.8.0 真机沙盒",
                            subtitle = "弹出软键盘验证输入框与按钮不被遮挡",
                        ) { value ->
                            HostToast.show(activity, colors, "已提交：$value", tone = HostToastTone.OK)
                        }
                    },
                ),
            ),
        )
    }
}

@Composable
private fun UnsavedDetailPage() {
    var dirty by rememberSaveable { mutableStateOf(true) }
    val toast = LocalClearToast.current
    UnsavedGuard(dirty = dirty, onSave = {
        dirty = false
        toast?.show("已保存修改", tone = Tone.OK)
    })
    PageFrame(title = "未保存守卫演示", subtitle = "使用统一 ClearConfirmSheet 替代裸弹窗") {
        ClearCardGroup(title = "修改状态") {
            item { SwitchRow("存在未保存修改", summary = "开启后点击返回将弹出 ClearKit ClearConfirmSheet", checked = dirty, onChange = { dirty = it }) }
        }
    }
}

@Composable
private fun IconsWallPage() {
    val icons = remember {
        listOf(
            "Home" to ClearIcons.Home, "Shield" to ClearIcons.Shield, "FloatingBall" to ClearIcons.FloatingBall,
            "Regex" to ClearIcons.Regex, "Sensor" to ClearIcons.Sensor, "Bug" to ClearIcons.Bug,
            "Code" to ClearIcons.Code, "Export" to ClearIcons.Export, "Import" to ClearIcons.Import,
            "Tune" to ClearIcons.Tune, "Terminal" to ClearIcons.Terminal, "LayersOff" to ClearIcons.LayersOff,
            "Refresh" to ClearIcons.Refresh, "Menu" to ClearIcons.Menu, "Sparkle" to ClearIcons.Sparkle,
            "Palette" to ClearIcons.Palette,
        )
    }
    LazyPageFrame(title = "ClearIcons 图标墙", subtitle = "统一 24×24 · 2px 圆头线条图标") {
        item(key = "wall") {
            LazyCardGroup {
                icons.forEachIndexed { i, (name, icon) ->
                    CategoryRow(
                        icon = icon,
                        hue = ClearHue.entries[i % ClearHue.entries.size],
                        title = name,
                        subtitle = "ClearIcons.$name",
                        on = null,
                        total = null,
                        divider = i < icons.lastIndex,
                        onClick = {},
                    )
                }
            }
        }
    }
}
