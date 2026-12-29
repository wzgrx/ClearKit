package io.github.wzgrx.clearkit.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.motion.liquidGlass
import io.github.wzgrx.clearkit.ui.theme.Clear
import kotlin.math.abs
import kotlin.math.roundToInt

/** 窗口宽度分级（遵循 Material / Android 折叠屏与平板断点）。 */
@Immutable
enum class ClearWindowSizeClass {
    /** 手机竖屏（< 600dp）：单栏 + 悬浮玻璃底栏。 */
    COMPACT,
    /** 折叠屏展开 / 小平板（600dp..839dp）：左侧玻璃导航轨 + 居中限宽内容。 */
    MEDIUM,
    /** 大屏平板 / 横屏桌面（>= 840dp）：左侧玻璃导航轨 + 支持主副双栏。 */
    EXPANDED,
}

/** 根据可用宽度（dp）计算窗口分级（纯函数，可 JVM 单测）。 */
fun clearWindowSizeClass(widthDp: Int): ClearWindowSizeClass = when {
    widthDp >= 840 -> ClearWindowSizeClass.EXPANDED
    widthDp >= 600 -> ClearWindowSizeClass.MEDIUM
    else -> ClearWindowSizeClass.COMPACT
}

val LocalWindowSizeClass = staticCompositionLocalOf { ClearWindowSizeClass.COMPACT }

/**
 * 折叠屏物理铰链与姿态信息（v2.5.0，零外部重依赖注入点）：
 * 消费方可在 Activity 层采集 `androidx.window` `FoldingFeature` 后通过 [LocalFoldingPosture] 注入，
 * [AdaptiveTwoPane] 与 [AdaptiveListDetail] 会自动避让物理折痕，防止卡片与文字压在铰链缝隙上。
 */
@Immutable
data class ClearFoldPosture(
    /** 物理铰链在当前窗口坐标系内的像素矩形；无折叠或平展无折痕时为 null。 */
    val hingeBoundsPx: Rect? = null,
    /** 铰链是否将屏幕分隔为两个逻辑区域（双屏或半折叠阻断态）。 */
    val isSeparating: Boolean = false,
    /** 是否处于横向折痕的 Tabletop（桌面半折叠）姿态。 */
    val isTabletop: Boolean = false,
)

val LocalFoldingPosture = compositionLocalOf { ClearFoldPosture() }

/** 折叠屏双栏分割计算结果（纯逻辑，可 JVM 单测）。 */
internal data class TwoPaneSplitPx(
    val primaryWidthPx: Float,
    val gapPx: Float,
    val secondaryWidthPx: Float,
    val usedHingeAvoidance: Boolean,
)

internal fun resolveTwoPaneSplitPx(
    containerWidthPx: Float,
    primaryWeight: Float,
    defaultGapPx: Float,
    posture: ClearFoldPosture,
    containerWindowLeftPx: Float = 0f,
    isRtl: Boolean = false,
): TwoPaneSplitPx {
    val total = containerWidthPx.coerceAtLeast(1f)
    val safeDefaultGap = defaultGapPx.coerceIn(0f, total)
    val hinge = posture.hingeBoundsPx
    if (posture.isSeparating && !posture.isTabletop && hinge != null) {
        val localLeft = hinge.left - containerWindowLeftPx
        val localRight = hinge.right - containerWindowLeftPx
        if (localLeft > 0f && localRight < total && localRight >= localLeft) {
            val gap = maxOf(localRight - localLeft, safeDefaultGap).coerceAtMost(total)
            val center = (localLeft + localRight) / 2f
            val physicalLeft = (center - gap / 2f).coerceIn(0f, (total - gap).coerceAtLeast(0f))
            val physicalRight = (total - physicalLeft - gap).coerceAtLeast(0f)
            if (physicalLeft >= total * 0.22f && physicalRight >= total * 0.22f) {
                val primary = if (isRtl) physicalRight else physicalLeft
                val secondary = if (isRtl) physicalLeft else physicalRight
                return TwoPaneSplitPx(
                    primaryWidthPx = primary,
                    gapPx = gap,
                    secondaryWidthPx = secondary,
                    usedHingeAvoidance = true,
                )
            }
        }
    }
    val w1 = primaryWeight.coerceIn(0.25f, 0.75f)
    val usable = (total - safeDefaultGap).coerceAtLeast(0f)
    val leftW = usable * w1
    return TwoPaneSplitPx(
        primaryWidthPx = leftW,
        gapPx = safeDefaultGap,
        secondaryWidthPx = (usable - leftW).coerceAtLeast(0f),
        usedHingeAvoidance = false,
    )
}

/** 详情页 LRU 键表的可保存序列化器，确保配置重建后继续严格执行 16 项淘汰上限。 */
internal val DetailStateKeyLruSaver = listSaver<LinkedHashSet<String>, String>(
    save = { it.toList() },
    restore = { LinkedHashSet(it) },
)

/** 维护详情页保存状态的有界 LRU 键表，超限时返回需要从 `SaveableStateHolder` 淘汰的旧键列表。 */
internal fun recordDetailStateKey(
    recentKeys: LinkedHashSet<String>,
    stateKey: String,
    maxEntries: Int = 16,
): List<String> {
    recentKeys.remove(stateKey)
    recentKeys.add(stateKey)
    val evicted = ArrayList<String>()
    val cap = maxEntries.coerceAtLeast(1)
    while (recentKeys.size > cap) {
        val oldest = recentKeys.first()
        recentKeys.remove(oldest)
        evicted += oldest
    }
    return evicted
}

/**
 * 大屏侧边液态玻璃导航轨（折叠屏展开 / 平板自动替换底部 `GlassTabBar`，v2.5.0）：
 * 支持实时液态玻璃取景与 120Hz 纵向弹簧滑块指示器（零重组绘制层位移，尊重 `reduceMotion`）。
 */
@Composable
fun GlassNavRail(
    tabs: List<ShellTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val clamped = selected.coerceIn(0, tabs.lastIndex)
    val c = Clear.colors
    val haptics = Clear.haptics
    val reduce = Clear.reduceMotion
    val motion = Clear.motion
    val itemShape = Clear.shapes.small
    val indicator = remember { Animatable(clamped.toFloat()) }
    LaunchedEffect(clamped, reduce) {
        if (reduce) indicator.snapTo(clamped.toFloat())
        else indicator.animateTo(clamped.toFloat(), motion.fastSpatial)
    }

    val itemHeight = 60.dp
    val itemGap = 8.dp
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    LaunchedEffect(clamped, tabs.size) {
        val stepPx = with(density) { (itemHeight + itemGap).toPx() }
        val itemTop = (clamped * stepPx).roundToInt()
        val itemBottom = itemTop + with(density) { itemHeight.toPx() }.roundToInt()
        val viewport = scrollState.viewportSize
        if (viewport > 0) {
            val targetScroll = when {
                itemTop < scrollState.value -> itemTop
                itemBottom > scrollState.value + viewport -> itemBottom - viewport
                else -> scrollState.value
            }
            if (targetScroll != scrollState.value) {
                if (reduce) scrollState.scrollTo(targetScroll) else scrollState.animateScrollTo(targetScroll)
            }
        }
    }

    Box(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
            .width(80.dp)
            .fillMaxHeight()
            .liquidGlass(Clear.shapes.hero, surfaceAlpha = if (c.isDark) 0.62f else 0.76f)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState),
        ) {
            // 纵向弹簧滑块：与 GlassTabBar 水滴同源，仅在 graphicsLayer 阶段读动画值
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .graphicsLayer {
                        val stepPx = (itemHeight + itemGap).toPx()
                        translationY = indicator.value * stepPx
                        val v = abs(indicator.velocity)
                        if (!reduce && v > 0.01f) {
                            scaleY = 1f + (v * 0.025f).coerceAtMost(0.18f)
                            scaleX = 1f - (v * 0.01f).coerceAtMost(0.08f)
                        }
                    }
                    .clip(itemShape)
                    .background(c.accentSoft.copy(alpha = if (c.isDark) 0.90f else 0.96f)),
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(itemGap),
            ) {
                tabs.forEachIndexed { i, tab ->
                    val on = i == clamped
                    val tint = if (on) c.accentInk else c.textSecondary
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight)
                            .clip(itemShape)
                            .selectable(selected = on, role = Role.Tab) {
                                if (!on) haptics.perform(ClearHaptic.TICK)
                                onSelect(i)
                            }
                            .padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        Text(
                            text = tab.label,
                            style = Clear.type.micro,
                            color = tint,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 自适应双栏容器（v2.5.0 接入 [LocalFoldingPosture] 铰链避让）：
 * - 在 [ClearWindowSizeClass.EXPANDED]（或容器宽度 >= [twoPaneBreakpoint]）下左右并排渲染主栏与副栏；
 * - 存在折叠屏分隔铰链时自动按铰链边界切分左右宽度，绝不将内容压在折痕上；
 * - 在手机 / 紧凑宽度下自动回落为只渲染 [primary]。
 */
@Composable
fun AdaptiveTwoPane(
    primary: @Composable () -> Unit,
    secondary: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    primaryWeight: Float = 0.44f,
    twoPaneBreakpoint: Dp = 760.dp,
    maxContentWidth: Dp = 1120.dp,
) {
    val posture = LocalFoldingPosture.current
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var rowWindowLeftPx by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= twoPaneBreakpoint || (posture.isSeparating && !posture.isTabletop && maxWidth >= 560.dp)
        if (wide) {
            val effectiveMaxW = maxWidth.coerceAtMost(maxContentWidth)
            val containerPx = with(density) { (effectiveMaxW - 16.dp).coerceAtLeast(1.dp).toPx() }
            val split = resolveTwoPaneSplitPx(
                containerWidthPx = containerPx,
                primaryWeight = primaryWeight,
                defaultGapPx = with(density) { 8.dp.toPx() },
                posture = posture,
                containerWindowLeftPx = rowWindowLeftPx,
                isRtl = isRtl,
            )
            if (split.usedHingeAvoidance) {
                val leftDp = with(density) { split.primaryWidthPx.toDp() }
                val gapDp = with(density) { split.gapPx.toDp() }
                val rightDp = with(density) { split.secondaryWidthPx.toDp() }
                Row(
                    Modifier
                        .widthIn(max = maxContentWidth)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .onGloballyPositioned { rowWindowLeftPx = it.positionInWindow().x },
                ) {
                    Box(Modifier.width(leftDp)) { primary() }
                    Spacer(Modifier.width(gapDp))
                    Box(Modifier.width(rightDp)) { secondary() }
                }
            } else {
                val w1 = primaryWeight.coerceIn(0.25f, 0.75f)
                Row(
                    Modifier
                        .widthIn(max = maxContentWidth)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .onGloballyPositioned { rowWindowLeftPx = it.positionInWindow().x },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(w1)) { primary() }
                    Box(Modifier.weight(1f - w1)) { secondary() }
                }
            }
        } else {
            Box(Modifier.fillMaxWidth()) { primary() }
        }
    }
}

/** 列表-详情自适应双栏布局规则（纯函数，便于 JVM 单测）。 */
object AdaptiveListDetailRules {
    const val MIN_WIDTH_DP = 600

    fun isWide(widthDp: Int, minWidthDp: Int = MIN_WIDTH_DP): Boolean = widthDp >= minWidthDp

    /** 600..839dp 折叠屏展开态给左栏 45%；>=840dp 大平板给左栏 38% 留更多空间给右栏详情。 */
    fun listFraction(widthDp: Int): Float = if (widthDp < 840) 0.45f else 0.38f
}

/**
 * 列表 + 详情自适应双栏状态接力容器（v2.5.0）：
 * - 窗口宽 >= [minTwoPaneWidthDp]（或存在分隔态垂直铰链）时左右并排，点击条目在右栏展示并按 key 独立保存滚动状态；
 * - 返回键优先关闭右栏详情（与手机二级页返回直觉完全一致）；
 * - 窗口从宽变窄（折叠屏合盖、分屏缩小）且右栏开着时，自动将当前选中键通过 [openFull] 接力压入导航栈，绝不丢状态。
 */
@Composable
fun AdaptiveListDetail(
    id: String,
    list: @Composable (select: (String) -> Unit) -> Unit,
    detail: @Composable (key: String, close: () -> Unit) -> Unit,
    openFull: (String) -> Unit,
    modifier: Modifier = Modifier,
    emptyHint: String = "从左侧选择一项查看详情",
    emptyContent: (@Composable () -> Unit)? = null,
    minTwoPaneWidthDp: Int = AdaptiveListDetailRules.MIN_WIDTH_DP,
) {
    val c = Clear.colors
    val reduce = Clear.reduceMotion
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val posture = LocalFoldingPosture.current
    val tabVisible = LocalTabVisible.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var selected by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val holder = rememberSaveableStateHolder()
    // 与 holder 同作用域持久化保存 LRU 键表，避免配置重建或 id 切换后旧状态永久绕过 16 项淘汰上限
    val recentKeys = rememberSaveable(saver = DetailStateKeyLruSaver) { LinkedHashSet<String>() }
    var rowWindowLeftPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(id, selected) {
        val key = selected ?: return@LaunchedEffect
        val evicted = recordDetailStateKey(recentKeys, "$id:$key", maxEntries = 16)
        evicted.forEach { holder.removeState(it) }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthDp = maxWidth.value.toInt().let { if (it > 0) it else 360 }
        val wide = AdaptiveListDetailRules.isWide(widthDp, minTwoPaneWidthDp) ||
            (posture.isSeparating && !posture.isTabletop && widthDp >= 560)
        val listFraction = AdaptiveListDetailRules.listFraction(widthDp)

        if (!wide) {
            LaunchedEffect(selected) {
                selected?.let { key ->
                    selected = null
                    openFull(key)
                }
            }
        }

        BackHandler(
            enabled = tabVisible && lifecycleState == Lifecycle.State.RESUMED && wide && selected != null,
        ) {
            selected = null
        }

        val containerPx = with(density) { maxWidth.toPx() }
        val split = resolveTwoPaneSplitPx(
            containerWidthPx = containerPx,
            primaryWeight = listFraction,
            defaultGapPx = with(density) { 1.dp.toPx() },
            posture = posture,
            containerWindowLeftPx = rowWindowLeftPx,
            isRtl = isRtl,
        )
        Row(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { rowWindowLeftPx = it.positionInWindow().x },
        ) {
            val leftModifier = when {
                !wide -> Modifier.weight(1f).fillMaxHeight()
                split.usedHingeAvoidance -> Modifier.width(with(density) { split.primaryWidthPx.toDp() }).fillMaxHeight()
                else -> Modifier.weight(listFraction).fillMaxHeight()
            }
            Box(leftModifier) {
                list(if (wide) { key: String -> selected = key } else openFull)
            }
            if (wide) {
                if (split.usedHingeAvoidance) {
                    Spacer(Modifier.width(with(density) { split.gapPx.toDp() }))
                } else {
                    Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                }
                val rightModifier = if (split.usedHingeAvoidance) {
                    Modifier.width(with(density) { split.secondaryWidthPx.toDp() }).fillMaxHeight().background(c.ground)
                } else {
                    Modifier.weight(1f - listFraction).fillMaxHeight().background(c.ground)
                }
                Box(rightModifier) {
                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = {
                            if (reduce) {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            } else {
                                fadeIn(tween(ClearMotion.HEADER, delayMillis = 40)) togetherWith fadeOut(tween(ClearMotion.FAST))
                            }
                        },
                        label = "adaptiveDetailPane",
                    ) { key ->
                        if (key == null) {
                            if (emptyContent != null) {
                                emptyContent()
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = emptyHint,
                                        style = Clear.type.body,
                                        color = c.textSecondary,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            }
                        } else {
                            holder.SaveableStateProvider("$id:$key") {
                                detail(key) { selected = null }
                            }
                        }
                    }
                }
            }
        }
    }
}
