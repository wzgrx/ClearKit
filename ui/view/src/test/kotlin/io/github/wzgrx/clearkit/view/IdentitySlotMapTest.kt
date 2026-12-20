package io.github.wzgrx.clearkit.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentitySlotMapTest {
    private data class Window(val id: Int = 1)

    @Test
    fun equalObjectsWithIdenticalHashesKeepIndependentProgress() {
        val windows = List(64) { Window() }
        val map = IdentitySlotMap<Window>()
        val coordinator = HostProgressCoordinator<Long>()
        val colors = clearViewColors(ViewAccent.Teal, false)
        val tokens = windows.mapIndexed { index, window ->
            val key = map.keyFor(window)
            assertEquals(index + 1L, key)
            coordinator.reserve(key, "任务", 0f, colors, HostToastTone.INFO, null, false).token
        }
        coordinator.closeByToken(tokens.first())
        assertFalse(coordinator.isTokenActive(tokens.first()))
        assertTrue(tokens.drop(1).all(coordinator::isTokenActive))
        windows.forEachIndexed { index, window ->
            assertEquals(index + 1L, map.keyFor(window))
            assertSame(window, map.resolve(index + 1L))
        }
    }

    @Test
    fun queuedRequestCannotMountOrCloseNewWindowAfterSlotReuse() {
        val map = IdentitySlotMap<Window>(maxSlot = 1)
        val coordinator = HostProgressCoordinator<Long>()
        val colors = clearViewColors(ViewAccent.Teal, false)
        val oldKey = map.keyFor(Window())
        val old = coordinator.reserve(oldKey, "原窗口", 0f, colors, HostToastTone.INFO, null, false)
        assertTrue(old.shouldScheduleFlush)

        // 主线程还没消费旧请求时，原窗口被回收，新窗口复用唯一的短槽号。
        requireNotNull(map[1]).clear()
        val replacement = Window()
        val newKey = map.keyFor(replacement)
        assertEquals(1, map.slotFor(replacement))
        assertTrue(newKey > oldKey)
        assertNull(map.resolve(0L))
        assertNull(map.resolve(oldKey))
        val current = coordinator.reserve(newKey, "新窗口", 0f, colors, HostToastTone.INFO, null, false)
        assertTrue(current.shouldScheduleFlush)
        val fresh = coordinator.beginFlush(newKey) as HostProgressCoordinator.FlushPlan.Apply
        assertSame(replacement, map.resolve(fresh.slotKey))
        val holder = coordinator.nextHolderIdentity()
        assertTrue(coordinator.commitDisplayed(newKey, fresh.tokenId, fresh.generation, holder, 1))

        val late = coordinator.beginFlush(oldKey) as HostProgressCoordinator.FlushPlan.Apply
        assertNull(map.resolve(late.slotKey))
        assertNull(coordinator.markMountFailed(late.slotKey, late.tokenId, late.generation))
        assertFalse(coordinator.isTokenActive(old.token))
        assertTrue(coordinator.isTokenActive(current.token))
        assertEquals(current.token.id, coordinator.displayedTokenId(newKey))
        assertEquals(1, coordinator.activeSlotCount())
    }

    @Test
    fun collectedReferencesArePrunedAndWrapSkipsZeroAndLiveSlots() {
        val map = IdentitySlotMap<Window>(maxSlot = 3)
        val first = Window()
        val third = Window()
        assertEquals(1, map.slotFor(first))
        val dead = map.slotFor(Window())
        // 模拟 GC 清除弱引用，避免依赖 System.gc() 的执行时机。
        requireNotNull(map[dead]).clear()
        assertEquals(3, map.slotFor(third))
        assertNull(map[dead])
        val replacement = Window()
        assertEquals(dead, map.slotFor(replacement))
        assertEquals(5L, map.keyFor(replacement))
        assertNull(map.resolve(dead.toLong()))
        assertSame(replacement, map.resolve(5L))
        assertNull(map[0])
        assertSame(first, map[1]?.get())
        assertSame(third, map[3]?.get())
        map.clear()
        assertTrue(map.keyFor(first) > 5L)
        assertNull(map.resolve(1L))
    }
}
