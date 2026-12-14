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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private const val MAX_EXACT_DOUBLE_INT = 9_007_199_254_740_992L // 2^53

/** 校验数值字符串是否合法且落在 `[min, max]` 区间内（纯函数，可 JVM 单测；v2.6.0 补齐精确整数比较与非有限边界守卫）。 */
fun validateNumberInput(
    raw: String,
    min: Double? = null,
    max: Double? = null,
    integerOnly: Boolean = false,
    unit: String = "",
): String? {
    if ((min != null && !min.isFinite()) || (max != null && !max.isFinite())) {
        return "范围配置无效"
    }
    if (min != null && max != null && min > max) {
        return "范围配置无效"
    }
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "请输入数值"
    val suffix = if (unit.isNotEmpty()) " $unit" else ""
    if (integerOnly) {
        val iv = trimmed.toLongOrNull() ?: return "请输入整数"
        if (iv !in -MAX_EXACT_DOUBLE_INT..MAX_EXACT_DOUBLE_INT) {
            return "整数超出可精确表示范围"
        }
        val minCeil = min?.let { ceil(it) }
        val maxFloor = max?.let { floor(it) }
        if (minCeil != null && maxFloor != null && minCeil > maxFloor) {
            return "范围内无可用整数"
        }
        if (minCeil != null) {
            if (minCeil > MAX_EXACT_DOUBLE_INT.toDouble() || (minCeil >= -MAX_EXACT_DOUBLE_INT.toDouble() && iv < minCeil.toLong())) {
                return "不能小于 ${formatBound(minCeil, true)}$suffix"
            }
        }
        if (maxFloor != null) {
            if (maxFloor < -MAX_EXACT_DOUBLE_INT.toDouble() || (maxFloor <= MAX_EXACT_DOUBLE_INT.toDouble() && iv > maxFloor.toLong())) {
                return "不能大于 ${formatBound(maxFloor, true)}$suffix"
            }
        }
        return null
    }
    val parsed = trimmed.toDoubleOrNull() ?: return "请输入有效数字"
    if (!parsed.isFinite()) return "请输入有效数字"
    if (min != null && parsed < min) {
        val bound = formatBound(min, false)
        return "不能小于 $bound$suffix"
    }
    if (max != null && parsed > max) {
        val bound = formatBound(max, false)
        return "不能大于 $bound$suffix"
    }
    return null
}

private fun formatBound(value: Double, integerOnly: Boolean): String {
    if (!value.isFinite()) return "—"
    return if (integerOnly) {
        value.toLong().toString()
    } else if (abs(value) <= MAX_EXACT_DOUBLE_INT.toDouble() && value == value.toLong().toDouble()) {
        value.toLong().toString()
    } else {
        value.toString()
    }
}

/**
 * 通用文本值编辑对话框（v2.5.0 / v2.6.0）：
 * - 基于 `rememberSaveable(stateSaver = TextFieldValue.Saver)` 完整保护中文拼音 IME 组字与旋转恢复；
 * - 支持快捷预设芯片 [presets]、自定义校验 [validate]、自动聚焦与可选「恢复默认」第三按钮；
 * - 提交时对当前最新文本快照重新校验，杜绝使用过期错误状态。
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
        val snapshot = tfv.text
        if (validate(snapshot) == null) {
            haptics.perform(ClearHaptic.CONFIRM)
            onConfirm(snapshot)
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
 * 通用单选 / 多选选项对话框（v2.5.0 / v2.6.0）：
 * - 单选模式点选即回调确认并关闭；
 * - 多选模式内置全选 / 反选快捷胶囊与底部确认栏；关闭搜索时自动清空过滤词，实时感知可变候选列表变动。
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
    LaunchedEffect(searchable) {
        if (!searchable) query = ""
    }
    var draft by remember(selectedValues) { mutableStateOf(selectedValues) }
    val latestSearchable by rememberUpdatedState(searchable)
    val filtered by remember(options) {
        derivedStateOf {
            filterPickerOptions(options.toList(), if (latestSearchable) query else "")
        }
    }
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
 * 通用数值编辑对话框（v2.5.0 / v2.6.0，支持整数与小数）：
 * 内置快捷预设芯片、精确整数与有限区间校验、单位后缀 [unit] 与可选「恢复默认」第三按钮。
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
    val initialText = remember(initialValue, integerOnly) {
        if (initialValue.isFinite()) formatBound(initialValue, integerOnly) else ""
    }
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
        val snapshot = tfv.text
        if (validateNumberInput(snapshot, min = min, max = max, integerOnly = integerOnly, unit = unit) != null) {
            haptics.perform(ClearHaptic.REJECT)
            return
        }
        val trimmed = snapshot.trim()
        val parsed = if (integerOnly) {
            trimmed.toLongOrNull()?.toDouble()
        } else {
            trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }
        }
        if (parsed == null) {
            haptics.perform(ClearHaptic.REJECT)
            return
        }
        haptics.perform(ClearHaptic.CONFIRM)
        onConfirm(parsed)
    }

    val safeMin = min?.takeIf { it.isFinite() }
    val safeMax = max?.takeIf { it.isFinite() }
    val rangeHint = remember(safeMin, safeMax, unit, integerOnly) {
        val suffix = if (unit.isNotEmpty()) " $unit" else ""
        val displayMin = safeMin?.let { if (integerOnly) ceil(it) else it }
        val displayMax = safeMax?.let { if (integerOnly) floor(it) else it }
        when {
            displayMin != null && displayMax != null && displayMin <= displayMax ->
                "范围：${formatBound(displayMin, integerOnly)} ~ ${formatBound(displayMax, integerOnly)}$suffix"
            displayMin != null && displayMax == null ->
                "最小：${formatBound(displayMin, integerOnly)}$suffix"
            displayMax != null && displayMin == null ->
                "最大：${formatBound(displayMax, integerOnly)}$suffix"
            else -> null
        }
    }

    val safePresets = remember(presets) { presets.filter { it.first.isFinite() } }
    val safeDefault = defaultValue?.takeIf { it.isFinite() }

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
                if (safeDefault != null) {
                    val defaultText = formatBound(safeDefault, integerOnly)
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
        if (safePresets.isNotEmpty()) {
            val currentParsed = tfv.text.trim().toDoubleOrNull()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                safePresets.forEach { (presetVal, label) ->
                    val presetStr = formatBound(presetVal, integerOnly)
                    ClearChip(
                        label = label,
                        selected = currentParsed != null && currentParsed.isFinite() && abs(currentParsed - presetVal) < 1e-6,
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
