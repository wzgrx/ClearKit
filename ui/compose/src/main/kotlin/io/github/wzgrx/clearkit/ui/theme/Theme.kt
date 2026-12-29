package io.github.wzgrx.clearkit.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.wzgrx.clearkit.ui.motion.ClearHapticPerformer
import io.github.wzgrx.clearkit.ui.motion.ClearMotionScheme
import io.github.wzgrx.clearkit.ui.motion.LocalClearHaptics
import io.github.wzgrx.clearkit.ui.motion.LocalClearHapticsEnabled
import io.github.wzgrx.clearkit.ui.motion.LocalClearLowPower
import io.github.wzgrx.clearkit.ui.motion.LocalClearMotion
import io.github.wzgrx.clearkit.ui.motion.LocalGlassAvailable
import io.github.wzgrx.clearkit.ui.motion.PressIndication
import io.github.wzgrx.clearkit.ui.motion.RubberBandOverscrollFactory
import io.github.wzgrx.clearkit.ui.motion.StaticPressIndication
import io.github.wzgrx.clearkit.ui.motion.observeGlassAvailable
import io.github.wzgrx.clearkit.ui.motion.rememberClearHaptics

private val DefaultClearType = ClearType()
private val ReduceMotionProviders = arrayOf(
    LocalIndication provides StaticPressIndication,
    LocalOverscrollFactory provides null,
)
private val DefaultMotionProviders = arrayOf(
    LocalIndication provides PressIndication,
    LocalOverscrollFactory provides RubberBandOverscrollFactory,
)

val LocalClearColors = staticCompositionLocalOf { clearColors(ClearAccent.Teal, dark = false) }
val LocalClearType = staticCompositionLocalOf { DefaultClearType }
/** 高密度（默认）：行 52 点高、说明两行；“宽松”时 60 点高、说明全显示。 */
val LocalClearCompact = staticCompositionLocalOf { true }
/** 减少动效：页面切换不做动画、没有回弹和按压缩放。 */
val LocalClearReduceMotion = staticCompositionLocalOf { false }
/** 底栏、浮层用不用液态玻璃（关了用不透明的面板色）。 */
val LocalClearGlass = staticCompositionLocalOf { true }
/** 界面文字的转换（例如简体 / 繁体转换）；组件里的文字都经过它。 */
val LocalTextTransform = staticCompositionLocalOf<(String) -> String> { { it } }

/** 组件里取主题：`Clear.colors.accent`、`Clear.type.item`、`Clear.shapes.card`、`Clear.haptics`。 */
object Clear {
    val colors: ClearColors @Composable get() = LocalClearColors.current
    val type: ClearType @Composable get() = LocalClearType.current
    val shapes: ClearShapeTokens @Composable get() = LocalClearShapes.current
    val compact: Boolean @Composable get() = LocalClearCompact.current
    val reduceMotion: Boolean @Composable get() = LocalClearReduceMotion.current
    val glass: Boolean @Composable get() = LocalClearGlass.current
    val lowPower: Boolean @Composable get() = LocalClearLowPower.current
    val haptics: ClearHapticPerformer @Composable get() = LocalClearHaptics.current
    val motion: ClearMotionScheme @Composable get() = LocalClearMotion.current
}

/**
 * 家族统一的主题：颜色、字号、G² 连续曲率圆角、触觉反馈、密度、动效偏好，再把 Material 3 的配色映射过去（对话框、输入框不出现 M3 默认的淡紫）。
 * 按压反馈换成轻微缩小 + 弹回，列表到头是橡皮筋回弹（[reduceMotion] 时都不用）。
 */
@Composable
fun ClearTheme(
    colors: ClearColors,
    compact: Boolean = true,
    reduceMotion: Boolean = false,
    glass: Boolean = true,
    textTransform: (String) -> String = { it },
    haptics: Boolean = true,
    shapes: ClearShapeTokens = ClearShapes,
    lowPower: Boolean = false,
    type: ClearType = DefaultClearType,
    motion: ClearMotionScheme = ClearMotionScheme.Standard,
    content: @Composable () -> Unit,
) {
    val motionProviders = if (reduceMotion) ReduceMotionProviders else DefaultMotionProviders
    val hapticPerformer = rememberClearHaptics(enabled = haptics && !reduceMotion)
    val glassAvailable = observeGlassAvailable(glass = glass, lowPower = lowPower)
    val scheme = remember(colors) { materialScheme(colors) }
    CompositionLocalProvider(
        LocalClearColors provides colors,
        LocalClearType provides type,
        LocalClearShapes provides shapes,
        LocalClearCompact provides compact,
        LocalClearReduceMotion provides reduceMotion,
        LocalClearGlass provides glass,
        LocalClearLowPower provides lowPower,
        LocalGlassAvailable provides glassAvailable,
        LocalClearHapticsEnabled provides haptics,
        LocalClearHaptics provides hapticPerformer,
        LocalClearMotion provides motion,
        LocalTextTransform provides textTransform,
    ) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(*motionProviders, content = content)
        }
    }
}

/** Material 3 的完整配色按规范映射。 */
fun materialScheme(c: ClearColors) = if (c.isDark) {
    darkColorScheme(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.accentInk,
        secondary = c.accent, onSecondary = c.onAccent, secondaryContainer = c.accentSoft, onSecondaryContainer = c.accentInk,
        tertiary = c.accent, onTertiary = c.onAccent,
        background = c.ground, onBackground = c.text, surface = c.surface, onSurface = c.text,
        surfaceVariant = c.muted, onSurfaceVariant = c.textSecondary, surfaceTint = c.surface,
        outline = c.outline, outlineVariant = c.line,
        error = c.danger, onError = c.onDanger, errorContainer = c.dangerSoft, onErrorContainer = c.onDangerSoft,
        surfaceContainerLowest = c.ground, surfaceContainerLow = c.recessed, surfaceContainer = c.surface,
        surfaceContainerHigh = c.surfaceElevated, surfaceContainerHighest = c.muted,
    )
} else {
    lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.accentInk,
        secondary = c.accent, onSecondary = c.onAccent, secondaryContainer = c.accentSoft, onSecondaryContainer = c.accentInk,
        tertiary = c.accent, onTertiary = c.onAccent,
        background = c.ground, onBackground = c.text, surface = c.surface, onSurface = c.text,
        surfaceVariant = c.muted, onSurfaceVariant = c.textSecondary, surfaceTint = c.surface,
        outline = c.outline, outlineVariant = c.line,
        error = c.danger, onError = c.onDanger, errorContainer = c.dangerSoft, onErrorContainer = c.onDangerSoft,
        surfaceContainerLowest = c.ground, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.recessed, surfaceContainerHighest = c.muted,
    )
}
