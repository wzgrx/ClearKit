package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/** 宿主端分级触觉语义（与 Compose 端 `ClearHaptic` 1:1 对齐，规范 v2.3.0）。 */
enum class HostHaptic {
    TICK,
    TOGGLE_ON,
    TOGGLE_OFF,
    CONFIRM,
    REJECT,
    LONG_PRESS,
}

/**
 * 宿主端零依赖分级触觉工具（规范 v2.3.0）：
 * Android 14+ 自动映射精细线性马达波形（`SEGMENT_FREQUENT_TICK` / `TOGGLE_ON` / `TOGGLE_OFF`），
 * Android 11+ 映射 `CONFIRM` / `REJECT`，低版本自动平滑回退且支持全局静默开关。
 */
object HostHaptics {
    @SuppressLint("InlinedApi")
    fun resolveConstant(kind: HostHaptic, sdkInt: Int = Build.VERSION.SDK_INT): Int = when (kind) {
        HostHaptic.TICK -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        HostHaptic.TOGGLE_ON -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TOGGLE_ON
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        HostHaptic.TOGGLE_OFF -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        HostHaptic.CONFIRM -> if (sdkInt >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        HostHaptic.REJECT -> if (sdkInt >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        HostHaptic.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
    }

    fun perform(view: View?, kind: HostHaptic, enabled: Boolean = true) {
        if (!enabled || view == null) return
        val ctx = try {
            view.context
        } catch (_: Exception) {
            null
        }
        if (HostMotionPolicy.isReduceMotion(ctx)) return
        val constant = resolveConstant(kind)
        try {
            if (!view.performHapticFeedback(constant) && constant != HapticFeedbackConstants.CLOCK_TICK) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        } catch (_: Exception) {
            // 隔离 OEM 宿主 View 或定制 ROM 抛出的触觉反馈异常。
        }
    }
}
