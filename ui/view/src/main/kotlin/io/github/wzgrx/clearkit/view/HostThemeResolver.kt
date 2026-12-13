package io.github.wzgrx.clearkit.view

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build

/** 宿主深浅色跟随策略（规范 v2.3.0）。 */
enum class HostThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromName(name: String?): HostThemeMode = when (name?.trim()?.uppercase()) {
            "DARK" -> DARK
            "LIGHT" -> LIGHT
            else -> SYSTEM
        }
    }
}

/**
 * 宿主端统一主题解析器（规范 v2.3.0）：
 * 整合 `SYSTEM / LIGHT / DARK` 深浅色判定、Android 14+ 系统高对比度检测（`UiModeManager.contrast`）
 * 与自定义十六进制强调色，单源产出 [ClearViewColors]，消除各业务模块手写 80 行透传层。
 */
object HostThemeResolver {
    /** Android 14+ 高对比度判定阈值（`0.0` 标准 / `0.5` 中高 / `1.0` 最高）。 */
    const val HIGH_CONTRAST_THRESHOLD = 0.5f

    /** 根据策略与系统夜间状态判定最终深浅色（纯函数，可 JVM 单测）。 */
    fun resolveDark(mode: HostThemeMode, systemDark: Boolean): Boolean = when (mode) {
        HostThemeMode.DARK -> true
        HostThemeMode.LIGHT -> false
        HostThemeMode.SYSTEM -> systemDark
    }

    /** 根据系统对比度浮点值判定是否启用高对比色板（纯函数，可 JVM 单测）。 */
    fun isHighContrastScore(contrast: Float): Boolean =
        contrast.isFinite() && contrast >= HIGH_CONTRAST_THRESHOLD

    fun isSystemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    fun isHighContrast(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return try {
            val umm = context.getSystemService(UiModeManager::class.java)
            umm != null && isHighContrastScore(umm.contrast)
        } catch (_: Exception) {
            false
        }
    }

    @JvmOverloads
    fun resolveColors(
        context: Context,
        accentHex: String? = null,
        mode: HostThemeMode = HostThemeMode.SYSTEM,
        fallback: ViewAccent = ViewAccent.Teal,
        highContrastOverride: Boolean? = null,
    ): ClearViewColors {
        val dark = resolveDark(mode, isSystemDark(context))
        val hc = highContrastOverride ?: isHighContrast(context)
        return clearViewColors(accentHex = accentHex, dark = dark, fallback = fallback, highContrast = hc)
    }
}
