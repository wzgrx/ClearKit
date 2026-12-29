package io.github.wzgrx.clearkit.ui.motion

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.wzgrx.clearkit.ui.ClearExperimentalApi

/**
 * 净界家族共用的动效参数（规范 v2.5）：页面之间的转场在页面栈里（见 shell 的 PageStack、PageMotion：照 HyperOS 系统转场，
 * 整页滑入、下层左移压暗，500ms 物理曲线）；这里是其它微交互、骨架、轮播与热区脉冲用的统一时长和曲线。
 */
object ClearMotion {
    /** Material 3 强调减速（emphasized decelerate）。 */
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Material 3 强调加速（emphasized accelerate）。 */
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** 标准缓动曲线。 */
    val Standard: Easing = FastOutSlowInEasing

    /** 极快微交互（按压、角标切换）。 */
    const val FAST = 120

    /** 顶栏滚动薄纱与分割线浮现。 */
    const val HEADER = 180

    /** 折叠箭头、状态切换、胶囊宽度过渡。 */
    const val STANDARD = 200

    /** 轮播指示条与页签切换。 */
    const val INDICATOR = 220

    /** 提示条、重启条的显隐时长。 */
    const val BAR = 250

    /** 示意图热区联动脉冲时长。 */
    const val PULSE = 820

    /** 骨架微光单周期时长。 */
    const val SHIMMER = 1250
}

/**
 * Material 3 Expressive 双轨物理弹簧体系（v2.5.0）：
 * - **Spatial**（空间位移/尺寸/形变）：欠阻尼带自然弹性，适合滑块、胶囊、分段与抽屉位移动效；
 * - **Effects**（颜色/透明度/描边）：临界阻尼绝不过冲闪烁，适合顶栏薄纱、聚焦态与淡入淡出。
 */
@Immutable
data class ClearMotionScheme(
    val fastSpatial: SpringSpec<Float> = spring(dampingRatio = 0.72f, stiffness = 750f),
    val defaultSpatial: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 420f),
    val slowSpatial: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 240f),
    val fastEffects: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 1400f),
    val defaultEffects: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 700f),
    val slowEffects: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 380f),
) {
    companion object {
        /** 标准稳重物理轨：干脆克制，适合工具与设置类界面。 */
        val Standard = ClearMotionScheme()

        /** 灵动表现物理轨：更明显的弹性与过冲，适合视觉引导与强交互反馈场景。 */
        val Expressive = ClearMotionScheme(
            fastSpatial = spring(dampingRatio = 0.62f, stiffness = 800f),
            defaultSpatial = spring(dampingRatio = 0.68f, stiffness = 380f),
            slowSpatial = spring(dampingRatio = 0.75f, stiffness = 200f),
        )
    }
}

/** 当前主题的物理弹簧方案，通过 `Clear.motion` 读取。 */
val LocalClearMotion = staticCompositionLocalOf { ClearMotionScheme.Standard }

/** 系统级动效减敏、触觉反馈与省电降级偏好快照（v2.5.0）。 */
@Immutable
data class ClearSystemUiEffects(
    val reduceMotion: Boolean,
    val haptics: Boolean,
    val lowPower: Boolean,
)

/** 从原始系统参数推导 [ClearSystemUiEffects]（纯函数，便于 JVM 单测）。 */
fun resolveSystemUiEffects(
    animatorsEnabled: Boolean,
    animatorDurationScale: Float,
    systemHapticsEnabled: Boolean,
    viewHapticsEnabled: Boolean,
    powerSaveMode: Boolean,
): ClearSystemUiEffects = ClearSystemUiEffects(
    reduceMotion = !animatorsEnabled || animatorDurationScale <= 0f,
    haptics = systemHapticsEnabled && viewHapticsEnabled,
    lowPower = powerSaveMode,
)

private fun readSystemUiEffects(context: Context, view: View): ClearSystemUiEffects {
    val resolver = context.contentResolver
    val animatorsEnabled = try {
        ValueAnimator.areAnimatorsEnabled()
    } catch (_: Exception) {
        true
    }
    val scale = try {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    } catch (_: Exception) {
        1f
    }
    val systemHaptics = try {
        @Suppress("DEPRECATION")
        Settings.System.getInt(resolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    } catch (_: Exception) {
        true
    }
    val lowPower = try {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    } catch (_: Exception) {
        false
    }
    return resolveSystemUiEffects(
        animatorsEnabled = animatorsEnabled,
        animatorDurationScale = scale,
        systemHapticsEnabled = systemHaptics,
        viewHapticsEnabled = view.isHapticFeedbackEnabled,
        powerSaveMode = lowPower,
    )
}

/** 各监听独立注册，先断开已排队通知持有的刷新回调，再逐项注销。 */
internal fun registerSystemUiListeners(
    refresh: () -> Unit,
    vararg listeners: (notify: () -> Unit) -> () -> Unit,
): () -> Unit {
    var callback: (() -> Unit)? = refresh
    val notify: () -> Unit = { callback?.invoke() }
    val cleanups = listeners.mapNotNull { register ->
        try {
            register(notify)
        } catch (_: Exception) {
            null
        }
    }
    return {
        callback = null
        for (unregister in cleanups) {
            try {
                unregister()
            } catch (_: Exception) {
                // 某项注销失败时仍需释放其余监听。
            }
        }
    }
}

/**
 * 自动监听系统动画缩放（`ANIMATOR_DURATION_SCALE`）、系统触觉反馈开关与省电模式（v2.5.0）：
 * 在前台切换系统设置或从系统设置返回时即时刷新，离开组合自动注销全部监听，零内存泄漏。
 */
@SuppressLint("UnspecifiedRegisterReceiverFlag")
@Composable
fun rememberSystemUiEffects(): ClearSystemUiEffects {
    val context = LocalContext.current.applicationContext
    val view = LocalView.current
    var effects by remember(context, view) { mutableStateOf(readSystemUiEffects(context, view)) }
    val refresh = remember(context, view) { { effects = readSystemUiEffects(context, view) } }

    LifecycleResumeEffect(context, view) {
        refresh()
        onPauseOrDispose { }
    }

    DisposableEffect(context, view) {
        val resolver = context.contentResolver
        val handler = Handler(Looper.getMainLooper())
        fun observe(uri: Uri, notify: () -> Unit): () -> Unit {
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) = notify()
            }
            resolver.registerContentObserver(uri, false, observer)
            return { resolver.unregisterContentObserver(observer) }
        }

        @Suppress("DEPRECATION")
        val dispose = registerSystemUiListeners(
            refresh,
            { observe(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), it) },
            { observe(Settings.System.getUriFor(Settings.System.HAPTIC_FEEDBACK_ENABLED), it) },
            { notify ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) = notify()
                }
                val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    context.registerReceiver(receiver, filter)
                }
                { context.unregisterReceiver(receiver) }
            },
        )
        onDispose(dispose)
    }

    return effects
}

/** 快捷监听系统是否关闭动画或开启无障碍“移除动画”（v2.5.0）。 */
@Composable
fun rememberSystemReduceMotion(): Boolean = rememberSystemUiEffects().reduceMotion

internal fun isSystemHighContrast(contrast: Float): Boolean =
    contrast.isFinite() && contrast >= 0.5f

private fun readSystemHighContrast(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
    return try {
        val uiMode = context.getSystemService(UiModeManager::class.java) ?: return false
        isSystemHighContrast(uiMode.contrast)
    } catch (_: Exception) {
        false
    }
}

/**
 * 监听系统高对比度无障碍偏好（Android 14+ `UiModeManager.contrast >= 0.5f`，v2.10.0）：
 * 与宿主 Pure View 端 `HostThemeResolver.isHighContrast(context)` 语义对齐，前台恢复与系统动态切换时即时刷新。
 */
@ClearExperimentalApi
@Composable
fun rememberSystemHighContrast(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
    val context = LocalContext.current.applicationContext ?: LocalContext.current
    var highContrast by remember(context) { mutableStateOf(readSystemHighContrast(context)) }

    LifecycleResumeEffect(context) {
        highContrast = readSystemHighContrast(context)
        onPauseOrDispose { }
    }

    DisposableEffect(context) {
        var onContrastChange: ((Float) -> Unit)? = { value -> highContrast = isSystemHighContrast(value) }
        val uiMode = try {
            context.getSystemService(UiModeManager::class.java)
        } catch (_: Exception) {
            null
        }
        val listener = UiModeManager.ContrastChangeListener { contrast ->
            onContrastChange?.invoke(contrast)
        }
        val registered = if (uiMode != null) {
            try {
                uiMode.addContrastChangeListener(context.mainExecutor, listener)
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        onDispose {
            onContrastChange = null
            if (registered && uiMode != null) {
                try {
                    uiMode.removeContrastChangeListener(listener)
                } catch (_: Exception) {
                    // 忽略清理异常
                }
            }
        }
    }

    return highContrast
}
