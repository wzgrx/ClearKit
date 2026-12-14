package io.github.clearkit.starter.app.data

import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException

/**
 * 后台任务申请前台（WorkManager setForeground）。Android 12 起 App 在后台时系统会拒绝
 * （ForegroundServiceStartNotAllowedException），此处显式捕获并按类别节流记录日志，返回 false 后由任务按普通后台任务继续运行，
 * 绝不吞没 [CancellationException] 或 [VirtualMachineError]。
 */
object ForegroundCompat {
    private const val TAG = "ClearForeground"
    private const val RECORD_EVERY_MS = 6 * 3_600_000L
    private val lastRecorded = ConcurrentHashMap<String, Long>()

    suspend fun promote(worker: CoroutineWorker, info: ForegroundInfo, what: String): Boolean = try {
        worker.setForeground(info)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        denied(what, e)
        false
    }

    /** 进度回调里更新前台通知（非挂起）：失败同样记下，不抛出；中断时恢复中断标志。 */
    fun promoteAsync(worker: CoroutineWorker, info: ForegroundInfo, what: String) {
        val future = try {
            worker.setForegroundAsync(info)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            denied(what, e)
            return
        }
        future.addListener(
            {
                try {
                    future.get()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    denied(what, e)
                } catch (e: ExecutionException) {
                    val cause = e.cause ?: e
                    if (cause is VirtualMachineError) throw cause
                    denied(what, cause)
                } catch (e: CancellationException) {
                    // 任务已取消，无需告警
                } catch (e: Exception) {
                    denied(what, e)
                }
            },
            Runnable::run,
        )
    }

    private fun denied(what: String, e: Throwable) {
        val now = System.currentTimeMillis()
        val last = lastRecorded[what] ?: 0L
        if (shouldRecord(last, now)) {
            lastRecorded[what] = now
            Log.w(TAG, "$what: cannot run in foreground, continuing as a background job", e)
        }
    }

    internal fun shouldRecord(last: Long, now: Long): Boolean = last == 0L || now - last >= RECORD_EVERY_MS
}
