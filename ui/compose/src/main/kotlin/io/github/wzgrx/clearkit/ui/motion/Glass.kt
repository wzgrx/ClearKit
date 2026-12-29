package io.github.wzgrx.clearkit.ui.motion

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.view.WindowManager
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangularShape
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.LocalClearColors
import io.github.wzgrx.clearkit.ui.theme.LocalClearReduceMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.function.Consumer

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

/** 由 `ClearTheme` 在主题根节点统一监听并共享的实时液态玻璃可用态（`null` 表示脱离 `ClearTheme` 独立调用）。 */
internal val LocalGlassAvailable = staticCompositionLocalOf<Boolean?> { null }

object Glass {
    /** 设备支不支持取背景做模糊（Android 12+）。 */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
}

private fun readSystemPowerSave(context: Context): Boolean = try {
    context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
} catch (_: Exception) {
    false
}

private fun readCrossWindowBlurEnabled(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        try {
            context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled ?: true
        } catch (_: Exception) {
            true
        }
    } else {
        false
    }

/**
 * 在单一作用域（默认 `ClearTheme` 根部）统一监听系统省电模式与窗口跨窗模糊状态：
 * - 使用 `applicationContext` 注册广播接收器，避免持有 Activity 引用；
 * - 切回前台时经 `LifecycleResumeEffect` 同步最新状态，释放时清空回调引用。
 */
@Composable
internal fun observeGlassAvailable(
    glass: Boolean,
    lowPower: Boolean,
): Boolean {
    val baseAllowed = Glass.supported && glass && !lowPower
    if (!baseAllowed) return false
    val hostContext = LocalContext.current
    val appContext = hostContext.applicationContext ?: hostContext
    var powerSave by remember(appContext) { mutableStateOf(readSystemPowerSave(appContext)) }
    var crossWindowBlur by remember(hostContext) { mutableStateOf(readCrossWindowBlurEnabled(hostContext)) }

    LifecycleResumeEffect(appContext, hostContext) {
        powerSave = readSystemPowerSave(appContext)
        crossWindowBlur = readCrossWindowBlurEnabled(hostContext)
        onPauseOrDispose { }
    }

    DisposableEffect(appContext) {
        var onUpdate: ((Boolean) -> Unit)? = { powerSave = it }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                onUpdate?.invoke(readSystemPowerSave(appContext))
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        val registered = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @SuppressLint("UnspecifiedRegisterReceiverFlag")
                @Suppress("DEPRECATION")
                appContext.registerReceiver(receiver, filter)
            }
            true
        } catch (_: Exception) {
            false
        }
        onDispose {
            onUpdate = null
            if (registered) {
                try {
                    appContext.unregisterReceiver(receiver)
                } catch (_: Exception) {
                    // 忽略重复或已失效接收器解绑异常
                }
            }
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        DisposableEffect(hostContext) {
            var onBlurUpdate: ((Boolean) -> Unit)? = { crossWindowBlur = it }
            val wm = try {
                hostContext.getSystemService(WindowManager::class.java)
            } catch (_: Exception) {
                null
            }
            val listener = Consumer<Boolean> { enabled -> onBlurUpdate?.invoke(enabled) }
            val registered = if (wm != null) {
                try {
                    wm.addCrossWindowBlurEnabledListener(hostContext.mainExecutor, listener)
                    true
                } catch (_: Exception) {
                    false
                }
            } else {
                false
            }
            onDispose {
                onBlurUpdate = null
                if (registered && wm != null) {
                    try {
                        wm.removeCrossWindowBlurEnabledListener(listener)
                    } catch (_: Exception) {
                        // 忽略清理异常
                    }
                }
            }
        }
    }
    return !powerSave && crossWindowBlur
}

/**
 * 动态感知当前窗口与设备是否可安全启用实时液态玻璃（v2.5.0 / v2.10.0 共享观测）：
 * 综合检查 API 31+ 硬件支持、主题 [Clear.glass]、低功耗 [LocalClearLowPower]、系统省电模式
 * 与 `WindowManager.isCrossWindowBlurEnabled`。在 `ClearTheme` 内直接复用根部共享状态，零重复系统监听注册。
 */
@Composable
fun rememberGlassAvailable(): Boolean {
    val baseAllowed = Glass.supported && Clear.glass && !LocalClearLowPower.current
    if (!baseAllowed) return false
    val shared = LocalGlassAvailable.current
    if (shared != null) return shared
    return observeGlassAvailable(glass = Clear.glass, lowPower = LocalClearLowPower.current)
}

/**
 * 给这块区域加玻璃底。[shape] 要用 kyant 的圆角形状（`Capsule()`、`RoundedRectangle(16.dp)`），
 * 折射按它的圆角计算。[enabled] 为 false、低功耗模式、主题关了玻璃或没有背景来源时用玻璃色加细边。
 * 可选 [interactiveScale] 支持按压/拖拽时的轻微液态形变，在绘制阶段读取零重组；
 * 可选 [surfaceAlpha] 精确控制单层玻璃薄纱不透明度（避免在外部再叠第二层不透明底色闷死折射）。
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
    surfaceAlpha: Float? = null,
): Modifier {
    val colors = Clear.colors
    val backdrop = LocalGlassBackdrop.current
    val glassAvailable = rememberGlassAvailable()
    val scaled = if (interactiveScale != null && !Clear.reduceMotion) {
        this.graphicsLayer {
            val s = interactiveScale().coerceIn(0.92f, 1.08f)
            scaleX = s
            scaleY = s
        }
    } else {
        this
    }
    if (!enabled || !glassAvailable || backdrop == null) {
        val fallbackBg = if (surfaceAlpha != null && !colors.isDark) colors.glass.copy(alpha = 0.94f) else colors.glass
        return scaled.background(fallbackBg, shape).border(0.5.dp, colors.glassLine, shape)
    }
    // 单层薄纱不透明度收口：默认深色 0.62f / 浅色 0.86f，底栏等需透光折射处可通过 surfaceAlpha 单层精确调校
    val resolvedAlpha = surfaceAlpha?.coerceIn(0f, 1f) ?: if (colors.isDark) 0.62f else 0.86f
    val tint = if (colors.isDark) colors.surface.copy(alpha = resolvedAlpha) else colors.glass.copy(alpha = resolvedAlpha)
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
 * 顶部页头随滚动渐进呈现的轻质磨砂与底部分割线（参考 HyperOS / iOS 顶栏，v2.5.0 迁至 `Modifier.Node`）：
 * 列表在顶部时完全融入页面底色；滚出后由节点内部 `Animatable` 在绘制阶段平滑浮出表面薄纱与细边，零组合开销、零重组。
 */
fun Modifier.headerGlass(scrolled: Boolean): Modifier = this then HeaderGlassElement(scrolled)

private data class HeaderGlassElement(
    val scrolled: Boolean,
) : ModifierNodeElement<HeaderGlassNode>() {
    override fun create(): HeaderGlassNode = HeaderGlassNode(scrolled)

    override fun update(node: HeaderGlassNode) {
        node.updateScrolled(scrolled)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "headerGlass"
        properties["scrolled"] = scrolled
    }
}

private class HeaderGlassNode(
    private var scrolled: Boolean,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val progress = Animatable(if (scrolled) 1f else 0f)
    private var animJob: Job? = null

    override fun onAttach() {
        val target = if (scrolled) 1f else 0f
        if (progress.value != target) {
            animJob?.cancel()
            animJob = coroutineScope.launch { progress.snapTo(target) }
        }
    }

    fun updateScrolled(next: Boolean) {
        if (next == scrolled) return
        scrolled = next
        if (!isAttached) return
        val target = if (next) 1f else 0f
        val reduce = currentValueOf(LocalClearReduceMotion)
        val lowPower = currentValueOf(LocalClearLowPower)
        animJob?.cancel()
        animJob = coroutineScope.launch {
            if (reduce || lowPower) {
                progress.snapTo(target)
            } else {
                progress.animateTo(target, tween(durationMillis = ClearMotion.HEADER))
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val c = currentValueOf(LocalClearColors)
        val lowPower = currentValueOf(LocalClearLowPower)
        val p = progress.value
        drawRect(c.ground)
        if (p > 0.005f) {
            if (!lowPower) {
                val veil = if (c.isDark) c.surface.copy(alpha = 0.72f * p) else c.surface.copy(alpha = 0.65f * p)
                drawRect(veil)
            }
            val stroke = 0.5.dp.toPx()
            drawLine(
                color = c.line.copy(alpha = p),
                start = Offset(0f, size.height - stroke / 2f),
                end = Offset(size.width, size.height - stroke / 2f),
                strokeWidth = stroke,
            )
        }
        drawContent()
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
