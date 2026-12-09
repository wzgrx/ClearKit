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
 * 宿主进程零依赖悬浮提示与进度胶囊（与 App 端 `ClearToastHost` 视觉同源，不依赖宿主 Theme）：
 * - 支持语义色调 [HostToastTone]、可选 ≥44dp 动作按钮（「撤销」「查看」）、按住暂停计时与无障碍推荐超时；
 * - 默认 `INFO` 态使用 `inverseSurface` / `onInverseSurface` / `inverseAccent`，彻底杜绝暗色前景贴暗底对比度不足；
 * - 支持顶部环形进度胶囊（如批量保存/适配中），零硬编码色值，再次调用原地刷新不闪烁。
 */
object HostToast {
    private val main = Handler(Looper.getMainLooper())
    private var activeSnack: WeakReference<SnackHolder>? = null
    private var activeProgress: WeakReference<ProgressHolder>? = null

    fun dismissIfMessage(message: String) {
        activeSnack?.get()?.takeIf { it.message == message }?.close()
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
        onAction: (() -> Unit)? = null,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        activeSnack?.get()?.close()

        val ui = HostUi(activity, colors)
        val style = resolveToastStyle(colors, tone)
        val subFg = withAlpha(style.fg, 0xCC)

        val textCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(message, ViewType.BODY, style.fg, bold = true, maxLines = 2))
            if (!detail.isNullOrEmpty()) {
                addView(ui.text(detail, ViewType.CAPTION, subFg, maxLines = 2).apply {
                    setPadding(0, ui.dp(2), 0, 0)
                })
            }
        }

        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(style.bg, ViewRadius.SMALL, style.stroke, 0.75f)
            elevation = ui.dpF(8f)
            setPadding(ui.dp(16), ui.dp(10), ui.dp(if (action != null) 10 else 16), ui.dp(10))
            addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }

        val timeoutMs = HostToastTiming.timeout(
            requestedMs = durationMs,
            hasAction = action != null,
            accessibilityRecommendedMs = recommendedTimeout(activity, durationMs, action != null),
        )
        val holder = SnackHolder(row, message, timeoutMs)

        if (action != null && onAction != null) {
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
                    holder.close()
                    onAction()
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

        val unobserveInsets = HostInsets.observeInsets(row, includeIme = !top) { edge ->
            if (top) {
                lp.setMargins(sideMargin + edge.left, edge.top + ui.dp(10), sideMargin + edge.right, 0)
            } else {
                lp.setMargins(sideMargin + edge.left, 0, sideMargin + edge.right, edge.bottom + ui.dp(20))
            }
            row.layoutParams = lp
        }
        holder.onCleanup = unobserveInsets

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
                holder.cleanup()
            }
        })

        row.alpha = 0f
        row.translationY = ui.dpF(if (top) -24f else 24f)
        row.animate().alpha(1f).translationY(0f).setDuration(180L).start()
        holder.schedule(timeoutMs)
        activeSnack = WeakReference(holder)
    }

    /** 顶部环形进度胶囊：再次调用原地更新文案、进度与主题色调，调用 [hideProgress] 收起。 */
    fun progress(
        activity: Activity,
        colors: ClearViewColors,
        label: String,
        fraction: Float,
        tone: HostToastTone = HostToastTone.INFO,
        onTap: (() -> Unit)? = null,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val ui = HostUi(activity, colors)
        val style = resolveProgressStyle(colors, tone)
        val existing = activeProgress?.get()
        if (existing != null && existing.row.parent === decor && !existing.closing) {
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

        val ring = ProgressRingView(activity, style.ringColor, style.trackColor, ui.dpF(3f)).apply {
            this.fraction = fraction
        }
        val textView = ui.text(label, ViewType.LABEL, style.fg, bold = true, maxLines = 1)
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(style.bg, 999f, style.stroke, 0.75f)
            elevation = ui.dpF(8f)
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
        }

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply {
            topMargin = HostInsets.top(decor) + ui.dp(16)
        }
        decor.addView(row, lp)

        val holder = ProgressHolder(row, ring, textView)
        val unobserveInsets = HostInsets.observeInsets(row, includeIme = false) { edge ->
            lp.topMargin = edge.top + ui.dp(16)
            row.layoutParams = lp
        }
        holder.onCleanup = unobserveInsets
        row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                holder.cleanup()
            }
        })

        row.alpha = 0f
        row.animate().alpha(1f).setDuration(160L).start()
        activeProgress = WeakReference(holder)
    }

    fun hideProgress() {
        activeProgress?.get()?.close()
        activeProgress = null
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
        val am = activity.getSystemService(AccessibilityManager::class.java) ?: return null
        val flags = AccessibilityManager.FLAG_CONTENT_TEXT or (if (hasAction) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0)
        return am.getRecommendedTimeoutMillis(durationMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), flags).toLong()
    }

    private class SnackHolder(
        private val row: View,
        val message: String,
        private val initialTimeoutMs: Long,
    ) {
        private val expire = Runnable { close() }
        private var deadline = 0L
        private var remaining = initialTimeoutMs
        private var holding = false
        var onCleanup: (() -> Unit)? = null
        var closing = false
            private set

        fun schedule(delayMs: Long) {
            main.removeCallbacks(expire)
            deadline = SystemClock.uptimeMillis() + delayMs
            main.postDelayed(expire, delayMs)
        }

        fun onHold(down: Boolean) {
            if (closing || down == holding) return
            holding = down
            if (down) {
                main.removeCallbacks(expire)
                remaining = (deadline - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            } else {
                schedule(HostToastTiming.afterRelease(remaining))
            }
        }

        fun cleanup() {
            main.removeCallbacks(expire)
            onCleanup?.invoke()
            onCleanup = null
        }

        fun close() {
            if (closing) return
            closing = true
            cleanup()
            row.animate().alpha(0f).setDuration(150L).withEndAction {
                (row.parent as? ViewGroup)?.removeView(row)
            }.start()
        }
    }

    private class ProgressHolder(
        val row: View,
        val ringView: ProgressRingView,
        val labelView: TextView,
    ) {
        var onCleanup: (() -> Unit)? = null
        var closing = false
            private set

        fun cleanup() {
            onCleanup?.invoke()
            onCleanup = null
        }

        fun close() {
            if (closing) return
            closing = true
            cleanup()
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
                field = value.coerceIn(0f, 1f)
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
