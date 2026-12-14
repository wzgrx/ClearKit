package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 配置导入策略模式（v2.5.0）。 */
@Immutable
enum class ConfigImportMode {
    /** 仅合并导入文件中的变更项，保留其余本地配置。 */
    MERGE,
    /** 使用导入配置完全覆盖现有配置。 */
    OVERWRITE,
}

/** 单条配置差异项（`before -> after`）。 */
@Immutable
data class ConfigDiffEntry(
    val key: String,
    val label: String,
    val before: String,
    val after: String,
    val group: String? = null,
)

/** 配置差异汇总统计（纯数据，可 JVM 单测）。 */
@Immutable
data class ConfigDiffSummary(
    val modifiedCount: Int,
    val unknownCount: Int,
    val rejectedCount: Int,
    val skippedCount: Int,
) {
    val hasIssues: Boolean get() = unknownCount > 0 || rejectedCount > 0
}

/** 计算配置导入预览摘要统计（纯函数，可 JVM 单测）。 */
fun summarizeConfigDiff(
    changes: List<ConfigDiffEntry>,
    unknownKeys: List<String> = emptyList(),
    rejectedKeys: List<String> = emptyList(),
    skippedKeys: List<String> = emptyList(),
): ConfigDiffSummary = ConfigDiffSummary(
    modifiedCount = changes.size,
    unknownCount = unknownKeys.size,
    rejectedCount = rejectedKeys.size,
    skippedCount = skippedKeys.size,
)

/**
 * 配置导入前差异预览组件（v2.5.0）：
 * - 支持「合并导入 / 覆盖导入」策略切换；
 * - 清晰展示每条 `before → after` 变更（旧值删除线、新值强调高亮）；
 * - 自动按分类折叠展示未知键（[unknownKeys]）、被拒键（[rejectedKeys]）与跳过项（[skippedKeys]）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearConfigDiffPreview(
    changes: List<ConfigDiffEntry>,
    modifier: Modifier = Modifier,
    importMode: ConfigImportMode = ConfigImportMode.MERGE,
    onImportModeChange: ((ConfigImportMode) -> Unit)? = null,
    unknownKeys: List<String> = emptyList(),
    rejectedKeys: List<String> = emptyList(),
    skippedKeys: List<String> = emptyList(),
    emptyText: String = "导入配置与当前设置完全一致，无需变更",
) {
    val c = Clear.colors
    val summary = remember(changes.size, unknownKeys.size, rejectedKeys.size, skippedKeys.size) {
        summarizeConfigDiff(changes, unknownKeys, rejectedKeys, skippedKeys)
    }
    var showUnknown by remember { mutableStateOf(false) }
    var showRejected by remember { mutableStateOf(false) }
    var showSkipped by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onImportModeChange != null) {
            Segmented(
                items = listOf("合并导入", "覆盖导入"),
                selected = if (importMode == ConfigImportMode.MERGE) 0 else 1,
                onSelect = { idx ->
                    onImportModeChange(if (idx == 0) ConfigImportMode.MERGE else ConfigImportMode.OVERWRITE)
                },
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Badge("将变更 ${summary.modifiedCount} 项", tone = if (summary.modifiedCount > 0) Tone.OK else Tone.INFO, accent = summary.modifiedCount > 0)
            if (summary.rejectedCount > 0) Badge("已拒绝 ${summary.rejectedCount} 项", tone = Tone.DANGER)
            if (summary.unknownCount > 0) Badge("未知键 ${summary.unknownCount} 项", tone = Tone.WARN)
            if (summary.skippedCount > 0) Badge("未变化 ${summary.skippedCount} 项", tone = Tone.INFO)
        }

        if (changes.isEmpty()) {
            val resolvedEmptyText = if (summary.hasIssues && emptyText == "导入配置与当前设置完全一致，无需变更") {
                "无有效变更（存在 ${summary.rejectedCount + summary.unknownCount} 项待检查条目）"
            } else {
                emptyText
            }
            EmptyState(title = resolvedEmptyText)
        } else {
            ClearCardGroup(title = "即将应用的变更 (${changes.size})", applyGutter = false) {
                itemsIndexed(changes, key = { idx, item -> "${item.key}:$idx" }) { _, entry ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CardPadding, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = entry.label,
                                style = Clear.type.item,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (!entry.group.isNullOrBlank()) {
                                Badge(entry.group, tone = Tone.INFO)
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = entry.before,
                                style = Clear.type.monoCaption,
                                color = c.onDangerSoft,
                                textDecoration = TextDecoration.LineThrough,
                                modifier = Modifier
                                    .clip(Clear.shapes.r6)
                                    .background(c.dangerSoft)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                            Text(
                                text = "→",
                                style = Clear.type.caption,
                                color = c.textTertiary,
                            )
                            Text(
                                text = entry.after,
                                style = Clear.type.monoCaption,
                                fontWeight = FontWeight.Bold,
                                color = c.onOkSoft,
                                modifier = Modifier
                                    .clip(Clear.shapes.r6)
                                    .background(c.okSoft)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }

        if (rejectedKeys.isNotEmpty()) {
            ExpandableCard(
                title = "被拒绝的配置项",
                subtitle = "值越界或类型不匹配，已安全忽略",
                badge = "${rejectedKeys.size}",
                expanded = showRejected,
                onExpandedChange = { showRejected = it },
            ) {
                KeyBadgeList(keys = rejectedKeys, tone = Tone.DANGER)
            }
        }

        if (unknownKeys.isNotEmpty()) {
            ExpandableCard(
                title = "未识别的配置键",
                subtitle = "可能来自更高或不同版本，已跳过",
                badge = "${unknownKeys.size}",
                expanded = showUnknown,
                onExpandedChange = { showUnknown = it },
            ) {
                KeyBadgeList(keys = unknownKeys, tone = Tone.WARN)
            }
        }

        if (skippedKeys.isNotEmpty()) {
            ExpandableCard(
                title = "无变化或已跳过项",
                badge = "${skippedKeys.size}",
                expanded = showSkipped,
                onExpandedChange = { showSkipped = it },
            ) {
                KeyBadgeList(keys = skippedKeys, tone = Tone.INFO)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyBadgeList(keys: List<String>, tone: Tone) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        keys.forEach { key ->
            Badge(text = key, tone = tone)
        }
    }
}
