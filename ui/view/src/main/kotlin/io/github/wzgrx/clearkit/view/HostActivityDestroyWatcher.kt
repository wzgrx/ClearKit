package io.github.wzgrx.clearkit.view

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 纯平台 API 的 Activity 销毁监听绑定（v2.8.0，CK28-06，零 AndroidX 依赖）：
 * - `Application.ActivityLifecycleCallbacks` 仅弱引用目标 [Activity] 与业务监听记录 [WatchRecord]，
 *   杜绝 `Application -> LifecycleCallbacks -> onDestroy 闭包 -> Dialog/View -> Activity` 反向强持有环；
 * - 调用方在监听期间保留返回的解除句柄，由它强持有记录。页面索引仅保留弱引用，
 *   避免清理闭包经由 Dialog 或 View 反向持有弱键。
 */
internal object HostActivityDestroyWatcher {
    private class WatchRecord(
        onDestroy: () -> Unit,
    ) {
        @Volatile
        private var action: (() -> Unit)? = onDestroy
        private val firedOrDisposed = AtomicBoolean(false)

        fun consumeAction(): (() -> Unit)? {
            if (!firedOrDisposed.compareAndSet(false, true)) return null
            val fn = action
            action = null
            return fn
        }

        fun clear() {
            firedOrDisposed.set(true)
            action = null
        }
    }

    private val lock = Any()
    private val recordsByActivity = WeakHashMap<Activity, MutableSet<WeakReference<WatchRecord>>>()

    fun watch(activity: Activity, onDestroy: () -> Unit): () -> Unit {
        val app = activity.application ?: return {}
        return watch(activity, app, onDestroy)
    }

    internal fun watch(activity: Activity, app: Application, onDestroy: () -> Unit): () -> Unit {
        if (activity.isDestroyed) {
            try {
                onDestroy()
            } catch (_: Exception) {
                // 隔离已销毁页面的清理异常。
            }
            return {}
        }

        val record = WatchRecord(onDestroy)
        val activityRef = WeakReference(activity)
        val recordRef = WeakReference(record)
        synchronized(lock) {
            val records = recordsByActivity.getOrPut(activity) { LinkedHashSet() }
            records.removeAll { it.get() == null }
            records.add(recordRef)
        }
        val unregistered = AtomicBoolean(false)

        lateinit var callbacks: Application.ActivityLifecycleCallbacks

        fun unregisterCallbacksSafe() {
            if (!unregistered.compareAndSet(false, true)) return
            try {
                app.unregisterActivityLifecycleCallbacks(callbacks)
            } catch (_: Exception) {
                // 宿主 Application 异常时忽略。
            }
            val act = activityRef.get()
            if (act != null) {
                synchronized(lock) {
                    val set = recordsByActivity[act]
                    if (set != null) {
                        set.remove(recordRef)
                        if (set.isEmpty()) recordsByActivity.remove(act)
                    }
                }
            }
        }

        callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(a: Activity) {
                val target = activityRef.get()
                val rec = recordRef.get()
                if (target == null || rec == null) {
                    unregisterCallbacksSafe()
                    return
                }
                if (a === target) {
                    unregisterCallbacksSafe()
                    val fn = rec.consumeAction()
                    if (fn != null) {
                        try {
                            fn()
                        } catch (_: Exception) {
                            // 销毁清理隔离普通异常，确保宿主其他生命周期回调继续执行。
                        }
                    }
                }
            }
        }

        try {
            app.registerActivityLifecycleCallbacks(callbacks)
            if (activity.isDestroyed) callbacks.onActivityDestroyed(activity)
        } catch (_: Exception) {
            record.clear()
            unregisterCallbacksSafe()
            return {}
        }
        return {
            record.clear()
            unregisterCallbacksSafe()
        }
    }

    /** 供单测核验指定 Activity 活跃销毁监听计数（回收后应归零）。 */
    internal fun activeWatcherCountForTest(activity: Activity): Int = synchronized(lock) {
        recordsByActivity[activity]?.count { it.get() != null } ?: 0
    }
}
