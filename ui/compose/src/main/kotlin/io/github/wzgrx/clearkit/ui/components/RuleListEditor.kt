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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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

/** 统一单条规则草稿校验（实时提示与提交共用同一 `trim()` 语义与自定义校验）。 */
internal fun validateSingleRuleDraft(
    draft: String,
    regexMode: Boolean,
    customValidate: ((String) -> String?)?,
): String? {
    val trimmed = draft.trim()
    return customValidate?.invoke(trimmed) ?: validateRulePattern(trimmed, regexMode)
}

/** 统一批量规则草稿校验（包含正则校验与 [customValidate]，防止防抖前点击应用绕过自定义校验）。 */
internal fun validateBatchRuleDraft(
    rawText: String,
    regexMode: Boolean,
    customValidate: ((String) -> String?)?,
    parsedRules: List<String> = parseBatchRules(rawText),
): String? {
    return validateBatchRules(rawText, regexMode)
        ?: customValidate?.let { validator ->
            parsedRules.firstNotNullOfOrNull { validator(it) }
        }
}

/** 按索引精准删除单条规则，不误删列表内其它同名条目（纯函数，可 JVM 单测）。 */
internal fun removeRuleAt(patterns: List<String>, index: Int): List<String> {
    if (index !in patterns.indices) return patterns
    return patterns.toMutableList().apply { removeAt(index) }
}

/** 基于当前最新列表按原始索引增量还原被删规则，不覆盖删除后新增或删除的其它条目（纯函数，可 JVM 单测）。 */
internal fun restoreDeletedRule(
    current: List<String>,
    removedPattern: String,
    originalIndex: Int,
    allowDuplicate: Boolean = false,
): List<String> {
    if (!allowDuplicate && removedPattern in current) return current
    val next = current.toMutableList()
    next.add(originalIndex.coerceIn(0, next.size), removedPattern)
    return next
}

/** 将规则条目列表序列化为批量编辑基准快照文本（仅含 pattern，不受 hitCount/note 刷新影响）。 */
internal fun rulesSnapshotText(rules: List<RuleEntry>): String =
    rules.joinToString("\n") { it.pattern }

/** 进入批量模式时解析草稿与基准快照：未初始化或未修改的旧草稿自动同步到最新规则，已修改且外部无变化则保留草稿。 */
internal fun resolveBatchDraftOnEnter(
    currentPatternsText: String,
    batchDraft: String,
    batchBaseText: String?,
): Pair<String, String> =
    if (batchBaseText == null || (batchDraft == batchBaseText && batchBaseText != currentPatternsText)) {
        currentPatternsText to currentPatternsText
    } else {
        batchDraft to batchBaseText
    }

/** 外部规则变更时同步未修改的批量草稿，已修改草稿保持不动以交给冲突守卫处理。 */
internal fun syncBatchDraftOnExternalChange(
    currentPatternsText: String,
    batchDraft: String,
    batchBaseText: String?,
): Pair<String, String?> =
    if (batchBaseText != null && batchDraft == batchBaseText && batchBaseText != currentPatternsText) {
        currentPatternsText to currentPatternsText
    } else {
        batchDraft to batchBaseText
    }

/** 判断批量草稿是否已被修改且基础规则已在外部发生变化（冲突时阻止盲目整表覆盖）。 */
internal fun hasBatchDraftConflict(
    currentPatternsText: String,
    batchDraft: String,
    batchBaseText: String?,
): Boolean =
    batchBaseText != null && batchBaseText != currentPatternsText && batchDraft != batchBaseText

/**
 * 通用规则列表编辑器（v2.5.0 / v2.6.0）：
 * - 支持「单条添加」与「批量多行」双模式一键切换；
 * - 批量草稿记录基础规则快照 [batchBaseText]：外部仅更新 `hitCount` 不丢草稿，单条增/删/撤销立即失效旧草稿，外部改写规则时自动同步未改草稿并对脏草稿执行冲突拦截；
 * - 单条删除按索引精准移除，撤销按当前最新列表增量插回，不覆盖后续编辑；
 * - 内置 180ms 防抖校验与提交期完整同步校验（含 `customValidate`）。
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
    val latestRules by rememberUpdatedState(rules)
    val currentPatternsText = rulesSnapshotText(rules)
    val latestPatternsText by rememberUpdatedState(currentPatternsText)
    val latestOnRulesChange by rememberUpdatedState(onRulesChange)
    val latestCustomValidate by rememberUpdatedState(customValidate)

    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = 单条, 1 = 批量
    var singleDraft by rememberSaveable { mutableStateOf("") }
    var batchDraft by rememberSaveable { mutableStateOf("") }
    var batchBaseText by rememberSaveable { mutableStateOf<String?>(null) }
    var debouncedError by remember { mutableStateOf<String?>(null) }

    val parsedBatch by remember(batchDraft) {
        derivedStateOf { parseBatchRules(batchDraft) }
    }
    val hasExternalConflict = hasBatchDraftConflict(currentPatternsText, batchDraft, batchBaseText)

    LaunchedEffect(mode, currentPatternsText) {
        if (mode == 1) {
            if (batchBaseText == null) {
                batchDraft = currentPatternsText
                batchBaseText = currentPatternsText
            } else {
                val (nextDraft, nextBase) = syncBatchDraftOnExternalChange(currentPatternsText, batchDraft, batchBaseText)
                batchDraft = nextDraft
                batchBaseText = nextBase
            }
        }
    }

    LaunchedEffect(singleDraft, batchDraft, mode, regexMode, customValidate) {
        delay(180L)
        debouncedError = if (mode == 0) {
            if (singleDraft.isBlank()) null
            else validateSingleRuleDraft(singleDraft, regexMode, latestCustomValidate)
        } else {
            val snapshot = batchDraft
            val validator = latestCustomValidate
            withContext(Dispatchers.Default) {
                validateBatchRuleDraft(snapshot, regexMode, validator)
            }
        }
    }

    fun addSingle() {
        val trimmed = singleDraft.trim()
        val err = validateSingleRuleDraft(trimmed, regexMode, latestCustomValidate)
        if (err != null) {
            debouncedError = err
            haptics.perform(ClearHaptic.REJECT)
            return
        }
        val currentPatterns = latestRules.map { it.pattern }
        if (trimmed in currentPatterns) {
            debouncedError = "规则已存在"
            haptics.perform(ClearHaptic.REJECT)
            return
        }
        haptics.perform(ClearHaptic.CONFIRM)
        latestOnRulesChange(currentPatterns + trimmed)
        batchBaseText = null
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
                if (next != mode) {
                    if (next == 1) {
                        val (resolvedDraft, resolvedBase) = resolveBatchDraftOnEnter(
                            currentPatternsText = latestPatternsText,
                            batchDraft = batchDraft,
                            batchBaseText = batchBaseText,
                        )
                        batchDraft = resolvedDraft
                        batchBaseText = resolvedBase
                    }
                    mode = next
                    debouncedError = null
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
                    itemsIndexed(rules, key = { idx, item -> "${item.pattern}:$idx" }) { index, entry ->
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
                                        val before = latestRules.map { it.pattern }
                                        if (index !in before.indices) return@clickable
                                        val removedPattern = before[index]
                                        val hadDuplicate = before.count { it == removedPattern } > 1
                                        val next = removeRuleAt(before, index)
                                        haptics.perform(ClearHaptic.TICK)
                                        latestOnRulesChange(next)
                                        batchBaseText = null
                                        toast?.show(
                                            message = "已删除规则",
                                            detail = removedPattern,
                                            actionLabel = "撤销",
                                            onAction = {
                                                val current = latestRules.map { it.pattern }
                                                val restored = restoreDeletedRule(
                                                    current = current,
                                                    removedPattern = removedPattern,
                                                    originalIndex = index,
                                                    allowDuplicate = hadDuplicate,
                                                )
                                                if (restored != current) {
                                                    latestOnRulesChange(restored)
                                                    batchBaseText = null
                                                }
                                            },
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
            if (hasExternalConflict) {
                Notice(
                    text = "规则列表已在外部更新，请先同步最新规则后再应用，避免覆盖外部修改",
                    tone = Tone.WARN,
                )
            }
            ClearCompactField(
                value = batchDraft,
                onValueChange = { batchDraft = it },
                placeholder = batchPlaceholder,
                singleLine = false,
                minLines = 5,
                maxLines = 12,
                monospace = regexMode,
                isError = debouncedError != null,
                supportingText = debouncedError ?: "每行一条规则，当前识别 ${parsedBatch.size} 条有效规则",
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasExternalConflict) {
                    PillButton(
                        text = "同步最新",
                        onClick = {
                            batchDraft = latestPatternsText
                            batchBaseText = latestPatternsText
                            debouncedError = null
                        },
                        modifier = Modifier.weight(0.42f),
                        style = PillStyle.Tonal,
                        height = 42.dp,
                    )
                } else {
                    PillButton(
                        text = "清空文本",
                        onClick = { batchDraft = "" },
                        modifier = Modifier.weight(0.42f),
                        style = PillStyle.Outline,
                        enabled = batchDraft.isNotEmpty(),
                        height = 42.dp,
                    )
                }
                PillButton(
                    text = "应用批量规则",
                    onClick = {
                        if (hasBatchDraftConflict(latestPatternsText, batchDraft, batchBaseText)) {
                            haptics.perform(ClearHaptic.REJECT)
                            return@PillButton
                        }
                        val text = batchDraft
                        val parsed = parseBatchRules(text)
                        val err = validateBatchRuleDraft(text, regexMode, latestCustomValidate, parsed)
                        if (err != null) {
                            debouncedError = err
                            haptics.perform(ClearHaptic.REJECT)
                            return@PillButton
                        }
                        haptics.perform(ClearHaptic.CONFIRM)
                        latestOnRulesChange(parsed)
                        batchBaseText = null
                        debouncedError = null
                        mode = 0
                    },
                    modifier = Modifier.weight(0.58f),
                    style = PillStyle.Primary,
                    enabled = debouncedError == null && !hasExternalConflict,
                    height = 42.dp,
                )
            }
        }
    }
}
