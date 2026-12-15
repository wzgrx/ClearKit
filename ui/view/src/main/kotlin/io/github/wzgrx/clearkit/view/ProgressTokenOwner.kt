package io.github.wzgrx.clearkit.view

import java.io.Closeable

/**
 * 顶部进度胶囊所有权句柄（v2.8.0，CK28-01，零 Compose / 零 AndroidX 依赖）：
 * - 强绑定单次进度会话的唯一非零 [token] 与世代号，被同窗口新进度接管或关闭后 [isActive] 立即变为 `false`；
 * - [update] 支持任意线程高频调用，内部按窗口槽位合并提交至主线程，仅应用最新快照；
 * - [close] 严格幂等，仅释放自身对应的进度胶囊，绝不误关其他窗口或后续新创建的进度任务。
 */
@ClearExperimentalApi
interface ProgressTokenOwner : Closeable {
    val token: ProgressToken

    val isActive: Boolean

    fun update(
        label: String,
        fraction: Float,
    ): Boolean

    override fun close()
}
