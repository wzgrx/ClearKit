package io.github.clearkit.starter.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ChoiceSetting
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.FloatSetting
import io.github.clearkit.starter.model.settings.IntSetting
import io.github.clearkit.starter.model.settings.MapSettingsReader
import io.github.clearkit.starter.model.settings.SETTINGS_GROUP
import io.github.clearkit.starter.model.settings.Setting
import io.github.clearkit.starter.model.settings.Settings
import io.github.clearkit.starter.model.settings.SettingsReader
import io.github.clearkit.starter.model.settings.StringSetSetting
import io.github.clearkit.starter.model.settings.StringSetting
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

/**
 * App 里的这份设置是准的；每次写入同步到框架的 RemotePreferences，【宿主】进程从那里读。
 * 模块服务（重新）连上时整份推一次，模块没启用时改的设置也不会丢。
 */
private const val TAG = "ClearSettings"

class SettingsStore(context: Context) : SettingsReader {
    /** 一次持久化写入事件（保留精确存储键 [storageKey] 与该键写前的真实原值 [before]，供跨层撤销使用）。 */
    data class WriteEvent(
        val storageKey: String,
        val baseKey: String,
        val before: Any?,
        val after: Any?,
    )

    private val local: SharedPreferences = (context.applicationContext ?: context).getSharedPreferences("host_settings", Context.MODE_PRIVATE)
    private val _values = MutableStateFlow(snapshot())
    val values: StateFlow<Map<String, Any?>> = _values

    /** 单调递增写入版本号，供恢复确认页检测确认期间是否发生并发修改。 */
    private val versionCounter = AtomicLong(0L)
    val snapshotVersion: Long get() = versionCounter.get()

    /** Keys changed since start that need a host restart to apply. */
    private val _pendingRestart = MutableStateFlow<Set<String>>(emptySet())
    val pendingRestart: StateFlow<Set<String>> = _pendingRestart

    /** 需重启的设置第一次改动前的值；改回这个值就不再算待重启。只在 [lock] 里访问。 */
    private val restartBaseline = HashMap<String, Any?>()

    /** 每项待重启设置最近一次被改动的时间戳（毫秒），只在 [lock] 里访问。 */
    private val pendingSinceByKey = HashMap<String, Long>()

    /**
     * 写入锁：【宿主】经桥接（多个 binder 线程）和 App 界面会同时改设置，读-改-写（名单类设置）
     * 不加锁会丢一次修改。可重入：[atomically] 里可以再调 [set]、[reset]。
     */
    private val lock = Any()

    /** 严格按提交票号串行化 [onWrite] 回调派发，确保多线程并发写入既不乱序到达历史，又保留各线程暂停/撤销上下文。 */
    private val dispatchLock = ReentrantLock()
    private val dispatchTurn = dispatchLock.newCondition()
    private var nextDispatchTicket = 0L
    private var servingTicket = 0L

    @Volatile
    private var dispatchingThread: Thread? = null

    /** 单测钩子：用于在释放写入锁后、进入派发锁前人为制造调度交错以验证保序性。 */
    @Volatile
    internal var beforeDispatchHookForTest: (() -> Unit)? = null

    /** 单测计数器：记录单次提交期间本地 `local.edit` 执行次数，用于验证批量写入原子单次提交。 */
    internal val localEditCountForTest = AtomicLong(0L)

    /** [atomically] 嵌套层数和攒着的 [onWrite] 回调。 */
    private var depth = 0
    private val notices = ArrayList<WriteEvent>()

    /** 最早待重启改动的时间戳（没有为 0）。 */
    @Volatile
    var pendingSince = 0L
        private set

    private fun trackRestart(setting: Setting<*>, before: Any?, after: Any?) {
        if (!setting.needsRestart) return
        if (setting.key !in restartBaseline) restartBaseline[setting.key] = before
        val was = _pendingRestart.value
        val next = if (restartBaseline[setting.key] == after) {
            pendingSinceByKey.remove(setting.key)
            restartBaseline.remove(setting.key)
            was - setting.key
        } else {
            pendingSinceByKey[setting.key] = System.currentTimeMillis()
            was + setting.key
        }
        _pendingRestart.value = next
        pendingSince = pendingSinceByKey.values.minOrNull() ?: 0L
    }

    /** 【宿主】报告了在 [startedAt] 重新启动：仅清理在 [startedAt] 之前改动的待重启项，不误清更新的改动。 */
    fun hostStarted(startedAt: Long) {
        if (startedAt <= 0L) return
        clearPendingRestartBefore(startedAt)
    }

    /** 清理改动时间早于 [cutoffMillis] 的待重启项。 */
    fun clearPendingRestartBefore(cutoffMillis: Long) = synchronized(lock) {
        if (pendingSinceByKey.isEmpty()) return@synchronized
        val cleared = pendingSinceByKey.filterValues { it < cutoffMillis }.keys.toList()
        if (cleared.isEmpty()) return@synchronized
        cleared.forEach { k ->
            pendingSinceByKey.remove(k)
            restartBaseline.remove(k)
        }
        _pendingRestart.value = _pendingRestart.value - cleared.toSet()
        pendingSince = pendingSinceByKey.values.minOrNull() ?: 0L
    }

    private val reader = MapSettingsReader { _values.value[it] }

    init {
        ModuleService.onBind(::pushAll)
    }

    /**
     * 分层配置（设计 026）：开着且选了某个渠道时，读到的是这一层实际生效的值（全局 + 覆盖），
     * 写入和恢复默认只动这一层的覆盖键。
     */
    private fun layer(all: Map<String, *> = local.all): String? {
        if (all[Settings.Scope.enabled.key] != true) return null
        return (all[Settings.Scope.edit.key] as? String)?.takeIf { it != ConfigScope.GLOBAL }
    }

    /** 现在编辑的是哪一层（null = 全局）。 */
    val editingLayer: String? get() = synchronized(lock) { layer() }

    private fun keyFor(setting: Setting<*>): String {
        val l = layer()
        return if (l != null && ConfigScope.scopable(setting)) ConfigScope.key(l, setting.key) else setting.key
    }

    /** 存储里的全部原值（含各层覆盖键），给作用域页和备份导出用。 */
    fun stored(): Map<String, Any?> = synchronized(lock) { HashMap(local.all) }

    /** 在写入锁内成对原子读取当前存储快照与写入版本号，避免读快照与读版本号之间插入并发写入。 */
    fun storedWithVersion(): Pair<Map<String, Any?>, Long> = synchronized(lock) {
        HashMap(local.all) to versionCounter.get()
    }

    /** 指定精确存储键（全局键或 `层|设置键`）的真实持久化原值。 */
    fun rawStored(storageKey: String): Any? = synchronized(lock) { local.all[storageKey] }

    private fun snapshot(): Map<String, Any?> = local.all.let { ConfigScope.effective(HashMap(it), layer(it)) }

    /** 每次写入后按序回调（含精确存储键、基础设置键、该存储键写前原值与写后新值）。 */
    @Volatile
    var onWrite: ((WriteEvent) -> Unit)? = null

    /** 当前生效视图里的原值（没有显式保存时为 null）。 */
    fun raw(key: String): Any? = _values.value[key]

    /**
     * 在写入锁里执行 [block]：里面读到的值到写回之前不会被别的线程改掉。
     * 退出最外层时在锁内领取递增派发票号，锁外按票号严格保序在原线程派发 [onWrite]（保留调用线程的暂停/撤销上下文）。
     */
    fun <R> atomically(block: SettingsStore.() -> R): R {
        var due: List<WriteEvent> = emptyList()
        var myTicket = -1L
        val isReentrantDispatch = Thread.currentThread() === dispatchingThread
        try {
            return synchronized(lock) {
                depth++
                try {
                    block()
                } finally {
                    depth--
                    if (depth == 0 && notices.isNotEmpty()) {
                        due = ArrayList(notices)
                        notices.clear()
                        if (!isReentrantDispatch) {
                            myTicket = nextDispatchTicket++
                        }
                    }
                }
            }
        } finally {
            if (due.isNotEmpty()) {
                dispatchDue(due, myTicket, isReentrantDispatch)
            }
        }
    }

    private fun dispatchDue(due: List<WriteEvent>, myTicket: Long, isReentrant: Boolean) {
        if (isReentrant) {
            val cb = onWrite ?: return
            due.forEach(cb)
            return
        }
        beforeDispatchHookForTest?.invoke()
        var interrupted = false
        dispatchLock.lock()
        try {
            while (servingTicket != myTicket) {
                try {
                    dispatchTurn.await()
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
            dispatchingThread = Thread.currentThread()
            try {
                val cb = onWrite
                if (cb != null) {
                    due.forEach(cb)
                }
            } finally {
                dispatchingThread = null
                servingTicket++
                dispatchTurn.signalAll()
            }
        } finally {
            dispatchLock.unlock()
        }
        if (interrupted) {
            Thread.currentThread().interrupt()
        }
    }

    /** 按当前值改：`update(blockedUsers) { it + id }`，读和写之间不会插进别的修改。返回写入后的值。 */
    fun <T : Any> update(setting: Setting<T>, transform: (T) -> T): T = atomically {
        val next = transform(value(setting))
        set(setting, next)
        next
    }

    fun <T : Any> set(setting: Setting<T>, value: T): Unit = atomically {
        val key = keyFor(setting)
        val beforeEffective = value(setting)
        val rawBefore = local.all[key]
        if (beforeEffective == value && rawBefore == value) return@atomically
        localEditCountForTest.incrementAndGet()
        local.edit { put(this, setting, value, key) }
        versionCounter.incrementAndGet()
        _values.value = snapshot()
        trackRestart(setting, beforeEffective, value(setting))
        notices += WriteEvent(storageKey = key, baseKey = setting.key, before = rawBefore, after = value)
        syncRemoteEdit(setting.key) { put(this, setting, value, key) }
    }

    /**
     * 一次写入多项：本地、远程（LSPosed）各只提交一次，【宿主】不会读到一半新一半旧的组合。
     */
    fun setAll(vararg changes: Pair<Setting<*>, Any>): Unit = atomically {
        val allNow = local.all
        val todo = changes.mapNotNull { (s, v) ->
            val key = keyFor(s)
            val beforeEff = value(s)
            val rawBefore = allNow[key]
            if (beforeEff == v && rawBefore == v) null else Quad(s, key, beforeEff, rawBefore to v)
        }
        if (todo.isEmpty()) return@atomically
        localEditCountForTest.incrementAndGet()
        local.edit { todo.forEach { put(this, it.setting, it.values.second, it.storageKey) } }
        versionCounter.incrementAndGet()
        _values.value = snapshot()
        todo.forEach { item ->
            trackRestart(item.setting, item.beforeEffective, value(item.setting))
            notices += WriteEvent(
                storageKey = item.storageKey,
                baseKey = item.setting.key,
                before = item.values.first,
                after = item.values.second,
            )
        }
        syncRemoteEdit(todo.joinToString { it.setting.key }) {
            todo.forEach { put(this, it.setting, it.values.second, it.storageKey) }
        }
    }

    private data class Quad(
        val setting: Setting<*>,
        val storageKey: String,
        val beforeEffective: Any,
        val values: Pair<Any?, Any>,
    )

    fun reset(setting: Setting<*>): Unit = atomically {
        val key = keyFor(setting)
        val beforeEffective = value(setting)
        val rawBefore = local.all[key]
        if (rawBefore == null) return@atomically
        localEditCountForTest.incrementAndGet()
        local.edit { remove(key) }
        versionCounter.incrementAndGet()
        _values.value = snapshot()
        trackRestart(setting, beforeEffective, value(setting))
        notices += WriteEvent(storageKey = key, baseKey = setting.key, before = rawBefore, after = null)
        syncRemoteEdit(setting.key) { remove(key) }
    }

    /** 直接删除指定 [layer] 上某一项的覆盖键（无需临时切换当前编辑层）。 */
    fun removeOverride(layer: String, setting: Setting<*>): Unit = atomically {
        if (!ConfigScope.isValidOverrideLayer(layer) || !ConfigScope.scopable(setting)) return@atomically
        val storageKey = ConfigScope.key(layer, setting.key)
        val rawBefore = local.all[storageKey] ?: return@atomically
        val beforeEffective = value(setting)
        localEditCountForTest.incrementAndGet()
        local.edit { remove(storageKey) }
        versionCounter.incrementAndGet()
        _values.value = snapshot()
        trackRestart(setting, beforeEffective, value(setting))
        notices += WriteEvent(storageKey = storageKey, baseKey = setting.key, before = rawBefore, after = null)
        syncRemoteEdit(storageKey) { remove(storageKey) }
    }

    /**
     * 在当前编辑层一次性原子提交多项写入与恢复默认：
     * 在写入锁内统一解析精确存储键并委托 [applyStorageChanges] 执行单次本地与远程提交。
     */
    fun applyChanges(
        writes: Map<Setting<*>, Any>,
        resets: List<Setting<*>>,
    ): Boolean = atomically {
        if (writes.isEmpty() && resets.isEmpty()) return@atomically true
        val layeredWrites = LinkedHashMap<String, Pair<Setting<*>, Any>>(writes.size)
        for ((setting, value) in writes) {
            layeredWrites[keyFor(setting)] = setting to value
        }
        val layeredResets = ArrayList<Pair<String, Setting<*>>>(resets.size)
        for (setting in resets) {
            layeredResets += keyFor(setting) to setting
        }
        applyStorageChanges(layeredWrites, layeredResets)
    }

    /**
     * 按精确存储键批量写入与删除（支持全局键与 `层|设置键`）：
     * 供桥接批量写、配置恢复与跨层撤销使用，本地与远程各一次原子提交，返回远程同步是否成功。
     */
    fun applyStorageChanges(
        writes: Map<String, Pair<Setting<*>, Any>>,
        resets: List<Pair<String, Setting<*>>>,
    ): Boolean = atomically {
        if (writes.isEmpty() && resets.isEmpty()) return@atomically true
        val allNow = local.all
        val effectiveWrites = LinkedHashMap<String, Pair<Setting<*>, Any>>()
        for ((storageKey, pair) in writes) {
            if (allNow[storageKey] != pair.second) {
                effectiveWrites[storageKey] = pair
            }
        }
        val effectiveResets = ArrayList<Pair<String, Setting<*>>>()
        for ((storageKey, setting) in resets) {
            if (allNow[storageKey] != null) {
                effectiveResets += storageKey to setting
            }
        }
        if (effectiveWrites.isEmpty() && effectiveResets.isEmpty()) return@atomically true

        val effBefore = LinkedHashMap<String, Pair<Setting<*>, Any>>()
        effectiveWrites.values.forEach { (s, _) -> effBefore.putIfAbsent(s.key, s to value(s)) }
        effectiveResets.forEach { (_, s) -> effBefore.putIfAbsent(s.key, s to value(s)) }

        localEditCountForTest.incrementAndGet()
        local.edit {
            effectiveWrites.forEach { (storageKey, pair) -> put(this, pair.first, pair.second, storageKey) }
            effectiveResets.forEach { (storageKey, _) -> remove(storageKey) }
        }
        versionCounter.incrementAndGet()
        _values.value = snapshot()

        effBefore.values.forEach { (s, before) -> trackRestart(s, before, value(s)) }
        effectiveWrites.forEach { (storageKey, pair) ->
            notices += WriteEvent(storageKey, pair.first.key, allNow[storageKey], pair.second)
        }
        effectiveResets.forEach { (storageKey, setting) ->
            notices += WriteEvent(storageKey, setting.key, allNow[storageKey], null)
        }
        syncRemoteEdit("batch(${effectiveWrites.size}+${effectiveResets.size})") {
            effectiveWrites.forEach { (storageKey, pair) -> put(this, pair.first, pair.second, storageKey) }
            effectiveResets.forEach { (storageKey, _) -> remove(storageKey) }
        }
    }

    fun clearPendingRestart() = synchronized(lock) {
        restartBaseline.clear()
        pendingSinceByKey.clear()
        _pendingRestart.value = emptySet()
        pendingSince = 0L
    }

    private fun syncRemoteEdit(label: String, action: SharedPreferences.Editor.() -> Unit): Boolean {
        val service = ModuleService.service
        if (service == null) {
            Log.w(TAG, "remote not bound; $label kept locally")
            return false
        }
        return try {
            service.getRemotePreferences(SETTINGS_GROUP).edit(action = action)
            true
        } catch (e: Exception) {
            Log.e(TAG, "remote write $label failed", e)
            false
        }
    }

    private fun pushAll(service: XposedService) = synchronized(lock) {
        try {
            val remote = service.getRemotePreferences(SETTINGS_GROUP)
            val current = local.all
            remote.edit {
                remote.all.keys.filter { it !in current }.forEach { remove(it) }
                for ((k, v) in current) {
                    if (v == null) continue
                    val setting = Settings.byKey(k) ?: ConfigScope.split(k)?.second?.let(Settings::byKey) ?: continue
                    try {
                        put(this, setting, v, k)
                    } catch (e: Exception) {
                        Log.w(TAG, "跳过类型不匹配的远程设置键：$k", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "全量推送远程设置失败", e)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun put(editor: SharedPreferences.Editor, setting: Setting<*>, value: Any, key: String = setting.key) {
        when (setting) {
            is BoolSetting -> editor.putBoolean(key, value as Boolean)
            is IntSetting -> editor.putInt(key, value as Int)
            is FloatSetting -> editor.putFloat(key, value as Float)
            is StringSetting, is ChoiceSetting -> editor.putString(key, value as String)
            is StringSetSetting -> editor.putStringSet(key, (value as Set<String>).toSet())
        }
    }

    /** 清掉某一层的全部覆盖（作用域页“清空这一层”）。 */
    fun clearLayer(layer: String): Unit = atomically {
        val allNow = local.all
        val keys = allNow.keys.filter { ConfigScope.split(it)?.first == layer }
        if (keys.isEmpty()) return@atomically
        val affected = keys.mapNotNull { k ->
            val base = ConfigScope.split(k)?.second ?: return@mapNotNull null
            Settings.byKey(base)?.let { s -> Triple(k, s, value(s)) }
        }
        localEditCountForTest.incrementAndGet()
        local.edit { keys.forEach { remove(it) } }
        versionCounter.incrementAndGet()
        _values.value = snapshot()
        affected.forEach { (storageKey, setting, beforeEff) ->
            trackRestart(setting, beforeEff, value(setting))
            notices += WriteEvent(storageKey, setting.key, allNow[storageKey], null)
        }
        syncRemoteEdit("clearLayer:$layer") { keys.forEach { remove(it) } }
    }

    override fun get(setting: BoolSetting) = reader[setting]
    override fun get(setting: IntSetting) = reader[setting]
    override fun get(setting: FloatSetting) = reader[setting]
    override fun get(setting: StringSetting) = reader[setting]
    override fun get(setting: StringSetSetting) = reader[setting]
    override fun get(setting: ChoiceSetting) = reader[setting]

    companion object {
        /** 【宿主】在 [startedAt] 启动，是不是在待重启的改动（[pendingSince] 起）之后。旧版本不报启动时间（0）不算。 */
        fun restartedAfter(pendingSince: Long, startedAt: Long): Boolean = pendingSince > 0 && startedAt > pendingSince
    }
}
