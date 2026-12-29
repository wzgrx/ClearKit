package io.github.wzgrx.clearkit.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearSprings
import io.github.wzgrx.clearkit.ui.motion.liquidGlass
import io.github.wzgrx.clearkit.ui.theme.Clear
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 底栏上的一个页签。 */
@Immutable
data class ShellTab(val key: String, val label: String, val icon: ImageVector)

/** 悬浮底栏的尺寸。页签页的列表底部要留出 [space]（大字体下使用 [spaceFor] 动态联动），最后一行不会被底栏挡住。 */
object TabBarSize {
    val height = 64.dp
    val side = 16.dp
    val gap = 12.dp
    /** 1.0× 默认字体下底栏占掉的高度（不含系统导航条）。 */
    val space = height + gap + 12.dp

    /** 按系统字体缩放比例计算悬浮底栏真实预留高度（与 [GlassTabBar] 同步，防大字体遮挡末行）。 */
    fun spaceFor(fontScale: Float): Dp = height * fontScale.coerceIn(1f, 1.25f) + gap + 12.dp
}

/**
 * 液态玻璃底栏（规范 v2.2.0）：浮在页面上的 G² 胶囊，内容从下面滚过去。
 * - 浅色模式自动叠高纯净度暖白衬底与细描边，杜绝毛玻璃透出下方高饱和红绿按钮形成脏色污渍；
 * - 底部安全区自带与页面底色 [ClearColors.ground] 衔接的羽化封口遮罩，彻底消除底栏与屏底缝隙透出半截文字或图标；
 * - 选中项下面一颗“水滴”，换页签时用欠阻尼弹簧滑过去，滑得快时横向拉长、纵向压扁；
 * - 手指在底栏上左右拖，水滴跟着走，松手停在最近的一项并切过去；
 * - [progress]（0 收起、1 显示）只在绘制层里读：进出子页面时底栏平移淡出，页面不用重新测量。
 */
@Composable
fun GlassTabBar(tabs: List<ShellTab>, selected: Int, bottom: Dp, modifier: Modifier = Modifier, progress: () -> Float = { 1f }, onSelect: (Int) -> Unit) {
    if (tabs.isEmpty()) return
    val clampedSelected = selected.coerceIn(0, tabs.lastIndex)
    val pill = remember { Animatable(clampedSelected.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val reduce = Clear.reduceMotion
    // 手势协程跨越选中项变化，结束时读最新状态；不因切页重启正在拖动的手势。
    val currentSelection by rememberUpdatedState(clampedSelected)
    val selectCurrent by rememberUpdatedState(onSelect)
    val reducedMotion by rememberUpdatedState(reduce)
    val haptics by rememberUpdatedState(Clear.haptics)
    LaunchedEffect(clampedSelected, reduce, dragging) {
        if (!dragging) {
            if (reduce) pill.snapTo(clampedSelected.toFloat())
            else pill.animateTo(clampedSelected.toFloat(), ClearSprings.pill)
        }
    }
    val c = Clear.colors
    val pillShape = Clear.shapes.pill
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.25f)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val rtlSign by rememberUpdatedState(if (isRtl) -1f else 1f)
    val barHeight = TabBarSize.height * fontScale
    val bottomSealBrush = remember(c.ground) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.38f to c.ground.copy(alpha = 0.88f),
                0.68f to c.ground,
                1f to c.ground,
            ),
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = progress()
                translationY = (1f - p) * (size.height + (bottom + TabBarSize.gap).toPx())
                alpha = p.coerceIn(0f, 1f)
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        // 底部缝隙羽化封口层：严密遮盖底栏下方与系统导航条之间缝隙，杜绝透出半截文字或图标
        Box(
            Modifier
                .fillMaxWidth()
                .height(bottom + TabBarSize.gap + barHeight * 0.62f)
                .background(bottomSealBrush),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(start = TabBarSize.side, end = TabBarSize.side, bottom = bottom + TabBarSize.gap)
                .heightIn(min = TabBarSize.height)
                .height(barHeight)
                // 单层精确控制浅色薄纱不透明度（0.76f），消除旧版二次叠加 background 导致液态玻璃被闷死的问题
                .liquidGlass(pillShape, surfaceAlpha = if (c.isDark) 0.62f else 0.76f)
                .then(
                    if (!c.isDark) {
                        Modifier.border(0.5.dp, c.line, pillShape)
                    } else {
                        Modifier
                    },
                )
                .pointerInput(tabs.size) {
                    var dragJob: Job? = null
                    var lastTickedIndex = currentSelection
                    val step = { size.width.toFloat() / tabs.size }
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragJob?.cancel()
                            dragging = true
                            lastTickedIndex = currentSelection
                        },
                        onDragEnd = {
                            dragJob?.cancel()
                            val target = pill.value.roundToInt().coerceIn(0, tabs.lastIndex)
                            dragging = false
                            if (target != currentSelection) {
                                selectCurrent(target)
                            }
                        },
                        onDragCancel = {
                            dragJob?.cancel()
                            dragging = false
                        },
                    ) { change, dx ->
                        change.consume()
                        val s = step()
                        if (s > 0f) {
                            val next = (pill.value + (dx * rtlSign) / s).coerceIn(-0.15f, tabs.lastIndex + 0.15f)
                            val hovered = next.roundToInt().coerceIn(0, tabs.lastIndex)
                            if (hovered != lastTickedIndex) {
                                lastTickedIndex = hovered
                                haptics.perform(ClearHaptic.TICK)
                            }
                            dragJob?.cancel()
                            dragJob = scope.launch { pill.snapTo(next) }
                        }
                    }
                },
        ) {
            // 水滴：宽一格，按位置平移；速度越快拉得越长
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(1f / tabs.size)
                    .graphicsLayer {
                        translationX = rtlSign * pill.value * size.width
                        if (reducedMotion) {
                            scaleX = 1f
                            scaleY = 1f
                        } else {
                            val v = abs(pill.velocity)
                            val lift = if (dragging) 1.06f else 1f
                            scaleX = lift * (1f + (v * 0.035f).coerceAtMost(0.3f))
                            scaleY = lift * (1f - (v * 0.012f).coerceAtMost(0.12f))
                        }
                    }
                    .padding(5.dp)
                    .background(c.accentSoft.copy(alpha = if (c.isDark) 0.9f else 0.96f), pillShape),
            )
            Row(Modifier.fillMaxSize().selectableGroup()) {
                tabs.forEachIndexed { i, tab ->
                    val on = i == clampedSelected
                    val tint = if (on) c.accentInk else c.textSecondary
                    Column(
                        Modifier.weight(1f).fillMaxHeight().selectable(selected = on, onClick = {
                            if (!on) haptics.perform(ClearHaptic.TICK)
                            onSelect(i)
                        }, role = Role.Tab),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        Text(
                            tab.label,
                            style = Clear.type.micro,
                            color = tint,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
