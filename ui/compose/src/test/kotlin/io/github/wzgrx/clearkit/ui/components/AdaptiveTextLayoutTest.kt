package io.github.wzgrx.clearkit.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CK28-07 & CK28-08 高 DPI 与窄卡自适应排版决策纯 JVM 单测：
 * 覆盖页面宽度（280–840dp）、卡片实际宽度（112–280dp）、fontScale（1.0–2.0）与边界保护。
 */
class AdaptiveTextLayoutTest {
    @Test
    fun decidePairModeSwitchesFromInlineToStackedWhenWidthInsufficient() {
        // 常规宽度：primary + gap + secondary <= available -> INLINE
        assertEquals(
            AdaptivePairMode.INLINE,
            AdaptiveTextLayoutRules.decidePairMode(
                AdaptiveLayoutMetrics(
                    availableWidthPx = 400,
                    primaryWidthPx = 220,
                    secondaryWidthPx = 120,
                    horizontalGapPx = 16,
                ),
            ),
        )
        // 恰好贴边仍同行
        assertEquals(
            AdaptivePairMode.INLINE,
            AdaptiveTextLayoutRules.decidePairMode(
                AdaptiveLayoutMetrics(
                    availableWidthPx = 356,
                    primaryWidthPx = 220,
                    secondaryWidthPx = 120,
                    horizontalGapPx = 16,
                ),
            ),
        )
        // 超出 1px 即切 STACKED，防止数值/徽章/动作按钮挤压截断
        assertEquals(
            AdaptivePairMode.STACKED,
            AdaptiveTextLayoutRules.decidePairMode(
                AdaptiveLayoutMetrics(
                    availableWidthPx = 355,
                    primaryWidthPx = 220,
                    secondaryWidthPx = 120,
                    horizontalGapPx = 16,
                ),
            ),
        )
        // 零或负可用宽度安全回退 STACKED
        assertEquals(
            AdaptivePairMode.STACKED,
            AdaptiveTextLayoutRules.decidePairMode(
                AdaptiveLayoutMetrics(0, 100, 50, 8),
            ),
        )
    }

    @Test
    fun availableTextWidthAndRecommendedLinesAdaptAcrossCardWidthsAndFontScales() {
        val cardWidths = listOf(112f, 128f, 144f, 160f, 200f, 280f)
        val scales = listOf(1.0f, 1.15f, 1.3f, 1.5f, 2.0f)

        for (w in cardWidths) {
            val avail = AdaptiveTextLayoutRules.availableTextWidthDp(
                containerWidthDp = w,
                horizontalPaddingDp = 20f,
                chromeWidthDp = 16f,
                gapsDp = 8f,
            )
            assertTrue("可用文字宽度不得为负", avail >= 0f)
            for (scale in scales) {
                val lines = AdaptiveTextLayoutRules.recommendedLines(
                    availableWidthDp = avail,
                    fontScale = scale,
                    regularLines = 1,
                    compactLines = 3,
                )
                if (scale >= 1.25f || (avail / scale) < 150f) {
                    assertEquals("窄卡或大字号应自动放宽行数 ($w, $scale)", 3, lines)
                } else {
                    assertEquals("常规宽与常规字号保持精简行数 ($w, $scale)", 1, lines)
                }
            }
        }
        // 非有限 fontScale 安全归一化
        assertEquals(1, AdaptiveTextLayoutRules.recommendedLines(260f, Float.NaN, 1, 3))
    }
}
