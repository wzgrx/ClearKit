package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.CompactTouchTarget
import kotlinx.coroutines.delay
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** 单条过滤规则展示模型（v2.5.0）。 */
@Immutable
data class RuleEntry(
    val pattern: String,
    val hitCount: Int = 0,
    val note: String? = null,
)

/** 校验单条关键词或正则表达式是否合法（纯函数，可 JVM 单测）。 */
fun validateRulePattern(
    rule: String,
    regexMode: Boolean = false,
): String? {
    val trimmed = rule.trim()
    if (trimmed.isEmpty()) return "规则不能为空"
    if (!regexMode) return null
    return try {
        val ignored = Pattern.compile(trimmed)
        if (ignored.pattern().isEmpty()) "正则不能为空" else null
    } catch (e: PatternSyntaxException) {
        "正则语法错误：${e.description ?: "格式不合法"}"
    }
}

/** 解析批量多行规则文本（去首尾空白、去空行、保序去重，纯函数可 JVM 单测）。 */
fun parseBatchRules(
    rawText: String,
    existing: List<String> = emptyList(),
    mergeWithExisting: Boolean = false,
): List<String> {
    val seen = LinkedHashSet<String>()
    if (mergeWithExisting) {
        existing.forEach { line ->
            val t = line.trim()
            if (t.isNotEmpty()) seen.add(t)
        }
    }
    rawText.replace("\r\n", "\n").replace('\r', '\n').lineSequence().forEach { line ->
        val t = line.trim()
        if (t.isNotEmpty()) seen.add(t)
    }
    return seen.toList()
}

/** 校验批量多行规则列表，返回首条不合法行号与原因（全部合法返回 null，纯函数可 JVM 单测）。 */
fun validateBatchRules(
    rawText: String,
    regexMode: Boolean,
): String? {
    if (!regexMode) return null
    val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    lines.forEachIndexed { idx, line ->
        val t = line.trim()
        if (t.isNotEmpty()) {
            val err = validateRulePattern(t, regexMode = true)
            if (err != null) return "第 ${idx + 1} 行$err"
        }
    }
    return null
}

/**
 * 通用规则列表编辑器（v2.5.0）：
 * - 支持「单条添加」与「批量多行」双模式一键切换；
 * - 内置 180ms 防抖正则/关键词实时校验、单条命中计数徽章、44dp 舒适删除按钮与撤销回调。
 */
@Composable
fun ClearRuleListEditor(
    rules: List<RuleEntry>,
    onRulesChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    regexMode: Boolean = false,
    placeholder: String = if (regexMode) "输入正则表达式，如 ^推广.*" else "输入屏蔽关键词…",
    batchPlaceholder: String = "每行一条规则，保存时自动去重去空行…",
    emptyTitle: String = "暂无规则",
    emptyDetail: String = "在上方添加关键词或切换批量编辑",
    customValidate: ((String) -> String?)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val toast = LocalClearToast.current
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = 单条, 1 = 批量
    var singleDraft by rememberSaveable { mutableStateOf("") }
    var batchDraft by remember(rules, mode) { mutableStateOf(rules.joinToString("\n") { it.pattern }) }
    var debouncedError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(singleDraft, batchDraft, mode, regexMode) {
        delay(180L)
        debouncedError = if (mode == 0) {
            if (singleDraft.isBlank()) null
            else customValidate?.invoke(singleDraft) ?: validateRulePattern(singleDraft, regexMode)
        } else {
            validateBatchRules(batchDraft, regexMode) ?: customValidate?.let { validator ->
                parseBatchRules(batchDraft).firstNotNullOfOrNull { validator(it) }
            }
        }
    }

    fun addSingle() {
        val trimmed = singleDraft.trim()
        val err = customValidate?.invoke(trimmed) ?: validateRulePattern(trimmed, regexMode)
        if (err != null) {
            debouncedError = err
            haptics.perform(ClearHaptic.REJECT)
            return
        }
        val currentPatterns = rules.map { it.pattern }
        if (trimmed in currentPatterns) {
            debouncedError = "规则已存在"
            haptics.perform(ClearHaptic.REJECT)
            return
        }
        haptics.perform(ClearHaptic.CONFIRM)
        onRulesChange(currentPatterns + trimmed)
        singleDraft = ""
        debouncedError = null
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!title.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(title, style = Clear.type.itemStrong, color = c.text)
                Text("${rules.size} 条", style = Clear.type.caption, color = c.textSecondary)
            }
        }

        Segmented(
            items = listOf("单条添加", "批量编辑"),
            selected = mode,
            onSelect = { next ->
                mode = next
                debouncedError = null
                if (next == 1) {
                    batchDraft = rules.joinToString("\n") { it.pattern }
                }
            },
        )

        if (mode == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ClearCompactField(
                    value = singleDraft,
                    onValueChange = { singleDraft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = placeholder,
                    monospace = regexMode,
                    isError = debouncedError != null,
                    supportingText = debouncedError,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addSingle() }),
                )
                PillButton(
                    text = "添加",
                    onClick = ::addSingle,
                    style = PillStyle.Primary,
                    enabled = singleDraft.isNotBlank() && debouncedError == null,
                    height = 46.dp,
                )
            }

            if (rules.isEmpty()) {
                EmptyState(title = emptyTitle, detail = emptyDetail, icon = ClearIcons.Filter)
            } else {
                ClearCardGroup(applyGutter = false) {
                    itemsIndexed(rules, key = { idx, item -> "${item.pattern}:$idx" }) { _, entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.pattern,
                                    style = if (regexMode) Clear.type.mono else Clear.type.body,
                                    color = c.text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!entry.note.isNullOrBlank()) {
                                    Text(
                                        text = entry.note,
                                        style = Clear.type.caption,
                                        color = c.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (entry.hitCount > 0) {
                                Badge("命中 ${entry.hitCount}", tone = Tone.OK)
                            }
                            Box(
                                modifier = Modifier
                                    .size(CompactTouchTarget)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClickLabel = "删除规则 ${entry.pattern}") {
                                        val before = rules.map { it.pattern }
                                        val next = before.filterNot { it == entry.pattern }
                                        haptics.perform(ClearHaptic.TICK)
                                        onRulesChange(next)
                                        toast?.show(
                                            message = "已删除规则",
                                            detail = entry.pattern,
                                            actionLabel = "撤销",
                                            onAction = { onRulesChange(before) },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = ClearIcons.Trash,
                                    contentDescription = "删除",
                                    tint = c.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            ClearCompactField(
                value = batchDraft,
                onValueChange = { batchDraft = it },
                placeholder = batchPlaceholder,
                singleLine = false,
                minLines = 5,
                maxLines = 12,
                monospace = regexMode,
                isError = debouncedError != null,
                supportingText = debouncedError ?: "每行一条规则，当前识别 ${parseBatchRules(batchDraft).size} 条有效规则",
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(
                    text = "清空文本",
                    onClick = { batchDraft = "" },
                    modifier = Modifier.weight(0.42f),
                    style = PillStyle.Outline,
                    enabled = batchDraft.isNotEmpty(),
                    height = 42.dp,
                )
                PillButton(
                    text = "应用批量规则",
                    onClick = {
                        val err = validateBatchRules(batchDraft, regexMode)
                        if (err != null) {
                            debouncedError = err
                            haptics.perform(ClearHaptic.REJECT)
                            return@PillButton
                        }
                        val parsed = parseBatchRules(batchDraft)
                        haptics.perform(ClearHaptic.CONFIRM)
                        onRulesChange(parsed)
                        mode = 0
                    },
                    modifier = Modifier.weight(0.58f),
                    style = PillStyle.Primary,
                    enabled = debouncedError == null,
                    height = 42.dp,
                )
            }
        }
    }
}
