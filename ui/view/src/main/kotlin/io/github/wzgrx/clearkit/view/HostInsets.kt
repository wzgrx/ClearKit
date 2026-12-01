package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.View
import android.view.WindowInsets

/**
 * 宿主进程系统安全区工具（零 AndroidX 依赖）：
 * Android 11+ 通过 `WindowInsets.Type.systemBars() or ime()` 精确避让状态栏、导航栏与软键盘，
 * 旧系统回退到 `systemWindowInset*`，在窗口尚未完成首轮 Insets 分发时自动用状态栏资源兜底。
 */
object HostInsets {
    fun top(view: View): Int {
        val insets = view.rootWindowInsets
        val fromInsets = if (insets != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).top
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop
            }
        } else {
            0
        }
        return if (fromInsets > 0) fromInsets else statusBarHeightFallback(view.context)
    }

    fun bottom(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetBottom
        }
    }

    fun left(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).left
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetLeft
        }
    }

    fun right(view: View): Int {
        val insets = view.rootWindowInsets ?: return 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).right
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetRight
        }
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    fun statusBarHeightFallback(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}
