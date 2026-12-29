package io.github.wzgrx.clearkit.ui.shell

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.wzgrx.clearkit.ui.theme.Clear
import kotlinx.coroutines.CancellationException
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 页面转场参数，照 HyperOS 系统的 Activity 转场（小米窗口管理 AppTransitionInjector）：
 * 新页不透明、从右边整页滑入（RTL 自动镜像从左滑入）；下层左移 1/4 宽，盖上一层 0 → 0.5 的黑色遮罩；
 * 物理插值器（response 0.8、damping 0.95），500ms。页面本身不做透明度变化，没有空档也不用离屏合成。
 */
object PageMotion {
    const val DURATION = 500

    /** 下层左移的比例。 */
    const val PARALLAX = 0.25f

    /** 下层完全被盖住时遮罩的不透明度。 */
    const val DIM = 0.5f

    /** 小米的物理插值器：弹簧位移曲线，[response] 秒一个周期、[damping] 阻尼比，在 0..1 的时间上走完（临界/过阻尼自动退化，不产生 NaN）。 */
    fun physicEasing(response: Float, damping: Float): Easing {
        val rSafe = response.coerceAtLeast(0.05f).toDouble()
        val dSafe = damping.coerceAtLeast(0.05f).toDouble()
        val omega0 = 2.0 * Math.PI / rSafe
        return when {
            dSafe < 0.999 -> {
                val k = omega0 * omega0
                val c = 2.0 * dSafe * omega0
                val w = sqrt(4.0 * k - c * c) / 2.0
                val r = -c / 2.0
                val c2 = r / w
                Easing { t ->
                    if (t <= 0f) 0f
                    else (exp(r * t) * (-cos(w * t) + c2 * sin(w * t)) + 1.0).toFloat().coerceIn(0f, 1f)
                }
            }
            dSafe <= 1.001 -> Easing { t ->
                if (t <= 0f) 0f
                else (1.0 - exp(-omega0 * t) * (1.0 + omega0 * t)).toFloat().coerceIn(0f, 1f)
            }
            else -> {
                val s = sqrt(dSafe * dSafe - 1.0)
                val r1 = -omega0 * (dSafe - s)
                val r2 = -omega0 * (dSafe + s)
                Easing { t ->
                    if (t <= 0f) 0f
                    else (1.0 - (r2 * exp(r1 * t) - r1 * exp(r2 * t)) / (r2 - r1)).toFloat().coerceIn(0f, 1f)
                }
            }
        }
    }

    val Easing: Easing = physicEasing(response = 0.8f, damping = 0.95f)

    /** 从静止开始的整步进出。 */
    val Step: AnimationSpec<Float> = tween(DURATION, easing = Easing)

    /**
     * 离终点不到这么多（页）就算到位：栈顶页从这时起是 RESUMED（页面按它决定响应点击的，比如防连点返回）。
     * 物理曲线前 250ms 走完 92%，后面一半时间只是慢慢贴近终点，看不出还在动；等完全停住再响应，点了没反应像卡住。
     */
    const val SETTLED = 0.08f

    /** 中途改方向、手势松手：临界阻尼弹簧接着当前位置和速度走（单位是“页”，一整步约半秒停稳）。 */
    val Settle: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 146f, visibilityThreshold = 0.0025f)
}

/** 记下一张卡片在屏幕上的位置（根布局坐标）与圆角半径（默认 20dp 对齐 `CardRadius`），点开时传给 [Navigator.open]。 */
@Stable
class CardOrigin(
    var cornerRadiusDp: Float = 20f,
) {
    var rect: Rect? = null
        internal set
}

/** 让 [origin] 一直记着这块的位置。 */
fun Modifier.cardOrigin(origin: CardOrigin): Modifier = this.onGloballyPositioned { origin.rect = it.boundsInRoot() }

/** 由 `ClearShell` 注入的栈条目身份查询器，用于将 `PageStoreKey` 按条目 `entryId` 隔离。 */
internal val LocalPageEntryIdProvider = staticCompositionLocalOf<((Int) -> Long?)?> { null }

/** 栈里的一页（不可变快照，彻底兼容 Compose 1.10 Pausable Composition）。 */
internal data class StackEntry(
    val key: String,
    val route: String,
    val index: Int,
    val origin: Rect?,
    val cornerRadiusDp: Float = 20f,
    val leaving: Boolean = false,
    val entryId: Long = 0L,
) {
    val storeKeyId: String get() = if (entryId > 0L) "entry:$entryId" else key
}

/** 不可变页面栈快照：纯函数计算、SideEffect 提交，组合中断回滚不污染内部状态。 */
internal data class PresentedSnapshot(
    val last: List<Pair<String, String>>,
    val entries: List<StackEntry>,
    val leaving: List<StackEntry>,
    val combined: List<StackEntry>,
    val snapFrom: Float?,
    val nextEntryId: Long = 1L,
    val lastEntryIds: List<Long> = emptyList(),
)

/** 纯函数计算页面栈的下一帧展示列表（无副作用，可 JVM 单测且完全兼容 Pausable Composition）。 */
internal fun computePresentedSnapshot(
    prev: PresentedSnapshot?,
    stack: List<String>,
    originOf: (String) -> Rect?,
    cornerRadiusOf: (String) -> Float = { 20f },
    entryIds: List<Long?>? = null,
): PresentedSnapshot {
    val desired = stack.mapIndexed { i, r -> pageKey(i + 1, r) to r }
    val prevEntries = prev?.entries ?: emptyList()
    val prevLeaving = prev?.leaving ?: emptyList()
    val prevActiveByKey = prevEntries.associateBy { it.key }
    var nextId = prev?.nextEntryId ?: 1L
    val desiredIds = desired.mapIndexed { i, (k, _) ->
        val supplied = entryIds?.getOrNull(i)
        when {
            supplied != null && supplied > 0L -> {
                if (supplied >= nextId) nextId = supplied + 1L
                supplied
            }
            else -> {
                val activeId = prevActiveByKey[k]?.entryId
                if (activeId != null && activeId > 0L) activeId else nextId++
            }
        }
    }
    if (prev != null && desired == prev.last && desiredIds == prev.lastEntryIds) return prev
    val knownActive = prevEntries.associateBy { it.key to it.entryId }
    val next = desired.mapIndexed { i, (k, r) ->
        val id = desiredIds[i]
        val old = knownActive[k to id]
        StackEntry(
            key = k,
            route = r,
            index = i + 1,
            origin = old?.origin ?: originOf(k),
            cornerRadiusDp = old?.cornerRadiusDp ?: cornerRadiusOf(k),
            leaving = false,
            entryId = id,
        )
    }
    val nextIdentities = next.mapTo(HashSet()) { it.key to it.entryId }
    val keptLeaving = prevLeaving.filter { (it.key to it.entryId) !in nextIdentities }
    val removedRaw = prevEntries.filter { (it.key to it.entryId) !in nextIdentities }
    val replaced = prev != null && removedRaw.size == 1 && next.size == prevEntries.size && removedRaw[0].index == next.size
    val removed = removedRaw.map { entry ->
        entry.copy(
            index = if (replaced) entry.index - 1 else entry.index,
            leaving = true,
        )
    }
    val allLeaving = keptLeaving + removed
    val combined = (next + allLeaving).sortedWith(compareBy<StackEntry> { it.index }.thenBy { it.leaving })
    return PresentedSnapshot(
        last = desired,
        entries = next,
        leaving = allLeaving,
        combined = combined,
        snapFrom = if (replaced) next.size - 1f else prev?.snapFrom,
        nextEntryId = nextId,
        lastEntryIds = desiredIds,
    )
}

/** 结合手势起手边（左缘/右缘）计算有符号预测返回进度 `[0f, 0.999f]`（纯函数，可 JVM 单测）。 */
internal fun computePredictiveBackProgress(
    touchX: Float,
    startX: Float,
    widthPx: Int,
    swipeEdge: Int,
    fallbackProgress: Float,
): Float {
    if (widthPx <= 0) return fallbackProgress.coerceIn(0f, 0.999f)
    val signedDx = if (swipeEdge == BackEventCompat.EDGE_RIGHT) startX - touchX else touchX - startX
    return (signedDx / widthPx.toFloat()).coerceIn(0f, 0.999f)
}

@Stable
private class PresentedHolder {
    var committed: PresentedSnapshot? = null
}

/**
 * 每页的 ViewModel 存储控制器（v2.8.0，CK28-09/CK28-10 稳定态重构）：
 * - 使用结构化复合键 [PageStoreKey] 精准隔离命名空间（`home` 绝不误清 `home:secondary`）；
 * - 全部清理路径严格执行「先从 Map 移除再调 `ViewModelStore.clear()`」，免疫 `onCleared()` 重入并发修改；
 * - 仅在结构变更时递增 [revision]，避免常规 `of()` 读取引起额外重组。
 */
@Stable
internal class PageStores : ViewModel() {
    private val stores = HashMap<PageStoreKey, ViewModelStore>()
    private var clearingAll = false

    internal var revision by mutableLongStateOf(0L)
        private set

    internal fun of(key: PageStoreKey): ViewModelStore {
        if (clearingAll) {
            return ViewModelStore()
        }
        val existing = stores[key]
        if (existing != null) return existing
        val created = ViewModelStore()
        stores[key] = created
        return created
    }

    internal fun clear(key: PageStoreKey) {
        val doomed = stores.remove(key) ?: return
        revision++
        doomed.clear()
    }

    internal fun clearNamespace(namespace: String) {
        val keys = stores.keys.filter { it.namespace == namespace }
        if (keys.isEmpty()) return
        val doomed = ArrayList<ViewModelStore>(keys.size)
        for (k in keys) {
            stores.remove(k)?.let { doomed.add(it) }
        }
        if (doomed.isNotEmpty()) {
            revision++
            for (store in doomed) {
                store.clear()
            }
        }
    }

    internal fun sizeForTest(): Int = stores.size

    override fun onCleared() {
        clearingAll = true
        val doomed = ArrayList(stores.values)
        stores.clear()
        if (doomed.isNotEmpty()) {
            revision++
            for (store in doomed) {
                store.clear()
            }
        }
    }
}

/**
 * 一页独立的生命周期与 ViewModel 存储控制器（v2.8.0，CK28-09 稳定态重构）：
 * - 平台 `LifecycleOwner` / `ViewModelStoreOwner` 封装在私有稳定锚点对象中，保持同页稳定身份；
 * - 外部仅通过可观察 [state] 与方法访问，平台 `LifecycleRegistry` 保持私有；
 * - 保留 `INITIALIZED -> CREATED -> DESTROYED` 确定性提前销毁路径并禁止 `DESTROYED` 后复活。
 */
@Stable
internal class PageOwner(
    store: ViewModelStore,
    registryFactory: (LifecycleOwner) -> LifecycleRegistry = ::LifecycleRegistry,
) {
    @Stable
    private class PlatformBridge(
        override val viewModelStore: ViewModelStore,
        registryFactory: (LifecycleOwner) -> LifecycleRegistry,
    ) : LifecycleOwner, ViewModelStoreOwner {
        val registry: LifecycleRegistry = registryFactory(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val bridge = PlatformBridge(store, registryFactory)

    internal var state by mutableStateOf(bridge.registry.currentState)
        private set

    internal fun lifecycleOwner(): LifecycleOwner = bridge

    internal fun viewModelStoreOwner(): ViewModelStoreOwner = bridge

    internal fun moveTo(next: Lifecycle.State) {
        val current = bridge.registry.currentState
        if (current == Lifecycle.State.DESTROYED || current == next) {
            if (state != current) state = current
            return
        }
        if (next == Lifecycle.State.INITIALIZED) return
        if (current == Lifecycle.State.INITIALIZED && next == Lifecycle.State.DESTROYED) {
            bridge.registry.currentState = Lifecycle.State.CREATED
            if (bridge.registry.currentState != Lifecycle.State.DESTROYED) {
                bridge.registry.currentState = Lifecycle.State.DESTROYED
            }
            state = bridge.registry.currentState
            return
        }
        bridge.registry.currentState = next
        state = bridge.registry.currentState
    }
}

/**
 * 页面栈：[base] 是最底下那层（页签页，没有就传 null），[stack] 里的页依次压在上面。
 * 整条栈由一个浮点数（栈顶位置）驱动，每页的位置、遮罩都是它的函数，只在图层属性里读，转场每帧不重新组合、不重新测量。
 *
 * - v2.5.0 全面加固：无组合期副作用（兼容 Pausable Composition）、完整消费顶层未处理指针防点穿、
 *   有符号预测式返回手势、RTL 全量镜像、折叠屏动态屏幕圆角、[storeNamespace] 双栈隔离与默认 20dp 卡片展开圆角。
 */
@Composable
fun PageStack(
    stack: List<String>,
    saved: SaveableStateHolder,
    gestureEnabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    originOf: (String) -> Rect? = { null },
    onDropOrigin: (String) -> Unit = {},
    reduceMotion: Boolean = Clear.reduceMotion,
    originCornerRadiusOf: (String) -> Float = { 20f },
    storeNamespace: String = "default",
    base: (@Composable (shown: State<Boolean>) -> Unit)? = null,
    page: @Composable (String) -> Unit,
) {
    val c = Clear.colors
    val holder = remember { PresentedHolder() }
    var version by remember { mutableIntStateOf(0) }
    val entryIdProvider = LocalPageEntryIdProvider.current
    val currentStack = stack.toList()
    val currentEntryIds = entryIdProvider?.let { provider -> List(currentStack.size) { i -> provider(i) } }
    val snapshot = remember(currentStack, currentEntryIds, version) {
        computePresentedSnapshot(holder.committed, currentStack, originOf, originCornerRadiusOf, currentEntryIds)
    }
    SideEffect {
        holder.committed = snapshot
    }
    val entries = snapshot.combined
    val target = stack.size.toFloat()
    val top = remember { Animatable(target) }
    val targetState = rememberUpdatedState(target)
    val gestureState = remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<Float?>(null) }
    var settleEpoch by remember { mutableIntStateOf(0) }
    val corner = rememberScreenCorner()
    val stores: PageStores = viewModel()
    val parent = LocalLifecycleOwner.current
    val parentState = parent.lifecycle.currentStateFlow.collectAsState()
    val hostView = LocalView.current
    val autoNamespace = rememberSaveable { "stack-${UUID.randomUUID()}" }
    val effectiveNamespace = if (storeNamespace == "default") autoNamespace else storeNamespace
    val at = remember { mutableStateOf(Offset.Zero) }
    val width = remember { mutableIntStateOf(0) }

    fun storeKeyFor(pageId: String): PageStoreKey = PageStoreKey(effectiveNamespace, pageId)
    fun saveableKeyFor(pageId: String): String = "$effectiveNamespace:$pageId"

    // 页面栈永久离开组合时按私有命名空间清理残留 ViewModelStore；配置变更（转屏）期间保留。
    DisposableEffect(stores, effectiveNamespace, storeNamespace) {
        onDispose {
            val changingConfig = findActivity(hostView.context)?.isChangingConfigurations == true
            if (storeNamespace == "default" && !changingConfig) {
                stores.clearNamespace(effectiveNamespace)
            }
        }
    }

    fun dropLeaving() {
        val current = holder.committed ?: return
        if (current.leaving.isEmpty()) return
        val leavingSnapshot = current.leaving
        val activeKeys = current.entries.mapTo(HashSet()) { it.key }
        holder.committed = current.copy(leaving = emptyList(), combined = current.entries, snapFrom = null)
        leavingSnapshot.forEach { entry ->
            stores.clear(storeKeyFor(entry.storeKeyId))
            if (entry.key !in activeKeys) {
                onDropOrigin(entry.key)
            }
        }
        version++
    }

    // 统一动画写入入口：将 gesture、reduceMotion 与单调递增 settleEpoch 纳入键集，
    // 即使预测式返回在同帧内开始并取消导致布尔状态合并，仍能可靠重新归位到最新 target，杜绝半滑锁死。
    LaunchedEffect(target, entries, gestureState.value, reduceMotion, settleEpoch) {
        if (gestureState.value) return@LaunchedEffect
        val snapFrom = holder.committed?.snapFrom
        if (snapFrom != null) {
            top.snapTo(snapFrom)
            holder.committed = holder.committed?.copy(snapFrom = null)
        }
        val v = release
        release = null
        val fromRest = v == null && abs(top.velocity) < 0.01f && abs(top.value - top.value.roundToInt()) < 0.01f
        val spec = when {
            reduceMotion -> snap()
            fromRest -> PageMotion.Step
            else -> PageMotion.Settle
        }
        if (top.value != target) top.animateTo(target, spec, initialVelocity = v ?: top.velocity)
        dropLeaving()
    }

    var backEpoch by remember { mutableIntStateOf(0) }
    val latestOnBack by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled = gestureEnabled) { events ->
        val myEpoch = ++backEpoch
        val start = targetState.value
        gestureState.value = true
        var lastP = 0f
        var lastT = 0L
        var velocity = 0f
        var startX = Float.NaN
        var committed = false
        try {
            events.collect { e ->
                if (myEpoch != backEpoch) return@collect
                if (startX.isNaN()) startX = e.touchX
                val p = computePredictiveBackProgress(
                    touchX = e.touchX,
                    startX = startX,
                    widthPx = width.intValue,
                    swipeEdge = e.swipeEdge,
                    fallbackProgress = e.progress,
                )
                val now = System.nanoTime()
                if (lastT != 0L) {
                    val dt = (now - lastT) / 1e9f
                    if (dt > 0f) velocity = 0.6f * velocity + 0.4f * ((p - lastP) / dt)
                }
                lastP = p
                lastT = now
                top.snapTo(if (reduceMotion) start else start - p)
            }
            committed = (myEpoch == backEpoch)
        } catch (ce: CancellationException) {
            committed = false
            throw ce
        } finally {
            // 无论正常提交、手势取消还是后续 onBack 被拦截，均清空手势态并递增 settleEpoch 唤醒统一归位 Effect
            if (myEpoch == backEpoch) {
                release = if (committed && lastT != 0L) -velocity.coerceAtLeast(0f) else null
                gestureState.value = false
                settleEpoch++
            }
        }
        if (committed) {
            latestOnBack()
        }
    }

    // 哪些位置上的页是从卡片打开的：它下面那一页被盖住时不平移
    val fromCard = if (entries.any { it.origin != null }) {
        entries.filter { it.origin != null }.mapTo(HashSet()) { it.index }
    } else {
        emptySet()
    }
    Box(modifier.fillMaxSize().onGloballyPositioned { at.value = it.positionInRoot(); width.intValue = it.size.width }) {
        if (base != null) {
            val baseStoreKey = storeKeyFor("base")
            key(baseStoreKey) {
                val (placed, shown) = rememberLayerState(0, top, targetState, gestureState)
                val baseContent = remember(base, shown) {
                    @Composable { base(shown) }
                }
                PageHost(
                    index = 0,
                    leaving = false,
                    storeKey = baseStoreKey,
                    origin = null,
                    originCornerRadiusDp = 20f,
                    coveredByCard = 1 in fromCard,
                    placed = placed,
                    shown = shown,
                    top = top,
                    target = targetState,
                    gestureState = gestureState,
                    corner = corner,
                    at = at,
                    ground = c.ground,
                    stores = stores,
                    parentState = parentState,
                    content = baseContent,
                )
            }
        }
        entries.forEach { entry ->
            // 离栈顶太远的页放掉组合，状态留在 saved 里
            if (entry.index >= target - KEEP || entry.leaving) {
                val scopedStoreKey = storeKeyFor(entry.storeKeyId)
                val saveableKey = saveableKeyFor(entry.storeKeyId)
                key(scopedStoreKey) {
                    val (placed, shown) = rememberLayerState(entry.index, top, targetState, gestureState)
                    val pageContent = remember(saveableKey, entry.route, entry.index, saved, page) {
                        @Composable {
                            CompositionLocalProvider(LocalPageRoute provides entry.route, LocalPageDepth provides entry.index) {
                                saved.SaveableStateProvider(saveableKey) { page(entry.route) }
                            }
                        }
                    }
                    PageHost(
                        index = entry.index,
                        leaving = entry.leaving,
                        storeKey = scopedStoreKey,
                        origin = entry.origin,
                        originCornerRadiusDp = entry.cornerRadiusDp,
                        coveredByCard = (entry.index + 1) in fromCard,
                        placed = placed,
                        shown = shown,
                        top = top,
                        target = targetState,
                        gestureState = gestureState,
                        corner = corner,
                        at = at,
                        ground = c.ground,
                        stores = stores,
                        parentState = parentState,
                        content = pageContent,
                    )
                }
            }
        }
    }
}

/** 栈顶以下保留组合的层数（避免常规 10 层以内连续 Push/Pop 触发同步淘汰与重建抖动，深栈状态仍由 saved 持久化）。 */
private const val KEEP = 10

/**
 * 这一层的两个状态（derivedStateOf：位置每帧都算，只有跨过边界时才通知）：
 * - placed：要不要摆放。离栈顶不到一格的都摆放，包括正好被栈顶盖住的那一页；再往下的页不摆放。
 * - shown：要不要画出来。在屏幕上、或者马上要露出来（正在拖返回、刚开始退出）。
 */
@Composable
private fun rememberLayerState(index: Int, top: Animatable<Float, *>, target: State<Float>, gestureState: State<Boolean>): Pair<State<Boolean>, State<Boolean>> {
    val idx by rememberUpdatedState(index)
    return remember(top, target, gestureState) {
        derivedStateOf { (top.value - idx).let { it >= -1f && it <= 1.0005f } } to
            derivedStateOf {
                val d = top.value - idx
                (d >= -1f && d < 0.999f) || (d <= 1.0005f && (gestureState.value || abs(top.value - target.value) > 0.001f))
            }
    }
}

/**
 * 一层：自己的生命周期和 ViewModel 存储；自己画底色（转场时不透明）。
 * - 普通的页：按栈顶位置整页平移（RTL 自动镜像）；被盖住时退移 1/4、盖遮罩；在最上面并且在动时按屏幕圆角裁剪。
 * - 从卡片打开的页（[origin]）：从卡片的位置和大小展开到整屏（按宽度等比缩放，裁成圆角矩形），下层不平移、只盖遮罩。
 * - 顶层页面通过满屏 `PointerInputModifierNode` 阻断向底层兄弟页的点穿，隐藏下层页面在 `Initial` 拦截指针并隐藏无障碍语义，彻底杜绝点穿。
 */
@Composable
private fun PageHost(
    index: Int,
    leaving: Boolean,
    storeKey: PageStoreKey,
    origin: Rect?,
    originCornerRadiusDp: Float,
    coveredByCard: Boolean,
    placed: State<Boolean>,
    shown: State<Boolean>,
    top: Animatable<Float, *>,
    target: State<Float>,
    gestureState: State<Boolean>,
    corner: Float,
    at: State<Offset>,
    ground: Color,
    stores: PageStores,
    parentState: State<Lifecycle.State>,
    content: @Composable () -> Unit,
) {
    val owner = remember(storeKey) { PageOwner(stores.of(storeKey)) }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dirSign = if (isRtl) -1f else 1f
    val indexState = rememberUpdatedState(index)
    val leavingState = rememberUpdatedState(leaving)
    val interactiveState = remember(top, target, gestureState) {
        derivedStateOf {
            !leavingState.value &&
                !gestureState.value &&
                target.value == indexState.value.toFloat() &&
                abs(top.value - target.value) < PageMotion.SETTLED
        }
    }
    LaunchedEffect(owner, parentState) {
        snapshotFlow {
            val settledTop = !leavingState.value &&
                !gestureState.value &&
                indexState.value.toFloat() == target.value &&
                abs(top.value - target.value) < PageMotion.SETTLED
            minOf(parentState.value, if (settledTop) Lifecycle.State.RESUMED else Lifecycle.State.STARTED)
        }.collect { owner.moveTo(it) }
    }
    DisposableEffect(owner) { onDispose { owner.moveTo(Lifecycle.State.DESTROYED) } }
    // 转场滑移裁剪使用 G² 连续曲率圆角，对齐全局 Clear.shapes（静止态 clip=false 零额外开销）
    val shapes = Clear.shapes
    val localDensity = LocalDensity.current
    val slide = remember(shapes, corner, localDensity) {
        if (corner > 0f) shapes.rounded(with(localDensity) { corner.toDp() }) else shapes.segmentMiddle
    }
    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                if (!placed.value && constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
                    return@layout layout(constraints.maxWidth, constraints.maxHeight) { }
                }
                val p = measurable.measure(constraints)
                layout(p.width, p.height) {
                    if (placed.value) {
                        p.placeWithLayer(0, 0) {
                            val hidden = !shown.value
                            val d = top.value - index
                            val w = p.width.toFloat()
                            val h = p.height.toFloat()
                            if (d <= 0f) {
                                val moving = d < -0.0005f
                                val q = (1f + d).coerceIn(0f, 1f)
                                val s = if (origin != null && moving) cardExpandScale(origin, w, h, q) else 0f
                                if (origin != null && s > 0f) {
                                    val offset = at.value
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = s
                                    scaleY = s
                                    translationX = lerp(origin.left - offset.x, 0f, q)
                                    translationY = lerp(origin.top - offset.y, 0f, q)
                                    val clipH = lerp(origin.height / s, h, q)
                                    val r = lerp(originCornerRadiusDp * density, corner, q) / s
                                    shape = CardExpandShapes(clipH, r)
                                    clip = true
                                    alpha = if (hidden) 0f else (q / 0.25f).coerceIn(0f, 1f)
                                } else {
                                    transformOrigin = TransformOrigin.Center
                                    scaleX = 1f
                                    scaleY = 1f
                                    translationY = 0f
                                    translationX = dirSign * ((-d).coerceIn(0f, 1f) * w).roundToInt().toFloat()
                                    alpha = if (hidden) 0f else 1f
                                    shape = slide
                                    clip = moving && corner > 0f
                                }
                            } else {
                                translationX = if (coveredByCard) 0f else -dirSign * PageMotion.PARALLAX * d.coerceIn(0f, 1f) * w
                                alpha = if (hidden) 0f else 1f
                                clip = false
                            }
                        }
                    }
                }
            }
            .semantics {
                if (!interactiveState.value) hideFromAccessibility()
            }
            // 仅当前稳定栈顶页可交互；转场中的下层/离场页在 Initial 阶段主动拦截并消费全部触摸且隐藏无障碍语义，彻底杜绝背景页误触与 Modifier 链重建抖动。
            .pointerInput(interactiveState) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (!interactiveState.value) {
                            event.changes.forEach { change ->
                                if (!change.isConsumed) change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        CompositionLocalProvider(
            LocalLifecycleOwner provides owner.lifecycleOwner(),
            LocalViewModelStoreOwner provides owner.viewModelStoreOwner(),
            LocalPageGroundDrawn provides true,
        ) {
            Box(Modifier.fillMaxSize().background(ground)) { content() }
        }
        // 被盖住时的遮罩：只改图层透明度，停在栈顶时是 0（不画），避免 drawWithContent 每帧重录整页 DisplayList
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = PageMotion.DIM * (top.value - index).coerceIn(0f, 1f) }.background(Color.Black),
        )
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** 页面或来源卡片尚无有效有限尺寸时返回 0，退回普通平移转场，彻底防御 NaN/无穷/除零（CK28-10）。 */
internal fun cardExpandScale(o: Rect, w: Float, h: Float, q: Float): Float {
    if (!w.isFinite() || !h.isFinite() || !q.isFinite()) return 0f
    if (!o.left.isFinite() || !o.top.isFinite() || !o.width.isFinite() || !o.height.isFinite()) return 0f
    if (w <= 0f || h <= 0f || o.width <= 0f || o.height <= 0f) return 0f
    val scale = lerp(o.width / w, 1f, q)
    return if (scale.isFinite() && scale > 0f) scale else 0f
}

/**
 * 不可变卡片展开裁剪形状（v2.8.0，CK28-09 9.5 稳定态重构）：
 * 彻底消除双槽可变 `MutableRectShape` 交替复用的轮廓竞态风险，对非法/非有限输入安全退化为普通矩形轮廓。
 */
@Immutable
internal data class CardExpandShapes(
    val heightPx: Float,
    val radiusPx: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        if (!size.width.isFinite() || !size.height.isFinite() || size.width <= 0f || size.height <= 0f) {
            return Outline.Rectangle(Rect.Zero)
        }
        if (!heightPx.isFinite() || heightPx <= 0f) {
            return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        }
        val clampedH = heightPx.coerceIn(0f, size.height)
        val clampedR = if (radiusPx.isFinite() && radiusPx > 0f) {
            radiusPx.coerceAtMost(minOf(size.width, clampedH) / 2f)
        } else {
            0f
        }
        return if (clampedR <= 0f) {
            Outline.Rectangle(Rect(0f, 0f, size.width, clampedH))
        } else {
            Outline.Rounded(RoundRect(0f, 0f, size.width, clampedH, CornerRadius(clampedR)))
        }
    }
}
