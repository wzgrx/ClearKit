package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 可挂载浮层的最顶层窗口目标（v2.5.0）：
 * [decor] 为目标根视图容器；[window] 在异源宿主弹层反射受限时可能为 `null`；
 * [ownedByPage] 为 `true` 表示页面主窗口，为 `false` 表示当前正叠着模块或宿主弹窗。
 */
data class HostOverlayTarget(
    val decor: ViewGroup,
    val window: Window?,
    val ownedByPage: Boolean,
)

/** 按后进先出维护的多窗口叠层纯栈（100% JVM 可单测）。 */
internal class HostOverlayRegistry<T : Any> {
    private val items = ArrayList<T>()

    val size: Int get() = items.size

    fun push(item: T) {
        items.remove(item)
        items.add(item)
    }

    fun remove(item: T): Boolean = items.remove(item)

    fun any(predicate: (T) -> Boolean): Boolean = items.any(predicate)

    fun prune(dead: (T) -> Boolean) {
        items.removeAll(dead)
    }

    fun top(usable: (T) -> Boolean): T? = items.lastOrNull(usable)

    fun clear() {
        items.clear()
    }
}

/**
 * 宿主进程按 Activity 隔离的多窗口叠层追踪栈（v2.8.0，CK28-06 线程安全与离窗自动回收强化版，零 AndroidX 依赖）：
 * - 全表变更统一加锁保护，解绑句柄采用 [AtomicBoolean] 保证跨线程幂等；
 * - 显式追踪 `PENDING_ATTACH` / `ATTACHED` / `DETACHED` / `DISPOSED` 窗口阶段，
 *   曾附着随后离窗的 Decor 立即从栈移除，绝不因外部强持有旧 Decor 而长期占据顶部选择；
 * - [topOverlayFor] 校验 Activity 未结束未销毁、Decor 已附着可见且窗口有效。
 */
object HostOverlayStack {
    private class Entry(
        activity: Activity,
        decor: ViewGroup,
        window: Window?,
        initialAttached: Boolean,
    ) {
        val activity = WeakReference(activity)
        val decor = WeakReference(decor)
        val window = window?.let { WeakReference(it) }
        val removed = AtomicBoolean(false)

        @Volatile
        var state: HostWindowLifetime.State = if (initialAttached) {
            HostWindowLifetime.State.ATTACHED
        } else {
            HostWindowLifetime.State.PENDING_ATTACH
        }

        @Volatile
        var attachListener: View.OnAttachStateChangeListener? = null
    }

    private val lock = Any()
    private val stack = HostOverlayRegistry<Entry>()

    private fun detachListener(entry: Entry) {
        val listener = entry.attachListener
        entry.attachListener = null
        val decor = entry.decor.get()
        if (listener != null && decor != null) {
            try {
                decor.removeOnAttachStateChangeListener(listener)
            } catch (_: Exception) {
                // 忽略离窗移除监听异常。
            }
        }
    }

    private fun removeEntry(entry: Entry) {
        if (!entry.removed.compareAndSet(false, true)) return
        entry.state = HostWindowLifetime.State.DISPOSED
        synchronized(lock) {
            stack.remove(entry)
        }
        detachListener(entry)
    }

    private fun pruneDeadLocked() {
        val dead = ArrayList<Entry>()
        stack.prune { entry ->
            val act = entry.activity.get()
            val decor = entry.decor.get()
            val isDead = entry.removed.get() ||
                entry.state == HostWindowLifetime.State.DETACHED ||
                entry.state == HostWindowLifetime.State.DISPOSED ||
                act == null ||
                act.isDestroyed ||
                decor == null ||
                (entry.state == HostWindowLifetime.State.ATTACHED && !decor.isAttachedToWindow)
            if (isDead) {
                entry.state = HostWindowLifetime.State.DISPOSED
                entry.removed.set(true)
                dead.add(entry)
            }
            isDead
        }
        for (i in dead.indices) {
            detachListener(dead[i])
        }
    }

    private fun registerDecor(activity: Activity, decor: ViewGroup, window: Window?): () -> Unit {
        val entry = Entry(
            activity = activity,
            decor = decor,
            window = window,
            initialAttached = decor.isAttachedToWindow,
        )
        val entryRef = WeakReference(entry)
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val e = entryRef.get() ?: return
                if (!e.removed.get() && e.state == HostWindowLifetime.State.PENDING_ATTACH) {
                    e.state = HostWindowLifetime.State.ATTACHED
                }
            }

            override fun onViewDetachedFromWindow(v: View) {
                val e = entryRef.get() ?: return
                e.state = HostWindowLifetime.State.DETACHED
                removeEntry(e)
            }
        }
        entry.attachListener = listener
        try {
            decor.addOnAttachStateChangeListener(listener)
        } catch (_: Exception) {
            entry.attachListener = null
        }

        synchronized(lock) {
            pruneDeadLocked()
            stack.push(entry)
        }
        return { removeEntry(entry) }
    }

    /** 登记模块自身创建的独立窗口，返回窗口关闭时调用的线程安全幂等解绑函数。 */
    fun trackOwnWindow(activity: Activity, window: Window): () -> Unit {
        if (activity.isFinishing || activity.isDestroyed) return {}
        val decor = window.decorView as? ViewGroup ?: return {}
        return registerDecor(activity, decor, window)
    }

    /**
     * 登记宿主异源弹层窗口（如评论 BottomSheet、转发弹窗的 `DecorView`）：
     * 同一 Activity 下的同一个 `decorView` 仅登记一次，返回幂等手动移除回调；
     * 离窗后立即自动从栈移除，避免强持有旧 Decor 长期污染顶部选择。
     */
    fun trackForeignWindow(activity: Activity, decorView: ViewGroup): () -> Unit {
        if (activity.isFinishing || activity.isDestroyed) return {}
        if (decorView === activity.window?.decorView) return {}
        synchronized(lock) {
            pruneDeadLocked()
            if (stack.any { it.decor.get() === decorView && it.activity.get() === activity }) {
                return {}
            }
        }
        return registerDecor(activity, decorView, resolveWindowOf(decorView))
    }

    /** 获取 [activity] 当前最顶层可见窗口目标；Activity 已结束或销毁时返回 `null`，无叠层时回退页面主窗口。 */
    fun topOverlayFor(activity: Activity): HostOverlayTarget? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val top = synchronized(lock) {
            pruneDeadLocked()
            stack.top { entry ->
                entry.activity.get() === activity &&
                    entry.state != HostWindowLifetime.State.DETACHED &&
                    entry.state != HostWindowLifetime.State.DISPOSED &&
                    isDecorShowing(entry.decor.get())
            }
        }
        if (top != null) {
            val decor = top.decor.get()
            if (decor != null) {
                return HostOverlayTarget(decor = decor, window = top.window?.get(), ownedByPage = false)
            }
        }
        val window = activity.window ?: return null
        val decor = window.decorView as? ViewGroup ?: return null
        return HostOverlayTarget(decor = decor, window = window, ownedByPage = true)
    }

    /** 判断 [activity] 主窗口上方是否正叠着模块或宿主的其他窗口。 */
    fun covered(activity: Activity): Boolean = topOverlayFor(activity)?.ownedByPage == false

    internal fun activeEntryCountForTest(): Int = synchronized(lock) {
        pruneDeadLocked()
        stack.size
    }

    private fun isDecorShowing(decor: View?): Boolean =
        decor != null &&
            decor.isAttachedToWindow &&
            decor.windowVisibility == View.VISIBLE &&
            decor.visibility == View.VISIBLE

    /** 尝试读取 `DecorView` 关联的 `Window`；在受限 ROM 或 PopupWindow 上安全回退 `null`。 */
    internal fun resolveWindowOf(decor: ViewGroup): Window? = resolveWindowReflect(decor)

    /** 逐层向父类推进反射查找 `mWindow`（每轮无条件推进父类，杜绝命中空字段时死循环）。 */
    @SuppressLint("DiscouragedPrivateApi")
    internal fun resolveWindowReflect(decor: Any): Window? = try {
        var cls: Class<*>? = decor.javaClass
        var found: Window? = null
        while (cls != null && cls != View::class.java && cls != Any::class.java) {
            val current = cls
            cls = current.superclass
            val field = try {
                current.getDeclaredField("mWindow")
            } catch (_: NoSuchFieldException) {
                continue
            }
            field.isAccessible = true
            val window = field.get(decor) as? Window
            if (window != null) {
                found = window
                break
            }
        }
        found
    } catch (_: Exception) {
        null
    }
}
