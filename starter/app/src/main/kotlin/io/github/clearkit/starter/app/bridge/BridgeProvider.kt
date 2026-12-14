package io.github.clearkit.starter.app.bridge

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.model.HostBuild
import io.github.clearkit.starter.model.bridge.Bridge
import java.util.concurrent.CancellationException

/** 只回应【宿主】进程的 `call()`，其它一律拒绝；进入处理器前清空调用方 Binder 身份并在 `finally` 恢复。 */
class BridgeProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val caller = authenticateCaller() ?: throw SecurityException("bridge is only for the host")
        // 【宿主】可能在 App 进程刚被拉起、Application.onCreate 还没做完时就调过来（Provider 先于 onCreate 发布）。
        if (!ModuleApp.awaitReady()) return bridgeFail("【模块】正在启动")
        val handler = BridgeHandlers.registry[method] ?: return bridgeFail("unknown method $method")
        val token = Binder.clearCallingIdentity()
        return try {
            handler(
                BridgeCall(
                    app = ModuleApp.instance,
                    method = method,
                    arg = arg,
                    json = extras?.getString(Bridge.KEY_JSON),
                    callerPackages = caller.packages,
                    isSelfCall = caller.isSelf,
                ),
            )
        } catch (e: IllegalArgumentException) {
            // 缺正文、JSON 解析失败、非法包名：回错误，不抛给【宿主】（否则会被当成“看不到 App”去重新握手）。
            Log.w(TAG, "bad request $method", e)
            bridgeFail("bad request $method: ${e.message?.take(200)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "handler failed for $method", e)
            bridgeFail("internal error $method: ${e.javaClass.simpleName}")
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private data class Caller(val isSelf: Boolean, val packages: Set<String>)

    private fun authenticateCaller(): Caller? {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return Caller(isSelf = true, packages = emptySet())
        val packages = context?.packageManager?.getPackagesForUid(uid).orEmpty()
            .filter { HostBuild.channelOf(it) != null }
            .toSet()
        return if (packages.isNotEmpty()) Caller(isSelf = false, packages = packages) else null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private const val TAG = "ClearBridge"
    }
}
