package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 将任意连续值按范围与步数（或浮点步长 [stepSize]）吸附到离散刻度（纯函数，可 JVM 单测）。
 * v2.5.0 修复步长不能整除区间（如 `0f..10f` 配 `stepSize = 3f`）时上界无法触达的问题：若上界更近则吸附到 `endInclusive`。
 */
fun snapSliderValue(
    raw: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    stepSize: Float? = null,
): Float {
    val start = valueRange.start
    val end = valueRange.endInclusive
    if (end <= start) return start
    val clamped = raw.coerceIn(start, end)
    if (stepSize != null && stepSize.isFinite() && stepSize > 0f) {
        val idx = ((clamped - start) / stepSize).roundToInt()
        val snapped = (start + idx * stepSize).coerceIn(start, end)
        return if (abs(end - clamped) < abs(snapped - clamped) - 1e-5f) end else snapped
    }
    if (steps <= 0) return clamped
    val intervals = steps + 1
    val fraction = ((clamped - start) / (end - start)).coerceIn(0f, 1f)
    val snappedIdx = (fraction * intervals).roundToInt().coerceIn(0, intervals)
    return start + (end - start) * (snappedIdx.toFloat() / intervals)
}

/** 计算滑块 `−` / `+` 微调按钮的单步增量（纯函数，支持 `0f..1f` 等小于 1 的浮点范围）。 */
fun sliderStepDelta(
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    stepSize: Float? = null,
): Float {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0f)
    if (span <= 0f) return 0f
    if (stepSize != null && stepSize.isFinite() && stepSize > 0f) {
        return stepSize.coerceAtMost(span)
    }
    if (steps > 0) return span / (steps + 1)
    return (span / 20f).coerceAtMost(span)
}

/**
 * 将触控水平像素坐标 [xPx] 精确映射到扣除首尾滑块半径 [thumbRadiusPx] 后的轨道比例 `[0f, 1f]`（纯函数，可 JVM 单测）。
 * v2.5.0 新增 [isRtl] 支持 RTL 从右向左递增镜像。
 */
@JvmOverloads
fun sliderFractionForPosition(
    xPx: Float,
    widthPx: Float,
    thumbRadiusPx: Float,
    isRtl: Boolean = false,
): Float {
    val usable = (widthPx - thumbRadiusPx * 2f)
    if (usable <= 1f) return 0f
    val ltr = ((xPx - thumbRadiusPx) / usable).coerceIn(0f, 1f)
    return if (isRtl) 1f - ltr else ltr
}

/**
 * 滑块单次手势拖拽状态机（纯逻辑，可 JVM 单测）：
 * 追踪手势内的 [lastEmitted]，彻底修复连续滑块（`steps == 0`）拖离初值后再拖回初值被跳过的问题，并支持 RTL。
 */
internal class SliderDragTracker(initialValue: Float) {
    var lastEmitted: Float = initialValue
        private set
    var lastBucket: Int = -1
        private set

    data class StepResult(
        val value: Float,
        val shouldEmit: Boolean,
        val crossedBucket: Boolean,
    )

    fun reset(currentValue: Float) {
        lastEmitted = currentValue
        lastBucket = -1
    }

    fun step(
        xPx: Float,
        widthPx: Float,
        thumbRadiusPx: Float,
        valueRange: ClosedFloatingPointRange<Float>,
        steps: Int,
        forceEmit: Boolean = false,
        stepSize: Float? = null,
        isRtl: Boolean = false,
    ): StepResult {
        val f = sliderFractionForPosition(xPx, widthPx, thumbRadiusPx, isRtl = isRtl)
        val raw = valueRange.start + (valueRange.endInclusive - valueRange.start) * f
        val snapped = snapSliderValue(raw, valueRange, steps, stepSize)
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
        val bucket = when {
            stepSize != null && stepSize.isFinite() && stepSize > 0f -> ((snapped - valueRange.start) / stepSize).roundToInt()
            steps > 0 -> (((snapped - valueRange.start) / span) * (steps + 1)).roundToInt()
            else -> (((snapped - valueRange.start) / span) * 20f).roundToInt()
        }
        val crossed = lastBucket != -1 && bucket != lastBucket
        lastBucket = bucket
        val discrete = steps > 0 || (stepSize != null && stepSize.isFinite() && stepSize > 0f)
        val emit = forceEmit || discrete || abs(snapped - lastEmitted) > 1e-5f
        if (emit) lastEmitted = snapped
        return StepResult(value = snapped, shouldEmit = emit, crossedBucket = crossed)
    }
}

/**
 * 净界统一滑块（规范 v2.2 / v2.5）：
 * - 6dp 圆润轨道 + 22dp 悬浮白钮 + 44dp 舒适触控热区，完整支持 RTL 镜像；
 * - 拖拽期 `fraction` 延迟至 `Canvas` 内部绘制阶段读取，隔离外层与预设芯片 `FlowRow` 重组，保障 120Hz 丝滑拖拽；
 * - 支持非整除步进（边界不卡死）、独立 [onDragPreview] 实时预览、[showValueTooltip] 拖拽悬浮 G² 数值气泡、
 *   以及带自定义标签映射的 [labeledPresets]。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    contentDescription: String? = null,
    stepButtons: Boolean = false,
    presets: List<Float> = emptyList(),
    onValueCommit: ((Float) -> Unit)? = null,
    presetLabel: (Float) -> String = { it.roundToInt().toString() },
    stepSize: Float? = null,
    onDragPreview: ((Float) -> Unit)? = null,
    showValueTooltip: Boolean = false,
    tooltipFormatter: (Float) -> String = presetLabel,
    labeledPresets: List<Pair<Float, String>> = emptyList(),
) {
    val c = Clear.colors
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val latestIsRtl by rememberUpdatedState(isRtl)
    val thumbRadiusPx = with(density) { 11.dp.toPx() }
    val haptics by rememberUpdatedState(Clear.haptics)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestOnCommit by rememberUpdatedState(onValueCommit)
    val latestOnPreview by rememberUpdatedState(onDragPreview)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)
    val latestStepSize by rememberUpdatedState(stepSize)
    val latestEnabled by rememberUpdatedState(enabled)

    val externalClamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val isDraggingState = remember { mutableStateOf(false) }
    val dragValueState = remember { mutableFloatStateOf(externalClamped) }
    LaunchedEffect(externalClamped) {
        if (!isDraggingState.value) dragValueState.floatValue = externalClamped
    }

    val displayedState: State<Float> = remember(externalClamped, onValueCommit, onDragPreview) {
        derivedStateOf {
            if (isDraggingState.value && (onValueCommit != null || onDragPreview != null)) {
                dragValueState.floatValue
            } else {
                externalClamped
            }
        }
    }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)

    var widthPx by remember { mutableFloatStateOf(0f) }
    val tracker = remember { SliderDragTracker(externalClamped) }

    fun stepDelta(): Float = sliderStepDelta(latestRange, latestSteps, latestStepSize)

    fun dispatchPosition(x: Float, commitImmediately: Boolean = false) {
        if (!latestEnabled || widthPx <= 0f) return
        val res = tracker.step(
            xPx = x,
            widthPx = widthPx,
            thumbRadiusPx = thumbRadiusPx,
            valueRange = latestRange,
            steps = latestSteps,
            forceEmit = commitImmediately,
            stepSize = latestStepSize,
            isRtl = latestIsRtl,
        )
        if (res.crossedBucket) haptics.perform(ClearHaptic.TICK)
        dragValueState.floatValue = res.value
        if (res.shouldEmit) {
            latestOnPreview?.invoke(res.value)
            latestOnChange(res.value)
        }
        if (commitImmediately) {
            latestOnCommit?.invoke(res.value)
        }
    }

    fun finishDrag() {
        val finalVal = snapSliderValue(dragValueState.floatValue, latestRange, latestSteps, latestStepSize)
        dragValueState.floatValue = finalVal
        isDraggingState.value = false
        tracker.reset(finalVal)
        latestOnPreview?.invoke(finalVal)
        latestOnCommit?.invoke(finalVal)
        latestOnFinished?.invoke()
    }

    val trackColor = if (enabled) c.muted else c.muted.copy(alpha = 0.55f)
    val activeColor = if (enabled) c.accent else c.textDisabled
    val tickColor = if (enabled) c.surface.copy(alpha = 0.72f) else c.surface.copy(alpha = 0.4f)
    val thumbShadow = if (c.isDark) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.16f)
    val thumbColor = if (enabled) Color.White else Color.White.copy(alpha = 0.75f)
    val thumbBorder = if (enabled) c.accent.copy(alpha = if (c.isDark) 0.35f else 0.48f) else c.line

    val sliderTrack: @Composable (Modifier) -> Unit = { trackMod ->
        Box(
            modifier = trackMod
                .height(44.dp)
                .onSizeChanged { widthPx = it.width.toFloat() }
                .semantics(mergeDescendants = true) {
                    if (contentDescription != null) this.contentDescription = contentDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(displayedState.value, valueRange, steps.coerceAtLeast(0))
                    if (enabled) {
                        setProgress { target ->
                            val next = snapSliderValue(target, valueRange, steps, stepSize)
                            dragValueState.floatValue = next
                            tracker.reset(next)
                            onDragPreview?.invoke(next)
                            onValueChange(next)
                            onValueCommit?.invoke(next)
                            onValueChangeFinished?.invoke()
                            true
                        }
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        tracker.reset(displayedState.value)
                        isDraggingState.value = false
                        dispatchPosition(offset.x, commitImmediately = true)
                        haptics.perform(ClearHaptic.TICK)
                        latestOnFinished?.invoke()
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDraggingState.value = true
                            tracker.reset(displayedState.value)
                            dispatchPosition(offset.x)
                        },
                        onDragEnd = { finishDrag() },
                        onDragCancel = { finishDrag() },
                    ) { change, _ ->
                        change.consume()
                        dispatchPosition(change.position.x)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // 绘制期直接读 displayedState.value，拖拽时仅重绘 Canvas，不触发外层与 FlowRow 重组
            Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                val fraction = ((displayedState.value - valueRange.start) / span).coerceIn(0f, 1f)
                val rtl = layoutDirection == LayoutDirection.Rtl
                val thumbR = 11.dp.toPx()
                val trackH = 6.dp.toPx()
                val usableW = (size.width - thumbR * 2f).coerceAtLeast(1f)
                val cy = size.height / 2f
                val startX = thumbR
                val activeW = usableW * fraction

                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(startX, cy - trackH / 2f),
                    size = Size(usableW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                )
                if (activeW > 0f) {
                    val activeLeft = if (rtl) startX + usableW - activeW else startX
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(activeLeft, cy - trackH / 2f),
                        size = Size(activeW, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                }
                if (steps in 1..24) {
                    val intervals = steps + 1
                    val dotR = 1.6.dp.toPx()
                    for (i in 1 until intervals) {
                        val frac = i.toFloat() / intervals
                        val tx = if (rtl) startX + usableW * (1f - frac) else startX + usableW * frac
                        val inside = frac <= fraction + 1e-4f
                        drawCircle(
                            color = if (inside) tickColor else c.textTertiary.copy(alpha = 0.35f),
                            radius = dotR,
                            center = Offset(tx, cy),
                        )
                    }
                }
                val thumbX = if (rtl) startX + usableW - activeW else startX + activeW
                drawCircle(color = thumbShadow, radius = thumbR + 1.5.dp.toPx(), center = Offset(thumbX, cy + 1.5.dp.toPx()))
                drawCircle(color = thumbColor, radius = thumbR, center = Offset(thumbX, cy))
                drawCircle(color = thumbBorder, radius = thumbR, center = Offset(thumbX, cy), style = Stroke(width = 1.dp.toPx()))
            }

            if (showValueTooltip && isDraggingState.value && widthPx > 0f) {
                SliderTooltipOverlay(
                    valueState = displayedState,
                    valueRange = valueRange,
                    widthPx = widthPx,
                    thumbRadiusPx = thumbRadiusPx,
                    isRtl = isRtl,
                    formatter = tooltipFormatter,
                )
            }
        }
    }

    val effectivePresets: List<Pair<Float, String>> = remember(labeledPresets, presets, valueRange, presetLabel) {
        if (labeledPresets.isNotEmpty()) {
            labeledPresets.map { (v, lbl) -> v.coerceIn(valueRange.start, valueRange.endInclusive) to lbl }
        } else {
            presets.map { v ->
                val clamped = v.coerceIn(valueRange.start, valueRange.endInclusive)
                clamped to presetLabel(clamped)
            }
        }
    }

    if (!stepButtons && effectivePresets.isEmpty()) {
        sliderTrack(modifier.fillMaxWidth())
        return
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (stepButtons) {
                val canDecrement by remember(enabled, valueRange) {
                    derivedStateOf { enabled && displayedState.value > valueRange.start + 1e-4f }
                }
                SliderStepButton(
                    symbol = "−",
                    label = "减少",
                    enabled = canDecrement,
                    onClick = {
                        val cur = displayedState.value
                        val candidate = cur - stepDelta()
                        val next = snapSliderValue(candidate, valueRange, steps, stepSize)
                        val finalNext = if (abs(next - cur) < 1e-5f && cur > valueRange.start) {
                            candidate.coerceIn(valueRange.start, valueRange.endInclusive)
                        } else {
                            next
                        }
                        dragValueState.floatValue = finalNext
                        tracker.reset(finalNext)
                        haptics.perform(ClearHaptic.TICK)
                        onDragPreview?.invoke(finalNext)
                        onValueChange(finalNext)
                        onValueCommit?.invoke(finalNext)
                        onValueChangeFinished?.invoke()
                    },
                )
            }
            sliderTrack(Modifier.weight(1f))
            if (stepButtons) {
                val canIncrement by remember(enabled, valueRange) {
                    derivedStateOf { enabled && displayedState.value < valueRange.endInclusive - 1e-4f }
                }
                SliderStepButton(
                    symbol = "+",
                    label = "增加",
                    enabled = canIncrement,
                    onClick = {
                        val cur = displayedState.value
                        val candidate = cur + stepDelta()
                        val next = snapSliderValue(candidate, valueRange, steps, stepSize)
                        val finalNext = if (abs(next - cur) < 1e-5f && cur < valueRange.endInclusive) {
                            candidate.coerceIn(valueRange.start, valueRange.endInclusive)
                        } else {
                            next
                        }
                        dragValueState.floatValue = finalNext
                        tracker.reset(finalNext)
                        haptics.perform(ClearHaptic.TICK)
                        onDragPreview?.invoke(finalNext)
                        onValueChange(finalNext)
                        onValueCommit?.invoke(finalNext)
                        onValueChangeFinished?.invoke()
                    },
                )
            }
        }
        if (effectivePresets.isNotEmpty()) {
            // 预设芯片读外部/稳定态，拖拽期不随每帧 dragValue 重组
            val tolerance = (stepDelta() * 0.45f).coerceAtLeast(1e-3f)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                effectivePresets.forEach { (clampedPreset, label) ->
                    ClearChip(
                        label = label,
                        selected = abs(externalClamped - clampedPreset) <= tolerance,
                        enabled = enabled,
                        onClick = {
                            dragValueState.floatValue = clampedPreset
                            tracker.reset(clampedPreset)
                            isDraggingState.value = false
                            onDragPreview?.invoke(clampedPreset)
                            onValueChange(clampedPreset)
                            onValueCommit?.invoke(clampedPreset)
                            onValueChangeFinished?.invoke()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderTooltipOverlay(
    valueState: State<Float>,
    valueRange: ClosedFloatingPointRange<Float>,
    widthPx: Float,
    thumbRadiusPx: Float,
    isRtl: Boolean,
    formatter: (Float) -> String,
) {
    val c = Clear.colors
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    val value = valueState.value
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val usableW = (widthPx - thumbRadiusPx * 2f).coerceAtLeast(1f)
    val centerOffsetPx = if (isRtl) {
        (0.5f - fraction) * usableW
    } else {
        (fraction - 0.5f) * usableW
    }
    Box(
        modifier = Modifier
            .offset(y = (-34).dp)
            .graphicsLayer { translationX = centerOffsetPx }
            .clip(Clear.shapes.pill)
            .background(c.inverseSurface)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = formatter(value),
            style = Clear.type.micro,
            fontWeight = FontWeight.Bold,
            color = c.onInverseSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SliderStepButton(
    symbol: String,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = Clear.colors
    val shape = Clear.shapes.block
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(shape)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(shape)
                .background(if (enabled) c.recessed else c.muted)
                .border(0.75.dp, if (enabled) c.fieldBorder else c.line, shape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = symbol,
                style = Clear.type.itemStrong,
                color = if (enabled) c.text else c.textDisabled,
                maxLines = 1,
            )
        }
    }
}

/** 卡片内的滑块设置行：标题 + 右侧实时数值胶囊 + 底部平滑滑块（可选步进微调钮、快捷预设、拖拽悬浮气泡与缓冲提交）。 */
@Composable
fun SliderRow(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    summary: String? = null,
    valueText: String = value.roundToInt().toString(),
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
    steps: Int = 0,
    divider: Boolean = true,
    enabled: Boolean = true,
    changed: Boolean = false,
    onValueChangeFinished: (() -> Unit)? = null,
    stepButtons: Boolean = false,
    presets: List<Float> = emptyList(),
    onValueCommit: ((Float) -> Unit)? = null,
    presetLabel: (Float) -> String = { it.roundToInt().toString() },
    stepSize: Float? = null,
    valueFormatter: ((Float) -> String)? = null,
    onDragPreview: ((Float) -> Unit)? = null,
    showValueTooltip: Boolean = false,
    labeledPresets: List<Pair<Float, String>> = emptyList(),
) {
    val c = Clear.colors
    var liveValue by remember(value) { mutableFloatStateOf(value.coerceIn(valueRange.start, valueRange.endInclusive)) }
    val resolvedValueText = valueFormatter?.invoke(liveValue) ?: valueText
    CardRow(divider) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CardPadding, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (changed) {
                            Box(
                                Modifier
                                    .padding(end = 6.dp)
                                    .width(6.dp)
                                    .height(6.dp)
                                    .clip(Clear.shapes.pill)
                                    .background(c.accent),
                            )
                        }
                        Text(
                            title,
                            style = Clear.type.item,
                            color = if (enabled) c.text else c.textDisabled,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!summary.isNullOrEmpty()) {
                        Text(
                            summary,
                            style = Clear.type.caption,
                            color = if (enabled) c.textSecondary else c.textDisabled,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    resolvedValueText,
                    style = Clear.type.caption,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) c.accentInk else c.textDisabled,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(Clear.shapes.rounded(8.dp))
                        .background(if (enabled) c.accentSoft else c.muted)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            ClearSlider(
                value = value,
                onValueChange = { next ->
                    liveValue = next
                    onValueChange(next)
                },
                enabled = enabled,
                valueRange = valueRange,
                steps = steps,
                onValueChangeFinished = onValueChangeFinished,
                contentDescription = "$title $resolvedValueText",
                stepButtons = stepButtons,
                presets = presets,
                onValueCommit = onValueCommit?.let { commit ->
                    { finalVal ->
                        liveValue = finalVal
                        commit(finalVal)
                    }
                },
                presetLabel = presetLabel,
                stepSize = stepSize,
                onDragPreview = { previewVal ->
                    liveValue = previewVal
                    onDragPreview?.invoke(previewVal)
                },
                showValueTooltip = showValueTooltip,
                tooltipFormatter = valueFormatter ?: presetLabel,
                labeledPresets = labeledPresets,
            )
        }
    }
}
