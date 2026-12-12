package io.github.wzgrx.clearkit.ui.motion

import android.annotation.SuppressLint
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangularShape
import io.github.wzgrx.clearkit.ui.theme.Clear

/**
 * 液态玻璃材质（浮在内容上的底栏、提示条用，规范 v1 “动效 · 底栏”）：
 * - Android 13+：取下面内容的图像，提高饱和度、模糊，再在边缘做透镜折射，加一圈高光和柔和阴影；
 * - Android 12：只模糊，不折射；
 * - 更早的系统、低功耗/降级模式、或用户关了玻璃效果：半透明的玻璃色加细边，不取下面的内容（没有额外开销）。
 *
 * 下面的内容由 [LocalGlassBackdrop] 提供（外壳在页面容器上 `layerBackdrop`），没有时也按不透明处理。
 */
val LocalGlassBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** 低功耗 / 低端机降级开关：为 true 时自动关闭实时玻璃取景与微折射，仅保留半透明质感与细边。 */
val LocalClearLowPower = staticCompositionLocalOf { false }

object Glass {
    /** 设备支不支持取背景做模糊（Android 12+）。 */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
}

/**
 * 给这块区域加玻璃底。[shape] 要用 kyant 的圆角形状（`Capsule()`、`RoundedRectangle(16.dp)`），
 * 折射按它的圆角计算。[enabled] 为 false、低功耗模式、主题关了玻璃或没有背景来源时用玻璃色加细边。
 * 可选 [interactiveScale] 支持按压/拖拽时的轻微液态形变，在绘制阶段读取零重组。
 */
@SuppressLint("ComposableModifierFactory")
@Composable
fun Modifier.liquidGlass(
    shape: RoundedRectangularShape,
    enabled: Boolean = true,
    blur: Dp = 10.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 28.dp,
    interactiveScale: (() -> Float)? = null,
): Modifier {
    val colors = Clear.colors
    val backdrop = LocalGlassBackdrop.current
    val lowPower = LocalClearLowPower.current
    val scaled = if (interactiveScale != null && !Clear.reduceMotion) {
        this.graphicsLayer {
            val s = interactiveScale().coerceIn(0.92f, 1.08f)
            scaleX = s
            scaleY = s
        }
    } else {
        this
    }
    if (!enabled || lowPower || !Clear.glass || backdrop == null || !Glass.supported) {
        return scaled.background(colors.glass, shape).border(0.5.dp, colors.glassLine, shape)
    }
    // 浅色模式提高暖白薄纱不透明度（0.86f），避免后方高饱和红绿按钮透出形成脏色污渍；深色保持 0.62f 稳重通透
    val tint = if (colors.isDark) colors.surface.copy(alpha = 0.62f) else colors.glass.copy(alpha = 0.86f)
    return scaled.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blur.toPx())
            lens(refractionHeight.toPx(), refractionAmount.toPx())
        },
        highlight = { Highlight.Default },
        shadow = { Shadow.Default },
        onDrawSurface = { drawRect(tint) },
    )
}

/**
 * 顶部页头随滚动渐进呈现的轻质磨砂与底部分割线（参考 HyperOS / iOS 顶栏）：
 * 列表在顶部时完全融入页面底色；滚出后在绘制阶段平滑浮出表面薄纱与细边，零额外重组。
 */
@SuppressLint("ComposableModifierFactory")
@Composable
fun Modifier.headerGlass(scrolled: Boolean): Modifier {
    val c = Clear.colors
    val reduce = Clear.reduceMotion
    val lowPower = LocalClearLowPower.current
    val progress by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduce || lowPower) 0 else ClearMotion.HEADER),
        label = "headerGlassProgress",
    )
    return this.drawBehind {
        drawRect(c.ground)
        if (progress > 0.005f) {
            if (!lowPower) {
                val veil = if (c.isDark) c.surface.copy(alpha = 0.72f * progress) else c.surface.copy(alpha = 0.65f * progress)
                drawRect(veil)
            }
            val stroke = 0.5.dp.toPx()
            drawLine(
                color = c.line.copy(alpha = progress),
                start = Offset(0f, size.height - stroke / 2f),
                end = Offset(size.width, size.height - stroke / 2f),
                strokeWidth = stroke,
            )
        }
    }
}

/** 规范 v1 的几条弹簧。 */
object ClearSprings {
    /** 页面切换：stiffness 500、阻尼 0.85。 */
    val page = spring<Float>(dampingRatio = 0.85f, stiffness = 500f)
    /** 底栏选中项的“水滴”。 */
    val pill = spring<Float>(dampingRatio = 0.7f, stiffness = 520f)
    /** 弹层推上来。 */
    val sheet = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
}
