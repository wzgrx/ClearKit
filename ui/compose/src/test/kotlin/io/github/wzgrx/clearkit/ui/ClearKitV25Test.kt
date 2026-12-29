package io.github.wzgrx.clearkit.ui

import androidx.activity.BackEventCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.ClearConfirmController
import io.github.wzgrx.clearkit.ui.components.ClearPinyinMatcher
import io.github.wzgrx.clearkit.ui.components.ConfigDiffEntry
import io.github.wzgrx.clearkit.ui.components.MetricSegment
import io.github.wzgrx.clearkit.ui.components.PickerOption
import io.github.wzgrx.clearkit.ui.components.SliderDragTracker
import io.github.wzgrx.clearkit.ui.components.buildHighlightedText
import io.github.wzgrx.clearkit.ui.components.filterPickerOptions
import io.github.wzgrx.clearkit.ui.components.formatMetricBarDescription
import io.github.wzgrx.clearkit.ui.components.parseBatchRules
import io.github.wzgrx.clearkit.ui.components.resolveRestartDisplayCount
import io.github.wzgrx.clearkit.ui.components.shouldScrollSegmented
import io.github.wzgrx.clearkit.ui.components.sliderFractionForPosition
import io.github.wzgrx.clearkit.ui.components.snapSliderValue
import io.github.wzgrx.clearkit.ui.components.summarizeConfigDiff
import io.github.wzgrx.clearkit.ui.components.validateBatchRules
import io.github.wzgrx.clearkit.ui.components.validateNumberInput
import io.github.wzgrx.clearkit.ui.components.validateRulePattern
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearMotionScheme
import io.github.wzgrx.clearkit.ui.motion.RubberBandOverscroll
import io.github.wzgrx.clearkit.ui.motion.ZoomPolicy
import io.github.wzgrx.clearkit.ui.motion.resolveSystemUiEffects
import io.github.wzgrx.clearkit.ui.preview.LivePreviewController
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareMode
import io.github.wzgrx.clearkit.ui.shell.AdaptiveListDetailRules
import io.github.wzgrx.clearkit.ui.shell.CardOrigin
import io.github.wzgrx.clearkit.ui.shell.ClearFoldPosture
import io.github.wzgrx.clearkit.ui.shell.ClearShellController
import io.github.wzgrx.clearkit.ui.shell.Navigator
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.shell.TabBarSize
import io.github.wzgrx.clearkit.ui.shell.computeCollapseFraction
import io.github.wzgrx.clearkit.ui.shell.computePredictiveBackProgress
import io.github.wzgrx.clearkit.ui.shell.computePresentedSnapshot
import io.github.wzgrx.clearkit.ui.shell.computeScrollCollapseFraction
import io.github.wzgrx.clearkit.ui.shell.resolveTwoPaneSplitPx
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearPreviewPalette
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * ClearKit v2.5.0 新增特性、极端对比度、RTL、动效、导航、拼音检索与高频业务组件纯逻辑单测。
 */
class ClearKitV25Test {

    @Test
    fun extremeSeedColorsGuaranteeNonTextAndHeroSecondaryContrastAndNewTokens() {
        val extremeSeeds = listOf(
            Color(0xFFFFFFFF), // 纯白
            Color(0xFFFFFF00), // 纯黄
            Color(0xFF000000), // 纯黑
            Color(0xFFE0F2FE), // 极浅天蓝
            Color(0xFFFFF59D), // 极浅柠檬黄
            Color(0xFFE0F7FA), // 极浅青
            Color(0xFF1A1A2E), // 极暗午夜蓝
        )
        for (seed in extremeSeeds) {
            val accent = ClearAccent.from(seed)
            for (dark in listOf(false, true)) {
                val c = clearColors(accent, dark = dark)
                assertTrue(
                    "种子 $seed (dark=$dark) accent/surface 非文字对比度应 ≥ 3.0，实测 ${contrastRatio(c.accent, c.surface)}",
                    contrastRatio(c.accent, c.surface) >= 3.0,
                )
                assertTrue(
                    "种子 $seed (dark=$dark) onHero/hero 对比度应 ≥ 4.5，实测 ${contrastRatio(c.onHero, c.hero)}",
                    contrastRatio(c.onHero, c.hero) >= 4.5,
                )
                assertTrue(
                    "种子 $seed (dark=$dark) onHeroSecondary/hero 对比度应 ≥ 4.5，实测 ${contrastRatio(c.onHeroSecondary, c.hero)}",
                    contrastRatio(c.onHeroSecondary, c.hero) >= 4.5,
                )
                assertTrue(
                    "种子 $seed (dark=$dark) accentInk/surface 应 ≥ 4.5",
                    contrastRatio(c.accentInk, c.surface) >= 4.5,
                )
                assertTrue(
                    "种子 $seed (dark=$dark) onInverseAccent/inverseAccent 应 ≥ 4.5，实测 ${contrastRatio(c.onInverseAccent, c.inverseAccent)}",
                    contrastRatio(c.onInverseAccent, c.inverseAccent) >= 4.5,
                )
                assertTrue(
                    "种子 $seed (dark=$dark) text/highlight 应 ≥ 4.5，实测 ${contrastRatio(c.text, c.highlight)}",
                    contrastRatio(c.text, c.highlight) >= 4.5,
                )
                assertTrue(
                    "种子 $seed (dark=$dark) heroLiveDotColor/hero 应 ≥ 3.0，实测 ${contrastRatio(c.heroLiveDotColor, c.hero)}",
                    contrastRatio(c.heroLiveDotColor, c.hero) >= 3.0,
                )
                assertEquals(if (dark) ClearPreviewPalette.Dark else ClearPreviewPalette.Light, c.preview)
            }
        }
    }

    @Test
    fun directionalClearIconsEnableAutoMirrorWhileSymmetricStayFalse() {
        val mirrored = listOf(
            ClearIcons.Back,
            ClearIcons.Chevron,
            ClearIcons.Undo,
            ClearIcons.Skip,
            ClearIcons.External,
            ClearIcons.ListLines,
        )
        mirrored.forEach { icon ->
            assertTrue("方向性图标 ${icon.name} 必须开启 autoMirror", icon.autoMirror)
        }
        val symmetric = listOf(
            ClearIcons.Home,
            ClearIcons.Search,
            ClearIcons.Plus,
            ClearIcons.Close,
            ClearIcons.Check,
            ClearIcons.Tune,
        )
        symmetric.forEach { icon ->
            assertFalse("对称图标 ${icon.name} 不应开启 autoMirror", icon.autoMirror)
        }
    }

    @Test
    fun motionSchemeSystemUiEffectsAndZoomPolicyMatchContracts() {
        val std = ClearMotionScheme.Standard
        val exp = ClearMotionScheme.Expressive
        // Effects 轨临界阻尼不过冲，Spatial 轨带弹性，Expressive 比 Standard 更有弹性
        assertEquals(1.0f, std.fastEffects.dampingRatio, 0.001f)
        assertEquals(1.0f, std.defaultEffects.dampingRatio, 0.001f)
        assertEquals(1.0f, std.slowEffects.dampingRatio, 0.001f)
        assertTrue(exp.fastSpatial.dampingRatio < std.fastSpatial.dampingRatio)
        assertTrue(exp.defaultSpatial.dampingRatio < std.defaultSpatial.dampingRatio)

        val normal = resolveSystemUiEffects(
            animatorsEnabled = true,
            animatorDurationScale = 1f,
            systemHapticsEnabled = true,
            viewHapticsEnabled = true,
            powerSaveMode = false,
        )
        assertFalse(normal.reduceMotion)
        assertTrue(normal.haptics)
        assertFalse(normal.lowPower)

        val reduced = resolveSystemUiEffects(
            animatorsEnabled = true,
            animatorDurationScale = 0f,
            systemHapticsEnabled = false,
            viewHapticsEnabled = true,
            powerSaveMode = true,
        )
        assertTrue(reduced.reduceMotion)
        assertFalse(reduced.haptics)
        assertTrue(reduced.lowPower)

        // 缩放策略：未缩放单指放行给 HorizontalPager，双指或已缩放单指接管
        assertFalse(ZoomPolicy.handles(fingers = 0, zoomed = false))
        assertFalse(ZoomPolicy.handles(fingers = 1, zoomed = false))
        assertTrue(ZoomPolicy.handles(fingers = 2, zoomed = false))
        assertTrue(ZoomPolicy.handles(fingers = 1, zoomed = true))
        assertTrue(ZoomPolicy.handles(fingers = 2, zoomed = true))
    }

    @Test
    fun rubberBandOverscrollGenerationCounterPreventsStaleFlingFromClobberingNewDrag() = runBlocking {
        val effect = RubberBandOverscroll()
        val releaseFling = CompletableDeferred<Unit>()
        val flingStarted = CompletableDeferred<Unit>()

        // 先发起一个挂起中的旧 fling
        val staleFling = async {
            effect.applyToFling(Velocity(0f, 1200f)) { v ->
                flingStarted.complete(Unit)
                releaseFling.await()
                v
            }
        }
        flingStarted.await()

        // 在旧 fling 结束前，用户开始新的越界拖拽，推进 gesture 世代号
        effect.applyToScroll(Offset(0f, 90f), NestedScrollSource.UserInput) { Offset.Zero }
        assertTrue("新拖拽应进入越界态", effect.isInProgress)

        // 旧 fling 结束时绝不能把新拖拽的越界位移归零
        releaseFling.complete(Unit)
        staleFling.await()
        assertTrue("旧 fling 收尾不得抹掉新一代拖拽状态", effect.isInProgress)
    }

    @Test
    fun navigatorPopUpToPopWithResultAndCardOriginCornerRadiusWork() {
        val stack = mutableListOf<String>()
        val dropped = mutableListOf<String>()
        val nav = Navigator(stack, onExit = null, onDrop = { dropped += it })

        val origin = CardOrigin(cornerRadiusDp = 14f).apply {
            rect = Rect(0f, 0f, 100f, 100f)
        }
        nav.open("a", origin)
        assertEquals(14f, nav.originCornerRadiusDpOf("page:1:a"), 0.001f)
        nav.open("b")
        nav.open("c")
        assertEquals(listOf("a", "b", "c"), stack)

        // popWithResult 传递一次性结果并退栈
        nav.popWithResult("picked_item", "model_qwen4")
        assertEquals(listOf("a", "b"), stack)
        assertTrue(nav.hasResult("picked_item"))
        assertEquals("model_qwen4", nav.consumeResult<String>("picked_item"))
        assertFalse("consumeResult 消费后应自动移除", nav.hasResult("picked_item"))
        assertNull(nav.consumeResult<String>("picked_item"))

        // popUpTo(inclusive = false) 仅弹到目标之上
        nav.open("c")
        nav.open("d")
        assertTrue(nav.popUpTo("b", inclusive = false))
        assertEquals(listOf("a", "b"), stack)

        // popUpTo(inclusive = true) 连同目标一起弹出
        assertTrue(nav.popUpTo("b", inclusive = true))
        assertEquals(listOf("a"), stack)

        // 不存在的路由返回 false 且不改栈
        assertFalse(nav.popUpTo("missing", inclusive = false))
        assertEquals(listOf("a"), stack)
    }

    @Test
    fun pageStackPureSnapshotAndPredictiveBackSignedEdgeMathWork() {
        // 1. 纯函数快照（压栈 -> 替换 -> 弹栈）不修改旧快照
        val s0 = computePresentedSnapshot(null, emptyList(), { null })
        assertTrue(s0.entries.isEmpty())

        val s1 = computePresentedSnapshot(s0, listOf("detail/1"), { Rect(0f, 0f, 50f, 50f) }, { 16f })
        assertEquals(1, s1.entries.size)
        assertEquals(16f, s1.entries[0].cornerRadiusDp, 0.001f)
        assertTrue("旧快照不可变", s0.entries.isEmpty())

        val s2 = computePresentedSnapshot(s1, listOf("detail/2"), { null })
        assertEquals(1, s2.entries.size)
        assertEquals("detail/2", s2.entries[0].route)
        assertEquals(1, s2.leaving.size)
        assertEquals("detail/1", s2.leaving[0].route)
        assertEquals(0f, s2.snapFrom ?: -1f, 0.001f)

        val s3 = computePresentedSnapshot(s2, emptyList(), { null })
        assertTrue(s3.entries.isEmpty())
        assertTrue(s3.leaving.any { it.route == "detail/2" })

        // 2. 预测式返回：左缘向右滑为正，左缘向左推回钳制 0；右缘向左滑为正，右缘向右推回钳制 0
        assertEquals(0.25f, computePredictiveBackProgress(100f, 0f, 400, BackEventCompat.EDGE_LEFT, 0.5f), 0.001f)
        assertEquals(0f, computePredictiveBackProgress(-30f, 0f, 400, BackEventCompat.EDGE_LEFT, 0.5f), 0.001f)
        assertEquals(0.25f, computePredictiveBackProgress(300f, 400f, 400, BackEventCompat.EDGE_RIGHT, 0.5f), 0.001f)
        assertEquals(0f, computePredictiveBackProgress(450f, 400f, 400, BackEventCompat.EDGE_RIGHT, 0.5f), 0.001f)
        assertEquals(0.4f, computePredictiveBackProgress(0f, 0f, 0, BackEventCompat.EDGE_LEFT, 0.4f), 0.001f)
    }

    @Test
    fun shellControllerQueuesPreAttachActionsAndDynamicTabSpaceAndCollapseWork() {
        val controller = ClearShellController()
        assertFalse(controller.isAttached)
        // 未 attach 前先下发深链指令，attach 后自动按序回放
        controller.navigateTo("settings")
        controller.open("about")

        val tabs = listOf(
            ShellTab("home", "首页", ClearIcons.Home),
            ShellTab("settings", "设置", ClearIcons.Tune),
        )
        val stack = mutableListOf<String>()
        val nav = Navigator(stack, onExit = null)
        var selectedTab = 0
        controller.attach(
            navigator = nav,
            tabs = tabs,
            tabOf = { key -> tabs.indexOfFirst { it.key == key }.takeIf { it >= 0 } },
            selectTab = { selectedTab = it },
        )
        assertTrue(controller.isAttached)
        assertEquals(1, selectedTab)
        assertEquals(listOf("about"), stack)

        // 再次导航至页签应清空二级栈并切页
        controller.navigateTo("home", clearStackOnTab = true)
        assertEquals(0, selectedTab)
        assertTrue(stack.isEmpty())

        // TabBarSize 大字体动态空间联动与上限钳制
        val normalSpace = TabBarSize.spaceFor(1.0f)
        val largeSpace = TabBarSize.spaceFor(1.2f)
        val hugeSpace = TabBarSize.spaceFor(2.0f)
        assertTrue(largeSpace > normalSpace)
        assertEquals(TabBarSize.spaceFor(1.25f), hugeSpace)
        assertEquals(TabBarSize.space, normalSpace)

        // 折叠顶栏进度纯函数
        assertEquals(0f, computeCollapseFraction(0, 0, 120f), 0.001f)
        assertEquals(0.5f, computeCollapseFraction(0, 60, 120f), 0.001f)
        assertEquals(1f, computeCollapseFraction(1, 0, 120f), 0.001f)
        assertEquals(0.5f, computeScrollCollapseFraction(60, 120f), 0.001f)
        assertEquals(1f, computeScrollCollapseFraction(200, 120f), 0.001f)
    }

    @Test
    fun adaptiveListDetailAndHingeAvoidanceSplitMatchBreakpoints() {
        assertFalse(AdaptiveListDetailRules.isWide(599))
        assertTrue(AdaptiveListDetailRules.isWide(600))
        assertEquals(0.45f, AdaptiveListDetailRules.listFraction(720), 0.001f)
        assertEquals(0.38f, AdaptiveListDetailRules.listFraction(900), 0.001f)

        // 普通宽屏按权重分配
        val normal = resolveTwoPaneSplitPx(
            containerWidthPx = 1000f,
            primaryWeight = 0.4f,
            defaultGapPx = 16f,
            posture = ClearFoldPosture(),
        )
        assertFalse(normal.usedHingeAvoidance)
        assertEquals(16f, normal.gapPx, 0.01f)
        assertEquals(1000f - 16f, normal.primaryWidthPx + normal.secondaryWidthPx, 0.01f)

        // 折叠屏分隔态垂直铰链自动沿折痕避让
        val fold = resolveTwoPaneSplitPx(
            containerWidthPx = 1000f,
            primaryWeight = 0.4f,
            defaultGapPx = 16f,
            posture = ClearFoldPosture(
                hingeBoundsPx = Rect(480f, 0f, 520f, 1200f),
                isSeparating = true,
                isTabletop = false,
            ),
        )
        assertTrue(fold.usedHingeAvoidance)
        assertEquals(480f, fold.primaryWidthPx, 0.01f)
        assertEquals(40f, fold.gapPx, 0.01f)
        assertEquals(480f, fold.secondaryWidthPx, 0.01f)
    }

    @Test
    fun sliderRtlMirrorAndNonDivisibleStepSizeReachUpperBoundCleanly() {
        // RTL 镜像：右侧 x=211px 对应 fraction 0.0，左侧 x=11px 对应 fraction 1.0
        assertEquals(1f, sliderFractionForPosition(11f, 222f, 11f, isRtl = true), 0.001f)
        assertEquals(0.5f, sliderFractionForPosition(111f, 222f, 11f, isRtl = true), 0.001f)
        assertEquals(0f, sliderFractionForPosition(211f, 222f, 11f, isRtl = true), 0.001f)

        val rtlTracker = SliderDragTracker(0f)
        rtlTracker.reset(0f)
        val stepRes = rtlTracker.step(
            xPx = 11f + 200f * 0.2f,
            widthPx = 222f,
            thumbRadiusPx = 11f,
            valueRange = 0f..100f,
            steps = 0,
            isRtl = true,
        )
        assertTrue(stepRes.shouldEmit)
        assertEquals(80f, stepRes.value, 0.01f)

        // 非整除步进回归：0..10 stepSize=3 -> 离散点 0, 3, 6, 9, 10（末尾 10 必须可达）
        assertEquals(0f, snapSliderValue(1.0f, 0f..10f, stepSize = 3f), 0.001f)
        assertEquals(3f, snapSliderValue(2.0f, 0f..10f, stepSize = 3f), 0.001f)
        assertEquals(9f, snapSliderValue(9.3f, 0f..10f, stepSize = 3f), 0.001f)
        assertEquals(10f, snapSliderValue(9.7f, 0f..10f, stepSize = 3f), 0.001f)
        assertEquals(10f, snapSliderValue(10f, 0f..10f, stepSize = 3f), 0.001f)
    }

    @Test
    fun segmentedScrollThresholdAndMetricBarDescriptionWork() {
        assertFalse(shouldScrollSegmented(itemCount = 3, fontScale = 1.0f))
        assertFalse(shouldScrollSegmented(itemCount = 4, fontScale = 1.25f))
        assertTrue(shouldScrollSegmented(itemCount = 5, fontScale = 1.2f))
        assertTrue(shouldScrollSegmented(itemCount = 3, fontScale = 1.3f))

        val desc = formatMetricBarDescription(
            listOf(
                MetricSegment(3f, Color.Green, "已拦截"),
                MetricSegment(1f, Color.Blue, "已放行"),
                MetricSegment(0f, Color.Red, "忽略"),
            ),
        )
        assertTrue(desc.contains("已拦截 75%"))
        assertTrue(desc.contains("已放行 25%"))
        assertFalse(desc.contains("忽略"))
    }

    @Test
    fun pinyinMatcherSupportsFullPinyinInitialsMultiKeywordTieredScoreAndConcurrency() {
        val fakePinyinOf: (String) -> Pair<String, String> = { text ->
            ClearPinyinMatcher.ofWithSpanTransliterator(text) { span ->
                when (span) {
                    "开屏广告" -> "kai ping guang gao"
                    "弹幕净化" -> "dan mu jing hua"
                    else -> ""
                }
            }
        }

        val (full, initials) = fakePinyinOf("开屏广告")
        assertEquals("kaipingguanggao", full)
        assertEquals("kpgg", initials)

        assertTrue(ClearPinyinMatcher.matchesWith("开屏广告", "kpgg", fakePinyinOf))
        assertTrue(ClearPinyinMatcher.matchesWith("开屏广告", "kaiping gao", fakePinyinOf))
        assertFalse(ClearPinyinMatcher.matchesWith("开屏广告", "kpgg dm", fakePinyinOf))

        // 分层相关性：精确标题 > 标题前缀 > 标题拼音 > 摘要
        val exact = ClearPinyinMatcher.scoreMatchWith("开屏", "开屏", pinyinOf = fakePinyinOf)
        val prefix = ClearPinyinMatcher.scoreMatchWith("开屏", "开屏广告", pinyinOf = fakePinyinOf)
        val pinyin = ClearPinyinMatcher.scoreMatchWith("kpgg", "开屏广告", pinyinOf = fakePinyinOf)
        val subtitleOnly = ClearPinyinMatcher.scoreMatchWith("dm", "开屏广告", subtitle = "弹幕净化", pinyinOf = fakePinyinOf)
        assertTrue("精确 > 前缀 > 拼音 > 摘要: $exact > $prefix > $pinyin > $subtitleOnly", exact > prefix && prefix > pinyin && pinyin > subtitleOnly && subtitleOnly > 0)

        // picker 排序：标题精确/前缀命中排在仅关键词命中之前
        val opts = listOf(
            PickerOption("1", "其他选项", keywords = "alpha"),
            PickerOption("2", "Alpha Pro"),
            PickerOption("3", "Alpha"),
        )
        val filtered = filterPickerOptions(opts, "alpha")
        assertEquals(listOf("3", "2", "1"), filtered.map { it.value })

        // 多线程并发调用 ClearPinyinMatcher 不抛异常
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..20).map { i ->
                Callable {
                    ClearPinyinMatcher.matches("ClearKit 测试项 $i", "clearkit $i")
                }
            }
            val results = pool.invokeAll(tasks).map { it.get() }
            assertTrue(results.all { it })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun pinyinPreservesHanContextAndSkipsUntranslatedCodePoints() {
        val result = ClearPinyinMatcher.ofWithSpanTransliterator("重庆A2银行-𠮷野") { span ->
            when (span) {
                "重庆" -> "Chong  Qing"
                "银行" -> "yin-hang"
                "𠮷野" -> "𠮷野 Ye"
                else -> error("意外的汉字段 $span")
            }
        }
        assertEquals("chongqinga2yinhangye" to "cqayhy", result)
    }

    @Test
    fun pinyinSkipsIcuForAsciiAndLimitsCacheKeyLength() {
        ClearPinyinMatcher.clearCache()
        val key = "A-".repeat(256)
        assertFalse(ClearPinyinMatcher.hasHanCodePoint(key))
        assertTrue(ClearPinyinMatcher.hasHanCodePoint("A𠮷"))
        val letters = "a".repeat(256)
        assertEquals(letters to letters, ClearPinyinMatcher.of(key))
        assertEquals(1, ClearPinyinMatcher.cacheSize())
        assertEquals(letters + "9" to letters + "9", ClearPinyinMatcher.of(key + "9"))
        assertEquals(1, ClearPinyinMatcher.cacheSize())
    }

    @Test
    fun confirmControllerRestartBarValidatorsDiffSummaryAndLivePreviewV2Work() {
        // 1. ClearConfirmController 确认静默关闭 vs 取消回调
        val confirm = ClearConfirmController()
        var dismissed = 0
        confirm.confirmDanger(title = "清空规则", message = "确定？") {}
        assertNotNull(confirm.pending)
        confirm.dismiss()
        assertNull(confirm.pending)

        confirm.request(
            io.github.wzgrx.clearkit.ui.components.ClearConfirmRequest(
                title = "重置",
                message = "确认",
                onDismiss = { dismissed++ },
                onConfirm = {},
            ),
        )
        confirm.consume()
        assertNull(confirm.pending)
        assertEquals("确认消费不应误触发 onDismiss", 0, dismissed)

        // 2. ClearRestartBar 退场数量冻结
        assertEquals(3, resolveRestartDisplayCount(currentCount = 3, lastPositiveCount = 1))
        assertEquals(3, resolveRestartDisplayCount(currentCount = 0, lastPositiveCount = 3))

        // 3. 数值校验
        assertNull(validateNumberInput("120", min = 10.0, max = 500.0, integerOnly = true, unit = "ms"))
        assertNotNull(validateNumberInput("", min = 0.0, max = 10.0))
        assertNotNull(validateNumberInput("3.5", integerOnly = true))
        assertTrue(validateNumberInput("5", min = 10.0, unit = "ms").orEmpty().contains("10 ms"))
        assertTrue(validateNumberInput("999", max = 500.0, unit = "ms").orEmpty().contains("500 ms"))

        // 4. 规则校验与批量多行解析
        assertNull(validateRulePattern("^ad_\\d+$", regexMode = true))
        assertNotNull(validateRulePattern("[unclosed", regexMode = true))
        assertEquals(
            listOf("alpha", "beta", "gamma"),
            parseBatchRules("  beta \r\n\n gamma \n alpha ", existing = listOf("alpha"), mergeWithExisting = true),
        )
        assertNull(validateBatchRules("foo.*\nbar\\d+", regexMode = true))
        assertTrue(validateBatchRules("ok\n(bad", regexMode = true).orEmpty().contains("第 2 行"))

        // 5. 配置导入差异汇总
        val summary = summarizeConfigDiff(
            changes = listOf(ConfigDiffEntry("k1", "跳过开屏", "关", "开")),
            unknownKeys = listOf("legacy_flag"),
            rejectedKeys = emptyList(),
            skippedKeys = listOf("same_flag"),
        )
        assertEquals(1, summary.modifiedCount)
        assertEquals(1, summary.unknownCount)
        assertEquals(0, summary.rejectedCount)
        assertEquals(1, summary.skippedCount)
        assertTrue(summary.hasIssues)

        // 6. 日志关键词高亮 Span（"Hook OK: skip_ad ok" 中 "Hook"/"OK"/"ok" 共命中 3 处）
        val highlighted = buildHighlightedText("Hook OK: skip_ad ok", "ok", Color.Yellow, Color.Black)
        assertEquals(3, highlighted.spanStyles.size)

        // 7. LivePreviewController v2 三态切换与两态兼容
        val preview = LivePreviewController(PreviewCompareMode.SAVED)
        assertEquals(PreviewCompareMode.SAVED, preview.compareMode)
        assertFalse(preview.showBeforePurify)
        preview.toggleComparison()
        assertEquals(PreviewCompareMode.ORIGINAL, preview.compareMode)
        assertTrue(preview.showBeforePurify)
        preview.toggleComparison()
        assertEquals("从 ORIGINAL 切回时应恢复之前选中的 SAVED", PreviewCompareMode.SAVED, preview.compareMode)
        preview.setCompareMode(PreviewCompareMode.DRAFT)
        assertEquals(PreviewCompareMode.DRAFT, preview.compareMode)
        assertFalse(preview.showBeforePurify)
    }
}
