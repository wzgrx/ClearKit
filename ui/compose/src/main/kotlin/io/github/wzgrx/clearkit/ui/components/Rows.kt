package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import kotlin.math.PI
import kotlin.math.sin

/**
 * 一行：标题、说明、右边的值或控件；可点时整行可点。卡片里行与行之间画分隔线（[divider]），最后一行传 false 收口。
 * v2.5.0 补齐标准无障碍 [toggleableState]、[badgeTone]、状态副注 [statusNote] 与 [onLongClick] 长按动作。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListRow(
    title: String,
    summary: String? = null,
    divider: Boolean = true,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    role: Role? = Role.Button,
    badge: String? = null,
    leading: @Composable (() -> Unit)? = null,
    changed: Boolean = false,
    badgeTone: Tone = Tone.WARN,
    statusNote: String? = null,
    statusNoteTone: Tone = Tone.INFO,
    onLongClick: (() -> Unit)? = null,
    toggleableState: ToggleableState? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val c = Clear.colors
    val dense = Clear.compact
    val haptics = Clear.haptics
    CardRow(divider) {
        val latestLongClick by rememberUpdatedState(onLongClick)
        val interaction = when {
            toggleableState != null && onClick != null && onLongClick == null && (role == Role.Switch || role == Role.Checkbox) -> {
                if (toggleableState == ToggleableState.Indeterminate) {
                    Modifier.triStateToggleable(
                        state = toggleableState,
                        enabled = enabled,
                        role = role,
                        onClick = onClick,
                    )
                } else {
                    Modifier.toggleable(
                        value = toggleableState == ToggleableState.On,
                        enabled = enabled,
                        role = role,
                        onValueChange = { onClick() },
                    )
                }
            }
            onLongClick != null && onClick != null -> {
                Modifier
                    .then(if (toggleableState != null) Modifier.semantics { this.toggleableState = toggleableState } else Modifier)
                    .combinedClickable(
                        enabled = enabled,
                        role = role,
                        onLongClick = {
                            haptics.perform(ClearHaptic.LONG_PRESS)
                            onLongClick()
                        },
                        onClick = onClick,
                    )
            }
            onLongClick != null -> {
                Modifier
                    .semantics {
                        if (toggleableState != null) this.toggleableState = toggleableState
                        if (enabled) {
                            this.onLongClick {
                                haptics.perform(ClearHaptic.LONG_PRESS)
                                latestLongClick?.invoke()
                                true
                            }
                        }
                    }
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        detectTapGestures(
                            onLongPress = {
                                haptics.perform(ClearHaptic.LONG_PRESS)
                                latestLongClick?.invoke()
                            },
                        )
                    }
            }
            onClick != null -> {
                Modifier
                    .then(if (toggleableState != null) Modifier.semantics { this.toggleableState = toggleableState } else Modifier)
                    .clickable(enabled = enabled, role = role, onClick = onClick)
            }
            toggleableState != null -> Modifier.semantics { this.toggleableState = toggleableState }
            else -> Modifier
        }
        Row(
            interaction
                .fillMaxWidth()
                .heightIn(min = if (dense) 52.dp else 60.dp)
                .padding(horizontal = CardPadding, vertical = if (dense) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (changed) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(c.accent))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(title, style = Clear.type.item, color = if (enabled) c.text else c.textDisabled, modifier = Modifier.weight(1f, fill = false))
                    if (!badge.isNullOrBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Badge(badge, tone = badgeTone)
                    }
                }
                if (!summary.isNullOrEmpty()) {
                    var expanded by remember(summary) { mutableStateOf(false) }
                    var cut by remember(summary) { mutableStateOf(false) }
                    Text(
                        summary, style = Clear.type.caption, color = if (enabled) c.textSecondary else c.textDisabled,
                        maxLines = if (dense && !expanded) 2 else Int.MAX_VALUE,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) cut = it.hasVisualOverflow },
                        modifier = Modifier.padding(top = 2.dp).then(
                            if (dense && (cut || expanded)) Modifier.clickable(onClickLabel = if (expanded) "收起说明" else "展开说明") { expanded = !expanded } else Modifier,
                        ),
                    )
                }
                if (!statusNote.isNullOrBlank()) {
                    val noteColor = when (statusNoteTone) {
                        Tone.OK -> c.ok
                        Tone.WARN -> c.warn
                        Tone.DANGER -> c.danger
                        Tone.INFO -> c.accentInk
                    }
                    Text(
                        text = statusNote,
                        style = Clear.type.caption,
                        fontWeight = FontWeight.Medium,
                        color = if (enabled) noteColor else c.textDisabled,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
        }
    }
}

/**
 * 点了进下一页的行：右边是当前值和箭头。[icon] 给“我的”这类入口页画左边的图标；[valueTone] 为 OK 时值用绿色（“已适配”“已连接”）。
 * v2.5.0 新增可选 [badge] / [badgeText] / [badgeTone]、[statusNote] 与 [onLongClick]。
 */
@Composable
fun NavRow(
    title: String,
    summary: String? = null,
    value: String? = null,
    divider: Boolean = true,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    valueTone: Tone? = null,
    changed: Boolean = false,
    badge: String? = null,
    badgeText: String? = null,
    badgeTone: Tone = Tone.WARN,
    statusNote: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = Clear.colors
    val valueColor = when (valueTone) { Tone.OK -> c.ok; Tone.WARN -> c.warn; Tone.DANGER -> c.danger; else -> c.textSecondary }
    ListRow(
        title = title,
        summary = summary,
        divider = divider,
        enabled = enabled,
        onClick = onClick,
        badge = badgeText ?: badge,
        leading = icon?.let { { IconTile(it) } },
        changed = changed,
        badgeTone = badgeTone,
        statusNote = statusNote,
        onLongClick = onLongClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (value != null) {
                Text(value, style = Clear.type.body, color = if (enabled) valueColor else c.textDisabled, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
            }
            Icon(ClearIcons.Chevron, contentDescription = null, tint = if (enabled) c.textTertiary else c.textDisabled, modifier = Modifier.size(16.dp))
        }
    }
}

/** 高密度的取值行：标题（加一行说明）在左，当前值和箭头在右，点开选。 */
@Composable
fun PickerRow(
    title: String,
    summary: String?,
    value: String,
    divider: Boolean = true,
    badge: String? = null,
    enabled: Boolean = true,
    changed: Boolean = false,
    icon: ImageVector? = null,
    valueTone: Tone? = null,
    onClick: () -> Unit,
) {
    val c = Clear.colors
    val valueColor = when (valueTone) { Tone.OK -> c.ok; Tone.WARN -> c.warn; Tone.DANGER -> c.danger; else -> c.textSecondary }
    ListRow(title, summary, divider, enabled, onClick = onClick, badge = badge, leading = icon?.let { { IconTile(it) } }, changed = changed) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, style = Clear.type.body, color = if (enabled) valueColor else c.textDisabled, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
            Icon(ClearIcons.Chevron, contentDescription = null, tint = if (enabled) c.textTertiary else c.textDisabled, modifier = Modifier.size(16.dp))
        }
    }
}

/** 计算字符串的加权视觉宽度（CJK/全角计 2，ASCII 计 1），用于判断 [ValueRow] 是否应自动折行避免挤压左标题。 */
internal fun visualValueWidth(value: String): Int = value.sumOf { ch -> if (ch.code > 0x7F) 2 else 1 }

/** 判断 [ValueRow] 的值是否过长或含换行，需要自动切为纵向排布。 */
internal fun shouldStackValue(value: String): Boolean = '\n' in value || visualValueWidth(value) > 20

/** 只显示值的行：短值左右对齐，长值或多行值自动切换纵向排布，绝不将左侧标题挤压成竖排单字。 */
@Composable
fun ValueRow(title: String, summary: String? = null, value: String, divider: Boolean = true, valueColor: Color? = null) {
    val c = Clear.colors
    val resolvedColor = valueColor ?: c.textSecondary
    if (!shouldStackValue(value)) {
        ListRow(title, summary, divider, onClick = null) {
            Text(value, style = Clear.type.body, color = resolvedColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
        }
    } else {
        val dense = Clear.compact
        CardRow(divider) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (dense) 52.dp else 60.dp)
                    .padding(horizontal = CardPadding, vertical = if (dense) 10.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, style = Clear.type.item, color = c.text)
                Text(value, style = Clear.type.body, color = resolvedColor)
                if (!summary.isNullOrEmpty()) {
                    Text(summary, style = Clear.type.caption, color = c.textSecondary)
                }
            }
        }
    }
}

/**
 * 开关行（规范 v2.5）：整行可点，自动暴露标准无障碍 `ToggleableState` 与分级触觉反馈。
 * 支持 [badge]/[badgeText]+[badgeTone]、[statusNote]、[forceVisualOffWhenDisabled]（不可用态视觉强制压关）、
 * [onLongClick] 长按查看说明/恢复默认，以及可选尾随一键恢复默认槽位 [onReset]（当 [changed] 为 true 时展示 44dp 复位键）。
 */
@Composable
fun SwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    divider: Boolean = true,
    enabled: Boolean = true,
    badge: String? = null,
    icon: ImageVector? = null,
    changed: Boolean = false,
    badgeText: String? = null,
    badgeTone: Tone = Tone.WARN,
    statusNote: String? = null,
    forceVisualOffWhenDisabled: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val visualChecked = if (!enabled && forceVisualOffWhenDisabled) false else checked
    ListRow(
        title = title,
        summary = summary,
        divider = divider,
        enabled = enabled,
        onClick = {
            val next = !checked
            haptics.perform(if (next) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
            onChange(next)
        },
        role = Role.Switch,
        badge = badgeText ?: badge,
        leading = icon?.let { { IconTile(it) } },
        changed = changed,
        badgeTone = badgeTone,
        statusNote = statusNote,
        onLongClick = onLongClick,
        toggleableState = ToggleableState(visualChecked),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (changed && onReset != null) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(enabled = enabled, role = Role.Button, onClickLabel = "恢复默认 $title") {
                            haptics.perform(ClearHaptic.TICK)
                            onReset()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = ClearIcons.Reset,
                        contentDescription = "恢复默认",
                        tint = if (enabled) c.textSecondary else c.textDisabled,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            ClearSwitch(visualChecked, enabled)
        }
    }
}

/**
 * 开关（规范 v1 / v2.5）：44 × 26 的胶囊轨道，开 = 强调色，关 = 浅灰；白色圆钮带一点阴影，用弹簧滑过去并带轻微形变。
 * 保留 `State<Float>` 仅在 `drawBehind` 与 `graphicsLayer` 阶段读取（拨动零重组），并完整支持 RTL 镜像方向。
 */
@Composable
fun ClearSwitch(checked: Boolean, enabled: Boolean = true) {
    val c = Clear.colors
    val reduce = Clear.reduceMotion
    val motion = if (reduce) snap<Float>() else spring(dampingRatio = 0.7f, stiffness = 700f)
    val pState = animateFloatAsState(if (checked) 1f else 0f, motion, label = "switch")
    val alpha = if (enabled) 1f else 0.38f
    val off = c.switchOff
    val on = c.accent
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier
            .size(44.dp, 26.dp)
            .clip(CircleShape)
            .drawBehind {
                drawRect(lerp(off, on, pState.value.coerceIn(0f, 1f)).copy(alpha = alpha))
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .graphicsLayer {
                    val p = pState.value
                    val rtlSign = if (isRtl) -1f else 1f
                    translationX = rtlSign * (3.dp + 18.dp * p).toPx()
                    if (!reduce) {
                        val stretch = sin(p.coerceIn(0f, 1f) * PI).toFloat()
                        scaleX = 1f + stretch * 0.14f
                        scaleY = 1f - stretch * 0.04f
                    }
                    shadowElevation = 2.dp.toPx()
                    shape = CircleShape
                    clip = true
                }
                .background(Color.White.copy(alpha = if (enabled) 1f else 0.8f)),
        )
    }
}

@Immutable
enum class Tone { INFO, OK, WARN, DANGER }

/** 小标签（“重开生效”“大会员”）。v2.2.0 起 `Tone.OK` 统一为语义绿 `okSoft` / `onOkSoft`；如需强调色底可传 `accent = true`。 */
@Composable
fun Badge(text: String, tone: Tone = Tone.WARN, accent: Boolean = false) {
    val c = Clear.colors
    val (bg, fg) = if (accent) {
        c.accentSoft to c.accentInk
    } else {
        when (tone) {
            Tone.WARN -> c.warnSoft to c.onWarnSoft
            Tone.OK -> c.okSoft to c.onOkSoft
            Tone.DANGER -> c.dangerSoft to c.onDangerSoft
            Tone.INFO -> c.muted to c.textSecondary
        }
    }
    Text(
        text, style = Clear.type.micro, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(Clear.shapes.rounded(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** 场景图标：场景色的连续曲率圆角方块里放线条图标。 */
@Composable
fun HueTile(icon: ImageVector, hue: ClearHue, size: Dp = 36.dp) {
    val dark = Clear.colors.isDark
    val shapes = Clear.shapes
    val shape = remember(shapes, size) { shapes.rounded(size * 0.31f) }
    Box(Modifier.size(size).clip(shape).background(hue.bg(dark)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = hue.fg(dark), modifier = Modifier.size(size * 0.53f))
    }
}

/** 入口行的图标：浅灰连续曲率圆角方块里放正文色的线条图标（“我的”、设置窗里的入口）。 */
@Composable
fun IconTile(icon: ImageVector, size: Dp = 32.dp) {
    val c = Clear.colors
    val shapes = Clear.shapes
    val shape = remember(shapes, size) { shapes.rounded(size * 0.31f) }
    Box(Modifier.size(size).clip(shape).background(c.muted), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = c.text, modifier = Modifier.size(size * 0.56f))
    }
}

/**
 * 分类行（功能页“想做什么”“在哪里”）：40 的场景色图标、粗标题、一行说明，右边“开了几项 / 共几项”的小块；
 * [changed] 时小块前一个强调色圆点（这一类里有改过默认值的设置）。[on] 为空时右边是箭头。
 */
@Composable
fun CategoryRow(
    icon: ImageVector, hue: ClearHue, title: String, subtitle: String, on: Int?, total: Int?, changed: Boolean = false, divider: Boolean = true, onClick: () -> Unit,
) {
    val c = Clear.colors
    CardRow(divider) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 62.dp).padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HueTile(icon, hue, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Clear.type.itemStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            if (on != null && total != null) {
                if (changed) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(c.accent))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    "$on / $total", style = Clear.type.caption, fontWeight = FontWeight.Bold, color = if (on > 0) c.accentInk else c.textSecondary, maxLines = 1,
                    modifier = Modifier.clip(Clear.shapes.rounded(9.dp)).background(if (on > 0) c.accentSoft else c.muted).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            } else {
                Icon(ClearIcons.Chevron, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 页脚的图例：一个强调色圆点 + 一句说明（“有改过默认值的设置 · 数字是开了几项 / 共几项”）。 */
@Composable
fun Legend(text: String) {
    CloseCard()
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    Row(Modifier.fillMaxWidth().padding(horizontal = if (gutter > 0.dp) gutter + 4.dp else 2.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(c.accent))
        Spacer(Modifier.width(6.dp))
        Text(text, style = Clear.type.caption, color = c.textTertiary)
    }
}
