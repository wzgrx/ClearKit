package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.Space

/** 归一化进度值到 `[0f, 1f]`，将 `NaN` / `±Infinity` 安全回退为 `0f`（纯函数，可 JVM 单测）。 */
internal fun normalizeProgressFraction(progress: Float): Float =
    if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f

/** 细进度条：浅灰轨道上一段强调色；守卫 `NaN`/无穷并提供标准无障碍 `progressBarRangeInfo`。 */
@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val c = Clear.colors
    val pill = Clear.shapes.pill
    val safe = normalizeProgressFraction(progress)
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(pill)
            .background(c.muted)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(safe, 0f..1f)
            },
    ) {
        Box(Modifier.fillMaxWidth(safe).height(6.dp).clip(pill).background(c.accent))
    }
}

/**
 * 进度卡（“正在下载 2 个”）：图标、标题、右边速度，下面一行当前在做的和进度条；可带一个按钮（“全部停止”）。
 */
@Composable
fun ProgressCard(icon: ImageVector, title: String, trailing: String?, line: String?, progress: Float?, action: String? = null, onAction: (() -> Unit)? = null) {
    CloseCard()
    val c = Clear.colors
    val shape = Clear.shapes.card
    Column(
        Modifier
            .padding(horizontal = LocalHorizontalGutter.current)
            .padding(bottom = Space.card)
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .lightCardHairline(shape, c.line, c.isDark)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = c.accentInk, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = Clear.type.body, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.weight(1f))
            if (trailing != null) Text(trailing, style = Clear.type.caption, color = c.textSecondary)
        }
        if (line != null) Text(line, style = Clear.type.label, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (progress != null) ProgressBar(progress)
        if (action != null && onAction != null) PillButton(action, onAction, style = PillStyle.Tonal, height = 40.dp)
    }
}

/** 封面右下角的小黑标（时长、页数）。 */
@Composable
fun BoxScope.CoverBadge(text: String) {
    Text(
        text,
        style = Clear.type.micro,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(6.dp)
            .clip(Clear.shapes.rounded(6.dp))
            .background(Color.Black.copy(alpha = 0.68f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * 封面卡（媒体库、下载的帖子）：上面是封面（[cover] 自己画，可用 [CoverBadge] 标时长），下面两行标题和一行说明。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CoverCard(
    title: String, meta: String, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
    cover: @Composable BoxScope.() -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val shape = Clear.shapes.small
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .lightCardHairline(shape, c.line, c.isDark)
            .combinedClickable(
                role = Role.Button,
                onLongClick = onLongClick?.let { cb ->
                    {
                        haptics.perform(ClearHaptic.LONG_PRESS)
                        cb()
                    }
                },
                onClick = onClick,
            ),
    ) {
        Box(Modifier.fillMaxWidth().background(c.muted), contentAlignment = Alignment.Center, content = cover)
        Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = Clear.type.label, fontWeight = FontWeight.Bold, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(meta, style = Clear.type.micro, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 按列数将条目线性分桶（纯函数，可 JVM 单测）。 */
internal fun <T> partitionMasonryColumns(items: List<T>, columns: Int): List<List<T>> {
    val cols = columns.coerceAtLeast(1)
    return List(cols) { ArrayList<T>() }.also { lists ->
        items.forEachIndexed { idx, value ->
            lists[idx % cols].add(value)
        }
    }
}

/** 两列（或 [columns] 列）错落排列：单次线性分桶至各列，每列从上往下排；兼容 `SnapshotStateList` 原地增删。放在页面内容里，不另外滚动。 */
@Composable
fun <T> MasonryColumns(items: List<T>, columns: Int = 2, item: @Composable (T) -> Unit) {
    val cols = columns.coerceAtLeast(1)
    CloseCard()
    val buckets by remember(items, cols) {
        derivedStateOf {
            partitionMasonryColumns(items.toList(), cols)
        }
    }
    Row(Modifier.padding(horizontal = LocalHorizontalGutter.current).padding(bottom = Space.card), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        buckets.forEach { bucket ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                bucket.forEach { item(it) }
            }
        }
    }
}

/**
 * 带缩略图的一行（下载任务）：左边缩略图，标题、说明，可选进度条和进度文字、状态标签，右边一个动作。
 */
@Composable
fun ThumbRow(
    title: String,
    summary: String?,
    divider: Boolean,
    thumb: @Composable () -> Unit,
    progress: Float? = null,
    progressText: String? = null,
    tag: Pair<String, Tone>? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val c = Clear.colors
    CardRow(divider) {
        Row(
            (if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).fillMaxWidth().heightIn(min = 64.dp)
                .padding(start = CardPadding - 4.dp, end = CardPadding - 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            thumb()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = Clear.type.item, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (tag != null) {
                        Spacer(Modifier.width(6.dp))
                        Badge(tag.first, tag.second)
                    }
                }
                if (!summary.isNullOrEmpty()) Text(summary, style = Clear.type.caption, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (progress != null) {
                    Spacer(Modifier.height(4.dp))
                    ProgressBar(progress)
                    if (progressText != null) Text(progressText, style = Clear.type.caption, color = c.textSecondary)
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
    }
}

/** 缩略图的框：16:10 小图，圆角，浅灰底；[content] 放图片或图标，[badge] 标在右下角。 */
@Composable
fun ThumbBox(badge: String? = null, content: @Composable BoxScope.() -> Unit) {
    val s = Clear.shapes
    Box(Modifier.size(width = 76.dp, height = 48.dp).clip(s.block).background(Clear.colors.muted), contentAlignment = Alignment.Center) {
        content()
        if (badge != null) {
            Text(
                badge,
                style = Clear.type.micro,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .clip(s.rounded(4.dp))
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}
