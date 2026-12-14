package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear

/**
 * 净界统一对话框外壳（规范 v2.2 / v2.5）：
 * - 开启 `decorFitsSystemWindows = false` + `safeDrawingPadding()` + `imePadding()` 彻底适配 Android 15/16 Edge-to-Edge 与软键盘避让；
 * - 采用 G² 连续曲率 24dp 圆角、卡片底色与胶囊动作按钮，内置 `LocalInCard` / `LocalHorizontalGutter` 零边距防套壳；
 * - 补齐无障碍 `paneTitle = title`，TalkBack 弹出时自动播报弹窗标题。
 */
@Composable
fun ClearDialog(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val c = Clear.colors
    val shape = Clear.shapes.dialog
    val containerHeightDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp().value
    }.let { if (it > 0f) it else 800f }
    val maxDialogHeight = (containerHeightDp * 0.82f).coerceAtLeast(320f).dp
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val backdropInteraction = remember { MutableInteractionSource() }
        val dialogFocusRequester = remember { FocusRequester() }
        var dialogHasFocus by remember { mutableStateOf(false) }
        var escapePressed by remember { mutableStateOf(false) }
        val latestOnDismiss by rememberUpdatedState(onDismiss)
        LaunchedEffect(Unit) {
            if (!dialogHasFocus) {
                try {
                    dialogFocusRequester.requestFocus()
                } catch (_: Exception) {
                    // 单元测试或无焦点宿主环境下安全忽略
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onKeyEvent { event ->
                    // 采用冒泡期 onKeyEvent，确保内部编辑器或子组件优先消费 Escape；单次按键序列防重并在 KeyUp 复位，
                    // 宿主拒绝首次关闭后后续 Escape 仍可正常触发 onDismiss
                    if (dismissOnBackPress && event.key == Key.Escape) {
                        when (event.type) {
                            KeyEventType.KeyDown -> {
                                if (event.nativeKeyEvent.repeatCount == 0) {
                                    escapePressed = true
                                }
                                true
                            }
                            KeyEventType.KeyUp -> {
                                val shouldDismiss = escapePressed && !event.nativeKeyEvent.isCanceled
                                escapePressed = false
                                if (shouldDismiss) {
                                    latestOnDismiss()
                                }
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (dismissOnClickOutside) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable(
                            interactionSource = backdropInteraction,
                            indication = null,
                            onClickLabel = "关闭弹窗",
                            onClick = onDismiss,
                        ),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .heightIn(max = maxDialogHeight)
                        .fillMaxWidth()
                        .clip(shape)
                        .background(c.surface)
                        .border(0.5.dp, c.line, shape)
                        .pointerInput(Unit) { }
                        .onFocusChanged { dialogHasFocus = it.hasFocus }
                        .focusRequester(dialogFocusRequester)
                        .focusable()
                        .semantics { paneTitle = title }
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    Text(title, style = Clear.type.title, color = c.text)
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (!subtitle.isNullOrEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(subtitle, style = Clear.type.body, color = c.textSecondary)
                        }
                        CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
                            content()
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    actions()
                }
            }
        }
    }
}

/** 确认对话框：[danger] 为 true 时主动作切换危险样式并触发 `REJECT` 警示触觉。 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    dismissText: String = "取消",
    danger: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val haptics = Clear.haptics
    val c = Clear.colors
    ClearDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton(
                    text = dismissText,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    style = PillStyle.Outline,
                    height = 44.dp,
                )
                PillButton(
                    text = confirmText,
                    onClick = {
                        haptics.perform(if (danger) ClearHaptic.REJECT else ClearHaptic.CONFIRM)
                        onConfirm()
                    },
                    modifier = Modifier.weight(1f),
                    style = if (danger) PillStyle.Danger else PillStyle.Primary,
                    height = 44.dp,
                )
            }
        },
    ) {
        Spacer(Modifier.height(6.dp))
        Text(message, style = Clear.type.body, color = c.textSecondary)
    }
}

/**
 * 文本输入对话框（规范 v2.5）：
 * - 使用 `rememberSaveable(stateSaver = TextFieldValue.Saver)` 完整保留光标、选区与中文拼音 IME 组字区；
 * - 默认 [autoFocus] 自动聚焦并支持单行 `ImeAction.Done` 回车直接提交；首次打开不提前标红。
 */
@Composable
fun InputDialog(
    title: String,
    initialValue: String = "",
    placeholder: String = "",
    subtitle: String? = null,
    confirmText: String = "保存",
    dismissText: String = "取消",
    singleLine: Boolean = true,
    validate: (String) -> String? = { null },
    autoFocus: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var tfv by rememberSaveable(initialValue, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialValue, TextRange(initialValue.length)))
    }
    var touched by rememberSaveable(initialValue) { mutableStateOf(initialValue.isNotEmpty()) }
    val error = validate(tfv.text)
    val visibleError = if (touched) error else null
    val haptics = Clear.haptics
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
                // 单元测试或无焦点宿主环境下安全忽略
            }
        }
    }

    val latestValidate by rememberUpdatedState(validate)
    val latestOnConfirm by rememberUpdatedState(onConfirm)

    fun submit() {
        touched = true
        val currentText = tfv.text
        val currentError = latestValidate(currentText)
        if (currentError == null) {
            haptics.perform(ClearHaptic.CONFIRM)
            latestOnConfirm(currentText)
        } else {
            haptics.perform(ClearHaptic.REJECT)
        }
    }

    ClearDialog(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        actions = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton(
                    text = dismissText,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    style = PillStyle.Outline,
                    height = 44.dp,
                )
                PillButton(
                    text = confirmText,
                    onClick = ::submit,
                    modifier = Modifier.weight(1f),
                    style = PillStyle.Primary,
                    enabled = error == null,
                    height = 44.dp,
                )
            }
        },
    ) {
        Spacer(Modifier.height(12.dp))
        ClearTextField(
            value = tfv,
            onValueChange = {
                touched = true
                tfv = it
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            placeholder = if (placeholder.isNotEmpty()) {
                { Text(placeholder, color = Clear.colors.textTertiary) }
            } else null,
            supportingText = visibleError?.let { msg -> { Text(msg, color = Clear.colors.danger) } },
            isError = visibleError != null,
            singleLine = singleLine,
            keyboardOptions = KeyboardOptions(
                imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
            ),
            keyboardActions = KeyboardActions(
                onDone = { submit() },
            ),
        )
    }
}
