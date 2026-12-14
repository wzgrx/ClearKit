package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.CompactTouchTarget
import io.github.wzgrx.clearkit.ui.theme.Space

/** 流式芯片组单个选项模型（规范 v2.3.0）。 */
@Immutable
data class ChipOption<T>(
    val value: T,
    val label: String,
    val dot: Color? = null,
    val enabled: Boolean = true,
)

/** 计算流式芯片组在折叠态下实际展示数量与是否需要显示「展开更多」胶囊（纯函数，可 JVM 单测）。 */
internal fun resolveChipGroupSlice(
    total: Int,
    maxVisibleItems: Int?,
    expanded: Boolean,
): Pair<Int, Boolean> {
    if (maxVisibleItems == null || maxVisibleItems <= 0 || total <= maxVisibleItems) {
        return total to false
    }
    return if (expanded) total to true else maxVisibleItems to true
}

/**
 * 自适应自动换行流式芯片组（规范 v2.3.0 / v2.6.0）：
 * - 基于 `FlowRow` 自动折行，**绝不出现右缘横向裁切**；
 * - 展开态跨配置变更保留，动态增删单项不意外折叠，展开/收起按钮提供 ≥ 44dp 触控热区与状态语义，并遵循 `Clear.reduceMotion`。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ClearChipGroup(
    options: List<ChipOption<T>>,
    selectedValues: Set<T>,
    onToggle: (T) -> Unit,
    modifier: Modifier = Modifier,
    maxVisibleItems: Int? = null,
    applyGutter: Boolean = false,
    horizontalSpacing: Dp = Space.chip,
    verticalSpacing: Dp = Space.chip,
    expandLabel: String = "展开更多",
    collapseLabel: String = "收起",
) {
    ChipGroupBody(
        options = options,
        isSelected = { it in selectedValues },
        onItemClick = onToggle,
        singleSelect = false,
        modifier = modifier,
        maxVisibleItems = maxVisibleItems,
        applyGutter = applyGutter,
        horizontalSpacing = horizontalSpacing,
        verticalSpacing = verticalSpacing,
        expandLabel = expandLabel,
        collapseLabel = collapseLabel,
    )
}

/** 单选版流式芯片组快捷封装（规范 v2.3.0 / v2.6.0，提供标准单选组 `selectableGroup` 与 `Role.RadioButton` 无障碍语义）。 */
@Composable
fun <T> ClearSingleChipGroup(
    options: List<ChipOption<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    maxVisibleItems: Int? = null,
    applyGutter: Boolean = false,
) {
    ChipGroupBody(
        options = options,
        isSelected = { selected != null && it == selected },
        onItemClick = onSelect,
        singleSelect = true,
        modifier = modifier,
        maxVisibleItems = maxVisibleItems,
        applyGutter = applyGutter,
        horizontalSpacing = Space.chip,
        verticalSpacing = Space.chip,
        expandLabel = "展开更多",
        collapseLabel = "收起",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipGroupBody(
    options: List<ChipOption<T>>,
    isSelected: (T) -> Boolean,
    onItemClick: (T) -> Unit,
    singleSelect: Boolean,
    modifier: Modifier,
    maxVisibleItems: Int?,
    applyGutter: Boolean,
    horizontalSpacing: Dp,
    verticalSpacing: Dp,
    expandLabel: String,
    collapseLabel: String,
) {
    if (options.isEmpty()) return
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    var expanded by rememberSaveable(maxVisibleItems) { mutableStateOf(false) }
    LaunchedEffect(options.size, maxVisibleItems) {
        if (maxVisibleItems == null || maxVisibleItems <= 0 || options.size <= maxVisibleItems) {
            expanded = false
        }
    }
    val (visibleCount, showToggle) = resolveChipGroupSlice(options.size, maxVisibleItems, expanded)
    val hiddenCount = (options.size - visibleCount).coerceAtLeast(0)

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = gutter)
            .then(if (singleSelect) Modifier.selectableGroup() else Modifier)
            .then(if (reduce) Modifier else Modifier.animateContentSize()),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
    ) {
        options.take(visibleCount).forEach { opt ->
            val selected = isSelected(opt.value)
            if (singleSelect) {
                SingleRadioChip(
                    label = opt.label,
                    selected = selected,
                    dot = opt.dot,
                    enabled = opt.enabled,
                    onClick = { onItemClick(opt.value) },
                )
            } else {
                ClearChip(
                    label = opt.label,
                    selected = selected,
                    dot = opt.dot,
                    enabled = opt.enabled,
                    onClick = { onItemClick(opt.value) },
                )
            }
        }
        if (showToggle) {
            val shape = Clear.shapes.r10
            val toggleText = if (expanded) collapseLabel else "$expandLabel (+$hiddenCount)"
            Row(
                modifier = Modifier
                    .heightIn(min = CompactTouchTarget)
                    .clip(shape)
                    .background(c.muted)
                    .border(1.dp, c.line, shape)
                    .semantics {
                        stateDescription = if (expanded) "已展开" else "已折叠，还有 $hiddenCount 项"
                    }
                    .clickable(role = Role.Button) {
                        haptics.perform(ClearHaptic.TICK)
                        expanded = !expanded
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = toggleText,
                    style = Clear.type.label,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SingleRadioChip(
    label: String,
    selected: Boolean,
    dot: Color?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val inCard = LocalInCard.current
    val shape = Clear.shapes.rounded(10.dp)
    val idleBg = if (inCard) c.recessed else c.surface
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) c.accentSoft else idleBg)
            .then(if (selected) Modifier else Modifier.border(1.dp, if (enabled) c.chipBorder else c.line, shape))
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = {
                    if (!selected) haptics.perform(ClearHaptic.TICK)
                    onClick()
                },
            )
            .padding(start = if (selected) 8.dp else 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(ClearIcons.Check, contentDescription = null, tint = if (enabled) c.accentInk else c.textDisabled, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = Clear.type.body,
            color = when {
                !enabled -> c.textDisabled
                selected -> c.accentInk
                else -> c.text
            },
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
