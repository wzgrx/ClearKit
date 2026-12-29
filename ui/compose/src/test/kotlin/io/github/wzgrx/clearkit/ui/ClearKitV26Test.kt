package io.github.wzgrx.clearkit.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.VerbatimTtsAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.ClearConfirmController
import io.github.wzgrx.clearkit.ui.components.ClearConfirmRequest
import io.github.wzgrx.clearkit.ui.components.ClearToastState
import io.github.wzgrx.clearkit.ui.components.SliderDragTracker
import io.github.wzgrx.clearkit.ui.components.buildHighlightedText
import io.github.wzgrx.clearkit.ui.components.extractStackHeadline
import io.github.wzgrx.clearkit.ui.components.hasBatchDraftConflict
import io.github.wzgrx.clearkit.ui.components.heroHighlightStatColor
import io.github.wzgrx.clearkit.ui.components.normalizeMetricWeights
import io.github.wzgrx.clearkit.ui.components.normalizeProgressFraction
import io.github.wzgrx.clearkit.ui.components.partitionMasonryColumns
import io.github.wzgrx.clearkit.ui.components.removeRuleAt
import io.github.wzgrx.clearkit.ui.components.resolveBatchDraftOnEnter
import io.github.wzgrx.clearkit.ui.components.restoreDeletedRule
import io.github.wzgrx.clearkit.ui.components.sliderStepDelta
import io.github.wzgrx.clearkit.ui.components.snapSliderValue
import io.github.wzgrx.clearkit.ui.components.stepSliderValue
import io.github.wzgrx.clearkit.ui.components.syncBatchDraftOnExternalChange
import io.github.wzgrx.clearkit.ui.components.transformAnnotatedString
import io.github.wzgrx.clearkit.ui.components.validateBatchRuleDraft
import io.github.wzgrx.clearkit.ui.components.validateNumberInput
import io.github.wzgrx.clearkit.ui.components.validateSingleRuleDraft
import io.github.wzgrx.clearkit.ui.motion.isSystemHighContrast
import io.github.wzgrx.clearkit.ui.shell.Navigator
import io.github.wzgrx.clearkit.ui.shell.UnsavedEntry
import io.github.wzgrx.clearkit.ui.shell.computePresentedSnapshot
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearShapes
import io.github.wzgrx.clearkit.ui.theme.Radius
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * ClearKit v2.6.0 全量 P0 / P1 回归单元测试（`:clearkit-ui`）：
 * 逐项验证 Navigator、Slider、RuleListEditor、Toast、ProgressBar、Text(AnnotatedString)、
 * ValueEditors、ConfirmHost、Surfaces、Diagnostics 与 Shapes 的全部边界与并发修复。
 */
class ClearKitV26Test {

    @Test
    fun navigator_p0_consumeResultTypedPreservesValueOnTypeMismatchAndSupportsPrimitives() {
        val nav = Navigator(mutableListOf("home"), onExit = null)
        nav.setResult("selected", 123)

        // 类型不匹配：返回 null、不抛 ClassCastException、且不误删原值
        val wrongTyped: String? = nav.consumeResultTyped("selected")
        assertNull(wrongTyped)
        assertTrue("类型不匹配时必须保留原结果槽位", nav.hasResult("selected"))

        val wrongByClass: String? = nav.consumeResult("selected", String::class.java)
        assertNull(wrongByClass)
        assertTrue(nav.hasResult("selected"))

        // 正确类型（含基本类型 Class 与实化泛型）：正常消费并移除
        val rightPrimitive: Int? = nav.consumeResult("selected", Int::class.java)
        assertEquals(123, rightPrimitive)
        assertFalse(nav.hasResult("selected"))

        nav.setResult("count", 456)
        assertEquals(456, nav.consumeResultTyped<Int>("count"))
        assertFalse(nav.hasResult("count"))

        // null 值可安全消费
        nav.setResult("empty", null)
        assertTrue(nav.hasResult("empty"))
        assertNull(nav.consumeResultTyped<String>("empty"))
        assertFalse(nav.hasResult("empty"))
    }

    @Test
    fun navigator_popWithResultCommitsBeforeReentrantDrop() {
        lateinit var nav: Navigator
        nav = Navigator(mutableStateListOf("home", "pick"), onExit = null) {
            assertEquals("home", nav.top)
            assertNull(nav.consumeResultTyped<String>("pick"))
            assertEquals(42, nav.consumeResultTyped<Int>("pick"))
            nav.setResult("pick", 43)
        }
        nav.popWithResult("pick", 42)
        assertEquals(43, nav.consumeResultTyped<Int>("pick"))
    }

    @Test
    fun unsavedGuard_tracksEntryAndRevisionAcrossSameFramePushAndPop() {
        val nav = Navigator(mutableListOf("edit"), onExit = null)
        val edit = UnsavedEntry(nav)
        val id = nav.topEntryId
        val revision = nav.revision
        nav.guard = { false }
        nav.open("child")
        assertFalse(edit.isTop())
        assertEquals(id, nav.entryIdAt(0))
        val child = nav.entryIdAt(1)
        assertNotNull(child)
        nav.force()
        assertNull(nav.guard)
        assertEquals(revision + 2, nav.revision)
        assertTrue(edit.isTop())
        assertNull(nav.entryIdAt(1))
        assertNull(nav.entryIdAt(-1))
        nav.open("child")
        assertFalse(nav.forceIfTopEntry(child, 2, "child"))
        assertTrue(nav.forceIfTopEntry(nav.topEntryId, 2, "child"))
        nav.replace("edit")
        assertFalse(edit.isTop())
        assertFalse(edit.leave())
        assertEquals(1, nav.depth)
    }

    @Test
    fun navigator_p0_reentrantOnDropNeverThrowsIndexOutOfBounds() {
        lateinit var nav: Navigator
        var first = true
        val dropped = ArrayList<String>()
        nav = Navigator(mutableListOf("A"), onExit = null) { key ->
            dropped += key
            if (first) {
                first = false
                nav.force()
            }
        }
        // 单页栈重入 force() 绝不越界
        nav.force()
        assertEquals(0, nav.depth)
        assertEquals(listOf("page:1:A"), dropped)

        // clear / popUpTo / replace 均先改栈再派发 onDrop
        val droppedBatch = ArrayList<String>()
        lateinit var nav2: Navigator
        nav2 = Navigator(mutableListOf("A", "B", "C"), onExit = null) { key ->
            droppedBatch += key
            if (key == "page:3:C") {
                nav2.force()
            }
        }
        nav2.popUpTo("A", inclusive = false)
        assertEquals(0, nav2.depth)
        assertTrue(droppedBatch.contains("page:3:C"))
        assertTrue(droppedBatch.contains("page:2:B"))
    }

    @Test
    fun navigator_p1_noOpPopUpToKeepsGuardAndEntryIdDistinguishesReplacement() {
        val nav = Navigator(mutableListOf("A"), onExit = null)
        var guardCalls = 0
        nav.guard = {
            guardCalls++
            false
        }
        val initialEntryId = nav.topEntryId
        assertNotNull(initialEntryId)

        // 空操作 popUpTo("A", inclusive = false) 不应清除守卫
        assertTrue(nav.popUpTo("A", inclusive = false))
        assertNotNull(nav.guard)
        nav.back()
        assertEquals(1, guardCalls)
        assertEquals(1, nav.depth)

        // 同路由、同深度 replace("A") 会生成全新条目 ID，防止旧异步保存误退新页
        nav.replace("A")
        assertNotEquals(initialEntryId, nav.topEntryId)
        assertFalse(nav.isStillTopEntry(initialEntryId, 1, "A"))
        assertTrue(nav.isStillTopEntry(nav.topEntryId, 1, "A"))
    }

    @Test
    fun slider_p0_reversedRangeNaNInfinityHugeSpanAndMaxStepsNeverCrash() {
        // 反向区间
        assertEquals(10f, snapSliderValue(5f, 10f..0f, steps = 3), 0f)
        assertEquals(0f, sliderStepDelta(10f..0f, steps = 3), 0f)
        assertEquals(10f, stepSliderValue(5f, -1, 10f..0f, steps = 3), 0f)

        // NaN 与无穷区间
        assertEquals(0f, snapSliderValue(Float.NaN, 0f..1f, steps = 3), 0f)
        assertEquals(0f, snapSliderValue(0.5f, 0f..Float.POSITIVE_INFINITY, steps = 3), 0f)
        assertEquals(0f, snapSliderValue(0.5f, Float.NaN..1f, steps = 3), 0f)
        assertEquals(0f, sliderStepDelta(Float.NEGATIVE_INFINITY..Float.POSITIVE_INFINITY), 0f)

        // -MAX_VALUE..MAX_VALUE 浮点跨度溢出防护
        val extremeRange = -Float.MAX_VALUE..Float.MAX_VALUE
        val mid = snapSliderValue(0f, extremeRange, steps = 3)
        assertTrue(mid.isFinite())
        assertEquals(0f, mid, 1e30f)

        // steps = Int.MAX_VALUE 不发生 steps + 1 整数溢出
        val maxStepSnap = snapSliderValue(0.5f, 0f..1f, steps = Int.MAX_VALUE)
        assertTrue(maxStepSnap.isFinite())
        assertEquals(0.5f, maxStepSnap, 1e-4f)
        assertTrue(sliderStepDelta(0f..1f, steps = Int.MAX_VALUE) > 0f)

        // SliderDragTracker 在反向区间、极小区间与 Int.MAX_VALUE 步数下均不崩溃
        val tracker = SliderDragTracker(0f)
        assertFalse(tracker.step(50f, 200f, 10f, 10f..0f, steps = 2).shouldEmit)
        val resMax = tracker.step(100f, 200f, 10f, 0f..1f, steps = Int.MAX_VALUE)
        assertTrue(resMax.value.isFinite())
    }

    @Test
    fun slider_p1_stepNavigationSmallRangeAndTinyStepSizePrecision() {
        // P1-03：0..10 配 stepSize=3，从 10 点击减少必须回到合法刻度 9 而非跳过到 6
        assertEquals(9f, stepSliderValue(10f, -1, 0f..10f, stepSize = 3f), 1e-5f)
        assertEquals(6f, stepSliderValue(9f, -1, 0f..10f, stepSize = 3f), 1e-5f)
        assertEquals(9f, stepSliderValue(6f, +1, 0f..10f, stepSize = 3f), 1e-5f)
        assertEquals(10f, stepSliderValue(9f, +1, 0f..10f, stepSize = 3f), 1e-5f)

        // P1-04：极小范围 0..0.00001f 微调与拖动不再被固定 1e-4/1e-5 容差吃掉
        val smallRange = 0f..0.00001f
        val dec = stepSliderValue(0.00001f, -1, smallRange)
        assertTrue("极小跨度减少一步应严格小于上界，实际=$dec", dec < 0.00001f && dec >= 0f)
        val tracker = SliderDragTracker(0f)
        val dragged = tracker.step(100f, 200f, 10f, smallRange, steps = 0)
        assertTrue(dragged.shouldEmit)
        assertEquals(0.000005f, dragged.value, 1e-7f)

        // P1-05：极小 stepSize 不因 Int.MAX_VALUE 饱和回落到 0.21474836f
        val tinyStep = snapSliderValue(0.5f, 0f..1f, stepSize = 1e-10f)
        assertEquals(0.5f, tinyStep, 1e-5f)
    }

    @Test
    fun ruleListEditor_p0_and_p1_deleteSingleDuplicateUndoDeltaAndUnifiedValidation() {
        // P0-11：按索引精准删除单条，不误删同名规则
        val dupList = listOf("A", "A", "B")
        assertEquals(listOf("A", "B"), removeRuleAt(dupList, 0))
        assertEquals(listOf("A", "B"), removeRuleAt(dupList, 1))
        assertEquals(dupList, removeRuleAt(dupList, 99))

        // P0-10：删除 A 后再添加 C，撤销删除 A 必须保留 C 且将 A 还原到原位
        val afterDeleteA = removeRuleAt(listOf("A", "B"), 0) // [B]
        val afterAddC = afterDeleteA + "C" // [B, C]
        assertEquals(listOf("A", "B", "C"), restoreDeletedRule(afterAddC, "A", originalIndex = 0))

        // 连续删 A、删 B 后撤销 A：仅恢复 A，不错误复活 B
        assertEquals(listOf("A"), restoreDeletedRule(emptyList(), "A", originalIndex = 0))

        // 原本含重复项时允许按索引恢复同名项
        assertEquals(listOf("A", "A", "B"), restoreDeletedRule(listOf("A", "B"), "A", originalIndex = 0, allowDuplicate = true))

        // P1-09 & P1-10：批量校验与单条校验共用 customValidate 与 trim 语义
        val forbidAdmin: (String) -> String? = { if (it == "admin") "禁止保留词" else null }
        assertEquals("禁止保留词", validateBatchRuleDraft("ok\nadmin\nfoo", regexMode = false, customValidate = forbidAdmin))
        assertEquals("禁止保留词", validateSingleRuleDraft("  admin  ", regexMode = false, customValidate = forbidAdmin))
        assertNull(validateSingleRuleDraft("  valid  ", regexMode = false, customValidate = forbidAdmin))
    }

    @Test
    fun toast_p0_and_p1_concurrentSerializationTailDedupAndConsumeOnce() {
        // P1-20：队尾去重返回真实已有 ID 且更新最新回调
        val state = ClearToastState()
        val id0 = state.show("正在处理")
        var invoked = ""
        val first = state.show("完成", actionLabel = "撤销", onAction = { invoked = "first" })
        val second = state.show("完成", actionLabel = "撤销", onAction = { invoked = "second" })
        assertEquals("队尾去重应返回已有条目 ID", first, second)
        assertEquals(1, state.pendingCount)

        state.dismiss(id0)
        assertEquals(first, state.current?.id)
        assertEquals(0, state.pendingCount)

        // P1-22：consumeAction 原子单次消费，重复调用或错误 ID 均返回 null
        assertNull(state.consumeAction(first + 999))
        val action = state.consumeAction(first)
        assertNotNull(action)
        action?.invoke()
        assertEquals("second", invoked)
        assertNull("二次消费必须返回 null", state.consumeAction(first))
        assertNull(state.current)

        // P0-12：多线程高并发 show / dismiss 压力测试，绝不进入 current == null && pendingCount > 0 死锁态
        val concurrent = ClearToastState(maxQueueSize = 16)
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val errors = AtomicInteger(0)
        try {
            repeat(threads) { tid ->
                pool.submit {
                    try {
                        start.await()
                        repeat(300) { iter ->
                            val id = concurrent.show("msg-$tid-$iter")
                            if (iter % 2 == 0) {
                                concurrent.dismiss(id)
                            } else {
                                concurrent.dismiss()
                            }
                            if (concurrent.current == null && concurrent.pendingCount > 0) {
                                errors.incrementAndGet()
                            }
                        }
                    } catch (_: Throwable) {
                        errors.incrementAndGet()
                    } finally {
                        done.countDown()
                    }
                }
            }
            start.countDown()
            assertTrue(done.await(15, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }
        assertEquals("并发期间不得出现 current == null 但队列非空或异常", 0, errors.get())
        while (concurrent.current != null) {
            concurrent.dismiss()
        }
        assertEquals("全部消费后队列必须为空", 0, concurrent.pendingCount)
    }

    @Test
    fun mediaAndSteppers_p1_normalizeProgressGuardsNaNAndInfinity() {
        assertEquals(0f, normalizeProgressFraction(Float.NaN), 0f)
        assertEquals(0f, normalizeProgressFraction(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, normalizeProgressFraction(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0f, normalizeProgressFraction(-0.5f), 0f)
        assertEquals(1f, normalizeProgressFraction(1.8f), 0f)
        assertEquals(0.42f, normalizeProgressFraction(0.42f), 1e-6f)
    }

    @Test
    fun text_p1_transformAnnotatedStringPreservesAllAnnotationsAndLinks() {
        val original = buildAnnotatedString {
            append("打开设置链接")
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), 0, 2)
            addStyle(ParagraphStyle(textAlign = TextAlign.Start), 0, 6)
            addStringAnnotation("tag", "val", 2, 4)
            addTtsAnnotation(VerbatimTtsAnnotation("settings"), 2, 4)
            addLink(LinkAnnotation.Url("https://example.com"), 4, 6)
        }
        val transformed = transformAnnotatedString(original) { it.replace('设', '設').replace('置', '置').replace('链', '鏈').replace('接', '接') }
        assertEquals("打开設置鏈接", transformed.text)
        assertEquals(1, transformed.spanStyles.size)
        assertEquals(1, transformed.paragraphStyles.size)
        assertEquals("val", transformed.getStringAnnotations("tag", 0, transformed.length).single().item)
        assertEquals(1, transformed.getTtsAnnotations(0, transformed.length).size)
        assertEquals(
            "https://example.com",
            (transformed.getLinkAnnotations(0, transformed.length).single().item as LinkAnnotation.Url).url,
        )

        // 长度变化且携带链接时，保留原文防止静默丢失可点击链接
        val lengthChanged = transformAnnotatedString(original) { "$it（扩展）" }
        assertEquals(original, lengthChanged)
    }

    @Test
    fun valueEditors_p1_exactIntegerPrecisionAndInvalidBounds() {
        // P1-12：9007199254740993 超过 2^53，不能被舍入成 9007199254740992 绕过上限
        assertNotNull(validateNumberInput("9007199254740993", max = 9007199254740992.0, integerOnly = true))
        assertNull(validateNumberInput("9007199254740992", max = 9007199254740992.0, integerOnly = true))

        // P1-13：非有限边界、反向区间与小数上下限整数取整
        assertEquals("范围配置无效", validateNumberInput("5", min = Double.NaN))
        assertEquals("范围配置无效", validateNumberInput("5", min = 10.0, max = 1.0))
        assertEquals("不能小于 2", validateNumberInput("1", min = 1.2, max = 3.8, integerOnly = true))
        assertNull(validateNumberInput("2", min = 1.2, max = 3.8, integerOnly = true))
        assertNull(validateNumberInput("3", min = 1.2, max = 3.8, integerOnly = true))
        assertEquals("不能大于 3", validateNumberInput("4", min = 1.2, max = 3.8, integerOnly = true))
    }

    @Test
    fun confirmHost_p1_requestTokenPreventsStaleCallbackFromConsumingNewRequest() {
        val controller = ClearConfirmController()
        var dismissedA = false
        controller.request(
            ClearConfirmRequest(
                title = "A",
                message = "mA",
                onDismiss = { dismissedA = true },
                onConfirm = {},
            ),
        )
        val tokenA = controller.activeToken

        controller.request(
            ClearConfirmRequest(
                title = "B",
                message = "mB",
                onConfirm = {},
            ),
        )
        val tokenB = controller.activeToken
        assertNotEquals(tokenA, tokenB)

        // 旧请求 A 的回调绝不可消费或关闭当前请求 B
        assertFalse(controller.consume(tokenA))
        assertFalse(controller.dismiss(tokenA))
        assertFalse(dismissedA)
        assertEquals("B", controller.pending?.title)

        // 正确令牌 B 仅可消费一次
        assertTrue(controller.consume(tokenB))
        assertNull(controller.pending)
        assertFalse(controller.consume(tokenB))
    }

    @Test
    fun surfaces_p1_normalizeMetricWeightsHandlesLargeFiniteValuesWithoutFloatOverflow() {
        val weights = normalizeMetricWeights(listOf(3e38f, 1e38f))
        assertEquals(2, weights.size)
        assertEquals(0.75f, weights[0], 1e-4f)
        assertEquals(0.25f, weights[1], 1e-4f)
    }

    @Test
    fun diagnostics_p1_unicodeHighlightAlignmentAndLazyHeadlineExtraction() {
        // "İab" 含土耳其大 I 点字符，小写后长度扩展，必须直接定位原始索引 1..2 的 'a'
        val highlighted = buildHighlightedText("İab", "a", Color.Yellow, Color.Black)
        assertEquals(1, highlighted.spanStyles.size)
        assertEquals(1, highlighted.spanStyles[0].start)
        assertEquals(2, highlighted.spanStyles[0].end)

        // "İa" 绝不越界
        val boundary = buildHighlightedText("İa", "a", Color.Yellow, Color.Black)
        assertEquals(1, boundary.spanStyles.size)
        assertEquals(1, boundary.spanStyles[0].start)
        assertEquals(2, boundary.spanStyles[0].end)

        assertEquals(
            "java.lang.IllegalStateException: boom",
            extractStackHeadline("\n\n   java.lang.IllegalStateException: boom  \n\tat Foo.bar(Foo.kt:1)"),
        )
    }

    @Test
    fun shapes_p2_rounded28UsesCachedSingleton() {
        assertSame(ClearShapes.rounded(Radius.sheet), ClearShapes.rounded(28.dp))
    }

    @Test
    fun astra_p1_12_ruleListBatchDraftSyncsAfterSingleMutationAndDetectsExternalConflict() {
        // 1. 进入批量后未改草稿，外部或单条更新后再次进入应自动同步最新规则
        val (draft1, base1) = resolveBatchDraftOnEnter("a\nb", "", null)
        assertEquals("a\nb", draft1)
        assertEquals("a\nb", base1)
        val (draft2, base2) = resolveBatchDraftOnEnter("a\nb\nc", draft1, base1)
        assertEquals("a\nb\nc", draft2)
        assertEquals("a\nb\nc", base2)

        // 2. 单条增/删/撤销会重置 batchBaseText = null，再次进入批量绝不保留过时草稿覆盖单条改动
        val (afterSingleReset, baseAfterReset) = resolveBatchDraftOnEnter("a\nc", "stale-edited", null)
        assertEquals("a\nc", afterSingleReset)
        assertEquals("a\nc", baseAfterReset)

        // 3. 批量草稿已修改但规则文本本身未变（如仅 hitCount 刷新）：保留未提交草稿且无冲突
        assertFalse(hasBatchDraftConflict("a\nb", "a\nb\ndraft", "a\nb"))
        val (keptDraft, keptBase) = syncBatchDraftOnExternalChange("a\nb", "a\nb\ndraft", "a\nb")
        assertEquals("a\nb\ndraft", keptDraft)
        assertEquals("a\nb", keptBase)

        // 4. 批量草稿已修改且外部规则也发生变化：明确检出冲突，阻止静默整表覆盖
        assertTrue(hasBatchDraftConflict("a\nx", "a\nb\ndraft", "a\nb"))

        // 5. 批量草稿未修改且外部规则变化：自动无感同步
        val (autoDraft, autoBase) = syncBatchDraftOnExternalChange("a\nx", "a\nb", "a\nb")
        assertEquals("a\nx", autoDraft)
        assertEquals("a\nx", autoBase)
        assertFalse(hasBatchDraftConflict("a\nx", autoDraft, autoBase))
    }

    @Test
    fun astra_p2_valueEditorsRejectsLongMinValueOverflow() {
        assertEquals("整数超出可精确表示范围", validateNumberInput(Long.MIN_VALUE.toString(), integerOnly = true))
        assertEquals("整数超出可精确表示范围", validateNumberInput(Long.MAX_VALUE.toString(), integerOnly = true))
        assertEquals("整数超出可精确表示范围", validateNumberInput("-9007199254740993", integerOnly = true))
        assertNull(validateNumberInput("-9007199254740992", integerOnly = true))
        assertNull(validateNumberInput("9007199254740992", integerOnly = true))
    }

    @Test
    fun astra_p2_masonryColumnsReactsToSnapshotStateListInPlaceMutations() {
        val stateList = mutableStateListOf("a", "b", "c")
        val bucketsState = derivedStateOf { partitionMasonryColumns(stateList.toList(), 2) }
        assertEquals(listOf(listOf("a", "c"), listOf("b")), bucketsState.value)

        // 原地增删 SnapshotStateList 后必须立刻反映到分桶结果，不复用陈旧缓存
        stateList.add("d")
        Snapshot.sendApplyNotifications()
        assertEquals(listOf(listOf("a", "c"), listOf("b", "d")), bucketsState.value)

        stateList.removeAt(0)
        Snapshot.sendApplyNotifications()
        assertEquals(listOf(listOf("b", "d"), listOf("c")), bucketsState.value)
    }

    @Test
    fun astra_p2_sliderStepNavigationNeverStallsAtFloatPrecisionBoundaries() {
        // Astra 反例：0f..1f, steps=99, current=0.53f 递增必须前移到 0.54f 而非卡在 0.53f
        assertEquals(0.54f, stepSliderValue(0.53f, +1, 0f..1f, steps = 99), 1e-6f)
        assertEquals(0.52f, stepSliderValue(0.53f, -1, 0f..1f, steps = 99), 1e-6f)
        assertEquals(0.54f, stepSliderValue(0.53f, +1, 0f..1f, stepSize = 0.01f), 1e-6f)
        assertEquals(0.52f, stepSliderValue(0.53f, -1, 0f..1f, stepSize = 0.01f), 1e-6f)

        // 全区间 0..100 双向步进均严格单调到达两端，不卡步不跳步
        var cur = 0f
        repeat(100) {
            val next = stepSliderValue(cur, +1, 0f..1f, steps = 99)
            assertTrue("steps=99 递增应严格前进：cur=$cur next=$next", next > cur)
            cur = next
        }
        assertEquals(1f, cur, 1e-6f)
        repeat(100) {
            val prev = stepSliderValue(cur, -1, 0f..1f, steps = 99)
            assertTrue("steps=99 递减应严格后退：cur=$cur prev=$prev", prev < cur)
            cur = prev
        }
        assertEquals(0f, cur, 1e-6f)

        // 极小跨度 + 离散刻度同样严格单调
        var tiny = 0f
        val tinyRange = 0f..1e-5f
        repeat(10) {
            val next = stepSliderValue(tiny, +1, tinyRange, steps = 9)
            assertTrue("极小跨度递增应严格前进：tiny=$tiny next=$next", next > tiny)
            tiny = next
        }
        assertEquals(1e-5f, tiny, 1e-10f)
    }

    @Test
    fun v210_highContrastHeroStatContrastTileSingletonsAndEntryIdIsolation() {
        // 1) rememberSystemHighContrast 阈值判定与非有限值防呆
        assertFalse(isSystemHighContrast(0f))
        assertFalse(isSystemHighContrast(0.49f))
        assertTrue(isSystemHighContrast(0.5f))
        assertTrue(isSystemHighContrast(1.0f))
        assertFalse(isSystemHighContrast(Float.NaN))
        assertFalse(isSystemHighContrast(Float.POSITIVE_INFINITY))

        // 2) HeroCarousel 高亮数值色在全部预设与极端种子下均满足 WCAG AA >= 4.5
        val heroes = listOf(
            clearColors(ClearAccent.Teal, dark = false).hero,
            clearColors(ClearAccent.Teal, dark = true).hero,
            clearColors(ClearAccent.Rose, dark = false).hero,
            clearColors(ClearAccent.Rose, dark = true).hero,
            clearColors(ClearAccent.Copper, dark = false).hero,
            Color.White,
            Color.Black,
            Color(0xFF777777),
        )
        for (hero in heroes) {
            val fg = heroHighlightStatColor(hero)
            assertTrue("hero=$hero fg=$fg 对比度必须 >= 4.5", contrastRatio(fg, hero) >= 4.5)
        }

        // 3) HueTile / IconTile 默认尺寸命中预分配单例，零重组分配
        assertSame(ClearShapes.rounded(32.dp * 0.31f), ClearShapes.rounded(32.dp * 0.31f))
        assertSame(ClearShapes.rounded(36.dp * 0.31f), ClearShapes.rounded(36.dp * 0.31f))
        assertSame(ClearShapes.rounded(40.dp * 0.31f), ClearShapes.rounded(40.dp * 0.31f))

        // 4) PageStack 离场旧页与同路由新压栈页以独立 entryId / storeKeyId 隔离，不互相误清
        val s1 = computePresentedSnapshot(null, listOf("detail"), originOf = { null })
        val s2 = computePresentedSnapshot(s1, emptyList(), originOf = { null })
        val s3 = computePresentedSnapshot(s2, listOf("detail"), originOf = { null })
        assertEquals(1, s3.entries.size)
        assertEquals(1, s3.leaving.size)
        assertNotEquals(s3.entries.single().entryId, s3.leaving.single().entryId)
        assertNotEquals(s3.entries.single().storeKeyId, s3.leaving.single().storeKeyId)
    }
}
