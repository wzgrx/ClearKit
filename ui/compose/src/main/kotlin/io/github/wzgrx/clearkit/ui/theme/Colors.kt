package io.github.wzgrx.clearkit.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.pow

/**
 * 一套界面颜色（规范 v1 “颜色”）：中性色两个模块共用，只有强调色一组按模块换（[ClearAccent]）。
 * 字段名沿用哔哩净界 5.0 起的叫法，模块里的旧代码不用改名。
 *
 * 此 data class 的主构造函数已冻结二进制 ABI，禁止追加、删除、改名或重排参数。
 * 新令牌请通过伴生对象或扩展函数提供。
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
    /** v2.2.0 语义前景色与层级扩展（全部附带默认值，保证二/源码向后兼容）。 */
    val onOkSoft: Color = if (isDark) Color(0xFF8BE5B7) else Color(0xFF145937),
    val onWarn: Color = if (isDark) Color(0xFF2A1E00) else Color.White,
    val onDanger: Color = if (isDark) Color(0xFF3A0A08) else Color.White,
    /** 卡片内部凹陷槽（输入框、内嵌指标格）：比 [surface] 更柔润区分，不再借用页面 [ground]。 */
    val recessed: Color = if (isDark) Color(0xFF131416) else Color(0xFFF1F1ED),
    /** 悬浮卡、下拉菜单等抬升容器底色。 */
    val surfaceElevated: Color = if (isDark) Color(0xFF1F2024) else Color.White,
    /** 输入框与交互控件非聚焦描边（比纯装饰性 [line] 更易辨识）。 */
    val fieldBorder: Color = if (isDark) Color(0xFF3C3E44) else Color(0xFFC8C9C4),
    /** 反相提示条（Toast / UndoBar）底色、正文色与反相强调色（确保亮暗均 ≥ 4.5:1）。 */
    val inverseSurface: Color = text,
    val onInverseSurface: Color = surface,
    val inverseAccent: Color = ensureContrast(
        accentInk, inverseSurface, target = if (isDark) Color(0xFF0E1418) else Color.White, minRatio = 4.5,
    ),
    /** v2.3.0 语义前景色、独立信息色与终端/代码表面令牌（全部附带默认值，100% 向后兼容）。 */
    val onOk: Color = if (isDark) Color(0xFF0A2A1A) else Color.White,
    val info: Color = if (isDark) Color(0xFF6BB1FF) else Color(0xFF1B64C2),
    val infoSoft: Color = if (isDark) Color(0xFF152940) else Color(0xFFE7F0FD),
    val onInfoSoft: Color = if (isDark) Color(0xFF9ACBFF) else Color(0xFF174A8B),
    val codeSurface: Color = if (isDark) Color(0xFF111215) else Color(0xFFF3F4F0),
    val codeText: Color = if (isDark) Color(0xFFE2E6EC) else Color(0xFF1C2026),
    val codeBorder: Color = if (isDark) Color(0xFF2B2E35) else Color(0xFFDFDFD8),
    /** v2.5.0 语义扩展：反色强调前景、搜索命中高亮、状态卡实时圆点与统一预览色板（全部附带默认值，100% 向后兼容）。 */
    val onInverseAccent: Color = bestOnColor(inverseAccent),
    val highlight: Color = if (isDark) Color(0xFF5C4A12) else Color(0xFFFBE7A6),
    val heroLiveDotColor: Color = computeHeroLiveDotColor(hero, onHero),
    val preview: ClearPreviewPalette = ClearPreviewPalette.forTheme(isDark),
)

/**
 * 实物/手机界面预览的统一深色媒体舞台与遮罩色板（v2.5.0）：
 * 消除各业务仓与预览组件中重复硬编码深炭灰背景及半透明白字面量，与宿主 View 端 1:1 对齐。
 */
@Immutable
data class ClearPreviewPalette(
    /** 媒体/视频/直播舞台底色（深炭灰）。 */
    val mediaStage: Color = Color(0xFF1A1B1E),
    /** 媒体舞台内的次级浮块底色（如悬浮字幕/进度区）。 */
    val mediaSurface: Color = Color(0xFF23262A),
    /** 媒体舞台上的主文案与高亮前景。 */
    val onMedia: Color = Color.White,
    /** 媒体舞台上的次级标题/说明文字（80% 白）。 */
    val onMediaSecondary: Color = Color(0xCCFFFFFF),
    /** 媒体舞台上的弱化/已划掉文字（50% 白）。 */
    val onMediaMuted: Color = Color(0x80FFFFFF),
    /** 媒体舞台上的可交互悬浮芯片底色（25% 白）。 */
    val overlayChip: Color = Color(0x40FFFFFF),
    /** 媒体舞台上的已隐藏/划掉悬浮芯片底色（20% 白）。 */
    val overlayChipStruck: Color = Color(0x33FFFFFF),
    /** 媒体舞台上的纯陪衬上下文芯片底色（10% 白）。 */
    val overlayChipContext: Color = Color(0x1AFFFFFF),
    /** 媒体舞台上纯陪衬芯片文字（60% 白）。 */
    val onOverlayContext: Color = Color(0x99FFFFFF),
    /** 媒体舞台上的危险/删除标记（高对比淡珊瑚红，满足深底 AA）。 */
    val overlayDanger: Color = Color(0xFFFFB4AB),
    /** 拟真手机壳外框描边色（按浅/深主题自动调校）。 */
    val phoneBezel: Color = Color(0xFFD4D5D1),
    /** 拟真手机壳底部 Home Indicator 颜色。 */
    val homeIndicator: Color = Color(0xFF8C9098),
) {
    companion object {
        val Light = ClearPreviewPalette(
            phoneBezel = Color(0xFFD4D5D1),
            homeIndicator = Color(0xFF8C9098),
        )
        val Dark = ClearPreviewPalette(
            phoneBezel = Color(0xFF333539),
            homeIndicator = Color(0xFF6E727A),
        )

        fun forTheme(dark: Boolean): ClearPreviewPalette = if (dark) Dark else Light
    }
}

/** 计算首页状态卡实时运行状态圆点颜色（按 [hero] 与 [onHero] 亮度自动保障高辨识度）。 */
internal fun computeHeroLiveDotColor(hero: Color, onHero: Color): Color = when {
    hero.srgbLuminance() > 0.45 -> Color(0xFF0A5C36)
    onHero.srgbLuminance() > 0.5 -> Color(0xFF86EFAC)
    else -> onHero
}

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
            AccentSet(Color(0xFFD6336C), Color.White, Color(0xFFFDECF2), Color(0xFFB8245A), Color(0xFFD6336C), Color.White, Color(0xFFFFFCFD)),
            AccentSet(Color(0xFFFF6F98), Color(0xFF3A0A1C), Color(0xFF3A1E2A), Color(0xFFFF8DAE), Color(0xFF45192A), Color(0xFFFFF0F4), Color(0xFFE9B3C5)),
        )

        /** 万象净界：暖铜橙。 */
        val Copper = from(Color(0xFFA95728))

        /**
         * 用户自选的强调色：浅色保障非文字对比度 ≥ 3.0:1（WCAG 2.1 Non-Text Contrast），深色调亮并保障 ≥ 3.0:1；
         * 浅底、深字与状态卡次级文案均自动校验对比度 ≥ 4.5:1（WCAG AA），覆盖纯白/极浅黄/纯黑等极端种子。
         */
        fun from(seed: Color): ClearAccent {
            val opaque = Color(seed.toArgb() or 0xFF000000.toInt())
            val lightSurface = Color.White
            val darkSurface = Color(0xFF18191B)
            val darkGround = Color(0xFF0E0F10)
            val lightAccent = ensureContrast(opaque, lightSurface, Color(0xFF111317), minRatio = 3.0)
            val lightOn = bestOnColor(lightAccent)
            val lightSoft = mix(Color.White, lightAccent, 0.12f)
            val lightInk = ensureContrastOnBoth(mix(lightAccent, Color.Black, 0.25f), lightSurface, lightSoft, target = Color(0xFF111317))
            val lightHeroSecondary = ensureContrast(mix(lightOn, lightAccent, 0.20f), lightAccent, lightOn, minRatio = 4.5)
            val light = AccentSet(
                accent = lightAccent, onAccent = lightOn,
                accentSoft = lightSoft, accentInk = lightInk,
                hero = lightAccent, onHero = lightOn, onHeroSecondary = lightHeroSecondary,
            )
            val darkAccent = ensureContrast(mix(opaque, Color.White, 0.45f), darkSurface, Color.White, minRatio = 3.0)
            val darkOn = bestOnColor(darkAccent)
            val darkSoft = mix(darkGround, opaque, 0.24f)
            val darkInk = ensureContrastOnBoth(mix(darkAccent, Color.White, 0.30f), darkSurface, darkSoft, target = Color.White)
            val darkHero = mix(darkGround, opaque, 0.35f)
            val darkOnHero = bestOnColor(darkHero, dark = Color(0xFF0E1418), light = Color(0xFFECEDEE))
            val darkOnHeroSecondary = ensureContrast(mix(darkOnHero, darkHero, 0.22f), darkHero, darkOnHero, minRatio = 4.5)
            val dark = AccentSet(
                accent = darkAccent, onAccent = darkOn,
                accentSoft = darkSoft, accentInk = darkInk,
                hero = darkHero, onHero = darkOnHero, onHeroSecondary = darkOnHeroSecondary,
            )
            return ClearAccent(light, dark)
        }
    }
}

// 双端统一按 8 位 sRGB 通道查表，避免在对比度搜索中重复计算幂函数。
private val SRGB_TO_LINEAR_LUT = DoubleArray(256) {
    val x = it / 255.0
    if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
}

private fun Color.srgbLuminance(): Double {
    val argb = toArgb()
    return 0.2126 * SRGB_TO_LINEAR_LUT[(argb ushr 16) and 0xFF] +
        0.7152 * SRGB_TO_LINEAR_LUT[(argb ushr 8) and 0xFF] +
        0.0722 * SRGB_TO_LINEAR_LUT[argb and 0xFF]
}

private fun luminanceContrast(a: Double, b: Double): Double =
    (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)

/** 计算两个不透明颜色的 WCAG 2.1 对比度（1.0 .. 21.0）。 */
fun contrastRatio(a: Color, b: Color): Double = luminanceContrast(a.srgbLuminance(), b.srgbLuminance())

/** 根据任意背景色自动选择高对比前景色（深墨水 [dark] 或亮白 [light]；若首选均未达 WCAG AA 4.5:1 则自动兜底纯白/纯黑）。 */
fun bestOnColor(
    bg: Color,
    dark: Color = Color(0xFF0E1418),
    light: Color = Color.White,
): Color {
    val background = bg.srgbLuminance()
    val lightRatio = luminanceContrast(light.srgbLuminance(), background)
    val darkRatio = luminanceContrast(dark.srgbLuminance(), background)
    if (maxOf(lightRatio, darkRatio) >= 4.5) return if (lightRatio >= darkRatio) light else dark
    return if (luminanceContrast(1.0, background) >= luminanceContrast(0.0, background)) {
        Color.White
    } else {
        Color.Black
    }
}

private fun ensureContrast(initial: Color, background: Color, target: Color, minRatio: Double = 4.5): Color {
    val bg = background.srgbLuminance()
    val start = Color(initial.toArgb())
    if (luminanceContrast(start.srgbLuminance(), bg) >= minRatio) return start
    for (step in 1..24) {
        val cur = mix(start, target, step / 24f)
        if (luminanceContrast(cur.srgbLuminance(), bg) >= minRatio) return cur
    }
    return if (luminanceContrast(1.0, bg) >= luminanceContrast(0.0, bg)) Color.White else Color.Black
}

private fun ensureContrastOnBoth(
    initial: Color,
    backgroundA: Color,
    backgroundB: Color,
    target: Color,
    minRatio: Double = 4.5,
): Color {
    val a = backgroundA.srgbLuminance()
    val b = backgroundB.srgbLuminance()
    fun minContrast(luminance: Double) = minOf(luminanceContrast(luminance, a), luminanceContrast(luminance, b))

    var cur = initial
    if (minContrast(cur.srgbLuminance()) >= minRatio) return cur
    for (step in 1..24) {
        cur = mix(initial, target, step / 24f)
        if (minContrast(cur.srgbLuminance()) >= minRatio) return cur
    }
    val whiteMin = minContrast(1.0)
    val blackMin = minContrast(0.0)
    if (minContrast(cur.srgbLuminance()) >= maxOf(whiteMin, blackMin)) return cur
    return if (whiteMin >= blackMin) Color.White else Color.Black
}

internal fun mix(a: Color, b: Color, t: Float): Color {
    val start = Color(a.toArgb())
    val end = Color(b.toArgb())
    return Color(
        start.red + (end.red - start.red) * t,
        start.green + (end.green - start.green) * t,
        start.blue + (end.blue - start.blue) * t,
        1f,
    )
}

private val ACCENT_HEX_REGEX = Regex("^(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

/** 强调色 RRGGBB / AARRGGBB（可带 #）→ 颜色；空或写错（含非法正负号）返回 null（用模块的默认强调色）。 */
fun parseAccent(text: String): Color? {
    val hex = text.trim().removePrefix("#")
    if (!ACCENT_HEX_REGEX.matches(hex)) return null
    val v = hex.toLongOrNull(16) ?: return null
    return Color(if (hex.length == 6) 0xFF000000L or v else v).copy(alpha = 1f)
}

/** 规范里的中性色（暖纸浅色 / 近黑深色）+ [accent]，可选 [highContrast] 高对比度无障碍模式，与宿主端 `clearViewColors` 逐位对齐。 */
@JvmOverloads
fun clearColors(accent: ClearAccent, dark: Boolean, highContrast: Boolean = false): ClearColors {
    val a = if (dark) accent.dark else accent.light
    val opposite = if (dark) accent.light else accent.dark
    val effectiveOnHero = if (highContrast) {
        bestOnColor(a.hero, Color.Black, Color.White)
    } else {
        a.onHero
    }
    // 中间亮度的底色即使用纯黑或纯白文字也可能达不到 7:1。
    val effectiveHero = if (highContrast && contrastRatio(effectiveOnHero, a.hero) < 7.0) {
        val target = if (effectiveOnHero == Color.White) Color.Black else Color.White
        ensureContrast(a.hero, effectiveOnHero, target, minRatio = 7.0)
    } else {
        a.hero
    }
    val effectiveOnHeroSecondary = if (highContrast) {
        ensureContrast(a.onHeroSecondary, effectiveHero, effectiveOnHero, minRatio = 7.0)
    } else {
        a.onHeroSecondary
    }
    val heroLiveDot = computeHeroLiveDotColor(effectiveHero, effectiveOnHero)
    return if (dark) {
        val surface = Color(0xFF18191B)
        val inverseBg = Color(0xFFECEDEE)
        val minRatio = if (highContrast) 7.0 else 4.5
        val accentInk = if (highContrast) {
            ensureContrastOnBoth(a.accentInk, surface, a.accentSoft, target = Color.White, minRatio = 7.0)
        } else {
            a.accentInk
        }
        val inverseAcc = ensureContrast(opposite.accentInk, inverseBg, target = Color(0xFF0E1418), minRatio = minRatio)
        ClearColors(
            accent = a.accent, onAccent = a.onAccent, accentSoft = a.accentSoft, accentInk = accentInk,
            ground = if (highContrast) Color(0xFF050607) else Color(0xFF0E0F10),
            surface = surface,
            muted = if (highContrast) Color(0xFF282A2E) else Color(0xFF232427),
            text = if (highContrast) Color.White else Color(0xFFECEDEE),
            textSecondary = if (highContrast) Color(0xFFD2D5DC) else Color(0xFFA2A5AB),
            textTertiary = if (highContrast) Color(0xFFB5B9C2) else Color(0xFF8C9098),
            textDisabled = Color(0xFF5A5D63),
            line = if (highContrast) Color(0xFF4A4D55) else Color(0xFF2A2B2F),
            ok = Color(0xFF5CC994), okSoft = Color(0xFF15301F), warn = Color(0xFFF0B456), danger = Color(0xFFFF8A7E),
            seg = Color(0xFF232427), segOn = Color(0xFF37393D),
            outline = if (highContrast) Color(0xFFB0B4BC) else Color(0xFF8A8D93),
            switchOff = if (highContrast) Color(0xFF52555C) else Color(0xFF3A3C40),
            chipBorder = if (highContrast) Color(0xFF5C6068) else Color(0xFF333539),
            warnSoft = Color(0xFF32270F), onWarnSoft = Color(0xFFF5D597), dangerSoft = Color(0xFF381A17), onDangerSoft = Color(0xFFFFB3A8),
            hero = effectiveHero, onHero = effectiveOnHero, onHeroSecondary = effectiveOnHeroSecondary,
            glass = Color(0xC21C1D20), glassLine = if (highContrast) Color(0x3DFFFFFF) else Color(0x1AFFFFFF), scrim = Color(0x99000000),
            isDark = true,
            onOkSoft = Color(0xFF8BE5B7), onWarn = Color(0xFF2A1E00), onDanger = Color(0xFF3A0A08),
            recessed = Color(0xFF131416), surfaceElevated = Color(0xFF1F2024),
            fieldBorder = if (highContrast) Color(0xFF6B6F78) else Color(0xFF3C3E44),
            inverseSurface = inverseBg, onInverseSurface = surface, inverseAccent = inverseAcc,
            onOk = Color(0xFF0A2A1A),
            info = Color(0xFF6BB1FF), infoSoft = Color(0xFF152940), onInfoSoft = Color(0xFF9ACBFF),
            codeSurface = Color(0xFF111215), codeText = Color(0xFFE2E6EC),
            codeBorder = if (highContrast) Color(0xFF4A4D55) else Color(0xFF2B2E35),
            onInverseAccent = bestOnColor(inverseAcc),
            highlight = Color(0xFF5C4A12),
            heroLiveDotColor = heroLiveDot,
            preview = ClearPreviewPalette.Dark,
        )
    } else {
        val surface = Color.White
        val inverseBg = Color(0xFF16171A)
        val minRatio = if (highContrast) 7.0 else 4.5
        val accentInk = if (highContrast) {
            ensureContrastOnBoth(a.accentInk, surface, a.accentSoft, target = Color(0xFF0B0D10), minRatio = 7.0)
        } else {
            a.accentInk
        }
        val inverseAcc = ensureContrast(opposite.accentInk, inverseBg, target = Color.White, minRatio = minRatio)
        ClearColors(
            accent = a.accent, onAccent = a.onAccent, accentSoft = a.accentSoft, accentInk = accentInk,
            ground = if (highContrast) Color(0xFFEEEEEC) else Color(0xFFF6F6F3),
            surface = surface,
            muted = if (highContrast) Color(0xFFE5E5E0) else Color(0xFFEFEFEB),
            text = if (highContrast) Color(0xFF0A0B0D) else Color(0xFF16171A),
            textSecondary = if (highContrast) Color(0xFF32353B) else Color(0xFF5C5F66),
            textTertiary = if (highContrast) Color(0xFF44474F) else Color(0xFF676A71),
            textDisabled = Color(0xFFB0B2B6),
            line = if (highContrast) Color(0xFFB8B9B2) else Color(0xFFE8E8E3),
            ok = Color(0xFF1F7A4D), okSoft = Color(0xFFE4F2EA), warn = Color(0xFF9A5A00), danger = Color(0xFFC2362B),
            seg = Color(0xFFEFEFEB), segOn = Color.White,
            outline = if (highContrast) Color(0xFF4C4F55) else Color(0xFF74777D),
            switchOff = if (highContrast) Color(0xFFAEB0AA) else Color(0xFFD4D5D1),
            chipBorder = if (highContrast) Color(0xFF9A9C96) else Color(0xFFDADAD5),
            warnSoft = Color(0xFFFAF0DC), onWarnSoft = Color(0xFF5A3B00), dangerSoft = Color(0xFFFBE9E6), onDangerSoft = Color(0xFF8A1F14),
            hero = effectiveHero, onHero = effectiveOnHero, onHeroSecondary = effectiveOnHeroSecondary,
            glass = Color(0xF0FAFAF8), glassLine = if (highContrast) Color(0x33000000) else Color(0x14000000), scrim = Color(0x59101112),
            isDark = false,
            onOkSoft = Color(0xFF145937), onWarn = Color.White, onDanger = Color.White,
            recessed = Color(0xFFF1F1ED), surfaceElevated = Color.White,
            fieldBorder = if (highContrast) Color(0xFF7D7F7A) else Color(0xFFC8C9C4),
            inverseSurface = inverseBg, onInverseSurface = Color.White, inverseAccent = inverseAcc,
            onOk = Color.White,
            info = Color(0xFF1B64C2), infoSoft = Color(0xFFE7F0FD), onInfoSoft = Color(0xFF174A8B),
            codeSurface = Color(0xFFF3F4F0), codeText = Color(0xFF1C2026),
            codeBorder = if (highContrast) Color(0xFFB8B9B2) else Color(0xFFDFDFD8),
            onInverseAccent = bestOnColor(inverseAcc),
            highlight = Color(0xFFFBE7A6),
            heroLiveDotColor = heroLiveDot,
            preview = ClearPreviewPalette.Light,
        )
    }
}
