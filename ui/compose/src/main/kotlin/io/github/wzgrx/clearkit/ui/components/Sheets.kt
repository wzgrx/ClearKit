package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter

/**
 * 底部弹层外壳（规范 v2.1.1）：
 * - 最高限高 86% 屏高，顶部永不顶撞状态栏，始终完整展示 28dp G² 连续曲率圆角与顶部暗色遮罩；
 * - 标题区、内容区与底部固定操作栏严格对齐同一条 16dp (`PageGutter`) 左右纵轴；
 * - 内置右上角 36dp 圆形关闭键（[showClose]）、滚动淡出顶部分割线、`imePadding()` 键盘避让及可选固定 [footer]；
 * - [cardWrap] 为 true 时用单层 G² 白卡包住列表并开启 [LocalInCard] 防止内部行二次套壳；为 false 时直接平铺用于表单/复合抽屉。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
fun ClearSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    showClose: Boolean = true,
    cardWrap: Boolean = true,
    headerExtra: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val c = Clear.colors
    val s = Clear.shapes
    val haptics = Clear.haptics
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.86f).coerceAtLeast(360f).dp
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 4 } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = s.sheet,
        containerColor = c.ground,
        contentColor = c.text,
        scrimColor = c.scrim,
        dragHandle = {
            Box(
                Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(c.switchOff))
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .imePadding()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PageGutter)
                    .padding(top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = Clear.type.section, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (headerExtra != null) {
                    headerExtra()
                }
                if (showClose) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(c.muted)
                            .clickable(role = Role.Button, onClickLabel = "关闭") {
                                haptics.perform(ClearHaptic.TICK)
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(ClearIcons.Close, contentDescription = "关闭", tint = c.textSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
            if (scrolled) {
                HorizontalDivider(thickness = 0.5.dp, color = c.line)
            }
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = PageGutter)
                    .padding(top = if (scrolled) 8.dp else 2.dp, bottom = if (footer != null) 14.dp else 18.dp),
            ) {
                if (cardWrap) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(s.small)
                            .background(c.surface)
                            .border(0.5.dp, c.line, s.small),
                    ) {
                        CompositionLocalProvider(LocalInCard provides true) {
                            content()
                        }
                    }
                } else {
                    content()
                }
            }
            if (footer != null) {
                HorizontalDivider(thickness = 0.5.dp, color = c.line)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(c.ground)
                        .padding(horizontal = PageGutter, vertical = 12.dp),
                ) {
                    footer()
                }
            }
        }
    }
}

/**
 * 表单/参数编辑弹层（规范 v2.1）：顶部标题 + 可选“恢复默认”胶囊 + 关闭键，中间表单自动避让键盘，
 * 底部固定“取消 / 保存”双胶囊按钮，退出与提交意图清晰。
 */
@Composable
fun ClearEditSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmText: String = "保存",
    cancelText: String = "取消",
    confirmEnabled: Boolean = true,
    resetText: String? = null,
    onReset: (() -> Unit)? = null,
    cardWrap: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    ClearSheet(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        showClose = true,
        cardWrap = cardWrap,
        headerExtra = if (resetText != null && onReset != null) {
            {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(c.accentSoft)
                        .clickable(role = Role.Button) {
                            haptics.perform(ClearHaptic.TICK)
                            onReset()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(resetText, style = Clear.type.caption, fontWeight = FontWeight.Bold, color = c.accentInk, maxLines = 1)
                }
            }
        } else null,
        footer = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillButton(
                    text = cancelText,
                    onClick = {
                        haptics.perform(ClearHaptic.TICK)
                        onDismiss()
                    },
                    modifier = Modifier.weight(0.42f),
                    style = PillStyle.Outline,
                    height = 44.dp,
                )
                PillButton(
                    text = confirmText,
                    onClick = {
                        haptics.perform(ClearHaptic.CONFIRM)
                        onConfirm()
                    },
                    modifier = Modifier.weight(0.58f),
                    style = PillStyle.Primary,
                    enabled = confirmEnabled,
                    height = 44.dp,
                )
            }
        },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/**
 * 底部确认弹层（规范 v2.1）：采用 G² 连续曲率 28dp 圆角与胶囊按钮，支持二选（取消 / 确认）或
 * 三选（主动作 / 次要危险动作 / 继续编辑）交互，适配单手拇指热区并自动触发对应线性马达触觉。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
fun ClearConfirmSheet(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    confirmStyle: PillStyle = PillStyle.Primary,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null,
    secondaryStyle: PillStyle = PillStyle.Danger,
    cancelText: String = "取消",
    icon: ImageVector? = null,
    iconTone: Tone = Tone.WARN,
) {
    val c = Clear.colors
    val s = Clear.shapes
    val haptics = Clear.haptics
    val (iconBg, iconFg) = when (iconTone) {
        Tone.OK -> c.okSoft to c.ok
        Tone.WARN -> c.warnSoft to c.onWarnSoft
        Tone.DANGER -> c.dangerSoft to c.onDangerSoft
        Tone.INFO -> c.accentSoft to c.accentInk
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = s.sheet,
        containerColor = c.surface,
        contentColor = c.text,
        scrimColor = c.scrim,
        dragHandle = {
            Box(
                Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(c.switchOff))
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = PageGutter)
                .padding(top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (icon != null) {
                    Box(
                        Modifier.size(40.dp).clip(s.icon).background(iconBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null, tint = iconFg, modifier = Modifier.size(20.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = Clear.type.section, color = c.text)
                    Text(message, style = Clear.type.body, color = c.textSecondary)
                }
            }
            Spacer(Modifier.height(2.dp))
            if (secondaryText != null && onSecondary != null) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        text = confirmText,
                        onClick = {
                            haptics.perform(if (confirmStyle == PillStyle.Danger) ClearHaptic.REJECT else ClearHaptic.CONFIRM)
                            onConfirm()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        style = confirmStyle,
                        height = 46.dp,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(
                            text = cancelText,
                            onClick = {
                                haptics.perform(ClearHaptic.TICK)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                            style = PillStyle.Outline,
                            height = 44.dp,
                        )
                        PillButton(
                            text = secondaryText,
                            onClick = {
                                haptics.perform(if (secondaryStyle == PillStyle.Danger) ClearHaptic.REJECT else ClearHaptic.TICK)
                                onSecondary()
                            },
                            modifier = Modifier.weight(1f),
                            style = secondaryStyle,
                            height = 44.dp,
                        )
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(
                        text = cancelText,
                        onClick = {
                            haptics.perform(ClearHaptic.TICK)
                            onDismiss()
                        },
                        modifier = Modifier.weight(0.42f),
                        style = PillStyle.Outline,
                        height = 46.dp,
                    )
                    PillButton(
                        text = confirmText,
                        onClick = {
                            haptics.perform(if (confirmStyle == PillStyle.Danger) ClearHaptic.REJECT else ClearHaptic.CONFIRM)
                            onConfirm()
                        },
                        modifier = Modifier.weight(0.58f),
                        style = confirmStyle,
                        height = 46.dp,
                    )
                }
            }
        }
    }
}

/** 弹层里的一行：单选是圆点，多选是方框；一行至少 52 点高，可选底部分割线（[divider]）。 */
@Composable
fun SheetOption(
    label: String,
    selected: Boolean,
    multi: Boolean,
    detail: String? = null,
    divider: Boolean = false,
    onClick: () -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = if (multi) Role.Checkbox else Role.RadioButton, onClick = {
                haptics.perform(if (multi) (if (!selected) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF) else ClearHaptic.TICK)
                onClick()
            })
                .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp)
                .semantics { stateDescription = if (selected) "已选" else "未选" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = Clear.type.body, color = c.text, fontWeight = if (selected) FontWeight.Medium else null)
                detail?.let { Text(it, style = Clear.type.caption, color = c.textSecondary) }
            }
            Spacer(Modifier.width(12.dp))
            val shape = if (multi) Clear.shapes.rounded(5.dp) else CircleShape
            Box(
                Modifier.size(20.dp).clip(shape).background(if (selected) c.accent else c.surface)
                    .border(2.dp, if (selected) c.accent else c.outline, shape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    if (multi) Icon(ClearIcons.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(14.dp))
                    else Box(Modifier.size(8.dp).clip(CircleShape).background(c.onAccent))
                }
            }
        }
        if (divider) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = c.line)
        }
    }
}

/** 正在加载：转圈 + 说明在做什么；不遮住已经显示的内容。 */
@Composable
fun LoadingState(text: String = "正在读取…") {
    Column(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(28.dp), color = Clear.colors.accent, strokeWidth = 3.dp)
        Text(text, style = Clear.type.body, color = Clear.colors.textSecondary)
    }
}

/** 没有结果：说明为什么空、下一步做什么；可带一个动作（如清除筛选）。 */
@Composable
fun EmptyState(title: String, detail: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = Clear.type.itemStrong, color = Clear.colors.text, textAlign = TextAlign.Center)
        detail?.let { Text(it, style = Clear.type.body, color = Clear.colors.textSecondary, textAlign = TextAlign.Center) }
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action, color = Clear.colors.accentInk) }
    }
}

/** 失败与重试：写清失败原因，重试只在点了才发生，不自动循环。 */
@Composable
fun ErrorState(reason: String, onRetry: (() -> Unit)? = null) {
    Notice("没成功：$reason", Tone.DANGER, action = if (onRetry != null) "重试" else null, onAction = onRetry)
}
