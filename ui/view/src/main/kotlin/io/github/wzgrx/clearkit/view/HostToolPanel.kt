package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.lang.ref.WeakReference
import kotlin.math.abs

/** 锚定工具面板列数排版模式（v2.5.0）。 */
enum class HostToolColumnMode {
    AUTO,
    ONE,
    TWO,
    THREE,
}

/** 锚定工具面板内的快捷项模型（v2.5.0）：支持即时开关与带禁用原因说明的快捷动作。 */
sealed class HostToolItem {
    abstract val id: String
    abstract val title: String
    abstract val subtitle: String?
    abstract val badge: String?
    abstract val enabled: Boolean
    abstract val disabledReason: String?

    data class QuickSwitch(
        override val id: String,
        override val title: String,
        val checked: Boolean,
        override val subtitle: String? = null,
        override val badge: String? = null,
        override val enabled: Boolean = true,
        override val disabledReason: String? = null,
        val onToggle: (Boolean) -> Unit,
    ) : HostToolItem()

    data class Action(
        override val id: String,
        override val title: String,
        val icon: HostIcon? = null,
        override val subtitle: String? = null,
        override val badge: String? = null,
        override val enabled: Boolean = true,
        override val disabledReason: String? = null,
        val danger: Boolean = false,
        val onClick: () -> Unit,
    ) : HostToolItem()
}

/** 锚定工具面板配置（v2.5.0）。 */
data class HostToolPanelConfig(
    val title: String,
    val subtitle: String? = null,
    val columnMode: HostToolColumnMode = HostToolColumnMode.AUTO,
    val widthDp: Int = 280,
    val minWidthDp: Int = 210,
    val maxWidthDp: Int = 380,
    val maxHeightDp: Int = 420,
    val opacityPct: Int = 96,
    val resizable: Boolean = true,
    val footerPrimaryLabel: String? = "全部设置",
    val footerSecondaryLabel: String? = "收起",
)

/** 锚定工具面板列数重排与锚点缩放纯函数（100% JVM 可单测）。 */
object HostToolPanelMath {
    /** 按当前面板宽度（dp）与列模式决定实际列数（1 / 2 / 3）。 */
    fun resolveColumns(widthDp: Int, mode: HostToolColumnMode): Int = when (mode) {
        HostToolColumnMode.ONE -> 1
        HostToolColumnMode.TWO -> 2
        HostToolColumnMode.THREE -> 3
        HostToolColumnMode.AUTO -> when {
            widthDp >= 340 -> 3
            widthDp >= 240 -> 2
            else -> 1
        }
    }

    /** 计算以胶囊中心为缩放支点的面板局部 `(pivotX, pivotY)`。 */
    fun computePivot(
        panelX: Int,
        panelY: Int,
        panelWidth: Int,
        panelHeight: Int,
        anchor: HostTouchBox,
    ): Pair<Float, Float> {
        val cx = (anchor.left + anchor.right) * 0.5f
        val cy = (anchor.top + anchor.bottom) * 0.5f
        val px = (cx - panelX).coerceIn(0f, panelWidth.coerceAtLeast(1).toFloat())
        val py = (cy - panelY).coerceIn(0f, panelHeight.coerceAtLeast(1).toFloat())
        return px to py
    }
}

/**
 * 紧贴悬浮胶囊弹出的锚定快捷工具面板（v2.5.0，零 AndroidX/资源依赖）：
 * - 基于 [HostPanelPlacement.place] 避让安全区贴靠胶囊，以胶囊中心为 `pivotX/pivotY` 做 Spring 缩放弹出与收起；
 * - 支持 [HostToolItem.QuickSwitch]（即时切换）与 [HostToolItem.Action]（禁用态点击通过 `HostToast` 播报 `disabledReason`）；
 * - 支持 `1 / 2 / 3 / auto` 实时列重排、双底角宽幅拖拽缩放（[FloatingViewportReflow] + [FloatingPointerStream]）、
 *   底面可读性不透明度下限与固定 Sticky Footer；
 * - 接入 [HostTouchGate] + [HostTapObserver]（点外部自动收起）与 [HostBackDispatcherCompat]。
 */
class HostToolPanel private constructor(
    private val overlayRoot: PanelOverlayLayout,
    private val cardRoot: PanelCardLayout,
    private val cleanup: () -> Unit,
    private val onDismissCallback: (() -> Unit)?,
) {
    private var dismissed = false
    private var finished = false

    val isShowing: Boolean get() = !dismissed && overlayRoot.parent != null
    internal val isDismissed: Boolean get() = dismissed

    fun dismiss() {
        if (dismissed) return
        dismissed = true
        overlayRoot.closing = true
        cardRoot.closing = true
        cleanup()

        fun finish() {
            if (finished) return
            finished = true
            cardRoot.animate().cancel()
            (overlayRoot.parent as? ViewGroup)?.removeView(overlayRoot)
            onDismissCallback?.invoke()
        }

        if (HostMotionPolicy.isReduceMotion(cardRoot.context) || !cardRoot.isAttachedToWindow) {
            finish()
            return
        }
        cardRoot.animate()
            .alpha(0f)
            .scaleX(0.86f)
            .scaleY(0.86f)
            .setDuration(140L)
            .setInterpolator(HostSpringInterpolator(1f, 9f))
            .withEndAction { finish() }
            .start()
    }

    @SuppressLint("ViewConstructor")
    private class PanelOverlayLayout(
        context: android.content.Context,
        private val backDedup: HostBackDedup,
        private val onBack: () -> Unit,
    ) : FrameLayout(context) {
        var closing: Boolean = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
            closing || super.onInterceptTouchEvent(ev)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean =
            closing || super.onTouchEvent(event)

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && !closing && !backDedup.isRepeated(SystemClock.uptimeMillis())) {
                    onBack()
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    @SuppressLint("ViewConstructor")
    private class PanelCardLayout(context: android.content.Context) : FrameLayout(context) {
        var closing: Boolean = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
            closing || super.onInterceptTouchEvent(ev)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean =
            closing || super.onTouchEvent(event)
    }

    @SuppressLint("ViewConstructor")
    private class ToolPanelScrollView(context: android.content.Context) : ScrollView(context) {
        /** 负值表示不限制；`>= 0`（含 0）按父级约束与上限取较小值，确保 Footer 永不被裁剪。 */
        var maxHeightPx: Int = -1

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val spec = if (maxHeightPx >= 0) {
                val mode = MeasureSpec.getMode(heightMeasureSpec)
                val size = MeasureSpec.getSize(heightMeasureSpec)
                val limit = if (mode == MeasureSpec.UNSPECIFIED) maxHeightPx else minOf(size, maxHeightPx)
                MeasureSpec.makeMeasureSpec(limit.coerceAtLeast(0), MeasureSpec.AT_MOST)
            } else {
                heightMeasureSpec
            }
            super.onMeasure(widthMeasureSpec, spec)
        }
    }

    @SuppressLint("ViewConstructor")
    private class ToolPanelBodyLayout(
        context: android.content.Context,
        private val configMaxScrollPx: Int,
    ) : LinearLayout(context) {
        var maxPanelHeightPx: Int = 0
        var headerView: View? = null
        var scrollView: ToolPanelScrollView? = null
        var footerView: View? = null
        var extraFixedHeightPx: Int = 0

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val scroll = scrollView
            if (scroll != null) {
                val parentMode = MeasureSpec.getMode(heightMeasureSpec)
                val parentSize = MeasureSpec.getSize(heightMeasureSpec)
                val panelCap = when {
                    maxPanelHeightPx > 0 && parentMode != MeasureSpec.UNSPECIFIED -> minOf(parentSize, maxPanelHeightPx)
                    maxPanelHeightPx > 0 -> maxPanelHeightPx
                    parentMode != MeasureSpec.UNSPECIFIED -> parentSize
                    else -> 0
                }
                if (panelCap > 0) {
                    val childWidthSpec = getChildMeasureSpec(
                        widthMeasureSpec,
                        paddingLeft + paddingRight,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    val atMostCap = MeasureSpec.makeMeasureSpec(panelCap, MeasureSpec.AT_MOST)
                    val headerH = headerView?.takeIf { it.visibility != View.GONE }?.let {
                        it.measure(childWidthSpec, atMostCap)
                        it.measuredHeight
                    } ?: 0
                    val footerH = footerView?.takeIf { it.visibility != View.GONE }?.let {
                        it.measure(childWidthSpec, atMostCap)
                        it.measuredHeight
                    } ?: 0
                    val availScroll = (panelCap - headerH - footerH - extraFixedHeightPx - paddingTop - paddingBottom).coerceAtLeast(0)
                    scroll.maxHeightPx = if (configMaxScrollPx > 0) minOf(availScroll, configMaxScrollPx) else availScroll
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(panelCap, MeasureSpec.AT_MOST))
                    return
                } else {
                    scroll.maxHeightPx = if (configMaxScrollPx > 0) configMaxScrollPx else -1
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    companion object {
        @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
        fun show(
            activity: Activity,
            anchor: HostTouchBox,
            anchorOnRight: Boolean,
            colors: ClearViewColors,
            config: HostToolPanelConfig,
            items: List<HostToolItem>,
            onFooterPrimary: (() -> Unit)? = null,
            onFooterSecondary: (() -> Unit)? = null,
            onWidthChanged: ((widthDp: Int) -> Unit)? = null,
            onDismiss: (() -> Unit)? = null,
        ): HostToolPanel? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val targetOverlay = HostOverlayStack.topOverlayFor(activity) ?: return null
            val decor = targetOverlay.decor
            val ui = HostUi(activity, colors)
            val density = ui.metrics.density.coerceAtLeast(1f)
            val reflow = FloatingViewportReflow()
            val backDedup = HostBackDedup()

            val safeOpacity = HostFloatingPanelMath.enforceReadabilityOpacityPct(
                rawPct = config.opacityPct,
                dark = colors.dark,
                passThroughOutside = false,
            )

            var instanceRef: HostToolPanel? = null
            var actionCommitted = false
            fun commitAction(action: () -> Unit) {
                if (actionCommitted || instanceRef?.isDismissed == true) return
                actionCommitted = true
                instanceRef?.dismiss()
                action()
            }

            val overlay = PanelOverlayLayout(ui.viewContext, backDedup) {
                instanceRef?.dismiss()
            }.apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                elevation = ui.dpF(HostDecorLayers.ELEVATION_TOOL_PANEL_DP)
                isClickable = true
                isFocusableInTouchMode = true
                setOnClickListener { instanceRef?.dismiss() }
            }

            val safeMinWidthDp = config.minWidthDp.coerceAtLeast(160)
            val safeMaxWidthDp = config.maxWidthDp.coerceAtLeast(safeMinWidthDp)
            var currentWidthDp = config.widthDp.coerceIn(safeMinWidthDp, safeMaxWidthDp)
            val switchStates = LinkedHashMap<String, Boolean>(items.size)
            for (item in items) {
                if (item is HostToolItem.QuickSwitch) {
                    switchStates[item.id] = item.checked
                }
            }

            val cardRoot = PanelCardLayout(ui.viewContext).apply {
                background = ui.smoothRounded(colors.surface, ViewRadius.CARD, colors.line, 0.75f)
                clipToOutline = true
                isClickable = true
                elevation = ui.dpF(8f)
                alpha = safeOpacity / 100f
            }

            val dividerPx = ui.dp(0.5f).coerceAtLeast(1)
            val bodyCol = ToolPanelBodyLayout(ui.viewContext, configMaxScrollPx = ui.dp(config.maxHeightDp)).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }

            // 顶栏
            val header = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(14), ui.dp(10), ui.dp(8), ui.dp(8))
                val titleCol = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.text(config.title, ViewType.ITEM_STRONG, colors.text, bold = true, maxLines = 1))
                    if (!config.subtitle.isNullOrBlank()) {
                        addView(ui.text(config.subtitle, ViewType.CAPTION, colors.textSecondary, maxLines = 1))
                    }
                }
                addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val closeBtn = FrameLayout(ui.viewContext).apply {
                    contentDescription = "收起工具面板"
                    isClickable = true
                    isFocusable = true
                    addView(
                        FrameLayout(ui.viewContext).apply {
                            background = ui.pill(colors.muted)
                            addView(
                                ui.icon(HostIcon.Close, colors.textSecondary, sizeDp = 14),
                                FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER),
                            )
                        },
                        FrameLayout.LayoutParams(ui.dp(28), ui.dp(28), Gravity.CENTER),
                    )
                    setOnClickListener {
                        HostHaptics.perform(this, HostHaptic.TICK)
                        instanceRef?.dismiss()
                    }
                }
                addView(closeBtn, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
            }
            bodyCol.headerView = header
            bodyCol.addView(header)
            bodyCol.addView(ui.divider(0f))
            bodyCol.extraFixedHeightPx += dividerPx

            val gridHost = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(if (config.resizable) 22 else 8))
            }

            fun renderItems(columns: Int) {
                gridHost.removeAllViews()
                if (items.isEmpty()) {
                    gridHost.addView(ui.emptyState("暂无快捷项"))
                    return
                }
                if (columns <= 1) {
                    items.forEachIndexed { idx, item ->
                        gridHost.addView(
                            buildSingleColItem(activity, ui, colors, item, switchStates, ::commitAction),
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                if (idx < items.lastIndex) bottomMargin = ui.dp(6)
                            },
                        )
                    }
                } else {
                    var i = 0
                    while (i < items.size) {
                        val row = LinearLayout(ui.viewContext).apply {
                            orientation = LinearLayout.HORIZONTAL
                        }
                        for (c in 0 until columns) {
                            val idx = i + c
                            if (idx < items.size) {
                                val tile = buildGridTile(activity, ui, colors, items[idx], switchStates, ::commitAction)
                                row.addView(
                                    tile,
                                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                                        if (c < columns - 1) marginEnd = ui.dp(6)
                                    },
                                )
                            } else {
                                row.addView(View(ui.viewContext), LinearLayout.LayoutParams(0, 1, 1f))
                            }
                        }
                        gridHost.addView(
                            row,
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                if (i + columns < items.size) bottomMargin = ui.dp(6)
                            },
                        )
                        i += columns
                    }
                }
            }

            var renderedCols = HostToolPanelMath.resolveColumns(currentWidthDp, config.columnMode)
            renderItems(renderedCols)

            val scroll = ToolPanelScrollView(ui.viewContext).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(gridHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            bodyCol.scrollView = scroll
            bodyCol.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            // 固定底部操作栏（Sticky Footer）
            if (!config.footerPrimaryLabel.isNullOrBlank() || !config.footerSecondaryLabel.isNullOrBlank()) {
                bodyCol.addView(ui.divider(0f))
                bodyCol.extraFixedHeightPx += dividerPx
                val footerRow = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(10))
                    if (!config.footerSecondaryLabel.isNullOrBlank()) {
                        val secBtn = ui.pillButton(config.footerSecondaryLabel, primary = false, outline = true) {
                            HostHaptics.perform(this, HostHaptic.TICK)
                            commitAction { onFooterSecondary?.invoke() }
                        }
                        addView(
                            secBtn,
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (!config.footerPrimaryLabel.isNullOrBlank()) marginEnd = ui.dp(8)
                            },
                        )
                    }
                    if (!config.footerPrimaryLabel.isNullOrBlank()) {
                        val priBtn = ui.pillButton(config.footerPrimaryLabel, primary = true) {
                            HostHaptics.perform(this, HostHaptic.CONFIRM)
                            commitAction { onFooterPrimary?.invoke() }
                        }
                        addView(priBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
                    }
                }
                bodyCol.footerView = footerRow
                bodyCol.addView(footerRow)
            }

            cardRoot.addView(bodyCol)

            val initWidthPx = ui.dp(currentWidthDp)
            val cardLp = FrameLayout.LayoutParams(initWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT)

            fun placeCard(widthPx: Int, estHeightPx: Int) {
                val safeVp = HostInsets.safeViewport(activity, includeIme = true)
                val marginPx = ui.dp(10)
                val gapPx = ui.dp(10)
                val availH = (safeVp.height() - marginPx * 2).coerceAtLeast(ui.dp(120))
                if (bodyCol.maxPanelHeightPx != availH) {
                    bodyCol.maxPanelHeightPx = availH
                    bodyCol.requestLayout()
                }
                val availW = (safeVp.width() - marginPx * 2).coerceAtLeast(1)
                val minWPx = minOf(ui.dp(safeMinWidthDp), availW)
                val maxW = minOf(ui.dp(safeMaxWidthDp), availW).coerceAtLeast(minWPx)
                val clampedW = widthPx.coerceIn(minWPx, maxW)
                val clampedEstH = estHeightPx.coerceIn(ui.dp(120), availH)
                val (rawPx, py) = HostPanelPlacement.place(
                    anchor = anchor,
                    anchorOnRight = anchorOnRight,
                    width = clampedW,
                    height = clampedEstH,
                    screenWidth = safeVp.right,
                    safeTop = safeVp.top + marginPx,
                    safeBottom = safeVp.bottom - marginPx,
                    gap = gapPx,
                    margin = marginPx,
                )
                val minX = safeVp.left + marginPx
                val maxX = (safeVp.right - marginPx - clampedW).coerceAtLeast(minX)
                cardLp.width = clampedW
                cardLp.leftMargin = rawPx.coerceIn(minX, maxX)
                cardLp.topMargin = py
                cardRoot.layoutParams = cardLp
            }

            if (config.resizable) {
                fun addResizeCorner(leftCorner: Boolean) {
                    val cornerGravity = Gravity.BOTTOM or if (leftCorner) Gravity.LEFT else Gravity.RIGHT
                    val badge = FrameLayout(ui.viewContext).apply {
                        background = GradientDrawable().apply {
                            setColor((colors.accentSoft and 0x00FFFFFF) or 0xD9000000.toInt())
                            val rIn = ui.dpF(8f)
                            val rOut = ui.dpF(ViewRadius.CARD)
                            cornerRadii = if (leftCorner) {
                                floatArrayOf(0f, 0f, rIn, rIn, 0f, 0f, rOut, rOut)
                            } else {
                                floatArrayOf(rIn, rIn, 0f, 0f, rOut, rOut, 0f, 0f)
                            }
                        }
                        addView(
                            ui.icon(
                                if (leftCorner) HostIcon.ResizeLeft else HostIcon.ResizeRight,
                                colors.accentInk,
                                sizeDp = 12,
                            ),
                            FrameLayout.LayoutParams(ui.dp(12), ui.dp(12), Gravity.CENTER),
                        )
                    }
                    val handle = FrameLayout(ui.viewContext).apply {
                        isClickable = true
                        isFocusable = true
                        contentDescription = if (leftCorner) "左下角拖拽调宽" else "右下角拖拽调宽"
                        addView(badge, FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), cornerGravity))
                    }
                    val ptrStream = FloatingPointerStream()
                    val slopPx = 6f * density
                    var downX = 0f
                    var startLeft = 0
                    var startW = 0
                    var dragging = false
                    handle.setOnTouchListener { _, ev ->
                        val lp = cardRoot.layoutParams as? FrameLayout.LayoutParams ?: return@setOnTouchListener false
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                ptrStream.onDown(ev.getPointerId(0))
                                reflow.beginInteraction()
                                downX = ev.rawX
                                startLeft = lp.leftMargin
                                startW = lp.width.takeIf { it > 0 } ?: cardRoot.width
                                dragging = false
                                true
                            }
                            MotionEvent.ACTION_POINTER_DOWN -> {
                                if (ptrStream.onSecondaryPointerDown()) {
                                    dragging = false
                                    reflow.endInteraction()
                                }
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (!ptrStream.onMove(ev.getPointerId(0))) return@setOnTouchListener true
                                val dx = ev.rawX - downX
                                if (!dragging && abs(dx) > slopPx) dragging = true
                                if (dragging) {
                                    val safeVp = HostInsets.safeViewport(activity, includeIme = true)
                                    val marginPx = ui.dp(10)
                                    val minW = ui.dp(safeMinWidthDp)
                                    val maxW = minOf(ui.dp(safeMaxWidthDp), (safeVp.width() - marginPx * 2).coerceAtLeast(minW))
                                    val desiredW = (if (leftCorner) startW - dx.toInt() else startW + dx.toInt()).coerceIn(minW, maxW)
                                    val newLeft = if (leftCorner) {
                                        (startLeft + startW - desiredW).coerceIn(safeVp.left + marginPx, (safeVp.right - marginPx - desiredW).coerceAtLeast(safeVp.left + marginPx))
                                    } else {
                                        startLeft.coerceIn(safeVp.left + marginPx, (safeVp.right - marginPx - desiredW).coerceAtLeast(safeVp.left + marginPx))
                                    }
                                    lp.width = desiredW
                                    lp.leftMargin = newLeft
                                    cardRoot.layoutParams = lp
                                    val nextWidthDp = (desiredW / density).toInt()
                                    currentWidthDp = nextWidthDp
                                    val nextCols = HostToolPanelMath.resolveColumns(nextWidthDp, config.columnMode)
                                    if (nextCols != renderedCols) {
                                        renderedCols = nextCols
                                        renderItems(nextCols)
                                    }
                                }
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                val ok = ptrStream.onEnd() && ev.actionMasked == MotionEvent.ACTION_UP
                                if (ok && dragging) {
                                    onWidthChanged?.invoke(currentWidthDp)
                                }
                                dragging = false
                                reflow.endInteraction()
                                true
                            }
                            else -> false
                        }
                    }
                    cardRoot.addView(handle, FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), cornerGravity))
                }
                addResizeCorner(leftCorner = true)
                addResizeCorner(leftCorner = false)
            }

            overlay.addView(cardRoot, cardLp)
            placeCard(initWidthPx, ui.dp(240))
            decor.addView(overlay)
            overlay.requestFocus()

            val cardTouchTarget = HostOverlayTouchTarget(
                view = cardRoot,
                layer = HostDecorLayers.TOUCH_LAYER_TOOL_PANEL,
            ).also { it.attach(targetOverlay.window) }

            val cardHitRect = Rect()
            val outsideObserver = object : HostTapObserver {
                override fun eligible(x: Float, y: Float): Boolean {
                    if (!cardRoot.isAttachedToWindow || !cardRoot.getGlobalVisibleRect(cardHitRect)) return false
                    return !HostTouchBox(
                        cardHitRect.left.toFloat(),
                        cardHitRect.top.toFloat(),
                        cardHitRect.right.toFloat(),
                        cardHitRect.bottom.toFloat(),
                    ).contains(x, y)
                }

                override fun onTap(x: Float, y: Float): (() -> Unit)? = {
                    instanceRef?.dismiss()
                }
            }
            val gate = targetOverlay.window?.let { HostTouchGate.observe(it, outsideObserver) }
            val unregisterBack = HostBackDispatcherCompat.register(
                targetView = decor,
                activity = activity,
                dedup = backDedup,
            ) {
                instanceRef?.dismiss()
            }
            val unobserveInsets = HostInsets.observeInsets(overlay, includeIme = true) { _ ->
                reflow.requestOrDefer {
                    val h = cardRoot.height.takeIf { it > 0 } ?: ui.dp(240)
                    placeCard(ui.dp(currentWidthDp), h)
                }
            }

            var cleaned = false
            fun releaseAll() {
                if (cleaned) return
                cleaned = true
                cardTouchTarget.closing = true
                cardTouchTarget.detach()
                gate?.removeObserver(outsideObserver)
                unregisterBack()
                unobserveInsets()
            }

            val instance = HostToolPanel(overlay, cardRoot, ::releaseAll, onDismiss)
            instanceRef = instance

            overlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}
                override fun onViewDetachedFromWindow(v: View) {
                    releaseAll()
                }
            })

            cardRoot.post {
                if (instance.dismissed) return@post
                val measuredW = cardRoot.width.takeIf { it > 0 } ?: initWidthPx
                val measuredH = cardRoot.height.takeIf { it > 0 } ?: ui.dp(240)
                placeCard(measuredW, measuredH)
                val (pvX, pvY) = HostToolPanelMath.computePivot(cardLp.leftMargin, cardLp.topMargin, measuredW, measuredH, anchor)
                cardRoot.pivotX = pvX
                cardRoot.pivotY = pvY
                if (HostMotionPolicy.isReduceMotion(activity)) {
                    cardRoot.alpha = safeOpacity / 100f
                    cardRoot.scaleX = 1f
                    cardRoot.scaleY = 1f
                } else {
                    cardRoot.alpha = 0f
                    cardRoot.scaleX = 0.84f
                    cardRoot.scaleY = 0.84f
                    cardRoot.animate()
                        .alpha(safeOpacity / 100f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(HostSpringInterpolator(0.84f, 11f))
                        .start()
                }
            }
            return instance
        }

        private fun buildSingleColItem(
            activity: Activity,
            ui: HostUi,
            colors: ClearViewColors,
            item: HostToolItem,
            switchStates: MutableMap<String, Boolean>,
            onCommitAction: (() -> Unit) -> Unit,
        ): View = when (item) {
            is HostToolItem.QuickSwitch -> {
                val checked = switchStates[item.id] ?: item.checked
                if (!item.enabled) {
                    buildDisabledTile(activity, ui, colors, item.title, item.subtitle, item.disabledReason)
                } else {
                    var rowView: View? = null
                    val handle = ui.toggleRow(
                        title = item.title,
                        summary = item.subtitle,
                        checked = checked,
                        enabled = true,
                        badge = item.badge,
                    ) { next ->
                        switchStates[item.id] = next
                        rowView?.background = ui.smoothRounded(if (next) colors.accentSoft else colors.recessed, ViewRadius.FIELD)
                        item.onToggle(next)
                    }
                    rowView = handle.view
                    handle.view.apply {
                        background = ui.smoothRounded(if (checked) colors.accentSoft else colors.recessed, ViewRadius.FIELD)
                        clipToOutline = true
                    }
                }
            }
            is HostToolItem.Action -> {
                val fg = when {
                    !item.enabled -> colors.textDisabled
                    item.danger -> colors.onDangerSoft
                    else -> colors.text
                }
                val bg = when {
                    !item.enabled -> colors.recessed
                    item.danger -> colors.dangerSoft
                    else -> colors.recessed
                }
                LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ui.dp(46)
                    background = ui.smoothRounded(bg, ViewRadius.FIELD)
                    clipToOutline = true
                    setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
                    if (item.icon != null) {
                        addView(
                            ui.icon(item.icon, fg, sizeDp = 18),
                            LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { marginEnd = ui.dp(8) },
                        )
                    }
                    val col = LinearLayout(ui.viewContext).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text(item.title, ViewType.LABEL, fg, bold = true, maxLines = 1))
                        if (!item.subtitle.isNullOrBlank()) {
                            addView(ui.text(item.subtitle, ViewType.CAPTION, colors.textSecondary, maxLines = 1))
                        }
                    }
                    addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (!item.badge.isNullOrBlank()) {
                        addView(ui.badge(item.badge, HostToastTone.INFO))
                    }
                    alpha = if (item.enabled) 1f else 0.6f
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (!item.enabled) {
                            notifyDisabled(activity, colors, item.disabledReason)
                        } else {
                            HostHaptics.perform(this, HostHaptic.TICK)
                            onCommitAction(item.onClick)
                        }
                    }
                }
            }
        }

        private fun buildGridTile(
            activity: Activity,
            ui: HostUi,
            colors: ClearViewColors,
            item: HostToolItem,
            switchStates: MutableMap<String, Boolean>,
            onCommitAction: (() -> Unit) -> Unit,
        ): View {
            val isSwitch = item is HostToolItem.QuickSwitch
            var checked = if (item is HostToolItem.QuickSwitch) switchStates[item.id] ?: item.checked else false
            val titleTv = ui.text(item.title, ViewType.LABEL, colors.text, bold = true, maxLines = 2)
            val stateTv = ui.text(
                value = when {
                    !item.enabled -> "不可用"
                    isSwitch -> if (checked) "已开" else "已关"
                    else -> item.subtitle.orEmpty()
                },
                sp = ViewType.MICRO,
                color = colors.textSecondary,
                maxLines = 1,
            )

            return LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(58)
                clipToOutline = true
                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))

                fun refreshTileVisual() {
                    val isDanger = item is HostToolItem.Action && item.danger
                    val bg = when {
                        !item.enabled -> colors.recessed
                        isSwitch && checked -> colors.accentSoft
                        isDanger -> colors.dangerSoft
                        else -> colors.recessed
                    }
                    val stroke = when {
                        !item.enabled -> null
                        isSwitch && checked -> colors.accent
                        else -> if (colors.dark) null else colors.line
                    }
                    val fg = when {
                        !item.enabled -> colors.textDisabled
                        isSwitch && checked -> colors.accentInk
                        isDanger -> colors.onDangerSoft
                        else -> colors.text
                    }
                    background = ui.smoothRounded(bg, ViewRadius.FIELD, stroke, if (isSwitch && checked) 1f else 0.5f)
                    titleTv.setTextColor(fg)
                    stateTv.setTextColor(if (isSwitch && checked) colors.accentInk else colors.textSecondary)
                    if (isSwitch && item.enabled) {
                        stateTv.text = if (checked) "已开" else "已关"
                    }
                }

                if (item is HostToolItem.Action && item.icon != null) {
                    addView(
                        ui.icon(item.icon, if (item.enabled) colors.accentInk else colors.textDisabled, sizeDp = 16),
                        LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)).apply { bottomMargin = ui.dp(4) },
                    )
                }
                addView(titleTv)
                if (isSwitch || !item.enabled || !item.subtitle.isNullOrBlank()) {
                    addView(stateTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(2) })
                }
                refreshTileVisual()
                alpha = if (item.enabled) 1f else 0.58f
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (!item.enabled) {
                        notifyDisabled(activity, colors, item.disabledReason)
                        return@setOnClickListener
                    }
                    when (item) {
                        is HostToolItem.QuickSwitch -> {
                            checked = !checked
                            switchStates[item.id] = checked
                            refreshTileVisual()
                            HostHaptics.perform(this, if (checked) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                            item.onToggle(checked)
                        }
                        is HostToolItem.Action -> {
                            HostHaptics.perform(this, HostHaptic.TICK)
                            onCommitAction(item.onClick)
                        }
                    }
                }
            }
        }

        private fun buildDisabledTile(
            activity: Activity,
            ui: HostUi,
            colors: ClearViewColors,
            title: String,
            subtitle: String?,
            disabledReason: String?,
        ): View = LinearLayout(ui.viewContext).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = ui.dp(48)
            background = ui.smoothRounded(colors.recessed, ViewRadius.FIELD)
            clipToOutline = true
            alpha = 0.56f
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            addView(ui.text(title, ViewType.LABEL, colors.textDisabled, bold = true, maxLines = 1))
            val note = disabledReason ?: subtitle ?: "当前不可用"
            addView(ui.text(note, ViewType.CAPTION, colors.textTertiary, maxLines = 1))
            isClickable = true
            isFocusable = true
            setOnClickListener { notifyDisabled(activity, colors, disabledReason) }
        }

        private fun notifyDisabled(activity: Activity, colors: ClearViewColors, reason: String?) {
            val msg = reason?.takeIf { it.isNotBlank() } ?: "当前场景暂不可用"
            HostToast.show(activity, colors, msg, tone = HostToastTone.WARN, durationMs = 2400L)
        }
    }
}
