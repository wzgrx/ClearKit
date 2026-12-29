package io.github.wzgrx.clearkit.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import io.github.wzgrx.clearkit.ui.components.BannerActionPill
import io.github.wzgrx.clearkit.ui.components.CardSurface
import io.github.wzgrx.clearkit.ui.components.CheckboxRow
import io.github.wzgrx.clearkit.ui.components.ChipOption
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearChipGroup
import io.github.wzgrx.clearkit.ui.components.ClearCodeBlock
import io.github.wzgrx.clearkit.ui.components.ClearColorPicker
import io.github.wzgrx.clearkit.ui.components.ClearCompactField
import io.github.wzgrx.clearkit.ui.components.ClearConfirmSheet
import io.github.wzgrx.clearkit.ui.components.ClearEditSheet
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
import io.github.wzgrx.clearkit.ui.components.ConfirmDialog
import io.github.wzgrx.clearkit.ui.components.EmptyStateCard
import io.github.wzgrx.clearkit.ui.components.ErrorStateCard
import io.github.wzgrx.clearkit.ui.components.ExpandableCard
import io.github.wzgrx.clearkit.ui.components.FilterPills
import io.github.wzgrx.clearkit.ui.components.FloatingActionBar
import io.github.wzgrx.clearkit.ui.components.HideTileOption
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
import io.github.wzgrx.clearkit.ui.components.ReorderOp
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
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.components.applyReorderOp
import io.github.wzgrx.clearkit.ui.components.clearCardItems
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.clearColors
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComponentsCatalogTab() {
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
