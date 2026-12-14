package io.github.wzgrx.clearkit.view

import kotlin.math.pow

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
    val inverseAccent: Int = ensureViewContrast(accentInk, text, target = if (dark) 0xFF0E1418.toInt() else 0xFFFFFFFF.toInt(), minRatio = 4.5),
    /** v2.3.0 语义前景色、独立信息色与终端/代码表面令牌（全部附带默认值，100% 向后兼容）。 */
    val onOk: Int = if (dark) 0xFF0A2A1A.toInt() else 0xFFFFFFFF.toInt(),
    val info: Int = if (dark) 0xFF6BB1FF.toInt() else 0xFF1B64C2.toInt(),
    val infoSoft: Int = if (dark) 0xFF152940.toInt() else 0xFFE7F0FD.toInt(),
    val onInfoSoft: Int = if (dark) 0xFF9ACBFF.toInt() else 0xFF174A8B.toInt(),
    val codeSurface: Int = if (dark) 0xFF111215.toInt() else 0xFFF3F4F0.toInt(),
    val codeText: Int = if (dark) 0xFFE2E6EC.toInt() else 0xFF1C2026.toInt(),
    val codeBorder: Int = if (dark) 0xFF2B2E35.toInt() else 0xFFDFDFD8.toInt(),
    /** v2.5.0 语义扩展：反色强调前景、搜索命中高亮、状态卡实时圆点、统一预览色板与状态卡色组（全部附带默认值，100% 向后兼容）。 */
    val onInverseAccent: Int = bestOnColor(inverseAccent),
    val highlight: Int = if (dark) 0xFF5C4A12.toInt() else 0xFFFBE7A6.toInt(),
    val heroLiveDotColor: Int = computeViewHeroLiveDotColor(accent, onAccent),
    val preview: ClearViewPreviewPalette = ClearViewPreviewPalette.forTheme(dark),
    val hero: Int = accent,
    val onHero: Int = onAccent,
    val onHeroSecondary: Int = onAccent,
)

/**
 * 宿主端实物/手机界面预览的统一深色媒体舞台与遮罩色板（v2.5.0，与 Compose `ClearPreviewPalette` 1:1 逐色值对齐）。
 */
data class ClearViewPreviewPalette(
    /** 媒体/视频/直播舞台底色（深炭灰）。 */
    val mediaStage: Int = 0xFF1A1B1E.toInt(),
    /** 媒体舞台内的次级浮块底色（如悬浮字幕/进度区）。 */
    val mediaSurface: Int = 0xFF23262A.toInt(),
    /** 媒体舞台上的主文案与高亮前景。 */
    val onMedia: Int = 0xFFFFFFFF.toInt(),
    /** 媒体舞台上的次级标题/说明文字（80% 白）。 */
    val onMediaSecondary: Int = 0xCCFFFFFF.toInt(),
    /** 媒体舞台上的弱化/已划掉文字（50% 白）。 */
    val onMediaMuted: Int = 0x80FFFFFF.toInt(),
    /** 媒体舞台上的可交互悬浮芯片底色（25% 白）。 */
    val overlayChip: Int = 0x40FFFFFF,
    /** 媒体舞台上的已隐藏/划掉悬浮芯片底色（20% 白）。 */
    val overlayChipStruck: Int = 0x33FFFFFF,
    /** 媒体舞台上的纯陪衬上下文芯片底色（10% 白）。 */
    val overlayChipContext: Int = 0x1AFFFFFF,
    /** 媒体舞台上纯陪衬芯片文字（60% 白）。 */
    val onOverlayContext: Int = 0x99FFFFFF.toInt(),
    /** 媒体舞台上的危险/删除标记（高对比淡珊瑚红，满足深底 AA）。 */
    val overlayDanger: Int = 0xFFFFB4AB.toInt(),
    /** 拟真手机壳外框描边色（按浅/深主题自动调校）。 */
    val phoneBezel: Int = 0xFFD4D5D1.toInt(),
    /** 拟真手机壳底部 Home Indicator 颜色。 */
    val homeIndicator: Int = 0xFF8C9098.toInt(),
) {
    companion object {
        val Light = ClearViewPreviewPalette(
            phoneBezel = 0xFFD4D5D1.toInt(),
            homeIndicator = 0xFF8C9098.toInt(),
        )
        val Dark = ClearViewPreviewPalette(
            phoneBezel = 0xFF333539.toInt(),
            homeIndicator = 0xFF6E727A.toInt(),
        )

        fun forTheme(dark: Boolean): ClearViewPreviewPalette = if (dark) Dark else Light
    }
}

/** 计算状态卡实时运行状态圆点颜色（与 Compose `computeHeroLiveDotColor` 1:1 对齐）。 */
internal fun computeViewHeroLiveDotColor(heroArgb: Int, onHeroArgb: Int): Int = when {
    relativeLuminance(heroArgb) > 0.45 -> 0xFF0A5C36.toInt()
    relativeLuminance(onHeroArgb) > 0.5 -> 0xFF86EFAC.toInt()
    else -> onHeroArgb or 0xFF000000.toInt()
}

/**
 * 一个模块的强调色（浅色、深色各一组：`[accent, onAccent, accentSoft, accentInk]`，
 * v2.5.0 兼容追加索引 `[4]=hero, [5]=onHero, [6]=onHeroSecondary`，旧 4 元素数组仍 100% 兼容）。
 */
class ViewAccent(light: IntArray, dark: IntArray) {
    init {
        require(light.size >= 4 && dark.size >= 4) {
            "ViewAccent 浅色与深色数组长度均不得小于 4（light=${light.size}, dark=${dark.size}）"
        }
    }

    private val lightData = light.copyOf()
    private val darkData = dark.copyOf()

    /** 浅色强调色组副本（防御性拷贝，防止外部修改污染全局预设）。 */
    val light: IntArray get() = lightData.copyOf()

    /** 深色强调色组副本（防御性拷贝，防止外部修改污染全局预设）。 */
    val dark: IntArray get() = darkData.copyOf()

    internal fun arrayFor(dark: Boolean): IntArray = if (dark) darkData else lightData

    /** 读取浅/深色状态卡底色（兼容旧 4 元素数组自动回退到主强调色）。 */
    fun hero(dark: Boolean): Int {
        val arr = arrayFor(dark)
        return if (arr.size > 4) arr[4] else arr[0]
    }

    /** 读取浅/深色状态卡主前景色（兼容旧 4 元素数组）。 */
    fun onHero(dark: Boolean): Int {
        val arr = arrayFor(dark)
        return if (arr.size > 5) arr[5] else arr[1]
    }

    /** 读取浅/深色状态卡次级文案色（兼容旧 4 元素数组）。 */
    fun onHeroSecondary(dark: Boolean): Int {
        val arr = arrayFor(dark)
        return if (arr.size > 6) arr[6] else arr[1]
    }

    companion object {
        val Teal = ViewAccent(
            intArrayOf(
                0xFF0B6E69.toInt(), 0xFFFFFFFF.toInt(), 0xFFDCF1EE.toInt(), 0xFF08524E.toInt(),
                0xFF0B6E69.toInt(), 0xFFFFFFFF.toInt(), 0xFFCDEDE9.toInt(),
            ),
            intArrayOf(
                0xFF4FD1C5.toInt(), 0xFF00302C.toInt(), 0xFF1C3B39.toInt(), 0xFF7FE3DA.toInt(),
                0xFF123734.toInt(), 0xFFE9F4F2.toInt(), 0xFFA9CCC7.toInt(),
            ),
        )
        val Rose = ViewAccent(
            intArrayOf(
                0xFFD6336C.toInt(), 0xFFFFFFFF.toInt(), 0xFFFDECF2.toInt(), 0xFFB8245A.toInt(),
                0xFFD6336C.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFDCE7.toInt(),
            ),
            intArrayOf(
                0xFFFF6F98.toInt(), 0xFF3A0A1C.toInt(), 0xFF3A1E2A.toInt(), 0xFFFF8DAE.toInt(),
                0xFF45192A.toInt(), 0xFFFFF0F4.toInt(), 0xFFE9B3C5.toInt(),
            ),
        )
        val Copper = from(0xFFA95728.toInt())

        /**
         * 从任意 ARGB 种子色推导浅色 / 深色强调组（与 Compose 端 `ClearAccent.from` 逐浮点同构）：
         * - 浅色 `accent` 对白底保证 ≥ 3.0:1 非文字对比度；
         * - 深色 `accent` 对 `#18191B` 保证 ≥ 3.0:1，`darkOnHero` 与 `darkOnHeroSecondary` 保证 ≥ 4.5:1；
         * - `accentInk` 在 `surface` 与 `accentSoft` 双底色均 ≥ 4.5:1，覆盖 `#FFFFFF`/`#FFFF00`/`#000000`/`#E0F2FE` 等极端种子。
         */
        fun from(seedArgb: Int): ViewAccent {
            val opaque = FloatRgb.fromArgb(seedArgb or 0xFF000000.toInt())
            val white = FloatRgb.fromArgb(0xFFFFFFFF.toInt())
            val black = FloatRgb.fromArgb(0xFF000000.toInt())
            val darkInkTarget = FloatRgb.fromArgb(0xFF111317.toInt())
            val onDark = FloatRgb.fromArgb(0xFF0E1418.toInt())
            val darkGround = FloatRgb.fromArgb(0xFF0E0F10.toInt())
            val darkSurface = FloatRgb.fromArgb(0xFF18191B.toInt())
            val darkOnHeroLight = FloatRgb.fromArgb(0xFFECEDEE.toInt())

            val lightAccent = ensureRgbContrast(opaque, white, darkInkTarget, minRatio = 3.0)
            val lightOn = bestOnRgb(lightAccent, dark = onDark, light = white)
            val lightSoft = mixRgb(white, lightAccent, 0.12f)
            val lightInk = ensureRgbContrastBoth(
                initial = mixRgb(lightAccent, black, 0.25f),
                bgA = white,
                bgB = lightSoft,
                target = darkInkTarget,
                minRatio = 4.5,
            )
            val lightHeroSecondary = ensureRgbContrast(
                initial = mixRgb(lightOn, lightAccent, 0.20f),
                background = lightAccent,
                target = lightOn,
                minRatio = 4.5,
            )

            val darkAccent = ensureRgbContrast(
                initial = mixRgb(opaque, white, 0.45f),
                background = darkSurface,
                target = white,
                minRatio = 3.0,
            )
            val darkOn = bestOnRgb(darkAccent, dark = onDark, light = white)
            val darkSoft = mixRgb(darkGround, opaque, 0.24f)
            val darkInk = ensureRgbContrastBoth(
                initial = mixRgb(darkAccent, white, 0.30f),
                bgA = darkSurface,
                bgB = darkSoft,
                target = white,
                minRatio = 4.5,
            )
            val darkHero = mixRgb(darkGround, opaque, 0.35f)
            val darkOnHero = bestOnRgb(darkHero, dark = onDark, light = darkOnHeroLight)
            val darkOnHeroSecondary = ensureRgbContrast(
                initial = mixRgb(darkOnHero, darkHero, 0.22f),
                background = darkHero,
                target = darkOnHero,
                minRatio = 4.5,
            )

            return ViewAccent(
                light = intArrayOf(
                    lightAccent.toArgb(), lightOn.toArgb(), lightSoft.toArgb(), lightInk.toArgb(),
                    lightAccent.toArgb(), lightOn.toArgb(), lightHeroSecondary.toArgb(),
                ),
                dark = intArrayOf(
                    darkAccent.toArgb(), darkOn.toArgb(), darkSoft.toArgb(), darkInk.toArgb(),
                    darkHero.toArgb(), darkOnHero.toArgb(), darkOnHeroSecondary.toArgb(),
                ),
            )
        }

        /** 从自定义十六进制强调色（支持 `#RRGGBB` / `RRGGBB` / `#AARRGGBB`）推导强调色，非法或空值回退 [fallback]。 */
        fun fromHex(accentHex: String?, fallback: ViewAccent = Teal): ViewAccent =
            accentHex?.let(::parseViewAccent)?.let(::from) ?: fallback
    }
}

private data class FloatRgb(val r: Float, val g: Float, val b: Float) {
    fun toArgb(): Int {
        val ri = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
        val gi = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
        val bi = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    fun luminance(): Double {
        fun lin(c: Float): Double {
            val d = c.toDouble()
            return if (d <= 0.04045) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return (0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)).toFloat().toDouble()
    }

    companion object {
        fun fromArgb(argb: Int): FloatRgb = FloatRgb(
            r = ((argb ushr 16) and 0xFF) / 255f,
            g = ((argb ushr 8) and 0xFF) / 255f,
            b = (argb and 0xFF) / 255f,
        )
    }
}

private fun rgbContrastRatio(a: FloatRgb, b: FloatRgb): Double {
    val la = a.luminance() + 0.05
    val lb = b.luminance() + 0.05
    return if (la >= lb) la / lb else lb / la
}

// 与 Compose `Color(r, g, b, 1f)` 的 sRGB 8-bit 打包完全一致，确保 24 步对比度迭代逐位对齐
private fun mixRgb(a: FloatRgb, b: FloatRgb, t: Float): FloatRgb =
    FloatRgb.fromArgb(FloatRgb(a.r + (b.r - a.r) * t, a.g + (b.g - a.g) * t, a.b + (b.b - a.b) * t).toArgb())

private val PURE_WHITE_RGB = FloatRgb(1f, 1f, 1f)
private val PURE_BLACK_RGB = FloatRgb(0f, 0f, 0f)
private val ACCENT_HEX_PATTERN = Regex("^(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

private fun bestOnRgb(bg: FloatRgb, dark: FloatRgb, light: FloatRgb): FloatRgb {
    val preferred = if (rgbContrastRatio(light, bg) >= rgbContrastRatio(dark, bg)) light else dark
    var best = preferred
    var bestRatio = rgbContrastRatio(preferred, bg)
    if (bestRatio >= 4.5) return preferred
    val whiteRatio = rgbContrastRatio(PURE_WHITE_RGB, bg)
    if (whiteRatio > bestRatio) {
        best = PURE_WHITE_RGB
        bestRatio = whiteRatio
    }
    val blackRatio = rgbContrastRatio(PURE_BLACK_RGB, bg)
    if (blackRatio > bestRatio) {
        best = PURE_BLACK_RGB
    }
    return best
}

private fun ensureRgbContrast(initial: FloatRgb, background: FloatRgb, target: FloatRgb, minRatio: Double): FloatRgb {
    var cur = initial
    if (rgbContrastRatio(cur, background) >= minRatio) return cur
    for (step in 1..24) {
        cur = mixRgb(initial, target, step / 24f)
        if (rgbContrastRatio(cur, background) >= minRatio) return cur
    }
    val curRatio = rgbContrastRatio(cur, background)
    val whiteRatio = rgbContrastRatio(PURE_WHITE_RGB, background)
    val blackRatio = rgbContrastRatio(PURE_BLACK_RGB, background)
    val fallback = if (whiteRatio >= blackRatio) PURE_WHITE_RGB else PURE_BLACK_RGB
    val fallbackRatio = if (whiteRatio >= blackRatio) whiteRatio else blackRatio
    return if (fallbackRatio > curRatio) fallback else cur
}

private fun ensureRgbContrastBoth(
    initial: FloatRgb,
    bgA: FloatRgb,
    bgB: FloatRgb,
    target: FloatRgb,
    minRatio: Double,
): FloatRgb {
    var cur = initial
    if (rgbContrastRatio(cur, bgA) >= minRatio && rgbContrastRatio(cur, bgB) >= minRatio) return cur
    for (step in 1..24) {
        cur = mixRgb(initial, target, step / 24f)
        if (rgbContrastRatio(cur, bgA) >= minRatio && rgbContrastRatio(cur, bgB) >= minRatio) return cur
    }
    val curMin = minOf(rgbContrastRatio(cur, bgA), rgbContrastRatio(cur, bgB))
    val whiteMin = minOf(rgbContrastRatio(PURE_WHITE_RGB, bgA), rgbContrastRatio(PURE_WHITE_RGB, bgB))
    val blackMin = minOf(rgbContrastRatio(PURE_BLACK_RGB, bgA), rgbContrastRatio(PURE_BLACK_RGB, bgB))
    val fallback = if (whiteMin >= blackMin) PURE_WHITE_RGB else PURE_BLACK_RGB
    val fallbackMin = if (whiteMin >= blackMin) whiteMin else blackMin
    return if (fallbackMin > curMin) fallback else cur
}

/** 强调色 `RRGGBB` / `AARRGGBB`（可带 `#`）→ 不透明 ARGB 整数；空或格式非法（含正负号）返回 null。 */
fun parseViewAccent(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (!ACCENT_HEX_PATTERN.matches(hex)) return null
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
 * 为给定不透明背景色 [bgArgb] 选择对比度更高的前景色（默认在深墨 `#0E1418` 与纯白 `#FFFFFF` 间自动择优；
 * 若两者对比度均不足 4.5:1，自动加入纯白 `#FFFFFF` / 纯黑 `#000000` 兜底取最大对比度）。
 */
fun bestOnColor(
    bgArgb: Int,
    darkArgb: Int = 0xFF0E1418.toInt(),
    lightArgb: Int = 0xFFFFFFFF.toInt(),
): Int {
    val opaqueBg = bgArgb or 0xFF000000.toInt()
    val opaqueLight = lightArgb or 0xFF000000.toInt()
    val opaqueDark = darkArgb or 0xFF000000.toInt()
    val preferred = if (viewContrastRatio(opaqueLight, opaqueBg) >= viewContrastRatio(opaqueDark, opaqueBg)) {
        opaqueLight
    } else {
        opaqueDark
    }
    var best = preferred
    var bestRatio = viewContrastRatio(preferred, opaqueBg)
    if (bestRatio >= 4.5) return preferred
    val white = 0xFFFFFFFF.toInt()
    val whiteRatio = viewContrastRatio(white, opaqueBg)
    if (whiteRatio > bestRatio) {
        best = white
        bestRatio = whiteRatio
    }
    val black = 0xFF000000.toInt()
    val blackRatio = viewContrastRatio(black, opaqueBg)
    if (blackRatio > bestRatio) {
        best = black
    }
    return best
}

private fun relativeLuminance(argb: Int): Double = FloatRgb.fromArgb(argb or 0xFF000000.toInt()).luminance()

private fun ensureViewContrast(initial: Int, background: Int, target: Int, minRatio: Double = 4.5): Int =
    ensureRgbContrast(
        initial = FloatRgb.fromArgb(initial or 0xFF000000.toInt()),
        background = FloatRgb.fromArgb(background or 0xFF000000.toInt()),
        target = FloatRgb.fromArgb(target or 0xFF000000.toInt()),
        minRatio = minRatio,
    ).toArgb()

@JvmOverloads
fun clearViewColors(accent: ViewAccent, dark: Boolean, highContrast: Boolean = false): ClearViewColors {
    val a = accent.arrayFor(dark)
    val opp = accent.arrayFor(!dark)
    val minRatio = if (highContrast) 7.0 else 4.5
    val heroColor = accent.hero(dark)
    val onHeroColor = accent.onHero(dark)
    val onHeroSecondaryColor = accent.onHeroSecondary(dark)
    val effectiveOnHero = if (highContrast) {
        val p = bestOnColor(heroColor, darkArgb = 0xFF000000.toInt(), lightArgb = 0xFFFFFFFF.toInt())
        if (viewContrastRatio(p, heroColor) > viewContrastRatio(onHeroColor, heroColor)) p else onHeroColor
    } else {
        onHeroColor
    }
    val effectiveOnHeroSecondary = if (highContrast) {
        ensureViewContrast(onHeroSecondaryColor, heroColor, effectiveOnHero, minRatio = 7.0)
    } else {
        onHeroSecondaryColor
    }
    val heroLiveDot = computeViewHeroLiveDotColor(heroColor, effectiveOnHero)
    return if (dark) {
        val inverseBg = 0xFFECEDEE.toInt()
        val surface = 0xFF18191B.toInt()
        val accentInk = if (highContrast) {
            ensureRgbContrastBoth(
                initial = FloatRgb.fromArgb(a[3]),
                bgA = FloatRgb.fromArgb(surface),
                bgB = FloatRgb.fromArgb(a[2]),
                target = FloatRgb.fromArgb(0xFFFFFFFF.toInt()),
                minRatio = 7.0,
            ).toArgb()
        } else {
            a[3]
        }
        val invAccent = ensureRgbContrast(
            initial = FloatRgb.fromArgb(opp[3]),
            background = FloatRgb.fromArgb(inverseBg),
            target = FloatRgb.fromArgb(0xFF0E1418.toInt()),
            minRatio = minRatio,
        ).toArgb()
        ClearViewColors(
            accent = a[0], onAccent = a[1], accentSoft = a[2], accentInk = accentInk,
            ground = if (highContrast) 0xFF050607.toInt() else 0xFF0E0F10.toInt(),
            surface = surface,
            muted = if (highContrast) 0xFF282A2E.toInt() else 0xFF232427.toInt(),
            text = if (highContrast) 0xFFFFFFFF.toInt() else 0xFFECEDEE.toInt(),
            textSecondary = if (highContrast) 0xFFD2D5DC.toInt() else 0xFFA2A5AB.toInt(),
            textTertiary = if (highContrast) 0xFFB5B9C2.toInt() else 0xFF8C9098.toInt(),
            textDisabled = 0xFF5A5D63.toInt(),
            line = if (highContrast) 0xFF4A4D55.toInt() else 0xFF2A2B2F.toInt(),
            seg = 0xFF232427.toInt(), segOn = 0xFF37393D.toInt(),
            outline = if (highContrast) 0xFFB0B4BC.toInt() else 0xFF8A8D93.toInt(),
            switchOff = if (highContrast) 0xFF52555C.toInt() else 0xFF3A3C40.toInt(),
            chipBorder = if (highContrast) 0xFF5C6068.toInt() else 0xFF333539.toInt(),
            ok = 0xFF5CC994.toInt(), okSoft = 0xFF15301F.toInt(), warn = 0xFFF0B456.toInt(), warnSoft = 0xFF32270F.toInt(), onWarnSoft = 0xFFF5D597.toInt(),
            danger = 0xFFFF8A7E.toInt(), dangerSoft = 0xFF381A17.toInt(), onDangerSoft = 0xFFFFB3A8.toInt(),
            scrim = 0x99000000.toInt(), handle = 0xFF3A3C40.toInt(), pressed = 0xFF26272B.toInt(), dark = true,
            onOkSoft = 0xFF8BE5B7.toInt(), onWarn = 0xFF2A1E00.toInt(), onDanger = 0xFF3A0A08.toInt(),
            recessed = 0xFF131416.toInt(), surfaceElevated = 0xFF1F2024.toInt(),
            fieldBorder = if (highContrast) 0xFF6B6F78.toInt() else 0xFF3C3E44.toInt(),
            inverseSurface = inverseBg, onInverseSurface = surface, inverseAccent = invAccent,
            onOk = 0xFF0A2A1A.toInt(),
            info = 0xFF6BB1FF.toInt(), infoSoft = 0xFF152940.toInt(), onInfoSoft = 0xFF9ACBFF.toInt(),
            codeSurface = 0xFF111215.toInt(), codeText = 0xFFE2E6EC.toInt(),
            codeBorder = if (highContrast) 0xFF4A4D55.toInt() else 0xFF2B2E35.toInt(),
            onInverseAccent = bestOnColor(invAccent),
            highlight = 0xFF5C4A12.toInt(),
            heroLiveDotColor = heroLiveDot,
            preview = ClearViewPreviewPalette.Dark,
            hero = heroColor,
            onHero = effectiveOnHero,
            onHeroSecondary = effectiveOnHeroSecondary,
        )
    } else {
        val inverseBg = 0xFF16171A.toInt()
        val surface = 0xFFFFFFFF.toInt()
        val accentInk = if (highContrast) {
            ensureRgbContrastBoth(
                initial = FloatRgb.fromArgb(a[3]),
                bgA = FloatRgb.fromArgb(surface),
                bgB = FloatRgb.fromArgb(a[2]),
                target = FloatRgb.fromArgb(0xFF0B0D10.toInt()),
                minRatio = 7.0,
            ).toArgb()
        } else {
            a[3]
        }
        val invAccent = ensureRgbContrast(
            initial = FloatRgb.fromArgb(opp[3]),
            background = FloatRgb.fromArgb(inverseBg),
            target = FloatRgb.fromArgb(0xFFFFFFFF.toInt()),
            minRatio = minRatio,
        ).toArgb()
        ClearViewColors(
            accent = a[0], onAccent = a[1], accentSoft = a[2], accentInk = accentInk,
            ground = if (highContrast) 0xFFEEEEEC.toInt() else 0xFFF6F6F3.toInt(),
            surface = surface,
            muted = if (highContrast) 0xFFE5E5E0.toInt() else 0xFFEFEFEB.toInt(),
            text = if (highContrast) 0xFF0A0B0D.toInt() else 0xFF16171A.toInt(),
            textSecondary = if (highContrast) 0xFF32353B.toInt() else 0xFF5C5F66.toInt(),
            textTertiary = if (highContrast) 0xFF44474F.toInt() else 0xFF676A71.toInt(),
            textDisabled = 0xFFB0B2B6.toInt(),
            line = if (highContrast) 0xFFB8B9B2.toInt() else 0xFFE8E8E3.toInt(),
            seg = 0xFFEFEFEB.toInt(), segOn = 0xFFFFFFFF.toInt(),
            outline = if (highContrast) 0xFF4C4F55.toInt() else 0xFF74777D.toInt(),
            switchOff = if (highContrast) 0xFFAEB0AA.toInt() else 0xFFD4D5D1.toInt(),
            chipBorder = if (highContrast) 0xFF9A9C96.toInt() else 0xFFDADAD5.toInt(),
            ok = 0xFF1F7A4D.toInt(), okSoft = 0xFFE4F2EA.toInt(), warn = 0xFF9A5A00.toInt(), warnSoft = 0xFFFAF0DC.toInt(), onWarnSoft = 0xFF5A3B00.toInt(),
            danger = 0xFFC2362B.toInt(), dangerSoft = 0xFFFBE9E6.toInt(), onDangerSoft = 0xFF8A1F14.toInt(),
            scrim = 0x59101112, handle = 0xFFD4D5D1.toInt(), pressed = 0xFFE7E7E2.toInt(), dark = false,
            onOkSoft = 0xFF145937.toInt(), onWarn = 0xFFFFFFFF.toInt(), onDanger = 0xFFFFFFFF.toInt(),
            recessed = 0xFFF1F1ED.toInt(), surfaceElevated = surface,
            fieldBorder = if (highContrast) 0xFF7D7F7A.toInt() else 0xFFC8C9C4.toInt(),
            inverseSurface = inverseBg, onInverseSurface = surface, inverseAccent = invAccent,
            onOk = 0xFFFFFFFF.toInt(),
            info = 0xFF1B64C2.toInt(), infoSoft = 0xFFE7F0FD.toInt(), onInfoSoft = 0xFF174A8B.toInt(),
            codeSurface = 0xFFF3F4F0.toInt(), codeText = 0xFF1C2026.toInt(),
            codeBorder = if (highContrast) 0xFFB8B9B2.toInt() else 0xFFDFDFD8.toInt(),
            onInverseAccent = bestOnColor(invAccent),
            highlight = 0xFFFBE7A6.toInt(),
            heroLiveDotColor = heroLiveDot,
            preview = ClearViewPreviewPalette.Light,
            hero = heroColor,
            onHero = effectiveOnHero,
            onHeroSecondary = effectiveOnHeroSecondary,
        )
    }
}

/**
 * 便捷工厂：按自定义十六进制强调色 [accentHex]（支持 `#RRGGBB`/`RRGGBB`，为空或非法时回退 [fallback]，默认 [ViewAccent.Teal]）
 * 与深浅色状态生成与 Compose `ClearColors` 100% 同源的 [ClearViewColors]。
 */
@JvmOverloads
fun clearViewColors(
    accentHex: String?,
    dark: Boolean,
    fallback: ViewAccent = ViewAccent.Teal,
    highContrast: Boolean = false,
): ClearViewColors = clearViewColors(ViewAccent.fromHex(accentHex, fallback), dark, highContrast)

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

/** 字号（sp，规范 v2.3，与 Compose `ClearType` 全面对齐，严禁低于 11sp）。 */
object ViewType {
    const val DISPLAY = 46f
    const val PAGE_TITLE = 26f
    const val TITLE = 20f
    const val SECTION = 17f
    const val ITEM_STRONG = 16f
    const val ITEM = 15f
    const val BODY = 14f
    const val LABEL = 13f
    const val CAPTION = 12f
    const val SMALL = 11f
    const val MICRO = 11f
    const val MONO = 13f
    const val MONO_CAPTION = 12f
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
