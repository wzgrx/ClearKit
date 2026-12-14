package io.github.clearkit.starter.app.ui.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.ui.PageScaffold
import io.github.clearkit.starter.app.ui.components.PagePreviewCard
import io.github.clearkit.starter.app.ui.components.SettingChoice
import io.github.clearkit.starter.app.ui.components.SettingToggle
import io.github.clearkit.starter.app.ui.theme.DefaultStarterAccent
import io.github.clearkit.starter.model.config.ConfigDocument
import io.github.clearkit.starter.model.settings.Settings
import io.github.wzgrx.clearkit.ui.components.BottomActions
import io.github.wzgrx.clearkit.ui.components.ClearColorPicker
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.ColorSwatch
import io.github.wzgrx.clearkit.ui.components.InCard
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.components.normalizeHexColor

private val ap = Settings.Appearance

/** 外观与主题：主题方式、强调色（直接委托 `ClearColorPicker`）、界面密度、减少动效、模块语言与恢复默认。 */
@Composable
fun AppearancePage() {
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val saved = values[ap.accent.key] as? String ?: ""
    var hex by remember(saved) { mutableStateOf(saved) }
    var resetting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, Tone>?>(null) }
    val changed = ap.all.filter { values[it.key] != null }
    val swatches = remember { ap.accent.presets.map { ColorSwatch(it.label, "#${it.id.removePrefix("#")}") } }

    fun pick(v: String) {
        hex = v
        if (v.isBlank()) {
            app.settings.reset(ap.accent)
            return
        }
        val normalized = normalizeHexColor(v, allowAlpha = false) ?: return
        app.settings.set(ap.accent, normalized.removePrefix("#"))
    }

    PageScaffold(
        "外观与主题", "只改【模块】自己的界面",
        bottom = if (!resetting) null else ({
            BottomActions("取消", { resetting = false }, "恢复 ${changed.size} 项") {
                app.settings.atomically { changed.forEach { reset(it) } }
                hex = ""
                resetting = false
                message = "已恢复默认外观" to Tone.OK
            }
        }),
    ) {
        PagePreviewCard("appearance")
        CloseCard()
        message?.let { (t, tone) -> Notice(t, tone) }
        if (resetting) {
            SectionLabel("会恢复的项")
            changed.forEachIndexed { i, s ->
                ValueRow(
                    s.title,
                    "${ConfigDocument.describe(s, values[s.key])} → ${ConfigDocument.describe(s, null)}",
                    "",
                    divider = i < changed.lastIndex,
                )
            }
            return@PageScaffold
        }
        SectionLabel("主题")
        SettingChoice(ap.themeMode)
        SectionLabel("强调色")
        InCard(last = true) {
            ClearColorPicker(
                valueHex = hex,
                onValueChange = ::pick,
                swatches = swatches,
                allowAlpha = false,
                allowEmptyDefault = true,
                defaultAccent = DefaultStarterAccent,
                fieldLabel = "自定义色值（六位色值，留空用默认）",
                fieldPlaceholder = "#0B6E69",
            )
        }
        SectionLabel("可读性")
        SettingChoice(ap.density)
        SettingToggle(ap.reduceMotion)
        ValueRow("文字大小", "跟随系统的字体大小设置；固定底栏不会被大字体挡住", "跟随系统", divider = false)
        SectionLabel("语言与恢复")
        SettingChoice(ap.locale)
        NavRow(
            "恢复默认外观",
            if (changed.isEmpty()) "现在就是默认外观" else "会恢复 ${changed.size} 项，先列出再确认",
            enabled = changed.isNotEmpty(),
            divider = false,
        ) { resetting = true }
    }
}
