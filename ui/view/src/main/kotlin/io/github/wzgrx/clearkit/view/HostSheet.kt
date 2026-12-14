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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

/** 宿主端搜索选择抽屉的候选项数据模型（v2.5.0，与 Compose `PickerOption` 对齐）。 */
data class HostPickerOption<T>(
    val value: T,
    val label: String,
    val detail: String? = null,
    val keywords: String = "",
)

/** 主线程按背景视图计数，只有第一层开启虚化，最后一层关闭虚化。 */
internal class HostSheetBlurRefs<T : Any> {
    private val counts = WeakHashMap<T, Int>()

    fun acquire(target: T): Boolean {
        val count = counts[target] ?: 0
        counts[target] = count + 1
        return count == 0
    }

    fun release(target: T): Boolean {
        val count = counts[target] ?: return false
        if (count > 1) {
            counts[target] = count - 1
            return false
        }
        counts.remove(target)
        return true
    }

    fun isTracked(target: T): Boolean = (counts[target] ?: 0) > 0
}

/**
 * 编辑抽屉未保存修改关闭守卫状态机（纯 JVM 可单测）：
 * 脏态期间无论连续触发多少次普通关闭/遮罩点击/系统返回均持续拦截，绝不因确认条已显示而二次放行；
 * 仅由明确的「放弃修改」按钮执行放弃与关闭，或重置后自动清除确认态。
 */
internal class HostEditDiscardGuard(
    private val isDirty: () -> Boolean,
) {
    var confirmingDiscard: Boolean = false
        private set

    /** 返回 `(allowDismiss, shouldRejectHaptic)`。 */
    fun onRequestDismiss(): Pair<Boolean, Boolean> {
        if (isDirty()) {
            val firstTrigger = !confirmingDiscard
            confirmingDiscard = true
            return false to firstTrigger
        }
        confirmingDiscard = false
        return true to false
    }

    fun onKeepEditing() {
        confirmingDiscard = false
    }

    fun onReset() {
        confirmingDiscard = false
    }

    fun onExplicitDiscard() {
        confirmingDiscard = false
    }
}

/**
 * 宿主进程零依赖底部可拖拽抽屉（v2.5.0 生产加固版）：
 * - 优先挂入 [HostOverlayStack.topOverlayFor]，脱离宿主 Theme 与 AndroidAutoSize 污染；
 * - 接入 [HostBackDispatcherCompat]（API 33 `PRIORITY_OVERLAY` / API 34+ 预测性下拉跟手预览 + `KEYCODE_BACK` 防重复去重）；
 * - 接入 [HostMotionPolicy]（减敏瞬达 + Android 12+ 跨窗口模糊动态降级与保护宿主原有 `RenderEffect`）；
 * - 关闭动画期间 `closing = true` 吞触摸防连点卡死，并附 700ms 兜底完成移除；
 * - 接入 API 30+ [HostInsets.installImeAnimation] 120Hz 软键盘跟手与大字体自适应两行标题栏；
 * - 提供 `show` / `confirm` / `edit` / `picker` / `multiPicker`（内置顶部搜索栏 + 拼音实时过滤）。
 */
class HostSheet private constructor(
    private val overlayRoot: SheetOverlayLayout,
    private val sheetContainer: LinearLayout,
    private val scrimView: View,
    private val dismissGuard: (() -> Boolean)?,
    private val onDismissCallback: (() -> Unit)?,
) {
    private val main = Handler(Looper.getMainLooper())
    private var dismissed = false
    private var finishDispatched = false
    private var cleanedUp = false
    private var blurredTarget: View? = null
    private var detachCleanup: (() -> Unit)? = null
    private var finishFallback: Runnable? = null
    private var isHostDead: () -> Boolean = { false }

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
        overlayRoot.closing = true
        cleanupResources()

        fun completeDismiss() {
            if (finishDispatched) return
            finishDispatched = true
            finishFallback?.let(main::removeCallbacks)
            finishFallback = null
            (overlayRoot.parent as? ViewGroup)?.removeView(overlayRoot)
            onDismissCallback?.invoke()
        }

        if (HostMotionPolicy.isReduceMotion(overlayRoot.context) || !overlayRoot.isAttachedToWindow || isHostDead()) {
            completeDismiss()
            return
        }

        val fallback = Runnable { completeDismiss() }
        finishFallback = fallback
        main.postDelayed(fallback, DISMISS_FALLBACK_MS)

        val h = sheetContainer.height.takeIf { it > 0 }?.toFloat() ?: 900f
        scrimView.animate().alpha(0f).setDuration(180L).start()
        sheetContainer.animate()
            .translationY(h)
            .setDuration(200L)
            .setInterpolator(HostSpringInterpolator(1f, 8f))
            .withEndAction { completeDismiss() }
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

    private fun applyBlur(target: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || cleanedUp) return
        if (blurredTarget != null) return
        // 保护视频 SurfaceView 与宿主原有 RenderEffect：若目标子树含可见 SurfaceView 或非本库所设的 RenderEffect，则不强行覆盖。
        if (!blurRefs.isTracked(target) && (containsVisibleSurfaceView(target) || hasForeignRenderEffect(target))) {
            return
        }
        blurredTarget = target
        if (blurRefs.acquire(target)) {
            target.setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP))
        }
    }

    private fun containsVisibleSurfaceView(root: View, depth: Int = 0): Boolean {
        if (depth > 16 || root.visibility != View.VISIBLE) return false
        if (root is SurfaceView) return true
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                if (containsVisibleSurfaceView(root.getChildAt(i), depth + 1)) return true
            }
        }
        return false
    }

    @SuppressLint("DiscouragedPrivateApi")
    private fun hasForeignRenderEffect(target: View): Boolean = try {
        val field = View::class.java.getDeclaredField("mRenderEffect")
        field.isAccessible = true
        field.get(target) != null
    } catch (_: Exception) {
        false
    }

    private fun clearBlur() {
        val target = blurredTarget ?: return
        blurredTarget = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurRefs.release(target)) {
            target.setRenderEffect(null)
        }
    }

    @SuppressLint("ViewConstructor")
    private class SheetOverlayLayout(
        context: Context,
        private val backDedup: HostBackDedup,
        private val onBackPressed: () -> Unit,
    ) : FrameLayout(context) {
        var closing: Boolean = false

        init {
            isClickable = true
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (closing) return true
            return super.onInterceptTouchEvent(ev)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean =
            closing || super.onTouchEvent(event)

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && !closing) {
                    if (!backDedup.isRepeated(SystemClock.uptimeMillis())) {
                        onBackPressed()
                    }
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    @SuppressLint("ViewConstructor")
    private class MaxHeightScrollView(context: Context) : ScrollView(context) {
        /** 负值表示不限制最大高度；`>= 0`（含 0）时严格按上限裁切，避免零剩余高度时反向撑爆 Footer。 */
        var maxHeightPx: Int = -1

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val capped = if (maxHeightPx >= 0) {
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
        var headerDividerView: View? = null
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
                val divider = headerDividerView
                val dividerH = if (divider != null && divider.visibility != View.GONE) {
                    val lpH = divider.layoutParams?.height ?: 0
                    val divHeightSpec = if (lpH >= 0) {
                        MeasureSpec.makeMeasureSpec(lpH, MeasureSpec.EXACTLY)
                    } else {
                        atMostCap
                    }
                    divider.measure(childWidthSpec, divHeightSpec)
                    divider.measuredHeight
                } else {
                    0
                }
                val footer = footerView
                val footerH = if (footer != null && footer.visibility != View.GONE) {
                    footer.measure(childWidthSpec, atMostCap)
                    footer.measuredHeight
                } else {
                    0
                }
                val fixedHeaderH = header.measuredHeight + dividerH
                val verticalPad = paddingTop + paddingBottom
                val rawAvail = (cap - fixedHeaderH - footerH - verticalPad).coerceAtLeast(0)
                val maxBody = HostSheetMetrics.maxScrollBodyHeightPx(
                    maxSheetHeightPx = cap,
                    headerHeightPx = fixedHeaderH,
                    footerHeightPx = footerH,
                    verticalPaddingPx = verticalPad,
                    minBodyHeightPx = minOf(minScrollHeightPx, rawAvail),
                ).coerceAtMost(rawAvail)
                scroll.maxHeightPx = maxBody
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
            } else {
                scroll?.maxHeightPx = -1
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
        private val iconHalf = ui.dp(7)
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colors.muted
        }
        private val closeVector = HostIcons.drawable(HostIcon.Close, colors.textSecondary, ui.metrics.density, strokeWidthDp = 2f)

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
            val cx = width / 2
            val cy = height / 2
            canvas.drawCircle(cx.toFloat(), cy.toFloat(), badgeRadius, badgePaint)
            closeVector.setBounds(cx - iconHalf, cy - iconHalf, cx + iconHalf, cy + iconHalf)
            closeVector.draw(canvas)
        }
    }

    companion object {
        private const val DISMISS_FALLBACK_MS = 700L
        private val blurRefs = HostSheetBlurRefs<View>()

        private fun boostedScrimColor(colors: ClearViewColors): Int =
            if (colors.dark) 0xB8000000.toInt() else 0x7A101112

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
            headerExtra: (HostUi.(LinearLayout) -> Unit)? = null,
            buildContent: HostUi.(LinearLayout) -> Unit,
        ): HostSheet? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val targetOverlay = HostOverlayStack.topOverlayFor(activity) ?: return null
            val decor = targetOverlay.decor
            val ui = HostUi(activity, colors)
            val backDedup = HostBackDedup()

            var instanceRef: HostSheet? = null
            val overlay = SheetOverlayLayout(ui.viewContext, backDedup) {
                if (cancelable) {
                    instanceRef?.requestDismiss()
                }
            }.apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                isFocusableInTouchMode = true
                elevation = ui.dpF(HostDecorLayers.ELEVATION_SHEET_DP)
            }

            val wantsBlur = blurBackdrop && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val initialBlurAvailable = wantsBlur && HostMotionPolicy.canUseBlur(activity)
            val scrim = View(ui.viewContext).apply {
                setBackgroundColor(if (wantsBlur && !initialBlurAvailable) boostedScrimColor(colors) else colors.scrim)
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

            val sheet = MaxHeightSheetLayout(ui.viewContext, ui.dp(HostSheetMetrics.MIN_SCROLL_HEIGHT_DP)).apply {
                orientation = LinearLayout.VERTICAL
                background = ui.smoothTopRounded(colors.ground, ViewRadius.SHEET)
                clipToOutline = true
                isClickable = true
                setPadding(0, ui.dp(8), 0, baseBottomPad + initialInsets.bottom)
            }

            var closeButtonView: View? = null
            val stackExtraBelow = headerExtra != null && ui.metrics.fontScale >= 1.25f

            // 顶部拖拽把手与大字体自适应标题栏（NativeSheetTitleLane 行为）
            val header = LinearLayout(ui.viewContext).apply {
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
                    View(ui.viewContext).apply {
                        background = ui.rounded(colors.handle, 999f)
                    },
                    LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)).apply {
                        bottomMargin = ui.dp(10)
                        if (showCloseButton) marginEnd = ui.dp(10)
                    },
                )
                val titleRow = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val textCol = LinearLayout(ui.viewContext).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text(title, ViewType.SECTION, colors.text, bold = true, maxLines = 2))
                        if (!subtitle.isNullOrEmpty()) {
                            addView(ui.text(subtitle, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply {
                                setPadding(0, ui.dp(2), 0, 0)
                            })
                        }
                    }
                    addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (headerExtra != null && !stackExtraBelow) {
                        val extraBox = LinearLayout(ui.viewContext).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        ui.headerExtra(extraBox)
                        addView(
                            extraBox,
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                marginStart = ui.dp(6)
                            },
                        )
                    }
                    if (showCloseButton) {
                        val closeBtn = CloseIconView(ui.viewContext, ui, colors)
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
                if (headerExtra != null && stackExtraBelow) {
                    val stackedExtra = LinearLayout(ui.viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL or Gravity.START
                        setPadding(0, ui.dp(6), ui.dp(10), 0)
                    }
                    ui.headerExtra(stackedExtra)
                    addView(
                        stackedExtra,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                }
            }
            sheet.headerView = header
            sheet.addView(header)

            val headerDivider = View(ui.viewContext).apply {
                setBackgroundColor(colors.line)
                alpha = 0f
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(0.5f).coerceAtLeast(1))
            }
            sheet.headerDividerView = headerDivider
            sheet.addView(headerDivider)

            val contentContainer = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                setPadding(ui.dp(ViewSpace.GUTTER), 0, ui.dp(ViewSpace.GUTTER), ui.dp(8))
            }
            ui.buildContent(contentContainer)

            val scroll = MaxHeightScrollView(ui.viewContext).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                setOnScrollChangeListener { _, _, scrollY, _, _ ->
                    val targetAlpha = if (scrollY > 4) 1f else 0f
                    if (headerDivider.alpha != targetAlpha) {
                        headerDivider.alpha = targetAlpha
                    }
                }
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
                val footerWrapper = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    addView(
                        View(ui.viewContext).apply {
                            setBackgroundColor(colors.line)
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(0.5f).coerceAtLeast(1)),
                    )
                    val footerBody = LinearLayout(ui.viewContext).apply {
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
            var imeAnimPx = 0
            fun applyViewportMetrics() {
                val decorH = decor.height.takeIf { it > 0 } ?: HostInsets.safeViewport(activity, includeIme = false).height()
                val safeTop = latestInsets.top
                val effectiveBottom = maxOf(latestInsets.bottom, imeAnimPx)
                val desiredBottomPad = baseBottomPad + effectiveBottom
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

            val activityRef = WeakReference(activity)
            val instance = HostSheet(overlay, sheet, scrim, dismissGuard, onDismiss)
            instance.isHostDead = {
                val host = activityRef.get()
                host == null || host.isFinishing || host.isDestroyed
            }
            instanceRef = instance

            val unobserveInsets = HostInsets.observeInsets(overlay, includeIme = true) { next ->
                latestInsets = next
                applyViewportMetrics()
            }
            val unobserveImeAnim = HostInsets.installImeAnimation(overlay) { imeBottom ->
                imeAnimPx = imeBottom
                applyViewportMetrics()
            }
            val decorLayoutListener = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if ((bottom - top) != (oldBottom - oldTop)) {
                    applyViewportMetrics()
                }
            }
            decor.addOnLayoutChangeListener(decorLayoutListener)

            fun restorePredictivePosition() {
                if (instance.dismissed) return
                if (HostMotionPolicy.isReduceMotion(activity)) {
                    instance.springY.cancel()
                    sheet.translationY = 0f
                    scrim.alpha = 1f
                } else {
                    instance.springY.animate(sheet.translationY, 0f)
                }
            }

            val unregisterBack = HostBackDispatcherCompat.register(
                targetView = decor,
                activity = activity,
                dedup = backDedup,
                onProgress = if (cancelable && !HostMotionPolicy.isReduceMotion(activity)) {
                    { progress, _ ->
                        if (!instance.dismissed) {
                            val h = sheet.height.coerceAtLeast(1).toFloat()
                            val previewY = minOf(h * 0.35f, ui.dpF(160f)) * progress
                            sheet.translationY = previewY
                            scrim.alpha = (1f - (previewY / h).coerceIn(0f, 0.45f))
                        }
                    }
                } else {
                    null
                },
                onCancel = if (cancelable) {
                    { restorePredictivePosition() }
                } else {
                    null
                },
            ) {
                if (cancelable && !instance.requestDismiss()) {
                    restorePredictivePosition()
                }
            }

            val blurTarget = if (wantsBlur) decor.getChildAt(0) else null
            val unobserveBlur = if (wantsBlur && blurTarget != null) {
                HostMotionPolicy.observeBlurAvailability(activity) { available ->
                    if (!instance.cleanedUp) {
                        if (available) {
                            instance.applyBlur(blurTarget)
                            scrim.setBackgroundColor(colors.scrim)
                        } else {
                            instance.clearBlur()
                            scrim.setBackgroundColor(boostedScrimColor(colors))
                        }
                    }
                }
            } else {
                {}
            }

            val unwatchDestroy = HostActivityDestroyWatcher.watch(activity) {
                instance.dismiss()
            }

            instance.attachCleanup {
                unwatchDestroy()
                unobserveInsets()
                unobserveImeAnim()
                unregisterBack()
                unobserveBlur()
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

            val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
            var downY = 0f
            var dragging = false
            var vt: VelocityTracker? = null
            header.setOnTouchListener { _, ev ->
                if (instance.dismissed) return@setOnTouchListener true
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
                            // 已开始关闭动画。
                        } else {
                            instance.springY.animate(sheet.translationY, 0f, vy)
                        }
                        true
                    }
                    else -> false
                }
            }

            decor.addView(overlay)
            if (initialBlurAvailable && blurTarget != null && !instance.cleanedUp) {
                instance.applyBlur(blurTarget)
            }
            overlay.requestFocus()
            if (HostMotionPolicy.isReduceMotion(activity)) {
                scrim.alpha = 1f
                sheet.translationY = 0f
            } else {
                sheet.post {
                    if (instance.dismissed) return@post
                    val h = sheet.height.takeIf { it > 0 }?.toFloat() ?: 600f
                    sheet.translationY = h
                    scrim.animate().alpha(1f).setDuration(220L).start()
                    sheet.animate()
                        .translationY(0f)
                        .setDuration(ViewMotion.PAGE_MS)
                        .setInterpolator(ViewMotion.physic())
                        .start()
                }
            }
            return instance
        }

        /**
         * 宿主进程高危动作 / 二次确认底部抽屉（44dp 等宽双按钮固定页脚、与 Compose `ClearConfirmSheet` 统一风格，
         * 默认 `danger` 使用柔和危险态 `dangerSoft/onDangerSoft`，破坏性弹窗可显式传 `solidDanger = true`）。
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
            solidDanger: Boolean = false,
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
                    val row = LinearLayout(viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        HostHaptics.perform(bar, HostHaptic.TICK)
                        sheetRef?.dismiss()
                    }
                    val confirmBtn = if (danger && solidDanger) {
                        text(confirmLabel, ViewType.BODY, colors.onDanger, bold = true, maxLines = 1).apply {
                            gravity = Gravity.CENTER
                            background = pill(colors.danger)
                            minimumHeight = dp(44)
                            setPadding(dp(18), dp(8), dp(18), dp(8))
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                HostHaptics.perform(this, HostHaptic.REJECT)
                                confirmed = true
                                sheetRef?.dismiss()
                                onConfirm()
                            }
                        }
                    } else {
                        pillButton(confirmLabel, primary = !danger, danger = danger) {
                            HostHaptics.perform(bar, if (danger) HostHaptic.REJECT else HostHaptic.CONFIRM)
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

        /**
         * 宿主端表单/参数编辑抽屉（规范 v2.3.0，与 Compose `ClearEditSheet` 1:1 对齐）：
         * 顶部可选「恢复默认」胶囊 + 关闭键，底部固定「取消 / 保存」双按钮；
         * 当 [isDirty] 返回 true 时，点击取消、关闭、返回键或遮罩自动弹出内联未保存放弃确认条，防止误丢草稿。
         */
        fun edit(
            activity: Activity,
            title: String,
            colors: ClearViewColors,
            subtitle: String? = null,
            confirmLabel: String = "保存",
            cancelLabel: String = "取消",
            resetLabel: String? = null,
            onReset: (() -> Unit)? = null,
            isDirty: () -> Boolean = { false },
            onDiscard: (() -> Unit)? = null,
            onDismiss: (() -> Unit)? = null,
            onConfirm: () -> Boolean,
            buildContent: HostUi.(LinearLayout) -> Unit,
        ): HostSheet? {
            var sheetRef: HostSheet? = null
            val guard = HostEditDiscardGuard(isDirty)
            var normalFooter: LinearLayout? = null
            var discardFooter: LinearLayout? = null

            fun setDiscardBanner(visible: Boolean) {
                normalFooter?.visibility = if (visible) View.GONE else View.VISIBLE
                discardFooter?.visibility = if (visible) View.VISIBLE else View.GONE
            }

            sheetRef = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = subtitle,
                onDismiss = onDismiss,
                showCloseButton = true,
                cancelable = true,
                dismissGuard = {
                    val (allow, rejectHaptic) = guard.onRequestDismiss()
                    if (!allow) {
                        if (rejectHaptic) {
                            HostHaptics.perform(normalFooter, HostHaptic.REJECT)
                        }
                        setDiscardBanner(true)
                        false
                    } else {
                        setDiscardBanner(false)
                        true
                    }
                },
                headerExtra = if (resetLabel != null && onReset != null) {
                    { extra ->
                        val resetPill = text(resetLabel, ViewType.CAPTION, colors.accentInk, bold = true, maxLines = 1).apply {
                            gravity = Gravity.CENTER
                            background = pill(colors.accentSoft)
                            minimumHeight = dp(36)
                            setPadding(dp(12), dp(6), dp(12), dp(6))
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                HostHaptics.perform(this, HostHaptic.TICK)
                                onReset()
                                guard.onReset()
                                setDiscardBanner(false)
                            }
                        }
                        extra.addView(resetPill)
                    }
                } else null,
                footer = { bar ->
                    val normal = LinearLayout(viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        sheetRef?.requestDismiss()
                    }
                    val saveBtn = pillButton(confirmLabel, primary = true) {
                        if (onConfirm()) {
                            HostHaptics.perform(bar, HostHaptic.CONFIRM)
                            sheetRef?.dismiss()
                        }
                    }
                    normal.addView(cancelBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f).apply { marginEnd = dp(10) })
                    normal.addView(saveBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f))
                    normalFooter = normal

                    val discard = LinearLayout(viewContext).apply {
                        orientation = LinearLayout.VERTICAL
                        visibility = View.GONE
                        val warnMsg = text("有未保存的修改，确定放弃并关闭吗？", ViewType.LABEL, colors.onWarnSoft, bold = true).apply {
                            background = smoothRounded(colors.warnSoft, ViewRadius.FIELD)
                            setPadding(dp(12), dp(8), dp(12), dp(8))
                        }
                        addView(warnMsg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
                        val btnRow = LinearLayout(viewContext).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        val keepBtn = pillButton("继续编辑", primary = false, outline = true) {
                            guard.onKeepEditing()
                            setDiscardBanner(false)
                        }
                        val dropBtn = pillButton("放弃修改", primary = false, danger = true) {
                            guard.onExplicitDiscard()
                            setDiscardBanner(false)
                            onDiscard?.invoke()
                            sheetRef?.dismiss()
                        }
                        btnRow.addView(keepBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
                        btnRow.addView(dropBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    }
                    discardFooter = discard

                    bar.addView(normal, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    bar.addView(discard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                },
                buildContent = buildContent,
            )
            return sheetRef
        }

        /**
         * 宿主端可搜索单选抽屉（v2.5.0，与 Compose `ClearSearchablePicker` 对齐）：
         * 内置顶部搜索栏 + [HostPinyinMatcher] 实时拼音首字母/全拼过滤 + 底部关闭栏。
         */
        fun <T> picker(
            activity: Activity,
            title: String,
            options: List<HostPickerOption<T>>,
            selectedValue: T?,
            colors: ClearViewColors,
            subtitle: String? = null,
            searchHint: String = "搜索选项（支持拼音首字母）…",
            emptyText: String = "没有匹配的选项",
            cancelLabel: String = "取消",
            onDismiss: (() -> Unit)? = null,
            onSelect: (T) -> Unit,
        ): HostSheet? {
            var sheetRef: HostSheet? = null
            var listHost: LinearLayout? = null
            var query = ""

            fun renderList(ui: HostUi) {
                val host = listHost ?: return
                host.removeAllViews()
                val filtered = filterHostPickerOptions(options, query)
                if (filtered.isEmpty()) {
                    host.addView(ui.emptyState(emptyText))
                    return
                }
                val rows = filtered.map { opt ->
                    ui.optionRow(
                        label = opt.label,
                        selected = opt.value == selectedValue,
                        multi = false,
                        detail = opt.detail,
                    ) {
                        sheetRef?.dismiss()
                        onSelect(opt.value)
                    }
                }
                host.addView(ui.card(rows))
            }

            sheetRef = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = subtitle,
                onDismiss = onDismiss,
                footer = { bar ->
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        sheetRef?.dismiss()
                    }
                    bar.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                },
            ) { body ->
                val search = searchBar(hint = searchHint) { next ->
                    query = next
                    renderList(this)
                }
                body.addView(
                    search,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(10)
                    },
                )
                val container = LinearLayout(viewContext).apply { orientation = LinearLayout.VERTICAL }
                listHost = container
                body.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                renderList(this)
            }
            return sheetRef
        }

        /**
         * 宿主端可搜索多选抽屉（v2.5.0，与 Compose `ClearMultiSearchablePicker` 对齐）：
         * 内置顶部搜索栏 + [HostPinyinMatcher] 实时拼音过滤 + 底部实时计数确认栏。
         */
        fun <T> multiPicker(
            activity: Activity,
            title: String,
            options: List<HostPickerOption<T>>,
            selectedValues: Set<T>,
            colors: ClearViewColors,
            subtitle: String? = null,
            searchHint: String = "搜索选项（支持拼音首字母）…",
            confirmLabel: String = "完成",
            cancelLabel: String = "取消",
            emptyText: String = "没有匹配的选项",
            onDismiss: (() -> Unit)? = null,
            onConfirm: (Set<T>) -> Unit,
        ): HostSheet? {
            val selected = LinkedHashSet(selectedValues)
            var sheetRef: HostSheet? = null
            var listHost: LinearLayout? = null
            var confirmBtnRef: TextView? = null
            var query = ""

            fun updateConfirmLabel() {
                confirmBtnRef?.text = if (selected.isEmpty()) confirmLabel else "$confirmLabel (${selected.size})"
            }

            fun renderList(ui: HostUi) {
                val host = listHost ?: return
                host.removeAllViews()
                val filtered = filterHostPickerOptions(options, query)
                if (filtered.isEmpty()) {
                    host.addView(ui.emptyState(emptyText))
                    return
                }
                val rows = filtered.map { opt ->
                    var rowHandle: HostUi.SelectableOptionRow? = null
                    val handle = ui.selectableOptionRow(
                        label = opt.label,
                        selected = opt.value in selected,
                        multi = true,
                        detail = opt.detail,
                    ) {
                        val nowChecked = if (opt.value in selected) {
                            selected.remove(opt.value)
                            false
                        } else {
                            selected.add(opt.value)
                            true
                        }
                        rowHandle?.setSelectedState(nowChecked)
                        updateConfirmLabel()
                    }
                    rowHandle = handle
                    handle.view
                }
                host.addView(ui.card(rows))
            }

            sheetRef = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = subtitle,
                onDismiss = onDismiss,
                footer = { bar ->
                    val row = LinearLayout(viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        sheetRef?.dismiss()
                    }
                    val okBtn = pillButton(confirmLabel, primary = true) {
                        HostHaptics.perform(bar, HostHaptic.CONFIRM)
                        sheetRef?.dismiss()
                        onConfirm(selected.toSet())
                    }
                    confirmBtnRef = okBtn
                    updateConfirmLabel()
                    row.addView(cancelBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f).apply { marginEnd = dp(10) })
                    row.addView(okBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f))
                    bar.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                },
            ) { body ->
                val search = searchBar(hint = searchHint) { next ->
                    query = next
                    renderList(this)
                }
                body.addView(
                    search,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(10)
                    },
                )
                val container = LinearLayout(viewContext).apply { orientation = LinearLayout.VERTICAL }
                listHost = container
                body.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                renderList(this)
            }
            return sheetRef
        }

        /** 按 [HostPinyinMatcher] 分层相关性过滤并排序候选项（纯函数，100% JVM 可单测）。 */
        fun <T> filterHostPickerOptions(
            options: List<HostPickerOption<T>>,
            query: String,
        ): List<HostPickerOption<T>> {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return options
            return options.mapNotNull { opt ->
                val score = HostPinyinMatcher.scoreMatch(
                    query = trimmed,
                    title = opt.label,
                    subtitle = opt.detail,
                    keywords = opt.keywords,
                )
                if (score > 0) opt to score else null
            }.sortedByDescending { it.second }.map { it.first }
        }
    }
}
