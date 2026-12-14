package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 宿主进程零资源纯 `Canvas`/`Path` 24×24 圆头矢量图标枚举（v2.5.0）：
 * 彻底取代 `"⌕"`、`"✕"`、`"›"`、`"✓"`、`"↙"`、`"↘"` 等在定制 ROM 与宿主改字后易变豆腐块的 Unicode 字符。
 */
enum class HostIcon(val autoMirror: Boolean = false) {
    Search,
    Close,
    Back(autoMirror = true),
    Chevron(autoMirror = true),
    Check,
    Alert,
    Info,
    Copy,
    Refresh,
    Settings,
    Eye,
    Undo(autoMirror = true),
    ResizeLeft,
    ResizeRight,
    GridDots,
    Plus,
    Minus,
    Lock,
    Trash,
    Sparkle,
}

/** 宿主矢量图标几何原语（24×24 视口坐标，100% JVM 可单测）。 */
internal sealed class HostIconPrimitive {
    data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : HostIconPrimitive()
    data class Polyline(val points: FloatArray, val closed: Boolean = false) : HostIconPrimitive()
    data class Circle(val cx: Float, val cy: Float, val r: Float, val filled: Boolean = false) : HostIconPrimitive()
    data class RoundRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val rx: Float,
        val filled: Boolean = false,
    ) : HostIconPrimitive()
    data class Arc(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val startAngle: Float,
        val sweepAngle: Float,
    ) : HostIconPrimitive()
}

/**
 * 宿主进程零依赖纯 `Canvas` 矢量图标工厂（v2.5.0）：
 * 统一 24×24 视口与 2dp 圆头线宽，与 Compose `ClearIcons` 线条语言保持同源。
 */
object HostIcons {
    const val VIEWPORT_SIZE = 24f

    /** 创建可直接用于 `View.background` / `TextView.setCompoundDrawables` 的矢量 Drawable。 */
    @JvmOverloads
    fun drawable(
        icon: HostIcon,
        tintColor: Int,
        density: Float = 1f,
        strokeWidthDp: Float = 2f,
    ): HostVectorDrawable = HostVectorDrawable(
        icon = icon,
        tintColor = tintColor,
        strokeWidthDp = strokeWidthDp,
        density = density,
    )

    /** 创建宿主端矢量图标 View（默认 20dp，支持 RTL 自动镜像）。 */
    @JvmOverloads
    fun view(
        context: Context,
        icon: HostIcon,
        tintColor: Int,
        sizeDp: Int = 20,
        strokeWidthDp: Float = 2f,
    ): HostIconView = HostIconView(
        context = context,
        icon = icon,
        tintColor = tintColor,
        sizeDp = sizeDp,
        strokeWidthDp = strokeWidthDp,
    )

    private val primitiveCache: Array<List<HostIconPrimitive>> =
        Array(HostIcon.entries.size) { index -> buildPrimitives(HostIcon.entries[index]) }

    /** 校验指定图标是否具备非空几何原语（便于纯 JVM 单测全量覆盖）。 */
    fun primitiveCount(icon: HostIcon): Int = primitivesOf(icon).size

    internal fun primitivesOf(icon: HostIcon): List<HostIconPrimitive> = primitiveCache[icon.ordinal]

    private fun buildPrimitives(icon: HostIcon): List<HostIconPrimitive> = when (icon) {
        HostIcon.Search -> listOf(
            HostIconPrimitive.Circle(10.5f, 10.5f, 6.5f),
            HostIconPrimitive.Line(15.4f, 15.4f, 20.5f, 20.5f),
        )
        HostIcon.Close -> listOf(
            HostIconPrimitive.Line(6f, 6f, 18f, 18f),
            HostIconPrimitive.Line(18f, 6f, 6f, 18f),
        )
        HostIcon.Back -> listOf(
            HostIconPrimitive.Line(19f, 12f, 5.5f, 12f),
            HostIconPrimitive.Polyline(floatArrayOf(11.5f, 6f, 5.5f, 12f, 11.5f, 18f)),
        )
        HostIcon.Chevron -> listOf(
            HostIconPrimitive.Polyline(floatArrayOf(9f, 6f, 15f, 12f, 9f, 18f)),
        )
        HostIcon.Check -> listOf(
            HostIconPrimitive.Polyline(floatArrayOf(5f, 12.5f, 10f, 17.5f, 19f, 7f)),
        )
        HostIcon.Alert -> listOf(
            HostIconPrimitive.Circle(12f, 12f, 9f),
            HostIconPrimitive.Line(12f, 7.5f, 12f, 13f),
            HostIconPrimitive.Circle(12f, 16.5f, 1.1f, filled = true),
        )
        HostIcon.Info -> listOf(
            HostIconPrimitive.Circle(12f, 12f, 9f),
            HostIconPrimitive.Line(12f, 11f, 12f, 16.5f),
            HostIconPrimitive.Circle(12f, 7.8f, 1.1f, filled = true),
        )
        HostIcon.Copy -> listOf(
            HostIconPrimitive.RoundRect(9f, 9f, 19.5f, 19.5f, 2.5f),
            HostIconPrimitive.Polyline(floatArrayOf(15f, 9f, 15f, 6f, 13.5f, 4.5f, 6f, 4.5f, 4.5f, 6f, 4.5f, 13.5f, 6f, 15f, 9f, 15f)),
        )
        HostIcon.Refresh -> listOf(
            HostIconPrimitive.Arc(4.5f, 4.5f, 19.5f, 19.5f, -55f, 295f),
            HostIconPrimitive.Polyline(floatArrayOf(15.5f, 4.5f, 19.5f, 5.2f, 18.8f, 9.2f)),
        )
        HostIcon.Settings -> buildSettingsPrimitives()
        HostIcon.Eye -> listOf(
            HostIconPrimitive.Arc(3f, 6f, 21f, 18f, 195f, 150f),
            HostIconPrimitive.Arc(3f, 6f, 21f, 18f, 15f, 150f),
            HostIconPrimitive.Circle(12f, 12f, 3f),
        )
        HostIcon.Undo -> listOf(
            HostIconPrimitive.Polyline(floatArrayOf(9f, 5.5f, 4.5f, 9.5f, 9f, 13.5f)),
            HostIconPrimitive.Line(5.5f, 9.5f, 14.5f, 9.5f),
            HostIconPrimitive.Arc(10f, 9.5f, 19.5f, 18.5f, -90f, 180f),
            HostIconPrimitive.Line(14.5f, 18.5f, 8.5f, 18.5f),
        )
        HostIcon.ResizeLeft -> listOf(
            HostIconPrimitive.Line(17.5f, 6.5f, 6.5f, 17.5f),
            HostIconPrimitive.Polyline(floatArrayOf(6.5f, 11.5f, 6.5f, 17.5f, 12.5f, 17.5f)),
        )
        HostIcon.ResizeRight -> listOf(
            HostIconPrimitive.Line(6.5f, 6.5f, 17.5f, 17.5f),
            HostIconPrimitive.Polyline(floatArrayOf(17.5f, 11.5f, 17.5f, 17.5f, 11.5f, 17.5f)),
        )
        HostIcon.GridDots -> listOf(
            HostIconPrimitive.Circle(8.2f, 8.2f, 2.3f, filled = true),
            HostIconPrimitive.Circle(15.8f, 8.2f, 2.3f, filled = true),
            HostIconPrimitive.Circle(8.2f, 15.8f, 2.3f, filled = true),
            HostIconPrimitive.Circle(15.8f, 15.8f, 2.3f, filled = true),
        )
        HostIcon.Plus -> listOf(
            HostIconPrimitive.Line(12f, 5.5f, 12f, 18.5f),
            HostIconPrimitive.Line(5.5f, 12f, 18.5f, 12f),
        )
        HostIcon.Minus -> listOf(
            HostIconPrimitive.Line(5.5f, 12f, 18.5f, 12f),
        )
        HostIcon.Lock -> listOf(
            HostIconPrimitive.RoundRect(5.5f, 11f, 18.5f, 20f, 2.5f),
            HostIconPrimitive.Arc(8f, 4.5f, 16f, 12.5f, 180f, 180f),
            HostIconPrimitive.Line(8f, 8.5f, 8f, 11f),
            HostIconPrimitive.Line(16f, 8.5f, 16f, 11f),
        )
        HostIcon.Trash -> listOf(
            HostIconPrimitive.Line(4.5f, 7f, 19.5f, 7f),
            HostIconPrimitive.Polyline(floatArrayOf(9.5f, 7f, 10.2f, 4.5f, 13.8f, 4.5f, 14.5f, 7f)),
            HostIconPrimitive.Polyline(floatArrayOf(6.5f, 7f, 7.4f, 19.2f, 16.6f, 19.2f, 17.5f, 7f)),
            HostIconPrimitive.Line(10.2f, 10.5f, 10.2f, 16f),
            HostIconPrimitive.Line(13.8f, 10.5f, 13.8f, 16f),
        )
        HostIcon.Sparkle -> listOf(
            HostIconPrimitive.Polyline(
                floatArrayOf(
                    12f, 3.5f, 14.2f, 9.8f, 20.5f, 12f, 14.2f, 14.2f,
                    12f, 20.5f, 9.8f, 14.2f, 3.5f, 12f, 9.8f, 9.8f,
                ),
                closed = true,
            ),
        )
    }

    private fun buildSettingsPrimitives(): List<HostIconPrimitive> {
        val list = ArrayList<HostIconPrimitive>(10)
        list.add(HostIconPrimitive.Circle(12f, 12f, 3.2f))
        list.add(HostIconPrimitive.Circle(12f, 12f, 6.8f))
        for (k in 0 until 8) {
            val rad = k * Math.PI / 4.0
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            list.add(HostIconPrimitive.Line(12f + 6.8f * c, 12f + 6.8f * s, 12f + 9.2f * c, 12f + 9.2f * s))
        }
        return list
    }
}

/**
 * 宿主端纯 `Canvas`/`Path` 24×24 圆头矢量图标 Drawable（v2.5.0，零 XML/资源依赖）。
 */
class HostVectorDrawable(
    var icon: HostIcon,
    tintColor: Int,
    private val strokeWidthDp: Float = 2f,
    private val density: Float = 1f,
    private val autoMirror: Boolean = icon.autoMirror,
) : Drawable() {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = tintColor
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = tintColor
    }
    private val path = Path()
    private val rectF = RectF()
    private var baseTintColor: Int = tintColor
    private var baseTintAlpha: Int = (tintColor ushr 24) and 0xFF
    private var alphaByte = 255
    private var mirrorOverride: Boolean? = if (autoMirror != icon.autoMirror) autoMirror else null

    init {
        applyTintAlphas()
    }

    fun setTintColor(color: Int) {
        if (baseTintColor != color) {
            baseTintColor = color
            baseTintAlpha = (color ushr 24) and 0xFF
            strokePaint.color = color
            fillPaint.color = color
            applyTintAlphas()
            invalidateSelf()
        }
    }

    override fun setAutoMirrored(mirrored: Boolean) {
        if (mirrorOverride != mirrored) {
            mirrorOverride = mirrored
            invalidateSelf()
        }
    }

    override fun isAutoMirrored(): Boolean = mirrorOverride ?: icon.autoMirror

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val size = min(w, h)
        if (size <= 0f) return
        val scale = size / HostIcons.VIEWPORT_SIZE
        val ox = bounds.left + (w - size) * 0.5f
        val oy = bounds.top + (h - size) * 0.5f

        strokePaint.strokeWidth = (strokeWidthDp * density).coerceAtLeast(1.2f)
        val mirror = isAutoMirrored() && layoutDirection == View.LAYOUT_DIRECTION_RTL

        canvas.save()
        if (mirror) {
            canvas.translate(bounds.left + bounds.right.toFloat(), 0f)
            canvas.scale(-1f, 1f)
        }
        canvas.translate(ox, oy)
        for (p in HostIcons.primitivesOf(icon)) {
            when (p) {
                is HostIconPrimitive.Line -> canvas.drawLine(
                    p.x1 * scale,
                    p.y1 * scale,
                    p.x2 * scale,
                    p.y2 * scale,
                    strokePaint,
                )
                is HostIconPrimitive.Polyline -> {
                    val pts = p.points
                    if (pts.size >= 4) {
                        path.reset()
                        path.moveTo(pts[0] * scale, pts[1] * scale)
                        var idx = 2
                        while (idx + 1 < pts.size) {
                            path.lineTo(pts[idx] * scale, pts[idx + 1] * scale)
                            idx += 2
                        }
                        if (p.closed) path.close()
                        canvas.drawPath(path, strokePaint)
                    }
                }
                is HostIconPrimitive.Circle -> canvas.drawCircle(
                    p.cx * scale,
                    p.cy * scale,
                    p.r * scale,
                    if (p.filled) fillPaint else strokePaint,
                )
                is HostIconPrimitive.RoundRect -> {
                    rectF.set(p.left * scale, p.top * scale, p.right * scale, p.bottom * scale)
                    canvas.drawRoundRect(
                        rectF,
                        p.rx * scale,
                        p.rx * scale,
                        if (p.filled) fillPaint else strokePaint,
                    )
                }
                is HostIconPrimitive.Arc -> {
                    rectF.set(p.left * scale, p.top * scale, p.right * scale, p.bottom * scale)
                    canvas.drawArc(rectF, p.startAngle, p.sweepAngle, false, strokePaint)
                }
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        val clamped = alpha.coerceIn(0, 255)
        if (alphaByte != clamped) {
            alphaByte = clamped
            applyTintAlphas()
            invalidateSelf()
        }
    }

    override fun getAlpha(): Int = alphaByte

    internal fun effectiveAlpha(): Int = (baseTintAlpha * alphaByte + 127) / 255

    private fun applyTintAlphas() {
        val effective = effectiveAlpha()
        strokePaint.alpha = effective
        fillPaint.alpha = effective
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java", ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"))
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * 宿主端纯代码矢量图标控件（v2.5.0）：零资源依赖、支持自定义尺寸与运行时换色/换图标。
 */
@SuppressLint("ViewConstructor")
class HostIconView @JvmOverloads constructor(
    context: Context,
    icon: HostIcon,
    tintColor: Int,
    private val sizeDp: Int = 20,
    strokeWidthDp: Float = 2f,
) : View(context) {
    private val metrics = HostContextIsolation.resolveSafeMetrics(context)
    private val vector = HostVectorDrawable(
        icon = icon,
        tintColor = tintColor,
        strokeWidthDp = strokeWidthDp,
        density = metrics.density,
    )

    internal fun isIconAutoMirrored(): Boolean = vector.isAutoMirrored()

    internal fun effectiveTintAlpha(): Int = vector.effectiveAlpha()

    fun setIcon(next: HostIcon) {
        if (vector.icon != next) {
            vector.icon = next
            invalidate()
        }
    }

    fun setTintColor(color: Int) {
        vector.setTintColor(color)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val defaultPx = (sizeDp * metrics.density).roundToInt().coerceAtLeast(1)
        val w = resolveSize(defaultPx + paddingLeft + paddingRight, widthMeasureSpec)
        val h = resolveSize(defaultPx + paddingTop + paddingBottom, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val left = paddingLeft
        val top = paddingTop
        val right = (width - paddingRight).coerceAtLeast(left)
        val bottom = (height - paddingBottom).coerceAtLeast(top)
        vector.layoutDirection = layoutDirection
        vector.setBounds(left, top, right, bottom)
        vector.draw(canvas)
    }
}
