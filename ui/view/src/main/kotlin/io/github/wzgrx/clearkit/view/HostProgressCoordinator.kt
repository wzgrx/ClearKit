package io.github.wzgrx.clearkit.view

/**
 * 顶部进度胶囊请求侧与主线程显示侧协调器（v2.8.0，CK28-01，100% 纯 JVM 可单测）：
 * - 严格分离请求所有权（锁内仅维护不可变快照与状态迁移）与主线程显示侧（View 挂载/更新/销毁全在锁外执行）；
 * - 分配严格非零递增 `tokenId`，确保公开构造的 `ProgressToken(0L)` 永不误匹配空槽位；
 * - 每个活动槽位最多排队一个主线程合并提交任务，连续高频更新自动折叠为最新快照；
 * - 支持多窗口（按槽位键）隔离与旧入口 `HostToast.progress()` 的全局单进度兼容；
 * - 创建失败或异步 `hideProgress(null)` 均精确核对 `(tokenId, generation, holderId)`，杜绝残留胶囊与误伤新进度。
 */
internal class HostProgressCoordinator<SlotKey : Any> {
    enum class RequestState {
        NEW,
        RESERVED,
        DISPLAYED,
        SUPERSEDED,
        FAILED,
        CLOSED,
    }

    data class Snapshot(
        val label: String,
        val fraction: Float,
        val colors: ClearViewColors,
        val tone: HostToastTone,
        val onTap: (() -> Unit)?,
        val sequence: Long,
    )

    data class DisplayIdentity<SlotKey : Any>(
        val slotKey: SlotKey,
        val tokenId: Long,
        val generation: Long,
        val holderId: Long,
        val decorId: Int,
    )

    data class ReserveResult<SlotKey : Any>(
        val token: ProgressToken,
        val generation: Long,
        val shouldScheduleFlush: Boolean,
        val supersededLegacySlot: SlotKey?,
        val shouldScheduleLegacyClose: Boolean,
    )

    data class ForceCloseCapture<SlotKey : Any>(
        val slotKey: SlotKey,
        val tokenId: Long,
        val generation: Long,
        val shouldScheduleFlush: Boolean,
    )

    sealed class FlushPlan<SlotKey : Any> {
        data class Apply<SlotKey : Any>(
            val slotKey: SlotKey,
            val tokenId: Long,
            val generation: Long,
            val snapshot: Snapshot,
            val existingDisplay: DisplayIdentity<SlotKey>?,
        ) : FlushPlan<SlotKey>()

        data class Close<SlotKey : Any>(
            val display: DisplayIdentity<SlotKey>,
        ) : FlushPlan<SlotKey>()

        class Noop<SlotKey : Any> : FlushPlan<SlotKey>()
    }

    private class RequestRecord<SlotKey : Any>(
        val slotKey: SlotKey,
        val tokenId: Long,
        val generation: Long,
        val isLegacyGlobal: Boolean,
        var state: RequestState,
        var latestSnapshot: Snapshot,
        var updateSequence: Long,
    ) {
        fun isLive(): Boolean = state == RequestState.RESERVED || state == RequestState.DISPLAYED
    }

    private class SlotRecord<SlotKey : Any>(
        val slotKey: SlotKey,
        var activeRequest: RequestRecord<SlotKey>? = null,
        var displayed: DisplayIdentity<SlotKey>? = null,
        var pendingFlush: Any? = null,
        var flushing: Boolean = false,
        var dirtyWhileFlushing: Boolean = false,
    )

    private val lock = Any()
    private var nextTokenId = 0L
    private var nextGeneration = 0L
    private var nextHolderId = 0L
    private val slots = HashMap<SlotKey, SlotRecord<SlotKey>>()
    private val requestsByToken = HashMap<Long, RequestRecord<SlotKey>>()
    private var activeLegacyTokenId = 0L

    fun nextHolderIdentity(): Long = synchronized(lock) {
        check(nextHolderId < Long.MAX_VALUE) { "进度显示对象编号已耗尽" }
        ++nextHolderId
    }

    fun reserve(
        slotKey: SlotKey,
        label: String,
        fraction: Float,
        colors: ClearViewColors,
        tone: HostToastTone,
        onTap: (() -> Unit)?,
        isLegacyGlobal: Boolean,
    ): ReserveResult<SlotKey> = synchronized(lock) {
        check(nextTokenId < Long.MAX_VALUE && nextGeneration < Long.MAX_VALUE) { "进度令牌或世代编号已耗尽" }
        val tokenId = ++nextTokenId
        val generation = ++nextGeneration
        val slot = slots.getOrPut(slotKey) { SlotRecord(slotKey) }

        var supersededLegacySlot: SlotKey? = null
        var shouldScheduleLegacyClose = false

        // 若是旧全局入口，先接管跨窗口的上一条旧全局请求
        if (isLegacyGlobal && activeLegacyTokenId != 0L) {
            val prevLegacy = requestsByToken.remove(activeLegacyTokenId)
            if (prevLegacy != null && prevLegacy.isLive()) {
                prevLegacy.state = RequestState.SUPERSEDED
                val prevSlot = slots[prevLegacy.slotKey]
                if (prevSlot != null && prevSlot.activeRequest === prevLegacy) {
                    prevSlot.activeRequest = null
                    if (prevLegacy.slotKey != slotKey && prevSlot.displayed != null && markNeedsFlushLocked(prevSlot)) {
                        supersededLegacySlot = prevLegacy.slotKey
                        shouldScheduleLegacyClose = true
                    } else if (prevLegacy.slotKey != slotKey && prevSlot.displayed == null) {
                        pruneSlotLocked(prevLegacy.slotKey)
                    }
                }
            }
        }

        // 同窗口槽位内无论新旧入口共享显示仲裁，旧请求立即失效
        val prevInSlot = slot.activeRequest
        if (prevInSlot != null && prevInSlot.isLive()) {
            prevInSlot.state = RequestState.SUPERSEDED
            requestsByToken.remove(prevInSlot.tokenId)
            if (activeLegacyTokenId == prevInSlot.tokenId) {
                activeLegacyTokenId = 0L
            }
        }

        val snap = Snapshot(
            label = label,
            fraction = normalizeFraction(fraction),
            colors = colors,
            tone = tone,
            onTap = onTap,
            sequence = 1L,
        )
        val record = RequestRecord(
            slotKey = slotKey,
            tokenId = tokenId,
            generation = generation,
            isLegacyGlobal = isLegacyGlobal,
            state = RequestState.RESERVED,
            latestSnapshot = snap,
            updateSequence = 1L,
        )
        slot.activeRequest = record
        requestsByToken[tokenId] = record
        if (isLegacyGlobal) {
            activeLegacyTokenId = tokenId
        }

        val scheduleFlush = markNeedsFlushLocked(slot)
        ReserveResult(
            token = ProgressToken(tokenId),
            generation = generation,
            shouldScheduleFlush = scheduleFlush,
            supersededLegacySlot = supersededLegacySlot,
            shouldScheduleLegacyClose = shouldScheduleLegacyClose,
        )
    }

    /** 更新已有活跃令牌的最新快照；返回 `(accepted, slotKey, shouldScheduleFlush)`。 */
    fun update(
        token: ProgressToken,
        label: String,
        fraction: Float,
        colors: ClearViewColors? = null,
        tone: HostToastTone? = null,
        onTapOverride: (() -> Unit)? = null,
        replaceOnTap: Boolean = false,
    ): Triple<Boolean, SlotKey?, Boolean> = synchronized(lock) {
        if (token.id <= 0L) return@synchronized Triple(false, null, false)
        val record = requestsByToken[token.id] ?: return@synchronized Triple(false, null, false)
        if (!record.isLive()) return@synchronized Triple(false, null, false)
        val slot = slots[record.slotKey] ?: return@synchronized Triple(false, null, false)
        if (slot.activeRequest !== record) return@synchronized Triple(false, null, false)

        val prev = record.latestSnapshot
        check(record.updateSequence < Long.MAX_VALUE) { "进度更新序号已耗尽" }
        val nextSeq = ++record.updateSequence
        record.latestSnapshot = Snapshot(
            label = label,
            fraction = normalizeFraction(fraction),
            colors = colors ?: prev.colors,
            tone = tone ?: prev.tone,
            onTap = if (replaceOnTap) onTapOverride else prev.onTap,
            sequence = nextSeq,
        )
        val scheduleFlush = markNeedsFlushLocked(slot)
        Triple(true, record.slotKey, scheduleFlush)
    }

    fun isTokenActive(token: ProgressToken): Boolean = synchronized(lock) {
        if (token.id <= 0L) return@synchronized false
        val rec = requestsByToken[token.id] ?: return@synchronized false
        rec.isLive() && slots[rec.slotKey]?.activeRequest === rec
    }

    fun stateOf(token: ProgressToken): RequestState? = synchronized(lock) {
        if (token.id <= 0L) return@synchronized null
        requestsByToken[token.id]?.state
    }

    /** 在锁外投递。失败时只撤销本次调度，同一请求后续的刷新也有独立身份。 */
    fun postFlush(slotKey: SlotKey, post: () -> Boolean): Boolean {
        val pending = synchronized(lock) { slots[slotKey]?.pendingFlush } ?: return false
        var accepted = false
        try {
            accepted = post()
            return accepted
        } finally {
            if (!accepted) synchronized(lock) {
                val slot = slots[slotKey]
                if (slot != null && slot.pendingFlush === pending) {
                    slot.pendingFlush = null
                    pruneSlotLocked(slotKey)
                }
            }
        }
    }

    /** 主线程开始执行某槽位的合并提交（兼容单测单步调用）：取出当前待应用的最新快照或待关闭的旧显示对象。 */
    fun beginFlush(slotKey: SlotKey): FlushPlan<SlotKey> = synchronized(lock) {
        val slot = slots[slotKey] ?: return@synchronized FlushPlan.Noop()
        slot.pendingFlush = null
        createFlushPlanLocked(slotKey, slot, pruneImmediately = true)
    }

    /**
     * 主线程开启带重入保护的合并提交会话（B1-P1-03）：
     * - 若同槽位正在执行挂载/更新，记录 `dirtyWhileFlushing = true` 并返回 `null`，彻底杜绝 `decor.addView` 期间递归双挂载；
     * - 调用方必须在 `finally` 中配对调用 [endFlushSession]，以清理状态并在期间有新变更时触发下一次提交。
     */
    fun beginFlushSession(slotKey: SlotKey): FlushPlan<SlotKey>? = synchronized(lock) {
        val slot = slots[slotKey] ?: return@synchronized FlushPlan.Noop()
        if (slot.flushing) {
            slot.dirtyWhileFlushing = true
            return@synchronized null
        }
        slot.pendingFlush = null
        slot.flushing = true
        slot.dirtyWhileFlushing = false
        createFlushPlanLocked(slotKey, slot, pruneImmediately = false)
    }

    /** 结束主线程合并提交会话；若会话期间发生重入变更返回 `true` 通知调用方继续刷新。 */
    fun endFlushSession(slotKey: SlotKey): Boolean = synchronized(lock) {
        val slot = slots[slotKey] ?: return@synchronized false
        slot.flushing = false
        if (slot.dirtyWhileFlushing) {
            slot.dirtyWhileFlushing = false
            return@synchronized markNeedsFlushLocked(slot)
        }
        pruneSlotLocked(slotKey)
        false
    }

    private fun createFlushPlanLocked(
        slotKey: SlotKey,
        slot: SlotRecord<SlotKey>,
        pruneImmediately: Boolean,
    ): FlushPlan<SlotKey> {
        val active = slot.activeRequest
        return if (active != null && active.isLive()) {
            FlushPlan.Apply(
                slotKey = slotKey,
                tokenId = active.tokenId,
                generation = active.generation,
                snapshot = active.latestSnapshot,
                existingDisplay = slot.displayed,
            )
        } else {
            val existing = slot.displayed
            if (existing != null) {
                slot.displayed = null
                if (pruneImmediately) pruneSlotLocked(slotKey)
                FlushPlan.Close(existing)
            } else {
                if (pruneImmediately) pruneSlotLocked(slotKey)
                FlushPlan.Noop()
            }
        }
    }

    /** 主线程成功挂载或原地复用 View 后登记显示身份；若期间已被接管/关闭返回 `false` 以便立即回滚。 */
    fun commitDisplayed(
        slotKey: SlotKey,
        tokenId: Long,
        generation: Long,
        holderId: Long,
        decorId: Int,
    ): Boolean = synchronized(lock) {
        val slot = slots[slotKey] ?: return@synchronized false
        val active = slot.activeRequest
        if (active == null || !active.isLive() || active.tokenId != tokenId || active.generation != generation) {
            return@synchronized false
        }
        active.state = RequestState.DISPLAYED
        slot.displayed = DisplayIdentity(
            slotKey = slotKey,
            tokenId = tokenId,
            generation = generation,
            holderId = holderId,
            decorId = decorId,
        )
        true
    }

    /**
     * 主线程创建或挂载失败：
     * 仅在 `(tokenId, generation)` 仍匹配当前请求时标记 `FAILED`，
     * 同时一并取出此前可能已被接管但尚未销毁的旧显示对象交由主线程立即清理，杜绝失主胶囊残留。
     */
    fun markMountFailed(
        slotKey: SlotKey,
        tokenId: Long,
        generation: Long,
    ): DisplayIdentity<SlotKey>? = synchronized(lock) {
        val slot = slots[slotKey] ?: return@synchronized null
        val active = slot.activeRequest
        if (active != null && active.tokenId == tokenId && active.generation == generation) {
            active.state = RequestState.FAILED
            slot.activeRequest = null
            requestsByToken.remove(tokenId)
            if (activeLegacyTokenId == tokenId) {
                activeLegacyTokenId = 0L
            }
            val orphaned = slot.displayed
            slot.displayed = null
            pruneSlotLocked(slotKey)
            return@synchronized orphaned
        }
        null
    }

    /** 精准关闭指定令牌；返回 `(accepted, slotKey, shouldScheduleFlush)`。 */
    fun closeByToken(token: ProgressToken): Triple<Boolean, SlotKey?, Boolean> = synchronized(lock) {
        if (token.id <= 0L) return@synchronized Triple(false, null, false)
        val record = requestsByToken.remove(token.id)
        if (record != null) {
            val wasLive = record.isLive()
            record.state = RequestState.CLOSED
            if (activeLegacyTokenId == token.id) {
                activeLegacyTokenId = 0L
            }
            val slot = slots[record.slotKey]
            if (slot != null && slot.activeRequest === record) {
                slot.activeRequest = null
                val needFlush = slot.displayed != null && markNeedsFlushLocked(slot)
                if (slot.displayed == null) pruneSlotLocked(record.slotKey)
                return@synchronized Triple(wasLive, record.slotKey, needFlush)
            }
            return@synchronized Triple(wasLive, record.slotKey, false)
        }
        // 兜底检查是否仍有残留显示对象匹配该 tokenId
        for (slot in slots.values) {
            if (slot.displayed?.tokenId == token.id && slot.activeRequest == null) {
                val needFlush = markNeedsFlushLocked(slot)
                return@synchronized Triple(true, slot.slotKey, needFlush)
            }
        }
        Triple(false, null, false)
    }

    /**
     * 捕获旧入口 `hideProgress(null)` 调用瞬间的全局旧所有权：
     * 仅关闭被捕获的旧请求/世代，绝不误关在排队期间新创建的进度任务；
     * 统一通过合并提交路径消费调度标记（B1-P1-02），避免残留标记卡死后续进度。
     */
    fun captureForceCloseLegacy(): ForceCloseCapture<SlotKey>? = synchronized(lock) {
        val legacyId = activeLegacyTokenId
        if (legacyId == 0L) return@synchronized null
        activeLegacyTokenId = 0L
        val record = requestsByToken.remove(legacyId) ?: return@synchronized null
        record.state = RequestState.CLOSED
        val slot = slots[record.slotKey]
        if (slot != null && slot.activeRequest === record) {
            slot.activeRequest = null
        }
        val needFlush = slot != null && slot.displayed != null && markNeedsFlushLocked(slot)
        if (slot != null && slot.displayed == null) {
            pruneSlotLocked(record.slotKey)
        }
        ForceCloseCapture(
            slotKey = record.slotKey,
            tokenId = record.tokenId,
            generation = record.generation,
            shouldScheduleFlush = needFlush,
        )
    }

    /** 校验某待关闭目标是否精确匹配某次强制关闭捕获（防止复用的 View 被旧关闭任务误删）。 */
    fun matchesDisplay(
        display: DisplayIdentity<SlotKey>?,
        tokenId: Long,
        generation: Long,
        holderId: Long,
    ): Boolean = display != null &&
        display.tokenId == tokenId &&
        display.generation == generation &&
        display.holderId == holderId

    /** 外部 `removeView()` 离窗通知：严格核对 `(tokenId, generation, holderId)` 完整身份后幂等释放显示侧与对应令牌（B1-P1-03）。 */
    fun onExternalDetach(
        slotKey: SlotKey,
        tokenId: Long,
        generation: Long,
        holderId: Long,
    ): Boolean = synchronized(lock) {
        val slot = slots[slotKey] ?: return@synchronized false
        val disp = slot.displayed
        val displayMatched = disp != null &&
            disp.tokenId == tokenId &&
            disp.generation == generation &&
            disp.holderId == holderId
        if (!displayMatched) {
            return@synchronized false
        }
        slot.displayed = null
        val active = slot.activeRequest
        if (active != null && active.tokenId == tokenId && active.generation == generation) {
            active.state = RequestState.CLOSED
            slot.activeRequest = null
            requestsByToken.remove(tokenId)
            if (activeLegacyTokenId == tokenId) {
                activeLegacyTokenId = 0L
            }
        }
        pruneSlotLocked(slotKey)
        true
    }

    fun hasDisplayed(slotKey: SlotKey): Boolean = synchronized(lock) {
        slots[slotKey]?.displayed != null
    }

    fun displayedTokenId(slotKey: SlotKey): Long = synchronized(lock) {
        slots[slotKey]?.displayed?.tokenId ?: 0L
    }

    fun activeSlotCount(): Int = synchronized(lock) { slots.size }

    fun reset() = synchronized(lock) {
        // 旧令牌和离窗回调可能仍在队列中，身份编号不可复用。
        slots.clear()
        requestsByToken.clear()
        activeLegacyTokenId = 0L
    }

    private fun markNeedsFlushLocked(slot: SlotRecord<SlotKey>): Boolean {
        if (slot.flushing) {
            slot.dirtyWhileFlushing = true
            return false
        }
        if (slot.pendingFlush != null) return false
        slot.pendingFlush = Any()
        return true
    }

    private fun pruneSlotLocked(slotKey: SlotKey) {
        val slot = slots[slotKey] ?: return
        if (slot.activeRequest == null &&
            slot.displayed == null &&
            slot.pendingFlush == null &&
            !slot.flushing &&
            !slot.dirtyWhileFlushing
        ) {
            slots.remove(slotKey)
        }
    }

    companion object {
        fun normalizeFraction(fraction: Float): Float =
            if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
    }
}
