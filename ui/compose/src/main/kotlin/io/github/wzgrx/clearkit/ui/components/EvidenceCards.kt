package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 差异高亮文本段（用于 [ClearDiffHighlightCard] 展示链接参数净化、文本替换或规则前后变化）。 */
@Immutable
data class DiffTextSegment(
    val text: String,
    val removed: Boolean = false,
    val added: Boolean = false,
)

/** 生效证据比例条目（用于 [ClearEvidenceBarCard] 展示分类拦截/净化统计）。 */
@Immutable
data class EvidenceBarItem(
    val label: String,
    val count: Long,
    val valueText: String = count.toString(),
    val tint: Color? = null,
)

/** 时间线步骤项（用于 [ClearTimelineCard] 展示适配/诊断/处理链路）。 */
@Immutable
data class TimelineStep(
    val title: String,
    val detail: String,
    val emphasized: Boolean = false,
    val badge: String? = null,
)

/** 归一化证据比例条（过滤非正项、按 [maxItems] 截断并相对最大值计算 `[0f, 1f]` 比例，纯函数可 JVM 单测）。 */
internal fun computeEvidenceBarRatios(
    items: List<EvidenceBarItem>,
    maxItems: Int = 6,
): List<Pair<EvidenceBarItem, Float>> {
    val limit = maxItems.coerceAtLeast(1)
    val visible = items.filter { it.count > 0L }.take(limit)
    if (visible.isEmpty()) return emptyList()
    val maxCount = visible.maxOf { it.count }.coerceAtLeast(1L).toFloat()
    return visible.map { item -> item to (item.count.toFloat() / maxCount).coerceIn(0f, 1f) }
}

/**
 * 内联差异高亮卡（v2.5.0）：
 * - [active] 为 true 时，`removed` 段以 `danger` + 删除线展示，`added` 段以 `ok` 高亮；
 * - [active] 为 false 时弱化差异段以体现未启用前的原貌；
 * - 内嵌代码/链接表面统一采用 `Clear.colors.codeSurface` + G² `r10` 圆角。
 */
@Composable
fun ClearDiffHighlightCard(
    title: String,
    segments: List<DiffTextSegment>,
    active: Boolean,
    caption: String,
    modifier: Modifier = Modifier,
    activeCaption: String? = null,
) {
    val c = Clear.colors
    val codeShape = Clear.shapes.r10
    val resolvedCaption = if (active && !activeCaption.isNullOrBlank()) activeCaption else caption
    val annotated = buildAnnotatedString {
        segments.forEach { seg ->
            val style = when {
                seg.removed && active -> SpanStyle(
                    color = c.danger,
                    textDecoration = TextDecoration.LineThrough,
                    fontWeight = FontWeight.Medium,
                )
                seg.added && active -> SpanStyle(
                    color = c.ok,
                    fontWeight = FontWeight.SemiBold,
                )
                seg.removed || seg.added -> SpanStyle(color = c.textDisabled)
                else -> SpanStyle(color = c.codeText)
            }
            withStyle(style) {
                append(seg.text)
            }
        }
    }
    CardSurface(modifier = modifier, applyGutter = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = Clear.type.item,
                fontWeight = FontWeight.SemiBold,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Badge(
                text = if (active) "已生效" else "原貌",
                tone = if (active) Tone.OK else Tone.INFO,
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(codeShape)
                .background(c.codeSurface)
                .border(0.5.dp, c.codeBorder, codeShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            androidx.compose.material3.Text(
                text = annotated,
                style = Clear.type.mono,
            )
        }
        if (resolvedCaption.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = resolvedCaption,
                style = Clear.type.caption,
                color = c.textSecondary,
            )
        }
    }
}

/**
 * 净化前后对照卡（v2.5.0）：
 * 上下或双态直观展示“净化前 / 净化后”文本或链接形态，严格采用 `CardSurface` 与 G² 圆角，无硬编码色值。
 */
@Composable
fun ClearBeforeAfterCard(
    title: String,
    beforeText: String,
    afterText: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    beforeLabel: String = "净化前",
    afterLabel: String = "净化后",
    caption: String? = null,
    activeCaption: String? = null,
) {
    val c = Clear.colors
    val boxShape = Clear.shapes.r10
    val resolvedCaption = if (active && !activeCaption.isNullOrBlank()) activeCaption else caption
    CardSurface(modifier = modifier, applyGutter = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = Clear.type.item,
                fontWeight = FontWeight.SemiBold,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Badge(
                text = if (active) "已开启" else "未开启",
                tone = if (active) Tone.OK else Tone.INFO,
            )
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(boxShape)
                    .background(c.codeSurface)
                    .border(0.5.dp, c.codeBorder, boxShape)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = beforeLabel,
                    style = Clear.type.micro,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) c.danger else c.textSecondary,
                )
                Text(
                    text = beforeText,
                    style = Clear.type.mono,
                    color = if (active) c.textTertiary else c.codeText,
                    textDecoration = if (active) TextDecoration.LineThrough else null,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(boxShape)
                    .background(if (active) c.okSoft.copy(alpha = 0.55f) else c.codeSurface)
                    .border(0.5.dp, if (active) c.ok.copy(alpha = 0.35f) else c.codeBorder, boxShape)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = afterLabel,
                    style = Clear.type.micro,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) c.onOkSoft else c.textTertiary,
                )
                Text(
                    text = afterText,
                    style = Clear.type.mono,
                    color = if (active) c.text else c.textDisabled,
                )
            }
        }
        if (!resolvedCaption.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = resolvedCaption,
                style = Clear.type.caption,
                color = c.textSecondary,
            )
        }
    }
}

/**
 * 生效证据横向比例条卡（v2.5.0）：
 * 胶囊底轨与进条完全在 `drawBehind` 阶段绘制，零 layout 抖动；自动生成面向 TalkBack 的完整统计播报。
 */
@Composable
fun ClearEvidenceBarCard(
    title: String,
    items: List<EvidenceBarItem>,
    modifier: Modifier = Modifier,
    totalLabel: String? = null,
    emptyText: String = "暂无生效记录",
    maxItems: Int = 6,
) {
    val c = Clear.colors
    val ranked = computeEvidenceBarRatios(items, maxItems = maxItems)
    CardSurface(modifier = modifier, applyGutter = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = Clear.type.item,
                fontWeight = FontWeight.SemiBold,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!totalLabel.isNullOrBlank()) {
                Text(
                    text = totalLabel,
                    style = Clear.type.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accentInk,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (ranked.isEmpty()) {
            Text(
                text = emptyText,
                style = Clear.type.body,
                color = c.textTertiary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ranked.forEach { (item, ratio) ->
                    val fill = item.tint ?: c.accent
                    val track = c.muted
                    val pct = (ratio * 100f).toInt().coerceIn(0, 100)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${item.label}，${item.valueText}，相对占比 $pct%"
                            },
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = item.label,
                                style = Clear.type.label,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.valueText,
                                style = Clear.type.monoCaption,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textSecondary,
                                maxLines = 1,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .drawBehind {
                                    val radius = CornerRadius(size.height / 2f, size.height / 2f)
                                    drawRoundRect(
                                        color = track,
                                        topLeft = Offset.Zero,
                                        size = size,
                                        cornerRadius = radius,
                                    )
                                    val barW = (size.width * ratio).coerceIn(size.height.coerceAtMost(size.width), size.width)
                                    if (ratio > 0f) {
                                        val startX = if (layoutDirection == LayoutDirection.Rtl) size.width - barW else 0f
                                        drawRoundRect(
                                            color = fill,
                                            topLeft = Offset(startX, 0f),
                                            size = Size(barW, size.height),
                                            cornerRadius = radius,
                                        )
                                    }
                                },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 竖向时间线卡（v2.5.0）：
 * 每行采用 `Modifier.height(IntrinsicSize.Min)` + `fillMaxHeight()` 动态伸展竖线，
 * 彻底解决多行说明文本与大字号下固定高度连线断裂的问题。
 */
@Composable
fun ClearTimelineCard(
    title: String,
    steps: List<TimelineStep>,
    modifier: Modifier = Modifier,
) {
    val c = Clear.colors
    CardSurface(modifier = modifier, applyGutter = true) {
        Text(
            text = title,
            style = Clear.type.item,
            fontWeight = FontWeight.SemiBold,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (steps.isEmpty()) return@CardSurface
        Spacer(Modifier.height(12.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            steps.forEachIndexed { idx, step ->
                val isLast = idx == steps.lastIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .width(16.dp)
                            .fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .size(if (step.emphasized) 10.dp else 8.dp)
                                .clip(CircleShape)
                                .background(if (step.emphasized) c.accent else c.outline),
                        )
                        if (!isLast) {
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(1.5.dp)
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(c.line),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = if (isLast) 0.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = step.title,
                                style = Clear.type.body,
                                fontWeight = if (step.emphasized) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (step.emphasized) c.accentInk else c.text,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (!step.badge.isNullOrBlank()) {
                                Badge(
                                    text = step.badge,
                                    tone = if (step.emphasized) Tone.OK else Tone.INFO,
                                )
                            }
                        }
                        if (step.detail.isNotBlank()) {
                            Text(
                                text = step.detail,
                                style = Clear.type.caption,
                                color = c.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}
