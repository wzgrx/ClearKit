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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 顺序编号排序芯片项（v2.5.0）。 */
@Immutable
data class OrderOption(
    val id: String,
    val label: String,
    val summary: String? = null,
    val hidden: Boolean = false,
)

/** 重排操作类型（v2.5.0）。 */
@Immutable
enum class ReorderOp {
    PIN_TOP,
    MOVE_UP,
    MOVE_DOWN,
}

/** 切换顺序芯片选中态：已存在则移除，否则追加至队尾（纯函数，可 JVM 单测）。 */
fun toggleOrderSelection(current: List<String>, id: String): List<String> =
    if (id in current) current.filterNot { it == id } else current + id

/** 对有序标识列表执行置顶/上移/下移操作（越界或缺失时保持原列表，纯函数可 JVM 单测）。 */
fun applyReorderOp(ids: List<String>, id: String, op: ReorderOp): List<String> {
    val idx = ids.indexOf(id)
    if (idx < 0) return ids
    val mutable = ids.toMutableList()
    when (op) {
        ReorderOp.PIN_TOP -> {
            if (idx == 0) return ids
            mutable.removeAt(idx)
            mutable.add(0, id)
        }
        ReorderOp.MOVE_UP -> {
            if (idx == 0) return ids
            val prev = mutable[idx - 1]
            mutable[idx - 1] = id
            mutable[idx] = prev
        }
        ReorderOp.MOVE_DOWN -> {
            if (idx >= mutable.lastIndex) return ids
            val next = mutable[idx + 1]
            mutable[idx + 1] = id
            mutable[idx] = next
        }
    }
    return mutable
}

/**
 * 顺序编号芯片排序器（v2.5.0）：
 * 点选按顺序编号 `1. 2. 3.`，再点移出，顶部实时展示 `"当前顺序：A → B → C"`，
 * 已排序时提供一键恢复原顺序入口，直接融入 `CardRow` / `ClearCardGroup`。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearOrderChipPicker(
    title: String,
    options: List<OrderOption>,
    selectedOrder: List<String>,
    onOrderChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    divider: Boolean = true,
    resetLabel: String = "恢复原顺序",
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val inCard = LocalInCard.current
    val byId = options.associateBy { it.id }
    val validOrder = selectedOrder.filter { it in byId }
    val idleBg = if (inCard) c.recessed else c.surface
    val chipShape = Clear.shapes.r10

    CardRow(divider) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = CardPadding, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = Clear.type.item,
                    color = c.text,
                    modifier = Modifier.weight(1f),
                )
                if (validOrder.isNotEmpty()) {
                    Text(
                        text = resetLabel,
                        style = Clear.type.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accentInk,
                        modifier = Modifier
                            .clip(Clear.shapes.block)
                            .clickable(role = Role.Button) {
                                haptics.perform(ClearHaptic.CONFIRM)
                                onOrderChange(emptyList())
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            val orderText = if (validOrder.isEmpty()) {
                summary ?: "按点击先后确定顺序"
            } else {
                val chain = validOrder.mapNotNull { byId[it]?.label }.joinToString(" → ")
                "当前顺序：$chain"
            }
            if (orderText.isNotBlank()) {
                Text(
                    text = orderText,
                    style = Clear.type.caption,
                    color = if (validOrder.isNotEmpty()) c.accentInk else c.textSecondary,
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
                        val rank = validOrder.indexOf(option.id)
                        val picked = rank >= 0
                        val displayLabel = if (picked) "${rank + 1}. ${option.label}" else option.label
                        Box(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(if (picked) c.accentSoft else idleBg)
                                .border(1.dp, if (picked) c.accent else c.line, chipShape)
                                .toggleable(
                                    value = picked,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        haptics.perform(if (!picked) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                                        onOrderChange(toggleOrderSelection(validOrder, option.id))
                                    },
                                )
                                .heightIn(min = 36.dp)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .semantics {
                                    contentDescription = option.label
                                    stateDescription = if (picked) "已排第 ${rank + 1} 位" else "未加入自定义顺序"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = displayLabel,
                                style = Clear.type.body,
                                fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                color = when {
                                    picked -> c.accentInk
                                    option.hidden -> c.textDisabled
                                    else -> c.text
                                },
                                textDecoration = if (option.hidden && !picked) TextDecoration.LineThrough else null,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 可排序动作卡片（v2.5.0）：
 * 使用 ClearKit `CardSurface` + `PillButton(style = PillStyle.Text)`（彻底替代原生 `TextButton`），
 * 内置 44dp 触控区、显隐切换、置顶/上移/下移与完整无障碍状态描述。
 */
@Composable
fun ClearReorderableActionCard(
    title: String,
    summary: String?,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    showHideToggle: Boolean = false,
    onToggleHidden: (() -> Unit)? = null,
    onPinTop: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val c = Clear.colors
    val safeTotal = total.coerceAtLeast(1)
    val safeIndex = index.coerceIn(0, safeTotal - 1)
    val canMoveUp = safeIndex > 0
    val canMoveDown = safeIndex < safeTotal - 1

    CardSurface(
        modifier = modifier.semantics {
            stateDescription = buildString {
                append("第 ${safeIndex + 1} / $safeTotal 项")
                if (hidden) append("，已隐藏")
            }
        },
        paddingVertical = 12.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(Clear.shapes.pill)
                    .background(if (hidden) c.muted else c.accentSoft)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${safeIndex + 1}",
                    style = Clear.type.monoCaption,
                    fontWeight = FontWeight.Bold,
                    color = if (hidden) c.textTertiary else c.accentInk,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = Clear.type.item,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hidden) c.textDisabled else c.text,
                    textDecoration = if (hidden) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        style = Clear.type.caption,
                        color = c.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showHideToggle && onToggleHidden != null) {
                PillButton(
                    text = if (hidden) "恢复显示" else "隐藏",
                    onClick = onToggleHidden,
                    style = PillStyle.Text,
                    height = 44.dp,
                )
                Spacer(Modifier.width(2.dp))
            }
            PillButton(
                text = "置顶",
                onClick = onPinTop,
                style = PillStyle.Text,
                enabled = canMoveUp,
                height = 44.dp,
            )
            PillButton(
                text = "上移",
                onClick = onMoveUp,
                style = PillStyle.Text,
                enabled = canMoveUp,
                height = 44.dp,
            )
            PillButton(
                text = "下移",
                onClick = onMoveDown,
                style = PillStyle.Text,
                enabled = canMoveDown,
                height = 44.dp,
            )
        }
    }
}
