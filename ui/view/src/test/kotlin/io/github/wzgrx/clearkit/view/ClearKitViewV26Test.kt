package io.github.wzgrx.clearkit.view

import android.app.Application
import android.view.HapticFeedbackConstants
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ClearKit v2.6.0 `:clearkit-view` 回归单测套件：
 * 逐项覆盖 3 项 View P0、3 个未动文件 P1（SmoothCorners / ViewMotion / HostHaptics）、
 * CK-1 全部 View P1（浮窗/Insets/Toast/控件/图标/壁纸对比度）及剩余 P2 修复。
 */
class ClearKitViewV26Test {

    // ---- P0-02 + P2-08：HostPagination.slice 整数溢出与独立快照防护 ----

    @Test
    fun p0_02_paginationHandlesMaxPageSizeWithoutOverflowAndReturnsSnapshot() {
        val mutable = mutableListOf(1, 2)
        val slice = HostPagination.slice(mutable, page = 0, pageSize = Int.MAX_VALUE)
        assertEquals(0, slice.page)
        assertEquals(1, slice.totalPages)
        assertEquals(2, slice.totalItems)
        assertEquals(listOf(1, 2), slice.items)
        assertFalse(slice.hasPrevious)
        assertFalse(slice.hasNext)

        // P2-08：原列表结构修改不得让已返回快照触发 ConcurrentModificationException
        mutable.add(3)
        mutable.removeAt(0)
        assertEquals(listOf(1, 2), slice.items)

        // 极端负页码、超界页码与非法 pageSize 均安全归一化
        val singlePage = HostPagination.slice(listOf("a", "b", "c"), page = Int.MAX_VALUE, pageSize = Int.MAX_VALUE)
        assertEquals(0, singlePage.page)
        assertEquals(1, singlePage.totalPages)
        assertEquals(listOf("a", "b", "c"), singlePage.items)

        val minSize = HostPagination.slice(listOf("a", "b"), page = 1, pageSize = Int.MIN_VALUE)
        assertEquals(1, minSize.pageSize)
        assertEquals(2, minSize.totalPages)
        assertEquals(listOf("b"), minSize.items)
    }

    // ---- P0-04：HostProgressBarView 非有限进度值归一化不崩溃 ----

    @Test
    fun p0_04_progressBarNormalizesNanAndInfiniteValuesSafely() {
        val ui = HostUi(Application(), clearViewColors(ViewAccent.Teal, dark = false), isolateContext = false)

        val nanBar = ui.progressBar(Float.NaN, heightDp = Float.NaN)
        assertEquals(0f, nanBar.progress, 0.0001f)

        val posInfBar = ui.progressBar(Float.POSITIVE_INFINITY)
        assertEquals(0f, posInfBar.progress, 0.0001f)

        val negInfBar = ui.progressBar(Float.NEGATIVE_INFINITY)
        assertEquals(0f, negInfBar.progress, 0.0001f)

        nanBar.setProgress(0.65f, animate = false)
        assertEquals(0.65f, nanBar.progress, 0.0001f)

        nanBar.setProgress(Float.NaN, animate = false)
        assertEquals(0f, nanBar.progress, 0.0001f)

        nanBar.setProgress(Float.POSITIVE_INFINITY, animate = true)
        assertEquals(0f, nanBar.progress, 0.0001f)

        nanBar.setProgress(1.5f, animate = false)
        assertEquals(1f, nanBar.progress, 0.0001f)
    }

    // ---- P0-05 + P2-11：HostViewSpring 零阈值/非有限值即时停帧 + 结束帧重入回调隔离 ----

    @Test
    fun p0_05_hostViewSpringClampsZeroThresholdAndNonFiniteInputsWithoutStuckLoop() {
        // 1. 纯物理引擎对 threshold=0 / 非有限状态立即判定收敛
        assertTrue(HostSpringPhysics.settled(HostSpringPhysics.State(0f, 0f), target = 0f, threshold = 0f))
        assertTrue(HostSpringPhysics.settled(HostSpringPhysics.State(0f, 0f), target = 0f, threshold = -1f))
        assertTrue(HostSpringPhysics.settled(HostSpringPhysics.State(0f, 0f), target = 0f, threshold = Float.NaN))
        assertTrue(HostSpringPhysics.settled(HostSpringPhysics.State(Float.NaN, 0f), target = 10f, threshold = 0.5f))
        assertTrue(HostSpringPhysics.settled(HostSpringPhysics.State(0f, Float.POSITIVE_INFINITY), target = 10f, threshold = 0.5f))
        assertTrue(HostSpringPhysics.settled(HostSpringPhysics.State(0f, 0f), target = Float.NaN, threshold = 0.5f))

        val advancedNan = HostSpringPhysics.advance(
            state = HostSpringPhysics.State(Float.NaN, Float.POSITIVE_INFINITY),
            target = 100f,
            stiffness = Float.NaN,
            dampingRatio = Float.NEGATIVE_INFINITY,
            seconds = Float.NaN,
        )
        assertEquals(100f, advancedNan.value, 0.0001f)
        assertEquals(0f, advancedNan.velocity, 0.0001f)

        // 2. HostViewSpring threshold=0f 且起点已达目标时零帧停稳，不占 Choreographer
        val updates = mutableListOf<Float>()
        var ended = false
        val zeroThresholdSpring = HostViewSpring(
            stiffness = Float.NaN,
            dampingRatio = -1f,
            threshold = 0f,
            respectReduceMotion = false,
        ) { v -> updates += v }
        zeroThresholdSpring.animate(0f, 0f) { ended = true }
        assertFalse("threshold=0 起点已收敛不得保持 running", zeroThresholdSpring.running)
        assertEquals(listOf(0f), updates)
        assertTrue(ended)

        // 3. animate() 收到非有限值直接归一化并立即停帧
        updates.clear()
        ended = false
        zeroThresholdSpring.animate(from = 12f, to = Float.NaN, velocity = Float.POSITIVE_INFINITY) { ended = true }
        assertFalse(zeroThresholdSpring.running)
        assertEquals(listOf(12f), updates)
        assertTrue(ended)

        updates.clear()
        ended = false
        zeroThresholdSpring.animate(from = Float.NaN, to = Float.NaN) { ended = true }
        assertFalse(zeroThresholdSpring.running)
        assertEquals(listOf(0f), updates)
        assertTrue(ended)
    }

    @Test
    fun p2_11_hostViewSpringDoesNotPrematurelyInvokeNextOnEndWhenRestartedInFinishFrame() {
        var firstEnded = 0
        var secondEnded = 0
        var restarted = false
        lateinit var spring: HostViewSpring

        spring = HostViewSpring(
            stiffness = 420f,
            dampingRatio = 0.9f,
            threshold = 0.5f,
            respectReduceMotion = false,
        ) { value ->
            if (!restarted && value == 100f) {
                restarted = true
                // 在第一段结束帧 onUpdate 内启动第二段新动画
                spring.startWithoutChoreographerForTest(from = 100f, to = 200f) {
                    secondEnded++
                }
            }
        }

        // 第一段从非常接近终点处步进一帧触发收敛
        spring.startWithoutChoreographerForTest(from = 99.9f, to = 100f, velocity = 0f) {
            firstEnded++
        }
        spring.doFrame(1_000_000L)

        assertTrue("应在第一段结束帧内成功启动第二段动画", restarted)
        assertEquals("第一段结束回调必须准确执行一次", 1, firstEnded)
        assertEquals("第二段新动画尚未完成，绝不得提前触发其 onEnd", 0, secondEnded)
        assertTrue("第二段新动画应保持运行态", spring.running)

        // 驱动第二段动画直至自然收敛
        var frameNanos = 2_000_000L
        var steps = 0
        while (spring.running && steps < 240) {
            frameNanos += 16_666_667L
            spring.doFrame(frameNanos)
            steps++
        }
        assertFalse("第二段动画应在合理帧数内收敛", spring.running)
        assertEquals("第二段结束回调仅应在第二段完成时触发一次", 1, secondEnded)
    }

    // ---- P1-07 / P1-08 / P2-03：SmoothCorners Alpha 叠乘、NaN/Inf、RTL 镜像与仅底圆角 ----

    @Test
    fun p1_07_smoothRoundRectDrawableComposesAlphaWithOriginalFillAndStrokeAlpha() {
        // 半透明填充（alpha=128）+ 半透明描边（alpha=64）
        val d = SmoothRoundRectDrawable(
            fillColor = 0x80FFFFFF.toInt(),
            radiusPx = 20f,
            strokeColor = 0x40000000,
            strokeWidthPx = 2f,
        )
        assertEquals(128, d.effectiveFillAlpha())
        assertEquals(64, d.effectiveStrokeAlpha())

        // setAlpha(255) 不得把半透明背景覆盖成 255 不透明
        d.setAlpha(255)
        assertEquals(128, d.effectiveFillAlpha())
        assertEquals(64, d.effectiveStrokeAlpha())

        // setAlpha(128) 与原始透明度按 (base * alpha + 127) / 255 合成
        d.setAlpha(128)
        assertEquals((128 * 128 + 127) / 255, d.effectiveFillAlpha())
        assertEquals((64 * 128 + 127) / 255, d.effectiveStrokeAlpha())

        // setFillColor 在非 255 全局透明度下也必须同步叠乘 alphaByte
        d.setFillColor(0xFF112233.toInt())
        assertEquals(128, d.effectiveFillAlpha())

        d.setAlpha(255)
        assertEquals(255, d.effectiveFillAlpha())
    }

    @Test
    fun p1_08_smoothCornerMathGuardsNanInfSupportsRtlAndBottomOnlyOutline() {
        // 1. NaN / ±Infinity 不透传且全为有限非负数
        val fromNan = SmoothCornerMath.clampRadii(100f, 100f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 20f)
        assertTrue(fromNan.all { it.isFinite() && it >= 0f })
        assertEquals(0f, fromNan[0], 0.001f)
        assertEquals(0f, fromNan[1], 0.001f)
        assertEquals(0f, fromNan[2], 0.001f)
        assertEquals(20f, fromNan[3], 0.001f)

        val hugeWidth = SmoothCornerMath.clampRadii(Float.POSITIVE_INFINITY, 100f, 20f, 20f, 20f, 20f)
        assertTrue(hugeWidth.all { it == 0f })

        val maxFloatRadii = SmoothCornerMath.clampRadii(100f, 80f, Float.MAX_VALUE, Float.MAX_VALUE, 10f, 10f)
        assertTrue(maxFloatRadii.all { it.isFinite() && it >= 0f })
        assertTrue(maxFloatRadii[0] + maxFloatRadii[1] <= 100.01f)

        assertEquals(0f, SmoothCornerMath.smoothExtent(Float.NaN, 50f), 0.001f)
        assertEquals(0f, SmoothCornerMath.smoothExtent(Float.POSITIVE_INFINITY, 50f), 0.001f)
        assertEquals(0f, SmoothCornerMath.smoothExtent(20f, Float.NaN), 0.001f)

        // 2. RTL 自动镜像交换左右圆角
        val asymmetric = SmoothRoundRectDrawable(
            fillColor = 0xFF000000.toInt(),
            topLeftPx = 24f,
            topRightPx = 4f,
            bottomRightPx = 8f,
            bottomLeftPx = 16f,
        )
        assertFalse(asymmetric.isAutoMirrored)
        asymmetric.isAutoMirrored = true
        assertTrue(asymmetric.isAutoMirrored)
        assertTrue(asymmetric.onLayoutDirectionChanged(View.LAYOUT_DIRECTION_RTL))
        val rtlRadii = asymmetric.resolvedCornerRadii()
        assertEquals(4f, rtlRadii[0], 0.001f)  // topLeft <- topRight
        assertEquals(24f, rtlRadii[1], 0.001f) // topRight <- topLeft
        assertEquals(16f, rtlRadii[2], 0.001f) // bottomRight <- bottomLeft
        assertEquals(8f, rtlRadii[3], 0.001f)  // bottomLeft <- bottomRight

        assertTrue(asymmetric.onLayoutDirectionChanged(View.LAYOUT_DIRECTION_LTR))
        val ltrRadii = asymmetric.resolvedCornerRadii()
        assertEquals(24f, ltrRadii[0], 0.001f)
        assertEquals(4f, ltrRadii[1], 0.001f)
        assertEquals(8f, ltrRadii[2], 0.001f)
        assertEquals(16f, ltrRadii[3], 0.001f)

        // 3. API 28–32 仅底圆角（top=0, bottom=24）不得退化为直角
        val botOnly = SmoothCornerMath.computeCompatOutline(
            left = 0, top = 0, right = 200, bottom = 100,
            topLeft = 0f, topRight = 0f, bottomRight = 24f, bottomLeft = 24f,
        )
        assertEquals(-24f, botOnly[1], 0.001f) // top 向外偏移 -avgBot
        assertEquals(100f, botOnly[3], 0.001f)
        assertEquals(24f, botOnly[4], 0.001f)
    }

    // ---- P1-09 + P2-12：ViewMotion.physic 边界精确性、NaN 守卫与默认单例缓存 ----

    @Test
    fun p1_09_viewMotionPhysicHitsExactEndpointsGuardsNanAndCachesDefault() {
        assertSame("默认参数应复用缓存单例", ViewMotion.physic(), ViewMotion.physic(0.8f, 0.95f))

        val slowConfigs = listOf(
            2.0f to 0.95f,
            6.283f to 1.0f,
            3.0f to 1.8f,
            Float.NaN to Float.NaN,
            Float.POSITIVE_INFINITY to Float.NEGATIVE_INFINITY,
        )
        for ((r, d) in slowConfigs) {
            val interp = ViewMotion.physic(r, d)
            assertEquals(0f, interp.getInterpolation(Float.NaN), 0.0001f)
            assertEquals(0f, interp.getInterpolation(Float.NEGATIVE_INFINITY), 0.0001f)
            assertEquals(0f, interp.getInterpolation(Float.POSITIVE_INFINITY), 0.0001f)
            assertEquals(0f, interp.getInterpolation(-0.5f), 0.0001f)
            assertEquals(0f, interp.getInterpolation(0f), 0.0001f)
            assertEquals("($r,$d) t=1f 必须精确返回 1f", 1f, interp.getInterpolation(1f), 0.0001f)
            assertEquals("($r,$d) t>1f 必须精确返回 1f", 1f, interp.getInterpolation(1.5f), 0.0001f)
            val nearEnd = interp.getInterpolation(0.99f)
            assertTrue("($r,$d) 终点前应平滑逼近 1f，实得 $nearEnd", nearEnd in 0.9f..1f)
        }
    }

    // ---- P1-10：HostHaptics 接入 reduceMotion、避免重复 CLOCK_TICK、异常隔离 ----

    private class RecordingHapticView(
        private val result: Boolean = false,
        private val shouldThrow: Boolean = false,
    ) : View(Application()) {
        val calls = mutableListOf<Int>()

        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            calls += feedbackConstant
            if (shouldThrow) throw SecurityException("OEM haptic blocked")
            return result
        }
    }

    @Test
    fun p1_10_hostHapticsRespectsReduceMotionAvoidsDuplicateClockTickAndIsolatesExceptions() {
        val previous = HostMotionPolicy.reduceMotionOverride
        try {
            // 1. 减敏开启时不触发任何触觉反馈
            HostMotionPolicy.reduceMotionOverride = true
            val reducedView = RecordingHapticView(result = true)
            HostHaptics.perform(reducedView, HostHaptic.CONFIRM)
            assertTrue("reduceMotion=true 时不应触发触觉", reducedView.calls.isEmpty())

            // 2. 减敏关闭且本身就是 CLOCK_TICK 返回 false 时，绝不二次调用 CLOCK_TICK
            HostMotionPolicy.reduceMotionOverride = false
            val clockTickView = RecordingHapticView(result = false)
            HostHaptics.perform(clockTickView, HostHaptic.TICK)
            assertEquals(
                "SDK_INT=0 时 TICK 解析为 CLOCK_TICK，失败后不应重复回退",
                listOf(HapticFeedbackConstants.CLOCK_TICK),
                clockTickView.calls,
            )

            // 3. 非 CLOCK_TICK（如 LONG_PRESS）返回 false 时回退一次 CLOCK_TICK
            val fallbackView = RecordingHapticView(result = false)
            HostHaptics.perform(fallbackView, HostHaptic.LONG_PRESS)
            assertEquals(
                listOf(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.CLOCK_TICK),
                fallbackView.calls,
            )

            // 4. OEM 抛出异常时安全吞并隔离，不崩溃宿主
            val throwingView = RecordingHapticView(shouldThrow = true)
            HostHaptics.perform(throwingView, HostHaptic.CONFIRM)
            assertEquals(1, throwingView.calls.size)
        } finally {
            HostMotionPolicy.reduceMotionOverride = previous
        }
    }

    // ---- P1-11：HostFloatingPanelMath 小视口硬上限不越界 ----

    @Test
    fun p1_11_floatingPanelRespectsRealViewportHardUpperBoundInSmallWindow() {
        // 视口宽度仅 200px、左右边距 8px -> 可用宽 184px，小于默认 minWidth 240px
        val (w, h) = HostFloatingPanelMath.clampPanelSize(
            requestedWidthPx = 312,
            requestedHeightPx = 380,
            minWidthPx = 240,
            minHeightPx = 220,
            visLeft = 0,
            visTop = 0,
            visRight = 200,
            visBottom = 180,
            marginPx = 8,
        )
        assertEquals(184, w)
        assertEquals(164, h)

        val (newLeft, newW, newH) = HostFloatingPanelMath.computeDualCornerResize(
            fromLeftCorner = false,
            startLeftPx = 8,
            startWidthPx = 184,
            startHeightPx = 164,
            dxPx = 500,
            dyPx = 500,
            visLeft = 0,
            visTop = 0,
            visRight = 200,
            visBottom = 180,
            minWidthPx = 240,
            minHeightPx = 220,
            marginPx = 8,
            currentTopPx = 8,
        )
        assertEquals(8, newLeft)
        assertTrue("缩放后宽度不得越过真实安全区，实得 $newW", newLeft + newW <= 200 - 8)
        assertTrue("缩放后高度不得越过真实安全区，实得 $newH", 8 + newH <= 180 - 8)
    }

    // ---- P1-15 / P1-16 / P1-17：HostInsets 多订阅、旧系统坐标统一与 API 30+ 底部切口 ----

    private class CapturingInsetsView : View(Application()) {
        var currentListener: OnApplyWindowInsetsListener? = null
        var setListenerCalls = 0
        var clearListenerCalls = 0

        override fun setOnApplyWindowInsetsListener(listener: OnApplyWindowInsetsListener?) {
            currentListener = listener
            if (listener != null) setListenerCalls++ else clearListenerCalls++
        }
    }

    @Test
    fun p1_15_16_17_hostInsetsSupportsMultipleSubscribersUnifiedLegacyCoordsAndCutoutMask() {
        // P1-15：同一 View 多次 observeInsets 共享单监听器并独立解绑
        val view = CapturingInsetsView()
        val unsubA = HostInsets.observeInsets(view, includeIme = false) {}
        val unsubB = HostInsets.observeInsets(view, includeIme = true) {}
        assertEquals(1, view.setListenerCalls)
        assertNotNull(view.currentListener)
        assertEquals(2, HostInsets.subscriberCountForTest(view))

        // 解绑第一个不应清空底层监听器；重复解绑幂等
        unsubA()
        unsubA()
        assertNotNull(view.currentListener)
        assertEquals(0, view.clearListenerCalls)
        assertEquals(1, HostInsets.subscriberCountForTest(view))

        // 解绑最后一个才清空底层监听器
        unsubB()
        assertNull(view.currentListener)
        assertEquals(1, view.clearListenerCalls)
        assertEquals(0, HostInsets.subscriberCountForTest(view))

        // P1-16：Android 10 及以下偏移窗口统一屏幕坐标系计算遮挡
        // 窗口位于屏幕 Y=300，高度 1000（底边 1300），可见区底边 1100 -> 遮挡 200px
        assertEquals(200, HostInsets.computeLegacyImeBottomGap(rootTopOnScreen = 300, rootHeight = 1000, visibleBottomOnScreen = 1100))
        // 全屏窗口正常键盘遮挡
        assertEquals(800, HostInsets.computeLegacyImeBottomGap(rootTopOnScreen = 0, rootHeight = 2400, visibleBottomOnScreen = 1600))
        // 异常半高过小帧被安全过滤
        assertEquals(0, HostInsets.computeLegacyImeBottomGap(rootTopOnScreen = 0, rootHeight = 2400, visibleBottomOnScreen = 500))

        // P1-17：API 30+ 底部安全区掩码包含 displayCutout，而 navBarBottom 保持纯导航栏语义
        val bitSystemBars = 1 shl 0
        val bitCutout = 1 shl 1
        val bitIme = 1 shl 2
        val safeBottomWithIme = HostInsets.combineBottomMask(
            systemBarsMask = bitSystemBars,
            displayCutoutMask = bitCutout,
            imeMask = bitIme,
            includeIme = true,
            includeCutout = true,
        )
        val safeBottomNoIme = HostInsets.combineBottomMask(
            systemBarsMask = bitSystemBars,
            displayCutoutMask = bitCutout,
            imeMask = bitIme,
            includeIme = false,
            includeCutout = true,
        )
        val navBarOnly = HostInsets.combineBottomMask(
            systemBarsMask = bitSystemBars,
            displayCutoutMask = bitCutout,
            imeMask = bitIme,
            includeIme = false,
            includeCutout = false,
        )
        assertTrue((safeBottomWithIme and bitCutout) != 0)
        assertTrue((safeBottomWithIme and bitIme) != 0)
        assertTrue((safeBottomNoIme and bitCutout) != 0)
        assertEquals(0, safeBottomNoIme and bitIme)
        assertEquals(0, navBarOnly and bitCutout)
        assertEquals(0, navBarOnly and bitIme)
    }

    // ---- P1-19 / P1-20 / P1-21 / P1-22 / P2-13：HostToast 令牌所有权、回调更新、按住续期与溢出防护 ----

    @Test
    fun p1_19_hostToastProgressTokenOwnershipPreventsHijackAndZombieRecreate() {
        HostToast.resetProgressStateForTest()
        try {
            val (tokenA, createdA) = HostToast.claimProgressRequest(null)
            assertTrue(createdA)
            assertTrue(HostToast.isProgressTokenActive(tokenA))

            val (tokenB, createdB) = HostToast.claimProgressRequest(null)
            assertTrue(createdB)
            assertFalse("新任务 B 创建后旧令牌 A 立即失效", HostToast.isProgressTokenActive(tokenA))
            assertTrue(HostToast.isProgressTokenActive(tokenB))

            // 过期令牌 A 尝试刷新或关闭均被拒绝，不得夺回 B 的所有权
            val (_, updateAAllowed) = HostToast.claimProgressRequest(tokenA)
            assertFalse(updateAAllowed)
            assertFalse(HostToast.releaseProgressToken(tokenA))
            assertTrue("任务 B 仍保持活跃", HostToast.isProgressTokenActive(tokenB))

            // 合法令牌 B 刷新通过，关闭后再次用 B 刷新不得重建
            val (_, updateBAllowed) = HostToast.claimProgressRequest(tokenB)
            assertTrue(updateBAllowed)
            assertTrue(HostToast.releaseProgressToken(tokenB))
            assertFalse(HostToast.isProgressTokenActive(tokenB))
            assertFalse(HostToast.claimProgressRequest(tokenB).second)
        } finally {
            HostToast.resetProgressStateForTest()
        }
    }

    @Test
    fun p1_20_21_22_p2_13_hostToastUpdatesActionRespectsHoldHandlesDetachAndClampsDuration() {
        // P2-13：超长时长夹紧且截止时间加法绝不溢出为负数
        assertEquals(HostToastTiming.MAX_DURATION_MS, HostToastTiming.timeout(Long.MAX_VALUE, hasAction = false))
        assertEquals(HostToastTiming.MAX_DURATION_MS, HostToastTiming.afterRelease(Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, HostToast.safeAddDeadline(Long.MAX_VALUE - 50L, 10_000L))

        // P1-20 + P1-21 + P1-22：按住续期不重启定时器、续期更新最新动作回调、外部离窗幂等清理
        var now = 10_000L
        val postedDelays = mutableListOf<Long>()
        var cancelCount = 0
        var cleanupCount = 0
        val executed = mutableListOf<String>()

        try {
            HostToast.attachSnackForTest(
                row = View(Application()),
                initialTimeoutMs = 3500L,
                initialAction = { executed += "itemA" },
                clockMs = { now },
                onPost = { d -> postedDelays += d },
                onCancel = { cancelCount++ },
                onCleanup = { cleanupCount++ },
            )
            HostToast.scheduleActiveSnackForTest(3500L)
            assertEquals(listOf(3500L), postedDelays)

            // 1 秒后按住提示条，定时器应暂停
            now += 1000L
            HostToast.holdActiveSnackForTest(true)
            val postsBeforeRefresh = postedDelays.size

            // 按住期间同文案续期 5000ms 并替换最新回调为 itemB：必须更新 remaining 且不得重启定时器
            HostToast.scheduleActiveSnackForTest(5000L, nextAction = { executed += "itemB" })
            assertEquals("按住期间续期不得重新调度关闭定时器", postsBeforeRefresh, postedDelays.size)
            assertEquals(5000L, HostToast.activeSnackStateForTest().second)

            // 松手后按新 remaining=5000ms 重新调度
            HostToast.holdActiveSnackForTest(false)
            assertEquals(5000L, postedDelays.last())

            // 点击操作按钮应执行最新 itemB 而非旧 itemA
            HostToast.clickActiveSnackActionForTest()
            assertEquals(listOf("itemB"), executed)
            assertFalse("关闭后应同步清空活跃引用", HostToast.activeSnackStateForTest().first)

            // 再次挂载并模拟外部 onViewDetachedFromWindow：幂等清理并清空活跃引用与队列
            cleanupCount = 0
            HostToast.attachSnackForTest(
                row = View(Application()),
                initialTimeoutMs = 3500L,
                initialAction = null,
                clockMs = { now },
                onPost = { d -> postedDelays += d },
                onCancel = { cancelCount++ },
                onCleanup = { cleanupCount++ },
            )
            assertEquals(1, HostToast.activeSnackStateForTest().third)
            HostToast.detachActiveSnackExternallyForTest()
            HostToast.detachActiveSnackExternallyForTest()
            assertEquals("外部离窗清理必须幂等仅执行一次", 1, cleanupCount)
            assertFalse("外部离窗必须同步清空活跃引用", HostToast.activeSnackStateForTest().first)
        } finally {
            HostToast.clearActiveSnackForTest()
        }
    }

    // ---- P1-23 / P1-25 / P2-09 / P2-10：滑块极端范围、RTL 流式布局、限高 ScrollView、无全局覆写 ----

    @Test
    fun p1_23_25_p2_09_10_hostWidgetsHandleExtremeSliderRtlFlowMeasureCapAndCleanToggle() {
        // P1-23：极端整数范围不溢出（全 32 位 Int 跨度 42.9 亿映射到 Int.MAX_VALUE 步，单步分辨率 ≤ 2）
        assertEquals(Int.MAX_VALUE, HostUi.sliderSeekMax(Int.MIN_VALUE, Int.MAX_VALUE))
        assertEquals(0, HostUi.sliderValueToProgress(Int.MIN_VALUE, Int.MAX_VALUE, Int.MIN_VALUE))
        assertEquals(Int.MAX_VALUE, HostUi.sliderValueToProgress(Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE))
        val midProgress = HostUi.sliderValueToProgress(Int.MIN_VALUE, Int.MAX_VALUE, 0)
        val midRoundTrip = HostUi.sliderProgressToValue(Int.MIN_VALUE, Int.MAX_VALUE, midProgress)
        assertTrue("极端 32 位跨度中点反算误差应 ≤ 1，实得 $midRoundTrip", kotlin.math.abs(midRoundTrip) <= 1)
        assertEquals(Int.MIN_VALUE, HostUi.sliderProgressToValue(Int.MIN_VALUE, Int.MAX_VALUE, 0))
        assertEquals(Int.MAX_VALUE, HostUi.sliderProgressToValue(Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE))

        // min == Int.MAX_VALUE 与反向区间绝不溢出抛异常
        assertEquals(0, HostUi.sliderSeekMax(Int.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(0, HostUi.sliderValueToProgress(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, HostUi.sliderProgressToValue(Int.MAX_VALUE, Int.MAX_VALUE, 0))
        assertEquals(0, HostUi.sliderSeekMax(100, 50))
        assertEquals(100, HostUi.sliderProgressToValue(100, 50, 0))

        // 常规区间 1:1 精确映射
        assertEquals(90, HostUi.sliderSeekMax(10, 100))
        assertEquals(45, HostUi.sliderValueToProgress(10, 100, 55))
        assertEquals(55, HostUi.sliderProgressToValue(10, 100, 45))

        // P1-25：FlowChipLayout LTR/RTL 坐标镜像
        assertEquals(
            10,
            HostUi.computeFlowChildLeft(containerWidth = 300, paddingLeft = 10, paddingRight = 20, startOffset = 0, childWidth = 80, rtl = false),
        )
        assertEquals(
            200,
            HostUi.computeFlowChildLeft(containerWidth = 300, paddingLeft = 10, paddingRight = 20, startOffset = 0, childWidth = 80, rtl = true),
        )
        assertEquals(
            112,
            HostUi.computeFlowChildLeft(containerWidth = 300, paddingLeft = 10, paddingRight = 20, startOffset = 88, childWidth = 80, rtl = true),
        )

        // P2-09：限高 ScrollView 保留父级 EXACTLY / AT_MOST 硬约束
        assertEquals(
            View.MeasureSpec.AT_MOST to 100,
            HostUi.constrainHeightModeAndSize(View.MeasureSpec.AT_MOST, size = 100, maxHeightPx = 240),
        )
        assertEquals(
            View.MeasureSpec.AT_MOST to 240,
            HostUi.constrainHeightModeAndSize(View.MeasureSpec.AT_MOST, size = 400, maxHeightPx = 240),
        )
        assertEquals(
            View.MeasureSpec.EXACTLY to 100,
            HostUi.constrainHeightModeAndSize(View.MeasureSpec.EXACTLY, size = 100, maxHeightPx = 240),
        )
        assertEquals(
            View.MeasureSpec.AT_MOST to 240,
            HostUi.constrainHeightModeAndSize(View.MeasureSpec.UNSPECIFIED, size = 0, maxHeightPx = 240),
        )

        // P2-10：toggleRow 无动画更新不修改全局 HostMotionPolicy.reduceMotionOverride
        val prevOverride = HostMotionPolicy.reduceMotionOverride
        try {
            HostMotionPolicy.reduceMotionOverride = false
            val ui = HostUi(Application(), clearViewColors(ViewAccent.Teal, dark = false), isolateContext = false)
            val row = ui.toggleRow("测试开关", checked = false) {}
            row.setChecked(true, animate = false)
            assertTrue(row.checked)
            assertEquals(false, HostMotionPolicy.reduceMotionOverride)
        } finally {
            HostMotionPolicy.reduceMotionOverride = prevOverride
        }
    }

    // ---- P1-26 / P2-01 / P2-02：HostIcons 动态镜像、图元缓存与 tint Alpha 叠乘 ----

    @Test
    fun p1_26_p2_01_p2_02_hostIconsUpdateMirrorDynamicallyCachePrimitivesAndComposeTintAlpha() {
        // P2-01：静态图元列表跨调用返回同一缓存实例
        assertSame(HostIcons.primitivesOf(HostIcon.Settings), HostIcons.primitivesOf(HostIcon.Settings))
        assertSame(HostIcons.primitivesOf(HostIcon.Back), HostIcons.primitivesOf(HostIcon.Back))

        // P1-26：默认创建跟随当前图标的 autoMirror；显式覆盖保持独立
        val drawable = HostIcons.drawable(HostIcon.Close, 0x80FFFFFF.toInt())
        assertFalse(drawable.isAutoMirrored)
        drawable.icon = HostIcon.Back
        assertTrue("切换到 Back 后应动态启用 RTL 镜像", drawable.isAutoMirrored)
        drawable.icon = HostIcon.Search
        assertFalse("切换回 Search 后应关闭 RTL 镜像", drawable.isAutoMirrored)

        val explicitFalse = HostVectorDrawable(HostIcon.Back, 0xFFFFFFFF.toInt(), autoMirror = false)
        assertFalse("显式传入 autoMirror=false 覆盖 Back 默认值", explicitFalse.isAutoMirrored)
        explicitFalse.icon = HostIcon.Undo
        assertFalse("显式覆盖后切换图标仍保持 false", explicitFalse.isAutoMirrored)

        val iconView = HostIcons.view(Application(), HostIcon.Close, 0x80112233.toInt())
        assertFalse(iconView.isIconAutoMirrored())
        iconView.setIcon(HostIcon.Back)
        assertTrue(iconView.isIconAutoMirrored())

        // P2-02：tint 原始 Alpha 与 Drawable Alpha 叠乘
        assertEquals(128, drawable.effectiveAlpha())
        drawable.setAlpha(128)
        assertEquals((128 * 128 + 127) / 255, drawable.effectiveAlpha())
        drawable.setTintColor(0x80FF0000.toInt())
        assertEquals((128 * 128 + 127) / 255, drawable.effectiveAlpha())
        drawable.setAlpha(255)
        assertEquals(128, drawable.effectiveAlpha())
    }

    // ---- P1-27：HostWallpaperPalette 主/次前景在极值与半透明最不利背景下均达 WCAG AA ----

    @Test
    fun p1_27_hostWallpaperPaletteMeetsWcagAaAcrossExtremeSeedsOverridesAndAlphas() {
        val seeds = intArrayOf(
            0xFF000000.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF777777.toInt(),
            0xFFFF0000.toInt(),
            0xFF00FF00.toInt(),
            0xFF0000FF.toInt(),
            0xFFFFFF00.toInt(),
            0xFF1A237E.toInt(),
        )
        val alphas = intArrayOf(140, 180, 216, 255)
        val overrides = arrayOf<Boolean?>(null, false, true)

        for (seed in seeds) {
            for (darkOverride in overrides) {
                for (alpha in alphas) {
                    val palette = HostWallpaperPalette.deriveGlassSurface(seed, darkOverride, alpha)
                    val opaqueSurface = palette.surfaceArgb or 0xFF000000.toInt()
                    val overBlack = HostWallpaperPalette.compositeOver(palette.surfaceArgb, 0xFF000000.toInt())
                    val overWhite = HostWallpaperPalette.compositeOver(palette.surfaceArgb, 0xFFFFFFFF.toInt())

                    for (bg in intArrayOf(opaqueSurface, overBlack, overWhite)) {
                        val primaryRatio = HostWallpaperPalette.contrastRatio(palette.onSurfaceArgb, bg)
                        val secondaryRatio = HostWallpaperPalette.contrastRatio(palette.onSurfaceSecondaryArgb, bg)
                        assertTrue(
                            "主前景对比度应 ≥ 4.5 (seed=#${seed.toUInt().toString(16)}, dark=$darkOverride, alpha=$alpha, ratio=$primaryRatio)",
                            primaryRatio >= 4.5,
                        )
                        assertTrue(
                            "次前景对比度应 ≥ 4.5 (seed=#${seed.toUInt().toString(16)}, dark=$darkOverride, alpha=$alpha, ratio=$secondaryRatio)",
                            secondaryRatio >= 4.5,
                        )
                    }
                }
            }
        }
    }

    // ---- P2-04 / P2-05 / P2-06 / P2-07：剩余小 P2 回归 ----

    @Test
    fun p2_04_05_06_07_decorZOrderPinyinExtendedHanBoundedCacheAndSheetMaxBody() {
        // P2-04：计入目标负 translationZ 后有效 Z 仍高于兄弟视图
        val targetElevation = HostDecorLayers.resolveTargetElevation(
            currentElevation = 4f,
            currentTranslationZ = -6f,
            minElevationPx = 8f,
            maxSiblingZ = 10f,
        )
        assertEquals(17f, targetElevation, 0.001f)
        assertTrue(targetElevation + (-6f) > 10f)

        // P2-06：Unicode 扩展区汉字代理对（U+20000 '𠀀'）按码点识别为 HAN 并转写
        val extBChar = String(Character.toChars(0x20000))
        assertTrue(HostPinyinMatcher.isHanCodePoint(0x20000))
        val (full, initials) = HostPinyinMatcher.ofWithCodePointTransliterator("${extBChar}测试") { token ->
            when (token) {
                extBChar -> "qiu"
                "测" -> "ce"
                "试" -> "shi"
                else -> ""
            }
        }
        assertEquals("qiuceshi", full)
        assertEquals("qcs", initials)

        // P2-05：高并发写入严格保持在 MAX_CACHE_SIZE 上限内
        HostPinyinMatcher.clearCache()
        val pool = Executors.newFixedThreadPool(6)
        try {
            val tasks = (1..6).map { worker ->
                Callable {
                    repeat(1000) { idx ->
                        HostPinyinMatcher.of("key_${worker}_$idx")
                    }
                    true
                }
            }
            for (f in pool.invokeAll(tasks)) {
                assertTrue(f.get(10, TimeUnit.SECONDS))
            }
            val size = HostPinyinMatcher.cacheSizeForTest()
            assertTrue("LRU 有界缓存绝不得超过上限，实得 $size", size <= HostPinyinMatcher.MAX_CACHE_SIZE)
            assertEquals(HostPinyinMatcher.MAX_CACHE_SIZE, size)
        } finally {
            pool.shutdownNow()
            HostPinyinMatcher.clearCache()
        }

        // P2-07：maxScrollBodyHeightPx 绝不超过实际可用高度
        assertEquals(0, HostSheetMetrics.maxScrollBodyHeightPx(100, 70, 20, 10, 96))
        assertEquals(40, HostSheetMetrics.maxScrollBodyHeightPx(140, 70, 20, 10, 96))
    }

    // ---- Astra 终审回归：P1-10 HostInsets 弱引用闭环解耦与初派异常清理 ----

    @Test
    fun astra_p1_10_hostInsetsBreaksWeakHashMapStrongCycleAndCleansUpOnInitialDispatchFailure() {
        // 1. 初次 dispatch 抛异常时自动清理订阅者并卸载底层监听器，不残留僵尸 hub
        val failingView = CapturingInsetsView()
        var caught = false
        try {
            HostInsets.observeInsets(failingView) {
                throw IllegalStateException("initial dispatch boom")
            }
        } catch (_: IllegalStateException) {
            caught = true
        }
        assertTrue("初次派发异常应原样抛出", caught)
        assertEquals("初次派发失败必须清理订阅计数", 0, HostInsets.subscriberCountForTest(failingView))
        assertNull("唯一订阅者失败后必须卸掉底层监听器", failingView.currentListener)

        // 2. 已有正常订阅者时，新订阅者初派失败不得误拆正常订阅者
        val sharedView = CapturingInsetsView()
        val unsubHealthy = HostInsets.observeInsets(sharedView) {}
        var secondCaught = false
        try {
            HostInsets.observeInsets(sharedView) {
                throw IllegalStateException("second boom")
            }
        } catch (_: IllegalStateException) {
            secondCaught = true
        }
        assertTrue(secondCaught)
        assertEquals(1, HostInsets.subscriberCountForTest(sharedView))
        assertNotNull(sharedView.currentListener)
        unsubHealthy()
        assertEquals(0, HostInsets.subscriberCountForTest(sharedView))
        assertNull(sharedView.currentListener)

        // 3. installDynamicBottomPadding 捕获 View 且遗漏解绑时，全局 WeakHashMap 不得强持有 View 阻止 GC
        fun createLeakingViewAndForgetUnsub(): WeakReference<View> {
            val transientView = CapturingInsetsView()
            HostInsets.installDynamicBottomPadding(transientView, baseBottomPx = 12)
            return WeakReference(transientView)
        }
        val weakRef = createLeakingViewAndForgetUnsub()
        repeat(8) {
            if (weakRef.get() == null) return@repeat
            System.gc()
            System.runFinalization()
            Thread.sleep(20L)
        }
        assertNull("遗漏解绑后 View 必须能被 GC 回收，绝不可被 HostInsets.hubs 强引用闭环锁死", weakRef.get())
    }

    // ---- Astra 终审回归：P1-11 HostSpring 大坐标半 ULP 停滞与极慢弹簧收敛 ----

    @Test
    fun astra_p1_11_hostSpringConvergesOnSubUlpStallCoordinatesAndExtremeOverdamping() {
        // 1. Astra 反例精确复现：value=4096f, target=4096.0625f, v=0.03125f（以及从静止起跳 v=0f）, k=1f, z=1f, threshold=0.001f
        for (initV in floatArrayOf(0.03125f, 0f)) {
            var state = HostSpringPhysics.State(value = 4096f, velocity = initV)
            var physicsSteps = 0
            while (!HostSpringPhysics.settled(state, target = 4096.0625f, threshold = 0.001f) && physicsSteps < 20_000) {
                state = HostSpringPhysics.advance(state, target = 4096.0625f, stiffness = 1f, dampingRatio = 1f, seconds = 1f / 240f)
                physicsSteps++
            }
            assertTrue(
                "HostSpringPhysics.advance(v0=$initV) 必须在有限步数内收敛而非卡死在半 ULP 停滞（steps=$physicsSteps, state=$state）",
                HostSpringPhysics.settled(state, target = 4096.0625f, threshold = 0.001f),
            )
        }

        // 2. HostViewSpring 在 120Hz 下驱动同一反例与更大坐标（16384f）均自然收敛并触发 onEnd
        for (startVal in floatArrayOf(4096f, 16384f)) {
            val targetVal = startVal + 0.0625f
            var ended = false
            var lastVal = startVal
            val spring = HostViewSpring(
                stiffness = 1f,
                dampingRatio = 1f,
                threshold = 0.001f,
                respectReduceMotion = false,
            ) { v -> lastVal = v }
            spring.startWithoutChoreographerForTest(from = startVal, to = targetVal, velocity = 0.03125f) {
                ended = true
            }
            var nanos = 1_000_000L
            var frames = 0
            while (spring.running && frames < 5000) {
                nanos += 8_333_333L // 120Hz
                spring.doFrame(nanos)
                frames++
            }
            assertFalse("HostViewSpring($startVal -> $targetVal) 必须收敛停帧（frames=$frames）", spring.running)
            assertTrue("收敛后必须触发 onEnd", ended)
            assertEquals(targetVal, lastVal, 0f)
        }

        // 3. 极端过阻尼弹簧受最长运行时间兜底保护，绝不永久占用 Choreographer
        var slowEnded = false
        var slowLast = 0f
        val slowSpring = HostViewSpring(
            stiffness = 1f,
            dampingRatio = 200f,
            threshold = 0.001f,
            respectReduceMotion = false,
        ) { v -> slowLast = v }
        slowSpring.startWithoutChoreographerForTest(from = 0f, to = 100f) { slowEnded = true }
        var slowNanos = 1_000_000L
        var slowFrames = 0
        while (slowSpring.running && slowFrames < 5000) {
            slowNanos += 16_666_667L // 60Hz
            slowSpring.doFrame(slowNanos)
            slowFrames++
        }
        assertFalse("极端过阻尼弹簧必须在兜底时长内停帧", slowSpring.running)
        assertTrue(slowEnded)
        assertEquals(100f, slowLast, 0f)
    }
}
