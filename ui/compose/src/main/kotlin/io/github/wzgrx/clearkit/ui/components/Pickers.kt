package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 可搜选择器的单个候选项模型（规范 v2.3.0）。 */
@Immutable
data class PickerOption<T>(
    val value: T,
    val label: String,
    val detail: String? = null,
    val badge: String? = null,
    val keywords: String = "",
)

/** 按关键词过滤候选项列表（忽略大小写，同时匹配标题、说明、徽标与附加检索词，纯函数可 JVM 单测）。 */
fun <T> filterPickerOptions(
    options: List<PickerOption<T>>,
    query: String,
): List<PickerOption<T>> {
    val needle = query.trim()
    if (needle.isEmpty()) return options
    return options.filter { opt ->
        opt.label.contains(needle, ignoreCase = true) ||
            (opt.detail?.contains(needle, ignoreCase = true) == true) ||
            (opt.badge?.contains(needle, ignoreCase = true) == true) ||
            opt.keywords.contains(needle, ignoreCase = true)
    }
}

/**
 * 真实输入搜索框（规范 v2.3.0）：
 * 基于 G² `field` 圆角与 [ClearCompactField]，内置搜索镜图标、一键清空按钮与 `ImeAction.Search` 提交，
 * 补齐此前 `SearchBar` 仅作为假入口按钮的能力缺口。
 */
@Composable
fun ClearSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索…",
    enabled: Boolean = true,
    applyGutter: Boolean = false,
    onSearch: ((String) -> Unit)? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    ClearCompactField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.padding(horizontal = gutter),
        placeholder = placeholder,
        leadingIcon = ClearIcons.Search,
        clearable = true,
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(
            onSearch = { onSearch?.invoke(value) },
        ),
        trailingActions = trailingActions,
    )
}

/**
 * 可搜索单选弹层（规范 v2.3.0）：
 * 顶部内嵌 [ClearSearchField] 实时过滤候选项，支持空结果态、选中回显与触觉反馈。
 */
@Composable
fun <T> ClearSearchablePicker(
    title: String,
    options: List<PickerOption<T>>,
    selectedValue: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    searchPlaceholder: String = "搜索选项…",
    emptyText: String = "没有匹配的选项",
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(options, query) { filterPickerOptions(options, query) }

    ClearSheet(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        cardWrap = false,
    ) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ClearSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = searchPlaceholder,
            )
            if (filtered.isEmpty()) {
                EmptyState(
                    title = emptyText,
                    detail = if (query.isNotBlank()) "换个关键词试试" else null,
                    icon = ClearIcons.Search,
                )
            } else {
                ClearCardGroup(applyGutter = false) {
                    itemsIndexed(filtered, key = { _, opt -> opt.value ?: opt.label }) { _, opt ->
                        SheetOption(
                            label = if (opt.badge != null) "${opt.label} · ${opt.badge}" else opt.label,
                            selected = opt.value == selectedValue,
                            multi = false,
                            detail = opt.detail,
                            divider = false,
                            onClick = {
                                onSelect(opt.value)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 可搜索多选弹层（规范 v2.3.0）：支持实时筛选、批量勾选与底部「清空 / 完成」固定操作栏。
 */
@Composable
fun <T> ClearMultiSearchablePicker(
    title: String,
    options: List<PickerOption<T>>,
    selectedValues: Set<T>,
    onConfirm: (Set<T>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    searchPlaceholder: String = "搜索选项…",
    confirmText: String = "完成",
    emptyText: String = "没有匹配的选项",
) {
    var query by remember { mutableStateOf("") }
    var draft by remember(selectedValues) { mutableStateOf(selectedValues) }
    val filtered = remember(options, query) { filterPickerOptions(options, query) }

    ClearSheet(
        title = title,
        subtitle = subtitle ?: "已选 ${draft.size} / ${options.size} 项",
        onDismiss = onDismiss,
        cardWrap = false,
        footer = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton(
                    text = "清空",
                    onClick = { draft = emptySet() },
                    modifier = Modifier.weight(0.38f),
                    style = PillStyle.Outline,
                    enabled = draft.isNotEmpty(),
                    height = 44.dp,
                )
                PillButton(
                    text = "$confirmText (${draft.size})",
                    onClick = {
                        onConfirm(draft)
                        onDismiss()
                    },
                    modifier = Modifier.weight(0.62f),
                    style = PillStyle.Primary,
                    height = 44.dp,
                )
            }
        },
    ) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ClearSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = searchPlaceholder,
            )
            if (filtered.isEmpty()) {
                EmptyState(
                    title = emptyText,
                    detail = if (query.isNotBlank()) "换个关键词试试" else null,
                    icon = ClearIcons.Search,
                )
            } else {
                ClearCardGroup(applyGutter = false) {
                    itemsIndexed(filtered, key = { _, opt -> opt.value ?: opt.label }) { _, opt ->
                        val isSelected = opt.value in draft
                        SheetOption(
                            label = if (opt.badge != null) "${opt.label} · ${opt.badge}" else opt.label,
                            selected = isSelected,
                            multi = true,
                            detail = opt.detail,
                            divider = false,
                            onClick = {
                                draft = if (isSelected) draft - opt.value else draft + opt.value
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}
