package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.abs

/** 顶部适配/状态浮卡展示模式（v2.5.0）。 */
enum class HostAdaptCardMode {
    ADAPTING,
    RESULT,
    WARNING,
    NOTICE,
}

/** 顶部适配/状态浮卡纯 UI 数据模型（与具体宿主/DexAdapt 解耦，v2.5.0）。 */
data class HostAdaptCardState(
    val mode: HostAdaptCardMode,
    val title: String,
    val subtitle: String = "",
    val statusBadge: String? = null,
    val tone: HostToastTone = HostToastTone.INFO,
    val progress: Float? = null,
    val indeterminate: Boolean = false,
    val counterLeft: String? = null,
    val counterRight: String? = null,
    val headActionLabel: String? = null,
    val onHeadAction: (() -> Unit)? = null,
    val primaryActionLabel: String? = null,
    val onPrimaryAction: (() -> Unit)? = null,
    val secondaryActionLabel: String? = null,
    val onSecondaryAction: (() -> Unit)? = null,
    val autoCloseMs: Long = 0L,
    /** 上滑或点“稍后”时可折叠成右侧边沿小胶囊的提示文案（如 `"重开生效 3"`），为空则直接收起。 */
    val collapsedPillLabel: String? = null,
)

/**
 * 顶部状态浮卡抑制策略纯函数（v2.5.0，100% JVM 可单测）：
 * 自动在开屏页、全屏横屏、分屏小窗与画中画（PiP）场景退避抑制，待用户切回常规页面时由 [HostAdaptCard.moveTo] 自动显现。
 */
object HostAdaptSuppressionPolicy {
    fun isSuitable(
        finishingOrDestroyed: Boolean,
        isLandscape: Boolean,
        inMultiWindow: Boolean,
        inPictureInPicture: Boolean,
        splashActive: Boolean = false,
    ): Boolean = !finishingOrDestroyed &&
        !isLandscape &&
        !inMultiWindow &&
        !inPictureInPicture &&
        !splashActive

    fun isSuitable(activity: Activity, splashActive: Boolean = false): Boolean {
        val cfg = activity.resources?.configuration
        val landscape = cfg != null && cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
        return isSuitable(
            finishingOrDestroyed = activity.isFinishing || activity.isDestroyed,
            isLandscape = landscape,
            inMultiWindow = activity.isInMultiWindowMode,
            inPictureInPicture = activity.isInPictureInPictureMode,
            splashActive = splashActive,
        )
    }
}

/**
 * 宿主进程跨 Activity 顶部适配与状态浮卡（v2.5.0，零 Compose / 零 AndroidX / 零 `R.*`）：
 * - 支持进度条（确定/不确定）、状态标签、主/次操作按钮与上滑收折为右侧可拖拽边沿小胶囊；
 * - 支持跨 Activity 无缝迁移 [moveTo]（开屏 → 首页状态不丢）；
 * - 内置开屏/全屏/分屏/PiP 自动退避抑制策略（[HostAdaptSuppressionPolicy]），挂载至 [HostOverlayStack.topOverlayFor] 并接入 [HostTouchGate]。
 */
class HostAdaptCard(private var colors: ClearViewColors) {
    private val main = Handler(Looper.getMainLooper())
    private var currentState: HostAdaptCardState? = null
    private var collapsedPillText: String? = null
    private var collapsedOriginState: HostAdaptCardState? = null
    private var dismissedToBackground = false

    private var cardHolder: CardHolder? = null
    private var pillHolder: PillHolder? = null
    private val autoCloseTask = Runnable { dismiss(animate = true) }

    val isShowing: Boolean get() = cardHolder?.view?.isAttachedToWindow == true
    val isCollapsedToPill: Boolean get() = collapsedPillText != null
    val state: HostAdaptCardState? get() = currentState
    internal fun restorableState(): HostAdaptCardState? = currentState ?: collapsedOriginState

    /** 更新配色并热刷当前可见卡片。 */
    fun updateColors(newColors: ClearViewColors) {
        colors = newColors
        val act = cardHolder?.activityRef?.get() ?: pillHolder?.activityRef?.get() ?: return
        val s = currentState
        if (s != null && cardHolder != null) {
            cardHolder?.detach()
            cardHolder = null
            attachCard(act, s, entering = false)
        } else if (collapsedPillText != null && pillHolder != null) {
            pillHolder?.detach()
            pillHolder = null
            attachPill(act, collapsedPillText.orEmpty())
        }
    }

    /** 展示或原地更新顶部浮卡；若当前处于横屏/分屏/PiP/开屏则先卸除旧浮卡并记下状态，待 [moveTo] 进入常规页后自动浮现。 */
    @JvmOverloads
    fun show(
        activity: Activity?,
        state: HostAdaptCardState,
        splashActive: Boolean = false,
    ) {
        dismissedToBackground = false
        collapsedPillText = null
        collapsedOriginState = null
        removePill()
        currentState = state
        main.removeCallbacks(autoCloseTask)

        if (activity == null || !HostAdaptSuppressionPolicy.isSuitable(activity, splashActive)) {
            cardHolder?.detach()
            cardHolder = null
            removePill()
        } else {
            val existing = cardHolder
            if (existing != null && existing.activityRef.get() === activity && existing.view.isAttachedToWindow) {
                existing.render(state, animateProgress = true)
            } else {
                existing?.detach()
                cardHolder = null
                attachCard(activity, state, entering = true)
            }
        }
        if (state.autoCloseMs > 0L) {
            main.postDelayed(autoCloseTask, state.autoCloseMs)
        }
    }

    /** 原地平滑更新当前进度（折叠成胶囊或后台收起时同步保留最新进度，可见时仅原地更新进度条与计数而不打断按钮点击）。 */
    @JvmOverloads
    fun updateProgress(
        fraction: Float,
        counterLeft: String? = null,
        counterRight: String? = null,
    ) {
        val s = currentState ?: collapsedOriginState ?: return
        val safeFraction = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
        val next = s.copy(
            progress = safeFraction,
            indeterminate = false,
            counterLeft = counterLeft ?: s.counterLeft,
            counterRight = counterRight ?: s.counterRight,
        )
        if (collapsedPillText != null && currentState == null) {
            collapsedOriginState = next
        } else {
            currentState = next
            cardHolder?.updateProgress(next)
        }
    }

    /** 将卡片收折为右侧可上下拖拽的边沿小胶囊（如 `"重开生效 3"`）；重复折叠时清理旧胶囊并保留原状态。 */
    fun collapseToEdgePill(activity: Activity?, pillLabel: String) {
        if (pillLabel.isBlank()) {
            dismiss(animate = true)
            return
        }
        val origin = currentState ?: collapsedOriginState
        removePill()
        collapsedOriginState = origin
        collapsedPillText = pillLabel
        dismiss(animate = true, keepCollapsedPill = true)
        if (activity != null && HostAdaptSuppressionPolicy.isSuitable(activity)) {
            attachPill(activity, pillLabel)
        }
    }

    /** 跨 Activity 迁移当前展示中的卡片或边沿小胶囊；进入禁止展示场景时主动清理旧卡片与旧胶囊并保留待恢复状态。 */
    @JvmOverloads
    fun moveTo(activity: Activity, splashActive: Boolean = false) {
        if (!HostAdaptSuppressionPolicy.isSuitable(activity, splashActive)) {
            cardHolder?.detach()
            cardHolder = null
            removePill()
            return
        }
        val pillText = collapsedPillText
        if (pillText != null && currentState == null) {
            val curPill = pillHolder
            if (curPill != null && curPill.activityRef.get() === activity && curPill.view.isAttachedToWindow) return
            curPill?.detach()
            pillHolder = null
            attachPill(activity, pillText)
            return
        }
        val s = currentState ?: return
        if (dismissedToBackground) return
        val cur = cardHolder
        if (cur != null && cur.activityRef.get() === activity && cur.view.isAttachedToWindow) return
        cur?.detach()
        cardHolder = null
        attachCard(activity, s, entering = cur == null)
    }

    /** 收起卡片并清理状态（传 `keepState = true` 时进入后台，后续进度仍可继续刷新）。 */
    @JvmOverloads
    fun dismiss(animate: Boolean = true, keepState: Boolean = false, keepCollapsedPill: Boolean = false) {
        main.removeCallbacks(autoCloseTask)
        val holder = cardHolder
        cardHolder = null
        if (keepState) {
            dismissedToBackground = true
        } else {
            currentState = null
        }
        if (!keepCollapsedPill) {
            collapsedPillText = null
            collapsedOriginState = null
            removePill()
        }
        if (holder != null) {
            if (!animate || HostMotionPolicy.isReduceMotion(holder.view.context) || !holder.view.isAttachedToWindow) {
                holder.detach()
            } else {
                holder.touchTarget.closing = true
                holder.view.animate()
                    .alpha(0f)
                    .translationY(-holder.ui.dpF(24f))
                    .setDuration(180L)
                    .withEndAction { holder.detach() }
                    .start()
            }
        }
    }

    private fun attachCard(activity: Activity, state: HostAdaptCardState, entering: Boolean) {
        val overlay = HostOverlayStack.topOverlayFor(activity) ?: return
        val ui = HostUi(activity, colors)
        val holder = CardHolder(activity, ui, colors, ::onCardSwipedUp)
        holder.render(state, animateProgress = false)
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP,
        ).apply {
            val side = ui.dp(12)
            setMargins(side, HostInsets.top(overlay.decor) + ui.dp(8), side, 0)
        }
        overlay.decor.addView(holder.view, lp)
        holder.attach(overlay.window) { edge ->
            lp.topMargin = edge.top + ui.dp(8)
            holder.view.layoutParams = lp
        }
        cardHolder = holder

        if (entering && !HostMotionPolicy.isReduceMotion(activity)) {
            holder.view.alpha = 0f
            holder.view.translationY = -ui.dpF(36f)
            holder.view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(260L)
                .setInterpolator(HostSpringInterpolator(0.80f, 10f))
                .start()
        }
    }

    private fun onCardSwipedUp() {
        val act = cardHolder?.activityRef?.get()
        val s = currentState
        when {
            s == null -> dismiss(animate = true)
            !s.collapsedPillLabel.isNullOrBlank() -> collapseToEdgePill(act, s.collapsedPillLabel)
            s.mode == HostAdaptCardMode.ADAPTING -> dismiss(animate = true, keepState = true)
            else -> dismiss(animate = true)
        }
    }

    @SuppressLint("RtlHardcoded")
    private fun attachPill(activity: Activity, label: String) {
        removePill()
        val overlay = HostOverlayStack.topOverlayFor(activity) ?: return
        val ui = HostUi(activity, colors)
        val actRef = WeakReference(activity)
        val holder = PillHolder(activity, ui, colors, label) {
            val origin = collapsedOriginState
            val act = actRef.get()
            if (origin != null && act != null && !act.isFinishing && !act.isDestroyed) {
                show(act, origin)
            } else {
                removePill()
                collapsedPillText = null
            }
        }
        val safeVp = HostInsets.safeViewport(activity, includeIme = false)
        val topMarginPx = (safeVp.top + (safeVp.height() * 0.34f).toInt()).coerceAtLeast(safeVp.top + ui.dp(16))
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.RIGHT,
        ).apply {
            setMargins(0, topMarginPx, 0, 0)
        }
        overlay.decor.addView(holder.view, lp)
        holder.attach(overlay.window)
        pillHolder = holder
    }

    private fun removePill() {
        pillHolder?.detach()
        pillHolder = null
    }

    private class CardHolder(
        activity: Activity,
        val ui: HostUi,
        private val colors: ClearViewColors,
        private val onSwipedUp: () -> Unit,
    ) {
        val activityRef = WeakReference(activity)
        private val progressBarView = ui.progressBar(0f, HostToastTone.INFO, heightDp = 6f)
        val view: LinearLayout = LinearLayout(ui.viewContext).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.smoothRounded(colors.surface, ViewRadius.CARD, colors.line, 0.75f)
            clipToOutline = true
            elevation = ui.dpF(HostDecorLayers.ELEVATION_ADAPT_CARD_DP)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val touchTarget = HostOverlayTouchTarget(view, HostDecorLayers.TOUCH_LAYER_ADAPT_CARD)
        private var unobserveInsets: (() -> Unit)? = null
        private var attachListener: View.OnAttachStateChangeListener? = null
        private var cleaned = false
        private var progressBarAttached = false
        private var counterRowView: LinearLayout? = null
        private var counterLeftView: TextView? = null
        private var counterRightView: TextView? = null

        /** 仅原地更新进度条与左右计数器，不执行 `removeAllViews()`，避免打断正在进行的按钮点击手势。 */
        fun updateProgress(state: HostAdaptCardState) {
            if (!progressBarAttached) {
                render(state, animateProgress = true)
                return
            }
            progressBarView.setTone(state.tone)
            val target = if (state.indeterminate) 0.35f else (state.progress ?: 0f)
            progressBarView.setProgress(target, animate = true)
            val hasCounters = !state.counterLeft.isNullOrBlank() || !state.counterRight.isNullOrBlank()
            counterLeftView?.text = state.counterLeft.orEmpty()
            counterRightView?.text = state.counterRight.orEmpty()
            counterRowView?.visibility = if (hasCounters) View.VISIBLE else View.GONE
        }

        fun render(state: HostAdaptCardState, animateProgress: Boolean) {
            view.removeAllViews()
            (progressBarView.parent as? ViewGroup)?.removeView(progressBarView)
            progressBarAttached = false
            counterRowView = null
            counterLeftView = null
            counterRightView = null

            // 头部行：矢量状态徽章 + 标题/副标题 + 状态标签/顶部操作按钮
            val header = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val iconKind = when (state.tone) {
                    HostToastTone.OK -> HostIcon.Check
                    HostToastTone.WARN, HostToastTone.DANGER -> HostIcon.Alert
                    HostToastTone.INFO -> HostIcon.Sparkle
                }
                val iconBg = when (state.tone) {
                    HostToastTone.OK -> colors.okSoft
                    HostToastTone.WARN -> colors.warnSoft
                    HostToastTone.DANGER -> colors.dangerSoft
                    HostToastTone.INFO -> colors.accentSoft
                }
                val iconFg = when (state.tone) {
                    HostToastTone.OK -> colors.onOkSoft
                    HostToastTone.WARN -> colors.onWarnSoft
                    HostToastTone.DANGER -> colors.onDangerSoft
                    HostToastTone.INFO -> colors.accentInk
                }
                val badgeBox = FrameLayout(ui.viewContext).apply {
                    background = ui.smoothRounded(iconBg, ViewRadius.BLOCK)
                    clipToOutline = true
                    addView(
                        ui.icon(iconKind, iconFg, sizeDp = 16),
                        FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER),
                    )
                }
                addView(badgeBox, LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)))

                val textCol = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    val titleRow = LinearLayout(ui.viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(ui.text(state.title, ViewType.ITEM, colors.text, bold = true, maxLines = 2))
                        if (!state.statusBadge.isNullOrBlank()) {
                            addView(
                                ui.badge(state.statusBadge, state.tone),
                                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                    marginStart = ui.dp(6)
                                },
                            )
                        }
                    }
                    addView(titleRow)
                    if (state.subtitle.isNotBlank()) {
                        addView(ui.text(state.subtitle, ViewType.CAPTION, colors.textSecondary, maxLines = 3).apply {
                            setPadding(0, ui.dp(2), 0, 0)
                        })
                    }
                }
                addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = ui.dp(10)
                })

                if (!state.headActionLabel.isNullOrBlank() && state.onHeadAction != null) {
                    val headBtn = ui.text(state.headActionLabel, ViewType.LABEL, colors.accentInk, bold = true, maxLines = 1).apply {
                        gravity = Gravity.CENTER
                        setPadding(ui.dp(12), 0, ui.dp(12), 0)
                        ui.compactTarget(this, colors.accentSoft, visualHeightDp = 32)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            HostHaptics.perform(this, HostHaptic.TICK)
                            state.onHeadAction.invoke()
                        }
                    }
                    addView(headBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = ui.dp(6)
                    })
                }
            }
            view.addView(header)

            // 进度条
            val showProgress = state.progress != null || state.indeterminate
            if (showProgress) {
                progressBarView.setTone(state.tone)
                val target = if (state.indeterminate) 0.35f else (state.progress ?: 0f)
                progressBarView.setProgress(target, animate = animateProgress)
                view.addView(
                    progressBarView,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(6)).apply {
                        topMargin = ui.dp(10)
                    },
                )
                progressBarAttached = true
            }

            val hasCounters = !state.counterLeft.isNullOrBlank() || !state.counterRight.isNullOrBlank()
            if (showProgress || hasCounters) {
                val leftTv = ui.text(state.counterLeft.orEmpty(), ViewType.CAPTION, colors.textSecondary, maxLines = 1)
                val rightTv = ui.text(state.counterRight.orEmpty(), ViewType.CAPTION, colors.textSecondary, bold = true, maxLines = 1)
                val counterRow = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    visibility = if (hasCounters) View.VISIBLE else View.GONE
                    addView(leftTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(rightTv)
                }
                counterRowView = counterRow
                counterLeftView = leftTv
                counterRightView = rightTv
                view.addView(
                    counterRow,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = ui.dp(6)
                    },
                )
            }

            // 底部双按钮区
            if (!state.primaryActionLabel.isNullOrBlank() || !state.secondaryActionLabel.isNullOrBlank()) {
                val btnRow = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    if (!state.secondaryActionLabel.isNullOrBlank()) {
                        val sec = ui.pillButton(state.secondaryActionLabel, primary = false, outline = true) {
                            HostHaptics.perform(this, HostHaptic.TICK)
                            state.onSecondaryAction?.invoke()
                        }
                        addView(
                            sec,
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (!state.primaryActionLabel.isNullOrBlank()) marginEnd = ui.dp(8)
                            },
                        )
                    }
                    if (!state.primaryActionLabel.isNullOrBlank()) {
                        val pri = ui.pillButton(state.primaryActionLabel, primary = true, danger = state.tone == HostToastTone.DANGER) {
                            HostHaptics.perform(this, HostHaptic.CONFIRM)
                            state.onPrimaryAction?.invoke()
                        }
                        addView(pri, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f))
                    }
                }
                view.addView(
                    btnRow,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = ui.dp(10)
                    },
                )
            }
            view.contentDescription = listOf(state.title, state.subtitle).filter { it.isNotBlank() }.joinToString("，")
        }

        @SuppressLint("ClickableViewAccessibility")
        fun attach(window: android.view.Window?, onEdgeChanged: (HostEdgeInsets) -> Unit) {
            touchTarget.attach(window)
            unobserveInsets = HostInsets.observeInsets(view, includeIme = false, onChange = onEdgeChanged)
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}
                override fun onViewDetachedFromWindow(v: View) {
                    cleanupBindings()
                }
            }
            attachListener = listener
            view.addOnAttachStateChangeListener(listener)
            var downY = 0f
            val dismissSlop = ui.dpF(34f)
            view.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> downY = ev.rawY
                    MotionEvent.ACTION_MOVE -> v.translationY = (ev.rawY - downY).coerceAtMost(0f)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (ev.actionMasked == MotionEvent.ACTION_UP && v.translationY < -dismissSlop) {
                            onSwipedUp()
                        } else if (HostMotionPolicy.isReduceMotion(v.context)) {
                            v.translationY = 0f
                        } else {
                            v.animate().translationY(0f).setDuration(160L).start()
                        }
                    }
                }
                true
            }
        }

        private fun cleanupBindings() {
            if (cleaned) return
            cleaned = true
            view.animate().cancel()
            attachListener?.let(view::removeOnAttachStateChangeListener)
            attachListener = null
            touchTarget.detach()
            unobserveInsets?.invoke()
            unobserveInsets = null
        }

        fun detach() {
            cleanupBindings()
            (view.parent as? ViewGroup)?.removeView(view)
        }
    }

    private class PillHolder(
        activity: Activity,
        private val ui: HostUi,
        colors: ClearViewColors,
        label: String,
        private val onTap: () -> Unit,
    ) {
        val activityRef = WeakReference(activity)
        val view: TextView = ui.text(label, ViewType.LABEL, colors.onAccent, bold = true, maxLines = 1).apply {
            gravity = Gravity.CENTER
            minimumHeight = ui.dp(44)
            setPadding(ui.dp(14), 0, ui.dp(12), 0)
            background = GradientDrawable().apply {
                setColor(colors.accent)
                val r = ui.dpF(22f)
                cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            }
            elevation = ui.dpF(HostDecorLayers.ELEVATION_ADAPT_CARD_DP)
            isClickable = true
            isFocusable = true
            contentDescription = "$label，点击展开详情"
            setOnClickListener {
                HostHaptics.perform(this, HostHaptic.TICK)
                onTap()
            }
        }
        private val touchTarget = HostOverlayTouchTarget(view, HostDecorLayers.TOUCH_LAYER_ADAPT_CARD)
        private var attachListener: View.OnAttachStateChangeListener? = null
        private var cleaned = false

        @SuppressLint("ClickableViewAccessibility")
        fun attach(window: android.view.Window?) {
            val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
            var downY = 0f
            var startTop = 0
            var dragging = false
            view.setOnTouchListener { v, ev ->
                val lp = v.layoutParams as? FrameLayout.LayoutParams ?: return@setOnTouchListener false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downY = ev.rawY
                        startTop = lp.topMargin
                        dragging = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = ev.rawY - downY
                        if (!dragging && abs(dy) > slop) dragging = true
                        if (dragging) {
                            val parentH = (v.parent as? View)?.height?.takeIf { it > 0 } ?: 1600
                            val minTop = (parentH * 0.12f).toInt()
                            val maxTop = (parentH * 0.84f).toInt().coerceAtLeast(minTop)
                            lp.topMargin = (startTop + dy.toInt()).coerceIn(minTop, maxTop)
                            v.layoutParams = lp
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!dragging) {
                            v.performClick()
                        }
                    }
                }
                true
            }
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}
                override fun onViewDetachedFromWindow(v: View) {
                    cleanupBindings()
                }
            }
            attachListener = listener
            view.addOnAttachStateChangeListener(listener)
            touchTarget.attach(window)
        }

        private fun cleanupBindings() {
            if (cleaned) return
            cleaned = true
            attachListener?.let(view::removeOnAttachStateChangeListener)
            attachListener = null
            touchTarget.detach()
        }

        fun detach() {
            cleanupBindings()
            (view.parent as? ViewGroup)?.removeView(view)
        }
    }
}
