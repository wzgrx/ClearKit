package io.github.wzgrx.clearkit.view

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/**
 * 宿主进程动效减敏与跨窗口模糊动态策略（v2.5.0，零 AndroidX 依赖）：
 * - [isReduceMotion] 实时感知系统“移除动画”无障碍设置与开发者 `ANIMATOR_DURATION_SCALE == 0`；
 * - [canUseBlur] 结合 API 31+、系统省电模式与 `WindowManager.isCrossWindowBlurEnabled` 综合判定实时模糊可用性；
 * - [observeBlurAvailability] 在 Android 12+ 动态订阅跨窗口模糊开关变更，支持弹窗显示期实时降级与恢复。
 */
object HostMotionPolicy {
    /** 测试或模块内全局强制覆写动效减敏开关（默认 `null` 表示跟随系统设置）。 */
    @Volatile
    var reduceMotionOverride: Boolean? = null

    /** 纯函数动效减敏判定（100% JVM 可单测）。 */
    @JvmOverloads
    fun resolveReduceMotion(animatorsEnabled: Boolean, animatorDurationScale: Float = 1f): Boolean =
        !animatorsEnabled || (animatorDurationScale.isFinite() && animatorDurationScale <= 0f)

    /** 纯函数模糊可用性判定（100% JVM 可单测）。 */
    fun resolveCanUseBlur(
        sdkInt: Int,
        powerSaveMode: Boolean,
        crossWindowBlurEnabled: Boolean,
    ): Boolean = sdkInt >= Build.VERSION_CODES.S && !powerSaveMode && crossWindowBlurEnabled

    /** 检测系统是否关闭动画或开启减敏模式。 */
    @JvmOverloads
    fun isReduceMotion(context: Context? = null): Boolean {
        reduceMotionOverride?.let { return it }
        // 纯 JVM 单元测试（isReturnDefaultValues=true）下 SDK_INT 为 0，默认不误判为减敏。
        if (Build.VERSION.SDK_INT == 0) return false
        val animatorsEnabled = try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Exception) {
            true
        }
        val durationScale = if (context != null) {
            try {
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            } catch (_: Exception) {
                1f
            }
        } else {
            1f
        }
        return resolveReduceMotion(animatorsEnabled, durationScale)
    }

    /** 检测当前设备与窗口是否允许安全启用实时背景模糊（API 31+ && 非省电模式 && 系统允许跨窗口模糊）。 */
    fun canUseBlur(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val wm = windowManager(context) ?: return false
        return canUseBlur(context, wm)
    }

    private fun windowManager(context: Context): WindowManager? = try {
        context.getSystemService(WindowManager::class.java)
    } catch (_: Exception) {
        null
    }

    @SuppressLint("UseRequiresApi")
    @TargetApi(Build.VERSION_CODES.S)
    private fun canUseBlur(context: Context, wm: WindowManager): Boolean = try {
        resolveCanUseBlur(Build.VERSION.SDK_INT, isPowerSaveMode(context), wm.isCrossWindowBlurEnabled)
    } catch (_: Exception) {
        false
    }

    /**
     * 订阅 Android 12+ 跨窗口模糊动态可用性变化（例如用户切入省电模式或关闭窗口模糊开关），
     * 仅在可用性变化时通知。返回幂等解绑回调，必须在浮层关闭或离窗时调用以防泄漏。
     */
    fun observeBlurAvailability(context: Context, onChanged: (Boolean) -> Unit): () -> Unit {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return {}
        val wm = windowManager(context) ?: return {}
        val app = context.applicationContext ?: context
        val observer = BlurObserver({ canUseBlur(app, wm) }, onChanged)
        val listening = try {
            wm.addCrossWindowBlurEnabledListener(observer)
            true
        } catch (_: Exception) {
            false
        }
        @SuppressLint("UnspecifiedRegisterReceiverFlag")
        val registered = try {
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(observer, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                app.registerReceiver(observer, filter)
            }
            true
        } catch (_: Exception) {
            false
        }
        return {
            if (observer.stop()) {
                try {
                    if (listening) wm.removeCrossWindowBlurEnabledListener(observer)
                } catch (_: Exception) {
                    // 窗口销毁后仍需解绑省电广播。
                }
                try {
                    if (registered) app.unregisterReceiver(observer)
                } catch (_: Exception) {
                    // 宿主可能已移除接收器。
                }
            }
        }
    }

    // 两个系统回调均在主线程刷新，解绑可来自其他线程。
    internal class BlurObserver(
        private val readAvailability: () -> Boolean,
        private val onChanged: (Boolean) -> Unit,
    ) : BroadcastReceiver(), Consumer<Boolean> {
        private val active = AtomicBoolean(true)
        private var lastState = readAvailability()

        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) refresh()
        }

        // 两个事件可能交错排队，统一读取此刻的有效状态。
        override fun accept(enabled: Boolean) = refresh()

        private fun refresh() {
            if (!active.get()) return
            val available = readAvailability()
            if (available == lastState || !active.get()) return
            lastState = available
            onChanged(available)
        }

        fun stop(): Boolean = active.getAndSet(false)
    }

    private fun isPowerSaveMode(context: Context): Boolean = try {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode ?: false
    } catch (_: Exception) {
        false
    }
}
