package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wzgrx.clearkit.ui.ClearExperimentalApi
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearShapeTokens
import io.github.wzgrx.clearkit.ui.theme.ClearShapes
import io.github.wzgrx.clearkit.ui.theme.CompactTouchTarget
import io.github.wzgrx.clearkit.ui.theme.DividerThickness
import io.github.wzgrx.clearkit.ui.theme.Space
import com.kyant.shapes.RoundedRectangularShape
import kotlin.math.roundToInt

/**
 * 全库统一 0.5dp 细分割线（规范 v2.2.0）：支持自定义左右缩进，消除 `0.5dp / 0.6dp / 1dp` 混用。
 */
@Composable
fun ClearDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = CardPadding,
    endIndent: Dp = CardPadding,
    thickness: Dp = DividerThickness,
    color: Color = Clear.colors.line,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent, end = endIndent)
            .height(thickness)
            .background(color),
    )
}

/**
 * 通用内容容器卡（规范 v2.2.0）：
 * - 严格采用 G² 连续曲率圆角（外层 20dp、卡内嵌套 16dp），浅色模式自带 0.5dp 轻描边；
 * - 自动向下提供 `LocalInCard = true` 与 `LocalHorizontalGutter = 0.dp`，内部任意 ClearKit 输入框/提示条/列表行零双边距、零二次套壳；
 * - 可直接取代业务侧自定义容器（如 `ConsoleCard` / `DsListSurface`）。
 */
@Composable
fun CardSurface(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    fillColor: Color? = null,
    borderColor: Color? = null,
    paddingHorizontal: Dp = CardPadding,
    paddingVertical: Dp = 14.dp,
    applyGutter: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Clear.colors
    val nested = LocalInCard.current
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    val shape = if (nested) Clear.shapes.small else Clear.shapes.card
    val bg = fillColor ?: if (highlighted) c.accentSoft else c.surface
    val borderMod = when {
        borderColor != null -> Modifier.border(1.dp, borderColor, shape)
        highlighted -> Modifier.border(1.dp, c.accent.copy(alpha = 0.55f), shape)
        else -> Modifier.lightCardHairline(shape, c.line, c.isDark)
    }
    Column(
        modifier = modifier
            .padding(horizontal = gutter)
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .then(borderMod)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = paddingHorizontal, vertical = paddingVertical),
    ) {
        CompositionLocalProvider(
            LocalInCard provides true,
            LocalHorizontalGutter provides 0.dp,
            LocalSuppressRowDivider provides true,
        ) {
            content()
        }
    }
}

/**
 * 等高 KPI 指标格（规范 v2.2.0）：
 * - 卡内自动切用 `c.recessed` 柔和凹陷底，独立展示使用 `c.surface` + 浅色轻描边；
 * - [reserveSubSpace] 开启时即便 [sub] 为空也会保留同等行高占位，彻底解决同排多格高度参差问题；
 * - 统一取代业务侧 `ConsoleKpiTile` / `DsMetricSplitTile`。
 */
@Composable
fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    reserveSubSpace: Boolean = false,
    selected: Boolean = false,
    valueColor: Color? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val inCard = LocalInCard.current
    val shape = if (inCard) Clear.shapes.field else Clear.shapes.small
    val bg = when {
        selected -> c.accentSoft
        inCard -> c.recessed
        else -> c.surface
    }
    val borderMod = when {
        selected -> Modifier.border(1.dp, c.accent, shape)
        !inCard -> Modifier.lightCardHairline(shape, c.line, c.isDark)
        !c.isDark -> Modifier.border(DividerThickness, c.line, shape)
        else -> Modifier
    }
    val resolvedIconTint = iconTint ?: if (selected) c.accentInk else c.textSecondary
    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(borderMod)
            .semantics { if (selected) this.selected = true }
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button) {
                        haptics.perform(ClearHaptic.TICK)
                        onClick()
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = Clear.type.caption,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) c.accentInk else c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(Clear.shapes.block)
                        .background(resolvedIconTint.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = resolvedIconTint, modifier = Modifier.size(14.dp))
                }
            }
        }
        Text(
            text = value,
            style = Clear.type.mono.copy(
                fontSize = 19.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = valueColor ?: if (selected) c.accentInk else c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                style = Clear.type.caption,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (reserveSubSpace) {
            Text(
                text = " ",
                style = Clear.type.caption,
                color = Color.Transparent,
                maxLines = 1,
            )
        }
    }
}

/**
 * 紧凑单/多行输入框（规范 v2.2.0）：
 * - G² 连续曲率 `14dp` 圆角，聚焦自动高亮 `1.5dp` `c.accent` 描边，非聚焦采用清晰 `c.fieldBorder`；
 * - 内置不引起布局高度跳动的内联清空按钮（[clearable]）、可选前置图标（如搜索镜）与外置标题+尾部操作栏；
 * - 卡内自动采用 `c.recessed` 凹陷底，独立放置采用 `c.surface`，统一取代业务侧 `ConsoleField`。
 */
@Suppress("DEPRECATION")
@Composable
fun ClearCompactField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    clearable: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 4,
    monospace: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val inCard = LocalInCard.current
    var focused by remember { mutableStateOf(false) }
    val shape = Clear.shapes.field
    val bg = when {
        !enabled -> c.muted
        focused -> c.surface
        inCard -> c.recessed
        else -> c.surface
    }
    val borderWidth = if (focused || isError) 1.5.dp else 0.85.dp
    val borderColor = when {
        isError -> c.danger
        focused -> c.accent
        !enabled -> c.line
        else -> c.fieldBorder
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank() || trailingActions != null) {
            AdaptivePairLayout(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalGap = 8.dp,
                verticalGap = 6.dp,
                justifyEnd = true,
                primary = {
                    if (!label.isNullOrBlank()) {
                        Text(
                            text = label,
                            style = Clear.type.label,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isError) c.danger else if (focused) c.accentInk else c.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                secondary = {
                    if (trailingActions != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            content = trailingActions,
                        )
                    }
                },
            )
            Spacer(Modifier.height(6.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            cursorBrush = SolidColor(if (isError) c.danger else c.accent),
            textStyle = (if (monospace) Clear.type.mono else Clear.type.body).copy(
                color = if (enabled) c.text else c.textDisabled,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .semantics {
                    if (!label.isNullOrBlank()) contentDescription = label
                    if (isError) error(supportingText?.takeIf { it.isNotBlank() } ?: "输入有误")
                }
                .heightIn(min = if (singleLine) 48.dp else 76.dp)
                .clip(shape)
                .background(bg)
                .border(borderWidth, borderColor, shape)
                .padding(start = 12.dp, end = if (clearable) 2.dp else 12.dp),
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (leadingIcon != null) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = if (focused) c.accentInk else c.textSecondary,
                            modifier = Modifier
                                .padding(top = if (singleLine) 0.dp else 14.dp)
                                .size(18.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = if (singleLine) 10.dp else 12.dp),
                        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
                    ) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                text = placeholder,
                                style = Clear.type.body,
                                color = c.textTertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (clearable && enabled && value.isNotEmpty()) {
                        // 44dp 无障碍触控热区包裹 22dp 视觉圆徽，既不撑高单行输入框又舒适易点
                        Box(
                            modifier = Modifier
                                .size(CompactTouchTarget)
                                .clip(CircleShape)
                                .semantics { contentDescription = "清空输入" }
                                .clickable(role = Role.Button, onClickLabel = "清空输入") {
                                    haptics.perform(ClearHaptic.TICK)
                                    onValueChange("")
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(c.muted),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = ClearIcons.Close,
                                    contentDescription = null,
                                    tint = c.textSecondary,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    } else if (clearable) {
                        Spacer(Modifier.size(width = 10.dp, height = 1.dp))
                    }
                }
            },
        )
        if (!supportingText.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = supportingText,
                style = Clear.type.caption,
                color = if (isError) c.danger else c.textSecondary,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/**
 * 面向 Compose Foundation [TextFieldState] 的紧凑单/多行输入框（v2.10.0）：
 * 与字符串版 [ClearCompactField] 保持一致的 G² `field` 圆角、卡内凹陷底、44dp 清空按钮及聚焦/报错边框，
 * 原生隔离 CJK 组字状态且零多余重组。
 */
@ClearExperimentalApi
@Composable
fun ClearCompactField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    clearable: Boolean = true,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
    monospace: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    isError: Boolean = false,
    supportingText: String? = null,
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val inCard = LocalInCard.current
    val singleLine = lineLimits == TextFieldLineLimits.SingleLine
    var focused by remember { mutableStateOf(false) }
    val shape = Clear.shapes.field
    val bg = when {
        !enabled -> c.muted
        focused -> c.surface
        inCard -> c.recessed
        else -> c.surface
    }
    val borderWidth = if (focused || isError) 1.5.dp else 0.85.dp
    val borderColor = when {
        isError -> c.danger
        focused -> c.accent
        !enabled -> c.line
        else -> c.fieldBorder
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank() || trailingActions != null) {
            AdaptivePairLayout(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalGap = 8.dp,
                verticalGap = 6.dp,
                justifyEnd = true,
                primary = {
                    if (!label.isNullOrBlank()) {
                        Text(
                            text = label,
                            style = Clear.type.label,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isError) c.danger else if (focused) c.accentInk else c.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                secondary = {
                    if (trailingActions != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            content = trailingActions,
                        )
                    }
                },
            )
            Spacer(Modifier.height(6.dp))
        }
        BasicTextField(
            state = state,
            enabled = enabled,
            readOnly = readOnly,
            inputTransformation = inputTransformation,
            outputTransformation = outputTransformation,
            lineLimits = lineLimits,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            cursorBrush = SolidColor(if (isError) c.danger else c.accent),
            textStyle = (if (monospace) Clear.type.mono else Clear.type.body).copy(
                color = if (enabled) c.text else c.textDisabled,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .semantics {
                    if (!label.isNullOrBlank()) contentDescription = label
                    if (isError) error(supportingText?.takeIf { it.isNotBlank() } ?: "输入有误")
                }
                .heightIn(min = if (singleLine) 48.dp else 76.dp)
                .clip(shape)
                .background(bg)
                .border(borderWidth, borderColor, shape)
                .padding(start = 12.dp, end = if (clearable) 2.dp else 12.dp),
            decorator = { innerTextField ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (leadingIcon != null) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = if (focused) c.accentInk else c.textSecondary,
                            modifier = Modifier
                                .padding(top = if (singleLine) 0.dp else 14.dp)
                                .size(18.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = if (singleLine) 10.dp else 12.dp),
                        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
                    ) {
                        if (state.text.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                text = placeholder,
                                style = Clear.type.body,
                                color = c.textTertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (clearable && enabled && !readOnly && state.text.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(CompactTouchTarget)
                                .clip(CircleShape)
                                .semantics { contentDescription = "清空输入" }
                                .clickable(role = Role.Button, onClickLabel = "清空输入") {
                                    haptics.perform(ClearHaptic.TICK)
                                    state.clearText()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(c.muted),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = ClearIcons.Close,
                                    contentDescription = null,
                                    tint = c.textSecondary,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    } else if (clearable) {
                        Spacer(Modifier.size(width = 10.dp, height = 1.dp))
                    }
                }
            },
        )
        if (!supportingText.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = supportingText,
                style = Clear.type.caption,
                color = if (isError) c.danger else c.textSecondary,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** [LazyCardRow] 形状、底距与外分割线解析结果（纯函数，便于 JVM 单测核验首/中/尾/单行契约）。 */
internal data class LazyCardRowSpec(val shape: RoundedRectangularShape, val bottomSpacing: Dp, val drawOuterDivider: Boolean)

internal fun resolveLazyCardRowSpec(
    isFirst: Boolean,
    isLast: Boolean,
    divider: Boolean,
    shapes: ClearShapeTokens = ClearShapes,
): LazyCardRowSpec = LazyCardRowSpec(
    shape = shapes.cardSegment(top = isFirst, bottom = isLast),
    bottomSpacing = if (isLast) Space.card else 0.dp,
    drawOuterDivider = divider && !isLast,
)

/** 向上收回外层 `LazyColumn` 的 [by] 间距，使相邻卡片行在带全局 `spacedBy` 的列表中依然无缝拼接。 */
private fun Modifier.pullUpBy(by: Dp): Modifier = if (by <= 0.dp) {
    this
} else {
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val shift = by.roundToPx().coerceIn(0, placeable.height)
        layout(placeable.width, placeable.height - shift) {
            placeable.place(0, -shift)
        }
    }
}

/**
 * 供 `LazyColumn` 使用的零 `CardFlow` 副作用虚拟化单行卡段（规范 v2.2 / v2.5）：
 * - 首行上圆角、末行下圆角 + 卡片间距、中间行直角无缝衔接，浅色模式无双线接缝；
 * - [pullUpGap] > 0.dp 时对非首行自动抵消外层 `LazyColumn(verticalArrangement = Arrangement.spacedBy(gap))` 产生的断缝；
 * - 自动提供 `LocalInCard = true` 与 `LocalHorizontalGutter = 0.dp`。
 */
@Composable
fun LazyCardRow(
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    divider: Boolean = !isLast,
    dividerStartIndent: Dp = CardPadding,
    pullUpGap: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    val spec = resolveLazyCardRowSpec(isFirst = isFirst, isLast = isLast, divider = divider, shapes = Clear.shapes)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (!isFirst && pullUpGap > 0.dp) Modifier.pullUpBy(pullUpGap) else Modifier)
            .padding(horizontal = gutter)
            .padding(bottom = spec.bottomSpacing)
            .clip(spec.shape)
            .background(c.surface)
            .lightCardHairline(spec.shape, c.line, c.isDark, top = isFirst, bottom = isLast),
    ) {
        CompositionLocalProvider(
            LocalInCard provides true,
            LocalHorizontalGutter provides 0.dp,
            LocalSuppressRowDivider provides true,
        ) {
            content()
        }
        if (spec.drawOuterDivider) {
            ClearDivider(startIndent = dividerStartIndent)
        }
    }
}

/**
 * `LazyColumn` 声明式虚拟化卡片分组 DSL（规范 v2.3 / v2.5）：
 * 自动计算 `isFirst` / `isLast` 圆角与相邻单条分割线，支持 [pullUpGap] 兼容带全局行距的 `LazyColumn`。
 */
fun <T> LazyListScope.clearCardItems(
    items: List<T>,
    key: ((item: T) -> Any)? = null,
    contentType: (item: T) -> Any? = { "clearkit_card_row" },
    divider: Boolean = true,
    dividerStartIndent: Dp = CardPadding,
    pullUpGap: Dp = 0.dp,
    itemContent: @Composable ColumnScope.(item: T) -> Unit,
) {
    clearCardItemsIndexed(
        items = items,
        key = key?.let { k -> { _, item -> k(item) } },
        contentType = { _, item -> contentType(item) },
        divider = divider,
        dividerStartIndent = dividerStartIndent,
        pullUpGap = pullUpGap,
    ) { _, item ->
        itemContent(item)
    }
}

/** 带索引的 `LazyColumn` 声明式虚拟化卡片分组 DSL（规范 v2.3 / v2.5）。 */
fun <T> LazyListScope.clearCardItemsIndexed(
    items: List<T>,
    key: ((index: Int, item: T) -> Any)? = null,
    contentType: (index: Int, item: T) -> Any? = { _, _ -> "clearkit_card_row" },
    divider: Boolean = true,
    dividerStartIndent: Dp = CardPadding,
    pullUpGap: Dp = 0.dp,
    itemContent: @Composable ColumnScope.(index: Int, item: T) -> Unit,
) {
    val lastIndex = items.lastIndex
    itemsIndexed(
        items = items,
        key = key,
        contentType = contentType,
    ) { idx, item ->
        LazyCardRow(
            isFirst = idx == 0,
            isLast = idx == lastIndex,
            divider = divider && idx < lastIndex,
            dividerStartIndent = dividerStartIndent,
            pullUpGap = pullUpGap,
        ) {
            itemContent(idx, item)
        }
    }
}

/** 多段占比进度条的单个分段描述。 */
@Immutable
data class MetricSegment(
    val weight: Float,
    val color: Color,
    val label: String = "",
)

/** 将原始分段权重过滤无效值并按 [minVisualShare] 归一化（`Double` 累计防极大有限值之和溢出，纯函数可 JVM 单测）。 */
fun normalizeMetricWeights(
    weights: List<Float>,
    minVisualShare: Float = 0.02f,
): List<Float> {
    val positive = weights.filter { it.isFinite() && it > 0.0005f }
    if (positive.isEmpty()) return emptyList()
    val total = positive.sumOf { it.toDouble() }
    if (!total.isFinite() || total <= 0.0) return emptyList()
    val safeMin = if (minVisualShare.isFinite()) minVisualShare.toDouble() else 0.0
    val floor = safeMin.coerceIn(0.0, 1.0 / positive.size.toDouble())
    return positive.map { (it.toDouble() / total).coerceAtLeast(floor).toFloat() }
}

/** 构建 [StackedMetricBar] 的无障碍聚合描述文本（纯函数，可 JVM 单测）。 */
internal fun formatMetricBarDescription(segments: List<MetricSegment>): String {
    val valid = segments.filter { it.weight.isFinite() && it.weight > 0.0005f }
    if (valid.isEmpty()) return ""
    val total = valid.sumOf { it.weight.toDouble() }.coerceAtLeast(1e-6)
    return valid.mapNotNull { seg ->
        if (seg.label.isBlank()) return@mapNotNull null
        val pct = ((seg.weight / total) * 100.0).roundToInt().coerceIn(0, 100)
        "${seg.label} $pct%"
    }.joinToString("，")
}

/**
 * 多段占比进度条（规范 v2.2 / v2.5）：G² 胶囊裁剪，自动将分段 `label` 与百分比汇总输出给 TalkBack，
 * 并可选开启 [showLegend] 展示对应色点图例。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StackedMetricBar(
    segments: List<MetricSegment>,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    trackColor: Color = Clear.colors.muted,
    gap: Dp = 1.5.dp,
    showLegend: Boolean = false,
) {
    val valid = segments.filter { it.weight.isFinite() && it.weight > 0.0005f }
    val normalized = normalizeMetricWeights(valid.map { it.weight })
    val a11yDescription = remember(valid) { formatMetricBarDescription(valid) }
    val c = Clear.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(Clear.shapes.pill)
                .background(trackColor)
                .then(
                    if (a11yDescription.isNotEmpty()) {
                        Modifier.semantics { contentDescription = a11yDescription }
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (valid.isEmpty() || normalized.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(trackColor))
            } else {
                valid.forEachIndexed { idx, seg ->
                    Box(
                        Modifier
                            .weight(normalized[idx])
                            .fillMaxHeight()
                            .background(seg.color),
                    )
                }
            }
        }
        if (showLegend && valid.any { it.label.isNotBlank() }) {
            val total = valid.sumOf { it.weight.toDouble() }.coerceAtLeast(1e-6)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                valid.forEach { seg ->
                    if (seg.label.isNotBlank()) {
                        val pct = ((seg.weight / total) * 100.0).roundToInt().coerceIn(0, 100)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(seg.color))
                            Text(
                                text = "${seg.label} $pct%",
                                style = Clear.type.caption,
                                color = c.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
