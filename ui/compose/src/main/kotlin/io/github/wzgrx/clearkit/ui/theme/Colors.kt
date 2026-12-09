package io.github.wzgrx.clearkit.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 一套界面颜色（规范 v1 “颜色”）：中性色两个模块共用，只有强调色一组按模块换（[ClearAccent]）。
 * 字段名沿用哔哩净界 5.0 起的叫法，模块里的旧代码不用改名。
 */
@Immutable
data class ClearColors(
    /** 主按钮、开关、选中。 */
    val accent: Color,
    val onAccent: Color,
    /** 浅强调底：选中卡片、标签、底栏选中项。 */
    val accentSoft: Color,
    /** 浅底上的强调字（比 [accent] 深一点，保证对比度）。 */
    val accentInk: Color,
    /** 页面底。 */
    val ground: Color,
    /** 卡片。 */
    val surface: Color,
    /** 输入框、图标底、分段控件的槽。 */
    val muted: Color,
    val text: Color,
    /** 说明。 */
    val textSecondary: Color,
    /** 时间、路径这类最弱的字。 */
    val textTertiary: Color,
    /** 不能点的字。 */
    val textDisabled: Color,
    /** 分隔线。 */
    val line: Color,
    val ok: Color,
    val okSoft: Color,
    val warn: Color,
    val danger: Color,
    /** 分段控件的槽。 */
    val seg: Color,
    /** 分段控件选中的那一段。 */
    val segOn: Color,
    /** 关着的开关、单选圈的描边（非文字对比 ≥ 3:1）。 */
    val outline: Color,
    /** 关着的开关轨道。 */
    val switchOff: Color,
    /** 未选 chip 的描边。 */
    val chipBorder: Color,
    /** “重开生效”这类提醒的底色和文字。 */
    val warnSoft: Color,
    val onWarnSoft: Color,
    val dangerSoft: Color,
    val onDangerSoft: Color,
    /** 首页状态卡。 */
    val hero: Color,
    val onHero: Color,
    val onHeroSecondary: Color,
    /** 玻璃底栏、浮层：取不到下面的画面时的底色和描边。 */
    val glass: Color,
    val glassLine: Color,
    /** 弹层后面的遮罩。 */
    val scrim: Color,
    val isDark: Boolean,
)

/** 一组强调色：浅色、深色各一份。 */
@Immutable
data class ClearAccent(val light: AccentSet, val dark: AccentSet) {
    @Immutable
    data class AccentSet(
        val accent: Color,
        val onAccent: Color,
        val accentSoft: Color,
        val accentInk: Color,
        val hero: Color,
        val onHero: Color,
        val onHeroSecondary: Color,
    )

    companion object {
        /** 哔哩净界：青绿。 */
        val Teal = ClearAccent(
            AccentSet(Color(0xFF0B6E69), Color.White, Color(0xFFDCF1EE), Color(0xFF08524E), Color(0xFF0B6E69), Color.White, Color(0xFFCDEDE9)),
            AccentSet(Color(0xFF4FD1C5), Color(0xFF00302C), Color(0xFF1C3B39), Color(0xFF7FE3DA), Color(0xFF123734), Color(0xFFE9F4F2), Color(0xFFA9CCC7)),
        )

        /** 红薯净界：玫红。 */
        val Rose = ClearAccent(
            AccentSet(Color(0xFFD6336C), Color.White, Color(0xFFFDECF2), Color(0xFFB8245A), Color(0xFFD6336C), Color.White, Color(0xFFFFDCE7)),
            AccentSet(Color(0xFFFF6F98), Color(0xFF3A0A1C), Color(0xFF3A1E2A), Color(0xFFFF8DAE), Color(0xFF45192A), Color(0xFFFFF0F4), Color(0xFFE9B3C5)),
        )

        /** 万象净界：暖铜橙。 */
        val Copper = from(Color(0xFFA95728))

        /** 用户自选的强调色：浅色直接用，深色调亮；浅底、深字、状态卡都由它和底色混出来，并自动确保文字对比度 ≥ 4.5:1（WCAG AA）。 */
        fun from(seed: Color): ClearAccent {
            val opaque = seed.copy(alpha = 1f)
            val lightSurface = Color.White
            val darkSurface = Color(0xFF18191B)
            val darkGround = Color(0xFF0E0F10)
            val lightOn = bestOnColor(opaque)
            val lightInk = ensureContrast(mix(opaque, Color.Black, 0.25f), lightSurface, target = Color(0xFF111317))
            val light = AccentSet(
                accent = opaque, onAccent = lightOn,
                accentSoft = mix(Color.White, opaque, 0.12f), accentInk = lightInk,
                hero = opaque, onHero = lightOn, onHeroSecondary = lightOn.copy(alpha = 0.84f),
            )
            val darkAccent = mix(opaque, Color.White, 0.45f)
            val darkOn = bestOnColor(darkAccent)
            val darkInk = ensureContrast(mix(darkAccent, Color.White, 0.30f), darkSurface, target = Color.White)
            val dark = AccentSet(
                accent = darkAccent, onAccent = darkOn,
                accentSoft = mix(darkGround, opaque, 0.24f), accentInk = darkInk,
                hero = mix(darkGround, opaque, 0.35f), onHero = Color(0xFFECEDEE), onHeroSecondary = Color(0xFFB0B4BC),
            )
            return ClearAccent(light, dark)
        }
    }
}

/** 计算两个不透明颜色的 WCAG 2.1 对比度（1.0 .. 21.0）。 */
fun contrastRatio(a: Color, b: Color): Double {
    val la = a.luminance().toDouble() + 0.05
    val lb = b.luminance().toDouble() + 0.05
    return if (la >= lb) la / lb else lb / la
}

private fun bestOnColor(background: Color): Color {
    val darkText = Color(0xFF0E1418)
    return if (contrastRatio(Color.White, background) >= contrastRatio(darkText, background)) Color.White else darkText
}

private fun ensureContrast(initial: Color, background: Color, target: Color, minRatio: Double = 4.5): Color {
    var cur = initial
    if (contrastRatio(cur, background) >= minRatio) return cur
    for (step in 1..16) {
        cur = mix(initial, target, step / 16f)
        if (contrastRatio(cur, background) >= minRatio) return cur
    }
    return cur
}

internal fun mix(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

/** 强调色 RRGGBB / AARRGGBB（可带 #）→ 颜色；空或写错返回 null（用模块的默认强调色）。 */
fun parseAccent(text: String): Color? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    val v = hex.toLongOrNull(16) ?: return null
    return Color(if (hex.length == 6) 0xFF000000L or v else v).copy(alpha = 1f)
}

/** 规范里的中性色（暖纸浅色 / 近黑深色）+ [accent]，与宿主端 `clearViewColors` 保持一致。 */
fun clearColors(accent: ClearAccent, dark: Boolean): ClearColors {
    val a = if (dark) accent.dark else accent.light
    return if (dark) ClearColors(
        accent = a.accent, onAccent = a.onAccent, accentSoft = a.accentSoft, accentInk = a.accentInk,
        ground = Color(0xFF0E0F10), surface = Color(0xFF18191B), muted = Color(0xFF232427),
        text = Color(0xFFECEDEE), textSecondary = Color(0xFFA2A5AB), textTertiary = Color(0xFF7A7E85), textDisabled = Color(0xFF5A5D63),
        line = Color(0xFF2A2B2F),
        ok = Color(0xFF5CC994), okSoft = Color(0xFF15301F), warn = Color(0xFFF0B456), danger = Color(0xFFFF8A7E),
        seg = Color(0xFF232427), segOn = Color(0xFF37393D), outline = Color(0xFF8A8D93), switchOff = Color(0xFF3A3C40), chipBorder = Color(0xFF333539),
        warnSoft = Color(0xFF32270F), onWarnSoft = Color(0xFFF5D597), dangerSoft = Color(0xFF381A17), onDangerSoft = Color(0xFFFFB3A8),
        hero = a.hero, onHero = a.onHero, onHeroSecondary = a.onHeroSecondary,
        glass = Color(0xC21C1D20), glassLine = Color(0x1AFFFFFF), scrim = Color(0x99000000),
        isDark = true,
    ) else ClearColors(
        accent = a.accent, onAccent = a.onAccent, accentSoft = a.accentSoft, accentInk = a.accentInk,
        ground = Color(0xFFF6F6F3), surface = Color.White, muted = Color(0xFFEFEFEB),
        text = Color(0xFF16171A), textSecondary = Color(0xFF5C5F66), textTertiary = Color(0xFF8B8E94), textDisabled = Color(0xFFB0B2B6),
        line = Color(0xFFE8E8E3),
        ok = Color(0xFF1F7A4D), okSoft = Color(0xFFE4F2EA), warn = Color(0xFF9A5A00), danger = Color(0xFFC2362B),
        seg = Color(0xFFEFEFEB), segOn = Color.White, outline = Color(0xFF74777D), switchOff = Color(0xFFD4D5D1), chipBorder = Color(0xFFDADAD5),
        warnSoft = Color(0xFFFAF0DC), onWarnSoft = Color(0xFF5A3B00), dangerSoft = Color(0xFFFBE9E6), onDangerSoft = Color(0xFF8A1F14),
        hero = a.hero, onHero = a.onHero, onHeroSecondary = a.onHeroSecondary,
        glass = Color(0xE6FAFAF8), glassLine = Color(0x14000000), scrim = Color(0x59101112),
        isDark = false,
    )
}
