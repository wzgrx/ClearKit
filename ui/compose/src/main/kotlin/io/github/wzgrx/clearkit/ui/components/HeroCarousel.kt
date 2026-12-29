package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.Space
import io.github.wzgrx.clearkit.ui.theme.bestOnColor
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** [HeroCarousel] 的单页声明。 */
@Immutable
data class HeroCarouselPage(
    val title: String,
    val badge: String? = null,
    val action: String? = null,
    val onAction: (() -> Unit)? = null,
    val content: @Composable ColumnScope.(jumpTo: (Int) -> Unit) -> Unit,
)

private val HERO_TILE_RADIUS = 13.dp

private val HERO_HIGHLIGHT_LIGHT = Color(0xFFFDE68A)
private val HERO_HIGHLIGHT_DARK = Color(0xFF0B5D36)

internal fun heroHighlightStatColor(hero: Color): Color {
    val lightRatio = contrastRatio(HERO_HIGHLIGHT_LIGHT, hero)
    val darkRatio = contrastRatio(HERO_HIGHLIGHT_DARK, hero)
    val preferred = if (lightRatio >= darkRatio) HERO_HIGHLIGHT_LIGHT else HERO_HIGHLIGHT_DARK
    return if (maxOf(lightRatio, darkRatio) >= 4.5) preferred else bestOnColor(hero)
}

/**
 * 首页多卡横向轮播状态卡（规范 v1 扩展）：
 * - 统一采用强调色渐变底 + 顶部微光 + 细描边，内置状态光点、胶囊指示条与自动轮播暂停控制；
 * - 严格尊重 [Clear.reduceMotion]、[Clear.lowPower] 与字体缩放；搭配 [HeroBentoTile] / [HeroStatStrip] / [HeroBadge] / [HeroActionPill] 使用。
 */
@Composable
fun HeroCarousel(
    pages: List<HeroCarouselPage>,
    modifier: Modifier = Modifier,
    liveOk: Boolean = true,
    baseHeight: Dp = 256.dp,
    autoRotateMillis: Long = 6_000L,
) {
    if (pages.isEmpty()) return
    CloseCard()
    val c = Clear.colors
    val reduceMotion = Clear.reduceMotion
    val lowPower = Clear.lowPower
    val pager = rememberPagerState(pageCount = { pages.size })
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    var autoPaused by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val cardHeight = baseHeight * fontScale
    val latestReduceMotion by rememberUpdatedState(reduceMotion)
    val latestPageCount by rememberUpdatedState(pages.size)

    // 缩页后，布局重测前仍可能收到旧页码。
    LaunchedEffect(pages.size) {
        if (pager.currentPage > pages.lastIndex) {
            pager.scrollToPage(pages.lastIndex.coerceAtLeast(0))
        }
    }

    // 仅以配置与拖拽状态为键，避免 animateScrollToPage 自身推进 currentPage / isScrollInProgress 时自取消动画
    LaunchedEffect(windowFocused, reduceMotion, lowPower, autoPaused, dragging, pages.size, autoRotateMillis) {
        if (!windowFocused || pages.size <= 1 || autoRotateMillis <= 0L || reduceMotion || lowPower || autoPaused || dragging) {
            return@LaunchedEffect
        }
        while (true) {
            snapshotFlow { pager.isScrollInProgress }.first { !it }
            delay(autoRotateMillis)
            if (windowFocused && !dragging && !pager.isScrollInProgress && latestPageCount > 1) {
                pager.animateScrollToPage((pager.currentPage + 1) % latestPageCount)
            }
        }
    }

    fun jumpTo(index: Int) {
        scope.launch {
            val maxIdx = (latestPageCount - 1).coerceAtLeast(0)
            val target = index.coerceIn(0, maxIdx)
            if (latestReduceMotion) pager.scrollToPage(target)
            else pager.animateScrollToPage(target)
        }
    }

    val cardBrush = remember(c.hero) {
        Brush.linearGradient(
            colors = listOf(
                c.hero,
                c.hero.copy(alpha = 0.94f),
                Color(
                    red = (c.hero.red * 0.82f).coerceIn(0f, 1f),
                    green = (c.hero.green * 0.94f).coerceIn(0f, 1f),
                    blue = (c.hero.blue * 1.10f).coerceIn(0f, 1f),
                    alpha = 1f,
                ),
            ),
        )
    }
    val glowColor = remember(c.onHero) { c.onHero.copy(alpha = 0.14f) }
    val rimColor = remember(c.onHero) { c.onHero.copy(alpha = 0.18f) }
    val liveDot = c.heroLiveDotColor

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = LocalHorizontalGutter.current)
            .padding(bottom = Space.card),
    ) {
        HorizontalPager(
            state = pager,
            pageSpacing = 12.dp,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = cardHeight),
        ) { idx ->
            val page = pages.getOrNull(idx) ?: return@HorizontalPager
            val shape = Clear.shapes.hero
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = cardHeight)
                    .clip(shape)
                    .background(cardBrush)
                    .drawWithCache {
                        val glowCenter = Offset(size.width * 0.90f, size.height * 0.10f)
                        val glowRadius = (size.width * 0.56f).coerceAtLeast(1f)
                        val radialBrush = Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            center = glowCenter,
                            radius = glowRadius,
                        )
                        onDrawBehind {
                            drawCircle(
                                brush = radialBrush,
                                radius = glowRadius,
                                center = glowCenter,
                            )
                        }
                    }
                    .border(1.dp, rimColor, shape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AdaptivePairLayout(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalGap = 8.dp,
                        verticalGap = 4.dp,
                        justifyEnd = true,
                        primary = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (liveOk) liveDot else c.onHeroSecondary.copy(alpha = 0.55f)),
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = page.title,
                                    color = c.onHero,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        secondary = {
                            if (page.badge != null || (page.action != null && page.onAction != null)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    page.badge?.let { HeroBadge(it) }
                                    if (page.action != null && page.onAction != null) {
                                        HeroActionPill(page.action, page.onAction)
                                    }
                                }
                            }
                        },
                    )
                    page.content(this, ::jumpTo)
                }
            }
        }

        if (pages.size > 1) {
            val active by remember(pager, pages.size) {
                derivedStateOf { pager.currentPage.coerceIn(0, pages.lastIndex.coerceAtLeast(0)) }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${active + 1} / ${pages.size} · ${pages.getOrNull(active)?.title.orEmpty()}",
                    color = c.textTertiary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                val haptics = Clear.haptics
                if (!reduceMotion && autoRotateMillis > 0L) {
                    Box(
                        modifier = Modifier
                            .semantics { contentDescription = if (autoPaused) "恢复首页轮播" else "暂停首页轮播" }
                            .clip(CircleShape)
                            .background(if (autoPaused) c.muted else c.accentSoft)
                            .clickable(role = Role.Button) {
                                haptics.perform(ClearHaptic.TICK)
                                autoPaused = !autoPaused
                            }
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (autoPaused) "已暂停" else "轮播中",
                            color = if (autoPaused) c.textTertiary else c.accentInk,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                val activeDotColor = c.accent
                val idleDotColor = c.textTertiary.copy(alpha = 0.28f)
                Row(
                    modifier = Modifier.selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    pages.forEachIndexed { idx, page ->
                        val isSelected = idx == active
                        val dotWidth by animateDpAsState(
                            targetValue = if (isSelected) 20.dp else 6.dp,
                            animationSpec = tween(durationMillis = if (reduceMotion) 0 else ClearMotion.INDICATOR),
                            label = "clearHeroDotWidth",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (isSelected) activeDotColor else idleDotColor,
                            animationSpec = tween(durationMillis = if (reduceMotion) 0 else ClearMotion.INDICATOR),
                            label = "clearHeroDotColor",
                        )
                        Box(
                            modifier = Modifier
                                .heightIn(min = 24.dp)
                                .semantics { contentDescription = "第 ${idx + 1} 页，${page.title}" }
                                .selectable(
                                    selected = isSelected,
                                    role = Role.Tab,
                                    onClick = {
                                        if (!isSelected) haptics.perform(ClearHaptic.TICK)
                                        jumpTo(idx)
                                    },
                                )
                                .padding(horizontal = 3.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(dotWidth)
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 轮播状态卡里的毛玻璃数据格（Bento Tile，CK28-07 自适应排版）。 */
@Composable
fun HeroBentoTile(
    label: String,
    value: String,
    unit: String,
    detail: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val shape = Clear.shapes.rounded(HERO_TILE_RADIUS)
    Column(
        modifier = modifier
            .clip(shape)
            .background(c.onHero.copy(alpha = 0.09f))
            .border(0.75.dp, c.onHero.copy(alpha = 0.14f), shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                color = c.onHeroSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onClick != null) {
                Spacer(Modifier.width(4.dp))
                Text("›", color = c.onHeroSecondary.copy(alpha = 0.65f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (unit.isNotEmpty()) {
            AdaptivePairLayout(
                modifier = Modifier.fillMaxWidth(),
                horizontalGap = 4.dp,
                verticalGap = 1.dp,
                justifyEnd = false,
                alignBottom = true,
                primary = {
                    Text(
                        text = value,
                        color = c.onHero,
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                secondary = {
                    Text(
                        text = unit,
                        color = c.onHeroSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 1.dp),
                    )
                },
            )
        } else {
            Text(
                text = value,
                color = c.onHero,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = detail,
            color = c.onHeroSecondary.copy(alpha = 0.90f),
            fontSize = 11.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 轮播状态卡里的宽幅指标条（CK28-07 自适应排版）。 */
@Composable
fun HeroStatStrip(
    title: String,
    stat: String,
    detail: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val shape = Clear.shapes.rounded(HERO_TILE_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.onHero.copy(alpha = 0.09f))
            .border(0.75.dp, c.onHero.copy(alpha = 0.14f), shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        AdaptivePairLayout(
            modifier = Modifier.fillMaxWidth(),
            horizontalGap = 8.dp,
            verticalGap = 2.dp,
            justifyEnd = true,
            primary = {
                Text(
                    text = title,
                    color = c.onHero,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            secondary = {
                Text(
                    text = stat,
                    color = heroHighlightStatColor(c.hero),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = detail,
            color = c.onHeroSecondary,
            fontSize = 11.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 状态卡浅底小徽章。 */
@Composable
fun HeroBadge(label: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Clear.colors.onHero.copy(alpha = 0.13f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = Clear.colors.onHero,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 状态卡右侧动作胶囊按钮。 */
@Composable
fun HeroActionPill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Clear.colors.onHero.copy(alpha = 0.18f))
            .border(0.75.dp, Clear.colors.onHero.copy(alpha = 0.24f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            text = "$label ›",
            color = Clear.colors.onHero,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 轮播状态卡内的排行进度条砖（v2.5.0）：
 * 默认消费 [Clear.colors.heroLiveDotColor] 绘制底部胶囊进度条（在 `drawBehind` 阶段完成零重测），
 * 可选序号徽章 [rankBadge] 与右侧箭头，适用于拦截榜/活跃目标排行展示。
 */
@Composable
fun ClearHeroRankTile(
    title: String,
    valueText: String,
    progress: Float,
    modifier: Modifier = Modifier,
    rankBadge: String? = null,
    showChevron: Boolean = true,
    barColor: Color = Clear.colors.heroLiveDotColor,
    onClick: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val shape = Clear.shapes.rounded(HERO_TILE_RADIUS)
    val clamped = progress.coerceIn(0f, 1f)
    val trackColor = c.onHero.copy(alpha = 0.14f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.onHero.copy(alpha = 0.09f))
            .border(0.75.dp, c.onHero.copy(alpha = 0.14f), shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    if (!rankBadge.isNullOrBlank()) append("$rankBadge ")
                    append("$title，$valueText")
                }
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!rankBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.onHero.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = rankBadge,
                        color = c.onHero,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = title,
                color = c.onHero,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                color = c.onHero,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            if (showChevron && onClick != null) {
                Text("›", color = c.onHeroSecondary.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .drawBehind {
                    val cr = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(color = trackColor, cornerRadius = cr)
                    val safe = if (clamped.isFinite()) clamped.coerceIn(0f, 1f) else 0f
                    if (safe > 0f) {
                        val barW = (size.width * safe).coerceIn(size.height.coerceAtMost(size.width), size.width)
                        val startX = if (layoutDirection == LayoutDirection.Rtl) size.width - barW else 0f
                        drawRoundRect(color = barColor, topLeft = Offset(startX, 0f), size = Size(barW, size.height), cornerRadius = cr)
                    }
                },
        )
    }
}

/**
 * 轮播状态卡内的紧凑双/三列占比砖（v2.5.0）：
 * 供 `HeroCarousel` 多列网格展示各模块或目标占比，采用 G² `HERO_TILE_RADIUS` 圆角与绘制期胶囊进度条。
 */
@Composable
fun ClearHeroBarTile(
    label: String,
    valueText: String,
    ratio: Float,
    modifier: Modifier = Modifier,
    detail: String? = null,
    barColor: Color = Clear.colors.heroLiveDotColor,
    onClick: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val shape = Clear.shapes.rounded(HERO_TILE_RADIUS)
    val clamped = if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 0f
    val trackColor = c.onHero.copy(alpha = 0.14f)
    Column(
        modifier = modifier
            .clip(shape)
            .background(c.onHero.copy(alpha = 0.09f))
            .border(0.75.dp, c.onHero.copy(alpha = 0.14f), shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    append("$label，$valueText")
                    if (!detail.isNullOrBlank()) append("，$detail")
                }
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                color = c.onHeroSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = valueText,
                color = c.onHero,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .drawBehind {
                    val cr = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(color = trackColor, cornerRadius = cr)
                    val safe = if (clamped.isFinite()) clamped.coerceIn(0f, 1f) else 0f
                    if (safe > 0f) {
                        val barW = (size.width * safe).coerceIn(size.height.coerceAtMost(size.width), size.width)
                        val startX = if (layoutDirection == LayoutDirection.Rtl) size.width - barW else 0f
                        drawRoundRect(color = barColor, topLeft = Offset(startX, 0f), size = Size(barW, size.height), cornerRadius = cr)
                    }
                },
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                color = c.onHeroSecondary.copy(alpha = 0.88f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
