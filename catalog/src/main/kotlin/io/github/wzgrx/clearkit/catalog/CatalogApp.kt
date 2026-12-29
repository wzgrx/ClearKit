package io.github.wzgrx.clearkit.catalog

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.wzgrx.clearkit.ui.components.CategoryRow
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearConfirmSheet
import io.github.wzgrx.clearkit.ui.components.LocalClearToast
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearMotionScheme
import io.github.wzgrx.clearkit.ui.shell.ClearShell
import io.github.wzgrx.clearkit.ui.shell.LazyCardGroup
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.shell.UnsavedGuard
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.ViewAccent

internal const val APP_VERSION = BuildConfig.VERSION_NAME
internal const val APP_VERSION_TAG = "v$APP_VERSION"

enum class CatalogAccentPreset(val label: String, val compose: ClearAccent, val view: ViewAccent) {
    TEAL("青绿 Teal", ClearAccent.Teal, ViewAccent.Teal),
    ROSE("玫红 Rose", ClearAccent.Rose, ViewAccent.Rose),
    COPPER("暖铜 Copper", ClearAccent.Copper, ViewAccent.Copper),
    EMERALD("翠绿 Seed", ClearAccent.from(androidx.compose.ui.graphics.Color(0xFF1F8A5B)), ViewAccent.from(0xFF1F8A5B.toInt())),
}

@Composable
fun CatalogApp(
    activity: Activity? = null,
    initialDark: Boolean = false,
    initialAccent: CatalogAccentPreset = CatalogAccentPreset.TEAL,
    initialAdaptive: Boolean = true,
    onBindCapsule: (HostFloatingCapsule?) -> Unit = {},
    initialHighContrast: Boolean = false,
    onDarkModeChanged: (Boolean) -> Unit = {},
) {
    var dark by rememberSaveable(initialDark) { mutableStateOf(initialDark) }
    DisposableEffect(dark) {
        onDarkModeChanged(dark)
        onDispose { }
    }
    var highContrast by rememberSaveable(initialHighContrast) { mutableStateOf(initialHighContrast) }
    var preset by rememberSaveable(initialAccent) { mutableStateOf(initialAccent) }
    var compact by rememberSaveable { mutableStateOf(true) }
    var reduceMotion by rememberSaveable { mutableStateOf(false) }
    var expressiveMotion by rememberSaveable { mutableStateOf(false) }
    var glass by rememberSaveable { mutableStateOf(true) }
    var haptics by rememberSaveable { mutableStateOf(true) }
    var adaptive by rememberSaveable(initialAdaptive) { mutableStateOf(initialAdaptive) }

    val tabs = remember {
        listOf(
            ShellTab("home", "总览", ClearIcons.Home),
            ShellTab("components", "组件", ClearIcons.Grid),
            ShellTab("preview", "预览", ClearIcons.Eye),
            ShellTab("host", "宿主", ClearIcons.FloatingBall),
        )
    }

    ClearTheme(
        colors = clearColors(preset.compose, dark = dark, highContrast = highContrast),
        compact = compact,
        reduceMotion = reduceMotion,
        glass = glass,
        haptics = haptics,
        motion = if (expressiveMotion) ClearMotionScheme.Expressive else ClearMotionScheme.Standard,
    ) {
        ClearShell(
            tabs = tabs,
            tabOf = { key -> tabs.indexOfFirst { it.key == key }.takeIf { it >= 0 } },
            adaptive = adaptive,
            tab = { t ->
                when (t.key) {
                    "home" -> HomeCatalogTab(
                        dark = dark,
                        onDarkChange = { dark = it },
                        highContrast = highContrast,
                        onHighContrastChange = { highContrast = it },
                        preset = preset,
                        onPresetChange = { preset = it },
                        compact = compact,
                        onCompactChange = { compact = it },
                        reduceMotion = reduceMotion,
                        onReduceMotionChange = { reduceMotion = it },
                        expressiveMotion = expressiveMotion,
                        onExpressiveMotionChange = { expressiveMotion = it },
                        glass = glass,
                        onGlassChange = { glass = it },
                        haptics = haptics,
                        onHapticsChange = { haptics = it },
                        adaptive = adaptive,
                        onAdaptiveChange = { adaptive = it },
                    )
                    "components" -> ComponentsCatalogTab()
                    "preview" -> PreviewCatalogTab()
                    else -> HostViewCatalogTab(
                        activity = activity,
                        preset = preset,
                        dark = dark,
                        highContrast = highContrast,
                        onBindCapsule = onBindCapsule,
                    )
                }
            },
            page = { route ->
                when (route) {
                    "detail/editor" -> UnsavedDetailPage()
                    "detail/icons" -> IconsWallPage()
                    else -> PageFrame(title = "示例子页", subtitle = route) {
                        SectionLabel("HyperOS 物理转场子页")
                        ValueRow("当前路由", value = route, divider = false)
                    }
                }
            },
        )
    }
}


@Composable
private fun UnsavedDetailPage() {
    var dirty by rememberSaveable { mutableStateOf(true) }
    val toast = LocalClearToast.current
    UnsavedGuard(dirty = dirty, onSave = {
        dirty = false
        toast?.show("已保存修改", tone = Tone.OK)
    })
    PageFrame(title = "未保存守卫演示", subtitle = "使用统一 ClearConfirmSheet 替代裸弹窗") {
        ClearCardGroup(title = "修改状态") {
            item { SwitchRow("存在未保存修改", summary = "开启后点击返回将弹出 ClearKit ClearConfirmSheet", checked = dirty, onChange = { dirty = it }) }
        }
    }
}

@Composable
private fun IconsWallPage() {
    val icons = remember {
        listOf(
            "Home" to ClearIcons.Home, "Shield" to ClearIcons.Shield, "FloatingBall" to ClearIcons.FloatingBall,
            "Regex" to ClearIcons.Regex, "Sensor" to ClearIcons.Sensor, "Bug" to ClearIcons.Bug,
            "Code" to ClearIcons.Code, "Export" to ClearIcons.Export, "Import" to ClearIcons.Import,
            "Tune" to ClearIcons.Tune, "Terminal" to ClearIcons.Terminal, "LayersOff" to ClearIcons.LayersOff,
            "Refresh" to ClearIcons.Refresh, "Menu" to ClearIcons.Menu, "Sparkle" to ClearIcons.Sparkle,
            "Palette" to ClearIcons.Palette,
        )
    }
    LazyPageFrame(title = "ClearIcons 图标墙", subtitle = "统一 24×24 · 2px 圆头线条图标") {
        item(key = "wall") {
            LazyCardGroup {
                icons.forEachIndexed { i, (name, icon) ->
                    CategoryRow(
                        icon = icon,
                        hue = ClearHue.entries[i % ClearHue.entries.size],
                        title = name,
                        subtitle = "ClearIcons.$name",
                        on = null,
                        total = null,
                        divider = i < icons.lastIndex,
                        onClick = {},
                    )
                }
            }
        }
    }
}
