package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.Dialog
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * 宿主多页导航面板单页定义（v2.5.0）：
 * 与业务完全解耦，通过 [render] 渲染页内列表/设置项，可选启用行内拼音搜索栏。
 */
interface HostNavPage {
    val route: String
    val title: String
    val subtitle: String? get() = null
    val searchable: Boolean get() = false
    val searchHint: String get() = "搜索设置（支持拼音首字母）…"

    /** 构建或刷新页面内容；[query] 为空字符串表示未输入过滤词。 */
    fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController)
}

/** 供 [HostNavPage] 内部调用的多级导航、内建对话层与动态 Sticky Footer 控制器（v2.5.0）。 */
interface HostNavController {
    val currentRoute: String
    val depth: Int
    fun push(page: HostNavPage)
    fun pop(): Boolean
    fun popToRoot()
    fun dismiss()
    fun setFooter(builder: (HostUi.(LinearLayout) -> Unit)?)
    fun showConfirmDialog(
        title: String,
        message: String,
        confirmLabel: String = "确定",
        cancelLabel: String = "取消",
        danger: Boolean = false,
        onConfirm: () -> Unit,
    )
}

/**
 * 多级路由栈与按栈条目绑定的 `scrollY` 记忆状态机（v2.5.0，100% JVM 可单测）：
 * 每个入栈实例独立保存自身 `scrollY`，同路由多次压栈时出栈/替换互不覆盖串味。
 */
class HostNavRouteStack<T : Any>(root: T, private val routeOf: (T) -> String) {
    private data class Entry<T>(
        val page: T,
        var scrollY: Int = 0,
    )

    private val stack = ArrayList<Entry<T>>().apply { add(Entry(root)) }

    val depth: Int get() = stack.size
    val current: T get() = stack.last().page
    val currentScrollY: Int get() = stack.last().scrollY
    val canPop: Boolean get() = stack.size > 1

    fun push(page: T, currentScrollY: Int = 0) {
        stack.last().scrollY = currentScrollY.coerceAtLeast(0)
        stack.add(Entry(page))
    }

    fun pop(): T? {
        if (stack.size <= 1) return null
        return stack.removeAt(stack.lastIndex).page
    }

    fun popToRoot(): Int {
        val dropped = (stack.size - 1).coerceAtLeast(0)
        while (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        }
        return dropped
    }

    fun replaceTop(page: T) {
        if (stack.isEmpty()) {
            stack.add(Entry(page))
        } else {
            stack[stack.lastIndex] = Entry(page)
        }
    }

    fun savedScrollYOf(route: String): Int =
        stack.lastOrNull { routeOf(it.page) == route }?.scrollY ?: 0

    fun saveScrollY(route: String, y: Int) {
        stack.lastOrNull { routeOf(it.page) == route }?.scrollY = y.coerceAtLeast(0)
    }
}

/**
 * 滚动静默延迟调度器纯策略（v2.5.0，100% JVM 可单测）：
 * 列表滚动/惯性期间暂存异步刷新任务，停稳 [QUIET_MS]（120ms）后按 [FRAME_MS]（16ms）节流逐个执行，防止掉帧。
 */
class HostScrollQuietScheduler(
    private val quietMs: Long = QUIET_MS,
    private val frameMs: Long = FRAME_MS,
) {
    private val pending = ArrayDeque<() -> Unit>()
    private var scrolling = false

    val isScrolling: Boolean get() = scrolling
    val pendingCount: Int get() = pending.size

    fun setScrolling(active: Boolean) {
        scrolling = active
    }

    /** 尝试入队或立即运行：未滚动且队列为空时返回 `true`（调用方立即执行），否则暂存返回 `false`。 */
    fun offer(task: () -> Unit): Boolean {
        if (!scrolling && pending.isEmpty()) return true
        pending.addLast(task)
        return false
    }

    /** 取出下一条待执行任务（仅当非滚动态）。 */
    fun pollIfQuiet(): (() -> Unit)? {
        if (scrolling || pending.isEmpty()) return null
        return pending.removeFirst()
    }

    fun clear() {
        pending.clear()
        scrolling = false
    }

    fun quietDelayMs(): Long = quietMs
    fun frameIntervalMs(): Long = frameMs

    companion object {
        const val QUIET_MS = 120L
        const val FRAME_MS = 16L
    }
}

/**
 * 宿主内多页设置滚动容器（v2.5.0，反哺自 `MenuScrollView`）：
 * - 滚动/惯性期间自动暂存异步回包，停稳 120ms 后按 16ms 节流逐个应用；
 * - 使用公开 `fling(0)` 停滚不触碰私有反射字段。
 */
@SuppressLint("ViewConstructor")
class HostMenuScrollView(context: Context) : ScrollView(context) {
    private val main = Handler(Looper.getMainLooper())
    private val scheduler = HostScrollQuietScheduler()
    private val quietProbe = Runnable {
        scheduler.setScrolling(false)
        drainStep()
    }
    private val drainRunner = Runnable { drainStep() }

    /** 当列表正在滑动时自动延迟至停稳 120ms 后逐帧执行，避免列表刷卡掉帧。 */
    fun postWhenQuiet(task: () -> Unit) {
        if (scheduler.offer(task)) {
            task()
        }
    }

    /** 安全停止惯性滚动（仅调用公开 API `fling(0)`）。 */
    fun stopFlingSafely() {
        fling(0)
        scheduler.setScrolling(false)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) {
            scheduler.setScrolling(true)
            main.removeCallbacks(quietProbe)
            main.removeCallbacks(drainRunner)
            main.postDelayed(quietProbe, scheduler.quietDelayMs())
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        main.removeCallbacks(quietProbe)
        main.removeCallbacks(drainRunner)
        scheduler.clear()
    }

    private fun drainStep() {
        val next = scheduler.pollIfQuiet() ?: return
        next()
        if (scheduler.pendingCount > 0) {
            main.postDelayed(drainRunner, scheduler.frameIntervalMs())
        }
    }
}

/**
 * 宿主进程内原生 View 多级可导航设置面板（v2.5.0，零 Compose / 零 AndroidX / 零 `R.*`）：
 * - 内嵌多级路由栈 [HostNavRouteStack]，支持前进/返回水平视差转场（`ViewMotion.PAGE_MS` / `PARALLAX` / `DIM`）与按页记忆 `scrollY`；
 * - 接入 [HostBackDispatcherCompat]：API 34+ 跟手预测返回实时视差预览、API 33 `PRIORITY_OVERLAY` 与 `KEYCODE_BACK` 防重复去重；
 * - 顶部支持可切换行内拼音搜索栏（放大镜矢量图标展开 + `HostPinyinMatcher` 实时过滤）；
 * - 底部支持动态 Sticky Footer（如“重开生效”提示条 / “保存·重置”草稿提交栏）；
 * - 内建 `PanelDialogLayer`（`translationZ = 16dp`），在面板内直接弹出确认框而不新建系统 Window 抢宿主焦点；
 * - 集成 [HostMenuScrollView] 120ms 滚动静默调度，低内存设备（`isLowRamDevice`）自动关闭离屏硬件层；
 * - 当宿主主窗已被异源弹窗覆盖（[HostOverlayStack.covered]）时自动切用干净独立 Dialog 窗口承载！
 */
class HostNavPanel private constructor(
    private val dismissFn: () -> Unit,
    val controller: HostNavController,
) {
    private var closed = false
    val isShowing: Boolean get() = !closed

    fun dismiss() {
        if (closed) return
        closed = true
        dismissFn()
    }

    internal fun markClosed() {
        closed = true
    }

    companion object {
        @SuppressLint("ClickableViewAccessibility")
        fun show(
            activity: Activity,
            rootPage: HostNavPage,
            colors: ClearViewColors,
            asBottomSheet: Boolean = true,
            maxHeightFraction: Float = 0.86f,
            onDismiss: (() -> Unit)? = null,
        ): HostNavPanel? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val useDialogHost = HostOverlayStack.covered(activity)
            if (!useDialogHost && activity.window?.decorView !is ViewGroup) return null
            val ui = HostUi(activity, colors)
            val routeStack = HostNavRouteStack(rootPage) { it.route }
            val backDedup = HostBackDedup()
            val lowRam = isLowRamDevice(activity)

            var dismissAction: (() -> Unit)? = null
            var panelRef: HostNavPanel? = null

            val rootOverlay = object : FrameLayout(ui.viewContext) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && !backDedup.isRepeated(SystemClock.uptimeMillis())) {
                            handleBackPress()
                        }
                        return true
                    }
                    return super.dispatchKeyEvent(event)
                }

                var onBackHandler: (() -> Unit)? = null
                private fun handleBackPress() {
                    onBackHandler?.invoke()
                }
            }.apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                elevation = ui.dpF(HostDecorLayers.ELEVATION_SHEET_DP)
                isFocusableInTouchMode = true
            }

            val scrim = View(ui.viewContext).apply {
                setBackgroundColor(colors.scrim)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            rootOverlay.addView(scrim)

            val panelShell = FrameLayout(ui.viewContext).apply {
                background = if (asBottomSheet) {
                    ui.smoothTopRounded(colors.ground, ViewRadius.SHEET)
                } else {
                    ui.smoothRounded(colors.ground, ViewRadius.HERO, colors.line, 0.5f)
                }
                clipToOutline = true
                isClickable = true
                elevation = ui.dpF(14f)
            }

            val mainColumn = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }

            // 顶部导航栏：返回钮 + 标题/副标题 + 切换搜索钮 + 关闭钮
            val backBtn = FrameLayout(ui.viewContext).apply {
                contentDescription = "返回上一页"
                isClickable = true
                isFocusable = true
                visibility = View.GONE
                addView(
                    ui.icon(HostIcon.Back, colors.text, sizeDp = 20),
                    FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER),
                )
            }
            val titleTv = ui.text(rootPage.title, ViewType.SECTION, colors.text, bold = true, maxLines = 1)
            val subtitleTv = ui.text(rootPage.subtitle.orEmpty(), ViewType.CAPTION, colors.textSecondary, maxLines = 1).apply {
                visibility = if (rootPage.subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
            }
            val searchToggleBtn = FrameLayout(ui.viewContext).apply {
                contentDescription = "搜索"
                isClickable = true
                isFocusable = true
                visibility = if (rootPage.searchable) View.VISIBLE else View.GONE
                addView(
                    ui.icon(HostIcon.Search, colors.textSecondary, sizeDp = 19),
                    FrameLayout.LayoutParams(ui.dp(19), ui.dp(19), Gravity.CENTER),
                )
            }
            val closeBtn = FrameLayout(ui.viewContext).apply {
                contentDescription = "关闭设置面板"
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
            }

            val headerBar = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(10), ui.dp(10), ui.dp(8), ui.dp(8))
                addView(backBtn, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
                val titleCol = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(ui.dp(6), 0, ui.dp(6), 0)
                    addView(titleTv)
                    addView(subtitleTv)
                }
                addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(searchToggleBtn, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
                addView(closeBtn, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
            }
            mainColumn.addView(headerBar)

            // 行内可切换搜索顶栏
            val searchHost = FrameLayout(ui.viewContext).apply {
                visibility = View.GONE
                setPadding(ui.dp(ViewSpace.GUTTER), 0, ui.dp(ViewSpace.GUTTER), ui.dp(8))
            }
            mainColumn.addView(searchHost)
            mainColumn.addView(ui.divider(0f))

            // 页面视差转场舞台
            val stageHost = FrameLayout(ui.viewContext).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            mainColumn.addView(stageHost)

            // 动态 Sticky Footer 槽位
            val footerSlot = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            mainColumn.addView(footerSlot)

            panelShell.addView(mainColumn)

            // 内建对话层（PanelDialogLayer，translationZ = 16dp，不新建系统 Window 防抢宿主焦点）
            val dialogLayer = FrameLayout(ui.viewContext).apply {
                visibility = View.GONE
                setBackgroundColor(colors.scrim)
                translationZ = ui.dpF(16f)
                isClickable = true
                isFocusable = true
            }
            panelShell.addView(
                dialogLayer,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )

            val safeVp = HostInsets.safeViewport(activity, includeIme = false)
            val clampedFraction = maxHeightFraction.coerceIn(0.5f, 0.94f)
            val initialAvailH = safeVp.height().coerceAtLeast(0)
            val maxPanelH = (initialAvailH * clampedFraction).toInt()
                .coerceIn(minOf(ui.dp(320), initialAvailH), initialAvailH)
            val shellLp = if (asBottomSheet) {
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxPanelH, Gravity.BOTTOM)
            } else {
                val cardW = minOf((safeVp.width() - ui.dp(32)).coerceAtLeast(minOf(ui.dp(280), safeVp.width())), ui.dp(440))
                FrameLayout.LayoutParams(cardW, minOf(maxPanelH, ui.dp(560)), Gravity.CENTER)
            }
            rootOverlay.addView(panelShell, shellLp)

            var currentScroll: HostMenuScrollView? = null
            var activeQuery = ""
            var searchOpen = false
            var controllerImpl: HostNavController? = null

            fun closeInlineDialog(): Boolean {
                if (dialogLayer.visibility != View.VISIBLE) return false
                dialogLayer.removeAllViews()
                dialogLayer.visibility = View.GONE
                return true
            }

            fun buildPageView(page: HostNavPage, query: String): HostMenuScrollView {
                val content = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(ui.dp(ViewSpace.GUTTER), ui.dp(10), ui.dp(ViewSpace.GUTTER), ui.dp(16))
                }
                val ctrl = controllerImpl
                if (ctrl != null) {
                    with(page) {
                        ui.render(content, query, ctrl)
                    }
                }
                return HostMenuScrollView(ui.viewContext).apply {
                    isVerticalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    setBackgroundColor(colors.ground)
                    addView(
                        content,
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                }
            }

            fun syncHeader(page: HostNavPage) {
                titleTv.text = page.title
                subtitleTv.text = page.subtitle.orEmpty()
                subtitleTv.visibility = if (page.subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
                backBtn.visibility = if (routeStack.canPop) View.VISIBLE else View.GONE
                searchToggleBtn.visibility = if (page.searchable) View.VISIBLE else View.GONE
                if (!page.searchable) {
                    searchOpen = false
                    activeQuery = ""
                    searchHost.visibility = View.GONE
                    searchHost.removeAllViews()
                }
            }

            fun refreshSearchBar(page: HostNavPage) {
                searchHost.removeAllViews()
                if (!searchOpen || !page.searchable) {
                    searchHost.visibility = View.GONE
                    return
                }
                searchHost.visibility = View.VISIBLE
                val bar = ui.searchBar(hint = page.searchHint, initial = activeQuery) { next ->
                    activeQuery = next
                    currentScroll?.animate()?.cancel()
                    val rebuilt = buildPageView(page, activeQuery)
                    stageHost.removeAllViews()
                    stageHost.addView(
                        rebuilt,
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    currentScroll = rebuilt
                }
                searchHost.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }

            fun transitionTo(page: HostNavPage, direction: Int, restoreScrollY: Int) {
                val outgoing = currentScroll
                outgoing?.stopFlingSafely()
                syncHeader(page)
                if (searchOpen) {
                    searchOpen = false
                    activeQuery = ""
                    searchHost.visibility = View.GONE
                    searchHost.removeAllViews()
                }
                val incoming = buildPageView(page, "")
                stageHost.addView(
                    incoming,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                currentScroll = incoming
                if (restoreScrollY > 0) {
                    incoming.post { incoming.scrollTo(0, restoreScrollY) }
                }

                val widthF = stageHost.width.takeIf { it > 0 }?.toFloat() ?: ui.dpF(360f)
                val reduceMotion = HostMotionPolicy.isReduceMotion(activity)
                if (outgoing == null || direction == 0 || reduceMotion) {
                    if (outgoing != null) stageHost.removeView(outgoing)
                    incoming.translationX = 0f
                    incoming.alpha = 1f
                    return
                }

                val isRtl = ui.metrics.isRtl
                val dirSign = if (isRtl) -direction else direction
                if (!lowRam) {
                    outgoing.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    incoming.setLayerType(ViewGroup.LAYER_TYPE_HARDWARE, null)
                }

                val interp = ViewMotion.physic()
                val dur = (ViewMotion.PAGE_MS * 0.72f).toLong()
                if (direction > 0) {
                    incoming.translationX = dirSign * widthF
                    incoming.animate().translationX(0f).setDuration(dur).setInterpolator(interp).withEndAction {
                        if (!lowRam) incoming.setLayerType(View.LAYER_TYPE_NONE, null)
                    }.start()
                    outgoing.animate()
                        .translationX(-dirSign * widthF * ViewMotion.PARALLAX)
                        .alpha(1f - ViewMotion.DIM * 0.45f)
                        .setDuration(dur)
                        .setInterpolator(interp)
                        .withEndAction {
                            if (!lowRam) outgoing.setLayerType(View.LAYER_TYPE_NONE, null)
                            stageHost.removeView(outgoing)
                        }
                        .start()
                } else {
                    incoming.translationX = dirSign * widthF * ViewMotion.PARALLAX
                    incoming.alpha = 1f - ViewMotion.DIM * 0.45f
                    outgoing.bringToFront()
                    incoming.animate().translationX(0f).alpha(1f).setDuration(dur).setInterpolator(interp).withEndAction {
                        if (!lowRam) incoming.setLayerType(View.LAYER_TYPE_NONE, null)
                    }.start()
                    outgoing.animate()
                        .translationX(-dirSign * widthF)
                        .setDuration(dur)
                        .setInterpolator(interp)
                        .withEndAction {
                            if (!lowRam) outgoing.setLayerType(View.LAYER_TYPE_NONE, null)
                            stageHost.removeView(outgoing)
                        }
                        .start()
                }
            }

            val ctrl = object : HostNavController {
                override val currentRoute: String get() = routeStack.current.route
                override val depth: Int get() = routeStack.depth

                override fun push(page: HostNavPage) {
                    val scrollY = currentScroll?.scrollY ?: 0
                    routeStack.push(page, scrollY)
                    transitionTo(page, direction = 1, restoreScrollY = 0)
                }

                override fun pop(): Boolean {
                    if (closeInlineDialog()) return true
                    if (!routeStack.canPop) return false
                    routeStack.pop()
                    val target = routeStack.current
                    val savedY = routeStack.currentScrollY
                    transitionTo(target, direction = -1, restoreScrollY = savedY)
                    return true
                }

                override fun popToRoot() {
                    closeInlineDialog()
                    if (routeStack.popToRoot() > 0) {
                        val root = routeStack.current
                        transitionTo(root, direction = -1, restoreScrollY = routeStack.currentScrollY)
                    }
                }

                override fun dismiss() {
                    dismissAction?.invoke()
                }

                override fun setFooter(builder: (HostUi.(LinearLayout) -> Unit)?) {
                    footerSlot.removeAllViews()
                    if (builder == null) {
                        footerSlot.visibility = View.GONE
                        return
                    }
                    footerSlot.visibility = View.VISIBLE
                    footerSlot.addView(ui.divider(0f))
                    val inner = LinearLayout(ui.viewContext).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(ui.dp(ViewSpace.GUTTER), ui.dp(10), ui.dp(ViewSpace.GUTTER), ui.dp(12))
                    }
                    ui.builder(inner)
                    footerSlot.addView(inner)
                }

                override fun showConfirmDialog(
                    title: String,
                    message: String,
                    confirmLabel: String,
                    cancelLabel: String,
                    danger: Boolean,
                    onConfirm: () -> Unit,
                ) {
                    dialogLayer.removeAllViews()
                    val card = LinearLayout(ui.viewContext).apply {
                        orientation = LinearLayout.VERTICAL
                        background = ui.smoothRounded(colors.surface, ViewRadius.CARD, colors.line, 0.75f)
                        clipToOutline = true
                        isClickable = true
                        elevation = ui.dpF(18f)
                        setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
                        addView(ui.text(title, ViewType.ITEM_STRONG, colors.text, bold = true, maxLines = 2))
                        addView(ui.text(message, ViewType.BODY, colors.textSecondary).apply {
                            setLineSpacing(0f, 1.3f)
                            setPadding(0, ui.dp(6), 0, ui.dp(14))
                        })
                        val btnRow = LinearLayout(ui.viewContext).apply {
                            orientation = LinearLayout.HORIZONTAL
                            val cancelBtn = ui.pillButton(cancelLabel, primary = false, outline = true) {
                                closeInlineDialog()
                            }
                            val okBtn = ui.pillButton(confirmLabel, primary = !danger, danger = danger) {
                                HostHaptics.perform(this, if (danger) HostHaptic.REJECT else HostHaptic.CONFIRM)
                                closeInlineDialog()
                                onConfirm()
                            }
                            addView(cancelBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(8) })
                            addView(okBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        }
                        addView(btnRow)
                    }
                    dialogLayer.setOnClickListener { closeInlineDialog() }
                    dialogLayer.addView(
                        card,
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                            setMargins(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20))
                        },
                    )
                    dialogLayer.visibility = View.VISIBLE
                }
            }
            controllerImpl = ctrl

            fun resetPredictiveTransform() {
                panelShell.animate().cancel()
                panelShell.translationY = 0f
                currentScroll?.animate()?.cancel()
                currentScroll?.translationX = 0f
            }

            fun handleBackOrDismiss() {
                if (closeInlineDialog()) {
                    resetPredictiveTransform()
                    return
                }
                if (searchOpen) {
                    searchOpen = false
                    activeQuery = ""
                    refreshSearchBar(routeStack.current)
                    val rebuilt = buildPageView(routeStack.current, "")
                    stageHost.removeAllViews()
                    stageHost.addView(rebuilt, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    currentScroll = rebuilt
                    resetPredictiveTransform()
                    return
                }
                if (!ctrl.pop()) {
                    dismissAction?.invoke()
                } else {
                    panelShell.translationY = 0f
                }
            }

            rootOverlay.onBackHandler = ::handleBackOrDismiss
            backBtn.setOnClickListener {
                HostHaptics.perform(it, HostHaptic.TICK)
                ctrl.pop()
            }
            searchToggleBtn.setOnClickListener {
                HostHaptics.perform(it, HostHaptic.TICK)
                searchOpen = !searchOpen
                if (!searchOpen) activeQuery = ""
                refreshSearchBar(routeStack.current)
                if (!searchOpen) {
                    val rebuilt = buildPageView(routeStack.current, "")
                    stageHost.removeAllViews()
                    stageHost.addView(rebuilt, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    currentScroll = rebuilt
                }
            }
            closeBtn.setOnClickListener {
                HostHaptics.perform(it, HostHaptic.TICK)
                dismissAction?.invoke()
            }
            scrim.setOnClickListener { dismissAction?.invoke() }

            transitionTo(rootPage, direction = 0, restoreScrollY = 0)

            var dialogHost: Dialog? = null
            var untrackOwnDialog: (() -> Unit)? = null
            var unregisterDialogBack: (() -> Unit)? = null
            var unwatchDestroy: (() -> Unit)? = null
            var latestEdge = HostEdgeInsets()

            fun syncShellSize() {
                val containerH = rootOverlay.height.takeIf { it > 0 } ?: safeVp.height()
                val containerW = rootOverlay.width.takeIf { it > 0 } ?: safeVp.width()
                val availableH = (containerH - latestEdge.top).coerceAtLeast(0)
                val minH = minOf(ui.dp(320), availableH)
                val desiredH = (availableH * clampedFraction).toInt().coerceIn(minH, availableH)
                var lpChanged = false
                if (asBottomSheet) {
                    if (shellLp.height != desiredH) {
                        shellLp.height = desiredH
                        lpChanged = true
                    }
                } else {
                    val availW = (containerW - latestEdge.left - latestEdge.right).coerceAtLeast(0)
                    val minW = minOf(ui.dp(280), availW)
                    val cardW = minOf((availW - ui.dp(32)).coerceAtLeast(minW), ui.dp(440))
                    val cardH = minOf(desiredH, ui.dp(560))
                    if (shellLp.width != cardW || shellLp.height != cardH) {
                        shellLp.width = cardW
                        shellLp.height = cardH
                        lpChanged = true
                    }
                }
                if (panelShell.paddingBottom != latestEdge.bottom) {
                    panelShell.setPadding(0, 0, 0, latestEdge.bottom)
                }
                if (lpChanged) {
                    panelShell.layoutParams = shellLp
                }
            }

            val overlayLayoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
                    syncShellSize()
                }
            }
            rootOverlay.addOnLayoutChangeListener(overlayLayoutListener)

            val unobserveInsets = HostInsets.observeInsets(rootOverlay, includeIme = true) { edge ->
                latestEdge = edge
                syncShellSize()
            }
            val unregisterBack = if (!useDialogHost) {
                HostBackDispatcherCompat.register(
                    targetView = rootOverlay,
                    activity = activity,
                    dedup = backDedup,
                    onProgress = if (!HostMotionPolicy.isReduceMotion(activity)) {
                        { progress, swipeEdge ->
                            val handlesLocalState = searchOpen || dialogLayer.visibility == View.VISIBLE
                            if (!handlesLocalState) {
                                if (routeStack.canPop) {
                                    val sign = if (swipeEdge == HostBackDispatcherCompat.EDGE_RIGHT) -1f else 1f
                                    currentScroll?.translationX = sign * ui.dpF(48f) * progress
                                } else if (asBottomSheet) {
                                    panelShell.translationY = ui.dpF(96f) * progress
                                }
                            }
                        }
                    } else {
                        null
                    },
                    onCancel = {
                        if (HostMotionPolicy.isReduceMotion(activity)) {
                            resetPredictiveTransform()
                        } else {
                            currentScroll?.animate()?.translationX(0f)?.setDuration(140L)?.start()
                            panelShell.animate().translationY(0f).setDuration(140L).start()
                        }
                    },
                ) {
                    handleBackOrDismiss()
                }
            } else {
                {}
            }

            var cleaned = false
            var dismissNotified = false
            fun releaseAll() {
                if (cleaned) return
                cleaned = true
                panelRef?.markClosed()
                rootOverlay.removeOnLayoutChangeListener(overlayLayoutListener)
                unobserveInsets()
                unregisterBack()
                unregisterDialogBack?.invoke()
                unregisterDialogBack = null
                untrackOwnDialog?.invoke()
                untrackOwnDialog = null
                unwatchDestroy?.invoke()
                unwatchDestroy = null
            }

            fun notifyDismissOnce() {
                if (dismissNotified) return
                dismissNotified = true
                onDismiss?.invoke()
            }

            dismissAction = {
                releaseAll()
                val dlg = dialogHost
                if (dlg != null) {
                    if (dlg.isShowing) {
                        try {
                            dlg.dismiss()
                        } catch (_: Exception) {
                            // 忽略宿主销毁时关闭异常。
                        }
                    }
                    notifyDismissOnce()
                } else {
                    (rootOverlay.parent as? ViewGroup)?.removeView(rootOverlay)
                    notifyDismissOnce()
                }
            }

            if (useDialogHost) {
                val dlg = Dialog(activity)
                dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
                dlg.setCancelable(false)
                dlg.setContentView(rootOverlay)
                dlg.setOnDismissListener {
                    releaseAll()
                    notifyDismissOnce()
                }
                HostWindow.configureCleanDialogWindow(dlg.window, allowImeResize = true)
                dlg.show()
                dialogHost = dlg
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    try {
                        val dispatcher = dlg.onBackInvokedDispatcher
                        val cb = OnBackInvokedCallback {
                            if (!backDedup.isRepeated(SystemClock.uptimeMillis())) {
                                handleBackOrDismiss()
                            }
                        }
                        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb)
                        unregisterDialogBack = {
                            try {
                                dispatcher.unregisterOnBackInvokedCallback(cb)
                            } catch (_: Exception) {
                                // 宿主弹窗已销毁时忽略。
                            }
                        }
                    } catch (_: Exception) {
                        // 回退至 rootOverlay.dispatchKeyEvent(KEYCODE_BACK)。
                    }
                }
                dlg.window?.let { win -> untrackOwnDialog = HostOverlayStack.trackOwnWindow(activity, win) }
                unwatchDestroy = HostActivityDestroyWatcher.watch(activity) {
                    dismissAction.invoke()
                }
            } else {
                val decor = activity.window?.decorView as? ViewGroup
                if (decor == null) {
                    releaseAll()
                    return null
                }
                rootOverlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {}
                    override fun onViewDetachedFromWindow(v: View) {
                        releaseAll()
                    }
                })
                decor.addView(rootOverlay)
                rootOverlay.requestFocus()
            }

            if (!HostMotionPolicy.isReduceMotion(activity)) {
                scrim.alpha = 0f
                scrim.animate().alpha(1f).setDuration(180L).start()
                if (asBottomSheet) {
                    panelShell.translationY = ui.dpF(180f)
                    panelShell.animate().translationY(0f).setDuration(260L).setInterpolator(ViewMotion.physic()).start()
                } else {
                    panelShell.alpha = 0f
                    panelShell.scaleX = 0.94f
                    panelShell.scaleY = 0.94f
                    panelShell.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()
                }
            }

            val instance = HostNavPanel(dismissFn = { dismissAction.invoke() }, controller = ctrl)
            panelRef = instance
            return panelRef
        }

        private fun isLowRamDevice(context: Context): Boolean = try {
            context.getSystemService(ActivityManager::class.java)?.isLowRamDevice ?: false
        } catch (_: Exception) {
            false
        }
    }
}
