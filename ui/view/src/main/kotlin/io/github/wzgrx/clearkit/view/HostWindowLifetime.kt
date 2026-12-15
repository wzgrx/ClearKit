package io.github.wzgrx.clearkit.view

import java.util.concurrent.atomic.AtomicBoolean

/**
 * 宿主浮层/弹窗统一生命周期清理器（v2.8.0，CK28-06，零 AndroidX 依赖）：
 * - 维护一次性幂等终止标志与有序释放步骤队列；
 * - 任意单项普通清理异常均被隔离记录，绝不跳过后续资源释放或中断 `Dialog.dismiss()`；
 * - 清理完毕自动清空步骤引用，防止闭包反向强持有页面或窗口。
 */
internal class HostWindowLifetime {
    enum class State {
        PENDING_ATTACH,
        ATTACHED,
        DETACHED,
        DISPOSED,
    }

    private val lock = Any()
    private val steps = ArrayList<Pair<String, () -> Unit>>()
    private val disposed = AtomicBoolean(false)

    @Volatile
    var state: State = State.PENDING_ATTACH
        private set

    val isDisposed: Boolean get() = disposed.get()

    fun markAttached() {
        if (!disposed.get() && state == State.PENDING_ATTACH) {
            state = State.ATTACHED
        }
    }

    fun markDetached() {
        if (!disposed.get()) {
            state = State.DETACHED
        }
    }

    /** 注册一个清理步骤；若生命周期已释放则立即在当前调用安全执行一次。 */
    fun addCleanup(name: String, step: () -> Unit) {
        val runNow = synchronized(lock) {
            if (disposed.get()) {
                true
            } else {
                steps.add(name to step)
                false
            }
        }
        if (runNow) {
            try {
                step()
            } catch (_: Exception) {
                // 已释放后立即补清隔离普通异常。
            }
        }
    }

    /**
     * 幂等执行全部已注册清理步骤（按注册顺序），单项普通异常绝不阻断其余步骤，
     * 并返回收集到的非致命异常列表供单测/诊断观测。
     */
    fun dispose(): List<Throwable> {
        if (!disposed.compareAndSet(false, true)) return emptyList()
        state = State.DISPOSED
        val snapshot = synchronized(lock) {
            val copy = ArrayList(steps)
            steps.clear()
            copy
        }
        val errors = ArrayList<Throwable>()
        for (i in snapshot.indices) {
            try {
                snapshot[i].second.invoke()
            } catch (e: VirtualMachineError) {
                throw e
            } catch (e: ThreadDeath) {
                throw e
            } catch (e: Exception) {
                errors.add(e)
            }
        }
        return errors
    }
}
