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
 * 【宿主】进程内纯 View 界面的主题入口：
 * 直接委托 ClearKit `:clearkit-view` 的 [HostThemeResolver.resolveColors]，
 * 保留 [DEFAULT_ACCENT_HEX] 作为 `tools/new_module.py --accent` 模板替换注入点。
 */
class HostTheme private constructor(
    val context: Context,
    val clearColors: ClearViewColors,
) {
    val dark: Boolean get() = clearColors.dark
    val accent: Int get() = clearColors.accent
    val onAccent: Int get() = clearColors.onAccent
    val accentText: Int get() = clearColors.accentInk
    val accentSoft: Int get() = clearColors.accentSoft
    val ground: Int get() = clearColors.ground
    val surface: Int get() = clearColors.surface
    val text: Int get() = clearColors.text
    val textSecondary: Int get() = clearColors.textSecondary
    val divider: Int get() = clearColors.line
    val ok: Int get() = clearColors.ok
    val warn: Int get() = clearColors.warn
    val danger: Int get() = clearColors.danger

    fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).toInt()

    fun dp(value: Int): Int = dp(value.toFloat())

    val bold: Typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

    companion object {
        const val DEFAULT_ACCENT_HEX = "#0B6E69"

        fun colors(
            context: Context,
            accentHex: String = DEFAULT_ACCENT_HEX,
            mode: HostThemeMode = HostThemeMode.SYSTEM,
        ): ClearViewColors = HostThemeResolver.resolveColors(
            context = context,
            accentHex = accentHex,
            mode = mode,
            fallback = ViewAccent.Teal,
        )

        fun of(
            context: Context,
            accentHex: String = DEFAULT_ACCENT_HEX,
            mode: HostThemeMode = HostThemeMode.SYSTEM,
        ): HostTheme = HostTheme(context, colors(context, accentHex, mode))
    }
}

/** 宿主端字号常量别名（委托 ClearKit [ViewType]）。 */
object TextSize {
    const val SECTION = ViewType.SECTION
    const val ITEM = ViewType.ITEM_STRONG
    const val BODY = ViewType.BODY
    const val LABEL = ViewType.LABEL
    const val CAPTION = ViewType.CAPTION
}
