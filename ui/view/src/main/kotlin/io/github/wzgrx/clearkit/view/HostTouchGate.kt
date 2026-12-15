package io.github.wzgrx.clearkit.view

import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.Window
import java.io.Closeable
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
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
 * 宿主进程单层去重 `Window.Callback` 分层触摸闸门（v2.8.0，CK28-03/CK28-04 强化版，零 AndroidX 依赖）：
 * - 新增 [registerHandle] / [observeHandle] 返回仅弱引用注册表与注册 ID 的自动清理 [Closeable] 句柄，
 *   彻底切断 `管理对象 -> TouchTarget -> HostTouchGate -> Window.Callback -> Activity` 强引用泄漏链；
 * - 注册表通过 Decor 离窗监听自动绑定窗口生命周期，最后一项注销且无在途手势/延迟动作时自动安全解包恢复原始 `Window.Callback`；
 * - 若外层已被宿主新包装器包裹则保持宿主包装完整，将旧闸门降级为纯透传并校验世代防止旧回调复活；
 * - 触摸热路径采用 [HostTouchRegistry] 预排序不可变快照消除 DOWN 排序分配，手势中途注销目标自动下发 `ACTION_CANCEL` 并吞尾防点穿；
 * - 单击延迟动作携带窗口/回调世代与观察者有效性守卫，页面离窗或观察者注销时立即撤销消息并清空闭包。
 */
class HostTouchGate private constructor(
    private val base: Window.Callback,
    private val registry: WindowRegistry,
    private val gateGeneration: Long,
) : Window.Callback by base {

    private class WindowRegistry(window: Window) {
        val windowRef = WeakReference(window)
        val core = HostTouchRegistry<HostTouchTarget, HostTapObserver> { it.layer }
        var tracker: HostTapTracker? = null
        var activeGate: WeakReference<HostTouchGate>? = null

        @Volatile
        var activeGateGeneration: Long = 1L

        val tapDeliveryToken = Any()

        @Volatile
        var pendingTapTask: HostCallbackScheduler.ClearableTask? = null

        @Volatile
        var pendingTapObserverKey: Long = 0L

        @Volatile
        var decorDetachListener: View.OnAttachStateChangeListener? = null
        var decorRef: WeakReference<View>? = null
        var lastEventTime: Long = 0L
        var lastEventX: Float = 0f
        var lastEventY: Float = 0f

        fun currentGate(): HostTouchGate? = activeGate?.get()

        fun cancelPendingTapAction() {
            pendingTapTask?.clear()
            pendingTapTask = null
            pendingTapObserverKey = 0L
            HostCallbackScheduler.cancelToken(tapDeliveryToken)
        }

        fun cancelPendingTapActionIfObserver(observerRegKey: Long) {
            if (pendingTapObserverKey == observerRegKey) {
                cancelPendingTapAction()
            }
        }

        fun ensureDecorListener(window: Window) {
            if (decorDetachListener != null) return
            val decor = window.peekDecorView() ?: window.decorView
            val regRef = WeakReference(this)
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    regRef.get()?.onDecorDetached()
                }
            }
            decorDetachListener = listener
            decorRef = WeakReference(decor)
            try {
                decor.addOnAttachStateChangeListener(listener)
            } catch (_: Exception) {
                decorDetachListener = null
                decorRef = null
            }
        }

        fun removeDecorListener() {
            val listener = decorDetachListener
            val decor = decorRef?.get()
            decorDetachListener = null
            decorRef = null
            if (listener != null && decor != null) {
                try {
                    decor.removeOnAttachStateChangeListener(listener)
                } catch (_: Exception) {
                    // 忽略移除异常。
                }
            }
        }

        fun onDecorDetached() {
            cancelPendingTapAction()
            core.clearAll()
            tryUnwrapIfEmpty()
            removeDecorListener()
        }

        fun dispatchSyntheticCancel(target: HostTouchTarget) {
            val now = if (lastEventTime > 0L) lastEventTime else SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, lastEventX, lastEventY, 0)
            try {
                target.deliver(cancel)
            } catch (_: Exception) {
                // 隔离目标取消回调异常。
            } finally {
                cancel.recycle()
            }
        }

        fun tryUnwrapIfEmpty() {
            if (!core.isEmptyForUnwrap(hasPendingTapAction = pendingTapTask != null)) return
            val gate = currentGate()
            val window = windowRef.get()
            if (gate != null && window != null) {
                val currentCb = window.callback
                if (currentCb === gate) {
                    try {
                        window.callback = gate.base
                    } catch (_: Exception) {
                        // 宿主 Window 回调恢复异常时安全退化为透传。
                    }
                }
            }
            // 推进世代使已失效的旧 gate 永不再被激活，仅作为纯透传代理
            activeGateGeneration = core.advanceCallbackGeneration()
            activeGate = null
            removeDecorListener()
        }
    }

    /** 仅弱引用注册表与注册编号的自动清理句柄，绝不强持有 Window / Activity / Gate / Target / Observer。 */
    private class RegistrationHandle(
        private val registryRef: WeakReference<WindowRegistry>,
        private val registrationId: Long,
        private val isObserver: Boolean,
    ) : Closeable {
        private val closed = AtomicBoolean(false)

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            val reg = registryRef.get() ?: return
            if (isObserver) {
                val removedKey = reg.core.unregisterObserverHandleReturningKey(registrationId)
                if (removedKey != null) {
                    reg.cancelPendingTapActionIfObserver(removedKey)
                }
                if (HostCallbackScheduler.isMainThread()) {
                    reg.tryUnwrapIfEmpty()
                } else {
                    HostCallbackScheduler.postOnMain { reg.tryUnwrapIfEmpty() }
                }
                return
            }
            val removedGestureTarget = reg.core.unregisterTargetHandle(registrationId)
            if (HostCallbackScheduler.isMainThread()) {
                if (removedGestureTarget != null) {
                    reg.dispatchSyntheticCancel(removedGestureTarget)
                }
                reg.tryUnwrapIfEmpty()
            } else {
                HostCallbackScheduler.postOnMain {
                    if (removedGestureTarget != null) {
                        reg.dispatchSyntheticCancel(removedGestureTarget)
                    }
                    reg.tryUnwrapIfEmpty()
                }
            }
        }
    }

    private var replayDepth: Int = 0

    private fun isLiveActiveGate(): Boolean =
        registry.currentGate() === this && registry.activeGateGeneration == gateGeneration

    private fun onSuperseded() {
        registry.cancelPendingTapAction()
        registry.core.onGateSuperseded()
    }

    internal fun targetCount(): Int = registry.core.targetCount

    internal fun observerCount(): Int = registry.core.observerCount

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        if (event == null || !isLiveActiveGate()) {
            return base.dispatchTouchEvent(event)
        }
        registry.lastEventTime = event.eventTime
        registry.lastEventX = event.x
        registry.lastEventY = event.y

        if (registry.core.isIdleAndEmpty()) {
            return base.dispatchTouchEvent(event)
        }

        val isTerminal = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        val (target, consumeSilently) = registry.core.routeGesture(event.actionMasked) {
            registry.core.pickTargetOnDown { t -> t.claims(event.x, event.y, event.eventTime) }
        }
        if (target != null) {
            try {
                target.deliver(event)
            } catch (_: Exception) {
                registry.core.onDeliveryError(isTerminal)
            }
            if (isTerminal) {
                registry.tryUnwrapIfEmpty()
            }
            return true
        }
        if (consumeSilently) {
            if (isTerminal) {
                registry.tryUnwrapIfEmpty()
            }
            return true
        }
        if (replayDepth == 0 && (registry.core.observerCount > 0 || registry.core.tapOwner != null) && observe(event)) {
            return true
        }
        return base.dispatchTouchEvent(event)
    }

    private fun observe(event: MotionEvent): Boolean {
        val tr = registry.tracker ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val owner = registry.core.pickTapObserverOnDown { obs -> obs.eligible(event.x, event.y) }
                tr.down(event.x, event.y, event.eventTime, owner != null)
            }
            MotionEvent.ACTION_MOVE -> tr.move(event.x, event.y)
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                tr.cancel()
                // 多指进入或取消时同步清空 tapOwner，防止二指误触发单击观察者
                registry.core.clearTapOwner()
            }
            MotionEvent.ACTION_UP -> {
                val ownerEntry = registry.core.takeTapOwner()
                if (ownerEntry == null || !tr.up(event.x, event.y, event.eventTime)) return false
                val action = try {
                    ownerEntry.observer.onTap(event.x, event.y)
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

                scheduleGuardedTapAction(
                    expectedGen = gateGeneration,
                    observerRegKey = ownerEntry.registrationKey,
                    tapSeq = registry.core.nextTapSequence(),
                    action = action,
                )
                return true
            }
        }
        return false
    }

    private fun scheduleGuardedTapAction(
        expectedGen: Long,
        observerRegKey: Long,
        tapSeq: Long,
        action: () -> Unit,
    ) {
        registry.cancelPendingTapAction()
        val regRef = WeakReference(registry)
        val task = HostCallbackScheduler.ClearableTask {
            val reg = regRef.get() ?: return@ClearableTask
            reg.pendingTapTask = null
            reg.pendingTapObserverKey = 0L
            val win = reg.windowRef.get() ?: return@ClearableTask
            val decor = win.peekDecorView() ?: win.decorView
            if (!decor.isAttachedToWindow) return@ClearableTask
            if (reg.activeGateGeneration != expectedGen) return@ClearableTask
            if (reg.core.tapSequence != tapSeq) return@ClearableTask
            if (!reg.core.isObserverRegistrationActive(observerRegKey)) return@ClearableTask
            try {
                action()
            } catch (_: Exception) {
                // 隔离单击回调普通异常。
            } finally {
                reg.tryUnwrapIfEmpty()
            }
        }
        registry.pendingTapTask = task
        registry.pendingTapObserverKey = observerRegKey
        HostCallbackScheduler.postClearable(registry.tapDeliveryToken, 0L, task)
    }

    /** 将一次单击直接重放给宿主原始 Callback（绕过观察者；支持嵌套重入守卫与迁移转发）。 */
    fun replayTap(x: Float, y: Float) {
        val active = registry.currentGate()
        if (active != null && active !== this) {
            active.replayTap(x, y)
            return
        }
        val targetCallback = if (isLiveActiveGate()) {
            base
        } else {
            registry.windowRef.get()?.callback ?: base
        }
        replayDepth++
        try {
            dispatchReplayEvents(targetCallback, x, y)
        } finally {
            replayDepth = (replayDepth - 1).coerceAtLeast(0)
        }
    }

    fun remove(target: HostTouchTarget) {
        val removedOwner = registry.core.unregisterLegacyTarget(target)
        val finish = {
            if (removedOwner != null) {
                registry.dispatchSyntheticCancel(removedOwner)
            }
            registry.tryUnwrapIfEmpty()
        }
        if (HostCallbackScheduler.isMainThread()) {
            finish()
        } else {
            HostCallbackScheduler.postOnMain(action = finish)
        }
    }

    fun removeObserver(observer: HostTapObserver) {
        val removedKey = registry.core.unregisterLegacyObserverReturningKey(observer)
        if (removedKey != null) {
            registry.cancelPendingTapActionIfObserver(removedKey)
        }
        val finish = { registry.tryUnwrapIfEmpty() }
        if (HostCallbackScheduler.isMainThread()) {
            finish()
        } else {
            HostCallbackScheduler.postOnMain(action = finish)
        }
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
        base.onProvideKeyboardShortcuts(data, menu, deviceId)

    override fun onPointerCaptureChanged(hasCapture: Boolean) =
        base.onPointerCaptureChanged(hasCapture)

    companion object {
        private val registriesLock = Any()
        private val registries = WeakHashMap<Window, WeakReference<WindowRegistry>>()

        // 复用主线程坐标变换矩阵与临时数组，消除高频分发分配（CK28-04；覆写 initialValue 兼容全部 minSdk）
        private val localToWindowMatrix = object : ThreadLocal<Matrix>() {
            override fun initialValue(): Matrix = Matrix()
        }
        private val inverseMatrix = object : ThreadLocal<Matrix>() {
            override fun initialValue(): Matrix = Matrix()
        }
        private val rootToGlobalMatrix = object : ThreadLocal<Matrix>() {
            override fun initialValue(): Matrix = Matrix()
        }
        private val rootInverseMatrix = object : ThreadLocal<Matrix>() {
            override fun initialValue(): Matrix = Matrix()
        }

        private fun dispatchReplayEvents(callback: Window.Callback, x: Float, y: Float) {
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 40L, MotionEvent.ACTION_UP, x, y, 0)
            down.source = InputDevice.SOURCE_TOUCHSCREEN
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                callback.dispatchTouchEvent(down)
                callback.dispatchTouchEvent(up)
            } finally {
                down.recycle()
                up.recycle()
            }
        }

        private fun isAllowedRegisterThread(): Boolean {
            val main = android.os.Looper.getMainLooper() ?: return true
            return android.os.Looper.myLooper() === main
        }

        /** 在 [window] 上登记分层触摸目标 [target]，返回负责它的闸门（保留旧版兼容入口）。 */
        fun register(window: Window, target: HostTouchTarget): HostTouchGate? {
            if (!isAllowedRegisterThread()) return null
            val gate = getOrInstall(window) ?: return null
            gate.registry.core.registerLegacyTarget(target)
            gate.registry.ensureDecorListener(window)
            return gate
        }

        /** 在 [window] 上登记只看不抢的单击观察者 [observer]（保留旧版兼容入口）。 */
        fun observe(window: Window, observer: HostTapObserver): HostTouchGate? {
            if (!isAllowedRegisterThread()) return null
            val gate = getOrInstall(window) ?: return null
            ensureTracker(window, gate.registry)
            gate.registry.core.registerLegacyObserver(observer)
            gate.registry.ensureDecorListener(window)
            return gate
        }

        /**
         * 在 [window] 上登记分层触摸目标 [target] 并返回弱引用自动清理 [Closeable] 句柄（v2.8.0，CK28-03）：
         * - 必须在主线程调用；返回句柄的 `close()` 支持任意线程调用且严格幂等；
         * - 同一目标可持有多个独立句柄，最后一项释放后自动安全解包恢复宿主原 `Window.Callback`。
         */
        @ClearExperimentalApi
        fun registerHandle(window: Window, target: HostTouchTarget): Closeable? {
            if (!isAllowedRegisterThread()) return null
            val gate = getOrInstall(window) ?: return null
            val id = gate.registry.core.registerHandleTarget(target)
            gate.registry.ensureDecorListener(window)
            return RegistrationHandle(WeakReference(gate.registry), id, isObserver = false)
        }

        /**
         * 在 [window] 上登记只看不抢的单击观察者 [observer] 并返回弱引用自动清理 [Closeable] 句柄（v2.8.0，CK28-03）。
         */
        @ClearExperimentalApi
        fun observeHandle(window: Window, observer: HostTapObserver): Closeable? {
            if (!isAllowedRegisterThread()) return null
            val gate = getOrInstall(window) ?: return null
            ensureTracker(window, gate.registry)
            val id = gate.registry.core.registerHandleObserver(observer)
            gate.registry.ensureDecorListener(window)
            return RegistrationHandle(WeakReference(gate.registry), id, isObserver = true)
        }

        private fun ensureTracker(window: Window, registry: WindowRegistry) {
            if (registry.tracker == null) {
                val vc = ViewConfiguration.get(window.context)
                val maxTap = minOf(ViewConfiguration.getLongPressTimeout().toLong(), HostTapTracker.MAX_TAP_MS)
                registry.tracker = HostTapTracker(vc.scaledTouchSlop.toFloat(), maxTap)
            }
        }

        /** 查询 [window] 上当前生效的触摸闸门（已解包、未安装或已被宿主独立替换时返回 `null`）。 */
        fun of(window: Window): HostTouchGate? {
            val current = window.callback ?: return null
            if (current is HostTouchGate) {
                // 仅当该 gate 仍匹配其注册表当前有效世代才视为活跃，防止旧 gate 再度暴露被错误复活
                if (current.isLiveActiveGate()) {
                    synchronized(registriesLock) {
                        registries[window] = WeakReference(current.registry)
                    }
                    return current
                }
                return null
            }
            val cached = synchronized(registriesLock) { registries[window]?.get()?.currentGate() }
            if (cached != null && cached.isLiveActiveGate() && isCallbackWrapping(current, cached)) {
                return cached
            }
            return null
        }

        /** 重放一次单击给宿主；若窗口当前挂有闸门或曾由闸门托管解包则向最新宿主回调重放，从未安装过闸门返回 `false`。 */
        fun replayTap(window: Window, x: Float, y: Float): Boolean {
            val gate = of(window)
            if (gate != null) {
                gate.replayTap(x, y)
                return true
            }
            val hadRegistry = synchronized(registriesLock) { registries[window]?.get() != null }
            if (hadRegistry) {
                val currentCb = window.callback ?: return false
                dispatchReplayEvents(currentCb, x, y)
                return true
            }
            return false
        }

        /**
         * 将窗口坐标系事件经完整逆变换矩阵转换为 [view] 局部坐标并分发：
         * 准确处理入场/按压缩放、旋转与祖先滚动偏移，并复用线程局部矩阵消除热路径分配。
         */
        fun dispatchInWindowCoords(view: View, event: MotionEvent): Boolean {
            val localToWindow = localToWindowMatrix.get() ?: Matrix()
            val inverse = inverseMatrix.get() ?: Matrix()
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

        /** 使用与 [dispatchInWindowCoords] 一致的完整逆矩阵校验窗口坐标 `(x, y)` 是否命中 [view] 局部边界。 */
        internal fun hitTestInWindowCoords(view: View, x: Float, y: Float, outPoint: FloatArray): Boolean {
            if (!view.isAttachedToWindow || !view.isShown || view.width <= 0 || view.height <= 0) return false
            val localToWindow = localToWindowMatrix.get() ?: Matrix()
            val inverse = inverseMatrix.get() ?: Matrix()
            computeLocalToWindowMatrix(view, localToWindow)
            if (!localToWindow.invert(inverse)) return false
            outPoint[0] = x
            outPoint[1] = y
            inverse.mapPoints(outPoint)
            val lx = outPoint[0]
            val ly = outPoint[1]
            return lx >= 0f && lx < view.width.toFloat() && ly >= 0f && ly < view.height.toFloat()
        }

        private fun computeLocalToWindowMatrix(view: View, out: Matrix) {
            out.reset()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                view.transformMatrixToGlobal(out)
                val root = view.rootView
                if (root != null && root !== view) {
                    val rootToGlobal = rootToGlobalMatrix.get() ?: Matrix()
                    rootToGlobal.reset()
                    root.transformMatrixToGlobal(rootToGlobal)
                    val rootInverse = rootInverseMatrix.get() ?: Matrix()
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
            if (current is HostTouchGate && current.isLiveActiveGate()) {
                synchronized(registriesLock) {
                    registries[window] = WeakReference(current.registry)
                }
                return current
            }
            val existingRegistry = synchronized(registriesLock) { registries[window]?.get() }
            val cached = existingRegistry?.currentGate()
            if (cached != null && cached.isLiveActiveGate() && isCallbackWrapping(current, cached)) {
                return cached
            }
            val registry = existingRegistry ?: WindowRegistry(window)
            cached?.onSuperseded()
            val gen = registry.core.advanceCallbackGeneration()
            registry.activeGateGeneration = gen
            val created = HostTouchGate(current, registry, gen)
            registry.activeGate = WeakReference(created)
            window.callback = created
            synchronized(registriesLock) {
                registries[window] = WeakReference(registry)
            }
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
 * 面向普通浮层 View（提示条、进度胶囊、适配卡片、工具面板）的开箱即用触摸目标适配器（v2.8.0，CK28-03/CK28-04 强化版）：
 * - 内部仅持有弱引用自动释放的 [Closeable] 注册句柄，不再强持有 `HostTouchGate` / `Window.Callback` / `Activity`；
 * - 自动绑定 View 离窗监听，离窗即自动幂等注销；
 * - 命中测试与投递共用一致的窗口坐标逆变换规则（覆盖旋转、缩放与滚动偏移）并复用 `Rect` / 点数组。
 */
class HostOverlayTouchTarget @JvmOverloads constructor(
    private val view: View,
    override val layer: Int,
    private val graceBoxProvider: (() -> Pair<HostTouchBox?, Long>)? = null,
    private val onPress: ((Boolean) -> Unit)? = null,
) : HostTouchTarget {
    private var registration: Closeable? = null
    private var attachListener: View.OnAttachStateChangeListener? = null
    private val rect = Rect()
    private val pointBuf = FloatArray(2)

    /** 退场期间置 `true`：挡住按在浮层残影上的触摸不透穿，但不再触发内部按钮点击。 */
    var closing: Boolean = false

    fun attach(window: Window?) {
        detach()
        if (window != null) {
            attachWithHandle(window)
        }
    }

    @OptIn(ClearExperimentalApi::class)
    private fun attachWithHandle(window: Window) {
        registration = HostTouchGate.registerHandle(window, this)
        if (registration != null) {
            val selfRef = WeakReference(this)
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    selfRef.get()?.detach()
                }
            }
            attachListener = listener
            try {
                view.addOnAttachStateChangeListener(listener)
            } catch (_: Exception) {
                attachListener = null
            }
        }
    }

    fun detach() {
        val listener = attachListener
        attachListener = null
        if (listener != null) {
            try {
                view.removeOnAttachStateChangeListener(listener)
            } catch (_: Exception) {
                // 忽略离窗移除监听异常。
            }
        }
        val handle = registration
        registration = null
        try {
            handle?.close()
        } catch (_: Exception) {
            // 忽略句柄关闭异常。
        }
    }

    override fun claims(x: Float, y: Float, eventTime: Long): Boolean {
        if (!view.isAttachedToWindow || !view.isShown) return false
        val directHit = if (view.width > 0 && view.height > 0 && (!view.matrix.isIdentity || view.rotation != 0f || view.scaleX != 1f || view.scaleY != 1f)) {
            HostTouchGate.hitTestInWindowCoords(view, x, y, pointBuf)
        } else if (view.getGlobalVisibleRect(rect)) {
            x >= rect.left.toFloat() && x < rect.right.toFloat() && y >= rect.top.toFloat() && y < rect.bottom.toFloat()
        } else {
            false
        }
        if (directHit) return true
        val grace = graceBoxProvider?.invoke()
        return HostTouchGrace.claims(
            x = x,
            y = y,
            nowMs = eventTime,
            current = null,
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
