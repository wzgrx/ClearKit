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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import kotlin.math.abs
import kotlin.math.roundToInt

/** 将任意连续值按范围与步数（或浮点步长 [stepSize]）吸附到离散刻度（纯函数，可 JVM 单测）。 */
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
        return (start + idx * stepSize).coerceIn(start, end)
    }
    if (steps <= 0) return clamped
    val intervals = steps + 1
    val fraction = ((clamped - start) / (end - start)).coerceIn(0f, 1f)
    val snappedIdx = (fraction * intervals).roundToInt().coerceIn(0, intervals)
    return start + (end - start) * (snappedIdx.toFloat() / intervals)
}

/** 计算滑块 `−` / `+` 微调按钮的单步增量（纯函数，支持 `0f..1f` 等小于 1 的浮点范围，不再错误 `coerceAtLeast(1f)`）。 */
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
 * 彻底消除轨道视觉起点（`thumbR`）与触控原点（`0`）的 11dp 偏移。
 */
fun sliderFractionForPosition(
    xPx: Float,
    widthPx: Float,
    thumbRadiusPx: Float,
): Float {
    val usable = (widthPx - thumbRadiusPx * 2f)
    if (usable <= 1f) return 0f
    return ((xPx - thumbRadiusPx) / usable).coerceIn(0f, 1f)
}

/**
 * 滑块单次手势拖拽状态机（纯逻辑，可 JVM 单测）：
 * 追踪手势内的 [lastEmitted]，彻底修复连续滑块（`steps == 0`）拖离初值后再拖回初值被跳过的问题。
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
    ): StepResult {
        val f = sliderFractionForPosition(xPx, widthPx, thumbRadiusPx)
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
 * 净界统一滑块（规范 v2.2.0）：
 * - 6dp 圆润轨道 + 22dp 悬浮白钮（含浅色清晰描边）+ 44dp 舒适触控热区；
 * - 修复连续滑块单次拖离再拖回初值被跳过的问题，精确扣除首尾 `thumbR` 触控偏移；
 * - 跨越离散刻度时触发 `TICK` 线性马达微震；
 * - 可选开启 [stepButtons]（44dp 热区 `−`/`+` 微调钮）、[presets]（快捷预设芯片）与 [onValueCommit]（拖拽期间本地缓冲、松手/点按一次提交，零掉帧）。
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
) {
    val c = Clear.colors
    val density = LocalDensity.current
    val thumbRadiusPx = with(density) { 11.dp.toPx() }
    val haptics by rememberUpdatedState(Clear.haptics)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestOnCommit by rememberUpdatedState(onValueCommit)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)
    val latestStepSize by rememberUpdatedState(stepSize)
    val latestEnabled by rememberUpdatedState(enabled)

    val externalClamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    var isDragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(externalClamped) }
    LaunchedEffect(externalClamped) {
        if (!isDragging) dragValue = externalClamped
    }

    val displayed = if (isDragging && onValueCommit != null) dragValue else externalClamped
    val latestDisplayed by rememberUpdatedState(displayed)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    val fraction = ((displayed - valueRange.start) / span).coerceIn(0f, 1f)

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
        )
        if (res.crossedBucket) haptics.perform(ClearHaptic.TICK)
        dragValue = res.value
        if (res.shouldEmit) {
            latestOnChange(res.value)
        }
        if (commitImmediately) {
            latestOnCommit?.invoke(res.value)
        }
    }

    fun finishDrag() {
        val finalVal = snapSliderValue(dragValue, latestRange, latestSteps, latestStepSize)
        dragValue = finalVal
        isDragging = false
        tracker.reset(finalVal)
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
                    progressBarRangeInfo = ProgressBarRangeInfo(displayed, valueRange, steps.coerceAtLeast(0))
                    if (enabled) {
                        setProgress { target ->
                            val next = snapSliderValue(target, valueRange, steps, stepSize)
                            dragValue = next
                            tracker.reset(next)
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
                        tracker.reset(latestDisplayed)
                        isDragging = false
                        dispatchPosition(offset.x, commitImmediately = true)
                        haptics.perform(ClearHaptic.TICK)
                        latestOnFinished?.invoke()
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            tracker.reset(latestDisplayed)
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
            Canvas(Modifier.fillMaxWidth().height(44.dp)) {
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
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(startX, cy - trackH / 2f),
                        size = Size(activeW, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                }
                if (steps in 1..24) {
                    val intervals = steps + 1
                    val dotR = 1.6.dp.toPx()
                    for (i in 1 until intervals) {
                        val tx = startX + usableW * (i.toFloat() / intervals)
                        drawCircle(
                            color = if (tx <= startX + activeW) tickColor else c.textTertiary.copy(alpha = 0.35f),
                            radius = dotR,
                            center = Offset(tx, cy),
                        )
                    }
                }
                val thumbX = startX + activeW
                drawCircle(color = thumbShadow, radius = thumbR + 1.5.dp.toPx(), center = Offset(thumbX, cy + 1.5.dp.toPx()))
                drawCircle(color = thumbColor, radius = thumbR, center = Offset(thumbX, cy))
                drawCircle(color = thumbBorder, radius = thumbR, center = Offset(thumbX, cy), style = Stroke(width = 1.dp.toPx()))
            }
        }
    }

    if (!stepButtons && presets.isEmpty()) {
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
                SliderStepButton(
                    symbol = "−",
                    label = "减少",
                    enabled = enabled && displayed > valueRange.start + 1e-4f,
                    onClick = {
                        val next = snapSliderValue(displayed - stepDelta(), valueRange, steps, stepSize)
                        dragValue = next
                        tracker.reset(next)
                        haptics.perform(ClearHaptic.TICK)
                        onValueChange(next)
                        onValueCommit?.invoke(next)
                        onValueChangeFinished?.invoke()
                    },
                )
            }
            sliderTrack(Modifier.weight(1f))
            if (stepButtons) {
                SliderStepButton(
                    symbol = "+",
                    label = "增加",
                    enabled = enabled && displayed < valueRange.endInclusive - 1e-4f,
                    onClick = {
                        val next = snapSliderValue(displayed + stepDelta(), valueRange, steps, stepSize)
                        dragValue = next
                        tracker.reset(next)
                        haptics.perform(ClearHaptic.TICK)
                        onValueChange(next)
                        onValueCommit?.invoke(next)
                        onValueChangeFinished?.invoke()
                    },
                )
            }
        }
        if (presets.isNotEmpty()) {
            val tolerance = (stepDelta() * 0.45f).coerceAtLeast(1e-3f)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                presets.forEach { preset ->
                    val clampedPreset = preset.coerceIn(valueRange.start, valueRange.endInclusive)
                    ClearChip(
                        label = presetLabel(clampedPreset),
                        selected = abs(displayed - clampedPreset) <= tolerance,
                        enabled = enabled,
                        onClick = {
                            dragValue = clampedPreset
                            tracker.reset(clampedPreset)
                            isDragging = false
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

/** 卡片内的滑块设置行：标题 + 右侧实时数值胶囊 + 底部平滑滑块（可选步进微调钮、快捷预设与缓冲提交）。 */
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
            )
        }
    }
}
