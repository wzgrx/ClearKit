package io.github.wzgrx.clearkit.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import io.github.wzgrx.clearkit.ui.components.ClearConfirmSheet
import io.github.wzgrx.clearkit.ui.components.PillStyle
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 页面间跳转：[open] 压一页，[back] 退一页（栈底时退出单页入口），支持 [popUpTo] 与类型安全结果回传 [popWithResult]/[consumeResult]/[consumeResultTyped]。 */
@Stable
class Navigator(
    private val stack: MutableList<String>,
    private val onExit: (() -> Unit)?,
    /** 一页离开返回栈（退回、被换掉）时调用，丢掉它记住的滚动位置等状态。 */
    private val onDrop: (String) -> Unit = {},
) {
    /** 可观察栈版本号：即使调用方传入普通 `MutableList`，组合内读取 [top]/[depth] 也能稳定触发重组。 */
    private var stackRevision by mutableIntStateOf(0)
    internal val revision: Int get() = stackRevision

    /** 栈条目单调递增唯一标识，用于区分同深度、同路由替换后的页面所有权。 */
    private var nextEntryId = 1L
    private val entryIds = ArrayList<Long>(stack.size).apply {
        repeat(stack.size) { add(nextEntryId++) }
    }

    private fun syncEntryIds() {
        while (entryIds.size < stack.size) {
            entryIds.add(nextEntryId++)
        }
        while (entryIds.size > stack.size) {
            entryIds.removeAt(entryIds.lastIndex)
        }
    }

    val top: String?
        get() {
            val ignored = stackRevision
            return stack.lastOrNull()
        }

    val depth: Int
        get() {
            val ignored = stackRevision
            return stack.size
        }

    @get:Synchronized
    internal val topEntryId: Long? get() = entryIdAt(stack.lastIndex)

    @Synchronized
    internal fun entryIdAt(index: Int): Long? {
        val ignored = stackRevision
        syncEntryIds()
        return entryIds.getOrNull(index)
    }

    @Synchronized
    internal fun isStillTopEntry(
        expectedEntryId: Long?,
        expectedDepth: Int,
        expectedRoute: String?,
    ): Boolean {
        val ignored = stackRevision
        syncEntryIds()
        if (stack.size != expectedDepth) return false
        if (stack.lastOrNull() != expectedRoute) return false
        return entryIds.lastOrNull() == expectedEntryId
    }

    internal fun forceIfTopEntry(
        expectedEntryId: Long?,
        expectedDepth: Int,
        expectedRoute: String?,
    ): Boolean {
        val dropped = synchronized(this) {
            if (!isStillTopEntry(expectedEntryId, expectedDepth, expectedRoute)) return false
            popEntry()
        }
        finishPop(dropped)
        return true
    }

    /** 从卡片打开的页：卡片在屏幕上的位置（根布局坐标、像素）与圆角半径（dp），转场从那里展开、返回时缩回去。 */
    private val origins = HashMap<String, Rect>()
    private val originCorners = HashMap<String, Float>()

    /** 页面间一次性结果回传槽位（使用可观察快照映射，满足 `@Stable` 契约）。 */
    private val results = mutableStateMapOf<String, Any?>()

    /** 压一页；[origin] 是点的那张卡片的位置（见 [Modifier.cardOrigin]），给了就从卡片展开，不给就从右边滑进来。默认禁止对栈顶同路由重复压栈。 */
    @Synchronized
    fun open(
        route: String,
        origin: Rect? = null,
        allowDuplicate: Boolean = false,
        originCornerRadiusDp: Float = 20f,
    ) {
        if (!allowDuplicate && stack.lastOrNull() == route) return
        guard = null
        syncEntryIds()
        val key = pageKey(stack.size + 1, route)
        if (origin != null) {
            origins[key] = origin
            originCorners[key] = if (originCornerRadiusDp.isFinite()) originCornerRadiusDp.coerceAtLeast(0f) else 20f
        } else {
            origins.remove(key)
            originCorners.remove(key)
        }
        stack += route
        entryIds += nextEntryId++
        stackRevision++
    }

    /** 便捷重载：直接传入 [CardOrigin]，同时传递卡片屏幕位置与圆角半径。 */
    fun open(route: String, origin: CardOrigin, allowDuplicate: Boolean = false) {
        open(
            route = route,
            origin = origin.rect,
            allowDuplicate = allowDuplicate,
            originCornerRadiusDp = origin.cornerRadiusDp,
        )
    }

    /** [key] 这一页是从哪张卡片打开的（给 [PageStack] 的 originOf）。 */
    fun originOf(key: String): Rect? = origins[key]

    /** [key] 这一页来源卡片的圆角半径（dp，默认 20dp 对齐 `CardRadius`）。 */
    fun originCornerRadiusDpOf(key: String): Float = originCorners[key] ?: 20f

    /** 退出动画结束后回收来源卡片位置，避免深栈长期使用累积残留条目。 */
    fun pruneOrigin(key: String) {
        origins.remove(key)
        originCorners.remove(key)
    }

    /** 退回栈底（页签页）：先完成返回栈清空再派发 [onDrop]，避免回调重入导致越界。 */
    fun clear() {
        val droppedKeys = synchronized(this) {
            guard = null
            if (stack.isEmpty()) return
            val keys = ArrayList<String>(stack.size)
            while (stack.isNotEmpty()) {
                keys += pageKey(stack.size, stack.last())
                stack.removeAt(stack.lastIndex)
            }
            entryIds.clear()
            stackRevision++
            keys
        }
        droppedKeys.forEach(::drop)
    }

    /**
     * 退栈至最近一次出现的 [route]（v2.5.0 / v2.6.0）：
     * - [inclusive] 为 false 时停留在 [route] 页本身（若已在栈顶则为空操作，保留当前离开守卫）；
     * - [inclusive] 为 true 时连同 [route] 一并弹出；
     * - 栈中找不到 [route] 时不做修改并返回 false；
     * - 先完成全部栈移除再派发 [onDrop]，防止回调重入越界。
     */
    fun popUpTo(route: String, inclusive: Boolean = false): Boolean {
        val droppedKeys = synchronized(this) {
            val idx = stack.lastIndexOf(route)
            if (idx < 0) return false
            val targetSize = if (inclusive) idx else idx + 1
            if (targetSize >= stack.size) return true
            guard = null
            syncEntryIds()
            val keys = ArrayList<String>(stack.size - targetSize)
            while (stack.size > targetSize) {
                keys += pageKey(stack.size, stack.last())
                stack.removeAt(stack.lastIndex)
                entryIds.removeAt(entryIds.lastIndex)
            }
            stackRevision++
            keys
        }
        droppedKeys.forEach(::drop)
        if (onExit != null && stack.isEmpty()) {
            onExit.invoke()
        }
        return true
    }

    /** 换掉当前页（不留在返回栈里）；先完成栈替换再派发 [onDrop]，避免重入越界。 */
    fun replace(route: String) {
        val oldKey = synchronized(this) {
            guard = null
            syncEntryIds()
            if (stack.isEmpty()) {
                stack += route
                entryIds += nextEntryId++
                stackRevision++
                return
            }
            val key = pageKey(stack.size, stack.last())
            stack[stack.lastIndex] = route
            entryIds[entryIds.lastIndex] = nextEntryId++
            stackRevision++
            key
        }
        drop(oldKey)
    }

    /** 写入一条可供上层页面消费的结果载荷。 */
    @Synchronized
    fun setResult(key: String, value: Any?) {
        results[key] = value
    }

    /** 写入结果并立即退出当前页（跳过离开守卫，适合二级筛选/选择页回传结果）。 */
    fun popWithResult(key: String, value: Any?) {
        val dropped = synchronized(this) {
            Snapshot.withMutableSnapshot {
                results[key] = value
                popEntry()
            }
        }
        finishPop(dropped)
    }

    /**
     * 读取并移除 [key] 对应的页面回传结果（旧版无类型反射重载，仅作二进制兼容保留）。
     * 因 JVM 泛型擦除无法在函数内执行运行时类型校验，需安全校验类型时请优先使用 [consumeResult]`(key, clazz)` 或 [consumeResultTyped]。
     */
    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T> consumeResult(key: String): T? = results.remove(key) as T?

    /**
     * 类型安全地读取并消费 [key] 对应的页面回传结果（v2.6.0）：
     * - 值存在且符合 [clazz]（自动兼容基本类型与装箱类）时移除并返回；
     * - 类型不匹配时**保留原值不删除**并返回 `null`，避免错误消费导致载荷丢失或 `ClassCastException`。
     */
    @Synchronized
    fun <T : Any> consumeResult(key: String, clazz: Class<T>): T? {
        if (!results.containsKey(key)) return null
        val raw = results[key]
        if (raw == null) {
            results.remove(key)
            return null
        }
        val target = boxedClass(clazz)
        if (!target.isInstance(raw)) return null
        results.remove(key)
        @Suppress("UNCHECKED_CAST")
        return target.cast(raw) as T
    }

    /** 类型安全地读取并消费 [key] 对应的页面回传结果（内联实化泛型版，类型不匹配时不删值且返回 `null`）。 */
    inline fun <reified T : Any> consumeResultTyped(key: String): T? =
        consumeResult(key, T::class.javaObjectType)

    /** 检查是否存在尚未消费的回传结果键。 */
    fun hasResult(key: String): Boolean = results.containsKey(key)

    /** 当前页的离开确认：返回 false 表示先不走（页面自己弹确认）。有确认时系统返回手势不跟手（外壳读它）。 */
    var guard: (() -> Boolean)? by mutableStateOf(null)

    fun back() {
        if (guard?.invoke() == false) return
        force()
    }

    /** 不经过离开确认直接返回（确认“放弃修改”之后用）；先移栈再派发 [onDrop] 防重入越界。 */
    fun force() {
        finishPop(synchronized(this) { popEntry() })
    }

    /** 持锁更新栈和条目标识，释放锁并提交快照后再通知调用方。 */
    private fun popEntry(): String? {
        guard = null
        if (stack.isEmpty() || (onExit != null && stack.size == 1)) return null
        syncEntryIds()
        val key = pageKey(stack.size, stack.last())
        stack.removeAt(stack.lastIndex)
        entryIds.removeAt(entryIds.lastIndex)
        stackRevision++
        return key
    }

    private fun finishPop(key: String?) {
        if (key != null) drop(key) else onExit?.invoke()
    }

    private fun drop(key: String) {
        onDrop(key)
        // 来源位置留到退出动画画完（缩回卡片要用），由 PageStack 动画结束后调用 pruneOrigin 清理
    }

    private fun boxedClass(clazz: Class<*>): Class<*> = if (!clazz.isPrimitive) clazz else when (clazz) {
        Boolean::class.javaPrimitiveType -> Boolean::class.javaObjectType
        Byte::class.javaPrimitiveType -> Byte::class.javaObjectType
        Char::class.javaPrimitiveType -> Char::class.javaObjectType
        Short::class.javaPrimitiveType -> Short::class.javaObjectType
        Int::class.javaPrimitiveType -> Int::class.javaObjectType
        Long::class.javaPrimitiveType -> Long::class.javaObjectType
        Float::class.javaPrimitiveType -> Float::class.javaObjectType
        Double::class.javaPrimitiveType -> Double::class.javaObjectType
        else -> clazz
    }
}

/** 页面状态的键：同一路由在栈里不同深度是不同的页。 */
internal fun pageKey(depth: Int, route: String) = "page:$depth:$route"

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("no navigator") }

/**
 * 这一页自己的路由（页签页为空）。页面要知道“我是哪页”时用它，别用 [Navigator.top]：页签页一直留在组合里，
 * 压上二级页以后 top 是那一页的路由。
 */
val LocalPageRoute = staticCompositionLocalOf<String?> { null }

/** 这一页在栈里的位置：页签那一层是 0，压上去的第一页是 1（单页入口的栈底也是 1）。 */
val LocalPageDepth = staticCompositionLocalOf { 0 }

/** 页面栈已经给这一页画了整屏底色：页面骨架（[PageFrame] / [LazyPageFrame]）不用再画一遍（多填一整屏，GPU 每帧白做）。 */
val LocalPageGroundDrawn = staticCompositionLocalOf { false }

/** 每次询问单独记录条目，同路由替换后旧弹窗的回调也会失效。 */
internal class UnsavedEntry(private val nav: Navigator) {
    private val entryId = nav.topEntryId
    private val depth = nav.depth
    private val route = nav.top

    fun isTop(): Boolean = nav.isStillTopEntry(entryId, depth, route)
    fun leave(): Boolean = nav.forceIfTopEntry(entryId, depth, route)
}

/**
 * 未保存修改：页面有没保存的改动时，返回（页头箭头、系统返回）先弹出底部确认抽屉（[ClearConfirmSheet]）。
 * [dirty] 为 false 时直接返回；选择“放弃修改”时会先执行 [onDiscard] 回滚草稿再退出；点击遮罩或“继续编辑”安全留在当前页。
 * v2.2.0 新增可选 [onSaveAsync]（`suspend () -> Boolean`）：返回 `true` 才离页，返回 `false`（如表单校验或 RPC 失败）时自动停留在当前页供用户修正。
 * v2.6.0 补齐取消异常 `finally` 解锁 `saving` 及页面条目所有权校验，避免异步保存期间打开新页后误退新页。
 * 仅在当前页位于栈顶时接管 [Navigator.guard]：压上子页后再退回时会自动重新生效，释放时只清除自己的守卫，不误伤其它页。
 */
@Composable
fun UnsavedGuard(
    dirty: Boolean,
    onSave: (() -> Unit)? = null,
    onDiscard: (() -> Unit)? = null,
    title: String = "有未保存的修改",
    message: String = "直接离开将丢失刚才编辑的内容，可以先保存再返回。",
    onSaveAsync: (suspend () -> Boolean)? = null,
) {
    val nav = LocalNavigator.current
    val myDepth = LocalPageDepth.current
    val myRoute = LocalPageRoute.current
    val topEntryId = nav.topEntryId
    val isTop = nav.depth == myDepth && nav.top == myRoute
    val scope = rememberCoroutineScope()
    var asking by remember(nav) { mutableStateOf<UnsavedEntry?>(null) }
    var saving by remember(nav) { mutableStateOf(false) }
    DisposableEffect(nav, dirty, isTop, topEntryId, nav.revision) {
        val myGuard: (() -> Boolean)? = if (dirty && isTop) ({
            if (!saving) asking = synchronized(nav) { UnsavedEntry(nav) }
            false
        }) else null
        if (myGuard != null) {
            nav.guard = myGuard
        }
        onDispose {
            if (myGuard != null && nav.guard === myGuard) {
                nav.guard = null
            }
        }
    }
    val request = asking ?: return
    if (!saving && !request.isTop()) {
        SideEffect { if (asking === request) asking = null }
        return
    }
    fun canAct() = !saving && asking === request && request.isTop()
    fun dismiss() {
        if (!saving && asking === request) asking = null
    }
    fun discard() {
        if (!canAct()) return
        asking = null
        onDiscard?.invoke()
        request.leave()
    }
    if (onSaveAsync != null || onSave != null) {
        ClearConfirmSheet(
            title = title,
            message = message,
            onDismiss = ::dismiss,
            confirmText = if (saving) "保存中…" else "保存并离开",
            onConfirm = {
                if (!canAct()) return@ClearConfirmSheet
                if (onSaveAsync != null) {
                    saving = true
                    scope.launch {
                        try {
                            val ok = try {
                                onSaveAsync()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                false
                            }
                            asking = null
                            if (ok) request.leave()
                        } finally {
                            saving = false
                        }
                    }
                } else {
                    asking = null
                    onSave?.invoke()
                    request.leave()
                }
            },
            confirmStyle = PillStyle.Primary,
            secondaryText = "放弃修改",
            onSecondary = ::discard,
            secondaryStyle = PillStyle.Danger,
            cancelText = "继续编辑",
            icon = ClearIcons.Alert,
            iconTone = Tone.WARN,
        )
    } else {
        ClearConfirmSheet(
            title = title,
            message = message,
            onDismiss = ::dismiss,
            confirmText = "放弃并离开",
            onConfirm = ::discard,
            confirmStyle = PillStyle.Danger,
            cancelText = "继续编辑",
            icon = ClearIcons.Alert,
            iconTone = Tone.WARN,
        )
    }
}
