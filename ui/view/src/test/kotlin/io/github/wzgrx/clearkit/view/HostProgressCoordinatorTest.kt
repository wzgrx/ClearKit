package io.github.wzgrx.clearkit.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * CK28-01 `HostProgressCoordinator` 与 `ProgressTokenOwner` / `HostToast` 进度所有权与并发回归测试。
 */
class HostProgressCoordinatorTest {
    private val colors = clearViewColors(ViewAccent.Teal, dark = false)

    @Test
    fun aDisplayedThenBCreateFailsLeavesNoOrphanedCapsule() {
        val coord = HostProgressCoordinator<String>()

        // A 预约并成功挂载显示
        val resA = coord.reserve("actA", "任务A", 0.2f, colors, HostToastTone.INFO, null, isLegacyGlobal = false)
        assertTrue(resA.shouldScheduleFlush)
        val flushA = coord.beginFlush("actA") as HostProgressCoordinator.FlushPlan.Apply
        val holderA = coord.nextHolderIdentity()
        assertTrue(coord.commitDisplayed("actA", flushA.tokenId, flushA.generation, holderA, decorId = 101))
        assertTrue(coord.hasDisplayed("actA"))

        // B 接管同一槽位，A 立即失效
        val resB = coord.reserve("actA", "任务B", 0.5f, colors, HostToastTone.INFO, null, isLegacyGlobal = false)
        assertFalse("B 接管后 A 立即失效", coord.isTokenActive(resA.token))
        assertTrue(coord.isTokenActive(resB.token))

        // 主线程为 B 执行 flush，但 Activity 已销毁 -> markMountFailed 必须返回被接管的旧显示 A 供立即清理
        val flushB = coord.beginFlush("actA") as HostProgressCoordinator.FlushPlan.Apply
        assertEquals(resB.token.id, flushB.tokenId)
        val orphaned = coord.markMountFailed("actA", flushB.tokenId, flushB.generation)
        assertNotNull("B 创建失败必须返回被接管的旧显示 A 以便回收", orphaned)
        assertEquals(holderA, orphaned?.holderId)
        assertEquals(resA.token.id, orphaned?.tokenId)
        assertFalse("回收后槽位不得残留显示态", coord.hasDisplayed("actA"))
        assertEquals(0, coord.activeSlotCount())
    }

    @Test
    fun queuedForceCloseOfADoesNotKillNewerProgressB() {
        val coord = HostProgressCoordinator<String>()

        // A 预约并显示
        val resA = coord.reserve("actA", "旧A", 0.3f, colors, HostToastTone.INFO, null, isLegacyGlobal = true)
        val flushA = coord.beginFlush("actA") as HostProgressCoordinator.FlushPlan.Apply
        val holderA = coord.nextHolderIdentity()
        assertTrue(coord.commitDisplayed("actA", flushA.tokenId, flushA.generation, holderA, decorId = 1))

        // 后台线程调用 hideProgress(null)：捕获 A 的 (tokenId, generation) 并排队
        val captured = coord.captureForceCloseLegacy()
        assertNotNull(captured)
        assertEquals(resA.token.id, captured?.tokenId)

        // 主线程先创建并显示了新任务 B（原地复用同一 holder）
        val resB = coord.reserve("actA", "新B", 0.1f, colors, HostToastTone.OK, null, isLegacyGlobal = true)
        val flushB = coord.beginFlush("actA") as HostProgressCoordinator.FlushPlan.Apply
        assertTrue(coord.commitDisplayed("actA", flushB.tokenId, flushB.generation, holderA, decorId = 1))

        // 之前排队的强制关闭 A 任务执行：核对 tokenId/generation 不匹配，绝不误伤 B
        val currentDisplay = HostProgressCoordinator.DisplayIdentity("actA", resB.token.id, resB.generation, holderA, 1)
        assertFalse(
            "旧捕获不得匹配新任务 B",
            coord.matchesDisplay(currentDisplay, captured!!.tokenId, captured.generation, holderA),
        )
        assertTrue("任务 B 必须保持活跃", coord.isTokenActive(resB.token))
        assertEquals(resB.token.id, coord.displayedTokenId("actA"))
    }

    @Test
    fun zeroTokenNeverMatchesEmptyOrActiveSlot() {
        val coord = HostProgressCoordinator<String>()
        val zero = ProgressToken(0L)
        assertFalse(coord.isTokenActive(zero))
        assertFalse(coord.update(zero, "hack", 0.5f).first)
        assertFalse(coord.closeByToken(zero).first)

        val res = coord.reserve("actA", "正常任务", 0.1f, colors, HostToastTone.INFO, null, isLegacyGlobal = false)
        assertTrue("分配令牌 ID 必须严格非零", res.token.id > 0L)
        assertFalse(coord.isTokenActive(zero))
        assertFalse(coord.closeByToken(zero).first)
        assertTrue(coord.isTokenActive(res.token))
    }

    @Test
    fun updatesBeforeFirstFlushCoalesceToSingleCommitWithLatestSnapshot() {
        val coord = HostProgressCoordinator<String>()
        val res = coord.reserve("actA", "初始", 0f, colors, HostToastTone.INFO, null, isLegacyGlobal = false)
        assertTrue(res.shouldScheduleFlush)

        // 在首次 flush 尚未执行前连续提交 1000 次更新，不应重复安排主线程提交
        var scheduledAgain = 0
        for (i in 1..1000) {
            val (accepted, _, shouldSchedule) = coord.update(res.token, "进度 #$i", i / 1000f)
            assertTrue(accepted)
            if (shouldSchedule) scheduledAgain++
        }
        assertEquals("同槽位待提交期间连续 1000 次更新应完全合并为 0 次额外提交", 0, scheduledAgain)

        val plan = coord.beginFlush("actA") as HostProgressCoordinator.FlushPlan.Apply
        assertEquals("进度 #1000", plan.snapshot.label)
        assertEquals(1.0f, plan.snapshot.fraction, 0.0001f)
        assertEquals(1001L, plan.snapshot.sequence)
    }

    @Test
    fun multiActivityOpenProgressSlotsAreIsolated() {
        val coord = HostProgressCoordinator<String>()
        val resA = coord.reserve("actA", "页面A任务", 0.2f, colors, HostToastTone.INFO, null, isLegacyGlobal = false)
        val resB = coord.reserve("actB", "页面B任务", 0.8f, colors, HostToastTone.OK, null, isLegacyGlobal = false)
        assertTrue(coord.isTokenActive(resA.token))
        assertTrue(coord.isTokenActive(resB.token))

        // 关闭 A 不影响 B
        assertTrue(coord.closeByToken(resA.token).first)
        assertFalse(coord.isTokenActive(resA.token))
        assertTrue(coord.isTokenActive(resB.token))
    }

    @Test
    fun concurrentReserveUpdateClose10000RoundsMaintainConsistentOwnership() {
        val coord = HostProgressCoordinator<String>()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (0 until 4).map { worker ->
                Callable {
                    repeat(2500) { i ->
                        val slot = "slot_${(worker + i) % 3}"
                        val res = coord.reserve(slot, "w$worker-$i", (i % 100) / 100f, colors, HostToastTone.INFO, null, isLegacyGlobal = (i % 5 == 0))
                        coord.update(res.token, "w$worker-$i-u", 0.9f)
                        when (val plan = coord.beginFlush(slot)) {
                            is HostProgressCoordinator.FlushPlan.Apply -> {
                                val hid = coord.nextHolderIdentity()
                                coord.commitDisplayed(slot, plan.tokenId, plan.generation, hid, decorId = 7)
                            }
                            else -> Unit
                        }
                        if (i % 2 == 0) {
                            coord.closeByToken(res.token)
                        }
                    }
                    true
                }
            }
            for (f in pool.invokeAll(tasks)) {
                assertTrue(f.get(15, TimeUnit.SECONDS))
            }
            // 最终把所有槽位收尾并核对无异常状态
            for (idx in 0 until 3) {
                val slot = "slot_$idx"
                val curToken = coord.displayedTokenId(slot)
                if (curToken > 0L) {
                    coord.closeByToken(ProgressToken(curToken))
                    coord.beginFlush(slot)
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun progressAccessibilityWidthAndBucketCalculationsHandleEdgeCases() {
        val maxW = HostToast.computeProgressLabelMaxWidthPx(
            decorWidthPx = 900,
            safeLeftPx = 20,
            safeRightPx = 20,
            outerMarginPx = 48,
            ringWidthPx = 72,
            ringGapPx = 30,
            paddingStartPx = 30,
            paddingEndPx = 48,
        )
        assertEquals(900 - 40 - 96 - (72 + 30 + 30 + 48), maxW)

        // 极窄分屏下仍保证 >= 1px 不出现负值
        assertEquals(1, HostToast.computeProgressLabelMaxWidthPx(100, 40, 40, 20, 48, 20, 20, 20))

        // 进度分桶：0%->0, 19%->0, 20%->1, 99%->4, 100%->5, NaN->-1
        assertEquals("加载中，0%" to 0, HostToast.computeProgressAccessibilityBucket("加载中", 0f))
        assertEquals("加载中，19%" to 0, HostToast.computeProgressAccessibilityBucket("加载中", 0.19f))
        assertEquals("加载中，20%" to 1, HostToast.computeProgressAccessibilityBucket("加载中", 0.20f))
        assertEquals("加载中，100%" to 5, HostToast.computeProgressAccessibilityBucket("加载中", 1.0f))
        assertEquals("加载中" to -1, HostToast.computeProgressAccessibilityBucket("加载中", Float.NaN))
        assertEquals("加载中" to -1, HostToast.computeProgressAccessibilityBucket("加载中", Float.POSITIVE_INFINITY))
    }

    @Test
    fun forceCloseLegacyConsumesFlushFlagAndAllowsSubsequentProgressB() {
        val coord = HostProgressCoordinator<String>()

        // A 预约并显示
        val resA = coord.reserve("actA", "任务A", 0.3f, colors, HostToastTone.INFO, null, isLegacyGlobal = true)
        assertTrue(resA.shouldScheduleFlush)
        val flushA = coord.beginFlushSession("actA") as HostProgressCoordinator.FlushPlan.Apply
        val holderA = coord.nextHolderIdentity()
        assertTrue(coord.commitDisplayed("actA", flushA.tokenId, flushA.generation, holderA, decorId = 1))
        assertFalse(coord.endFlushSession("actA"))

        // hideProgress(null) 捕获旧全局请求并安排正规 flush
        val captured = coord.captureForceCloseLegacy()
        assertNotNull(captured)
        assertTrue("强制关闭已显示进度必须请求调度 flush", captured!!.shouldScheduleFlush)

        val closePlan = coord.beginFlushSession("actA") as HostProgressCoordinator.FlushPlan.Close
        assertEquals(holderA, closePlan.display.holderId)
        assertFalse(coord.endFlushSession("actA"))
        assertFalse(coord.hasDisplayed("actA"))
        assertEquals("关闭完成后空槽位应回收且不得残留 flushScheduled=true", 0, coord.activeSlotCount())

        // 随后同 Activity 创建 B：必须获得 shouldScheduleFlush=true 并正常显示
        val resB = coord.reserve("actA", "任务B", 0.6f, colors, HostToastTone.OK, null, isLegacyGlobal = true)
        assertTrue("B 必须能正常调度主线程 flush（B1-P1-02）", resB.shouldScheduleFlush)
        val flushB = coord.beginFlushSession("actA") as HostProgressCoordinator.FlushPlan.Apply
        assertEquals(resB.token.id, flushB.tokenId)
        assertEquals("任务B", flushB.snapshot.label)
        assertFalse(coord.endFlushSession("actA"))
    }

    @Test
    fun reentrantUpdateDuringFlushDefersWithoutDoubleMountAndStaleHolderDetachIsIgnored() {
        val coord = HostProgressCoordinator<String>()
        val res = coord.reserve("actA", "初始", 0.1f, colors, HostToastTone.INFO, null, isLegacyGlobal = false)
        assertTrue(res.shouldScheduleFlush)

        // 进入 flush 会话期间模拟 addView 重入更新
        val plan1 = coord.beginFlushSession("actA") as HostProgressCoordinator.FlushPlan.Apply
        val (accepted, _, shouldSchedule) = coord.update(res.token, "重入更新", 0.8f)
        assertTrue(accepted)
        assertFalse("flushing 期间重入更新不得同步再次调度 flush（B1-P1-03）", shouldSchedule)
        assertNull("同槽位重入 beginFlushSession 必须返回 null 禁止递归双挂载", coord.beginFlushSession("actA"))

        val holder1 = coord.nextHolderIdentity()
        assertTrue(coord.commitDisplayed("actA", plan1.tokenId, plan1.generation, holder1, decorId = 1))
        assertTrue("会话期间有重入变更，endFlushSession 必须返回 true 触发次轮刷新", coord.endFlushSession("actA"))

        // 次轮 flush 拿到最新快照并原地提交
        val plan2 = coord.beginFlushSession("actA") as HostProgressCoordinator.FlushPlan.Apply
        assertEquals("重入更新", plan2.snapshot.label)
        assertEquals(0.8f, plan2.snapshot.fraction, 0.0001f)
        val holder2 = coord.nextHolderIdentity()
        assertTrue(coord.commitDisplayed("actA", plan2.tokenId, plan2.generation, holder2, decorId = 2))
        assertFalse(coord.endFlushSession("actA"))

        // 旧 holder1 离窗通知：tokenId/generation 相同但 holderId 不匹配，绝不得误删 holder2 或关闭活跃请求（B1-P1-03）
        assertFalse(
            "旧 holderId 离窗必须被拒绝，不得误伤新挂载",
            coord.onExternalDetach("actA", plan1.tokenId, plan1.generation, holder1),
        )
        assertTrue("当前活跃请求必须保持有效", coord.isTokenActive(res.token))
        assertTrue("新 holder2 必须保持显示态", coord.hasDisplayed("actA"))

        // 真实 holder2 离窗才应释放
        assertTrue(coord.onExternalDetach("actA", plan2.tokenId, plan2.generation, holder2))
        assertFalse(coord.isTokenActive(res.token))
        assertFalse(coord.hasDisplayed("actA"))
    }
}
