package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter

/** 退场动画期间冻结显示最后一次正数计数，防止收起瞬间文字闪变为 "0 项"（纯函数，可 JVM 单测）。 */
internal fun resolveRestartDisplayCount(currentCount: Int, lastPositiveCount: Int): Int =
    if (currentCount > 0) currentCount else lastPositiveCount.coerceAtLeast(1)

/**
 * 待重启生效持久停靠条（v2.5.0）：
 * - 退场动画期间自动冻结显示退出前的变动计数，杜绝收起时闪变 "0 项"；
 * - 支持 [waiting] 等待宿主确认态（主按钮自动切为加载禁用态）；
 * - 支持 [collapsed] 折叠为紧凑右上/底部微胶囊，不遮挡长列表浏览；
 * - 挂载无障碍 `LiveRegionMode.Polite` 实时播报，可直接放入 `ClearShell(bottomDock = { ... })`。
 */
@Composable
fun ClearRestartBar(
    count: Int,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
    hostName: String = "宿主应用",
    waiting: Boolean = false,
    waitingText: String = "正在等待${hostName}确认设置已生效",
    message: String? = null,
    actionText: String = "立即重开",
    waitingActionText: String = "确认中",
    collapsed: Boolean = false,
    onCollapsedChange: ((Boolean) -> Unit)? = null,
    onDetailsClick: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val reduce = Clear.reduceMotion
    val haptics = Clear.haptics
    val lastCount = remember { intArrayOf(count.coerceAtLeast(1)) }
    val shownCount = resolveRestartDisplayCount(count, lastCount[0])
    if (count > 0) lastCount[0] = count

    val visible = count > 0 || waiting
    val canRestart = count > 0 && !waiting
    val effectiveCollapsed = collapsed && !waiting && onCollapsedChange != null
    val displayText = when {
        waiting -> waitingText
        !message.isNullOrBlank() -> message
        else -> "$shownCount 项改动在重开${hostName}后生效"
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        enter = if (reduce) fadeIn() else fadeIn() + slideInVertically { it / 2 },
        exit = if (reduce) fadeOut() else fadeOut() + slideOutVertically { it / 2 },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PageGutter, vertical = 6.dp),
            contentAlignment = if (effectiveCollapsed) Alignment.CenterEnd else Alignment.Center,
        ) {
            AnimatedContent(
                targetState = effectiveCollapsed,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "clearRestartBarMode",
            ) { isCollapsed ->
                if (isCollapsed) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(Clear.shapes.pill)
                            .background(c.inverseSurface)
                            .border(0.5.dp, c.line.copy(alpha = 0.35f), Clear.shapes.pill)
                            .clickable(enabled = canRestart, role = Role.Button, onClickLabel = "展开待重启提示条") {
                                haptics.perform(ClearHaptic.TICK)
                                onCollapsedChange?.invoke(false)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = ClearIcons.Restart,
                            contentDescription = null,
                            tint = c.inverseAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "待重开 $shownCount",
                            style = Clear.type.label,
                            fontWeight = FontWeight.Bold,
                            color = c.onInverseSurface,
                            maxLines = 1,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .fillMaxWidth()
                            .clip(Clear.shapes.small)
                            .background(c.inverseSurface)
                            .border(0.5.dp, c.line.copy(alpha = 0.35f), Clear.shapes.small)
                            .then(
                                if (onDetailsClick != null && canRestart) {
                                    Modifier.clickable(role = Role.Button, onClick = onDetailsClick)
                                } else {
                                    Modifier
                                },
                            )
                            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = ClearIcons.Restart,
                            contentDescription = null,
                            tint = c.inverseAccent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = displayText,
                            style = Clear.type.label,
                            fontWeight = FontWeight.Medium,
                            color = c.onInverseSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (onCollapsedChange != null && canRestart) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClickLabel = "折叠待重启提示条") {
                                        haptics.perform(ClearHaptic.TICK)
                                        onCollapsedChange(true)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = ClearIcons.ChevronDown,
                                    contentDescription = "折叠",
                                    tint = c.onInverseSurface.copy(alpha = 0.72f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        PillButton(
                            text = if (waiting) waitingActionText else actionText,
                            onClick = onRestart,
                            style = PillStyle.Custom(bg = c.inverseAccent, fg = c.onInverseAccent),
                            enabled = canRestart,
                            loading = waiting,
                            height = 36.dp,
                        )
                    }
                }
            }
        }
    }
}
