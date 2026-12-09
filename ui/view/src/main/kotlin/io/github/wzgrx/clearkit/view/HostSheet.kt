package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs

/**
 * 宿主进程零依赖底部可拖拽抽屉（规范 v2.2）：
 * - 直接挂入宿主 `Activity.window.decorView`，不依赖 `BottomSheetDialog` / Material / AndroidX，不受宿主 Theme 污染；
 * - 28dp 顶圆角、`colors.handle` 拖拽指示条、可选右上角 44dp 关闭按钮、固定页脚区与真正生效的 86% 视口封顶高度；
 * - 动态监听导航栏与软键盘 Insets 实时调整底距与可滚高度，并在关闭或宿主销毁时彻底释放监听与 Android 12+ 虚化；
 * - 支持 `cancelable`、`dismissGuard` 与便捷二次确认弹层 [confirm]。
 */
class HostSheet private constructor(
    private val overlayRoot: FrameLayout,
    private val sheetContainer: LinearLayout,
    private val scrimView: View,
    private val blurredTarget: View?,
    private val dismissGuard: (() -> Boolean)?,
    private val onDismissCallback: (() -> Unit)?,
) {
    private var dismissed = false
    private var cleanedUp = false
    private var detachCleanup: (() -> Unit)? = null
    private val springY = HostViewSpring(stiffness = 460f, dampingRatio = 0.90f) { y ->
        sheetContainer.translationY = y
        val h = sheetContainer.height.coerceAtLeast(1).toFloat()
        scrimView.alpha = (1f - (y / h).coerceIn(0f, 1f))
    }

    /** 经由 [dismissGuard] 校验的用户主动关闭入口（点击遮罩/返回键/关闭按钮/下拉关闭均走此路径）。 */
    fun requestDismiss(): Boolean {
        if (dismissed) return true
        if (dismissGuard != null && !dismissGuard.invoke()) return false
        dismiss()
        return true
    }

    /** 立即关闭抽屉并释放动画、监听与背景虚化（程序主动关闭，不受 `cancelable` / `dismissGuard` 拦截）。 */
    fun dismiss() {
        if (dismissed) return
        dismissed = true
        cleanupResources()
        val h = sheetContainer.height.takeIf { it > 0 }?.toFloat() ?: 900f
        scrimView.animate().alpha(0f).setDuration(180L).start()
        sheetContainer.animate()
            .translationY(h)
            .setDuration(200L)
            .setInterpolator(HostSpringInterpolator(1f, 8f))
            .withEndAction {
                (overlayRoot.parent as? ViewGroup)?.removeView(overlayRoot)
                onDismissCallback?.invoke()
            }
            .start()
    }

    private fun attachCleanup(cleanup: () -> Unit) {
        detachCleanup = cleanup
    }

    private fun cleanupResources() {
        if (cleanedUp) return
        cleanedUp = true
        springY.cancel()
        clearBlur()
        detachCleanup?.invoke()
        detachCleanup = null
    }

    private fun clearBlur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blurredTarget?.setRenderEffect(null)
        }
    }

    @SuppressLint("ViewConstructor")
    private class SheetOverlayLayout(
        context: Context,
        private val onBackPressed: () -> Unit,
    ) : FrameLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    onBackPressed()
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    @SuppressLint("ViewConstructor")
    private class MaxHeightScrollView(context: Context) : ScrollView(context) {
        var maxHeightPx: Int = 0

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val capped = if (maxHeightPx > 0) {
                val mode = MeasureSpec.getMode(heightMeasureSpec)
                val size = MeasureSpec.getSize(heightMeasureSpec)
                val limit = if (mode == MeasureSpec.UNSPECIFIED) maxHeightPx else minOf(size, maxHeightPx)
                MeasureSpec.makeMeasureSpec(limit.coerceAtLeast(0), MeasureSpec.AT_MOST)
            } else {
                heightMeasureSpec
            }
            super.onMeasure(widthMeasureSpec, capped)
        }
    }

    @SuppressLint("ViewConstructor")
    private class MaxHeightSheetLayout(
        context: Context,
        private val minScrollHeightPx: Int,
    ) : LinearLayout(context) {
        var maxHeightPx: Int = 0
        var headerView: View? = null
        var scrollView: MaxHeightScrollView? = null
        var footerView: View? = null

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val parentMode = MeasureSpec.getMode(heightMeasureSpec)
            val parentSize = MeasureSpec.getSize(heightMeasureSpec)
            val cap = when {
                maxHeightPx > 0 && parentMode != MeasureSpec.UNSPECIFIED -> minOf(parentSize, maxHeightPx)
                maxHeightPx > 0 -> maxHeightPx
                parentMode != MeasureSpec.UNSPECIFIED -> parentSize
                else -> 0
            }
            val header = headerView
            val scroll = scrollView
            if (cap > 0 && header != null && scroll != null) {
                val childWidthSpec = getChildMeasureSpec(
                    widthMeasureSpec,
                    paddingLeft + paddingRight,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                val atMostCap = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST)
                header.measure(childWidthSpec, atMostCap)
                val footer = footerView
                val footerH = if (footer != null && footer.visibility != View.GONE) {
                    footer.measure(childWidthSpec, atMostCap)
                    footer.measuredHeight
                } else {
                    0
                }
                val verticalPad = paddingTop + paddingBottom
                val rawAvail = (cap - header.measuredHeight - footerH - verticalPad).coerceAtLeast(0)
                val maxBody = HostSheetMetrics.maxScrollBodyHeightPx(
                    maxSheetHeightPx = cap,
                    headerHeightPx = header.measuredHeight,
                    footerHeightPx = footerH,
                    verticalPaddingPx = verticalPad,
                    minBodyHeightPx = minOf(minScrollHeightPx, rawAvail),
                ).coerceAtMost(rawAvail)
                scroll.maxHeightPx = maxBody
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
            } else {
                scroll?.maxHeightPx = 0
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }
    }

    @SuppressLint("ViewConstructor")
    private class CloseIconView(
        context: Context,
        ui: HostUi,
        colors: ClearViewColors,
    ) : View(context) {
        private val badgeRadius = ui.dpF(14f)
        private val crossHalf = ui.dpF(4.8f)
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colors.muted
        }
        private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ui.dpF(1.8f)
            strokeCap = Paint.Cap.ROUND
            color = colors.textSecondary
        }

        init {
            val rippleColor = if (colors.dark) 0x26FFFFFF else 0x1A000000
            background = RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                null,
                ui.rounded(0xFFFFFFFF.toInt(), 999f),
            )
            minimumWidth = ui.dp(44)
            minimumHeight = ui.dp(44)
            isClickable = true
            isFocusable = true
            contentDescription = "关闭"
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            canvas.drawCircle(cx, cy, badgeRadius, badgePaint)
            canvas.drawLine(cx - crossHalf, cy - crossHalf, cx + crossHalf, cy + crossHalf, crossPaint)
            canvas.drawLine(cx + crossHalf, cy - crossHalf, cx - crossHalf, cy + crossHalf, crossPaint)
        }
    }

    companion object {
        @SuppressLint("ClickableViewAccessibility")
        fun show(
            activity: Activity,
            title: String,
            colors: ClearViewColors,
            subtitle: String? = null,
            blurBackdrop: Boolean = false,
            onDismiss: (() -> Unit)? = null,
            showCloseButton: Boolean = true,
            cancelable: Boolean = true,
            maxHeightFraction: Float = HostSheetMetrics.MAX_HEIGHT_FRACTION,
            dismissGuard: (() -> Boolean)? = null,
            footer: (HostUi.(LinearLayout) -> Unit)? = null,
            buildContent: HostUi.(LinearLayout) -> Unit,
        ): HostSheet? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val decor = activity.window?.decorView as? ViewGroup ?: return null
            val ui = HostUi(activity, colors)

            val blurTarget: View? = if (blurBackdrop && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                decor.getChildAt(0)?.also { target ->
                    target.setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP))
                }
            } else {
                null
            }

            var instanceRef: HostSheet? = null
            val overlay = SheetOverlayLayout(activity) {
                if (cancelable) {
                    instanceRef?.requestDismiss()
                }
            }.apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                isFocusableInTouchMode = true
                elevation = ui.dpF(18f)
            }

            val scrim = View(activity).apply {
                setBackgroundColor(colors.scrim)
                alpha = 0f
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            overlay.addView(scrim)

            val baseBottomPad = ui.dp(ViewSpace.SHEET_BOTTOM)
            val topClearancePx = ui.dp(HostSheetMetrics.TOP_CLEARANCE_DP)
            val initialInsets = HostInsets.edgeInsets(decor, includeIme = true)

            val sheet = MaxHeightSheetLayout(activity, ui.dp(HostSheetMetrics.MIN_SCROLL_HEIGHT_DP)).apply {
                orientation = LinearLayout.VERTICAL
                background = ui.topRounded(colors.ground, ViewRadius.SHEET)
                clipToOutline = true
                isClickable = true
                setPadding(0, ui.dp(8), 0, baseBottomPad + initialInsets.bottom)
            }

            var closeButtonView: View? = null

            // 顶部拖拽把手与标题栏
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setPadding(
                    ui.dp(ViewSpace.GUTTER),
                    ui.dp(4),
                    ui.dp(if (showCloseButton) 6 else ViewSpace.GUTTER.toInt()),
                    ui.dp(10),
                )
                addView(
                    View(activity).apply {
                        background = ui.rounded(colors.handle, 999f)
                    },
                    LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)).apply {
                        bottomMargin = ui.dp(10)
                        if (showCloseButton) marginEnd = ui.dp(10)
                    },
                )
                val titleRow = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val textCol = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text(title, ViewType.SECTION, colors.text, bold = true, maxLines = 1))
                        if (!subtitle.isNullOrEmpty()) {
                            addView(ui.text(subtitle, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply {
                                setPadding(0, ui.dp(2), 0, 0)
                            })
                        }
                    }
                    addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (showCloseButton) {
                        val closeBtn = CloseIconView(activity, ui, colors)
                        closeButtonView = closeBtn
                        addView(
                            closeBtn,
                            LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)).apply {
                                marginStart = ui.dp(4)
                            },
                        )
                    }
                }
                addView(
                    titleRow,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            sheet.headerView = header
            sheet.addView(header)

            val contentContainer = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                setPadding(ui.dp(ViewSpace.GUTTER), 0, ui.dp(ViewSpace.GUTTER), ui.dp(8))
            }
            ui.buildContent(contentContainer)

            val scroll = MaxHeightScrollView(activity).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(
                    contentContainer,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            sheet.scrollView = scroll
            sheet.addView(
                scroll,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )

            if (footer != null) {
                val footerWrapper = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    addView(
                        View(activity).apply {
                            setBackgroundColor(colors.line)
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(0.5f).coerceAtLeast(1)),
                    )
                    val footerBody = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(ui.dp(ViewSpace.GUTTER), ui.dp(12), ui.dp(ViewSpace.GUTTER), ui.dp(4))
                    }
                    ui.footer(footerBody)
                    addView(
                        footerBody,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                }
                sheet.footerView = footerWrapper
                sheet.addView(
                    footerWrapper,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }

            val sheetLp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply {
                topMargin = initialInsets.top + topClearancePx
            }
            overlay.addView(sheet, sheetLp)

            var latestInsets = initialInsets
            fun applyViewportMetrics() {
                val decorH = decor.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels
                val safeTop = latestInsets.top
                val desiredBottomPad = baseBottomPad + latestInsets.bottom
                var changed = false
                if (sheet.paddingBottom != desiredBottomPad) {
                    sheet.setPadding(sheet.paddingLeft, sheet.paddingTop, sheet.paddingRight, desiredBottomPad)
                    changed = true
                }
                val desiredTopMargin = safeTop + topClearancePx
                if (sheetLp.topMargin != desiredTopMargin) {
                    sheetLp.topMargin = desiredTopMargin
                    sheet.layoutParams = sheetLp
                    changed = true
                }
                val maxSheetH = HostSheetMetrics.maxSheetHeightPx(
                    decorHeightPx = decorH,
                    safeTopPx = safeTop,
                    topClearancePx = topClearancePx,
                    maxFraction = maxHeightFraction,
                )
                if (sheet.maxHeightPx != maxSheetH) {
                    sheet.maxHeightPx = maxSheetH
                    changed = true
                }
                if (changed) {
                    sheet.requestLayout()
                }
            }
            applyViewportMetrics()

            val instance = HostSheet(overlay, sheet, scrim, blurTarget, dismissGuard, onDismiss)
            instanceRef = instance

            val unobserveInsets = HostInsets.observeInsets(overlay, includeIme = true) { next ->
                latestInsets = next
                applyViewportMetrics()
            }
            val decorLayoutListener = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if ((bottom - top) != (oldBottom - oldTop)) {
                    applyViewportMetrics()
                }
            }
            decor.addOnLayoutChangeListener(decorLayoutListener)
            instance.attachCleanup {
                unobserveInsets()
                decor.removeOnLayoutChangeListener(decorLayoutListener)
            }

            overlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}
                override fun onViewDetachedFromWindow(v: View) {
                    instance.cleanupResources()
                }
            })

            scrim.setOnClickListener {
                if (cancelable) {
                    instance.requestDismiss()
                }
            }
            closeButtonView?.setOnClickListener {
                instance.requestDismiss()
            }

            // 顶部标题区拖拽手势：下拉跟手、上拉阻尼、松手按位移与速度投射决定关闭或回弹
            val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
            var downY = 0f
            var dragging = false
            var vt: VelocityTracker? = null
            header.setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        instance.springY.cancel()
                        downY = ev.rawY
                        dragging = false
                        vt?.recycle()
                        vt = VelocityTracker.obtain().also { it.addMovement(ev) }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        vt?.addMovement(ev)
                        val dy = ev.rawY - downY
                        if (!dragging && abs(dy) > touchSlop) dragging = true
                        if (dragging) {
                            val h = sheet.height.coerceAtLeast(1).toFloat()
                            val visual = if (cancelable) {
                                HostSheetDragMath.visualOffset(dy, h)
                            } else if (dy > 0f) {
                                -HostSheetDragMath.visualOffset(-dy, h)
                            } else {
                                HostSheetDragMath.visualOffset(dy, h)
                            }
                            sheet.translationY = visual
                            scrim.alpha = (1f - (visual / h).coerceIn(0f, 1f))
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val tracker = vt
                        vt = null
                        tracker?.computeCurrentVelocity(1000)
                        val vy = tracker?.yVelocity ?: 0f
                        tracker?.recycle()
                        val h = sheet.height.coerceAtLeast(1).toFloat()
                        val shouldClose = cancelable &&
                            ev.actionMasked == MotionEvent.ACTION_UP &&
                            HostSheetDragMath.shouldDismiss(sheet.translationY, vy, h)
                        if (shouldClose && instance.requestDismiss()) {
                            // dismiss animation started
                        } else {
                            instance.springY.animate(sheet.translationY, 0f, vy)
                        }
                        true
                    }
                    else -> false
                }
            }

            decor.addView(overlay)
            overlay.requestFocus()
            sheet.post {
                val h = sheet.height.takeIf { it > 0 }?.toFloat() ?: 600f
                sheet.translationY = h
                scrim.animate().alpha(1f).setDuration(220L).start()
                sheet.animate()
                    .translationY(0f)
                    .setDuration(ViewMotion.PAGE_MS)
                    .setInterpolator(ViewMotion.physic())
                    .start()
            }
            return instance
        }

        /**
         * 宿主进程高危动作 / 二次确认底部抽屉（44dp 等宽双按钮固定页脚、支持 `danger` 红色高亮确认态）。
         */
        fun confirm(
            activity: Activity,
            title: String,
            message: String,
            colors: ClearViewColors,
            confirmLabel: String = "确认",
            cancelLabel: String = "取消",
            danger: Boolean = false,
            blurBackdrop: Boolean = false,
            onCancel: (() -> Unit)? = null,
            onConfirm: () -> Unit,
        ): HostSheet? {
            var confirmed = false
            var sheetRef: HostSheet? = null
            sheetRef = show(
                activity = activity,
                title = title,
                colors = colors,
                blurBackdrop = blurBackdrop,
                onDismiss = {
                    if (!confirmed) {
                        onCancel?.invoke()
                    }
                },
                showCloseButton = true,
                cancelable = true,
                footer = { bar ->
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        sheetRef?.dismiss()
                    }
                    val confirmBtn = if (danger) {
                        text(confirmLabel, ViewType.BODY, colors.onDanger, bold = true, maxLines = 1).apply {
                            gravity = Gravity.CENTER
                            background = pill(colors.danger)
                            minimumHeight = dp(44)
                            setPadding(dp(18), dp(8), dp(18), dp(8))
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                confirmed = true
                                sheetRef?.dismiss()
                                onConfirm()
                            }
                        }
                    } else {
                        pillButton(confirmLabel, primary = true) {
                            confirmed = true
                            sheetRef?.dismiss()
                            onConfirm()
                        }
                    }
                    row.addView(
                        cancelBtn,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = dp(10)
                        },
                    )
                    row.addView(
                        confirmBtn,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    bar.addView(
                        row,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                },
            ) { body ->
                body.addView(
                    text(message, ViewType.BODY, colors.textSecondary).apply {
                        setLineSpacing(0f, 1.35f)
                        setPadding(0, dp(2), 0, dp(10))
                    },
                )
            }
            return sheetRef
        }
    }
}
