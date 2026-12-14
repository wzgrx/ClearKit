package io.github.clearkit.starter.hook.runtime

import android.app.Activity
import android.os.Handler
import android.os.Looper
import io.github.wzgrx.dexadapt.io.AtomicFiles
import java.io.File

/**
 * 功能被自动停用时在【宿主】里提醒一次：
 * - 连续出错熔断（本次运行停用）：熔断那一刻排进提醒；
 * - 上次导致【宿主】崩溃、这次启动没装（CRASH_DISABLED）：每条崩溃记录只有在真正展示成功后才原子持久化已读标记。
 */
class FeatureStopNotices(private val file: File) {
    data class Notice(val title: String, val reason: String)

    private data class PendingItem(val notice: Notice, val persistKey: String? = null)

    private val main = Handler(Looper.getMainLooper())
    private val pending = ArrayList<PendingItem>()

    /** 熔断（主线程或 Hook 所在线程都可能调用）。 */
    fun circuitTripped(title: String) = post(PendingItem(Notice(title, "连续出错")))

    /** 这次启动因为上次崩溃没装的功能：[crashedAt] 是那次崩溃的时间（展示成功后再持久化去重键）。 */
    fun crashDisabled(id: String, title: String, crashedAt: Long) {
        val key = "$id@$crashedAt"
        val shown = readShownKeys()
        if (key in shown) return
        post(PendingItem(Notice(title, "上次导致【宿主】崩溃"), persistKey = key))
    }

    private fun readShownKeys(): Set<String> = try {
        if (file.isFile) file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.toSet() else emptySet()
    } catch (_: Exception) {
        emptySet()
    }

    private fun markShown(keys: List<String>) {
        if (keys.isEmpty()) return
        try {
            val merged = (readShownKeys().toList() + keys).distinct().takeLast(50)
            AtomicFiles.writeText(file, merged.joinToString("\n"), fsync = true)
        } catch (e: Exception) {
            ModuleLog.w("stop notice record not saved", e)
        }
    }

    private fun post(item: PendingItem) {
        main.post {
            if (pending.none { it.notice.title == item.notice.title && it.persistKey == item.persistKey }) {
                pending += item
            }
            HostActivities.foreground()?.let(::flush)
        }
    }

    /** 有页面在前台时显示攒下的提醒（主线程）；仅在 [presenter] 成功返回后清理队列并落盘已读键。 */
    fun flush(activity: Activity) {
        if (pending.isEmpty() || activity.isFinishing || activity.isDestroyed) return
        val show = presenter ?: return
        val snapshot = pending.toList()
        val (message, detail) = text(snapshot.map { it.notice })
        try {
            show(activity, message, detail)
            pending.removeAll(snapshot.toSet())
            markShown(snapshot.mapNotNull { it.persistKey })
        } catch (e: Exception) {
            ModuleLog.w("stop notice not shown", e)
        }
    }

    companion object {
        /** 显示提醒：页面、主文字、说明。由 hook/features 在加载时设置。 */
        @Volatile
        var presenter: ((Activity, String, String?) -> Unit)? = null

        /** 提醒文字（纯函数，可单测）。 */
        fun text(notices: List<Notice>): Pair<String, String?> {
            if (notices.size == 1) {
                val n = notices.single()
                return "【模块】：${n.title} 已暂停（${n.reason}）" to "可在设置里重新启用"
            }
            val names = notices.take(3).joinToString("、") { it.title } + if (notices.size > 3) " 等" else ""
            val reasons = notices.map { it.reason }.distinct().joinToString("、")
            return "【模块】：${notices.size} 个功能已暂停（$reasons）" to "$names · 可在设置里重新启用"
        }
    }
}
