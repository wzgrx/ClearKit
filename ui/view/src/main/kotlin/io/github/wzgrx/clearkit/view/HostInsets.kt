package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation

/**
 * 宿主进程系统安全区工具（零 AndroidX 依赖）：
 * - Android 11+ 通过 `WindowInsets.Type.systemBars() or displayCutout() or ime()` 精确避让状态栏、挖孔、导航栏与软键盘；
 * - 旧系统回退到 `systemWindowInset*` / `stableInsetBottom` 与可见视口兜底，防 HyperOS / ColorOS 半高异常；
 * - 提供纯平台 [observeInsets] / [installDynamicBottomPadding] / [installSafeTopPadding]，安全绑定在自有浮层 View 上不覆盖宿主监听。
 */
object HostInsets {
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
        return extractBottom(insets, includeIme = true)
    }

    /** 仅系统导航栏底部安全区（不含软键盘高度）。 */
    fun navBarBottom(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return extractBottom(insets, includeIme = false)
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
        val base = if (insets != null) {
            extractEdgeInsets(insets, view.context, includeIme)
        } else {
            HostEdgeInsets(top = statusBarHeightFallback(view.context))
        }
        if (includeIme && Build.VERSION.SDK_INT < Build.VERSION_CODES.R && view.height > 0) {
            val visibleFrame = Rect()
            view.getWindowVisibleDisplayFrame(visibleFrame)
            val gap = (view.height - visibleFrame.bottom).coerceAtLeast(0)
            if (visibleFrame.bottom > view.height / 3 && visibleFrame.bottom <= view.height && gap < (view.height * 2) / 3) {
                return base.copy(bottom = maxOf(base.bottom, gap))
            }
        }
        return base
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
     * 在自有 View 上监听系统安全区与软键盘变化，返回解绑回调。
     * 注意：仅绑定到我们自己的浮层 View，切勿直接绑定到宿主 `decorView` 以免覆盖宿主监听。
     */
    fun observeInsets(
        view: View,
        includeIme: Boolean = true,
        onChange: (HostEdgeInsets) -> Unit,
    ): () -> Unit {
        var lastApplied: HostEdgeInsets? = null
        fun dispatch(next: HostEdgeInsets) {
            if (next != lastApplied) {
                lastApplied = next
                onChange(next)
            }
        }

        val listener = View.OnApplyWindowInsetsListener { v, insets ->
            dispatch(extractEdgeInsets(insets, v.context, includeIme))
            insets
        }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.requestApplyInsets()
            }

            override fun onViewDetachedFromWindow(v: View) {}
        }

        view.setOnApplyWindowInsetsListener(listener)
        view.addOnAttachStateChangeListener(attachListener)
        dispatch(edgeInsets(view, includeIme))
        if (view.isAttachedToWindow) {
            view.requestApplyInsets()
        }

        return {
            view.setOnApplyWindowInsetsListener(null)
            view.removeOnAttachStateChangeListener(attachListener)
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
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }

    private fun extractTop(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).top
    } else {
        @Suppress("DEPRECATION")
        insets.systemWindowInsetTop
    }

    private fun extractBottom(insets: WindowInsets, includeIme: Boolean): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = if (includeIme) {
                WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
            } else {
                WindowInsets.Type.systemBars()
            }
            insets.getInsets(mask).bottom
        } else {
            @Suppress("DEPRECATION")
            if (includeIme) insets.systemWindowInsetBottom else insets.stableInsetBottom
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

    private fun extractEdgeInsets(insets: WindowInsets, context: Context, includeIme: Boolean): HostEdgeInsets {
        val rawTop = extractTop(insets)
        return HostEdgeInsets(
            left = extractLeft(insets),
            top = if (rawTop > 0) rawTop else statusBarHeightFallback(context),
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
