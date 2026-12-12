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

    /** 按矩形宽高安全夹紧四角半径，保证任意退化尺寸下永不产生重叠或 NaN。 */
    fun clampRadii(
        width: Float,
        height: Float,
        topLeft: Float,
        topRight: Float,
        bottomRight: Float,
        bottomLeft: Float,
    ): FloatArray {
        val w = width.coerceAtLeast(0f)
        val h = height.coerceAtLeast(0f)
        if (w <= 0f || h <= 0f) return floatArrayOf(0f, 0f, 0f, 0f)
        var tl = topLeft.coerceAtLeast(0f)
        var tr = topRight.coerceAtLeast(0f)
        var br = bottomRight.coerceAtLeast(0f)
        var bl = bottomLeft.coerceAtLeast(0f)
        val topScale = if (tl + tr > w) w / (tl + tr) else 1f
        val botScale = if (bl + br > w) w / (bl + br) else 1f
        val leftScale = if (tl + bl > h) h / (tl + bl) else 1f
        val rightScale = if (tr + br > h) h / (tr + br) else 1f
        val s = min(min(topScale, botScale), min(leftScale, rightScale)).coerceIn(0f, 1f)
        tl *= s
        tr *= s
        br *= s
        bl *= s
        return floatArrayOf(tl, tr, br, bl)
    }

    /** 计算单边允许的平滑起弧外延距离（不超过所在边半长）。 */
    fun smoothExtent(radius: Float, availableHalfSpan: Float): Float {
        if (radius <= 0f || availableHalfSpan <= 0f) return 0f
        return min(radius * SMOOTHING_EXTEND, availableHalfSpan)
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
        val w = rect.width()
        val h = rect.height()
        if (w <= 0f || h <= 0f) return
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
}

/**
 * 宿主端零依赖 G² 连续曲率圆角背景（规范 v2.3.0）：
 * - 使用三次 Bézier 超椭圆路径渲染顺滑过渡圆角，支持统一半径与四角独立半径（如 28dp 顶圆角抽屉）；
 * - Android 13+ 通过 `Outline.setPath` 提供硬件级真 G² 轮廓裁切（配合 `View.clipToOutline = true`），
 *   Android 9–12 自动无缝回退至 `Outline.setRoundRect` 保持稳定硬件裁剪。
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
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    private val strokePaint: Paint? = if (strokeColor != null && strokeWidthPx > 0f) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = strokeColor
            strokeWidth = strokeWidthPx
        }
    } else {
        null
    }

    private val fillPath = Path()
    private val strokePath = Path()
    private val boundsF = RectF()
    private val strokeBoundsF = RectF()
    private var alphaByte = 255

    constructor(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int? = null,
        strokeWidthPx: Float = 0f,
    ) : this(fillColor, radiusPx, radiusPx, radiusPx, radiusPx, strokeColor, strokeWidthPx)

    fun setFillColor(color: Int) {
        if (fillPaint.color != color) {
            fillPaint.color = color
            invalidateSelf()
        }
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        boundsF.set(bounds)
        SmoothCornerMath.buildPath(fillPath, boundsF, topLeftPx, topRightPx, bottomRightPx, bottomLeftPx)
        if (strokePaint != null) {
            val half = strokeWidthPx * 0.5f
            strokeBoundsF.set(
                boundsF.left + half,
                boundsF.top + half,
                (boundsF.right - half).coerceAtLeast(boundsF.left + half),
                (boundsF.bottom - half).coerceAtLeast(boundsF.top + half),
            )
            SmoothCornerMath.buildPath(
                strokePath,
                strokeBoundsF,
                (topLeftPx - half).coerceAtLeast(0f),
                (topRightPx - half).coerceAtLeast(0f),
                (bottomRightPx - half).coerceAtLeast(0f),
                (bottomLeftPx - half).coerceAtLeast(0f),
            )
        }
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        canvas.drawPath(fillPath, fillPaint)
        strokePaint?.let { canvas.drawPath(strokePath, it) }
    }

    override fun setAlpha(alpha: Int) {
        alphaByte = alpha.coerceIn(0, 255)
        fillPaint.alpha = alphaByte
        strokePaint?.alpha = alphaByte
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint?.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java", ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"))
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: Outline) {
        if (bounds.isEmpty) return
        val uniform = topLeftPx == topRightPx && topRightPx == bottomRightPx && bottomRightPx == bottomLeftPx
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !fillPath.isEmpty) {
            outline.setPath(fillPath)
        } else if (uniform) {
            val maxR = min(bounds.width(), bounds.height()) * 0.5f
            outline.setRoundRect(bounds, topLeftPx.coerceIn(0f, maxR))
        } else {
            val maxR = min(bounds.width(), bounds.height()) * 0.5f
            val avgTop = min(topLeftPx, topRightPx).coerceIn(0f, maxR)
            if (bottomLeftPx == 0f && bottomRightPx == 0f && avgTop > 0f) {
                outline.setRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom + avgTop.toInt(), avgTop)
            } else {
                outline.setRoundRect(bounds, avgTop)
            }
        }
        outline.alpha = if (alphaByte >= 255) 1f else alphaByte / 255f
    }
}
