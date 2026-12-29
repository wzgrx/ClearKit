package io.github.wzgrx.clearkit.ui.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.ClearConfirmHost
import io.github.wzgrx.clearkit.ui.components.ClearToastHost
import io.github.wzgrx.clearkit.ui.components.ClearToastState
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.LocalBottomSlotManagesInsets
import io.github.wzgrx.clearkit.ui.components.LocalCardFlow
import io.github.wzgrx.clearkit.ui.components.LocalClearConfirm
import io.github.wzgrx.clearkit.ui.components.LocalClearToast
import io.github.wzgrx.clearkit.ui.components.LocalHideSectionLabels
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.rememberClearConfirmController
import io.github.wzgrx.clearkit.ui.components.rememberClearToastState
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.Glass
import io.github.wzgrx.clearkit.ui.motion.LocalGlassBackdrop
import io.github.wzgrx.clearkit.ui.motion.headerGlass
import io.github.wzgrx.clearkit.ui.motion.rememberGlassAvailable
import io.github.wzgrx.clearkit.ui.theme.Clear
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import java.util.UUID
import kotlin.math.roundToInt

/** 页签页底部要让出的高度（悬浮底栏 + 系统导航条）；二级页是 0。 */
val LocalTabBarInset = staticCompositionLocalOf { 0.dp }

/** 仅悬浮底栏读取这项预算；调用方可在列表滚动期间暂停背景取景。 */
val LocalTabBackdropEnabled = staticCompositionLocalOf<() -> Boolean> { { true } }

/** 当前激活根页签的 `key`（单页深链模式下为 null）。 */
val LocalActiveTabKey = staticCompositionLocalOf<String?> { null }

/** 当前页签是否可见（页签被切走或被二级页完全遮盖时为 false，可用于暂停后台轮询刷新）。 */
val LocalTabVisible = compositionLocalOf { true }

/** 用户重复点击当前所在页签的递增序号（页面可监听它执行“回到顶部 / 刷新”）。 */
val LocalTabReselect = compositionLocalOf { 0 }

/** 外壳底部持久停靠栏（如待重启提示条、同步警告条）的动态占高，页面滚动底部与 Toast 自动避让。 */
val LocalBottomOverlayInset = compositionLocalOf { 0.dp }

/**
 * 页签列表滚动预算控制器：由 [ClearShell] 内置提供，[PageFrame] 与 [LazyPageFrame] 在根页签滑动期间自动暂停
 * 悬浮底栏的全屏 `layerBackdrop` 模糊取景，停稳 120ms 后平滑恢复，避免 120Hz 快速滚动每帧重绘整屏模糊。
 */
@Stable
class ScrollBackdropBudget {
    private val activeKeys = HashSet<String>()
    var activeCount by mutableIntStateOf(0)
        private set
    var backdropAllowed by mutableStateOf(true)
        private set
    internal var idleSequence by mutableIntStateOf(0)
        private set

    fun setScrolling(key: String, scrolling: Boolean) {
        val changed = if (scrolling) activeKeys.add(key) else activeKeys.remove(key)
        if (!changed) return
        activeCount = activeKeys.size
        idleSequence++
        if (activeCount > 0) backdropAllowed = false
    }

    fun restoreIfIdle() {
        if (activeCount == 0) backdropAllowed = true
    }

    internal fun restoreIfIdleAt(expectedSequence: Int) {
        if (activeCount == 0 && idleSequence == expectedSequence) {
            backdropAllowed = true
        }
    }
}

val LocalScrollBackdropBudget = compositionLocalOf<ScrollBackdropBudget?> { null }

/**
 * 公开滚动取景预算绑定器（v2.5.0）：将任意自定义 `LazyColumn` / `LazyVerticalGrid` / `ScrollState`
 * 的滚动状态接入 [LocalScrollBackdropBudget]。隐藏页签与压在二级页下的旧列表不会污染取景预算，
 * 使用实例级令牌隔离重名绑定，并在全局滚动均静默满 120ms 后统一恢复。
 */
@Composable
fun BindScrollBackdropBudget(
    key: String,
    isScrolling: () -> Boolean,
    onlyWhenTabVisible: Boolean = true,
) {
    val budget = LocalScrollBackdropBudget.current ?: return
    val visible = if (onlyWhenTabVisible) LocalTabVisible.current && LocalPageDepth.current == 0 else true
    val currentScrolling = rememberUpdatedState(isScrolling)
    val bindingToken = remember { UUID.randomUUID().toString() }
    val scopedKey = "$key#$bindingToken"
    LaunchedEffect(budget, scopedKey, visible) {
        snapshotFlow { visible && currentScrolling.value() }
            .distinctUntilChanged()
            .collectLatest { active ->
                budget.setScrolling(scopedKey, active)
                if (!active && budget.activeCount == 0) {
                    val seq = budget.idleSequence
                    delay(120L)
                    budget.restoreIfIdleAt(seq)
                }
            }
    }
    DisposableEffect(budget, scopedKey, visible) {
        onDispose {
            budget.setScrolling(scopedKey, false)
            budget.restoreIfIdle()
        }
    }
}

/** 内部兼容委托：复用公开 [BindScrollBackdropBudget]。 */
@Composable
internal fun BindTabScrollBackdropBudget(key: String, isScrollInProgress: () -> Boolean) {
    BindScrollBackdropBudget(key = key, isScrolling = isScrollInProgress, onlyWhenTabVisible = true)
}

/** 回到页签的次数，见 [rememberTabReturns]。 */
private val LocalTabReturns = staticCompositionLocalOf<State<Int>> { mutableIntStateOf(0) }

/**
 * 从二级页回到这个页签的次数（每回来一次加一）。页签页一直留在组合里，返回时不重新组合；以前靠“打开页面时读一次”的数据
 * （不是数据流的，比如读一次配置文件、扫一遍媒体库）拿它当 remember / produceState 的键，回来时就会重新读。
 */
@Composable
fun rememberTabReturns(): Int = LocalTabReturns.current.value

/**
 * [ClearShell] 外部导航与深链直驱控制器（v2.5.0）：
 * 允许 `Activity.onNewIntent`、通知深链或 ViewModel 在不重建整棵 Compose 树（无需 `key(epoch)` Hack）的情况下
 * 直接切换根页签、压入/替换二级路由、回退到根页并实时观测当前活跃页签与栈深。
 */
@Stable
class ClearShellController {
    private var boundNavigator: Navigator? = null
    private var boundTabs: List<ShellTab> = emptyList()
    private var boundTabOf: ((String) -> Int?)? = null
    private var boundSelectTab: ((Int) -> Unit)? = null
    private val pendingActions = ArrayDeque<() -> Unit>()

    var currentTabIndex by mutableIntStateOf(0)
        internal set
    var activeTabKey by mutableStateOf<String?>(null)
        internal set
    var topRoute by mutableStateOf<String?>(null)
        internal set
    var stackDepth by mutableIntStateOf(0)
        internal set

    private var attachedState by mutableStateOf(false)

    val isAttached: Boolean
        get() = attachedState

    internal fun attach(
        navigator: Navigator,
        tabs: List<ShellTab>,
        tabOf: (String) -> Int?,
        selectTab: (Int) -> Unit,
    ) {
        boundNavigator = navigator
        boundTabs = tabs
        boundTabOf = tabOf
        boundSelectTab = selectTab
        attachedState = true
        syncState(currentTabIndex, tabs, navigator)
        while (pendingActions.isNotEmpty()) {
            pendingActions.removeFirst().invoke()
        }
    }

    internal fun detach(navigator: Navigator) {
        if (boundNavigator === navigator) {
            boundNavigator = null
            boundTabs = emptyList()
            boundTabOf = null
            boundSelectTab = null
            attachedState = false
        }
    }

    internal fun syncState(tabIndex: Int, tabs: List<ShellTab>, navigator: Navigator) {
        boundTabs = tabs
        currentTabIndex = tabIndex
        activeTabKey = tabs.getOrNull(tabIndex)?.key
        topRoute = navigator.top
        stackDepth = navigator.depth
    }

    private fun runOrEnqueue(action: () -> Unit) {
        if (boundNavigator != null) action() else pendingActions.addLast(action)
    }

    fun open(route: String, allowDuplicate: Boolean = false) = runOrEnqueue {
        boundNavigator?.open(route, allowDuplicate = allowDuplicate)
    }

    fun replace(route: String) = runOrEnqueue {
        boundNavigator?.replace(route)
    }

    fun selectTab(index: Int, clearStack: Boolean = false) = runOrEnqueue {
        if (clearStack) boundNavigator?.clear()
        boundSelectTab?.invoke(index)
    }

    fun selectTabByKey(key: String, clearStack: Boolean = false) = runOrEnqueue {
        val idx = boundTabOf?.invoke(key) ?: boundTabs.indexOfFirst { it.key == key }.takeIf { it >= 0 }
        if (idx != null) {
            if (clearStack) boundNavigator?.clear()
            boundSelectTab?.invoke(idx)
        }
    }

    /** 外部深链路由直驱：若 [route] 命中页签则切换该页签并按需清空二级栈，否则直接压入对应二级路由。 */
    fun navigateTo(route: String, clearStackOnTab: Boolean = true) = runOrEnqueue {
        val tabIdx = boundTabOf?.invoke(route)
        if (tabIdx != null) {
            if (clearStackOnTab) boundNavigator?.clear()
            boundSelectTab?.invoke(tabIdx)
        } else if (route.isNotEmpty()) {
            boundNavigator?.open(route)
        }
    }

    fun popToRoot() = runOrEnqueue {
        boundNavigator?.clear()
    }

    fun popUpTo(route: String, inclusive: Boolean = false): Boolean =
        boundNavigator?.popUpTo(route, inclusive) ?: false

    fun back() = runOrEnqueue {
        boundNavigator?.back()
    }
}

@Composable
fun rememberClearShellController(): ClearShellController = remember { ClearShellController() }

private val StackListSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { it.toMutableStateList() },
)

/**
 * App 外壳（规范 v1 / v2.5 “框架”）：
 * - 页面栈支持 `rememberSaveable` 配置重建/进程恢复持久化，彻底解决深浅切换或后台回收丢栈；
 * - 支持外部 [controller] 深链直驱、[toastState] 外部受控提示、[singleEntryRoute] 单页深链模式、
 *   [doubleBackToExitText] 首页二次返回防误退、[deferGlassMs] 冷启首帧玻璃延迟、
 *   [bottomDock] 底部持久停靠栏动态 Insets 协商与 [floatingOverlay] 全局浮层槽位；
 * - 统一提供 [LocalActiveTabKey] / [LocalTabVisible] / [LocalTabReselect] / [LocalBottomOverlayInset]，
 *   大字体动态联动 `TabBarSize.spaceFor(fontScale)`，并在平板/折叠屏 `MEDIUM` 态按 [maxMediumContentWidth] 居中限宽。
 */
@Composable
fun ClearShell(
    tabs: List<ShellTab>,
    tabOf: (String) -> Int?,
    entry: String = "",
    onExit: (() -> Unit)? = null,
    onStart: (Navigator) -> Unit = {},
    adaptive: Boolean = false,
    controller: ClearShellController? = null,
    toastState: ClearToastState? = null,
    singleEntryRoute: String? = null,
    doubleBackToExitText: String? = null,
    deferGlassMs: Long = 0L,
    bottomDock: (@Composable () -> Unit)? = null,
    floatingOverlay: (@Composable BoxScope.() -> Unit)? = null,
    maxMediumContentWidth: Dp = 680.dp,
    tab: @Composable (ShellTab) -> Unit,
    page: @Composable (String) -> Unit,
) {
    val resolvedEntry = singleEntryRoute?.takeIf { it.isNotEmpty() } ?: entry
    val single = !singleEntryRoute.isNullOrEmpty() || (resolvedEntry.isNotEmpty() && tabOf(resolvedEntry) == null)
    val stack = rememberSaveable(single, resolvedEntry, saver = StackListSaver) {
        mutableStateListOf<String>().apply { if (single && resolvedEntry.isNotEmpty()) add(resolvedEntry) }
    }
    val saved = rememberSaveableStateHolder()
    val nav = remember(stack, single, onExit) { Navigator(stack, if (single) onExit else null, saved::removeState) }
    val scrollBudget = remember { ScrollBackdropBudget() }
    val resolvedToast = toastState ?: rememberClearToastState()
    val outerConfirm = LocalClearConfirm.current
    val fallbackConfirm = rememberClearConfirmController()
    val resolvedConfirm = outerConfirm ?: fallbackConfirm
    // 生成内容快照以完整感知 SnapshotStateList 原地替换/重排/增删
    val tabsSnapshot = tabs.toList()
    var current by rememberSaveable { mutableIntStateOf(tabOf(resolvedEntry) ?: 0) }
    val safeCurrent = if (tabsSnapshot.isEmpty()) 0 else current.coerceIn(0, tabsSnapshot.lastIndex)
    LaunchedEffect(tabsSnapshot.size) {
        if (tabsSnapshot.isNotEmpty() && current !in tabsSnapshot.indices) {
            current = current.coerceIn(0, tabsSnapshot.lastIndex)
        }
    }
    val reselectCounts = remember { mutableStateMapOf<String, Int>() }
    val view = LocalView.current
    val latestTabs by rememberUpdatedState(tabs)
    val latestTabOf by rememberUpdatedState(tabOf)

    fun selectTab(index: Int) {
        val currentTabs = latestTabs
        if (currentTabs.isEmpty()) return
        val clamped = index.coerceIn(0, currentTabs.lastIndex)
        // 实时读取最新 current 状态并夹紧，防止同帧连续切页（如 0 -> 1 -> 0）误把第二次判为重选
        val liveCurrent = current.coerceIn(0, currentTabs.lastIndex)
        val targetKey = currentTabs[clamped].key
        if (clamped == liveCurrent) {
            reselectCounts[targetKey] = (reselectCounts[targetKey] ?: 0) + 1
        } else {
            current = clamped
        }
    }
    val latestSelectTab by rememberUpdatedState(::selectTab)

    if (controller != null) {
        DisposableEffect(controller, nav) {
            controller.attach(nav, tabsSnapshot, { latestTabOf(it) }, { latestSelectTab(it) })
            onDispose { controller.detach(nav) }
        }
        LaunchedEffect(controller, safeCurrent, tabsSnapshot, nav.top, nav.depth) {
            controller.syncState(safeCurrent, tabsSnapshot, nav)
        }
    }

    // 返回：栈里有页时由页面栈处理（预测式返回跟手）；页面有离开确认时先问；单页入口在栈底时退出；
    // 页签页不在第一个时回第一个；在第一个且配置了 doubleBackToExitText 时按 2s 双击确认退出。
    val guarded = nav.guard != null
    val root = if (single) 1 else 0
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = !single && tabsSnapshot.isNotEmpty() && stack.isEmpty() && safeCurrent != 0) { current = 0 }
    BackHandler(enabled = !single && stack.isEmpty() && safeCurrent == 0 && !doubleBackToExitText.isNullOrEmpty()) {
        val now = SystemClock.elapsedRealtime()
        if (lastBackPressMs != 0L && now - lastBackPressMs <= 2000L) {
            lastBackPressMs = 0L
            if (onExit != null) onExit.invoke() else findHostActivity(view.context)?.finish()
        } else {
            lastBackPressMs = now
            resolvedToast.show(doubleBackToExitText.orEmpty(), durationMs = 2000L, replaceCurrent = true)
        }
    }
    BackHandler(enabled = guarded || (single && stack.size <= root)) { nav.back() }
    LaunchedEffect(Unit) { if (!single) onStart(nav) }

    var glassReady by remember(deferGlassMs) { mutableStateOf(deferGlassMs <= 0L) }
    LaunchedEffect(deferGlassMs) {
        if (deferGlassMs > 0L) {
            withFrameNanos { }
            withFrameNanos { }
            delay(deferGlassMs)
            glassReady = true
        }
    }

    val reduceMotion = Clear.reduceMotion
    val density = LocalDensity.current
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dynamicTabSpace = TabBarSize.spaceFor(density.fontScale)
    // 从二级页回到页签的次数（见 rememberTabReturns）；随 stack 实例更新避免旧栈残留
    val returns = remember { mutableIntStateOf(0) }
    LaunchedEffect(stack) { snapshotFlow { stack.isEmpty() }.drop(1).collect { if (it) returns.intValue++ } }
    DropWindowBackground()

    val windowWidthDp = with(density) {
        LocalWindowInfo.current.containerSize.width.toDp().value.toInt()
    }
    val sizeClass = clearWindowSizeClass(if (windowWidthDp > 0) windowWidthDp else 360)
    val useRail = adaptive && sizeClass != ClearWindowSizeClass.COMPACT

    var dockHeightPx by remember { mutableIntStateOf(0) }
    val dockInset = if (bottomDock != null) with(density) { dockHeightPx.toDp() } else 0.dp
    val showBottomTabBar = stack.isEmpty() && !single && !useRail && tabsSnapshot.isNotEmpty()
    val baseBottomInset = if (showBottomTabBar) dynamicTabSpace + navBar else navBar
    val toastBottom = (if (showBottomTabBar) dynamicTabSpace + navBar + 4.dp else navBar + 16.dp) + dockInset
    val activeTabKey = if (single || tabsSnapshot.isEmpty()) null else tabsSnapshot[safeCurrent].key

    val entryIdProvider = remember(nav) { { idx: Int -> nav.entryIdAt(idx) } }
    CompositionLocalProvider(
        LocalNavigator provides nav,
        LocalPageEntryIdProvider provides entryIdProvider,
        LocalScrollBackdropBudget provides scrollBudget,
        LocalClearToast provides resolvedToast,
        LocalClearConfirm provides resolvedConfirm,
        LocalWindowSizeClass provides sizeClass,
        LocalActiveTabKey provides activeTabKey,
        LocalBottomOverlayInset provides dockInset,
    ) {
        Box(Modifier.fillMaxSize()) {
            PageStack(
                stack = stack,
                saved = saved,
                gestureEnabled = !guarded && stack.size > root,
                onBack = { nav.back() },
                originOf = nav::originOf,
                onDropOrigin = nav::pruneOrigin,
                reduceMotion = reduceMotion,
                originCornerRadiusOf = nav::originCornerRadiusDpOf,
                base = if (single) null else { shown ->
                    CompositionLocalProvider(LocalTabReturns provides returns) {
                        TabBase(
                            tabs = tabsSnapshot,
                            current = safeCurrent,
                            shown = shown,
                            inset = if (useRail) navBar else dynamicTabSpace + navBar,
                            navBar = navBar,
                            useRail = useRail,
                            sizeClass = sizeClass,
                            maxMediumContentWidth = maxMediumContentWidth,
                            glassReady = glassReady,
                            scrollBudget = scrollBudget,
                            reselectCountOf = { tabKey -> reselectCounts[tabKey] ?: 0 },
                            onSelect = ::selectTab,
                        ) { t ->
                            saved.SaveableStateProvider("tab:${t.key}") { tab(t) }
                        }
                    }
                },
                page = page,
            )
            if (bottomDock != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = baseBottomInset)
                        .consumeWindowInsets(WindowInsets.navigationBars)
                        .onSizeChanged { dockHeightPx = it.height },
                ) {
                    bottomDock()
                }
            }
            if (floatingOverlay != null) {
                floatingOverlay()
            }
            ClearToastHost(
                state = resolvedToast,
                modifier = Modifier.align(Alignment.BottomCenter),
                bottomPadding = toastBottom,
            )
            if (outerConfirm == null) {
                ClearConfirmHost(controller = resolvedConfirm)
            }
        }
    }
}

private fun findHostActivity(context: Context): Activity? {
    var ctx = context
    while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
    return ctx as? Activity
}

/**
 * 外壳和页面栈把整屏底色都画了：窗口自己的背景（主题里的 windowBackground）每帧还会再填一遍整屏，被完全盖住、
 * 白白多花 GPU（K90 打开“显示过度绘制”时空白处也是 4 层以上）。第一帧画完以后把它去掉；
 * 启动时的预览窗口和第一帧之前仍用主题背景，不会闪。自己写外壳、但整屏都铺满了页面的模块也可以调用。
 */
@Composable
fun DropWindowBackground() {
    val view = LocalView.current
    LaunchedEffect(view) {
        withFrameNanos { }
        withFrameNanos { }
        findHostActivity(view.context)?.window?.setBackgroundDrawable(null)
    }
}

/** 按稳定业务键过滤并去重需要保持组合的页签键列表（纯函数，避免动态缩减/空列表引发键冲突或越界崩溃）。 */
internal fun resolveRenderedTabKeys(
    visitedKeys: List<String>,
    selectedKey: String?,
    availableKeys: Set<String>,
): List<String> {
    if (availableKeys.isEmpty()) return emptyList()
    val out = LinkedHashSet<String>()
    for (k in visitedKeys) {
        if (k in availableKeys) out += k
    }
    if (selectedKey != null && selectedKey in availableKeys) {
        out += selectedKey
    }
    return out.toList()
}

/**
 * 页签那一层（页面栈的最底层）：当前页签和它上面浮着的液态玻璃底栏（或大屏侧边导航轨），压上二级页时一起退移、压暗。
 * v2.5.0：
 * - 非当前页签在有界约束下跳过离屏测量，旋转/弹软键盘不再同时全量测量 4 个页签；
 * - 向下提供 [LocalTabVisible] 与 [LocalTabReselect]；
 * - `MEDIUM` 折叠屏展开态自动居中限宽 [maxMediumContentWidth]；
 * - `GlassNavRail` 同样接入实时 `LocalGlassBackdrop` 液态玻璃取景。
 */
@Composable
private fun TabBase(
    tabs: List<ShellTab>,
    current: Int,
    shown: State<Boolean>,
    inset: Dp,
    navBar: Dp,
    useRail: Boolean,
    sizeClass: ClearWindowSizeClass,
    maxMediumContentWidth: Dp,
    glassReady: Boolean,
    scrollBudget: ScrollBackdropBudget,
    reselectCountOf: (String) -> Int,
    onSelect: (Int) -> Unit,
    tab: @Composable (ShellTab) -> Unit,
) {
    if (tabs.isEmpty()) return
    // 直接按当前元素构造映射，避免 SnapshotStateList 原地更新时 remember(tabs) 命中旧引用导致空白页或旧配置
    val available = tabs.associateBy { it.key }
    val safeCurrent = current.coerceIn(0, tabs.lastIndex)
    val selectedKey = tabs[safeCurrent].key
    val backdrop = rememberLayerBackdrop()
    val capture = glassReady && Clear.glass && Glass.supported && shown.value && LocalTabBackdropEnabled.current() && scrollBudget.backdropAllowed
    val visitedKeys = remember { mutableStateListOf<String>() }
    LaunchedEffect(selectedKey, available.keys) {
        if (selectedKey !in visitedKeys) visitedKeys += selectedKey
        visitedKeys.removeAll { it !in available }
    }
    val renderKeys = resolveRenderedTabKeys(visitedKeys, selectedKey, available.keys)

    @Composable
    fun RenderTabs(modifier: Modifier) {
        Box(modifier) {
            renderKeys.forEach { tabKey ->
                val item = available[tabKey] ?: return@forEach
                key(tabKey) {
                    val isCurrent by rememberUpdatedState(tabKey == selectedKey)
                    val tabVisible = isCurrent && shown.value
                    Box(
                        Modifier
                            .fillMaxSize()
                            .layout { measurable, constraints ->
                                // 非当前页签跳过离屏测量（保留组合与滚动状态），有界约束下直接返回零摆放
                                if (!isCurrent && constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
                                    return@layout layout(constraints.maxWidth, constraints.maxHeight) { }
                                }
                                val p = measurable.measure(constraints)
                                layout(p.width, p.height) { if (isCurrent) p.place(0, 0) }
                            },
                    ) {
                        CompositionLocalProvider(
                            LocalTabBarInset provides inset,
                            LocalTabVisible provides tabVisible,
                            LocalTabReselect provides reselectCountOf(tabKey),
                        ) {
                            tab(item)
                        }
                    }
                }
            }
        }
    }

    if (useRail) {
        Box(Modifier.fillMaxSize().background(Clear.colors.ground)) {
            Row(Modifier.fillMaxSize().then(if (capture) Modifier.layerBackdrop(backdrop) else Modifier)) {
                Spacer(
                    Modifier
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
                        .width(92.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End)),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val contentMod = if (sizeClass == ClearWindowSizeClass.MEDIUM) {
                        Modifier.widthIn(max = maxMediumContentWidth).fillMaxSize()
                    } else {
                        Modifier.fillMaxSize()
                    }
                    RenderTabs(contentMod)
                }
            }
            CompositionLocalProvider(LocalGlassBackdrop provides if (capture) backdrop else null) {
                GlassNavRail(
                    tabs = tabs,
                    selected = safeCurrent,
                    onSelect = onSelect,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        RenderTabs(Modifier.fillMaxSize().then(if (capture) Modifier.layerBackdrop(backdrop) else Modifier))
        CompositionLocalProvider(LocalGlassBackdrop provides if (capture) backdrop else null) {
            GlassTabBar(tabs, safeCurrent, bottom = navBar, modifier = Modifier.align(Alignment.BottomCenter)) { onSelect(it) }
        }
    }
}

/** 根据列表滚动位置计算 [CollapsingPageHeader] 的收折比例 `[0f, 1f]`（纯函数，可 JVM 单测）。 */
fun computeCollapseFraction(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    collapseRangePx: Float,
): Float {
    if (collapseRangePx <= 1f) return if (firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0) 1f else 0f
    if (firstVisibleItemIndex > 0) return 1f
    return (firstVisibleItemScrollOffset.coerceAtLeast(0) / collapseRangePx).coerceIn(0f, 1f)
}

/** 根据 `ScrollState.value` 计算 [CollapsingPageHeader] 收折比例 `[0f, 1f]`（纯函数，可 JVM 单测）。 */
fun computeScrollCollapseFraction(scrollOffsetPx: Int, collapseRangePx: Float): Float {
    if (collapseRangePx <= 1f) return if (scrollOffsetPx > 0) 1f else 0f
    return (scrollOffsetPx.coerceAtLeast(0) / collapseRangePx).coerceIn(0f, 1f)
}

/**
 * 可平滑收折大标题页头（v2.5.0，对标 HyperOS / Miuix `TopAppBar`）：
 * 列表在顶部时展示 26sp 舒展大标题与副标题；随列表向下滚动 [collapseFraction] 从 `0f` 推进到 `1f`，
 * 在布局与图层阶段零重组平滑收折为 20sp 紧凑顶栏并渐显轻质磨砂底边。
 */
@Composable
fun CollapsingPageHeader(
    title: String,
    collapseFraction: () -> Float,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    statusBar: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Clear.colors
    val reduce = Clear.reduceMotion
    val isScrolled by remember(collapseFraction) { derivedStateOf { collapseFraction() > 0.04f } }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .headerGlass(isScrolled)
            .then(if (statusBar) Modifier.statusBarsPadding() else Modifier)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    ) {
        // 紧凑顶栏行：始终保留操作按钮与返回键，收折后渐显 20sp 紧凑标题
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (onBack != null) 4.dp else 20.dp, end = if (onBack != null) 10.dp else 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(ClearIcons.Back, "返回", onBack)
                Spacer(Modifier.width(2.dp))
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        val p = collapseFraction().coerceIn(0f, 1f)
                        alpha = if (reduce) {
                            if (p >= 0.5f) 1f else 0f
                        } else {
                            ((p - 0.45f) / 0.55f).coerceIn(0f, 1f)
                        }
                        translationY = if (reduce) 0f else (1f - p) * 6.dp.toPx()
                    },
            ) {
                Text(title, style = Clear.type.title, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotEmpty()) {
                    Text(subtitle, style = Clear.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(if (onBack == null) 8.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                actions()
            }
        }
        // 大标题展开区：在 layout + graphicsLayer 阶段随 collapseFraction 平滑收拢高度与透明度，零重组
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val p = collapseFraction().coerceIn(0f, 1f)
                    val visibleFactor = if (reduce) (if (p < 0.5f) 1f else 0f) else (1f - p)
                    val h = (placeable.height * visibleFactor).roundToInt().coerceAtLeast(0)
                    layout(placeable.width, h) {
                        if (h > 0) {
                            placeable.placeRelativeWithLayer(0, 0) {
                                alpha = if (reduce) visibleFactor else (1f - p * 1.45f).coerceIn(0f, 1f)
                                translationY = if (reduce) 0f else -p * 12.dp.toPx()
                            }
                        }
                    }
                }
                .padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
        ) {
            Text(title, style = Clear.type.pageTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = Clear.type.body.copy(fontSize = Clear.type.label.fontSize, lineHeight = Clear.type.label.lineHeight),
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 页头（规范 v1 / v2.1）：二级页是返回 + 左对齐标题 + 副标题（“35 项 · 按位置分组”）；页签页（[onBack] 为空）是大标题，
 * 右边的操作是浅灰圆底按钮。[scrolled] 为 true 或 [elevated] > 0 时渐进浮出轻质表面薄纱与 1px 底部分割线。
 * [statusBar] 为 false 时不再让出状态栏（外层已经让过，例如整个导航图统一让）。
 */
@Composable
fun PageHeader(
    title: String,
    subtitle: String,
    onBack: (() -> Unit)? = null,
    statusBar: Boolean = true,
    scrolled: Boolean = false,
    elevated: Float = 0f,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Clear.colors
    val big = onBack == null
    val isScrolled = scrolled || elevated > 0.01f
    Row(
        Modifier
            .fillMaxWidth()
            .headerGlass(isScrolled)
            .then(if (statusBar) Modifier.statusBarsPadding() else Modifier)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(start = if (big) 20.dp else 4.dp, end = if (big) 16.dp else 10.dp, top = if (big) 10.dp else 4.dp, bottom = if (big) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(ClearIcons.Back, "返回", onBack)
            Spacer(Modifier.width(2.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = if (big) Clear.type.pageTitle else Clear.type.title, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = if (big) Clear.type.body.copy(fontSize = Clear.type.label.fontSize, lineHeight = Clear.type.label.lineHeight) else Clear.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(if (big) 8.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}

/**
 * 一页的骨架：页头、可滚动的内容、可选的底部按钮与可选浮层（[floatingOverlay]）。
 * v2.5.0：
 * - [enableGlassBackdrop] 或传入 [floatingOverlay] 时按需为二级页提供 `LocalGlassBackdrop`（复用滚动取景预算节流），让 `FloatingActionBar` 等浮层真正启用液态玻璃；
 * - 自动避让 [LocalBottomOverlayInset]（外壳底部持久停靠栏）；
 * - [bottom] 槽位内提供 `LocalBottomSlotManagesInsets = true` 并消费 `WindowInsets.navigationBars`，杜绝 `BottomActions` 双倍底距。
 */
@Composable
fun PageFrame(
    title: String,
    subtitle: String,
    back: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    top: (@Composable () -> Unit)? = null,
    bottom: (@Composable () -> Unit)? = null,
    flowKey: Any? = null,
    hideSectionLabels: Boolean = false,
    onBack: (() -> Unit)? = null,
    statusBar: Boolean = true,
    bottomInset: Dp? = null,
    enableGlassBackdrop: Boolean = false,
    floatingOverlay: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val backAction: (() -> Unit)? = if (!back) null else onBack ?: LocalNavigator.current.let { nav -> { nav.back() } }
    val tabInset: Dp = bottomInset ?: if (back) 0.dp else LocalTabBarInset.current
    val dockInset: Dp = if (bottomInset == null) LocalBottomOverlayInset.current else 0.dp
    val navBarInset: Dp = if (back && bottom == null && bottomInset == null) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else {
        0.dp
    }
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
    val routeKey = LocalPageRoute.current ?: title
    val needsLocalBackdrop = enableGlassBackdrop || floatingOverlay != null
    val localBackdrop = if (needsLocalBackdrop) rememberLayerBackdrop() else null
    val localBudget = if (needsLocalBackdrop) remember { ScrollBackdropBudget() } else null
    if (!back) {
        BindTabScrollBackdropBudget(key = "page:$routeKey") { scrollState.isScrollInProgress }
    }
    if (localBudget != null) {
        CompositionLocalProvider(LocalScrollBackdropBudget provides localBudget) {
            BindScrollBackdropBudget(key = "local-page:$routeKey", isScrolling = { scrollState.isScrollInProgress }, onlyWhenTabVisible = false)
        }
    }
    val glassAvailable = rememberGlassAvailable()
    val captureLocal = localBackdrop != null && localBudget != null && glassAvailable && localBudget.backdropAllowed

    Box(Modifier.fillMaxSize().then(if (LocalPageGroundDrawn.current) Modifier else Modifier.background(Clear.colors.ground))) {
        Column(Modifier.fillMaxSize()) {
            PageHeader(title, subtitle, onBack = backAction, statusBar = statusBar, scrolled = scrolled, actions = actions)
            if (top != null) {
                Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                    top()
                }
            }
            CompositionLocalProvider(
                LocalCardFlow provides remember(flowKey) { CardFlow() },
                LocalHideSectionLabels provides hideSectionLabels,
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(if (captureLocal) Modifier.layerBackdrop(localBackdrop) else Modifier)
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .then(if (bottom == null) Modifier.imePadding() else Modifier)
                        .verticalScroll(scrollState)
                        .padding(top = 4.dp),
                ) {
                    content()
                    CloseCard()
                    Spacer(Modifier.height(24.dp + tabInset + navBarInset + dockInset))
                }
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
