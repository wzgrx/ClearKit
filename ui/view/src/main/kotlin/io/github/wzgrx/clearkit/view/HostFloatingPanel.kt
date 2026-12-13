package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * 悬浮窗拖拽/缩放期视口重排防抖器（v2.5.0，100% JVM 可单测）：
 * 交互期间挂起 `onGlobalLayout` / Insets 触发的重排，松手后自动一次性补刷，彻底消除拖拽反馈环抖动。
 */
class FloatingViewportReflow {
    private var interacting = false
    private var pendingReflow: (() -> Unit)? = null

    val isInteracting: Boolean get() = interacting

    fun beginInteraction() {
        interacting = true
    }

    /** 若当前不在交互则立即执行 [action]；若正在拖拽/缩放则登记为待补刷动作。 */
    fun requestOrDefer(action: () -> Unit) {
        if (interacting) {
            pendingReflow = action
        } else {
            action()
        }
    }

    /** 结束拖拽/缩放并补刷期间挂起的最新重排。 */
    fun endInteraction() {
        interacting = false
        val task = pendingReflow
        pendingReflow = null
        task?.invoke()
    }
}

/**
 * 悬浮窗单指手势防多指干扰滤流器（v2.5.0，100% JVM 可单测）：
 * 当第二根手指落下（`ACTION_POINTER_DOWN`）时立即终止当前单指拖拽并指示发出取消信号，
 * 避免多指抬手误触发点击或把窗口甩飞。
 */
class FloatingPointerStream {
    private var activePointerId: Int = INVALID_POINTER
    private var cancelledByMultiTouch: Boolean = false

    val isActive: Boolean get() = activePointerId != INVALID_POINTER && !cancelledByMultiTouch

    /** 处理按下主手指；返回 true 表示接受该手指。 */
    fun onDown(pointerId: Int): Boolean {
        activePointerId = pointerId
        cancelledByMultiTouch = false
        return true
    }

    /** 处理移动事件；仅主手指且未被多指打断时返回 true。 */
    fun onMove(pointerId: Int): Boolean =
        !cancelledByMultiTouch && activePointerId == pointerId

    /** 第二根手指落下：标记中断并返回 true（调用方应立即中止拖拽并回退/提交安全态）。 */
    fun onSecondaryPointerDown(): Boolean {
        if (activePointerId == INVALID_POINTER || cancelledByMultiTouch) return false
        cancelledByMultiTouch = true
        return true
    }

    /** 手势结束或取消；返回手势结束前是否保持有效单指流。 */
    fun onEnd(): Boolean {
        val valid = activePointerId != INVALID_POINTER && !cancelledByMultiTouch
        activePointerId = INVALID_POINTER
        cancelledByMultiTouch = false
        return valid
    }

    companion object {
        const val INVALID_POINTER = -1
    }
}

/** 宿主非模态悬浮面板配置（规范 v2.3.0，反哺自 `InHostFloatingSurfaceKit`）。 */
data class HostFloatingPanelConfig(
    val title: String,
    val subtitle: String? = null,
    val initialWidthDp: Int = 312,
    val initialHeightDp: Int = 380,
    val minWidthDp: Int = 240,
    val minHeightDp: Int = 220,
    val initialNormX: Float = 0.5f,
    val initialNormY: Float = 0.25f,
    val opacityPct: Int = 96,
    val passThroughOutside: Boolean = false,
    val resizable: Boolean = true,
    val locked: Boolean = false,
    val idleFadeDelayMs: Long = 0L,
    val idleAlpha: Float = 0.72f,
)

/** 宿主悬浮面板尺寸、可读性不透明度下限与双底角缩放纯函数（100% JVM 可单测）。 */
object HostFloatingPanelMath {
    const val MIN_OPACITY_PCT = 20
    const val MAX_OPACITY_PCT = 100

    /**
     * 强制底面可读性不透明度下限：
     * - 未开启外围穿透时，浅色 ≥ 94%、深色 ≥ 92%，防止宿主底层文字透出污染可读性；
     * - 开启外围穿透时，允许透视底层内容但保持 ≥ 60% 下限。
     */
    fun enforceReadabilityOpacityPct(
        rawPct: Int,
        dark: Boolean,
        passThroughOutside: Boolean = false,
    ): Int {
        val floor = when {
            passThroughOutside -> 60
            dark -> 92
            else -> 94
        }
        return rawPct.coerceIn(floor, MAX_OPACITY_PCT)
    }

    /** 双底角缩放计算：支持左下角（同步左移 `left`）与右下角，严格夹紧在安全视口与最小尺寸内。 */
    fun computeDualCornerResize(
        fromLeftCorner: Boolean,
        startLeftPx: Int,
        startWidthPx: Int,
        startHeightPx: Int,
        dxPx: Int,
        dyPx: Int,
        visLeft: Int,
        visTop: Int,
        visRight: Int,
        visBottom: Int,
        minWidthPx: Int,
        minHeightPx: Int,
        marginPx: Int,
        currentTopPx: Int,
    ): Triple<Int, Int, Int> {
        val safeLeft = visLeft + marginPx
        val safeRight = (visRight - marginPx).coerceAtLeast(safeLeft + minWidthPx)
        val safeBottom = (visBottom - marginPx).coerceAtLeast(visTop + marginPx + minHeightPx)
        val maxH = (safeBottom - currentTopPx).coerceAtLeast(minHeightPx)
        val newH = (startHeightPx + dyPx).coerceIn(minHeightPx, maxH)

        return if (fromLeftCorner) {
            val fixedRight = (startLeftPx + startWidthPx).coerceAtMost(safeRight)
            val maxW = (fixedRight - safeLeft).coerceAtLeast(minWidthPx)
            val newW = (startWidthPx - dxPx).coerceIn(minWidthPx, maxW)
            val newLeft = (fixedRight - newW).coerceIn(safeLeft, (safeRight - newW).coerceAtLeast(safeLeft))
            Triple(newLeft, newW, newH)
        } else {
            val clampedLeft = startLeftPx.coerceIn(safeLeft, (safeRight - minWidthPx).coerceAtLeast(safeLeft))
            val maxW = (safeRight - clampedLeft).coerceAtLeast(minWidthPx)
            val newW = (startWidthPx + dxPx).coerceIn(minWidthPx, maxW)
            Triple(clampedLeft, newW, newH)
        }
    }

    /** 将面板坐标归一化到 `[0f, 1f]`，便于跨横竖屏/分屏持久化。 */
    fun normalizePosition(
        leftPx: Int,
        topPx: Int,
        widthPx: Int,
        heightPx: Int,
        visLeft: Int,
        visTop: Int,
        visRight: Int,
        visBottom: Int,
        marginPx: Int,
    ): Pair<Float, Float> {
        val minX = visLeft + marginPx
        val maxX = (visRight - widthPx - marginPx).coerceAtLeast(minX)
        val minY = visTop + marginPx
        val maxY = (visBottom - heightPx - marginPx).coerceAtLeast(minY)
        val nx = if (maxX > minX) ((leftPx - minX).toFloat() / (maxX - minX)).coerceIn(0f, 1f) else 0.5f
        val ny = if (maxY > minY) ((topPx - minY).toFloat() / (maxY - minY)).coerceIn(0f, 1f) else 0.5f
        return nx to ny
    }

    /** 由归一化坐标反算像素位置 `(leftPx, topPx)`。 */
    fun denormalizePosition(
        normX: Float,
        normY: Float,
        widthPx: Int,
        heightPx: Int,
        visLeft: Int,
        visTop: Int,
        visRight: Int,
        visBottom: Int,
        marginPx: Int,
    ): Pair<Int, Int> {
        val minX = visLeft + marginPx
        val maxX = (visRight - widthPx - marginPx).coerceAtLeast(minX)
        val minY = visTop + marginPx
        val maxY = (visBottom - heightPx - marginPx).coerceAtLeast(minY)
        val x = (minX + ((maxX - minX) * normX.coerceIn(0f, 1f)).toInt()).coerceIn(minX, maxX)
        val y = (minY + ((maxY - minY) * normY.coerceIn(0f, 1f)).toInt()).coerceIn(minY, maxY)
        return x to y
    }
}

/**
 * 宿主进程零依赖非模态可拖可缩放悬浮面板（v2.5.0 强化版）：
 * - 纯矢量关闭与双底角缩放图标（[HostIcons]），彻底告别 Unicode 缺字；
 * - 非穿透态接入 [HostBackDispatcherCompat] 与 `KEYCODE_BACK` 防重复返回关闭；
 * - 拖拽与缩放接入 [FloatingViewportReflow] 与 [FloatingPointerStream]，消除抖动与多指误触，并遵守 [HostMotionPolicy.isReduceMotion]。
 */
class HostFloatingPanel private constructor(
    private val activityRef: WeakReference<Activity>,
    private val overlayRoot: FrameLayout,
    private val panelRoot: FrameLayout,
    private var colors: ClearViewColors,
    private var config: HostFloatingPanelConfig,
    private val onGeometryChanged: ((normX: Float, normY: Float, widthDp: Int, heightDp: Int) -> Unit)?,
    private val onDismissCallback: (() -> Unit)?,
) {
    private val main = Handler(Looper.getMainLooper())
    private var dismissed = false
    private var dismissFinished = false
    private var cleanupFn: (() -> Unit)? = null
    private var headerView: LinearLayout? = null
    private var titleView: TextView? = null
    private var subtitleView: TextView? = null
    private var locked: Boolean = config.locked
    private var currentOpacityPct: Int = HostFloatingPanelMath.enforceReadabilityOpacityPct(
        config.opacityPct,
        colors.dark,
        config.passThroughOutside,
    )

    private val idleFadeTask = Runnable {
        if (!dismissed && config.idleFadeDelayMs > 0L) {
            val targetAlpha = minOf(currentOpacityPct / 100f, config.idleAlpha.coerceIn(0.35f, 1f))
            if (HostMotionPolicy.isReduceMotion(panelRoot.context)) {
                panelRoot.alpha = targetAlpha
            } else {
                panelRoot.animate().alpha(targetAlpha).setDuration(220L).start()
            }
        }
    }

    val isShowing: Boolean get() = !dismissed && overlayRoot.parent != null

    fun setLocked(lock: Boolean) {
        locked = lock
    }

    fun setOpacityPct(rawPct: Int, dragging: Boolean = false) {
        if (dismissed) return
        currentOpacityPct = HostFloatingPanelMath.enforceReadabilityOpacityPct(rawPct, colors.dark, config.passThroughOutside)
        val alpha = currentOpacityPct / 100f
        val targetLayer = if (dragging || currentOpacityPct < 99) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
        if (panelRoot.layerType != targetLayer) {
            panelRoot.setLayerType(targetLayer, null)
        }
        panelRoot.animate().cancel()
        panelRoot.alpha = alpha
        if (!dragging) scheduleIdleFade()
    }

    fun updateColors(newColors: ClearViewColors) {
        colors = newColors
        val act = activityRef.get() ?: return
        val ui = HostUi(act, newColors)
        panelRoot.background = ui.smoothRounded(newColors.surface, ViewRadius.CARD, newColors.line, 0.75f)
        titleView?.setTextColor(newColors.text)
        subtitleView?.setTextColor(newColors.textSecondary)
        setOpacityPct(currentOpacityPct, dragging = false)
    }

    fun dismiss() {
        if (dismissed) return
        beginDismiss()
        if (HostMotionPolicy.isReduceMotion(panelRoot.context) || !panelRoot.isAttachedToWindow) {
            finishDismiss(removeOverlay = true)
            return
        }
        panelRoot.animate()
            .alpha(0f)
            .scaleX(0.95f)
            .scaleY(0.95f)
            .setDuration(150L)
            .withEndAction { finishDismiss(removeOverlay = true) }
            .start()
    }

    private fun beginDismiss() {
        dismissed = true
        main.removeCallbacks(idleFadeTask)
        cleanupFn?.invoke()
        cleanupFn = null
    }

    private fun finishDismiss(removeOverlay: Boolean) {
        if (dismissFinished) return
        dismissFinished = true
        if (!dismissed) beginDismiss()
        panelRoot.animate().cancel()
        panelRoot.setLayerType(View.LAYER_TYPE_NONE, null)
        if (removeOverlay) (overlayRoot.parent as? ViewGroup)?.removeView(overlayRoot)
        onDismissCallback?.invoke()
    }

    private fun wakeAndScheduleIdleFade() {
        if (dismissed) return
        main.removeCallbacks(idleFadeTask)
        panelRoot.animate().cancel()
        panelRoot.alpha = currentOpacityPct / 100f
        scheduleIdleFade()
    }

    private fun scheduleIdleFade() {
        main.removeCallbacks(idleFadeTask)
        if (!dismissed && config.idleFadeDelayMs > 0L) {
            main.postDelayed(idleFadeTask, config.idleFadeDelayMs)
        }
    }

    companion object {
        @SuppressLint("ClickableViewAccessibility")
        fun show(
            activity: Activity,
            colors: ClearViewColors,
            config: HostFloatingPanelConfig,
            headerExtra: (HostUi.(LinearLayout) -> Unit)? = null,
            onGeometryChanged: ((normX: Float, normY: Float, widthDp: Int, heightDp: Int) -> Unit)? = null,
            onDismiss: (() -> Unit)? = null,
            buildContent: HostUi.(LinearLayout) -> Unit,
        ): HostFloatingPanel? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val targetOverlay = HostOverlayStack.topOverlayFor(activity) ?: return null
            val decor = targetOverlay.decor
            val ui = HostUi(activity, colors)
            val density = ui.metrics.density.coerceAtLeast(1f)
            val marginPx = ui.dp(8)
            val reflow = FloatingViewportReflow()
            val backDedup = HostBackDedup()

            fun safeViewport(): Rect {
                val rect = HostInsets.safeViewport(activity, includeIme = true)
                val top = maxOf(rect.top, ui.dp(24))
                val right = maxOf(rect.right, rect.left + ui.dp(220))
                val bottom = maxOf(rect.bottom, top + ui.dp(180))
                return Rect(rect.left, top, right, bottom)
            }

            var instanceRef: HostFloatingPanel? = null
            val overlay = object : FrameLayout(ui.viewContext) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (!config.passThroughOutside && event.keyCode == KeyEvent.KEYCODE_BACK) {
                        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && !backDedup.isRepeated(SystemClock.uptimeMillis())) {
                            instanceRef?.dismiss()
                        }
                        return true
                    }
                    return super.dispatchKeyEvent(event)
                }
            }.apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                elevation = ui.dpF(HostDecorLayers.ELEVATION_FLOATING_PANEL_DP)
                if (!config.passThroughOutside) {
                    setBackgroundColor(0x28000000)
                    isClickable = true
                    isFocusableInTouchMode = true
                }
            }

            val vis = safeViewport()
            val availW = (vis.width() - marginPx * 2).coerceAtLeast(ui.dp(config.minWidthDp))
            val availH = (vis.height() - marginPx * 2).coerceAtLeast(ui.dp(config.minHeightDp))
            val initW = ui.dp(config.initialWidthDp).coerceIn(ui.dp(config.minWidthDp), availW)
            val initH = ui.dp(config.initialHeightDp).coerceIn(ui.dp(config.minHeightDp), availH)
            val (initX, initY) = HostFloatingPanelMath.denormalizePosition(
                normX = config.initialNormX,
                normY = config.initialNormY,
                widthPx = initW,
                heightPx = initH,
                visLeft = vis.left,
                visTop = vis.top,
                visRight = vis.right,
                visBottom = vis.bottom,
                marginPx = marginPx,
            )

            val panelRoot = FrameLayout(ui.viewContext).apply {
                background = ui.smoothRounded(colors.surface, ViewRadius.CARD, colors.line, 0.75f)
                clipToOutline = true
                isClickable = true
                elevation = ui.dpF(10f)
            }
            val panelLp = FrameLayout.LayoutParams(initW, initH, Gravity.TOP or Gravity.START).apply {
                leftMargin = initX
                topMargin = initY
            }

            val instance = HostFloatingPanel(
                activityRef = WeakReference(activity),
                overlayRoot = overlay,
                panelRoot = panelRoot,
                colors = colors,
                config = config,
                onGeometryChanged = onGeometryChanged,
                onDismissCallback = onDismiss,
            )
            instanceRef = instance

            if (!config.passThroughOutside) {
                overlay.setOnClickListener { instance.dismiss() }
            }

            val bodyCol = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }

            val titleTv = ui.text(config.title, ViewType.ITEM_STRONG, colors.text, bold = true, maxLines = 1)
            val subtitleTv = config.subtitle?.takeIf { it.isNotBlank() }?.let {
                ui.text(it, ViewType.CAPTION, colors.textSecondary, maxLines = 1)
            }
            instance.titleView = titleTv
            instance.subtitleView = subtitleTv

            val header = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setPadding(ui.dp(14), ui.dp(8), ui.dp(6), ui.dp(8))
                val titleCol = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(titleTv)
                    subtitleTv?.let { addView(it) }
                }
                addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (headerExtra != null) {
                    val extraRow = LinearLayout(ui.viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    ui.headerExtra(extraRow)
                    addView(extraRow)
                }
                val closeVisual = FrameLayout(ui.viewContext).apply {
                    background = ui.pill(colors.muted)
                    addView(
                        ui.icon(HostIcon.Close, colors.textSecondary, sizeDp = 16),
                        FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER),
                    )
                }
                val closeBtn = FrameLayout(ui.viewContext).apply {
                    contentDescription = "关闭悬浮面板"
                    isClickable = true
                    isFocusable = true
                    addView(closeVisual, FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER))
                    setOnClickListener {
                        HostHaptics.perform(this, HostHaptic.TICK)
                        instance.dismiss()
                    }
                }
                addView(closeBtn, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)).apply { marginStart = ui.dp(4) })
            }
            instance.headerView = header
            bodyCol.addView(header)
            bodyCol.addView(ui.divider(indentDp = 0f))

            val contentInner = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(if (config.resizable) 28 else 12))
            }
            ui.buildContent(contentInner)

            val scroll = ScrollView(ui.viewContext).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(
                    contentInner,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            bodyCol.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            panelRoot.addView(bodyCol)

            // 顶栏 360° 硬件零重排拖拽（接入多指防干扰与视口重排防抖）
            val slopPx = 6f * density
            val headerPointers = FloatingPointerStream()
            var dragDownX = 0f
            var dragDownY = 0f
            var dragStartLeft = 0
            var dragStartTop = 0
            var dragTargetLeft = 0
            var dragTargetTop = 0
            var draggingHeader = false

            fun commitHeaderDrag(lp: FrameLayout.LayoutParams, notify: Boolean) {
                if (draggingHeader && !instance.locked) {
                    lp.leftMargin = dragTargetLeft
                    lp.topMargin = dragTargetTop
                    panelRoot.translationX = 0f
                    panelRoot.translationY = 0f
                    panelRoot.layoutParams = lp
                    if (notify) {
                        val bounds = safeViewport()
                        val (nx, ny) = HostFloatingPanelMath.normalizePosition(
                            lp.leftMargin, lp.topMargin, lp.width, lp.height,
                            bounds.left, bounds.top, bounds.right, bounds.bottom, marginPx,
                        )
                        onGeometryChanged?.invoke(nx, ny, (lp.width / density).toInt(), (lp.height / density).toInt())
                    }
                }
                draggingHeader = false
                reflow.endInteraction()
                instance.scheduleIdleFade()
            }

            header.setOnTouchListener { v, ev ->
                val lp = panelRoot.layoutParams as? FrameLayout.LayoutParams ?: return@setOnTouchListener false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        headerPointers.onDown(ev.getPointerId(0))
                        reflow.beginInteraction()
                        instance.wakeAndScheduleIdleFade()
                        dragDownX = ev.rawX
                        dragDownY = ev.rawY
                        dragStartLeft = lp.leftMargin
                        dragStartTop = lp.topMargin
                        dragTargetLeft = dragStartLeft
                        dragTargetTop = dragStartTop
                        draggingHeader = false
                        true
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        if (headerPointers.onSecondaryPointerDown()) {
                            commitHeaderDrag(lp, notify = false)
                        }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!headerPointers.onMove(ev.getPointerId(0))) return@setOnTouchListener true
                        val dx = ev.rawX - dragDownX
                        val dy = ev.rawY - dragDownY
                        if (!draggingHeader && (abs(dx) > slopPx || abs(dy) > slopPx)) {
                            draggingHeader = true
                            if (instance.locked) HostHaptics.perform(v, HostHaptic.REJECT)
                        }
                        if (draggingHeader && !instance.locked) {
                            val bounds = safeViewport()
                            val minX = bounds.left + marginPx
                            val maxX = (bounds.right - lp.width - marginPx).coerceAtLeast(minX)
                            val minY = bounds.top + marginPx
                            val maxY = (bounds.bottom - lp.height - marginPx).coerceAtLeast(minY)
                            dragTargetLeft = (dragStartLeft + dx.toInt()).coerceIn(minX, maxX)
                            dragTargetTop = (dragStartTop + dy.toInt()).coerceIn(minY, maxY)
                            panelRoot.translationX = (dragTargetLeft - dragStartLeft).toFloat()
                            panelRoot.translationY = (dragTargetTop - dragStartTop).toFloat()
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val valid = headerPointers.onEnd() && ev.actionMasked == MotionEvent.ACTION_UP
                        commitHeaderDrag(lp, notify = valid)
                        true
                    }
                    else -> false
                }
            }

            if (config.resizable) {
                fun addCornerHandle(leftCorner: Boolean) {
                    val cornerGravity = Gravity.BOTTOM or if (leftCorner) Gravity.START else Gravity.END
                    val badge = FrameLayout(ui.viewContext).apply {
                        background = GradientDrawable().apply {
                            setColor((colors.accentSoft and 0x00FFFFFF) or 0xD9000000.toInt())
                            val rIn = ui.dpF(10f)
                            val rOut = ui.dpF(ViewRadius.CARD)
                            cornerRadii = if (leftCorner) {
                                floatArrayOf(0f, 0f, rIn, rIn, 0f, 0f, rOut, rOut)
                            } else {
                                floatArrayOf(rIn, rIn, 0f, 0f, rOut, rOut, 0f, 0f)
                            }
                        }
                        addView(
                            ui.icon(
                                icon = if (leftCorner) HostIcon.ResizeLeft else HostIcon.ResizeRight,
                                tintColor = colors.accentInk,
                                sizeDp = 14,
                                strokeWidthDp = 2.1f,
                            ),
                            FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER),
                        )
                    }
                    val handle = FrameLayout(ui.viewContext).apply {
                        isClickable = true
                        isFocusable = true
                        contentDescription = if (leftCorner) "左下角拖拽缩放" else "右下角拖拽缩放"
                        addView(badge, FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), cornerGravity))
                    }
                    val resizePointers = FloatingPointerStream()
                    var rDownX = 0f
                    var rDownY = 0f
                    var rStartLeft = 0
                    var rStartW = 0
                    var rStartH = 0
                    var resizing = false
                    val minWPx = ui.dp(config.minWidthDp)
                    val minHPx = ui.dp(config.minHeightDp)

                    handle.setOnTouchListener { v, ev ->
                        val lp = panelRoot.layoutParams as? FrameLayout.LayoutParams ?: return@setOnTouchListener false
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                resizePointers.onDown(ev.getPointerId(0))
                                reflow.beginInteraction()
                                instance.wakeAndScheduleIdleFade()
                                rDownX = ev.rawX
                                rDownY = ev.rawY
                                rStartLeft = lp.leftMargin
                                rStartW = lp.width.takeIf { it > 0 } ?: panelRoot.width
                                rStartH = lp.height.takeIf { it > 0 } ?: panelRoot.height
                                resizing = false
                                true
                            }
                            MotionEvent.ACTION_POINTER_DOWN -> {
                                if (resizePointers.onSecondaryPointerDown()) {
                                    resizing = false
                                    reflow.endInteraction()
                                }
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (!resizePointers.onMove(ev.getPointerId(0))) return@setOnTouchListener true
                                val dx = ev.rawX - rDownX
                                val dy = ev.rawY - rDownY
                                if (!resizing && (abs(dx) > slopPx || abs(dy) > slopPx)) {
                                    resizing = true
                                    if (instance.locked) HostHaptics.perform(v, HostHaptic.REJECT)
                                }
                                if (resizing && !instance.locked) {
                                    val bounds = safeViewport()
                                    val (newLeft, newW, newH) = HostFloatingPanelMath.computeDualCornerResize(
                                        fromLeftCorner = leftCorner,
                                        startLeftPx = rStartLeft,
                                        startWidthPx = rStartW,
                                        startHeightPx = rStartH,
                                        dxPx = dx.toInt(),
                                        dyPx = dy.toInt(),
                                        visLeft = bounds.left,
                                        visTop = bounds.top,
                                        visRight = bounds.right,
                                        visBottom = bounds.bottom,
                                        minWidthPx = minWPx,
                                        minHeightPx = minHPx,
                                        marginPx = marginPx,
                                        currentTopPx = lp.topMargin,
                                    )
                                    lp.leftMargin = newLeft
                                    lp.width = newW
                                    lp.height = newH
                                    panelRoot.layoutParams = lp
                                }
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                val valid = resizePointers.onEnd() && ev.actionMasked == MotionEvent.ACTION_UP
                                if (valid && resizing && !instance.locked) {
                                    val bounds = safeViewport()
                                    val (nx, ny) = HostFloatingPanelMath.normalizePosition(
                                        lp.leftMargin, lp.topMargin, lp.width, lp.height,
                                        bounds.left, bounds.top, bounds.right, bounds.bottom, marginPx,
                                    )
                                    onGeometryChanged?.invoke(nx, ny, (lp.width / density).toInt(), (lp.height / density).toInt())
                                }
                                resizing = false
                                reflow.endInteraction()
                                instance.scheduleIdleFade()
                                true
                            }
                            else -> false
                        }
                    }
                    panelRoot.addView(handle, FrameLayout.LayoutParams(ui.dp(44), ui.dp(44), cornerGravity))
                }
                addCornerHandle(leftCorner = true)
                addCornerHandle(leftCorner = false)
            }

            overlay.addView(panelRoot, panelLp)
            decor.addView(overlay)
            if (!config.passThroughOutside) {
                overlay.requestFocus()
            }

            val unregisterBack = if (!config.passThroughOutside) {
                HostBackDispatcherCompat.register(activity, dedup = backDedup) {
                    instance.dismiss()
                }
            } else {
                {}
            }

            val unobserve = HostInsets.observeInsets(overlay, includeIme = true) { _ ->
                reflow.requestOrDefer {
                    val bounds = safeViewport()
                    val lp = panelRoot.layoutParams as? FrameLayout.LayoutParams ?: return@requestOrDefer
                    val maxW = (bounds.width() - marginPx * 2).coerceAtLeast(ui.dp(config.minWidthDp))
                    val maxH = (bounds.height() - marginPx * 2).coerceAtLeast(ui.dp(config.minHeightDp))
                    lp.width = lp.width.coerceIn(ui.dp(config.minWidthDp), maxW)
                    lp.height = lp.height.coerceIn(ui.dp(config.minHeightDp), maxH)
                    val minX = bounds.left + marginPx
                    val maxX = (bounds.right - lp.width - marginPx).coerceAtLeast(minX)
                    val minY = bounds.top + marginPx
                    val maxY = (bounds.bottom - lp.height - marginPx).coerceAtLeast(minY)
                    lp.leftMargin = lp.leftMargin.coerceIn(minX, maxX)
                    lp.topMargin = lp.topMargin.coerceIn(minY, maxY)
                    panelRoot.layoutParams = lp
                }
            }
            instance.cleanupFn = {
                unobserve()
                unregisterBack()
            }
            overlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}
                override fun onViewDetachedFromWindow(v: View) {
                    instance.finishDismiss(removeOverlay = false)
                }
            })

            instance.setOpacityPct(config.opacityPct, dragging = false)
            if (!HostMotionPolicy.isReduceMotion(activity)) {
                panelRoot.scaleX = 0.94f
                panelRoot.scaleY = 0.94f
                panelRoot.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180L)
                    .setInterpolator(HostSpringInterpolator(0.90f, 10f))
                    .start()
            }
            return instance
        }
    }
}
