package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 校验数值字符串是否合法且落在 `[min, max]` 区间内（纯函数，可 JVM 单测）。 */
fun validateNumberInput(
    raw: String,
    min: Double? = null,
    max: Double? = null,
    integerOnly: Boolean = false,
    unit: String = "",
): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "请输入数值"
    val parsed: Double = if (integerOnly) {
        val iv = trimmed.toLongOrNull() ?: return "请输入整数"
        iv.toDouble()
    } else {
        val dv = trimmed.toDoubleOrNull() ?: return "请输入有效数字"
        if (!dv.isFinite()) return "请输入有效数字"
        dv
    }
    val suffix = if (unit.isNotEmpty()) " $unit" else ""
    if (min != null && parsed < min) {
        val bound = formatBound(min, integerOnly)
        return "不能小于 $bound$suffix"
    }
    if (max != null && parsed > max) {
        val bound = formatBound(max, integerOnly)
        return "不能大于 $bound$suffix"
    }
    return null
}

private fun formatBound(value: Double, integerOnly: Boolean): String =
    if (integerOnly || value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

/**
 * 通用文本值编辑对话框（v2.5.0）：
 * - 基于 `rememberSaveable(stateSaver = TextFieldValue.Saver)` 完整保护中文拼音 IME 组字与旋转恢复；
 * - 支持快捷预设芯片 [presets]、自定义校验 [validate]、自动聚焦与可选「恢复默认」第三按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearEditDialog(
    title: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    subtitle: String? = null,
    placeholder: String = "",
    singleLine: Boolean = true,
    presets: List<Pair<String, String>> = emptyList(),
    defaultValue: String? = null,
    resetText: String = "恢复默认",
    confirmText: String = "保存",
    dismissText: String = "取消",
    autoFocus: Boolean = true,
    validate: (String) -> String? = { null },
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
                // 测试或无焦点环境安全忽略
            }
        }
    }

    fun submit() {
        touched = true
        if (error == null) {
            haptics.perform(ClearHaptic.CONFIRM)
            onConfirm(tfv.text)
        } else {
            haptics.perform(ClearHaptic.REJECT)
        }
    }

    ClearDialog(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        actions = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                if (defaultValue != null && tfv.text != defaultValue) {
                    PillButton(
                        text = resetText,
                        onClick = {
                            touched = true
                            tfv = TextFieldValue(defaultValue, TextRange(defaultValue.length))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        style = PillStyle.Tonal,
                        height = 40.dp,
                    )
                }
            }
        },
    ) {
        Spacer(Modifier.height(12.dp))
        if (presets.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                presets.forEach { (presetVal, label) ->
                    ClearChip(
                        label = label,
                        selected = tfv.text == presetVal,
                        onClick = {
                            touched = true
                            tfv = TextFieldValue(presetVal, TextRange(presetVal.length))
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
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
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
    }
}

/**
 * 通用单选 / 多选选项对话框（v2.5.0）：
 * - 单选模式点选即回调确认并关闭；
 * - 多选模式内置全选 / 反选快捷胶囊与底部确认栏；可选搜索框（接入拼音匹配）与「恢复默认」按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ClearOptionDialog(
    title: String,
    options: List<PickerOption<T>>,
    selectedValues: Set<T>,
    onDismiss: () -> Unit,
    onConfirm: (Set<T>) -> Unit,
    multiSelect: Boolean = false,
    subtitle: String? = null,
    searchable: Boolean = options.size >= 8,
    searchPlaceholder: String = "搜索选项…",
    defaultValues: Set<T>? = null,
    resetText: String = "恢复默认",
    confirmText: String = "确定",
    dismissText: String = "取消",
) {
    var query by remember { mutableStateOf("") }
    var draft by remember(selectedValues) { mutableStateOf(selectedValues) }
    val filtered = remember(options, query) { filterPickerOptions(options, query) }
    val haptics = Clear.haptics

    ClearDialog(
        title = title,
        subtitle = subtitle ?: if (multiSelect) "已选 ${draft.size} / ${options.size} 项" else null,
        onDismiss = onDismiss,
        actions = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (multiSelect) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(
                            text = dismissText,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                            style = PillStyle.Outline,
                            height = 44.dp,
                        )
                        PillButton(
                            text = "$confirmText (${draft.size})",
                            onClick = {
                                haptics.perform(ClearHaptic.CONFIRM)
                                onConfirm(draft)
                            },
                            modifier = Modifier.weight(1f),
                            style = PillStyle.Primary,
                            height = 44.dp,
                        )
                    }
                } else {
                    PillButton(
                        text = dismissText,
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                        style = PillStyle.Outline,
                        height = 44.dp,
                    )
                }
                if (defaultValues != null && draft != defaultValues) {
                    PillButton(
                        text = resetText,
                        onClick = {
                            if (multiSelect) {
                                draft = defaultValues
                            } else {
                                haptics.perform(ClearHaptic.CONFIRM)
                                onConfirm(defaultValues)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        style = PillStyle.Tonal,
                        height = 40.dp,
                    )
                }
            }
        },
    ) {
        Spacer(Modifier.height(10.dp))
        if (searchable) {
            ClearSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = searchPlaceholder,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (multiSelect && filtered.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val allSelected = filtered.all { it.value in draft }
                FilterPill(
                    label = if (allSelected) "取消全选" else "全选当前",
                    selected = allSelected,
                    onClick = {
                        val keys = filtered.map { it.value }.toSet()
                        draft = if (allSelected) draft - keys else draft + keys
                    },
                )
                FilterPill(
                    label = "反选",
                    selected = false,
                    onClick = {
                        val next = draft.toMutableSet()
                        filtered.forEach { opt ->
                            if (opt.value in next) next.remove(opt.value) else next.add(opt.value)
                        }
                        draft = next
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        if (filtered.isEmpty()) {
            EmptyState(title = "没有匹配项", detail = "换个关键词试试")
        } else {
            filtered.forEachIndexed { idx, opt ->
                val isSelected = opt.value in draft
                SheetOption(
                    label = if (opt.badge != null) "${opt.label} · ${opt.badge}" else opt.label,
                    selected = isSelected,
                    multi = multiSelect,
                    detail = opt.detail,
                    divider = idx < filtered.lastIndex,
                    onClick = {
                        if (multiSelect) {
                            draft = if (isSelected) draft - opt.value else draft + opt.value
                        } else {
                            onConfirm(setOf(opt.value))
                        }
                    },
                )
            }
        }
    }
}

/**
 * 通用数值编辑对话框（v2.5.0，支持整数与小数）：
 * 内置快捷预设芯片、实时 `[min, max]` 区间校验、单位后缀 [unit] 与可选「恢复默认」第三按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearNumberDialog(
    title: String,
    initialValue: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
    subtitle: String? = null,
    min: Double? = null,
    max: Double? = null,
    integerOnly: Boolean = false,
    unit: String = "",
    presets: List<Pair<Double, String>> = emptyList(),
    defaultValue: Double? = null,
    resetText: String = "恢复默认",
    confirmText: String = "保存",
    dismissText: String = "取消",
    autoFocus: Boolean = true,
) {
    val initialText = remember(initialValue, integerOnly) { formatBound(initialValue, integerOnly) }
    var tfv by rememberSaveable(initialText, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialText, TextRange(initialText.length)))
    }
    var touched by rememberSaveable(initialText) { mutableStateOf(false) }
    val error = validateNumberInput(tfv.text, min = min, max = max, integerOnly = integerOnly, unit = unit)
    val visibleError = if (touched) error else null
    val haptics = Clear.haptics
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
                // 忽略测试环境无焦点
            }
        }
    }

    fun submit() {
        touched = true
        if (error == null) {
            val parsed = tfv.text.trim().toDoubleOrNull() ?: return
            haptics.perform(ClearHaptic.CONFIRM)
            onConfirm(if (integerOnly) parsed.toLong().toDouble() else parsed)
        } else {
            haptics.perform(ClearHaptic.REJECT)
        }
    }

    val rangeHint = remember(min, max, unit, integerOnly) {
        val suffix = if (unit.isNotEmpty()) " $unit" else ""
        when {
            min != null && max != null -> "范围：${formatBound(min, integerOnly)} ~ ${formatBound(max, integerOnly)}$suffix"
            min != null -> "最小：${formatBound(min, integerOnly)}$suffix"
            max != null -> "最大：${formatBound(max, integerOnly)}$suffix"
            else -> null
        }
    }

    ClearDialog(
        title = title,
        subtitle = subtitle ?: rangeHint,
        onDismiss = onDismiss,
        actions = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                if (defaultValue != null) {
                    val defaultText = formatBound(defaultValue, integerOnly)
                    if (tfv.text.trim() != defaultText) {
                        PillButton(
                            text = "$resetText ($defaultText${if (unit.isNotEmpty()) " $unit" else ""})",
                            onClick = {
                                touched = true
                                tfv = TextFieldValue(defaultText, TextRange(defaultText.length))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            style = PillStyle.Tonal,
                            height = 40.dp,
                        )
                    }
                }
            }
        },
    ) {
        Spacer(Modifier.height(12.dp))
        if (presets.isNotEmpty()) {
            val currentParsed = tfv.text.trim().toDoubleOrNull()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                presets.forEach { (presetVal, label) ->
                    val presetStr = formatBound(presetVal, integerOnly)
                    ClearChip(
                        label = label,
                        selected = currentParsed != null && kotlin.math.abs(currentParsed - presetVal) < 1e-6,
                        onClick = {
                            touched = true
                            tfv = TextFieldValue(presetStr, TextRange(presetStr.length))
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        ClearTextField(
            value = tfv,
            onValueChange = {
                touched = true
                tfv = it
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            suffix = if (unit.isNotEmpty()) {
                { Text(unit, style = Clear.type.body, color = Clear.colors.textSecondary) }
            } else null,
            supportingText = (visibleError ?: if (subtitle != null) rangeHint else null)?.let { msg ->
                { Text(msg, color = if (visibleError != null) Clear.colors.danger else Clear.colors.textSecondary) }
            },
            isError = visibleError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (integerOnly) KeyboardType.Number else KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
    }
}
