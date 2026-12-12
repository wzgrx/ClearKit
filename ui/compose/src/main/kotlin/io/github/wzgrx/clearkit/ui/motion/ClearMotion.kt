package io.github.wzgrx.clearkit.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing

/**
 * 净界家族共用的动效参数（规范 v2.3）。页面之间的转场在页面栈里（见 shell 的 PageStack、PageMotion：照 HyperOS 系统转场，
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
