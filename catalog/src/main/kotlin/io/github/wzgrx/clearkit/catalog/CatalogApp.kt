package io.github.wzgrx.clearkit.catalog

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.BannerActionPill
import io.github.wzgrx.clearkit.ui.components.BlockHeading
import io.github.wzgrx.clearkit.ui.components.Card
import io.github.wzgrx.clearkit.ui.components.CardSurface
import io.github.wzgrx.clearkit.ui.components.CategoryRow
import io.github.wzgrx.clearkit.ui.components.CheckboxRow
import io.github.wzgrx.clearkit.ui.components.ChipOption
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearChip
import io.github.wzgrx.clearkit.ui.components.ClearChipGroup
import io.github.wzgrx.clearkit.ui.components.ClearCodeBlock
import io.github.wzgrx.clearkit.ui.components.ClearCompactField
import io.github.wzgrx.clearkit.ui.components.ClearConfirmSheet
import io.github.wzgrx.clearkit.ui.components.ClearEditSheet
import io.github.wzgrx.clearkit.ui.components.ClearLogRow
import io.github.wzgrx.clearkit.ui.components.ClearPullToRefresh
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.ClearSearchablePicker
import io.github.wzgrx.clearkit.ui.components.ClearSheet
import io.github.wzgrx.clearkit.ui.components.ClearStackTraceCard
import io.github.wzgrx.clearkit.ui.components.ClearStepper
import io.github.wzgrx.clearkit.ui.components.ConfirmDialog
import io.github.wzgrx.clearkit.ui.components.EmptyStateCard
import io.github.wzgrx.clearkit.ui.components.ErrorStateCard
import io.github.wzgrx.clearkit.ui.components.ExpandableCard
import io.github.wzgrx.clearkit.ui.components.FilterPills
import io.github.wzgrx.clearkit.ui.components.FloatingActionBar
import io.github.wzgrx.clearkit.ui.components.HeroBentoTile
import io.github.wzgrx.clearkit.ui.components.HeroCarousel
import io.github.wzgrx.clearkit.ui.components.HeroCarouselPage
import io.github.wzgrx.clearkit.ui.components.HeroStatStrip
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.InputDialog
import io.github.wzgrx.clearkit.ui.components.LocalClearToast
import io.github.wzgrx.clearkit.ui.components.MetricSegment
import io.github.wzgrx.clearkit.ui.components.MetricTile
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.PickerOption
import io.github.wzgrx.clearkit.ui.components.PillButton
import io.github.wzgrx.clearkit.ui.components.PillStyle
import io.github.wzgrx.clearkit.ui.components.ProgressCard
import io.github.wzgrx.clearkit.ui.components.ProgressRow
import io.github.wzgrx.clearkit.ui.components.QuickEntry
import io.github.wzgrx.clearkit.ui.components.QuickGrid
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
import io.github.wzgrx.clearkit.ui.components.ToggleTile
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.preview.LivePreviewCanvas
import io.github.wzgrx.clearkit.ui.preview.PreviewControlBar
import io.github.wzgrx.clearkit.ui.preview.PreviewEffect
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
import io.github.wzgrx.clearkit.view.HostCapsuleConfig
import io.github.wzgrx.clearkit.view.HostCapsuleSize
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostFloatingPanel
import io.github.wzgrx.clearkit.view.HostFloatingPanelConfig
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.ViewHue
import io.github.wzgrx.clearkit.view.clearViewColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
) {
    var dark by remember(initialDark) { mutableStateOf(initialDark) }
    var highContrast by remember { mutableStateOf(false) }
    var preset by remember(initialAccent) { mutableStateOf(initialAccent) }
    var compact by remember { mutableStateOf(true) }
    var reduceMotion by remember { mutableStateOf(false) }
    var glass by remember { mutableStateOf(true) }
    var haptics by remember { mutableStateOf(true) }
    var adaptive by remember(initialAdaptive) { mutableStateOf(initialAdaptive) }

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
                        glass = glass,
                        onGlassChange = { glass = it },
                        haptics = haptics,
                        onHapticsChange = { haptics = it },
                        adaptive = adaptive,
                        onAdaptiveChange = { adaptive = it },
                    )
                    "components" -> ComponentsCatalogTab()
                    "preview" -> PreviewCatalogTab()
                    else -> HostViewCatalogTab(activity = activity, preset = preset, dark = dark, highContrast = highContrast, onBindCapsule = onBindCapsule)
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
        subtitle = "2.3 · G² 连续圆角 · 120Hz 虚拟化 · ${sizeClass.name}",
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
                        title = "ClearKit 2.3 概览",
                        badge = "v2.3.0",
                        action = "图标墙",
                        onAction = { nav.open("detail/icons") },
                    ) { jumpTo ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HeroBentoTile("渲染目标", "120", "Hz", "零中段反弹", Modifier.weight(1f).fillMaxHeight()) { jumpTo(1) }
                            HeroBentoTile("双端引擎", "2", "套", "Compose + View", Modifier.weight(1f).fillMaxHeight()) {
                                toast?.show("App 端与宿主端同源配色", tone = Tone.OK)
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
    var selectedVendor by remember { mutableStateOf<String?>("gemini") }
    var showConfirm by remember { mutableStateOf(false) }
    var showConfirmSheet by remember { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }
    var editDraft by remember { mutableStateOf("v2.3.0") }
    var showPicker by remember { mutableStateOf(false) }
    var showInput by remember { mutableStateOf(false) }
    var showSheet by remember { mutableStateOf(false) }
    var sheetPick by remember { mutableIntStateOf(0) }
    var showActionBar by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }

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
                subtitle = "v2.3 全套声明式容器、诊断日志与表单控件",
                back = false,
            ) {
                item(key = "banner") {
                    SummaryBannerCard(
                        eyebrow = "ClearKit v2.3.0",
                        title = "双端零破坏升级",
                        metric = "100%",
                        metricUnit = "WCAG AA",
                        subtitle = "涵盖 ClearCardGroup、诊断日志套件、步骤条、自适应流式芯片与 SchematicKit",
                        badge = "已就绪",
                    ) {
                        BannerActionPill("可搜选择器", onClick = { showPicker = true }, icon = ClearIcons.Search, emphasized = true)
                        BannerActionPill("编辑抽屉", onClick = { showEditSheet = true }, icon = ClearIcons.Edit)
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
                        counts = listOf("18", "6", "6", "6"),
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
                                valueFormatter = { "%.2f".format(it) },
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
                            title = "ClearKit v2.3",
                            language = "Kotlin",
                            showLineNumbers = true,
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
                        badge = "v2.3",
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
                    ClearCardGroup(title = "统一弹窗、编辑抽屉与可搜选择器") {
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
                    Notice("支持下拉刷新、队列化 Toast、分裂按钮与大屏自适应布局。", tone = Tone.INFO)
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
                showEditSheet = false
                toast?.show("已保存：$editDraft", tone = Tone.OK)
            },
            resetText = "恢复默认",
            onReset = { editDraft = "v2.3.0" },
            dirty = editDraft != "v2.3.0",
            onDiscard = { editDraft = "v2.3.0" },
        ) {
            ClearCompactField(
                value = editDraft,
                onValueChange = { editDraft = it },
                label = "目标版本标识",
                placeholder = "例如 v2.3.0",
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
        subtitle = "SchematicKit + LivePreviewCanvas 双轨协同",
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
            val isWide = LocalWindowSizeClass.current == io.github.wzgrx.clearkit.ui.shell.ClearWindowSizeClass.EXPANDED
            AdaptiveTwoPane(
                primary = {
                    Column(Modifier.fillMaxWidth()) {
                        previewBlock()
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

    LazyPageFrame(
        title = "宿主 View 套件",
        subtitle = ":clearkit-view v2.3 零 Compose / 零资源依赖",
        back = false,
    ) {
        item(key = "host_controls") {
            ClearCardGroup(title = "在当前窗口实时体验宿主纯 View 组件") {
                item {
                    SwitchRow(
                        title = "挂载免权限悬浮胶囊（HostFloatingCapsule）",
                        summary = "直接挂在 decorView，支持自由拖拽贴边弹簧与自动收折边缘把手",
                        checked = capsuleOn,
                        onChange = { next ->
                            capsuleOn = next
                            val act = activity
                            if (next && act != null) {
                                val cap = HostFloatingCapsule(
                                    colors = hostColors,
                                    config = HostCapsuleConfig(badgeText = "净", size = HostCapsuleSize.MEDIUM),
                                    onTap = { _, _ ->
                                        HostToast.show(act, hostColors, "已点击宿主悬浮胶囊", detail = "点右侧可呼出宿主抽屉", action = "抽屉") {
                                            openSampleHostSheet(act, hostColors, blurSheet)
                                        }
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
                    NavRow("打开无灰泥弹窗（HostDialog）", value = "无二次压暗", icon = ClearIcons.Shield) {
                        val act = activity
                        if (act != null) {
                            HostDialog.confirm(act, title = "宿主干净浅色弹窗", message = "自动剥离系统 FLAG_DIM_BEHIND，浅色纯白卡与 HostSheet 亮度一致。", colors = hostColors) {
                                HostToast.show(act, hostColors, "已确认 HostDialog", tone = HostToastTone.OK)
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
                    NavRow("弹出宿主提示条（HostToast）", value = "主线程安全", icon = ClearIcons.Bell) {
                        val act = activity
                        if (act != null) {
                            HostToast.show(act, hostColors, "已拦截 1 条宿主开屏请求", detail = "零主题污染 · 按住暂停消失", action = "撤销") {}
                        }
                    }
                }
                item {
                    NavRow("展示宿主顶部进度胶囊", value = "72%", icon = ClearIcons.Refresh) {
                        val act = activity
                        if (act != null) {
                            HostToast.progress(act, hostColors, "宿主本机适配 18/25（点按隐藏）", 0.72f) {
                                HostToast.hideProgress()
                            }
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
                    "LSPosed 模块运行在宿主进程内时，无法安全初始化 Compose 运行时或读取模块 R 资源。ClearKit v2.3 将 G² 平滑圆角、干净无灰泥 HostDialog、可拖可缩放 HostFloatingPanel、分级触觉、主线程安全 HostToast 与完整 HostUi 控件全部沉淀为纯代码 View，一套设计同时覆盖 App 端与宿主端。",
                    style = Clear.type.body,
                    color = Clear.colors.textSecondary,
                )
            }
        }
    }
}

private fun openSampleHostSheet(activity: Activity, colors: io.github.wzgrx.clearkit.view.ClearViewColors, blur: Boolean) {
    var sheetRef: HostSheet? = null
    sheetRef = HostSheet.show(
        activity = activity,
        title = "宿主内快速净化面板",
        subtitle = "纯 View v2.3 · G² 圆角 + 滚动顶线",
        colors = colors,
        blurBackdrop = blur,
    ) { container ->
        container.addView(sectionHeader("快捷控制", actionLabel = "更多") { HostToast.show(activity, colors, "点按了分组动作") })
        container.addView(searchBar(hint = "筛选宿主功能…") {})
        container.addView(
            card {
                addView(switchRow("去除信息流广告卡片", "修改立即在宿主生效", checked = true, badge = "推荐", changed = true) {})
                addView(divider())
                addView(sliderRow("悬浮球不透明度", min = 30, max = 100, value = 88, format = { "$it%" }) {})
                addView(divider())
                addView(actionRow("关闭当前面板", value = "点击或下拉", valueTone = HostToastTone.OK) { sheetRef?.dismiss() })
            },
        )
        container.addView(hueBadge("ViewHue 场景标签", ViewHue.TEAL))
        container.addView(codeBlock("status=OK, mode=G2, dim=clean", title = "诊断快照"))
    }
}

@Composable
private fun UnsavedDetailPage() {
    var dirty by remember { mutableStateOf(true) }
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
