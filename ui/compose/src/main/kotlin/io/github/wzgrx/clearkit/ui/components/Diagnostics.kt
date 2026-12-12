package io.github.wzgrx.clearkit.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearColors
import io.github.wzgrx.clearkit.ui.theme.DividerThickness
import io.github.wzgrx.clearkit.ui.theme.Space
import kotlinx.coroutines.delay

/** 诊断与日志严重级别（规范 v2.3.0）。 */
@Immutable
enum class SeverityLevel(val defaultLabel: String) {
    TRACE("TRACE"),
    DEBUG("DEBUG"),
    INFO("INFO"),
    OK("OK"),
    WARN("WARN"),
    ERROR("ERROR"),
    CRITICAL("CRITICAL"),
}

/** 根据严重级别与是否实底解析 WCAG AA 配色对 `(background, foreground)`（纯函数，可 JVM 单测）。 */
fun resolveSeverityColors(
    level: SeverityLevel,
    colors: ClearColors,
    solid: Boolean = false,
): Pair<Color, Color> = if (solid) {
    when (level) {
        SeverityLevel.TRACE, SeverityLevel.DEBUG -> colors.muted to colors.textSecondary
        SeverityLevel.INFO -> colors.infoSoft to colors.onInfoSoft
        SeverityLevel.OK -> colors.ok to colors.onOk
        SeverityLevel.WARN -> colors.warn to colors.onWarn
        SeverityLevel.ERROR, SeverityLevel.CRITICAL -> colors.danger to colors.onDanger
    }
} else {
    when (level) {
        SeverityLevel.TRACE, SeverityLevel.DEBUG -> colors.muted to colors.textSecondary
        SeverityLevel.INFO -> colors.infoSoft to colors.onInfoSoft
        SeverityLevel.OK -> colors.okSoft to colors.onOkSoft
        SeverityLevel.WARN -> colors.warnSoft to colors.onWarnSoft
        SeverityLevel.ERROR -> colors.dangerSoft to colors.onDangerSoft
        SeverityLevel.CRITICAL -> colors.danger to colors.onDanger
    }
}

/** 将原始代码/日志拆分为规范行集合（统一换行符，保留空行）。 */
fun formatCodeLines(code: String): List<String> =
    if (code.isEmpty()) emptyList() else code.replace("\r\n", "\n").replace('\r', '\n').split('\n')

/** 从完整堆栈文本中提取首行异常摘要（纯函数，可 JVM 单测）。 */
fun extractStackHeadline(stackTrace: String): String =
    formatCodeLines(stackTrace).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

internal fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

/**
 * 语义严重级别徽章（规范 v2.3.0）：
 * 支持 `TRACE / DEBUG / INFO / OK / WARN / ERROR / CRITICAL`，字阶严格 ≥ 11sp (`Clear.type.micro`)，
 * 亮/暗/高对比全满足 WCAG AA。
 */
@Composable
fun SeverityBadge(
    level: SeverityLevel,
    modifier: Modifier = Modifier,
    label: String = level.defaultLabel,
    solid: Boolean = false,
) {
    val (bg, fg) = resolveSeverityColors(level, Clear.colors, solid)
    Box(
        modifier = modifier
            .clip(Clear.shapes.r6)
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = Clear.type.micro,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 状态指示点（规范 v2.3.0）：支持静态圆点或绘制期低开销呼吸脉冲光环（自动尊重 `Clear.reduceMotion` 与 `Clear.lowPower`）。
 */
@Composable
fun StatusDot(
    modifier: Modifier = Modifier,
    tone: Tone = Tone.OK,
    size: Dp = 8.dp,
    pulsing: Boolean = false,
    color: Color? = null,
    contentDescription: String? = null,
) {
    val c = Clear.colors
    val dotColor = color ?: when (tone) {
        Tone.OK -> c.ok
        Tone.WARN -> c.warn
        Tone.DANGER -> c.danger
        Tone.INFO -> c.info
    }
    val animatePulse = pulsing && !Clear.reduceMotion && !Clear.lowPower
    val pulsePhase = if (animatePulse) {
        val transition = rememberInfiniteTransition(label = "clearStatusDotPulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = ClearMotion.SHIMMER, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "clearStatusDotPhase",
        ).value
    } else {
        0f
    }
    Box(
        modifier = modifier
            .size(if (pulsing) size * 2f else size)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            )
            .drawBehind {
                val r = size.toPx() / 2f
                if (animatePulse) {
                    val haloRadius = r * (1f + pulsePhase * 1.15f)
                    val haloAlpha = (1f - pulsePhase) * 0.42f
                    drawCircle(color = dotColor.copy(alpha = haloAlpha), radius = haloRadius)
                }
                drawCircle(color = dotColor, radius = r)
            },
    )
}

/**
 * 终端/代码/诊断输出块（规范 v2.3.0）：
 * - 使用 `c.codeSurface` / `c.codeText` / `c.codeBorder` 与 `Clear.type.mono` (13sp 等宽)；
 * - 支持行号展示、自动换行 / 横向滚动切换、一键复制与复制成功短态回显。
 */
@Composable
fun ClearCodeBlock(
    code: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    language: String? = null,
    showLineNumbers: Boolean = false,
    initialWrapLines: Boolean = true,
    allowWrapToggle: Boolean = true,
    copyable: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    onCopy: ((String) -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val context = LocalContext.current
    val shape = Clear.shapes.field
    var wrapLines by remember(initialWrapLines) { mutableStateOf(initialWrapLines) }
    var copied by remember(code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600L)
            copied = false
        }
    }

    val lines = remember(code, maxLines) {
        val all = formatCodeLines(code)
        if (maxLines > 0 && all.size > maxLines) all.take(maxLines) else all
    }
    val hasHeader = !title.isNullOrBlank() || !language.isNullOrBlank() || allowWrapToggle || copyable

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.codeSurface)
            .border(DividerThickness, c.codeBorder, shape),
    ) {
        if (hasHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            style = Clear.type.caption,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (!language.isNullOrBlank()) {
                        Text(
                            text = language,
                            style = Clear.type.micro,
                            fontWeight = FontWeight.Medium,
                            color = c.textTertiary,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(Clear.shapes.r6)
                                .background(c.muted)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                if (allowWrapToggle) {
                    Text(
                        text = if (wrapLines) "自动换行" else "横向滚动",
                        style = Clear.type.micro,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accentInk,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(Clear.shapes.r6)
                            .background(c.accentSoft)
                            .clickable(role = Role.Button) {
                                haptics.perform(ClearHaptic.TICK)
                                wrapLines = !wrapLines
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (copyable) {
                    Row(
                        modifier = Modifier
                            .clip(Clear.shapes.r6)
                            .background(if (copied) c.okSoft else c.muted)
                            .clickable(role = Role.Button, onClickLabel = "复制代码") {
                                haptics.perform(ClearHaptic.CONFIRM)
                                copyTextToClipboard(context, title ?: "ClearKit", code)
                                copied = true
                                onCopy?.invoke(code)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (copied) ClearIcons.Check else ClearIcons.Copy,
                            contentDescription = null,
                            tint = if (copied) c.onOkSoft else c.textSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (copied) "已复制" else "复制",
                            style = Clear.type.micro,
                            fontWeight = FontWeight.SemiBold,
                            color = if (copied) c.onOkSoft else c.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            ClearDivider(startIndent = 0.dp, endIndent = 0.dp, color = c.codeBorder)
        }

        val bodyModifier = if (wrapLines) {
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
        } else {
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp)
        }

        if (!showLineNumbers) {
            Text(
                text = lines.joinToString("\n"),
                style = Clear.type.mono,
                color = c.codeText,
                softWrap = wrapLines,
                modifier = bodyModifier,
            )
        } else {
            val padWidth = lines.size.coerceAtLeast(1).toString().length
            Column(modifier = bodyModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                lines.forEachIndexed { idx, lineText ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = (idx + 1).toString().padStart(padWidth, ' '),
                            style = Clear.type.monoCaption,
                            color = c.textTertiary,
                            maxLines = 1,
                        )
                        Text(
                            text = lineText,
                            style = Clear.type.mono,
                            color = c.codeText,
                            softWrap = wrapLines,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 结构化诊断日志行（规范 v2.3.0）：
 * 时间戳（等宽）+ [SeverityBadge] + 可选模块标签 + 主摘要，支持点击展开底层详细载荷。
 */
@Composable
fun ClearLogRow(
    message: String,
    modifier: Modifier = Modifier,
    level: SeverityLevel = SeverityLevel.INFO,
    timestamp: String? = null,
    tag: String? = null,
    detail: String? = null,
    expandable: Boolean = !detail.isNullOrBlank(),
    onClick: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    var expanded by remember(message, detail) { mutableStateOf(false) }
    val canInteract = onClick != null || (expandable && !detail.isNullOrBlank())

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (canInteract) {
                    Modifier.clickable(role = Role.Button) {
                        haptics.perform(ClearHaptic.TICK)
                        if (expandable && !detail.isNullOrBlank()) {
                            expanded = !expanded
                        }
                        onClick?.invoke()
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SeverityBadge(level = level)
            if (!tag.isNullOrBlank()) {
                Text(
                    text = tag,
                    style = Clear.type.micro,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(Clear.shapes.r6)
                        .background(c.muted)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (!timestamp.isNullOrBlank()) {
                Text(
                    text = timestamp,
                    style = Clear.type.monoCaption,
                    color = c.textTertiary,
                    maxLines = 1,
                )
            }
            if (expandable && !detail.isNullOrBlank()) {
                Icon(
                    imageVector = if (expanded) ClearIcons.ChevronUp else ClearIcons.ChevronDown,
                    contentDescription = if (expanded) "收起详情" else "展开详情",
                    tint = c.textTertiary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        Text(
            text = message,
            style = Clear.type.body,
            color = c.text,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrBlank()) {
            AnimatedVisibility(
                visible = expanded,
                enter = if (reduce) fadeIn() else expandVertically() + fadeIn(),
                exit = if (reduce) fadeOut() else shrinkVertically() + fadeOut(),
            ) {
                ClearCodeBlock(
                    code = detail,
                    initialWrapLines = true,
                    allowWrapToggle = true,
                    copyable = true,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/**
 * 可折叠异常堆栈诊断卡（规范 v2.3.0）：
 * 顶部展示严重级别、异常摘要与一键复制按钮，点击即可展开完整等宽堆栈。
 */
@Composable
fun ClearStackTraceCard(
    summary: String,
    stackTrace: String,
    modifier: Modifier = Modifier,
    title: String = "异常诊断",
    level: SeverityLevel = SeverityLevel.ERROR,
    initiallyExpanded: Boolean = false,
    applyGutter: Boolean = true,
    onCopy: ((String) -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val context = LocalContext.current
    val reduce = Clear.reduceMotion
    var expanded by remember(stackTrace, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    var copied by remember(stackTrace) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600L)
            copied = false
        }
    }

    CardSurface(
        modifier = modifier.padding(bottom = Space.card),
        applyGutter = applyGutter,
        borderColor = if (level == SeverityLevel.CRITICAL || level == SeverityLevel.ERROR) c.danger.copy(alpha = 0.38f) else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (expanded) "收起堆栈" else "展开堆栈") {
                    haptics.perform(ClearHaptic.TICK)
                    expanded = !expanded
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SeverityBadge(level = level)
            Text(
                text = title,
                style = Clear.type.itemStrong,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (copied) "已复制" else "复制堆栈",
                style = Clear.type.micro,
                fontWeight = FontWeight.Bold,
                color = if (copied) c.onOkSoft else c.accentInk,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (copied) c.okSoft else c.accentSoft)
                    .clickable(role = Role.Button) {
                        haptics.perform(ClearHaptic.CONFIRM)
                        val payload = "$title: $summary\n$stackTrace"
                        copyTextToClipboard(context, title, payload)
                        copied = true
                        onCopy?.invoke(payload)
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Icon(
                imageVector = if (expanded) ClearIcons.ChevronUp else ClearIcons.ChevronDown,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = summary.ifBlank { extractStackHeadline(stackTrace) },
            style = Clear.type.body,
            color = c.textSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        AnimatedVisibility(
            visible = expanded && stackTrace.isNotBlank(),
            enter = if (reduce) fadeIn() else expandVertically() + fadeIn(),
            exit = if (reduce) fadeOut() else shrinkVertically() + fadeOut(),
        ) {
            ClearCodeBlock(
                code = stackTrace,
                title = "StackTrace",
                showLineNumbers = true,
                initialWrapLines = false,
                allowWrapToggle = true,
                copyable = false,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}
