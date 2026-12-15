package io.github.wzgrx.clearkit.ui.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.CardFlowRowState
import io.github.wzgrx.clearkit.ui.components.SliderDragTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CK28-09 & CK28-10 组合稳定性、PageStores 精确命名空间隔离、重入防崩、ContextWrapper 防环与多角圆角单测。
 */
class PageStoreAndViewportTest {
    private class ReentrantClearViewModel(
        private val onClearHook: () -> Unit,
    ) : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
            onClearHook()
        }
    }

    @Test
    fun structuredPageStoreKeyPreventsColonPrefixCollisionAndHandlesEmptyNamespace() {
        val stores = PageStores()
        val homeA = stores.of(PageStoreKey("home", "page:1"))
        val homeSec = stores.of(PageStoreKey("home:secondary", "page:1"))
        val emptyNs = stores.of(PageStoreKey("", "home:secondary:page"))

        assertNotSame(homeA, homeSec)
        assertNotSame(homeA, emptyNs)
        assertSame(homeA, stores.of(PageStoreKey("home", "page:1")))

        // 清理 home 绝不误伤 home:secondary 或空命名空间
        stores.clearNamespace("home")
        assertNotSame("home 命名空间应已被清理重建", homeA, stores.of(PageStoreKey("home", "page:1")))
        assertSame("home:secondary 绝不得被 home 前缀误清", homeSec, stores.of(PageStoreKey("home:secondary", "page:1")))
        assertSame("空命名空间绝不得被误清", emptyNs, stores.of(PageStoreKey("", "home:secondary:page")))
    }

    @Test
    fun pageStoresRemoveBeforeClearPreventsReentrantConcurrentModification() {
        val stores = PageStores()
        val key1 = PageStoreKey("ns", "p1")
        val key2 = PageStoreKey("ns", "p2")
        val store1 = stores.of(key1)
        val store2 = stores.of(key2)

        val vm1 = ViewModelProvider(
            store1,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ReentrantClearViewModel {
                        // 在 onCleared 中重入清理另一个页面并尝试新分配
                        stores.clear(key2)
                        stores.of(PageStoreKey("ns", "reentrant-created"))
                    } as T
            },
        )[ReentrantClearViewModel::class.java]

        val vm2 = ViewModelProvider(
            store2,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ReentrantClearViewModel {} as T
            },
        )[ReentrantClearViewModel::class.java]

        // clearNamespace 触发 vm1.onCleared -> 重入 clear(key2)，绝不抛 ConcurrentModificationException
        stores.clearNamespace("ns")
        assertEquals(1, vm1.clearedCount)
        assertEquals(1, vm2.clearedCount)
    }

    @Test
    fun findActivityTerminatesOnSelfCycleAndTwoNodeCycle() {
        // 1. 自引用 ContextWrapper
        val selfCycle = object : ContextWrapper(null) {
            override fun getBaseContext(): Context = this
        }
        assertNull("自引用 ContextWrapper 必须安全终止返回 null", findActivity(selfCycle))

        // 2. 双向循环 ContextWrapper
        lateinit var nodeA: ContextWrapper
        lateinit var nodeB: ContextWrapper
        nodeA = object : ContextWrapper(null) {
            override fun getBaseContext(): Context = nodeB
        }
        nodeB = object : ContextWrapper(null) {
            override fun getBaseContext(): Context = nodeA
        }
        assertNull("双向循环 ContextWrapper 必须安全终止返回 null", findActivity(nodeA))

        // 3. 正常多层包装最终找到 Activity（纯 JVM android.jar 桩不保存 baseContext 字段，需显式覆盖 getBaseContext）
        val act = Activity()
        val inner = object : ContextWrapper(null) {
            override fun getBaseContext(): Context = act
        }
        val wrapped = object : ContextWrapper(null) {
            override fun getBaseContext(): Context = inner
        }
        assertSame(act, findActivity(wrapped))

        // 4. 未初始化 baseContext == null
        assertNull(findActivity(ContextWrapper(null)))
    }

    @Test
    fun pageScreenCornersRespectsContactEdgesForSplitScreenAndFoldable() {
        val corners = PageScreenCorners(topLeft = 48f, topRight = 48f, bottomLeft = 36f, bottomRight = 36f)
        // 全屏四角接触 -> 48f
        assertEquals(48f, corners.effectiveRadius(), 0.001f)
        // 左侧分屏不接触右边，仍接触左上/左下 -> 48f
        assertEquals(48f, corners.effectiveRadius(touchesTop = true, touchesBottom = true, touchesLeft = true, touchesRight = false), 0.001f)
        // 底部半屏仅接触下边 -> 36f
        assertEquals(36f, corners.effectiveRadius(touchesTop = false, touchesBottom = true, touchesLeft = true, touchesRight = true), 0.001f)
        // 悬浮小窗四边均不贴屏 -> 0f
        assertEquals(0f, corners.effectiveRadius(touchesTop = false, touchesBottom = false, touchesLeft = false, touchesRight = false), 0.001f)
        // 非有限输入防御
        val bad = PageScreenCorners(Float.NaN, Float.POSITIVE_INFINITY, -10f, 24f)
        assertEquals(24f, bad.effectiveRadius(), 0.001f)
    }

    @Test
    fun cardExpandScaleRejectsNonFiniteAndNonPositiveGeometry() {
        val okRect = Rect(10f, 20f, 170f, 120f)
        assertEquals(0f, cardExpandScale(okRect, Float.NaN, 640f, 0.5f), 0f)
        assertEquals(0f, cardExpandScale(okRect, 320f, Float.POSITIVE_INFINITY, 0.5f), 0f)
        assertEquals(0f, cardExpandScale(okRect, 320f, 640f, Float.NaN), 0f)
        assertEquals(0f, cardExpandScale(Rect(Float.NaN, 0f, 100f, 100f), 320f, 640f, 0.5f), 0f)
        assertTrue(cardExpandScale(okRect, 320f, 640f, 0.5f) > 0f)
    }

    @Test
    fun cardFlowRowStateConvergesAcross1000StructureChangesWithoutSpuriousInvalidation() {
        val flow = CardFlow()
        val row = CardFlowRowState(initialDivider = true, enteredAfterSeal = false)
        // 组合被放弃前未调用 recordOrdinal，lastOrdinal 保持 -1
        assertEquals(-1, row.lastOrdinal)

        repeat(1000) { idx ->
            val v = flow.structureVersion
            val div = idx % 2 == 0
            flow.nextTop(div, v)
            row.recordOrdinal(flow.currentPassOrdinal())
            row.commitSideEffect(flow, v, div)
        }
        // divider 不变且顺序稳定时不再触发结构失效
        val stableVersion = flow.structureVersion
        val stableRow = CardFlowRowState(initialDivider = true, enteredAfterSeal = false)
        flow.nextTop(true, stableVersion)
        stableRow.recordOrdinal(flow.currentPassOrdinal())
        assertFalse(stableRow.commitSideEffect(flow, stableVersion, divider = true))
        assertEquals(stableVersion, flow.structureVersion)
    }

    @Test
    fun sliderDragTrackerHandlesReturnToInitialWideRangeRtlAndNonFinite() {
        val tracker = SliderDragTracker(50f)
        val range = 0f..100f
        // 拖离初值再拖回初值必须再次触发 emit
        val moved = tracker.step(xPx = 80f, widthPx = 100f, thumbRadiusPx = 0f, valueRange = range, steps = 0)
        assertTrue(moved.shouldEmit)
        val returned = tracker.step(xPx = 50f, widthPx = 100f, thumbRadiusPx = 0f, valueRange = range, steps = 0)
        assertTrue(returned.shouldEmit)
        assertEquals(50f, returned.value, 0.01f)

        // RTL 镜像与 NaN 防御
        val rtl = tracker.step(xPx = 10f, widthPx = 100f, thumbRadiusPx = 0f, valueRange = range, steps = 0, isRtl = true)
        assertEquals(90f, rtl.value, 0.01f)
        val nanStep = tracker.step(xPx = Float.NaN, widthPx = 100f, thumbRadiusPx = 0f, valueRange = range, steps = 0)
        assertEquals(0f, nanStep.value, 0.01f)
    }
}
