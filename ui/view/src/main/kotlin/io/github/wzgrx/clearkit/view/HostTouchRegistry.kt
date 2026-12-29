package io.github.wzgrx.clearkit.view

import java.util.concurrent.atomic.AtomicLong

/**
 * 窗口触摸目标与单击观察者预排序快照注册表（v2.8.0，CK28-03/CK28-04，100% 纯 JVM 可单测）：
 * - 排序成本前移到注册/注销/动态层变更阶段，`ACTION_DOWN` 热路径直接按索引遍历不可变数组，零重复列表分配；
 * - 同层保持后登记者优先（LIFO）语义，与旧版 `HostGateOrder.pick` 100% 行为一致；
 * - 兼容旧版幂等登记（`legacyRegistered`）与新版独立句柄登记（`handleIds`），同一目标在分发列表中只出现一次；
 * - 支持分发期重入增删（无 `ConcurrentModificationException`，已失活条目立即停止接收事件）；
 * - 维护 `IDLE -> OWNED -> DRAINING -> IDLE` 手势状态机，手势中途注销目标时进入 `DRAINING` 吞尾防点穿。
 */
internal class HostTouchRegistry<T : Any, O : Any>(
    private val layerOf: (T) -> Int,
) {
    enum class GesturePhase {
        IDLE,
        OWNED,
        DRAINING,
    }

    class TargetEntry<T : Any>(
        val target: T,
        val orderSeq: Long,
        @Volatile var cachedLayer: Int,
    ) {
        @Volatile
        var active: Boolean = true
        var legacyRegistered: Boolean = false
        val handleIds = LinkedHashSet<Long>()
    }

    class ObserverEntry<O : Any>(
        val observer: O,
        val registrationKey: Long,
    ) {
        @Volatile
        var active: Boolean = true
        var legacyRegistered: Boolean = false
        val handleIds = LinkedHashSet<Long>()
    }

    private val lock = Any()
    private val nextRegistrationId = AtomicLong(0L)
    private var nextOrderSeq = 0L
    private var gestureSequence = 0L

    private val targetEntries = ArrayList<TargetEntry<T>>()
    private val observerEntries = ArrayList<ObserverEntry<O>>()
    private val handleToTarget = HashMap<Long, TargetEntry<T>>()
    private val handleToObserver = HashMap<Long, ObserverEntry<O>>()

    private var sortedTargetSnapshot: Array<TargetEntry<T>> = emptyArray()

    private var observerSnapshot: Array<ObserverEntry<O>> = emptyArray()

    /** 仅测试观测排序重建次数，验证连续 DOWN 路径零重复排序分配。 */
    var rebuildCountForTest: Int = 0
        get() = synchronized(lock) { field }
        private set

    var gesturePhase: GesturePhase = GesturePhase.IDLE
        get() = synchronized(lock) { field }
        private set

    var gestureOwner: TargetEntry<T>? = null
        get() = synchronized(lock) { field }
        private set

    var tapOwner: ObserverEntry<O>? = null
        get() = synchronized(lock) { field }
        private set

    var callbackGeneration: Long = 1L
        get() = synchronized(lock) { field }
        private set

    var tapSequence: Long = 0L
        get() = synchronized(lock) { field }
        private set

    val targetCount: Int get() = synchronized(lock) { targetEntries.size }
    val observerCount: Int get() = synchronized(lock) { observerEntries.size }

    fun isIdleAndEmpty(): Boolean = synchronized(lock) {
        targetEntries.isEmpty() &&
            gesturePhase == GesturePhase.IDLE &&
            gestureOwner == null &&
            observerEntries.isEmpty() &&
            tapOwner == null
    }

    fun isEmptyForUnwrap(hasPendingTapAction: Boolean): Boolean = synchronized(lock) {
        targetEntries.isEmpty() &&
            observerEntries.isEmpty() &&
            gesturePhase == GesturePhase.IDLE &&
            gestureOwner == null &&
            !hasPendingTapAction
    }

    fun advanceCallbackGeneration(): Long = synchronized(lock) {
        ++callbackGeneration
    }

    fun nextTapSequence(): Long = synchronized(lock) {
        ++tapSequence
    }

    fun registerLegacyTarget(target: T) {
        synchronized(lock) {
            val existing = targetEntries.firstOrNull { it.target === target }
            if (existing != null) {
                existing.legacyRegistered = true
                existing.active = true
                return
            }
        }
        // B1-P1-09-R1：锁外采样外部 layer getter，进锁后二次查重写入，杜绝 getter 重入注册写重复条目。
        val layer = safeLayer(target)
        synchronized(lock) {
            val existing = targetEntries.firstOrNull { it.target === target }
            if (existing != null) {
                existing.legacyRegistered = true
                existing.active = true
            } else {
                val entry = TargetEntry(target, ++nextOrderSeq, layer)
                entry.legacyRegistered = true
                targetEntries.add(entry)
                rebuildTargetSnapshotLocked()
            }
        }
    }

    fun registerHandleTarget(target: T): Long {
        val id = nextRegistrationId.incrementAndGet()
        synchronized(lock) {
            val existing = targetEntries.firstOrNull { it.target === target }
            if (existing != null) {
                existing.handleIds.add(id)
                existing.active = true
                handleToTarget[id] = existing
                return id
            }
        }
        // B1-P1-09-R1：锁外采样外部 layer getter，进锁后二次查重写入，杜绝 getter 重入注册写重复条目。
        val layer = safeLayer(target)
        synchronized(lock) {
            val existing = targetEntries.firstOrNull { it.target === target }
            if (existing != null) {
                existing.handleIds.add(id)
                existing.active = true
                handleToTarget[id] = existing
            } else {
                val entry = TargetEntry(target, ++nextOrderSeq, layer)
                entry.handleIds.add(id)
                targetEntries.add(entry)
                handleToTarget[id] = entry
                rebuildTargetSnapshotLocked()
            }
        }
        return id
    }

    fun unregisterLegacyTarget(target: T): T? = synchronized(lock) {
        val entry = targetEntries.firstOrNull { it.target === target } ?: return@synchronized null
        entry.legacyRegistered = false
        if (entry.handleIds.isEmpty()) {
            removeTargetEntryLocked(entry)
        } else {
            null
        }
    }

    /** 原子失效句柄关联目标；若目标已无剩余登记则移除并返回是否正在主导当前手势的目标。 */
    fun unregisterTargetHandle(handleId: Long): T? = synchronized(lock) {
        val entry = handleToTarget.remove(handleId) ?: return@synchronized null
        entry.handleIds.remove(handleId)
        if (!entry.legacyRegistered && entry.handleIds.isEmpty()) {
            removeTargetEntryLocked(entry)
        } else {
            null
        }
    }

    private fun removeTargetEntryLocked(entry: TargetEntry<T>): T? {
        entry.active = false
        targetEntries.remove(entry)
        rebuildTargetSnapshotLocked()
        if (gestureOwner === entry && gesturePhase == GesturePhase.OWNED) {
            gestureOwner = null
            gesturePhase = GesturePhase.DRAINING
            return entry.target
        }
        return null
    }

    fun registerLegacyObserver(observer: O) = synchronized(lock) {
        val existing = observerEntries.firstOrNull { it.observer === observer }
        if (existing != null) {
            existing.legacyRegistered = true
            existing.active = true
        } else {
            val entry = ObserverEntry(observer, nextRegistrationId.incrementAndGet())
            entry.legacyRegistered = true
            observerEntries.add(entry)
            rebuildObserverSnapshotLocked()
        }
    }

    fun registerHandleObserver(observer: O): Long = synchronized(lock) {
        val id = nextRegistrationId.incrementAndGet()
        val existing = observerEntries.firstOrNull { it.observer === observer }
        if (existing != null) {
            existing.handleIds.add(id)
            existing.active = true
            handleToObserver[id] = existing
        } else {
            val entry = ObserverEntry(observer, id)
            entry.handleIds.add(id)
            observerEntries.add(entry)
            handleToObserver[id] = entry
            rebuildObserverSnapshotLocked()
        }
        id
    }

    fun unregisterLegacyObserver(observer: O): Boolean =
        unregisterLegacyObserverReturningKey(observer) != null

    fun unregisterLegacyObserverReturningKey(observer: O): Long? = synchronized(lock) {
        val entry = observerEntries.firstOrNull { it.observer === observer } ?: return@synchronized null
        entry.legacyRegistered = false
        if (entry.handleIds.isEmpty()) {
            removeObserverEntryLocked(entry)
            entry.registrationKey
        } else {
            null
        }
    }

    fun unregisterObserverHandle(handleId: Long): Boolean =
        unregisterObserverHandleReturningKey(handleId) != null

    fun unregisterObserverHandleReturningKey(handleId: Long): Long? = synchronized(lock) {
        val entry = handleToObserver.remove(handleId) ?: return@synchronized null
        entry.handleIds.remove(handleId)
        if (!entry.legacyRegistered && entry.handleIds.isEmpty()) {
            removeObserverEntryLocked(entry)
            entry.registrationKey
        } else {
            null
        }
    }

    private fun removeObserverEntryLocked(entry: ObserverEntry<O>) {
        entry.active = false
        observerEntries.remove(entry)
        if (tapOwner === entry) {
            tapOwner = null
        }
        rebuildObserverSnapshotLocked()
    }

    fun isObserverRegistrationActive(registrationKey: Long): Boolean = synchronized(lock) {
        observerEntries.any { it.active && it.registrationKey == registrationKey }
    }

    /** DOWN 热路径读取预排序快照：仅当动态 `layer` 实际变化时才锁外采样并重建顺序，稳态零列表分配（B1-P1-09）。 */
    fun pickTargetOnDown(claims: (T) -> Boolean): TargetEntry<T>? {
        var snap = synchronized(lock) { sortedTargetSnapshot }
        if (snap.isEmpty()) return null
        var layerChanged = false
        for (i in snap.indices) {
            val e = snap[i]
            if (e.active && safeLayer(e.target) != e.cachedLayer) {
                layerChanged = true
                break
            }
        }
        if (layerChanged) {
            // B1-P1-09：先拷贝不可变条目快照，在锁外读取外部 layer getter，杜绝重入注销触发 IndexOutOfBoundsException
            val entriesCopy = synchronized(lock) { targetEntries.toTypedArray() }
            val updatedLayers = IntArray(entriesCopy.size) { idx ->
                val e = entriesCopy[idx]
                if (e.active) safeLayer(e.target) else e.cachedLayer
            }
            synchronized(lock) {
                for (i in entriesCopy.indices) {
                    val e = entriesCopy[i]
                    if (e.active && targetEntries.any { it === e }) {
                        e.cachedLayer = updatedLayers[i]
                    }
                }
                rebuildTargetSnapshotLocked()
                snap = sortedTargetSnapshot
            }
        }
        for (i in snap.indices) {
            val e = snap[i]
            if (!e.active) continue
            val claimed = try {
                claims(e.target)
            } catch (_: Exception) {
                false
            }
            if (claimed && e.active) {
                return e
            }
        }
        return null
    }

    fun pickTapObserverOnDown(eligible: (O) -> Boolean): ObserverEntry<O>? {
        val sequence: Long
        val generation: Long
        val snap = synchronized(lock) {
            sequence = gestureSequence
            generation = callbackGeneration
            observerSnapshot
        }
        for (i in snap.lastIndex downTo 0) {
            val e = snap[i]
            if (!e.active) continue
            val ok = try {
                eligible(e.observer)
            } catch (_: Exception) {
                false
            }
            if (ok) {
                val committed = synchronized(lock) {
                    if (sequence != gestureSequence || generation != callbackGeneration) return null
                    if (e.active && observerEntries.any { it === e }) {
                        tapOwner = e
                        true
                    } else {
                        false
                    }
                }
                if (committed) return e
            }
        }
        synchronized(lock) {
            if (sequence == gestureSequence && generation == callbackGeneration) tapOwner = null
        }
        return null
    }

    fun takeTapOwner(): ObserverEntry<O>? = synchronized(lock) {
        val cur = tapOwner
        tapOwner = null
        if (cur != null && cur.active) cur else null
    }

    fun clearTapOwner() = synchronized(lock) {
        tapOwner = null
    }

    /**
     * 路由一次手势事件（B1-P1-07 统一同步边界）：
     * 返回 `(targetToDeliver, consumeWithoutDeliver)`。
     * - `ACTION_DOWN` 在锁外执行 `pickOnDown()`，回锁后校验手势序号、闸门世代和在册身份。
     *   过期的 DOWN 静默消费，避免继续交给观察者或宿主；
     * - `OWNED` 期间返回 `(owner.target, false)`；
     * - 手势中途 owner 被移除后处于 `DRAINING`，返回 `(null, true)` 吞掉尾事件直至 UP/CANCEL；
     * - 否则返回 `(null, false)` 交还宿主或观察者。
     */
    fun routeGesture(actionMasked: Int, pickOnDown: () -> TargetEntry<T>?): Pair<T?, Boolean> {
        if (actionMasked == HostGestureOwner.ACTION_DOWN) {
            val generation: Long
            val sequence = synchronized(lock) {
                gestureOwner = null
                gesturePhase = GesturePhase.IDLE
                tapOwner = null
                generation = callbackGeneration
                ++gestureSequence
            }
            val picked = pickOnDown()
            return synchronized(lock) {
                if (sequence != gestureSequence || generation != callbackGeneration) {
                    return@synchronized null to true
                }
                if (picked != null && picked.active && targetEntries.any { it === picked }) {
                    gestureOwner = picked
                    gesturePhase = GesturePhase.OWNED
                    picked.target to false
                } else {
                    null to false
                }
            }
        }
        val isTerminal = actionMasked == HostGestureOwner.ACTION_UP || actionMasked == HostGestureOwner.ACTION_CANCEL
        return synchronized(lock) {
            if (isTerminal) gestureSequence++
            when (gesturePhase) {
                GesturePhase.IDLE -> null to false
                GesturePhase.DRAINING -> {
                    if (isTerminal) {
                        gesturePhase = GesturePhase.IDLE
                    }
                    null to true
                }
                GesturePhase.OWNED -> {
                    val cur = gestureOwner
                    if (cur == null || !cur.active) {
                        gestureOwner = null
                        gesturePhase = if (isTerminal) GesturePhase.IDLE else GesturePhase.DRAINING
                        null to true
                    } else {
                        if (isTerminal) {
                            gestureOwner = null
                            gesturePhase = GesturePhase.IDLE
                        }
                        cur.target to false
                    }
                }
            }
        }
    }

    /** B1-P1-08：目标投递异常时，非终止事件转入 DRAINING 吞尾防点穿宿主，仅终止事件归 IDLE。 */
    fun onDeliveryError(isTerminal: Boolean) = synchronized(lock) {
        gestureSequence++
        gestureOwner = null
        gesturePhase = if (isTerminal) GesturePhase.IDLE else GesturePhase.DRAINING
        tapOwner = null
    }

    /** B1-P1-08：闸门被外层替换迁移时保留共享吞尾保护，绝不提前归 IDLE 放行尾事件给宿主。 */
    fun onGateSuperseded() = synchronized(lock) {
        gestureSequence++
        if (gesturePhase == GesturePhase.OWNED) {
            gestureOwner = null
            gesturePhase = GesturePhase.DRAINING
        }
        tapOwner = null
    }

    fun resetGestureOnError(isTerminal: Boolean = false) = onDeliveryError(isTerminal)

    fun clearAll() = synchronized(lock) {
        for (i in targetEntries.indices) targetEntries[i].active = false
        for (i in observerEntries.indices) observerEntries[i].active = false
        targetEntries.clear()
        observerEntries.clear()
        handleToTarget.clear()
        handleToObserver.clear()
        sortedTargetSnapshot = emptyArray()
        observerSnapshot = emptyArray()
        gestureOwner = null
        gesturePhase = GesturePhase.IDLE
        tapOwner = null
        callbackGeneration++
    }

    @Suppress("UNCHECKED_CAST")
    private fun rebuildTargetSnapshotLocked() {
        if (targetEntries.isEmpty()) {
            sortedTargetSnapshot = emptyArray()
            return
        }
        val sorted = ArrayList(targetEntries)
        sorted.sortWith { a, b ->
            val cmpLayer = b.cachedLayer.compareTo(a.cachedLayer)
            if (cmpLayer != 0) cmpLayer else b.orderSeq.compareTo(a.orderSeq)
        }
        val arr = Array<TargetEntry<Any>>(sorted.size) { idx -> sorted[idx] as TargetEntry<Any> }
        sortedTargetSnapshot = arr as Array<TargetEntry<T>>
        rebuildCountForTest++
    }

    @Suppress("UNCHECKED_CAST")
    private fun rebuildObserverSnapshotLocked() {
        if (observerEntries.isEmpty()) {
            observerSnapshot = emptyArray()
            return
        }
        val arr = Array<ObserverEntry<Any>>(observerEntries.size) { idx -> observerEntries[idx] as ObserverEntry<Any> }
        observerSnapshot = arr as Array<ObserverEntry<O>>
    }

    private fun safeLayer(target: T): Int = try {
        layerOf(target)
    } catch (_: Exception) {
        0
    }
}
