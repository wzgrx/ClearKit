package io.github.wzgrx.clearkit.ui

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import io.github.wzgrx.clearkit.ui.components.ClearPinyinMatcher
import io.github.wzgrx.clearkit.ui.components.EvidenceBarItem
import io.github.wzgrx.clearkit.ui.components.ReorderOp
import io.github.wzgrx.clearkit.ui.components.applyReorderOp
import io.github.wzgrx.clearkit.ui.components.canonicalHexForMatch
import io.github.wzgrx.clearkit.ui.components.computeEvidenceBarRatios
import io.github.wzgrx.clearkit.ui.components.evaluateEditDismiss
import io.github.wzgrx.clearkit.ui.components.normalizeHexColor
import io.github.wzgrx.clearkit.ui.components.normalizeSwatchOutput
import io.github.wzgrx.clearkit.ui.components.parseSwatchColor
import io.github.wzgrx.clearkit.ui.components.toggleOrderSelection
import io.github.wzgrx.clearkit.ui.motion.RubberBandOverscroll
import io.github.wzgrx.clearkit.ui.motion.registerSystemUiListeners
import io.github.wzgrx.clearkit.ui.preview.snapCapsulePreviewToRight
import io.github.wzgrx.clearkit.ui.shell.ClearFoldPosture
import io.github.wzgrx.clearkit.ui.shell.ClearShellController
import io.github.wzgrx.clearkit.ui.shell.DetailStateKeyLruSaver
import io.github.wzgrx.clearkit.ui.shell.Navigator
import io.github.wzgrx.clearkit.ui.shell.PageOwner
import io.github.wzgrx.clearkit.ui.shell.PageStoreKey
import io.github.wzgrx.clearkit.ui.shell.PageStores
import io.github.wzgrx.clearkit.ui.shell.ScrollBackdropBudget
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.shell.recordDetailStateKey
import io.github.wzgrx.clearkit.ui.shell.resolveRenderedTabKeys
import io.github.wzgrx.clearkit.ui.shell.resolveTwoPaneSplitPx
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.bestOnColor
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import io.github.wzgrx.clearkit.ui.theme.parseAccent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ClearKit v2.5.0 Astra 深度硬化与第二轮组件回归单测（Compose 端）：
 * 覆盖 P0-2、P0-4、P0-7、P1-1、P1-8、P1-12、P1-13、P1-14、P2-1、P2-2、P2-3、P2-4、P2-6 及 CK-2.3 全部纯逻辑。
 */
class ClearKitV25HardenTest {

    @Test
    fun systemListeners_isolateFailuresAndDetachQueuedCallbacksBeforeCleanup() {
        var refreshes = 0
        lateinit var queued: () -> Unit
        val removed = mutableListOf<String>()
        val dispose = registerSystemUiListeners(
            { refreshes++ },
            { notify ->
                queued = notify
                {
                    notify()
                    removed += "scale"
                    throw SecurityException()
                }
            },
            { throw SecurityException("触觉开关受限") },
            { { removed += "power" } },
        )
        assertTrue(removed.isEmpty())
        queued()
        assertEquals(1, refreshes)
        dispose()
        queued()
        assertEquals(1, refreshes)
        assertEquals(listOf("scale", "power"), removed)
    }

    @Test
    fun p0_2_dynamicTabKeyResolutionHandlesEmptyAndShrunkListsWithoutDuplicates() {
        // 空列表不崩且返回空
        assertEquals(emptyList<String>(), resolveRenderedTabKeys(listOf("a"), null, emptySet()))
        assertEquals(emptyList<String>(), resolveRenderedTabKeys(listOf("a", "b"), "a", emptySet()))

        // 已访问 [a, b] 后缩减为 [a]：不重复注册 "a"，自动剔除 "b"
        val shrunk = resolveRenderedTabKeys(
            visitedKeys = listOf("a", "b"),
            selectedKey = "a",
            availableKeys = setOf("a"),
        )
        assertEquals(listOf("a"), shrunk)

        // 重排后稳定按业务键去重
        val reordered = resolveRenderedTabKeys(
            visitedKeys = listOf("a", "b", "a"),
            selectedKey = "c",
            availableKeys = setOf("b", "a", "c"),
        )
        assertEquals(listOf("a", "b", "c"), reordered)
    }

    @Test
    fun p0_4_editSheetDirtyDismissNeverAllowsSecondCloseOrBypassesDiscardButton() {
        // 连续三次普通关闭请求均受拦截，仅第一次触发警示触觉
        val first = evaluateEditDismiss(dirty = true, alreadyConfirming = false)
        assertFalse(first.allowDismiss)
        assertTrue(first.showDiscardConfirm)
        assertTrue(first.shouldPulseRejectHaptic)

        val second = evaluateEditDismiss(dirty = true, alreadyConfirming = true)
        assertFalse("第二次关闭绝不可当作已确认放弃", second.allowDismiss)
        assertTrue(second.showDiscardConfirm)
        assertFalse("确认条已展示时不再重复震动", second.shouldPulseRejectHaptic)

        val third = evaluateEditDismiss(dirty = true, alreadyConfirming = true)
        assertFalse(third.allowDismiss)
        assertTrue(third.showDiscardConfirm)

        // dirty 恢复为 false 后自动允许关闭且清零确认条
        val clean = evaluateEditDismiss(dirty = false, alreadyConfirming = true)
        assertTrue(clean.allowDismiss)
        assertFalse(clean.showDiscardConfirm)
    }

    @Test
    fun p0_7_and_p2_02_pageOwnerEarlyDestroyDeterministicallyDispatchesDestroyAndGuardsPostDestroy() {
        // P2-02：在 INITIALIZED 阶段提前销毁，不抛异常且确定性经 CREATED -> DESTROYED 通知观察者并彻底终结
        val earlyOwner = PageOwner(ViewModelStore(), LifecycleRegistry::createUnsafe)
        assertEquals(Lifecycle.State.INITIALIZED, earlyOwner.state)
        assertEquals(Lifecycle.State.INITIALIZED, earlyOwner.lifecycleOwner().lifecycle.currentState)
        val events = ArrayList<Lifecycle.Event>()
        var destroyed = false
        earlyOwner.lifecycleOwner().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                events += event
                if (event == Lifecycle.Event.ON_DESTROY) destroyed = true
            },
        )
        earlyOwner.moveTo(Lifecycle.State.DESTROYED)
        assertEquals(Lifecycle.State.DESTROYED, earlyOwner.state)
        assertEquals(Lifecycle.State.DESTROYED, earlyOwner.lifecycleOwner().lifecycle.currentState)
        assertTrue("提前销毁必须触发 ON_DESTROY 释放观察者与协程", destroyed)
        assertEquals(listOf(Lifecycle.Event.ON_CREATE, Lifecycle.Event.ON_DESTROY), events)
        // DESTROYED 后再次迁移被安全忽略
        earlyOwner.moveTo(Lifecycle.State.RESUMED)
        assertEquals(Lifecycle.State.DESTROYED, earlyOwner.state)

        // 正常推进至 STARTED -> RESUMED -> DESTROYED，且禁止逆向回退到 INITIALIZED
        val owner = PageOwner(ViewModelStore(), LifecycleRegistry::createUnsafe)
        owner.moveTo(Lifecycle.State.STARTED)
        assertEquals(Lifecycle.State.STARTED, owner.state)
        owner.moveTo(Lifecycle.State.INITIALIZED)
        assertEquals(Lifecycle.State.STARTED, owner.state)
        owner.moveTo(Lifecycle.State.RESUMED)
        assertEquals(Lifecycle.State.RESUMED, owner.state)
        owner.moveTo(Lifecycle.State.DESTROYED)
        assertEquals(Lifecycle.State.DESTROYED, owner.state)
        owner.moveTo(Lifecycle.State.RESUMED)
        assertEquals(Lifecycle.State.DESTROYED, owner.state)
    }

    @Test
    fun p1_1_pageStoresClearNamespaceIsolatesMultipleStacks() {
        val stores = PageStores()
        val aBaseKey = PageStoreKey("stack-a", "base")
        val aPageKey = PageStoreKey("stack-a", "page:1:detail")
        val bBaseKey = PageStoreKey("stack-b", "base")
        val aBase = stores.of(aBaseKey)
        val aPage = stores.of(aPageKey)
        val bBase = stores.of(bBaseKey)
        assertTrue(aBase !== bBase)
        assertTrue(aPage !== bBase)

        stores.clearNamespace("stack-a")
        // stack-a 的旧 store 已被移除并重建，stack-b 毫发无损
        assertTrue(stores.of(aBaseKey) !== aBase)
        assertTrue(stores.of(bBaseKey) === bBase)
    }

    @Test
    fun p1_8_twoPaneHingeAvoidanceHandlesWindowOffsetNarrowHingeAndRtl() {
        // 1. 窄铰链 [400, 400] 与默认间隔 8px：三段之和严格等于 1000px，不超分配
        val narrow = resolveTwoPaneSplitPx(
            containerWidthPx = 1000f,
            primaryWeight = 0.45f,
            defaultGapPx = 8f,
            posture = ClearFoldPosture(hingeBoundsPx = Rect(400f, 0f, 400f, 1200f), isSeparating = true),
            containerWindowLeftPx = 0f,
            isRtl = false,
        )
        assertTrue(narrow.usedHingeAvoidance)
        assertEquals(8f, narrow.gapPx, 0.01f)
        assertEquals(1000f, narrow.primaryWidthPx + narrow.gapPx + narrow.secondaryWidthPx, 0.01f)
        assertEquals(396f, narrow.primaryWidthPx, 0.01f)
        assertEquals(596f, narrow.secondaryWidthPx, 0.01f)

        // 2. 左侧存在 100px 导航轨偏移 + 非居中铰链 [500, 520] -> 局部 [400, 420]
        val offsetLtr = resolveTwoPaneSplitPx(
            containerWidthPx = 1000f,
            primaryWeight = 0.45f,
            defaultGapPx = 8f,
            posture = ClearFoldPosture(hingeBoundsPx = Rect(500f, 0f, 520f, 1200f), isSeparating = true),
            containerWindowLeftPx = 100f,
            isRtl = false,
        )
        assertTrue(offsetLtr.usedHingeAvoidance)
        assertEquals(400f, offsetLtr.primaryWidthPx, 0.01f)
        assertEquals(20f, offsetLtr.gapPx, 0.01f)
        assertEquals(580f, offsetLtr.secondaryWidthPx, 0.01f)

        // 3. RTL 下 Row 反向排布：primary 应拿到物理右侧宽度 580，secondary 拿到物理左侧 400
        val offsetRtl = resolveTwoPaneSplitPx(
            containerWidthPx = 1000f,
            primaryWeight = 0.45f,
            defaultGapPx = 8f,
            posture = ClearFoldPosture(hingeBoundsPx = Rect(500f, 0f, 520f, 1200f), isSeparating = true),
            containerWindowLeftPx = 100f,
            isRtl = true,
        )
        assertTrue(offsetRtl.usedHingeAvoidance)
        assertEquals(580f, offsetRtl.primaryWidthPx, 0.01f)
        assertEquals(20f, offsetRtl.gapPx, 0.01f)
        assertEquals(400f, offsetRtl.secondaryWidthPx, 0.01f)
        assertEquals(1000f, offsetRtl.primaryWidthPx + offsetRtl.gapPx + offsetRtl.secondaryWidthPx, 0.01f)
    }

    @Test
    fun p1_12_rubberBandOverscrollCallsPerformFlingAndForwardsUnstretchedAxis() {
        val frameClock = object : MonotonicFrameClock {
            private var frameTimeNanos = 0L
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                frameTimeNanos += 16_000_000L
                return onFrame(frameTimeNanos)
            }
        }
        runBlocking(frameClock) {
            val effect = RubberBandOverscroll()
            // Y 轴处于越界拉伸态，此时用户横向甩动 (1000f, 0f)
            effect.applyToScroll(Offset(0f, 80f), NestedScrollSource.UserInput) { Offset.Zero }
            assertTrue(effect.isInProgress)

            var calls = 0
            var forwarded = Velocity.Zero
            effect.applyToFling(Velocity(1000f, 0f)) { v ->
                calls++
                forwarded = v
                v
            }
            assertEquals("拉伸态松手仍必须严格调用一次 performFling", 1, calls)
            assertEquals("未拉伸的 X 轴速度应完整转发", 1000f, forwarded.x, 0.01f)
            assertEquals("同向拉伸的 Y 轴不转发速度", 0f, forwarded.y, 0.01f)
            assertFalse(effect.isInProgress)
        }
    }

    @Test
    fun p1_13_adaptiveDetailStateKeyRetentionIsBoundedWithLruEviction() {
        val recent = LinkedHashSet<String>()
        for (i in 1..16) {
            assertEquals(emptyList<String>(), recordDetailStateKey(recent, "list:$i", maxEntries = 16))
        }
        // 重新访问 list:1 使其成为最新，再插入 list:17 时应淘汰 list:2 而非 list:1
        assertEquals(emptyList<String>(), recordDetailStateKey(recent, "list:1", maxEntries = 16))
        val evicted = recordDetailStateKey(recent, "list:17", maxEntries = 16)
        assertEquals(listOf("list:2"), evicted)
        assertTrue("list:1" in recent)
        assertEquals(16, recent.size)
    }

    @Test
    fun p1_14_and_p2_6_midGraySeedMeetsAaContrastAndSignedHexIsRejected() {
        // #777777 中灰盲区种子：自动回落纯黑，确保 onAccent / onHero / onHeroSecondary 均 ≥ 4.5
        val gray = Color(0xFF777777)
        val onGray = bestOnColor(gray)
        assertTrue("中灰前景色对比度必须 ≥ 4.5，实测 ${contrastRatio(onGray, gray)}", contrastRatio(onGray, gray) >= 4.5)

        val grayAccent = ClearAccent.from(gray)
        for (dark in listOf(false, true)) {
            for (hc in listOf(false, true)) {
                val c = clearColors(grayAccent, dark = dark, highContrast = hc)
                assertTrue("accent/surface ≥ 3.0", contrastRatio(c.accent, c.surface) >= 3.0)
                assertTrue("onAccent/accent ≥ 4.5", contrastRatio(c.onAccent, c.accent) >= 4.5)
                assertTrue("onHero/hero ≥ 4.5", contrastRatio(c.onHero, c.hero) >= 4.5)
                assertTrue("onHeroSecondary/hero ≥ 4.5", contrastRatio(c.onHeroSecondary, c.hero) >= 4.5)
                assertTrue("accentInk/surface ≥ 4.5", contrastRatio(c.accentInk, c.surface) >= 4.5)
            }
        }

        // P2-6：拒绝带正负号的十六进制伪色值
        assertNull(parseAccent("#-00001"))
        assertNull(parseAccent("#+12345"))
        assertNull(parseAccent("-123456"))
        assertNull(parseAccent("+123456"))
        assertNotNull(parseAccent("#777777"))
        assertNotNull(parseAccent("FF777777"))
    }

    @Test
    fun p2_1_p2_2_p2_3_p2_4_budgetSequenceControllerAttachAndSurrogatePinyinWork() {
        // P2-1：跨绑定静默序列保护，过期延迟回调不提前恢复取景
        val budget = ScrollBackdropBudget()
        budget.setScrolling("a#1", true)
        budget.setScrolling("b#2", true)
        budget.setScrolling("a#1", false)
        val seqAfterA = budget.idleSequence
        budget.setScrolling("b#2", false)
        assertFalse(budget.backdropAllowed)
        budget.restoreIfIdleAt(seqAfterA)
        assertFalse("B 刚刚停止，A 的旧序列号不得提前恢复", budget.backdropAllowed)
        budget.restoreIfIdleAt(budget.idleSequence)
        assertTrue(budget.backdropAllowed)

        // P2-2：ClearShellController.isAttached 可观测且 detach 清理绑定
        val controller = ClearShellController()
        val stack = mutableListOf<String>()
        val nav = Navigator(stack, onExit = null)
        val tabs = listOf(ShellTab("home", "首页", ClearIcons.Home))
        assertFalse(controller.isAttached)
        controller.attach(nav, tabs, { 0 }, {})
        assertTrue(controller.isAttached)
        controller.detach(nav)
        assertFalse(controller.isAttached)

        // P2-3：扩展区汉字（代理对 𠮷 U+20BB7）按完整码点转写匹配
        val extHan = "\uD842\uDFB7" // 𠮷
        val (full, initials) = ClearPinyinMatcher.ofWithCodePointTransliterator("测试${extHan}项") { token ->
            when (token) {
                "测" -> "ce"
                "试" -> "shi"
                extHan -> "ji"
                "项" -> "xiang"
                else -> ""
            }
        }
        assertEquals("ceshijixiang", full)
        assertEquals("csjx", initials)

        // P2-4：LRU 缓存超上限时仅逐条淘汰最久未用，不整表归零
        ClearPinyinMatcher.clearCache()
        for (i in 0..4100) {
            ClearPinyinMatcher.of("item_$i")
        }
        assertEquals(4096, ClearPinyinMatcher.cacheSize())
    }

    @Test
    fun ck2_3_pureHelpersForEvidenceColorPickerOrderPickerAndCapsulePreviewWork() {
        // EvidenceBar 归一化
        val bars = computeEvidenceBarRatios(
            listOf(
                EvidenceBarItem("忽略项", 0L),
                EvidenceBarItem("开屏广告", 200L),
                EvidenceBarItem("信息流", 50L),
            ),
            maxItems = 2,
        )
        assertEquals(2, bars.size)
        assertEquals(1.0f, bars[0].second, 0.001f)
        assertEquals(0.25f, bars[1].second, 0.001f)

        // ColorPicker Hex 规范化
        assertEquals("#0B6E69", normalizeHexColor(" 0b6e69 "))
        assertEquals("#0B6E69", normalizeHexColor("#0b6e69"))
        assertNull(normalizeHexColor("#800B6E69", allowAlpha = false))
        assertEquals("#800B6E69", normalizeHexColor("#800b6e69", allowAlpha = true))
        assertNull(normalizeHexColor("#+12345"))
        assertNull(normalizeHexColor("#-00001"))

        // OrderPicker 切换与重排
        assertEquals(listOf("a", "b"), toggleOrderSelection(listOf("a"), "b"))
        assertEquals(listOf("b"), toggleOrderSelection(listOf("a", "b"), "a"))
        assertEquals(listOf("c", "a", "b"), applyReorderOp(listOf("a", "b", "c"), "c", ReorderOp.PIN_TOP))
        assertEquals(listOf("a", "c", "b"), applyReorderOp(listOf("a", "b", "c"), "c", ReorderOp.MOVE_UP))
        assertEquals(listOf("b", "a", "c"), applyReorderOp(listOf("a", "b", "c"), "a", ReorderOp.MOVE_DOWN))
        assertEquals(listOf("a", "b"), applyReorderOp(listOf("a", "b"), "a", ReorderOp.MOVE_UP))
        assertEquals(listOf("a", "b"), applyReorderOp(listOf("a", "b"), "b", ReorderOp.MOVE_DOWN))

        // CapsulePreview 贴边判定
        assertFalse(snapCapsulePreviewToRight(centerX = 120f, containerWidth = 400f))
        assertTrue(snapCapsulePreviewToRight(centerX = 280f, containerWidth = 400f))
    }

    @Test
    fun p2_05_adaptiveDetailLruSaverPreservesOrderAcrossRecreationAndIdSwitch() {
        val original = LinkedHashSet<String>()
        for (i in 1..16) {
            assertEquals(emptyList<String>(), recordDetailStateKey(original, "listA:$i", maxEntries = 16))
        }
        // 重新访问 listA:1 移到队尾
        recordDetailStateKey(original, "listA:1", maxEntries = 16)
        val saved = with(DetailStateKeyLruSaver) {
            SaverScope { true }.save(original)
        }
        assertNotNull(saved)
        val restored = saved?.let { DetailStateKeyLruSaver.restore(it) }
        assertNotNull(restored)
        assertEquals(original.toList(), restored?.toList())

        // 重建后切换不同 id（listB）写入新键，仍严格淘汰最旧的 listA:2
        val evicted = restored?.let { recordDetailStateKey(it, "listB:1", maxEntries = 16) }
        assertEquals(listOf("listA:2"), evicted)
        assertEquals(16, restored?.size)
        assertTrue(restored?.contains("listA:1") == true)
    }

    @Test
    fun p2_07_colorPickerAlphaPolicyMatchesCanonicalHexAndRejects8DigitWhenDisallowed() {
        // allowAlpha = true：完整 8 位比较，区分同 RGB 不同 Alpha，且 6 位与 FF 前缀等价
        assertEquals("#800B6E69", canonicalHexForMatch("#800b6e69", allowAlpha = true))
        assertEquals("#FF0B6E69", canonicalHexForMatch("#0b6e69", allowAlpha = true))
        assertEquals("#FF0B6E69", canonicalHexForMatch("#ff0b6e69", allowAlpha = true))
        assertFalse(
            "同 RGB 不同 Alpha 绝不得判定为同一选中色",
            canonicalHexForMatch("#800B6E69", allowAlpha = true) == canonicalHexForMatch("#FF0B6E69", allowAlpha = true),
        )
        assertEquals("#FF0B6E69", normalizeSwatchOutput("#0b6e69", allowAlpha = true))
        assertEquals("#800B6E69", normalizeSwatchOutput("#800b6e69", allowAlpha = true))

        // allowAlpha = false：严格拒收 8 位色块与 8 位选中值，避免色块回传 8 位触发输入校验错误
        assertNull(canonicalHexForMatch("#800B6E69", allowAlpha = false))
        assertNull(canonicalHexForMatch("#FF0B6E69", allowAlpha = false))
        assertNull(normalizeSwatchOutput("#800B6E69", allowAlpha = false))
        assertNull(normalizeSwatchOutput("#FF0B6E69", allowAlpha = false))
        assertEquals("#0B6E69", normalizeSwatchOutput("#0b6e69", allowAlpha = false))
        assertEquals("#FF0B6E69", canonicalHexForMatch("#0b6e69", allowAlpha = false))

        // 色块解析保留真实透明度
        val translucent = parseSwatchColor("#800B6E69")
        assertNotNull(translucent)
        assertEquals(0x80 / 255f, translucent?.alpha ?: -1f, 0.01f)
        val opaque = parseSwatchColor("#0B6E69")
        assertNotNull(opaque)
        assertEquals(1f, opaque?.alpha ?: -1f, 0.001f)
    }
}
