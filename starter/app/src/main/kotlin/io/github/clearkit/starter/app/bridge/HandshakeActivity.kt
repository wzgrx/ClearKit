package io.github.clearkit.starter.app.bridge

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.model.HostBuild
import java.util.concurrent.atomic.AtomicLong

/**
 * 【宿主】看不见桥接 Provider 时启动它：核验调用方归属已知【宿主】渠道并节流授予 URI 权限，
 * 随后立刻结束。拒绝未授权第三方包反复触发授权。
 */
class HandshakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val caller = resolveCallerPackage()
            if (caller != null && caller != packageName && HostBuild.channelOf(caller) == null) {
                Log.w(TAG, "拒绝未授权调用方握手：$caller")
                return
            }
            val now = SystemClock.elapsedRealtime()
            val last = lastGrantAt.get()
            if (last == 0L || now - last >= GRANT_COOLDOWN_MS) {
                if (lastGrantAt.compareAndSet(last, now)) {
                    val target = caller?.takeIf { HostBuild.channelOf(it) != null }
                    ModuleApp.instance.grantHostVisibility(target)
                }
            }
        } finally {
            finish()
        }
    }

    private fun resolveCallerPackage(): String? {
        callingPackage?.takeIf { it.isNotBlank() }?.let { return it }
        val ref = referrer ?: return null
        return if (ref.scheme == "android-app") ref.host?.takeIf { it.isNotBlank() } else null
    }

    companion object {
        private const val TAG = "ClearHandshake"
        private const val GRANT_COOLDOWN_MS = 2_000L
        private val lastGrantAt = AtomicLong(0L)
    }
}
