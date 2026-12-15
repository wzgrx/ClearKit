package io.github.wzgrx.clearkit.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.kyant.shapes.RoundedCornerStyle
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.CardFlowRowState
import io.github.wzgrx.clearkit.ui.components.ClearToastState
import io.github.wzgrx.clearkit.ui.components.MetricSegment
import io.github.wzgrx.clearkit.ui.components.PickerOption
import io.github.wzgrx.clearkit.ui.components.SeverityLevel
import io.github.wzgrx.clearkit.ui.components.SliderDragTracker
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.extractStackHeadline
import io.github.wzgrx.clearkit.ui.components.filterPickerOptions
import io.github.wzgrx.clearkit.ui.components.formatCodeLines
import io.github.wzgrx.clearkit.ui.components.normalizeMetricWeights
import io.github.wzgrx.clearkit.ui.components.resolveCardRowPlan
import io.github.wzgrx.clearkit.ui.components.resolveChipGroupSlice
import io.github.wzgrx.clearkit.ui.components.resolveClearCardGroupDividers
import io.github.wzgrx.clearkit.ui.components.resolveLazyCardRowSpec
import io.github.wzgrx.clearkit.ui.components.resolveSeverityColors
import io.github.wzgrx.clearkit.ui.components.resolveToastTimeoutMs
import io.github.wzgrx.clearkit.ui.components.shouldStackValue
import io.github.wzgrx.clearkit.ui.components.sliderFractionForPosition
import io.github.wzgrx.clearkit.ui.components.sliderStepDelta
import io.github.wzgrx.clearkit.ui.components.snapSliderValue
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.motion.Rubber
import io.github.wzgrx.clearkit.ui.motion.RubberBandOverscroll
import io.github.wzgrx.clearkit.ui.motion.resolveHapticConstant
import io.github.wzgrx.clearkit.ui.preview.LivePreviewController
import io.github.wzgrx.clearkit.ui.shell.CardExpandShapes
import io.github.wzgrx.clearkit.ui.shell.ClearWindowSizeClass
import io.github.wzgrx.clearkit.ui.shell.Navigator
import io.github.wzgrx.clearkit.ui.shell.PageMotion
import io.github.wzgrx.clearkit.ui.shell.ScrollBackdropBudget
import io.github.wzgrx.clearkit.ui.shell.cardExpandScale
import io.github.wzgrx.clearkit.ui.shell.clearWindowSizeClass
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearColors
import io.github.wzgrx.clearkit.ui.theme.ClearShapes
import io.github.wzgrx.clearkit.ui.theme.ClearType
import io.github.wzgrx.clearkit.ui.theme.Radius
import io.github.wzgrx.clearkit.ui.theme.Space
import io.github.wzgrx.clearkit.ui.theme.bestOnColor
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import io.github.wzgrx.clearkit.ui.theme.parseAccent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertSame
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * ClearKit Compose 核心单测：
 * 1. RubberBandOverscroll 120Hz 物理契约（中段下滑零误反弹、亚像素死区、边界反向拨回透传、跨轴隔离、Rubber 可逆性）；
 * 2. PageMotion.physicEasing 全阻尼域无 NaN 与边界值校验；
 * 3. Navigator 返回栈、守卫拦截、force 穿透与卡片来源位置回收；
 * 4. ScrollBackdropBudget 根页签滚动节流与空闲恢复；
 * 5. ClearAccent / clearColors 浅深色 WCAG AA 对比度保障与十六进制解析。
 */
class ClearKitComposeTest {

    @Test
    fun midListDownwardFlingNeverTriggersUpwardRebound() = runBlocking {
        val effect = RubberBandOverscroll()
        var performCalled = 0
        // Compose 契约：performFling 返回“已消费速度”，中段下滑全额消费 -> velocity - consumed = 0
        effect.applyToFling(Velocity(0f, -3400f)) { v ->
            performCalled++
            v
        }
        assertEquals(1, performCalled)
        assertFalse("中段惯性滑动绝不应触发反向回弹", effect.isInProgress)
    }

    @Test
    fun subpixelScrollResidualDoesNotEngageOverscrollOrSwallowFling() = runBlocking {
        val effect = RubberBandOverscroll()
        val reported = effect.applyToScroll(
            delta = Offset(0f, -20.38f),
            source = NestedScrollSource.UserInput,
        ) { Offset(0f, -20f) }
        assertEquals(-20f, reported.y, 0.001f)
        assertFalse("亚像素取整残余不应进入越界拉伸态", effect.isInProgress)

        var forwarded = Velocity.Zero
        effect.applyToFling(Velocity(0f, -2600f)) { v ->
            forwarded = v
            v
        }
        assertEquals(-2600f, forwarded.y, 0.01f)
        assertFalse(effect.isInProgress)
    }

    @Test
    fun reversingFlingFromStretchedEdgeForwardsVelocityToList() = runBlocking {
        val effect = RubberBandOverscroll()
        effect.applyToScroll(Offset(0f, 72f), NestedScrollSource.UserInput) { Offset.Zero }
        assertTrue(effect.isInProgress)

        var forwarded = Velocity.Zero
        effect.applyToFling(Velocity(0f, -2800f)) { v ->
            forwarded = v
            v
        }
        assertEquals(-2800f, forwarded.y, 0.01f)
        assertFalse(effect.isInProgress)
    }

    @Test
    fun crossAxisJitterIsNotClaimedByPerpendicularOverscroll() {
        val effect = RubberBandOverscroll()
        val reported = effect.applyToScroll(
            delta = Offset(3f, -48f),
            source = NestedScrollSource.UserInput,
        ) { Offset.Zero }
        assertEquals("纵向拖动中的微小 X 抖动不应被吸收到横向越界", 0f, reported.x, 0.001f)
        assertTrue(effect.isInProgress)
    }

    @Test
    fun rubberCurveIsMonotonicBoundedAndInvertible() {
        val d = 2000f
        var prev = 0f
        for (raw in listOf(100f, 400f, 1000f, 3000f, 20000f)) {
            val s = Rubber.shown(raw, d)
            assertTrue("阻尼曲线应单调递增且小于手指距离：$raw -> $s", s > prev && s < raw && s < d)
            prev = s
        }
        for (raw in listOf(-2500f, -300f, -1f, 0f, 1f, 300f, 2500f)) {
            assertEquals(raw, Rubber.raw(Rubber.shown(raw, d), d), 0.01f * maxOf(1f, abs(raw)))
        }
    }

    @Test
    fun pageMotionPhysicEasingIsFiniteAcrossAllDampingRegimes() {
        val configs = listOf(
            0.8f to 0.95f,   // 默认欠阻尼
            0.8f to 1.0f,    // 临界阻尼（旧公式会 NaN）
            0.8f to 1.4f,    // 过阻尼（旧公式会 NaN）
            0.0f to 0.0f,    // 非法非正输入兜底
        )
        for ((response, damping) in configs) {
            val easing = PageMotion.physicEasing(response, damping)
            assertEquals(0f, easing.transform(0f), 0.0001f)
            for (step in 1..20) {
                val t = step / 20f
                val v = easing.transform(t)
                assertFalse("($response,$damping) @ t=$t 不应出现 NaN", v.isNaN())
                assertTrue("($response,$damping) @ t=$t 应在 [0, 1]，实得 $v", v in 0f..1f)
            }
            val end = easing.transform(1f)
            assertTrue("($response,$damping) 终点应趋近 1.0，实得 $end", end > 0.90f)
        }
        assertTrue("默认参数终点应 > 0.99", PageMotion.physicEasing(0.8f, 0.95f).transform(1f) > 0.99f)
    }

    @Test
    fun pageStackImmutableCardExpandShapesProducesSafeIndependentOutlines() {
        fun roundedOutline(shape: Shape) =
            (shape.createOutline(Size(320f, 640f), LayoutDirection.Ltr, Density(1f)) as Outline.Rounded).roundRect

        val first = CardExpandShapes(100f, 16f)
        val second = CardExpandShapes(240f, 12f)
        assertNotSame(first, second)
        assertEquals(100f, roundedOutline(first).bottom, 0f)
        assertEquals(240f, roundedOutline(second).bottom, 0f)
        assertEquals(16f, roundedOutline(first).topLeftCornerRadius.x, 0f)
        assertEquals(12f, roundedOutline(second).topLeftCornerRadius.x, 0f)

        // 不可变形状：后续构造新尺寸不会污染此前任何 Shape 实例
        val third = CardExpandShapes(480f, 8f)
        assertEquals(100f, roundedOutline(first).bottom, 0f)
        assertEquals(480f, roundedOutline(third).bottom, 0f)
        assertEquals(8f, roundedOutline(third).topLeftCornerRadius.x, 0f)

        // 零半径或非有限输入安全退化为矩形轮廓不崩溃
        assertTrue(CardExpandShapes(640f, 0f).createOutline(Size(320f, 640f), LayoutDirection.Ltr, Density(1f)) is Outline.Rectangle)
        assertTrue(CardExpandShapes(Float.NaN, Float.POSITIVE_INFINITY).createOutline(Size(320f, 640f), LayoutDirection.Ltr, Density(1f)) is Outline.Rectangle)
    }

    @Test
    fun pageStackSkipsCardExpansionForEmptyBoundsBeforeDivision() {
        val card = Rect(10f, 20f, 170f, 120f)
        for (q in listOf(0f, 0.5f, 1f)) {
            assertEquals(0f, cardExpandScale(card, 0f, 640f, q), 0f)
            assertEquals(0f, cardExpandScale(card, 320f, 0f, q), 0f)
            assertEquals(0f, cardExpandScale(Rect.Zero, 320f, 640f, q), 0f)
            assertEquals(0.5f + 0.5f * q, cardExpandScale(card, 320f, 640f, q), 0f)
        }
    }

    @Test
    fun navigatorHandlesStackGuardForceAndOriginPruning() {
        val stack = mutableListOf<String>()
        val dropped = mutableListOf<String>()
        var exited = false
        val nav = Navigator(stack, onExit = { exited = true }, onDrop = { dropped += it })

        val cardRect = Rect(10f, 20f, 200f, 180f)
        nav.open("detail/1", cardRect)
        assertEquals("detail/1", nav.top)
        assertEquals(1, nav.depth)
        assertEquals(cardRect, nav.originOf("page:1:detail/1"))

        var blocked = 0
        nav.guard = { blocked++; false }
        nav.back()
        assertEquals(1, blocked)
        assertEquals("守卫返回 false 时不应退栈", 1, nav.depth)

        nav.open("detail/2")
        assertNull("压新页时自动释放旧守卫引用", nav.guard)
        assertEquals(2, nav.depth)

        nav.replace("detail/3")
        assertEquals("detail/3", nav.top)
        assertEquals(2, nav.depth)
        assertTrue("page:2:detail/2" in dropped)

        nav.force()
        assertEquals(1, nav.depth)
        nav.pruneOrigin("page:1:detail/1")
        assertNull(nav.originOf("page:1:detail/1"))

        nav.force()
        assertTrue("单页栈底 force 应回调 onExit", exited)
    }

    @Test
    fun scrollBackdropBudgetTracksConcurrentScrollsAndRestoresCleanly() {
        val budget = ScrollBackdropBudget()
        assertTrue(budget.backdropAllowed)
        budget.setScrolling("tab:home", true)
        budget.setScrolling("tab:apps", true)
        assertFalse(budget.backdropAllowed)
        assertEquals(2, budget.activeCount)

        budget.setScrolling("tab:home", false)
        budget.restoreIfIdle()
        assertFalse("仍有活跃滚动源时不得提前恢复取景", budget.backdropAllowed)

        budget.setScrolling("tab:apps", false)
        budget.restoreIfIdle()
        assertTrue("全部滚动停止后应恢复底栏取景", budget.backdropAllowed)
    }

    @Test
    fun clearAccentsAndDerivedSeedsMeetWcagAaContrastInLightAndDark() {
        val accents = listOf(
            ClearAccent.Teal,
            ClearAccent.Rose,
            ClearAccent.Copper,
            ClearAccent.from(Color(0xFFF59E0B)), // 高亮琥珀（最难达标的浅色种子）
            ClearAccent.from(Color(0xFF06B6D4)), // 青色
            ClearAccent.from(Color(0xFF7C3AED)), // 深紫
        )
        for (accent in accents) {
            for (dark in listOf(false, true)) {
                val c = clearColors(accent, dark)
                val inkRatio = contrastRatio(c.accentInk, c.surface)
                assertTrue("accentInk 在 surface 上对比度应 ≥ 4.5，实测 $inkRatio (dark=$dark)", inkRatio >= 4.5)
                val textRatio = contrastRatio(c.text, c.surface)
                assertTrue("正文对比度应 ≥ 7.0，实测 $textRatio", textRatio >= 7.0)
            }
        }
        assertNotNull(parseAccent("#A95728"))
        assertNotNull(parseAccent("FFA95728"))
        assertNull(parseAccent(""))
        assertNull(parseAccent("not-a-color"))
    }

    @Test
    fun clearShapesUseContinuousCurvatureAndReuseSegmentInstances() {
        assertEquals(RoundedCornerStyle.Continuous, ClearShapes.style)
        assertEquals(ClearShapes.card, ClearShapes.cardSegment(top = true, bottom = true))
        assertEquals(ClearShapes.segmentTop, ClearShapes.cardSegment(top = true, bottom = false))
        assertEquals(ClearShapes.segmentBottom, ClearShapes.cardSegment(top = false, bottom = true))
        assertEquals(ClearShapes.segmentMiddle, ClearShapes.cardSegment(top = false, bottom = false))
    }

    @Test
    fun resolveHapticConstantMapsModernAndLegacyAndroidLevels() {
        assertEquals(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK, resolveHapticConstant(ClearHaptic.TICK, Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
        assertEquals(HapticFeedbackConstants.TOGGLE_ON, resolveHapticConstant(ClearHaptic.TOGGLE_ON, Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
        assertEquals(HapticFeedbackConstants.TOGGLE_OFF, resolveHapticConstant(ClearHaptic.TOGGLE_OFF, Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
        assertEquals(HapticFeedbackConstants.CONFIRM, resolveHapticConstant(ClearHaptic.CONFIRM, Build.VERSION_CODES.R))
        assertEquals(HapticFeedbackConstants.REJECT, resolveHapticConstant(ClearHaptic.REJECT, Build.VERSION_CODES.R))
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, resolveHapticConstant(ClearHaptic.TICK, Build.VERSION_CODES.P))
        assertEquals(HapticFeedbackConstants.LONG_PRESS, resolveHapticConstant(ClearHaptic.REJECT, Build.VERSION_CODES.P))
    }

    @Test
    fun snapSliderValueClampsAndSnapsToDiscreteIntervals() {
        assertEquals(20f, snapSliderValue(5f, 20f..100f, steps = 3), 0.001f)
        assertEquals(100f, snapSliderValue(150f, 20f..100f, steps = 3), 0.001f)
        // steps = 3 -> 4 段：20, 40, 60, 80, 100
        assertEquals(60f, snapSliderValue(57f, 20f..100f, steps = 3), 0.001f)
        assertEquals(80f, snapSliderValue(72f, 20f..100f, steps = 3), 0.001f)
        assertEquals(42.5f, snapSliderValue(42.5f, 0f..100f, steps = 0), 0.001f)
    }

    @Test
    fun toastStateDeduplicatesQueuesReplacesAndDismissesCleanly() {
        val state = ClearToastState()
        assertNull(state.current)
        val id1 = state.show("已保存", tone = Tone.OK)
        assertEquals(id1, state.show("已保存", tone = Tone.OK))
        assertEquals(0, state.pendingCount)

        val id2 = state.show("第二条", actionLabel = "撤销")
        assertEquals(1, state.pendingCount)
        state.dismiss(id1)
        assertEquals(id2, state.current?.id)
        assertEquals(0, state.pendingCount)

        state.show("立即覆盖", replaceCurrent = true)
        assertEquals("立即覆盖", state.current?.message)
        state.dismissIfMessage("立即覆盖")
        assertNull(state.current)
    }

    @Test
    fun livePreviewControllerTracksComparisonAndPulseNonce() {
        val controller = LivePreviewController()
        assertFalse(controller.showBeforePurify)
        controller.toggleComparison()
        assertTrue(controller.showBeforePurify)
        controller.setComparison(false)
        assertFalse(controller.showBeforePurify)

        controller.pulse("ad_banner")
        assertEquals(setOf("ad_banner"), controller.pulsedKeys)
        assertEquals(1, controller.pulseNonce)

        controller.pulseAll(listOf("splash", "feed"))
        assertEquals(setOf("splash", "feed"), controller.pulsedKeys)
        assertEquals(2, controller.pulseNonce)

        controller.clearPulse()
        assertTrue(controller.pulsedKeys.isEmpty())
    }

    @Test
    fun windowSizeClassMatchesFoldableAndTabletBreakpoints() {
        assertEquals(ClearWindowSizeClass.COMPACT, clearWindowSizeClass(360))
        assertEquals(ClearWindowSizeClass.COMPACT, clearWindowSizeClass(599))
        assertEquals(ClearWindowSizeClass.MEDIUM, clearWindowSizeClass(600))
        assertEquals(ClearWindowSizeClass.MEDIUM, clearWindowSizeClass(839))
        assertEquals(ClearWindowSizeClass.EXPANDED, clearWindowSizeClass(840))
        assertEquals(ClearWindowSizeClass.EXPANDED, clearWindowSizeClass(1280))
    }

    @Test
    fun clearIconsV2VectorsAreValidAndNamed() {
        val v2Icons = listOf(
            ClearIcons.ChevronDown, ClearIcons.ChevronUp, ClearIcons.Menu, ClearIcons.Refresh,
            ClearIcons.FloatingBall, ClearIcons.Regex, ClearIcons.Sensor, ClearIcons.Bug,
            ClearIcons.Code, ClearIcons.Export, ClearIcons.Import, ClearIcons.Tune,
            ClearIcons.Terminal, ClearIcons.LayersOff,
        )
        assertEquals(14, v2Icons.size)
        v2Icons.forEach { icon ->
            assertTrue(icon.name.isNotBlank())
            assertEquals(24f, icon.viewportWidth, 0.001f)
            assertEquals(24f, icon.viewportHeight, 0.001f)
        }
    }

    @Test
    fun warmPaperAndNearBlackNeutralTokensMatchV21Palette() {
        val light = clearColors(ClearAccent.Teal, dark = false)
        assertEquals(Color(0xFFF6F6F3), light.ground)
        assertEquals(Color.White, light.surface)
        assertEquals(Color(0xFFE8E8E3), light.line)

        val dark = clearColors(ClearAccent.Teal, dark = true)
        assertEquals(Color(0xFF0E0F10), dark.ground)
        assertEquals(Color(0xFF18191B), dark.surface)
        assertEquals(Color(0xFF2A2B2F), dark.line)
    }

    @Test
    fun v22WcagContrastGuaranteesTertiaryInverseAccentAndAccentSoftAcrossAllSeeds() {
        val accents = listOf(
            ClearAccent.Teal,
            ClearAccent.Rose,
            ClearAccent.Copper,
            ClearAccent.from(Color(0xFF07C160)), // 微信绿
            ClearAccent.from(Color(0xFFF59E0B)), // 高亮琥珀
            ClearAccent.from(Color(0xFF0EA5E9)), // 天蓝
            ClearAccent.from(Color(0xFF16705B)), // 青玉
            ClearAccent.from(Color(0xFF7C3AED)), // 深紫
        )
        for (accent in accents) {
            for (dark in listOf(false, true)) {
                val c = clearColors(accent, dark)
                assertTrue("textTertiary/surface >= 4.5 (dark=$dark)", contrastRatio(c.textTertiary, c.surface) >= 4.5)
                assertTrue("textTertiary/ground >= 4.5 (dark=$dark)", contrastRatio(c.textTertiary, c.ground) >= 4.5)
                assertTrue("textTertiary/muted >= 4.5 (dark=$dark)", contrastRatio(c.textTertiary, c.muted) >= 4.5)
                assertTrue("textTertiary/recessed >= 4.5 (dark=$dark)", contrastRatio(c.textTertiary, c.recessed) >= 4.5)

                assertTrue("accentInk/surface >= 4.5 (dark=$dark)", contrastRatio(c.accentInk, c.surface) >= 4.5)
                assertTrue("accentInk/accentSoft >= 4.5 (dark=$dark)", contrastRatio(c.accentInk, c.accentSoft) >= 4.5)

                assertTrue("inverseAccent/inverseSurface >= 4.5 (dark=$dark)", contrastRatio(c.inverseAccent, c.inverseSurface) >= 4.5)
                assertTrue("onInverseSurface/inverseSurface >= 7.0 (dark=$dark)", contrastRatio(c.onInverseSurface, c.inverseSurface) >= 7.0)

                assertTrue("onOkSoft/okSoft >= 4.5 (dark=$dark)", contrastRatio(c.onOkSoft, c.okSoft) >= 4.5)
                assertTrue("onWarn/warn >= 4.5 (dark=$dark)", contrastRatio(c.onWarn, c.warn) >= 4.5)
                assertTrue("onDanger/danger >= 4.5 (dark=$dark)", contrastRatio(c.onDanger, c.danger) >= 4.5)
                assertTrue("onDangerSoft/dangerSoft >= 4.5 (dark=$dark)", contrastRatio(c.onDangerSoft, c.dangerSoft) >= 4.5)
            }
        }
        assertEquals(Color.White, bestOnColor(Color(0xFF0B6E69)))
        assertEquals(Color(0xFF0E1418), bestOnColor(Color(0xFFF0B456)))
    }

    @Test
    fun sliderFractionAccountsForThumbRadiusAndRoundTripDragReturnsToInitialValue() {
        // 宽度 222px、滑块半径 11px -> 可用轨道 [11, 211] 长度 200px
        assertEquals(0f, sliderFractionForPosition(0f, 222f, 11f), 0.001f)
        assertEquals(0f, sliderFractionForPosition(11f, 222f, 11f), 0.001f)
        assertEquals(0.5f, sliderFractionForPosition(111f, 222f, 11f), 0.001f)
        assertEquals(1f, sliderFractionForPosition(211f, 222f, 11f), 0.001f)
        assertEquals(1f, sliderFractionForPosition(250f, 222f, 11f), 0.001f)

        // 连续滑块往返拖拽回归测试：初值 50 -> 拖到 80 -> 拖回 50，必须触发回调回到 50
        val tracker = SliderDragTracker(50f)
        tracker.reset(50f)
        val to80 = tracker.step(xPx = 11f + 200f * 0.8f, widthPx = 222f, thumbRadiusPx = 11f, valueRange = 0f..100f, steps = 0)
        assertTrue(to80.shouldEmit)
        assertEquals(80f, to80.value, 0.01f)

        val backTo50 = tracker.step(xPx = 11f + 200f * 0.5f, widthPx = 222f, thumbRadiusPx = 11f, valueRange = 0f..100f, steps = 0)
        assertTrue("拖离后再拖回初始值 50 绝不能被跳过", backTo50.shouldEmit)
        assertEquals(50f, backTo50.value, 0.01f)
        assertTrue(backTo50.crossedBucket)

        val samePos = tracker.step(xPx = 11f + 200f * 0.5f, widthPx = 222f, thumbRadiusPx = 11f, valueRange = 0f..100f, steps = 0)
        assertFalse("原地微抖不应重复发射相同值", samePos.shouldEmit)
    }

    @Test
    fun navigatorDeduplicatesConcurrentSameRoutePush() {
        val stack = mutableListOf<String>()
        val nav = Navigator(stack, onExit = null)
        nav.open("settings/ai")
        nav.open("settings/ai")
        assertEquals("同路由重复压栈应被自动去重", 1, nav.depth)

        nav.open("settings/ai", allowDuplicate = true)
        assertEquals("显式 allowDuplicate=true 允许压入", 2, nav.depth)
    }

    @Test
    fun cardFlowRecomputesTopCornersAfterStructureInvalidation() {
        val flow = CardFlow()
        val rev0 = flow.structureVersion
        assertTrue(flow.nextTop(divider = true, version = rev0))
        assertFalse(flow.nextTop(divider = false, version = rev0))
        assertFalse(flow.closePass(rev0))

        // 模拟首行被动态移除后触发结构失效，原先的第二行必须重新成为首行（top = true）
        flow.invalidateStructure()
        val rev1 = flow.structureVersion
        assertTrue(rev1 > rev0)
        assertTrue(flow.nextTop(divider = false, version = rev1))
    }

    @Test
    fun cardFlowRespectsInitialOpenConstructorAndLegacyOpenAssignment() {
        // 1. 构造参数 CardFlow(initialOpen = true)：非首行首帧即应返回 top = false
        val constructedOpen = CardFlow(initialOpen = true)
        val r0 = constructedOpen.structureVersion
        assertFalse("CardFlow(initialOpen=true) 首行不得强刷 top=true", constructedOpen.nextTop(divider = true, version = r0))
        constructedOpen.invalidateStructure()
        val r1 = constructedOpen.structureVersion
        assertFalse("结构失效后仍应保留 initialOpen=true 起点", constructedOpen.nextTop(divider = false, version = r1))

        // 2. 兼容历史写法 CardFlow().apply { open = true }
        val legacyOpen = CardFlow().apply { open = true }
        val lr0 = legacyOpen.structureVersion
        assertFalse("CardFlow().apply { open = true } 首 pass 必须返回 top=false", legacyOpen.nextTop(divider = true, version = lr0))
        legacyOpen.invalidateStructure()
        val lr1 = legacyOpen.structureVersion
        assertFalse("历史 open=true 写法失效后仍应保持 top=false", legacyOpen.nextTop(divider = false, version = lr1))

        // 3. 默认 CardFlow() 正常流转不受影响
        val normal = CardFlow()
        val nr0 = normal.structureVersion
        assertTrue(normal.nextTop(divider = true, version = nr0))
        assertFalse(normal.nextTop(divider = false, version = nr0))
    }

    @Test
    fun inCardShortCircuitBypassesCardFlowAndPreservesSingleDividerContract() {
        val untouchedFlow = CardFlow()
        val revBefore = untouchedFlow.structureVersion

        // LocalInCard = true（如 LazyCardRow / Card / ClearSheet）时短路，保留内部分割线且零 CardFlow 污染
        val middlePlan = resolveCardRowPlan(inCard = true, divider = true)
        assertTrue(middlePlan.bypassCardFlow)
        assertTrue(middlePlan.drawInnerDivider)

        val lastPlan = resolveCardRowPlan(inCard = true, divider = false)
        assertTrue(lastPlan.bypassCardFlow)
        assertFalse(lastPlan.drawInnerDivider)

        // 与 LazyCardRow(divider = false) 组合时：外层 0 分割线，内层仅在非末行画 1 条分割线 -> 零双线、零漏线
        val outerMiddle = resolveLazyCardRowSpec(isFirst = false, isLast = false, divider = false)
        assertFalse(outerMiddle.drawOuterDivider)
        assertTrue(middlePlan.drawInnerDivider)

        val outerLast = resolveLazyCardRowSpec(isFirst = false, isLast = true, divider = false)
        assertFalse(outerLast.drawOuterDivider)
        assertFalse(lastPlan.drawInnerDivider)

        assertEquals("LocalInCard 短路绝不触碰 CardFlow", revBefore, untouchedFlow.structureVersion)
        assertFalse(untouchedFlow.open)
    }

    @Test
    fun dynamicRowInsertionAfterSealInvalidatesOnceWithoutRecompositionLoop() {
        val flow = CardFlow()
        val rev0 = flow.structureVersion
        assertTrue(flow.nextTop(divider = false, version = rev0))
        val existingRow = CardFlowRowState(initialDivider = false, enteredAfterSeal = false)
        assertFalse(existingRow.commitSideEffect(flow, rev0, divider = false))
        assertTrue("首帧完成后 pass 应已封口", flow.isPassSealed(rev0))

        // 模拟折叠组展开：3 行动态进入已封口的 CardFlow（处于 rev0）
        val inserted1 = CardFlowRowState(initialDivider = true, enteredAfterSeal = flow.isPassSealed(rev0))
        val inserted2 = CardFlowRowState(initialDivider = true, enteredAfterSeal = flow.isPassSealed(rev0))
        val inserted3 = CardFlowRowState(initialDivider = false, enteredAfterSeal = flow.isPassSealed(rev0))
        assertTrue(inserted1.needsRevalidate)
        assertTrue(inserted2.needsRevalidate)
        assertTrue(inserted3.needsRevalidate)

        // 首轮 SideEffect：3 行均清零 needsRevalidate，且版本号合并仅递增 1 次（0 -> 1）
        assertTrue(inserted1.commitSideEffect(flow, rev0, divider = true))
        assertTrue(inserted2.commitSideEffect(flow, rev0, divider = true))
        assertTrue(inserted3.commitSideEffect(flow, rev0, divider = false))
        val rev1 = flow.structureVersion
        assertEquals("同帧动态展开应仅触发单次结构版本递增", rev0 + 1, rev1)
        assertFalse(inserted1.needsRevalidate)
        assertFalse(inserted2.needsRevalidate)
        assertFalse(inserted3.needsRevalidate)

        // 次轮重组（rev1）：重算首/中/尾圆角并封口，绝不再触发失效（彻底根治 120fps 无限重组）
        assertTrue(flow.nextTop(divider = true, version = rev1))
        assertFalse(flow.nextTop(divider = true, version = rev1))
        assertFalse(flow.nextTop(divider = false, version = rev1))
        assertFalse(inserted1.commitSideEffect(flow, rev1, divider = true))
        assertFalse(inserted2.commitSideEffect(flow, rev1, divider = true))
        assertFalse(inserted3.commitSideEffect(flow, rev1, divider = false))
        assertEquals("次轮重组后版本号必须完全稳定", rev1, flow.structureVersion)
        assertTrue(flow.isPassSealed(rev1))
    }

    @Test
    fun lazyCardRowSpecResolvesAllFourSegmentShapesAndSpacing() {
        val single = resolveLazyCardRowSpec(isFirst = true, isLast = true, divider = true)
        assertEquals(ClearShapes.card, single.shape)
        assertEquals(Space.card, single.bottomSpacing)
        assertFalse("单行末项绝不画外分割线", single.drawOuterDivider)

        val first = resolveLazyCardRowSpec(isFirst = true, isLast = false, divider = true)
        assertEquals(ClearShapes.segmentTop, first.shape)
        assertEquals(0.dp, first.bottomSpacing)
        assertTrue(first.drawOuterDivider)

        val middle = resolveLazyCardRowSpec(isFirst = false, isLast = false, divider = true)
        assertEquals(ClearShapes.segmentMiddle, middle.shape)
        assertEquals(0.dp, middle.bottomSpacing)
        assertTrue(middle.drawOuterDivider)

        val last = resolveLazyCardRowSpec(isFirst = false, isLast = true, divider = true)
        assertEquals(ClearShapes.segmentBottom, last.shape)
        assertEquals(Space.card, last.bottomSpacing)
        assertFalse("末项绝不画外分割线", last.drawOuterDivider)
    }

    @Test
    fun v22HelpersAndIconsCoverValueStackingMetricBarAndNewVectors() {
        assertFalse(shouldStackValue("128 MB"))
        assertTrue(shouldStackValue("6 分包 · 18 DEX · 491 项核验 · 0 歧义"))
        assertTrue(shouldStackValue("line1\nline2"))

        val segs = listOf(
            MetricSegment(0.8f, Color.Green, "media"),
            MetricSegment(0.002f, Color.Blue, "tiny"),
            MetricSegment(0f, Color.Red, "zero"),
        )
        val weights = normalizeMetricWeights(segs.map { it.weight }, minVisualShare = 0.03f)
        assertEquals(2, weights.size)
        assertTrue(weights[1] >= 0.03f)

        val v22Icons = listOf(
            ClearIcons.Scan, ClearIcons.Radar, ClearIcons.QrCode, ClearIcons.Cpu,
            ClearIcons.Database, ClearIcons.ArrowUp, ClearIcons.ArrowDown, ClearIcons.Reset,
            ClearIcons.CheckCircle, ClearIcons.Tune, ClearIcons.Wand,
        )
        v22Icons.forEach { icon ->
            assertTrue(icon.name.isNotBlank())
            assertEquals(24f, icon.viewportWidth, 0.001f)
            assertEquals(24f, icon.viewportHeight, 0.001f)
        }
    }

    @Test
    fun sliderStepDeltaHandlesUnitFloatRangesAndExplicitStepSize() {
        // 回归测试：0f..1f 连续范围不得再被 coerceAtLeast(1f) 破坏成一步跳满
        assertEquals(0.05f, sliderStepDelta(0f..1f, steps = 0), 0.0001f)
        assertEquals(5f, sliderStepDelta(0f..100f, steps = 0), 0.0001f)
        assertEquals(0.25f, sliderStepDelta(0f..1f, steps = 3), 0.0001f)
        assertEquals(0.1f, sliderStepDelta(0f..1f, steps = 0, stepSize = 0.1f), 0.0001f)
        assertEquals(0.3f, snapSliderValue(0.28f, 0f..1f, stepSize = 0.1f), 0.001f)
        assertEquals(0.0f, sliderStepDelta(5f..5f, steps = 0), 0.0001f)
    }

    @Test
    fun toastStateDeduplicationRefreshesNonceAndEnforcesQueueCap() {
        val state = ClearToastState(maxQueueSize = 2)
        val id1 = state.show("已保存", durationMs = 2000L)
        val nonce1 = state.refreshNonce
        val id1Again = state.show("已保存", durationMs = 4000L)
        assertEquals("去重应返回原 id", id1, id1Again)
        assertTrue("去重必须刷新 refreshNonce 以重启定时器", state.refreshNonce > nonce1)
        assertEquals("去重应刷新持续时间", 4000L, state.current?.durationMs)

        state.show("队列 1")
        state.show("队列 2")
        state.show("队列 3")
        assertEquals("队列不得超过 maxQueueSize", 2, state.pendingCount)
        state.dismiss(id1)
        assertEquals("队列满时应淘汰最老待播项", "队列 2", state.current?.message)

        assertEquals(4000L, resolveToastTimeoutMs(1500L, hasAction = true))
        assertEquals(7000L, resolveToastTimeoutMs(2000L, hasAction = false, accessibilityRecommendedMs = 7000L))
    }

    @Test
    fun clearColorsV23TokensFieldBorderDefaultAndHighContrastMeetWcagAa() {
        for (dark in listOf(false, true)) {
            val base = clearColors(ClearAccent.Teal, dark = dark)
            val constructed = ClearColors(
                accent = base.accent, onAccent = base.onAccent, accentSoft = base.accentSoft, accentInk = base.accentInk,
                ground = base.ground, surface = base.surface, muted = base.muted,
                text = base.text, textSecondary = base.textSecondary, textTertiary = base.textTertiary, textDisabled = base.textDisabled,
                line = base.line, ok = base.ok, okSoft = base.okSoft, warn = base.warn, danger = base.danger,
                seg = base.seg, segOn = base.segOn, outline = base.outline, switchOff = base.switchOff, chipBorder = base.chipBorder,
                warnSoft = base.warnSoft, onWarnSoft = base.onWarnSoft, dangerSoft = base.dangerSoft, onDangerSoft = base.onDangerSoft,
                hero = base.hero, onHero = base.onHero, onHeroSecondary = base.onHeroSecondary,
                glass = base.glass, glassLine = base.glassLine, scrim = base.scrim, isDark = dark,
            )
            assertEquals("ClearColors 默认 fieldBorder 必须与 clearColors 一致", base.fieldBorder, constructed.fieldBorder)
            assertEquals(base.onOk, constructed.onOk)
            assertEquals(base.infoSoft, constructed.infoSoft)
            assertEquals(base.onInfoSoft, constructed.onInfoSoft)
            assertEquals(base.codeSurface, constructed.codeSurface)

            for (hc in listOf(false, true)) {
                val c = clearColors(ClearAccent.Teal, dark = dark, highContrast = hc)
                assertTrue("onOk/ok >= 4.5", contrastRatio(c.onOk, c.ok) >= 4.5)
                assertTrue("onInfoSoft/infoSoft >= 4.5", contrastRatio(c.onInfoSoft, c.infoSoft) >= 4.5)
                assertTrue("codeText/codeSurface >= 7.0", contrastRatio(c.codeText, c.codeSurface) >= 7.0)
                if (hc) {
                    assertTrue("高对比正文 >= 10.0", contrastRatio(c.text, c.surface) >= 10.0)
                    assertTrue("高对比 accentInk >= 7.0", contrastRatio(c.accentInk, c.surface) >= 7.0)
                }
            }
        }
    }

    @Test
    fun clearTypeFloorMonospaceAndTabularNumbersAndShapeCacheHold() {
        val t = ClearType()
        val allStyles = listOf(
            t.display, t.pageTitle, t.title, t.section, t.itemStrong,
            t.item, t.body, t.label, t.caption, t.micro, t.mono, t.monoCaption,
        )
        allStyles.forEach { style ->
            assertTrue("全库字阶不得低于 11sp，实得 ${style.fontSize}", style.fontSize >= 11.sp)
        }
        assertEquals("tnum", t.display.fontFeatureSettings)
        assertEquals(FontFamily.Monospace, t.mono.fontFamily)
        assertEquals(FontFamily.Monospace, t.monoCaption.fontFamily)

        // ClearShapeTokens.rounded 常用半径应命中预分配单例，零分配
        assertSame(ClearShapes.r4, ClearShapes.rounded(4.dp))
        assertSame(ClearShapes.r6, ClearShapes.rounded(6.dp))
        assertSame(ClearShapes.r10, ClearShapes.rounded(10.dp))
        assertSame(ClearShapes.block, ClearShapes.rounded(Radius.block))
        assertSame(ClearShapes.card, ClearShapes.rounded(Radius.card))
        assertTrue(ClearMotion.HEADER > 0 && ClearMotion.SHIMMER > ClearMotion.PULSE)
    }

    @Test
    fun clearCardGroupDividersNeverDrawTrailingLine() {
        assertEquals(emptyList<Boolean>(), resolveClearCardGroupDividers(emptyList()))
        assertEquals(listOf(false), resolveClearCardGroupDividers(listOf(true)))
        assertEquals(listOf(true, true, false), resolveClearCardGroupDividers(listOf(true, true, true)))
        assertEquals(listOf(false, true, false), resolveClearCardGroupDividers(listOf(false, true, true)))
    }

    @Test
    fun diagnosticHelpersSeverityColorsPickerFilterAndChipSliceWorkCleanly() {
        for (dark in listOf(false, true)) {
            val c = clearColors(ClearAccent.Teal, dark = dark)
            for (level in SeverityLevel.entries) {
                for (solid in listOf(false, true)) {
                    val (bg, fg) = resolveSeverityColors(level, c, solid)
                    val ratio = contrastRatio(fg, bg)
                    assertTrue("SeverityBadge($level, solid=$solid, dark=$dark) 对比度应 ≥ 4.5，实得 $ratio", ratio >= 4.5)
                }
            }
        }
        assertEquals(listOf("line1", "line2", "line3"), formatCodeLines("line1\r\nline2\rline3"))
        assertEquals(emptyList<String>(), formatCodeLines(""))
        assertEquals("IllegalStateException: boom", extractStackHeadline("\n  IllegalStateException: boom \n\tat Foo.bar"))

        val options = listOf(
            PickerOption("a", "Google Gemini", detail = "多模态", badge = "推荐", keywords = "ai"),
            PickerOption("b", "本地模型", detail = "llama.cpp", keywords = "offline qwen"),
        )
        assertEquals(2, filterPickerOptions(options, "").size)
        assertEquals(listOf(options[0]), filterPickerOptions(options, "GEMINI"))
        assertEquals(listOf(options[1]), filterPickerOptions(options, "qwen"))
        assertTrue(filterPickerOptions(options, "not-found").isEmpty())

        assertEquals(5 to false, resolveChipGroupSlice(5, maxVisibleItems = null, expanded = false))
        assertEquals(5 to false, resolveChipGroupSlice(5, maxVisibleItems = 5, expanded = false))
        assertEquals(3 to true, resolveChipGroupSlice(6, maxVisibleItems = 3, expanded = false))
        assertEquals(6 to true, resolveChipGroupSlice(6, maxVisibleItems = 3, expanded = true))
    }
}
