package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.Space
import kotlinx.coroutines.delay

/** 步骤条单步状态（规范 v2.3.0）。 */
@Immutable
enum class StepState {
    PENDING,
    ACTIVE,
    DONE,
    ERROR,
}

/** 步骤条单步模型（规范 v2.3.0）。 */
@Immutable
data class StepItem(
    val title: String,
    val subtitle: String? = null,
    val state: StepState = StepState.PENDING,
)

/**
 * 标准空态卡片（规范 v2.3.0）：
 * 封装 G² 20dp 卡片壳 + 居中图标/标题/说明/可选动作胶囊，内置零双边距，取代散落手写空态容器。
 */
@Composable
fun EmptyStateCard(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector? = ClearIcons.Info,
    applyGutter: Boolean = true,
) {
    CloseCard()
    CardSurface(
        modifier = modifier.padding(bottom = Space.card),
        applyGutter = applyGutter,
        paddingHorizontal = 20.dp,
        paddingVertical = 22.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(Clear.shapes.icon)
                        .background(Clear.colors.muted),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = Clear.colors.textSecondary, modifier = Modifier.size(24.dp))
                }
            }
            Text(title, style = Clear.type.itemStrong, color = Clear.colors.text, textAlign = TextAlign.Center)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = Clear.type.body, color = Clear.colors.textSecondary, textAlign = TextAlign.Center)
            }
            if (!action.isNullOrBlank() && onAction != null) {
                Spacer(Modifier.height(4.dp))
                PillButton(text = action, onClick = onAction, style = PillStyle.Tonal, height = 40.dp)
            }
        }
    }
}

/**
 * 标准错误态卡片（规范 v2.3.0）：
 * 明确展示失败原因、可选折叠技术详情（等宽代码块）、一键复制错误信息与手动重试胶囊按钮。
 */
@Composable
fun ErrorStateCard(
    reason: String,
    modifier: Modifier = Modifier,
    title: String = "未能完成操作",
    detail: String? = null,
    retryText: String = "重试",
    onRetry: (() -> Unit)? = null,
    copyable: Boolean = !detail.isNullOrBlank(),
    applyGutter: Boolean = true,
) {
    CloseCard()
    val c = Clear.colors
    val haptics = Clear.haptics
    val context = LocalContext.current
    val reduce = Clear.reduceMotion
    var showDetail by remember(detail) { mutableStateOf(false) }
    var copied by remember(reason, detail) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600L)
            copied = false
        }
    }

    CardSurface(
        modifier = modifier.padding(bottom = Space.card),
        applyGutter = applyGutter,
        fillColor = c.surface,
        borderColor = c.danger.copy(alpha = 0.42f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(Clear.shapes.icon)
                    .background(c.dangerSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ClearIcons.Alert, contentDescription = null, tint = c.onDangerSoft, modifier = Modifier.size(19.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Clear.type.itemStrong, color = c.text)
                Text(reason, style = Clear.type.body, color = c.textSecondary)
            }
        }
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (showDetail) "收起技术详情" else "查看技术详情",
                    style = Clear.type.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accentInk,
                    modifier = Modifier
                        .clip(Clear.shapes.r6)
                        .clickable(role = Role.Button) {
                            haptics.perform(ClearHaptic.TICK)
                            showDetail = !showDetail
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                if (copyable) {
                    Text(
                        text = if (copied) "已复制" else "复制错误",
                        style = Clear.type.micro,
                        fontWeight = FontWeight.SemiBold,
                        color = if (copied) c.onOkSoft else c.textSecondary,
                        modifier = Modifier
                            .clip(Clear.shapes.r6)
                            .background(if (copied) c.okSoft else c.muted)
                            .clickable(role = Role.Button) {
                                val ok = tryCopyTextToClipboard(context, title, "$title\n$reason\n$detail")
                                if (ok) {
                                    haptics.perform(ClearHaptic.CONFIRM)
                                    copied = true
                                } else {
                                    haptics.perform(ClearHaptic.REJECT)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = showDetail,
                enter = if (reduce) fadeIn() else expandVertically() + fadeIn(),
                exit = if (reduce) fadeOut() else shrinkVertically() + fadeOut(),
            ) {
                ClearCodeBlock(
                    code = detail,
                    allowWrapToggle = true,
                    copyable = false,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PillButton(
                    text = retryText,
                    onClick = onRetry,
                    style = PillStyle.Danger,
                    icon = ClearIcons.Refresh,
                    height = 40.dp,
                )
            }
        }
    }
}

/**
 * 渐变强调摘要横幅卡（规范 v2.3.0，反哺自 `DsSummaryBannerCard`）：
 * 采用 G² 24dp `hero` 圆角与缓存线性渐变，集成眉标、主指标（等宽数字）、状态徽章与底部动作胶囊槽位。
 */
@Composable
fun SummaryBannerCard(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    metric: String? = null,
    metricUnit: String? = null,
    subtitle: String? = null,
    badge: String? = null,
    badgeTone: Tone = Tone.OK,
    applyGutter: Boolean = true,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    CloseCard()
    val c = Clear.colors
    val shape = Clear.shapes.hero
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    val gradient = remember(c.hero) {
        Brush.linearGradient(
            colors = listOf(
                c.hero,
                Color(
                    red = (c.hero.red * 0.84f).coerceIn(0f, 1f),
                    green = (c.hero.green * 0.94f).coerceIn(0f, 1f),
                    blue = (c.hero.blue * 1.08f).coerceIn(0f, 1f),
                    alpha = 1f,
                ),
            ),
        )
    }
    Column(
        modifier = modifier
            .padding(horizontal = gutter)
            .padding(bottom = Space.card)
            .fillMaxWidth()
            .clip(shape)
            .background(gradient)
            .border(0.75.dp, c.onHero.copy(alpha = 0.16f), shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!eyebrow.isNullOrBlank()) {
                    Text(eyebrow, style = Clear.type.caption, fontWeight = FontWeight.Medium, color = c.onHeroSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(title, style = Clear.type.section, color = c.onHero, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!badge.isNullOrBlank()) {
                val (badgeBg, badgeFg) = when (badgeTone) {
                    Tone.OK -> c.onHero.copy(alpha = 0.18f) to c.onHero
                    Tone.WARN -> c.warnSoft to c.onWarnSoft
                    Tone.DANGER -> c.dangerSoft to c.onDangerSoft
                    Tone.INFO -> c.onHero.copy(alpha = 0.14f) to c.onHero
                }
                Text(
                    text = badge,
                    style = Clear.type.micro,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(badgeBg)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
        if (!metric.isNullOrBlank()) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = metric,
                    style = Clear.type.display,
                    color = c.onHero,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!metricUnit.isNullOrBlank()) {
                    Text(
                        text = metricUnit,
                        style = Clear.type.body,
                        fontWeight = FontWeight.Medium,
                        color = c.onHeroSecondary,
                        modifier = Modifier.padding(bottom = 8.dp),
                        maxLines = 1,
                    )
                }
            }
        }
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = Clear.type.body, color = c.onHeroSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (actions != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

/** 摘要横幅卡底部胶囊动作按钮（规范 v2.3.0，自动适配 `onHero` 对比度）。 */
@Composable
fun BannerActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    emphasized: Boolean = false,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val bg = if (emphasized) c.onHero else c.onHero.copy(alpha = 0.16f)
    val fg = if (emphasized) c.hero else c.onHero
    Row(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(Clear.shapes.pill)
            .background(bg)
            .then(if (!emphasized) Modifier.border(0.75.dp, c.onHero.copy(alpha = 0.24f), Clear.shapes.pill) else Modifier)
            .clickable(role = Role.Button) {
                haptics.perform(ClearHaptic.TICK)
                onClick()
            }
            .padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(label, style = Clear.type.label, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 多步流程步骤条（规范 v2.3.0）：支持纵向（适合离线适配/AI 向导）与横向紧凑进度展示。
 */
@Composable
fun ClearStepper(
    steps: List<StepItem>,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    onStepClick: ((Int) -> Unit)? = null,
) {
    if (steps.isEmpty()) return
    val c = Clear.colors
    val haptics = Clear.haptics

    if (horizontal) {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            steps.forEachIndexed { idx, step ->
                val isLast = idx == steps.lastIndex
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (onStepClick != null) {
                                Modifier.clickable(role = Role.Button) {
                                    haptics.perform(ClearHaptic.TICK)
                                    onStepClick(idx)
                                }
                            } else {
                                Modifier
                            },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(2.dp)
                                .background(
                                    when {
                                        idx == 0 -> Color.Transparent
                                        steps[idx - 1].state == StepState.DONE -> c.accent
                                        else -> c.line
                                    },
                                ),
                        )
                        StepBadgeNode(index = idx, state = step.state)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(2.dp)
                                .background(
                                    when {
                                        isLast -> Color.Transparent
                                        step.state == StepState.DONE -> c.accent
                                        else -> c.line
                                    },
                                ),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = step.title,
                        style = Clear.type.micro,
                        fontWeight = if (step.state == StepState.ACTIVE) FontWeight.Bold else FontWeight.Medium,
                        color = when (step.state) {
                            StepState.ACTIVE -> c.accentInk
                            StepState.ERROR -> c.danger
                            StepState.DONE -> c.text
                            StepState.PENDING -> c.textSecondary
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        steps.forEachIndexed { idx, step ->
            val isLast = idx == steps.lastIndex
            val stepStatusLabel = stepStateDescription(step.state)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .semantics { stateDescription = stepStatusLabel }
                    .then(
                        if (onStepClick != null) {
                            Modifier.clickable(role = Role.Button) {
                                haptics.perform(ClearHaptic.TICK)
                                onStepClick(idx)
                            }
                        } else {
                            Modifier
                        },
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    StepBadgeNode(index = idx, state = step.state)
                    if (!isLast) {
                        Box(
                            Modifier
                                .padding(top = 4.dp)
                                .width(2.dp)
                                .weight(1f)
                                .heightIn(min = 20.dp)
                                .clip(CircleShape)
                                .background(if (step.state == StepState.DONE) c.accent else c.line),
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 2.dp, bottom = if (isLast) 0.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = step.title,
                        style = Clear.type.item,
                        fontWeight = if (step.state == StepState.ACTIVE) FontWeight.Bold else FontWeight.Medium,
                        color = when (step.state) {
                            StepState.ERROR -> c.danger
                            StepState.PENDING -> c.textSecondary
                            else -> c.text
                        },
                    )
                    if (!step.subtitle.isNullOrBlank()) {
                        Text(
                            text = step.subtitle,
                            style = Clear.type.caption,
                            color = c.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

private fun stepStateDescription(state: StepState): String = when (state) {
    StepState.DONE -> "已完成"
    StepState.ACTIVE -> "进行中"
    StepState.ERROR -> "失败"
    StepState.PENDING -> "待处理"
}

@Composable
private fun StepBadgeNode(index: Int, state: StepState) {
    val c = Clear.colors
    val (bg, fg, borderColor) = when (state) {
        StepState.DONE -> Triple(c.accent, c.onAccent, c.accent)
        StepState.ACTIVE -> Triple(c.accentSoft, c.accentInk, c.accent)
        StepState.ERROR -> Triple(c.dangerSoft, c.onDangerSoft, c.danger)
        StepState.PENDING -> Triple(c.muted, c.textSecondary, c.line)
    }
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.25.dp, borderColor, CircleShape)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            StepState.DONE -> Icon(ClearIcons.Check, contentDescription = "已完成", tint = fg, modifier = Modifier.size(14.dp))
            StepState.ERROR -> Icon(ClearIcons.Close, contentDescription = "失败", tint = fg, modifier = Modifier.size(13.dp))
            else -> Text(
                text = (index + 1).toString(),
                style = Clear.type.micro,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

/**
 * 升级版线性进度条（规范 v2.3.0 / v2.6.0）：
 * - [progress] 为 `null` 时进入不确定微光流动态（零每帧 Brush 分配，尊重 `reduceMotion`，提供 `ProgressBarRangeInfo.Indeterminate`）；
 * - [progress] 非空时守卫 `NaN`/无穷、平滑插值过渡、支持语义色 [Tone] 与标准无障碍进度范围语义。
 */
@Composable
fun ClearLinearProgress(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    tone: Tone = Tone.INFO,
    height: Dp = 6.dp,
) {
    val c = Clear.colors
    val reduce = Clear.reduceMotion
    val pill = Clear.shapes.pill
    val barColor = when (tone) {
        Tone.OK -> c.ok
        Tone.WARN -> c.warn
        Tone.DANGER -> c.danger
        Tone.INFO -> c.accent
    }
    if (progress != null) {
        val target = normalizeProgressFraction(progress)
        // 保留 State<Float> 仅在 drawBehind 绘制期读取，消除每帧 layout 重测与重组，并原生支持 RTL 镜像
        val animatedState = animateFloatAsState(
            targetValue = target,
            animationSpec = tween(durationMillis = if (reduce) 0 else ClearMotion.STANDARD),
            label = "clearLinearProgress",
        )
        val trackColor = c.muted
        Box(
            modifier
                .fillMaxWidth()
                .height(height)
                .clip(pill)
                .semantics(mergeDescendants = true) {
                    progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f)
                }
                .drawBehind {
                    val r = size.height / 2f
                    val cr = CornerRadius(r, r)
                    drawRoundRect(color = trackColor, cornerRadius = cr)
                    val safeAnimated = normalizeProgressFraction(animatedState.value)
                    val barW = (size.width * safeAnimated).coerceAtLeast(0f)
                    if (barW > 0f) {
                        val startX = if (layoutDirection == LayoutDirection.Rtl) size.width - barW else 0f
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(startX, 0f),
                            size = Size(barW, size.height),
                            cornerRadius = cr,
                        )
                    }
                },
        )
        return
    }
    if (reduce || Clear.lowPower) {
        Box(
            modifier
                .fillMaxWidth()
                .height(height)
                .clip(pill)
                .background(c.muted)
                .semantics(mergeDescendants = true) {
                    progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                },
        ) {
            Box(Modifier.fillMaxWidth(0.35f).fillMaxHeight().clip(pill).background(barColor.copy(alpha = 0.7f)))
        }
        return
    }
    val transition = rememberInfiniteTransition(label = "clearLinearIndeterminate")
    val phaseState = transition.animateFloat(
        initialValue = -0.45f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ClearMotion.SHIMMER, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "clearLinearIndeterminatePhase",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(pill)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            }
            .drawWithCache {
                val segW = (size.width * 0.42f).coerceAtLeast(1f)
                val brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, barColor, barColor, Color.Transparent),
                    startX = 0f,
                    endX = segW,
                )
                onDrawBehind {
                    drawRect(c.muted)
                    val p = if (layoutDirection == LayoutDirection.Rtl) 1f - phaseState.value else phaseState.value
                    val x = p * size.width - segW * 0.5f
                    translate(left = x) {
                        drawRect(brush = brush, size = Size(segW, size.height))
                    }
                }
            },
    )
}

/**
 * 卡片内进度状态行（规范 v2.3.0，反哺自 `DsProgressRow`）：
 * 左侧标题与副标题 + 右侧等宽数值 + 底部 [ClearLinearProgress]（支持确定态/不确定态与语义色）。
 */
@Composable
fun ProgressRow(
    title: String,
    progress: Float?,
    modifier: Modifier = Modifier,
    valueText: String? = progress?.let { "${((if (it.isFinite()) it.coerceIn(0f, 1f) else 0f) * 100f).toInt()}%" },
    subtitle: String? = null,
    tone: Tone = Tone.INFO,
    divider: Boolean = true,
) {
    val c = Clear.colors
    CardRow(divider) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = CardPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = Clear.type.item, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!valueText.isNullOrBlank()) {
                    Text(
                        text = valueText,
                        style = Clear.type.monoCaption,
                        fontWeight = FontWeight.Bold,
                        color = when (tone) {
                            Tone.OK -> c.ok
                            Tone.WARN -> c.warn
                            Tone.DANGER -> c.danger
                            Tone.INFO -> c.accentInk
                        },
                        maxLines = 1,
                    )
                }
            }
            ClearLinearProgress(progress = progress, tone = tone)
        }
    }
}
