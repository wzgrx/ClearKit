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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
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
 * v2.2.0 通过结构版本号 [structureVersion] 感知动态条件显隐与 `divider` 变更，彻底消除首行圆角永久冻结与部分重组误判。
 */
class CardFlow {
    var open: Boolean = false

    internal var structureVersion by mutableIntStateOf(0)
        private set

    private var passVersion = -1
    private var passOpen = false
    private var passSealed = false

    internal fun nextTop(divider: Boolean, version: Int): Boolean {
        if (passVersion != version) {
            passVersion = version
            passOpen = false
            passSealed = false
        }
        val top = !passOpen
        passOpen = divider
        open = divider
        return top
    }

    internal fun closePass(version: Int): Boolean {
        if (passVersion != version) {
            passVersion = version
            passOpen = false
            passSealed = false
        }
        val wasOpen = passOpen
        passOpen = false
        open = false
        return wasOpen
    }

    internal fun markPassSealed(version: Int) {
        if (passVersion == version) passSealed = true
    }

    internal fun isPassSealed(version: Int): Boolean = passVersion == version && passSealed

    internal fun invalidateStructure() {
        passVersion = -1
        passOpen = false
        passSealed = false
        open = false
        structureVersion++
    }
}

val LocalCardFlow = staticCompositionLocalOf { CardFlow() }

/** 已经在卡片的一段里面（里面的输入框、提示不再自己套一层）。 */
val LocalInCard = staticCompositionLocalOf { false }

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

/** 浅色模式下为卡片/分节段提供 0.5dp G² 轻描边，增强暖纸浅底上的白卡边界层次；相邻拼接边自动裁掉不叠双线。 */
internal fun Modifier.lightCardHairline(
    shape: Shape,
    lineColor: Color,
    isDark: Boolean,
    top: Boolean = true,
    bottom: Boolean = true,
): Modifier {
    if (isDark) return this
    if (top && bottom) return this.border(DividerThickness, lineColor, shape)
    return this.drawWithContent {
        drawContent()
        val strokePx = DividerThickness.toPx()
        val insetTop = if (top) 0f else strokePx * 2f
        val insetBottom = if (bottom) size.height else (size.height - strokePx * 2f).coerceAtLeast(insetTop)
        clipRect(left = 0f, top = insetTop, right = size.width, bottom = insetBottom) {
            val outline = shape.createOutline(size, layoutDirection, this)
            drawOutline(outline, color = lineColor, style = Stroke(width = strokePx * 2f))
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
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val enteredAfterSeal = remember(flow) { flow.isPassSealed(rev) }
    val top = remember(flow, rev) { flow.nextTop(divider, rev) }
    var lastDivider by remember(flow) { mutableStateOf(divider) }
    SideEffect {
        if (enteredAfterSeal || lastDivider != divider) {
            lastDivider = divider
            flow.invalidateStructure()
        } else {
            flow.markPassSealed(rev)
        }
    }
    DisposableEffect(flow) {
        onDispose { flow.invalidateStructure() }
    }
    CardSegment(top, !divider) {
        content()
        if (divider) ClearDivider()
    }
}

/** 收口：前面还开着的卡片补一个下圆角的尾巴。独立的块出现前调用。 */
@Composable
fun CloseCard() {
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val wasOpen = remember(flow, rev) { flow.closePass(rev) }
    SideEffect { flow.markPassSealed(rev) }
    if (wasOpen) CardSegment(top = false, bottom = true) { Spacer(Modifier.height(6.dp)) }
}

/** 把自定义内容放进当前卡片（不画分隔线），比如卡片里的说明、chips、进度条。 */
@Composable
fun InCard(last: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val enteredAfterSeal = remember(flow) { flow.isPassSealed(rev) }
    val top = remember(flow, rev) { flow.nextTop(!last, rev) }
    var lastState by remember(flow) { mutableStateOf(last) }
    SideEffect {
        if (enteredAfterSeal || lastState != last) {
            lastState = last
            flow.invalidateStructure()
        } else {
            flow.markPassSealed(rev)
        }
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
                Text(title, style = Clear.type.itemStrong, color = c.text)
                Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
