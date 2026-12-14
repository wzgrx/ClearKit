package io.github.clearkit.starter.hook.ui

import io.github.wzgrx.clearkit.view.HostCapsuleMetrics
import io.github.wzgrx.clearkit.view.HostCapsuleSize
import io.github.wzgrx.clearkit.view.HostPanelPlacement
import io.github.wzgrx.clearkit.view.HostTouchBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleLogicTest {
    @Test
    fun touchAreaNeverBelowMinimum() {
        for (size in HostCapsuleSize.entries) {
            val (w, h) = HostCapsuleMetrics.touchDp(size, collapsed = false)
            val (vw, vh) = HostCapsuleMetrics.visualDp(size, collapsed = false)
            assertTrue(w >= HostCapsuleMetrics.TOUCH_MIN_DP && h >= HostCapsuleMetrics.TOUCH_MIN_DP && w >= vw && h >= vh)
            val (cw, ch) = HostCapsuleMetrics.touchDp(size, collapsed = true)
            assertTrue(cw >= HostCapsuleMetrics.TOUCH_MIN_DP && ch >= HostCapsuleMetrics.TOUCH_MIN_DP)
        }
    }

    @Test
    fun edgeSnapAndPanelPlacementDelegateToClearKitView() {
        assertTrue(HostCapsuleMetrics.snapToRightEdge(centerX = 430f, velocityX = 2400f, containerWidth = 1080f))
        assertFalse(HostCapsuleMetrics.snapToRightEdge(centerX = 650f, velocityX = -2400f, containerWidth = 1080f))

        val anchor = HostTouchBox(left = 960f, top = 500f, right = 1080f, bottom = 620f)
        val (x, y) = HostPanelPlacement.place(
            anchor = anchor,
            anchorOnRight = true,
            width = 300,
            height = 400,
            screenWidth = 1080,
            safeTop = 100,
            safeBottom = 2000,
            gap = 16,
            margin = 20,
        )
        assertEquals(960 - 16 - 300, x)
        assertEquals(560 - 200, y)
    }

    @Test
    fun hostThemePreservesDefaultAccentInjectionPoint() {
        assertEquals("#0B6E69", HostTheme.DEFAULT_ACCENT_HEX)
        assertTrue(TextSize.SECTION > TextSize.BODY)
        assertTrue(TextSize.BODY > TextSize.CAPTION)
    }

    @Test
    fun zhTextModesAndAsciiConversionAreStable() {
        val prev = ZhText.mode
        try {
            ZhText.mode = "hans"
            assertFalse(ZhText.traditional)
            assertEquals("设置页面", ZhText.convert("设置页面"))
            assertEquals("ClearKit", ZhText.convert("ClearKit"))

            ZhText.mode = "hant"
            assertTrue(ZhText.traditional)
            assertEquals("", ZhText.convert(""))
            assertEquals("ClearKit 123", ZhText.convert("ClearKit 123"))
        } finally {
            ZhText.mode = prev
        }
    }
}
