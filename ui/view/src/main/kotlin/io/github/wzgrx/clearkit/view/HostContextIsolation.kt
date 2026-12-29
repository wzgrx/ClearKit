package io.github.wzgrx.clearkit.view

import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

/**
 * 宿主进程防污染排版度量快照（v2.5.0，纯数据结构可 JVM 单测）：
 * 过滤 `AndroidAutoSize` 等宿主适配方案对 `DisplayMetrics.density` 的异常覆写，
 * 并将 `fontScale` 安全夹紧，避免宿主大字档位将模块弹层撑爆。
 */
data class HostUiMetrics(
    val density: Float,
    val scaledDensity: Float,
    val fontScale: Float,
    val isRtl: Boolean,
)

/**
 * 宿主进程 Context / Theme / Density / FontScale 隔离层（v2.5.0，零 AndroidX 依赖）：
 * - [viewContext] 解包 `Activity.baseContext` 绕过宿主多层重写的 `getResources()`/`getTheme()`，实现子 View 百倍构造加速；
 * - [wrapTheme] 包裹干净的平台原生主题，免疫宿主 AppCompat/自定义 EditText/SeekBar 样式污染；
 * - [resolveSafeMetrics] 优先读取当前 `Display` 对应的物理基准密度（避免把外接屏/副屏合法低 DPI 误判为 AutoSize 污染），再纠正异常 `density` 并夹紧 `fontScale`。
 */
object HostContextIsolation {
    const val MIN_FONT_SCALE = 0.85f
    const val MAX_FONT_SCALE = 1.35f
    /** 宿主 `density` 与当前显示器物理 `density` 偏离超过 15% 时视为 AutoSize 等第三方改写。 */
    const val MAX_DENSITY_DRIFT_RATIO = 0.15f

    /**
     * 解包宿主 `Activity.baseContext` 用于构造普通子 View（TextView/LinearLayout/EditText 等），
     * 跳过宿主 Activity 重写的资源/主题拦截链；注意 Dialog/Window 令牌仍须直接传 `Activity`。
     */
    fun viewContext(context: Context): Context =
        (context as? Activity)?.baseContext ?: context

    /**
     * 使用系统原生干净主题包裹安全上下文，隔离宿主自定义的 EditText 光标、水波纹、字体与控件默认样式。
     */
    fun wrapTheme(base: Context, dark: Boolean): Context {
        val raw = viewContext(base)
        val themeRes = if (dark) {
            android.R.style.Theme_DeviceDefault_NoActionBar
        } else {
            android.R.style.Theme_DeviceDefault_Light_NoActionBar
        }
        return ContextThemeWrapper(raw, themeRes)
    }

    /**
     * 解析不受宿主 `AndroidAutoSize` 与极端字体倍率污染的安全度量，
     * 并通过当前 `Display` 基准密度兼容外接显示器 / 副屏的合法低 DPI。
     */
    @JvmOverloads
    fun resolveSafeMetrics(
        context: Context,
        respectHostFontScale: Boolean = true,
        maxFontScale: Float = MAX_FONT_SCALE,
    ): HostUiMetrics {
        val res = context.resources
        val appDm = res?.displayMetrics
        val appCfg = res?.configuration
        val displayDensity = resolveDisplayDensity(context)
        val sysRes = try {
            Resources.getSystem()
        } catch (_: Exception) {
            null
        }
        val sysDm = sysRes?.displayMetrics
        val sysCfg = sysRes?.configuration
        val appDensity = appDm?.density ?: 0f
        val appFontScale = appCfg?.fontScale ?: 0f
        val sysDensity = sysDm?.density ?: 0f
        val sysFontScale = sysCfg?.fontScale ?: 0f
        val referenceDensity = resolveReferenceDensity(displayDensity = displayDensity, systemDensity = sysDensity)
        val isRtl = appCfg != null && appCfg.layoutDirection == View.LAYOUT_DIRECTION_RTL
        return resolveSafeMetricsPure(
            appDensity = appDensity,
            appFontScale = appFontScale,
            systemDensity = referenceDensity,
            systemFontScale = sysFontScale,
            isRtl = isRtl,
            respectHostFontScale = respectHostFontScale,
            maxFontScale = maxFontScale,
        )
    }

    /**
     * 选择对比基准密度（纯函数，100% JVM 可单测）：
     * 优先采用当前 `Display` 的合法物理基准密度，避免外接屏/副屏合法低 DPI 与主屏系统密度不同而被误判为污染。
     */
    fun resolveReferenceDensity(displayDensity: Float?, systemDensity: Float): Float {
        if (displayDensity != null && displayDensity.isFinite() && displayDensity in 0.5f..8f) {
            return displayDensity
        }
        return systemDensity
    }

    private fun resolveDisplayDensity(context: Context): Float? {
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            resolveModernDisplay({ context.display }) {
                context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            }
        } else {
            @Suppress("DEPRECATION")
            val legacy = try {
                context.getSystemService(WindowManager::class.java)?.defaultDisplay
            } catch (_: Exception) {
                null
            } ?: return null
            try {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                legacy.getRealMetrics(dm)
                if (dm.density in 0.5f..8f) return dm.density
            } catch (_: Exception) {
                // 旧系统读取失败时也可使用显示器配置。
            }
            legacy
        } ?: return null
        return try {
            val appCtx = context.applicationContext ?: context
            val displayRes = appCtx.createDisplayContext(display).resources
            densityFromDisplayConfig(displayRes.configuration.densityDpi, displayRes.displayMetrics.density)
        } catch (_: Exception) {
            null
        }
    }

    // API 30+ 的非可视化上下文可能返回空值或抛出异常，仅此时查询默认屏。
    internal inline fun <T> resolveModernDisplay(current: () -> T?, fallback: () -> T?): T? {
        val display = try {
            current()
        } catch (_: Exception) {
            null
        }
        return display ?: try {
            fallback()
        } catch (_: Exception) {
            null
        }
    }

    // 优先使用目标显示器的配置，避免宿主原地改写 DisplayMetrics.density 污染基准。
    internal fun densityFromDisplayConfig(densityDpi: Int, metricsDensity: Float): Float {
        val density = densityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        return if (density in 0.5f..8f) density else metricsDensity
    }

    /** 纯函数度量解析与夹紧（100% JVM 可单测）。 */
    @JvmOverloads
    fun resolveSafeMetricsPure(
        appDensity: Float,
        appFontScale: Float,
        systemDensity: Float,
        systemFontScale: Float = 1f,
        isRtl: Boolean = false,
        respectHostFontScale: Boolean = true,
        maxFontScale: Float = MAX_FONT_SCALE,
    ): HostUiMetrics {
        val sysValid = systemDensity.isFinite() && systemDensity in 0.5f..8f
        val appValid = appDensity.isFinite() && appDensity in 0.5f..8f
        val safeDensity = when {
            sysValid && !appValid -> systemDensity
            sysValid && abs(appDensity - systemDensity) / systemDensity > MAX_DENSITY_DRIFT_RATIO -> systemDensity
            appValid -> appDensity
            sysValid -> systemDensity
            else -> 1f
        }
        val rawFont = when {
            respectHostFontScale && appFontScale.isFinite() && appFontScale > 0f -> appFontScale
            systemFontScale.isFinite() && systemFontScale > 0f -> systemFontScale
            else -> 1f
        }
        val upper = if (maxFontScale.isFinite()) maxFontScale.coerceAtLeast(MIN_FONT_SCALE) else MAX_FONT_SCALE
        val clampedFont = rawFont.coerceIn(MIN_FONT_SCALE, upper)
        return HostUiMetrics(
            density = safeDensity,
            scaledDensity = safeDensity * clampedFont,
            fontScale = clampedFont,
            isRtl = isRtl,
        )
    }
}
