package io.github.wzgrx.clearkit.view

import android.animation.TimeInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 页面转场（规范 v1，和 App 端 PageStack 的 PageMotion 同一套）：照 HyperOS 系统转场，新页整页滑入，
 * 下层左移 [PARALLAX] 并压暗到 [DIM]，[PAGE_MS] 走完小米的物理曲线（[physic]）。宿主进程里的设置窗、抽屉切页用它。
 */
object ViewMotion {
    const val PAGE_MS = 500L

    /** 下层左移的比例（相对页面宽度）。 */
    const val PARALLAX = 0.25f

    /** 下层完全被盖住时遮罩（黑色）的不透明度。 */
    const val DIM = 0.5f

    private const val DEFAULT_RESPONSE = 0.8f
    private const val DEFAULT_DAMPING = 0.95f
    private val defaultPhysic: TimeInterpolator = createPhysic(DEFAULT_RESPONSE, DEFAULT_DAMPING)

    /** 小米的物理插值器：弹簧位移曲线，[response] 秒一个周期、[damping] 阻尼比，在 0..1 的时间上走完（临界/过阻尼自动退化，终点严格归一化至 1f，不产生 NaN）。 */
    fun physic(response: Float = 0.8f, damping: Float = 0.95f): TimeInterpolator {
        if (response == DEFAULT_RESPONSE && damping == DEFAULT_DAMPING) return defaultPhysic
        return createPhysic(response, damping)
    }

    private fun createPhysic(response: Float, damping: Float): TimeInterpolator {
        val rSafe = (if (response.isFinite()) response else DEFAULT_RESPONSE).coerceAtLeast(0.05f).toDouble()
        val dSafe = (if (damping.isFinite()) damping else DEFAULT_DAMPING).coerceAtLeast(0.05f).toDouble()
        val omega0 = 2.0 * PI / rSafe
        return when {
            dSafe < 0.999 -> {
                val k = omega0 * omega0
                val c = 2.0 * dSafe * omega0
                val w = sqrt(4.0 * k - c * c) / 2.0
                val r = -c / 2.0
                val c2 = r / w
                val rawEnd = (exp(r) * (-cos(w) + c2 * sin(w)) + 1.0).takeIf { it.isFinite() && it > 1e-5 } ?: 1.0
                TimeInterpolator { t ->
                    if (!t.isFinite() || t <= 0f) {
                        0f
                    } else if (t >= 1f) {
                        1f
                    } else {
                        val raw = exp(r * t) * (-cos(w * t) + c2 * sin(w * t)) + 1.0
                        val normalized = raw / rawEnd
                        if (normalized.isFinite()) normalized.toFloat().coerceIn(0f, 1f) else 1f
                    }
                }
            }
            dSafe <= 1.001 -> {
                val rawEnd = (1.0 - exp(-omega0) * (1.0 + omega0)).takeIf { it.isFinite() && it > 1e-5 } ?: 1.0
                TimeInterpolator { t ->
                    if (!t.isFinite() || t <= 0f) {
                        0f
                    } else if (t >= 1f) {
                        1f
                    } else {
                        val raw = 1.0 - exp(-omega0 * t) * (1.0 + omega0 * t)
                        val normalized = raw / rawEnd
                        if (normalized.isFinite()) normalized.toFloat().coerceIn(0f, 1f) else 1f
                    }
                }
            }
            else -> {
                val s = sqrt(dSafe * dSafe - 1.0)
                val r1 = -omega0 * (dSafe - s)
                val r2 = -omega0 * (dSafe + s)
                val denom = r2 - r1
                val rawEnd = (1.0 - (r2 * exp(r1) - r1 * exp(r2)) / denom).takeIf { it.isFinite() && it > 1e-5 } ?: 1.0
                TimeInterpolator { t ->
                    if (!t.isFinite() || t <= 0f) {
                        0f
                    } else if (t >= 1f) {
                        1f
                    } else {
                        val raw = 1.0 - (r2 * exp(r1 * t) - r1 * exp(r2 * t)) / denom
                        val normalized = raw / rawEnd
                        if (normalized.isFinite()) normalized.toFloat().coerceIn(0f, 1f) else 1f
                    }
                }
            }
        }
    }
}
