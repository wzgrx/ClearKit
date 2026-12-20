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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.ClearExperimentalApi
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

/** 宿主事故归因类别（v2.5.0）。 */
@Immutable
enum class ClearIncidentKind(val label: String, val severity: SeverityLevel) {
    CRASH("崩溃", SeverityLevel.CRITICAL),
    ANR("无响应", SeverityLevel.ERROR),
    NATIVE("原生异常", SeverityLevel.CRITICAL),
    SYSTEM("系统告警", SeverityLevel.WARN),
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

/** 从完整堆栈文本中惰性提取首行异常摘要（纯函数，不拆分整段堆栈，可 JVM 单测）。 */
fun extractStackHeadline(stackTrace: String): String =
    stackTrace.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

/** 构建带关键词高亮的 [AnnotatedString]（直接在原串忽略大小写检索，杜绝 Unicode 大小写长度变化引发索引错位）。 */
fun buildHighlightedText(
    text: String,
    query: String?,
    highlightBg: Color,
    highlightFg: Color,
): AnnotatedString {
    val needle = query?.trim().orEmpty()
    if (needle.isEmpty() || text.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var start = 0
        while (start < text.length) {
            val idx = text.indexOf(string = needle, startIndex = start, ignoreCase = true)
            if (idx < 0) break
            val end = (idx + needle.length).coerceAtMost(text.length)
            addStyle(
                style = SpanStyle(
                    background = highlightBg,
                    color = highlightFg,
                    fontWeight = FontWeight.Bold,
                ),
                start = idx,
                end = end,
            )
            start = end.coerceAtLeast(start + 1)
        }
    }
}

/** 与宿主端使用相同的正文上限和截断提示，查找服务和写入都可能被系统拒绝。 */
internal fun tryCopyTextToClipboard(context: Context, label: String, text: String): Boolean {
    return try {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return false
        val maxChars = 256 * 1024
        val content = if (text.length <= maxChars) text else {
            val end = if (text[maxChars - 1].isHighSurrogate()) maxChars - 1 else maxChars
            text.substring(0, end) + "\n…(已截断至剪贴板安全上限)"
        }
        cm.setPrimaryClip(ClipData.newPlainText(label, content))
        true
    } catch (_: Exception) {
        false
    }
}

/** 保持既有二进制兼容签名：向系统剪贴板写入文本。 */
internal fun copyTextToClipboard(context: Context, label: String, text: String) {
    tryCopyTextToClipboard(context, label, text)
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
 * 状态指示点（规范 v2.3 / v2.5）：
 * 保留 `State<Float>` 引用并仅在 `drawBehind` 绘制阶段读取，实现 120Hz 零重组脉冲光环，
 * 并严格遵守 `Clear.reduceMotion` 与 `Clear.lowPower`。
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
    val pulsePhaseState: State<Float>? = if (animatePulse) {
        val transition = rememberInfiniteTransition(label = "clearStatusDotPulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = ClearMotion.SHIMMER, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "clearStatusDotPhase",
        )
    } else {
        null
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
                val phase = pulsePhaseState?.value
                if (animatePulse && phase != null) {
                    val haloRadius = r * (1f + phase * 1.15f)
                    val haloAlpha = (1f - phase) * 0.42f
                    drawCircle(color = dotColor.copy(alpha = haloAlpha), radius = haloRadius)
                }
                drawCircle(color = dotColor, radius = r)
            },
    )
}

/**
 * 终端/代码/诊断输出块（规范 v2.3 / v2.5）：
 * - 使用 `c.codeSurface` / `c.codeText` / `c.codeBorder` 与 `Clear.type.mono` (13sp 等宽)；
 * - 支持自由划词复制（`SelectionContainer`）、可选关键词高亮 [highlightQuery]、行号展示、自动换行/横向滚动与一键复制；
 * - 百行以上大日志推荐使用虚拟化 [ClearLogViewer]。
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
    highlightQuery: String? = null,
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
            CodeBlockHeader(
                title = title,
                language = language,
                wrapLines = wrapLines,
                allowWrapToggle = allowWrapToggle,
                copyable = copyable,
                copied = copied,
                onToggleWrap = {
                    haptics.perform(ClearHaptic.TICK)
                    wrapLines = !wrapLines
                },
                onCopyClick = {
                    val ok = tryCopyTextToClipboard(context, title ?: "ClearKit", code)
                    if (ok) {
                        haptics.perform(ClearHaptic.CONFIRM)
                        copied = true
                        onCopy?.invoke(code)
                    } else {
                        haptics.perform(ClearHaptic.REJECT)
                    }
                },
            )
            ClearDivider(startIndent = 0.dp, endIndent = 0.dp, color = c.codeBorder)
        }

        val bodyModifier = if (wrapLines) {
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
        } else {
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp)
        }

        SelectionContainer {
            if (!showLineNumbers) {
                val joined = remember(lines) { lines.joinToString("\n") }
                if (!highlightQuery.isNullOrBlank()) {
                    val annotated = remember(joined, highlightQuery, c.highlight, c.text) {
                        buildHighlightedText(joined, highlightQuery, c.highlight, c.text)
                    }
                    Text(
                        text = annotated,
                        style = Clear.type.mono,
                        color = c.codeText,
                        modifier = bodyModifier,
                    )
                } else {
                    Text(
                        text = joined,
                        style = Clear.type.mono,
                        color = c.codeText,
                        softWrap = wrapLines,
                        modifier = bodyModifier,
                    )
                }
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
                            if (!highlightQuery.isNullOrBlank()) {
                                Text(
                                    text = buildHighlightedText(lineText, highlightQuery, c.highlight, c.text),
                                    style = Clear.type.mono,
                                    color = c.codeText,
                                )
                            } else {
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
    }
}

/** 日志容量与管理动作由调用方提供，导出需同时设置按钮文案和回调。 */
@ClearExperimentalApi
@Immutable
data class ClearLogMaintenance(
    val storageBadge: String? = null,
    val clearLabel: String = "清空",
    val onClear: (() -> Unit)? = null,
    val exportLabel: String? = null,
    val onExport: (() -> Unit)? = null,
)

/**
 * 120Hz 虚拟化大日志/堆栈查看器（v2.5.0）：
 * 基于 `LazyColumn` + `SelectionContainer` 流畅渲染数千行日志，支持行号、关键词高亮（[highlightQuery] 使用 `Clear.colors.highlight`）、
 * 自动换行切换与一键复制。超长正文写入剪贴板时截断并提示，成功回调仍收到原文。
 */
@Composable
fun ClearLogViewer(
    lines: List<String>,
    modifier: Modifier = Modifier,
    title: String? = "日志输出",
    showLineNumbers: Boolean = true,
    initialWrapLines: Boolean = true,
    allowWrapToggle: Boolean = true,
    copyable: Boolean = true,
    highlightQuery: String? = null,
    maxHeight: Dp = 360.dp,
    emptyText: String = "暂无日志记录",
    listState: LazyListState = rememberLazyListState(),
    onCopy: ((String) -> Unit)? = null,
) {
    @OptIn(ClearExperimentalApi::class)
    ClearLogViewer(
        lines, modifier, title, showLineNumbers, initialWrapLines, allowWrapToggle, copyable,
        highlightQuery, maxHeight, emptyText, listState, onCopy,
        maintenance = remember { ClearLogMaintenance() },
    )
}

/** 在日志头部显示容量、导出与清空操作。清空后由调用方更新日志和容量。 */
@ClearExperimentalApi
@Composable
fun ClearLogViewer(
    lines: List<String>,
    modifier: Modifier = Modifier,
    title: String? = "日志输出",
    showLineNumbers: Boolean = true,
    initialWrapLines: Boolean = true,
    allowWrapToggle: Boolean = true,
    copyable: Boolean = true,
    highlightQuery: String? = null,
    maxHeight: Dp = 360.dp,
    emptyText: String = "暂无日志记录",
    listState: LazyListState = rememberLazyListState(),
    onCopy: ((String) -> Unit)? = null,
    maintenance: ClearLogMaintenance,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val context = LocalContext.current
    val shape = Clear.shapes.field
    var wrapLines by remember(initialWrapLines) { mutableStateOf(initialWrapLines) }
    var copied by remember(lines) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600L)
            copied = false
        }
    }

    val padWidth = remember(lines.size) { lines.size.coerceAtLeast(1).toString().length }
    val storage = maintenance.storageBadge?.takeIf { it.isNotBlank() }
    val exportLabel = maintenance.exportLabel?.trim()
    val canExport = !exportLabel.isNullOrEmpty() && maintenance.onExport != null
    val actions: @Composable () -> Unit = {
        if (canExport) {
            LogAction(exportLabel, onClick = maintenance.onExport)
        }
        if (maintenance.onClear != null) {
            LogAction(
                maintenance.clearLabel.trim().ifEmpty { "清空" },
                danger = true,
                enabled = lines.isNotEmpty() || storage != null,
                onClick = maintenance.onClear,
            )
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.codeSurface)
            .border(DividerThickness, c.codeBorder, shape),
    ) {
        CodeBlockHeader(
            title = title,
            language = "${lines.size} 行",
            storageBadge = storage,
            actions = actions.takeIf { canExport || maintenance.onClear != null },
            wrapLines = wrapLines,
            allowWrapToggle = allowWrapToggle,
            copyable = copyable && lines.isNotEmpty(),
            copied = copied,
            onToggleWrap = {
                haptics.perform(ClearHaptic.TICK)
                wrapLines = !wrapLines
            },
            onCopyClick = {
                val full = lines.joinToString("\n")
                val ok = tryCopyTextToClipboard(context, title ?: "ClearKit Logs", full)
                if (ok) {
                    haptics.perform(ClearHaptic.CONFIRM)
                    copied = true
                    onCopy?.invoke(full)
                } else {
                    haptics.perform(ClearHaptic.REJECT)
                }
            },
        )
        ClearDivider(startIndent = 0.dp, endIndent = 0.dp, color = c.codeBorder)
        if (lines.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(emptyText, style = Clear.type.caption, color = c.textTertiary)
            }
        } else {
            val hScroll = rememberScrollState()
            SelectionContainer {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight)
                        .then(if (!wrapLines) Modifier.horizontalScroll(hScroll) else Modifier),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(lines, key = { idx, _ -> idx }) { idx, lineText ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (showLineNumbers) {
                                Text(
                                    text = (idx + 1).toString().padStart(padWidth, ' '),
                                    style = Clear.type.monoCaption,
                                    color = c.textTertiary,
                                    maxLines = 1,
                                )
                            }
                            if (!highlightQuery.isNullOrBlank()) {
                                Text(
                                    text = buildHighlightedText(lineText, highlightQuery, c.highlight, c.text),
                                    style = Clear.type.mono,
                                    color = c.codeText,
                                    maxLines = if (wrapLines) Int.MAX_VALUE else 1,
                                )
                            } else {
                                Text(
                                    text = lineText,
                                    style = Clear.type.mono,
                                    color = c.codeText,
                                    softWrap = wrapLines,
                                    maxLines = if (wrapLines) Int.MAX_VALUE else 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodeBlockHeader(
    title: String?,
    language: String?,
    wrapLines: Boolean,
    allowWrapToggle: Boolean,
    copyable: Boolean,
    copied: Boolean,
    onToggleWrap: () -> Unit,
    onCopyClick: () -> Unit,
    storageBadge: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val c = Clear.colors
    val header = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
    val heading: @Composable (Modifier) -> Unit = { modifier ->
        Row(
            modifier = modifier,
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
    }
    val controls: @Composable () -> Unit = {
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
                    .clickable(role = Role.Button, onClick = onToggleWrap)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        if (copyable) {
            Row(
                modifier = Modifier
                    .clip(Clear.shapes.r6)
                    .background(if (copied) c.okSoft else c.muted)
                    .clickable(role = Role.Button, onClickLabel = "复制代码", onClick = onCopyClick)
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
    if (storageBadge == null && actions == null) {
        Row(header, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            heading(Modifier.weight(1f))
            controls()
        }
        return
    }

    AdaptivePairLayout(
        modifier = header,
        primary = { heading(Modifier) },
        secondary = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (storageBadge != null) Badge(storageBadge, tone = Tone.INFO)
                controls()
                actions?.invoke()
            }
        },
    )
}

@Composable
private fun LogAction(label: String, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Clear.colors
    val haptics = Clear.haptics
    Text(
        text = label,
        style = Clear.type.micro,
        fontWeight = FontWeight.SemiBold,
        color = when {
            !enabled -> c.textTertiary
            danger -> c.onDangerSoft
            else -> c.accentInk
        },
        modifier = Modifier
            .clip(Clear.shapes.pill)
            .background(if (danger) c.dangerSoft else c.accentSoft)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.perform(ClearHaptic.TICK)
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/**
 * 宿主事故归因诊断卡（v2.5.0）：
 * 聚合崩溃 / ANR / 原生异常 / 系统告警的归因模块、阻塞时长、活跃 Hook 栈、可折叠面包屑轨迹与完整堆栈，
 * 并提供底部动作槽位（如“临时禁用该模块”/“复制诊断包”）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearIncidentCard(
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
    kind: ClearIncidentKind = ClearIncidentKind.CRASH,
    attributedModule: String? = null,
    timestamp: String? = null,
    blockingDuration: String? = null,
    activeHooks: List<String> = emptyList(),
    breadcrumbs: List<String> = emptyList(),
    stackTrace: String? = null,
    applyGutter: Boolean = true,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    var showBreadcrumbs by remember { mutableStateOf(false) }
    var showStack by remember { mutableStateOf(false) }

    val borderTint = when (kind) {
        ClearIncidentKind.CRASH, ClearIncidentKind.NATIVE -> c.danger.copy(alpha = 0.45f)
        ClearIncidentKind.ANR -> c.warn.copy(alpha = 0.45f)
        ClearIncidentKind.SYSTEM -> c.line
    }

    CardSurface(
        modifier = modifier.padding(bottom = Space.card),
        applyGutter = applyGutter,
        borderColor = borderTint,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SeverityBadge(level = kind.severity, label = kind.label, solid = kind == ClearIncidentKind.CRASH || kind == ClearIncidentKind.NATIVE)
            Text(
                text = title,
                style = Clear.type.itemStrong,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!timestamp.isNullOrBlank()) {
                Text(text = timestamp, style = Clear.type.monoCaption, color = c.textTertiary, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = summary,
            style = Clear.type.body,
            color = c.textSecondary,
        )

        if (!attributedModule.isNullOrBlank() || !blockingDuration.isNullOrBlank() || activeHooks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!attributedModule.isNullOrBlank()) {
                    Badge("归因：$attributedModule", tone = Tone.DANGER)
                }
                if (!blockingDuration.isNullOrBlank()) {
                    Badge("阻塞 $blockingDuration", tone = Tone.WARN)
                }
                if (activeHooks.isNotEmpty()) {
                    Badge("活跃 Hook ${activeHooks.size}", tone = Tone.INFO)
                }
            }
        }

        if (breadcrumbs.isNotEmpty() || !stackTrace.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (breadcrumbs.isNotEmpty()) {
                    FilterPill(
                        label = if (showBreadcrumbs) "收起面包屑" else "面包屑 (${breadcrumbs.size})",
                        selected = showBreadcrumbs,
                        onClick = { showBreadcrumbs = !showBreadcrumbs },
                    )
                }
                if (!stackTrace.isNullOrBlank()) {
                    FilterPill(
                        label = if (showStack) "收起堆栈" else "查看堆栈",
                        selected = showStack,
                        onClick = { showStack = !showStack },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showBreadcrumbs && breadcrumbs.isNotEmpty(),
            enter = if (reduce) fadeIn() else expandVertically() + fadeIn(),
            exit = if (reduce) fadeOut() else shrinkVertically() + fadeOut(),
        ) {
            ClearLogViewer(
                lines = breadcrumbs,
                title = "最近操作面包屑",
                maxHeight = 200.dp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = showStack && !stackTrace.isNullOrBlank(),
            enter = if (reduce) fadeIn() else expandVertically() + fadeIn(),
            exit = if (reduce) fadeOut() else shrinkVertically() + fadeOut(),
        ) {
            val stackLines = remember(stackTrace) { formatCodeLines(stackTrace.orEmpty()) }
            ClearLogViewer(
                lines = stackLines,
                title = "故障堆栈",
                showLineNumbers = true,
                initialWrapLines = false,
                allowWrapToggle = true,
                copyable = true,
                maxHeight = 320.dp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (actions != null) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

/**
 * 诊断日志三联过滤条（v2.5.0）：
 * 统一承载进程/来源范围（[scopes]）× 严重级别（[levels]）× 关键词搜索（[query]），支持一键重置筛选与命中统计。
 */
@Composable
fun ClearLogFilterBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    scopes: List<String> = emptyList(),
    selectedScopeIndex: Int = 0,
    onScopeSelect: ((Int) -> Unit)? = null,
    levels: List<SeverityLevel> = emptyList(),
    selectedLevels: Set<SeverityLevel> = emptySet(),
    onToggleLevel: ((SeverityLevel) -> Unit)? = null,
    placeholder: String = "搜索日志关键词、类名或标签…",
    matchedCount: Int? = null,
    onResetFilters: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val hasActiveFilter = query.isNotBlank() || selectedScopeIndex != 0 || selectedLevels.isNotEmpty()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ClearSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = placeholder,
        )
        if (scopes.isNotEmpty() && onScopeSelect != null) {
            FilterPills(
                items = scopes,
                selected = selectedScopeIndex.coerceIn(0, scopes.lastIndex),
                onSelect = onScopeSelect,
            )
        }
        if (levels.isNotEmpty() && onToggleLevel != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                levels.forEach { lvl ->
                    val on = lvl in selectedLevels
                    FilterPill(
                        label = lvl.defaultLabel,
                        selected = on,
                        onClick = { onToggleLevel(lvl) },
                    )
                }
            }
        }
        if (matchedCount != null || (hasActiveFilter && onResetFilters != null)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = matchedCount?.let { "匹配 $it 条记录" }.orEmpty(),
                    style = Clear.type.caption,
                    color = c.textTertiary,
                )
                if (hasActiveFilter && onResetFilters != null) {
                    Text(
                        text = "重置筛选",
                        style = Clear.type.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accentInk,
                        modifier = Modifier
                            .clip(Clear.shapes.r6)
                            .clickable(role = Role.Button, onClick = onResetFilters)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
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
    var expanded by remember(message, detail, expandable) { mutableStateOf(false) }
    val effectiveExpanded = expandable && !detail.isNullOrBlank() && expanded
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
            maxLines = if (effectiveExpanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrBlank()) {
            AnimatedVisibility(
                visible = effectiveExpanded,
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
                        val payload = "$title: $summary\n$stackTrace"
                        val ok = tryCopyTextToClipboard(context, title, payload)
                        if (ok) {
                            haptics.perform(ClearHaptic.CONFIRM)
                            copied = true
                            onCopy?.invoke(payload)
                        } else {
                            haptics.perform(ClearHaptic.REJECT)
                        }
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
            val stackLines = remember(stackTrace) { formatCodeLines(stackTrace) }
            ClearLogViewer(
                lines = stackLines,
                title = "StackTrace",
                showLineNumbers = true,
                initialWrapLines = false,
                allowWrapToggle = true,
                copyable = false,
                maxHeight = 360.dp,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}
