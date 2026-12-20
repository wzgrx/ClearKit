package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.lang.reflect.Method
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 限制送入 Binder 的正文长度，保留完整的 UTF-16 字符。部分宿主在获取服务时就会抛异常。 */
internal fun tryCopyHostText(
    context: Context,
    label: String,
    text: String,
    maxChars: Int = 256 * 1024,
): Boolean {
    return try {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
        val content = if (text.length <= maxChars) text else {
            var end = maxChars.coerceAtLeast(0)
            if (end > 0 && text[end - 1].isHighSurrogate()) end--
            text.substring(0, end) + "\n…(已截断至剪贴板安全上限)"
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(label, content))
        true
    } catch (_: Exception) {
        false
    }
}

/**
 * 可控开关设置行句柄（v2.5.0）：
 * 由 [HostUi.toggleRow] 返回，允许外部以编程方式同步或回滚开关态（不重复触发 `onChange`）及动态刷新副标题。
 */
class ToggleRow(
    val view: LinearLayout,
    val summaryView: TextView?,
    private val getState: () -> Boolean,
    private val applyState: (checked: Boolean, animate: Boolean) -> Unit,
) {
    /** 当前开关状态（只读实时查询，修改请调用 [setChecked]）。 */
    val checked: Boolean
        get() = getState()

    /** 编程方式设置开关态并可选是否播放过渡动画（同步刷新视觉与无障碍状态，不触发点击回调）。 */
    @JvmOverloads
    fun setChecked(checked: Boolean, animate: Boolean = true) {
        applyState(checked, animate)
    }

    /** 动态更新或隐藏副标题说明。 */
    fun setSummary(summary: String?) {
        val tv = summaryView ?: return
        tv.text = summary.orEmpty()
        tv.visibility = if (summary.isNullOrEmpty()) View.GONE else View.VISIBLE
    }
}

/**
 * 宿主端可动态更新进度的胶囊进度条（v2.5.0，直接继承 `FrameLayout` 100% 兼容既有返回类型）：
 * 支持通过 [setProgress] 120Hz 弹簧平滑过渡或零帧直达（自动遵守 [HostMotionPolicy.isReduceMotion]）。
 */
@SuppressLint("ViewConstructor")
class HostProgressBarView internal constructor(
    context: Context,
    private val ui: HostUi,
    initialProgress: Float,
    tone: HostToastTone,
    heightPx: Int,
) : FrameLayout(context) {
    private val fillView = View(context)
    private var currentProgress: Float = normalizeProgress(initialProgress)
    private var spring: HostViewSpring? = null

    val progress: Float get() = currentProgress

    init {
        background = ui.rounded(ui.colors.muted, 999f)
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx)
        fillView.background = ui.rounded(resolveToneFill(tone), 999f)
        addView(fillView, LayoutParams(0, heightPx))
        spring = HostViewSpring(stiffness = 280f, dampingRatio = 1f, threshold = 0.002f) { p ->
            currentProgress = normalizeProgress(p)
            applyFillWidth()
        }
    }

    /** 动态更新进度（0f..1f），[animate] 为真且未开启减敏时走物理弹簧平滑过渡。 */
    @JvmOverloads
    fun setProgress(progress: Float, animate: Boolean = true) {
        val target = normalizeProgress(progress)
        if (!animate || HostMotionPolicy.isReduceMotion(context) || !isAttachedToWindow) {
            spring?.cancel()
            currentProgress = target
            applyFillWidth()
            return
        }
        spring?.animate(currentProgress, target)
    }

    /** 动态切换语义色调。 */
    fun setTone(tone: HostToastTone) {
        fillView.background = ui.rounded(resolveToneFill(tone), 999f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyFillWidth()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        spring?.cancel()
    }

    private fun applyFillWidth() {
        val w = width
        if (w <= 0) return
        val safeProgress = normalizeProgress(currentProgress)
        val targetW = (w * safeProgress).roundToInt().coerceIn(0, w)
        val lp = fillView.layoutParams as? LayoutParams ?: return
        if (lp.width != targetW) {
            lp.width = targetW
            fillView.layoutParams = lp
        }
    }

    private fun normalizeProgress(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    private fun resolveToneFill(tone: HostToastTone): Int = when (tone) {
        HostToastTone.OK -> ui.colors.ok
        HostToastTone.WARN -> ui.colors.warn
        HostToastTone.DANGER -> ui.colors.danger
        HostToastTone.INFO -> ui.colors.accent
    }
}

/** 宿主端分页列表切片快照（v2.5.0，100% JVM 可单测）。 */
data class HostPagedSlice<T>(
    val page: Int,
    val pageSize: Int,
    val totalItems: Int,
    val totalPages: Int,
    val items: List<T>,
) {
    val hasPrevious: Boolean get() = page > 0
    val hasNext: Boolean get() = page + 1 < totalPages
}

/** 宿主端大列表分页切片纯函数（防宿主主线程一次 inflate 数百个 View 触发 ANR）。 */
object HostPagination {
    const val TREE_PAGE_SIZE = 32
    const val PICKER_PAGE_SIZE = 12

    fun <T> slice(items: List<T>, page: Int, pageSize: Int = TREE_PAGE_SIZE): HostPagedSlice<T> {
        val safeSize = pageSize.coerceAtLeast(1)
        val total = items.size
        val totalPages = if (total == 0) 1 else 1 + (total - 1) / safeSize
        val safePage = page.coerceIn(0, totalPages - 1)
        val startLong = safePage.toLong() * safeSize.toLong()
        val start = startLong.coerceAtMost(total.toLong()).toInt()
        val end = (startLong + safeSize.toLong()).coerceAtMost(total.toLong()).toInt()
        val pageItems = if (start < end) items.subList(start, end).toList() else emptyList()
        return HostPagedSlice(
            page = safePage,
            pageSize = safeSize,
            totalItems = total,
            totalPages = totalPages,
            items = pageItems,
        )
    }
}

/**
 * 宿主进程纯代码 Android View 原子组件工厂（零 Compose、零 AndroidX、零 `R.*` 资源依赖）：
 * - v2.5.0 默认通过 [HostContextIsolation] 隔离宿主 Theme、`AndroidAutoSize` 异常 density 与极端 fontScale，
 *   并解包 `Activity.baseContext` 实现子 View 百倍构造加速；
 * - 全部图标改用 [HostIcons] 纯 `Canvas`/`Path` 矢量绘制，彻底消除定制 ROM 缺字豆腐块；
 * - 完整覆盖 API 36 无障碍开关状态适配、RTL 镜像与原地状态更新。
 */
class HostUi @JvmOverloads constructor(
    val context: Context,
    val colors: ClearViewColors,
    val isolateContext: Boolean = true,
) {
    /** 经宿主隔离与夹紧后的安全排版度量。 */
    val metrics: HostUiMetrics = if (isolateContext) {
        HostContextIsolation.resolveSafeMetrics(context)
    } else {
        val dm = context.resources?.displayMetrics
        val cfg = context.resources?.configuration
        val d = dm?.density?.takeIf { it.isFinite() && it > 0f } ?: 1f
        val fs = cfg?.fontScale?.takeIf { it.isFinite() && it > 0f } ?: 1f
        HostUiMetrics(
            density = d,
            scaledDensity = d * fs,
            fontScale = fs,
            isRtl = cfg != null && cfg.layoutDirection == View.LAYOUT_DIRECTION_RTL,
        )
    }

    /** 构造普通子 View 使用的干净主题安全上下文（已解包 `Activity.baseContext`）。 */
    val viewContext: Context = if (isolateContext) {
        HostContextIsolation.wrapTheme(context, colors.dark)
    } else {
        context
    }

    private val density: Float = metrics.density

    fun dp(value: Float): Int = (value * density).roundToInt()
    fun dp(value: Int): Int = (value * density).roundToInt()
    fun dpF(value: Float): Float = value * density

    /** 将逻辑 sp 按夹紧后的 `metrics.scaledDensity` 换算为像素，避免宿主字体覆写撑爆布局。 */
    fun spPx(sp: Float): Float = sp * metrics.scaledDensity

    /** 构造纯代码 24×24 圆头矢量图标视图。 */
    @JvmOverloads
    fun icon(
        icon: HostIcon,
        tintColor: Int = colors.textSecondary,
        sizeDp: Int = 20,
        strokeWidthDp: Float = 2f,
    ): HostIconView = HostIconView(
        context = viewContext,
        icon = icon,
        tintColor = tintColor,
        sizeDp = sizeDp,
        strokeWidthDp = strokeWidthDp,
    )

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
    fun pill(fillColor: Int, strokeColor: Int? = null, ripple: Boolean = true): Drawable {
        val base = rounded(fillColor, 999f, strokeColor)
        if (!ripple) return base
        val rippleColor = if (colors.dark) 0x26FFFFFF else 0x1A000000
        return RippleDrawable(ColorStateList.valueOf(rippleColor), base, rounded(0xFFFFFFFF.toInt(), 999f))
    }

    /**
     * 48dp 无障碍触区包裹视觉 [visualHeightDp]（32–34dp）紧凑胶囊背景（v2.5.0）：
     * 通过 `InsetDrawable` 上下缩进视觉胶囊，同时保持 View 自身 ≥ 48dp 触控高度，并无损保留已有内边距。
     */
    @JvmOverloads
    fun compactTarget(
        view: View,
        fillColor: Int,
        visualHeightDp: Int = 34,
        strokeColor: Int? = null,
    ) {
        val touchPx = dp(TOUCH_MIN_DP)
        view.minimumHeight = touchPx
        if (view is TextView) view.minHeight = touchPx
        val l = view.paddingLeft
        val t = view.paddingTop
        val r = view.paddingRight
        val b = view.paddingBottom
        view.background = insetPill(fillColor, visualHeightDp, strokeColor)
        view.setPadding(l, t, r, b)
    }

    /** 视觉高度 [visualHeightDp] 的胶囊背景，上下缩进到 48dp 触控区中（配合 [compactTarget] 使用）。 */
    @JvmOverloads
    fun insetPill(
        fillColor: Int,
        visualHeightDp: Int = 34,
        strokeColor: Int? = null,
        ripple: Boolean = true,
    ): Drawable {
        val safeVisual = visualHeightDp.coerceIn(24, TOUCH_MIN_DP)
        val insetY = dp(((TOUCH_MIN_DP - safeVisual) / 2f).coerceAtLeast(0f))
        val base = pill(fillColor, strokeColor = strokeColor, ripple = ripple)
        return InsetDrawable(base, 0, insetY, 0, insetY)
    }

    /** 统一风格文本控件（通过 [spPx] 免疫宿主异常 `fontScale` / `AndroidAutoSize`）。 */
    fun text(
        value: String,
        sp: Float = ViewType.BODY,
        color: Int = colors.text,
        bold: Boolean = false,
        maxLines: Int = Int.MAX_VALUE,
    ): TextView = TextView(viewContext).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PX, spPx(sp))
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
    ): LinearLayout = LinearLayout(viewContext).apply {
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
    ): LinearLayout = LinearLayout(viewContext).apply {
        orientation = LinearLayout.VERTICAL
        background = smoothRounded(fillColor, ViewRadius.CARD, borderColor, 0.5f)
        clipToOutline = true
        if (paddingDp > 0) setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
        builder()
    }

    /** 自动插入行间细分割线的卡片容器（v2.5.0，消除手写 `addView(divider())` 样板）。 */
    @JvmOverloads
    fun card(
        rows: List<View>,
        borderColor: Int? = if (colors.dark) null else colors.line,
        fillColor: Int = colors.surface,
        dividerIndentDp: Float = ViewSpace.GUTTER,
    ): LinearLayout = card(paddingDp = 0, borderColor = borderColor, fillColor = fillColor) {
        rows.forEachIndexed { idx, row ->
            addView(row)
            if (idx < rows.lastIndex) {
                addView(divider(dividerIndentDp))
            }
        }
    }

    /** 卡片内细分隔线（支持自定义左右缩进，默认 16dp）。 */
    fun divider(indentDp: Float = ViewSpace.GUTTER): View = View(viewContext).apply {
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
    ): EditText = EditText(viewContext).apply {
        val unfocusedBg = smoothRounded(colors.recessed, ViewRadius.FIELD, colors.fieldBorder, 1f)
        val focusedBg = smoothRounded(colors.surface, ViewRadius.FIELD, colors.accent, 1.5f)
        background = unfocusedBg
        clipToOutline = true
        setTextSize(TypedValue.COMPLEX_UNIT_PX, spPx(if (monospace) ViewType.MONO else ViewType.BODY))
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
    ): TextView = text(label, ViewType.LABEL, colors.textSecondary, bold = selected, maxLines = 1).apply {
        gravity = Gravity.CENTER
        minimumWidth = dp(44)
        minimumHeight = dp(44)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        applyChipStyle(this, selected = selected, danger = danger, filled = filled)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    /**
     * “点选即隐藏”删除线芯片（v2.5.0）：
     * 隐藏态呈现删除线与前置纯矢量 `✕` 图标，[locked] 态呈禁用灰且不可修改，并带完整 TalkBack 描述。
     */
    @JvmOverloads
    fun hideChip(
        label: String,
        hidden: Boolean,
        locked: Boolean = false,
        onToggle: (Boolean) -> Unit,
    ): TextView {
        var isHidden = hidden && !locked
        val closeIcon = HostIcons.drawable(HostIcon.Close, colors.danger, density, strokeWidthDp = 2.1f).apply {
            val sz = dp(12)
            setBounds(0, 0, sz, sz)
        }
        return text(label, ViewType.LABEL, colors.text, bold = false, maxLines = 1).apply {
            gravity = Gravity.CENTER
            compoundDrawablePadding = dp(5)
            setPadding(dp(14), 0, dp(14), 0)
            fun render() {
                setTextColor(if (isHidden || locked) colors.textDisabled else colors.text)
                paintFlags = if (isHidden) {
                    paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                } else {
                    paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                }
                setCompoundDrawablesRelative(if (isHidden) closeIcon else null, null, null, null)
                compactTarget(
                    view = this,
                    fillColor = if (isHidden) colors.seg else colors.surface,
                    visualHeightDp = 34,
                    strokeColor = if (isHidden) colors.danger else colors.chipBorder,
                )
                isSelected = isHidden
                contentDescription = label + when {
                    locked -> "，锁定不可隐藏"
                    isHidden -> "，已隐藏"
                    else -> "，正常显示"
                }
            }
            render()
            isEnabled = !locked
            isClickable = !locked
            isFocusable = !locked
            alpha = if (locked) 0.56f else 1f
            accessibilityDelegate = checkableDelegate(CheckBox::class.java.name) { isHidden }
            if (!locked) {
                setOnClickListener {
                    isHidden = !isHidden
                    render()
                    HostHaptics.perform(this, if (isHidden) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                    onToggle(isHidden)
                }
            }
        }
    }

    /** 宿主端分段选择器（`colors.seg` 轨道 + `colors.segOn` 激活块，每段 ≥44dp 触控高度，与 Compose `ClearSegmented` 同源）。 */
    fun segmented(
        labels: List<String>,
        selectedIndex: Int = 0,
        onSelect: (Int) -> Unit,
    ): LinearLayout {
        val container = LinearLayout(viewContext).apply {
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
                accessibilityDelegate = checkableDelegate(RadioButton::class.java.name) { current == idx }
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
        return LinearLayout(viewContext).apply {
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

    /**
     * 宿主端纯代码开关指示器（44×26 胶囊轨道 + 白圆钮，与 App 端 `ClearSwitch` 同源）：
     * 支持 RTL 方向自动镜像与 [HostMotionPolicy.isReduceMotion] 零帧直达。
     */
    fun switchThumb(initialChecked: Boolean): Pair<FrameLayout, (Boolean) -> Unit> {
        val (track, applyState) = createSwitchThumb(initialChecked)
        return track to { next -> applyState(next, true) }
    }

    private fun createSwitchThumb(initialChecked: Boolean): Pair<FrameLayout, (checked: Boolean, animate: Boolean) -> Unit> {
        val trackW = dp(44)
        val trackH = dp(26)
        val knobSize = dp(20)
        val margin = dp(3)
        val travel = (trackW - knobSize - margin * 2).toFloat()

        val track = FrameLayout(viewContext).apply {
            layoutParams = LinearLayout.LayoutParams(trackW, trackH)
        }
        val knob = View(viewContext).apply {
            background = rounded(0xFFFFFFFF.toInt(), 999f)
            elevation = dpF(2f)
            layoutParams = FrameLayout.LayoutParams(knobSize, knobSize, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = margin
            }
        }
        track.addView(knob)

        var lastChecked = initialChecked
        fun resolveTx(checked: Boolean): Float {
            if (!checked) return 0f
            val isRtl = track.layoutDirection == View.LAYOUT_DIRECTION_RTL || metrics.isRtl
            return if (isRtl) -travel else travel
        }

        fun applyState(checked: Boolean, animate: Boolean) {
            lastChecked = checked
            track.background = rounded(if (checked) colors.accent else colors.switchOff, 999f)
            val tx = resolveTx(checked)
            if (animate && !HostMotionPolicy.isReduceMotion(context)) {
                knob.animate()?.translationX(tx)?.setDuration(180L)?.setInterpolator(HostSpringInterpolator(0.82f, 10f))?.start()
            } else {
                knob.animate()?.cancel()
                knob.translationX = tx
            }
        }
        track.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val desired = resolveTx(lastChecked)
            if (knob.translationX != desired) {
                knob.translationX = desired
            }
        }
        applyState(initialChecked, animate = false)
        return track to ::applyState
    }

    /** 宿主端可控开关设置行（v2.5.0）：返回 [ToggleRow] 句柄，支持编程同步状态与 API 36 无障碍开关播报。 */
    @JvmOverloads
    fun toggleRow(
        title: String,
        summary: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        badge: String? = null,
        changed: Boolean = false,
        onChange: (Boolean) -> Unit,
    ): ToggleRow {
        var current = checked
        val (toggleView, applyToggleState) = createSwitchThumb(checked)
        val summaryTv = text(summary.orEmpty(), ViewType.CAPTION, if (enabled) colors.textSecondary else colors.textDisabled, maxLines = 2).apply {
            setPadding(0, dp(2), 0, 0)
            visibility = if (summary.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        val row = LinearLayout(viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
            val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
            background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, rounded(0xFFFFFFFF.toInt(), 0f))

            val col = LinearLayout(viewContext).apply {
                orientation = LinearLayout.VERTICAL
                val titleRow = LinearLayout(viewContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    if (changed) {
                        addView(
                            View(viewContext).apply { background = rounded(colors.accent, 999f) },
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
                addView(summaryTv)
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
            accessibilityDelegate = checkableDelegate(Switch::class.java.name) { current }
        }

        fun applyVisual(next: Boolean, animate: Boolean) {
            current = next
            applyToggleState(next, animate)
            row.contentDescription = "$title ${if (current) "已开启" else "已关闭"}"
        }

        if (enabled) {
            row.setOnClickListener {
                applyVisual(!current, animate = true)
                HostHaptics.perform(row, if (current) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                onChange(current)
            }
        }
        return ToggleRow(row, summaryTv, getState = { current }, applyState = ::applyVisual)
    }

    /** 宿主端开关设置行：整行可点，自带分级触觉、API 36 无障碍开关状态、可选徽标与改动圆点指示。 */
    fun switchRow(
        title: String,
        summary: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        badge: String? = null,
        changed: Boolean = false,
        onChange: (Boolean) -> Unit,
    ): LinearLayout = toggleRow(
        title = title,
        summary = summary,
        checked = checked,
        enabled = enabled,
        badge = badge,
        changed = changed,
        onChange = onChange,
    ).view

    /** 宿主端普通点击操作行（右侧带语义色值与纯矢量箭头，支持徽标、改动指示点与禁用态）。 */
    fun actionRow(
        title: String,
        summary: String? = null,
        value: String? = null,
        enabled: Boolean = true,
        badge: String? = null,
        changed: Boolean = false,
        valueTone: HostToastTone? = null,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(viewContext).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
        val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
        background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, rounded(0xFFFFFFFF.toInt(), 0f))

        val col = LinearLayout(viewContext).apply {
            orientation = LinearLayout.VERTICAL
            val titleRow = LinearLayout(viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (changed) {
                    addView(
                        View(viewContext).apply { background = rounded(colors.accent, 999f) },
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
        addView(
            icon(HostIcon.Chevron, if (enabled) colors.textTertiary else colors.textDisabled, sizeDp = 16, strokeWidthDp = 2f),
            LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(2) },
        )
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

    /** 宿主端带前置场景色块与可选胶囊值徽章的操作行（v2.5.0）。 */
    @JvmOverloads
    fun hueActionRow(
        title: String,
        hue: ViewHue,
        symbol: String,
        summary: String? = null,
        value: String? = null,
        valuePill: Boolean = false,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ): LinearLayout = actionRow(
        title = title,
        summary = summary,
        value = if (valuePill) null else value,
        enabled = enabled,
        onClick = onClick,
    ).apply {
        val tile = hueTile(symbol, hue, sizeDp = 34)
        addView(
            tile,
            0,
            LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(12) },
        )
        if (valuePill && !value.isNullOrBlank()) {
            val pillView = badge(value, HostToastTone.INFO)
            val insertAt = (childCount - 1).coerceAtLeast(0)
            addView(
                pillView,
                insertAt,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8)
                    marginEnd = dp(4)
                },
            )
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
        val low = min.toLong()
        val high = maxOf(max.toLong(), low)
        val clamped = value.toLong().coerceIn(low, high).toInt()
        val seekMax = sliderSeekMax(min, max)
        val initialProgress = sliderValueToProgress(min, max, clamped)
        val badge = text(format(clamped), ViewType.CAPTION, colors.accentInk, bold = true, maxLines = 1).apply {
            background = rounded(colors.accentSoft, ViewRadius.BLOCK)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        val seek = SeekBar(viewContext).apply {
            this.max = seekMax
            progress = initialProgress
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
                    val v = sliderProgressToValue(min, max, p)
                    badge.text = format(v)
                    if (fromUser) onChange(v)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val v = sliderProgressToValue(min, max, sb?.progress ?: initialProgress)
                    onCommit?.invoke(v)
                }
            })
        }
        return LinearLayout(viewContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
            val topRow = LinearLayout(viewContext).apply {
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

    /** 宿主端搜索框（内置纯矢量放大镜图标、44dp 清空热区与 `IME_ACTION_SEARCH`，v2.5.0 消除 Unicode 缺字风险）。 */
    fun searchBar(
        hint: String = "搜索…",
        initial: String = "",
        onSearch: ((String) -> Unit)? = null,
        onQueryChanged: (String) -> Unit,
    ): LinearLayout {
        val unfocusedBg = smoothRounded(colors.recessed, ViewRadius.FIELD, colors.fieldBorder, 1f)
        val focusedBg = smoothRounded(colors.surface, ViewRadius.FIELD, colors.accent, 1.5f)
        val clearVisual = FrameLayout(viewContext).apply {
            background = pill(colors.muted, ripple = false)
            addView(
                icon(HostIcon.Close, colors.textSecondary, sizeDp = 13, strokeWidthDp = 2.2f),
                FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER),
            )
        }
        val clearBtn = FrameLayout(viewContext).apply {
            visibility = if (initial.isNotEmpty()) View.VISIBLE else View.GONE
            isClickable = true
            isFocusable = true
            contentDescription = "清空搜索"
            addView(clearVisual, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }
        val edit = EditText(viewContext).apply {
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_PX, spPx(ViewType.BODY))
            setTextColor(colors.text)
            setHintTextColor(colors.textTertiary)
            this.hint = hint
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(8), dp(10), dp(4), dp(10))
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
        return LinearLayout(viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            background = unfocusedBg
            clipToOutline = true
            setPadding(dp(12), dp(1), dp(2), dp(1))
            addView(icon(HostIcon.Search, colors.textSecondary, sizeDp = 18), LinearLayout.LayoutParams(dp(18), dp(18)))
            addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(clearBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
            edit.setOnFocusChangeListener { _, hasFocus ->
                background = if (hasFocus) focusedBg else unfocusedBg
            }
        }
    }

    /** 宿主端可横滑芯片条（v2.5.0 原地样式更新，绝不销毁重建子 View，保留焦点与水波纹连续性）。 */
    fun chipRow(
        labels: List<String>,
        selectedIndex: Int = 0,
        onSelect: (Int) -> Unit,
    ): HorizontalScrollView {
        var current = selectedIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
        val row = LinearLayout(viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chipViews = ArrayList<TextView>(labels.size)
        fun syncStyles() {
            chipViews.forEachIndexed { idx, tv ->
                applyChipStyle(tv, selected = idx == current, danger = false, filled = false)
            }
        }
        labels.forEachIndexed { idx, label ->
            val cView = chip(label = label, selected = idx == current) {
                if (current != idx) {
                    current = idx
                    HostHaptics.perform(row, HostHaptic.TICK)
                    syncStyles()
                    onSelect(idx)
                }
            }
            cView.accessibilityDelegate = checkableDelegate(RadioButton::class.java.name) { current == idx }
            chipViews.add(cView)
            row.addView(
                cView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < labels.lastIndex) marginEnd = dp(ViewSpace.CHIP)
                },
            )
        }
        return HorizontalScrollView(viewContext).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(row)
        }
    }

    /** 宿主端自动换行流式芯片组（v2.5.0 原地样式更新，绝不右缘裁切、不销毁重建）。 */
    fun flowChipGroup(
        labels: List<String>,
        selectedIndices: Set<Int> = emptySet(),
        singleSelect: Boolean = false,
        onToggle: (index: Int, selected: Set<Int>) -> Unit,
    ): ViewGroup {
        val selected = LinkedHashSet(selectedIndices)
        val group = FlowChipLayout(viewContext, dp(ViewSpace.CHIP), dp(ViewSpace.CHIP))
        val chipViews = ArrayList<TextView>(labels.size)
        fun syncStyles() {
            chipViews.forEachIndexed { idx, tv ->
                applyChipStyle(tv, selected = idx in selected, danger = false, filled = false)
            }
        }
        labels.forEachIndexed { idx, label ->
            val cView = chip(label = label, selected = idx in selected) {
                if (singleSelect) {
                    selected.clear()
                    selected.add(idx)
                } else if (idx in selected) {
                    selected.remove(idx)
                } else {
                    selected.add(idx)
                }
                HostHaptics.perform(group, if (idx in selected) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                syncStyles()
                onToggle(idx, selected.toSet())
            }
            val role = if (singleSelect) RadioButton::class.java.name else CheckBox::class.java.name
            cView.accessibilityDelegate = checkableDelegate(role) { idx in selected }
            chipViews.add(cView)
            group.addView(cView)
        }
        return group
    }

    /** 宿主端等宽代码/诊断输出块（支持内置复制与最大高度滚动，规范 v2.3.0）。 */
    fun codeBlock(
        code: String,
        title: String? = null,
        copyable: Boolean = true,
        maxHeightDp: Int = 240,
        onCopy: ((String) -> Unit)? = null,
    ): LinearLayout {
        val header = if (!title.isNullOrBlank() || copyable) {
            LinearLayout(viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    text(title.orEmpty(), ViewType.CAPTION, colors.textSecondary, bold = true, maxLines = 1),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                if (copyable) addView(copyButton(title, code, onCopy))
            }
        } else null
        return codePanel(code, maxHeightDp, header)
    }

    private object LogActionAccessibility : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Button::class.java.name
            info.isEnabled = host.isEnabled
            info.isClickable = host.isEnabled && host.isClickable
        }

        override fun onInitializeAccessibilityEvent(host: View, event: AccessibilityEvent) {
            super.onInitializeAccessibilityEvent(host, event)
            event.className = Button::class.java.name
            event.isEnabled = host.isEnabled
        }
    }

    private fun logAction(label: String, danger: Boolean = false): TextView =
        text(label, ViewType.MICRO, if (danger) colors.onDangerSoft else colors.accentInk, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            minimumWidth = dp(TOUCH_MIN_DP)
            minWidth = minimumWidth
            compactTarget(this, if (danger) colors.dangerSoft else colors.accentSoft, visualHeightDp = 32)
            accessibilityDelegate = LogActionAccessibility
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            isFocusable = true
        }

    private fun copyButton(title: String?, code: String, onCopy: ((String) -> Unit)?): TextView =
        logAction("复制").apply {
            setOnClickListener {
                val copied = tryCopyHostText(this@HostUi.context, title ?: "ClearKit", code)
                HostHaptics.perform(this, if (copied) HostHaptic.CONFIRM else HostHaptic.REJECT)
                text = if (copied) "已复制" else "复制失败"
                if (copied) onCopy?.invoke(code)
            }
        }

    private fun codePanel(code: String, maxHeightDp: Int, header: View?): LinearLayout = LinearLayout(viewContext).apply {
        orientation = LinearLayout.VERTICAL
        background = smoothRounded(colors.codeSurface, ViewRadius.FIELD, colors.codeBorder, 0.75f)
        clipToOutline = true

        if (header != null) {
            header.setPadding(dp(12), dp(7), dp(10), dp(7))
            addView(header)
            addView(View(viewContext).apply {
                setBackgroundColor(colors.codeBorder)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(0.5f).coerceAtLeast(1))
            })
        }

        val codeTv = TextView(viewContext).apply {
            text = code
            setTextSize(TypedValue.COMPLEX_UNIT_PX, spPx(ViewType.MONO))
            setTextColor(colors.codeText)
            typeface = Typeface.MONOSPACE
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val scroll = object : ScrollView(viewContext) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cap = dp(maxHeightDp)
                val capped = constrainHeightMeasureSpec(heightMeasureSpec, cap)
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

    /** 可管理日志。容量由调用方提供，清空后由调用方更新数据和视图。 */
    @ClearExperimentalApi
    fun manageableLogBlock(
        lines: List<String>,
        title: String? = "运行日志",
        storageBadge: String? = null,
        maxHeightDp: Int = 260,
        copyable: Boolean = true,
        clearLabel: String = "清空",
        onCopy: ((String) -> Unit)? = null,
        onClear: (() -> Unit)? = null,
    ): LinearLayout {
        val code = if (lines.isEmpty()) "(暂无日志)" else lines.joinToString("\n")
        val header = FlowChipLayout(viewContext, dp(ViewSpace.CHIP), dp(6))
        val showCopy = copyable && lines.isNotEmpty()
        fun addItem(item: View) {
            header.addView(item, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        fun addLabel(label: TextView) {
            if (!showCopy && onClear == null) return addItem(label)
            // 让标题和容量微标与操作按钮居中对齐，保留微标原本的背景尺寸。
            addItem(FrameLayout(viewContext).apply {
                minimumHeight = dp(TOUCH_MIN_DP)
                addView(label, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL,
                ))
            })
        }
        if (!title.isNullOrBlank()) addLabel(text(title, ViewType.CAPTION, colors.textSecondary, bold = true))
        if (!storageBadge.isNullOrBlank()) addLabel(badge(storageBadge))
        if (showCopy) addItem(copyButton(title, code, onCopy))
        if (onClear != null) {
            addItem(logAction(clearLabel.trim().ifEmpty { "清空" }, danger = true).apply {
                if (lines.isEmpty() && storageBadge.isNullOrBlank()) {
                    isEnabled = false
                    alpha = 0.5f
                } else {
                    setOnClickListener {
                        HostHaptics.perform(this, HostHaptic.TICK)
                        onClear()
                    }
                }
            })
        }
        return codePanel(code, maxHeightDp, header.takeIf { it.childCount > 0 })
    }

    /** 宿主端 KPI 指标格（`colors.recessed` 凹陷底 + G² 14dp 圆角 + 等宽数值，规范 v2.3.0）。 */
    fun metricTile(
        label: String,
        value: String,
        sub: String? = null,
        selected: Boolean = false,
        valueColor: Int? = null,
        onClick: (() -> Unit)? = null,
    ): LinearLayout = LinearLayout(viewContext).apply {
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
    fun metricRow(tiles: List<View>): LinearLayout = LinearLayout(viewContext).apply {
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
    ): LinearLayout = LinearLayout(viewContext).apply {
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
    fun loadingRow(label: String = "正在读取…"): LinearLayout = LinearLayout(viewContext).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(18), dp(16), dp(18))
        val spinner = ProgressBar(viewContext).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(colors.accent)
        }
        addView(spinner, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) })
        addView(text(label, ViewType.BODY, colors.textSecondary, maxLines = 1))
    }

    /** 宿主端多选框设置行（v2.5.0 纯矢量对勾 + API 36 无障碍复选框状态）。 */
    fun checkboxRow(
        title: String,
        summary: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        badge: String? = null,
        onChange: (Boolean) -> Unit,
    ): LinearLayout {
        var current = checked
        val checkIcon = icon(HostIcon.Check, colors.onAccent, sizeDp = 14, strokeWidthDp = 2.4f)
        val box = FrameLayout(viewContext).apply {
            addView(checkIcon, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        }
        fun renderBox() {
            checkIcon.visibility = if (current) View.VISIBLE else View.INVISIBLE
            box.background = rounded(
                fillColor = if (current) colors.accent else colors.surface,
                radiusDp = 6f,
                strokeColor = if (current) colors.accent else colors.outline,
                strokeWidthDp = 1.8f,
            )
        }
        renderBox()
        return LinearLayout(viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
            val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
            background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, rounded(0xFFFFFFFF.toInt(), 0f))
            val col = LinearLayout(viewContext).apply {
                orientation = LinearLayout.VERTICAL
                val row = LinearLayout(viewContext).apply {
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
            contentDescription = "$title ${if (current) "已选中" else "未选中"}"
            accessibilityDelegate = checkableDelegate(CheckBox::class.java.name) { current }
            if (enabled) {
                setOnClickListener {
                    current = !current
                    renderBox()
                    contentDescription = "$title ${if (current) "已选中" else "未选中"}"
                    HostHaptics.perform(this, if (current) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF)
                    onChange(current)
                }
            }
        }
    }

    /** 可原地切换选中态的选项行句柄（内部用于多选弹窗/面板避免每次勾选重建整张列表）。 */
    internal class SelectableOptionRow(
        val view: LinearLayout,
        private val updateSelection: (Boolean) -> Unit,
    ) {
        fun setSelectedState(selected: Boolean) {
            updateSelection(selected)
        }
    }

    /** 构造可原地刷新选中态的选项行（保留无障碍焦点与父容器结构）。 */
    internal fun selectableOptionRow(
        label: String,
        selected: Boolean,
        multi: Boolean = false,
        detail: String? = null,
        onClick: () -> Unit,
    ): SelectableOptionRow {
        var current = selected
        val labelTv = text(label, ViewType.BODY, colors.text, bold = selected, maxLines = 2)
        val checkMark: View = if (multi) {
            icon(HostIcon.Check, colors.onAccent, sizeDp = 14, strokeWidthDp = 2.4f)
        } else {
            View(viewContext).apply { background = rounded(colors.onAccent, 999f) }
        }
        val indicator = FrameLayout(viewContext).apply {
            val markSize = if (multi) dp(14) else dp(8)
            addView(checkMark, FrameLayout.LayoutParams(markSize, markSize, Gravity.CENTER))
        }
        val role = if (multi) CheckBox::class.java.name else RadioButton::class.java.name
        val row = LinearLayout(viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
            val rippleColor = if (colors.dark) 0x1AFFFFFF else 0x12000000
            background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, rounded(0xFFFFFFFF.toInt(), 0f))
            val col = LinearLayout(viewContext).apply {
                orientation = LinearLayout.VERTICAL
                addView(labelTv)
                if (!detail.isNullOrBlank()) {
                    addView(text(detail, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply { setPadding(0, dp(2), 0, 0) })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
            addView(indicator, LinearLayout.LayoutParams(dp(22), dp(22)))
            isClickable = true
            isFocusable = true
            accessibilityDelegate = checkableDelegate(role) { current }
            setOnClickListener {
                HostHaptics.perform(this, HostHaptic.TICK)
                onClick()
            }
        }
        fun applyVisual(next: Boolean) {
            current = next
            labelTv.typeface = if (next) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            indicator.background = rounded(
                fillColor = if (next) colors.accent else colors.surface,
                radiusDp = if (multi) 6f else 999f,
                strokeColor = if (next) colors.accent else colors.outline,
                strokeWidthDp = 1.8f,
            )
            checkMark.visibility = if (next) View.VISIBLE else View.INVISIBLE
            row.isSelected = next
            row.contentDescription = "$label ${if (next) "已选中" else "未选中"}"
        }
        applyVisual(selected)
        return SelectableOptionRow(row, ::applyVisual)
    }

    /** 宿主端单选/多选弹层选项行（v2.5.0 纯矢量图标 + API 36 无障碍状态）。 */
    fun optionRow(
        label: String,
        selected: Boolean,
        multi: Boolean = false,
        detail: String? = null,
        onClick: () -> Unit,
    ): LinearLayout = selectableOptionRow(
        label = label,
        selected = selected,
        multi = multi,
        detail = detail,
        onClick = onClick,
    ).view

    /** 宿主端可折叠手风琴卡片（v2.5.0 纯矢量箭头 + 减敏感知，与 Compose `ExpandableCard` 对齐）。 */
    fun expandableCard(
        title: String,
        subtitle: String? = null,
        badge: String? = null,
        initiallyExpanded: Boolean = false,
        builder: LinearLayout.() -> Unit,
    ): LinearLayout {
        var expanded = initiallyExpanded
        val arrow = icon(HostIcon.Chevron, colors.textTertiary, sizeDp = 18).apply {
            rotation = if (expanded) 90f else 0f
        }
        val bodyWrapper = LinearLayout(viewContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (expanded) View.VISIBLE else View.GONE
            addView(divider(indentDp = 0f))
            val inner = LinearLayout(viewContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(ViewSpace.GUTTER), dp(12), dp(ViewSpace.GUTTER), dp(12))
                builder()
            }
            addView(inner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return card {
            val header = LinearLayout(viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(54)
                setPadding(dp(ViewSpace.GUTTER), dp(10), dp(ViewSpace.GUTTER), dp(10))
                isClickable = true
                isFocusable = true
                val col = LinearLayout(viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    val tRow = LinearLayout(viewContext).apply {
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
                addView(arrow, LinearLayout.LayoutParams(dp(18), dp(18)))
                setOnClickListener {
                    expanded = !expanded
                    HostHaptics.perform(this, HostHaptic.TICK)
                    bodyWrapper.visibility = if (expanded) View.VISIBLE else View.GONE
                    val targetRot = if (expanded) 90f else 0f
                    if (HostMotionPolicy.isReduceMotion(this@HostUi.context)) {
                        arrow.rotation = targetRot
                    } else {
                        arrow.animate().rotation(targetRot).setDuration(180L).start()
                    }
                }
            }
            addView(header)
            addView(bodyWrapper)
        }
    }

    /** 宿主端语义水平进度条（v2.5.0 返回 [HostProgressBarView]，继承 `FrameLayout` 100% 兼容并支持动态更新进度）。 */
    fun progressBar(
        progress: Float,
        tone: HostToastTone = HostToastTone.INFO,
        heightDp: Float = 6f,
    ): HostProgressBarView {
        val safeHeightDp = if (heightDp.isFinite()) heightDp else 6f
        return HostProgressBarView(
            context = viewContext,
            ui = this,
            initialProgress = progress,
            tone = tone,
            heightPx = dp(safeHeightDp).coerceAtLeast(2),
        )
    }

    /** 宿主端底部分页控制条（v2.5.0，44dp 触控区，长按上一页/下一页直达首页/末页）。 */
    fun pagerBar(
        page: Int,
        totalPages: Int,
        onPageChange: (Int) -> Unit,
    ): LinearLayout {
        val safeTotal = totalPages.coerceAtLeast(1)
        val safePage = page.coerceIn(0, safeTotal - 1)
        val hasPrev = safePage > 0
        val hasNext = safePage + 1 < safeTotal
        return LinearLayout(viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(6))

            val prevBtn = pillButton("上一页", primary = false, outline = true) {
                if (hasPrev) {
                    HostHaptics.perform(this, HostHaptic.TICK)
                    onPageChange(safePage - 1)
                }
            }.apply {
                isEnabled = hasPrev
                alpha = if (hasPrev) 1f else 0.42f
                contentDescription = "上一页，长按跳到首页"
                setOnLongClickListener {
                    if (hasPrev) {
                        HostHaptics.perform(this, HostHaptic.LONG_PRESS)
                        onPageChange(0)
                        true
                    } else {
                        false
                    }
                }
            }

            val pageText = text("${safePage + 1} / $safeTotal", ViewType.LABEL, colors.textSecondary, bold = true, maxLines = 1).apply {
                gravity = Gravity.CENTER
            }

            val nextBtn = pillButton("下一页", primary = false, outline = true) {
                if (hasNext) {
                    HostHaptics.perform(this, HostHaptic.TICK)
                    onPageChange(safePage + 1)
                }
            }.apply {
                isEnabled = hasNext
                alpha = if (hasNext) 1f else 0.42f
                contentDescription = "下一页，长按跳到末页"
                setOnLongClickListener {
                    if (hasNext) {
                        HostHaptics.perform(this, HostHaptic.LONG_PRESS)
                        onPageChange(safeTotal - 1)
                        true
                    } else {
                        false
                    }
                }
            }

            addView(prevBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(pageText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(nextBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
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
        return LinearLayout(viewContext).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(colors.muted, 999f)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp).coerceAtLeast(4))
            valid.forEachIndexed { idx, (weight, color) ->
                val share = (weight / total).coerceAtLeast(0.02f)
                addView(
                    View(viewContext).apply { setBackgroundColor(color) },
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

    /**
     * 构造兼容 Android 16 (API 36) 的可选中无障碍代理（v2.5.0）：
     * - 写入 `className`、`isCheckable = true` 与动态 `isChecked`；
     * - 在 API 36+ 通过反射安全调用 `AccessibilityNodeInfo.setChecked(CHECKED_STATE_TRUE/FALSE)`，
     *   兼容不同 `compileSdk`（34–37）构建且绝不崩溃。
     */
    fun checkableDelegate(
        roleClassName: String,
        checkedProvider: () -> Boolean,
    ): View.AccessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = roleClassName
            info.isCheckable = true
            applyCheckedStateCompat(info, checkedProvider())
        }

        override fun onInitializeAccessibilityEvent(host: View, event: AccessibilityEvent) {
            super.onInitializeAccessibilityEvent(host, event)
            event.className = roleClassName
            event.isChecked = checkedProvider()
        }
    }

    private fun applyChipStyle(
        tv: TextView,
        selected: Boolean,
        danger: Boolean,
        filled: Boolean,
    ) {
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
        tv.setTextColor(fg)
        tv.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        tv.background = pill(bg, strokeColor = stroke)
        tv.isSelected = selected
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
            val totalW = r - l
            val availW = (totalW - paddingLeft - paddingRight).coerceAtLeast(0)
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            var usedW = 0
            var y = paddingTop
            var lineH = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (usedW > 0 && usedW + hGapPx + cw > availW) {
                    usedW = 0
                    y += lineH + vGapPx
                    lineH = 0
                }
                val startOffset = if (usedW == 0) 0 else usedW + hGapPx
                val left = computeFlowChildLeft(
                    containerWidth = totalW,
                    paddingLeft = paddingLeft,
                    paddingRight = paddingRight,
                    startOffset = startOffset,
                    childWidth = cw,
                    rtl = rtl,
                )
                child.layout(left, y, left + cw, y + ch)
                usedW = startOffset + cw
                lineH = maxOf(lineH, ch)
            }
        }
    }

    companion object {
        const val TOUCH_MIN_DP = 48
        private const val CHECKED_STATE_FALSE_COMPAT = 0
        private const val CHECKED_STATE_TRUE_COMPAT = 1

        /** 用 Long 计算整数滑块最大步数，防 `Int.MIN_VALUE..Int.MAX_VALUE` 与 `min == Int.MAX_VALUE` 溢出。 */
        internal fun sliderSeekMax(min: Int, max: Int): Int {
            val low = min.toLong()
            val high = maxOf(max.toLong(), low)
            val span = high - low
            return span.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

        /** 将业务整数值安全映射为 `SeekBar.progress`（超大跨度走高精度 Double 比例映射）。 */
        internal fun sliderValueToProgress(min: Int, max: Int, value: Int): Int {
            val low = min.toLong()
            val high = maxOf(max.toLong(), low)
            val span = high - low
            if (span <= 0L) return 0
            val offset = value.toLong().coerceIn(low, high) - low
            return if (span <= Int.MAX_VALUE.toLong()) {
                offset.toInt()
            } else {
                val seekMax = Int.MAX_VALUE
                ((offset.toDouble() / span.toDouble()) * seekMax.toDouble()).roundToInt().coerceIn(0, seekMax)
            }
        }

        /** 将 `SeekBar.progress` 安全反算为业务整数值，绝不发生 Int 溢出。 */
        internal fun sliderProgressToValue(min: Int, max: Int, progress: Int): Int {
            val low = min.toLong()
            val high = maxOf(max.toLong(), low)
            val span = high - low
            if (span <= 0L) return low.toInt()
            val seekMax = sliderSeekMax(min, max)
            val clampedP = progress.coerceIn(0, seekMax)
            return if (span <= Int.MAX_VALUE.toLong()) {
                (low + clampedP.toLong()).toInt()
            } else {
                val mapped = low + ((clampedP.toDouble() / seekMax.toDouble()) * span.toDouble()).roundToLong()
                mapped.coerceIn(low, high).toInt()
            }
        }

        /** 限高滚动容器的高度约束纯算法（100% JVM 可单测）：保留父级 `EXACTLY`/`AT_MOST` 硬约束。 */
        internal fun constrainHeightModeAndSize(mode: Int, size: Int, maxHeightPx: Int): Pair<Int, Int> {
            if (maxHeightPx <= 0) return mode to size
            return when (mode) {
                View.MeasureSpec.EXACTLY -> View.MeasureSpec.EXACTLY to minOf(size, maxHeightPx)
                View.MeasureSpec.AT_MOST -> View.MeasureSpec.AT_MOST to minOf(size, maxHeightPx)
                else -> View.MeasureSpec.AT_MOST to maxHeightPx
            }
        }

        /** 在限高滚动容器测量时保留父级 `EXACTLY`/`AT_MOST` 约束，防止子控件突破父级上限。 */
        internal fun constrainHeightMeasureSpec(heightMeasureSpec: Int, maxHeightPx: Int): Int {
            if (maxHeightPx <= 0) return heightMeasureSpec
            val (nextMode, nextSize) = constrainHeightModeAndSize(
                mode = View.MeasureSpec.getMode(heightMeasureSpec),
                size = View.MeasureSpec.getSize(heightMeasureSpec),
                maxHeightPx = maxHeightPx,
            )
            return View.MeasureSpec.makeMeasureSpec(nextSize, nextMode)
        }

        /** 将流式芯片行内逻辑偏移转换为 LTR/RTL 物理左坐标（100% JVM 可单测）。 */
        internal fun computeFlowChildLeft(
            containerWidth: Int,
            paddingLeft: Int,
            paddingRight: Int,
            startOffset: Int,
            childWidth: Int,
            rtl: Boolean,
        ): Int = if (rtl) {
            containerWidth - paddingRight - startOffset - childWidth
        } else {
            paddingLeft + startOffset
        }

        private val setCheckedIntMethod: Method? by lazy {
            try {
                AccessibilityNodeInfo::class.java.getMethod("setChecked", Int::class.javaPrimitiveType)
            } catch (_: Exception) {
                null
            }
        }

        internal fun applyCheckedStateCompat(info: AccessibilityNodeInfo, checked: Boolean) {
            if (Build.VERSION.SDK_INT >= 36) {
                val method = setCheckedIntMethod
                if (method != null) {
                    try {
                        method.invoke(info, if (checked) CHECKED_STATE_TRUE_COMPAT else CHECKED_STATE_FALSE_COMPAT)
                        return
                    } catch (_: Exception) {
                        // 反射失败时回退传统布尔接口。
                    }
                }
            }
            @Suppress("DEPRECATION")
            info.isChecked = checked
        }
    }
}
