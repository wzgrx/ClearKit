package io.github.clearkit.starter.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 根权限：申请、记住结果、执行命令。
 * - 所有子进程输出通过独立守护读线程有界排空（[MAX_OUTPUT_BYTES]），彻底杜绝 `waitFor` 管道死锁；
 * - 超时或中断时强制终止子进程并恢复终端状态，不会卡死在 [State.CHECKING]；
 * - 放行后台命令对包名做严格白名单校验与单引号转义，杜绝 Shell 命令注入。
 * 命令里不带任何账号信息、令牌，输出不写日志。
 */
object Root {
    enum class State(val label: String) {
        UNKNOWN("还没申请"),
        CHECKING("正在申请…"),
        GRANTED("已获取"),
        DENIED("被拒绝"),
        TIMEOUT("授权窗口没人点"),
        MISSING("没拿到"),
    }

    private sealed interface SuResult {
        data class Done(val exitCode: Int, val output: String) : SuResult
        data object Timeout : SuResult
        data object Missing : SuResult
        data object Interrupted : SuResult
    }

    private val _state = MutableStateFlow(State.UNKNOWN)
    val state: StateFlow<State> = _state

    private val requestLock = Any()

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var autoTried = false

    @Volatile
    private var lastQuietTry = 0L

    /** App 启动时读出上次的结果。 */
    fun init(context: Context) {
        val p = (context.applicationContext ?: context).getSharedPreferences("root", Context.MODE_PRIVATE)
        prefs = p
        val raw = p.getString("state", null) ?: "UNKNOWN"
        val loaded = try {
            State.valueOf(raw)
        } catch (_: IllegalArgumentException) {
            State.UNKNOWN
        }
        _state.value = if (loaded == State.CHECKING) State.UNKNOWN else loaded
    }

    val granted: Boolean get() = _state.value == State.GRANTED

    /**
     * 打开 App 界面时调用：[enabled]（自动获取开着）且还没被拒绝过时，在后台申请一次；每个进程只试一次。
     * 已经拿到过的也重新确认一次（用户可能在 Magisk / KernelSU 里收回了）。
     */
    fun autoRequest(enabled: Boolean) {
        if (!enabled) return
        val st = _state.value
        val now = SystemClock.elapsedRealtime()
        if (st == State.MISSING) {
            if (now - lastQuietTry < 5_000L) return
            lastQuietTry = now
        } else {
            if (autoTried) return
            autoTried = true
            if (st != State.UNKNOWN && st != State.GRANTED) return
        }
        Thread({ request() }, "ck-root").apply { isDaemon = true }.start()
    }

    /** 申请根权限（会弹授权窗口，最多等 [PROMPT_SECONDS] 秒）。不要在主线程调用。返回是否拿到了。 */
    fun request(): Boolean = synchronized(requestLock) {
        val previous = _state.value.let { if (it == State.CHECKING) State.UNKNOWN else it }
        _state.value = State.CHECKING
        var next = previous
        try {
            next = when (val r = runSu("id -u", PROMPT_SECONDS)) {
                is SuResult.Done -> if (r.exitCode == 0 && isRootUid(r.output)) State.GRANTED else State.DENIED
                SuResult.Timeout -> State.TIMEOUT
                SuResult.Missing -> State.MISSING
                SuResult.Interrupted -> previous
            }
            next == State.GRANTED
        } finally {
            save(next)
        }
    }

    /**
     * 要用根权限时调用：已经有了直接返回；还没问过的问一次；被拒绝过的不再弹窗（返回 false，调用方退回到不用 root 的做法）。
     */
    fun ensure(): Boolean = when (_state.value) {
        State.GRANTED -> true
        State.UNKNOWN, State.MISSING -> request()
        else -> false
    }

    /**
     * 用根权限执行 [command]，返回 (退出码, 输出)；没有根权限、超时或中断返回 null。
     * 拿到过权限但这次执行失败（被收回）时状态改回“被拒绝”。
     */
    fun exec(command: String, seconds: Long = COMMAND_SECONDS): Pair<Int, String>? {
        if (!ensure()) return null
        return when (val r = runSu(command, seconds)) {
            is SuResult.Done -> {
                if (r.exitCode != 0 && !stillGranted()) {
                    save(State.DENIED)
                    null
                } else {
                    r.exitCode to r.output
                }
            }
            SuResult.Missing -> {
                save(State.MISSING)
                null
            }
            SuResult.Timeout, SuResult.Interrupted -> null
        }
    }

    private fun stillGranted(): Boolean = when (val r = runSu("id -u", 5L)) {
        is SuResult.Done -> r.exitCode == 0 && isRootUid(r.output)
        else -> false
    }

    internal fun isRootUid(output: String): Boolean =
        output.lines().lastOrNull { it.isNotBlank() }?.trim() == "0"

    private fun runSu(command: String, timeoutSeconds: Long): SuResult {
        val process = try {
            ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        } catch (_: IOException) {
            return SuResult.Missing
        } catch (_: SecurityException) {
            return SuResult.Missing
        }
        val out = ByteArrayOutputStream()
        val drainer = Thread({
            try {
                process.inputStream.use { ins ->
                    val buf = ByteArray(8 * 1024)
                    var kept = 0
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        if (kept < MAX_OUTPUT_BYTES) {
                            val take = minOf(n, MAX_OUTPUT_BYTES - kept)
                            out.write(buf, 0, take)
                            kept += take
                        }
                    }
                }
            } catch (_: IOException) {
                // 进程超时销毁或流关闭时正常退出
            }
        }, "ck-root-io").apply { isDaemon = true }
        drainer.start()

        return try {
            val finished = process.waitFor(timeoutSeconds.coerceAtLeast(1L), TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                drainer.join(200L)
                SuResult.Timeout
            } else {
                drainer.join(500L)
                SuResult.Done(process.exitValue(), out.toString(Charsets.UTF_8.name()))
            }
        } catch (_: InterruptedException) {
            process.destroyForcibly()
            drainer.join(200L)
            Thread.currentThread().interrupt()
            SuResult.Interrupted
        } finally {
            try { process.outputStream.close() } catch (_: IOException) {}
            try { process.inputStream.close() } catch (_: IOException) {}
            try { process.errorStream.close() } catch (_: IOException) {}
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private fun save(s: State) {
        _state.value = s
        prefs?.edit { putString("state", s.name) }
    }

    /**
     * 用根权限放行【模块】的后台限制：加进系统省电白名单、允许后台运行；小米 / 红米系统再打开“自启动”。
     * 对 [packageName] 执行严格白名单校验与单引号转义，杜绝 Shell 命令注入。
     */
    fun allowBackground(packageName: String): Int {
        if (!HostControl.isValidPackageName(packageName)) return 0
        val q = HostControl.shellQuote(packageName)
        val steps = listOf(
            "cmd deviceidle whitelist +$q",
            "cmd appops set $q RUN_ANY_IN_BACKGROUND allow",
            "cmd appops set $q RUN_IN_BACKGROUND allow",
            // 小米系统的“自启动”（AUTO_START，编号 10008）；别的系统没有这个编号，会失败
            "cmd appops set $q 10008 allow",
        )
        return steps.count { exec("$it >/dev/null 2>&1", 10)?.first == 0 }
    }

    const val BACKGROUND_STEPS = 4
    private const val PROMPT_SECONDS = 20L
    private const val COMMAND_SECONDS = 30L
    private const val MAX_OUTPUT_BYTES = 256 * 1024
}
