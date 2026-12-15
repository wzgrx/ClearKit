package io.github.wzgrx.clearkit.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** 自适应双元素排布模式（单次测量决策，零 `onTextLayout` 重组反馈循环）。 */
internal enum class AdaptivePairMode {
    INLINE,
    STACKED,
}

/** 结合可用宽度、字体缩放与测量宽度判定双元素是否同行或分行（纯函数，100% JVM 可单测）。 */
@Immutable
internal data class AdaptiveLayoutMetrics(
    val availableWidthPx: Int,
    val primaryWidthPx: Int,
    val secondaryWidthPx: Int,
    val horizontalGapPx: Int,
    val fontScale: Float = 1f,
)

internal object AdaptiveTextLayoutRules {
    /**
     * 当 `primaryWidth + gap + secondaryWidth <= availableWidth` 且主元素未被极度挤压时保持同行；
     * 窄宽、长徽章或大字号下自动切为上下分行，保证数值/主标题/操作按钮完整可读零 `...` 截断。
     */
    fun decidePairMode(metrics: AdaptiveLayoutMetrics): AdaptivePairMode {
        val avail = metrics.availableWidthPx
        if (avail <= 0) return AdaptivePairMode.STACKED
        val total = metrics.primaryWidthPx.toLong() + metrics.horizontalGapPx.toLong() + metrics.secondaryWidthPx.toLong()
        return if (total <= avail.toLong()) AdaptivePairMode.INLINE else AdaptivePairMode.STACKED
    }

    /** 计算组件扣除内外 chrome（边距、图标、徽章、箭头等）后的实际可用文字宽度。 */
    fun availableTextWidthDp(
        containerWidthDp: Float,
        horizontalPaddingDp: Float,
        chromeWidthDp: Float,
        gapsDp: Float,
    ): Float = (containerWidthDp - horizontalPaddingDp - chromeWidthDp - gapsDp).coerceAtLeast(0f)

    /** 依据实际可用卡片宽度与字号倍率推导推荐最大行数（常规宽 1–2 行，窄宽或大字号自动放宽）。 */
    fun recommendedLines(
        availableWidthDp: Float,
        fontScale: Float,
        regularLines: Int,
        compactLines: Int,
    ): Int {
        val safeScale = if (fontScale.isFinite() && fontScale > 0f) fontScale else 1f
        val effectiveDp = availableWidthDp / safeScale
        return if (effectiveDp < 150f || safeScale >= 1.25f) {
            max(regularLines, compactLines)
        } else {
            regularLines
        }
    }
}

/**
 * 单次测量双元素自适应排布（CK28-07）：
 * - 常规宽度放得下时同行排布（[justifyEnd] 控制第二元素靠尾端对齐还是紧跟主元素，[alignBottom] 控制底对齐或垂直居中）；
 * - 放不下时自动将第二元素下移至下一行并赋予主元素完整行宽自然折行，全过程在一次 `Layout` 测量内完成，零额外重组，自动支持 RTL。
 */
@Composable
internal fun AdaptivePairLayout(
    primary: @Composable () -> Unit,
    secondary: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 8.dp,
    verticalGap: Dp = 4.dp,
    justifyEnd: Boolean = true,
    alignBottom: Boolean = false,
) {
    Layout(
        modifier = modifier,
        content = {
            primary()
            secondary()
        },
    ) { measurables, constraints ->
        val maxW = constraints.maxWidth
        val gapX = horizontalGap.roundToPx()
        val gapY = verticalGap.roundToPx()

        if (measurables.isEmpty()) {
            return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        }
        if (measurables.size == 1) {
            val only = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
            val w = if (constraints.hasBoundedWidth && justifyEnd) maxW.coerceAtLeast(only.width) else only.width.coerceIn(constraints.minWidth, maxW)
            return@Layout layout(w, only.height.coerceAtLeast(constraints.minHeight)) {
                only.placeRelative(0, 0)
            }
        }

        val primaryM = measurables[0]
        val secondaryM = measurables[1]
        val loose = Constraints(
            minWidth = 0,
            maxWidth = if (constraints.hasBoundedWidth) maxW else Constraints.Infinity,
            minHeight = 0,
            maxHeight = constraints.maxHeight,
        )

        val secondaryPlaceable = secondaryM.measure(loose)
        val primaryMaxIntrinsic = if (constraints.hasBoundedWidth) {
            primaryM.maxIntrinsicWidth(constraints.maxHeight)
        } else {
            0
        }

        val mode = if (!constraints.hasBoundedWidth) {
            AdaptivePairMode.INLINE
        } else {
            AdaptiveTextLayoutRules.decidePairMode(
                AdaptiveLayoutMetrics(
                    availableWidthPx = maxW,
                    primaryWidthPx = primaryMaxIntrinsic,
                    secondaryWidthPx = secondaryPlaceable.width,
                    horizontalGapPx = gapX,
                ),
            )
        }

        if (mode == AdaptivePairMode.INLINE) {
            val primaryAvail = if (constraints.hasBoundedWidth) {
                (maxW - secondaryPlaceable.width - gapX).coerceAtLeast(0)
            } else {
                Constraints.Infinity
            }
            val primaryPlaceable = primaryM.measure(
                Constraints(
                    minWidth = 0,
                    maxWidth = primaryAvail,
                    minHeight = 0,
                    maxHeight = constraints.maxHeight,
                ),
            )
            val contentW = primaryPlaceable.width + gapX + secondaryPlaceable.width
            val layoutW = if (constraints.hasBoundedWidth && justifyEnd) {
                maxW.coerceAtLeast(contentW)
            } else {
                contentW.coerceIn(constraints.minWidth, maxW)
            }
            val layoutH = max(primaryPlaceable.height, secondaryPlaceable.height).coerceAtLeast(constraints.minHeight)
            val primaryY = if (alignBottom) layoutH - primaryPlaceable.height else (layoutH - primaryPlaceable.height) / 2
            val secondaryY = if (alignBottom) layoutH - secondaryPlaceable.height else (layoutH - secondaryPlaceable.height) / 2
            val secondaryX = if (justifyEnd) {
                (layoutW - secondaryPlaceable.width).coerceAtLeast(primaryPlaceable.width + gapX)
            } else {
                primaryPlaceable.width + gapX
            }
            layout(layoutW, layoutH) {
                primaryPlaceable.placeRelative(0, primaryY)
                secondaryPlaceable.placeRelative(secondaryX, secondaryY)
            }
        } else {
            val primaryPlaceable = primaryM.measure(loose)
            val layoutW = if (constraints.hasBoundedWidth && justifyEnd) {
                maxW
            } else {
                max(primaryPlaceable.width, secondaryPlaceable.width).coerceIn(constraints.minWidth, maxW)
            }
            val layoutH = (primaryPlaceable.height + gapY + secondaryPlaceable.height).coerceAtLeast(constraints.minHeight)
            layout(layoutW, layoutH) {
                primaryPlaceable.placeRelative(0, 0)
                secondaryPlaceable.placeRelative(0, primaryPlaceable.height + gapY)
            }
        }
    }
}
