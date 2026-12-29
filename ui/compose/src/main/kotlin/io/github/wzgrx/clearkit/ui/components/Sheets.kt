package io.github.wzgrx.clearkit.ui.components

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter

@OptIn(ExperimentalMaterial3Api::class)
private val ModalSheetEnabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)

/**
 * 底部弹层外壳（规范 v2.2 / v2.5）：
 * - 最高限高 86% 屏高，显式声明 `contentWindowInsets = { WindowInsets(0, 0, 0, 0) }` 杜绝 Android 15/16 双倍底距；
 * - 新增 [confirmDismiss] 透传至 `ModalBottomSheetState.confirmValueChange`，修复下滑手势绕过未保存拦截；
 * - 新增 [scrollable] 控制外层是否加 `verticalScroll`（为 false 时允许调用方自行承载滚动容器；长列表推荐使用 [ClearLazySheet]）；
 * - 注入无障碍 `paneTitle = title`，TalkBack 弹出时自动播报弹层标题。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClearSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    showClose: Boolean = true,
    cardWrap: Boolean = true,
    headerExtra: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    confirmDismiss: (() -> Boolean)? = null,
    scrollable: Boolean = true,
    content: @Composable () -> Unit,
) {
    val c = Clear.colors
    val s = Clear.shapes
    val haptics = Clear.haptics
    val latestConfirmDismiss by rememberUpdatedState(confirmDismiss)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = ModalSheetEnabledValues,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden) {
                latestConfirmDismiss?.invoke() ?: true
            } else {
                true
            }
        },
    )
    val containerHeightDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp().value
    }.let { if (it > 0f) it else 800f }
    val maxSheetHeight = (containerHeightDp * 0.86f).coerceAtLeast(360f).dp
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState, scrollable) { derivedStateOf { scrollable && scrollState.value > 4 } }
    ModalBottomSheet(
        onDismissRequest = {
            if (!sheetState.isVisible || latestConfirmDismiss?.invoke() != false) {
                latestOnDismiss()
            }
        },
        sheetState = sheetState,
        shape = s.sheet,
        containerColor = c.ground,
        contentColor = c.text,
        scrimColor = c.scrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(c.switchOff))
            }
        },
    ) {
        val sheetFocusRequester = remember { FocusRequester() }
        var sheetHasFocus by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (!sheetHasFocus) {
                try {
                    sheetFocusRequester.requestFocus()
                } catch (_: Exception) {
                    // 单元测试或无焦点宿主环境下安全忽略
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.ime)
                        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                )
                .onFocusChanged { sheetHasFocus = it.hasFocus }
                .focusRequester(sheetFocusRequester)
                .focusable()
                .semantics { paneTitle = title },
        ) {
            SheetHeaderRow(
                title = title,
                subtitle = subtitle,
                showClose = showClose,
                headerExtra = headerExtra,
                onClose = {
                    haptics.perform(ClearHaptic.TICK)
                    if (latestConfirmDismiss?.invoke() != false) {
                        latestOnDismiss()
                    }
                },
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .graphicsLayer { alpha = if (scrolled) 1f else 0f }
                    .background(c.line),
            )
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier)
                    .padding(horizontal = PageGutter)
                    .padding(top = 6.dp, bottom = if (footer != null) 14.dp else 18.dp),
            ) {
                CompositionLocalProvider(LocalHorizontalGutter provides 0.dp) {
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
            }
            if (footer != null) {
                ClearDivider(startIndent = 0.dp, endIndent = 0.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(c.ground)
                        .padding(horizontal = PageGutter, vertical = 12.dp),
                ) {
                    CompositionLocalProvider(LocalHorizontalGutter provides 0.dp) {
                        footer()
                    }
                }
            }
        }
    }
}

/**
 * 120Hz 虚拟化长列表底部抽屉（v2.5.0）：
 * 固定标题区 + 可选吸顶槽位 [topSticky]（如搜索栏，列表滚动时不滚走）+ 中间 `LazyColumn` 虚拟化列表 + 可选固定底部栏 [footer]。
 * 完美承载百条/千条候选项、应用列表、规则集与日志详情，直接支持 `LazyListScope.clearCardItems`。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClearLazySheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showClose: Boolean = true,
    headerExtra: (@Composable () -> Unit)? = null,
    topSticky: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    confirmDismiss: (() -> Boolean)? = null,
    listState: LazyListState = rememberLazyListState(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyListScope.() -> Unit,
) {
    val c = Clear.colors
    val s = Clear.shapes
    val haptics = Clear.haptics
    val latestConfirmDismiss by rememberUpdatedState(confirmDismiss)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = ModalSheetEnabledValues,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden) {
                latestConfirmDismiss?.invoke() ?: true
            } else {
                true
            }
        },
    )
    val containerHeightDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp().value
    }.let { if (it > 0f) it else 800f }
    val maxSheetHeight = (containerHeightDp * 0.86f).coerceAtLeast(360f).dp
    val scrolled by remember(listState) { derivedStateOf { listState.canScrollBackward } }

    ModalBottomSheet(
        onDismissRequest = {
            if (!sheetState.isVisible || latestConfirmDismiss?.invoke() != false) {
                latestOnDismiss()
            }
        },
        sheetState = sheetState,
        shape = s.sheet,
        containerColor = c.ground,
        contentColor = c.text,
        scrimColor = c.scrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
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
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.ime)
                        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                )
                .semantics { paneTitle = title },
        ) {
            SheetHeaderRow(
                title = title,
                subtitle = subtitle,
                showClose = showClose,
                headerExtra = headerExtra,
                onClose = {
                    haptics.perform(ClearHaptic.TICK)
                    if (latestConfirmDismiss?.invoke() != false) {
                        latestOnDismiss()
                    }
                },
            )
            if (topSticky != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PageGutter)
                        .padding(bottom = 10.dp),
                ) {
                    CompositionLocalProvider(LocalHorizontalGutter provides 0.dp) {
                        topSticky()
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .graphicsLayer { alpha = if (scrolled) 1f else 0f }
                    .background(c.line),
            )
            CompositionLocalProvider(LocalHorizontalGutter provides 0.dp) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = PageGutter,
                        end = PageGutter,
                        top = 6.dp,
                        bottom = if (footer != null) 14.dp else 18.dp,
                    ),
                    verticalArrangement = verticalArrangement,
                    content = content,
                )
            }
            if (footer != null) {
                ClearDivider(startIndent = 0.dp, endIndent = 0.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(c.ground)
                        .padding(horizontal = PageGutter, vertical = 12.dp),
                ) {
                    CompositionLocalProvider(LocalHorizontalGutter provides 0.dp) {
                        footer()
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeaderRow(
    title: String,
    subtitle: String?,
    showClose: Boolean,
    headerExtra: (@Composable () -> Unit)?,
    onClose: () -> Unit,
) {
    val c = Clear.colors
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
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "关闭", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(c.muted),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(ClearIcons.Close, contentDescription = "关闭", tint = c.textSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** 编辑抽屉脏态关闭决策结果（纯逻辑，供 Compose / View 同源单测验证）。 */
internal data class EditDismissDecision(
    val allowDismiss: Boolean,
    val showDiscardConfirm: Boolean,
    val shouldPulseRejectHaptic: Boolean,
)

/**
 * 编辑抽屉脏态关闭规则：只要处于脏态（[dirty] == true），所有普通关闭入口（关闭键/下滑/遮罩/取消/返回）
 * 均持续拒绝并维持内联放弃确认栏，绝不把第二次关闭当作已同意放弃；仅首次拦截触发警示触觉。
 */
internal fun evaluateEditDismiss(dirty: Boolean, alreadyConfirming: Boolean): EditDismissDecision =
    if (dirty) {
        EditDismissDecision(
            allowDismiss = false,
            showDiscardConfirm = true,
            shouldPulseRejectHaptic = !alreadyConfirming,
        )
    } else {
        EditDismissDecision(
            allowDismiss = true,
            showDiscardConfirm = false,
            shouldPulseRejectHaptic = false,
        )
    }

/**
 * 表单/参数编辑弹层（规范 v2.2 / v2.5）：顶部标题 + 可选“恢复默认”胶囊 + 关闭键，中间表单自动避让键盘，
 * 底部固定“取消 / 保存”双胶囊按钮；开启 [dirty] 时，无论下拉手势、返回键、遮罩点击还是点取消/关闭均统一拦截并原地弹出内联未保存确认，
 * 只有明确点击“放弃修改”才执行 [onDiscard] 并关闭。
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
    dirty: Boolean = false,
    onDiscard: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    var confirmingDiscard by remember { mutableStateOf(false) }
    LaunchedEffect(dirty) {
        if (!dirty) confirmingDiscard = false
    }
    val tryAllowDismiss: () -> Boolean = {
        val decision = evaluateEditDismiss(dirty = dirty, alreadyConfirming = confirmingDiscard)
        if (decision.shouldPulseRejectHaptic) {
            haptics.perform(ClearHaptic.REJECT)
        }
        confirmingDiscard = decision.showDiscardConfirm
        decision.allowDismiss
    }
    val finishNormalDismiss: () -> Unit = {
        confirmingDiscard = false
        onDismiss()
    }
    val requestDismiss = {
        if (tryAllowDismiss()) {
            finishNormalDismiss()
        }
    }
    ClearSheet(
        title = title,
        subtitle = subtitle,
        onDismiss = finishNormalDismiss,
        showClose = true,
        cardWrap = cardWrap,
        confirmDismiss = tryAllowDismiss,
        headerExtra = if (resetText != null && onReset != null) {
            {
                Box(
                    Modifier
                        .heightIn(min = 36.dp)
                        .clip(CircleShape)
                        .background(c.accentSoft)
                        .clickable(role = Role.Button) {
                            haptics.perform(ClearHaptic.TICK)
                            confirmingDiscard = false
                            onReset()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(resetText, style = Clear.type.caption, fontWeight = FontWeight.Bold, color = c.accentInk, maxLines = 1)
                }
            }
        } else null,
        footer = {
            if (dirty && confirmingDiscard) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "有未保存的修改，确定放弃并关闭吗？",
                        style = Clear.type.label,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onWarnSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(Clear.shapes.field)
                            .background(c.warnSoft)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillButton(
                            text = "继续编辑",
                            onClick = { confirmingDiscard = false },
                            modifier = Modifier.weight(0.5f),
                            style = PillStyle.Outline,
                            height = 44.dp,
                        )
                        PillButton(
                            text = "放弃修改",
                            onClick = {
                                confirmingDiscard = false
                                onDiscard?.invoke()
                                onDismiss()
                            },
                            modifier = Modifier.weight(0.5f),
                            style = PillStyle.Danger,
                            height = 44.dp,
                        )
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillButton(
                        text = cancelText,
                        onClick = requestDismiss,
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
 * 底部确认弹层（规范 v2.2 / v2.5）：采用 G² 连续曲率 28dp 圆角与胶囊按钮，显式声明零 `contentWindowInsets`
 * 防 Android 15/16 双倍底距，并补齐无障碍 `paneTitle`。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val containerHeightDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp().value
    }.let { if (it > 0f) it else 800f }
    val maxSheetHeight = (containerHeightDp * 0.86f).coerceAtLeast(320f).dp
    val (iconBg, iconFg) = when (iconTone) {
        Tone.OK -> c.okSoft to c.onOkSoft
        Tone.WARN -> c.warnSoft to c.onWarnSoft
        Tone.DANGER -> c.dangerSoft to c.onDangerSoft
        Tone.INFO -> c.accentSoft to c.accentInk
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = ModalSheetEnabledValues,
        ),
        shape = s.sheet,
        containerColor = c.surface,
        contentColor = c.text,
        scrimColor = c.scrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .semantics { paneTitle = title }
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

/** 弹层里的一行：单选是圆点（标准 `selectable`），多选是方框（标准 `toggleable` `ToggleableState`）；至少 52dp 高。 */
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
    val interactionModifier = if (multi) {
        Modifier.toggleable(
            value = selected,
            role = Role.Checkbox,
            onValueChange = {
                haptics.perform(if (!selected) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                onClick()
            },
        )
    } else {
        Modifier.selectable(
            selected = selected,
            role = Role.RadioButton,
            onClick = {
                haptics.perform(ClearHaptic.TICK)
                onClick()
            },
        )
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(interactionModifier)
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = Clear.type.body, color = c.text, fontWeight = if (selected) FontWeight.Medium else null)
                detail?.let { Text(it, style = Clear.type.caption, color = c.textSecondary) }
            }
            Spacer(Modifier.width(12.dp))
            val shape = if (multi) Clear.shapes.rounded(6.dp) else CircleShape
            Box(
                Modifier.size(22.dp).clip(shape).background(if (selected) c.accent else c.surface)
                    .border(2.dp, if (selected) c.accent else c.outline, shape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    if (multi) Icon(ClearIcons.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(14.dp))
                    else Box(Modifier.size(8.dp).clip(CircleShape).background(c.onAccent))
                }
            }
        }
        if (divider && !LocalSuppressRowDivider.current) {
            ClearDivider()
        }
    }
}

/** 正在加载：转圈 + 说明在做什么；不遮住已经显示的内容。 */
@SuppressLint("ModifierParameter")
@Composable
fun LoadingState(text: String = "正在读取…", modifier: Modifier = Modifier) {
    val gutter = LocalHorizontalGutter.current
    Column(
        modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(Modifier.size(28.dp), color = Clear.colors.accent, strokeWidth = 3.dp)
        Text(text, style = Clear.type.body, color = Clear.colors.textSecondary)
    }
}

/** 没有结果：可选图标 + 说明为什么空、下一步做什么；操作使用规范胶囊按钮 [PillButton] 替代裸 M3 `TextButton`。 */
@SuppressLint("ModifierParameter")
@Composable
fun EmptyState(
    title: String,
    detail: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    val c = Clear.colors
    val gutter = LocalHorizontalGutter.current
    Column(
        modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(Clear.shapes.icon)
                    .background(c.muted),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(24.dp))
            }
        }
        Text(title, style = Clear.type.itemStrong, color = c.text, textAlign = TextAlign.Center)
        detail?.let { Text(it, style = Clear.type.body, color = c.textSecondary, textAlign = TextAlign.Center) }
        if (action != null && onAction != null) {
            Spacer(Modifier.height(2.dp))
            PillButton(text = action, onClick = onAction, style = PillStyle.Tonal, height = 40.dp)
        }
    }
}

/** 失败与重试：写清失败原因，重试只在点了才发生，不自动循环；自动尊重 [LocalHorizontalGutter]。 */
@Composable
fun ErrorState(
    reason: String,
    onRetry: (() -> Unit)? = null,
    title: String? = null,
    retryText: String = "重试",
) {
    Notice(
        text = reason,
        tone = Tone.DANGER,
        title = title ?: "未能完成操作",
        action = if (onRetry != null) retryText else null,
        onAction = onRetry,
    )
}
