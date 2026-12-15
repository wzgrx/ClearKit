package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.motion.liquidGlass
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.Radius
import io.github.wzgrx.clearkit.ui.theme.Space

/** 多选框行：点击整行勾选，带分段触觉反馈与无障碍状态播报。 */
@Composable
fun CheckboxRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    divider: Boolean = true,
    enabled: Boolean = true,
    badge: String? = null,
    leading: @Composable (() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val boxShape = Clear.shapes.rounded(6.dp)
    ListRow(
        title = title,
        summary = summary,
        divider = divider,
        enabled = enabled,
        onClick = {
            val next = !checked
            haptics.perform(if (next) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
            onCheckedChange(next)
        },
        role = Role.Checkbox,
        badge = badge,
        leading = leading,
        toggleableState = ToggleableState(checked),
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(boxShape)
                .background(if (checked) c.accent else c.surface)
                .border(2.dp, if (checked) c.accent else c.outline, boxShape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(ClearIcons.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/**
 * 可折叠卡片（Accordion）：适合把低频规则或高级参数收拢为一张可展开卡片，支持 `reduceMotion` 与平滑箭头旋转。
 */
@Composable
fun ExpandableCard(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    icon: ImageVector? = null,
    hue: ClearHue? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    CloseCard()
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    val arrowAngle by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = if (reduce) 0 else ClearMotion.STANDARD),
        label = "expandableArrow",
    )
    val gutter = LocalHorizontalGutter.current
    val cardShape = Clear.shapes.card
    Column(
        modifier = modifier
            .padding(horizontal = gutter)
            .padding(bottom = Space.card)
            .fillMaxWidth()
            .clip(cardShape)
            .background(c.surface)
            .lightCardHairline(cardShape, c.line, c.isDark),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                .clickable(role = Role.Button, onClickLabel = if (expanded) "收起 $title" else "展开 $title") {
                    haptics.perform(ClearHaptic.TICK)
                    onExpandedChange(!expanded)
                }
                .heightIn(min = 56.dp)
                .padding(horizontal = CardPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                if (hue != null) HueTile(icon, hue, 36.dp) else IconTile(icon, 34.dp)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                if (badge != null) {
                    AdaptivePairLayout(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalGap = 6.dp,
                        verticalGap = 4.dp,
                        justifyEnd = false,
                        primary = {
                            Text(title, style = Clear.type.itemStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        secondary = {
                            Badge(badge, Tone.INFO)
                        },
                    )
                } else {
                    Text(title, style = Clear.type.itemStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!subtitle.isNullOrEmpty()) {
                    Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                ClearIcons.Chevron,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = arrowAngle },
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (reduce) fadeIn() else expandVertically() + fadeIn(),
            exit = if (reduce) fadeOut() else shrinkVertically() + fadeOut(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                ClearDivider()
                CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CardPadding, vertical = 12.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

/** 锚点轻量下拉菜单项（v2.5.0 新增 [enabled] 支持单项禁用）。 */
@Immutable
data class SplitMenuAction(
    val label: String,
    val icon: ImageVector? = null,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** 轻量锚点下拉菜单（规范 v2）：不拉起整页底弹层，适合页头更多操作或分组菜单。 */
@Composable
fun ClearDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    items: List<SplitMenuAction>,
    modifier: Modifier = Modifier,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = modifier.border(0.5.dp, c.line, Clear.shapes.small),
        shape = Clear.shapes.small,
        containerColor = c.surfaceElevated,
    ) {
        items.forEach { item ->
            val fg = when {
                !item.enabled -> c.textDisabled
                item.danger -> c.danger
                else -> c.text
            }
            val iconTint = when {
                !item.enabled -> c.textDisabled
                item.danger -> c.danger
                else -> c.textSecondary
            }
            DropdownMenuItem(
                text = { Text(item.label, style = Clear.type.body, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = item.icon?.let { ic ->
                    { Icon(ic, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp)) }
                },
                enabled = item.enabled,
                onClick = {
                    haptics.perform(if (item.danger) ClearHaptic.REJECT else ClearHaptic.TICK)
                    onDismiss()
                    item.onClick()
                },
            )
        }
    }
}

/**
 * 组合分裂按钮（借鉴 Material 3 Expressive `SplitButton`，v2.5.0）：
 * 左侧执行主动作，右侧触发关联菜单，展开时箭头按物理弹簧在绘制层平滑旋转 180° 并支持菜单项禁用态。
 */
@Composable
fun SplitButton(
    text: String,
    onPrimaryClick: () -> Unit,
    menuItems: List<SplitMenuAction>,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: PillStyle = PillStyle.Primary,
    enabled: Boolean = true,
    height: Dp = 44.dp,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    val motion = Clear.motion
    var menuOpen by remember { mutableStateOf(false) }
    val canOpenMenu = enabled && menuItems.isNotEmpty()
    androidx.compose.runtime.LaunchedEffect(canOpenMenu) {
        if (!canOpenMenu) menuOpen = false
    }
    val effectiveMenuOpen = canOpenMenu && menuOpen
    val chevronAngleState = animateFloatAsState(
        targetValue = if (effectiveMenuOpen) 180f else 0f,
        animationSpec = if (reduce) snap() else motion.fastSpatial,
        label = "splitChevronAngle",
    )
    val (bg, fg, borderColor) = when (style) {
        PillStyle.Primary -> Triple(if (enabled) c.accent else c.muted, if (enabled) c.onAccent else c.textDisabled, Color.Transparent)
        PillStyle.Tonal -> Triple(c.accentSoft, if (enabled) c.accentInk else c.textDisabled, Color.Transparent)
        PillStyle.Outline -> Triple(Color.Transparent, if (enabled) c.text else c.textDisabled, if (enabled) c.fieldBorder else c.line)
        PillStyle.Text -> Triple(Color.Transparent, if (enabled) c.accentInk else c.textDisabled, Color.Transparent)
        PillStyle.Danger -> Triple(c.dangerSoft, if (enabled) c.onDangerSoft else c.textDisabled, Color.Transparent)
        is PillStyle.Custom -> if (enabled) Triple(style.bg, style.fg, Color.Transparent) else Triple(c.muted, c.textDisabled, Color.Transparent)
    }
    val leftShape = Clear.shapes.uneven(topStart = height / 2, bottomStart = height / 2, topEnd = 6.dp, bottomEnd = 6.dp)
    val rightShape = Clear.shapes.uneven(topStart = 6.dp, bottomStart = 6.dp, topEnd = height / 2, bottomEnd = height / 2)

    Box(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(min = height)
                    .clip(leftShape)
                    .background(bg)
                    .then(if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, leftShape) else Modifier)
                    .clickable(enabled = enabled, role = Role.Button) {
                        haptics.perform(ClearHaptic.CONFIRM)
                        onPrimaryClick()
                    }
                    .padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(text, style = Clear.type.body, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier
                    .size(width = 42.dp, height = height)
                    .clip(rightShape)
                    .background(bg)
                    .then(if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, rightShape) else Modifier)
                    .clickable(enabled = canOpenMenu, role = Role.Button, onClickLabel = "更多选项") {
                        haptics.perform(ClearHaptic.TICK)
                        menuOpen = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ClearIcons.ChevronDown,
                    contentDescription = "更多选项",
                    tint = fg,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronAngleState.value },
                )
            }
        }
        ClearDropdown(expanded = effectiveMenuOpen, onDismiss = { menuOpen = false }, items = menuItems)
    }
}

/**
 * 悬浮上下文工具栏（借鉴 Material 3 Expressive `FloatingToolbar`）：
 * 采用液态玻璃胶囊（受 `Clear.glass` 控制），适合多选批处理、搜索工具栏、媒体快捷操作。
 */
@Composable
fun FloatingActionBar(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val reduce = Clear.reduceMotion
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reduce) fadeIn() else fadeIn() + slideInVertically { it / 2 },
        exit = if (reduce) fadeOut() else fadeOut() + slideOutVertically { it / 2 },
    ) {
        Row(
            Modifier
                .liquidGlass(Clear.shapes.pill)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

/** 与 ClearKit 主题色与触觉对齐的下拉刷新容器（封装 M3 `PullToRefreshBox`）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClearPullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            haptics.perform(ClearHaptic.TICK)
            onRefresh()
        },
        modifier = modifier,
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = c.surface,
                color = c.accent,
            )
        },
        content = content,
    )
}

/** 共享骨架微光相位通道（v2.5.0）：由 [ClearShimmerGroup] 提供，使整页多行骨架共用单一 `InfiniteTransition`。 */
val LocalClearShimmerPhase = compositionLocalOf<State<Float>?> { null }

/**
 * 骨架微光共享同步容器（v2.5.0）：
 * 仅创建 1 个 `InfiniteTransition` 并向下透传 `State<Float>`，内部所有 [ClearShimmer] / [SkeletonRow]
 * 同步扫光且在绘制期读取，实现 120Hz 零重组、协程数从 N 降至 1。
 */
@Composable
fun ClearShimmerGroup(content: @Composable () -> Unit) {
    if (Clear.reduceMotion || Clear.lowPower || LocalClearShimmerPhase.current != null) {
        content()
        return
    }
    val transition = rememberInfiniteTransition(label = "clearShimmerGroup")
    val phaseState = transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ClearMotion.SHIMMER, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "clearShimmerGroupPhase",
    )
    CompositionLocalProvider(LocalClearShimmerPhase provides phaseState, content = content)
}

/** 120Hz 呼吸微光骨架占位块（v2.5.0 仅在 `onDrawBehind` 读取相位实现零重组，优先复用 [ClearShimmerGroup] 共享相位）。 */
@Composable
fun ClearShimmer(
    modifier: Modifier = Modifier,
    radius: Dp = 10.dp,
) {
    val c = Clear.colors
    val base = c.muted
    val highlight = if (c.isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.65f)
    val shape = Clear.shapes.rounded(radius)
    if (Clear.reduceMotion || Clear.lowPower) {
        Box(modifier.clip(shape).background(base))
        return
    }
    val phaseState = LocalClearShimmerPhase.current ?: run {
        val transition = rememberInfiniteTransition(label = "clearShimmer")
        transition.animateFloat(
            initialValue = -0.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = ClearMotion.SHIMMER, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "clearShimmerPhase",
        )
    }
    Box(
        modifier
            .clip(shape)
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val band = w * 0.90f
                val shimmerBrush = Brush.linearGradient(
                    colors = listOf(Color.Transparent, highlight, Color.Transparent),
                    start = Offset(0f, 0f),
                    end = Offset(band, size.height),
                )
                onDrawBehind {
                    drawRect(base)
                    val offsetX = phaseState.value * w - band * 0.5f
                    translate(left = offsetX) {
                        drawRect(
                            brush = shimmerBrush,
                            size = androidx.compose.ui.geometry.Size(band, size.height),
                        )
                    }
                }
            },
    )
}

/** 卡片内骨架占位行（替代异步读取规则/日志时的单调转圈，自动纳入 [ClearShimmerGroup] 共享单过渡）。 */
@Composable
fun SkeletonRow(divider: Boolean = true, showLeading: Boolean = true) {
    ClearShimmerGroup {
        CardRow(divider) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .padding(horizontal = CardPadding, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showLeading) {
                    ClearShimmer(Modifier.size(36.dp), radius = Radius.icon)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClearShimmer(Modifier.fillMaxWidth(0.55f).height(14.dp), radius = 6.dp)
                    ClearShimmer(Modifier.fillMaxWidth(0.82f).height(11.dp), radius = 5.dp)
                }
                Spacer(Modifier.width(12.dp))
                ClearShimmer(Modifier.size(width = 44.dp, height = 24.dp), radius = 12.dp)
            }
        }
    }
}
