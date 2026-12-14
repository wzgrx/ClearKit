package io.github.clearkit.starter.app.data

import android.content.Context
import androidx.core.content.edit
import io.github.clearkit.starter.model.bridge.Bridge
import io.github.clearkit.starter.model.bridge.HostStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 【宿主】报来的计数（只有次数）：存最近一份，App 重开后还能看到。
 * 内存快照与持久化共享同一把锁，避免并发上报与清零交错写回旧值。
 */
class StatsRepository(context: Context) {
    private val lock = Any()
    private val prefs = (context.applicationContext ?: context).getSharedPreferences("host_stats", Context.MODE_PRIVATE)
    private val _stats = MutableStateFlow(load())
    val stats: StateFlow<HostStats?> = _stats

    private fun load(): HostStats? = prefs.getString("last", null)?.let { raw ->
        try {
            Bridge.json.decodeFromString(HostStats.serializer(), raw)
        } catch (_: Exception) {
            null
        }
    }

    fun update(json: String) {
        val s = try {
            Bridge.json.decodeFromString(HostStats.serializer(), json)
        } catch (_: Exception) {
            return
        }
        update(s)
    }

    fun update(stats: HostStats) = synchronized(lock) {
        val current = _stats.value
        if (current != null && stats.reportedAt > 0L && current.reportedAt > stats.reportedAt) return@synchronized
        _stats.value = stats
        prefs.edit { putString("last", Bridge.json.encodeToString(HostStats.serializer(), stats)) }
    }

    fun clearPrefix(prefix: String) = synchronized(lock) {
        val s = _stats.value ?: return@synchronized
        val cleared = s.copy(totals = s.totals.filterKeys { !it.startsWith(prefix) })
        _stats.value = cleared
        prefs.edit { putString("last", Bridge.json.encodeToString(HostStats.serializer(), cleared)) }
    }
}
