package io.github.wzgrx.clearkit.view

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 宿主端界面的颜色（规范 v2.2，和 App 端 clearkit-ui 的 ClearColors 同一套值），ARGB 整数。
 * 中性色所有模块共用，强调色按模块预设（[ViewAccent.Teal] / [ViewAccent.Rose] / [ViewAccent.Copper]）
 * 或用 [ViewAccent.from] / [ViewAccent.fromHex] 从任意种子色推导。
 */
data class ClearViewColors(
    val accent: Int,
    val onAccent: Int,
    val accentSoft: Int,
    val accentInk: Int,
    val ground: Int,
    val surface: Int,
    val muted: Int,
    val text: Int,
    val textSecondary: Int,
    val textTertiary: Int,
    val textDisabled: Int,
    val line: Int,
    val seg: Int,
    val segOn: Int,
    val outline: Int,
    val switchOff: Int,
    val chipBorder: Int,
    val ok: Int,
    val okSoft: Int,
    val warn: Int,
    val warnSoft: Int,
    val onWarnSoft: Int,
    val danger: Int,
    val dangerSoft: Int,
    val onDangerSoft: Int,
    val scrim: Int,
    val handle: Int,
    val pressed: Int,
    val dark: Boolean,
    val onOkSoft: Int = if (dark) 0xFF8BE5B7.toInt() else 0xFF145937.toInt(),
    val onWarn: Int = if (dark) 0xFF2A1E00.toInt() else 0xFFFFFFFF.toInt(),
    val onDanger: Int = if (dark) 0xFF3A0A08.toInt() else 0xFFFFFFFF.toInt(),
    val recessed: Int = if (dark) 0xFF131416.toInt() else 0xFFF1F1ED.toInt(),
    val surfaceElevated: Int = if (dark) 0xFF1F2024.toInt() else 0xFFFFFFFF.toInt(),
    val fieldBorder: Int = if (dark) 0xFF3C3E44.toInt() else 0xFFC8C9C4.toInt(),
    val inverseSurface: Int = text,
    val onInverseSurface: Int = surface,
    val inverseAccent: Int = ensureViewContrast(accent, text, target = surface, minRatio = 4.5),
)

/** 一个模块的强调色（浅色、深色各一组：强调、强调上的字、浅底、浅底上的字）。 */
class ViewAccent(val light: IntArray, val dark: IntArray) {
    companion object {
        val Teal = ViewAccent(
            intArrayOf(0xFF0B6E69.toInt(), 0xFFFFFFFF.toInt(), 0xFFDCF1EE.toInt(), 0xFF08524E.toInt()),
            intArrayOf(0xFF4FD1C5.toInt(), 0xFF00302C.toInt(), 0xFF1C3B39.toInt(), 0xFF7FE3DA.toInt()),
        )
        val Rose = ViewAccent(
            intArrayOf(0xFFD6336C.toInt(), 0xFFFFFFFF.toInt(), 0xFFFDECF2.toInt(), 0xFFB8245A.toInt()),
            intArrayOf(0xFFFF6F98.toInt(), 0xFF3A0A1C.toInt(), 0xFF3A1E2A.toInt(), 0xFFFF8DAE.toInt()),
        )
        val Copper = from(0xFFA95728.toInt())

        /**
         * 从任意 ARGB 种子色推导浅色 / 深色强调组（与 Compose 端 `ClearAccent.from` 同构，
         * 自动保障 `accentInk` 在 `surface` 与 `accentSoft` 双底色上对比度均 ≥ 4.5:1，
         * 且不依赖 Android Framework 以便纯 JVM 单测）。
         */
        fun from(seedArgb: Int): ViewAccent {
            val opaque = seedArgb or 0xFF000000.toInt()
            val white = 0xFFFFFFFF.toInt()
            val black = 0xFF000000.toInt()
            val darkGround = 0xFF0E0F10.toInt()
            val darkSurface = 0xFF18191B.toInt()
            val lightOn = bestOnColor(opaque)
            val lightSoft = mixArgb(white, opaque, 0.12f)
            val lightInk = ensureViewContrastAgainstBoth(
                initial = mixArgb(opaque, black, 0.25f),
                bgA = white,
                bgB = lightSoft,
                target = 0xFF111317.toInt(),
            )
            val darkAccent = mixArgb(opaque, white, 0.45f)
            val darkOn = bestOnColor(darkAccent)
            val darkSoft = mixArgb(darkGround, opaque, 0.24f)
            val darkInk = ensureViewContrastAgainstBoth(
                initial = mixArgb(darkAccent, white, 0.30f),
                bgA = darkSurface,
                bgB = darkSoft,
                target = white,
            )
            return ViewAccent(
                light = intArrayOf(opaque, lightOn, lightSoft, lightInk),
                dark = intArrayOf(darkAccent, darkOn, darkSoft, darkInk),
            )
        }

        /** 从自定义十六进制强调色（支持 `#RRGGBB` / `RRGGBB` / `#AARRGGBB`）推导强调色，非法或空值回退 [fallback]。 */
        fun fromHex(accentHex: String?, fallback: ViewAccent = Teal): ViewAccent =
            accentHex?.let(::parseViewAccent)?.let(::from) ?: fallback
    }
}

/** 强调色 `RRGGBB` / `AARRGGBB`（可带 `#`）→ 不透明 ARGB 整数；空或格式非法返回 null。 */
fun parseViewAccent(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    val value = hex.toLongOrNull(16) ?: return null
    return ((if (hex.length == 6) 0xFF000000L or value else value) or 0xFF000000L).toInt()
}

/** 计算两个不透明 ARGB 颜色的 WCAG 2.1 对比度（1.0 .. 21.0）。 */
fun viewContrastRatio(a: Int, b: Int): Double {
    val la = relativeLuminance(a) + 0.05
    val lb = relativeLuminance(b) + 0.05
    return if (la >= lb) la / lb else lb / la
}

/**
 * 为给定不透明背景色 [bgArgb] 选择对比度更高的前景色（默认在深墨 `#0E1418` 与纯白 `#FFFFFF` 间自动择优）。
 */
fun bestOnColor(
    bgArgb: Int,
    darkArgb: Int = 0xFF0E1418.toInt(),
    lightArgb: Int = 0xFFFFFFFF.toInt(),
): Int {
    val opaqueBg = bgArgb or 0xFF000000.toInt()
    val opaqueLight = lightArgb or 0xFF000000.toInt()
    val opaqueDark = darkArgb or 0xFF000000.toInt()
    return if (viewContrastRatio(opaqueLight, opaqueBg) >= viewContrastRatio(opaqueDark, opaqueBg)) {
        opaqueLight
    } else {
        opaqueDark
    }
}

private fun relativeLuminance(argb: Int): Double {
    fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    val r = linear((argb ushr 16) and 0xFF)
    val g = linear((argb ushr 8) and 0xFF)
    val b = linear(argb and 0xFF)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

private fun mixArgb(a: Int, b: Int, t: Float): Int {
    val clamped = t.coerceIn(0f, 1f)
    val ar = (a ushr 16) and 0xFF
    val ag = (a ushr 8) and 0xFF
    val ab = a and 0xFF
    val br = (b ushr 16) and 0xFF
    val bg = (b ushr 8) and 0xFF
    val bb = b and 0xFF
    val r = (ar + (br - ar) * clamped).roundToInt().coerceIn(0, 255)
    val g = (ag + (bg - ag) * clamped).roundToInt().coerceIn(0, 255)
    val bl = (ab + (bb - ab) * clamped).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
}

private fun ensureViewContrast(initial: Int, background: Int, target: Int, minRatio: Double = 4.5): Int {
    var cur = initial or 0xFF000000.toInt()
    val bg = background or 0xFF000000.toInt()
    val tgt = target or 0xFF000000.toInt()
    if (viewContrastRatio(cur, bg) >= minRatio) return cur
    for (step in 1..24) {
        cur = mixArgb(initial, tgt, step / 24f)
        if (viewContrastRatio(cur, bg) >= minRatio) return cur
    }
    return cur
}

private fun ensureViewContrastAgainstBoth(
    initial: Int,
    bgA: Int,
    bgB: Int,
    target: Int,
    minRatio: Double = 4.5,
): Int {
    var cur = initial or 0xFF000000.toInt()
    val a = bgA or 0xFF000000.toInt()
    val b = bgB or 0xFF000000.toInt()
    val tgt = target or 0xFF000000.toInt()
    if (viewContrastRatio(cur, a) >= minRatio && viewContrastRatio(cur, b) >= minRatio) return cur
    for (step in 1..24) {
        cur = mixArgb(initial, tgt, step / 24f)
        if (viewContrastRatio(cur, a) >= minRatio && viewContrastRatio(cur, b) >= minRatio) return cur
    }
    return cur
}

fun clearViewColors(accent: ViewAccent, dark: Boolean): ClearViewColors {
    val a = if (dark) accent.dark else accent.light
    val opp = if (dark) accent.light else accent.dark
    return if (dark) {
        val text = 0xFFECEDEE.toInt()
        val surface = 0xFF18191B.toInt()
        val invAccent = ensureViewContrast(opp[0], text, target = surface, minRatio = 4.5)
        ClearViewColors(
            accent = a[0], onAccent = a[1], accentSoft = a[2], accentInk = a[3],
            ground = 0xFF0E0F10.toInt(), surface = surface, muted = 0xFF232427.toInt(),
            text = text, textSecondary = 0xFFA2A5AB.toInt(), textTertiary = 0xFF8C9098.toInt(), textDisabled = 0xFF5A5D63.toInt(),
            line = 0xFF2A2B2F.toInt(), seg = 0xFF232427.toInt(), segOn = 0xFF37393D.toInt(), outline = 0xFF8A8D93.toInt(),
            switchOff = 0xFF3A3C40.toInt(), chipBorder = 0xFF333539.toInt(),
            ok = 0xFF5CC994.toInt(), okSoft = 0xFF15301F.toInt(), warn = 0xFFF0B456.toInt(), warnSoft = 0xFF32270F.toInt(), onWarnSoft = 0xFFF5D597.toInt(),
            danger = 0xFFFF8A7E.toInt(), dangerSoft = 0xFF381A17.toInt(), onDangerSoft = 0xFFFFB3A8.toInt(),
            scrim = 0x99000000.toInt(), handle = 0xFF3A3C40.toInt(), pressed = 0xFF26272B.toInt(), dark = true,
            onOkSoft = 0xFF8BE5B7.toInt(), onWarn = 0xFF2A1E00.toInt(), onDanger = 0xFF3A0A08.toInt(),
            recessed = 0xFF131416.toInt(), surfaceElevated = 0xFF1F2024.toInt(), fieldBorder = 0xFF3C3E44.toInt(),
            inverseSurface = text, onInverseSurface = surface, inverseAccent = invAccent,
        )
    } else {
        val text = 0xFF16171A.toInt()
        val surface = 0xFFFFFFFF.toInt()
        val invAccent = ensureViewContrast(opp[0], text, target = surface, minRatio = 4.5)
        ClearViewColors(
            accent = a[0], onAccent = a[1], accentSoft = a[2], accentInk = a[3],
            ground = 0xFFF6F6F3.toInt(), surface = surface, muted = 0xFFEFEFEB.toInt(),
            text = text, textSecondary = 0xFF5C5F66.toInt(), textTertiary = 0xFF676A71.toInt(), textDisabled = 0xFFB0B2B6.toInt(),
            line = 0xFFE8E8E3.toInt(), seg = 0xFFEFEFEB.toInt(), segOn = 0xFFFFFFFF.toInt(), outline = 0xFF74777D.toInt(),
            switchOff = 0xFFD4D5D1.toInt(), chipBorder = 0xFFDADAD5.toInt(),
            ok = 0xFF1F7A4D.toInt(), okSoft = 0xFFE4F2EA.toInt(), warn = 0xFF9A5A00.toInt(), warnSoft = 0xFFFAF0DC.toInt(), onWarnSoft = 0xFF5A3B00.toInt(),
            danger = 0xFFC2362B.toInt(), dangerSoft = 0xFFFBE9E6.toInt(), onDangerSoft = 0xFF8A1F14.toInt(),
            scrim = 0x59101112, handle = 0xFFD4D5D1.toInt(), pressed = 0xFFE7E7E2.toInt(), dark = false,
            onOkSoft = 0xFF145937.toInt(), onWarn = 0xFFFFFFFF.toInt(), onDanger = 0xFFFFFFFF.toInt(),
            recessed = 0xFFF1F1ED.toInt(), surfaceElevated = surface, fieldBorder = 0xFFC8C9C4.toInt(),
            inverseSurface = text, onInverseSurface = surface, inverseAccent = invAccent,
        )
    }
}

/**
 * 便捷工厂：按自定义十六进制强调色 [accentHex]（支持 `#RRGGBB`/`RRGGBB`，为空或非法时回退 [fallback]，默认 [ViewAccent.Teal]）
 * 与深浅色状态生成与 Compose `ClearColors` 100% 同源的 [ClearViewColors]。
 */
fun clearViewColors(
    accentHex: String?,
    dark: Boolean,
    fallback: ViewAccent = ViewAccent.Teal,
): ClearViewColors = clearViewColors(ViewAccent.fromHex(accentHex, fallback), dark)

/** 圆角（dp，规范 v1）：块 8 · 图标底 12 · 输入 14 · 小卡 16 · 卡片 20 · 状态卡 24 · 弹层 28。 */
object ViewRadius {
    const val BLOCK = 8f
    const val ICON = 12f
    const val FIELD = 14f
    const val SMALL = 16f
    const val CARD = 20f
    const val HERO = 24f
    const val SHEET = 28f
}

/** 间距（dp，规范 v1，与 Compose 端 `Space` 对齐）。 */
object ViewSpace {
    const val TIGHT = 4f
    const val CHIP = 8f
    const val CARD = 12f
    const val GUTTER = 16f
    const val SECTION = 20f
    const val SHEET_BOTTOM = 24f
}

/** 字号（sp，规范 v1）。 */
object ViewType {
    const val PAGE_TITLE = 26f
    const val TITLE = 20f
    const val SECTION = 17f
    const val ITEM = 15f
    const val BODY = 14f
    const val LABEL = 13f
    const val CAPTION = 12f
    const val SMALL = 11f
}

/** 场景色（规范 v1，和 Compose 端的 ClearHue 同一套值）：图标底色和图标色，分类行、入口图标用。 */
enum class ViewHue(private val lightBg: Long, private val lightFg: Long, private val darkBg: Long, private val darkFg: Long) {
    RED(0xFFFDE7E5, 0xFFC0392B, 0xFF3A1D1D, 0xFFFF8F86),
    ORANGE(0xFFFDEBDD, 0xFFB85A12, 0xFF3A2716, 0xFFFFB27A),
    AMBER(0xFFFBF0D3, 0xFF8A6200, 0xFF352C12, 0xFFF2C46B),
    GREEN(0xFFE2F3E6, 0xFF237A3B, 0xFF17321F, 0xFF7ED69B),
    TEAL(0xFFDCF1EE, 0xFF0B6E69, 0xFF13332F, 0xFF6FD8CB),
    BLUE(0xFFE1ECFD, 0xFF2457A6, 0xFF172A44, 0xFF8DB8FF),
    PURPLE(0xFFEEE7FD, 0xFF6542B5, 0xFF2B2042, 0xFFC3A6FF),
    PINK(0xFFFDECF2, 0xFFB8245A, 0xFF3A1E2A, 0xFFFF8DAE),
    GRAY(0xFFEEF0F2, 0xFF5E636B, 0xFF24262A, 0xFFA3A7AE);

    fun bg(dark: Boolean): Int = (if (dark) darkBg else lightBg).toInt()
    fun fg(dark: Boolean): Int = (if (dark) darkFg else lightFg).toInt()
}
