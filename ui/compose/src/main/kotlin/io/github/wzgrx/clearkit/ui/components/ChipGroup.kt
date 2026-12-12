package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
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
 * 自适应自动换行流式芯片组（规范 v2.3.0）：
 * - 基于 `FlowRow` 自动折行，**绝不出现右缘横向裁切**；
 * - 支持单选/多选、可选数量上限折叠与「展开更多 / 收起」切换、自动尊重 [LocalHorizontalGutter]。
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
    if (options.isEmpty()) return
    val c = Clear.colors
    val haptics = Clear.haptics
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    var expanded by remember(options.size, maxVisibleItems) { mutableStateOf(false) }
    val (visibleCount, showToggle) = resolveChipGroupSlice(options.size, maxVisibleItems, expanded)
    val hiddenCount = (options.size - visibleCount).coerceAtLeast(0)

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = gutter),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
    ) {
        options.take(visibleCount).forEach { opt ->
            ClearChip(
                label = opt.label,
                selected = opt.value in selectedValues,
                dot = opt.dot,
                enabled = opt.enabled,
                onClick = { onToggle(opt.value) },
            )
        }
        if (showToggle) {
            val shape = Clear.shapes.r10
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clip(shape)
                    .background(c.muted)
                    .border(1.dp, c.line, shape)
                    .clickable(role = Role.Button) {
                        haptics.perform(ClearHaptic.TICK)
                        expanded = !expanded
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (expanded) collapseLabel else "$expandLabel (+$hiddenCount)",
                    style = Clear.type.label,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accentInk,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 单选版流式芯片组快捷封装（规范 v2.3.0）。 */
@Composable
fun <T> ClearSingleChipGroup(
    options: List<ChipOption<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    maxVisibleItems: Int? = null,
    applyGutter: Boolean = false,
) {
    ClearChipGroup(
        options = options,
        selectedValues = if (selected != null) setOf(selected) else emptySet(),
        onToggle = onSelect,
        modifier = modifier,
        maxVisibleItems = maxVisibleItems,
        applyGutter = applyGutter,
    )
}
