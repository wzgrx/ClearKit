package io.github.clearkit.starter.hook.ui

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import io.github.wzgrx.clearkit.view.ClearViewColors
import io.github.wzgrx.clearkit.view.HostThemeMode
import io.github.wzgrx.clearkit.view.HostThemeResolver
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.ViewType

/**
 * 【宿主】进程里自己画的界面的配色（直接委托 ClearKit v2.3 `:clearkit-view` 单源色板，消除手工副本）。
 * 【宿主】的 Context 解析不了模块资源，所有界面均纯代码构造。
 */
class HostTheme private constructor(
    val context: Context,
    val clearColors: ClearViewColors,
) {
    val dark: Boolean = clearColors.dark
    val accent: Int = clearColors.accent
    val onAccent: Int = clearColors.onAccent
    val accentText: Int = clearColors.accentInk
    val accentSoft: Int = clearColors.accentSoft
    val onAccentSoft: Int = clearColors.accentInk
    val ground: Int = clearColors.ground
    val surface: Int = clearColors.surface
    val surfaceMuted: Int = clearColors.muted
    val text: Int = clearColors.text
    val textSecondary: Int = clearColors.textSecondary
    val textDisabled: Int = clearColors.textDisabled
    val divider: Int = clearColors.line
    val handle: Int = clearColors.handle
    val seg: Int = clearColors.seg
    val segOn: Int = clearColors.segOn
    val outline: Int = clearColors.outline
    val chipBorder: Int = clearColors.chipBorder
    val ok: Int = clearColors.ok
    val warn: Int = clearColors.warn
    val inverse: Int = clearColors.inverseSurface
    val onInverse: Int = clearColors.onInverseSurface
    val inverseAccent: Int = clearColors.inverseAccent
    val onInverseAccent: Int = clearColors.onInverseSurface
    val scrim: Int = clearColors.scrim
    val warnSoft: Int = clearColors.warnSoft
    val onWarnSoft: Int = clearColors.onWarnSoft
    val danger: Int = clearColors.danger
    val dangerSoft: Int = clearColors.dangerSoft
    val okSoft: Int = clearColors.okSoft
    val pressed: Int = clearColors.pressed
    val highlight: Int = clearColors.warnSoft

    fun dp(value: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).toInt()
    fun dp(value: Int): Int = dp(value.toFloat())

    val bold: Typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    companion object {
        const val DEFAULT_ACCENT_HEX = "#0B6E69"

        fun of(context: Context, accentHex: String = DEFAULT_ACCENT_HEX, mode: HostThemeMode = HostThemeMode.SYSTEM): HostTheme {
            val colors = HostThemeResolver.resolveColors(
                context = context,
                accentHex = accentHex,
                mode = mode,
                fallback = ViewAccent.Teal,
            )
            return HostTheme(context, colors)
        }
    }
}

/** Text sizes in sp (delegated to ClearKit ViewType). */
object TextSize {
    const val SECTION = ViewType.SECTION
    const val ITEM = ViewType.ITEM_STRONG
    const val BODY = ViewType.BODY
    const val LABEL = ViewType.LABEL
    const val CAPTION = ViewType.CAPTION
}
