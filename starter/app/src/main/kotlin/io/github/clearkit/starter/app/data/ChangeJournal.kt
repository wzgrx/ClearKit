package io.github.clearkit.starter.app.data

import android.content.Context
import androidx.core.content.edit
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.SettingPages
import io.github.clearkit.starter.model.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull

/**
 * 最近改动（首页“最近改动”）：App 和【宿主】里改的设置都记一条（精确存储键、基础键、改前、改后、时间），最多 [KEEP] 条。
 * - 使用单把锁串行化读取与持久化，并发写入不丢不乱序；
 * - 使用线程局部 [pauseDepth] / [undoingKey]，批量操作与撤销不影响其它线程的正常记录；
 * - 撤销按精确 [Change.storageKey] 写回原始配置层并校验当前值未被后续修改覆盖。
 */
class ChangeJournal(context: Context) {
    data class Change(
        val key: String,
        val before: Any?,
        val after: Any?,
        val at: Long,
        /** 完整持久化存储键（全局键或 `层|设置键`）；旧版缺失此字段的历史记录禁止误撤销。 */
        val storageKey: String = key,
        val canUndo: Boolean = true,
    ) {
        /** 这条改动所属的分层名称（全局层返回 null）。 */
        val layer: String? get() = ConfigScope.split(storageKey)?.first
    }

    private val lock = Any()
    private val prefs = (context.applicationContext ?: context).getSharedPreferences("change_journal", Context.MODE_PRIVATE)
    private val _changes = MutableStateFlow(load())
    val changes: StateFlow<List<Change>> = _changes

    /** 仅抑制当前线程正在撤销的那一项，不干扰其他并发写入。 */
    private val undoingKey = ThreadLocal<String?>()

    /** 仅抑制当前线程的批量写入记录，不误吞其他并发线程写入。 */
    private val pauseDepth = ThreadLocal.withInitial { 0 }

    /** [block] 里的写入在当前线程不记（恢复、应用方案这类整批写入）。 */
    fun <R> paused(block: () -> R): R {
        val cur = pauseDepth.get() ?: 0
        pauseDepth.set(cur + 1)
        return try {
            block()
        } finally {
            if (cur == 0) pauseDepth.remove() else pauseDepth.set(cur)
        }
    }

    /** 兼容旧三参签名（全局层键）。 */
    fun record(key: String, before: Any?, after: Any?) {
        val base = ConfigScope.split(key)?.second ?: key
        record(storageKey = key, baseKey = base, before = before, after = after)
    }

    fun record(storageKey: String, baseKey: String, before: Any?, after: Any?) {
        if (storageKey == undoingKey.get() || (pauseDepth.get() ?: 0) > 0) return
        val base = baseKey.substringAfter("@").let { k -> if (Settings.byKey(k) != null) k else baseKey }
        if (base in SettingPages.INTERNAL || Settings.byKey(base) == null) return
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val list = _changes.value.toMutableList()
            // 同一存储键在 1 分钟内连续改（如名单逐个添加）合并成一条，保留最早的改前值
            val last = list.firstOrNull()
            if (last != null && last.storageKey == storageKey && last.canUndo && now - last.at < 60_000L) {
                list[0] = last.copy(after = after, at = now)
            } else {
                list.add(0, Change(key = base, before = before, after = after, at = now, storageKey = storageKey, canUndo = true))
            }
            val trimmed = list.take(KEEP)
            _changes.value = trimmed
            prefs.edit { putString("list", encode(trimmed)) }
        }
    }

    /**
     * 把这一条改回原层旧值；若为旧版缺少层信息的记录或当前存储值已被后续修改覆盖，则不覆写并返回 false。
     */
    fun undo(change: Change, store: SettingsStore): Boolean {
        if (!change.canUndo) return false
        val s = Settings.byKey(change.key) ?: return false
        val split = ConfigScope.split(change.storageKey)
        if (split != null && (!ConfigScope.isValidOverrideLayer(split.first) || !ConfigScope.scopable(s))) {
            return false
        }
        var applied = false
        undoingKey.set(change.storageKey)
        try {
            store.atomically {
                if (rawStored(change.storageKey) != change.after) return@atomically
                val v = change.before
                if (v == null) {
                    applyStorageChanges(emptyMap(), listOf(change.storageKey to s))
                } else {
                    applyStorageChanges(mapOf(change.storageKey to (s to v)), emptyList())
                }
                applied = true
            }
        } finally {
            undoingKey.remove()
        }
        if (applied) {
            synchronized(lock) {
                val rest = _changes.value.filterNot { it === change }
                _changes.value = rest
                prefs.edit { putString("list", encode(rest)) }
            }
        }
        return applied
    }

    private fun load(): List<Change> {
        val text = prefs.getString("list", null) ?: return emptyList()
        return try {
            Json.parseToJsonElement(text).jsonArray.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val key = (o["k"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val sk = (o["sk"] as? JsonPrimitive)?.contentOrNull
                val at = (o["t"] as? JsonPrimitive)?.longOrNull ?: 0L
                Change(
                    key = key,
                    before = value(o["b"]),
                    after = value(o["a"]),
                    at = at,
                    storageKey = sk ?: key,
                    canUndo = sk != null,
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encode(list: List<Change>): String = JsonArray(
        list.map { c ->
            val map = linkedMapOf<String, JsonElement>(
                "k" to JsonPrimitive(c.key),
                "b" to element(c.before),
                "a" to element(c.after),
                "t" to JsonPrimitive(c.at),
            )
            if (c.canUndo) map["sk"] = JsonPrimitive(c.storageKey)
            JsonObject(map)
        },
    ).toString()

    private fun element(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is Boolean -> JsonObject(mapOf("b" to JsonPrimitive(v)))
        is Int -> JsonObject(mapOf("i" to JsonPrimitive(v)))
        is Long -> JsonObject(mapOf("l" to JsonPrimitive(v)))
        is Float -> if (v.isFinite()) JsonObject(mapOf("f" to JsonPrimitive(v))) else JsonNull
        is String -> JsonObject(mapOf("s" to JsonPrimitive(v)))
        is Set<*> -> JsonObject(mapOf("set" to JsonArray(v.map { JsonPrimitive(it.toString()) })))
        else -> JsonNull
    }

    private fun value(e: JsonElement?): Any? {
        val o = (e as? JsonObject) ?: return null
        (o["b"] as? JsonPrimitive)?.let { return it.booleanOrNull }
        (o["i"] as? JsonPrimitive)?.let { return it.intOrNull }
        (o["l"] as? JsonPrimitive)?.let { return it.longOrNull }
        (o["f"] as? JsonPrimitive)?.let { return it.floatOrNull?.takeIf { f -> f.isFinite() } }
        (o["s"] as? JsonPrimitive)?.let { return it.contentOrNull }
        (o["set"] as? JsonArray)?.let { items ->
            return items.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        }
        return null
    }

    companion object {
        const val KEEP = 40
    }
}
