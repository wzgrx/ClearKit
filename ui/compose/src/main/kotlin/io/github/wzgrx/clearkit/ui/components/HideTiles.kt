package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 点选隐藏芯片项模型（v2.5.0）。 */
@Immutable
data class HideTileOption(
    val id: String,
    val label: String,
    val locked: Boolean = false,
)

/**
 * 单个“勾选 = 隐藏”语义删除线芯片（v2.5.0）：
 * 隐藏态显示删除线 + 右上角危险色 `✕` 标记（避免用对勾被误读为“保留”）；
 * 锁定态（[locked]）置灰禁用并标注不可隐藏，采用 G² `r10` 圆角与标准无障碍 `ToggleableState`。
 */
@Composable
fun ClearHideTile(
    label: String,
    hidden: Boolean,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    onClick: () -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val inCard = LocalInCard.current
    val shape = Clear.shapes.r10
    val idleBg = if (inCard) c.recessed else c.surface
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(shape)
                .background(if (hidden) c.seg else idleBg)
                .border(1.dp, if (hidden) c.chipBorder else c.line, shape)
                .toggleable(
                    value = hidden,
                    enabled = !locked,
                    role = Role.Checkbox,
                    onValueChange = {
                        haptics.perform(if (!hidden) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                        onClick()
                    },
                )
                .heightIn(min = 36.dp)
                .padding(start = 10.dp, end = if (hidden) 20.dp else 10.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = when {
                        locked -> "不可隐藏"
                        hidden -> "已隐藏"
                        else -> "显示中"
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = Clear.type.body,
                color = if (hidden || locked) c.textDisabled else c.text,
                textDecoration = if (hidden) TextDecoration.LineThrough else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hidden) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 3.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(c.dangerSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ClearIcons.Close,
                    contentDescription = null,
                    tint = c.danger,
                    modifier = Modifier.size(9.dp),
                )
            }
        }
    }
}

/**
 * “点选隐藏”流式删除线芯片组（v2.5.0）：
 * 自动统计隐藏数量并展示状态提示，有隐藏项时在右上角提供一键“全部恢复”动作，直接无缝参与 `CardRow` / `ClearCardGroup`。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearHideTiles(
    title: String,
    options: List<HideTileOption>,
    hiddenIds: Set<String>,
    onToggle: (String) -> Unit,
    onRestoreAll: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    divider: Boolean = true,
    badge: String? = null,
    badgeTone: Tone = Tone.WARN,
    restoreAllText: String = "全部恢复",
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val hiddenCount = options.count { it.id in hiddenIds }
    val restorableCount = options.count { !it.locked && it.id in hiddenIds }
    CardRow(divider) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = CardPadding, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = Clear.type.item,
                        color = c.text,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!badge.isNullOrBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Badge(badge, tone = badgeTone)
                    }
                }
                if (restorableCount > 0) {
                    Text(
                        text = restoreAllText,
                        style = Clear.type.caption,
                        color = c.accentInk,
                        modifier = Modifier
                            .clip(Clear.shapes.block)
                            .clickable(role = Role.Button) {
                                haptics.perform(ClearHaptic.CONFIRM)
                                onRestoreAll()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            val statusLine = listOfNotNull(
                when {
                    options.isEmpty() -> null
                    hiddenCount == 0 -> "全部显示 · 点一下隐藏"
                    else -> "已隐藏 $hiddenCount / ${options.size} · 再点恢复"
                },
                summary?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (statusLine.isNotEmpty()) {
                Text(
                    text = statusLine,
                    style = Clear.type.caption,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (options.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    options.forEach { option ->
                        ClearHideTile(
                            label = option.label,
                            hidden = option.id in hiddenIds,
                            locked = option.locked,
                            onClick = { onToggle(option.id) },
                        )
                    }
                }
            }
        }
    }
}
