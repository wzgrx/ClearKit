package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear

/**
 * 净界统一对话框外壳（规范 v2.2）：
 * 采用 G² 连续曲率 24dp 圆角、卡片底色与胶囊动作按钮，内置 [LocalInCard] / [LocalHorizontalGutter] 零边距防套壳、
 * 82% 限高滚动与 `imePadding()` 键盘避让，消除裸 Material 3 `AlertDialog` 的视觉割裂。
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
        ),
    ) {
        Column(
            modifier = Modifier
                .imePadding()
                .padding(horizontal = 24.dp)
                .widthIn(max = 420.dp)
                .heightIn(max = maxDialogHeight)
                .fillMaxWidth()
                .clip(shape)
                .background(c.surface)
                .border(0.5.dp, c.line, shape)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Text(title, style = Clear.type.title, color = c.text)
            if (!subtitle.isNullOrEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(subtitle, style = Clear.type.body, color = c.textSecondary)
            }
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
                    content()
                }
            }
            Spacer(Modifier.height(16.dp))
            actions()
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
    ClearDialog(
        title = title,
        subtitle = message,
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
    )
}

/** 文本输入对话框：内置单行/多行 [ClearTextField] 与输入校验（首次打开不提前标红）。 */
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
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    var touched by remember(initialValue) { mutableStateOf(initialValue.isNotEmpty()) }
    val error = validate(text)
    val visibleError = if (touched) error else null
    val haptics = Clear.haptics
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
                    onClick = {
                        haptics.perform(ClearHaptic.CONFIRM)
                        onConfirm(text)
                    },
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
            value = text,
            onValueChange = {
                touched = true
                text = it
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = if (placeholder.isNotEmpty()) {
                { Text(placeholder, color = Clear.colors.textTertiary) }
            } else null,
            supportingText = visibleError?.let { msg -> { Text(msg, color = Clear.colors.danger) } },
            isError = visibleError != null,
            singleLine = singleLine,
        )
    }
}
