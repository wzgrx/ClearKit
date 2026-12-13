package io.github.wzgrx.clearkit.ui.motion

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo

/**
 * 双指缩放与放大后拖拽策略（纯逻辑，可 JVM 单测）：
 * 仅在双指以上或画面已放大时接管手势；未放大时的单指左右滑动透传给外层 `HorizontalPager` 翻页，避免冲突。
 */
object ZoomPolicy {
    fun handles(fingers: Int, zoomed: Boolean): Boolean = fingers >= 2 || (zoomed && fingers >= 1)
}

/**
 * 与 `HorizontalPager` 和谐共存的双指缩放手势修饰器（v2.5.0）：
 * - 未放大时单指滑动不消费事件，外层翻页流畅无阻；
 * - 双指捏合或已放大状态下平滑回调 [onTransform] 并消费指针变化；
 * - 基于 `Modifier.Node` 热更新回调引用，重组不中断在途手势也不读到陈旧闭包。
 */
fun Modifier.pinchZoom(
    zoomed: () -> Boolean,
    onTransform: (pan: Offset, zoom: Float) -> Unit,
): Modifier = this then PinchZoomElement(zoomed, onTransform)

private class PinchZoomElement(
    private val zoomed: () -> Boolean,
    private val onTransform: (pan: Offset, zoom: Float) -> Unit,
) : ModifierNodeElement<PinchZoomNode>() {
    override fun create(): PinchZoomNode = PinchZoomNode(zoomed, onTransform)

    override fun update(node: PinchZoomNode) {
        node.zoomed = zoomed
        node.onTransform = onTransform
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pinchZoom"
    }

    override fun equals(other: Any?): Boolean =
        other is PinchZoomElement &&
            zoomed === other.zoomed &&
            onTransform === other.onTransform

    override fun hashCode(): Int =
        31 * System.identityHashCode(zoomed) + System.identityHashCode(onTransform)
}

private class PinchZoomNode(
    var zoomed: () -> Boolean,
    var onTransform: (pan: Offset, zoom: Float) -> Unit,
) : DelegatingNode() {
    init {
        delegate(
            SuspendingPointerInputModifierNode {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        if (event.changes.any { it.isConsumed }) continue
                        val fingers = event.changes.count { it.pressed }
                        if (!ZoomPolicy.handles(fingers, zoomed())) continue
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (zoom != 1f || pan != Offset.Zero) {
                            onTransform(pan, zoom)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                }
            },
        )
    }
}
