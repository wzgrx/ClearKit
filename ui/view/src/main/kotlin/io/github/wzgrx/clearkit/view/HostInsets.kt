package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 宿主进程系统安全区工具（零 AndroidX 依赖）：
 * - Android 11+ 通过 `WindowInsets.Type.systemBars() or displayCutout() or ime()` 精确避让状态栏、挖孔、导航栏与软键盘；
 * - 旧系统回退到 `systemWindowInset*` / `stableInsetBottom` 与可见视口兜底，防 HyperOS / ColorOS 半高异常；
 * - 提供纯平台 [observeInsets] / [installDynamicBottomPadding] / [installSafeTopPadding]，安全绑定在自有浮层 View 上不覆盖宿主监听。
 */
object HostInsets {
    private val hubs = WeakHashMap<View, WeakReference<InsetsHub>>()

    fun top(view: View): Int {
        val insets = view.rootWindowInsets
        val fromInsets = if (insets != null) {
            extractTop(insets)
        } else {
            0
        }
        return if (fromInsets > 0) fromInsets else statusBarHeightFallback(view.context)
    }

    fun bottom(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return extractBottom(insets, includeIme = true, includeCutout = true)
    }

    /** 仅系统导航栏底部安全区（不含软键盘与底缘切口高度）。 */
    fun navBarBottom(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return extractBottom(insets, includeIme = false, includeCutout = false)
    }

    /** 仅软键盘高度（键盘收起时为 0）。 */
    fun imeBottom(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.ime()).bottom
        } else {
            @Suppress("DEPRECATION")
            (insets.systemWindowInsetBottom - insets.stableInsetBottom).coerceAtLeast(0)
        }
    }

    fun left(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return extractLeft(insets)
    }

    fun right(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return extractRight(insets)
    }

    /** 一次性读取四边系统安全区（支持可选包含软键盘）。 */
    fun edgeInsets(view: View, includeIme: Boolean = true): HostEdgeInsets {
        val insets = view.rootWindowInsets
        val ctx: Context? = view.context
        val base = if (insets != null) {
            extractEdgeInsets(insets, ctx, includeIme)
        } else {
            HostEdgeInsets(top = if (ctx != null) statusBarHeightFallback(ctx) else 0)
        }
        if (includeIme && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val root = view.rootView ?: view
            if (root.height > 0) {
                val visibleFrame = Rect()
                root.getWindowVisibleDisplayFrame(visibleFrame)
                val location = IntArray(2)
                root.getLocationOnScreen(location)
                val gap = computeLegacyImeBottomGap(
                    rootTopOnScreen = location[1],
                    rootHeight = root.height,
                    visibleBottomOnScreen = visibleFrame.bottom,
                )
                if (gap > 0) {
                    return base.copy(bottom = maxOf(base.bottom, gap))
                }
            }
        }
        return base
    }

    /** Android 10 及以下统一到屏幕坐标系计算软键盘底缘遮挡高度（100% JVM 可单测）。 */
    internal fun computeLegacyImeBottomGap(
        rootTopOnScreen: Int,
        rootHeight: Int,
        visibleBottomOnScreen: Int,
    ): Int {
        if (rootHeight <= 0) return 0
        val rootBottomOnScreen = rootTopOnScreen + rootHeight
        val visibleHeightInWindow = visibleBottomOnScreen - rootTopOnScreen
        val gap = (rootBottomOnScreen - visibleBottomOnScreen).coerceAtLeast(0)
        return if (
            visibleHeightInWindow > rootHeight / 3 &&
            visibleBottomOnScreen <= rootBottomOnScreen &&
            gap < (rootHeight * 2) / 3
        ) {
            gap
        } else {
            0
        }
    }

    /**
     * 计算宿主 Activity 当前安全可视矩形 `(left, top, right, bottom)`（窗口坐标系）：
     * 优先使用 `decorView` 实测尺寸（避免多窗/分屏/折叠屏尺寸失真），未布局时自动回退到 WindowMetrics / DisplayMetrics。
     */
    fun safeViewport(activity: Activity, includeIme: Boolean = true): Rect {
        val decor = activity.window?.decorView
        val (w, h) = resolveWindowSize(activity, decor)
        val edge = if (decor != null) {
            edgeInsets(decor, includeIme)
        } else {
            HostEdgeInsets(top = statusBarHeightFallback(activity))
        }
        val safeRight = (w - edge.right).coerceAtLeast(edge.left)
        val safeBottom = (h - edge.bottom).coerceAtLeast(edge.top)
        return Rect(edge.left, edge.top, safeRight, safeBottom)
    }

    /**
     * 在自有 View 上监听系统安全区与软键盘变化，返回幂等解绑回调。
     * 支持同一 View 上多订阅者并存与按订阅独立解绑，仅在最后一个订阅释放后清空底层监听器。
     * 注意：仅绑定到我们自己的浮层 View，切勿直接绑定到宿主 `decorView` 以免覆盖宿主监听。
     */
    fun observeInsets(
        view: View,
        includeIme: Boolean = true,
        onChange: (HostEdgeInsets) -> Unit,
    ): () -> Unit {
        val subscriber = InsetsSubscriber(includeIme = includeIme, onChange = onChange)
        val hub = synchronized(hubs) {
            val existing = hubs[view]?.get()
            val targetHub = if (existing != null) {
                existing
            } else {
                val created = InsetsHub(view)
                created.attach(view)
                hubs[view] = WeakReference(created)
                created
            }
            targetHub.subscribers.add(subscriber)
            targetHub
        }

        var hubRef: InsetsHub? = hub
        var subRef: InsetsSubscriber? = subscriber
        val unregister: () -> Unit = {
            val activeHub = hubRef
            val activeSub = subRef
            if (activeHub != null && activeSub != null) {
                hubRef = null
                subRef = null
                var shouldDetach = false
                val targetView = activeHub.viewRef.get()
                synchronized(hubs) {
                    if (activeSub.active) {
                        activeSub.active = false
                        activeHub.subscribers.remove(activeSub)
                        if (activeHub.subscribers.isEmpty()) {
                            if (targetView != null && hubs[targetView]?.get() === activeHub) {
                                hubs.remove(targetView)
                            }
                            shouldDetach = true
                        }
                    }
                }
                if (shouldDetach) {
                    activeHub.detach(targetView)
                }
            }
        }

        var initialized = false
        try {
            subscriber.dispatch(edgeInsets(view, includeIme))
            if (view.isAttachedToWindow) {
                view.requestApplyInsets()
            }
            initialized = true
        } finally {
            if (!initialized) {
                unregister()
            }
        }
        return unregister
    }

    internal fun subscriberCountForTest(view: View): Int = synchronized(hubs) {
        hubs[view]?.get()?.subscribers?.size ?: 0
    }

    private class InsetsSubscriber(
        val includeIme: Boolean,
        private val onChange: (HostEdgeInsets) -> Unit,
    ) {
        var active: Boolean = true
        private var lastApplied: HostEdgeInsets? = null

        fun dispatch(next: HostEdgeInsets) {
            if (!active) return
            if (next != lastApplied) {
                lastApplied = next
                onChange(next)
            }
        }
    }

    private class InsetsHub(view: View) {
        val viewRef: WeakReference<View> = WeakReference(view)
        val subscribers = ArrayList<InsetsSubscriber>()

        private val listener = View.OnApplyWindowInsetsListener { v, insets ->
            val snapshot = synchronized(hubs) { subscribers.toList() }
            if (snapshot.isEmpty()) return@OnApplyWindowInsetsListener insets
            var withIme: HostEdgeInsets? = null
            var withoutIme: HostEdgeInsets? = null
            for (sub in snapshot) {
                if (!sub.active) continue
                val edge = if (sub.includeIme) {
                    withIme ?: extractEdgeInsets(insets, v.context, includeIme = true).also { withIme = it }
                } else {
                    withoutIme ?: extractEdgeInsets(insets, v.context, includeIme = false).also { withoutIme = it }
                }
                sub.dispatch(edge)
            }
            insets
        }

        private val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.requestApplyInsets()
            }

            override fun onViewDetachedFromWindow(v: View) {}
        }

        fun attach(target: View) {
            target.setOnApplyWindowInsetsListener(listener)
            var attached = false
            try {
                target.addOnAttachStateChangeListener(attachListener)
                attached = true
            } finally {
                if (!attached) {
                    target.setOnApplyWindowInsetsListener(null)
                }
            }
        }

        fun detach(target: View? = viewRef.get()) {
            val v = target ?: return
            v.setOnApplyWindowInsetsListener(null)
            v.removeOnAttachStateChangeListener(attachListener)
        }
    }

    /** 动态同步目标 View 底部内边距（基础底距 + 导航栏/软键盘安全区），返回解绑回调。 */
    fun installDynamicBottomPadding(
        target: View,
        baseBottomPx: Int,
        includeIme: Boolean = true,
        onInsetChanged: ((Int) -> Unit)? = null,
    ): () -> Unit = observeInsets(target, includeIme = includeIme) { edge ->
        val desired = baseBottomPx + edge.bottom
        if (target.paddingBottom != desired) {
            target.setPadding(target.paddingLeft, target.paddingTop, target.paddingRight, desired)
            onInsetChanged?.invoke(edge.bottom)
        }
    }

    /** 动态同步目标 View 顶部内边距（基础顶距 + 状态栏/挖孔安全区），返回解绑回调。 */
    fun installSafeTopPadding(
        target: View,
        baseTopPx: Int = 0,
        onInsetChanged: ((Int) -> Unit)? = null,
    ): () -> Unit = observeInsets(target, includeIme = false) { edge ->
        val desired = baseTopPx + edge.top
        if (target.paddingTop != desired) {
            target.setPadding(target.paddingLeft, desired, target.paddingRight, target.paddingBottom)
            onInsetChanged?.invoke(edge.top)
        }
    }

    /**
     * API 30+ 零依赖 `WindowInsetsAnimation.Callback` 120Hz 软键盘逐帧跟手监听（v2.5.0）：
     * - 仅绑定在模块自有浮层 View 上，不触碰宿主 `decorView` 回调；
     * - 键盘弹出/收起期间每帧回调当前软键盘高度 `imeBottomPx`，在 API 28–29 安全返回空解绑（由 `observeInsets` 兜底）。
     */
    fun installImeAnimation(
        view: View,
        onProgress: (imeBottomPx: Int) -> Unit,
    ): () -> Unit {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return {}
        var lastIme = -1
        val callback = object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(
                insets: WindowInsets,
                runningAnimations: MutableList<WindowInsetsAnimation>,
            ): WindowInsets {
                val imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
                if (imeBottom != lastIme) {
                    lastIme = imeBottom
                    onProgress(imeBottom)
                }
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimation) {
                val imeBottom = view.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
                if (imeBottom != lastIme) {
                    lastIme = imeBottom
                    onProgress(imeBottom)
                }
            }
        }
        view.setWindowInsetsAnimationCallback(callback)
        var removed = false
        return {
            if (!removed) {
                removed = true
                view.setWindowInsetsAnimationCallback(null)
            }
        }
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    fun statusBarHeightFallback(context: Context): Int {
        val res = context.resources ?: return 0
        val id = res.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) res.getDimensionPixelSize(id) else 0
    }

    private fun extractTop(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).top
    } else {
        @Suppress("DEPRECATION")
        insets.systemWindowInsetTop
    }

    internal fun combineBottomMask(
        systemBarsMask: Int,
        displayCutoutMask: Int,
        imeMask: Int,
        includeIme: Boolean,
        includeCutout: Boolean,
    ): Int {
        var mask = systemBarsMask
        if (includeCutout) {
            mask = mask or displayCutoutMask
        }
        if (includeIme) {
            mask = mask or imeMask
        }
        return mask
    }

    private fun extractBottom(
        insets: WindowInsets,
        includeIme: Boolean,
        includeCutout: Boolean = true,
    ): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = combineBottomMask(
                systemBarsMask = WindowInsets.Type.systemBars(),
                displayCutoutMask = WindowInsets.Type.displayCutout(),
                imeMask = WindowInsets.Type.ime(),
                includeIme = includeIme,
                includeCutout = includeCutout,
            )
            insets.getInsets(mask).bottom
        } else {
            @Suppress("DEPRECATION")
            val base = if (includeIme) insets.systemWindowInsetBottom else insets.stableInsetBottom
            if (includeCutout) {
                maxOf(base, insets.displayCutout?.safeInsetBottom ?: 0)
            } else {
                base
            }
        }

    private fun extractLeft(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).left
    } else {
        @Suppress("DEPRECATION")
        insets.systemWindowInsetLeft
    }

    private fun extractRight(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).right
    } else {
        @Suppress("DEPRECATION")
        insets.systemWindowInsetRight
    }

    private fun extractEdgeInsets(insets: WindowInsets, context: Context?, includeIme: Boolean): HostEdgeInsets {
        val rawTop = extractTop(insets)
        val fallbackTop = if (context != null) statusBarHeightFallback(context) else 0
        return HostEdgeInsets(
            left = extractLeft(insets),
            top = if (rawTop > 0) rawTop else fallbackTop,
            right = extractRight(insets),
            bottom = extractBottom(insets, includeIme),
        )
    }

    private fun resolveWindowSize(activity: Activity, decor: View?): Pair<Int, Int> {
        val decorW = decor?.width ?: 0
        val decorH = decor?.height ?: 0
        if (decorW > 0 && decorH > 0) return decorW to decorH
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = activity.windowManager?.currentWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val dm = activity.resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }
}
