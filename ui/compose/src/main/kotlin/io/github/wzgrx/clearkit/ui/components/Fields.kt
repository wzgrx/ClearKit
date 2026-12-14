package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear

@Composable
internal fun clearOutlinedTextFieldColors(): TextFieldColors {
    val c = Clear.colors
    val nestedInSurface = LocalInCard.current
    val idleContainer = if (nestedInSurface) c.recessed else c.surface
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = c.surface,
        unfocusedContainerColor = idleContainer,
        disabledContainerColor = c.muted,
        errorContainerColor = idleContainer,
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.fieldBorder,
        disabledBorderColor = c.line,
        errorBorderColor = c.danger,
        cursorColor = c.accent,
        errorCursorColor = c.danger,
        focusedLabelColor = c.accentInk,
        unfocusedLabelColor = c.textSecondary,
        disabledLabelColor = c.textDisabled,
        errorLabelColor = c.danger,
        focusedTextColor = c.text,
        unfocusedTextColor = c.text,
        disabledTextColor = c.textDisabled,
        errorTextColor = c.text,
        focusedPlaceholderColor = c.textTertiary,
        unfocusedPlaceholderColor = c.textTertiary,
        disabledPlaceholderColor = c.textDisabled,
        focusedLeadingIconColor = c.textSecondary,
        unfocusedLeadingIconColor = c.textSecondary,
        disabledLeadingIconColor = c.textDisabled,
        focusedTrailingIconColor = c.textSecondary,
        unfocusedTrailingIconColor = c.textSecondary,
        disabledTrailingIconColor = c.textDisabled,
        errorTrailingIconColor = c.danger,
        errorSupportingTextColor = c.danger,
    )
}

@Composable
private fun WrapInCardFlowIfNeeded(content: @Composable () -> Unit) {
    if (LocalInCard.current) {
        content()
        return
    }
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val inCard = remember(flow, rev) { flow.open }
    if (inCard) {
        DisposableEffect(flow) {
            onDispose { flow.invalidateStructure() }
        }
        CardSegment(top = false, bottom = false) { content() }
    } else {
        content()
    }
}

/**
 * 输入框（规范 v1）：白底、14 圆角、浅描边，聚焦时强调色描边。参数和 Material 的 OutlinedTextField 一样（常用的那些）。
 */
@Suppress("DEPRECATION")
@Composable
fun ClearTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    textStyle: TextStyle? = null,
) {
    WrapInCardFlowIfNeeded {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle ?: Clear.type.body.copy(color = Color.Unspecified),
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            prefix = prefix,
            suffix = suffix,
            supportingText = supportingText,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            shape = Clear.shapes.field,
            colors = clearOutlinedTextFieldColors(),
        )
    }
}

/**
 * 保留光标/选区与 IME 组字区状态的 [TextFieldValue] 重载（v2.5.0）：
 * 配合 `rememberSaveable(stateSaver = TextFieldValue.Saver)` 彻底杜绝中文拼音组字被打断与光标跳尾。
 */
@Suppress("DEPRECATION")
@Composable
fun ClearTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    textStyle: TextStyle? = null,
) {
    WrapInCardFlowIfNeeded {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle ?: Clear.type.body.copy(color = Color.Unspecified),
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            prefix = prefix,
            suffix = suffix,
            supportingText = supportingText,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            shape = Clear.shapes.field,
            colors = clearOutlinedTextFieldColors(),
        )
    }
}

/**
 * 面向 Compose Foundation `TextFieldState` 的现代输入框（v2.5.0）：
 * 原生隔离 CJK 输入法组字状态，零额外重组，自动对齐 ClearKit G² `field` 圆角与浅/深色配色。
 */
@Composable
fun ClearTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    textStyle: TextStyle? = null,
) {
    WrapInCardFlowIfNeeded {
        OutlinedTextField(
            state = state,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle ?: Clear.type.body.copy(color = Color.Unspecified),
            label = label?.let { l -> { l() } },
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            prefix = prefix,
            suffix = suffix,
            supportingText = supportingText,
            isError = isError,
            inputTransformation = inputTransformation,
            outputTransformation = outputTransformation,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            lineLimits = lineLimits,
            shape = Clear.shapes.field,
            colors = clearOutlinedTextFieldColors(),
        )
    }
}

/**
 * 净界统一密文输入框（v2.5.0，基于 Foundation `TextFieldState` 与 M3 `OutlinedSecureTextField`）：
 * 内置 44dp 触控热区的明密文切换眼形按钮，彻底替代下游直接绕过 ClearKit 引入裸 `OutlinedSecureTextField`。
 */
@Composable
fun ClearSecureTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    showVisibilityToggle: Boolean = true,
    initialVisible: Boolean = false,
    inputTransformation: InputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    textStyle: TextStyle? = null,
) {
    var visible by remember(state, initialVisible) { mutableStateOf(initialVisible) }
    val c = Clear.colors
    val haptics = Clear.haptics
    WrapInCardFlowIfNeeded {
        OutlinedSecureTextField(
            state = state,
            modifier = modifier,
            enabled = enabled,
            textStyle = textStyle ?: Clear.type.body.copy(color = Color.Unspecified),
            label = label?.let { l -> { l() } },
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = if (showVisibilityToggle) {
                {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(
                                enabled = enabled,
                                role = Role.Button,
                                onClickLabel = if (visible) "隐藏密文" else "显示密文",
                            ) {
                                haptics.perform(ClearHaptic.TICK)
                                visible = !visible
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (visible) ClearIcons.EyeOff else ClearIcons.Eye,
                            contentDescription = if (visible) "隐藏密文" else "显示密文",
                            tint = if (enabled) c.textSecondary else c.textDisabled,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                null
            },
            supportingText = supportingText,
            isError = isError,
            inputTransformation = inputTransformation,
            textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            shape = Clear.shapes.field,
            colors = clearOutlinedTextFieldColors(),
        )
    }
}
