package io.github.clearkit.starter.hook.runtime

import io.github.wzgrx.dexadapt.hooks.ActiveHookStack
import io.github.wzgrx.dexadapt.hooks.BlackBoxFlightRecorder
import io.github.wzgrx.dexadapt.hooks.DiagnosticRedact
import io.github.wzgrx.dexadapt.hooks.SafeHook as DexSafeHook
import io.github.wzgrx.dexadapt.io.AtomicFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap

/**
 * 在宿主私有目录中记录崩溃时调用栈对应的功能，下次启动时跳过该功能。
 * 底层复用 DexAdapt v0.18.0 的 [AtomicFiles]、[DiagnosticRedact]、[DexSafeHook.hostCallBoundaries]、
 * [ActiveHookStack] 与 [BlackBoxFlightRecorder]；App 递增 `module.crashResetToken` 后清空记录。
 */
class CrashGuard(
    private val file: File,
    private val activeStack: ActiveHookStack? = null,
    private val flightRecorder: BlackBoxFlightRecorder? = null,
    /** 功能对象的类名（`...features.note.NoteTracker`）→ 功能 id。 */
    private val featureClasses: () -> Map<String, String>,
) {
    constructor(file: File, featureClasses: () -> Map<String, String>) : this(file, null, null, featureClasses)

    @Serializable
    data class Record(val count: Int, val lastAt: Long, val message: String)

    @Serializable
    data class State(val resetToken: Int = 0, val features: Map<String, Record> = emptyMap())

    private sealed interface LoadResult {
        data object Missing : LoadResult
        data class Loaded(val state: State) : LoadResult
        data class Failed(val error: Exception) : LoadResult
    }

    @Volatile
    var state: State = State()
        private set

    /** 磁盘状态是否可信（文件不存在或解析成功为 true；文件存在但读取/解析失败为 false，此时绝不基于空状态覆写原文件）。 */
    @Volatile
    internal var stateTrusted: Boolean = false
        private set

    init {
        when (val loaded = loadFromDisk()) {
            LoadResult.Missing -> {
                state = State()
                stateTrusted = true
            }
            is LoadResult.Loaded -> {
                state = loaded.state
                stateTrusted = true
            }
            is LoadResult.Failed -> {
                state = State()
                stateTrusted = false
            }
        }
    }

    private var installedHandler: Thread.UncaughtExceptionHandler? = null
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    /**
     * 按 App 请求清空记录，实际执行了清空时返回 true（与崩溃写入共用同一同步锁，防止并发交错恢复旧状态）。
     * 若原崩溃文件读取/解析曾失败且重试仍不可读，则保留磁盘原文件不动并返回 false，绝不覆写抹除历史记录。
     */
    @Synchronized
    fun syncResetToken(token: Int): Boolean {
        if (!ensureTrustedLocked()) return false
        if (token == state.resetToken) return false
        val next = State(resetToken = token)
        if (!writeLocked(next)) return false
        state = next
        return true
    }

    fun blocked(featureId: String): Record? = state.features[featureId]

    /** 幂等安装顶层异常处理器；若宿主后续覆写顶层处理器，再次调用会安全重新置顶而不自环。 */
    @Synchronized
    fun install() {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current === installedHandler && installedHandler != null) return
        val prev = if (current === installedHandler) previousHandler else current
        previousHandler = prev
        val handler = Thread.UncaughtExceptionHandler { thread, error ->
            try {
                if (error !is VirtualMachineError && error !is ThreadDeath) {
                    recordCrash(error, thread)
                }
            } catch (_: Exception) {
                // 记录失败时仍需把原始崩溃原样交给宿主处理。
            } finally {
                prev?.uncaughtException(thread, error)
            }
        }
        installedHandler = handler
        Thread.setDefaultUncaughtExceptionHandler(handler)
    }

    @Synchronized
    internal fun recordCrash(error: Throwable, thread: Thread = Thread.currentThread()) {
        val featureId = culprit(error, thread) ?: return
        val trusted = ensureTrustedLocked()
        val old = state.features[featureId]
        val safeMessage = DiagnosticRedact.redact("${error.javaClass.simpleName}: ${error.message.orEmpty()}").take(300)
        val next = state.copy(
            features = state.features + (featureId to Record((old?.count ?: 0) + 1, System.currentTimeMillis(), safeMessage)),
        )
        state = next
        if (trusted) {
            writeLocked(next)
        } else {
            ModuleLog.w("原崩溃记录不可读，暂仅保留内存态禁用记录而不覆写磁盘文件：${file.path}")
        }
        flightRecorder?.record(
            level = BlackBoxFlightRecorder.Level.CRASH,
            category = "crash_guard",
            featureId = featureId,
            symbolId = "",
            message = "host crashed inside feature",
            detail = safeMessage,
            syncFlush = true,
        )
        ModuleLog.e("host crashed inside feature $featureId; it will be skipped next launch", error)
    }

    /**
     * 崩溃归因（优先匹配功能类帧，再按单功能包名取最外层帧，最后回退 [ActiveHookStack] 活跃帧）：
     * - 遇到任一宿主调用边界（[ChainCall] 或 `DexSafeHook.HOST_CALL_BOUNDARY`）即截断该层调用栈，
     *   宿主原方法自身崩溃绝不误杀外层等待 `proceed()` 的模块功能；
     * - 使用 [IdentityHashMap] 防异常链环路，免疫宿主异常覆写 `equals`/`hashCode`。
     */
    internal fun culprit(error: Throwable, thread: Thread = Thread.currentThread()): String? {
        val classes = featureClasses()
        val byPackage = classes.entries.groupBy({ it.key.substringBeforeLast('.', "") }, { it.value })
            .filterValues { it.size == 1 }.mapValues { it.value.single() }
        val boundaries = DexSafeHook.hostCallBoundaries() + HOST_CALL_BOUNDARY
        var t: Throwable? = error
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var fallback: String? = null
        var crossedHostBoundary = false
        while (t != null && seen.add(t)) {
            var outermost: String? = null
            for (frame in t.stackTrace) {
                if (frame.className in boundaries) {
                    crossedHostBoundary = true
                    break
                }
                val owner = frame.className.substringBefore('$')
                classes[owner]?.let { return it }
                val pkg = frame.className.substringBeforeLast('.', "")
                byPackage.entries.firstOrNull { pkg == it.key || pkg.startsWith(it.key + ".") }?.let { outermost = it.value }
            }
            if (fallback == null) fallback = outermost
            t = t.cause
        }
        if (fallback != null) return fallback
        if (!crossedHostBoundary) {
            activeStack?.snapshot(thread)?.lastOrNull()?.featureId?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun ensureTrustedLocked(): Boolean {
        if (stateTrusted) return true
        return when (val reloaded = loadFromDisk()) {
            LoadResult.Missing -> {
                // 磁盘文件已不存在，保留本次运行已在内存中记录的崩溃并恢复可信状态
                stateTrusted = true
                true
            }
            is LoadResult.Loaded -> {
                // 重新读取磁盘成功后，将不可信期间内存中累计的新崩溃合并进磁盘状态，确保双方记录均不丢失
                val merged = LinkedHashMap<String, Record>(reloaded.state.features)
                for ((id, memRec) in state.features) {
                    val diskRec = merged[id]
                    merged[id] = if (diskRec == null) {
                        memRec
                    } else {
                        Record(
                            count = diskRec.count + memRec.count,
                            lastAt = maxOf(diskRec.lastAt, memRec.lastAt),
                            message = if (memRec.lastAt >= diskRec.lastAt) memRec.message else diskRec.message,
                        )
                    }
                }
                state = reloaded.state.copy(features = merged)
                stateTrusted = true
                true
            }
            is LoadResult.Failed -> false
        }
    }

    private fun loadFromDisk(): LoadResult {
        if (!file.exists()) return LoadResult.Missing
        if (!file.isFile) return LoadResult.Failed(IOException("崩溃记录路径不是普通文件：${file.path}"))
        return try {
            LoadResult.Loaded(json.decodeFromString(State.serializer(), file.readText(Charsets.UTF_8)))
        } catch (e: Exception) {
            ModuleLog.w("读取崩溃记录失败，保持磁盘原文件不变", e)
            LoadResult.Failed(e)
        }
    }

    private fun writeLocked(snapshot: State): Boolean = try {
        AtomicFiles.writeText(file, json.encodeToString(State.serializer(), snapshot), fsync = true)
        true
    } catch (e: Exception) {
        ModuleLog.w("保存崩溃记录失败", e)
        false
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }

        /** Hook 体调宿主原方法经过的类（[HookCall.proceed] 的实现）。R8 规则保留了它和方法，不内联。 */
        val HOST_CALL_BOUNDARY: String = ChainCall::class.java.name
    }
}
