package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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

    /** 标准圆角卡片容器（浅色模式自带 0.5dp 细腻描边，深色模式纯色抬升，与 Compose `ClearCard` 同源）。 */
    fun card(
        paddingDp: Int = 0,
        borderColor: Int? = if (colors.dark) null else colors.line,
        fillColor: Int = colors.surface,
        builder: LinearLayout.() -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(fillColor, ViewRadius.CARD, borderColor, 0.5f)
        clipToOutline = true
        if (paddingDp > 0) setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
        builder()
    }

    /** 卡片内细分隔线（支持自定义左右缩进，默认 16dp）。 */
    fun divider(indentDp: Float = ViewSpace.GUTTER): View = View(context).apply {
        setBackgroundColor(colors.line)
        val inset = dp(indentDp).coerceAtLeast(0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(0.5f).coerceAtLeast(1)).apply {
            marginStart = inset
            marginEnd = inset
        }
    }

    /** 宿主端胶囊按钮（最小高度 44dp 符合无障碍触控规范，支持 primary / soft / danger / outline）。 */
    fun pillButton(
        label: String,
        primary: Boolean = true,
        danger: Boolean = false,
        outline: Boolean = false,
        onClick: () -> Unit,
    ): TextView {
        val bg: Int
        val stroke: Int?
        val fg: Int
        if (outline) {
            bg = 0x00000000
            stroke = when {
                danger -> colors.danger
                primary -> colors.accent
                else -> colors.chipBorder
            }
            fg = when {
                danger -> colors.danger
                primary -> colors.accentInk
                else -> colors.text
            }
        } else {
            bg = when {
                danger -> colors.dangerSoft
                primary -> colors.accent
                else -> colors.accentSoft
            }
            stroke = null
            fg = when {
                danger -> colors.onDangerSoft
                primary -> colors.onAccent
                else -> colors.accentInk
            }
        }
        return text(label, ViewType.BODY, fg, bold = true, maxLines = 1).apply {
            gravity = Gravity.CENTER
            background = pill(bg, strokeColor = stroke)
            minimumWidth = dp(44)
            minimumHeight = dp(44)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    /** 宿主端输入框（`colors.recessed` 凹陷底、14dp 圆角、`fieldBorder` → 聚焦 `accent` 描边、46dp 最小高度）。 */
    fun textInput(
        hint: String = "",
        initial: String = "",
        singleLine: Boolean = true,
        password: Boolean = false,
        minLines: Int = 1,
        onTextChanged: ((String) -> Unit)? = null,
    ): EditText = EditText(context).apply {
        val unfocusedBg = rounded(colors.recessed, ViewRadius.FIELD, colors.fieldBorder, 1f)
        val focusedBg = rounded(colors.recessed, ViewRadius.FIELD, colors.accent, 1.5f)
        background = unfocusedBg
        setTextSize(TypedValue.COMPLEX_UNIT_SP, ViewType.BODY)
        setTextColor(colors.text)
        setHintTextColor(colors.textTertiary)
        this.hint = hint
        minimumHeight = dp(46)
        setPadding(dp(14), dp(11), dp(14), dp(11))
        inputType = when {
            password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            singleLine -> InputType.TYPE_CLASS_TEXT
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        isSingleLine = singleLine
        if (!singleLine) {
            this.minLines = minLines.coerceAtLeast(2)
            gravity = Gravity.TOP or Gravity.START
        } else {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
        }
        if (initial.isNotEmpty()) {
            setText(initial)
            setSelection(initial.length)
        }
        setOnFocusChangeListener { v, hasFocus ->
            v.background = if (hasFocus) focusedBg else unfocusedBg
        }
        if (onTextChanged != null) {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    onTextChanged(s?.toString().orEmpty())
                }
            })
        }
    }

    /** 宿主端筛选/标签胶囊（最小触控高度 44dp，支持选中态、实底态与危险态）。 */
    fun chip(
        label: String,
        selected: Boolean = false,
        danger: Boolean = false,
        filled: Boolean = false,
        onClick: () -> Unit,
    ): TextView {
        val bg: Int
        val fg: Int
        val stroke: Int?
        when {
            danger && selected -> {
                bg = colors.danger
                fg = colors.onDanger
                stroke = null
            }
            danger -> {
                bg = colors.dangerSoft
                fg = colors.onDangerSoft
                stroke = null
            }
            selected && filled -> {
                bg = colors.accent
                fg = colors.onAccent
                stroke = null
            }
            selected -> {
                bg = colors.accentSoft
                fg = colors.accentInk
                stroke = colors.accent
            }
            filled -> {
                bg = colors.muted
                fg = colors.text
                stroke = null
            }
            else -> {
                bg = colors.surface
                fg = colors.textSecondary
                stroke = colors.chipBorder
            }
        }
        return text(label, ViewType.LABEL, fg, bold = selected, maxLines = 1).apply {
            gravity = Gravity.CENTER
            background = pill(bg, strokeColor = stroke)
            minimumWidth = dp(44)
            minimumHeight = dp(44)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isSelected = selected
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    /** 宿主端分段选择器（`colors.seg` 轨道 + `colors.segOn` 激活块，每段 ≥44dp 触控高度，与 Compose `ClearSegmented` 同源）。 */
    fun segmented(
        labels: List<String>,
        selectedIndex: Int = 0,
        onSelect: (Int) -> Unit,
    ): LinearLayout {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(colors.seg, ViewRadius.FIELD)
            val pad = dp(3)
            setPadding(pad, pad, pad, pad)
        }
        if (labels.isEmpty()) return container

        var current = selectedIndex.coerceIn(0, labels.lastIndex)
        val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
        val segRadius = (ViewRadius.FIELD - 3f).coerceAtLeast(8f)
        val itemViews = ArrayList<TextView>(labels.size)

        fun updateVisuals() {
            itemViews.forEachIndexed { idx, tv ->
                val active = idx == current
                tv.isSelected = active
                tv.setTextColor(if (active) colors.text else colors.textSecondary)
                tv.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                tv.elevation = if (active) dpF(1f) else 0f
                tv.background = if (active) {
                    rounded(colors.segOn, segRadius)
                } else {
                    RippleDrawable(
                        ColorStateList.valueOf(rippleColor),
                        null,
                        rounded(0xFFFFFFFF.toInt(), segRadius),
                    )
                }
            }
        }

        labels.forEachIndexed { idx, label ->
            val tv = text(label, ViewType.LABEL, colors.textSecondary, bold = false, maxLines = 1).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(44)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (current != idx) {
                        current = idx
                        updateVisuals()
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onSelect(idx)
                    }
                }
            }
            itemViews.add(tv)
            container.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        updateVisuals()
        return container
    }

    /** 宿主端语义小徽标（11sp 粗体，8dp 圆角）。 */
    fun badge(
        label: String,
        tone: HostToastTone = HostToastTone.INFO,
    ): TextView {
        val (bg, fg) = toneSoftColors(tone)
        return text(label, ViewType.SMALL, fg, bold = true, maxLines = 1).apply {
            gravity = Gravity.CENTER
            background = rounded(bg, ViewRadius.BLOCK)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
    }

    /** 宿主端语义提示横幅/说明块（16dp 圆角柔底 + 细描边，适配信息/成功/警示/危险态）。 */
    fun notice(
        title: String,
        body: String? = null,
        tone: HostToastTone = HostToastTone.INFO,
    ): LinearLayout {
        val (bg, fg) = toneSoftColors(tone)
        val borderBase = when (tone) {
            HostToastTone.INFO -> colors.accent
            HostToastTone.OK -> colors.ok
            HostToastTone.WARN -> colors.warn
            HostToastTone.DANGER -> colors.danger
        }
        val border = (borderBase and 0x00FFFFFF) or 0x44000000
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(bg, ViewRadius.SMALL, border, 0.75f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(text(title, ViewType.LABEL, fg, bold = true))
            if (!body.isNullOrEmpty()) {
                val bodyFg = (fg and 0x00FFFFFF) or 0xE0000000.toInt()
                addView(text(body, ViewType.CAPTION, bodyFg).apply {
                    setLineSpacing(0f, 1.3f)
                    setPadding(0, dp(4), 0, 0)
                })
            }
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

    /** 宿主端开关设置行：整行可点，自带触觉点击、禁用态与无障碍状态描述。 */
    fun switchRow(
        title: String,
        summary: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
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
                addView(text(title, ViewType.ITEM, if (enabled) colors.text else colors.textDisabled, bold = false, maxLines = 1))
                if (!summary.isNullOrEmpty()) {
                    addView(text(summary, ViewType.CAPTION, if (enabled) colors.textSecondary else colors.textDisabled, maxLines = 2).apply {
                        setPadding(0, dp(2), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            })
            addView(toggleView)
            isEnabled = enabled
            isClickable = enabled
            isFocusable = enabled
            alpha = if (enabled) 1f else 0.54f
            contentDescription = "$title ${if (current) "已开启" else "已关闭"}"
            if (enabled) {
                setOnClickListener {
                    current = !current
                    updateToggle(current)
                    contentDescription = "$title ${if (current) "已开启" else "已关闭"}"
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onChange(current)
                }
            }
        }
    }

    /** 宿主端普通点击操作行（右侧带值与箭头，支持禁用态）。 */
    fun actionRow(
        title: String,
        summary: String? = null,
        value: String? = null,
        enabled: Boolean = true,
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
            addView(text(title, ViewType.ITEM, if (enabled) colors.text else colors.textDisabled, maxLines = 1))
            if (!summary.isNullOrEmpty()) {
                addView(text(summary, ViewType.CAPTION, if (enabled) colors.textSecondary else colors.textDisabled, maxLines = 2).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }
        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!value.isNullOrEmpty()) {
            addView(text(value, ViewType.BODY, if (enabled) colors.textSecondary else colors.textDisabled, maxLines = 1).apply {
                setPadding(dp(8), 0, dp(4), 0)
            })
        }
        addView(text("›", ViewType.SECTION, if (enabled) colors.textTertiary else colors.textDisabled, bold = true))
        isEnabled = enabled
        isClickable = enabled
        isFocusable = enabled
        alpha = if (enabled) 1f else 0.54f
        if (enabled) {
            setOnClickListener { onClick() }
        }
    }

    /** 宿主端纯代码滑块行（内置父容器触摸防拦截、≥44dp 触控高度与松手提交回调 [onCommit]）。 */
    @SuppressLint("ClickableViewAccessibility")
    fun sliderRow(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        format: (Int) -> String = { it.toString() },
        onCommit: ((Int) -> Unit)? = null,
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
            minimumHeight = dp(44)
            progressTintList = ColorStateList.valueOf(colors.accent)
            thumbTintList = ColorStateList.valueOf(colors.accent)
            progressBackgroundTintList = ColorStateList.valueOf(colors.muted)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    badge.text = format(v)
                    if (fromUser) onChange(v)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val v = min + (sb?.progress ?: (clamped - min))
                    onCommit?.invoke(v)
                }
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

    private fun toneSoftColors(tone: HostToastTone): Pair<Int, Int> = when (tone) {
        HostToastTone.INFO -> colors.accentSoft to colors.accentInk
        HostToastTone.OK -> colors.okSoft to colors.onOkSoft
        HostToastTone.WARN -> colors.warnSoft to colors.onWarnSoft
        HostToastTone.DANGER -> colors.dangerSoft to colors.onDangerSoft
    }
}
