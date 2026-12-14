package io.github.clearkit.starter.app.bridge

import android.os.Bundle
import android.util.Log
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.data.HostControl
import io.github.clearkit.starter.model.HostBuild
import io.github.clearkit.starter.model.adapt.AdaptProgress
import io.github.clearkit.starter.model.bridge.Bridge
import io.github.clearkit.starter.model.bridge.HostStats
import io.github.clearkit.starter.model.bridge.RuntimeStatus
import io.github.clearkit.starter.model.bridge.SettingsBatchRequest
import io.github.clearkit.starter.model.bridge.SettingsBatchResult
import io.github.clearkit.starter.model.bridge.SettingsChange
import io.github.clearkit.starter.model.bridge.SettingsSnapshot
import io.github.clearkit.starter.model.bridge.SettingsWriteResult
import io.github.clearkit.starter.model.settings.Setting
import io.github.clearkit.starter.model.settings.SettingWrite
import io.github.clearkit.starter.model.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer

/** 一次桥接调用：方法名、`arg`、[Bridge.KEY_JSON] 正文及已鉴权的调用方包名集合。 */
internal class BridgeCall(
    val app: ModuleApp,
    val method: String,
    val arg: String?,
    val json: String?,
    val callerPackages: Set<String> = emptySet(),
    val isSelfCall: Boolean = false,
) {
    /** 必须有的 JSON 正文；没有或解析失败抛 IllegalArgumentException，由 BridgeProvider 统一回错误。 */
    fun <T> body(serializer: KSerializer<T>): T =
        Bridge.json.decodeFromString(serializer, requireNotNull(json) { "$method 缺少正文" })

    /** 校验目标包名是否属于已知宿主渠道且归属当前调用方；越权或未知包名抛出 IllegalArgumentException。 */
    fun requireAuthorizedPackage(requested: String?): String {
        val candidate = requested?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (!isSelfCall) callerPackages.firstOrNull() else app.status.status.value?.hostPackage
        require(candidate != null && HostBuild.channelOf(candidate) != null) { "未知的宿主包名：${requested.orEmpty()}" }
        require(isSelfCall || candidate in callerPackages) { "调用方无权操作包名：$candidate" }
        return candidate
    }
}

internal typealias BridgeHandler = (BridgeCall) -> Bundle

internal fun bridgeOk(): Bundle = Bundle().apply { putBoolean(Bridge.KEY_OK, true) }

internal fun bridgeFail(message: String): Bundle = Bundle().apply { putBoolean(Bridge.KEY_OK, false); putString(Bridge.KEY_ERROR, message) }

internal fun <T> bridgeReply(serializer: KSerializer<T>, value: T): Bundle =
    bridgeOk().apply { putString(Bridge.KEY_JSON, Bridge.json.encodeToString(serializer, value)) }

/** 桥接方法表：方法名 → 处理，按功能分组登记。 */
internal object BridgeHandlers {
    private const val TAG = "ClearBridge"

    val registry: Map<String, BridgeHandler> = buildMap {
        runtime()
        settings()
    }

    // ---- 运行状态、本机适配、重启 ----

    private fun MutableMap<String, BridgeHandler>.runtime() {
        put(Bridge.METHOD_PING) { bridgeOk() }
        put(Bridge.METHOD_STATUS) { c ->
            val parsed = c.body(RuntimeStatus.serializer())
            c.requireAuthorizedPackage(parsed.hostPackage)
            c.app.status.update(parsed)
            bridgeOk()
        }
        put(Bridge.METHOD_STATS) { c ->
            val parsed = c.body(HostStats.serializer())
            if (parsed.hostPackage.isNotEmpty()) c.requireAuthorizedPackage(parsed.hostPackage)
            c.app.stats.update(parsed)
            bridgeOk()
        }
        put(Bridge.METHOD_HOST_ADAPT) { c ->
            // 【宿主】启动时没有可用的符号表：严格绑定已鉴权宿主包名后立即在后台本机扫描，避免恶意/未知包名崩溃或跨渠道触发
            val reqPkg = c.arg?.substringBefore(':')?.takeIf { it.isNotEmpty() }
            val pkg = c.requireAuthorizedPackage(reqPkg)
            c.app.hostAdapter.checkNow("【宿主】启动时请求（${c.arg.orEmpty()}）", pkg)
            bridgeOk().apply { putString(Bridge.KEY_JSON, "已开始检查") }
        }
        put(Bridge.METHOD_SYMBOL_TABLE) { c ->
            // 免 Root 加载的【宿主】没有 LSPosed 远程文件：严格校验调用方包名后返回对应渠道的本机表
            val reqPkg = c.arg?.substringBefore(':')?.takeIf { it.isNotEmpty() }
            val vc = c.arg?.substringAfter(':')?.toLongOrNull()
            require(vc != null && vc > 0L) { "缺少有效版本号" }
            val pkg = c.requireAuthorizedPackage(reqPkg)
            val text = c.app.hostAdapter.readLocalTableJson(pkg, vc)
            bridgeOk().apply { if (text != null) putString(Bridge.KEY_JSON, text) }
        }
        put(Bridge.METHOD_HOST_ADAPT_STATUS) { c ->
            // 【宿主】里的适配卡片每半秒来问一次进度
            val s = c.app.hostAdapter.active.value
            bridgeReply(AdaptProgress.serializer(), AdaptProgress(s.phase.name, s.progress, s.total, s.message))
        }
        put(Bridge.METHOD_HOST_RESTART) { c ->
            // force-stop 会结束调用方本身，所以先校验调用方身份、回复后再在后台执行。
            val pkg = c.requireAuthorizedPackage(c.arg?.takeIf { it.isNotEmpty() })
            val rooted = HostControl.rootAvailable()
            if (rooted) {
                c.app.scope.launch(Dispatchers.IO) {
                    try {
                        HostControl.restart(c.app, pkg)
                    } catch (e: Exception) {
                        Log.w(TAG, "桥接重启宿主失败：$pkg", e)
                    }
                }
            }
            Bundle().apply { putBoolean(Bridge.KEY_OK, rooted) }
        }
    }

    // ---- 设置 ----

    private fun MutableMap<String, BridgeHandler>.settings() {
        put(Bridge.METHOD_SETTINGS) { c -> bridgeReply(SettingsSnapshot.serializer(), SettingsSnapshot.of(c.app.settings.stored())) }
        put(Bridge.METHOD_SETTINGS_SET) { c -> bridgeReply(SettingsWriteResult.serializer(), write(c.app, c.body(SettingsChange.serializer()))) }
        put(Bridge.METHOD_SETTINGS_BATCH) { c ->
            val r = c.body(SettingsBatchRequest.serializer())
            bridgeReply(SettingsBatchResult.serializer(), writeBatch(c.app, r))
        }
    }

    private data class PreparedWrite(
        val accepted: Map<Setting<*>, Any>,
        val resetSettings: List<Setting<*>>,
        val rejected: Map<String, String>,
    )

    private fun prepareWrite(change: SettingsChange): PreparedWrite {
        val rejected = LinkedHashMap<String, String>()
        val dupKeys = change.values.duplicateKeys()
        for (k in dupKeys) rejected[k] = "同一个设置在同一请求里重复出现"
        val rawMap = change.values.toMap().filterKeys { it !in dupKeys }
        val resetUnique = change.reset.distinct()
        val both = rawMap.keys.intersect(resetUnique.toSet())
        for (k in both) rejected[k] = "同一项设置不能同时写入与恢复默认"

        val cleanValues = rawMap.filterKeys { it !in both }
        val cleanReset = resetUnique.filter { it !in both && it !in dupKeys }

        val outcome = SettingWrite.check(cleanValues)
        rejected.putAll(outcome.rejected)

        val resetSettings = ArrayList<Setting<*>>()
        for (key in cleanReset) {
            val s = Settings.byKey(key)
            if (s == null) rejected[key] = "没有这项设置" else resetSettings += s
        }
        return PreparedWrite(outcome.accepted, resetSettings, rejected)
    }

    /**
     * 批量修改（含写前历史回滚点）：
     * 在同一 [SettingsStore.atomically] 写入锁临界区内完成写前快照保存与单次原子落盘，
     * 消除并发修改窗口并保留完整唯一 [SettingsBatchResult.pointId]（含同毫秒序号）。
     */
    internal fun writeBatch(
        app: ModuleApp,
        request: SettingsBatchRequest,
        nowMillis: Long = System.currentTimeMillis(),
    ): SettingsBatchResult {
        val prepared = prepareWrite(request.change)
        return app.settings.atomically {
            val pointId = try {
                app.configHistory.save(stored(), "批量修改前", request.label, now = nowMillis).id
            } catch (e: Exception) {
                Log.w(TAG, "保存批量修改回滚点失败", e)
                ""
            }
            val writeResult = commitPreparedWrite(this, prepared)
            SettingsBatchResult(result = writeResult, pointId = pointId)
        }
    }

    /**
     * 【宿主】里改的设置：
     * - 检出跨类型桶重复键与 `values`/`reset` 同时出现的冲突键并拒绝（`cleanReset` 同时排除 `both` 与 `dupKeys`）；
     * - 其余项按 Setting 定义校验（[SettingWrite]），在 [SettingsStore.atomically] 内通过单次 `applyStorageChanges` 原子提交；
     * - 同步到 LSPosed 远程设置并记录待重启状态。
     */
    internal fun write(app: ModuleApp, change: SettingsChange): SettingsWriteResult {
        val prepared = prepareWrite(change)
        return app.settings.atomically {
            commitPreparedWrite(this, prepared)
        }
    }

    private fun commitPreparedWrite(
        store: io.github.clearkit.starter.app.data.SettingsStore,
        prepared: PreparedWrite,
    ): SettingsWriteResult {
        val applied = ArrayList<String>(prepared.accepted.size + prepared.resetSettings.size)
        if (prepared.accepted.isNotEmpty() || prepared.resetSettings.isNotEmpty()) {
            store.applyChanges(prepared.accepted, prepared.resetSettings)
            prepared.accepted.keys.forEach { applied += it.key }
            prepared.resetSettings.forEach { applied += it.key }
        }
        return SettingsWriteResult(
            applied = applied,
            rejected = prepared.rejected,
            needsRestart = SettingWrite.needsRestart(applied),
        )
    }
}
