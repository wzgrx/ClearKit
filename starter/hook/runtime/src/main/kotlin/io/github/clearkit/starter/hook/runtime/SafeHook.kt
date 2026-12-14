package io.github.clearkit.starter.hook.runtime

import io.github.libxposed.api.XposedInterface
import io.github.wzgrx.dexadapt.hooks.ActiveHookStack
import io.github.wzgrx.dexadapt.hooks.SafeHook as DexSafeHook

/**
 * 宿主原方法调用包装：委托给 DexAdapt v0.18.0 `SafeHook.ChainCall` 以保证幂等单次调用、宿主异常原样透传、
 * 不吞 `VirtualMachineError`/`CancellationException`，并保留 `ChainCall` 类名作为 [CrashGuard] 的宿主边界帧。
 */
internal class ChainCall(private val chain: XposedInterface.Chain) : HookCall {
    internal val delegate = DexSafeHook.ChainCall(
        thisObject = chain.thisObject,
        args = chain.args,
        invokeOriginal = { _, newArgs -> if (newArgs == null) chain.proceed() else chain.proceed(newArgs) },
    )

    override val thisObject: Any? get() = delegate.thisObject
    override val args: List<Any?> get() = delegate.args

    override fun proceed(): Any? = delegate.proceed()

    override fun proceed(vararg newArgs: Any?): Any? = delegate.proceed(arrayOf(*newArgs))

    companion object {
        init {
            DexSafeHook.registerHostCallBoundary(ChainCall::class.java.name)
        }
    }
}

/**
 * 单个功能的进程内熔断器：委托给 DexAdapt `SafeHook.Circuit`（原子计数防并发竞态），
 * 仅在首次达到阈值时返回 true，避免重复触发熔断通知。
 */
internal class Circuit(private val limit: Int = DexSafeHook.Circuit.DEFAULT_LIMIT) {
    private val delegate = DexSafeHook.Circuit(limit)

    @Volatile
    var lastError: Throwable? = null
        private set

    val failures: Int get() = delegate.failures
    val open: Boolean get() = delegate.isOpen

    @Synchronized
    fun record(error: Throwable): Boolean {
        if (delegate.isOpen) return false
        lastError = error
        return delegate.recordFailure()
    }
}

internal fun runHook(
    chain: XposedInterface.Chain,
    active: () -> Boolean,
    onFailure: (Throwable) -> Unit,
    featureId: String = "",
    symbolId: String = "",
    activeStack: ActiveHookStack? = null,
    body: (HookCall) -> Any?,
): Any? {
    if (!active()) return chain.proceed()
    val call = ChainCall(chain)
    return DexSafeHook.execute(
        featureId = featureId,
        symbolId = symbolId,
        call = call.delegate,
        activeStack = activeStack,
        onError = onFailure,
    ) {
        try {
            body(call)
        } catch (_: SkipHook) {
            throw DexSafeHook.SkipHook()
        }
    }
}
