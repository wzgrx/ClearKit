package io.github.wzgrx.clearkit.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.LocalBottomSlotManagesInsets
import io.github.wzgrx.clearkit.ui.components.LocalCardFlow
import io.github.wzgrx.clearkit.ui.components.LocalHideSectionLabels
import io.github.wzgrx.clearkit.ui.motion.LocalGlassBackdrop
import io.github.wzgrx.clearkit.ui.motion.rememberGlassAvailable
import io.github.wzgrx.clearkit.ui.theme.Clear

/**
 * 120Hz 虚拟化页面骨架（基于 [LazyColumn]）：替代长页面中的全量 [PageFrame]。
 * - 仅组合与测量视口内可见的区块，避免数十项设置/卡片一次性全量排版导致的滑动掉帧；
 * - 复用 [LocalPageGroundDrawn] 避免重复整屏填充，根页签滑动时自动通知 [LocalScrollBackdropBudget] 节流玻璃底栏取景；
 * - v2.5.0 支持可选 [collapsingHeader] 折叠大标题、[enableGlassBackdrop] / [floatingOverlay] 二级页液态玻璃取景、
 *   [LocalBottomOverlayInset] 外壳停靠栏避让以及 `BottomActions` Insets 防双叠。
 */
@Composable
fun LazyPageFrame(
    title: String,
    subtitle: String,
    back: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    top: (@Composable () -> Unit)? = null,
    bottom: (@Composable () -> Unit)? = null,
    hideSectionLabels: Boolean = false,
    onBack: (() -> Unit)? = null,
    statusBar: Boolean = true,
    bottomInset: Dp? = null,
    listState: LazyListState = rememberLazyListState(),
    bottomExtraPadding: Dp = 24.dp,
    collapsingHeader: Boolean = false,
    enableGlassBackdrop: Boolean = false,
    floatingOverlay: (@Composable BoxScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val backAction: (() -> Unit)? = if (!back) null else onBack ?: LocalNavigator.current.let { nav -> { nav.back() } }
    val tabInset: Dp = bottomInset ?: if (back) 0.dp else LocalTabBarInset.current
    val dockInset: Dp = if (bottomInset == null) LocalBottomOverlayInset.current else 0.dp
    val navBarInset: Dp = if (back && bottom == null && bottomInset == null) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else {
        0.dp
    }
    val scrolled by remember(listState) { derivedStateOf { listState.canScrollBackward } }
    val routeKey = LocalPageRoute.current ?: title
    val collapseRangePx = with(LocalDensity.current) { 56.dp.toPx() }
    val needsLocalBackdrop = enableGlassBackdrop || floatingOverlay != null
    val localBackdrop = if (needsLocalBackdrop) rememberLayerBackdrop() else null
    val localBudget = if (needsLocalBackdrop) remember { ScrollBackdropBudget() } else null
    if (!back) {
        BindTabScrollBackdropBudget(key = "lazy:$routeKey") { listState.isScrollInProgress }
    }
    if (localBudget != null) {
        CompositionLocalProvider(LocalScrollBackdropBudget provides localBudget) {
            BindScrollBackdropBudget(key = "local-lazy:$routeKey", isScrolling = { listState.isScrollInProgress }, onlyWhenTabVisible = false)
        }
    }
    val glassAvailable = rememberGlassAvailable()
    val captureLocal = localBackdrop != null && localBudget != null && glassAvailable && localBudget.backdropAllowed
    val listBottomInset = if (bottom == null) tabInset + navBarInset + dockInset else 0.dp

    Box(Modifier.fillMaxSize().then(if (LocalPageGroundDrawn.current) Modifier else Modifier.background(Clear.colors.ground))) {
        Column(Modifier.fillMaxSize()) {
            if (collapsingHeader) {
                CollapsingPageHeader(
                    title = title,
                    subtitle = subtitle,
                    collapseFraction = {
                        computeCollapseFraction(
                            firstVisibleItemIndex = listState.firstVisibleItemIndex,
                            firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                            collapseRangePx = collapseRangePx,
                        )
                    },
                    onBack = backAction,
                    statusBar = statusBar,
                    actions = actions,
                )
            } else {
                PageHeader(title, subtitle, onBack = backAction, statusBar = statusBar, scrolled = scrolled, actions = actions)
            }
            if (top != null) {
                Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                    top()
                }
            }
            CompositionLocalProvider(LocalHideSectionLabels provides hideSectionLabels) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(if (captureLocal) Modifier.layerBackdrop(localBackdrop) else Modifier)
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .then(if (bottom == null) Modifier.imePadding() else Modifier),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomExtraPadding + listBottomInset),
                    content = content,
                )
            }
            if (bottom != null) {
                val horizontalCutout = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                val bottomMod = when {
                    back && bottomInset == null -> Modifier
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.add(WindowInsets(bottom = dockInset)).union(WindowInsets.ime).union(horizontalCutout),
                        )
                        .consumeWindowInsets(WindowInsets.navigationBars)
                    !back && tabInset > 0.dp -> Modifier
                        .windowInsetsPadding(WindowInsets(bottom = tabInset + dockInset).union(WindowInsets.ime).union(horizontalCutout))
                        .consumeWindowInsets(WindowInsets.navigationBars)
                    else -> Modifier
                        .windowInsetsPadding(WindowInsets(bottom = dockInset).union(WindowInsets.ime).union(horizontalCutout))
                        .consumeWindowInsets(WindowInsets.navigationBars)
                }
                CompositionLocalProvider(
                    LocalBottomSlotManagesInsets provides true,
                    LocalGlassBackdrop provides if (captureLocal) localBackdrop else LocalGlassBackdrop.current,
                ) {
                    Box(bottomMod) { bottom() }
                }
            }
        }
        if (floatingOverlay != null) {
            CompositionLocalProvider(
                LocalGlassBackdrop provides if (captureLocal) localBackdrop else LocalGlassBackdrop.current,
            ) {
                floatingOverlay()
            }
        }
    }
}

/** 在 [LazyPageFrame] 的单个 `item` 内隔离 [CardFlow]，让内部连续的行自动拼成圆角卡片并在末尾收口。 */
@Composable
fun LazyCardGroup(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCardFlow provides remember { CardFlow() }) {
        content()
        CloseCard()
    }
}

/** 面向结构化短内容页的 [LazyPageFrame] 快捷封装：单块放入虚拟化管线，与 [PageFrame] 写法一致。 */
@Composable
fun ScrollPageFrame(
    title: String,
    subtitle: String,
    back: Boolean = true,
    flowKey: Any? = null,
    actions: @Composable RowScope.() -> Unit = {},
    top: (@Composable () -> Unit)? = null,
    bottom: (@Composable () -> Unit)? = null,
    hideSectionLabels: Boolean = false,
    onBack: (() -> Unit)? = null,
    statusBar: Boolean = true,
    bottomInset: Dp? = null,
    content: @Composable () -> Unit,
) {
    LazyPageFrame(
        title = title,
        subtitle = subtitle,
        back = back,
        actions = actions,
        top = top,
        bottom = bottom,
        hideSectionLabels = hideSectionLabels,
        onBack = onBack,
        statusBar = statusBar,
        bottomInset = bottomInset,
    ) {
        item(key = flowKey ?: title, contentType = "clearkit_page_flow") {
            LazyCardGroup { content() }
        }
    }
}
