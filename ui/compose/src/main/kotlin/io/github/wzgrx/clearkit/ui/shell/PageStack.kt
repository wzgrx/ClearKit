package io.github.wzgrx.clearkit.ui.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.RoundedCorner
import android.view.View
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.platform.LocalConfiguration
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
import java.util.UUID
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.abs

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

/** 栈里的一页（不可变快照，彻底兼容 Compose 1.10 Pausable Composition）。 */
internal data class StackEntry(
    val key: String,
    val route: String,
    val index: Int,
    val origin: Rect?,
    val cornerRadiusDp: Float = 20f,
    val leaving: Boolean = false,
)

/** 不可变页面栈快照：纯函数计算、SideEffect 提交，组合中断回滚不污染内部状态。 */
internal data class PresentedSnapshot(
    val last: List<Pair<String, String>>,
    val entries: List<StackEntry>,
    val leaving: List<StackEntry>,
    val combined: List<StackEntry>,
    val snapFrom: Float?,
)

/** 纯函数计算页面栈的下一帧展示列表（无副作用，可 JVM 单测且完全兼容 Pausable Composition）。 */
internal fun computePresentedSnapshot(
    prev: PresentedSnapshot?,
    stack: List<String>,
    originOf: (String) -> Rect?,
    cornerRadiusOf: (String) -> Float = { 20f },
): PresentedSnapshot {
    val desired = stack.mapIndexed { i, r -> pageKey(i + 1, r) to r }
    if (prev != null && desired == prev.last) return prev
    val prevEntries = prev?.entries ?: emptyList()
    val prevLeaving = prev?.leaving ?: emptyList()
    val known = (prevEntries + prevLeaving).associateBy { it.key }
    val next = desired.mapIndexed { i, (k, r) ->
        val old = known[k]
        StackEntry(
            key = k,
            route = r,
            index = i + 1,
            origin = old?.origin ?: originOf(k),
            cornerRadiusDp = old?.cornerRadiusDp ?: cornerRadiusOf(k),
            leaving = false,
        )
    }
    val nextKeys = next.mapTo(HashSet()) { it.key }
    val keptLeaving = prevLeaving.filter { it.key !in nextKeys }
    val removedRaw = prevEntries.filter { it.key !in nextKeys }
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

private class PresentedHolder {
    var committed: PresentedSnapshot? = null
}

/** 每页的 ViewModel 存储，放在 Activity 的 ViewModel 里：转屏不丢；页离开返回栈时清掉。 */
internal class PageStores : ViewModel() {
    private val stores = HashMap<String, ViewModelStore>()
    fun of(key: String): ViewModelStore = stores.getOrPut(key) { ViewModelStore() }
    fun clear(key: String) { stores.remove(key)?.clear() }
    fun clearNamespace(namespace: String) {
        val prefix = "$namespace:"
        val doomed = stores.keys.filter { it.startsWith(prefix) }
        doomed.forEach { stores.remove(it)?.clear() }
    }
    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

/** 一页自己的生命周期（到位的栈顶 RESUMED，见 [PageMotion.SETTLED]；其余留在组合里的 STARTED，不超过 Activity 的）和 ViewModel 存储。 */
internal class PageOwner(
    override val viewModelStore: ViewModelStore,
    registryFactory: (LifecycleOwner) -> LifecycleRegistry = ::LifecycleRegistry,
) : LifecycleOwner, ViewModelStoreOwner {
    val registry = registryFactory(this)
    override val lifecycle: Lifecycle get() = registry

    /**
     * 安全迁移生命周期状态：
     * - 已处于 `DESTROYED` 或目标与当前一致时直接忽略，并阻止逆向退回 `INITIALIZED`；
     * - 若在 `INITIALIZED` 阶段提前销毁，确定性地经 `CREATED -> DESTROYED` 完结生命周期，
     *   确保提前注册的观察者与 `lifecycleScope` 协程全部收到销毁通知并释放，同时不触发 `IllegalStateException`。
     */
    fun moveTo(next: Lifecycle.State) {
        val current = registry.currentState
        if (current == Lifecycle.State.DESTROYED || current == next) return
        if (next == Lifecycle.State.INITIALIZED) return
        if (current == Lifecycle.State.INITIALIZED && next == Lifecycle.State.DESTROYED) {
            registry.currentState = Lifecycle.State.CREATED
            if (registry.currentState != Lifecycle.State.DESTROYED) {
                registry.currentState = Lifecycle.State.DESTROYED
            }
            return
        }
        registry.currentState = next
    }
}

private fun findActivity(context: Context): Activity? {
    var ctx = context
    while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
    return ctx as? Activity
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
    val snapshot = remember(stack.toList(), version) {
        computePresentedSnapshot(holder.committed, stack, originOf, originCornerRadiusOf)
    }
    SideEffect {
        holder.committed = snapshot
    }
    val entries = snapshot.combined
    val target = stack.size.toFloat()
    val top = remember { Animatable(target) }
    val targetState = rememberUpdatedState(target)
    var gesture by remember { mutableStateOf(false) }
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

    fun namespacedKey(pageKey: String): String = "$effectiveNamespace:$pageKey"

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
        val keys = current.leaving.map { it.key }
        holder.committed = current.copy(leaving = emptyList(), combined = current.entries, snapFrom = null)
        keys.forEach { k ->
            stores.clear(namespacedKey(k))
            onDropOrigin(k)
        }
        version++
    }

    // 统一动画写入入口：将 gesture、reduceMotion 与单调递增 settleEpoch 纳入键集，
    // 即使预测式返回在同帧内开始并取消导致布尔状态合并，仍能可靠重新归位到最新 target，杜绝半滑锁死。
    LaunchedEffect(target, entries, gesture, reduceMotion, settleEpoch) {
        if (gesture) return@LaunchedEffect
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

    PredictiveBackHandler(enabled = gestureEnabled) { events ->
        val start = targetState.value
        gesture = true
        var lastP = 0f
        var lastT = 0L
        var velocity = 0f
        var startX = Float.NaN
        var committed = false
        try {
            events.collect { e ->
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
            committed = true
        } finally {
            // 无论正常提交、手势取消还是后续 onBack 被拦截，均清空手势态并递增 settleEpoch 唤醒统一归位 Effect
            release = if (committed && lastT != 0L) -velocity.coerceAtLeast(0f) else null
            gesture = false
            settleEpoch++
        }
        onBack()
    }

    // 哪些位置上的页是从卡片打开的：它下面那一页被盖住时不平移
    val fromCard = entries.filter { it.origin != null }.mapTo(HashSet()) { it.index }
    Box(modifier.fillMaxSize().onGloballyPositioned { at.value = it.positionInRoot(); width.intValue = it.size.width }) {
        if (base != null) {
            key(namespacedKey("base")) {
                val (placed, shown) = rememberLayerState(0, top, targetState) { gesture }
                PageHost(
                    index = 0,
                    leaving = false,
                    storeKey = namespacedKey("base"),
                    origin = null,
                    originCornerRadiusDp = 20f,
                    coveredByCard = 1 in fromCard,
                    placed = placed,
                    shown = shown,
                    top = top,
                    target = targetState,
                    gesture = { gesture },
                    corner = corner,
                    at = at,
                    ground = c.ground,
                    stores = stores,
                    parentState = parentState,
                ) { base(shown) }
            }
        }
        entries.forEach { entry ->
            // 离栈顶太远的页放掉组合，状态留在 saved 里
            if (entry.index >= target - KEEP || entry.leaving) {
                val scopedKey = namespacedKey(entry.key)
                key(scopedKey) {
                    val (placed, shown) = rememberLayerState(entry.index, top, targetState) { gesture }
                    PageHost(
                        index = entry.index,
                        leaving = entry.leaving,
                        storeKey = scopedKey,
                        origin = entry.origin,
                        originCornerRadiusDp = entry.cornerRadiusDp,
                        coveredByCard = (entry.index + 1) in fromCard,
                        placed = placed,
                        shown = shown,
                        top = top,
                        target = targetState,
                        gesture = { gesture },
                        corner = corner,
                        at = at,
                        ground = c.ground,
                        stores = stores,
                        parentState = parentState,
                    ) {
                        CompositionLocalProvider(LocalPageRoute provides entry.route, LocalPageDepth provides entry.index) {
                            saved.SaveableStateProvider(scopedKey) { page(entry.route) }
                        }
                    }
                }
            }
        }
    }
}

/** 栈顶以下保留组合的层数。 */
private const val KEEP = 4

/**
 * 这一层的两个状态（derivedStateOf：位置每帧都算，只有跨过边界时才通知）：
 * - placed：要不要摆放。离栈顶不到一格的都摆放，包括正好被栈顶盖住的那一页；再往下的页不摆放。
 * - shown：要不要画出来。在屏幕上、或者马上要露出来（正在拖返回、刚开始退出）。
 */
@Composable
private fun rememberLayerState(index: Int, top: Animatable<Float, *>, target: State<Float>, gesture: () -> Boolean): Pair<State<Boolean>, State<Boolean>> {
    val idx by rememberUpdatedState(index)
    return remember {
        derivedStateOf { (top.value - idx).let { it >= -1f && it <= 1.0005f } } to
            derivedStateOf {
                val d = top.value - idx
                (d >= -1f && d < 0.999f) || (d <= 1.0005f && (gesture() || abs(top.value - target.value) > 0.001f))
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
    storeKey: String,
    origin: Rect?,
    originCornerRadiusDp: Float,
    coveredByCard: Boolean,
    placed: State<Boolean>,
    shown: State<Boolean>,
    top: Animatable<Float, *>,
    target: State<Float>,
    gesture: () -> Boolean,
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
    val interactive by remember(index, leaving) {
        derivedStateOf {
            !leaving &&
                !gesture() &&
                target.value == index.toFloat() &&
                abs(top.value - target.value) < PageMotion.SETTLED
        }
    }
    LaunchedEffect(owner, index, leaving, parentState) {
        snapshotFlow {
            val settledTop = !leaving &&
                !gesture() &&
                index.toFloat() == target.value &&
                abs(top.value - target.value) < PageMotion.SETTLED
            minOf(parentState.value, if (settledTop) Lifecycle.State.RESUMED else Lifecycle.State.STARTED)
        }.collect { owner.moveTo(it) }
    }
    DisposableEffect(owner) { onDispose { owner.moveTo(Lifecycle.State.DESTROYED) } }
    val slideDensity = LocalDensity.current
    val slideShapes = Clear.shapes
    val slide = remember(corner, slideDensity, slideShapes) {
        with(slideDensity) { slideShapes.rounded(corner.toDp()) }
    }
    val cardShapes = remember { CardExpandShapes() }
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
                                    shape = cardShapes.next(clipH, r)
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
            .then(if (!interactive) Modifier.semantics { hideFromAccessibility() } else Modifier)
            // 仅当前稳定栈顶页可交互；转场中的下层/离场页在 Initial 阶段主动拦截并消费全部触摸且隐藏无障碍语义，彻底杜绝背景页误触。
            .pointerInput(interactive) {
                if (!interactive) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { change ->
                                if (!change.isConsumed) change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalViewModelStoreOwner provides owner, LocalPageGroundDrawn provides true) {
            Box(Modifier.fillMaxSize().background(ground)) { content() }
        }
        // 被盖住时的遮罩：只改图层透明度，停在栈顶时是 0（不画）
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = PageMotion.DIM * (top.value - index).coerceIn(0f, 1f) }.background(Color.Black),
        )
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** 页面或来源卡片尚无有效尺寸时返回 0，走普通平移，避免缩放和裁剪时除零。 */
internal fun cardExpandScale(o: Rect, w: Float, h: Float, q: Float): Float =
    if (w > 0f && h > 0f && o.width > 0f && o.height > 0f) lerp(o.width / w, 1f, q) else 0f

/** 每页交替使用两个裁剪形状，让图层识别引用变化并刷新轮廓，避免每帧创建 Shape。 */
internal class CardExpandShapes {
    private val shapes = Array(2) { MutableRectShape() }
    private var slot = 0

    fun next(height: Float, radius: Float): Shape {
        val shape = shapes[slot]
        slot = 1 - slot
        shape.update(height, radius)
        return shape
    }
}

private class MutableRectShape : Shape {
    private var height: Float = 0f
    private var radius: Float = 0f

    fun update(height: Float, radius: Float) {
        this.height = height
        this.radius = radius
    }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(0f, 0f, size.width, height.coerceAtMost(size.height), CornerRadius(radius)))
}

private fun readScreenCornerPx(view: View): Float =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        view.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f
    } else {
        0f
    }

/**
 * 动态读取屏幕圆角半径（像素，v2.5.0）：
 * 订阅布局与 Insets/配置变化而不覆写 Compose 内置 `OnApplyWindowInsetsListener`，
 * 自动适配首帧延迟就绪与折叠屏内外屏实时切换。
 */
@Composable
private fun rememberScreenCorner(): Float {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val insetTop = WindowInsets.safeDrawing.getTop(density)
    val insetBottom = WindowInsets.safeDrawing.getBottom(density)
    var corner by remember(view) { mutableFloatStateOf(readScreenCornerPx(view)) }

    SideEffect {
        val current = readScreenCornerPx(view)
        if (current != corner) corner = current
    }

    DisposableEffect(view, configuration, insetTop, insetBottom) {
        val listener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val updated = readScreenCornerPx(v)
            if (updated != corner) corner = updated
        }
        view.addOnLayoutChangeListener(listener)
        val initial = readScreenCornerPx(view)
        if (initial != corner) corner = initial
        onDispose {
            view.removeOnLayoutChangeListener(listener)
        }
    }
    return corner
}
