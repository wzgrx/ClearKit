package io.github.wzgrx.clearkit.ui.components

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter

/** 内部协调：当外层 `PageFrame` / `LazyPageFrame` 的底部槽位已处理导航条与键盘避让时，避免 [BottomActions] 重复叠加系统底距。 */
internal val LocalBottomSlotManagesInsets = compositionLocalOf { false }

@Immutable
sealed interface PillStyle {
    /** 实心强调色：一页里最主要的动作。 */
    data object Primary : PillStyle
    /** 浅强调底：次要但常用。 */
    data object Tonal : PillStyle
    /** 描边：取消、返回修改。 */
    data object Outline : PillStyle
    /** 只有字。 */
    data object Text : PillStyle
    /** 危险操作：删除、清空。 */
    data object Danger : PillStyle
    data class Custom(val bg: Color, val fg: Color) : PillStyle
}

/**
 * 胶囊按钮（规范 v1 / v2.5：按钮都是胶囊）：
 * 支持可选 [loading] 异步提交态（自动禁止重复点击并在原地居中展示 16dp 环形进度，保持按钮宽度不跳动）。
 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    loading: Boolean = false,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val interactive = enabled && !loading
    val visualActive = enabled || loading
    val (bg, fg) = when (style) {
        PillStyle.Primary -> (if (visualActive) c.accent else c.muted) to (if (visualActive) c.onAccent else c.textDisabled)
        PillStyle.Tonal -> c.accentSoft to (if (visualActive) c.accentInk else c.textDisabled)
        PillStyle.Outline -> Color.Transparent to (if (visualActive) c.text else c.textDisabled)
        PillStyle.Text -> Color.Transparent to (if (visualActive) c.accentInk else c.textDisabled)
        PillStyle.Danger -> c.dangerSoft to (if (visualActive) c.onDangerSoft else c.textDisabled)
        is PillStyle.Custom -> if (visualActive) style.bg to style.fg else c.muted to c.textDisabled
    }
    val shape = Clear.shapes.pill
    val outlineColor = if (visualActive) c.fieldBorder else c.line
    Box(
        modifier = modifier
            .widthIn(min = 44.dp)
            .heightIn(min = height)
            .clip(shape)
            .background(bg)
            .then(if (style == PillStyle.Outline) Modifier.border(1.dp, outlineColor, shape) else Modifier)
            .then(if (loading) Modifier.semantics { stateDescription = "正在处理" } else Modifier)
            .clickable(enabled = interactive, role = Role.Button) {
                haptics.perform(if (style == PillStyle.Danger) ClearHaptic.REJECT else ClearHaptic.TICK)
                onClick()
            }
            .padding(horizontal = if (style == PillStyle.Text) 10.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.graphicsLayer { alpha = if (loading) 0f else 1f },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = Clear.type.body, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = fg,
                strokeWidth = 2.dp,
            )
        }
    }
}

/**
 * 页底固定的一对按钮：左次要（描边）、右主要（实心），顶部带 0.5dp 细分割线。
 * [applySystemInsets] 默认 true 自动避让导航条与软键盘；当放入 `PageFrame` / `LazyPageFrame` 底部槽位时自动去重杜绝双叠。
 */
@Composable
fun BottomActions(
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    primary: String,
    primaryEnabled: Boolean = true,
    applySystemInsets: Boolean = true,
    onPrimary: () -> Unit,
) {
    val c = Clear.colors
    val shouldApplyInsets = applySystemInsets && !LocalBottomSlotManagesInsets.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.ground)
            .then(
                if (shouldApplyInsets) {
                    Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                } else {
                    Modifier
                },
            ),
    ) {
        ClearDivider(startIndent = 0.dp, endIndent = 0.dp)
        Row(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (secondary != null) PillButton(secondary, onSecondary, Modifier.weight(0.42f), PillStyle.Outline, height = 46.dp)
            PillButton(primary, onPrimary, Modifier.weight(0.58f), PillStyle.Primary, enabled = primaryEnabled, height = 46.dp)
        }
    }
}

/** 图标按钮（44 触摸区）。[filled] 时是浅灰圆底（一级页页头右边的按钮）。 */
@SuppressLint("ModifierParameter")
@Composable
fun IconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    filled: Boolean = false,
    tint: Color? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Clear.colors
    val base = modifier.size(44.dp).clip(CircleShape)
    val styled = if (filled) base.background(c.muted) else base
    Box(styled.clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = if (enabled) (tint ?: c.text) else c.textDisabled, modifier = Modifier.size(22.dp))
    }
}
