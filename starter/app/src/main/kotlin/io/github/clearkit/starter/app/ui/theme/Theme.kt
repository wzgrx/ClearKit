package io.github.clearkit.starter.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.Color
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.hook.ui.ZhText
import io.github.clearkit.starter.model.settings.MapSettingsReader
import io.github.clearkit.starter.model.settings.Settings
import io.github.wzgrx.clearkit.ui.motion.rememberSystemUiEffects
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearColors
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.parseAccent

/** 模板默认强调色种子（由 `tools/new_module.py --accent` 自动替换，请保留精确字面量格式）。 */
val DEFAULT_ACCENT_COLOR = Color(0xFF0B6E69)

/** 模板默认强调色派生组（浅/深色 WCAG AA 对比度由 ClearKit 自动保障）。 */
val DefaultStarterAccent: ClearAccent = ClearAccent.from(DEFAULT_ACCENT_COLOR)

/** 构造浅/深色与可选自定义强调色对应的 ClearKit 色板。 */
fun starterColors(dark: Boolean, accentHex: String = ""): ClearColors {
    val accent = parseAccent(accentHex)?.let(ClearAccent::from) ?: DefaultStarterAccent
    return clearColors(accent = accent, dark = dark)
}

/**
 * 模块 App 根主题（直接委托 ClearKit v2.5 `ClearTheme` + `rememberSystemUiEffects()`）：
 * 同步响应主题模式、强调色、界面密度、减少动效、系统省电与繁简文字转换。
 */
@Composable
fun BcTheme(content: @Composable () -> Unit) {
    val values by ModuleApp.instance.settings.values.collectAsState()
    val reader = MapSettingsReader { values[it] }
    val a = Settings.Appearance
    val dark = when (reader[a.themeMode]) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val colors = starterColors(dark = dark, accentHex = reader[a.accent])
    val compact = reader[a.density] != "comfortable"
    val systemEffects = rememberSystemUiEffects()
    val reduceMotion = reader[a.reduceMotion] || systemEffects.reduceMotion
    val locale = reader[a.locale]
    ZhText.mode = locale
    key(locale) {
        ClearTheme(
            colors = colors,
            compact = compact,
            reduceMotion = reduceMotion,
            haptics = systemEffects.haptics,
            lowPower = systemEffects.lowPower,
            textTransform = ZhText::convert,
            content = content,
        )
    }
}
