package io.github.wzgrx.clearkit.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.Space
import kotlinx.coroutines.delay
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

private fun heroLiveDotColor(hero: Color, onHero: Color): Color =
    if (hero.luminance() > 0.45f) Color(0xFF0A5C36) else if (onHero.luminance() > 0.5f) Color(0xFF86EFAC) else onHero

private fun heroHighlightStatColor(hero: Color, onHero: Color): Color =
    if (hero.luminance() > 0.45f) Color(0xFF0B5D36) else Color(0xFFFDE68A)

/**
 * 首页多卡横向轮播状态卡（规范 v1 扩展）：
 * - 统一采用强调色渐变底 + 顶部微光 + 细描边，内置状态光点、胶囊指示条与自动轮播暂停控制；
 * - 严格尊重 [Clear.reduceMotion] 与字体缩放；搭配 [HeroBentoTile] / [HeroStatStrip] / [HeroBadge] / [HeroActionPill] 使用。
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
    val pager = rememberPagerState(pageCount = { pages.size })
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    var autoPaused by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.32f)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val cardHeight = baseHeight * fontScale

    LaunchedEffect(windowFocused, reduceMotion, autoPaused, dragging, pager.isScrollInProgress, pager.currentPage, pages.size, autoRotateMillis) {
        if (windowFocused && pages.size > 1 && autoRotateMillis > 0L && !reduceMotion && !autoPaused && !dragging && !pager.isScrollInProgress) {
            delay(autoRotateMillis)
            if (windowFocused && !pager.isScrollInProgress) {
                pager.animateScrollToPage((pager.currentPage + 1) % pages.size)
            }
        }
    }

    fun jumpTo(index: Int) {
        scope.launch {
            val target = index.coerceIn(0, pages.lastIndex)
            if (reduceMotion) pager.scrollToPage(target)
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
    val liveDot = heroLiveDotColor(c.hero, c.onHero)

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
                .height(cardHeight),
        ) { idx ->
            val page = pages[idx]
            val shape = Clear.shapes.hero
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(cardBrush)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(glowColor, Color.Transparent),
                                center = Offset(size.width * 0.90f, size.height * 0.10f),
                                radius = size.width * 0.56f,
                            ),
                            radius = size.width * 0.56f,
                            center = Offset(size.width * 0.90f, size.height * 0.10f),
                        )
                    }
                    .border(1.dp, rimColor, shape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        page.badge?.let {
                            HeroBadge(it)
                            Spacer(Modifier.width(6.dp))
                        }
                        if (page.action != null && page.onAction != null) {
                            HeroActionPill(page.action, page.onAction)
                        }
                    }
                    page.content(this, ::jumpTo)
                }
            }
        }

        if (pages.size > 1) {
            val active = pager.currentPage.coerceIn(0, pages.lastIndex)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${active + 1} / ${pages.size} · ${pages[active].title}",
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
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    pages.forEachIndexed { idx, p ->
                        val selected = active == idx
                        val pillWidth by animateDpAsState(
                            targetValue = if (selected) 20.dp else 6.dp,
                            animationSpec = tween(durationMillis = if (reduceMotion) 0 else 220),
                            label = "clearHeroDotWidth",
                        )
                        Box(
                            modifier = Modifier
                                .height(18.dp)
                                .semantics { contentDescription = "切换到 ${idx + 1}/${pages.size} ${p.title}" }
                                .clip(CircleShape)
                                .clickable(role = Role.Tab) {
                                    if (!selected) haptics.perform(ClearHaptic.TICK)
                                    jumpTo(idx)
                                }
                                .padding(horizontal = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(pillWidth)
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) c.accent else c.textTertiary.copy(alpha = 0.28f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 轮播状态卡里的毛玻璃数据格（Bento Tile）。 */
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
            if (onClick != null) {
                Text("›", color = c.onHeroSecondary.copy(alpha = 0.65f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = c.onHero,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = unit,
                    color = c.onHeroSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 1.dp),
                )
            }
        }
        Text(
            text = detail,
            color = c.onHeroSecondary.copy(alpha = 0.90f),
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 轮播状态卡里的宽幅指标条。 */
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                color = c.onHero,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stat,
                color = heroHighlightStatColor(c.hero, c.onHero),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = detail,
            color = c.onHeroSecondary,
            fontSize = 10.sp,
            maxLines = 1,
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
            fontSize = 10.sp,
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
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
