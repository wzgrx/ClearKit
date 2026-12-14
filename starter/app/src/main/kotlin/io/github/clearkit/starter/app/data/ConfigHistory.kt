package io.github.clearkit.starter.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.model.config.ConfigDocument
import io.github.clearkit.starter.model.settings.Setting
import io.github.wzgrx.dexadapt.io.AtomicFiles
import java.io.File
import java.io.IOException

/**
 * 配置版本历史（设计 030）：每个版本是一份 [ConfigDocument]，存在 App 私有目录 `files/config-history/`。
 * 严格校验历史 [id] 字符白名单与规范路径边界，彻底杜绝路径遍历读写/删除；
 * 落盘统一委托 DexAdapt [AtomicFiles.writeText] 并做读回一致性核验。
 */
class ConfigHistory(context: Context) {
    data class Entry(val id: String, val file: File, val meta: ConfigDocument.Meta, val count: Int, val bytes: Long)

    /** 受控恢复结果：区分快照已过期未写入与已原子提交并完成读回核对。 */
    sealed interface ApplyResult {
        data object Stale : ApplyResult
        data class Applied(val mismatched: List<Setting<*>>) : ApplyResult
    }

    private val appContext = context.applicationContext ?: context
    private val dir: File get() = File(appContext.filesDir, "config-history").apply { mkdirs() }
    private val prefs get() = appContext.getSharedPreferences("config_history", Context.MODE_PRIVATE)

    var keepUnlimited: Boolean
        get() = prefs.getBoolean("unlimited", false)
        set(v) {
            prefs.edit { putBoolean("unlimited", v) }
            if (!v) prune()
        }

    fun appVersion(): String = try {
        val pm = appContext.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(appContext.packageName, 0)
        }
        info.versionName.orEmpty()
    } catch (_: Exception) {
        ""
    }

    /** 把当前存储里的配置存成一个版本。返回新版本；读回核对不一致时抛错。 */
    fun save(
        stored: Map<String, Any?>,
        source: String,
        label: String = "",
        now: Long = System.currentTimeMillis(),
    ): Entry {
        val text = ConfigDocument.export(stored, ConfigDocument.Meta(now, source, appVersion(), label))
        return write(text, now)
    }

    /** 存一份已经生成好的文档（例如远程下载的、导入的文件）。 */
    fun saveDocument(doc: ConfigDocument.Document): Entry = write(ConfigDocument.encode(doc), System.currentTimeMillis())

    @Synchronized
    private fun write(text: String, now: Long): Entry {
        val root = dir
        var f = File(root, "$now.json")
        var n = 1
        while (f.exists()) f = File(root, "$now-${n++}.json")
        AtomicFiles.writeText(f, text, fsync = true)
        val verified = try {
            f.readText(Charsets.UTF_8) == text
        } catch (_: IOException) {
            false
        }
        if (!verified) {
            f.delete()
            error("保存后读回的内容不一致")
        }
        prune(keep = f)
        return entry(f) ?: error("保存后读不出来")
    }

    fun list(): List<Entry> = (dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
        .mapNotNull(::entry)
        .sortedWith(compareByDescending<Entry> { it.meta.createdAt }.thenByDescending { parseIdOrder(it.id).second })

    fun read(id: String): ConfigDocument.Document? {
        val text = text(id) ?: return null
        return (ConfigDocument.parse(text) as? ConfigDocument.Parsed.Ok)?.document
    }

    fun text(id: String): String? {
        val f = safeFile(id) ?: return null
        if (!f.isFile) return null
        return try {
            f.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            null
        }
    }

    fun delete(id: String): Boolean {
        val f = safeFile(id) ?: return false
        return try {
            f.isFile && f.delete()
        } catch (_: SecurityException) {
            false
        }
    }

    private fun safeFile(id: String): File? {
        if (!isValidId(id)) return null
        return try {
            val root = dir.canonicalFile
            val candidate = File(root, "$id.json").canonicalFile
            candidate.takeIf { it.parentFile == root }
        } catch (_: IOException) {
            null
        }
    }

    private fun entry(f: File): Entry? {
        val id = f.nameWithoutExtension
        if (!isValidId(id)) return null
        val text = try {
            f.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            return null
        }
        val doc = (ConfigDocument.parse(text) as? ConfigDocument.Parsed.Ok)?.document ?: return null
        return Entry(id, f, doc.meta, doc.values.size, f.length())
    }

    @Synchronized
    private fun prune(keep: File? = null) {
        if (keepUnlimited) return
        val keepPath = try { keep?.canonicalPath } catch (_: IOException) { keep?.absolutePath }
        val files = (dir.listFiles { f -> f.isFile && f.name.endsWith(".json") && isValidId(f.nameWithoutExtension) } ?: return)
            .sortedWith(
                compareByDescending<File> { parseIdOrder(it.nameWithoutExtension).first }
                    .thenByDescending { parseIdOrder(it.nameWithoutExtension).second },
            )
        var kept = 0
        for (file in files) {
            val path = try { file.canonicalPath } catch (_: IOException) { file.absolutePath }
            if (keepPath != null && path == keepPath) {
                kept++
                continue
            }
            if (kept < DEFAULT_KEEP) {
                kept++
            } else {
                file.delete()
            }
        }
    }

    companion object {
        const val DEFAULT_KEEP = 50
        private val ID_REGEX = Regex("^[0-9]+(?:-[0-9]+)?$")

        /** 历史版本 ID 严格白名单：仅允许 `<时间戳>` 或 `<时间戳>-<序号>`，彻底阻断路径穿越。 */
        fun isValidId(id: String): Boolean = id.length <= 40 && ID_REGEX.matches(id)

        private fun parseIdOrder(id: String): Pair<Long, Int> {
            val ts = id.substringBefore('-').toLongOrNull() ?: 0L
            val seq = if ('-' in id) id.substringAfter('-').toIntOrNull() ?: 0 else 0
            return ts to seq
        }

        /**
         * 按计划写入完整存储键（含全局与分层覆盖键）并读回真实存储键核对：
         * - 若提供 [expectedVersion]，在同一 [SettingsStore.atomically] 写入锁内先校验版本号一致，
         *   确认期间发生并发修改时直接返回 [ApplyResult.Stale] 不落盘；
         * - 写入与读回核对均在同一写入锁临界区内完成，避免中间插入并发写造成误判。
         */
        fun applyChecked(
            store: SettingsStore,
            plan: ConfigDocument.Plan,
            expectedVersion: Long? = null,
        ): ApplyResult {
            val writes = LinkedHashMap<String, Pair<Setting<*>, Any>>()
            val resets = ArrayList<Pair<String, Setting<*>>>()
            for (change in plan.changes) {
                if (change.kind == ConfigDocument.Kind.RESET) {
                    resets += change.storageKey to change.setting
                } else {
                    val value = change.after ?: continue
                    writes[change.storageKey] = change.setting to value
                }
            }
            val applyAction: () -> ApplyResult = {
                store.atomically {
                    if (expectedVersion != null && snapshotVersion != expectedVersion) {
                        return@atomically ApplyResult.Stale
                    }
                    applyStorageChanges(writes, resets)
                    val bad = ArrayList<Setting<*>>()
                    for ((storageKey, pair) in writes) {
                        if (rawStored(storageKey) != pair.second) bad += pair.first
                    }
                    for ((storageKey, setting) in resets) {
                        if (rawStored(storageKey) != null) bad += setting
                    }
                    ApplyResult.Applied(bad)
                }
            }
            val journal = try {
                ModuleApp.instance.journal
            } catch (_: UninitializedPropertyAccessException) {
                null
            }
            return if (journal != null) journal.paused(applyAction) else applyAction()
        }

        /**
         * 按计划写入完整存储键（含全局与分层覆盖键）并读回真实存储键核对：
         * 返回没写对的设置（空 = 全部写入正确）。写之前调用方应先存一份“恢复前”的版本。
         */
        fun apply(store: SettingsStore, plan: ConfigDocument.Plan): List<Setting<*>> =
            when (val res = applyChecked(store, plan, expectedVersion = null)) {
                is ApplyResult.Applied -> res.mismatched
                ApplyResult.Stale -> emptyList()
            }
    }
}
