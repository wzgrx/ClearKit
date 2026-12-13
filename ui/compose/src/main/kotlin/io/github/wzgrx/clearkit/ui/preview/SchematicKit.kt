package io.github.wzgrx.clearkit.ui.preview

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.Card
import io.github.wzgrx.clearkit.ui.components.CardSurface
import io.github.wzgrx.clearkit.ui.components.ClearDivider
import io.github.wzgrx.clearkit.ui.components.LocalHorizontalGutter
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.absoluteValue

/**
 * 独立解耦的预览脉冲驱动器（规范 v2.3.0，反哺自 `WeClearSchematicScaffold`）：
 * 仅维护单个 `Animatable(0f)`，尊重 `Clear.reduceMotion`，返回绘制期读取的透明度提供器 `() -> Float`，
 * 彻底消除各预览容器重复抄写脉冲协程与逐块动画分配。
 */
@Composable
fun rememberPreviewPulseState(
    controller: LivePreviewController,
    durationMs: Int = ClearMotion.PULSE,
): () -> Float {
    val pulseAlpha = remember(controller) { Animatable(0f) }
    val reduce = Clear.reduceMotion
    LaunchedEffect(controller.pulseNonce, reduce, durationMs) {
        if (controller.pulseNonce == 0 || controller.pulsedKeys.isEmpty()) return@LaunchedEffect
        if (reduce) {
            pulseAlpha.snapTo(0.85f)
            delay(240L)
            pulseAlpha.snapTo(0f)
        } else {
            pulseAlpha.snapTo(1f)
            pulseAlpha.animateTo(0f, tween(durationMillis = durationMs.coerceAtLeast(100)))
        }
        controller.clearPulse()
    }
    return remember(pulseAlpha) { { pulseAlpha.value } }
}

/**
 * 通用 G² 轮廓交互热区修饰器（规范 v2.3.0）：
 * - 使用 `drawWithCache` + `onDrawWithContent` 缓存 `Outline` 与虚线 `PathEffect`（120Hz 零每帧分配）；
 * - 脉冲光环与「原样对照」琥珀色虚线严格贴合 G² 边界 [shape] 绘制，绝不被内容遮挡也永不溢出；
 * - 支持全语义（`HIDE` / `ADD` / `MARK` / `VALUE`）的原样对照透视。
 */
@OptIn(ExperimentalFoundationApi::class)
@SuppressLint("ComposableModifierFactory")
@Composable
fun Modifier.clearPreviewHotspot(
    key: String,
    controller: LivePreviewController,
    pulseAlphaProvider: () -> Float,
    shape: Shape = Clear.shapes.icon,
    configured: Boolean = false,
    showBefore: Boolean = controller.showBeforePurify,
    effect: PreviewEffect = PreviewEffect.HIDE,
    role: Role = Role.Switch,
    stateDescription: String? = null,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
): Modifier {
    val c = Clear.colors
    val haptics = Clear.haptics
    val pulsed = key in controller.pulsedKeys
    val revealInBefore = showBefore && configured && effect != PreviewEffect.CONTEXT
    val resolvedState = stateDescription ?: when {
        effect == PreviewEffect.CONTEXT -> null
        revealInBefore && effect == PreviewEffect.HIDE -> "原样存在，已配置隐藏"
        revealInBefore -> "原样默认，已配置增强"
        configured && effect == PreviewEffect.HIDE -> "已隐藏"
        configured -> "已开启"
        else -> "未开启"
    }
    val warnColor = c.warn
    val accentColor = c.accent

    return this
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val revealStroke = Stroke(
                width = 1.25.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f),
            )
            val pulseStroke = Stroke(width = 2.dp.toPx())
            onDrawWithContent {
                drawContent()
                if (revealInBefore) {
                    drawOutline(outline = outline, color = warnColor, style = revealStroke)
                }
                if (pulsed) {
                    val alpha = pulseAlphaProvider()
                    if (alpha > 0.01f) {
                        drawOutline(outline = outline, color = accentColor.copy(alpha = alpha), style = pulseStroke)
                    }
                }
            }
        }
        .then(
            if (resolvedState != null) {
                Modifier.semantics { this.stateDescription = resolvedState }
            } else {
                Modifier
            },
        )
        .then(
            if (onTap != null || onLongPress != null) {
                Modifier.combinedClickable(
                    role = role,
                    onClick = {
                        val kind = when (role) {
                            Role.Button -> ClearHaptic.TICK
                            else -> if (configured) ClearHaptic.TOGGLE_OFF else ClearHaptic.TOGGLE_ON
                        }
                        haptics.perform(kind)
                        controller.pulse(key)
                        onTap?.invoke()
                    },
                    onLongClick = onLongPress?.let { lp ->
                        {
                            haptics.perform(ClearHaptic.LONG_PRESS)
                            lp()
                        }
                    },
                )
            } else {
                Modifier
            },
        )
}

/**
 * 紧凑单行预览控制条（规范 v2.3.0，~50dp 高）：
 * 左侧实时生效计数胶囊 + 中间 `生效后 / 原样` 分段切换 + 右侧可选 `横滑 / 全景` 布局切换。
 */
@Composable
fun PreviewControlBar(
    enabledCount: Int,
    totalCount: Int,
    showBefore: Boolean,
    onShowBeforeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    horizontalMode: Boolean = true,
    showLayoutToggle: Boolean = false,
    onToggleLayout: (() -> Unit)? = null,
    afterLabel: String = "生效后",
    beforeLabel: String = "原样",
    applyGutter: Boolean = true,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    CardSurface(
        modifier = modifier,
        applyGutter = applyGutter,
        paddingHorizontal = 10.dp,
        paddingVertical = 8.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .clip(Clear.shapes.pill)
                    .background(if (showBefore) c.warnSoft else c.accentSoft)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (showBefore) "原样对照" else "生效 $enabledCount/$totalCount",
                    style = Clear.type.micro,
                    fontWeight = FontWeight.Bold,
                    color = if (showBefore) c.onWarnSoft else c.accentInk,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(Clear.shapes.field)
                    .background(c.recessed)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 32.dp)
                        .clip(Clear.shapes.block)
                        .background(if (!showBefore) c.accent else Color.Transparent)
                        .clickable(role = Role.Tab) {
                            if (showBefore) {
                                haptics.perform(ClearHaptic.TICK)
                                onShowBeforeChange(false)
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = afterLabel,
                        style = Clear.type.caption,
                        fontWeight = FontWeight.Bold,
                        color = if (!showBefore) c.onAccent else c.textSecondary,
                        maxLines = 1,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 32.dp)
                        .clip(Clear.shapes.block)
                        .background(if (showBefore) c.warn else Color.Transparent)
                        .clickable(role = Role.Tab) {
                            if (!showBefore) {
                                haptics.perform(ClearHaptic.TICK)
                                onShowBeforeChange(true)
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = beforeLabel,
                        style = Clear.type.caption,
                        fontWeight = FontWeight.Bold,
                        color = if (showBefore) c.onWarn else c.textSecondary,
                        maxLines = 1,
                    )
                }
            }

            if (showLayoutToggle && onToggleLayout != null) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .clip(Clear.shapes.pill)
                        .background(c.muted)
                        .border(0.75.dp, c.line, Clear.shapes.pill)
                        .clickable(role = Role.Button) {
                            haptics.perform(ClearHaptic.TICK)
                            onToggleLayout()
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (horizontalMode) ClearIcons.ListLines else ClearIcons.Layers,
                        contentDescription = if (horizontalMode) "切换为上下全景" else "切换为左右横滑",
                        tint = c.accentInk,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (horizontalMode) "全景" else "横滑",
                        style = Clear.type.micro,
                        fontWeight = FontWeight.Bold,
                        color = c.accentInk,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 预览场景页签数据项（规范 v2.3.0）。 */
@Immutable
data class PreviewSceneTab(
    val key: String,
    val label: String,
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
)

/** 带 `enabled/total` 计数胶囊的可横滑预览场景页签条（规范 v2.3.0）。 */
@Composable
fun PreviewSceneTabs(
    scenes: List<PreviewSceneTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    if (scenes.isEmpty()) return
    val c = Clear.colors
    val haptics = Clear.haptics
    val gutter = LocalHorizontalGutter.current
    LaunchedEffect(selectedIndex, scenes.size) {
        if (selectedIndex in scenes.indices) {
            try {
                listState.animateScrollToItem(selectedIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 场景列表更新时目标可能已移除，保留当前滚动位置。
            }
        }
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = gutter.coerceAtLeast(PageGutter), vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(scenes, key = { _, item -> item.key }) { idx, scene ->
            val selected = idx == selectedIndex
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clip(Clear.shapes.pill)
                    .background(if (selected) c.accent else c.surface)
                    .then(if (!selected) Modifier.border(0.75.dp, c.line, Clear.shapes.pill) else Modifier)
                    .clickable(role = Role.Tab) {
                        if (!selected) haptics.perform(ClearHaptic.TICK)
                        onSelect(idx)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = scene.label,
                    style = Clear.type.caption,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) c.onAccent else c.text,
                    maxLines = 1,
                )
                if (scene.totalCount > 0) {
                    Text(
                        text = "${scene.enabledCount}/${scene.totalCount}",
                        style = Clear.type.micro,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) c.onAccent.copy(alpha = 0.88f) else c.accentInk,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 通用交互预览舞台外框（外层 G² 20dp `Card` + 标题计数胶囊 + 内层 G² 16dp 舞台视口，规范 v2.3.0）。 */
@Composable
fun PreviewStageFrame(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    activeCount: Int = 0,
    totalCount: Int = 0,
    showBefore: Boolean = false,
    stageBackground: Color? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Clear.colors
    val stageShape = Clear.shapes.small
    val bg = stageBackground ?: c.recessed
    Card(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Clear.type.itemStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = Clear.type.caption,
                        color = if (showBefore) c.onWarnSoft else c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (headerTrailing != null) {
                headerTrailing()
            } else if (totalCount > 0) {
                val pillBg = when {
                    showBefore -> c.warnSoft
                    activeCount > 0 -> c.accentSoft
                    else -> c.muted
                }
                val pillFg = when {
                    showBefore -> c.onWarnSoft
                    activeCount > 0 -> c.accentInk
                    else -> c.textSecondary
                }
                Box(
                    modifier = Modifier
                        .clip(Clear.shapes.pill)
                        .background(pillBg)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (showBefore) "原样" else "$activeCount/$totalCount",
                        style = Clear.type.micro,
                        fontWeight = FontWeight.Bold,
                        color = pillFg,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(stageShape)
                .background(bg)
                .border(1.dp, c.line, stageShape),
            content = content,
        )
    }
}

/**
 * 多场景横滑预览舞台（规范 v2.3.0）：
 * 强制 `beyondViewportPageCount = 0` + `animateContentSize` 彻底避免短屏底部大面积空白黑洞，
 * 并在绘制层提供微缩放与淡化过渡。
 */
@Composable
fun PreviewPagerStage(
    pageCount: Int,
    modifier: Modifier = Modifier,
    pagerState: PagerState = rememberPagerState(pageCount = { pageCount }),
    onPageChanged: ((Int) -> Unit)? = null,
    pageContent: @Composable (Int) -> Unit,
) {
    if (pageCount <= 0) return
    val c = Clear.colors
    val reduce = Clear.reduceMotion
    val currentPage by remember(pagerState) { derivedStateOf { pagerState.currentPage } }
    LaunchedEffect(currentPage) {
        onPageChanged?.invoke(currentPage)
    }
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = tween(if (reduce) 0 else ClearMotion.STANDARD)),
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (!reduce) {
                            val offset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                            val scale = 1f - offset * 0.03f
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - offset * 0.18f
                        }
                    },
            ) {
                pageContent(page)
            }
        }
        if (pageCount > 1) {
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pageCount) { idx ->
                    val selected = idx == currentPage
                    Box(
                        Modifier
                            .size(width = if (selected) 16.dp else 6.dp, height = 5.dp)
                            .clip(CircleShape)
                            .background(if (selected) c.accent else c.textTertiary.copy(alpha = 0.28f)),
                    )
                }
            }
        }
    }
}

/** 可折叠嵌入式紧凑预览卡（规范 v2.3.0，适合嵌套在二级设置页顶部）。 */
@Composable
fun PreviewCompactCard(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    applyGutter: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    CardSurface(
        modifier = modifier,
        applyGutter = applyGutter,
        paddingHorizontal = 14.dp,
        paddingVertical = 10.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (expanded) "收起预览" else "展开预览") {
                    haptics.perform(ClearHaptic.TICK)
                    onExpandedChange(!expanded)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Clear.type.itemStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    text = badge,
                    style = Clear.type.micro,
                    fontWeight = FontWeight.Bold,
                    color = c.accentInk,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.accentSoft)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Icon(
                imageVector = if (expanded) ClearIcons.ChevronUp else ClearIcons.ChevronDown,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(16.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (reduce) fadeIn() else expandVertically() + fadeIn(),
            exit = if (reduce) fadeOut() else shrinkVertically() + fadeOut(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(8.dp))
                ClearDivider(startIndent = 0.dp, endIndent = 0.dp)
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }
}
