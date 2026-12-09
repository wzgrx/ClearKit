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
            ViewAccent.from(0xFFFACC15.toInt()),
            ViewAccent.from(0xFF06B6D4.toInt()),
            ViewAccent.from(0xFF22C55E.toInt()),
            ViewAccent.from(0xFF7C3AED.toInt()),
            ViewAccent.from(0xFF0F172A.toInt()),
        )
        for (accent in accents) {
            for (dark in listOf(false, true)) {
                val c = clearViewColors(accent, dark)
                val inkSurfaceRatio = viewContrastRatio(c.accentInk, c.surface)
                assertTrue("View 端 accentInk 在 surface 对比度应 ≥ 4.5，实测 $inkSurfaceRatio (dark=$dark)", inkSurfaceRatio >= 4.5)
                val inkSoftRatio = viewContrastRatio(c.accentInk, c.accentSoft)
                assertTrue("View 端 accentInk 在 accentSoft 对比度应 ≥ 4.5，实测 $inkSoftRatio (dark=$dark)", inkSoftRatio >= 4.5)
                val invAccentRatio = viewContrastRatio(c.inverseAccent, c.inverseSurface)
                assertTrue("View 端 inverseAccent 在 inverseSurface 对比度应 ≥ 4.5，实测 $invAccentRatio (dark=$dark)", invAccentRatio >= 4.5)
                val invBodyRatio = viewContrastRatio(c.onInverseSurface, c.inverseSurface)
                assertTrue("View 端 onInverseSurface 对比度应 ≥ 7.0，实测 $invBodyRatio (dark=$dark)", invBodyRatio >= 7.0)
                val bodyRatio = viewContrastRatio(c.text, c.surface)
                assertTrue("View 端正文对比度应 ≥ 7.0，实测 $bodyRatio", bodyRatio >= 7.0)
            }
        }
    }

    @Test
    fun semanticAndTertiaryTokensMeetWcagAaContrast() {
        for (dark in listOf(false, true)) {
            val c = clearViewColors(ViewAccent.Teal, dark)
            assertTrue("textTertiary/surface 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.textTertiary, c.surface) >= 4.5)
            assertTrue("textTertiary/ground 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.textTertiary, c.ground) >= 4.5)
            assertTrue("textTertiary/recessed 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.textTertiary, c.recessed) >= 4.5)
            assertTrue("textTertiary/muted 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.textTertiary, c.muted) >= 4.5)
            assertTrue("onOkSoft/okSoft 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.onOkSoft, c.okSoft) >= 4.5)
            assertTrue("onWarnSoft/warnSoft 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.onWarnSoft, c.warnSoft) >= 4.5)
            assertTrue("onDangerSoft/dangerSoft 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.onDangerSoft, c.dangerSoft) >= 4.5)
            assertTrue("onWarn/warn 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.onWarn, c.warn) >= 4.5)
            assertTrue("onDanger/danger 应 ≥ 4.5 (dark=$dark)", viewContrastRatio(c.onDanger, c.danger) >= 4.5)
        }
    }

    @Test
    fun clearViewColorsHexOverloadAndBackwardCompatibleDefaultsWork() {
        assertEquals(clearViewColors(ViewAccent.Teal, false), clearViewColors(null as String?, false))
        assertEquals(clearViewColors(ViewAccent.Teal, true), clearViewColors("invalid-hex", true))
        assertEquals(clearViewColors(ViewAccent.Copper, false), clearViewColors("#A95728", false))
        assertEquals(clearViewColors(ViewAccent.Rose, true), clearViewColors("", true, fallback = ViewAccent.Rose))

        val custom = clearViewColors("#1677FF", dark = false)
        assertTrue(viewContrastRatio(custom.accentInk, custom.surface) >= 4.5)
        assertTrue(viewContrastRatio(custom.accentInk, custom.accentSoft) >= 4.5)
        assertTrue(viewContrastRatio(custom.inverseAccent, custom.inverseSurface) >= 4.5)

        // 旧版 29 参构造向后兼容：未显式传入的 9 个 v2.2 令牌自动生成且满足对比度
        val legacy = clearViewColors(ViewAccent.Teal, dark = false)
        val reconstructed = ClearViewColors(
            accent = legacy.accent,
            onAccent = legacy.onAccent,
            accentSoft = legacy.accentSoft,
            accentInk = legacy.accentInk,
            ground = legacy.ground,
            surface = legacy.surface,
            muted = legacy.muted,
            text = legacy.text,
            textSecondary = legacy.textSecondary,
            textTertiary = legacy.textTertiary,
            textDisabled = legacy.textDisabled,
            line = legacy.line,
            seg = legacy.seg,
            segOn = legacy.segOn,
            outline = legacy.outline,
            switchOff = legacy.switchOff,
            chipBorder = legacy.chipBorder,
            ok = legacy.ok,
            okSoft = legacy.okSoft,
            warn = legacy.warn,
            warnSoft = legacy.warnSoft,
            onWarnSoft = legacy.onWarnSoft,
            danger = legacy.danger,
            dangerSoft = legacy.dangerSoft,
            onDangerSoft = legacy.onDangerSoft,
            scrim = legacy.scrim,
            handle = legacy.handle,
            pressed = legacy.pressed,
            dark = legacy.dark,
        )
        assertEquals(legacy.onOkSoft, reconstructed.onOkSoft)
        assertEquals(legacy.recessed, reconstructed.recessed)
        assertEquals(legacy.fieldBorder, reconstructed.fieldBorder)
        assertEquals(legacy.inverseSurface, reconstructed.inverseSurface)
        assertTrue(viewContrastRatio(reconstructed.inverseAccent, reconstructed.inverseSurface) >= 4.5)
    }

    @Test
    fun bestOnColorSelectsHigherContrastForeground() {
        assertEquals(0xFFFFFFFF.toInt(), bestOnColor(0xFF0B6E69.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), bestOnColor(0xFF16171A.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), bestOnColor(0xFFC2362B.toInt()))
        assertEquals(0xFF0E1418.toInt(), bestOnColor(0xFFFACC15.toInt()))
        assertEquals(0xFF0E1418.toInt(), bestOnColor(0xFF4FD1C5.toInt()))
        assertEquals(0xFF0E1418.toInt(), bestOnColor(0xFFFFFFFF.toInt()))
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

    @Test
    fun hostSpringPhysicsConvergesAndProjectsVelocity() {
        var state = HostSpringPhysics.State(value = 0f, velocity = 600f)
        repeat(120) {
            state = HostSpringPhysics.advance(state, target = 300f, stiffness = 420f, dampingRatio = 0.86f, seconds = 1f / 120f)
        }
        assertTrue("1 秒后应收敛到目标附近，实得 ${state.value}", HostSpringPhysics.settled(state, 300f, threshold = 1.5f))
        assertTrue(HostSpringPhysics.project(100f, 1000f) > 150f)
        assertTrue(HostSpringPhysics.project(100f, -1000f) < 50f)
    }

    @Test
    fun hostSpringInterpolatorIsFiniteAcrossAllDampingRegimes() {
        for (damping in listOf(0.75f, 1.0f, 1.4f, 0.0f)) {
            val interp = HostSpringInterpolator(dampingRatio = damping, settle = 9f)
            assertEquals(0f, interp.getInterpolation(0f), 0.0001f)
            assertEquals(1f, interp.getInterpolation(1f), 0.0001f)
            for (step in 1..20) {
                val y = interp.getInterpolation(step / 20f)
                assertFalse("damping=$damping 不应 NaN", y.isNaN())
                assertTrue("damping=$damping 值应在合理范围，实得 $y", y in 0f..1.06f)
            }
        }
    }

    @Test
    fun hostCapsuleMetricsKeepAccessibleTouchTargetEvenWhenCollapsed() {
        for (size in HostCapsuleSize.entries) {
            val (cw, ch) = HostCapsuleMetrics.touchDp(size, collapsed = true)
            assertTrue("折叠态触控宽度应 ≥ 48dp", cw >= HostCapsuleMetrics.TOUCH_MIN_DP)
            assertTrue("折叠态触控高度应 ≥ 48dp", ch >= HostCapsuleMetrics.TOUCH_MIN_DP)
            val (vw, vh) = HostCapsuleMetrics.visualDp(size, collapsed = true)
            assertEquals(HostCapsuleMetrics.HANDLE_WIDTH_DP, vw)
            assertEquals(HostCapsuleMetrics.HANDLE_HEIGHT_DP, vh)
        }
        // 在左半屏高速向右甩动应吸附右侧
        assertTrue(HostCapsuleMetrics.snapToRightEdge(centerX = 420f, velocityX = 2400f, containerWidth = 1080f))
        // 在右半屏高速向左甩动应吸附左侧
        assertFalse(HostCapsuleMetrics.snapToRightEdge(centerX = 660f, velocityX = -2400f, containerWidth = 1080f))
    }

    @Test
    fun hostPanelPlacementAvoidsAnchorAndClampsInsideSafeBounds() {
        val rightAnchor = HostTouchBox(left = 960f, top = 500f, right = 1080f, bottom = 620f)
        val (rx, ry) = HostPanelPlacement.place(
            anchor = rightAnchor,
            anchorOnRight = true,
            width = 320,
            height = 400,
            screenWidth = 1080,
            safeTop = 100,
            safeBottom = 2000,
            gap = 16,
            margin = 20,
        )
        assertEquals(960 - 16 - 320, rx)
        assertEquals(560 - 200, ry)

        // 顶部越界时严格限制在 safeTop 内
        val topAnchor = HostTouchBox(left = 0f, top = 80f, right = 100f, bottom = 180f)
        val (lx, ly) = HostPanelPlacement.place(
            anchor = topAnchor,
            anchorOnRight = false,
            width = 300,
            height = 500,
            screenWidth = 1080,
            safeTop = 120,
            safeBottom = 1800,
            gap = 12,
            margin = 20,
        )
        assertEquals(112, lx)
        assertEquals(120, ly)
    }

    @Test
    fun hostSheetDragMathAppliesUpwardResistanceAndDismissRules() {
        val h = 1000f
        assertEquals(240f, HostSheetDragMath.visualOffset(240f, h), 0.001f)
        val up = HostSheetDragMath.visualOffset(-500f, h)
        assertTrue("向上过拉应带明显阻力且不超过 12% 高度，实得 $up", up < 0f && up >= -h * 0.12f)

        assertFalse(HostSheetDragMath.shouldDismiss(offsetY = -20f, velocityY = 0f, sheetHeight = h))
        assertFalse(HostSheetDragMath.shouldDismiss(offsetY = 120f, velocityY = 100f, sheetHeight = h))
        assertTrue(HostSheetDragMath.shouldDismiss(offsetY = 380f, velocityY = 0f, sheetHeight = h))
        assertTrue(HostSheetDragMath.shouldDismiss(offsetY = 100f, velocityY = 1500f, sheetHeight = h))
    }

    @Test
    fun hostToastTimingRespectsActionFloorAndAccessibilityTimeout() {
        assertEquals(HostToastTiming.MIN_DURATION_MS, HostToastTiming.timeout(500L, hasAction = false))
        assertEquals(HostToastTiming.MIN_ACTION_DURATION_MS, HostToastTiming.timeout(2000L, hasAction = true))
        assertEquals(8000L, HostToastTiming.timeout(3000L, hasAction = true, accessibilityRecommendedMs = 8000L))
        assertEquals(HostToastTiming.AFTER_RELEASE_MIN_MS, HostToastTiming.afterRelease(200L))
        assertEquals(2500L, HostToastTiming.afterRelease(2500L))
    }

    @Test
    fun hostSheetMetricsEnforceFractionAndSafeTopLimits() {
        // 标准竖屏：86% 上限小于安全顶余量，取 86%
        assertEquals(
            (2400 * HostSheetMetrics.MAX_HEIGHT_FRACTION).toInt(),
            HostSheetMetrics.maxSheetHeightPx(decorHeightPx = 2400, safeTopPx = 100, topClearancePx = 72),
        )
        // 横屏/大刘海：安全顶余量更紧时绝不顶穿状态栏
        assertEquals(
            768,
            HostSheetMetrics.maxSheetHeightPx(decorHeightPx = 1000, safeTopPx = 160, topClearancePx = 72, maxFraction = 0.90f),
        )
        assertEquals(0, HostSheetMetrics.maxSheetHeightPx(decorHeightPx = 0, safeTopPx = 100, topClearancePx = 72))
        assertEquals(0, HostSheetMetrics.maxSheetHeightPx(decorHeightPx = -10, safeTopPx = 100, topClearancePx = 72))

        // 可滚内容区扣除标题/固定页脚/内边距并守住最小高度底线
        assertEquals(
            1200,
            HostSheetMetrics.maxScrollBodyHeightPx(
                maxSheetHeightPx = 1600,
                headerHeightPx = 180,
                footerHeightPx = 140,
                verticalPaddingPx = 80,
                minBodyHeightPx = 96,
            ),
        )
        assertEquals(
            96,
            HostSheetMetrics.maxScrollBodyHeightPx(
                maxSheetHeightPx = 400,
                headerHeightPx = 180,
                footerHeightPx = 140,
                verticalPaddingPx = 100,
                minBodyHeightPx = 96,
            ),
        )
        assertEquals(0, HostSheetMetrics.maxScrollBodyHeightPx(0, 100, 100, 40, minBodyHeightPx = 96))
    }

    @Test
    fun hostEdgeInsetsSafeBoundsClampsInsideWindow() {
        val box = HostEdgeInsets(left = 40, top = 110, right = 40, bottom = 84)
            .safeBounds(windowWidth = 1080, windowHeight = 2400)
        assertEquals(HostTouchBox(40f, 110f, 1040f, 2316f), box)

        val tight = HostEdgeInsets(left = 50, top = 900, right = 50, bottom = 800)
            .safeBounds(windowWidth = 1000, windowHeight = 1200, minWidth = 100, minHeight = 120)
        assertEquals(50f, tight.left, 0.001f)
        assertEquals(900f, tight.top, 0.001f)
        assertEquals(950f, tight.right, 0.001f)
        assertEquals(1020f, tight.bottom, 0.001f)
    }
}
