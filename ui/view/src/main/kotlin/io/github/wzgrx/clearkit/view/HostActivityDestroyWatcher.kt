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
 * - 活跃记录挂载于按 [Activity] 弱键索引的页面锚点表 [recordsByActivity]，保证组件正常展示期间不被提前 GC，
 *   并在手动解除、Activity 销毁或 GC 回收时幂等注销底层回调并立即清空业务闭包。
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
    private val recordsByActivity = WeakHashMap<Activity, MutableSet<WatchRecord>>()

    fun watch(activity: Activity, onDestroy: () -> Unit): () -> Unit {
        val app = activity.application ?: return {}
        if (activity.isDestroyed) {
            try {
                onDestroy()
            } catch (_: Exception) {
                // 隔离已销毁页面的清理异常。
            }
            return {}
        }

        val record = WatchRecord(onDestroy)
        synchronized(lock) {
            recordsByActivity.getOrPut(activity) { LinkedHashSet() }.add(record)
        }

        val activityRef = WeakReference(activity)
        val recordRef = WeakReference(record)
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
            val rec = recordRef.get()
            if (act != null && rec != null) {
                synchronized(lock) {
                    val set = recordsByActivity[act]
                    if (set != null) {
                        set.remove(rec)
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

        return try {
            app.registerActivityLifecycleCallbacks(callbacks)
            val dispose: () -> Unit = {
                record.clear()
                unregisterCallbacksSafe()
            }
            dispose
        } catch (_: Exception) {
            record.clear()
            synchronized(lock) {
                recordsByActivity[activity]?.remove(record)
                if (recordsByActivity[activity]?.isEmpty() == true) {
                    recordsByActivity.remove(activity)
                }
            }
            val noop: () -> Unit = {}
            noop
        }
    }

    /** 供单测核验指定 Activity 活跃销毁监听计数（回收后应归零）。 */
    internal fun activeWatcherCountForTest(activity: Activity): Int = synchronized(lock) {
        recordsByActivity[activity]?.size ?: 0
    }
}
