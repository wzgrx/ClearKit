package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs

/**
 * 宿主进程零依赖底部可拖拽抽屉（规范 v2）：
 * - 直接挂入宿主 `Activity.window.decorView`，不依赖 `BottomSheetDialog` / Material / AndroidX，不受宿主 Theme 污染；
 * - 28dp 顶圆角、顶部拖拽指示条、跟手拖拽与 `HostSheetDragMath` 阻尼/惯性关闭；
 * - 可选 Android 12+ `RenderEffect` 轻量背景虚化（关闭抽屉时自动清零释放）；
 * - 拦截返回键与遮罩点击关闭，底部自动留出导航栏与软键盘安全区。
 */
class HostSheet private constructor(
    private val decor: ViewGroup,
    private val overlayRoot: FrameLayout,
    private val sheetContainer: LinearLayout,
    private val scrimView: View,
    private val blurredTarget: View?,
    private val onDismissCallback: (() -> Unit)?,
) {
    private var dismissed = false
    private val springY = HostViewSpring(stiffness = 460f, dampingRatio = 0.90f) { y ->
        sheetContainer.translationY = y
        val h = sheetContainer.height.coerceAtLeast(1).toFloat()
        scrimView.alpha = (1f - (y / h).coerceIn(0f, 1f))
    }

    fun dismiss() {
        if (dismissed) return
        dismissed = true
        springY.cancel()
        clearBlur()
        val h = sheetContainer.height.takeIf { it > 0 }?.toFloat() ?: 900f
        scrimView.animate().alpha(0f).setDuration(180L).start()
        sheetContainer.animate()
            .translationY(h)
            .setDuration(200L)
            .setInterpolator(HostSpringInterpolator(1f, 8f))
            .withEndAction {
                (overlayRoot.parent as? ViewGroup)?.removeView(overlayRoot)
                onDismissCallback?.invoke()
            }
            .start()
    }

    private fun clearBlur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blurredTarget?.setRenderEffect(null)
        }
    }

    companion object {
        @SuppressLint("ClickableViewAccessibility")
        fun show(
            activity: Activity,
            title: String,
            colors: ClearViewColors,
            subtitle: String? = null,
            blurBackdrop: Boolean = false,
            onDismiss: (() -> Unit)? = null,
            buildContent: HostUi.(LinearLayout) -> Unit,
        ): HostSheet? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val decor = activity.window?.decorView as? ViewGroup ?: return null
            val ui = HostUi(activity, colors)

            val blurTarget: View? = if (blurBackdrop && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                decor.getChildAt(0)?.also { target ->
                    target.setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP))
                }
            } else {
                null
            }

            val overlay = FrameLayout(activity).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                isFocusableInTouchMode = true
                elevation = ui.dpF(18f)
            }

            val scrim = View(activity).apply {
                setBackgroundColor(colors.scrim)
                alpha = 0f
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            overlay.addView(scrim)

            val sheet = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = ui.topRounded(colors.ground, ViewRadius.SHEET)
                clipToOutline = true
                isClickable = true
                setPadding(0, ui.dp(8), 0, ui.dp(ViewSpace.SHEET_BOTTOM) + HostInsets.bottom(decor))
            }

            // 顶部拖拽把手与标题栏
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(ui.dp(ViewSpace.GUTTER), ui.dp(4), ui.dp(ViewSpace.GUTTER), ui.dp(10))
                addView(
                    View(activity).apply {
                        background = ui.rounded(colors.outline, 999f)
                    },
                    LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)).apply { bottomMargin = ui.dp(10) },
                )
                val titleRow = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val textCol = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text(title, ViewType.SECTION, colors.text, bold = true, maxLines = 1))
                        if (!subtitle.isNullOrEmpty()) {
                            addView(ui.text(subtitle, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply {
                                setPadding(0, ui.dp(2), 0, 0)
                            })
                        }
                    }
                    addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                addView(titleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            sheet.addView(header)

            val contentContainer = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(ViewSpace.GUTTER), 0, ui.dp(ViewSpace.GUTTER), ui.dp(8))
            }
            ui.buildContent(contentContainer)

            val scroll = ScrollView(activity).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(contentContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val maxSheetHeight = ((decor.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels) * 0.82f).toInt()
            sheet.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (maxSheetHeight > ui.dp(240)) {
                    // 交由外层测量约束上限，避免超长内容顶穿状态栏
                }
            })

            overlay.addView(
                sheet,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                    topMargin = HostInsets.top(decor) + ui.dp(36)
                },
            )

            val instance = HostSheet(decor, overlay, sheet, scrim, blurTarget, onDismiss)
            scrim.setOnClickListener { instance.dismiss() }

            // 顶部标题区拖拽手势：下拉跟手、上拉阻尼、松手按位移与速度投射决定关闭或回弹
            val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
            var downY = 0f
            var dragging = false
            var vt: VelocityTracker? = null
            header.setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        instance.springY.cancel()
                        downY = ev.rawY
                        dragging = false
                        vt?.recycle()
                        vt = VelocityTracker.obtain().also { it.addMovement(ev) }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        vt?.addMovement(ev)
                        val dy = ev.rawY - downY
                        if (!dragging && abs(dy) > touchSlop) dragging = true
                        if (dragging) {
                            val h = sheet.height.coerceAtLeast(1).toFloat()
                            val visual = HostSheetDragMath.visualOffset(dy, h)
                            sheet.translationY = visual
                            scrim.alpha = (1f - (visual / h).coerceIn(0f, 1f))
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val tracker = vt
                        vt = null
                        tracker?.computeCurrentVelocity(1000)
                        val vy = tracker?.yVelocity ?: 0f
                        tracker?.recycle()
                        val h = sheet.height.coerceAtLeast(1).toFloat()
                        if (ev.actionMasked == MotionEvent.ACTION_UP && HostSheetDragMath.shouldDismiss(sheet.translationY, vy, h)) {
                            instance.dismiss()
                        } else {
                            instance.springY.animate(sheet.translationY, 0f, vy)
                        }
                        true
                    }
                    else -> false
                }
            }

            overlay.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    instance.dismiss()
                    true
                } else {
                    false
                }
            }

            decor.addView(overlay)
            overlay.requestFocus()
            sheet.post {
                val h = sheet.height.takeIf { it > 0 }?.toFloat() ?: 600f
                sheet.translationY = h
                scrim.animate().alpha(1f).setDuration(220L).start()
                sheet.animate()
                    .translationY(0f)
                    .setDuration(ViewMotion.PAGE_MS)
                    .setInterpolator(ViewMotion.physic())
                    .start()
            }
            return instance
        }
    }
}
