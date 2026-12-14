package io.github.clearkit.starter.hook.runtime

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ChoiceSetting
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.FloatSetting
import io.github.clearkit.starter.model.settings.IntSetting
import io.github.clearkit.starter.model.settings.MapSettingsReader
import io.github.clearkit.starter.model.settings.Settings
import io.github.clearkit.starter.model.settings.SettingsReader
import io.github.clearkit.starter.model.settings.StringSetSetting
import io.github.clearkit.starter.model.settings.StringSetting
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 宿主侧设置快照：所有写入口（[refresh]、[replace]、[applyLocal]）统一受同一把锁串行保护，
 * 杜绝 Binder 线程与主线程并发交错丢失更新或丢版本增量；热路径读无锁直接读不可变快照。
 */
class HostSettings(private val prefs: SharedPreferences?) : SettingsReader {
    private val lock = Any()
    private val versionCounter = AtomicInteger(0)
    private val mainHandler: Handler? by lazy { Looper.getMainLooper()?.let(::Handler) }

    @Volatile
    private var remoteReadable = false

    /** 免 Root 加载时没有远程设置：从 App 拉到（或从缓存读到）一次之后也算读得到。 */
    @Volatile
    private var pulled = false

    @Volatile
    private var snapshot: Map<String, Any?> = emptyMap()

    /** 每次快照替换递增；功能据此使派生缓存失效。 */
    val version: Int get() = versionCounter.get()

    private val listeners = CopyOnWriteArrayList<(changedKey: String?) -> Unit>()

    // 保留强引用：SharedPreferences 弱持有监听器。
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> refresh(key) }

    init {
        if (prefs != null) {
            val initial = readRemote()
            if (initial != null) {
                snapshot = initial
                remoteReadable = true
            }
            try {
                prefs.registerOnSharedPreferenceChangeListener(prefListener)
            } catch (e: Exception) {
                ModuleLog.w("settings change listener unavailable; changes apply after restart", e)
            }
        }
    }

    /** 仅在至少一次成功读取到远端偏好或成功拉取/读到缓存后为 true；读取失败不冒充空配置。 */
    val readable: Boolean get() = remoteReadable || pulled

    /** 是否绑定到了 LSPosed 的远程设置对象。 */
    val remote: Boolean get() = prefs != null

    /** 分层配置开着时：账号覆盖（`u<UID>|键`）→ 客户端覆盖 → 全局值（见 [ConfigScope]）。 */
    private val reader = MapSettingsReader { key ->
        val snap = snapshot
        if (snap[Settings.Scope.enabled.key] == true) {
            ConfigScope.lookup(snap, key, client, account)
        } else {
            snap[key]
        }
    }

    companion object {
        /** 当前客户端的配置层，运行时启动时设置。 */
        @Volatile
        var client: String? = null

        /** 当前登录账号的配置层（`u<UID>`），没登录为 null；账号切换时更新。 */
        @Volatile
        var account: String? = null
    }

    /** 在功能 install 里登记时，安装失败会自动撤销（[InstallRecorder]）。 */
    fun onChange(listener: (changedKey: String?) -> Unit) {
        watch(listener)
    }

    /** 和 [onChange] 一样，返回值用于注销（界面关闭时）。 */
    fun watch(listener: (changedKey: String?) -> Unit): () -> Unit {
        listeners += listener
        val remove = { listeners.remove(listener); Unit }
        InstallRecorder.record(remove)
        return remove
    }

    fun refresh(changedKey: String? = null) {
        val shouldNotify = synchronized(lock) {
            if (prefs != null) {
                val fresh = readRemote()
                if (fresh == null) {
                    // 读取失败保留上次有效快照，绝不覆盖为空配置
                    return
                }
                remoteReadable = true
                snapshot = fresh
            }
            versionCounter.incrementAndGet()
            true
        }
        if (shouldNotify) {
            ModuleLog.d("settings pushed by framework: ${changedKey ?: "*"}")
            notifyListeners(changedKey)
        }
    }

    /** 应用从 App 拉取的权威快照；首次由不可读变为可读时即便为空配置也触发通知以安装默认开启功能。 */
    fun replace(values: Map<String, Any?>) {
        val copy = HashMap(values)
        val changedKeys: List<String>? = synchronized(lock) {
            val wasReadable = readable
            pulled = true
            val prev = snapshot
            if (wasReadable && copy == prev) return@synchronized null
            val diff = (copy.keys + prev.keys).filter { copy[it] != prev[it] }
            snapshot = copy
            versionCounter.incrementAndGet()
            diff
        }
        if (changedKeys != null) {
            notifyListeners(changedKeys.singleOrNull())
            ModuleLog.i("settings pulled from app: ${changedKeys.joinToString()}")
        }
    }

    /**
     * 【宿主】里刚写入、App 已确认的改动立刻生效，不等下次从 App 拉取。[values] 里值为 null 的键
     * 表示恢复默认（从快照里去掉）。
     */
    fun applyLocal(values: Map<String, Any?>) {
        if (values.isEmpty()) return
        val changed = synchronized(lock) {
            val next = HashMap(snapshot)
            values.forEach { (k, v) -> if (v == null) next.remove(k) else next[k] = v }
            if (next == snapshot) return@synchronized false
            snapshot = next
            versionCounter.incrementAndGet()
            true
        }
        if (changed) {
            notifyListeners(values.keys.singleOrNull())
            ModuleLog.i("settings applied from host write: ${values.keys.joinToString()}")
        }
    }

    /** 监听者都在主线程收到通知（退出临界区后再派发，防止死锁）。 */
    private fun notifyListeners(changedKey: String?) {
        val main = Looper.getMainLooper()
        val handler = mainHandler
        if (main == null || handler == null || Looper.myLooper() == main) {
            dispatch(changedKey)
        } else {
            handler.post { dispatch(changedKey) }
        }
    }

    private fun dispatch(changedKey: String?) {
        for (listener in listeners) {
            try {
                listener(changedKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ModuleLog.w("settings listener failed", e)
            }
        }
    }

    private fun readRemote(): Map<String, Any?>? = try {
        prefs?.all?.let { HashMap(it) }
    } catch (e: Exception) {
        ModuleLog.w("settings unreadable", e)
        null
    }

    override fun get(setting: BoolSetting) = reader[setting]
    override fun get(setting: IntSetting) = reader[setting]
    override fun get(setting: FloatSetting) = reader[setting]
    override fun get(setting: StringSetting) = reader[setting]
    override fun get(setting: StringSetSetting) = reader[setting]
    override fun get(setting: ChoiceSetting) = reader[setting]

    val masterEnabled: Boolean get() = this[Settings.Module.enabled]
    val safeMode: Boolean get() = this[Settings.Module.safeMode]
}
