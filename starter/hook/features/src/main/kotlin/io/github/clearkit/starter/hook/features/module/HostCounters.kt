package io.github.clearkit.starter.hook.features.module

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.clearkit.starter.hook.runtime.BridgeClient
import io.github.clearkit.starter.hook.runtime.FeatureRuntime
import io.github.clearkit.starter.model.Impact
import io.github.clearkit.starter.model.bridge.Bridge
import io.github.clearkit.starter.model.bridge.HostStats
import io.github.clearkit.starter.model.settings.IntSetting
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 【宿主】里的计数，报给 App 显示（首页“这周帮你挡下 N 条”、开关下面的“这周起作用 N 次”）：
 * - 内存累计与 `SharedPreferences` 持久化受同一把锁串行化保护，杜绝并发线程乱序回写较小旧值；
 * - 启动早期（`Application` 尚未建好前）的增量会在首次加载磁盘记录时累加合并而非覆盖。
 */
internal object HostCounters {
    private const val PREFS = "module_stats"

    /** 前缀 → 清除令牌（App 里有“清零”按钮的计数在这里登记）。 */
    private val RESETS: List<Pair<String, IntSetting>> = emptyList()

    private val lock = Any()
    private val totals = HashMap<String, Long>()
    private val process = ConcurrentHashMap<String, AtomicLong>()
    private val startedAt = System.currentTimeMillis()
    private val scheduled = AtomicBoolean(false)
    private var loaded = false
    private var pruned = 0
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private fun context(): Context? = FeatureRuntime.current?.application

    private fun ensureLoadedLocked() {
        if (loaded) return
        val p = context()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return
        val early = HashMap(totals)
        p.all.forEach { (k, v) ->
            if (!k.startsWith("_") && v is Long) {
                totals[k] = v + (early[k] ?: 0L)
            }
        }
        if (early.isNotEmpty()) {
            val editor = p.edit()
            early.keys.forEach { k -> totals[k]?.let { editor.putLong(k, it) } }
            editor.apply()
        }
        loaded = true
        syncResetTokenLocked()
    }

    /** App 的令牌变了：清掉那个前缀的累计。 */
    fun syncResetToken() = synchronized(lock) {
        syncResetTokenLocked()
    }

    private fun syncResetTokenLocked() {
        val settings = FeatureRuntime.current?.settings ?: return
        val p = context()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return
        for ((prefix, setting) in RESETS) {
            val token = settings[setting]
            val key = "_reset.$prefix"
            if (p.getInt(key, 0) == token) continue
            val e = p.edit().putInt(key, token)
            totals.keys.filter { it.startsWith(prefix) }.forEach {
                totals.remove(it)
                e.remove(it)
            }
            e.apply()
            schedule()
        }
    }

    /** 累计里的一项（没有为 null）。 */
    fun get(key: String): Long? = synchronized(lock) {
        ensureLoadedLocked()
        syncResetTokenLocked()
        totals[key]
    }

    /** 直接设成某个值（同一锁内更新内存并持久化）。 */
    fun set(key: String, value: Long) {
        val changed = synchronized(lock) {
            ensureLoadedLocked()
            if (totals[key] == value) return@synchronized false
            totals[key] = value
            context()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putLong(key, value)?.apply()
            true
        }
        if (changed) schedule()
    }

    fun total(key: String, n: Long = 1) {
        synchronized(lock) {
            ensureLoadedLocked()
            syncResetTokenLocked()
            val next = (totals[key] ?: 0L) + n
            totals[key] = next
            context()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putLong(key, next)?.apply()
        }
        schedule()
    }

    /** 按周累计（首页“这周帮你挡下”）：键是 `w<年周>.<种类>`，只留这周和上周。 */
    fun week(kind: String, n: Long = 1) {
        val now = System.currentTimeMillis()
        val id = weekId(now)
        synchronized(lock) {
            ensureLoadedLocked()
            syncResetTokenLocked()
            val key = "w$id.$kind"
            val next = (totals[key] ?: 0L) + n
            totals[key] = next
            val editor = context()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            editor?.putLong(key, next)
            if (pruned != id) {
                pruned = id
                val keep = setOf("w$id.", "w${weekId(now - 7L * 86_400_000)}.")
                val stale = totals.keys.filter {
                    it.startsWith("w") && it.contains('.') && keep.none(it::startsWith) && it.substringBefore('.').drop(1).all(Char::isDigit)
                }
                stale.forEach {
                    totals.remove(it)
                    editor?.remove(it)
                }
            }
            editor?.apply()
        }
        schedule()
    }

    /** 年 × 100 + ISO 周数（周一开始）。 */
    fun weekId(millis: Long): Int {
        val d = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        val wf = WeekFields.ISO
        return d.get(wf.weekBasedYear()) * 100 + d.get(wf.weekOfWeekBasedYear())
    }

    /** 接上规则里的隐藏计数（重复调用无妨）。 */
    fun attachImpact() {
        if (Impact.sink == null) Impact.sink = { kind, n -> week(kind, n.toLong()) }
        if (Impact.hitSink == null) {
            Impact.hitSink = { key, entry -> week("hit.$key.${Impact.entryId(entry)}") }
        }
    }

    fun process(key: String, n: Long = 1) {
        process.getOrPut(key) { AtomicLong() }.addAndGet(n)
        schedule()
    }

    private fun schedule() {
        if (!scheduled.compareAndSet(false, true)) return
        main.postDelayed({
            scheduled.set(false)
            report()
        }, 5_000)
    }

    private fun report() {
        val app = context() ?: return
        val totalsCopy = synchronized(lock) {
            ensureLoadedLocked()
            syncResetTokenLocked()
            HashMap(totals)
        }
        val stats = HostStats(
            hostPackage = app.packageName,
            totals = totalsCopy,
            process = process.mapValues { it.value.get() },
            startedAt = startedAt,
            reportedAt = System.currentTimeMillis(),
        )
        BridgeClient.post(app, Bridge.METHOD_STATS, Bridge.json.encodeToString(HostStats.serializer(), stats))
    }
}
