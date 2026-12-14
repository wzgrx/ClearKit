package io.github.clearkit.starter.app.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.clearkit.starter.app.ui.components.LocalDiagramKeys
import io.github.clearkit.starter.app.ui.components.PreviewMode
import io.github.clearkit.starter.app.ui.components.PreviewModeSwitch
import io.github.clearkit.starter.app.ui.pages.Pages
import io.github.clearkit.starter.app.ui.pages.needsOnboarding
import io.github.clearkit.starter.model.preview.PagePreviews
import io.github.wzgrx.clearkit.ui.components.ClearToastState
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.rememberClearToastState
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.ClearShell
import io.github.wzgrx.clearkit.ui.shell.ClearShellController
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.shell.rememberClearShellController

private val StarterTabs = listOf(
    ShellTab("home", "首页", ClearIcons.Home),
    ShellTab("features", "功能", ClearIcons.Grid),
    ShellTab("mine", "我的", ClearIcons.Person),
)

/**
 * App 外壳：直接委托 ClearKit v2.6 `ClearShell`（120Hz `PageStack`、预测返回、平板侧边导航轨、
 * `ClearShellController` 深链直驱与 `ClearToastState` 统一轻提示）。
 * [entry] 不为空时是从【宿主】、通知打开的单页：只显示那一页，返回即 [onExit]。
 */
@Composable
fun AppShell(
    entry: String = "",
    onExit: (() -> Unit)? = null,
    controller: ClearShellController = rememberClearShellController(),
    toastState: ClearToastState = rememberClearToastState(),
    singleEntryRoute: String? = null,
) {
    ClearShell(
        tabs = StarterTabs,
        tabOf = Pages::tabOf,
        entry = entry,
        onExit = onExit,
        onStart = { nav ->
            if (needsOnboarding()) nav.open("onboarding")
        },
        adaptive = true,
        controller = controller,
        toastState = toastState,
        singleEntryRoute = singleEntryRoute,
        doubleBackToExitText = "再按一次退出【模块】",
        tab = { t -> Pages.Tab(t.key) },
        page = { route -> Pages.Page(route) },
    )
}

/** 嵌在场景页里时，页面只出内容（不出页头、不自己滚动）。 */
val LocalEmbedded = staticCompositionLocalOf { false }

/**
 * 一页的骨架：直接委托 ClearKit `PageFrame`，并按路由自动接入实物示意图 / 完整列表视图切换。
 */
@Composable
fun PageScaffold(
    title: String,
    subtitle: String,
    back: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    bottom: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (LocalEmbedded.current) {
        content()
        CloseCard()
        return
    }
    val nav = LocalNavigator.current
    val route = nav.top.orEmpty()
    val page = if (route == "ads") null else PagePreviews.byRoute(route)
    val listMode = PreviewMode.list
    val hidden = if (page == null || listMode) emptySet() else page.binds.map { it.setting.key }.toSet()
    PageFrame(
        title = title,
        subtitle = subtitle,
        back = back,
        actions = actions,
        top = if (page != null) ({ PreviewModeSwitch() }) else null,
        bottom = bottom,
        flowKey = listMode,
    ) {
        CompositionLocalProvider(LocalDiagramKeys provides hidden) {
            content()
        }
    }
}
