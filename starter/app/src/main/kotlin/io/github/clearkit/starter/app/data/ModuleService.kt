package io.github.clearkit.starter.app.data

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.clearkit.starter.model.HostBuild
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean

/** 和 LSPosed 服务的连接；只有模块在 LSPosed 里启用后才有。串行管理连接代际，防止旧断连回调覆盖新连接。 */
object ModuleService {
    sealed interface State {
        /** 刚启动，还在等 LSPosed 送来服务。冷启动时先是它，不会先闪“模块未启用”。 */
        data object Connecting : State

        /** 没连上：模块没在 LSPosed 里启用，或者没有框架。 */
        data object NotActive : State

        /** [scope]：作用域里有的【宿主】包名。 */
        data class Active(val framework: String, val version: String, val api: Int, val scope: Set<String>) : State
    }

    private const val TAG = "ClearService"
    private const val CONNECT_TIMEOUT_MS = 2_000L

    private val lock = Any()
    private val started = AtomicBoolean(false)
    private var generation = 0L

    // ScreenshotTest 通过反射访问 _state 字段，请保持精确名称与类型。
    private val _state = MutableStateFlow<State>(State.Connecting)
    val state: StateFlow<State> = _state

    @Volatile
    var service: XposedService? = null
        private set

    private val listeners = mutableListOf<(XposedService) -> Unit>()

    fun start() {
        if (!started.compareAndSet(false, true)) return
        Handler(Looper.getMainLooper()).postDelayed({ _state.compareAndSet(State.Connecting, State.NotActive) }, CONNECT_TIMEOUT_MS)
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(s: XposedService) {
                val snapshot = synchronized(lock) {
                    service = s
                    generation++
                    listeners.toList()
                }
                refresh()
                for (listener in snapshot) {
                    try {
                        listener(s)
                    } catch (e: Exception) {
                        Log.w(TAG, "服务绑定回调异常", e)
                    }
                }
            }

            override fun onServiceDied(s: XposedService) {
                synchronized(lock) {
                    if (service !== s) return
                    service = null
                    generation++
                    _state.value = State.NotActive
                }
            }
        })
    }

    fun onBind(listener: (XposedService) -> Unit) {
        val current = synchronized(lock) {
            listeners += listener
            service
        }
        if (current != null) {
            try {
                listener(current)
            } catch (e: Exception) {
                Log.w(TAG, "注册服务回调立即执行异常", e)
            }
        }
    }

    fun refresh() {
        val (s, gen) = synchronized(lock) { service to generation }
        if (s == null) return
        val next = try {
            val hosts = HostBuild.Channel.entries.map { it.packageName }.toSet()
            State.Active(s.frameworkName, s.frameworkVersion, s.apiVersion, s.scope.filter { it in hosts }.toSet())
        } catch (e: Exception) {
            Log.w(TAG, "刷新模块服务状态失败", e)
            State.NotActive
        }
        synchronized(lock) {
            if (service === s && generation == gen) {
                _state.value = next
            }
        }
    }

    /** 请 LSPosed 把 [packageName] 加进作用域（会弹出管理器的确认通知）。 */
    fun requestScope(packageName: String, onDone: (Boolean) -> Unit) {
        val s = service ?: return onDone(false)
        try {
            s.requestScope(
                listOf(packageName),
                object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(approved: List<String>) {
                        refresh()
                        onDone(packageName in approved)
                    }

                    override fun onScopeRequestFailed(message: String) {
                        refresh()
                        onDone(false)
                    }
                },
            )
        } catch (e: Exception) {
            Log.w(TAG, "请求作用域失败：$packageName", e)
            onDone(false)
        }
    }
}
