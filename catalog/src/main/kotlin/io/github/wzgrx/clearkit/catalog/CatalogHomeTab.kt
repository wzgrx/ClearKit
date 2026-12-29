package io.github.wzgrx.clearkit.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.BlockHeading
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearHeroBarTile
import io.github.wzgrx.clearkit.ui.components.ClearHeroRankTile
import io.github.wzgrx.clearkit.ui.components.HeroBentoTile
import io.github.wzgrx.clearkit.ui.components.HeroCarousel
import io.github.wzgrx.clearkit.ui.components.HeroCarouselPage
import io.github.wzgrx.clearkit.ui.components.HeroStatStrip
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.LocalClearToast
import io.github.wzgrx.clearkit.ui.components.QuickEntry
import io.github.wzgrx.clearkit.ui.components.QuickGrid
import io.github.wzgrx.clearkit.ui.components.Segmented
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.TileGrid
import io.github.wzgrx.clearkit.ui.components.ToggleTile
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearMotionScheme
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.shell.LocalWindowSizeClass
import io.github.wzgrx.clearkit.ui.theme.ClearHue

@Composable
internal fun HomeCatalogTab(
    dark: Boolean,
    onDarkChange: (Boolean) -> Unit,
    highContrast: Boolean,
    onHighContrastChange: (Boolean) -> Unit,
    preset: CatalogAccentPreset,
    onPresetChange: (CatalogAccentPreset) -> Unit,
    compact: Boolean,
    onCompactChange: (Boolean) -> Unit,
    reduceMotion: Boolean,
    onReduceMotionChange: (Boolean) -> Unit,
    expressiveMotion: Boolean,
    onExpressiveMotionChange: (Boolean) -> Unit,
    glass: Boolean,
    onGlassChange: (Boolean) -> Unit,
    haptics: Boolean,
    onHapticsChange: (Boolean) -> Unit,
    adaptive: Boolean,
    onAdaptiveChange: (Boolean) -> Unit,
) {
    val nav = LocalNavigator.current
    val toast = LocalClearToast.current
    val sizeClass = LocalWindowSizeClass.current
    var quickA by remember { mutableStateOf(true) }
    var quickB by remember { mutableStateOf(false) }

    LazyPageFrame(
        title = "ClearKit 陈列馆",
        subtitle = "$APP_VERSION_TAG · G² 连续圆角 · 120Hz 虚拟化 · ${sizeClass.name}",
        back = false,
        actions = {
            IconButton(
                icon = if (dark) ClearIcons.Sun else ClearIcons.Moon,
                label = "切换深浅模式",
                onClick = { onDarkChange(!dark) },
                filled = true,
            )
        },
    ) {
        item(key = "hero") {
            HeroCarousel(
                liveOk = true,
                autoRotateMillis = 0L,
                pages = listOf(
                    HeroCarouselPage(
                        title = "ClearKit $APP_VERSION 概览",
                        badge = APP_VERSION_TAG,
                        action = "图标墙",
                        onAction = { nav.open("detail/icons") },
                    ) { jumpTo ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HeroBentoTile("渲染目标", "120", "Hz", "双轨弹簧物理", Modifier.weight(1f).fillMaxHeight()) { jumpTo(1) }
                            HeroBentoTile("双端引擎", "2", "套", "Compose + View", Modifier.weight(1f).fillMaxHeight()) {
                                toast?.show("App 端与宿主端 1:1 像素对齐", tone = Tone.OK)
                            }
                        }
                    },
                    HeroCarouselPage(
                        title = "自适应布局状态",
                        badge = sizeClass.name,
                        action = "子页测试",
                        onAction = { nav.open("detail/editor") },
                    ) { _ ->
                        HeroStatStrip(
                            title = "窗口断点分级",
                            stat = sizeClass.name,
                            detail = "自动切换悬浮玻璃底栏或侧边导航轨",
                            modifier = Modifier.weight(1f),
                        )
                    },
                    HeroCarouselPage(
                        title = "拦截排行与模块占比",
                        badge = "TOP",
                        action = "详情",
                        onAction = { toast?.show("ClearHeroRankTile / ClearHeroBarTile", tone = Tone.INFO) },
                    ) { _ ->
                        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ClearHeroRankTile(
                                title = "开屏与信息流广告",
                                valueText = "128 次",
                                progress = 0.82f,
                                rankBadge = "1",
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ClearHeroBarTile("Compose", "64%", 0.64f, modifier = Modifier.weight(1f))
                                ClearHeroBarTile("HostView", "36%", 0.36f, modifier = Modifier.weight(1f))
                            }
                        }
                    },
                ),
            )
        }
        item(key = "accent") {
            Segmented(
                items = CatalogAccentPreset.entries.map { it.label.substringBefore(' ') },
                selected = preset.ordinal,
                modifier = Modifier.padding(bottom = 10.dp),
            ) { idx -> onPresetChange(CatalogAccentPreset.entries[idx]) }
            ClearCardGroup(
                title = "实时主题调参（ClearCardGroup 声明式分组）",
                footer = "零 SideEffect · 自动管理相邻单分割线与 G² 20dp 外框",
            ) {
                item { SwitchRow("深色主题", "WCAG AA ≥ 4.5:1 自动对比度", checked = dark, onChange = onDarkChange) }
                item { SwitchRow("高对比度无障碍模式", "强化文字对比与控件边界清晰度", checked = highContrast, onChange = onHighContrastChange) }
                item { SwitchRow("高密度布局", "默认 52dp 行高，关闭为 60dp 宽松模式", checked = compact, onChange = onCompactChange) }
                item { SwitchRow("灵动表现物理轨（Expressive）", "ClearMotionScheme.Expressive 空间弹性过冲", checked = expressiveMotion, onChange = onExpressiveMotionChange) }
                item { SwitchRow("液态玻璃材质", "Android 12+ 实时背景模糊与透镜折射", checked = glass, onChange = onGlassChange) }
                item { SwitchRow("线性马达触觉", "开关、分段、滑块与底栏拖格分级触感", checked = haptics, onChange = onHapticsChange) }
                item { SwitchRow("大屏自适应壳层", "平板/折叠屏切换左侧玻璃导航轨", checked = adaptive, onChange = onAdaptiveChange) }
                item { SwitchRow("减少动效", "关闭弹簧、回弹与微光动画", checked = reduceMotion, onChange = onReduceMotionChange) }
            }
        }
        item(key = "tiles") {
            BlockHeading("常用快捷块", action = "弹出 Toast") {
                toast?.show("已触发队列化悬浮提示", detail = "按住可暂停消失", tone = Tone.OK, actionLabel = "撤销") {}
            }
            TileGrid(
                items = listOf("示例开关 A" to quickA, "示例开关 B" to quickB),
            ) { (name, checked), mod ->
                ToggleTile(
                    icon = if (name.endsWith("A")) ClearIcons.Shield else ClearIcons.Sparkle,
                    hue = if (name.endsWith("A")) ClearHue.TEAL else ClearHue.ORANGE,
                    title = name,
                    subtitle = if (checked) "已启用" else "未启用",
                    checked = checked,
                    modifier = mod,
                ) {
                    if (name.endsWith("A")) quickA = !quickA else quickB = !quickB
                }
            }
        }
        item(key = "quick") {
            QuickGrid(
                entries = listOf(
                    QuickEntry("icons", "图标墙", ClearIcons.Palette),
                    QuickEntry("editor", "守卫子页", ClearIcons.Edit),
                    QuickEntry("toast", "撤销条", ClearIcons.Undo),
                    QuickEntry("page", "普通子页", ClearIcons.Layers),
                ),
            ) { entry ->
                when (entry.key) {
                    "icons" -> nav.open("detail/icons")
                    "editor" -> nav.open("detail/editor")
                    "toast" -> toast?.show("已应用批量修改", actionLabel = "撤销", tone = Tone.INFO) {}
                    else -> nav.open("detail/sample")
                }
            }
        }
    }
}
