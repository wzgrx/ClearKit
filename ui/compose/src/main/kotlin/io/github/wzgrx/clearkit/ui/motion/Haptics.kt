package io.github.wzgrx.clearkit.ui.motion

import android.annotation.SuppressLint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import io.github.wzgrx.clearkit.ui.theme.Clear

/**
 * 净界家族触觉反馈分级（规范 v2）：
 * 按交互语义区分马达波形，Android 14+ 自动映射精细线性马达常量，低版本平滑回退到标准触感常量。
 */
@Immutable
enum class ClearHaptic {
    /** 轻触点选、分段切换、底栏滑过刻度。 */
    TICK,
    /** 开关打开（上扬波形）。 */
    TOGGLE_ON,
    /** 开关关闭（收束波形）。 */
    TOGGLE_OFF,
    /** 动作确认成功（保存、提交、应用）。 */
    CONFIRM,
    /** 拒绝、越界警告或危险操作提示。 */
    REJECT,
    /** 长按呼出或拖拽吸附。 */
    LONG_PRESS,
}

/** 触觉反馈开关（默认开启；同时受 `Clear.reduceMotion` 约束，开启减少动效时静默）。 */
val LocalClearHapticsEnabled = staticCompositionLocalOf { true }

/** 触觉触发器接口：方便业务单测与组件内无侵入调用。 */
@Immutable
fun interface ClearHapticPerformer {
    fun perform(kind: ClearHaptic)
}

/** 将语义级 [ClearHaptic] 映射为平台 [HapticFeedbackConstants] 常量（纯函数，可 JVM 单测）。 */
@SuppressLint("InlinedApi")
fun resolveHapticConstant(kind: ClearHaptic, sdkInt: Int = Build.VERSION.SDK_INT): Int = when (kind) {
    ClearHaptic.TICK -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    ClearHaptic.TOGGLE_ON -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.TOGGLE_ON
    } else {
        HapticFeedbackConstants.CONTEXT_CLICK
    }
    ClearHaptic.TOGGLE_OFF -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.TOGGLE_OFF
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    ClearHaptic.CONFIRM -> if (sdkInt >= Build.VERSION_CODES.R) {
        HapticFeedbackConstants.CONFIRM
    } else {
        HapticFeedbackConstants.CONTEXT_CLICK
    }
    ClearHaptic.REJECT -> if (sdkInt >= Build.VERSION_CODES.R) {
        HapticFeedbackConstants.REJECT
    } else {
        HapticFeedbackConstants.LONG_PRESS
    }
    ClearHaptic.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
}

/** 默认空实现（未接入 View 或关闭触觉时安全无副作用）。 */
val NoOpHapticPerformer = ClearHapticPerformer { }

val LocalClearHaptics = staticCompositionLocalOf { NoOpHapticPerformer }

/** 构建绑定到当前窗口 [View] 的触觉执行器；关闭触觉或开启减少动效时自动静默。 */
@Composable
fun rememberClearHaptics(enabled: Boolean = LocalClearHapticsEnabled.current && !Clear.reduceMotion): ClearHapticPerformer {
    val view = LocalView.current
    return remember(view, enabled) {
        if (!enabled) NoOpHapticPerformer
        else ClearHapticPerformer { kind -> performViewHaptic(view, kind) }
    }
}

private fun performViewHaptic(view: View, kind: ClearHaptic) {
    val constant = resolveHapticConstant(kind)
    try {
        if (!view.performHapticFeedback(constant) && constant != HapticFeedbackConstants.CLOCK_TICK) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    } catch (_: Exception) {
        // 隔离部分 OEM 宿主 View 的触觉反馈异常
    }
}
