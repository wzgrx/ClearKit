package io.github.wzgrx.clearkit.view

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * 宿主进程纯代码 Android View 原子组件工厂（零 Compose、零 AndroidX、零 `R.*` 资源依赖）：
 * 所有颜色、圆角、间距、字号均直接读取 [ClearViewColors] / [ViewRadius] / [ViewSpace] / [ViewType]，
 * 确保宿主里弹出的设置抽屉、工具盘与 App 端 Compose 保持像素级视觉同源。
 */
class HostUi(val context: Context, val colors: ClearViewColors) {
    private val density: Float = context.resources.displayMetrics.density

    fun dp(value: Float): Int = (value * density).roundToInt()
    fun dp(value: Int): Int = (value * density).roundToInt()
    fun dpF(value: Float): Float = value * density

    /** 圆角背景（可选描边）。 */
    fun rounded(fillColor: Int, radiusDp: Float, strokeColor: Int? = null, strokeWidthDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadius = dpF(radiusDp)
            if (strokeColor != null) setStroke(dp(strokeWidthDp).coerceAtLeast(1), strokeColor)
        }

    /** 四角独立圆角背景（顶部抽屉圆角等）。 */
    fun topRounded(fillColor: Int, radiusDp: Float): GradientDrawable {
        val r = dpF(radiusDp)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }

    /** 胶囊背景（支持点击水波纹反馈）。 */
    fun pill(fillColor: Int, strokeColor: Int? = null, ripple: Boolean = true): android.graphics.drawable.Drawable {
        val base = rounded(fillColor, 999f, strokeColor)
        if (!ripple) return base
        val rippleColor = if (colors.dark) 0x26FFFFFF else 0x1A000000
        return RippleDrawable(ColorStateList.valueOf(rippleColor), base, rounded(0xFFFFFFFF.toInt(), 999f))
    }

    /** 统一风格文本控件。 */
    fun text(
        value: String,
        sp: Float = ViewType.BODY,
        color: Int = colors.text,
        bold: Boolean = false,
        maxLines: Int = Int.MAX_VALUE,
    ): TextView = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        if (maxLines != Int.MAX_VALUE) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }
    }

    /** 分组小标题。 */
    fun sectionLabel(title: String): TextView = text(
        value = title,
        sp = ViewType.LABEL,
        color = colors.textSecondary,
        bold = true,
        maxLines = 1,
    ).apply {
        setPadding(dp(4), dp(ViewSpace.CHIP), dp(4), dp(6))
    }

    /** 标准圆角卡片容器。 */
    fun card(paddingDp: Int = 0, builder: LinearLayout.() -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(colors.surface, ViewRadius.CARD, colors.line, 0.5f)
        clipToOutline = true
        if (paddingDp > 0) setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
        builder()
    }

    /** 卡片内细分隔线。 */
    fun divider(): View = View(context).apply {
        setBackgroundColor(colors.line)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(0.6f).coerceAtLeast(1)).apply {
            marginStart = dp(ViewSpace.GUTTER)
            marginEnd = dp(ViewSpace.GUTTER)
        }
    }

    /** 宿主端胶囊按钮。 */
    fun pillButton(
        label: String,
        primary: Boolean = true,
        danger: Boolean = false,
        onClick: () -> Unit,
    ): TextView {
        val bg = when {
            danger -> colors.dangerSoft
            primary -> colors.accent
            else -> colors.accentSoft
        }
        val fg = when {
            danger -> colors.danger
            primary -> colors.onAccent
            else -> colors.accentInk
        }
        return text(label, ViewType.BODY, fg, bold = true, maxLines = 1).apply {
            gravity = Gravity.CENTER
            background = pill(bg)
            minimumHeight = dp(42)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    /** 宿主端纯代码开关指示器（44×26 胶囊轨道 + 白圆钮，与 App 端 `ClearSwitch` 同源）。 */
    fun switchThumb(initialChecked: Boolean): Pair<FrameLayout, (Boolean) -> Unit> {
        val trackW = dp(44)
        val trackH = dp(26)
        val knobSize = dp(20)
        val margin = dp(3)
        val travel = (trackW - knobSize - margin * 2).toFloat()

        val track = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(trackW, trackH)
        }
        val knob = View(context).apply {
            background = rounded(0xFFFFFFFF.toInt(), 999f)
            elevation = dpF(2f)
            layoutParams = FrameLayout.LayoutParams(knobSize, knobSize, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = margin
            }
        }
        track.addView(knob)

        fun applyState(checked: Boolean, animate: Boolean) {
            track.background = rounded(if (checked) colors.accent else colors.switchOff, 999f)
            val tx = if (checked) travel else 0f
            if (animate) {
                knob.animate().translationX(tx).setDuration(180L).setInterpolator(HostSpringInterpolator(0.82f, 10f)).start()
            } else {
                knob.translationX = tx
            }
        }
        applyState(initialChecked, animate = false)
        return track to { next -> applyState(next, animate = true) }
    }

    /** 宿主端开关设置行：整行可点，自带触觉点击与无障碍状态描述。 */
    fun switchRow(
        title: String,
        summary: String? = null,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): LinearLayout {
        var current = checked
        val (toggleView, updateToggle) = switchThumb(checked)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
            val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
            background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, rounded(0xFFFFFFFF.toInt(), 0f))

            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(title, ViewType.ITEM, colors.text, bold = false, maxLines = 1))
                if (!summary.isNullOrEmpty()) {
                    addView(text(summary, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply {
                        setPadding(0, dp(2), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            })
            addView(toggleView)
            isClickable = true
            isFocusable = true
            contentDescription = "$title ${if (current) "已开启" else "已关闭"}"
            setOnClickListener {
                current = !current
                updateToggle(current)
                contentDescription = "$title ${if (current) "已开启" else "已关闭"}"
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                onChange(current)
            }
        }
    }

    /** 宿主端普通点击操作行（右侧带值与箭头）。 */
    fun actionRow(
        title: String,
        summary: String? = null,
        value: String? = null,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
        val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
        background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, rounded(0xFFFFFFFF.toInt(), 0f))

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, ViewType.ITEM, colors.text, maxLines = 1))
            if (!summary.isNullOrEmpty()) {
                addView(text(summary, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }
        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!value.isNullOrEmpty()) {
            addView(text(value, ViewType.BODY, colors.textSecondary, maxLines = 1).apply {
                setPadding(dp(8), 0, dp(4), 0)
            })
        }
        addView(text("›", ViewType.SECTION, colors.textTertiary, bold = true))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    /** 宿主端纯代码滑块行（如调节悬浮球透明度、缩放）。 */
    fun sliderRow(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        format: (Int) -> String = { it.toString() },
        onChange: (Int) -> Unit,
    ): LinearLayout {
        val safeMax = maxOf(max, min + 1)
        val clamped = value.coerceIn(min, safeMax)
        val badge = text(format(clamped), ViewType.CAPTION, colors.accentInk, bold = true, maxLines = 1).apply {
            background = rounded(colors.accentSoft, ViewRadius.BLOCK)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        val seek = SeekBar(context).apply {
            this.max = safeMax - min
            progress = clamped - min
            progressTintList = ColorStateList.valueOf(colors.accent)
            thumbTintList = ColorStateList.valueOf(colors.accent)
            progressBackgroundTintList = ColorStateList.valueOf(colors.muted)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    badge.text = format(v)
                    if (fromUser) onChange(v)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(text(title, ViewType.ITEM, colors.text, maxLines = 1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(badge)
            }
            addView(topRow)
            addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            })
        }
    }
}
