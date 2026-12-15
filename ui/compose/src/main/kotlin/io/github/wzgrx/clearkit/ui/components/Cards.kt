package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.DividerThickness
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import io.github.wzgrx.clearkit.ui.theme.Space

/**
 * 卡片的拼接状态：页面里一串行（开关行、导航行……）按出现顺序拼成一张卡片。
 * 分组标题打开一张卡片，`divider = false` 的行把它收口；独立的块（提示条、摘要卡）出现前先收口。
 * v2.2.0 通过结构版本号 [structureVersion] 感知动态条件显隐与 `divider` 变更；
 * v2.2.1 新增 [initialOpen] 并在首个 pass 开始前同步尊重外部写入的 [open]，兼容历史虚拟化行流写法。
 */
@Stable
class CardFlow(private var initialOpen: Boolean = false) {
    private var openField: Boolean = initialOpen

    var open: Boolean
        get() = openField
        set(value) {
            openField = value
            if (passVersion == -1) {
                initialOpen = value
            }
        }

    internal var structureVersion by mutableIntStateOf(0)
        private set

    private var passVersion = -1
    private var passOpen = initialOpen
    private var passSealed = false
    private var passOrdinal = 0
    private var sideEffectSnapshotId = Long.MIN_VALUE
    private var sideEffectLastOrdinal = -1

    internal fun nextTop(divider: Boolean, version: Int): Boolean {
        if (passVersion != version) {
            passVersion = version
            passOpen = initialOpen
            passSealed = false
            passOrdinal = 0
        }
        val top = !passOpen
        passOpen = divider
        openField = divider
        passOrdinal++
        return top
    }

    internal fun currentPassOrdinal(): Int = (passOrdinal - 1).coerceAtLeast(0)

    internal fun closePass(version: Int): Boolean {
        if (passVersion != version) {
            passVersion = version
            passOpen = initialOpen
            passSealed = false
            passOrdinal = 0
        }
        val wasOpen = passOpen
        passOpen = false
        openField = false
        passOrdinal++
        return wasOpen
    }

    internal fun checkSideEffectOrder(version: Int, ordinal: Int): Boolean {
        if (ordinal < 0 || structureVersion != version) return false
        val snapId = Snapshot.current.snapshotId
        if (snapId != sideEffectSnapshotId) {
            sideEffectSnapshotId = snapId
            sideEffectLastOrdinal = ordinal
            return false
        }
        if (ordinal <= sideEffectLastOrdinal) {
            invalidateStructureIfAt(version)
            return true
        }
        sideEffectLastOrdinal = ordinal
        return false
    }

    internal fun markPassSealed(version: Int) {
        if (passVersion == version) passSealed = true
    }

    internal fun isPassSealed(version: Int): Boolean = passVersion == version && passSealed

    internal fun invalidateStructure() {
        passVersion = -1
        passOpen = initialOpen
        passSealed = false
        passOrdinal = 0
        sideEffectLastOrdinal = -1
        openField = initialOpen
        structureVersion++
    }

    internal fun invalidateStructureIfAt(version: Int) {
        if (structureVersion == version) {
            invalidateStructure()
        }
    }
}

/** 卡片行在 [LocalInCard] 容器内的短路策略（纯函数，便于 JVM 单测验证零副作用与单分割线契约）。 */
internal data class CardRowPlan(val bypassCardFlow: Boolean, val drawInnerDivider: Boolean)

internal fun resolveCardRowPlan(inCard: Boolean, divider: Boolean): CardRowPlan =
    CardRowPlan(bypassCardFlow = inCard, drawInnerDivider = divider)

/** 单行在 [CardFlow] 中的副作用状态机（CK28-09 稳定态重构）：全部状态由 Compose Snapshot State 承载，仅在 SideEffect 提交。 */
@Stable
internal class CardFlowRowState(
    initialDivider: Boolean,
    enteredAfterSeal: Boolean,
) {
    var needsRevalidate by mutableStateOf(enteredAfterSeal)
        private set
    var lastDivider by mutableStateOf(initialDivider)
        private set
    var lastOrdinal by mutableIntStateOf(-1)
        private set

    internal fun recordOrdinal(ordinal: Int) {
        if (lastOrdinal != ordinal) {
            lastOrdinal = ordinal
        }
    }

    fun commitSideEffect(flow: CardFlow, version: Int, divider: Boolean): Boolean {
        if (needsRevalidate || lastDivider != divider) {
            needsRevalidate = false
            lastDivider = divider
            flow.invalidateStructureIfAt(version)
            return true
        }
        if (flow.checkSideEffectOrder(version, lastOrdinal)) {
            return true
        }
        flow.markPassSealed(version)
        return false
    }
}

val LocalCardFlow = staticCompositionLocalOf { CardFlow() }

/** 已经在卡片的一段里面（里面的输入框、提示不再自己套一层）。 */
val LocalInCard = staticCompositionLocalOf { false }

/** 在 [ClearCardGroup] / `clearCardItems` 等声明式分组容器内自动接管行间分割线，防止内部行重复绘制双分割线。 */
internal val LocalSuppressRowDivider = staticCompositionLocalOf { false }

/**
 * 当前容器应使用的页面水平外边距（默认 [PageGutter] = 16dp）。
 * 弹层内容区（`ClearSheet`）与卡片容器（`Card` / `CardSurface` / `ClearDialog`）内自动置为 `0.dp`，
 * 彻底根治 `Notice` / `Card` / `Segmented` / `EmptyState` 在弹层或卡片内叠加 32dp 双倍边距。
 */
val LocalHorizontalGutter = compositionLocalOf { PageGutter }

/**
 * 分组标题要不要画：模块的“示意图”视图里列表大多收起时为 true，标题不出，剩下的行接在一起。
 * 由页面骨架提供。
 */
val LocalHideSectionLabels = staticCompositionLocalOf { false }

/** 浅色模式下为卡片/分节段提供 0.5dp G² 轻描边，增强暖纸浅底上的白卡边界层次；相邻拼接边无缝衔接且不叠双线。 */
internal fun Modifier.lightCardHairline(
    shape: Shape,
    lineColor: Color,
    isDark: Boolean,
    top: Boolean = true,
    bottom: Boolean = true,
): Modifier {
    if (isDark) return this
    if (top && bottom) return this.border(DividerThickness, lineColor, shape)
    return this.drawWithCache {
        val strokePx = DividerThickness.toPx()
        val insetTop = if (top) 0f else strokePx
        val insetBottom = if (bottom) size.height else (size.height - strokePx).coerceAtLeast(insetTop)
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = Stroke(width = strokePx * 2f)
        val capH = strokePx.coerceAtMost(size.height)
        val capBottomY = (size.height - capH).coerceAtLeast(0f)
        val drawCaps = size.width >= strokePx * 2f
        onDrawWithContent {
            drawContent()
            clipRect(left = 0f, top = insetTop, right = size.width, bottom = insetBottom) {
                drawOutline(outline, color = lineColor, style = stroke)
            }
            // 补齐拼接边左右外框 0.5dp 竖向端点，消除行缝左右侧边微断口且绝不绘制横向接缝双线
            if (!top && drawCaps) {
                drawRect(color = lineColor, topLeft = Offset.Zero, size = Size(strokePx, capH))
                drawRect(color = lineColor, topLeft = Offset(size.width - strokePx, 0f), size = Size(strokePx, capH))
            }
            if (!bottom && drawCaps) {
                drawRect(color = lineColor, topLeft = Offset(0f, capBottomY), size = Size(strokePx, capH))
                drawRect(color = lineColor, topLeft = Offset(size.width - strokePx, capBottomY), size = Size(strokePx, capH))
            }
        }
    }
}

/** 卡片的一段：[top] 时上边是 G² 连续圆角，[bottom] 时下边是 G² 连续圆角；已在卡片/弹层白卡内时直接平铺防双层套壳。 */
@Composable
fun CardSegment(top: Boolean, bottom: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (LocalInCard.current) {
        Column(Modifier.fillMaxWidth(), content = content)
        return
    }
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    val shape = Clear.shapes.cardSegment(top, bottom)
    Column(
        Modifier
            .padding(horizontal = gutter)
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .lightCardHairline(shape, c.line, c.isDark, top = top, bottom = bottom),
    ) {
        CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
            content()
        }
    }
    if (bottom) Spacer(Modifier.height(Space.card))
}

/** 一行放进当前卡片：自动判断首行（上圆角），[divider] 为 false 时收口（下圆角）。 */
@Composable
fun CardRow(divider: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val plan = resolveCardRowPlan(inCard = LocalInCard.current, divider = divider)
    if (plan.bypassCardFlow) {
        val drawDivider = plan.drawInnerDivider && !LocalSuppressRowDivider.current
        Column(Modifier.fillMaxWidth()) {
            content()
            if (drawDivider) ClearDivider()
        }
        return
    }
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val rowState = remember(flow) { CardFlowRowState(initialDivider = divider, enteredAfterSeal = flow.isPassSealed(rev)) }
    val (top, candidateOrdinal) = remember(flow, rev) {
        val result = flow.nextTop(divider, rev)
        result to flow.currentPassOrdinal()
    }
    SideEffect {
        rowState.recordOrdinal(candidateOrdinal)
        rowState.commitSideEffect(flow, rev, divider)
    }
    DisposableEffect(flow) {
        onDispose { flow.invalidateStructure() }
    }
    CardSegment(top, !divider) {
        content()
        if (divider) ClearDivider()
    }
}

/** 收口：前面还开着的卡片补一个下圆角的尾巴。独立的块出现前调用；条件显隐时纳入结构失效机制避免残留旧圆角。 */
@Composable
fun CloseCard() {
    if (LocalInCard.current) return
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val closeState = remember(flow) { CardFlowRowState(initialDivider = false, enteredAfterSeal = flow.isPassSealed(rev)) }
    val (wasOpen, candidateOrdinal) = remember(flow, rev) {
        val result = flow.closePass(rev)
        result to flow.currentPassOrdinal()
    }
    SideEffect {
        closeState.recordOrdinal(candidateOrdinal)
        closeState.commitSideEffect(flow, rev, divider = false)
    }
    DisposableEffect(flow) {
        onDispose { flow.invalidateStructure() }
    }
    if (wasOpen) CardSegment(top = false, bottom = true) { Spacer(Modifier.height(6.dp)) }
}

/** 把自定义内容放进当前卡片（不画分隔线），比如卡片里的说明、chips、进度条。 */
@Composable
fun InCard(last: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    if (LocalInCard.current) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CardPadding, vertical = 10.dp), content = content)
        return
    }
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val rowState = remember(flow) { CardFlowRowState(initialDivider = !last, enteredAfterSeal = flow.isPassSealed(rev)) }
    val (top, candidateOrdinal) = remember(flow, rev) {
        val result = flow.nextTop(!last, rev)
        result to flow.currentPassOrdinal()
    }
    SideEffect {
        rowState.recordOrdinal(candidateOrdinal)
        rowState.commitSideEffect(flow, rev, !last)
    }
    DisposableEffect(flow) {
        onDispose { flow.invalidateStructure() }
    }
    CardSegment(top, last) { Column(Modifier.fillMaxWidth().padding(horizontal = CardPadding, vertical = 10.dp), content = content) }
}

/**
 * 分组标题（规范 v1）：写在卡片外、左上方的一行小字，下面的行拼成一张新卡片。
 * 示意图视图里列表收起时（[LocalHideSectionLabels]）不画，剩下的行接在一起。
 */
@Composable
fun SectionLabel(text: String, action: String? = null, onAction: (() -> Unit)? = null, always: Boolean = false) {
    if (LocalHideSectionLabels.current && !always) return
    CloseCard()
    val gutter = LocalHorizontalGutter.current
    val labelStart = if (gutter > 0.dp) gutter + 4.dp else 2.dp
    if (action == null || onAction == null) {
        Text(text, style = Clear.type.label, color = Clear.colors.textSecondary, modifier = Modifier.padding(horizontal = labelStart).padding(top = 2.dp, bottom = 8.dp))
        return
    }
    // 右边带一个文字动作（“清除记录”“全部”）
    Row(
        Modifier.fillMaxWidth().padding(start = labelStart, end = (gutter - 4.dp).coerceAtLeast(0.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Clear.type.label, color = Clear.colors.textSecondary, modifier = Modifier.weight(1f).padding(top = 2.dp, bottom = 8.dp))
        Box(
            Modifier
                .heightIn(min = 36.dp)
                .clip(Clear.shapes.block)
                .clickable(role = Role.Button, onClick = onAction)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(action, style = Clear.type.label, color = Clear.colors.accentInk)
        }
    }
}

/** 卡片外的分组标题（首页“常用开关”这类）：一行字，下面接独立的块。 */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    CloseCard()
    val gutter = LocalHorizontalGutter.current
    val labelStart = if (gutter > 0.dp) gutter + 4.dp else 2.dp
    Text(text, style = Clear.type.label, color = Clear.colors.textSecondary, modifier = modifier.padding(horizontal = labelStart).padding(top = 4.dp, bottom = 8.dp))
}

/** 页面顶部的摘要卡：小标签、大标题、一句说明（强调浅底）。 */
@Composable
fun SummaryCard(label: String, title: String, body: String, modifier: Modifier = Modifier) {
    CloseCard()
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    Column(
        modifier.padding(horizontal = gutter).padding(bottom = Space.card).fillMaxWidth().clip(Clear.shapes.hero).background(c.accentSoft)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text(label, style = Clear.type.caption, color = c.accentInk)
        Spacer(Modifier.height(4.dp))
        Text(title, style = Clear.type.section, color = c.text)
        Spacer(Modifier.height(4.dp))
        Text(body, style = Clear.type.body, color = c.textSecondary)
    }
}

/** 独立的一张卡片（不参与拼接）：首页、我的这些页上的块。v2.2.0 自动提供 [LocalInCard] 与 [LocalHorizontalGutter] = 0dp 防止嵌套双边距与套壳。 */
@Composable
fun Card(modifier: Modifier = Modifier, padding: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    CloseCard()
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    val shape = Clear.shapes.card
    Column(
        modifier
            .padding(horizontal = gutter)
            .padding(bottom = Space.card)
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .lightCardHairline(shape, c.line, c.isDark)
            .then(if (padding) Modifier.padding(horizontal = CardPadding, vertical = 14.dp) else Modifier),
    ) {
        CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
            content()
        }
    }
}

/**
 * 入口卡（“我的”里的记录、足迹）：强调浅底的图标、标题、一句说明和箭头，整张可点；下面可放缩略图、计数小块（[CountChip]）。
 */
@Composable
fun EntryCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit = {}) {
    CloseCard()
    val c = Clear.colors
    val s = Clear.shapes
    val gutter = LocalHorizontalGutter.current
    Column(
        Modifier
            .padding(horizontal = gutter)
            .padding(bottom = Space.card)
            .fillMaxWidth()
            .clip(s.card)
            .background(c.surface)
            .lightCardHairline(s.card, c.line, c.isDark)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(s.icon).background(c.accentSoft), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = c.accentInk, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Clear.type.itemStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Icon(ClearIcons.Chevron, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
        }
        CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
            content()
        }
    }
}

/** 计数小块：浅灰胶囊里“名字 数字”，点了去对应的页。 */
@Composable
fun CountChip(label: String, count: String, onClick: () -> Unit) {
    val c = Clear.colors
    Row(
        Modifier.heightIn(min = 36.dp).clip(Clear.shapes.pill).background(c.muted).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = Clear.type.label, color = c.text)
        Text(count, style = Clear.type.label, color = c.textSecondary)
    }
}

/**
 * 一页的摘要（规范 v1 “设置页”）：“已开 30 / 35”和一句说明（改过默认值几项、几项要重开），右边可放一两个按钮（“全部打开”“撤销”）。
 */
@Composable
fun PageSummary(title: String, detail: String?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    CloseCard()
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    val shape = Clear.shapes.card
    Row(
        modifier
            .padding(horizontal = gutter)
            .padding(bottom = Space.card)
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .lightCardHairline(shape, c.line, c.isDark)
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Clear.type.itemStrong, color = c.text)
            if (!detail.isNullOrEmpty()) Text(detail, style = Clear.type.caption, color = c.textSecondary)
        }
        actions()
    }
}

/** 页脚留白（列表最后一行和底部按钮之间）。 */
@Composable
fun ColumnScope.PageEnd() {
    CloseCard()
    Spacer(Modifier.height(24.dp))
}

/** 计算声明式 [ClearCardGroup] 每个子项下方是否绘制分割线（纯函数，末项恒不画线，便于 JVM 单测）。 */
internal fun resolveClearCardGroupDividers(showDividerFlags: List<Boolean>): List<Boolean> {
    if (showDividerFlags.isEmpty()) return emptyList()
    return showDividerFlags.mapIndexed { idx, want -> want && idx < showDividerFlags.lastIndex }
}

/**
 * 声明式分组卡片 [ClearCardGroup] 的子项构建作用域（规范 v2.3.0）：
 * 支持任意 `if` 条件显隐与循环动态拼装，零 `SideEffect`、零二次重组、自动管理单条 `ClearDivider`。
 */
@Stable
class ClearCardGroupScope internal constructor() {
    @Immutable
    internal data class Entry(
        val key: Any?,
        val showDivider: Boolean,
        val content: @Composable ColumnScope.() -> Unit,
    )

    internal val entries = ArrayList<Entry>()

    /** 添加一个分组行/子块；相邻可见项之间自动插入单条 [ClearDivider]，末项自动收口不画线。 */
    fun item(
        key: Any? = null,
        showDivider: Boolean = true,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        entries.add(Entry(key = key, showDivider = showDivider, content = content))
    }

    /** 批量添加分组子项。 */
    fun <T> items(
        items: List<T>,
        key: ((T) -> Any)? = null,
        showDivider: Boolean = true,
        itemContent: @Composable ColumnScope.(T) -> Unit,
    ) {
        items.forEach { element ->
            item(key = key?.invoke(element), showDivider = showDivider) {
                itemContent(element)
            }
        }
    }

    /** 批量添加带索引的分组子项。 */
    fun <T> itemsIndexed(
        items: List<T>,
        key: ((Int, T) -> Any)? = null,
        showDivider: Boolean = true,
        itemContent: @Composable ColumnScope.(Int, T) -> Unit,
    ) {
        items.forEachIndexed { index, element ->
            item(key = key?.invoke(index, element), showDivider = showDivider) {
                itemContent(index, element)
            }
        }
    }
}

/**
 * 声明式分组卡片容器（规范 v2.3.0，无痛替代隐式 `CardFlow`）：
 * - 外层整张 G² 20dp 圆角卡片（含浅色 0.5dp 描边），直接提供 `LocalInCard = true`、`LocalHorizontalGutter = 0.dp`
 *   并接管行间分割线，内部直接放 `SwitchRow` / `NavRow` / `PickerRow` / `SliderRow` / `ValueRow` 无需手传 `divider = false`；
 * - 可选顶部 [title] + [action]/[onAction] 及卡片下方说明 [footer]；
 * - 零 `SideEffect`、零 `CardFlow` 二次重组，任意 `if` 条件增删行首帧即呈正确圆角与单分割线；与旧 `CardFlow` 100% 共存。
 */
@Composable
fun ClearCardGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    footer: String? = null,
    alwaysShowTitle: Boolean = false,
    dividerStartIndent: Dp = CardPadding,
    applyGutter: Boolean = true,
    content: ClearCardGroupScope.() -> Unit,
) {
    val scope = ClearCardGroupScope().apply(content)
    if (scope.entries.isEmpty()) return

    CloseCard()
    val c = Clear.colors
    val shape = Clear.shapes.card
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    val showHeader = !title.isNullOrEmpty() && (!LocalHideSectionLabels.current || alwaysShowTitle)
    val labelStart = if (gutter > 0.dp) gutter + 4.dp else 2.dp
    val dividers = resolveClearCardGroupDividers(scope.entries.map { it.showDivider })

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = Space.card),
    ) {
        if (showHeader) {
            if (action == null || onAction == null) {
                Text(
                    text = title,
                    style = Clear.type.label,
                    color = c.textSecondary,
                    modifier = Modifier
                        .padding(horizontal = labelStart)
                        .padding(top = 2.dp, bottom = 8.dp),
                )
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = labelStart, end = (gutter - 4.dp).coerceAtLeast(0.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = Clear.type.label,
                        color = c.textSecondary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = 2.dp, bottom = 8.dp),
                    )
                    Box(
                        Modifier
                            .heightIn(min = 36.dp)
                            .clip(Clear.shapes.block)
                            .clickable(role = Role.Button, onClick = onAction)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(action, style = Clear.type.label, color = c.accentInk)
                    }
                }
            }
        }
        Column(
            Modifier
                .padding(horizontal = gutter)
                .fillMaxWidth()
                .clip(shape)
                .background(c.surface)
                .lightCardHairline(shape, c.line, c.isDark),
        ) {
            CompositionLocalProvider(
                LocalInCard provides true,
                LocalHorizontalGutter provides 0.dp,
                LocalSuppressRowDivider provides true,
            ) {
                scope.entries.forEachIndexed { idx, entry ->
                    val contentBlock: @Composable () -> Unit = {
                        entry.content(this)
                        if (dividers[idx]) {
                            ClearDivider(startIndent = dividerStartIndent)
                        }
                    }
                    if (entry.key != null) {
                        key(entry.key) { contentBlock() }
                    } else {
                        contentBlock()
                    }
                }
            }
        }
        if (!footer.isNullOrEmpty()) {
            Text(
                text = footer,
                style = Clear.type.caption,
                color = c.textTertiary,
                modifier = Modifier
                    .padding(horizontal = labelStart)
                    .padding(top = 6.dp),
            )
        }
    }
}
