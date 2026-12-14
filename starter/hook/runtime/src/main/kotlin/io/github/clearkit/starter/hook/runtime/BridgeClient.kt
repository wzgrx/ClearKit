package io.github.clearkit.starter.hook.runtime

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import io.github.clearkit.starter.model.bridge.Bridge
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 【宿主】进程调用模块 App 的桥接 Provider。Android 11+ 在模块和【宿主】打过交道前互相看不见；
 * 调用因此失败时，从【宿主】当前前台页面启动一次无界面的握手页（给【宿主】授予 URI 权限），再重试。
 */
object BridgeClient {
    /** 模块 App 的包名（沿用旧版，覆盖安装、保留数据）。 */
    const val MODULE_PACKAGE = "io.github.clearkit.starter"
    private const val HANDSHAKE_COOLDOWN_MS = 30_000L
    private val uri: Uri = Uri.parse(Bridge.URI)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "ck-bridge").apply { isDaemon = true } }
    private val handshakeLock = Any()
    private val handshakeAt = AtomicLong(Long.MIN_VALUE)

    /** Fire-and-forget call on the bridge thread. */
    fun post(context: Context, method: String, json: String? = null, arg: String? = null, onResult: (Bundle?) -> Unit = {}) {
        io.execute { onResult(call(context, method, json, arg)) }
    }

    /** 只试一次、不握手（Application 建好之前用：那时没有页面可以拉起握手页）。不要在主线程调用。 */
    fun callDirect(context: Context, method: String, json: String? = null, arg: String? = null): Bundle? =
        attempt(context, method, Bundle().apply { if (json != null) putString(Bridge.KEY_JSON, json) }, arg)

    /** Blocking call; never on the main thread. Returns null when the app is unreachable. */
    fun call(context: Context, method: String, json: String? = null, arg: String? = null): Bundle? {
        val extras = Bundle().apply { if (json != null) putString(Bridge.KEY_JSON, json) }
        attempt(context, method, extras, arg)?.let { return it }
        if (!handshake(context)) return null
        return attempt(context, method, extras, arg)
    }

    private fun attempt(context: Context, method: String, extras: Bundle, arg: String? = null): Bundle? = try {
        context.contentResolver.call(uri, method, arg, extras)
    } catch (_: IllegalArgumentException) {
        null // provider 尚未可见或模块 App 未安装
    } catch (e: SecurityException) {
        ModuleLog.w("bridge refused $method: ${e.message?.take(160)}", e)
        null
    } catch (e: Exception) {
        ModuleLog.w("bridge call $method failed", e)
        null
    }

    /** 【宿主】当前真正在前台且未销毁的页面，避免在后台拉起握手页把宿主带回前台。 */
    private fun foreground(): Activity? = HostActivities.foreground()?.takeIf { !it.isFinishing && !it.isDestroyed }

    /**
     * 【宿主】被强行停止或手机重启后，它会看不到模块。这时从【宿主】当前前台页面启动一次无界面的
     * 握手页（不开新任务，结束后直接回到原页面）。使用哨兵时间戳 + CAS 限流，并在主线程执行前重新核对前台页面。
     */
    private fun handshake(context: Context): Boolean = synchronized(handshakeLock) {
        val now = SystemClock.elapsedRealtime()
        val prev = handshakeAt.get()
        if (prev != Long.MIN_VALUE && now - prev < HANDSHAKE_COOLDOWN_MS) return@synchronized false
        if (!handshakeAt.compareAndSet(prev, now)) return@synchronized false

        var activity = foreground()
        var waited = 0
        while (activity == null && waited < 8_000) {
            SystemClock.sleep(200)
            waited += 200
            activity = foreground()
        }
        if (activity == null) {
            ModuleLog.w("bridge handshake skipped: no foreground page")
            return@synchronized false
        }
        val target = activity
        val intent = Intent().setComponent(ComponentName(MODULE_PACKAGE, Bridge.HANDSHAKE_ACTIVITY))
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        val done = CountDownLatch(1)
        val started = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        target.runOnUiThread {
            try {
                if (!cancelled.get() && HostActivities.foreground() === target && !target.isFinishing && !target.isDestroyed) {
                    target.startActivity(intent)
                    started.set(true)
                }
            } catch (e: Exception) {
                ModuleLog.w("bridge handshake not started", e)
            } finally {
                done.countDown()
            }
        }
        val completed = try {
            done.await(2, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!completed) {
            cancelled.set(true)
            return@synchronized false
        }
        if (!started.get()) return@synchronized false
        repeat(20) {
            SystemClock.sleep(100)
            val reply = attempt(context, Bridge.METHOD_PING, Bundle())
            if (reply?.getBoolean(Bridge.KEY_OK, false) == true) return@synchronized true
        }
        ModuleLog.w("bridge handshake timed out")
        false
    }
}
