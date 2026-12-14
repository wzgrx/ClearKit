package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import java.lang.ref.WeakReference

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
 * 宿主进程按 Activity 隔离的多窗口叠层追踪栈（v2.5.0，全 `WeakReference` 防泄漏，零 AndroidX 依赖）：
 * - [trackOwnWindow] 登记模块自建 Dialog 窗口（`HostDialog` / `HostNavPanel` 自动登记）；
 * - [trackForeignWindow] 登记宿主自建评论弹层/分享弹窗等异源窗口；
 * - [topOverlayFor] 返回当前最顶层可见容器，使 `HostToast`、`HostAdaptCard` 等永不被上层弹窗挡住；
 * - [covered] 判定宿主主窗口是否正被独立弹层窗口覆盖（浮层据此自动切用独立 Dialog 承载）。
 */
object HostOverlayStack {
    private class Entry(activity: Activity, decor: ViewGroup, window: Window?) {
        val activity = WeakReference(activity)
        val decor = WeakReference(decor)
        val window = window?.let { WeakReference(it) }
    }

    private val stack = HostOverlayRegistry<Entry>()

    /** 登记模块自身创建的独立窗口，返回窗口关闭时调用的幂等解绑函数。 */
    fun trackOwnWindow(activity: Activity, window: Window): () -> Unit {
        stack.prune { it.activity.get() == null || it.decor.get() == null }
        val decor = window.decorView as? ViewGroup ?: return {}
        val entry = Entry(activity, decor, window)
        stack.push(entry)
        var removed = false
        return {
            if (!removed) {
                removed = true
                stack.remove(entry)
            }
        }
    }

    /**
     * 登记宿主异源弹层窗口（如评论 BottomSheet、转发弹窗的 `DecorView`）：
     * 同一个 `decorView` 只登记一次，返回可选的手动移除回调（不调用时也会在离窗或 GC 后自动裁剪）。
     */
    fun trackForeignWindow(activity: Activity, decorView: ViewGroup): () -> Unit {
        stack.prune { it.activity.get() == null || it.decor.get() == null }
        if (decorView === activity.window?.decorView) return {}
        if (stack.any { it.decor.get() === decorView }) return {}
        val entry = Entry(activity, decorView, resolveWindowOf(decorView))
        stack.push(entry)
        var removed = false
        return {
            if (!removed) {
                removed = true
                stack.remove(entry)
            }
        }
    }

    /** 获取 [activity] 当前最顶层可见窗口目标；无叠层时回退到页面主窗口。 */
    fun topOverlayFor(activity: Activity): HostOverlayTarget? {
        stack.prune { it.activity.get() == null || it.decor.get() == null }
        val top = stack.top { it.activity.get() === activity && isDecorShowing(it.decor.get()) }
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
