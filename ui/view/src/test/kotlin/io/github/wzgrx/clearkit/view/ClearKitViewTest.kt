package io.github.wzgrx.clearkit.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ClearKit View 端单测：强调色推导与对比度、十六进制解析、场景色、ViewMotion 全阻尼域安全性。 */
class ClearKitViewTest {

    @Test
    fun viewAccentPresetsAndCustomSeedsMeetWcagAaContrast() {
        val accents = listOf(
            ViewAccent.Teal,
            ViewAccent.Rose,
            ViewAccent.Copper,
            ViewAccent.from(0xFFF59E0B.toInt()),
            ViewAccent.from(0xFF06B6D4.toInt()),
            ViewAccent.from(0xFF7C3AED.toInt()),
        )
        for (accent in accents) {
            for (dark in listOf(false, true)) {
                val c = clearViewColors(accent, dark)
                val inkRatio = viewContrastRatio(c.accentInk, c.surface)
                assertTrue("View 端 accentInk 对比度应 ≥ 4.5，实测 $inkRatio (dark=$dark)", inkRatio >= 4.5)
                val bodyRatio = viewContrastRatio(c.text, c.surface)
                assertTrue("View 端正文对比度应 ≥ 7.0，实测 $bodyRatio", bodyRatio >= 7.0)
            }
        }
    }

    @Test
    fun parseViewAccentHandlesSixAndEightDigitHexCleanly() {
        assertEquals(0xFFA95728.toInt(), parseViewAccent("#A95728"))
        assertEquals(0xFFA95728.toInt(), parseViewAccent("a95728"))
        assertEquals(0xFFA95728.toInt(), parseViewAccent("#80A95728"))
        assertNull(parseViewAccent(""))
        assertNull(parseViewAccent("#12345"))
        assertNull(parseViewAccent("GGGGGG"))
    }

    @Test
    fun viewHueReturnsDistinctLightAndDarkTokens() {
        for (hue in ViewHue.entries) {
            assertNotNull(hue.bg(false))
            assertNotNull(hue.fg(false))
            assertNotNull(hue.bg(true))
            assertNotNull(hue.fg(true))
            assertTrue(viewContrastRatio(hue.fg(false), hue.bg(false)) >= 3.5)
            assertTrue(viewContrastRatio(hue.fg(true), hue.bg(true)) >= 3.5)
        }
    }

    @Test
    fun viewMotionPhysicNeverProducesNanAcrossDampingRegimes() {
        val configs = listOf(0.8f to 0.95f, 0.8f to 1.0f, 0.8f to 1.5f, 0f to 0f)
        for ((response, damping) in configs) {
            val interp = ViewMotion.physic(response, damping)
            assertEquals(0f, interp.getInterpolation(0f), 0.0001f)
            for (i in 1..20) {
                val v = interp.getInterpolation(i / 20f)
                assertFalse("($response,$damping) 不应产生 NaN", v.isNaN())
                assertTrue("($response,$damping) 应在 [0, 1]，实得 $v", v in 0f..1f)
            }
            val end = interp.getInterpolation(1f)
            assertTrue("($response,$damping) 终点应趋近 1.0，实得 $end", end > 0.90f)
        }
        assertTrue("默认参数终点应 > 0.99", ViewMotion.physic().getInterpolation(1f) > 0.99f)
    }
}
