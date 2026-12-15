package io.github.wzgrx.clearkit.catalog.perf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import java.util.concurrent.atomic.AtomicInteger

/**
 * CK28-14 受控 Compose 重组与布局测量计数探针：
 * 仅在独立的重组审计轮次启用，绝不与正式 FrameMetrics 采样混跑，避免探针自身污染帧耗时数据。
 */
internal class RecompositionCounter {
    val recompositions = AtomicInteger(0)
    val measures = AtomicInteger(0)

    fun reset() {
        recompositions.set(0)
        measures.set(0)
    }
}

@Composable
internal fun CountRecompositions(counter: RecompositionCounter) {
    SideEffect {
        counter.recompositions.incrementAndGet()
    }
}

internal fun Modifier.countMeasures(counter: RecompositionCounter): Modifier = this.layout { measurable, constraints ->
    counter.measures.incrementAndGet()
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        placeable.placeRelative(0, 0)
    }
}
