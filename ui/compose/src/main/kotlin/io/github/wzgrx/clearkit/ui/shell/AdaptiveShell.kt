package io.github.wzgrx.clearkit.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.liquidGlass
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.Radius

/** 窗口宽度分级（遵循 Material / Android 折叠屏与平板断点）。 */
@Immutable
enum class ClearWindowSizeClass {
    /** 手机竖屏（< 600dp）：单栏 + 悬浮玻璃底栏。 */
    COMPACT,
    /** 折叠屏展开 / 小平板（600dp..839dp）：左侧玻璃导航轨 + 居中限宽内容。 */
    MEDIUM,
    /** 大屏平板 / 横屏桌面（>= 840dp）：左侧玻璃导航轨 + 支持主副双栏。 */
    EXPANDED,
}

/** 根据可用宽度（dp）计算窗口分级（纯函数，可 JVM 单测）。 */
fun clearWindowSizeClass(widthDp: Int): ClearWindowSizeClass = when {
    widthDp >= 840 -> ClearWindowSizeClass.EXPANDED
    widthDp >= 600 -> ClearWindowSizeClass.MEDIUM
    else -> ClearWindowSizeClass.COMPACT
}

val LocalWindowSizeClass = staticCompositionLocalOf { ClearWindowSizeClass.COMPACT }

/**
 * 大屏侧边液态玻璃导航轨（折叠屏展开 / 平板自动替换底部 `GlassTabBar`）。
 */
@Composable
fun GlassNavRail(
    tabs: List<ShellTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val clamped = selected.coerceIn(0, tabs.lastIndex)
    val c = Clear.colors
    val haptics = Clear.haptics
    val itemShape = Clear.shapes.small
    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
            .width(80.dp)
            .fillMaxHeight()
            .liquidGlass(RoundedRectangle(Radius.hero))
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        tabs.forEachIndexed { i, tab ->
            val on = i == clamped
            val tint = if (on) c.accentInk else c.textSecondary
            Column(
                modifier = Modifier
                    .clip(itemShape)
                    .background(if (on) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(selected = on, role = Role.Tab) {
                        if (!on) haptics.perform(ClearHaptic.TICK)
                        onSelect(i)
                    }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                Text(
                    text = tab.label,
                    color = tint,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 自适应双栏容器：
 * - 在 [ClearWindowSizeClass.EXPANDED]（或容器宽度 >= [twoPaneBreakpoint]）下左右并排渲染主栏与副栏（如「实物预览 + 设置列表」或「分类列表 + 详情」）；
 * - 在手机 / 紧凑宽度下自动回落为只渲染 [primary]（或按需由业务切页），确保大屏不把卡片拉成超宽细条。
 */
@Composable
fun AdaptiveTwoPane(
    primary: @Composable () -> Unit,
    secondary: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    primaryWeight: Float = 0.44f,
    twoPaneBreakpoint: Dp = 760.dp,
    maxContentWidth: Dp = 1120.dp,
) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= twoPaneBreakpoint
        if (wide) {
            val w1 = primaryWeight.coerceIn(0.25f, 0.75f)
            Row(
                Modifier
                    .widthIn(max = maxContentWidth)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(w1)) { primary() }
                Box(Modifier.weight(1f - w1)) { secondary() }
            }
        } else {
            Box(Modifier.fillMaxWidth()) { primary() }
        }
    }
}
