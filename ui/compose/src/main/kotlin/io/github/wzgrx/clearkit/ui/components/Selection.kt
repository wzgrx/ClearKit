package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 判断分段控件在大字体或项数较多时是否应自动退化为横向可滚动模式（纯函数，可 JVM 单测）。 */
internal fun shouldScrollSegmented(itemCount: Int, fontScale: Float): Boolean =
    fontScale >= 1.3f || (itemCount > 4 && fontScale >= 1.15f)

/**
 * 分段控件（同级切换，例如“示意图 / 列表”“任务 / 媒体库”，v2.5.0）：
 * - 常规字体下使用绘制层 120Hz 物理弹簧滑块（零重组 `graphicsLayer`，完整支持 RTL 与 `reduceMotion`），
 *   并可选接入 [externalProgress] 与 `HorizontalPager` 实时联动；
 * - 大字体（`fontScale >= 1.3f`）自动退化为横向可滚动分段，防止多字标题被挤压截断。
 */
@Composable
fun Segmented(
    items: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    externalProgress: (() -> Float)? = null,
    onSelect: (Int) -> Unit,
) {
    if (items.isEmpty()) return
    val clamped = selected.coerceIn(0, items.lastIndex)
    val c = Clear.colors
    val s = Clear.shapes
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    val motion = Clear.motion
    val gutter = LocalHorizontalGutter.current
    val fontScale = LocalDensity.current.fontScale
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val itemShape = s.rounded(10.dp)

    if (shouldScrollSegmented(items.size, fontScale)) {
        Row(
            modifier = modifier
                .padding(horizontal = gutter)
                .fillMaxWidth()
                .clip(s.field)
                .background(c.seg)
                .horizontalScroll(rememberScrollState())
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEachIndexed { i, label ->
                val on = i == clamped
                Box(
                    Modifier
                        .heightIn(min = height)
                        .then(if (on) Modifier.shadow(1.dp, itemShape) else Modifier)
                        .clip(itemShape)
                        .background(if (on) c.segOn else Color.Transparent)
                        .selectable(selected = on, role = Role.Tab) {
                            if (!on) haptics.perform(ClearHaptic.TICK)
                            onSelect(i)
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = Clear.type.body,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        color = if (on) c.text else c.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
        return
    }

    val indicator = remember { Animatable(clamped.toFloat()) }
    val hasExternalProgress = externalProgress != null
    LaunchedEffect(clamped, reduce, hasExternalProgress) {
        if (!hasExternalProgress) {
            if (reduce) indicator.snapTo(clamped.toFloat())
            else indicator.animateTo(clamped.toFloat(), motion.fastSpatial)
        }
    }

    Box(
        modifier = modifier
            .padding(horizontal = gutter)
            .fillMaxWidth()
            .clip(s.field)
            .background(c.seg)
            .padding(4.dp),
    ) {
        // 120Hz 绘制层弹簧滑块：宽度占 1 / N，间隙由左右对称内缩保证像素精准对齐
        Box(
            Modifier
                .fillMaxWidth(1f / items.size)
                .height(height)
                .graphicsLayer {
                    val rawPos = externalProgress?.invoke() ?: indicator.value
                    val safePos = if (rawPos.isFinite()) rawPos else clamped.toFloat()
                    val pos = safePos.coerceIn(0f, items.lastIndex.toFloat())
                    val rtlSign = if (isRtl) -1f else 1f
                    translationX = rtlSign * pos * size.width
                }
                .padding(horizontal = 1.dp)
                .shadow(1.dp, itemShape)
                .clip(itemShape)
                .background(c.segOn),
        )
        Row(Modifier.fillMaxWidth()) {
            items.forEachIndexed { i, label ->
                val on = i == clamped
                Box(
                    Modifier
                        .weight(1f)
                        .height(height)
                        .clip(itemShape)
                        .selectable(selected = on, role = Role.Tab) {
                            if (!on) haptics.perform(ClearHaptic.TICK)
                            onSelect(i)
                        }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = Clear.type.body,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        color = if (on) c.text else c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 筛选芯片（全部 / 开着的…）：选中是实心强调色，没选是细描边（规范 v1）。[count] 跟在文字后面。 */
@Composable
fun FilterPill(label: String, selected: Boolean, count: String? = null, onClick: () -> Unit) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val pill = Clear.shapes.pill
    Row(
        Modifier.heightIn(min = 36.dp).clip(pill).background(if (selected) c.accent else Color.Transparent)
            .then(if (selected) Modifier else Modifier.border(1.dp, c.chipBorder, pill))
            .semantics { this.selected = selected }.clickable(role = Role.Tab, onClick = {
                if (!selected) haptics.perform(ClearHaptic.TICK)
                onClick()
            }).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = Clear.type.caption.copy(fontSize = Clear.type.label.fontSize), color = if (selected) c.onAccent else c.textSecondary, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (count != null) Text(count, style = Clear.type.caption, color = (if (selected) c.onAccent else c.textSecondary).copy(alpha = 0.78f), maxLines = 1)
    }
}

/** 一排可横向滚动的筛选芯片；[counts] 按位置给每个芯片的数字（“全部 6”“失败 1”）。 */
@Composable
fun FilterPills(items: List<String>, selected: Int, counts: List<String?> = emptyList(), onSelect: (Int) -> Unit) {
    val gutter = LocalHorizontalGutter.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = gutter, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, s -> FilterPill(s, i == selected, counts.getOrNull(i)) { onSelect(i) } }
    }
}

/** 选项芯片：多选时选中带对勾、浅强调底，[dot] 是分类颜色（空降片段），使用标准无障碍 `ToggleableState`。 */
@Composable
fun ClearChip(label: String, selected: Boolean, dot: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val inCard = LocalInCard.current
    val shape = Clear.shapes.rounded(10.dp)
    val idleBg = if (inCard) c.recessed else c.surface
    Row(
        Modifier.heightIn(min = 36.dp).clip(shape).background(if (selected) c.accentSoft else idleBg)
            .then(if (selected) Modifier else Modifier.border(1.dp, if (enabled) c.chipBorder else c.line, shape))
            .toggleable(
                value = selected,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = {
                    haptics.perform(if (!selected) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                    onClick()
                },
            )
            .padding(start = if (selected) 8.dp else 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(ClearIcons.Check, contentDescription = null, tint = if (enabled) c.accentInk else c.textDisabled, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = Clear.type.body,
            color = when {
                !enabled -> c.textDisabled
                selected -> c.accentInk
                else -> c.text
            },
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

/** 假的搜索框（功能页顶上，CK28-08 大字号与无障碍自适应版）：内容驱动最小 48dp 高度，自然折行不裁剪。 */
@Composable
fun SearchBar(hint: String, onClick: () -> Unit) {
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    val shape = Clear.shapes.field
    Row(
        Modifier
            .padding(horizontal = gutter)
            .padding(bottom = 10.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(c.muted)
            .then(if (!c.isDark) Modifier.border(0.5.dp, c.line, shape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = "搜索", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ClearIcons.Search, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            hint,
            style = Clear.type.body,
            color = c.textTertiary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
