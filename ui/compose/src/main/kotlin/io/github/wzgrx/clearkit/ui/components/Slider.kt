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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.ulp

private const val MAX_EXACT_DOUBLE_STEPS = 4_503_599_627_370_496.0 // 2^52

private fun isValidSliderRange(valueRange: ClosedFloatingPointRange<Float>): Boolean =
    valueRange.start.isFinite() &&
        valueRange.endInclusive.isFinite() &&
        valueRange.endInclusive >= valueRange.start

private fun safeClampToSliderRange(value: Float, start: Float, end: Float): Float {
    if (!start.isFinite()) return 0f
    if (!end.isFinite() || end <= start) return start
    return if (value.isFinite()) value.coerceIn(start, end) else start
}

private fun sliderFraction(value: Float, start: Float, end: Float): Float {
    val span = end.toDouble() - start.toDouble()
    if (!start.isFinite() || !end.isFinite() || span <= 0.0) return 0f
    val clamped = safeClampToSliderRange(value, start, end)
    return ((clamped.toDouble() - start.toDouble()) / span).coerceIn(0.0, 1.0).toFloat()
}

private fun sliderEffectiveSteps(
    start: Float,
    end: Float,
    steps: Int,
    stepSize: Float?,
): Int {
    val span = end.toDouble() - start.toDouble()
    if (!start.isFinite() || !end.isFinite() || span <= 0.0) return 0
    if (stepSize != null && stepSize.isFinite() && stepSize > 0f) {
        val stepD = stepSize.toDouble()
        val maxIdx = floor(span / stepD)
        if (!maxIdx.isFinite() || maxIdx <= 0.0) return 0
        val lastGrid = start.toDouble() + maxIdx * stepD
        val eps = maxOf(span * 1e-7, maxOf(abs(start), abs(end)).ulp.toDouble() * 4.0)
        val interiorCount = if (end.toDouble() - lastGrid > eps) maxIdx else (maxIdx - 1.0)
        return interiorCount.coerceIn(0.0, Int.MAX_VALUE.toDouble()).toInt()
    }
    return steps.coerceAtLeast(0)
}

private fun sliderTickFractions(
    start: Float,
    end: Float,
    steps: Int,
    stepSize: Float?,
): List<Float> {
    val span = end.toDouble() - start.toDouble()
    if (!start.isFinite() || !end.isFinite() || span <= 0.0) return emptyList()
    if (stepSize != null && stepSize.isFinite() && stepSize > 0f) {
        val stepD = stepSize.toDouble()
        val maxIdx = floor(span / stepD)
        if (!maxIdx.isFinite() || maxIdx < 1.0 || maxIdx > 25.0) return emptyList()
        val eps = maxOf(span * 1e-7, maxOf(abs(start), abs(end)).ulp.toDouble() * 4.0)
        val out = ArrayList<Float>()
        var i = 1L
        while (i <= maxIdx.toLong()) {
            val v = start.toDouble() + i * stepD
            if (v < end.toDouble() - eps) {
                out += ((v - start.toDouble()) / span).coerceIn(0.0, 1.0).toFloat()
            }
            i++
        }
        return if (out.size <= 24) out else emptyList()
    }
    if (steps !in 1..24) return emptyList()
    val intervals = steps + 1
    return List(steps) { idx -> (idx + 1).toFloat() / intervals }
}

/**
 * 将任意连续值按范围与步数（或浮点步长 [stepSize]）吸附到离散刻度（纯函数，可 JVM 单测）。
 * v2.5.0 修复步长不能整除区间时上界无法触达的问题；
 * v2.6.0 统一以 `Double` / `Long` 计算，彻底消除 `NaN` / 无穷 / `-Float.MAX_VALUE..Float.MAX_VALUE` 跨度溢出与 `steps = Int.MAX_VALUE` 溢出崩溃。
 */
fun snapSliderValue(
    raw: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    stepSize: Float? = null,
): Float {
    val start = valueRange.start
    val end = valueRange.endInclusive
    if (!start.isFinite() || !end.isFinite()) return start.takeIf { it.isFinite() } ?: 0f
    val span = end.toDouble() - start.toDouble()
    if (span <= 0.0) return start
    val clamped = safeClampToSliderRange(raw, start, end)
    if (stepSize != null && stepSize.isFinite() && stepSize > 0f) {
        val stepD = stepSize.toDouble()
        val maxIdx = floor(span / stepD)
        if (!maxIdx.isFinite() || maxIdx >= MAX_EXACT_DOUBLE_STEPS) return clamped
        val offsetD = clamped.toDouble() - start.toDouble()
        val idx = round(offsetD / stepD).coerceIn(0.0, maxIdx)
        val snappedD = (start.toDouble() + idx * stepD).coerceIn(start.toDouble(), end.toDouble())
        val distToSnapped = abs(snappedD - clamped.toDouble())
        val distToEnd = abs(end.toDouble() - clamped.toDouble())
        val eps = maxOf(span * 1e-9, maxOf(abs(start), abs(end)).ulp.toDouble() * 2.0)
        return if (distToEnd < distToSnapped - eps) end else snappedD.toFloat().coerceIn(start, end)
    }
    if (steps <= 0) return clamped
    val intervals = steps.toLong() + 1L
    val fraction = ((clamped.toDouble() - start.toDouble()) / span).coerceIn(0.0, 1.0)
    val snappedIdx = round(fraction * intervals.toDouble()).toLong().coerceIn(0L, intervals)
    return (start.toDouble() + span * (snappedIdx.toDouble() / intervals.toDouble())).toFloat().coerceIn(start, end)
}

/** 计算滑块 `−` / `+` 微调按钮的相邻合法目标刻度（纯函数，基于最近刻度 Float 精确比对避免 1e-6 容差卡步与尾段跳步）。 */
internal fun stepSliderValue(
    current: Float,
    direction: Int,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    stepSize: Float? = null,
): Float {
    val start = valueRange.start
    val end = valueRange.endInclusive
    if (!start.isFinite() || !end.isFinite()) return start.takeIf { it.isFinite() } ?: 0f
    val span = end.toDouble() - start.toDouble()
    if (span <= 0.0) return start
    val clamped = safeClampToSliderRange(current, start, end)
    if (direction == 0) return clamped
    if (direction < 0 && clamped <= start) return start
    if (direction > 0 && clamped >= end) return end

    if (stepSize != null && stepSize.isFinite() && stepSize > 0f) {
        val stepD = stepSize.toDouble()
        val maxIdx = floor(span / stepD)
        if (maxIdx.isFinite() && maxIdx >= 0.0 && maxIdx < MAX_EXACT_DOUBLE_STEPS) {
            fun tickAt(idx: Double): Float = (start.toDouble() + idx * stepD).toFloat().coerceIn(start, end)
            val lastGrid = tickAt(maxIdx)
            val hasTailEnd = lastGrid < end
            if (direction < 0 && hasTailEnd && clamped > lastGrid) {
                return lastGrid
            }
            val rawIdx = (clamped.toDouble() - start.toDouble()) / stepD
            val nearestIdx = round(rawIdx).coerceIn(0.0, maxIdx)
            val nearestVal = tickAt(nearestIdx)
            val targetIdx = if (direction < 0) {
                if (clamped <= nearestVal) (nearestIdx - 1.0).coerceAtLeast(0.0) else nearestIdx
            } else {
                if (clamped >= nearestVal) nearestIdx + 1.0 else nearestIdx
            }
            val candidate = if (targetIdx <= maxIdx) tickAt(targetIdx) else end
            return ensureSliderStepProgress(clamped, candidate, direction, start, end)
        }
    }
    if (steps > 0) {
        val intervals = steps.toLong() + 1L
        fun tickAt(idx: Long): Float =
            (start.toDouble() + span * (idx.toDouble() / intervals.toDouble())).toFloat().coerceIn(start, end)
        val rawIdx = ((clamped.toDouble() - start.toDouble()) / span) * intervals.toDouble()
        val nearestIdx = round(rawIdx).toLong().coerceIn(0L, intervals)
        val nearestVal = tickAt(nearestIdx)
        val targetIdx = if (direction < 0) {
            if (clamped <= nearestVal) (nearestIdx - 1L).coerceAtLeast(0L) else nearestIdx
        } else {
            if (clamped >= nearestVal) (nearestIdx + 1L).coerceAtMost(intervals) else nearestIdx
        }
        val candidate = tickAt(targetIdx)
        return ensureSliderStepProgress(clamped, candidate, direction, start, end)
    }
    val delta = span / 20.0
    val candidate = (clamped.toDouble() + direction * delta).coerceIn(start.toDouble(), end.toDouble()).toFloat()
    return ensureSliderStepProgress(clamped, candidate, direction, start, end)
}

private fun ensureSliderStepProgress(
    current: Float,
    candidate: Float,
    direction: Int,
    start: Float,
    end: Float,
): Float {
    if (candidate != current) return candidate
    return if (direction < 0) {
        Math.nextAfter(current, start.toDouble()).coerceIn(start, end)
    } else {
        Math.nextAfter(current, end.toDouble()).coerceIn(start, end)
    }
}

/** 计算滑块 `−` / `+` 微调按钮的单步增量（纯函数，支持极小/极大浮点范围与 `Int.MAX_VALUE` 步数）。 */
fun sliderStepDelta(
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    stepSize: Float? = null,
): Float {
    val start = valueRange.start
    val end = valueRange.endInclusive
    if (!start.isFinite() || !end.isFinite()) return 0f
    val span = end.toDouble() - start.toDouble()
    if (span <= 0.0) return 0f
    if (stepSize != null && stepSize.isFinite() && stepSize > 0f) {
        return minOf(stepSize.toDouble(), span).toFloat()
    }
    if (steps > 0) return (span / (steps.toLong() + 1L).toDouble()).toFloat()
    return (span / 20.0).toFloat()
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
    if (!xPx.isFinite() || !widthPx.isFinite() || !thumbRadiusPx.isFinite()) return 0f
    val usable = (widthPx - thumbRadiusPx * 2f)
    if (usable <= 1f) return 0f
    val ltr = ((xPx - thumbRadiusPx) / usable).coerceIn(0f, 1f)
    return if (isRtl) 1f - ltr else ltr
}

/**
 * 滑块单次手势拖拽状态机（CK28-09 稳定态重构，纯逻辑可 JVM 单测）：
 * 全部状态字段由 Compose Snapshot State 承载且仅在实际变化时写入，保留 Double 精度计算与 Long 桶逻辑，
 * 避免在高层组合函数逐帧读取拖拽状态导致整页重组。
 */
@Stable
internal class SliderDragTracker(initialValue: Float) {
    var lastEmitted by mutableFloatStateOf(if (initialValue.isFinite()) initialValue else 0f)
        private set
    private var lastBucketLong by mutableLongStateOf(-1L)
    val lastBucket: Int
        get() = lastBucketLong.coerceIn(-1L, Int.MAX_VALUE.toLong()).toInt()

    @Immutable
    data class StepResult(
        val value: Float,
        val shouldEmit: Boolean,
        val crossedBucket: Boolean,
    )

    fun reset(currentValue: Float) {
        val safe = if (currentValue.isFinite()) currentValue else 0f
        if (lastEmitted != safe) lastEmitted = safe
        if (lastBucketLong != -1L) lastBucketLong = -1L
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
        val start = valueRange.start
        val end = valueRange.endInclusive
        if (!isValidSliderRange(valueRange)) {
            val fallback = start.takeIf { it.isFinite() } ?: 0f
            return StepResult(value = fallback, shouldEmit = false, crossedBucket = false)
        }
        val span = end.toDouble() - start.toDouble()
        if (span <= 0.0) {
            return StepResult(value = start, shouldEmit = forceEmit, crossedBucket = false)
        }
        val f = sliderFractionForPosition(xPx, widthPx, thumbRadiusPx, isRtl = isRtl)
        val raw = (start.toDouble() + span * f.toDouble()).toFloat().coerceIn(start, end)
        val snapped = snapSliderValue(raw, valueRange, steps, stepSize)
        val offsetD = (snapped.toDouble() - start.toDouble()).coerceIn(0.0, span)
        val bucket: Long = when {
            stepSize != null && stepSize.isFinite() && stepSize > 0f -> {
                val ratio = offsetD / stepSize.toDouble()
                if (ratio.isFinite() && ratio < Long.MAX_VALUE.toDouble() / 2.0) ratio.roundToLong() else -1L
            }
            steps > 0 -> {
                val intervals = steps.toLong() + 1L
                ((offsetD / span) * intervals.toDouble()).roundToLong()
            }
            else -> ((offsetD / span) * 20.0).roundToLong()
        }
        val crossed = lastBucketLong != -1L && bucket != -1L && bucket != lastBucketLong
        if (lastBucketLong != bucket) {
            lastBucketLong = bucket
        }
        val discrete = steps > 0 || (stepSize != null && stepSize.isFinite() && stepSize > 0f)
        val relTol = maxOf(span * 1e-6, maxOf(abs(start), abs(end)).ulp.toDouble() * 2.0)
        val emit = forceEmit || discrete || abs(snapped.toDouble() - lastEmitted.toDouble()) > relTol
        if (emit && lastEmitted != snapped) {
            lastEmitted = snapped
        }
        return StepResult(value = snapped, shouldEmit = emit, crossedBucket = crossed)
    }
}

/**
 * 净界统一滑块（规范 v2.2 / v2.5 / v2.6）：
 * - 6dp 圆润轨道 + 22dp 悬浮白钮 + 44dp 舒适触控热区，完整支持 RTL 镜像；
 * - 拖拽期 `fraction` 延迟至 `Canvas` 内部绘制阶段读取，隔离外层与预设芯片 `FlowRow` 重组，保障 120Hz 丝滑拖拽；
 * - 完整防护反向区间、`NaN`/无穷、极大跨度与 `Int.MAX_VALUE` 步数；拖拽取消仅回滚不误触发提交；`stepSize` 与刻度/语义/预设共享统一刻度模型。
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
    presetLabel: (Float) -> String = { if (it.isFinite()) it.roundToInt().toString() else "—" },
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

    val validRange = isValidSliderRange(valueRange)
    val safeStart = if (validRange) valueRange.start else (valueRange.start.takeIf { it.isFinite() } ?: 0f)
    val safeEnd = if (validRange) valueRange.endInclusive else safeStart
    val safeRange = safeStart..safeEnd
    val hasPositiveSpan = safeEnd.toDouble() > safeStart.toDouble()
    val effectiveEnabled = enabled && validRange && hasPositiveSpan

    val latestRange by rememberUpdatedState(safeRange)
    val latestSteps by rememberUpdatedState(steps)
    val latestStepSize by rememberUpdatedState(stepSize)
    val latestEnabled by rememberUpdatedState(effectiveEnabled)

    val externalClamped = safeClampToSliderRange(value, safeStart, safeEnd)
    val latestExternalClamped by rememberUpdatedState(externalClamped)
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

    var widthPx by remember { mutableFloatStateOf(0f) }
    val tracker = remember { SliderDragTracker(externalClamped) }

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
        if (!isDraggingState.value) return
        val finalVal = snapSliderValue(dragValueState.floatValue, latestRange, latestSteps, latestStepSize)
        dragValueState.floatValue = finalVal
        isDraggingState.value = false
        tracker.reset(finalVal)
        latestOnPreview?.invoke(finalVal)
        latestOnCommit?.invoke(finalVal)
        latestOnFinished?.invoke()
    }

    fun cancelDrag() {
        if (!isDraggingState.value) return
        isDraggingState.value = false
        dragValueState.floatValue = latestExternalClamped
        tracker.reset(latestExternalClamped)
        latestOnPreview?.invoke(latestExternalClamped)
    }

    LaunchedEffect(effectiveEnabled) {
        if (!effectiveEnabled) cancelDrag()
    }

    val semanticSteps = remember(safeStart, safeEnd, steps, stepSize) {
        sliderEffectiveSteps(safeStart, safeEnd, steps, stepSize)
    }
    val tickFractions = remember(safeStart, safeEnd, steps, stepSize) {
        sliderTickFractions(safeStart, safeEnd, steps, stepSize)
    }

    val trackColor = if (effectiveEnabled) c.muted else c.muted.copy(alpha = 0.55f)
    val activeColor = if (effectiveEnabled) c.accent else c.textDisabled
    val tickColor = if (effectiveEnabled) c.surface.copy(alpha = 0.72f) else c.surface.copy(alpha = 0.4f)
    val thumbShadow = if (c.isDark) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.16f)
    val thumbColor = if (effectiveEnabled) Color.White else Color.White.copy(alpha = 0.75f)
    val thumbBorder = if (effectiveEnabled) c.accent.copy(alpha = if (c.isDark) 0.35f else 0.48f) else c.line

    val sliderTrack: @Composable (Modifier) -> Unit = { trackMod ->
        Box(
            modifier = trackMod
                .height(44.dp)
                .onSizeChanged { widthPx = it.width.toFloat() }
                .semantics(mergeDescendants = true) {
                    if (contentDescription != null) this.contentDescription = contentDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(displayedState.value, safeRange, semanticSteps)
                    if (effectiveEnabled) {
                        setProgress { target ->
                            if (!target.isFinite()) return@setProgress false
                            val next = snapSliderValue(target, safeRange, steps, stepSize)
                            if (next == displayedState.value) return@setProgress false
                            dragValueState.floatValue = next
                            tracker.reset(next)
                            latestOnPreview?.invoke(next)
                            latestOnChange(next)
                            latestOnCommit?.invoke(next)
                            latestOnFinished?.invoke()
                            true
                        }
                    }
                }
                .pointerInput(effectiveEnabled) {
                    if (!effectiveEnabled) return@pointerInput
                    detectTapGestures { offset ->
                        tracker.reset(displayedState.value)
                        isDraggingState.value = false
                        dispatchPosition(offset.x, commitImmediately = true)
                        haptics.perform(ClearHaptic.TICK)
                        latestOnFinished?.invoke()
                    }
                }
                .pointerInput(effectiveEnabled) {
                    if (!effectiveEnabled) return@pointerInput
                    try {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDraggingState.value = true
                                tracker.reset(displayedState.value)
                                dispatchPosition(offset.x)
                            },
                            onDragEnd = { finishDrag() },
                            onDragCancel = { cancelDrag() },
                        ) { change, _ ->
                            change.consume()
                            dispatchPosition(change.position.x)
                        }
                    } finally {
                        if (isDraggingState.value) cancelDrag()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // 绘制期直接读 displayedState.value，拖拽时仅重绘 Canvas，不触发外层与 FlowRow 重组
            Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                val fraction = sliderFraction(displayedState.value, safeStart, safeEnd)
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
                if (tickFractions.isNotEmpty()) {
                    val dotR = 1.6.dp.toPx()
                    tickFractions.forEach { frac ->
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
                    valueRange = safeRange,
                    widthPx = widthPx,
                    thumbRadiusPx = thumbRadiusPx,
                    isRtl = isRtl,
                    formatter = tooltipFormatter,
                )
            }
        }
    }

    val effectivePresets: List<Pair<Float, String>> = remember(labeledPresets, presets, safeStart, safeEnd, steps, stepSize, presetLabel) {
        if (labeledPresets.isNotEmpty()) {
            labeledPresets.mapNotNull { (v, lbl) ->
                if (!v.isFinite()) null
                else snapSliderValue(v, safeRange, steps, stepSize) to lbl
            }
        } else {
            presets.mapNotNull { v ->
                if (!v.isFinite()) null
                else {
                    val snapped = snapSliderValue(v, safeRange, steps, stepSize)
                    snapped to presetLabel(snapped)
                }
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
                val canDecrement by remember(effectiveEnabled, safeStart, safeEnd, displayedState) {
                    derivedStateOf { effectiveEnabled && displayedState.value > safeStart }
                }
                SliderStepButton(
                    symbol = "−",
                    label = "减少",
                    enabled = canDecrement,
                    onClick = {
                        val finalNext = stepSliderValue(displayedState.value, -1, safeRange, steps, stepSize)
                        dragValueState.floatValue = finalNext
                        tracker.reset(finalNext)
                        haptics.perform(ClearHaptic.TICK)
                        latestOnPreview?.invoke(finalNext)
                        latestOnChange(finalNext)
                        latestOnCommit?.invoke(finalNext)
                        latestOnFinished?.invoke()
                    },
                )
            }
            sliderTrack(Modifier.weight(1f))
            if (stepButtons) {
                val canIncrement by remember(effectiveEnabled, safeStart, safeEnd, displayedState) {
                    derivedStateOf { effectiveEnabled && displayedState.value < safeEnd }
                }
                SliderStepButton(
                    symbol = "+",
                    label = "增加",
                    enabled = canIncrement,
                    onClick = {
                        val finalNext = stepSliderValue(displayedState.value, +1, safeRange, steps, stepSize)
                        dragValueState.floatValue = finalNext
                        tracker.reset(finalNext)
                        haptics.perform(ClearHaptic.TICK)
                        latestOnPreview?.invoke(finalNext)
                        latestOnChange(finalNext)
                        latestOnCommit?.invoke(finalNext)
                        latestOnFinished?.invoke()
                    },
                )
            }
        }
        if (effectivePresets.isNotEmpty()) {
            // 预设芯片读外部/稳定态，拖拽期不随每帧 dragValue 重组
            val span = (safeEnd.toDouble() - safeStart.toDouble()).coerceAtLeast(0.0)
            val deltaD = sliderStepDelta(safeRange, steps, stepSize).toDouble()
            val tolerance = maxOf(deltaD * 0.45, span * 1e-6, maxOf(abs(safeStart), abs(safeEnd)).ulp.toDouble() * 4.0)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                effectivePresets.forEach { (clampedPreset, label) ->
                    ClearChip(
                        label = label,
                        selected = abs(externalClamped.toDouble() - clampedPreset.toDouble()) <= tolerance,
                        enabled = effectiveEnabled,
                        onClick = {
                            dragValueState.floatValue = clampedPreset
                            tracker.reset(clampedPreset)
                            isDraggingState.value = false
                            latestOnPreview?.invoke(clampedPreset)
                            latestOnChange(clampedPreset)
                            latestOnCommit?.invoke(clampedPreset)
                            latestOnFinished?.invoke()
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
    val value = valueState.value
    val fraction = sliderFraction(value, valueRange.start, valueRange.endInclusive)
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
    valueText: String = if (value.isFinite()) value.roundToInt().toString() else "—",
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
    steps: Int = 0,
    divider: Boolean = true,
    enabled: Boolean = true,
    changed: Boolean = false,
    onValueChangeFinished: (() -> Unit)? = null,
    stepButtons: Boolean = false,
    presets: List<Float> = emptyList(),
    onValueCommit: ((Float) -> Unit)? = null,
    presetLabel: (Float) -> String = { if (it.isFinite()) it.roundToInt().toString() else "—" },
    stepSize: Float? = null,
    valueFormatter: ((Float) -> String)? = null,
    onDragPreview: ((Float) -> Unit)? = null,
    showValueTooltip: Boolean = false,
    labeledPresets: List<Pair<Float, String>> = emptyList(),
) {
    val c = Clear.colors
    val validRange = isValidSliderRange(valueRange)
    val safeStart = if (validRange) valueRange.start else (valueRange.start.takeIf { it.isFinite() } ?: 0f)
    val safeEnd = if (validRange) valueRange.endInclusive else safeStart
    val clampedExternal = safeClampToSliderRange(value, safeStart, safeEnd)
    var liveValue by remember(clampedExternal, safeStart, safeEnd) { mutableFloatStateOf(clampedExternal) }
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
