package io.github.wzgrx.clearkit.view

/**
 * 宿主异步任务统一终态竞争状态机（v2.8.0，CK28-02，100% 纯 JVM 可单测）：
 * ```text
 * CREATED -> QUEUED -> RUNNING -> RESULT_PENDING -> { SUCCESS, FAILURE, CANCELLED, REJECTED, TIMEOUT, DESTROYED }
 *               \___________\_____________________/
 * ```
 * 保证每个任务在并发取消、超时、页面销毁、执行完成与调度拒绝的任意交错下，最多且仅取得一次终态。
 */
internal class HostTaskStateMachine {
    enum class State {
        CREATED,
        QUEUED,
        RUNNING,
        RESULT_PENDING,
        SUCCESS,
        FAILURE,
        CANCELLED,
        REJECTED,
        TIMEOUT,
        DESTROYED,
        ;

        val isTerminal: Boolean
            get() = this == SUCCESS ||
                this == FAILURE ||
                this == CANCELLED ||
                this == REJECTED ||
                this == TIMEOUT ||
                this == DESTROYED
    }

    private val lock = Any()
    private var current: State = State.CREATED

    val state: State get() = synchronized(lock) { current }

    val isDone: Boolean get() = synchronized(lock) { current.isTerminal }

    val isCancelledState: Boolean get() = synchronized(lock) { current == State.CANCELLED }

    val isStopRequested: Boolean
        get() = synchronized(lock) {
            current == State.CANCELLED ||
                current == State.TIMEOUT ||
                current == State.DESTROYED ||
                current == State.REJECTED
        }

    fun markQueued(): Boolean = synchronized(lock) {
        if (current != State.CREATED) return@synchronized false
        current = State.QUEUED
        true
    }

    fun markRunning(): Boolean = synchronized(lock) {
        if (current != State.QUEUED) return@synchronized false
        current = State.RUNNING
        true
    }

    fun markResultPending(): Boolean = synchronized(lock) {
        if (current != State.RUNNING && current != State.QUEUED) return@synchronized false
        current = State.RESULT_PENDING
        true
    }

    /** 尝试原子抢占终态 [terminal]；仅当当前未处于终态且合法时返回 `true`。 */
    fun tryComplete(terminal: State): Boolean = synchronized(lock) {
        if (!terminal.isTerminal || current.isTerminal) return@synchronized false
        if ((terminal == State.SUCCESS || terminal == State.FAILURE) &&
            current != State.RESULT_PENDING &&
            current != State.RUNNING &&
            current != State.QUEUED
        ) {
            return@synchronized false
        }
        current = terminal
        true
    }
}
