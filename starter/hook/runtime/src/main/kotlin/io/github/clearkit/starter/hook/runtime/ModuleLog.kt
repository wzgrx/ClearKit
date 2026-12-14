package io.github.clearkit.starter.hook.runtime

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.wzgrx.dexadapt.hooks.DiagnosticRedact

/** 通过 LSPosed 框架输出日志（绑定前走 logcat），写入前自动脱敏并隔离框架 Binder 异常。 */
object ModuleLog {
    private const val TAG = "ClearStarter"

    @Volatile
    private var framework: XposedInterface? = null

    @Volatile
    var verbose: Boolean = false

    fun bind(framework: XposedInterface) {
        this.framework = framework
    }

    fun d(message: String) {
        if (verbose) write(Log.DEBUG, message, null)
    }

    fun i(message: String) = write(Log.INFO, message, null)

    fun w(message: String, error: Throwable? = null) = write(Log.WARN, message, error)

    fun e(message: String, error: Throwable? = null) = write(Log.ERROR, message, error)

    private fun write(priority: Int, message: String, error: Throwable?) {
        val safeMessage = if (priority == Log.DEBUG || priority >= Log.WARN) DiagnosticRedact.redact(message) else message
        val target = framework
        try {
            if (target == null) {
                if (error == null) {
                    Log.println(priority, TAG, safeMessage)
                } else {
                    Log.println(priority, TAG, safeMessage + '\n' + DiagnosticRedact.redact(Log.getStackTraceString(error)))
                }
                return
            }
            if (error == null) target.log(priority, TAG, safeMessage) else target.log(priority, TAG, safeMessage, error)
        } catch (_: Exception) {
            // 框架日志 Binder 不可用或单元测试环境下静默跳过，绝不影响宿主运行
        }
    }
}
