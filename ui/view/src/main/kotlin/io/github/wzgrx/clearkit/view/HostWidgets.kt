package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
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

    /** 零依赖 G² 连续曲率平滑圆角背景（规范 v2.3.0，与 Compose `kyant-shapes` 曲线同源）。 */
    fun smoothRounded(
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Float = 1f,
    ): SmoothRoundRectDrawable = SmoothRoundRectDrawable(
        fillColor = fillColor,
        radiusPx = dpF(radiusDp),
        strokeColor = strokeColor,
        strokeWidthPx = if (strokeColor != null) dpF(strokeWidthDp).coerceAtLeast(1f) else 0f,
    )

    /** 零依赖 G² 连续曲率顶圆角背景（抽屉专用，28dp）。 */
    fun smoothTopRounded(fillColor: Int, radiusDp: Float): SmoothRoundRectDrawable {
        val r = dpF(radiusDp)
        return SmoothRoundRectDrawable(
            fillColor = fillColor,
            topLeftPx = r,
            topRightPx = r,
            bottomRightPx = 0f,
            bottomLeftPx = 0f,
        )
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

    /** 分组小标题（可选右侧文字动作按钮，与 Compose `SectionLabel` 对齐）。 */
    fun sectionHeader(
        title: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(ViewSpace.CHIP), dp(4), dp(6))
        addView(
            text(title, ViewType.LABEL, colors.textSecondary, bold = true, maxLines = 1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            addView(
                text(actionLabel, ViewType.LABEL, colors.accentInk, bold = true, maxLines = 1).apply {
                    gravity = Gravity.CENTER
                    minimumHeight = dp(36)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        HostHaptics.perform(this, HostHaptic.TICK)
                        onAction()
                    }
                },
            )
        }
    }

    /** 标准圆角卡片容器（G² 20dp 平滑圆角 + 自动 `clipToOutline`，浅色模式自带 0.5dp 细腻描边，深色模式纯色抬升）。 */
    fun card(
        paddingDp: Int = 0,
        borderColor: Int? = if (colors.dark) null else colors.line,
        fillColor: Int = colors.surface,
        builder: LinearLayout.() -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = smoothRounded(fillColor, ViewRadius.CARD, borderColor, 0.5f)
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

    /** 宿主端输入框（`colors.recessed` 凹陷底、聚焦自动切 `colors.surface` + `accent` 描边、支持 `monospace` 与 `clipToOutline`）。 */
    fun textInput(
        hint: String = "",
        initial: String = "",
        singleLine: Boolean = true,
        password: Boolean = false,
        minLines: Int = 1,
        monospace: Boolean = false,
        onTextChanged: ((String) -> Unit)? = null,
    ): EditText = EditText(context).apply {
        val unfocusedBg = smoothRounded(colors.recessed, ViewRadius.FIELD, colors.fieldBorder, 1f)
        val focusedBg = smoothRounded(colors.surface, ViewRadius.FIELD, colors.accent, 1.5f)
        background = unfocusedBg
        clipToOutline = true
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (monospace) ViewType.MONO else ViewType.BODY)
        if (monospace) typeface = Typeface.MONOSPACE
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
            background = smoothRounded(colors.seg, ViewRadius.FIELD)
            clipToOutline = true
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
                        HostHaptics.perform(this, HostHaptic.TICK)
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
            HostToastTone.INFO -> colors.info
            HostToastTone.OK -> colors.ok
            HostToastTone.WARN -> colors.warn
            HostToastTone.DANGER -> colors.danger
        }
        val border = (borderBase and 0x00FFFFFF) or 0x44000000
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = smoothRounded(bg, ViewRadius.SMALL, border, 0.75f)
            clipToOutline = true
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

    /** 宿主端开关设置行：整行可点，自带分级触觉、可选徽标与改动圆点指示。 */
    fun switchRow(
        title: String,
        summary: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        badge: String? = null,
        changed: Boolean = false,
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
                val titleRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    if (changed) {
                        addView(
                            View(context).apply { background = rounded(colors.accent, 999f) },
                            LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(6) },
                        )
                    }
                    addView(
                        text(title, ViewType.ITEM, if (enabled) colors.text else colors.textDisabled, bold = false, maxLines = 1),
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                    if (!badge.isNullOrBlank()) {
                        addView(
                            badge(badge, HostToastTone.WARN),
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                marginStart = dp(6)
                            },
                        )
                    }
                }
                addView(titleRow)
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
                    HostHaptics.perform(this, if (current) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                    onChange(current)
                }
            }
        }
    }

    /** 宿主端普通点击操作行（右侧带语义色值与箭头，支持徽标、改动指示点与禁用态）。 */
    fun actionRow(
        title: String,
        summary: String? = null,
        value: String? = null,
        enabled: Boolean = true,
        badge: String? = null,
        changed: Boolean = false,
        valueTone: HostToastTone? = null,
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
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (changed) {
                    addView(
                        View(context).apply { background = rounded(colors.accent, 999f) },
                        LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(6) },
                    )
                }
                addView(text(title, ViewType.ITEM, if (enabled) colors.text else colors.textDisabled, maxLines = 1))
                if (!badge.isNullOrBlank()) {
                    addView(
                        badge(badge, HostToastTone.WARN),
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginStart = dp(6)
                        },
                    )
                }
            }
            addView(titleRow)
            if (!summary.isNullOrEmpty()) {
                addView(text(summary, ViewType.CAPTION, if (enabled) colors.textSecondary else colors.textDisabled, maxLines = 2).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }
        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!value.isNullOrEmpty()) {
            val valColor = if (!enabled) {
                colors.textDisabled
            } else {
                when (valueTone) {
                    HostToastTone.OK -> colors.ok
                    HostToastTone.WARN -> colors.warn
                    HostToastTone.DANGER -> colors.danger
                    HostToastTone.INFO -> colors.info
                    null -> colors.textSecondary
                }
            }
            addView(text(value, ViewType.BODY, valColor, maxLines = 1).apply {
                setPadding(dp(8), 0, dp(4), 0)
            })
        }
        addView(text("›", ViewType.SECTION, if (enabled) colors.textTertiary else colors.textDisabled, bold = true))
        isEnabled = enabled
        isClickable = enabled
        isFocusable = enabled
        alpha = if (enabled) 1f else 0.54f
        if (enabled) {
            setOnClickListener {
                HostHaptics.perform(this, HostHaptic.TICK)
                onClick()
            }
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

    /** 宿主端搜索框（内置清空 `✕` 按钮与 `IME_ACTION_SEARCH`，规范 v2.3.0）。 */
    fun searchBar(
        hint: String = "搜索…",
        initial: String = "",
        onSearch: ((String) -> Unit)? = null,
        onQueryChanged: (String) -> Unit,
    ): LinearLayout {
        val unfocusedBg = smoothRounded(colors.recessed, ViewRadius.FIELD, colors.fieldBorder, 1f)
        val focusedBg = smoothRounded(colors.surface, ViewRadius.FIELD, colors.accent, 1.5f)
        val clearBtn = text("✕", ViewType.CAPTION, colors.textSecondary, bold = true, maxLines = 1).apply {
            gravity = Gravity.CENTER
            background = pill(colors.muted)
            visibility = if (initial.isNotEmpty()) View.VISIBLE else View.GONE
            isClickable = true
            isFocusable = true
            contentDescription = "清空搜索"
        }
        val edit = EditText(context).apply {
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ViewType.BODY)
            setTextColor(colors.text)
            setHintTextColor(colors.textTertiary)
            this.hint = hint
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(8), dp(10), dp(8), dp(10))
            if (initial.isNotEmpty()) {
                setText(initial)
                setSelection(initial.length)
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    onSearch?.invoke(text?.toString().orEmpty())
                    true
                } else {
                    false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val value = s?.toString().orEmpty()
                    clearBtn.visibility = if (value.isNotEmpty()) View.VISIBLE else View.GONE
                    onQueryChanged(value)
                }
            })
        }
        clearBtn.setOnClickListener {
            HostHaptics.perform(it, HostHaptic.TICK)
            edit.setText("")
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            background = unfocusedBg
            clipToOutline = true
            setPadding(dp(12), dp(2), dp(8), dp(2))
            addView(text("⌕", ViewType.SECTION, colors.textSecondary, bold = true, maxLines = 1))
            addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(clearBtn, LinearLayout.LayoutParams(dp(28), dp(28)))
            edit.setOnFocusChangeListener { _, hasFocus ->
                background = if (hasFocus) focusedBg else unfocusedBg
            }
        }
    }

    /** 宿主端可横滑芯片条（规范 v2.3.0）。 */
    fun chipRow(
        labels: List<String>,
        selectedIndex: Int = 0,
        onSelect: (Int) -> Unit,
    ): HorizontalScrollView {
        var current = selectedIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun rebuild() {
            row.removeAllViews()
            labels.forEachIndexed { idx, label ->
                val cView = chip(label = label, selected = idx == current) {
                    if (current != idx) {
                        current = idx
                        HostHaptics.perform(row, HostHaptic.TICK)
                        rebuild()
                        onSelect(idx)
                    }
                }
                row.addView(
                    cView,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (idx < labels.lastIndex) marginEnd = dp(ViewSpace.CHIP)
                    },
                )
            }
        }
        rebuild()
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(row)
        }
    }

    /** 宿主端自动换行流式芯片组（绝不右缘裁切，规范 v2.3.0）。 */
    fun flowChipGroup(
        labels: List<String>,
        selectedIndices: Set<Int> = emptySet(),
        singleSelect: Boolean = false,
        onToggle: (index: Int, selected: Set<Int>) -> Unit,
    ): ViewGroup {
        val selected = LinkedHashSet(selectedIndices)
        val group = FlowChipLayout(context, dp(ViewSpace.CHIP), dp(ViewSpace.CHIP))
        fun rebuild() {
            group.removeAllViews()
            labels.forEachIndexed { idx, label ->
                val isSel = idx in selected
                val cView = chip(label = label, selected = isSel) {
                    if (singleSelect) {
                        selected.clear()
                        selected.add(idx)
                    } else if (isSel) {
                        selected.remove(idx)
                    } else {
                        selected.add(idx)
                    }
                    HostHaptics.perform(group, if (idx in selected) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                    rebuild()
                    onToggle(idx, selected.toSet())
                }
                group.addView(cView)
            }
        }
        rebuild()
        return group
    }

    /** 宿主端等宽代码/诊断输出块（支持内置复制与最大高度滚动，规范 v2.3.0）。 */
    fun codeBlock(
        code: String,
        title: String? = null,
        copyable: Boolean = true,
        maxHeightDp: Int = 240,
        onCopy: ((String) -> Unit)? = null,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = smoothRounded(colors.codeSurface, ViewRadius.FIELD, colors.codeBorder, 0.75f)
        clipToOutline = true

        if (!title.isNullOrBlank() || copyable) {
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(7), dp(10), dp(7))
                addView(
                    text(title.orEmpty(), ViewType.CAPTION, colors.textSecondary, bold = true, maxLines = 1),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                if (copyable) {
                    val copyBtn = text("复制", ViewType.MICRO, colors.accentInk, bold = true, maxLines = 1).apply {
                        gravity = Gravity.CENTER
                        background = pill(colors.accentSoft)
                        setPadding(dp(10), dp(4), dp(10), dp(4))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { tv ->
                            HostHaptics.perform(tv, HostHaptic.CONFIRM)
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText(title ?: "ClearKit", code))
                            (tv as TextView).text = "已复制"
                            onCopy?.invoke(code)
                        }
                    }
                    addView(copyBtn)
                }
            }
            addView(header)
            addView(View(context).apply {
                setBackgroundColor(colors.codeBorder)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(0.5f).coerceAtLeast(1))
            })
        }

        val codeTv = TextView(context).apply {
            text = code
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ViewType.MONO)
            setTextColor(colors.codeText)
            typeface = Typeface.MONOSPACE
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cap = dp(maxHeightDp)
                val capped = if (cap > 0) MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST) else heightMeasureSpec
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            addView(codeTv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** 宿主端日志流输出块（按行拼接等宽日志，规范 v2.3.0）。 */
    fun logBlock(
        lines: List<String>,
        title: String? = "运行日志",
        maxHeightDp: Int = 260,
        copyable: Boolean = true,
        onCopy: ((String) -> Unit)? = null,
    ): LinearLayout = codeBlock(
        code = if (lines.isEmpty()) "(暂无日志)" else lines.joinToString("\n"),
        title = title,
        copyable = copyable,
        maxHeightDp = maxHeightDp,
        onCopy = onCopy,
    )

    /** 宿主端 KPI 指标格（`colors.recessed` 凹陷底 + G² 14dp 圆角 + 等宽数值，规范 v2.3.0）。 */
    fun metricTile(
        label: String,
        value: String,
        sub: String? = null,
        selected: Boolean = false,
        valueColor: Int? = null,
        onClick: (() -> Unit)? = null,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val bg = if (selected) colors.accentSoft else colors.recessed
        val stroke = if (selected) colors.accent else if (!colors.dark) colors.line else null
        background = smoothRounded(bg, ViewRadius.FIELD, stroke, if (selected) 1f else 0.5f)
        clipToOutline = true
        setPadding(dp(12), dp(10), dp(12), dp(10))
        addView(text(label, ViewType.CAPTION, if (selected) colors.accentInk else colors.textSecondary, bold = selected, maxLines = 1))
        addView(
            text(value, 19f, valueColor ?: if (selected) colors.accentInk else colors.text, bold = true, maxLines = 1).apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setPadding(0, dp(3), 0, 0)
            },
        )
        if (!sub.isNullOrBlank()) {
            addView(text(sub, ViewType.CAPTION, colors.textTertiary, maxLines = 1).apply { setPadding(0, dp(2), 0, 0) })
        }
        if (onClick != null) {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                HostHaptics.perform(this, HostHaptic.TICK)
                onClick()
            }
        }
    }

    /** 宿主端等宽指标格横排（自动均分宽度与 8dp 间距，规范 v2.3.0）。 */
    fun metricRow(tiles: List<View>): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        tiles.forEachIndexed { idx, tile ->
            addView(
                tile,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (idx < tiles.lastIndex) marginEnd = dp(ViewSpace.CHIP)
                },
            )
        }
    }

    /** 宿主端空态视图（居中标题/说明与可选操作胶囊，规范 v2.3.0）。 */
    fun emptyState(
        title: String,
        detail: String? = null,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(20), dp(24), dp(20), dp(24))
        addView(text(title, ViewType.ITEM_STRONG, colors.text, bold = true).apply { gravity = Gravity.CENTER })
        if (!detail.isNullOrBlank()) {
            addView(text(detail, ViewType.BODY, colors.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            addView(
                pillButton(actionLabel, primary = false, onClick = onAction),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12)
                },
            )
        }
    }

    /** 宿主端错误态卡片（支持失败原因、可选折叠技术详情与重试按钮，规范 v2.3.0）。 */
    fun errorState(
        reason: String,
        title: String = "未能完成操作",
        detail: String? = null,
        retryLabel: String = "重试",
        onRetry: (() -> Unit)? = null,
    ): LinearLayout = card(paddingDp = 14, borderColor = (colors.danger and 0x00FFFFFF) or 0x66000000) {
        addView(text(title, ViewType.ITEM_STRONG, colors.danger, bold = true))
        addView(text(reason, ViewType.BODY, colors.textSecondary).apply {
            setLineSpacing(0f, 1.3f)
            setPadding(0, dp(4), 0, 0)
        })
        if (!detail.isNullOrBlank()) {
            addView(
                codeBlock(detail, title = "技术详情", copyable = true, maxHeightDp = 160),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                },
            )
        }
        if (onRetry != null) {
            addView(
                pillButton(retryLabel, primary = false, danger = true, onClick = onRetry),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12)
                    gravity = Gravity.END
                },
            )
        }
    }

    /** 宿主端轻量加载状态行（规范 v2.3.0）。 */
    fun loadingRow(label: String = "正在读取…"): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(18), dp(16), dp(18))
        val spinner = ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(colors.accent)
        }
        addView(spinner, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) })
        addView(text(label, ViewType.BODY, colors.textSecondary, maxLines = 1))
    }

    /** 宿主端多选框设置行（规范 v2.3.0）。 */
    fun checkboxRow(
        title: String,
        summary: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        badge: String? = null,
        onChange: (Boolean) -> Unit,
    ): LinearLayout {
        var current = checked
        val box = text("", ViewType.CAPTION, colors.onAccent, bold = true, maxLines = 1).apply {
            gravity = Gravity.CENTER
        }
        fun renderBox() {
            box.text = if (current) "✓" else ""
            box.background = rounded(
                fillColor = if (current) colors.accent else colors.surface,
                radiusDp = 6f,
                strokeColor = if (current) colors.accent else colors.outline,
                strokeWidthDp = 1.8f,
            )
        }
        renderBox()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
            val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
            background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, rounded(0xFFFFFFFF.toInt(), 0f))
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(text(title, ViewType.ITEM, if (enabled) colors.text else colors.textDisabled, maxLines = 1))
                    if (!badge.isNullOrBlank()) {
                        addView(badge(badge, HostToastTone.WARN), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
                    }
                }
                addView(row)
                if (!summary.isNullOrBlank()) {
                    addView(text(summary, ViewType.CAPTION, if (enabled) colors.textSecondary else colors.textDisabled, maxLines = 2).apply { setPadding(0, dp(2), 0, 0) })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
            addView(box, LinearLayout.LayoutParams(dp(22), dp(22)))
            isEnabled = enabled
            isClickable = enabled
            isFocusable = enabled
            alpha = if (enabled) 1f else 0.54f
            if (enabled) {
                setOnClickListener {
                    current = !current
                    renderBox()
                    HostHaptics.perform(this, if (current) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                    onChange(current)
                }
            }
        }
    }

    /** 宿主端单选/多选弹层选项行（与 Compose `SheetOption` 对齐，规范 v2.3.0）。 */
    fun optionRow(
        label: String,
        selected: Boolean,
        multi: Boolean = false,
        detail: String? = null,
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
            addView(text(label, ViewType.BODY, colors.text, bold = selected, maxLines = 2))
            if (!detail.isNullOrBlank()) {
                addView(text(detail, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply { setPadding(0, dp(2), 0, 0) })
            }
        }
        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
        val indicator = text(if (selected) (if (multi) "✓" else "●") else "", ViewType.MICRO, colors.onAccent, bold = true, maxLines = 1).apply {
            gravity = Gravity.CENTER
            background = rounded(
                fillColor = if (selected) colors.accent else colors.surface,
                radiusDp = if (multi) 6f else 999f,
                strokeColor = if (selected) colors.accent else colors.outline,
                strokeWidthDp = 1.8f,
            )
        }
        addView(indicator, LinearLayout.LayoutParams(dp(22), dp(22)))
        isClickable = true
        isFocusable = true
        setOnClickListener {
            HostHaptics.perform(this, HostHaptic.TICK)
            onClick()
        }
    }

    /** 宿主端可折叠手风琴卡片（与 Compose `ExpandableCard` 对齐，规范 v2.3.0）。 */
    fun expandableCard(
        title: String,
        subtitle: String? = null,
        badge: String? = null,
        initiallyExpanded: Boolean = false,
        builder: LinearLayout.() -> Unit,
    ): LinearLayout {
        var expanded = initiallyExpanded
        val arrow = text("›", ViewType.SECTION, colors.textTertiary, bold = true, maxLines = 1).apply {
            rotation = if (expanded) 90f else 0f
        }
        val bodyWrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (expanded) View.VISIBLE else View.GONE
            addView(divider(indentDp = 0f))
            val inner = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(ViewSpace.GUTTER), dp(12), dp(ViewSpace.GUTTER), dp(12))
                builder()
            }
            addView(inner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return card {
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(54)
                setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
                isClickable = true
                isFocusable = true
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    val tRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(text(title, ViewType.ITEM_STRONG, colors.text, bold = true, maxLines = 1))
                        if (!badge.isNullOrBlank()) {
                            addView(badge(badge, HostToastTone.INFO), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
                        }
                    }
                    addView(tRow)
                    if (!subtitle.isNullOrBlank()) {
                        addView(text(subtitle, ViewType.CAPTION, colors.textSecondary, maxLines = 1).apply { setPadding(0, dp(2), 0, 0) })
                    }
                }
                addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                addView(arrow)
                setOnClickListener {
                    expanded = !expanded
                    HostHaptics.perform(this, HostHaptic.TICK)
                    bodyWrapper.visibility = if (expanded) View.VISIBLE else View.GONE
                    arrow.animate().rotation(if (expanded) 90f else 0f).setDuration(180L).start()
                }
            }
            addView(header)
            addView(bodyWrapper)
        }
    }

    /** 宿主端语义水平进度条（胶囊裁剪 + 语义色，规范 v2.3.0）。 */
    fun progressBar(
        progress: Float,
        tone: HostToastTone = HostToastTone.INFO,
        heightDp: Float = 6f,
    ): FrameLayout {
        val clamped = progress.coerceIn(0f, 1f)
        val fill = when (tone) {
            HostToastTone.OK -> colors.ok
            HostToastTone.WARN -> colors.warn
            HostToastTone.DANGER -> colors.danger
            HostToastTone.INFO -> colors.accent
        }
        val hPx = dp(heightDp).coerceAtLeast(2)
        val fillView = View(context).apply {
            background = rounded(fill, 999f)
        }
        return object : FrameLayout(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val targetW = (w * clamped).roundToInt().coerceIn(0, w)
                val lp = fillView.layoutParams as? LayoutParams ?: return
                if (lp.width != targetW) {
                    lp.width = targetW
                    fillView.layoutParams = lp
                }
            }
        }.apply {
            background = rounded(colors.muted, 999f)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hPx)
            addView(fillView, FrameLayout.LayoutParams(0, hPx))
        }
    }

    /** 宿主端多段占比进度条（与 Compose `StackedMetricBar` 同源，规范 v2.3.0）。 */
    fun stackedMetricBar(
        segments: List<Pair<Float, Int>>,
        heightDp: Float = 8f,
        gapDp: Float = 1.5f,
    ): LinearLayout {
        val valid = segments.filter { it.first.isFinite() && it.first > 0.0005f }
        val total = valid.sumOf { it.first.toDouble() }.toFloat().coerceAtLeast(1e-6f)
        val gapPx = dp(gapDp).coerceAtLeast(1)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(colors.muted, 999f)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp).coerceAtLeast(4))
            valid.forEachIndexed { idx, (weight, color) ->
                val share = (weight / total).coerceAtLeast(0.02f)
                addView(
                    View(context).apply { setBackgroundColor(color) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, share).apply {
                        if (idx < valid.lastIndex) marginEnd = gapPx
                    },
                )
            }
        }
    }

    /** 宿主端场景色徽章（激活 `ViewHue`，规范 v2.3.0）。 */
    fun hueBadge(label: String, hue: ViewHue): TextView = text(
        value = label,
        sp = ViewType.MICRO,
        color = hue.fg(colors.dark),
        bold = true,
        maxLines = 1,
    ).apply {
        gravity = Gravity.CENTER
        background = smoothRounded(hue.bg(colors.dark), ViewRadius.BLOCK)
        clipToOutline = true
        setPadding(dp(8), dp(3), dp(8), dp(3))
    }

    /** 宿主端场景色方块徽标（G² 圆角 + `ViewHue`，规范 v2.3.0）。 */
    fun hueTile(symbol: String, hue: ViewHue, sizeDp: Int = 36): TextView = text(
        value = symbol,
        sp = ViewType.ITEM_STRONG,
        color = hue.fg(colors.dark),
        bold = true,
        maxLines = 1,
    ).apply {
        gravity = Gravity.CENTER
        background = smoothRounded(hue.bg(colors.dark), sizeDp * 0.31f)
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    private fun toneSoftColors(tone: HostToastTone): Pair<Int, Int> = when (tone) {
        HostToastTone.INFO -> colors.infoSoft to colors.onInfoSoft
        HostToastTone.OK -> colors.okSoft to colors.onOkSoft
        HostToastTone.WARN -> colors.warnSoft to colors.onWarnSoft
        HostToastTone.DANGER -> colors.dangerSoft to colors.onDangerSoft
    }

    private class FlowChipLayout(
        context: Context,
        private val hGapPx: Int,
        private val vGapPx: Int,
    ) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                Int.MAX_VALUE
            } else {
                MeasureSpec.getSize(widthMeasureSpec)
            }
            val availW = (maxW - paddingLeft - paddingRight).coerceAtLeast(0)
            var lineW = 0
            var lineH = 0
            var totalH = paddingTop + paddingBottom
            var measuredW = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                measureChild(child, widthMeasureSpec, heightMeasureSpec)
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (lineW > 0 && lineW + hGapPx + cw > availW) {
                    totalH += lineH + vGapPx
                    measuredW = maxOf(measuredW, lineW)
                    lineW = cw
                    lineH = ch
                } else {
                    lineW = if (lineW == 0) cw else lineW + hGapPx + cw
                    lineH = maxOf(lineH, ch)
                }
            }
            if (lineH > 0) {
                totalH += lineH
                measuredW = maxOf(measuredW, lineW)
            }
            val finalW = resolveSize(measuredW + paddingLeft + paddingRight, widthMeasureSpec)
            val finalH = resolveSize(totalH, heightMeasureSpec)
            setMeasuredDimension(finalW, finalH)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val availW = (r - l - paddingLeft - paddingRight).coerceAtLeast(0)
            var x = paddingLeft
            var y = paddingTop
            var lineH = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (x > paddingLeft && x - paddingLeft + cw > availW) {
                    x = paddingLeft
                    y += lineH + vGapPx
                    lineH = 0
                }
                child.layout(x, y, x + cw, y + ch)
                x += cw + hGapPx
                lineH = maxOf(lineH, ch)
            }
        }
    }
}
