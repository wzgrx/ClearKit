package io.github.wzgrx.clearkit.view

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * 宿主端干净窗口配置工具（规范 v2.3.0，反哺自 `InHostFloatingSurfaceKit.configureCleanDialogWindow`）：
 * 彻底剥离系统 `FLAG_DIM_BEHIND` 二次压暗叠层，将窗底置透明并由容器显式渲染 `colors.scrim`，
 * 根治浅色模式白卡被系统染成“灰泥底”的顽疾。
 */
object HostWindow {
    @JvmOverloads
    fun configureCleanDialogWindow(
        window: Window?,
        allowImeResize: Boolean = false,
        fullScreenLayout: Boolean = true,
    ) {
        window ?: return
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0f)
        if (fullScreenLayout) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        if (allowImeResize) {
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }
}

/**
 * 宿主进程零依赖统一模态对话框（规范 v2.3.0）：
 * - 基于 [HostWindow.configureCleanDialogWindow] 剥离系统灰泥底，浅色纯白卡与 `HostSheet` 亮度 100% 一致；
 * - G² 24dp 连续曲率平滑圆角（[SmoothRoundRectDrawable] + `clipToOutline = true`）、82% 限高滚动与 `HostInsets` 键盘避让；
 * - 统一取代宿主内裸 `Dialog(...)` 与 `AlertDialog.Builder`。
 */
class HostDialog private constructor(
    val dialog: Dialog,
    private val cleanup: () -> Unit,
) {
    val isShowing: Boolean get() = dialog.isShowing

    fun dismiss() {
        cleanup()
        if (dialog.isShowing) {
            try {
                dialog.dismiss()
            } catch (_: Exception) {
                // 宿主窗口可能已随页面销毁。
            }
        }
    }

    companion object {
        fun show(
            activity: Activity,
            title: String,
            colors: ClearViewColors,
            subtitle: String? = null,
            cancelable: Boolean = true,
            allowImeResize: Boolean = false,
            maxWidthDp: Int = 420,
            onDismiss: (() -> Unit)? = null,
            footer: (HostUi.(LinearLayout) -> Unit)? = null,
            buildContent: HostUi.(LinearLayout) -> Unit,
        ): HostDialog? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val ui = HostUi(activity, colors)
            val dlg = Dialog(activity)
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
            dlg.setCancelable(cancelable)
            dlg.setCanceledOnTouchOutside(cancelable)

            var cleanedUp = false
            var unobserveInsets: (() -> Unit)? = null
            fun release() {
                if (cleanedUp) return
                cleanedUp = true
                unobserveInsets?.invoke()
                unobserveInsets = null
            }

            val root = FrameLayout(activity).apply {
                setBackgroundColor(colors.scrim)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                isClickable = true
                if (cancelable) {
                    setOnClickListener { dlg.dismiss() }
                }
            }

            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = ui.smoothRounded(colors.surface, ViewRadius.HERO, colors.line, 0.5f)
                clipToOutline = true
                isClickable = true
                elevation = ui.dpF(12f)
                setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(18))
            }

            card.addView(ui.text(title, ViewType.TITLE, colors.text, bold = true, maxLines = 2))
            if (!subtitle.isNullOrEmpty()) {
                card.addView(
                    ui.text(subtitle, ViewType.BODY, colors.textSecondary).apply {
                        setLineSpacing(0f, 1.3f)
                        setPadding(0, ui.dp(6), 0, 0)
                    },
                )
            }

            val contentCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, ui.dp(10), 0, ui.dp(4))
            }
            ui.buildContent(contentCol)

            val scroll = ScrollView(activity).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(
                    contentCol,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            card.addView(
                scroll,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    topMargin = ui.dp(4)
                },
            )

            if (footer != null) {
                val footerCol = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, ui.dp(12), 0, 0)
                }
                ui.footer(footerCol)
                card.addView(
                    footerCol,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }

            val dm = activity.resources.displayMetrics
            val sideMargin = ui.dp(24)
            val cardWidth = minOf((dm.widthPixels - sideMargin * 2).coerceAtLeast(ui.dp(240)), ui.dp(maxWidthDp))
            val cardLp = FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            root.addView(card, cardLp)

            val basePad = ui.dp(20)
            unobserveInsets = HostInsets.observeInsets(root, includeIme = allowImeResize) { edge ->
                root.setPadding(edge.left, edge.top + basePad, edge.right, edge.bottom + basePad)
                val maxH = (((dm.heightPixels - edge.top - edge.bottom) * 0.82f).toInt()).coerceAtLeast(ui.dp(260))
                if (card.height > maxH && cardLp.height != maxH) {
                    cardLp.height = maxH
                    card.layoutParams = cardLp
                }
            }

            dlg.setOnDismissListener {
                release()
                onDismiss?.invoke()
            }
            dlg.setContentView(root)
            HostWindow.configureCleanDialogWindow(dlg.window, allowImeResize = allowImeResize)
            dlg.show()

            card.alpha = 0f
            card.scaleX = 0.94f
            card.scaleY = 0.94f
            card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(HostSpringInterpolator(0.92f, 10f))
                .start()

            return HostDialog(dlg, ::release)
        }

        /** 宿主端居中确认对话框（支持 `danger` / `solidDanger` 与分级触觉）。 */
        fun confirm(
            activity: Activity,
            title: String,
            message: String,
            colors: ClearViewColors,
            confirmLabel: String = "确定",
            cancelLabel: String = "取消",
            danger: Boolean = false,
            solidDanger: Boolean = false,
            onCancel: (() -> Unit)? = null,
            onConfirm: () -> Unit,
        ): HostDialog? {
            var confirmed = false
            var ref: HostDialog? = null
            ref = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = message,
                onDismiss = { if (!confirmed) onCancel?.invoke() },
                footer = { bar ->
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        HostHaptics.perform(bar, HostHaptic.TICK)
                        ref?.dismiss()
                    }
                    val confirmBtn = if (danger && solidDanger) {
                        text(confirmLabel, ViewType.BODY, colors.onDanger, bold = true, maxLines = 1).apply {
                            gravity = Gravity.CENTER
                            background = pill(colors.danger)
                            minimumHeight = dp(44)
                            setPadding(dp(18), dp(8), dp(18), dp(8))
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                HostHaptics.perform(this, HostHaptic.REJECT)
                                confirmed = true
                                ref?.dismiss()
                                onConfirm()
                            }
                        }
                    } else {
                        pillButton(confirmLabel, primary = !danger, danger = danger) {
                            HostHaptics.perform(bar, if (danger) HostHaptic.REJECT else HostHaptic.CONFIRM)
                            confirmed = true
                            ref?.dismiss()
                            onConfirm()
                        }
                    }
                    row.addView(cancelBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
                    row.addView(confirmBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    bar.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                },
            ) { }
            return ref
        }

        /** 宿主端文本输入对话框（内置首次打开不标红的实时校验与键盘避让）。 */
        fun input(
            activity: Activity,
            title: String,
            colors: ClearViewColors,
            initial: String = "",
            hint: String = "",
            subtitle: String? = null,
            confirmLabel: String = "保存",
            cancelLabel: String = "取消",
            singleLine: Boolean = true,
            password: Boolean = false,
            validate: (String) -> String? = { null },
            onCancel: (() -> Unit)? = null,
            onConfirm: (String) -> Unit,
        ): HostDialog? {
            var currentText = initial
            var touched = initial.isNotEmpty()
            var confirmed = false
            var ref: HostDialog? = null
            var errorView: android.widget.TextView? = null
            var confirmView: android.widget.TextView? = null

            fun refreshValidation() {
                val err = validate(currentText)
                val visibleErr = if (touched) err else null
                errorView?.apply {
                    text = visibleErr.orEmpty()
                    visibility = if (visibleErr != null) View.VISIBLE else View.GONE
                }
                confirmView?.apply {
                    isEnabled = err == null
                    alpha = if (err == null) 1f else 0.45f
                }
            }

            ref = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = subtitle,
                allowImeResize = true,
                onDismiss = { if (!confirmed) onCancel?.invoke() },
                footer = { bar ->
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        ref?.dismiss()
                    }
                    val okBtn = pillButton(confirmLabel, primary = true) {
                        if (validate(currentText) == null) {
                            HostHaptics.perform(bar, HostHaptic.CONFIRM)
                            confirmed = true
                            ref?.dismiss()
                            onConfirm(currentText)
                        }
                    }
                    confirmView = okBtn
                    row.addView(cancelBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
                    row.addView(okBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    bar.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    refreshValidation()
                },
            ) { body ->
                val field = textInput(
                    hint = hint,
                    initial = initial,
                    singleLine = singleLine,
                    password = password,
                ) { next ->
                    touched = true
                    currentText = next
                    refreshValidation()
                }
                val errTv = text("", ViewType.CAPTION, colors.danger).apply {
                    setPadding(dp(4), dp(6), dp(4), 0)
                    visibility = View.GONE
                }
                errorView = errTv
                body.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                body.addView(errTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                refreshValidation()
            }
            return ref
        }
    }
}
