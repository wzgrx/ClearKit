package io.github.wzgrx.clearkit.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * CK28-03 & CK28-04 `HostTouchRegistry` 句柄独立注销、零分配预排序快照、动态 layer、重入修改与手势吞尾单测。
 */
class HostTouchGateHandleTest {
    private class FakeTarget(val name: String, var dynLayer: Int, var claimHit: Boolean = true)

    @Test
    fun multipleHandlesAndLegacyMixingDeduplicateAndReleaseIndependently() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val t = FakeTarget("capsule", 5)

        reg.registerLegacyTarget(t)
        val h1 = reg.registerHandleTarget(t)
        val h2 = reg.registerHandleTarget(t)
        assertEquals("新旧 API 混用同一目标仅出现一次", 1, reg.targetCount)

        // 关闭 h1，仍保留 legacy + h2
        assertNull(reg.unregisterTargetHandle(h1))
        assertEquals(1, reg.targetCount)

        // 重复关闭 h1 100 次安全无副作用
        repeat(100) { assertNull(reg.unregisterTargetHandle(h1)) }
        assertEquals(1, reg.targetCount)

        // 注销 legacy，仍保留 h2
        assertNull(reg.unregisterLegacyTarget(t))
        assertEquals(1, reg.targetCount)

        // 关闭最后句柄 h2，目标彻底移出并满足空表解包条件
        assertNull(reg.unregisterTargetHandle(h2))
        assertEquals(0, reg.targetCount)
        assertTrue(reg.isEmptyForUnwrap(hasPendingTapAction = false))
    }

    @Test
    fun fixed50Targets10000DownsRebuildSnapshotZeroTimesAfterRegistration() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val targets = (0 until 50).map { FakeTarget("t$it", dynLayer = it % 5, claimHit = it == 49) }
        targets.forEach { reg.registerHandleTarget(it) }

        val rebuildsAfterRegister = reg.rebuildCountForTest
        repeat(10_000) {
            val picked = reg.pickTargetOnDown { it.claimHit }
            assertSame(targets[49], picked?.target)
        }
        assertEquals("稳态 50 目标连续 10,000 次 DOWN 排序重建次数增量必须为 0", rebuildsAfterRegister, reg.rebuildCountForTest)

        // 动态变更某个目标的 layer 后，下次 DOWN 自动检测并按新层级排序
        targets[0].dynLayer = 100
        targets[0].claimHit = true
        val afterDynamic = reg.pickTargetOnDown { it.claimHit }
        assertSame("动态抬高 layer 后必须优先命中新高层目标", targets[0], afterDynamic?.target)
        assertEquals(rebuildsAfterRegister + 1, reg.rebuildCountForTest)
    }

    @Test
    fun sameLayerLifoMatchesLegacyHostGateOrder() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val a = FakeTarget("a", 10, true)
        val b = FakeTarget("b", 10, true)
        val c = FakeTarget("c", 10, true)
        reg.registerHandleTarget(a)
        reg.registerHandleTarget(b)
        reg.registerHandleTarget(c)

        val picked = reg.pickTargetOnDown { it.claimHit }
        assertSame("同层后登记者优先（LIFO）", c, picked?.target)
    }

    @Test
    fun midGestureUnregisterEntersDrainingAndPreventsOrphanedUp() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val t = FakeTarget("sheet", 10, true)
        val h = reg.registerHandleTarget(t)

        // DOWN 锁死目标 t
        val (downTarget, downSilent) = reg.routeGesture(HostGestureOwner.ACTION_DOWN) {
            reg.pickTargetOnDown { it.claimHit }
        }
        assertSame(t, downTarget)
        assertFalse(downSilent)
        assertEquals(HostTouchRegistry.GesturePhase.OWNED, reg.gesturePhase)

        // 手势中途注销 t：返回需补发 ACTION_CANCEL 的原目标，并进入 DRAINING 吞尾状态
        val cancelledTarget = reg.unregisterTargetHandle(h)
        assertSame(t, cancelledTarget)
        assertEquals(HostTouchRegistry.GesturePhase.DRAINING, reg.gesturePhase)
        assertFalse("DRAINING 期间禁止提前解包回调", reg.isEmptyForUnwrap(hasPendingTapAction = false))

        // 后续 MOVE 与 UP 均被兜底静默吞掉，防止宿主收到孤立 UP
        val (moveTarget, moveSilent) = reg.routeGesture(2) { null }
        assertNull(moveTarget)
        assertTrue(moveSilent)
        assertEquals(HostTouchRegistry.GesturePhase.DRAINING, reg.gesturePhase)

        val (upTarget, upSilent) = reg.routeGesture(HostGestureOwner.ACTION_UP) { null }
        assertNull(upTarget)
        assertTrue(upSilent)
        assertEquals(HostTouchRegistry.GesturePhase.IDLE, reg.gesturePhase)
        assertTrue("手势结束后恢复 IDLE，允许空表安全解包", reg.isEmptyForUnwrap(hasPendingTapAction = false))
    }

    @Test
    fun reentrantSelfUnregisterDuringClaimsDoesNotThrowConcurrentModification() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val t1 = FakeTarget("t1", 10, true)
        val t2 = FakeTarget("t2", 5, true)
        val h1 = reg.registerHandleTarget(t1)
        reg.registerHandleTarget(t2)

        val picked = reg.pickTargetOnDown { target ->
            if (target === t1) {
                reg.unregisterTargetHandle(h1)
                false
            } else {
                true
            }
        }
        assertSame(t2, picked?.target)
        assertEquals(1, reg.targetCount)
    }

    @Test
    fun observerHandlesIndependentAndActiveLookupAccurate() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val obs = "outsideDismiss"
        val h1 = reg.registerHandleObserver(obs)
        val h2 = reg.registerHandleObserver(obs)
        assertEquals(1, reg.observerCount)

        val picked = reg.pickTapObserverOnDown { true }
        assertNotNull(picked)
        assertTrue(reg.isObserverRegistrationActive(picked!!.registrationKey))

        assertFalse("仅关闭两个句柄之一时观察者仍有效", reg.unregisterObserverHandle(h1))
        assertEquals(1, reg.observerCount)
        assertTrue(reg.isObserverRegistrationActive(picked.registrationKey))

        assertTrue("关闭最后一个句柄后观察者彻底注销", reg.unregisterObserverHandle(h2))
        assertEquals(0, reg.observerCount)
        assertFalse(reg.isObserverRegistrationActive(picked.registrationKey))
        assertNull(reg.tapOwner)
    }

    @Test
    fun crossThreadUnregisterRacingWithDownNeverClaimsUnregisteredTarget() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val t = FakeTarget("raceTarget", 10, true)
        val h = reg.registerHandleTarget(t)

        val pickedBeforeUnregister = java.util.concurrent.CountDownLatch(1)
        val unregisterFinished = java.util.concurrent.CountDownLatch(1)
        val bgCancelTarget = java.util.concurrent.atomic.AtomicReference<FakeTarget?>()

        val bg = Thread {
            pickedBeforeUnregister.await(3, java.util.concurrent.TimeUnit.SECONDS)
            bgCancelTarget.set(reg.unregisterTargetHandle(h))
            unregisterFinished.countDown()
        }
        bg.start()

        // 模拟主线程 pickTargetOnDown 返回目标后、锁内认领前，后台线程已完成注销（B1-P1-07）
        val (downTarget, downSilent) = reg.routeGesture(HostGestureOwner.ACTION_DOWN) {
            val candidate = reg.pickTargetOnDown { it.claimHit }
            assertSame(t, candidate?.target)
            pickedBeforeUnregister.countDown()
            assertTrue(unregisterFinished.await(3, java.util.concurrent.TimeUnit.SECONDS))
            candidate
        }

        bg.join(3_000L)
        assertNull("已被后台线程注销的目标绝不得被后续 DOWN 认领（B1-P1-07）", downTarget)
        assertFalse(downSilent)
        assertNull("未成为 owner 时不产生虚假 CANCEL", bgCancelTarget.get())
        assertEquals(0, reg.targetCount)
        assertNull(reg.pickTargetOnDown { true })
        assertEquals(HostTouchRegistry.GesturePhase.IDLE, reg.gesturePhase)
        assertNull(reg.gestureOwner)
    }

    @Test
    fun staleDownCannotReplaceReentrantOwnerOrClaimAfterGateMigration() {
        val reg = HostTouchRegistry<String, String> { 0 }
        reg.registerLegacyTarget("old")
        reg.registerLegacyTarget("new")
        reg.registerLegacyObserver("tap")
        val stale = reg.routeGesture(HostGestureOwner.ACTION_DOWN) {
            val old = reg.pickTargetOnDown { it == "old" }
            reg.routeGesture(HostGestureOwner.ACTION_DOWN) { reg.pickTargetOnDown { it == "new" } }
            val snapshot = CompletableFuture.supplyAsync {
                Triple(reg.targetCount, reg.observerCount, reg.gestureOwner?.target)
            }
            assertEquals(Triple(2, 1, "new"), snapshot.get(3, TimeUnit.SECONDS))
            old
        }
        assertEquals(null to true, stale)
        assertEquals("new", reg.gestureOwner?.target)

        val migrated = reg.routeGesture(HostGestureOwner.ACTION_DOWN) {
            val picked = reg.pickTargetOnDown { true }
            reg.advanceCallbackGeneration()
            picked
        }
        assertEquals(null to true, migrated)
        assertNull(reg.gestureOwner)
    }

    @Test
    fun moveDeliveryErrorAndGateSupersedeKeepDrainingUntilTerminalEvent() {
        val reg = HostTouchRegistry<FakeTarget, String> { it.dynLayer }
        val t = FakeTarget("overlay", 10, true)
        reg.registerHandleTarget(t)

        // DOWN 认领成功
        val (downTarget, _) = reg.routeGesture(HostGestureOwner.ACTION_DOWN) {
            reg.pickTargetOnDown { it.claimHit }
        }
        assertSame(t, downTarget)
        assertEquals(HostTouchRegistry.GesturePhase.OWNED, reg.gesturePhase)

        // MOVE 投递抛异常 -> 非终止事件必须切入 DRAINING 吞尾，绝不归 IDLE 点穿宿主（B1-P1-08）
        reg.onDeliveryError(isTerminal = false)
        assertEquals(HostTouchRegistry.GesturePhase.DRAINING, reg.gesturePhase)
        assertNull(reg.gestureOwner)

        // 闸门替换迁移期间亦必须保留 DRAINING 状态（B1-P1-08）
        reg.onGateSuperseded()
        assertEquals(HostTouchRegistry.GesturePhase.DRAINING, reg.gesturePhase)

        // 后续 MOVE 与 UP 均静默吞掉
        val (moveTarget, moveSilent) = reg.routeGesture(2) { null }
        assertNull(moveTarget)
        assertTrue("MOVE 尾事件必须被吞掉", moveSilent)
        assertEquals(HostTouchRegistry.GesturePhase.DRAINING, reg.gesturePhase)

        val (upTarget, upSilent) = reg.routeGesture(HostGestureOwner.ACTION_UP) { null }
        assertNull(upTarget)
        assertTrue("UP 尾事件必须被吞掉且随后归 IDLE", upSilent)
        assertEquals(HostTouchRegistry.GesturePhase.IDLE, reg.gesturePhase)
    }

    @Test
    fun dynamicLayerGetterReentrantUnregisterDoesNotThrowIndexOutOfBounds() {
        var handleB = 0L
        var unregisteredInGetter = false
        lateinit var reg: HostTouchRegistry<FakeTarget, String>
        val a = FakeTarget("a", 1, claimHit = false)
        val b = FakeTarget("b", 2, claimHit = true)
        val c = FakeTarget("c", 3, claimHit = true)

        reg = HostTouchRegistry { target ->
            if (target === a && a.dynLayer == 99 && !unregisteredInGetter) {
                unregisteredInGetter = true
                // 重入注销另一目标 b，旧实现锁内按索引遍历 targetEntries 会直接抛出 IndexOutOfBoundsException（B1-P1-09）
                reg.unregisterTargetHandle(handleB)
            }
            target.dynLayer
        }
        reg.registerHandleTarget(a)
        handleB = reg.registerHandleTarget(b)
        reg.registerHandleTarget(c)

        // 改变 a 的动态层级以触发重建路径
        a.dynLayer = 99
        val picked = reg.pickTargetOnDown { it.claimHit }
        assertTrue("layer getter 应已触发重入注销", unregisteredInGetter)
        assertSame("未受影响且命中的目标 c 应正常被选中", c, picked?.target)
        assertEquals(2, reg.targetCount)
    }

    @Test
    fun firstRegistrationLayerGetterReentrantRegisterDoesNotWriteDuplicateEntries() {
        // B1-P1-09-R1：首次注册（Legacy 与 Handle）在锁外采样 layer，重入注册同一目标绝不写入重复条目
        var legacyReentered = false
        lateinit var legacyReg: HostTouchRegistry<FakeTarget, String>
        val a = FakeTarget("reentrant-legacy", 12, claimHit = true)
        legacyReg = HostTouchRegistry { target ->
            if (target === a && !legacyReentered) {
                legacyReentered = true
                legacyReg.registerLegacyTarget(a)
            }
            target.dynLayer
        }
        legacyReg.registerLegacyTarget(a)
        assertTrue(legacyReentered)
        assertEquals("Legacy 首次注册重入后目标数必须仍为 1", 1, legacyReg.targetCount)
        assertNull(legacyReg.unregisterLegacyTarget(a))
        assertEquals("单次 Legacy 注销后绝不得残留重复条目", 0, legacyReg.targetCount)

        var handleReentered = false
        var innerHandle = 0L
        lateinit var handleReg: HostTouchRegistry<FakeTarget, String>
        val b = FakeTarget("reentrant-handle", 24, claimHit = true)
        handleReg = HostTouchRegistry { target ->
            if (target === b && !handleReentered) {
                handleReentered = true
                innerHandle = handleReg.registerHandleTarget(b)
            }
            target.dynLayer
        }
        val outerHandle = handleReg.registerHandleTarget(b)
        assertTrue(handleReentered)
        assertTrue(innerHandle > 0L && outerHandle > 0L && innerHandle != outerHandle)
        assertEquals("Handle 首次注册重入后目标数必须仍为 1", 1, handleReg.targetCount)
        assertNull(handleReg.unregisterTargetHandle(outerHandle))
        assertEquals("仅注销外层句柄时内层句柄仍有效", 1, handleReg.targetCount)
        assertNull(handleReg.unregisterTargetHandle(innerHandle))
        assertEquals("全部句柄注销后目标数必须归零", 0, handleReg.targetCount)
    }
}
