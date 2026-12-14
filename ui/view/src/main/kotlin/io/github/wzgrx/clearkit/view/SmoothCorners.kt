package io.github.wzgrx.clearkit.view

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import kotlin.math.min

/**
 * 宿主端零依赖 G² 连续曲率圆角几何纯函数（可 JVM 单测）：
 * 借鉴 HyperOS / iOS 连续超椭圆曲线，将直边向圆角过渡段外延约 `1.28×` 半径并以三次 Bézier 平滑衔接，
 * 在不引入任何第三方库前提下与 Compose 端 `kyant-shapes` G² 圆角保持视觉同源。
 */
object SmoothCornerMath {
    /** 连续曲率平滑外延系数（超出普通圆弧切点，消除二阶曲率突变）。 */
    const val SMOOTHING_EXTEND = 1.28f

    /** 三次 Bézier 逼近圆弧并向超椭圆微调的张力系数。 */
    const val HANDLE_RATIO = 0.58f

    /** 按矩形宽高安全夹紧四角半径，保证任意退化尺寸、NaN 或无穷输入下永不产生重叠或 NaN。 */
    fun clampRadii(
        width: Float,
        height: Float,
        topLeft: Float,
        topRight: Float,
        bottomRight: Float,
        bottomLeft: Float,
    ): FloatArray {
        val w = if (width.isFinite()) width.coerceAtLeast(0f) else 0f
        val h = if (height.isFinite()) height.coerceAtLeast(0f) else 0f
        if (w <= 0f || h <= 0f) return floatArrayOf(0f, 0f, 0f, 0f)
        val maxCorner = min(w, h)
        var tl = if (topLeft.isFinite()) topLeft.coerceIn(0f, maxCorner) else 0f
        var tr = if (topRight.isFinite()) topRight.coerceIn(0f, maxCorner) else 0f
        var br = if (bottomRight.isFinite()) bottomRight.coerceIn(0f, maxCorner) else 0f
        var bl = if (bottomLeft.isFinite()) bottomLeft.coerceIn(0f, maxCorner) else 0f
        val topSum = tl.toDouble() + tr.toDouble()
        val botSum = bl.toDouble() + br.toDouble()
        val leftSum = tl.toDouble() + bl.toDouble()
        val rightSum = tr.toDouble() + br.toDouble()
        val topScale = if (topSum > w.toDouble()) w.toDouble() / topSum else 1.0
        val botScale = if (botSum > w.toDouble()) w.toDouble() / botSum else 1.0
        val leftScale = if (leftSum > h.toDouble()) h.toDouble() / leftSum else 1.0
        val rightScale = if (rightSum > h.toDouble()) h.toDouble() / rightSum else 1.0
        val s = min(min(topScale, botScale), min(leftScale, rightScale)).coerceIn(0.0, 1.0).toFloat()
        tl *= s
        tr *= s
        br *= s
        bl *= s
        return floatArrayOf(tl, tr, br, bl)
    }

    /** 计算单边允许的平滑起弧外延距离（不超过所在边半长，防御 NaN 与无穷值）。 */
    fun smoothExtent(radius: Float, availableHalfSpan: Float): Float {
        val safeRadius = if (radius.isFinite()) radius else 0f
        val safeHalf = if (availableHalfSpan.isFinite()) availableHalfSpan else 0f
        if (safeRadius <= 0f || safeHalf <= 0f) return 0f
        val extended = (safeRadius.toDouble() * SMOOTHING_EXTEND.toDouble())
            .coerceAtMost(safeHalf.toDouble())
            .toFloat()
        return if (extended.isFinite()) extended.coerceAtLeast(0f) else safeHalf
    }

    /** 将 G² 连续曲率圆角矩形写入目标 [Path]。 */
    fun buildPath(
        out: Path,
        rect: RectF,
        topLeft: Float,
        topRight: Float,
        bottomRight: Float,
        bottomLeft: Float,
    ) {
        out.reset()
        if (!rect.left.isFinite() || !rect.top.isFinite() || !rect.right.isFinite() || !rect.bottom.isFinite()) {
            return
        }
        val w = rect.width()
        val h = rect.height()
        if (!w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f) return
        val r = clampRadii(w, h, topLeft, topRight, bottomRight, bottomLeft)
        val tl = r[0]
        val tr = r[1]
        val br = r[2]
        val bl = r[3]

        val l = rect.left
        val t = rect.top
        val ri = rect.right
        val b = rect.bottom
        val halfW = w * 0.5f
        val halfH = h * 0.5f

        val tlX = smoothExtent(tl, halfW)
        val tlY = smoothExtent(tl, halfH)
        val trX = smoothExtent(tr, halfW)
        val trY = smoothExtent(tr, halfH)
        val brX = smoothExtent(br, halfW)
        val brY = smoothExtent(br, halfH)
        val blX = smoothExtent(bl, halfW)
        val blY = smoothExtent(bl, halfH)

        out.moveTo(l + tlX, t)
        out.lineTo(ri - trX, t)
        if (tr > 0f) {
            out.cubicTo(
                ri - trX * (1f - HANDLE_RATIO), t,
                ri, t + trY * (1f - HANDLE_RATIO),
                ri, t + trY,
            )
        }
        out.lineTo(ri, b - brY)
        if (br > 0f) {
            out.cubicTo(
                ri, b - brY * (1f - HANDLE_RATIO),
                ri - brX * (1f - HANDLE_RATIO), b,
                ri - brX, b,
            )
        }
        out.lineTo(l + blX, b)
        if (bl > 0f) {
            out.cubicTo(
                l + blX * (1f - HANDLE_RATIO), b,
                l, b - blY * (1f - HANDLE_RATIO),
                l, b - blY,
            )
        }
        out.lineTo(l, t + tlY)
        if (tl > 0f) {
            out.cubicTo(
                l, t + tlY * (1f - HANDLE_RATIO),
                l + tlX * (1f - HANDLE_RATIO), t,
                l + tlX, t,
            )
        }
        out.close()
    }

    /**
     * 计算 API 28–32 硬件裁剪回退轮廓参数 `[left, top, right, bottom, radius]`（100% JVM 可单测）：
     * 完整支持统一圆角、仅顶圆角与仅底圆角偏移，避免仅底圆角退化为直角。
     */
    internal fun computeCompatOutline(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        topLeft: Float,
        topRight: Float,
        bottomRight: Float,
        bottomLeft: Float,
    ): FloatArray {
        val width = (right - left).coerceAtLeast(0)
        val height = (bottom - top).coerceAtLeast(0)
        val maxR = min(width, height) * 0.5f
        val tl = if (topLeft.isFinite()) topLeft.coerceAtLeast(0f) else 0f
        val tr = if (topRight.isFinite()) topRight.coerceAtLeast(0f) else 0f
        val br = if (bottomRight.isFinite()) bottomRight.coerceAtLeast(0f) else 0f
        val bl = if (bottomLeft.isFinite()) bottomLeft.coerceAtLeast(0f) else 0f
        val uniform = tl == tr && tr == br && br == bl
        if (uniform) {
            return floatArrayOf(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), tl.coerceIn(0f, maxR))
        }
        val avgTop = min(tl, tr).coerceIn(0f, maxR)
        val avgBot = min(bl, br).coerceIn(0f, maxR)
        return when {
            bl == 0f && br == 0f && avgTop > 0f -> {
                floatArrayOf(left.toFloat(), top.toFloat(), right.toFloat(), (bottom + avgTop.toInt()).toFloat(), avgTop)
            }
            tl == 0f && tr == 0f && avgBot > 0f -> {
                floatArrayOf(left.toFloat(), (top - avgBot.toInt()).toFloat(), right.toFloat(), bottom.toFloat(), avgBot)
            }
            else -> {
                val fallbackR = maxOf(avgTop, avgBot)
                floatArrayOf(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), fallbackR)
            }
        }
    }
}

/**
 * 宿主端零依赖 G² 连续曲率圆角背景（规范 v2.3.0）：
 * - 使用三次 Bézier 超椭圆路径渲染顺滑过渡圆角，支持统一半径与四角独立半径（如 28dp 顶圆角抽屉）；
 * - Android 13+ 通过 `Outline.setPath` 提供硬件级真 G² 轮廓裁切（配合 `View.clipToOutline = true`），
 *   Android 9–12 自动无缝回退至 `Outline.setRoundRect` 保持稳定硬件裁剪（含仅顶/仅底圆角）。
 */
class SmoothRoundRectDrawable(
    fillColor: Int,
    private val topLeftPx: Float,
    private val topRightPx: Float = topLeftPx,
    private val bottomRightPx: Float = topLeftPx,
    private val bottomLeftPx: Float = topLeftPx,
    strokeColor: Int? = null,
    private val strokeWidthPx: Float = 0f,
) : Drawable() {
    private val safeStrokeWidthPx: Float = if (strokeWidthPx.isFinite()) strokeWidthPx.coerceAtLeast(0f) else 0f
    private var baseFillColor: Int = fillColor
    private var baseFillAlpha: Int = (fillColor ushr 24) and 0xFF
    private val baseStrokeAlpha: Int = if (strokeColor != null && safeStrokeWidthPx > 0f) (strokeColor ushr 24) and 0xFF else 0

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    private val strokePaint: Paint? = if (strokeColor != null && safeStrokeWidthPx > 0f) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = strokeColor
            strokeWidth = safeStrokeWidthPx
        }
    } else {
        null
    }

    private val fillPath = Path()
    private val strokePath = Path()
    private val boundsF = RectF()
    private val strokeBoundsF = RectF()
    private var alphaByte = 255
    private var autoMirrored = false
    private var hasLayoutDirUpdate = false
    private var lastLayoutDirection = View.LAYOUT_DIRECTION_LTR

    constructor(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int? = null,
        strokeWidthPx: Float = 0f,
    ) : this(fillColor, radiusPx, radiusPx, radiusPx, radiusPx, strokeColor, strokeWidthPx)

    init {
        applyPaintAlphas()
    }

    fun setFillColor(color: Int) {
        if (baseFillColor != color) {
            baseFillColor = color
            baseFillAlpha = (color ushr 24) and 0xFF
            fillPaint.color = color
            applyPaintAlphas()
            invalidateSelf()
        }
    }

    override fun setAutoMirrored(mirrored: Boolean) {
        if (autoMirrored != mirrored) {
            autoMirrored = mirrored
            rebuildPaths()
            invalidateSelf()
        }
    }

    override fun isAutoMirrored(): Boolean = autoMirrored

    override fun onLayoutDirectionChanged(layoutDirection: Int): Boolean {
        hasLayoutDirUpdate = true
        lastLayoutDirection = layoutDirection
        if (!autoMirrored) return false
        if (topLeftPx == topRightPx && bottomLeftPx == bottomRightPx) return false
        rebuildPaths()
        invalidateSelf()
        return true
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        boundsF.set(bounds)
        rebuildPaths()
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        canvas.drawPath(fillPath, fillPaint)
        strokePaint?.let { canvas.drawPath(strokePath, it) }
    }

    override fun setAlpha(alpha: Int) {
        val clamped = alpha.coerceIn(0, 255)
        if (alphaByte != clamped) {
            alphaByte = clamped
            applyPaintAlphas()
            invalidateSelf()
        }
    }

    override fun getAlpha(): Int = alphaByte

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint?.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java", ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"))
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: Outline) {
        if (bounds.isEmpty) return
        val r = resolvedCornerRadii()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !fillPath.isEmpty) {
            outline.setPath(fillPath)
        } else {
            val spec = SmoothCornerMath.computeCompatOutline(
                left = bounds.left,
                top = bounds.top,
                right = bounds.right,
                bottom = bounds.bottom,
                topLeft = r[0],
                topRight = r[1],
                bottomRight = r[2],
                bottomLeft = r[3],
            )
            outline.setRoundRect(
                spec[0].toInt(),
                spec[1].toInt(),
                spec[2].toInt(),
                spec[3].toInt(),
                spec[4],
            )
        }
        val effectiveFillAlpha = effectiveFillAlpha()
        outline.alpha = if (effectiveFillAlpha >= 255) 1f else effectiveFillAlpha / 255f
    }

    internal fun effectiveFillAlpha(): Int = (baseFillAlpha * alphaByte + 127) / 255

    internal fun effectiveStrokeAlpha(): Int =
        if (strokePaint != null) (baseStrokeAlpha * alphaByte + 127) / 255 else 0

    internal fun resolvedCornerRadii(): FloatArray {
        val dir = if (hasLayoutDirUpdate) lastLayoutDirection else layoutDirection
        val mirror = autoMirrored && dir == View.LAYOUT_DIRECTION_RTL
        return if (mirror) {
            floatArrayOf(topRightPx, topLeftPx, bottomLeftPx, bottomRightPx)
        } else {
            floatArrayOf(topLeftPx, topRightPx, bottomRightPx, bottomLeftPx)
        }
    }

    private fun applyPaintAlphas() {
        fillPaint.alpha = effectiveFillAlpha()
        strokePaint?.alpha = effectiveStrokeAlpha()
    }

    private fun rebuildPaths() {
        if (boundsF.width() <= 0f || boundsF.height() <= 0f) {
            fillPath.reset()
            strokePath.reset()
            return
        }
        val r = resolvedCornerRadii()
        val tl = r[0]
        val tr = r[1]
        val br = r[2]
        val bl = r[3]
        SmoothCornerMath.buildPath(fillPath, boundsF, tl, tr, br, bl)
        if (strokePaint != null) {
            val half = safeStrokeWidthPx * 0.5f
            strokeBoundsF.set(
                boundsF.left + half,
                boundsF.top + half,
                (boundsF.right - half).coerceAtLeast(boundsF.left + half),
                (boundsF.bottom - half).coerceAtLeast(boundsF.top + half),
            )
            SmoothCornerMath.buildPath(
                strokePath,
                strokeBoundsF,
                (if (tl.isFinite()) tl - half else 0f).coerceAtLeast(0f),
                (if (tr.isFinite()) tr - half else 0f).coerceAtLeast(0f),
                (if (br.isFinite()) br - half else 0f).coerceAtLeast(0f),
                (if (bl.isFinite()) bl - half else 0f).coerceAtLeast(0f),
            )
        }
    }
}
