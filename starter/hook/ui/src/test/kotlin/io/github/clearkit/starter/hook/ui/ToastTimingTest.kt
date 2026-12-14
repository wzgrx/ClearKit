package io.github.clearkit.starter.hook.ui

import io.github.clearkit.starter.model.adapt.AdaptReport
import io.github.clearkit.starter.model.preview.PagePreviews
import io.github.wzgrx.clearkit.view.HostAdaptCardMode
import io.github.wzgrx.clearkit.view.HostPreviewStyleMapper
import io.github.wzgrx.clearkit.view.HostToastTiming
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToastTimingTest {
    @Test
    fun `plain toasts respect minimum floor and requested duration`() {
        assertEquals(HostToastTiming.MIN_DURATION_MS, HostToastTiming.timeout(500L, hasAction = false))
        assertEquals(4000L, HostToastTiming.timeout(4000L, hasAction = false, accessibilityRecommendedMs = null))
        assertEquals(2000L, HostToastTiming.timeout(2000L, hasAction = false, accessibilityRecommendedMs = 2000L))
    }

    @Test
    fun `toasts with a button stay long enough to tap it`() {
        assertEquals(HostToastTiming.MIN_ACTION_DURATION_MS, HostToastTiming.timeout(3000L, hasAction = true, accessibilityRecommendedMs = null))
        assertEquals(8000L, HostToastTiming.timeout(8000L, hasAction = true, accessibilityRecommendedMs = 8000L))
    }

    @Test
    fun `accessibility timeout wins when longer`() {
        assertEquals(30000L, HostToastTiming.timeout(4000L, hasAction = true, accessibilityRecommendedMs = 30000L))
        assertEquals(10000L, HostToastTiming.timeout(4000L, hasAction = false, accessibilityRecommendedMs = 10000L))
    }

    @Test
    fun `releasing a pressed toast leaves at least a moment`() {
        assertEquals(HostToastTiming.AFTER_RELEASE_MIN_MS, HostToastTiming.afterRelease(0L))
        assertEquals(5000L, HostToastTiming.afterRelease(5000L))
    }

    @Test
    fun `adaptCard maps all AdaptReport tiers to HostAdaptCardState`() {
        val ok = AdaptCard.buildResultState(
            AdaptReport(hostVersionName = "1.0.0", found = 10, total = 10, active = 6),
            pendingRestart = 0,
        )
        assertEquals(HostAdaptCardMode.RESULT, ok.mode)
        assertEquals(HostToastTone.OK, ok.tone)
        assertTrue(ok.autoCloseMs > 0L)

        val restart = AdaptCard.buildResultState(
            AdaptReport(hostVersionName = "1.0.0", found = 10, total = 10, active = 4, restart = listOf("开屏净化", "底栏精简")),
            pendingRestart = 2,
            playing = false,
        )
        assertEquals(HostAdaptCardMode.RESULT, restart.mode)
        assertEquals("立即重开", restart.primaryActionLabel)
        assertEquals("重开生效 2", restart.collapsedPillLabel)

        val unavailable = AdaptCard.buildResultState(
            AdaptReport(
                hostVersionName = "1.0.0",
                found = 8,
                total = 10,
                active = 5,
                unavailable = listOf(AdaptReport.Issue("示例功能", "这一版找不到目标方法")),
            ),
            pendingRestart = 0,
        )
        assertEquals(HostAdaptCardMode.WARNING, unavailable.mode)
        assertEquals(HostToastTone.WARN, unavailable.tone)
        assertEquals("查看详情", unavailable.primaryActionLabel)
    }

    @Test
    fun `settingsSheet converts PagePreviews pages into HostPreviewPage`() {
        val colors = clearViewColors(ViewAccent.Teal, dark = false)
        for (page in PagePreviews.ALL) {
            val values = page.settings.associate { it.key to it.default }
            val (hostPage, lookup) = SettingsSheet.convertPreviewPage(page, values)
            assertTrue(hostPage.title.contains(page.title))
            assertTrue(hostPage.blocks.isNotEmpty())
            assertTrue(lookup.isNotEmpty())
            for (block in hostPage.blocks) {
                assertNotNull(HostPreviewStyleMapper.resolve(block, colors))
            }
        }
    }
}
