package io.github.wzgrx.clearkit.view

import android.graphics.Rect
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
 * - 同一 `Window` 仅包裹一层（`WeakHashMap<Window, WeakReference<HostTouchGate>>` 防重复包装与 Activity 泄漏）；
 * - 支持分层 [HostTouchTarget] 路由、只看不抢的 [HostTapObserver] 与 [replayTap] 单击重放。
 */
class HostTouchGate private constructor(
    private val base: Window.Callback,
) : Window.Callback by base {
    private val main = Handler(Looper.getMainLooper())
    private val targets = ArrayList<HostTouchTarget>()
    private val gesture = HostGestureOwner<HostTouchTarget>()
    private val observers = ArrayList<HostTapObserver>()
    private var tapOwner: HostTapObserver? = null
    private var tracker: HostTapTracker? = null
    private var replaying = false

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        if (event == null || (targets.isEmpty() && gesture.owner == null && observers.isEmpty())) {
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
        val tr = tracker ?: return false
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

    /** 将一次单击直接重放给宿主原始 Callback（绕过观察者）。 */
    fun replayTap(x: Float, y: Float) {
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
        targets.remove(target)
    }

    fun removeObserver(observer: HostTapObserver) {
        observers.remove(observer)
        if (tapOwner === observer) tapOwner = null
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
        base.onProvideKeyboardShortcuts(data, menu, deviceId)

    override fun onPointerCaptureChanged(hasCapture: Boolean) =
        base.onPointerCaptureChanged(hasCapture)

    companion object {
        private val gates = WeakHashMap<Window, WeakReference<HostTouchGate>>()
        private val location = IntArray(2)

        /** 在 [window] 上登记分层触摸目标 [target]，返回负责它的闸门。 */
        fun register(window: Window, target: HostTouchTarget): HostTouchGate? {
            val gate = getOrInstall(window) ?: return null
            if (target !in gate.targets) gate.targets.add(target)
            return gate
        }

        /** 在 [window] 上登记只看不抢的单击观察者 [observer]。 */
        fun observe(window: Window, observer: HostTapObserver): HostTouchGate? {
            val gate = getOrInstall(window) ?: return null
            if (gate.tracker == null) {
                val vc = ViewConfiguration.get(window.context)
                val maxTap = minOf(ViewConfiguration.getLongPressTimeout().toLong(), HostTapTracker.MAX_TAP_MS)
                gate.tracker = HostTapTracker(vc.scaledTouchSlop.toFloat(), maxTap)
            }
            if (observer !in gate.observers) gate.observers.add(observer)
            return gate
        }

        /** 查询 [window] 上已挂载的触摸闸门（未安装返回 `null`）。 */
        fun of(window: Window): HostTouchGate? =
            window.callback as? HostTouchGate ?: gates[window]?.get()

        /** 重放一次单击给宿主，若该窗口尚未安装闸门则返回 `false`。 */
        fun replayTap(window: Window, x: Float, y: Float): Boolean {
            val gate = of(window) ?: return false
            gate.replayTap(x, y)
            return true
        }

        /** 将窗口坐标系事件转换为 [view] 局部坐标并分发。 */
        fun dispatchInWindowCoords(view: View, event: MotionEvent): Boolean {
            view.getLocationInWindow(location)
            val local = MotionEvent.obtain(event)
            return try {
                local.offsetLocation(-location[0].toFloat(), -location[1].toFloat())
                view.dispatchTouchEvent(local)
            } finally {
                local.recycle()
            }
        }

        private fun getOrInstall(window: Window): HostTouchGate? {
            val current = window.callback ?: return null
            val existing = current as? HostTouchGate ?: gates[window]?.get()
            if (existing != null) {
                gates[window] = WeakReference(existing)
                return existing
            }
            val created = HostTouchGate(current)
            window.callback = created
            gates[window] = WeakReference(created)
            return created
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
        val currentBox = if (view.isAttachedToWindow && view.isShown && view.getGlobalVisibleRect(rect)) {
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
