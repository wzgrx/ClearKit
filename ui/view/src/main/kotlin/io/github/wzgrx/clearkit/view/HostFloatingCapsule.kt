package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.hypot

/** 宿主内零权限悬浮胶囊配置。 */
data class HostCapsuleConfig(
    val badgeText: String = "净",
    val size: HostCapsuleSize = HostCapsuleSize.MEDIUM,
    val initialRightEdge: Boolean = true,
    val initialVerticalFraction: Float = 0.62f,
    val idleCollapseDelayMs: Long = 3600L,
    val restingAlpha: Float = 0.88f,
    val collapsedAlpha: Float = 0.56f,
    val contentDescription: String = "模块快捷悬浮球",
)

/**
 * 宿主进程零权限悬浮球 / 边缘胶囊（直接挂载在宿主 `Activity` 的 `decorView` 上，不申请 `SYSTEM_ALERT_WINDOW`）：
 * - 120Hz `HostViewSpring` 阻尼贴边与松手惯性投射；
 * - 闲置超过 `idleCollapseDelayMs` 自动收折为 6dp 极简边缘把手（仍保持 ≥ 48dp 无障碍触控区），点一下即展开；
 * - 严格避让状态栏、导航栏与软键盘安全区，支持点击回调与长按回调，页面销毁自动解绑防泄漏。
 */
class HostFloatingCapsule(
    private val colors: ClearViewColors,
    private val config: HostCapsuleConfig = HostCapsuleConfig(),
    private val onTap: (anchor: HostTouchBox, onRightEdge: Boolean) -> Unit,
    private val onLongPress: (() -> Unit)? = null,
) {
    private val main = Handler(Looper.getMainLooper())
    private var containerRef: WeakReference<FrameLayout>? = null
    private var pillViewRef: WeakReference<TextView>? = null
    private var decorRef: WeakReference<ViewGroup>? = null

    private var onRightEdge: Boolean = config.initialRightEdge
    private var verticalFraction: Float = config.initialVerticalFraction.coerceIn(0.08f, 0.92f)
    private var collapsed: Boolean = false
    private var attached: Boolean = false

    private var springX: HostViewSpring? = null
    private var springY: HostViewSpring? = null

    private val idleCollapseTask = Runnable {
        if (attached && !collapsed) setCollapsed(true)
    }

    val isAttached: Boolean get() = attached
    val isCollapsed: Boolean get() = collapsed
    val isOnRightEdge: Boolean get() = onRightEdge

    @SuppressLint("ClickableViewAccessibility")
    fun attach(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        detach()

        val ui = HostUi(activity, colors)
        val (touchW, touchH) = HostCapsuleMetrics.touchDp(config.size, collapsed = false)
        val root = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(ui.dp(touchW), ui.dp(touchH), Gravity.TOP or Gravity.START)
            elevation = ui.dpF(8f)
            contentDescription = config.contentDescription
            isClickable = true
            isFocusable = true
        }

        val pill = TextView(activity).apply {
            text = config.badgeText
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ViewType.BODY)
            setTextColor(colors.onAccent)
            typeface = Typeface.DEFAULT_BOLD
            elevation = ui.dpF(3f)
        }
        root.addView(pill, FrameLayout.LayoutParams(ui.dp(config.size.visualWidthDp), ui.dp(config.size.visualHeightDp), Gravity.CENTER))

        val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        var longPressed = false
        var tracker: VelocityTracker? = null

        val longPressRunnable = Runnable {
            if (!dragging && attached) {
                longPressed = true
                root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onLongPress?.invoke()
            }
        }

        springX = HostViewSpring(stiffness = 440f, dampingRatio = 0.84f) { root.translationX = it }
        springY = HostViewSpring(stiffness = 440f, dampingRatio = 0.86f) { root.translationY = it }

        root.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    main.removeCallbacks(idleCollapseTask)
                    springX?.cancel()
                    springY?.cancel()
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = v.translationX
                    startY = v.translationY
                    dragging = false
                    longPressed = false
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                    v.animate().alpha(1f).scaleX(0.95f).scaleY(0.95f).setDuration(90L).start()
                    if (onLongPress != null) main.postDelayed(longPressRunnable, longPressTimeout)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(ev)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragging && hypot(dx, dy) > touchSlop) {
                        dragging = true
                        main.removeCallbacks(longPressRunnable)
                        if (collapsed) setCollapsed(false)
                    }
                    if (dragging) {
                        val parentW = decor.width.coerceAtLeast(v.width)
                        val safeTop = HostInsets.top(decor) + ui.dp(8)
                        val safeBottom = (decor.height - HostInsets.bottom(decor) - ui.dp(8)).coerceAtLeast(safeTop + v.height)
                        v.translationX = (startX + dx).coerceIn(0f, (parentW - v.width).toFloat().coerceAtLeast(0f))
                        v.translationY = (startY + dy).coerceIn(safeTop.toFloat(), (safeBottom - v.height).toFloat().coerceAtLeast(safeTop.toFloat()))
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPressRunnable)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    val vt = tracker
                    tracker = null
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle()

                    if (ev.actionMasked == MotionEvent.ACTION_UP && !dragging && !longPressed) {
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        if (collapsed) {
                            setCollapsed(false)
                            scheduleIdleCollapse()
                        } else {
                            onTap(currentAnchorBox(), onRightEdge)
                            scheduleIdleCollapse()
                        }
                    } else {
                        snapToNearestEdge(vx, vy)
                        scheduleIdleCollapse()
                    }
                    true
                }
                else -> false
            }
        }

        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                main.removeCallbacks(idleCollapseTask)
                main.removeCallbacks(longPressRunnable)
                springX?.cancel()
                springY?.cancel()
                attached = false
            }
        })

        decor.addView(root)
        containerRef = WeakReference(root)
        pillViewRef = WeakReference(pill)
        decorRef = WeakReference(decor)
        attached = true
        collapsed = false

        applyVisualState(ui, animate = false)
        decor.post { positionAtEdge(ui, animate = false) }
        scheduleIdleCollapse()
    }

    /** 切换折叠（6dp 边缘把手）或完整胶囊态。 */
    fun setCollapsed(collapse: Boolean) {
        val root = containerRef?.get() ?: return
        if (collapsed == collapse) return
        collapsed = collapse
        val ui = HostUi(root.context, colors)
        applyVisualState(ui, animate = true)
        positionAtEdge(ui, animate = true)
    }

    /** 临时显示或隐藏（如全屏播放视频时隐藏）。 */
    fun setVisible(visible: Boolean) {
        containerRef?.get()?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /** 当前悬浮胶囊在窗口坐标系下的触控锚框，可直接传给 [HostPanelPlacement.place]。 */
    fun currentAnchorBox(): HostTouchBox {
        val root = containerRef?.get() ?: return HostTouchBox(0f, 0f, 0f, 0f)
        return HostTouchBox(
            left = root.translationX,
            top = root.translationY,
            right = root.translationX + root.width,
            bottom = root.translationY + root.height,
        )
    }

    fun detach() {
        main.removeCallbacks(idleCollapseTask)
        springX?.cancel()
        springY?.cancel()
        springX = null
        springY = null
        val root = containerRef?.get()
        if (root != null) {
            (root.parent as? ViewGroup)?.removeView(root)
        }
        containerRef = null
        pillViewRef = null
        decorRef = null
        attached = false
    }

    private fun scheduleIdleCollapse() {
        main.removeCallbacks(idleCollapseTask)
        if (config.idleCollapseDelayMs > 0L) {
            main.postDelayed(idleCollapseTask, config.idleCollapseDelayMs)
        }
    }

    private fun applyVisualState(ui: HostUi, animate: Boolean) {
        val root = containerRef?.get() ?: return
        val pill = pillViewRef?.get() ?: return
        val (vw, vh) = HostCapsuleMetrics.visualDp(config.size, collapsed)
        val lp = (pill.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(ui.dp(vw), ui.dp(vh))
        lp.width = ui.dp(vw)
        lp.height = ui.dp(vh)
        lp.gravity = when {
            collapsed && onRightEdge -> Gravity.END or Gravity.CENTER_VERTICAL
            collapsed && !onRightEdge -> Gravity.START or Gravity.CENTER_VERTICAL
            else -> Gravity.CENTER
        }
        pill.layoutParams = lp
        pill.text = if (collapsed) "" else config.badgeText
        pill.background = if (collapsed) {
            ui.rounded(colors.accent, 999f)
        } else {
            ui.rounded(colors.accent, 999f, colors.line, 1f)
        }
        val targetAlpha = if (collapsed) config.collapsedAlpha else config.restingAlpha
        if (animate) {
            root.animate().alpha(targetAlpha).setDuration(180L).start()
        } else {
            root.alpha = targetAlpha
        }
    }

    private fun snapToNearestEdge(velocityX: Float, velocityY: Float) {
        val root = containerRef?.get() ?: return
        val decor = decorRef?.get() ?: return
        val ui = HostUi(root.context, colors)
        val parentW = decor.width.coerceAtLeast(root.width)
        val centerX = root.translationX + root.width / 2f
        onRightEdge = HostCapsuleMetrics.snapToRightEdge(centerX, velocityX, parentW.toFloat())

        val safeTop = HostInsets.top(decor) + ui.dp(10)
        val safeBottom = (decor.height - HostInsets.bottom(decor) - ui.dp(10)).coerceAtLeast(safeTop + root.height)
        val rangeY = (safeBottom - safeTop - root.height).coerceAtLeast(1)
        val projectedY = HostSpringPhysics.project(root.translationY, velocityY, decay = 0.985f)
            .coerceIn(safeTop.toFloat(), (safeBottom - root.height).toFloat().coerceAtLeast(safeTop.toFloat()))
        verticalFraction = ((projectedY - safeTop) / rangeY.toFloat()).coerceIn(0.05f, 0.95f)

        val targetX = edgeTargetX(decor, root, ui)
        springX?.animate(root.translationX, targetX, velocityX)
        springY?.animate(root.translationY, projectedY, velocityY)
        applyVisualState(ui, animate = true)
    }

    private fun positionAtEdge(ui: HostUi, animate: Boolean) {
        val root = containerRef?.get() ?: return
        val decor = decorRef?.get() ?: return
        if (decor.width <= 0 || decor.height <= 0) return
        val safeTop = HostInsets.top(decor) + ui.dp(10)
        val safeBottom = (decor.height - HostInsets.bottom(decor) - ui.dp(10)).coerceAtLeast(safeTop + root.height)
        val maxY = (safeBottom - root.height).coerceAtLeast(safeTop)
        val targetY = (safeTop + (maxY - safeTop) * verticalFraction).coerceIn(safeTop.toFloat(), maxY.toFloat())
        val targetX = edgeTargetX(decor, root, ui)
        if (animate) {
            springX?.animate(root.translationX, targetX)
            springY?.animate(root.translationY, targetY)
        } else {
            root.translationX = targetX
            root.translationY = targetY
        }
    }

    private fun edgeTargetX(decor: ViewGroup, root: View, ui: HostUi): Float {
        val edgePad = if (collapsed) ui.dp(2) else ui.dp(4)
        val leftSafe = HostInsets.left(decor) + edgePad
        val rightSafe = (decor.width - HostInsets.right(decor) - root.width - edgePad).coerceAtLeast(leftSafe)
        return if (onRightEdge) rightSafe.toFloat() else leftSafe.toFloat()
    }
}
