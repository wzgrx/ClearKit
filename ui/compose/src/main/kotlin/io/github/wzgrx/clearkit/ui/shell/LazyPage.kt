package io.github.wzgrx.clearkit.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.LocalCardFlow
import io.github.wzgrx.clearkit.ui.components.LocalHideSectionLabels
import io.github.wzgrx.clearkit.ui.theme.Clear

/**
 * 120Hz 虚拟化页面骨架（基于 [LazyColumn]）：替代长页面中的全量 [PageFrame]。
 * - 仅组合与测量视口内可见的区块，避免数十项设置/卡片一次性全量排版导致的滑动掉帧；
 * - 复用 [LocalPageGroundDrawn] 避免重复整屏填充，根页签滑动时自动通知 [LocalScrollBackdropBudget] 节流玻璃底栏取景；
 * - v2.2.0 升级沉浸式底部导航栏留白（不再硬切滚动内容）与 `imePadding()` 软键盘避让；
 * - 每一段需要自动拼圆角卡片的列表项，用 [LazyCardGroup] 包裹即可无缝复用 `SectionLabel / SwitchRow / NavRow / CloseCard`。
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
    content: LazyListScope.() -> Unit,
) {
    val backAction: (() -> Unit)? = if (!back) null else onBack ?: LocalNavigator.current.let { nav -> { nav.back() } }
    val tabInset: Dp = bottomInset ?: if (back) 0.dp else LocalTabBarInset.current
    val navBarInset: Dp = if (back && bottom == null && bottomInset == null) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else {
        0.dp
    }
    val scrolled by remember(listState) { derivedStateOf { listState.canScrollBackward } }
    val routeKey = LocalPageRoute.current ?: title
    if (!back) {
        BindTabScrollBackdropBudget(key = "lazy:$routeKey") { listState.isScrollInProgress }
    }
    Column(Modifier.fillMaxSize().then(if (LocalPageGroundDrawn.current) Modifier else Modifier.background(Clear.colors.ground))) {
        PageHeader(title, subtitle, onBack = backAction, statusBar = statusBar, scrolled = scrolled, actions = actions)
        top?.invoke()
        CompositionLocalProvider(LocalHideSectionLabels provides hideSectionLabels) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(if (bottom == null) Modifier.imePadding() else Modifier),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomExtraPadding + tabInset + navBarInset),
                content = content,
            )
        }
        if (bottom != null) {
            when {
                back && bottomInset == null -> Box(Modifier.navigationBarsPadding().imePadding()) { bottom() }
                !back && tabInset > 0.dp -> Box(Modifier.padding(bottom = tabInset).imePadding()) { bottom() }
                else -> Box(Modifier.imePadding()) { bottom() }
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
