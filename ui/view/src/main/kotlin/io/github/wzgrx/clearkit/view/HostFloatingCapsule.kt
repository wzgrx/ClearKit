package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.hypot

/** 宿主内零权限悬浮胶囊配置（v2.5.0 尾部增量扩展，100% 向后兼容）。 */
data class HostCapsuleConfig(
    val badgeText: String = "净",
    val size: HostCapsuleSize = HostCapsuleSize.MEDIUM,
    val initialRightEdge: Boolean = true,
    val initialVerticalFraction: Float = 0.62f,
    val idleCollapseDelayMs: Long = 3600L,
    val restingAlpha: Float = 0.88f,
    val collapsedAlpha: Float = 0.56f,
    val contentDescription: String = "模块快捷悬浮球",
    /** v2.5.0：是否使用 2×2 圆点矢量图标样式替代文字徽标。 */
    val showGridDotsIcon: Boolean = false,
    /** v2.5.0：是否启用底部拖藏热区（拖入松手本会话隐藏并弹出撤销 Toast）。 */
    val enableDragToHide: Boolean = true,
    /** v2.5.0：是否自动注册 [HostTouchGate] 分层触摸闸门与闲置收起宽限盒。 */
    val protectTouch: Boolean = true,
    /** v2.5.0：是否展示右上角激活态语义状态圆点。 */
    val activeIndicator: Boolean = false,
)

/**
 * 宿主进程零权限悬浮球 / 边缘胶囊（v2.5.0 生产完整版，直接挂载在宿主 `Activity` 最顶层窗口，不申请 `SYSTEM_ALERT_WINDOW`）：
 * - 120Hz `HostViewSpring` 阻尼贴边与松手惯性投射（遵守 [HostMotionPolicy.isReduceMotion]）；
 * - 底部拖藏热区 + 本次会话隐藏 + 撤销 `HostToast`，支持 [restoreFromSessionHide]；
 * - 软键盘（IME）弹出时临时上移避让且绝不污染持久化 [verticalFraction]，关闭后精确回落；
 * - 接入 [HostTouchGate] + [HostTouchGrace.COLLAPSE_GRACE_MS] 宽限盒 + Android 10+ 侧滑手势排除区 + [raise] 高 Z 抬升；
 * - 支持 2×2 矢量圆点图标样式、激活态圆点与 TalkBack 自定义无障碍动作 [ACTION_HIDE_ID]（「隐藏悬浮球」）；
 * - `onViewDetachedFromWindow` 内绝不执行同步 `removeView`，避免破坏系统离窗遍历。
 */
class HostFloatingCapsule(
    private var colors: ClearViewColors,
    private val config: HostCapsuleConfig = HostCapsuleConfig(),
    private val onTap: (anchor: HostTouchBox, onRightEdge: Boolean) -> Unit,
    private val onLongPress: (() -> Unit)? = null,
) {
    private val main = Handler(Looper.getMainLooper())
    private var activityRef: WeakReference<Activity>? = null
    private var containerRef: WeakReference<FrameLayout>? = null
    private var pillContainerRef: WeakReference<FrameLayout>? = null
    private var badgeTextRef: WeakReference<TextView>? = null
    private var gridIconRef: WeakReference<HostIconView>? = null
    private var activeDotRef: WeakReference<View>? = null
    private var decorRef: WeakReference<ViewGroup>? = null
    private var dismissZoneRef: WeakReference<FrameLayout>? = null
    private var touchTarget: HostOverlayTouchTarget? = null

    private var onRightEdge: Boolean = config.initialRightEdge
    private var verticalFraction: Float = config.initialVerticalFraction.coerceIn(0.08f, 0.92f)
    private var collapsed: Boolean = false
    private var attached: Boolean = false
    private var sessionHidden: Boolean = false
    private var activeIndicatorShown: Boolean = config.activeIndicator
    private var userDragging: Boolean = false
    private var inHideZone: Boolean = false
    private var tracker: VelocityTracker? = null

    private var recentExpandedBox: HostTouchBox? = null
    private var recentExpandedUntilMs: Long = 0L

    private var springX: HostViewSpring? = null
    private var springY: HostViewSpring? = null
    private var activeLongPressTask: Runnable? = null
    private var detachListenersCleanup: (() -> Unit)? = null

    private val exclusionRect = Rect()
    private val exclusionList = listOf(exclusionRect)

    /** 拖拽落位后回调最新持久化坐标（绝不受软键盘临时避让污染）。 */
    var onPositionChanged: ((rightEdge: Boolean, yFraction: Float) -> Unit)? = null

    /** 会话暂隐状态变化回调。 */
    var onSessionHiddenChanged: ((hidden: Boolean) -> Unit)? = null

    private val idleCollapseTask = Runnable {
        if (attached && !collapsed && !sessionHidden) setCollapsed(true)
    }

    val isAttached: Boolean get() = attached
    val isCollapsed: Boolean get() = collapsed
    val isOnRightEdge: Boolean get() = onRightEdge
    val isSessionHidden: Boolean get() = sessionHidden
    val persistedVerticalFraction: Float get() = verticalFraction

    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    fun attach(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val overlay = HostOverlayStack.topOverlayFor(activity) ?: return
        val decor = overlay.decor
        detach()

        val ui = HostUi(activity, colors)
        val (touchW, touchH) = HostCapsuleMetrics.touchDp(config.size, collapsed = false)
        val root = FrameLayout(ui.viewContext).apply {
            layoutParams = FrameLayout.LayoutParams(ui.dp(touchW), ui.dp(touchH), Gravity.TOP or Gravity.LEFT)
            elevation = ui.dpF(HostDecorLayers.ELEVATION_CAPSULE_DP)
            contentDescription = config.contentDescription
            isClickable = true
            isFocusable = true
            visibility = if (sessionHidden) View.GONE else View.VISIBLE
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(
                        AccessibilityNodeInfo.AccessibilityAction(ACTION_HIDE_ID, "本会话隐藏悬浮球"),
                    )
                }

                override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                    if (action == ACTION_HIDE_ID) {
                        hideForSession(showUndoToast = true)
                        return true
                    }
                    return super.performAccessibilityAction(host, action, args)
                }
            }
        }

        val pillBox = FrameLayout(ui.viewContext).apply {
            elevation = ui.dpF(3f)
        }
        val badgeTv = TextView(ui.viewContext).apply {
            text = config.badgeText
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.spPx(ViewType.BODY))
            setTextColor(colors.onAccent)
            typeface = Typeface.DEFAULT_BOLD
            visibility = if (config.showGridDotsIcon) View.GONE else View.VISIBLE
        }
        val gridIcon = ui.icon(HostIcon.GridDots, colors.onAccent, sizeDp = 18).apply {
            visibility = if (config.showGridDotsIcon) View.VISIBLE else View.GONE
        }
        val activeDot = View(ui.viewContext).apply {
            background = ui.rounded(colors.ok, 999f, colors.surface, 1f)
            visibility = if (config.activeIndicator) View.VISIBLE else View.GONE
        }
        pillBox.addView(badgeTv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pillBox.addView(gridIcon, FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
        pillBox.addView(
            activeDot,
            FrameLayout.LayoutParams(ui.dp(8), ui.dp(8), Gravity.TOP or Gravity.END).apply {
                topMargin = ui.dp(5)
                marginEnd = ui.dp(5)
            },
        )
        root.addView(
            pillBox,
            FrameLayout.LayoutParams(ui.dp(config.size.visualWidthDp), ui.dp(config.size.visualHeightDp), Gravity.CENTER),
        )

        val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        var longPressed = false

        root.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (collapsed) {
                setCollapsed(false)
                scheduleIdleCollapse()
            } else {
                onTap(currentAnchorBox(), onRightEdge)
                if (attached) scheduleIdleCollapse()
            }
        }
        if (onLongPress != null) {
            root.setOnLongClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onLongPress.invoke()
                true
            }
        }

        val longPressRunnable = Runnable {
            if (!dragging && attached && !sessionHidden && root.isShown) {
                longPressed = true
                root.performLongClick()
            }
        }
        activeLongPressTask = longPressRunnable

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
                    userDragging = false
                    longPressed = false
                    inHideZone = false
                    recycleTracker()
                    tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                    if (HostMotionPolicy.isReduceMotion(activity)) {
                        v.alpha = 1f
                    } else {
                        v.animate().alpha(1f).scaleX(0.95f).scaleY(0.95f).setDuration(90L).start()
                    }
                    if (onLongPress != null) main.postDelayed(longPressRunnable, longPressTimeout)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(ev)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragging && hypot(dx, dy) > touchSlop) {
                        dragging = true
                        userDragging = true
                        main.removeCallbacks(longPressRunnable)
                        if (collapsed) setCollapsed(false)
                        if (config.enableDragToHide) showDismissZone(decor, ui)
                    }
                    if (dragging) {
                        val currentUi = HostUi(activity, colors)
                        val edge = HostInsets.edgeInsets(decor, includeIme = true)
                        val parentW = decor.width.coerceAtLeast(v.width)
                        val safeLeft = edge.left.toFloat()
                        val safeRight = (parentW - edge.right - v.width).toFloat().coerceAtLeast(safeLeft)
                        val safeTop = (edge.top + currentUi.dp(8)).toFloat()
                        val safeBottom = (decor.height - edge.bottom - currentUi.dp(8) - v.height).toFloat().coerceAtLeast(safeTop)
                        v.translationX = (startX + dx).coerceIn(safeLeft, safeRight)
                        v.translationY = (startY + dy).coerceIn(safeTop, safeBottom)
                        if (config.enableDragToHide) {
                            updateDismissZoneHover(v, decor, currentUi)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPressRunnable)
                    userDragging = false
                    val shouldHide = config.enableDragToHide && ev.actionMasked == MotionEvent.ACTION_UP && inHideZone
                    inHideZone = false
                    hideDismissZone()
                    if (HostMotionPolicy.isReduceMotion(activity)) {
                        v.scaleX = 1f
                        v.scaleY = 1f
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    }
                    tracker?.computeCurrentVelocity(1000)
                    val vx = tracker?.xVelocity ?: 0f
                    val vy = tracker?.yVelocity ?: 0f
                    recycleTracker()

                    when {
                        shouldHide -> hideForSession(showUndoToast = true)
                        ev.actionMasked == MotionEvent.ACTION_UP && !dragging && !longPressed -> {
                            v.performClick()
                        }
                        else -> {
                            snapToNearestEdge(vx, vy)
                            scheduleIdleCollapse()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        val rootLayoutListener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            updateSystemGestureExclusion(v)
        }
        root.addOnLayoutChangeListener(rootLayoutListener)

        val unobserveInsets = HostInsets.observeInsets(root, includeIme = true) { _ ->
            if (attached && !userDragging) {
                positionAtEdge(HostUi(activity, colors), animate = true)
            }
        }
        val decorLayoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val sizeChanged = (right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)
            if (sizeChanged && attached && !userDragging) {
                positionAtEdge(HostUi(activity, colors), animate = false)
            }
        }
        decor.addOnLayoutChangeListener(decorLayoutListener)

        val target = if (config.protectTouch) {
            HostOverlayTouchTarget(
                view = root,
                layer = HostDecorLayers.TOUCH_LAYER_CAPSULE,
                graceBoxProvider = { recentExpandedBox to recentExpandedUntilMs },
            ).also { it.attach(overlay.window) }
        } else {
            null
        }
        touchTarget = target

        val unwatchDestroy = HostActivityDestroyWatcher.watch(activity) {
            if (activityRef?.get() === activity) {
                detach()
            }
        }

        detachListenersCleanup = {
            unwatchDestroy()
            unobserveInsets()
            target?.detach()
            touchTarget = null
            root.removeOnLayoutChangeListener(rootLayoutListener)
            decor.removeOnLayoutChangeListener(decorLayoutListener)
        }

        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                updateSystemGestureExclusion(v)
            }

            override fun onViewDetachedFromWindow(v: View) {
                // 离窗回调内绝不执行同步 removeView，仅清理句柄与定时任务。
                if (containerRef?.get() === v) releaseInteraction(fromDetachCallback = true)
            }
        })

        decor.addView(root)
        activityRef = WeakReference(activity)
        containerRef = WeakReference(root)
        pillContainerRef = WeakReference(pillBox)
        badgeTextRef = WeakReference(badgeTv)
        gridIconRef = WeakReference(gridIcon)
        activeDotRef = WeakReference(activeDot)
        decorRef = WeakReference(decor)
        attached = true
        collapsed = false

        applyVisualState(ui, animate = false)
        decor.post {
            if (!attached) return@post
            positionAtEdge(HostUi(activity, colors), animate = false)
            updateSystemGestureExclusion(root)
        }
        scheduleIdleCollapse()
    }

    /** 抬升悬浮胶囊 Z-Order 压过宿主动态追加的兄弟视图（v2.5.0）。 */
    fun raise() {
        val root = containerRef?.get() ?: return
        val act = activityRef?.get()
        val minZ = if (act != null) HostUi(act, colors).dpF(HostDecorLayers.ELEVATION_CAPSULE_DP) else root.elevation
        HostDecorLayers.raise(root, minElevationPx = minZ, aboveSiblings = true)
    }

    /** 本会话临时隐藏悬浮胶囊，可选弹出带「撤销」按钮的 [HostToast]。 */
    @JvmOverloads
    fun hideForSession(showUndoToast: Boolean = true) {
        sessionHidden = true
        main.removeCallbacks(idleCollapseTask)
        clearTouchGraceAndPending()
        hideDismissZone()
        containerRef?.get()?.visibility = View.GONE
        onSessionHiddenChanged?.invoke(true)
        if (showUndoToast) {
            val act = activityRef?.get()
            if (act != null && !act.isFinishing && !act.isDestroyed) {
                HostToast.show(
                    activity = act,
                    colors = colors,
                    message = "本次会话已隐藏悬浮球",
                    detail = "重进页面或点击右侧可恢复",
                    action = "撤销",
                    durationMs = 4200L,
                ) {
                    restoreFromSessionHide()
                }
            }
        }
    }

    /** 从本会话隐藏态恢复显示悬浮胶囊。 */
    fun restoreFromSessionHide() {
        sessionHidden = false
        val root = containerRef?.get()
        if (root != null) {
            root.visibility = View.VISIBLE
            raise()
            scheduleIdleCollapse()
        }
        onSessionHiddenChanged?.invoke(false)
    }

    /** 运行时热更新悬浮胶囊配色（宿主切换深浅模式或模块更改强调色时免拆挂刷新）。 */
    fun updateColors(newColors: ClearViewColors) {
        colors = newColors
        val root = containerRef?.get() ?: return
        val act = activityRef?.get()
        val ui = HostUi(act ?: root.context, colors)
        badgeTextRef?.get()?.setTextColor(colors.onAccent)
        gridIconRef?.get()?.setTintColor(colors.onAccent)
        activeDotRef?.get()?.background = ui.rounded(colors.ok, 999f, colors.surface, 1f)
        applyVisualState(ui, animate = false)
    }

    /** 更新激活态圆点显示（v2.5.0）。 */
    fun setActiveIndicator(active: Boolean) {
        activeIndicatorShown = active
        activeDotRef?.get()?.visibility = if (active && !collapsed) View.VISIBLE else View.GONE
    }

    /** 切换折叠（6dp 边缘把手）或完整胶囊态（记录收起前展开盒以启用 800ms 宽限防点穿）。 */
    fun setCollapsed(collapse: Boolean) {
        val root = containerRef?.get() ?: return
        if (collapsed == collapse) return
        if (collapse) {
            recentExpandedBox = currentWindowBox(root)
            recentExpandedUntilMs = SystemClock.uptimeMillis() + HostTouchGrace.COLLAPSE_GRACE_MS
        } else {
            recentExpandedBox = null
            recentExpandedUntilMs = 0L
        }
        collapsed = collapse
        val ui = HostUi(activityRef?.get() ?: root.context, colors)
        applyVisualState(ui, animate = true)
        positionAtEdge(ui, animate = true)
    }

    /** 临时显示或隐藏（如全屏播放视频时隐藏）。 */
    fun setVisible(visible: Boolean) {
        if (sessionHidden && visible) return
        if (!visible) {
            clearTouchGraceAndPending()
            main.removeCallbacks(idleCollapseTask)
        }
        containerRef?.get()?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun clearTouchGraceAndPending() {
        recentExpandedBox = null
        recentExpandedUntilMs = 0L
        activeLongPressTask?.let(main::removeCallbacks)
    }

    /** 当前悬浮胶囊在窗口坐标系下的物理触控锚框，可直接传给 [HostPanelPlacement.place]。 */
    fun currentAnchorBox(): HostTouchBox {
        val root = containerRef?.get() ?: return HostTouchBox(0f, 0f, 0f, 0f)
        val left = root.x
        val top = root.y
        return HostTouchBox(
            left = left,
            top = top,
            right = left + root.width,
            bottom = top + root.height,
        )
    }

    private fun currentWindowBox(view: View): HostTouchBox? {
        val rect = Rect()
        if (!view.isAttachedToWindow || !view.getGlobalVisibleRect(rect)) return null
        return HostTouchBox(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
    }

    private fun showDismissZone(decor: ViewGroup, ui: HostUi) {
        if (dismissZoneRef?.get() != null) return
        val edge = HostInsets.edgeInsets(decor, includeIme = true)
        val zone = FrameLayout(ui.viewContext).apply {
            background = ui.pill(colors.dangerSoft, strokeColor = colors.danger, ripple = false)
            elevation = ui.dpF(HostDecorLayers.ELEVATION_CAPSULE_DP - 1f)
            alpha = 0f
            val row = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(
                    ui.icon(HostIcon.Trash, colors.onDangerSoft, sizeDp = 16),
                    LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)).apply { marginEnd = ui.dp(6) },
                )
                addView(ui.text("拖到此处本次隐藏", ViewType.LABEL, colors.onDangerSoft, bold = true, maxLines = 1))
            }
            addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(10))
        }
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ui.dp(46),
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            bottomMargin = edge.bottom + ui.dp(24)
        }
        decor.addView(zone, lp)
        dismissZoneRef = WeakReference(zone)
        if (HostMotionPolicy.isReduceMotion(decor.context)) {
            zone.alpha = 1f
        } else {
            zone.animate().alpha(1f).setDuration(140L).start()
        }
    }

    private fun updateDismissZoneHover(capsuleRoot: View, decor: ViewGroup, ui: HostUi) {
        val zone = dismissZoneRef?.get() ?: return
        val cx = capsuleRoot.x + capsuleRoot.width * 0.5f
        val cy = capsuleRoot.y + capsuleRoot.height * 0.5f
        val zoneTop = if (zone.height > 0) zone.top.toFloat() else (decor.height - ui.dp(96)).toFloat()
        val zoneLeft = if (zone.width > 0) zone.left.toFloat() - ui.dp(24) else decor.width * 0.2f
        val zoneRight = if (zone.width > 0) zone.right.toFloat() + ui.dp(24) else decor.width * 0.8f
        val hit = cy >= zoneTop - ui.dp(16) && cx in zoneLeft..zoneRight
        if (hit != inHideZone) {
            inHideZone = hit
            if (hit) {
                HostHaptics.perform(capsuleRoot, HostHaptic.REJECT)
                zone.background = ui.pill(colors.danger, ripple = false)
                if (!HostMotionPolicy.isReduceMotion(decor.context)) {
                    zone.animate().scaleX(1.08f).scaleY(1.08f).setDuration(110L).start()
                }
            } else {
                zone.background = ui.pill(colors.dangerSoft, strokeColor = colors.danger, ripple = false)
                if (!HostMotionPolicy.isReduceMotion(decor.context)) {
                    zone.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                }
            }
        }
    }

    private fun hideDismissZone(deferRemoval: Boolean = false) {
        val zone = dismissZoneRef?.get() ?: return
        dismissZoneRef = null
        if (deferRemoval) {
            main.post { (zone.parent as? ViewGroup)?.removeView(zone) }
        } else {
            (zone.parent as? ViewGroup)?.removeView(zone)
        }
    }

    private fun recycleTracker() {
        tracker?.recycle()
        tracker = null
    }

    private fun releaseInteraction(fromDetachCallback: Boolean = false) {
        attached = false
        recycleTracker()
        hideDismissZone(deferRemoval = fromDetachCallback)
        main.removeCallbacks(idleCollapseTask)
        clearTouchGraceAndPending()
        activeLongPressTask = null
        detachListenersCleanup?.invoke()
        detachListenersCleanup = null
        springX?.cancel()
        springY?.cancel()
        springX = null
        springY = null
        userDragging = false
        inHideZone = false
    }

    fun detach() {
        releaseInteraction()
        val root = containerRef?.get()
        if (root != null) {
            (root.parent as? ViewGroup)?.removeView(root)
        }
        activityRef = null
        containerRef = null
        pillContainerRef = null
        badgeTextRef = null
        gridIconRef = null
        activeDotRef = null
        decorRef = null
    }

    private fun updateSystemGestureExclusion(root: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && root.width > 0 && root.height > 0) {
            exclusionRect.set(0, 0, root.width, root.height)
            root.systemGestureExclusionRects = exclusionList
        }
    }

    private fun scheduleIdleCollapse() {
        main.removeCallbacks(idleCollapseTask)
        if (config.idleCollapseDelayMs > 0L && !sessionHidden) {
            main.postDelayed(idleCollapseTask, config.idleCollapseDelayMs)
        }
    }

    @SuppressLint("RtlHardcoded")
    private fun applyVisualState(ui: HostUi, animate: Boolean) {
        val root = containerRef?.get() ?: return
        val pillBox = pillContainerRef?.get() ?: return
        val badgeTv = badgeTextRef?.get()
        val gridIcon = gridIconRef?.get()
        val activeDot = activeDotRef?.get()
        val (vw, vh) = HostCapsuleMetrics.visualDp(config.size, collapsed)
        val lp = (pillBox.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(ui.dp(vw), ui.dp(vh))
        lp.width = ui.dp(vw)
        lp.height = ui.dp(vh)
        lp.gravity = when {
            collapsed && onRightEdge -> Gravity.RIGHT or Gravity.CENTER_VERTICAL
            collapsed && !onRightEdge -> Gravity.LEFT or Gravity.CENTER_VERTICAL
            else -> Gravity.CENTER
        }
        pillBox.layoutParams = lp
        if (collapsed) {
            badgeTv?.visibility = View.GONE
            gridIcon?.visibility = View.GONE
            activeDot?.visibility = View.GONE
        } else {
            badgeTv?.visibility = if (config.showGridDotsIcon) View.GONE else View.VISIBLE
            gridIcon?.visibility = if (config.showGridDotsIcon) View.VISIBLE else View.GONE
            activeDot?.visibility = if (activeIndicatorShown) View.VISIBLE else View.GONE
        }
        pillBox.background = if (collapsed) {
            ui.rounded(colors.accent, 999f)
        } else {
            ui.rounded(colors.accent, 999f, colors.line, 1f)
        }
        val targetAlpha = if (collapsed) config.collapsedAlpha else config.restingAlpha
        if (animate && !HostMotionPolicy.isReduceMotion(root.context)) {
            root.animate().alpha(targetAlpha).setDuration(180L).start()
        } else {
            root.animate().cancel()
            root.alpha = targetAlpha
        }
    }

    private fun snapToNearestEdge(velocityX: Float, velocityY: Float) {
        val root = containerRef?.get() ?: return
        val decor = decorRef?.get() ?: return
        val ui = HostUi(activityRef?.get() ?: root.context, colors)
        // 持久化 yFraction 始终基于不含软键盘的导航栏安全区计算，避免键盘弹起拖动污染持久化比例。
        val baseEdge = HostInsets.edgeInsets(decor, includeIme = false)
        val imeHeight = HostInsets.imeBottom(decor)
        val parentW = decor.width.coerceAtLeast(root.width)
        val centerX = root.x + root.width / 2f
        onRightEdge = HostCapsuleMetrics.snapToRightEdge(centerX, velocityX, parentW.toFloat())

        val safeTop = baseEdge.top + ui.dp(10)
        val baseSafeBottom = (decor.height - baseEdge.bottom - ui.dp(10)).coerceAtLeast(safeTop + root.height)
        val baseRangeY = (baseSafeBottom - safeTop - root.height).coerceAtLeast(1)
        val displayMaxY = computeImeSafeMaxY(decor.height, baseEdge.bottom, imeHeight, ui.dp(10), safeTop, root.height)
        val projectedY = HostSpringPhysics.project(root.translationY, velocityY, decay = 0.985f)
            .coerceIn(safeTop.toFloat(), displayMaxY.toFloat())
        if (imeHeight <= 0) {
            verticalFraction = ((projectedY - safeTop) / baseRangeY.toFloat()).coerceIn(0.05f, 0.95f)
        }
        onPositionChanged?.invoke(onRightEdge, verticalFraction)

        val targetX = edgeTargetX(decor, root, ui, baseEdge)
        springX?.animate(root.translationX, targetX, velocityX)
        springY?.animate(root.translationY, projectedY, velocityY)
        applyVisualState(ui, animate = true)
    }

    private fun positionAtEdge(ui: HostUi, animate: Boolean) {
        val root = containerRef?.get() ?: return
        val decor = decorRef?.get() ?: return
        if (decor.width <= 0 || decor.height <= 0) return
        val baseEdge = HostInsets.edgeInsets(decor, includeIme = false)
        val imeHeight = HostInsets.imeBottom(decor)
        val safeTop = baseEdge.top + ui.dp(10)
        val baseMaxY = (decor.height - baseEdge.bottom - ui.dp(10) - root.height).coerceAtLeast(safeTop)
        val desiredBaseY = (safeTop + (baseMaxY - safeTop) * verticalFraction).coerceIn(safeTop.toFloat(), baseMaxY.toFloat())
        // 键盘弹出时只临时上抬显示坐标，绝不改写 verticalFraction；键盘收起即回落到原位。
        val displayMaxY = computeImeSafeMaxY(decor.height, baseEdge.bottom, imeHeight, ui.dp(10), safeTop, root.height)
        val targetY = minOf(desiredBaseY, displayMaxY.toFloat()).coerceAtLeast(safeTop.toFloat())
        val targetX = edgeTargetX(decor, root, ui, baseEdge)
        if (animate && !HostMotionPolicy.isReduceMotion(root.context)) {
            springX?.animate(root.translationX, targetX)
            springY?.animate(root.translationY, targetY)
        } else {
            springX?.cancel()
            springY?.cancel()
            root.translationX = targetX
            root.translationY = targetY
        }
    }

    private fun computeImeSafeMaxY(
        decorHeight: Int,
        navBottom: Int,
        imeBottom: Int,
        marginPx: Int,
        safeTop: Int,
        viewHeight: Int,
    ): Int {
        val bottomInset = maxOf(navBottom, imeBottom)
        return (decorHeight - bottomInset - marginPx - viewHeight).coerceAtLeast(safeTop)
    }

    private fun edgeTargetX(decor: ViewGroup, root: View, ui: HostUi, edge: HostEdgeInsets): Float {
        val edgePad = if (collapsed) ui.dp(2) else ui.dp(4)
        val leftSafe = edge.left + edgePad
        val rightSafe = (decor.width - edge.right - root.width - edgePad).coerceAtLeast(leftSafe)
        return if (onRightEdge) rightSafe.toFloat() else leftSafe.toFloat()
    }

    companion object {
        /** TalkBack 自定义无障碍操作 ID：本会话隐藏悬浮球。 */
        const val ACTION_HIDE_ID = 0x434B0001
    }
}
