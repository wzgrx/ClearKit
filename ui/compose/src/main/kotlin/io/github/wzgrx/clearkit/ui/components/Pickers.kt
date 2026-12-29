package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.ClearExperimentalApi
import io.github.wzgrx.clearkit.ui.icons.ClearIcons

/** 可搜选择器的单个候选项模型（规范 v2.3.0）。 */
@Immutable
data class PickerOption<T>(
    val value: T,
    val label: String,
    val detail: String? = null,
    val badge: String? = null,
    val keywords: String = "",
)

/**
 * 按关键词过滤并相关性排序候选项列表（v2.5.0 接入 [ClearPinyinMatcher]）：
 * - 同时支持直接子串、拼音全拼/首字母与空格多词 AND 检索；
 * - 按相关性分层权重降序排列（标题精确/前缀 > 子串 > 拼音 > 关键词 > 徽标 > 说明），同分保持原始顺序。
 */
fun <T> filterPickerOptions(
    options: List<PickerOption<T>>,
    query: String,
): List<PickerOption<T>> {
    val needle = query.trim()
    if (needle.isEmpty()) return options
    return options.mapNotNull { opt ->
        val score = ClearPinyinMatcher.scoreMatch(
            query = needle,
            title = opt.label,
            subtitle = opt.detail,
            keywords = opt.keywords,
            group = opt.badge,
        )
        if (score > 0) opt to score else null
    }.sortedByDescending { it.second }.map { it.first }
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
    trailingActions: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
) {
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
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
            onSearch = {
                if (onSearch != null) {
                    onSearch(value)
                } else {
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
            },
        ),
        trailingActions = trailingActions,
    )
}

/**
 * 面向 Foundation [TextFieldState] 的真实输入搜索框（v2.10.0）：
 * 复用 [ClearCompactField] 的 G² `field` 圆角与原生 IME 组字隔离，内置搜索镜图标、一键清空按钮与 `ImeAction.Search` 提交。
 */
@ClearExperimentalApi
@Composable
fun ClearSearchField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索…",
    enabled: Boolean = true,
    applyGutter: Boolean = false,
    onSearch: ((String) -> Unit)? = null,
    trailingActions: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
) {
    val gutter = if (applyGutter) LocalHorizontalGutter.current else 0.dp
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    ClearCompactField(
        state = state,
        modifier = modifier.padding(horizontal = gutter),
        placeholder = placeholder,
        leadingIcon = ClearIcons.Search,
        clearable = true,
        lineLimits = TextFieldLineLimits.SingleLine,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = KeyboardActionHandler {
            if (onSearch != null) {
                onSearch(state.text.toString())
            } else {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        },
        trailingActions = trailingActions,
    )
}

/**
 * 可搜索单选弹层（规范 v2.3 / v2.5 / v2.6）：
 * 基于 [ClearLazySheet] 虚拟化承载任意规模候选项（百条/千条零首帧卡顿），顶部吸顶固定 [ClearSearchField]
 * 不随列表滚走，并内置 [ClearPinyinMatcher] 拼音全拼/首字母/多关键词实时检索。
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
    searchPlaceholder: String = "搜索选项（支持拼音首字母）…",
    emptyText: String = "没有匹配的选项",
) {
    var query by remember { mutableStateOf("") }
    val filtered by remember(options) {
        derivedStateOf { filterPickerOptions(options.toList(), query) }
    }

    ClearLazySheet(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        modifier = modifier,
        topSticky = {
            ClearSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = searchPlaceholder,
            )
        },
    ) {
        if (filtered.isEmpty()) {
            item(key = "picker_empty") {
                EmptyState(
                    title = emptyText,
                    detail = if (query.isNotBlank()) "换个关键词或拼音缩写试试" else null,
                    icon = ClearIcons.Search,
                )
            }
        } else {
            clearCardItemsIndexed(
                items = filtered,
                key = { idx, opt -> "opt:$idx:${opt.value?.hashCode() ?: 0}:${opt.label}" },
            ) { _, opt ->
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

/**
 * 可搜索多选弹层（规范 v2.3 / v2.5 / v2.6）：
 * 基于 [ClearLazySheet] 固定搜索栏 + 虚拟化多选卡片列表 + 底部「清空 / 完成」固定操作栏，内置拼音匹配。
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
    searchPlaceholder: String = "搜索选项（支持拼音首字母）…",
    confirmText: String = "完成",
    emptyText: String = "没有匹配的选项",
) {
    var query by remember { mutableStateOf("") }
    var draft by remember(selectedValues) { mutableStateOf(selectedValues) }
    val filtered by remember(options) {
        derivedStateOf { filterPickerOptions(options.toList(), query) }
    }

    ClearLazySheet(
        title = title,
        subtitle = subtitle ?: "已选 ${draft.size} / ${options.size} 项",
        onDismiss = onDismiss,
        modifier = modifier,
        topSticky = {
            ClearSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = searchPlaceholder,
            )
        },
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
        if (filtered.isEmpty()) {
            item(key = "multi_picker_empty") {
                EmptyState(
                    title = emptyText,
                    detail = if (query.isNotBlank()) "换个关键词或拼音缩写试试" else null,
                    icon = ClearIcons.Search,
                )
            }
        } else {
            clearCardItemsIndexed(
                items = filtered,
                key = { idx, opt -> "opt:$idx:${opt.value?.hashCode() ?: 0}:${opt.label}" },
            ) { _, opt ->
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
}
