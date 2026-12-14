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
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference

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
 * 宿主进程零依赖悬浮提示与进度胶囊（v2.5.0 增强版，与 App 端 `ClearToastHost` 视觉同源）：
 * - 全入口内置主线程自动调度，可在任意后台 Hook / IO 线程安全调用；
 * - 默认自动挂载至 [HostOverlayStack.topOverlayFor]（在宿主评论弹窗、模块 `HostDialog` 之上始终清晰可见）；
 * - 自动登记到 [HostTouchGate] 防宿主高 Z 视图抢手势或点穿，遵守 [HostMotionPolicy.isReduceMotion]；
 * - 顶部进度胶囊通过 [ProgressToken] 严格校验所有权，旧任务绝不误关新进度。
 */
object HostToast {
    private val main = Handler(Looper.getMainLooper())
    private val progressLock = Any()
    private var nextProgressId = 0L
    private var activeProgressTokenId = 0L
    private var activeSnack: WeakReference<SnackHolder>? = null
    private var activeProgress: WeakReference<ProgressHolder>? = null

    private data class QueuedToast(
        val activityRef: WeakReference<Activity>,
        val colors: ClearViewColors,
        val durationMs: Long,
        val top: Boolean,
        val tone: HostToastTone,
        val onAction: (() -> Unit)?,
    )

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            main.post(block)
        }
    }

    internal fun safeAddDeadline(nowMs: Long, delayMs: Long): Long {
        val clampedDelay = delayMs.coerceIn(0L, HostToastTiming.MAX_DURATION_MS)
        return if (nowMs > Long.MAX_VALUE - clampedDelay) Long.MAX_VALUE else nowMs + clampedDelay
    }

    /** 分配或校验进度令牌所有权：创建时分配新令牌并接管所有权，更新时仅允许当前活跃令牌通过。 */
    internal fun claimProgressRequest(token: ProgressToken?): Pair<ProgressToken, Boolean> = synchronized(progressLock) {
        if (token == null) {
            val id = ++nextProgressId
            activeProgressTokenId = id
            ProgressToken(id) to true
        } else {
            token to (activeProgressTokenId == token.id)
        }
    }

    /** 主线程应用前再次核验令牌是否仍为当前活跃所有者，防止跨线程乱序任务反客为主。 */
    internal fun isProgressTokenActive(token: ProgressToken): Boolean = synchronized(progressLock) {
        activeProgressTokenId == token.id
    }

    /** 释放进度令牌所有权；传 `null` 强制清空，传入具体令牌仅在匹配当前活跃者时释放。 */
    internal fun releaseProgressToken(token: ProgressToken?): Boolean = synchronized(progressLock) {
        if (token == null) {
            val hadActive = activeProgressTokenId != 0L
            activeProgressTokenId = 0L
            hadActive
        } else if (activeProgressTokenId == token.id) {
            activeProgressTokenId = 0L
            true
        } else {
            false
        }
    }

    internal fun resetProgressStateForTest() {
        synchronized(progressLock) {
            nextProgressId = 0L
            activeProgressTokenId = 0L
        }
        activeProgress = null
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
                // 展示参数（位置/语义色/动作按钮可见性）变化时无缝重建提示条，并保留当前排队状态。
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
        val isCreate = token == null
        val (resolvedToken, allowed) = claimProgressRequest(token)
        if (!allowed) return resolvedToken
        runOnMain {
            progressOnMain(activity, colors, label, fraction, tone, onTap, resolvedToken, isCreate)
        }
        return resolvedToken
    }

    private fun progressOnMain(
        activity: Activity,
        colors: ClearViewColors,
        label: String,
        fraction: Float,
        tone: HostToastTone,
        onTap: (() -> Unit)?,
        token: ProgressToken,
        isCreate: Boolean,
    ) {
        if (!isProgressTokenActive(token)) return
        if (activity.isFinishing || activity.isDestroyed) {
            if (isCreate) releaseProgressToken(token)
            return
        }
        val overlay = HostOverlayStack.topOverlayFor(activity)
        if (overlay == null) {
            if (isCreate) releaseProgressToken(token)
            return
        }
        val decor = overlay.decor
        val ui = HostUi(activity, colors)
        val style = resolveProgressStyle(colors, tone)
        val existing = activeProgress?.get()
        if (!isCreate) {
            // 仅允许令牌严格匹配的活跃胶囊原地刷新，过期令牌既不可夺权也不得重建胶囊。
            if (existing == null || existing.closing || existing.token != token || existing.row.parent !== decor) {
                return
            }
            existing.labelView.text = label
            existing.labelView.setTextColor(style.fg)
            existing.ringView.setColors(style.ringColor, style.trackColor)
            existing.ringView.fraction = fraction
            existing.row.background = ui.rounded(style.bg, 999f, style.stroke, 0.75f)
            existing.row.contentDescription = label
            existing.row.setOnClickListener(onTap?.let { tap -> View.OnClickListener { tap() } })
            return
        }
        if (existing != null && existing.row.parent === decor && !existing.closing) {
            existing.token = token
            existing.labelView.text = label
            existing.labelView.setTextColor(style.fg)
            existing.ringView.setColors(style.ringColor, style.trackColor)
            existing.ringView.fraction = fraction
            existing.row.background = ui.rounded(style.bg, 999f, style.stroke, 0.75f)
            existing.row.contentDescription = label
            existing.row.setOnClickListener(onTap?.let { tap -> View.OnClickListener { tap() } })
            return
        }
        existing?.close()

        val ring = ProgressRingView(ui.viewContext, style.ringColor, style.trackColor, ui.dpF(3f)).apply {
            this.fraction = fraction
        }
        val textView = ui.text(label, ViewType.LABEL, style.fg, bold = true, maxLines = 1)
        val row = LinearLayout(ui.viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(style.bg, 999f, style.stroke, 0.75f)
            clipToOutline = true
            elevation = ui.dpF(HostDecorLayers.ELEVATION_TOAST_DP)
            minimumHeight = ui.dp(44)
            setPadding(ui.dp(10), ui.dp(8), ui.dp(16), ui.dp(8))
            addView(ring, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            addView(textView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = ui.dp(10)
            })
            isClickable = true
            isFocusable = true
            if (onTap != null) setOnClickListener { onTap() }
            contentDescription = label
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply {
            topMargin = HostInsets.top(decor) + ui.dp(16)
        }
        decor.addView(row, lp)

        val reduceMotion = HostMotionPolicy.isReduceMotion(activity)
        val holder = ProgressHolder(row, ring, textView, token, reduceMotion)
        val touchTarget = HostOverlayTouchTarget(row, layer = HostDecorLayers.TOUCH_LAYER_TOAST)
        touchTarget.attach(overlay.window)
        holder.touchTarget = touchTarget

        val unobserveInsets = HostInsets.observeInsets(row, includeIme = false) { edge ->
            lp.topMargin = edge.top + ui.dp(16)
            row.layoutParams = lp
        }
        holder.onCleanup = {
            unobserveInsets()
            touchTarget.detach()
        }
        row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                holder.onExternalDetach()
            }
        })

        if (reduceMotion) {
            row.alpha = 1f
        } else {
            row.alpha = 0f
            row.animate().alpha(1f).setDuration(160L).start()
        }
        activeProgress = WeakReference(holder)
    }

    /**
     * 收起顶部进度胶囊：传入 [token] 时仅在令牌与当前活跃进度一致时才关闭；传 `null` 强制关闭当前进度。
     */
    @JvmOverloads
    fun hideProgress(token: ProgressToken? = null) {
        if (!releaseProgressToken(token) && token != null) return
        runOnMain {
            val holder = activeProgress?.get() ?: return@runOnMain
            if (token != null && holder.token != token) return@runOnMain
            activeProgress = null
            holder.close()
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
        val row: View,
        val ringView: ProgressRingView,
        val labelView: TextView,
        var token: ProgressToken,
        private val reduceMotion: Boolean,
    ) {
        var onCleanup: (() -> Unit)? = null
        var touchTarget: HostOverlayTouchTarget? = null
        var closing = false
            private set

        fun cleanup() {
            onCleanup?.invoke()
            onCleanup = null
        }

        fun onExternalDetach() {
            terminate(externalDetach = true)
        }

        fun close() {
            terminate(externalDetach = false)
        }

        private fun terminate(externalDetach: Boolean) {
            if (closing) return
            closing = true
            touchTarget?.closing = true
            cleanup()
            if (activeProgress?.get() === this) {
                activeProgress = null
            }
            releaseProgressToken(token)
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
                field = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
                invalidate()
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
