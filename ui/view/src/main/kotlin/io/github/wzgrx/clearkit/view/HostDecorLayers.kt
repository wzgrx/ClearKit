package io.github.wzgrx.clearkit.view

import android.view.View
import android.view.ViewGroup

/**
 * 宿主 `DecorView` 子视图层级与 Z-Order 统一契约（v2.5.0）：
 * 明确全套浮层的 elevation 阶梯（胶囊 6dp < 工具盘 7dp < Toast 8dp < 适配顶卡 10dp < 自由浮窗 16dp < 底部抽屉/导航面板 18dp），
 * 并在 `decor.isInLayout` 期间自动延迟 `bringToFront()`，避免触发 `requestLayout() during layout` 告警。
 */
object HostDecorLayers {
    const val ELEVATION_CAPSULE_DP = 6f
    const val ELEVATION_TOOL_PANEL_DP = 7f
    const val ELEVATION_TOAST_DP = 8f
    const val ELEVATION_ADAPT_CARD_DP = 10f
    const val ELEVATION_FLOATING_PANEL_DP = 16f
    const val ELEVATION_SHEET_DP = 18f

    const val TOUCH_LAYER_CAPSULE = 0
    const val TOUCH_LAYER_TOOL_PANEL = 5
    const val TOUCH_LAYER_TOAST = 10
    const val TOUCH_LAYER_ADAPT_CARD = 11

    /**
     * 安全抬升 [view] 至父容器前景：
     * - 确保其 `elevation` 至少达到 [minElevationPx]（若宿主存在更高兄弟视图且 [aboveSiblings] 为真，自动再微抬 1px）；
     * - 当父容器正处于 `isInLayout` 时通过 `post` 延迟 `bringToFront()`，消除布局中重排冲突。
     */
    @JvmOverloads
    fun raise(
        view: View,
        minElevationPx: Float = 0f,
        aboveSiblings: Boolean = false,
    ) {
        val parent = view.parent as? ViewGroup
        var maxSibling: Float? = null
        if (aboveSiblings && parent != null) {
            for (i in 0 until parent.childCount) {
                val child = parent.getChildAt(i)
                if (child !== view) {
                    val siblingZ = child.elevation + child.translationZ
                    if (siblingZ.isFinite()) {
                        maxSibling = maxSibling?.let { maxOf(it, siblingZ) } ?: siblingZ
                    }
                }
            }
        }
        val targetElevation = resolveTargetElevation(
            currentElevation = view.elevation,
            currentTranslationZ = view.translationZ,
            minElevationPx = minElevationPx,
            maxSiblingZ = maxSibling,
        )
        if (view.elevation != targetElevation) {
            view.elevation = targetElevation
        }
        if (parent == null) return
        if (parent.isInLayout) {
            view.post {
                if (view.parent === parent && view.isAttachedToWindow) {
                    view.bringToFront()
                }
            }
        } else {
            view.bringToFront()
        }
    }

    /** 计入目标视图自身 `translationZ` 后反算抬升所需的目标 `elevation`（100% JVM 可单测）。 */
    internal fun resolveTargetElevation(
        currentElevation: Float,
        currentTranslationZ: Float,
        minElevationPx: Float,
        maxSiblingZ: Float?,
    ): Float {
        val safeElevation = if (currentElevation.isFinite()) currentElevation else 0f
        val safeTranslationZ = if (currentTranslationZ.isFinite()) currentTranslationZ else 0f
        val safeMin = if (minElevationPx.isFinite()) minElevationPx.coerceAtLeast(0f) else 0f
        var requiredZ = maxOf(safeElevation + safeTranslationZ, safeMin)
        if (maxSiblingZ != null && maxSiblingZ.isFinite() && maxSiblingZ >= requiredZ) {
            requiredZ = maxSiblingZ + 1f
        }
        return maxOf(safeElevation, safeMin, requiredZ - safeTranslationZ)
    }
}
