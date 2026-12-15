package io.github.wzgrx.clearkit.view

/**
 * 宿主后台任务执行作用域（v2.8.0，CK28-02，零 Compose / 零 AndroidX 依赖）：
 * - 绝不暴露 `Activity` / `Window` / `DecorView` / `View`，强制隔离后台线程与 UI 引用；
 * - [isCancelled] 与 [throwIfCancelled] 供耗时循环定期检查取消、超时、页面销毁或线程中断状态；
 * - [reportProgress] 将进度合并提交至所属 [ProgressTokenOwner]，任务进入任意终态后立即返回 `false`。
 */
@ClearExperimentalApi
interface HostTaskScope {
    val isCancelled: Boolean

    fun throwIfCancelled()

    fun reportProgress(
        label: String,
        fraction: Float,
    ): Boolean
}
