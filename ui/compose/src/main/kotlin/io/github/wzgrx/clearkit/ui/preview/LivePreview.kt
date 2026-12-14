package io.github.wzgrx.clearkit.ui.preview

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.CardRow
import io.github.wzgrx.clearkit.ui.components.CardSurface
import io.github.wzgrx.clearkit.ui.components.ClearDivider
import io.github.wzgrx.clearkit.ui.components.LocalHorizontalGutter
import io.github.wzgrx.clearkit.ui.components.LocalInCard
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.lightCardHairline
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.LocalClearColors

/** 实物预览块的表现语义。 */
@Immutable
enum class PreviewEffect {
    /** 开启后在原页面里隐藏/去除（划掉或消隐）。 */
    HIDE,
    /** 开启后向原页面新增入口/功能。 */
    ADD,
    /** 开启后展示额外标记（例如“已跳过”“自动展开”）。 */
    MARK,
    /** 数值或文本配置块，改动过默认值后以强调浅底提示。 */
    VALUE,
    /** 纯陪衬上下文（不可点击，帮助用户识别所处位置）。 */
    CONTEXT,
}

/** 实物预览三态对比模式（v2.5.0）：支持“原样 / 已保存 / 草稿”三态直观对比。 */
@Immutable
enum class PreviewCompareMode(val label: String) {
    /** 宿主未启用模块或规则时的原始界面。 */
    ORIGINAL("原样"),
    /** 当前已持久化保存的规则效果。 */
    SAVED("已保存"),
    /** 当前编辑态尚未保存的草稿效果。 */
    DRAFT("草稿"),
}

/** 声明式微缩预览块样式（v2.5.0）：覆盖常见列表、媒体、工具栏、键盘与浮层宿主形态。 */
@Immutable
enum class PreviewBlockStyle {
    ROW,
    MEDIA,
    GROUP,
    TABS,
    KEYBOARD,
    LIST,
    OVERLAY,
    PLAIN,
}

/** 实物预览中的单个可交互图块/热点声明。 */
@Immutable
data class PreviewHotspot(
    val key: String,
    val label: String,
    val active: Boolean = false,
    val effect: PreviewEffect = PreviewEffect.HIDE,
    val mark: String? = null,
    val hintWhenOff: Boolean = false,
    val overlay: Boolean = false,
    val tappable: Boolean = effect != PreviewEffect.CONTEXT,
)

/** 运行态实测证据项（v2.5.0）：与示意图预览解耦，明确呈现真实钩子/运行时观测数据。 */
@Immutable
data class PreviewEvidenceItem(
    val title: String,
    val stateLabel: String,
    val detail: String,
    val healthy: Boolean = true,
    val badge: String? = null,
)

/**
 * 实物预览控制器（纯状态机，可 JVM 单测）：
 * - 同时支持两态「净化前 / 净化后」与三态 [PreviewCompareMode]（`ORIGINAL` / `SAVED` / `DRAFT`）切换；
 * - 管理联动闪烁目标集合与脉冲序号，配合单卡级 `Animatable` 在 `Modifier.Node` 绘制期渲染高亮光环，零重组。
 */
@Stable
class LivePreviewController(initialBeforePurify: Boolean = false) {
    constructor(initialMode: PreviewCompareMode) : this(initialMode == PreviewCompareMode.ORIGINAL) {
        _compareMode = initialMode
        if (initialMode != PreviewCompareMode.ORIGINAL) {
            lastPurifiedMode = initialMode
        }
    }

    private var _compareMode by mutableStateOf(
        if (initialBeforePurify) PreviewCompareMode.ORIGINAL else PreviewCompareMode.DRAFT,
    )

    val compareMode: PreviewCompareMode
        get() = _compareMode

    private var lastPurifiedMode: PreviewCompareMode = PreviewCompareMode.DRAFT

    /** 兼容两态属性：`ORIGINAL` 视为原貌，其余（`SAVED` / `DRAFT`）视为净化生效态。 */
    val showBeforePurify: Boolean
        get() = _compareMode == PreviewCompareMode.ORIGINAL

    var pulsedKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    var pulseNonce by mutableIntStateOf(0)
        private set

    fun setCompareMode(mode: PreviewCompareMode) {
        _compareMode = mode
        if (mode != PreviewCompareMode.ORIGINAL) {
            lastPurifiedMode = mode
        }
    }

    fun setComparison(beforePurify: Boolean) {
        _compareMode = if (beforePurify) PreviewCompareMode.ORIGINAL else lastPurifiedMode
    }

    fun toggleComparison() {
        setComparison(!showBeforePurify)
    }

    fun pulse(key: String) {
        pulsedKeys = setOf(key)
        pulseNonce++
    }

    fun pulseAll(keys: Collection<String>) {
        if (keys.isEmpty()) return
        pulsedKeys = keys.toSet()
        pulseNonce++
    }

    fun clearPulse() {
        pulsedKeys = emptySet()
    }
}

@Composable
fun rememberLivePreviewController(initialBeforePurify: Boolean = false): LivePreviewController =
    remember(initialBeforePurify) { LivePreviewController(initialBeforePurify) }

@Composable
fun rememberLivePreviewController(initialMode: PreviewCompareMode): LivePreviewController =
    remember(initialMode) { LivePreviewController(initialMode) }

private class PreviewPulseRingElement(
    private val key: String,
    private val controller: LivePreviewController,
    private val corner: Dp,
    private val pulseAlphaProvider: () -> Float,
) : ModifierNodeElement<PreviewPulseRingNode>() {
    override fun create(): PreviewPulseRingNode =
        PreviewPulseRingNode(key, controller, corner, pulseAlphaProvider)

    override fun update(node: PreviewPulseRingNode) {
        node.key = key
        node.controller = controller
        node.corner = corner
        node.pulseAlphaProvider = pulseAlphaProvider
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "previewPulseRing"
        properties["key"] = key
        properties["corner"] = corner
    }

    override fun equals(other: Any?): Boolean =
        other is PreviewPulseRingElement &&
            key == other.key &&
            controller === other.controller &&
            corner == other.corner &&
            pulseAlphaProvider === other.pulseAlphaProvider

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + System.identityHashCode(controller)
        result = 31 * result + corner.hashCode()
        result = 31 * result + System.identityHashCode(pulseAlphaProvider)
        return result
    }
}

private class PreviewPulseRingNode(
    var key: String,
    var controller: LivePreviewController,
    var corner: Dp,
    var pulseAlphaProvider: () -> Float,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    override fun ContentDrawScope.draw() {
        drawContent()
        if (key in controller.pulsedKeys) {
            val alpha = pulseAlphaProvider()
            if (alpha > 0.01f) {
                val accent = currentValueOf(LocalClearColors).accent
                val r = corner.toPx()
                drawRoundRect(
                    color = accent.copy(alpha = alpha),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
    }
}

/** [LivePreviewCanvas] 内部提供的绘制作用域：共享单个脉冲动画，零逐块动画分配与零重组。 */
@Stable
class LivePreviewScope internal constructor(
    val controller: LivePreviewController,
    private val pulseAlphaProvider: () -> Float,
) {
    val showBeforePurify: Boolean get() = controller.showBeforePurify

    val compareMode: PreviewCompareMode get() = controller.compareMode

    fun isPulsed(key: String): Boolean = key in controller.pulsedKeys

    fun pulseAlpha(): Float = pulseAlphaProvider()

    /** 绘制期脉冲光环（Modifier.Node 实现）：仅在绘制层读脉冲集合与透明度，完全不触发重组。 */
    fun Modifier.previewPulseRing(key: String, corner: Dp = 8.dp): Modifier =
        this.then(PreviewPulseRingElement(key, controller, corner, pulseAlphaProvider))
}

/**
 * 净界统一实物预览画布（规范 v2.5.0）：
 * - 单卡级 `Animatable(0f)` 驱动全部联动闪烁，消除单卡 30~60 块逐块动画造成的掉帧；
 * - 支持两态「原貌 / 已净化」或三态「原样 / 已保存 / 草稿」对比切换，及可选「横滑 / 全景」视图切换；
 * - 既可放在 [CardRow] 流中，也可设置 `inCardFlow = false` 独立展示。
 */
@Composable
fun LivePreviewCanvas(
    title: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    modifiedCount: Int = 0,
    idleHint: String = "点块改 · 长按看说明",
    divider: Boolean = false,
    inCardFlow: Boolean = true,
    showComparisonToggle: Boolean = true,
    controller: LivePreviewController = rememberLivePreviewController(),
    pulseDurationMs: Int = ClearMotion.PULSE,
    compareModes: List<PreviewCompareMode> = emptyList(),
    horizontalMode: Boolean = true,
    onToggleLayout: (() -> Unit)? = null,
    content: @Composable LivePreviewScope.() -> Unit,
) {
    val pulseAlphaProvider = rememberPreviewPulseState(controller = controller, durationMs = pulseDurationMs)
    val scope = remember(controller, pulseAlphaProvider) { LivePreviewScope(controller, pulseAlphaProvider) }
    val useMultiMode = showComparisonToggle && compareModes.size >= 2
    val body: @Composable () -> Unit = {
        val c = Clear.colors
        val haptics = Clear.haptics
        val frameShape = Clear.shapes.icon
        Column(modifier.fillMaxWidth().padding(horizontal = CardPadding, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = Clear.type.itemStrong, color = c.text)
                if (!note.isNullOrEmpty()) {
                    Text(
                        " · $note",
                        style = Clear.type.caption,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (showComparisonToggle && !useMultiMode && modifiedCount > 0) {
                    PreviewDiffToggle(
                        beforePurify = controller.showBeforePurify,
                        onToggle = { controller.toggleComparison() },
                    )
                    Spacer(Modifier.width(6.dp))
                }
                if (onToggleLayout != null) {
                    Row(
                        modifier = Modifier
                            .clip(Clear.shapes.pill)
                            .background(c.muted)
                            .clickable(role = Role.Button, onClickLabel = if (horizontalMode) "切换为全景" else "切换为横滑") {
                                haptics.perform(ClearHaptic.TICK)
                                onToggleLayout()
                            }
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = if (horizontalMode) ClearIcons.ListLines else ClearIcons.Layers,
                            contentDescription = null,
                            tint = c.accentInk,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (horizontalMode) "全景" else "横滑",
                            style = Clear.type.micro,
                            fontWeight = FontWeight.Bold,
                            color = c.accentInk,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = if (modifiedCount == 0) idleHint else "改了 $modifiedCount 处",
                    style = Clear.type.caption,
                    color = if (modifiedCount > 0) c.accentInk else c.textSecondary,
                    maxLines = 1,
                )
            }
            if (useMultiMode) {
                Spacer(Modifier.height(6.dp))
                PreviewCompareModeBar(
                    selected = controller.compareMode,
                    onSelect = { controller.setCompareMode(it) },
                    modes = compareModes,
                )
            }
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(frameShape)
                    .background(c.ground)
                    .border(1.dp, c.line, frameShape)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                scope.content()
            }
        }
    }

    if (inCardFlow) {
        CardRow(divider) { body() }
    } else if (LocalInCard.current) {
        body()
    } else {
        val c = Clear.colors
        val shape = Clear.shapes.card
        Column(
            Modifier
                .padding(horizontal = LocalHorizontalGutter.current)
                .fillMaxWidth()
                .clip(shape)
                .background(c.surface)
                .lightCardHairline(shape, c.line, c.isDark),
        ) {
            CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
                body()
            }
        }
    }
}

/** 三态对比模式切换条（原样 / 已保存 / 草稿，规范 v2.5.0）。 */
@Composable
fun PreviewCompareModeBar(
    selected: PreviewCompareMode,
    onSelect: (PreviewCompareMode) -> Unit,
    modifier: Modifier = Modifier,
    modes: List<PreviewCompareMode> = PreviewCompareMode.entries,
) {
    if (modes.isEmpty()) return
    val c = Clear.colors
    val haptics = Clear.haptics
    val effectiveSelected = if (selected in modes) selected else modes.first()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(Clear.shapes.field)
            .background(c.recessed)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        modes.forEach { mode ->
            val isSelected = mode == effectiveSelected
            val activeBg = when (mode) {
                PreviewCompareMode.ORIGINAL -> c.warn
                PreviewCompareMode.SAVED -> c.ok
                PreviewCompareMode.DRAFT -> c.accent
            }
            val activeFg = when (mode) {
                PreviewCompareMode.ORIGINAL -> c.onWarn
                PreviewCompareMode.SAVED -> c.onOk
                PreviewCompareMode.DRAFT -> c.onAccent
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 30.dp)
                    .clip(Clear.shapes.block)
                    .background(if (isSelected) activeBg else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.Tab) {
                        if (!isSelected) {
                            haptics.perform(ClearHaptic.TICK)
                            onSelect(mode)
                        }
                    }
                    .semantics {
                        stateDescription = if (isSelected) "当前：${mode.label}" else mode.label
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = mode.label,
                    style = Clear.type.caption,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) activeFg else c.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 净化前 / 净化后对比切换胶囊。 */
@Composable
fun PreviewDiffToggle(
    beforePurify: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val pill = Clear.shapes.pill
    Box(
        modifier = modifier
            .clip(pill)
            .background(if (beforePurify) c.warnSoft else c.accentSoft)
            .clickable(role = Role.Switch, onClickLabel = if (beforePurify) "切回净化后视图" else "预览净化前原貌") {
                haptics.perform(ClearHaptic.TICK)
                onToggle()
            }
            .semantics {
                toggleableState = if (beforePurify) ToggleableState.On else ToggleableState.Off
            }
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = if (beforePurify) "原貌" else "已净化",
            style = Clear.type.caption,
            fontWeight = FontWeight.Bold,
            color = if (beforePurify) c.onWarnSoft else c.accentInk,
            maxLines = 1,
        )
    }
}

/**
 * 拟真手机壳预览框（规范 v2.5.0）：
 * 统一提供顶部状态栏（9:41 + 信号/电量微缩指示）、宿主标题栏、视口内容区、可选底部栏与 Home Indicator，
 * 全部采用 [Clear.colors] 与 [Clear.colors.preview] 语义令牌，消除各仓重复手画手机框与硬编码颜色。
 */
@Composable
fun PhonePreviewFrame(
    modifier: Modifier = Modifier,
    hostTitle: String? = null,
    hostSubtitle: String? = null,
    stageBackground: Color? = null,
    statusTime: String = "9:41",
    topBarActions: (@Composable RowScope.() -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Clear.colors
    val p = c.preview
    val frameShape = Clear.shapes.rounded(24.dp)
    val bg = stageBackground ?: c.ground
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(frameShape)
            .background(bg)
            .border(1.5.dp, p.phoneBezel, frameShape),
    ) {
        // 状态栏（时间 + 微缩信号/电量条）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = statusTime,
                style = Clear.type.micro,
                fontWeight = FontWeight.SemiBold,
                color = c.textSecondary,
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size(width = 10.dp, height = 5.dp).clip(Clear.shapes.pill).background(c.textTertiary.copy(alpha = 0.55f)))
                Box(Modifier.size(width = 14.dp, height = 6.dp).clip(Clear.shapes.rounded(2.dp)).background(c.textSecondary.copy(alpha = 0.7f)))
            }
        }
        if (!hostTitle.isNullOrBlank() || topBarActions != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    if (!hostTitle.isNullOrBlank()) {
                        Text(
                            text = hostTitle,
                            style = Clear.type.itemStrong,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!hostSubtitle.isNullOrBlank()) {
                        Text(
                            text = hostSubtitle,
                            style = Clear.type.micro,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (topBarActions != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        content = topBarActions,
                    )
                }
            }
            ClearDivider(startIndent = 0.dp, endIndent = 0.dp)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
        if (bottomBar != null) {
            ClearDivider(startIndent = 0.dp, endIndent = 0.dp)
            bottomBar()
        }
        // 底部手势指示条
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(92.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(p.homeIndicator),
            )
        }
    }
}

/**
 * 运行态实测证据网格（规范 v2.5.0）：
 * 与示意图模拟视图显式区分，用于展示真实 Hook 命中率、已拦截数、版本校验等运行态证据卡片。
 */
@Composable
fun PreviewEvidenceGrid(
    items: List<PreviewEvidenceItem>,
    modifier: Modifier = Modifier,
    title: String = "实测证据",
    badge: String = "运行态实测",
    columns: Int = 2,
    applyGutter: Boolean = true,
    onItemClick: ((PreviewEvidenceItem) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val c = Clear.colors
    val haptics = Clear.haptics
    val safeCols = columns.coerceIn(1, 3)
    CardSurface(
        modifier = modifier,
        applyGutter = applyGutter,
        paddingHorizontal = 12.dp,
        paddingVertical = 10.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = Clear.type.itemStrong,
                color = c.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badge.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(Clear.shapes.pill)
                        .background(c.infoSoft)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = badge,
                        style = Clear.type.micro,
                        fontWeight = FontWeight.Bold,
                        color = c.onInfoSoft,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.chunked(safeCols).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rowItems.forEach { item ->
                        val shape = Clear.shapes.rounded(10.dp)
                        val toneBg = if (item.healthy) c.okSoft else c.warnSoft
                        val toneFg = if (item.healthy) c.onOkSoft else c.onWarnSoft
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(c.recessed)
                                .border(0.75.dp, c.line, shape)
                                .then(
                                    if (onItemClick != null) {
                                        Modifier.clickable(role = Role.Button) {
                                            haptics.perform(ClearHaptic.TICK)
                                            onItemClick(item)
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = 9.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (item.healthy) c.ok else c.warn),
                                )
                                Text(
                                    text = item.title,
                                    style = Clear.type.caption,
                                    fontWeight = FontWeight.Medium,
                                    color = c.text,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = item.stateLabel,
                                    style = Clear.type.micro,
                                    fontWeight = FontWeight.Bold,
                                    color = toneFg,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .clip(Clear.shapes.pill)
                                        .background(toneBg)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                if (!item.badge.isNullOrBlank()) {
                                    Text(
                                        text = item.badge,
                                        style = Clear.type.micro,
                                        color = c.textTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                text = item.detail,
                                style = Clear.type.micro,
                                color = c.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(safeCols - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 实物预览中的深色媒体舞台（播放器 / 图片预览 / 直播画面等，统一使用 [Clear.colors.preview] 令牌）。 */
@Composable
fun LivePreviewScope.PreviewMediaStage(
    title: String,
    modifier: Modifier = Modifier,
    key: String = "media:$title",
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val p = Clear.colors.preview
    val shape = Clear.shapes.rounded(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.mediaStage)
            .previewPulseRing(key, corner = 10.dp)
            .heightIn(min = 54.dp)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(title, style = Clear.type.caption, color = p.onMediaSecondary)
        content()
    }
}

/**
 * 实物预览中的微缩键盘块（`PreviewBlockStyle.KEYBOARD`，规范 v2.5.0）：
 * 上部支持输入工具栏/候选条热点，下部渲染 3 排微缩键帽与空格/发送键，适配输入法/聊天输入栏预览。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LivePreviewScope.PreviewKeyboardBlock(
    title: String,
    key: String,
    hotspots: List<PreviewHotspot>,
    modifier: Modifier = Modifier,
    onHotspotTap: ((PreviewHotspot) -> Unit)? = null,
    onHotspotLongPress: ((PreviewHotspot) -> Unit)? = null,
) {
    val c = Clear.colors
    val shape = Clear.shapes.rounded(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.recessed)
            .border(1.dp, c.line, shape)
            .previewPulseRing(key, corner = 10.dp)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (title.isNotEmpty()) {
            Text(
                text = title,
                style = Clear.type.caption,
                fontWeight = FontWeight.Medium,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hotspots.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                hotspots.forEach { spot ->
                    PreviewHotspotChip(
                        hotspot = spot,
                        onTap = onHotspotTap?.let { cb -> { cb(spot) } },
                        onLongPress = onHotspotLongPress?.let { cb -> { cb(spot) } },
                    )
                }
            }
        }
        // 微缩三排键帽与底部空格栏
        val keyRows = listOf(10, 9, 7)
        val keyShape = Clear.shapes.rounded(4.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            keyRows.forEach { count ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    repeat(count) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(16.dp)
                                .clip(keyShape)
                                .background(c.surface)
                                .border(0.5.dp, c.line, keyShape),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.weight(1.2f).height(16.dp).clip(keyShape).background(c.muted))
                Box(Modifier.weight(4f).height(16.dp).clip(keyShape).background(c.surface).border(0.5.dp, c.line, keyShape))
                Box(Modifier.weight(1.5f).height(16.dp).clip(keyShape).background(c.accentSoft))
            }
        }
    }
}

/**
 * 实物预览中的微缩列表块（`PreviewBlockStyle.LIST`，规范 v2.5.0）：
 * 以纵向条目形态模拟信息流/设置列表/评论区，支持按条目点击切换、长按说明与原样透视虚线框。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LivePreviewScope.PreviewListBlock(
    title: String,
    key: String,
    hotspots: List<PreviewHotspot>,
    modifier: Modifier = Modifier,
    onHotspotTap: ((PreviewHotspot) -> Unit)? = null,
    onHotspotLongPress: ((PreviewHotspot) -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val shape = Clear.shapes.rounded(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .previewPulseRing(key, corner = 10.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (title.isNotEmpty()) {
            Text(
                text = title,
                style = Clear.type.caption,
                fontWeight = FontWeight.Medium,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        hotspots.forEach { spot ->
            val isContext = spot.effect == PreviewEffect.CONTEXT || !spot.tappable
            val revealedInBefore = showBeforePurify && spot.active && spot.effect == PreviewEffect.HIDE
            val struck = spot.active && spot.effect == PreviewEffect.HIDE && !showBeforePurify
            val added = spot.effect == PreviewEffect.ADD
            val rowShape = Clear.shapes.rounded(7.dp)
            val rowBg = when {
                isContext -> c.muted
                revealedInBefore -> c.warnSoft
                struck -> c.seg
                (added || spot.effect == PreviewEffect.VALUE) && spot.active -> c.accentSoft
                else -> c.recessed
            }
            val rowFg = when {
                isContext -> c.textSecondary
                revealedInBefore -> c.onWarnSoft
                struck || (added && !spot.active) -> c.textDisabled
                (added || spot.effect == PreviewEffect.VALUE) && spot.active -> c.accentInk
                else -> c.text
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(rowShape)
                    .background(rowBg)
                    .then(
                        if (revealedInBefore) {
                            Modifier.drawWithCache {
                                val r = 7.dp.toPx()
                                val cr = CornerRadius(r, r)
                                val stroke = Stroke(
                                    width = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f),
                                )
                                onDrawBehind {
                                    drawRoundRect(color = c.warn, cornerRadius = cr, style = stroke)
                                }
                            }
                        } else {
                            Modifier.border(0.75.dp, if (isContext) Color.Transparent else c.line, rowShape)
                        },
                    )
                    .previewPulseRing(spot.key, corner = 7.dp)
                    .then(
                        if (!isContext && (onHotspotTap != null || onHotspotLongPress != null)) {
                            Modifier.combinedClickable(
                                role = Role.Checkbox,
                                onClick = {
                                    haptics.perform(if (!spot.active) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                                    controller.pulse(spot.key)
                                    onHotspotTap?.invoke(spot)
                                },
                                onLongClick = onHotspotLongPress?.let { lp ->
                                    {
                                        haptics.perform(ClearHaptic.LONG_PRESS)
                                        lp(spot)
                                    }
                                },
                            )
                        } else {
                            Modifier
                        },
                    )
                    .semantics {
                        if (!isContext) {
                            toggleableState = if (spot.active) ToggleableState.On else ToggleableState.Off
                            stateDescription = when {
                                revealedInBefore -> "净化前可见（已配置隐藏）"
                                struck -> "已隐藏"
                                spot.active -> "已开"
                                else -> "未改"
                            }
                        }
                    }
                    .heightIn(min = 30.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(rowFg.copy(alpha = 0.2f)),
                )
                Text(
                    text = if (added && !spot.active) "+ ${spot.label}" else spot.label,
                    style = Clear.type.caption,
                    color = rowFg,
                    textDecoration = if (struck) TextDecoration.LineThrough else null,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when {
                    struck -> Text("已隐藏", style = Clear.type.micro, color = c.danger, maxLines = 1)
                    revealedInBefore -> Text("待去除", style = Clear.type.micro, fontWeight = FontWeight.Bold, color = c.onWarnSoft, maxLines = 1)
                    spot.active && spot.mark != null -> Text(
                        text = spot.mark,
                        style = Clear.type.micro,
                        color = c.accentInk,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(Clear.shapes.rounded(4.dp))
                            .background(c.accentSoft)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

/** 声明式微缩块分发器（规范 v2.5.0）：按 [PreviewBlockStyle] 自动渲染对应宿主结构。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LivePreviewScope.PreviewStyleBlock(
    style: PreviewBlockStyle,
    title: String,
    key: String,
    hotspots: List<PreviewHotspot>,
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    onToggleHide: (() -> Unit)? = null,
    onHotspotTap: ((PreviewHotspot) -> Unit)? = null,
    onHotspotLongPress: ((PreviewHotspot) -> Unit)? = null,
) {
    when (style) {
        PreviewBlockStyle.KEYBOARD -> PreviewKeyboardBlock(
            title = title,
            key = key,
            hotspots = hotspots,
            modifier = modifier,
            onHotspotTap = onHotspotTap,
            onHotspotLongPress = onHotspotLongPress,
        )
        PreviewBlockStyle.LIST -> PreviewListBlock(
            title = title,
            key = key,
            hotspots = hotspots,
            modifier = modifier,
            onHotspotTap = onHotspotTap,
            onHotspotLongPress = onHotspotLongPress,
        )
        PreviewBlockStyle.MEDIA, PreviewBlockStyle.OVERLAY -> PreviewMediaStage(
            title = title,
            key = key,
            modifier = modifier,
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                hotspots.forEach { spot ->
                    val overlaySpot = if (spot.overlay) spot else spot.copy(overlay = true)
                    PreviewHotspotChip(
                        hotspot = overlaySpot,
                        onTap = onHotspotTap?.let { cb -> { cb(spot) } },
                        onLongPress = onHotspotLongPress?.let { cb -> { cb(spot) } },
                    )
                }
            }
        }
        PreviewBlockStyle.TABS, PreviewBlockStyle.ROW -> {
            val c = Clear.colors
            val shape = Clear.shapes.rounded(10.dp)
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (style == PreviewBlockStyle.TABS) c.recessed else c.surface)
                    .border(1.dp, c.line, shape)
                    .previewPulseRing(key, corner = 10.dp)
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (title.isNotEmpty()) {
                    Text(
                        text = title,
                        style = Clear.type.micro,
                        color = c.textSecondary,
                        maxLines = 1,
                    )
                }
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    hotspots.forEach { spot ->
                        PreviewHotspotChip(
                            hotspot = spot,
                            onTap = onHotspotTap?.let { cb -> { cb(spot) } },
                            onLongPress = onHotspotLongPress?.let { cb -> { cb(spot) } },
                        )
                    }
                }
            }
        }
        PreviewBlockStyle.GROUP, PreviewBlockStyle.PLAIN -> PreviewSectionBox(
            title = title,
            key = key,
            modifier = modifier,
            hidden = hidden,
            onToggleHide = onToggleHide,
        ) {
            hotspots.forEach { spot ->
                PreviewHotspotChip(
                    hotspot = spot,
                    onTap = onHotspotTap?.let { cb -> { cb(spot) } },
                    onLongPress = onHotspotLongPress?.let { cb -> { cb(spot) } },
                )
            }
        }
    }
}

/** 实物预览中的分组块（可整块隐藏或包含多个热点芯片）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LivePreviewScope.PreviewSectionBox(
    title: String,
    key: String,
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    onToggleHide: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val effectiveHidden = hidden && !showBeforePurify
    val shape = Clear.shapes.rounded(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (effectiveHidden) c.seg else c.surface)
            .border(1.dp, if (hidden && showBeforePurify) c.warn else c.line, shape)
            .previewPulseRing(key, corner = 10.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (title.isNotEmpty() || onToggleHide != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = Clear.type.caption,
                    fontWeight = FontWeight.Medium,
                    color = if (effectiveHidden) c.textDisabled else c.textSecondary,
                    textDecoration = if (effectiveHidden) TextDecoration.LineThrough else null,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onToggleHide != null) {
                    Text(
                        text = when {
                            hidden && showBeforePurify -> "原存在（已配置隐藏）"
                            hidden -> "整块已隐藏 · 恢复"
                            else -> "整块隐藏"
                        },
                        style = Clear.type.caption,
                        color = if (hidden && showBeforePurify) c.onWarnSoft else c.accentInk,
                        modifier = Modifier
                            .clip(Clear.shapes.rounded(6.dp))
                            .clickable(role = Role.Switch) {
                                haptics.perform(if (!hidden) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                                controller.pulse(key)
                                onToggleHide()
                            }
                            .semantics {
                                toggleableState = if (hidden) ToggleableState.On else ToggleableState.Off
                            }
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
        if (!effectiveHidden) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                content()
            }
        }
    }
}

/** 实物预览中的可交互图块芯片：支持点击切换、长按看详情、零重组脉冲高亮与「净化前原貌」透视高亮。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LivePreviewScope.PreviewHotspotChip(
    hotspot: PreviewHotspot,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val p = c.preview
    val haptics = Clear.haptics
    val overlay = hotspot.overlay
    val isContext = hotspot.effect == PreviewEffect.CONTEXT || !hotspot.tappable
    val revealedInBefore = showBeforePurify && hotspot.active && hotspot.effect == PreviewEffect.HIDE
    val struck = hotspot.active && hotspot.effect == PreviewEffect.HIDE && !showBeforePurify
    val added = hotspot.effect == PreviewEffect.ADD
    val valued = hotspot.effect == PreviewEffect.VALUE && hotspot.active

    val corner = if (overlay) 6.dp else 7.dp
    val shape = Clear.shapes.rounded(corner)

    val bg = when {
        isContext && overlay -> p.overlayChipContext
        isContext -> c.muted
        revealedInBefore -> c.warnSoft
        overlay && struck -> p.overlayChipStruck
        overlay -> p.overlayChip
        struck -> c.seg
        added && hotspot.active -> c.accentSoft
        valued && !overlay -> c.accentSoft
        else -> c.surface
    }
    val fg = when {
        isContext -> if (overlay) p.onOverlayContext else c.textSecondary
        revealedInBefore -> c.onWarnSoft
        overlay -> if (struck) p.onMediaMuted else p.onMedia
        struck || (added && !hotspot.active) -> c.textDisabled
        added || valued -> c.accentInk
        else -> c.text
    }
    val borderColor = when {
        isContext -> Color.Transparent
        revealedInBefore -> c.warn
        added && !hotspot.active -> c.chipBorder
        struck -> c.chipBorder
        overlay -> Color.Transparent
        else -> c.line
    }

    val dashedReveal = if (revealedInBefore) {
        Modifier.drawWithCache {
            val r = corner.toPx()
            val cr = CornerRadius(r, r)
            val stroke = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f),
            )
            onDrawBehind {
                drawRoundRect(
                    color = c.warn,
                    cornerRadius = cr,
                    style = stroke,
                )
            }
        }
    } else {
        Modifier.border(1.dp, borderColor, shape)
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(dashedReveal)
            .previewPulseRing(hotspot.key, corner = corner)
            .then(
                if (!isContext && (onTap != null || onLongPress != null)) {
                    Modifier.combinedClickable(
                        role = Role.Checkbox,
                        onLongClick = {
                            haptics.perform(ClearHaptic.LONG_PRESS)
                            onLongPress?.invoke()
                        },
                        onClick = {
                            haptics.perform(if (!hotspot.active) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                            controller.pulse(hotspot.key)
                            onTap?.invoke()
                        },
                    )
                } else {
                    Modifier
                },
            )
            .semantics {
                if (!isContext) {
                    toggleableState = if (hotspot.active) ToggleableState.On else ToggleableState.Off
                    stateDescription = when {
                        revealedInBefore -> "净化前可见（已配置隐藏）"
                        hotspot.active && hotspot.effect == PreviewEffect.HIDE -> "已隐藏"
                        hotspot.active -> "已开"
                        else -> "未改"
                    }
                }
            }
            .heightIn(min = if (overlay) 26.dp else 30.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (added && !hotspot.active) "+ ${hotspot.label}" else hotspot.label,
            style = Clear.type.caption,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (struck) TextDecoration.LineThrough else null,
        )
        if (struck) {
            Spacer(Modifier.width(4.dp))
            Text("✕", style = Clear.type.caption, color = if (overlay) p.overlayDanger else c.danger)
        } else if (revealedInBefore) {
            Spacer(Modifier.width(4.dp))
            Text("待去除", style = Clear.type.caption, fontWeight = FontWeight.Bold, color = c.onWarnSoft)
        }
        val markText = hotspot.mark
        if (hotspot.active && hotspot.effect == PreviewEffect.MARK && markText != null) {
            Spacer(Modifier.width(4.dp))
            Text(
                markText,
                style = Clear.type.caption,
                color = c.accentInk,
                modifier = Modifier
                    .clip(Clear.shapes.rounded(4.dp))
                    .background(c.accentSoft)
                    .padding(horizontal = 4.dp),
            )
        } else if (!hotspot.active && hotspot.effect == PreviewEffect.MARK && markText != null && hotspot.hintWhenOff) {
            Text(
                " · $markText",
                style = Clear.type.caption,
                color = if (overlay) p.onMediaMuted else c.textDisabled,
                maxLines = 1,
            )
        }
    }
}

/** 预览卡底部的图例说明行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreviewLegendRow(items: List<Pair<String, Color>>, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { (label, dotColor) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.width(7.dp).height(7.dp).clip(Clear.shapes.pill).background(dotColor))
                Text(label, style = Clear.type.caption, color = Clear.colors.textTertiary)
            }
        }
    }
}
