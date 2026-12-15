package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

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
 * 宿主进程零依赖统一模态对话框（v2.8.0，CK28-06 强化版）：
 * - 基于 [HostWindow.configureCleanDialogWindow] 彻底剥离系统 `FLAG_DIM_BEHIND` 与 `dimAmount = 0f`；
 * - 采用 `MaxHeightCardLayout` 区分 `UNSPECIFIED` / `AT_MOST` / `EXACTLY` 测量契约，防键盘二次扣减；
 * - 使用 [HostInsets.safeViewport] 与 API 30+ [HostInsets.installImeAnimation] 120Hz 跟手避让键盘与分屏；
 * - 统一托管至 [HostWindowLifetime] 与 [HostOverlayStack]，单项清理异常绝不中断 `dialog.dismiss()`，
 *   并在显示期间保持强锚点避免 `dismissOwned()` 因提前 GC 失效。
 */
class HostDialog private constructor(
    val dialog: Dialog,
    private val cleanup: () -> Unit,
) {
    private val dismissedOnce = AtomicBoolean(false)

    val isShowing: Boolean get() = dialog.isShowing

    fun dismiss() {
        try {
            cleanup()
        } catch (e: VirtualMachineError) {
            throw e
        } catch (e: ThreadDeath) {
            throw e
        } catch (_: Exception) {
            // 清理异常绝不中断后续 Dialog.dismiss()。
        } finally {
            if (dismissedOnce.compareAndSet(false, true) || dialog.isShowing) {
                try {
                    if (dialog.isShowing) {
                        dialog.dismiss()
                    }
                } catch (_: Exception) {
                    // 宿主窗口可能已随页面销毁。
                }
            }
        }
    }

    @SuppressLint("ViewConstructor")
    private class MaxHeightCardLayout(context: Context) : LinearLayout(context) {
        var maxHeightPx: Int = 0

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val (nextMode, nextSize) = resolveCardHeightModeAndSize(
                mode = MeasureSpec.getMode(heightMeasureSpec),
                size = MeasureSpec.getSize(heightMeasureSpec),
                maxHeightPx = maxHeightPx,
            )
            val cappedHeightSpec = MeasureSpec.makeMeasureSpec(nextSize, nextMode)
            super.onMeasure(widthMeasureSpec, cappedHeightSpec)
        }
    }

    companion object {
        private val ownedLock = Any()
        private val ownedDialogs = WeakHashMap<Activity, MutableList<WeakReference<HostDialog>>>()

        /** 供单测与内部使用的 [MaxHeightCardLayout] 高度测量策略（CK28-06，纯逻辑免 Android stub）。 */
        internal fun resolveCardHeightModeAndSize(mode: Int, size: Int, maxHeightPx: Int): Pair<Int, Int> {
            if (maxHeightPx <= 0) return mode to size
            return when (mode) {
                View.MeasureSpec.UNSPECIFIED -> View.MeasureSpec.AT_MOST to maxHeightPx.coerceAtLeast(1)
                View.MeasureSpec.AT_MOST -> View.MeasureSpec.AT_MOST to minOf(size, maxHeightPx).coerceAtLeast(1)
                View.MeasureSpec.EXACTLY -> View.MeasureSpec.EXACTLY to size
                else -> mode to size
            }
        }

        /** 供单测验证 `dismiss()` 在清理抛异常时仍能完成底层关闭。 */
        internal fun createForCleanupTest(dialog: Dialog, cleanup: () -> Unit): HostDialog =
            HostDialog(dialog, cleanup)

        internal fun ownedCountForTest(activity: Activity): Int = synchronized(ownedLock) {
            val list = ownedDialogs[activity] ?: return@synchronized 0
            list.removeAll { it.get() == null }
            list.size
        }

        private fun trackOwned(activity: Activity, dialog: HostDialog) = synchronized(ownedLock) {
            val list = ownedDialogs.getOrPut(activity) { ArrayList() }
            list.removeAll { it.get() == null || it.get() === dialog }
            list.add(WeakReference(dialog))
        }

        private fun untrackOwned(activity: Activity, dialog: HostDialog) = synchronized(ownedLock) {
            val list = ownedDialogs[activity] ?: return@synchronized
            list.removeAll { it.get() == null || it.get() === dialog }
            if (list.isEmpty()) ownedDialogs.remove(activity)
        }

        /** 按逆序关闭并清理挂载在 [activity] 上的全部 [HostDialog]（线程安全快照，防重入修改）。 */
        fun dismissOwned(activity: Activity) {
            val snapshot = synchronized(ownedLock) {
                ownedDialogs.remove(activity)?.mapNotNull { it.get() }.orEmpty()
            }
            for (i in snapshot.lastIndex downTo 0) {
                snapshot[i].dismiss()
            }
        }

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

            val lifetime = HostWindowLifetime()
            val activityRef = WeakReference(activity)
            // 显示期间通过 onDismissListener 锚定 HostDialog 强引用，防止仅存 WeakReference 时提前被 GC 回收
            var strongAnchor: HostDialog? = null
            val dialogWeakRef = WeakReference<HostDialog>(null)
            var instanceRef: WeakReference<HostDialog> = dialogWeakRef

            val root = FrameLayout(ui.viewContext).apply {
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

            val card = MaxHeightCardLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                background = ui.smoothRounded(colors.surface, ViewRadius.HERO, colors.line, 0.5f)
                // card 内部已有 20dp/18dp 内边距与标题/底部栏，ScrollView 严格位于圆角内切矩形内，
                // 避免在 120Hz 滚动期间每帧触发全卡片 Outline.setPath 任意路径模板裁切。
                clipToOutline = false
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

            val contentCol = LinearLayout(ui.viewContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, ui.dp(10), 0, ui.dp(4))
            }
            ui.buildContent(contentCol)

            val scroll = ScrollView(ui.viewContext).apply {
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
                val footerCol = LinearLayout(ui.viewContext).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, ui.dp(12), 0, 0)
                }
                ui.footer(footerCol)
                card.addView(
                    footerCol,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }

            val sideMargin = ui.dp(24)
            val basePad = ui.dp(20)
            val initialViewport = HostInsets.safeViewport(activity, includeIme = allowImeResize)
            val cardWidth = minOf((initialViewport.width() - sideMargin * 2).coerceAtLeast(ui.dp(240)), ui.dp(maxWidthDp))
            val cardLp = FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            card.maxHeightPx = ((initialViewport.height() - basePad * 2) * 0.84f).toInt().coerceAtLeast(ui.dp(220))
            root.addView(card, cardLp)

            var latestEdge = HostEdgeInsets()
            var imeAnimBottom = 0
            fun syncMetrics() {
                val act = activityRef.get() ?: return
                val safeVp = HostInsets.safeViewport(act, includeIme = false)
                val fullScreenH = safeVp.height() + latestEdge.top + latestEdge.bottom
                val rawBottom = maxOf(latestEdge.bottom, imeAnimBottom)
                // 若系统已通过 SOFT_INPUT_ADJUST_RESIZE 收缩了 root.height，避免重复扣减完整键盘高度
                val alreadyResizedBy = if (root.height in 1 until fullScreenH) (fullScreenH - root.height) else 0
                val effectiveBottom = (rawBottom - alreadyResizedBy).coerceAtLeast(0)
                root.setPadding(latestEdge.left, latestEdge.top + basePad, latestEdge.right, effectiveBottom + basePad)
                val effectiveContainerH = root.height.takeIf { it > 0 } ?: fullScreenH
                val availW = (root.width.takeIf { it > 0 } ?: safeVp.width()) - latestEdge.left - latestEdge.right
                val desiredW = minOf((availW - sideMargin * 2).coerceAtLeast(ui.dp(240)), ui.dp(maxWidthDp))
                if (cardLp.width != desiredW) {
                    cardLp.width = desiredW
                    card.layoutParams = cardLp
                }
                val availH = (effectiveContainerH - latestEdge.top - effectiveBottom - basePad * 2).coerceAtLeast(ui.dp(200))
                val maxH = (availH * 0.88f).toInt().coerceAtLeast(ui.dp(200))
                if (card.maxHeightPx != maxH) {
                    card.maxHeightPx = maxH
                    card.requestLayout()
                }
            }

            val unobserveInsets = HostInsets.observeInsets(root, includeIme = allowImeResize) { edge ->
                latestEdge = edge
                syncMetrics()
            }
            lifetime.addCleanup("insets", unobserveInsets)

            if (allowImeResize) {
                val unobserveImeAnim = HostInsets.installImeAnimation(root) { imePx ->
                    imeAnimBottom = imePx
                    syncMetrics()
                }
                lifetime.addCleanup("imeAnim", unobserveImeAnim)
            }

            dlg.setOnDismissListener {
                lifetime.dispose()
                strongAnchor = null
                onDismiss?.invoke()
            }
            dlg.setContentView(root)
            HostWindow.configureCleanDialogWindow(dlg.window, allowImeResize = allowImeResize)
            try {
                dlg.show()
            } catch (_: Exception) {
                lifetime.dispose()
                return null
            }

            val instance = HostDialog(dlg) { lifetime.dispose() }
            strongAnchor = instance
            instanceRef = WeakReference(instance)
            trackOwned(activity, instance)

            dlg.window?.let { win ->
                val untrackOverlay = HostOverlayStack.trackOwnWindow(activity, win)
                lifetime.addCleanup("overlay", untrackOverlay)
            }
            val unwatchDestroy = HostActivityDestroyWatcher.watch(activity) {
                instanceRef.get()?.dismiss()
            }
            lifetime.addCleanup("destroyWatcher", unwatchDestroy)
            lifetime.addCleanup("ownedDialog") {
                val act = activityRef.get()
                val inst = instanceRef.get()
                if (act != null && inst != null) {
                    untrackOwned(act, inst)
                }
                strongAnchor = null
            }

            if (HostMotionPolicy.isReduceMotion(activity)) {
                card.alpha = 1f
                card.scaleX = 1f
                card.scaleY = 1f
            } else {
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
            }

            return instance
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
                    val row = LinearLayout(viewContext).apply {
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

        /** 宿主端三按钮操作对话框（确定 / 恢复默认 / 取消，v2.5.0）。 */
        fun threeAction(
            activity: Activity,
            title: String,
            message: String,
            colors: ClearViewColors,
            confirmLabel: String = "确定",
            resetLabel: String = "恢复默认",
            cancelLabel: String = "取消",
            danger: Boolean = false,
            onReset: () -> Unit,
            onCancel: (() -> Unit)? = null,
            onConfirm: () -> Unit,
        ): HostDialog? {
            var handled = false
            var ref: HostDialog? = null
            ref = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = message,
                onDismiss = { if (!handled) onCancel?.invoke() },
                footer = { bar ->
                    val topBtn = pillButton(resetLabel, primary = false, outline = false) {
                        HostHaptics.perform(bar, HostHaptic.TICK)
                        handled = true
                        ref?.dismiss()
                        onReset()
                    }
                    bar.addView(
                        topBtn,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(8)
                        },
                    )
                    val row = LinearLayout(viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        HostHaptics.perform(bar, HostHaptic.TICK)
                        ref?.dismiss()
                    }
                    val confirmBtn = pillButton(confirmLabel, primary = !danger, danger = danger) {
                        HostHaptics.perform(bar, if (danger) HostHaptic.REJECT else HostHaptic.CONFIRM)
                        handled = true
                        ref?.dismiss()
                        onConfirm()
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
        ): HostDialog? = textInput(
            activity = activity,
            title = title,
            colors = colors,
            initial = initial,
            hint = hint,
            subtitle = subtitle,
            confirmLabel = confirmLabel,
            cancelLabel = cancelLabel,
            singleLine = singleLine,
            password = password,
            validate = validate,
            onCancel = onCancel,
            onConfirm = onConfirm,
        )

        /** 宿主端增强文本输入对话框（v2.5.0，支持可选「恢复默认」三按钮布局与实时校验）。 */
        fun textInput(
            activity: Activity,
            title: String,
            colors: ClearViewColors,
            initial: String = "",
            hint: String = "",
            subtitle: String? = null,
            confirmLabel: String = "确定",
            cancelLabel: String = "取消",
            resetLabel: String? = null,
            defaultValue: String? = null,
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
            var errorView: TextView? = null
            var confirmView: TextView? = null
            var editField: android.widget.EditText? = null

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
                    if (!resetLabel.isNullOrBlank() && defaultValue != null) {
                        val resetBtn = pillButton(resetLabel, primary = false, outline = false) {
                            HostHaptics.perform(bar, HostHaptic.TICK)
                            currentText = defaultValue
                            touched = true
                            editField?.setText(defaultValue)
                            editField?.setSelection(defaultValue.length)
                            refreshValidation()
                        }
                        bar.addView(
                            resetBtn,
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = dp(8)
                            },
                        )
                    }
                    val row = LinearLayout(viewContext).apply {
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
                editField = field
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

        /** 宿主端数值区间输入对话框（v2.5.0，内置整数解析、范围校验错误提示与可选「恢复默认」三按钮）。 */
        fun numberInput(
            activity: Activity,
            title: String,
            colors: ClearViewColors,
            initial: Int,
            min: Int,
            max: Int,
            unit: String = "",
            subtitle: String? = null,
            confirmLabel: String = "确定",
            cancelLabel: String = "取消",
            resetLabel: String? = null,
            defaultValue: Int? = null,
            onCancel: (() -> Unit)? = null,
            onConfirm: (Int) -> Unit,
        ): HostDialog? {
            val safeMax = maxOf(min, max)
            var currentText = initial.toString()
            var touched = true
            var confirmed = false
            var ref: HostDialog? = null
            var errorView: TextView? = null
            var confirmView: TextView? = null
            var editField: android.widget.EditText? = null

            fun validateRange(raw: String): String? {
                val parsed = raw.trim().toIntOrNull() ?: return "请输入有效整数"
                if (parsed < min || parsed > safeMax) {
                    val unitSuffix = if (unit.isNotEmpty()) " $unit" else ""
                    return "允许范围：$min ~ $safeMax$unitSuffix"
                }
                return null
            }

            fun refreshValidation() {
                val err = validateRange(currentText)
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

            val rangeDesc = if (subtitle != null) {
                subtitle
            } else {
                val unitSuffix = if (unit.isNotEmpty()) " $unit" else ""
                "范围 $min ~ $safeMax$unitSuffix"
            }

            ref = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = rangeDesc,
                allowImeResize = true,
                onDismiss = { if (!confirmed) onCancel?.invoke() },
                footer = { bar ->
                    if (!resetLabel.isNullOrBlank() && defaultValue != null) {
                        val clampedDef = defaultValue.coerceIn(min, safeMax)
                        val resetBtn = pillButton(resetLabel, primary = false, outline = false) {
                            HostHaptics.perform(bar, HostHaptic.TICK)
                            val str = clampedDef.toString()
                            currentText = str
                            touched = true
                            editField?.setText(str)
                            editField?.setSelection(str.length)
                            refreshValidation()
                        }
                        bar.addView(
                            resetBtn,
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = dp(8)
                            },
                        )
                    }
                    val row = LinearLayout(viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        ref?.dismiss()
                    }
                    val okBtn = pillButton(confirmLabel, primary = true) {
                        val parsed = currentText.trim().toIntOrNull()
                        if (parsed != null && parsed in min..safeMax) {
                            HostHaptics.perform(bar, HostHaptic.CONFIRM)
                            confirmed = true
                            ref?.dismiss()
                            onConfirm(parsed)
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
                    hint = "$min ~ $safeMax",
                    initial = currentText,
                    singleLine = true,
                    monospace = true,
                ) { next ->
                    touched = true
                    currentText = next
                    refreshValidation()
                }.apply {
                    inputType = if (min < 0) {
                        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                    } else {
                        InputType.TYPE_CLASS_NUMBER
                    }
                }
                editField = field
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

        /** 宿主端单选对话框（v2.5.0，彻底取代原生 `AlertDialog.Builder.setSingleChoiceItems`）。 */
        fun singleChoice(
            activity: Activity,
            title: String,
            options: List<String>,
            selectedIndex: Int,
            colors: ClearViewColors,
            subtitle: String? = null,
            details: List<String?> = emptyList(),
            cancelLabel: String = "取消",
            onCancel: (() -> Unit)? = null,
            onSelect: (Int) -> Unit,
        ): HostDialog? {
            var picked = false
            var ref: HostDialog? = null
            ref = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = subtitle,
                onDismiss = { if (!picked) onCancel?.invoke() },
                footer = { bar ->
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        ref?.dismiss()
                    }
                    bar.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                },
            ) { body ->
                val rows = options.mapIndexed { idx, label ->
                    optionRow(
                        label = label,
                        selected = idx == selectedIndex,
                        multi = false,
                        detail = details.getOrNull(idx),
                    ) {
                        picked = true
                        ref?.dismiss()
                        onSelect(idx)
                    }
                }
                body.addView(card(rows, borderColor = colors.line, fillColor = colors.recessed))
            }
            return ref
        }

        /** 宿主端多选对话框（v2.5.0，支持可选「恢复默认」三按钮布局，取代原生 `AlertDialog.Builder.setMultiChoiceItems`）。 */
        fun multiChoice(
            activity: Activity,
            title: String,
            options: List<String>,
            selectedIndices: Set<Int>,
            colors: ClearViewColors,
            subtitle: String? = null,
            details: List<String?> = emptyList(),
            confirmLabel: String = "确定",
            cancelLabel: String = "取消",
            resetLabel: String? = null,
            defaultIndices: Set<Int>? = null,
            onCancel: (() -> Unit)? = null,
            onConfirm: (Set<Int>) -> Unit,
        ): HostDialog? {
            val selected = LinkedHashSet(selectedIndices.filter { it in options.indices })
            var confirmed = false
            var ref: HostDialog? = null
            var confirmBtnRef: TextView? = null
            val rowHandles = ArrayList<HostUi.SelectableOptionRow>(options.size)

            fun updateConfirmLabel() {
                confirmBtnRef?.text = if (selected.isEmpty()) confirmLabel else "$confirmLabel (${selected.size})"
            }

            fun syncAllRowsInPlace() {
                rowHandles.forEachIndexed { idx, handle ->
                    handle.setSelectedState(idx in selected)
                }
                updateConfirmLabel()
            }

            ref = show(
                activity = activity,
                title = title,
                colors = colors,
                subtitle = subtitle,
                onDismiss = { if (!confirmed) onCancel?.invoke() },
                footer = { bar ->
                    if (!resetLabel.isNullOrBlank() && defaultIndices != null) {
                        val resetBtn = pillButton(resetLabel, primary = false, outline = false) {
                            HostHaptics.perform(bar, HostHaptic.TICK)
                            selected.clear()
                            selected.addAll(defaultIndices.filter { it in options.indices })
                            syncAllRowsInPlace()
                        }
                        bar.addView(
                            resetBtn,
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = dp(8)
                            },
                        )
                    }
                    val row = LinearLayout(viewContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val cancelBtn = pillButton(cancelLabel, primary = false, outline = true) {
                        ref?.dismiss()
                    }
                    val okBtn = pillButton(confirmLabel, primary = true) {
                        HostHaptics.perform(bar, HostHaptic.CONFIRM)
                        confirmed = true
                        ref?.dismiss()
                        onConfirm(selected.toSet())
                    }
                    confirmBtnRef = okBtn
                    updateConfirmLabel()
                    row.addView(cancelBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
                    row.addView(okBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    bar.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                },
            ) { body ->
                rowHandles.clear()
                val views = options.mapIndexed { idx, label ->
                    var handleRef: HostUi.SelectableOptionRow? = null
                    val handle = selectableOptionRow(
                        label = label,
                        selected = idx in selected,
                        multi = true,
                        detail = details.getOrNull(idx),
                    ) {
                        val nowChecked = if (idx in selected) {
                            selected.remove(idx)
                            false
                        } else {
                            selected.add(idx)
                            true
                        }
                        handleRef?.setSelectedState(nowChecked)
                        updateConfirmLabel()
                    }
                    handleRef = handle
                    rowHandles.add(handle)
                    handle.view
                }
                body.addView(card(views, borderColor = colors.line, fillColor = colors.recessed))
            }
            return ref
        }
    }
}
