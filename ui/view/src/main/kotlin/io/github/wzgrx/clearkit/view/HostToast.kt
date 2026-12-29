package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/** 宿主提示条 / 徽标 / 提示框语义色调（与 Compose 端语义色 100% 对齐）。 */
enum class HostToastTone {
    INFO,
    OK,
    WARN,
    DANGER,
}

/**
 * 顶部进度胶囊所有权令牌（v2.5.0）：
 * 由 [HostToast.progress] 同步返回并支持传入更新；调用 [HostToast.hideProgress] 时传入该令牌，
 * 只有令牌匹配当前活跃胶囊时才会收起，彻底防止旧异步任务收尾误关新任务进度条。
 */
data class ProgressToken(val id: Long)

/** 宿主提示队列与去重纯状态机（可 JVM 单测）：支持去重续期、有界排队与精准撤回。 */
internal class HostToastQueue<T>(private val maxQueueSize: Int = 6) {
    data class Entry<T>(val message: String, val detail: String?, val action: String?, val payload: T)

    private val queue = ArrayDeque<Entry<T>>()
    var current: Entry<T>? = null
        private set

    val pendingCount: Int get() = queue.size

    enum class Outcome { SHOW_NOW, REFRESH_CURRENT, ENQUEUED }

    fun offer(
        message: String,
        detail: String?,
        action: String?,
        payload: T,
        enqueue: Boolean,
        preserveQueue: Boolean = false,
        currentClosing: Boolean = false,
    ): Outcome {
        if (preserveQueue) return Outcome.SHOW_NOW
        val active = current
        if (!currentClosing && active != null && active.message == message && active.detail == detail && active.action == action) {
            current = Entry(message, detail, action, payload)
            return Outcome.REFRESH_CURRENT
        }
        val entry = Entry(message, detail, action, payload)
        if (!enqueue || active == null) {
            queue.clear()
            current = entry
            return Outcome.SHOW_NOW
        }
        if (queue.lastOrNull()?.let { it.message == message && it.detail == detail && it.action == action } != true) {
            val cap = maxQueueSize.coerceAtLeast(1)
            while (queue.size >= cap) queue.removeFirst()
            queue.addLast(entry)
        }
        return Outcome.ENQUEUED
    }

    fun onDismissed(): Entry<T>? {
        current = if (queue.isEmpty()) null else queue.removeFirst()
        return current
    }

    fun dispatchNext(tryShow: (Entry<T>) -> Boolean) {
        while (true) {
            val next = onDismissed() ?: return
            if (tryShow(next)) return
        }
    }

    fun removeByMessage(message: String): Boolean {
        queue.removeAll { it.message == message }
        return current?.message == message
    }

    fun clear() {
        queue.clear()
        current = null
    }
}

/**
 * 调用方持锁访问。短槽号仅用于表内寻址，排队和挂载使用每次分配唯一的 Long 键。
 * 即使旧弱引用被清除、同一个槽号已分给新窗口，旧键也只能查到空值。
 */
internal class IdentitySlotMap<T : Any>(private val maxSlot: Int = Int.MAX_VALUE) {
    private class Entry<T : Any>(val key: Long, ref: T) : WeakReference<T>(ref)

    private val refs = HashMap<Int, Entry<T>>()
    private var lastKey = 0L

    private fun indexOf(key: Long): Int = ((key - 1L) % maxSlot).toInt() + 1

    internal fun keyFor(ref: T): Long {
        var existing: Long? = null
        val entries = refs.entries.iterator()
        while (entries.hasNext()) {
            val entry = entries.next().value
            val current = entry.get()
            if (current == null) entries.remove()
            else if (current === ref) existing = entry.key
        }
        if (existing != null) return existing

        check(refs.size < maxSlot) { "进度槽位已用尽" }
        var slot: Int
        do {
            check(lastKey < Long.MAX_VALUE) { "进度槽位世代已用尽" }
            slot = indexOf(++lastKey)
        } while (slot in refs)
        refs[slot] = Entry(lastKey, ref)
        return lastKey
    }

    internal fun resolve(key: Long): T? {
        if (key <= 0L) return null
        val entry = refs[indexOf(key)] ?: return null
        return if (entry.key == key) entry.get() else null
    }

    fun slotFor(ref: T): Int = indexOf(keyFor(ref))

    operator fun get(slot: Int): WeakReference<T>? = refs[slot]

    fun clear() {
        refs.clear()
    }
}

/**
 * 宿主进程零依赖悬浮提示与进度胶囊（v2.8.0，CK28-01/CK28-08/CK28-14 强化版）：
 * - 全入口内置主线程合并提交，可在任意后台 Hook / IO 线程安全调用；
 * - 新增 [openProgress] 返回 Activity 维度隔离的 [ProgressTokenOwner]，支持 `Closeable` 自动释放；
 * - 请求侧所有权与主线程显示侧严格分离，创建失败自动回收被接管的旧胶囊，强制关闭精确捕获目标世代；
 * - 进度胶囊依据窗口安全宽度自适应折行（最多 2 行），仅在有 `onTap` 时暴露 48dp 可点击语义并避免 TalkBack 重复朗读；
 * - 外观未变时原地复用圆角背景与点击监听，消除高频更新热路径冗余分配。
 */
object HostToast {
    private val main = Handler(Looper.getMainLooper())
    private val coordinator = HostProgressCoordinator<Long>()
    private val slotActivityRefs = IdentitySlotMap<Activity>()
    private val slotDisplayHolders = HashMap<Long, WeakReference<ProgressHolder>>()
    private val activityMapLock = Any()
    private var activeSnack: WeakReference<SnackHolder>? = null

    private const val TEST_GLOBAL_SLOT = 0L

    private data class QueuedToast(
        val activityRef: WeakReference<Activity>,
        val colors: ClearViewColors,
        val durationMs: Long,
        val top: Boolean,
        val tone: HostToastTone,
        val onAction: (() -> Unit)?,
    )

    private fun slotKeyFor(activity: Activity): Long = synchronized(activityMapLock) {
        slotActivityRefs.keyFor(activity)
    }

    private fun activityForSlot(slotKey: Long): Activity? = synchronized(activityMapLock) {
        slotActivityRefs.resolve(slotKey)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.getMainLooper() != null && Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            main.post(block)
        }
    }

    private fun scheduleProgressFlush(slotKey: Long) {
        if (Looper.getMainLooper() != null && Looper.myLooper() == Looper.getMainLooper()) {
            flushProgressSlotOnMain(slotKey)
        } else {
            coordinator.postFlush(slotKey) {
                main.post { flushProgressSlotOnMain(slotKey) }
            }
        }
    }

    internal fun safeAddDeadline(nowMs: Long, delayMs: Long): Long {
        val clampedDelay = delayMs.coerceIn(0L, HostToastTiming.MAX_DURATION_MS)
        return if (nowMs > Long.MAX_VALUE - clampedDelay) Long.MAX_VALUE else nowMs + clampedDelay
    }

    /** 兼容既有单测：分配或校验旧全局入口进度令牌所有权（委托给新协调器，拒绝 `ProgressToken(0L)`）。 */
    internal fun claimProgressRequest(token: ProgressToken?): Pair<ProgressToken, Boolean> {
        val colors = clearViewColors(ViewAccent.Teal, dark = false)
        return if (token == null) {
            val res = coordinator.reserve(
                slotKey = TEST_GLOBAL_SLOT,
                label = "",
                fraction = 0f,
                colors = colors,
                tone = HostToastTone.INFO,
                onTap = null,
                isLegacyGlobal = true,
            )
            res.token to true
        } else {
            val (accepted, _, _) = coordinator.update(token = token, label = "", fraction = 0f)
            token to accepted
        }
    }

    /** 主线程应用前核验令牌是否仍为当前活跃所有者（拒绝 `ProgressToken(0L)`）。 */
    internal fun isProgressTokenActive(token: ProgressToken): Boolean = coordinator.isTokenActive(token)

    /** 释放进度令牌所有权；传 `null` 仅捕获释放当前旧全局入口令牌，传入具体令牌仅在匹配活跃者时释放。 */
    internal fun releaseProgressToken(token: ProgressToken?): Boolean = if (token == null) {
        coordinator.captureForceCloseLegacy() != null
    } else {
        coordinator.closeByToken(token).first
    }

    internal fun resetProgressStateForTest() {
        coordinator.reset()
        synchronized(activityMapLock) {
            slotActivityRefs.clear()
        }
        slotDisplayHolders.clear()
    }

    /** 计算进度胶囊在指定 Decor 宽度与边距下的标签最大可用宽度（纯函数，可 JVM 单测，CK28-08）。 */
    internal fun computeProgressLabelMaxWidthPx(
        decorWidthPx: Int,
        safeLeftPx: Int,
        safeRightPx: Int,
        outerMarginPx: Int,
        ringWidthPx: Int,
        ringGapPx: Int,
        paddingStartPx: Int,
        paddingEndPx: Int,
    ): Int {
        val safeWidth = (decorWidthPx - safeLeftPx - safeRightPx - outerMarginPx * 2).coerceAtLeast(0)
        val chrome = ringWidthPx + ringGapPx + paddingStartPx + paddingEndPx
        return (safeWidth - chrome).coerceAtLeast(1)
    }

    /** 构造进度胶囊无障碍朗读文案并控制播报分桶（每 20% 或标签/完成变化时更新，CK28-08）。 */
    internal fun computeProgressAccessibilityBucket(label: String, fraction: Float): Pair<String, Int> {
        val normalized = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else Float.NaN
        if (!normalized.isFinite()) return label to -1
        val percent = (normalized * 100f).roundToInt().coerceIn(0, 100)
        val bucket = if (percent >= 100) 5 else (percent / 20)
        return "$label，$percent%" to bucket
    }

    fun dismissIfMessage(message: String) {
        runOnMain {
            val current = activeSnack?.get() ?: return@runOnMain
            if (current.pendingQueue.removeByMessage(message)) current.close()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        activity: Activity,
        colors: ClearViewColors,
        message: String,
        detail: String? = null,
        action: String? = null,
        durationMs: Long = 3500L,
        top: Boolean = false,
        tone: HostToastTone = HostToastTone.INFO,
        queue: Boolean = false,
        onAction: (() -> Unit)? = null,
    ) {
        runOnMain {
            showOnMain(activity, colors, message, detail, action, durationMs, top, tone, queue, onAction)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOnMain(
        activity: Activity,
        colors: ClearViewColors,
        message: String,
        detail: String?,
        action: String?,
        durationMs: Long,
        top: Boolean,
        tone: HostToastTone,
        queue: Boolean,
        onAction: (() -> Unit)?,
        preserveQueue: Boolean = false,
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        val overlay = HostOverlayStack.topOverlayFor(activity) ?: return false
        val decor = overlay.decor

        val current = activeSnack?.get()
        val pendingQueue = if (current != null && (preserveQueue || current.row.parent === decor)) {
            current.pendingQueue
        } else {
            HostToastQueue<QueuedToast>()
        }
        val payload = if (preserveQueue) {
            pendingQueue.current?.payload ?: return false
        } else {
            QueuedToast(WeakReference(activity), colors, durationMs, top, tone, onAction)
        }
        val outcome = pendingQueue.offer(
            message, detail, action, payload, enqueue = queue,
            preserveQueue = preserveQueue, currentClosing = current?.closing == true,
        )
        when (outcome) {
            HostToastQueue.Outcome.REFRESH_CURRENT -> {
                val samePresentation = current != null &&
                    current.currentTop == top &&
                    current.currentTone == tone &&
                    current.currentColors == colors &&
                    current.hasActionButton == (action != null && onAction != null)
                if (samePresentation) {
                    current.currentAction = onAction
                    val refreshedMs = HostToastTiming.timeout(
                        requestedMs = durationMs,
                        hasAction = action != null,
                        accessibilityRecommendedMs = recommendedTimeout(activity, durationMs, action != null),
                    )
                    current.schedule(refreshedMs)
                    return true
                }
                current?.close(dispatchNext = false)
            }
            HostToastQueue.Outcome.ENQUEUED -> return true
            HostToastQueue.Outcome.SHOW_NOW -> current?.close(dispatchNext = false)
        }

        val ui = HostUi(activity, colors)
        val style = resolveToastStyle(colors, tone)
        val subFg = withAlpha(style.fg, 0xCC)

        val textCol = LinearLayout(ui.viewContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(message, ViewType.BODY, style.fg, bold = true, maxLines = 2))
            if (!detail.isNullOrEmpty()) {
                addView(ui.text(detail, ViewType.CAPTION, subFg, maxLines = 2).apply {
                    setPadding(0, ui.dp(2), 0, 0)
                })
            }
        }

        val row = LinearLayout(ui.viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.smoothRounded(style.bg, ViewRadius.SMALL, style.stroke, 0.75f)
            clipToOutline = true
            elevation = ui.dpF(HostDecorLayers.ELEVATION_TOAST_DP)
            setPadding(ui.dp(16), ui.dp(10), ui.dp(if (action != null) 10 else 16), ui.dp(10))
            addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            accessibilityLiveRegion = if (tone == HostToastTone.DANGER) {
                View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
            } else {
                View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
        }

        val timeoutMs = HostToastTiming.timeout(
            requestedMs = durationMs,
            hasAction = action != null,
            accessibilityRecommendedMs = recommendedTimeout(activity, durationMs, action != null),
        )
        val reduceMotion = HostMotionPolicy.isReduceMotion(activity)
        val hasActionButton = action != null && onAction != null
        val holder = SnackHolder(
            row = row,
            pendingQueue = pendingQueue,
            initialTimeoutMs = timeoutMs,
            reduceMotion = reduceMotion,
            currentTop = top,
            currentTone = tone,
            currentColors = colors,
            hasActionButton = hasActionButton,
            initialAction = onAction,
        ) { finishedHolder, dispatchNext ->
            val wasActive = activeSnack?.get() === finishedHolder
            if (wasActive) {
                var dispatched = false
                if (dispatchNext) {
                    pendingQueue.dispatchNext { next ->
                        val item = next.payload
                        val act = item.activityRef.get() ?: return@dispatchNext false
                        showOnMain(
                            act, item.colors, next.message, next.detail, next.action, item.durationMs, item.top, item.tone,
                            queue = false, onAction = item.onAction, preserveQueue = true,
                        ).also { if (it) dispatched = true }
                    }
                }
                if (!dispatched && activeSnack?.get() === finishedHolder) {
                    activeSnack = null
                }
            }
        }

        if (hasActionButton) {
            val btn = ui.text(action, ViewType.LABEL, style.actionFg, bold = true, maxLines = 1).apply {
                gravity = Gravity.CENTER
                background = ui.pill(style.actionBg)
                minimumWidth = ui.dp(44)
                minimumHeight = ui.dp(44)
                isClickable = true
                isFocusable = true
                setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
                setOnClickListener {
                    if (holder.closing) return@setOnClickListener
                    val latestAction = holder.currentAction
                    holder.close()
                    latestAction?.invoke()
                }
            }
            row.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = ui.dp(10)
            })
        }

        val sideMargin = ui.dp(ViewSpace.GUTTER)
        val initialEdge = HostInsets.edgeInsets(decor, includeIme = !top)
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            if (top) Gravity.TOP else Gravity.BOTTOM,
        ).apply {
            if (top) {
                setMargins(sideMargin + initialEdge.left, initialEdge.top + ui.dp(10), sideMargin + initialEdge.right, 0)
            } else {
                setMargins(sideMargin + initialEdge.left, 0, sideMargin + initialEdge.right, initialEdge.bottom + ui.dp(20))
            }
        }
        decor.addView(row, lp)

        val touchTarget = HostOverlayTouchTarget(
            view = row,
            layer = HostDecorLayers.TOUCH_LAYER_TOAST,
            onPress = { down -> holder.onHold(down) },
        )
        touchTarget.attach(overlay.window)
        holder.touchTarget = touchTarget

        val unobserveInsets = HostInsets.observeInsets(row, includeIme = !top) { edge ->
            if (top) {
                lp.setMargins(sideMargin + edge.left, edge.top + ui.dp(10), sideMargin + edge.right, 0)
            } else {
                lp.setMargins(sideMargin + edge.left, 0, sideMargin + edge.right, edge.bottom + ui.dp(20))
            }
            row.layoutParams = lp
        }
        holder.onCleanup = {
            unobserveInsets()
            touchTarget.detach()
        }

        row.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> holder.onHold(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> holder.onHold(false)
            }
            true
        }
        row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                holder.onExternalDetach()
            }
        })

        if (reduceMotion) {
            row.alpha = 1f
            row.translationY = 0f
        } else {
            row.alpha = 0f
            row.translationY = ui.dpF(if (top) -24f else 24f)
            row.animate().alpha(1f).translationY(0f).setDuration(180L).start()
        }
        holder.schedule(timeoutMs)
        activeSnack = WeakReference(holder)
        return true
    }

    /**
     * 打开 Activity 维度隔离的顶部进度胶囊并返回自动释放所有权句柄 [ProgressTokenOwner]（v2.8.0，CK28-01）：
     * - Activity A / B 各自独立持有进度所有权，互不干扰；
     * - 同一 Activity 内新请求接管旧请求，若挂载失败自动清理被接管的旧胶囊；
     * - 页面已结束/销毁时返回 `null`。
     */
    @ClearExperimentalApi
    fun openProgress(
        activity: Activity,
        colors: ClearViewColors,
        label: String,
        fraction: Float = 0f,
        tone: HostToastTone = HostToastTone.INFO,
        onTap: (() -> Unit)? = null,
    ): ProgressTokenOwner? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val slotKey = slotKeyFor(activity)
        val reserved = coordinator.reserve(
            slotKey = slotKey,
            label = label,
            fraction = fraction,
            colors = colors,
            tone = tone,
            onTap = onTap,
            isLegacyGlobal = false,
        )
        if (reserved.shouldScheduleFlush) {
            scheduleProgressFlush(slotKey)
        }
        return ProgressTokenOwnerImpl(reserved.token)
    }

    @ClearExperimentalApi
    private class ProgressTokenOwnerImpl(
        override val token: ProgressToken,
    ) : ProgressTokenOwner {
        private val closed = AtomicBoolean(false)

        override val isActive: Boolean
            get() = !closed.get() && coordinator.isTokenActive(token)

        override fun update(label: String, fraction: Float): Boolean {
            if (closed.get()) return false
            val (accepted, targetSlot, shouldSchedule) = coordinator.update(
                token = token,
                label = label,
                fraction = fraction,
            )
            if (accepted && shouldSchedule && targetSlot != null) {
                scheduleProgressFlush(targetSlot)
            }
            return accepted
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            val (_, targetSlot, shouldSchedule) = coordinator.closeByToken(token)
            if (shouldSchedule && targetSlot != null) {
                scheduleProgressFlush(targetSlot)
            }
        }
    }

    /**
     * 顶部环形进度胶囊（主线程安全，v2.5.0 返回所有权令牌 [ProgressToken]）：
     * 完整兼容旧版尾部 `onTap` Lambda 写法；需要原地刷新已有进度条时请调用带 `token` 重载。
     */
    @JvmOverloads
    fun progress(
        activity: Activity,
        colors: ClearViewColors,
        label: String,
        fraction: Float,
        tone: HostToastTone = HostToastTone.INFO,
        onTap: (() -> Unit)? = null,
    ): ProgressToken = progress(
        activity = activity,
        colors = colors,
        label = label,
        fraction = fraction,
        token = null,
        tone = tone,
        onTap = onTap,
    )

    /**
     * 顶部环形进度胶囊（携带所有权令牌 [token] 原地刷新不闪烁，调用 [hideProgress] 时传入同一令牌防止旧任务误关新进度）。
     */
    fun progress(
        activity: Activity,
        colors: ClearViewColors,
        label: String,
        fraction: Float,
        token: ProgressToken?,
        tone: HostToastTone = HostToastTone.INFO,
        onTap: (() -> Unit)? = null,
    ): ProgressToken {
        if (token == null) {
            val slotKey = slotKeyFor(activity)
            val reserved = coordinator.reserve(
                slotKey = slotKey,
                label = label,
                fraction = fraction,
                colors = colors,
                tone = tone,
                onTap = onTap,
                isLegacyGlobal = true,
            )
            if (reserved.shouldScheduleLegacyClose && reserved.supersededLegacySlot != null) {
                scheduleProgressFlush(reserved.supersededLegacySlot)
            }
            if (reserved.shouldScheduleFlush) {
                scheduleProgressFlush(slotKey)
            }
            return reserved.token
        }
        val (accepted, targetSlot, shouldSchedule) = coordinator.update(
            token = token,
            label = label,
            fraction = fraction,
            colors = colors,
            tone = tone,
            onTapOverride = onTap,
            replaceOnTap = true,
        )
        if (accepted && shouldSchedule && targetSlot != null) {
            scheduleProgressFlush(targetSlot)
        }
        return token
    }

    /**
     * 收起顶部进度胶囊：传入 [token] 时仅在令牌与当前活跃进度一致时才关闭；
     * 传 `null` 仅捕获关闭调用瞬间的旧全局进度所有权，绝不误伤排队后新创建的进度胶囊。
     */
    @JvmOverloads
    fun hideProgress(token: ProgressToken? = null) {
        if (token == null) {
            val captured = coordinator.captureForceCloseLegacy() ?: return
            if (captured.shouldScheduleFlush) {
                scheduleProgressFlush(captured.slotKey)
            }
            return
        }
        val (accepted, targetSlot, shouldSchedule) = coordinator.closeByToken(token)
        if (!accepted || targetSlot == null) return
        if (shouldSchedule) {
            scheduleProgressFlush(targetSlot)
        }
    }

    private fun flushProgressSlotOnMain(slotKey: Long) {
        var loopGuard = 0
        while (loopGuard++ < 16) {
            val plan = coordinator.beginFlushSession(slotKey) ?: return
            var needReflush = false
            try {
                when (plan) {
                    is HostProgressCoordinator.FlushPlan.Noop -> {
                        // 若协调器已无显示态但本地仍有悬空 holder，安全清理
                        if (!coordinator.hasDisplayed(slotKey)) {
                            val stray = slotDisplayHolders.remove(slotKey)?.get()
                            stray?.close(notifyCoordinator = false)
                        }
                    }
                    is HostProgressCoordinator.FlushPlan.Close -> {
                        closeDisplayIdentityOnMain(plan.display)
                    }
                    is HostProgressCoordinator.FlushPlan.Apply -> {
                        applyProgressPlanOnMain(plan)
                    }
                }
            } finally {
                needReflush = coordinator.endFlushSession(slotKey)
            }
            if (!needReflush) return
        }
        coordinator.postFlush(slotKey) {
            main.post { flushProgressSlotOnMain(slotKey) }
        }
    }

    private fun closeDisplayIdentityOnMain(identity: HostProgressCoordinator.DisplayIdentity<Long>) {
        val holder = slotDisplayHolders[identity.slotKey]?.get() ?: return
        if (holder.holderId == identity.holderId &&
            holder.tokenId == identity.tokenId &&
            holder.generation == identity.generation
        ) {
            slotDisplayHolders.remove(identity.slotKey)
            holder.close(notifyCoordinator = false)
        }
    }

    private fun applyProgressPlanOnMain(plan: HostProgressCoordinator.FlushPlan.Apply<Long>) {
        val slotKey = plan.slotKey
        val activity = activityForSlot(slotKey)
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            val orphaned = coordinator.markMountFailed(slotKey, plan.tokenId, plan.generation)
            if (orphaned != null) closeDisplayIdentityOnMain(orphaned)
            slotDisplayHolders.remove(slotKey)?.get()?.close(notifyCoordinator = false)
            return
        }
        val overlay = HostOverlayStack.topOverlayFor(activity)
        if (overlay == null) {
            val orphaned = coordinator.markMountFailed(slotKey, plan.tokenId, plan.generation)
            if (orphaned != null) closeDisplayIdentityOnMain(orphaned)
            slotDisplayHolders.remove(slotKey)?.get()?.close(notifyCoordinator = false)
            return
        }
        val decor = overlay.decor
        val decorId = System.identityHashCode(decor)
        val snap = plan.snapshot
        val existing = slotDisplayHolders[slotKey]?.get()

        // 同一顶层 Decor 且未关闭时，原地复用 View 并仅更新变化字段（CK28-14 热路径零冗余分配，B1-P1-04 纳入异常回滚）
        if (existing != null && !existing.closing && existing.row.parent === decor) {
            try {
                if (!coordinator.commitDisplayed(slotKey, plan.tokenId, plan.generation, existing.holderId, decorId)) {
                    return
                }
                existing.tokenId = plan.tokenId
                existing.generation = plan.generation
                existing.applySnapshot(activity, decor, snap)
            } catch (_: Exception) {
                val orphaned = coordinator.markMountFailed(slotKey, plan.tokenId, plan.generation)
                if (slotDisplayHolders[slotKey]?.get() === existing) {
                    slotDisplayHolders.remove(slotKey)
                }
                try {
                    existing.close(notifyCoordinator = false)
                } catch (_: Exception) {
                    // 忽略回滚次生异常。
                }
                if (orphaned != null && orphaned.holderId != existing.holderId) {
                    closeDisplayIdentityOnMain(orphaned)
                }
            }
            return
        }

        // 顶部 Decor 已切换或此前无胶囊：先关闭旧显示对象，再执行原子挂载与异常回滚
        if (existing != null) {
            if (slotDisplayHolders[slotKey]?.get() === existing) {
                slotDisplayHolders.remove(slotKey)
            }
            try {
                existing.close(notifyCoordinator = false)
            } catch (_: Exception) {
                // 忽略旧显示清理异常。
            }
        }

        var row: LinearLayout? = null
        var addedToDecor = false
        var touchTarget: HostOverlayTouchTarget? = null
        var unobserveInsets: (() -> Unit)? = null
        var unwatchDestroy: (() -> Unit)? = null
        var attachListener: View.OnAttachStateChangeListener? = null

        fun rollbackMount() {
            val targetRow = row
            attachListener?.let { l ->
                try {
                    targetRow?.removeOnAttachStateChangeListener(l)
                } catch (_: Exception) {
                    // 忽略回滚次生异常。
                }
            }
            unwatchDestroy?.let { fn ->
                try {
                    fn()
                } catch (_: Exception) {
                    // 忽略回滚次生异常。
                }
            }
            unobserveInsets?.let { fn ->
                try {
                    fn()
                } catch (_: Exception) {
                    // 忽略回滚次生异常。
                }
            }
            touchTarget?.let { t ->
                try {
                    t.detach()
                } catch (_: Exception) {
                    // 忽略回滚次生异常。
                }
            }
            if (targetRow != null && (addedToDecor || targetRow.parent === decor || targetRow.parent != null)) {
                try {
                    (targetRow.parent as? ViewGroup)?.removeView(targetRow)
                } catch (_: Exception) {
                    // 忽略回滚次生异常。
                }
            }
        }

        try {
            val ui = HostUi(activity, snap.colors)
            val style = resolveProgressStyle(snap.colors, snap.tone)
            val ring = ProgressRingView(ui.viewContext, style.ringColor, style.trackColor, ui.dpF(3f)).apply {
                this.fraction = snap.fraction
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val textView = ui.text(snap.label, ViewType.LABEL, style.fg, bold = true, maxLines = 2).apply {
                ellipsize = TextUtils.TruncateAt.END
                fontFeatureSettings = "tnum"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val createdRow = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ui.rounded(style.bg, 999f, style.stroke, 0.75f)
                // 胶囊子视图（圆环与文字）均有充分内边距，无需 clipToOutline 二次模板裁切以降低 120Hz 更新 GPU 开销
                clipToOutline = false
                elevation = ui.dpF(HostDecorLayers.ELEVATION_TOAST_DP)
                setPadding(ui.dp(10), ui.dp(8), ui.dp(16), ui.dp(8))
                addView(ring, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
                addView(
                    textView,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = ui.dp(10)
                    },
                )
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            row = createdRow

            val initialEdge = HostInsets.edgeInsets(decor, includeIme = false)
            val outerMargin = ui.dp(16)
            updateCapsuleMaxWidth(createdRow, textView, decor, initialEdge, ui, outerMargin)
            applyCapsuleClickability(createdRow, ui, snap.onTap)
            val (desc, initialBucket) = computeProgressAccessibilityBucket(snap.label, snap.fraction)
            createdRow.contentDescription = desc

            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                topMargin = initialEdge.top + ui.dp(16)
                marginStart = initialEdge.left + outerMargin
                marginEnd = initialEdge.right + outerMargin
            }

            val holderId = coordinator.nextHolderIdentity()
            val reduceMotion = HostMotionPolicy.isReduceMotion(activity)
            val holder = ProgressHolder(
                slotKey = slotKey,
                holderId = holderId,
                tokenId = plan.tokenId,
                generation = plan.generation,
                row = createdRow,
                ringView = ring,
                labelView = textView,
                reduceMotion = reduceMotion,
                lastColors = snap.colors,
                lastTone = snap.tone,
                lastLabel = snap.label,
                lastFraction = snap.fraction,
                lastOnTap = snap.onTap,
                lastA11yBucket = initialBucket,
            )
            val holderRef = WeakReference(holder)

            decor.addView(createdRow, lp)
            addedToDecor = true

            val target = HostOverlayTouchTarget(createdRow, layer = HostDecorLayers.TOUCH_LAYER_TOAST)
            target.attach(overlay.window)
            touchTarget = target
            holder.touchTarget = target

            val decorRef = WeakReference(decor)
            val rowRef = WeakReference(createdRow)
            val textRef = WeakReference(textView)
            val unobserveInsetsHandle = HostInsets.observeInsets(createdRow, includeIme = false) { edge ->
                lp.topMargin = edge.top + ui.dp(16)
                lp.marginStart = edge.left + outerMargin
                lp.marginEnd = edge.right + outerMargin
                val r = rowRef.get()
                val tv = textRef.get()
                val d = decorRef.get()
                if (r != null && tv != null && d != null) {
                    updateCapsuleMaxWidth(r, tv, d, edge, ui, outerMargin)
                    r.layoutParams = lp
                }
            }
            unobserveInsets = unobserveInsetsHandle

            val unwatchDestroyHandle = HostActivityDestroyWatcher.watch(activity) {
                val h = holderRef.get() ?: return@watch
                h.onExternalDetach()
            }
            unwatchDestroy = unwatchDestroyHandle

            // B1-P1-01：由挂载在 DecorView 中的 row 离窗监听强锚定 holder，
            // 防止 GC 在胶囊仍在屏期间提前回收 holder 导致幽灵胶囊；离窗或 close 时移除监听即刻断开。
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    holder.onExternalDetach()
                }
            }
            createdRow.addOnAttachStateChangeListener(listener)
            attachListener = listener

            holder.onCleanup = {
                try {
                    createdRow.removeOnAttachStateChangeListener(listener)
                } catch (_: Exception) {
                    // 忽略清理异常。
                }
                try {
                    unwatchDestroyHandle.invoke()
                } catch (_: Exception) {
                    // 忽略清理异常。
                }
                try {
                    unobserveInsetsHandle.invoke()
                } catch (_: Exception) {
                    // 忽略清理异常。
                }
                try {
                    target.detach()
                } catch (_: Exception) {
                    // 忽略清理异常。
                }
            }

            if (!coordinator.commitDisplayed(slotKey, plan.tokenId, plan.generation, holderId, decorId)) {
                rollbackMount()
                return
            }
            slotDisplayHolders[slotKey] = WeakReference(holder)

            if (reduceMotion) {
                createdRow.alpha = 1f
            } else {
                createdRow.alpha = 0f
                createdRow.animate().alpha(1f).setDuration(160L).start()
            }
        } catch (_: Exception) {
            rollbackMount()
            val orphaned = coordinator.markMountFailed(slotKey, plan.tokenId, plan.generation)
            if (orphaned != null) closeDisplayIdentityOnMain(orphaned)
        }
    }

    private fun updateCapsuleMaxWidth(
        row: LinearLayout,
        textView: TextView,
        decor: ViewGroup,
        edge: HostEdgeInsets,
        ui: HostUi,
        outerMarginPx: Int,
    ) {
        val decorWidth = decor.width.takeIf { it > 0 } ?: decor.resources.displayMetrics.widthPixels
        if (decorWidth <= 0) return
        val maxTextW = computeProgressLabelMaxWidthPx(
            decorWidthPx = decorWidth,
            safeLeftPx = edge.left,
            safeRightPx = edge.right,
            outerMarginPx = outerMarginPx,
            ringWidthPx = ui.dp(24),
            ringGapPx = ui.dp(10),
            paddingStartPx = row.paddingStart,
            paddingEndPx = row.paddingEnd,
        )
        if (textView.maxWidth != maxTextW) {
            textView.maxWidth = maxTextW
        }
    }

    private fun applyCapsuleClickability(row: LinearLayout, ui: HostUi, onTap: (() -> Unit)?) {
        if (onTap != null) {
            val targetMinH = ui.dp(48)
            if (row.minimumHeight != targetMinH) {
                row.minimumHeight = targetMinH
                row.requestLayout()
            }
            row.isClickable = true
            row.isFocusable = true
            row.setOnClickListener { onTap() }
            row.accessibilityDelegate = null
        } else {
            val targetMinH = ui.dp(44)
            if (row.minimumHeight != targetMinH) {
                row.minimumHeight = targetMinH
                row.requestLayout()
            }
            row.setOnClickListener(null)
            row.isClickable = false
            row.isFocusable = false
            row.accessibilityDelegate = NonClickableProgressA11yDelegate
        }
    }

    private object NonClickableProgressA11yDelegate : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.isClickable = false
            info.isLongClickable = false
            info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        }
    }

    private data class ToastStyle(
        val bg: Int,
        val fg: Int,
        val stroke: Int?,
        val actionFg: Int,
        val actionBg: Int,
    )

    private data class ProgressStyle(
        val bg: Int,
        val fg: Int,
        val stroke: Int?,
        val ringColor: Int,
        val trackColor: Int,
    )

    private fun resolveToastStyle(colors: ClearViewColors, tone: HostToastTone): ToastStyle = when (tone) {
        HostToastTone.INFO -> ToastStyle(
            bg = colors.inverseSurface,
            fg = colors.onInverseSurface,
            stroke = null,
            actionFg = colors.inverseAccent,
            actionBg = withAlpha(colors.onInverseSurface, 0x22),
        )
        HostToastTone.OK -> ToastStyle(
            bg = colors.okSoft,
            fg = colors.onOkSoft,
            stroke = withAlpha(colors.ok, 0x66),
            actionFg = colors.onOkSoft,
            actionBg = withAlpha(colors.ok, 0x22),
        )
        HostToastTone.WARN -> ToastStyle(
            bg = colors.warnSoft,
            fg = colors.onWarnSoft,
            stroke = withAlpha(colors.warn, 0x66),
            actionFg = colors.onWarnSoft,
            actionBg = withAlpha(colors.warn, 0x22),
        )
        HostToastTone.DANGER -> ToastStyle(
            bg = colors.dangerSoft,
            fg = colors.onDangerSoft,
            stroke = withAlpha(colors.danger, 0x66),
            actionFg = colors.onDangerSoft,
            actionBg = withAlpha(colors.danger, 0x22),
        )
    }

    private fun resolveProgressStyle(colors: ClearViewColors, tone: HostToastTone): ProgressStyle = when (tone) {
        HostToastTone.INFO -> ProgressStyle(
            bg = colors.inverseSurface,
            fg = colors.onInverseSurface,
            stroke = null,
            ringColor = colors.inverseAccent,
            trackColor = withAlpha(colors.onInverseSurface, 0x3D),
        )
        HostToastTone.OK -> ProgressStyle(
            bg = colors.okSoft,
            fg = colors.onOkSoft,
            stroke = withAlpha(colors.ok, 0x66),
            ringColor = colors.ok,
            trackColor = withAlpha(colors.ok, 0x33),
        )
        HostToastTone.WARN -> ProgressStyle(
            bg = colors.warnSoft,
            fg = colors.onWarnSoft,
            stroke = withAlpha(colors.warn, 0x66),
            ringColor = colors.warn,
            trackColor = withAlpha(colors.warn, 0x33),
        )
        HostToastTone.DANGER -> ProgressStyle(
            bg = colors.dangerSoft,
            fg = colors.onDangerSoft,
            stroke = withAlpha(colors.danger, 0x66),
            ringColor = colors.danger,
            trackColor = withAlpha(colors.danger, 0x33),
        )
    }

    private fun withAlpha(argb: Int, alpha: Int): Int =
        (argb and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    private fun recommendedTimeout(activity: Activity, durationMs: Long, hasAction: Boolean): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val am = activity.getSystemService(AccessibilityManager::class.java) ?: return null
            val flags = AccessibilityManager.FLAG_CONTENT_TEXT or (if (hasAction) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0)
            am.getRecommendedTimeoutMillis(durationMs.coerceIn(0L, HostToastTiming.MAX_DURATION_MS).toInt(), flags).toLong()
        } catch (_: Exception) {
            null
        }
    }

    /** 供纯 JVM 单测挂载真实 `SnackHolder`，验证按住续期、回调更新与外部离窗清理。 */
    internal fun attachSnackForTest(
        row: View,
        initialTimeoutMs: Long,
        initialAction: (() -> Unit)?,
        clockMs: () -> Long,
        onPost: (Long) -> Unit,
        onCancel: () -> Unit,
        onCleanup: (() -> Unit)? = null,
    ) {
        val colors = clearViewColors(ViewAccent.Teal, false)
        val queue = HostToastQueue<QueuedToast>()
        queue.offer("已删除", null, "撤销", QueuedToast(WeakReference(null), colors, initialTimeoutMs, false, HostToastTone.INFO, initialAction), enqueue = true)
        queue.offer("排队提示", null, null, QueuedToast(WeakReference(null), colors, initialTimeoutMs, false, HostToastTone.INFO, null), enqueue = true)
        val holder = SnackHolder(
            row = row,
            pendingQueue = queue,
            initialTimeoutMs = initialTimeoutMs,
            reduceMotion = true,
            currentTop = false,
            currentTone = HostToastTone.INFO,
            currentColors = colors,
            hasActionButton = initialAction != null,
            initialAction = initialAction,
            nowMs = clockMs,
            scheduleRunnable = { _, d -> onPost(d) },
            cancelRunnable = { onCancel() },
        ) { finishedHolder, _ ->
            if (activeSnack?.get() === finishedHolder) {
                activeSnack = null
            }
        }
        holder.onCleanup = onCleanup
        activeSnack = WeakReference(holder)
    }

    internal fun scheduleActiveSnackForTest(delayMs: Long, nextAction: (() -> Unit)? = null) {
        val holder = activeSnack?.get() ?: return
        if (nextAction != null) {
            holder.currentAction = nextAction
        }
        holder.schedule(delayMs)
    }

    internal fun holdActiveSnackForTest(down: Boolean) {
        activeSnack?.get()?.onHold(down)
    }

    internal fun clickActiveSnackActionForTest() {
        val holder = activeSnack?.get() ?: return
        if (holder.closing) return
        val callback = holder.currentAction
        holder.close()
        callback?.invoke()
    }

    internal fun detachActiveSnackExternallyForTest() {
        activeSnack?.get()?.onExternalDetach()
    }

    internal fun activeSnackStateForTest(): Triple<Boolean, Long, Int> {
        val holder = activeSnack?.get() ?: return Triple(false, 0L, 0)
        return Triple(true, holder.remainingForTest, holder.pendingQueue.pendingCount)
    }

    internal fun clearActiveSnackForTest() {
        activeSnack = null
    }

    private class SnackHolder(
        val row: View,
        val pendingQueue: HostToastQueue<QueuedToast>,
        initialTimeoutMs: Long,
        private val reduceMotion: Boolean,
        val currentTop: Boolean,
        val currentTone: HostToastTone,
        val currentColors: ClearViewColors,
        val hasActionButton: Boolean,
        initialAction: (() -> Unit)?,
        private val nowMs: () -> Long = SystemClock::uptimeMillis,
        private val scheduleRunnable: (Runnable, Long) -> Unit = { r, d -> main.postDelayed(r, d) },
        private val cancelRunnable: (Runnable) -> Unit = { r -> main.removeCallbacks(r) },
        private val onClosed: (SnackHolder, Boolean) -> Unit,
    ) {
        private val expire = Runnable { close() }
        private var deadline = 0L
        private var remaining = initialTimeoutMs.coerceIn(0L, HostToastTiming.MAX_DURATION_MS)
        private var holding = false
        var currentAction: (() -> Unit)? = initialAction
        var onCleanup: (() -> Unit)? = null
        var touchTarget: HostOverlayTouchTarget? = null
        var closing = false
            private set

        val remainingForTest: Long get() = remaining

        fun schedule(delayMs: Long) {
            val safeDelay = delayMs.coerceIn(0L, HostToastTiming.MAX_DURATION_MS)
            cancelRunnable(expire)
            remaining = safeDelay
            if (holding) return
            deadline = safeAddDeadline(nowMs(), safeDelay)
            scheduleRunnable(expire, safeDelay)
        }

        fun onHold(down: Boolean) {
            if (closing || down == holding) return
            holding = down
            if (down) {
                cancelRunnable(expire)
                remaining = (deadline - nowMs()).coerceIn(0L, HostToastTiming.MAX_DURATION_MS)
            } else {
                schedule(HostToastTiming.afterRelease(remaining))
            }
        }

        fun cleanup() {
            cancelRunnable(expire)
            onCleanup?.invoke()
            onCleanup = null
        }

        fun onExternalDetach() {
            terminate(dispatchNext = false, externalDetach = true)
        }

        fun close(dispatchNext: Boolean = true) {
            terminate(dispatchNext = dispatchNext, externalDetach = false)
        }

        private fun terminate(dispatchNext: Boolean, externalDetach: Boolean) {
            if (closing) return
            closing = true
            touchTarget?.closing = true
            cleanup()
            if (externalDetach) {
                row.animate()?.cancel()
                if (activeSnack?.get() === this) {
                    activeSnack = null
                    pendingQueue.clear()
                }
                return
            }
            if (reduceMotion || !row.isAttachedToWindow) {
                (row.parent as? ViewGroup)?.removeView(row)
                onClosed(this, dispatchNext)
                return
            }
            row.animate().alpha(0f).setDuration(150L).withEndAction {
                (row.parent as? ViewGroup)?.removeView(row)
                onClosed(this, dispatchNext)
            }.start()
        }
    }

    private class ProgressHolder(
        val slotKey: Long,
        val holderId: Long,
        var tokenId: Long,
        var generation: Long,
        val row: LinearLayout,
        val ringView: ProgressRingView,
        val labelView: TextView,
        private val reduceMotion: Boolean,
        var lastColors: ClearViewColors,
        var lastTone: HostToastTone,
        var lastLabel: String,
        var lastFraction: Float,
        var lastOnTap: (() -> Unit)?,
        var lastA11yBucket: Int,
    ) {
        var onCleanup: (() -> Unit)? = null
        var touchTarget: HostOverlayTouchTarget? = null
        private var lastDecorWidthPx: Int = -1
        var closing = false
            private set

        fun applySnapshot(activity: Activity, decor: ViewGroup, snap: HostProgressCoordinator.Snapshot) {
            val appearanceChanged = snap.colors != lastColors || snap.tone != lastTone
            val labelChanged = snap.label != lastLabel
            val fractionChanged = snap.fraction != lastFraction
            val tapChanged = snap.onTap !== lastOnTap

            if (appearanceChanged) {
                val ui = HostUi(activity, snap.colors)
                val style = resolveProgressStyle(snap.colors, snap.tone)
                labelView.setTextColor(style.fg)
                ringView.setColors(style.ringColor, style.trackColor)
                row.background = ui.rounded(style.bg, 999f, style.stroke, 0.75f)
                lastColors = snap.colors
                lastTone = snap.tone
            }
            if (labelChanged) {
                labelView.text = snap.label
                lastLabel = snap.label
            }
            if (fractionChanged) {
                ringView.fraction = snap.fraction
                lastFraction = snap.fraction
            }
            if (tapChanged || appearanceChanged) {
                val ui = HostUi(activity, snap.colors)
                applyCapsuleClickability(row, ui, snap.onTap)
                lastOnTap = snap.onTap
            }
            if (labelChanged || fractionChanged) {
                val (desc, bucket) = computeProgressAccessibilityBucket(snap.label, snap.fraction)
                if (labelChanged || bucket != lastA11yBucket) {
                    row.contentDescription = desc
                    lastA11yBucket = bucket
                }
            }
            val decorW = decor.width
            if (decorW > 0 && decorW != lastDecorWidthPx) {
                lastDecorWidthPx = decorW
                val ui = HostUi(activity, snap.colors)
                val edge = HostInsets.edgeInsets(decor, includeIme = false)
                updateCapsuleMaxWidth(row, labelView, decor, edge, ui, ui.dp(16))
            }
        }

        fun cleanup() {
            onCleanup?.invoke()
            onCleanup = null
        }

        fun onExternalDetach() {
            terminate(externalDetach = true, notifyCoordinator = true)
        }

        fun close(notifyCoordinator: Boolean = true) {
            terminate(externalDetach = false, notifyCoordinator = notifyCoordinator)
        }

        private fun terminate(externalDetach: Boolean, notifyCoordinator: Boolean) {
            if (closing) return
            closing = true
            touchTarget?.closing = true
            cleanup()
            if (slotDisplayHolders[slotKey]?.get() === this) {
                slotDisplayHolders.remove(slotKey)
            }
            if (notifyCoordinator) {
                coordinator.onExternalDetach(slotKey, tokenId, generation, holderId)
            }
            if (externalDetach) {
                row.animate()?.cancel()
                return
            }
            if (reduceMotion || !row.isAttachedToWindow) {
                (row.parent as? ViewGroup)?.removeView(row)
                return
            }
            row.animate().alpha(0f).setDuration(150L).withEndAction {
                (row.parent as? ViewGroup)?.removeView(row)
            }.start()
        }
    }

    @SuppressLint("ViewConstructor")
    private class ProgressRingView(
        context: Context,
        accentColor: Int,
        trackColor: Int,
        strokePx: Float,
    ) : View(context) {
        var fraction: Float = 0f
            set(value) {
                val normalized = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
                if (field != normalized) {
                    field = normalized
                    invalidate()
                }
            }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            color = trackColor
        }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            color = accentColor
            strokeCap = Paint.Cap.ROUND
        }
        private val box = RectF()

        fun setColors(accentColor: Int, trackColor: Int) {
            if (arc.color != accentColor || track.color != trackColor) {
                arc.color = accentColor
                track.color = trackColor
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val inset = arc.strokeWidth
            box.set(inset, inset, width - inset, height - inset)
            canvas.drawOval(box, track)
            canvas.drawArc(box, -90f, 360f * fraction, false, arc)
        }
    }
}
