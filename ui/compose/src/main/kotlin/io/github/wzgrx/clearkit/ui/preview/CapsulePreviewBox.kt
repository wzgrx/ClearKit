package io.github.wzgrx.clearkit.ui.preview

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import kotlinx.coroutines.launch

/** 悬浮胶囊预览外形（v2.5.0）。 */
@Immutable
enum class CapsulePreviewShape {
    /** 圆形悬浮球。 */
    CIRCLE,
    /** 胶囊圆角块。 */
    PILL,
    /** 贴边细条把手。 */
    BAR,
}

/** 计算悬浮胶囊松手后应吸附到物理右侧还是左侧（纯函数，可 JVM 单测）。 */
internal fun snapCapsulePreviewToRight(centerX: Float, containerWidth: Float): Boolean {
    if (containerWidth <= 0f) return true
    return centerX >= containerWidth / 2f
}

/**
 * 悬浮胶囊实时交互预览沙盒（v2.5.0）：
 * - 外框采用 G² `Clear.shapes.card` + `Clear.colors.recessed` 背景与可选网格点阵；
 * - 支持自由拖拽并在松手时按 `Clear.motion.fastSpatial` 弹簧自动贴边吸附（遵守 `Clear.reduceMotion` 与 RTL）；
 * - 点按胶囊实时切换“展开态（2×2 强调色圆点）/ 贴边收折把手态（竖条）”，即时检验尺寸与透明参数手感。
 */
@Composable
fun ClearCapsulePreviewBox(
    modifier: Modifier = Modifier,
    visualWidthDp: Int = 44,
    visualHeightDp: Int = 44,
    shape: CapsulePreviewShape = CapsulePreviewShape.CIRCLE,
    activeOpacity: Float = 0.90f,
    idleOpacity: Float = 0.56f,
    snapToEdge: Boolean = true,
    locked: Boolean = false,
    showGridDots: Boolean = true,
    height: Dp = 176.dp,
    hintText: String? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    val motion = Clear.motion
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()

    var collapsed by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var onRightEdge by remember(isRtl) { mutableStateOf(!isRtl) }

    val safeActiveAlpha = activeOpacity.coerceIn(0.25f, 1f)
    val safeIdleAlpha = idleOpacity.coerceIn(0.15f, 1f)
    val effectiveShape = if (collapsed) CapsulePreviewShape.BAR else shape
    val capsuleW = when (effectiveShape) {
        CapsulePreviewShape.BAR -> 8.dp
        CapsulePreviewShape.CIRCLE -> visualWidthDp.coerceIn(32, 72).dp
        CapsulePreviewShape.PILL -> visualWidthDp.coerceIn(36, 96).dp
    }
    val capsuleH = when (effectiveShape) {
        CapsulePreviewShape.BAR -> 44.dp
        CapsulePreviewShape.CIRCLE -> visualHeightDp.coerceIn(32, 72).dp
        CapsulePreviewShape.PILL -> visualHeightDp.coerceIn(32, 72).dp
    }
    val capsuleClip = when (effectiveShape) {
        CapsulePreviewShape.CIRCLE -> CircleShape
        CapsulePreviewShape.PILL, CapsulePreviewShape.BAR -> Clear.shapes.pill
    }
    val frameShape = Clear.shapes.card
    val dotColor = c.outline.copy(alpha = 0.25f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(frameShape)
            .background(c.recessed)
            .border(0.75.dp, c.line, frameShape)
            .then(
                if (showGridDots) {
                    Modifier.drawBehind {
                        val step = 18.dp.toPx()
                        val r = 1.25.dp.toPx()
                        var y = step
                        while (y < size.height - step * 0.4f) {
                            var x = step
                            while (x < size.width - step * 0.4f) {
                                drawCircle(color = dotColor, radius = r, center = Offset(x, y))
                                x += step
                            }
                            y += step
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val capW = with(density) { capsuleW.toPx() }
        val capH = with(density) { capsuleH.toPx() }
        val edgePad = with(density) { (if (collapsed) 4.dp else 10.dp).toPx() }
        val maxX = (boxW - capW - edgePad).coerceAtLeast(edgePad)
        val maxY = (boxH - capH - edgePad).coerceAtLeast(edgePad)

        val offsetX = remember { Animatable(if (onRightEdge) maxX else edgePad) }
        val offsetY = remember { Animatable(((boxH - capH) * 0.45f).coerceIn(edgePad, maxY)) }

        LaunchedEffect(boxW, boxH, capW, capH, onRightEdge, snapToEdge, collapsed) {
            val targetX = if (snapToEdge || collapsed) {
                if (onRightEdge) maxX else edgePad
            } else {
                offsetX.value.coerceIn(edgePad, maxX)
            }
            val targetY = offsetY.value.coerceIn(edgePad, maxY)
            if (reduce) {
                offsetX.snapTo(targetX)
                offsetY.snapTo(targetY)
            } else {
                launch { offsetX.animateTo(targetX, motion.fastSpatial) }
                launch { offsetY.animateTo(targetY, motion.fastSpatial) }
            }
        }

        val resolvedAlpha = if (dragging || !collapsed) safeActiveAlpha else safeIdleAlpha
        val capsuleDesc = buildString {
            append("悬浮胶囊预览，")
            append(if (collapsed) "贴边收折态" else "展开态")
            if (locked) append("，位置已锁定")
        }

        Box(
            modifier = Modifier
                .graphicsLayer {
                    // 预览盒采用物理左起点坐标系，确保 RTL 下拖拽方向与手指位移一致
                    translationX = if (isRtl) -(boxW - capW - offsetX.value) else offsetX.value
                    translationY = offsetY.value
                    alpha = resolvedAlpha
                    val scale = if (dragging) 1.06f else 1f
                    scaleX = scale
                    scaleY = scale
                }
                .size(width = capsuleW, height = capsuleH)
                .clip(capsuleClip)
                .background(if (collapsed) c.accent else c.surfaceElevated)
                .border(1.dp, if (collapsed) c.accent else c.fieldBorder, capsuleClip)
                .semantics {
                    role = Role.Button
                    contentDescription = capsuleDesc
                    stateDescription = if (collapsed) "已收折" else "已展开"
                    onClick(label = if (collapsed) "展开悬浮胶囊" else "收折为边沿把手") {
                        haptics.perform(ClearHaptic.TICK)
                        collapsed = !collapsed
                        true
                    }
                }
                .pointerInput(locked) {
                    detectTapGestures {
                        haptics.perform(ClearHaptic.TICK)
                        collapsed = !collapsed
                    }
                }
                .pointerInput(locked, snapToEdge, boxW, boxH, capW, capH, reduce) {
                    if (locked) return@pointerInput
                    detectDragGestures(
                        onDragStart = {
                            dragging = true
                            haptics.perform(ClearHaptic.TICK)
                        },
                        onDragEnd = {
                            dragging = false
                            val center = offsetX.value + capW / 2f
                            if (snapToEdge) {
                                val right = snapCapsulePreviewToRight(center, boxW)
                                onRightEdge = right
                                val destX = if (right) maxX else edgePad
                                scope.launch {
                                    if (reduce) offsetX.snapTo(destX)
                                    else offsetX.animateTo(destX, motion.fastSpatial)
                                }
                            }
                        },
                        onDragCancel = {
                            dragging = false
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val nx = (offsetX.value + dragAmount.x).coerceIn(edgePad, maxX)
                            val ny = (offsetY.value + dragAmount.y).coerceIn(edgePad, maxY)
                            scope.launch {
                                offsetX.snapTo(nx)
                                offsetY.snapTo(ny)
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val accentColor = c.accent
            val barInk = c.onAccent
            Canvas(Modifier.fillMaxSize()) {
                if (effectiveShape == CapsulePreviewShape.BAR) {
                    val barW = (size.width * 0.35f).coerceAtLeast(2.dp.toPx())
                    val barH = size.height * 0.45f
                    drawRoundRect(
                        color = barInk.copy(alpha = 0.85f),
                        topLeft = Offset((size.width - barW) / 2f, (size.height - barH) / 2f),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                } else {
                    val r = (minOf(size.width, size.height) * 0.11f).coerceIn(2.2.dp.toPx(), 4.5.dp.toPx())
                    val gap = r * 2.5f
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    drawCircle(accentColor, r, Offset(cx - gap / 2f, cy - gap / 2f))
                    drawCircle(accentColor, r, Offset(cx + gap / 2f, cy - gap / 2f))
                    drawCircle(accentColor, r, Offset(cx - gap / 2f, cy + gap / 2f))
                    drawCircle(accentColor, r, Offset(cx + gap / 2f, cy + gap / 2f))
                }
            }
        }

        val resolvedHint = hintText ?: when {
            locked -> "已锁定位置 · 点按胶囊切换展开/收折"
            snapToEdge -> "拖动松手自动贴边 · 点按胶囊切换形态"
            else -> "自由拖动测试手感 · 点按胶囊切换形态"
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .clip(Clear.shapes.pill)
                .background(c.surface.copy(alpha = 0.88f))
                .border(0.5.dp, c.line, Clear.shapes.pill)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = resolvedHint,
                style = Clear.type.micro,
                color = c.textSecondary,
                maxLines = 1,
            )
        }
    }
}
