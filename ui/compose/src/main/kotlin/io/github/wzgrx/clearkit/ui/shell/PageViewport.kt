package io.github.wzgrx.clearkit.ui.shell

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView

/**
 * 窗口四角实际物理圆角半径快照（像素，v2.8.0，CK28-10）：
 * 同时读取四角并结合窗口接触屏幕边缘状态计算有效转场圆角，适配分屏、横屏与折叠屏内外屏切换。
 */
@Immutable
internal data class PageScreenCorners(
    val topLeft: Float = 0f,
    val topRight: Float = 0f,
    val bottomLeft: Float = 0f,
    val bottomRight: Float = 0f,
) {
    /** 根据窗口是否接触对应屏幕边界解析有效转场裁剪半径（非接触边自动归零，防分屏内侧误裁圆角）。 */
    fun effectiveRadius(
        touchesTop: Boolean = true,
        touchesBottom: Boolean = true,
        touchesLeft: Boolean = true,
        touchesRight: Boolean = true,
    ): Float {
        val tl = if (touchesTop && touchesLeft) safeRadius(topLeft) else 0f
        val tr = if (touchesTop && touchesRight) safeRadius(topRight) else 0f
        val bl = if (touchesBottom && touchesLeft) safeRadius(bottomLeft) else 0f
        val br = if (touchesBottom && touchesRight) safeRadius(bottomRight) else 0f
        val candidates = floatArrayOf(tl, tr, bl, br)
        var maxR = 0f
        for (r in candidates) {
            if (r > maxR) maxR = r
        }
        return maxR
    }

    companion object {
        private fun safeRadius(r: Float): Float = if (r.isFinite() && r > 0f) r else 0f

        fun readFromView(view: View): PageScreenCorners {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return PageScreenCorners()
            val insets = view.rootWindowInsets ?: return PageScreenCorners()
            return PageScreenCorners(
                topLeft = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f,
                topRight = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius?.toFloat() ?: 0f,
                bottomLeft = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat() ?: 0f,
                bottomRight = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat() ?: 0f,
            )
        }

        /** 解析当前视图在屏幕中是否贴边，并计算有效屏幕圆角。 */
        fun resolveEffectiveFromView(view: View): Float {
            val corners = readFromView(view)
            val dm = view.resources?.displayMetrics
            if (dm == null || dm.widthPixels <= 0 || dm.heightPixels <= 0 || view.width <= 0 || view.height <= 0) {
                return corners.effectiveRadius()
            }
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val tolerancePx = 8
            val touchesLeft = loc[0] <= tolerancePx
            val touchesTop = loc[1] <= tolerancePx
            val touchesRight = (loc[0] + view.width) >= (dm.widthPixels - tolerancePx)
            val touchesBottom = (loc[1] + view.height) >= (dm.heightPixels - tolerancePx)
            return corners.effectiveRadius(
                touchesTop = touchesTop,
                touchesBottom = touchesBottom,
                touchesLeft = touchesLeft,
                touchesRight = touchesRight,
            )
        }
    }
}

/**
 * 动态读取屏幕有效圆角半径（像素，v2.8.0，CK28-10）：
 * 监听器严格绑定 [view] 身份而非易变的 `safeDrawing` Insets 数值，
 * IME 连续弹收或窗口尺寸高频变化期间保持单监听器零重建、不覆写 Compose 内置 Insets 监听。
 */
@Composable
internal fun rememberScreenCorner(): Float {
    val view = LocalView.current
    var corner by remember(view) { mutableFloatStateOf(PageScreenCorners.resolveEffectiveFromView(view)) }

    DisposableEffect(view) {
        fun sync() {
            val updated = PageScreenCorners.resolveEffectiveFromView(view)
            if (updated != corner) {
                corner = updated
            }
        }
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sync() }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = sync()
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        view.addOnLayoutChangeListener(layoutListener)
        view.addOnAttachStateChangeListener(attachListener)
        sync()
        onDispose {
            view.removeOnLayoutChangeListener(layoutListener)
            view.removeOnAttachStateChangeListener(attachListener)
        }
    }
    return corner
}
