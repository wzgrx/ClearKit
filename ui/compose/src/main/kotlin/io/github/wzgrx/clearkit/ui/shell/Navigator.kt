package io.github.wzgrx.clearkit.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import io.github.wzgrx.clearkit.ui.components.ClearConfirmSheet
import io.github.wzgrx.clearkit.ui.components.PillStyle
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import kotlinx.coroutines.launch

/** 页面间跳转：[open] 压一页，[back] 退一页（栈底时退出单页入口）。 */
@Stable
class Navigator(
    private val stack: MutableList<String>,
    private val onExit: (() -> Unit)?,
    /** 一页离开返回栈（退回、被换掉）时调用，丢掉它记住的滚动位置等状态。 */
    private val onDrop: (String) -> Unit = {},
) {
    val top: String? get() = stack.lastOrNull()
    val depth: Int get() = stack.size

    /** 从卡片打开的页：卡片在屏幕上的位置（根布局坐标、像素），转场从那里展开、返回时缩回去。 */
    private val origins = HashMap<String, Rect>()

    /** 压一页；[origin] 是点的那张卡片的位置（见 [Modifier.cardOrigin]），给了就从卡片展开，不给就从右边滑进来。默认禁止对栈顶同路由重复压栈。 */
    fun open(route: String, origin: Rect? = null, allowDuplicate: Boolean = false) {
        if (!allowDuplicate && stack.lastOrNull() == route) return
        guard = null
        val key = pageKey(stack.size + 1, route)
        if (origin != null) origins[key] = origin else origins.remove(key)
        stack += route
    }

    /** [key] 这一页是从哪张卡片打开的（给 [PageStack] 的 originOf）。 */
    fun originOf(key: String): Rect? = origins[key]

    /** 退出动画结束后回收来源卡片位置，避免深栈长期使用累积残留条目。 */
    fun pruneOrigin(key: String) {
        origins.remove(key)
    }

    /** 退回栈底（页签页）：压着的页一起退出。 */
    fun clear() {
        guard = null
        while (stack.isNotEmpty()) {
            drop(pageKey(stack.size, stack.last()))
            stack.removeAt(stack.lastIndex)
        }
    }

    /** 换掉当前页（不留在返回栈里）。 */
    fun replace(route: String) {
        guard = null
        if (stack.isEmpty()) stack += route else {
            drop(pageKey(stack.size, stack.last()))
            stack[stack.lastIndex] = route
        }
    }

    /** 当前页的离开确认：返回 false 表示先不走（页面自己弹确认）。有确认时系统返回手势不跟手（外壳读它）。 */
    var guard: (() -> Boolean)? by mutableStateOf(null)

    fun back() {
        if (guard?.invoke() == false) return
        force()
    }

    /** 不经过离开确认直接返回（确认“放弃修改”之后用）。 */
    fun force() {
        guard = null
        // 单页入口：退到入口页再返回就结束，回到宿主
        if (onExit != null && stack.size <= 1) onExit.invoke() else if (stack.isNotEmpty()) {
            drop(pageKey(stack.size, stack.last()))
            stack.removeAt(stack.lastIndex)
        }
    }

    private fun drop(key: String) {
        onDrop(key)
        // 来源位置留到退出动画画完（缩回卡片要用），由 PageStack 动画结束后调用 pruneOrigin 清理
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

/**
 * 未保存修改：页面有没保存的改动时，返回（页头箭头、系统返回）先弹出底部确认抽屉（[ClearConfirmSheet]）。
 * [dirty] 为 false 时直接返回；选择“放弃修改”时会先执行 [onDiscard] 回滚草稿再退出；点击遮罩或“继续编辑”安全留在当前页。
 * v2.2.0 新增可选 [onSaveAsync]（`suspend () -> Boolean`）：返回 `true` 才离页，返回 `false`（如表单校验或 RPC 失败）时自动停留在当前页供用户修正。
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
    val isTop = nav.depth == myDepth
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    DisposableEffect(nav, dirty, isTop) {
        val myGuard: (() -> Boolean)? = if (dirty && isTop) ({ asking = true; false }) else null
        if (myGuard != null) {
            nav.guard = myGuard
        }
        onDispose {
            if (myGuard != null && nav.guard === myGuard) {
                nav.guard = null
            }
        }
    }
    if (asking) {
        val hasSave = onSaveAsync != null || onSave != null
        if (hasSave) {
            ClearConfirmSheet(
                title = title,
                message = message,
                onDismiss = { if (!saving) asking = false },
                confirmText = if (saving) "保存中…" else "保存并离开",
                onConfirm = {
                    if (saving) return@ClearConfirmSheet
                    if (onSaveAsync != null) {
                        saving = true
                        scope.launch {
                            val ok = runCatching { onSaveAsync() }.getOrDefault(false)
                            saving = false
                            asking = false
                            if (ok) nav.force()
                        }
                    } else {
                        asking = false
                        onSave?.invoke()
                        nav.force()
                    }
                },
                confirmStyle = PillStyle.Primary,
                secondaryText = "放弃修改",
                onSecondary = {
                    if (saving) return@ClearConfirmSheet
                    asking = false
                    onDiscard?.invoke()
                    nav.force()
                },
                secondaryStyle = PillStyle.Danger,
                cancelText = "继续编辑",
                icon = ClearIcons.Alert,
                iconTone = Tone.WARN,
            )
        } else {
            ClearConfirmSheet(
                title = title,
                message = message,
                onDismiss = { asking = false },
                confirmText = "放弃并离开",
                onConfirm = {
                    asking = false
                    onDiscard?.invoke()
                    nav.force()
                },
                confirmStyle = PillStyle.Danger,
                cancelText = "继续编辑",
                icon = ClearIcons.Alert,
                iconTone = Tone.WARN,
            )
        }
    }
}
