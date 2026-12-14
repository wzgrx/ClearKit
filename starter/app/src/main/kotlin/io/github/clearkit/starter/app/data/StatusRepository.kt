package io.github.clearkit.starter.app.data

import android.content.Context
import androidx.core.content.edit
import io.github.clearkit.starter.model.bridge.Bridge
import io.github.clearkit.starter.model.bridge.RuntimeStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 【宿主】进程经桥接报来的运行状态，按客户端包名各留最近一份（串行化更新，绝不用旧报告覆盖新报告）。 */
class StatusRepository(context: Context) {
    private val lock = Any()
    private val prefs = (context.applicationContext ?: context).getSharedPreferences("runtime_status", Context.MODE_PRIVATE)
    private val _all = MutableStateFlow(load())

    /** 客户端包名 → 最近一次报告。 */
    val all: StateFlow<Map<String, RuntimeStatus>> = _all
    private val _status = MutableStateFlow(_all.value.values.maxByOrNull { it.reportedAt })

    /** 最近一次报告（不管哪个客户端）。 */
    val status: StateFlow<RuntimeStatus?> = _status

    fun update(json: String) {
        val parsed = try {
            Bridge.json.decodeFromString(RuntimeStatus.serializer(), json)
        } catch (_: Exception) {
            return
        }
        update(parsed)
    }

    fun update(parsed: RuntimeStatus) = synchronized(lock) {
        val existing = _all.value[parsed.hostPackage]
        if (existing != null && existing.reportedAt > parsed.reportedAt) return@synchronized
        val encoded = Bridge.json.encodeToString(RuntimeStatus.serializer(), parsed)
        prefs.edit { putString("last:${parsed.hostPackage}", encoded) }
        val nextAll = _all.value + (parsed.hostPackage to parsed)
        _all.value = nextAll
        _status.value = nextAll.values.maxByOrNull { it.reportedAt }
    }

    private fun load(): Map<String, RuntimeStatus> = prefs.all
        .filterKeys { it.startsWith("last:") }
        .values
        .mapNotNull { v ->
            val raw = v as? String ?: return@mapNotNull null
            try {
                Bridge.json.decodeFromString(RuntimeStatus.serializer(), raw)
            } catch (_: Exception) {
                null
            }
        }
        .associateBy { it.hostPackage }
}
