package io.github.wzgrx.clearkit.view

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 壁纸取色派生的对比度安全毛玻璃表面色组（v2.5.0，纯 Kotlin 零 Android 依赖）：
 * 确保暗色表面单通道 ≤ 92、亮色表面单通道 ≥ 170，并保障主/次前景满足 WCAG AA 对比度。
 */
data class HostGlassSurfaceColors(
    val dominantArgb: Int,
    val surfaceArgb: Int,
    val onSurfaceArgb: Int,
    val onSurfaceSecondaryArgb: Int,
    val borderArgb: Int,
    val isDark: Boolean,
)

/**
 * 宿主端纯算法壁纸取色与对比度安全毛玻璃表面生成器（v2.5.0，100% JVM 可单测）：
 * - 内置 256 项线性 sRGB 亮度 LUT（[luminanceOf]）；
 * - 64 桶（4×4×4）RGB 量化直方图提取主色（[extractDominantArgb]），自动跳过极低透明像素；
 * - 去饱和降噪并夹紧表面通道（暗色 ≤ 92、亮色 ≥ 170，默认 `alpha = 216`），杜绝花哨壁纸降低文字可读性。
 */
object HostWallpaperPalette {
    const val DEFAULT_SURFACE_ALPHA = 216
    const val DARK_MAX_CHANNEL = 92
    const val LIGHT_MIN_CHANNEL = 170

    private val srgbLinearLut = DoubleArray(256) { i ->
        val c = i / 255.0
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    /** 通过预计算 LUT 快速查询 ARGB 颜色的相对亮度（0.0 .. 1.0）。 */
    fun luminanceOf(argb: Int): Double {
        val r = srgbLinearLut[(argb ushr 16) and 0xFF]
        val g = srgbLinearLut[(argb ushr 8) and 0xFF]
        val b = srgbLinearLut[argb and 0xFF]
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /**
     * 使用 64 桶（4×4×4）RGB 直方图量化从像素数组提取代表主色；
     * 空数组或全透明数组回退至中性深灰 `#1C1D20`。
     */
    @JvmOverloads
    fun extractDominantArgb(pixels: IntArray, fallbackArgb: Int = 0xFF1C1D20.toInt()): Int {
        if (pixels.isEmpty()) return fallbackArgb or 0xFF000000.toInt()
        val counts = IntArray(64)
        val sumR = LongArray(64)
        val sumG = LongArray(64)
        val sumB = LongArray(64)
        var bestBucket = -1
        var bestCount = 0
        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 32) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val bucket = ((r ushr 6) shl 4) or ((g ushr 6) shl 2) or (b ushr 6)
            val next = counts[bucket] + 1
            counts[bucket] = next
            sumR[bucket] += r.toLong()
            sumG[bucket] += g.toLong()
            sumB[bucket] += b.toLong()
            if (next > bestCount) {
                bestCount = next
                bestBucket = bucket
            }
        }
        if (bestBucket < 0 || bestCount <= 0) return fallbackArgb or 0xFF000000.toInt()
        val r = (sumR[bestBucket] / bestCount).toInt().coerceIn(0, 255)
        val g = (sumG[bestBucket] / bestCount).toInt().coerceIn(0, 255)
        val b = (sumB[bestBucket] / bestCount).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 根据采样主色推导对比度安全的毛玻璃表面与前景组：
     * - [darkOverride] 为 `null` 时按主色亮度自动判定深浅；
     * - 表面色经 45% 中性灰去饱和与极值通道夹紧，保障暗色每通道 ≤ 92、亮色每通道 ≥ 170。
     */
    @JvmOverloads
    fun deriveGlassSurface(
        dominantArgb: Int,
        darkOverride: Boolean? = null,
        surfaceAlpha: Int = DEFAULT_SURFACE_ALPHA,
    ): HostGlassSurfaceColors {
        val opaque = dominantArgb or 0xFF000000.toInt()
        val isDark = darkOverride ?: (luminanceOf(opaque) < 0.38)
        val alpha = surfaceAlpha.coerceIn(140, 255)

        val baseNeutralR = if (isDark) 24 else 245
        val baseNeutralG = if (isDark) 26 else 245
        val baseNeutralB = if (isDark) 30 else 242
        val rawR = (opaque ushr 16) and 0xFF
        val rawG = (opaque ushr 8) and 0xFF
        val rawB = opaque and 0xFF

        // 去饱和降噪：保留 38% 柔和壁纸色相，其余混入中性基底避免刺眼高饱和干扰阅读。
        val mixRatio = 0.38f
        val rMixed = (baseNeutralR + (rawR - baseNeutralR) * mixRatio).roundToInt()
        val gMixed = (baseNeutralG + (rawG - baseNeutralG) * mixRatio).roundToInt()
        val bMixed = (baseNeutralB + (rawB - baseNeutralB) * mixRatio).roundToInt()

        val safeR = if (isDark) rMixed.coerceIn(14, DARK_MAX_CHANNEL) else rMixed.coerceIn(LIGHT_MIN_CHANNEL, 250)
        val safeG = if (isDark) gMixed.coerceIn(14, DARK_MAX_CHANNEL) else gMixed.coerceIn(LIGHT_MIN_CHANNEL, 250)
        val safeB = if (isDark) bMixed.coerceIn(16, DARK_MAX_CHANNEL) else bMixed.coerceIn(LIGHT_MIN_CHANNEL, 248)

        val surfaceRgb = (safeR shl 16) or (safeG shl 8) or safeB
        val opaqueSurface = (0xFF shl 24) or surfaceRgb
        val worstBackdrop = if (isDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val extremeFg = if (isDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val preferredPrimary = if (isDark) 0xFFF4F5F7.toInt() else 0xFF14161A.toInt()
        val preferredSecondary = if (isDark) 0xFFC8CCD4.toInt() else 0xFF474A52.toInt()

        // 在半透明毛玻璃场景下按最不利底层背景（暗表面配纯白底、亮表面配纯黑底）验证 AA 对比度，
        // 若透明度过低导致对比度不足则逐步抬升表面不透明度。
        var effectiveAlpha = alpha
        var worstSurface = compositeOver((effectiveAlpha shl 24) or surfaceRgb, worstBackdrop)
        while (effectiveAlpha < 255 && contrastRatio(preferredPrimary, worstSurface) < 4.5) {
            effectiveAlpha++
            worstSurface = compositeOver((effectiveAlpha shl 24) or surfaceRgb, worstBackdrop)
        }

        val surfaceArgb = (effectiveAlpha shl 24) or surfaceRgb
        val onSurface = ensureMinContrast(
            initialFg = preferredPrimary,
            targetFg = extremeFg,
            worstBg = worstSurface,
            opaqueBg = opaqueSurface,
            minRatio = 4.5,
        )
        val onSecondary = ensureMinContrast(
            initialFg = preferredSecondary,
            targetFg = extremeFg,
            worstBg = worstSurface,
            opaqueBg = opaqueSurface,
            minRatio = 4.5,
        )
        val borderArgb = if (isDark) 0x33FFFFFF else 0x22000000
        return HostGlassSurfaceColors(
            dominantArgb = opaque,
            surfaceArgb = surfaceArgb,
            onSurfaceArgb = onSurface,
            onSurfaceSecondaryArgb = onSecondary,
            borderArgb = borderArgb,
            isDark = isDark,
        )
    }

    /** 计算两个不透明 ARGB 颜色的 WCAG 2.1 对比度（1.0 .. 21.0）。 */
    internal fun contrastRatio(a: Int, b: Int): Double {
        val la = luminanceOf(a)
        val lb = luminanceOf(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** 将半透明前景色 [foregroundArgb] 按标准 SrcOver 合成到不透明底色 [backgroundArgb] 上。 */
    internal fun compositeOver(foregroundArgb: Int, backgroundArgb: Int): Int {
        val alpha = (foregroundArgb ushr 24) and 0xFF
        if (alpha >= 255) return foregroundArgb or 0xFF000000.toInt()
        val inv = 255 - alpha
        val fr = (foregroundArgb ushr 16) and 0xFF
        val fg = (foregroundArgb ushr 8) and 0xFF
        val fb = foregroundArgb and 0xFF
        val br = (backgroundArgb ushr 16) and 0xFF
        val bg = (backgroundArgb ushr 8) and 0xFF
        val bb = backgroundArgb and 0xFF
        val r = (fr * alpha + br * inv + 127) / 255
        val g = (fg * alpha + bg * inv + 127) / 255
        val b = (fb * alpha + bb * inv + 127) / 255
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun ensureMinContrast(
        initialFg: Int,
        targetFg: Int,
        worstBg: Int,
        opaqueBg: Int,
        minRatio: Double,
    ): Int {
        if (contrastRatio(initialFg, worstBg) >= minRatio && contrastRatio(initialFg, opaqueBg) >= minRatio) {
            return initialFg
        }
        val ir = (initialFg ushr 16) and 0xFF
        val ig = (initialFg ushr 8) and 0xFF
        val ib = initialFg and 0xFF
        val tr = (targetFg ushr 16) and 0xFF
        val tg = (targetFg ushr 8) and 0xFF
        val tb = targetFg and 0xFF
        for (step in 1..24) {
            val ratio = step / 24f
            val r = (ir + (tr - ir) * ratio).roundToInt().coerceIn(0, 255)
            val g = (ig + (tg - ig) * ratio).roundToInt().coerceIn(0, 255)
            val b = (ib + (tb - ib) * ratio).roundToInt().coerceIn(0, 255)
            val candidate = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            if (contrastRatio(candidate, worstBg) >= minRatio && contrastRatio(candidate, opaqueBg) >= minRatio) {
                return candidate
            }
        }
        return targetFg
    }

    /** 一步从像素数组推导壁纸毛玻璃色组。 */
    @JvmOverloads
    fun fromPixels(
        pixels: IntArray,
        darkOverride: Boolean? = null,
        surfaceAlpha: Int = DEFAULT_SURFACE_ALPHA,
    ): HostGlassSurfaceColors = deriveGlassSurface(
        dominantArgb = extractDominantArgb(pixels),
        darkOverride = darkOverride,
        surfaceAlpha = surfaceAlpha,
    )
}
