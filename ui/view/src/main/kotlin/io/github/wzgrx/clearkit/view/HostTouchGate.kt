package io.github.wzgrx.clearkit.view

import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.Window
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import java.util.WeakHashMap
import kotlin.math.hypot

/**
 * 窗口触摸闸门可接管手势的浮层目标（v2.5.0）。
 */
interface HostTouchTarget {
    /** 分层优先级：值越大越先询问（如提示条 10 > 工具盘 5 > 悬浮球 0）；同层后登记先问。 */
    val layer: Int get() = 0

    /** 按下点（窗口坐标）与 `MotionEvent.eventTime` 是否归属此目标。 */
    fun claims(x: Float, y: Float, eventTime: Long): Boolean

    /** 接收窗口坐标系下的整串手势事件。 */
    fun deliver(event: MotionEvent)
}

/**
 * 只看不抢的窗口单击观察者（v2.5.0）：
 * 整串手势照常流向宿主，仅当判定为干净单击且 [onTap] 返回动作时，
 * 向宿主补发 `ACTION_CANCEL` 并在下一帧执行接管动作（例如点击浮层外部自动收起工具面板）。
 */
interface HostTapObserver {
    /** 按下时判断该坐标是否可能触发接管。 */
    fun eligible(x: Float, y: Float): Boolean

    /** 单击抬起时返回要执行的动作（返回 `null` 则不接管，完整交还宿主）。 */
    fun onTap(x: Float, y: Float): (() -> Unit)?
}

/** 窗口触摸闸门分层命中排序纯函数（100% JVM 可单测）。 */
object HostGateOrder {
    /** 层级高者优先，同层后登记者优先；返回首个命中目标或 `null`（交给宿主）。 */
    fun <T> pick(targets: List<T>, layer: (T) -> Int, claims: (T) -> Boolean): T? {
        if (targets.isEmpty()) return null
        val order = targets.indices.sortedWith(
            compareByDescending<Int> { layer(targets[it]) }.thenByDescending { it },
        )
        for (i in order) {
            if (claims(targets[i])) return targets[i]
        }
        return null
    }
}

/**
 * 窗口手势归属状态机（100% JVM 可单测）：
 * 在 `ACTION_DOWN` 锁死整串手势归属，避免多指中途抢手势或半截事件漏给宿主导致状态错乱。
 */
class HostGestureOwner<T : Any> {
    var owner: T? = null
        private set

    fun route(actionMasked: Int, pick: () -> T?): T? {
        if (actionMasked == ACTION_DOWN) owner = pick()
        val current = owner
        if (actionMasked == ACTION_UP || actionMasked == ACTION_CANCEL) owner = null
        return current
    }

    fun reset() {
        owner = null
    }

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_CANCEL = 3
    }
}

/** 单指干净单击识别器（100% JVM 可单测）。 */
class HostTapTracker(
    private val slop: Float,
    private val maxDurationMs: Long = MAX_TAP_MS,
) {
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var clean = false

    fun down(x: Float, y: Float, timeMs: Long, eligible: Boolean) {
        downX = x
        downY = y
        downTime = timeMs
        clean = eligible
    }

    fun move(x: Float, y: Float) {
        if (clean && hypot(x - downX, y - downY) > slop) {
            clean = false
        }
    }

    fun cancel() {
        clean = false
    }

    fun up(x: Float, y: Float, timeMs: Long): Boolean {
        move(x, y)
        val ok = clean && (timeMs - downTime) in 0L..maxDurationMs
        clean = false
        return ok
    }

    companion object {
        /** 单击最长按压时长（350ms，避免误伤宿主较短的长按判定）。 */
        const val MAX_TAP_MS = 350L
    }
}

/** 闲置折叠宽限盒命中纯函数（100% JVM 可单测）。 */
object HostTouchGrace {
    /** 悬浮胶囊刚收折成边缘把手后的宽限期（ms）：期间按在原展开盒内仍算命中胶囊，防点穿宿主。 */
    const val COLLAPSE_GRACE_MS = 800L

    fun claims(
        x: Float,
        y: Float,
        nowMs: Long,
        current: HostTouchBox?,
        recent: HostTouchBox?,
        recentUntilMs: Long,
    ): Boolean = current?.contains(x, y) == true ||
        (recent != null && nowMs < recentUntilMs && recent.contains(x, y))
}

/**
 * 宿主进程单层去重 `Window.Callback` 分层触摸闸门（v2.5.0，零 AndroidX 依赖）：
 * - 套在宿主 `Window.Callback` 外层，早于 `Activity.dispatchTouchEvent` 与宿主手势层拦截命中模块浮层的触摸；
 * - 同一 `Window` 仅包裹一层，且历次回调替换共享同一份稳定的窗口注册表（`WeakHashMap<Window, WeakReference<WindowRegistry>>`），
 *   旧句柄在中间闸门被 GC 回收后仍可可靠注销目标/观察者并转发 `replayTap`，同时不阻止 `Window` 回收；
 * - 支持分层 [HostTouchTarget] 路由、只看不抢的 [HostTapObserver] 与 [replayTap] 单击重放。
 */
class HostTouchGate private constructor(
    private val base: Window.Callback,
    private val registry: WindowRegistry,
) : Window.Callback by base {
    /**
     * 同一 `Window` 跨 `Window.Callback` 替换共享的稳定注册表：
     * 所有新旧 `HostTouchGate` 句柄直接操作同一份目标/观察者集合，仅弱引用当前生效闸门，
     * 彻底消除弱引用迁移链断裂导致的注销失效、视图泄漏与旧回调强持有问题。
     */
    private class WindowRegistry {
        val targets = ArrayList<HostTouchTarget>()
        val observers = ArrayList<HostTapObserver>()
        var tracker: HostTapTracker? = null
        var activeGate: WeakReference<HostTouchGate>? = null

        fun currentGate(): HostTouchGate? = activeGate?.get()
    }

    private val main = Handler(Looper.getMainLooper())
    private val gesture = HostGestureOwner<HostTouchTarget>()
    private var tapOwner: HostTapObserver? = null
    private var replaying = false

    private fun onSuperseded() {
        tapOwner = null
        gesture.reset()
    }

    internal fun targetCount(): Int = registry.targets.size

    internal fun observerCount(): Int = registry.observers.size

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        if (event == null || registry.currentGate() !== this) {
            return base.dispatchTouchEvent(event)
        }
        val targets = registry.targets
        val observers = registry.observers
        if (targets.isEmpty() && gesture.owner == null && observers.isEmpty()) {
            return base.dispatchTouchEvent(event)
        }
        val target = gesture.route(event.actionMasked) {
            HostGateOrder.pick(targets, { it.layer }) { it.claims(event.x, event.y, event.eventTime) }
        }
        if (target != null) {
            target.deliver(event)
            return true
        }
        if (!replaying && (observers.isNotEmpty() || tapOwner != null) && observe(event)) {
            return true
        }
        return base.dispatchTouchEvent(event)
    }

    private fun observe(event: MotionEvent): Boolean {
        val tr = registry.tracker ?: return false
        val observers = registry.observers
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapOwner = observers.lastOrNull { obs ->
                    try {
                        obs.eligible(event.x, event.y)
                    } catch (_: Exception) {
                        false
                    }
                }
                tr.down(event.x, event.y, event.eventTime, tapOwner != null)
            }
            MotionEvent.ACTION_MOVE -> tr.move(event.x, event.y)
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                tr.cancel()
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) tapOwner = null
            }
            MotionEvent.ACTION_UP -> {
                val owner = tapOwner
                tapOwner = null
                if (owner == null || !tr.up(event.x, event.y, event.eventTime)) return false
                val action = try {
                    owner.onTap(event.x, event.y)
                } catch (_: Exception) {
                    null
                } ?: return false
                val cancel = MotionEvent.obtain(event)
                try {
                    cancel.action = MotionEvent.ACTION_CANCEL
                    base.dispatchTouchEvent(cancel)
                } finally {
                    cancel.recycle()
                }
                main.post { action() }
                return true
            }
        }
        return false
    }

    /** 将一次单击直接重放给宿主原始 Callback（绕过观察者；若已迁移则直接转发至当前生效闸门）。 */
    fun replayTap(x: Float, y: Float) {
        val active = registry.currentGate()
        if (active != null && active !== this) {
            active.replayTap(x, y)
            return
        }
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 40L, MotionEvent.ACTION_UP, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        replaying = true
        try {
            base.dispatchTouchEvent(down)
            base.dispatchTouchEvent(up)
        } finally {
            replaying = false
            down.recycle()
            up.recycle()
        }
    }

    fun remove(target: HostTouchTarget) {
        registry.targets.remove(target)
        if (gesture.owner === target) gesture.reset()
        val active = registry.currentGate()
        if (active != null && active !== this && active.gesture.owner === target) {
            active.gesture.reset()
        }
    }

    fun removeObserver(observer: HostTapObserver) {
        registry.observers.remove(observer)
        if (tapOwner === observer) tapOwner = null
        val active = registry.currentGate()
        if (active != null && active !== this && active.tapOwner === observer) {
            active.tapOwner = null
        }
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
        base.onProvideKeyboardShortcuts(data, menu, deviceId)

    override fun onPointerCaptureChanged(hasCapture: Boolean) =
        base.onPointerCaptureChanged(hasCapture)

    companion object {
        private val registries = WeakHashMap<Window, WeakReference<WindowRegistry>>()

        /** 在 [window] 上登记分层触摸目标 [target]，返回负责它的闸门。 */
        fun register(window: Window, target: HostTouchTarget): HostTouchGate? {
            val gate = getOrInstall(window) ?: return null
            if (target !in gate.registry.targets) gate.registry.targets.add(target)
            return gate
        }

        /** 在 [window] 上登记只看不抢的单击观察者 [observer]。 */
        fun observe(window: Window, observer: HostTapObserver): HostTouchGate? {
            val gate = getOrInstall(window) ?: return null
            if (gate.registry.tracker == null) {
                val vc = ViewConfiguration.get(window.context)
                val maxTap = minOf(ViewConfiguration.getLongPressTimeout().toLong(), HostTapTracker.MAX_TAP_MS)
                gate.registry.tracker = HostTapTracker(vc.scaledTouchSlop.toFloat(), maxTap)
            }
            if (observer !in gate.registry.observers) gate.registry.observers.add(observer)
            return gate
        }

        /** 查询 [window] 上当前生效的触摸闸门（若宿主已独立替换回调且未委托旧闸门则返回 `null`）。 */
        fun of(window: Window): HostTouchGate? {
            val current = window.callback ?: return null
            if (current is HostTouchGate) {
                current.registry.activeGate = WeakReference(current)
                registries[window] = WeakReference(current.registry)
                return current
            }
            val cached = registries[window]?.get()?.currentGate()
            if (cached != null && isCallbackWrapping(current, cached)) {
                return cached
            }
            return null
        }

        /** 重放一次单击给宿主，若该窗口尚未安装闸门则返回 `false`。 */
        fun replayTap(window: Window, x: Float, y: Float): Boolean {
            val gate = of(window) ?: return false
            gate.replayTap(x, y)
            return true
        }

        /**
         * 将窗口坐标系事件经完整逆变换矩阵转换为 [view] 局部坐标并分发：
         * 准确处理入场/按压缩放、旋转与祖先滚动偏移，消除仅做平移导致的缩放期命中错位。
         */
        fun dispatchInWindowCoords(view: View, event: MotionEvent): Boolean {
            val localToWindow = Matrix()
            val inverse = Matrix()
            computeLocalToWindowMatrix(view, localToWindow)
            if (!localToWindow.invert(inverse)) {
                return false
            }
            val local = MotionEvent.obtain(event)
            return try {
                local.transform(inverse)
                view.dispatchTouchEvent(local)
            } finally {
                local.recycle()
            }
        }

        private fun computeLocalToWindowMatrix(view: View, out: Matrix) {
            out.reset()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                view.transformMatrixToGlobal(out)
                val root = view.rootView
                if (root != null && root !== view) {
                    val rootToGlobal = Matrix()
                    root.transformMatrixToGlobal(rootToGlobal)
                    val rootInverse = Matrix()
                    if (rootToGlobal.invert(rootInverse)) {
                        out.postConcat(rootInverse)
                    }
                }
                return
            }
            var cur: View? = view
            while (cur != null) {
                if (!cur.matrix.isIdentity) {
                    out.postConcat(cur.matrix)
                }
                val parentView = cur.parent as? View
                if (parentView != null) {
                    out.postTranslate(
                        (cur.left - parentView.scrollX).toFloat(),
                        (cur.top - parentView.scrollY).toFloat(),
                    )
                } else {
                    out.postTranslate(cur.left.toFloat(), cur.top.toFloat())
                }
                cur = parentView
            }
        }

        private fun getOrInstall(window: Window): HostTouchGate? {
            val current = window.callback ?: return null
            if (current is HostTouchGate) {
                current.registry.activeGate = WeakReference(current)
                registries[window] = WeakReference(current.registry)
                return current
            }
            val existingRegistry = registries[window]?.get()
            val cached = existingRegistry?.currentGate()
            if (cached != null && isCallbackWrapping(current, cached)) {
                return cached
            }
            val registry = existingRegistry ?: WindowRegistry()
            cached?.onSuperseded()
            val created = HostTouchGate(current, registry)
            registry.activeGate = WeakReference(created)
            window.callback = created
            registries[window] = WeakReference(registry)
            return created
        }

        /**
         * 有界检查 [outer] 回调包装链是否仍委托给 [target]（避免重复套壳，同时识别宿主独立替换）：
         * 全部反射遍历与字段解析显式隔离 `LinkageError`（如可选 SDK 缺类触发的 `NoClassDefFoundError`）与 `Exception`，
         * 严禁吞掉 `VirtualMachineError`，彻底保障宿主异源 ClassLoader 进程安全。
         */
        internal fun isCallbackWrapping(outer: Any?, target: Any): Boolean =
            isCallbackWrapping(
                outer = outer,
                target = target,
                declaredFieldsOf = { it.declaredFields },
                fieldTypeOf = { it.type },
                readField = { field, instance ->
                    field.isAccessible = true
                    field.get(instance)
                },
            )

        internal fun isCallbackWrapping(
            outer: Any?,
            target: Any,
            declaredFieldsOf: (Class<*>) -> Array<Field>,
            fieldTypeOf: (Field) -> Class<*>,
            readField: (Field, Any) -> Any?,
        ): Boolean {
            if (outer == null) return false
            if (outer === target) return true
            val visited = IdentityHashMap<Any, Boolean>()
            val queue = ArrayDeque<Any>()
            visited[outer] = true
            queue.addLast(outer)
            var steps = 0
            while (queue.isNotEmpty() && steps < 16) {
                steps++
                val cur = queue.removeFirst()
                var cls: Class<*>? = cur.javaClass
                while (cls != null && cls != Any::class.java) {
                    val nextCls = try {
                        cls.superclass
                    } catch (_: LinkageError) {
                        null
                    } catch (_: Exception) {
                        null
                    }
                    val fields = try {
                        declaredFieldsOf(cls)
                    } catch (_: LinkageError) {
                        emptyArray()
                    } catch (_: Exception) {
                        emptyArray()
                    }
                    for (field in fields) {
                        val value = try {
                            if (Modifier.isStatic(field.modifiers)) continue
                            val fieldType = fieldTypeOf(field)
                            if (!Window.Callback::class.java.isAssignableFrom(fieldType)) continue
                            readField(field, cur)
                        } catch (_: LinkageError) {
                            null
                        } catch (_: Exception) {
                            null
                        } ?: continue
                        if (value === target) return true
                        if (visited.put(value, true) == null) {
                            queue.addLast(value)
                        }
                    }
                    cls = nextCls
                }
            }
            return false
        }
    }
}

/**
 * 面向普通浮层 View（提示条、进度胶囊、适配卡片、工具面板）的开箱即用触摸目标适配器（v2.5.0）：
 * 显示期间拦住其可视区域内整串手势，退场期设 `closing = true` 继续兜底防点穿而不把点击传给按钮。
 */
class HostOverlayTouchTarget @JvmOverloads constructor(
    private val view: View,
    override val layer: Int,
    private val graceBoxProvider: (() -> Pair<HostTouchBox?, Long>)? = null,
    private val onPress: ((Boolean) -> Unit)? = null,
) : HostTouchTarget {
    private var gate: HostTouchGate? = null
    private val rect = Rect()

    /** 退场期间置 `true`：挡住按在浮层残影上的触摸不透穿，但不再触发内部按钮点击。 */
    var closing: Boolean = false

    fun attach(window: Window?) {
        detach()
        if (window != null) {
            gate = HostTouchGate.register(window, this)
        }
    }

    fun detach() {
        gate?.remove(this)
        gate = null
    }

    override fun claims(x: Float, y: Float, eventTime: Long): Boolean {
        if (!view.isAttachedToWindow || !view.isShown) return false
        val currentBox = if (view.getGlobalVisibleRect(rect)) {
            HostTouchBox(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
        } else {
            null
        }
        val grace = graceBoxProvider?.invoke()
        return HostTouchGrace.claims(
            x = x,
            y = y,
            nowMs = eventTime,
            current = currentBox,
            recent = grace?.first,
            recentUntilMs = grace?.second ?: 0L,
        )
    }

    override fun deliver(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onPress?.invoke(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onPress?.invoke(false)
        }
        if (closing || !view.isAttachedToWindow) return
        HostTouchGate.dispatchInWindowCoords(view, event)
    }
}
