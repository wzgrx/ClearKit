package io.github.clearkit.starter.app.adapt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.clearkit.starter.BuildConfig
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.data.ForegroundCompat
import io.github.clearkit.starter.app.data.ModuleService
import io.github.clearkit.starter.hook.features.AllFeatures
import io.github.clearkit.starter.model.HostBuild
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.symbols.SymbolCatalog
import io.github.libxposed.service.XposedService
import io.github.wzgrx.dexadapt.HostIdentity
import io.github.wzgrx.dexadapt.Resolved
import io.github.wzgrx.dexadapt.SymbolTable
import io.github.wzgrx.dexadapt.android.HostApkInspector
import io.github.wzgrx.dexadapt.android.RemoteFileTableChannel
import io.github.wzgrx.dexadapt.android.SafeNativeLibraryLoader
import io.github.wzgrx.dexadapt.apk.ApkLiteInspector
import io.github.wzgrx.dexadapt.dexkit.DexKitConfig
import io.github.wzgrx.dexadapt.dexkit.RecyclableScan
import io.github.wzgrx.dexadapt.io.AtomicFiles
import io.github.wzgrx.dexadapt.resolve.DexDigest
import io.github.wzgrx.dexadapt.resolve.SymbolResolver
import io.github.wzgrx.dexadapt.runtime.AdaptPolicy
import io.github.wzgrx.dexadapt.runtime.AdaptPolicy.CheckResult
import io.github.wzgrx.dexadapt.runtime.HostCodeIdentity
import io.github.wzgrx.dexadapt.runtime.InstalledDexIdentityCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 全自动多版本适配，每个渠道各管各的。底层收口至 DexAdapt v0.18.0 的：
 * - [HostApkInspector]（完整收集 base.apk + 含 DEX 拆分包与安装快照）；
 * - [InstalledDexIdentityCache]（`withPackageTickets` / `awaitTicket` + 完整 Split-APK [DexDigest]）；
 * - [RemoteFileTableChannel]（按 `(packageName, channel, versionCode)` 隔离远程符号表并循环刷盘）；
 * - [SafeNativeLibraryLoader]（安全加载 `dexkit` 原生库）；
 * - [AtomicFiles]（临时文件 + `fsync` + 原子替换落盘）。
 */
class HostAdapter(private val context: Context) {
    enum class Phase { IDLE, RUNNING, DONE, FAILED }
    enum class Mode { CHECK, FORCE, SELF_CHECK }

    data class Status(
        val packageName: String,
        val phase: Phase = Phase.IDLE,
        val installed: Boolean = false,
        val versionCode: Long = 0,
        val versionName: String = "",
        val apkSize: Long = 0,
        /** 模块里有这个版本的内置符号表。 */
        val bundled: Boolean = false,
        /** 内置表和安装包核对过：true 一致，false 不一致（用本机表覆盖），null 还没核对。 */
        val bundledMatches: Boolean? = null,
        val local: SymbolTable? = null,
        /** 本机表是这一版模块、对着这个安装包生成的。 */
        val localCurrent: Boolean = false,
        val progress: Int = 0,
        val total: Int = 0,
        val message: String = "",
        val check: CheckResult? = null,
        val lastScan: ScanRecord? = null,
    ) {
        val channel: HostBuild.Channel? get() = HostBuild.channelOf(packageName)

        /** 【宿主】现在用哪张表。 */
        val source: String
            get() = when {
                !installed -> "没有安装"
                local != null && localCurrent && (!bundled || bundledMatches == false) -> "本机适配"
                bundled -> "模块内置"
                local != null -> "本机适配（模块更新前生成，等待重扫）"
                else -> "还没适配"
            }

        /** 已经有能直接用的表（内置或这一版模块生成的本机表）。 */
        val ready: Boolean get() = installed && ((bundled && bundledMatches != false) || (local != null && localCurrent))
    }

    @Serializable
    data class ScanRecord(
        val at: Long,
        val versionCode: Long,
        val reason: String,
        val ok: Boolean,
        val found: Int = 0,
        val total: Int = 0,
        val seconds: Long = 0,
        val error: String = "",
    )

    private val packages = HostBuild.Channel.entries.map { it.packageName }
    private val statusLock = Any()

    // ScreenshotTest 通过反射访问 _statuses 字段，请保持精确名称与类型。
    private val _statuses = MutableStateFlow(packages.associateWith { Status(it) })

    /** 包名 → 状态。 */
    val statuses: StateFlow<Map<String, Status>> = _statuses

    private val _active = MutableStateFlow(Status(packages.first()))

    /** 正在扫描（或最近扫描过）的客户端，【宿主】里的适配卡片按它显示进度。 */
    val active: StateFlow<Status> = _active

    private fun update(pkg: String, transform: (Status) -> Status) {
        if (HostBuild.channelOf(pkg) == null) return
        synchronized(statusLock) {
            val currentMap = _statuses.value
            val base = currentMap[pkg] ?: Status(pkg)
            val next = transform(base)
            _statuses.value = currentMap + (pkg to next)
            if (next.phase == Phase.RUNNING || _active.value.packageName == pkg) _active.value = next
        }
    }

    private val dir: File get() = File(context.filesDir, "symbols").apply { mkdirs() }
    private val ticketDir: File get() = File(dir, "tickets").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    private val identityCache: InstalledDexIdentityCache by lazy {
        InstalledDexIdentityCache(
            snapshot = { pkg -> HostApkInspector.inspectInstalled(context, pkg)?.installation },
            directory = File(dir, "identity-cache"),
            digest = DexDigest::of,
        ).withPackageTickets(
            read = { pkg, name -> readTicket(pkg, name) },
            publish = { pkg, name, payload -> writeTicket(pkg, name, payload) },
        )
    }

    private val nativeLoader: SafeNativeLibraryLoader by lazy {
        SafeNativeLibraryLoader(File(context.codeCacheDir, "dexkit-native"))
    }

    /** 兼容旧版按版本号命名的本机符号表文件。 */
    fun localTable(versionCode: Long): File = File(dir, "$versionCode.json")

    /** 按渠道 + 版本号隔离的本机符号表文件，杜绝同版本号多渠道互相覆盖。 */
    fun localTable(packageName: String, versionCode: Long): File =
        File(dir, "${ConfigScope.clientOf(packageName)}_$versionCode.json")

    /** 供桥接 `METHOD_SYMBOL_TABLE` 读取指定宿主包与版本对应的已校验本机符号表 JSON。 */
    fun readLocalTableJson(packageName: String, versionCode: Long): String? {
        if (HostBuild.channelOf(packageName) == null) return null
        val candidates = listOf(localTable(packageName, versionCode), localTable(versionCode))
        for (file in candidates) {
            if (!file.isFile) continue
            val text = try {
                file.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                continue
            }
            val parsed = try {
                SymbolTable.fromJson(text)
            } catch (_: Exception) {
                continue
            }
            if (parsed.versionCode != versionCode) continue
            if (parsed.packageName.isNotEmpty() && parsed.packageName != packageName) continue
            return text
        }
        return null
    }

    private fun lastScanFile(pkg: String) = File(dir, "last-scan-${ConfigScope.clientOf(pkg)}.json")

    private fun readTicket(pkg: String, name: String): String? {
        if (!RemoteFileTableChannel.isSafeFileName(name)) return null
        val file = File(File(ticketDir, ConfigScope.clientOf(pkg)), name)
        return try {
            if (file.isFile) file.readText(Charsets.UTF_8) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun writeTicket(pkg: String, name: String, payload: String) {
        if (!RemoteFileTableChannel.isSafeFileName(name)) return
        val scopeDir = File(ticketDir, ConfigScope.clientOf(pkg)).apply { mkdirs() }
        tryMaintenance("写入摘要票据失败") {
            AtomicFiles.writeText(File(scopeDir, name), payload, fsync = true)
            scopeDir.listFiles().orEmpty()
                .filter { it.name != name }
                .sortedByDescending { it.lastModified() }
                .drop(4)
                .forEach { it.delete() }
        }
    }

    /** 缓存和远程清理失败时，保留本次扫描结果。 */
    private inline fun tryMaintenance(message: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, message, e)
        }
    }

    private class Host(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val apk: File,
        val codeFiles: List<File>,
        val identity: String,
        val lastUpdateTime: Long,
    ) {
        val channelKey: String get() = ConfigScope.clientOf(packageName)
        val codeSplits: List<File> get() = codeFiles.filter { it != apk }
    }

    private fun host(pkg: String): Host? {
        if (HostBuild.channelOf(pkg) == null) return null
        return try {
            val info = HostApkInspector.inspectInstalled(context, pkg) ?: return null
            val codeFiles = info.codeFiles.ifEmpty { listOf(info.baseApk) }
            val splits = codeFiles.filter { it != info.baseApk }
            val identity = HostIdentity.installation(info.packageName, info.baseApk, splits, info.lastUpdateTime)
            Host(
                packageName = info.packageName,
                versionCode = info.versionCode,
                versionName = info.versionName,
                apk = info.baseApk,
                codeFiles = codeFiles,
                identity = identity,
                lastUpdateTime = info.lastUpdateTime,
            )
        } catch (e: Exception) {
            Log.w(TAG, "探测已安装宿主失败：$pkg", e)
            null
        }
    }

    private fun readLocal(pkg: String, vc: Long): SymbolTable? {
        val candidates = listOf(localTable(pkg, vc), localTable(vc))
        for (file in candidates) {
            if (!file.isFile) continue
            val parsed = try {
                SymbolTable.fromJson(file.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                null
            }
            if (parsed != null && parsed.versionCode == vc && (parsed.packageName.isEmpty() || parsed.packageName == pkg)) {
                return parsed
            }
        }
        return null
    }

    private fun readBundled(vc: Long): SymbolTable? = try {
        HostAdapter::class.java.classLoader
            ?.getResourceAsStream(SymbolTable.resourcePath(vc))
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { SymbolTable.fromJson(it.readText()) }
    } catch (_: Exception) {
        null
    }

    private fun readLastScan(pkg: String): ScanRecord? {
        val candidates = listOf(lastScanFile(pkg), File(dir, "last-scan-$pkg.json"))
        for (file in candidates) {
            if (!file.isFile) continue
            val record = try {
                json.decodeFromString(ScanRecord.serializer(), file.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                null
            }
            if (record != null) return record
        }
        return null
    }

    /** 安装包完整 DEX 摘要（含 Split-APK，经 [InstalledDexIdentityCache] 缓存）；[compute] 为假且无缓存时返回 null。 */
    private fun digest(host: Host, compute: Boolean): String? {
        val ticket = identityCache.cachedTicket(host.packageName)?.takeIf { it.versionCode == host.versionCode }
            ?: identityCache.awaitTicket(host.packageName, timeoutMs = 0L)?.takeIf { it.versionCode == host.versionCode }
        if (ticket != null) return ticket.dexSha256
        if (!compute) return null
        return try {
            identityCache.current(host.packageName)?.takeIf { it.versionCode == host.versionCode }?.dexSha256
                ?: DexDigest.of(host.codeFiles)
        } catch (e: Exception) {
            Log.w(TAG, "计算安装包 DEX 摘要失败：${host.packageName}", e)
            null
        }
    }

    /** 读全部客户端的当前状态（不解析，也不读整个安装包）。 */
    fun refresh() = packages.forEach(::refresh)

    private fun refresh(pkg: String) {
        if (HostBuild.channelOf(pkg) == null) return
        val h = host(pkg)
        if (h == null) {
            update(pkg) { Status(pkg, phase = it.phase, message = "没有安装") }
            return
        }
        val bundled = readBundled(h.versionCode)
        val local = readLocal(pkg, h.versionCode)
        val d = digest(h, compute = false)
        val lastScan = readLastScan(pkg)
        update(pkg) {
            it.copy(
                installed = true,
                versionCode = h.versionCode,
                versionName = h.versionName,
                apkSize = h.apk.length(),
                bundled = bundled != null,
                bundledMatches = if (bundled != null && d != null) bundled.dexSha256 == d else null,
                local = local,
                localCurrent = local?.catalog == SymbolCatalog.fingerprint &&
                    local.apk == h.identity &&
                    (local.packageName.isEmpty() || local.packageName == pkg),
                lastScan = lastScan,
            )
        }
        syncRemote(h, local)
    }

    private fun remoteChannel(service: XposedService): RemoteFileTableChannel = RemoteFileTableChannel(
        object : RemoteFileTableChannel.Backend {
            override fun listFiles(): List<String> = try {
                service.listRemoteFiles().toList()
            } catch (e: Exception) {
                Log.w(TAG, "列举远程符号表失败", e)
                emptyList()
            }

            override fun readText(name: String): String? = try {
                service.openRemoteFile(name).use { pfd ->
                    FileInputStream(pfd.fileDescriptor).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
            } catch (_: FileNotFoundException) {
                null
            } catch (e: Exception) {
                Log.w(TAG, "读取远程符号表失败：$name", e)
                null
            }

            override fun writeText(name: String, text: String): Boolean = try {
                val bytes = text.toByteArray(Charsets.UTF_8)
                service.openRemoteFile(name).use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).channel.use { ch ->
                        ch.truncate(0)
                        ch.position(0)
                        val buf = ByteBuffer.wrap(bytes)
                        while (buf.hasRemaining()) {
                            val n = ch.write(buf)
                            check(n > 0) { "远程文件写入未推进：$name" }
                        }
                        ch.force(true)
                    }
                }
                true
            } catch (e: Exception) {
                Log.w(TAG, "写入远程符号表失败：$name", e)
                false
            }

            override fun delete(name: String): Boolean = try {
                service.deleteRemoteFile(name)
            } catch (e: Exception) {
                Log.w(TAG, "删除远程符号表失败：$name", e)
                false
            }
        },
    )

    /**
     * 远程文件和本机表对齐（模块服务每次连上都做一次）：本机表是当前安装包、这一版查询生成的，远程文件丢了就补推；
     * 本机表没有或已过期，残留的远程表删掉，免得【宿主】继续用旧表。
     */
    private fun syncRemote(h: Host, local: SymbolTable?) {
        pendingSync[h.packageName] = h to local
        if (syncRegistered.compareAndSet(false, true)) {
            ModuleService.onBind { s ->
                pendingSync.values.forEach { (host, table) -> syncRemote(s, host, table) }
            }
        } else {
            ModuleService.service?.let { s -> syncRemote(s, h, local) }
        }
    }

    private fun syncRemote(s: XposedService, h: Host, local: SymbolTable?) {
        val channel = remoteChannel(s)
        if (local != null &&
            local.catalog == SymbolCatalog.fingerprint &&
            local.apk == h.identity &&
            (local.packageName.isEmpty() || local.packageName == h.packageName)
        ) {
            val normalized = if (local.packageName.isEmpty()) local.copy(packageName = h.packageName) else local
            if (normalized.dexSha256.matches(SHA256_REGEX)) {
                tryMaintenance("同步远程符号表失败") {
                    val identity = HostCodeIdentity(h.packageName, h.versionCode, normalized.dexSha256)
                    channel.syncTable(identity, normalized, channel = h.channelKey, cleanStaleForScope = true)
                }
            }
        } else if (local == null || local.apk != h.identity) {
            tryMaintenance("清理过期远程符号表失败") {
                channel.cleanupStale(h.packageName, channel = h.channelKey, keepNames = emptySet())
                s.deleteRemoteFile(SymbolTable.remoteFileName(h.versionCode))
            }
        }
    }

    private val pendingSync = ConcurrentHashMap<String, Pair<Host, SymbolTable?>>()
    private val syncRegistered = AtomicBoolean(false)

    /** 要不要本机扫描 [h]：返回原因，null 表示不用。会读安装包算摘要（有缓存），在后台线程调用。 */
    private fun evaluate(h: Host): String? {
        val bundled = readBundled(h.versionCode)
        val local = readLocal(h.packageName, h.versionCode)
        val label = HostBuild.channelOf(h.packageName)?.label.orEmpty()
        val name = if (bundled != null) "【宿主】$label ${h.versionName}" else "【宿主】$label ${h.versionName}（${h.versionCode}）"
        return when (val d = AdaptPolicy.decideForPackage(h.packageName, name, bundled, local, SymbolCatalog.fingerprint, h.identity) { digest(h, compute = true) }) {
            is AdaptPolicy.Decision.Scan -> d.reason
            is AdaptPolicy.Decision.Skip -> {
                if (d.clearLocal) clearLocal(h.versionCode, h.packageName)
                null
            }
        }
    }

    /** 只留装着的版本和最近生成的几个（【宿主】降级、回滚时不用重新适配），其余删掉。 */
    private fun pruneLocal() {
        val installedNames = packages.mapNotNull { pkg ->
            host(pkg)?.let { h -> setOf(localTable(pkg, h.versionCode).name, localTable(h.versionCode).name) }
        }.flatten().toSet()
        val tables = dir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".json") && !it.name.startsWith("last-scan-") && !it.name.startsWith("dex-digest-") }
            .sortedByDescending { it.lastModified() }
        val recent = tables.take(KEEP_RECENT).toSet()
        tables.filter { f -> f !in recent && f.name !in installedNames }.forEach { it.delete() }
    }

    /** 自动检查：在后台判断，需要时扫描。[packageName] 为空时检查全部装着的客户端。 */
    fun check(trigger: String, packageName: String? = null) = enqueue(Mode.CHECK, trigger, packageName)

    /**
     * 【宿主】打开着、在等结果（它启动时请求的、或刚升级）：直接在这个进程里开线程跑，不排进系统的后台任务队列——
     * 刚装好、刚被唤醒的 App 常被 JobScheduler 按额度延后几十秒，而解析本身只要两三秒。
     */
    fun checkNow(trigger: String, packageName: String) {
        if (HostBuild.channelOf(packageName) == null) {
            Log.w(TAG, "忽略未知宿主包名的即时适配请求：$packageName")
            return
        }
        Thread({
            run(Mode.CHECK, trigger, packageName) { p, done, total ->
                update(p) { it.copy(progress = done, total = total, message = "正在解析 $done / $total") }
            }
        }, "ck-adapt-now").apply { isDaemon = true }.start()
    }

    /** 手动：全量扫描（不管判断结果）或自检。 */
    fun start(packageName: String, selfCheck: Boolean = false) =
        enqueue(if (selfCheck) Mode.SELF_CHECK else Mode.FORCE, if (selfCheck) "手动自检" else "手动全量扫描", packageName)

    private fun enqueue(mode: Mode, trigger: String, packageName: String?) {
        if (packageName != null && HostBuild.channelOf(packageName) == null) {
            Log.w(TAG, "忽略未知宿主包名的适配任务：$packageName")
            return
        }
        val request = OneTimeWorkRequestBuilder<Worker>()
            .setInputData(
                Data.Builder()
                    .putString(KEY_MODE, mode.name)
                    .putString(KEY_TRIGGER, trigger)
                    .putString(KEY_PACKAGE, packageName)
                    .build(),
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        val policy = if (mode == Mode.CHECK) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
        if (mode != Mode.CHECK && packageName != null) {
            update(packageName) { it.copy(phase = Phase.RUNNING, progress = 0, total = 0, message = "准备解析【宿主】…", check = null) }
        }
    }

    /** 每 6 小时后台检查一次（电量低时不跑）；只把一次检查排进上面的唯一任务。 */
    fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<Worker>(6, TimeUnit.HOURS)
            .setInputData(
                Data.Builder()
                    .putString(KEY_MODE, Mode.CHECK.name)
                    .putString(KEY_TRIGGER, "定时检查")
                    .putBoolean(KEY_DISPATCH, true)
                    .build(),
            )
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** 清除本机适配数据：[versionCode] 的本机表和远程文件；为空时全部清掉（连摘要缓存）。 */
    fun clearLocal(versionCode: Long? = null, packageName: String? = null) {
        val targetPkgs = packageName?.let { listOf(it) } ?: packages
        if (versionCode != null) {
            for (pkg in targetPkgs) {
                localTable(pkg, versionCode).delete()
                localTable(versionCode).delete()
                val ch = ConfigScope.clientOf(pkg)
                tryMaintenance("清除远程符号表失败") {
                    ModuleService.service?.let { s ->
                        s.deleteRemoteFile(RemoteFileTableChannel.fileNameFor(pkg, versionCode, ch))
                        s.deleteRemoteFile(SymbolTable.remoteFileName(versionCode))
                    }
                }
            }
        } else {
            dir.listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(".json") && !it.name.startsWith("last-scan-") }
                .forEach { it.delete() }
            ticketDir.deleteRecursively()
            targetPkgs.forEach { pkg ->
                identityCache.invalidate(pkg)
                tryMaintenance("清除渠道远程符号表失败") {
                    ModuleService.service?.let { s ->
                        remoteChannel(s).cleanupStale(pkg, ConfigScope.clientOf(pkg), emptySet())
                        s.listRemoteFiles().filter { it.startsWith("symbols-") }.forEach { s.deleteRemoteFile(it) }
                    }
                }
            }
        }
        refresh()
    }

    /** 把表写入渠道隔离的 LSPosed 远程文件（循环完整写入 + `force(true)` 刷盘）。 */
    private fun publish(h: Host, table: SymbolTable): Boolean {
        val service = ModuleService.service ?: return false
        return try {
            val channel = remoteChannel(service)
            val identity = HostCodeIdentity(h.packageName, h.versionCode, table.dexSha256)
            val result = channel.syncTable(identity, table, channel = h.channelKey, cleanStaleForScope = true)
            result.written || result.skippedEquivalent
        } catch (e: Exception) {
            Log.w(TAG, "推送远程符号表失败：${h.packageName} ${h.versionCode}", e)
            false
        }
    }

    /** 扫描报告（文字）：设备、DexKit、每个客户端用的哪张表、缺失的符号和受影响的功能。 */
    fun report(): String {
        val fw = (ModuleService.state.value as? ModuleService.State.Active)?.let { "${it.framework} ${it.version}（API ${it.api}）" } ?: "未连接"
        val sb = StringBuilder("【模块】版本适配报告\n")
        sb.append("模块：").append(BuildConfig.VERSION_NAME).append("（").append(BuildConfig.VERSION_CODE).append("），符号定义 ")
            .append(SymbolCatalog.fingerprint).append("，共 ").append(SymbolCatalog.all.size).append(" 个符号\n")
        sb.append("框架：").append(fw).append("；DexKit ").append(DEXKIT_VERSION).append('\n')
        sb.append("设备：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append("，Android ").append(Build.VERSION.RELEASE)
            .append("（SDK ").append(Build.VERSION.SDK_INT).append("）\n")
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        for (st in _statuses.value.values) {
            sb.append('\n').append("【宿主】").append(st.channel?.label.orEmpty()).append("：")
            if (!st.installed) {
                sb.append("没有安装\n")
                continue
            }
            sb.append(st.versionName).append("（").append(st.versionCode).append("），安装包 ").append(st.apkSize / 1048576).append(" MB\n")
            sb.append("  使用的适配：").append(st.source).append('\n')
            st.lastScan?.let { r ->
                sb.append("  上次扫描：").append(fmt.format(Date(r.at)))
                    .append("，").append(r.reason).append("，")
                    .append(if (r.ok) "找到 ${r.found}/${r.total}，用时 ${r.seconds} 秒" else "失败：${r.error}").append('\n')
            }
            st.local?.takeIf { it.missing.isNotEmpty() }?.let { t ->
                sb.append("  缺失符号 ").append(t.missing.size).append(" 个：\n")
                t.missing.forEach { (id, why) -> sb.append("    ").append(id).append("：").append(why).append('\n') }
                sb.append("  受影响的功能：").append(affectedFeatures(t.missing.keys).joinToString("、").ifEmpty { "无" }).append('\n')
            }
            ModuleApp.instance.status.all.value[st.packageName]
                ?.takeIf { it.hostVersionCode == st.versionCode }
                ?.report
                ?.let { r ->
                    sb.append("  这次运行：找到 ").append(r.found).append('/').append(r.total).append("，").append(r.active).append(" 项生效")
                    if (r.observing > 0) sb.append("，").append(r.observing).append(" 项先观察")
                    sb.append('\n')
                    if (r.restart.isNotEmpty()) sb.append("  重开后生效：").append(r.restart.joinToString("、")).append('\n')
                    r.unavailable.forEach { sb.append("  用不了：").append(it.title).append("（").append(it.reason).append("）\n") }
                }
        }
        return sb.toString()
    }

    /** 用到这些符号的功能名（缺了这些符号，功能就不可用）。 */
    fun affectedFeatures(missing: Set<String>): List<String> =
        AllFeatures.list.filter { f -> f.requires.any { it.id in missing } }.map { it.title }

    /** 同一时间只跑一次解析。 */
    private val scanLock = Any()
    private val runSeq = AtomicLong(0L)
    private val activeRunToken = ConcurrentHashMap<String, Long>()

    /** 执行指定目标或全部渠道的适配，按包独立隔离异常并保证取消/异常时退出 RUNNING 态。返回是否全部成功。 */
    private fun run(mode: Mode, trigger: String, packageName: String?, onProgress: (String, Int, Int) -> Unit): Boolean =
        synchronized(scanLock) {
            pruneLocal()
            val targets = packageName?.let { listOf(it) } ?: packages
            var allOk = true
            for (pkg in targets) {
                if (HostBuild.channelOf(pkg) == null) continue
                val token = runSeq.incrementAndGet()
                activeRunToken[pkg] = token
                var finished = false
                try {
                    runOne(mode, trigger, pkg) { done, total -> onProgress(pkg, done, total) }
                    finished = true
                } catch (e: CancellationException) {
                    if (activeRunToken[pkg] == token) {
                        update(pkg) { if (it.phase == Phase.RUNNING) it.copy(phase = Phase.IDLE, message = "扫描已取消") else it }
                    }
                    throw e
                } catch (e: Exception) {
                    allOk = false
                    Log.w(TAG, "adapt failed ($trigger, $pkg)", e)
                    val vc = _statuses.value[pkg]?.versionCode ?: 0L
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    record(pkg, ScanRecord(System.currentTimeMillis(), vc, trigger, ok = false, error = msg))
                    update(pkg) { it.copy(phase = Phase.FAILED, message = "失败：$msg") }
                    finished = true
                } finally {
                    if (!finished && activeRunToken[pkg] == token) {
                        update(pkg) { if (it.phase == Phase.RUNNING) it.copy(phase = Phase.IDLE, message = "") else it }
                    }
                    activeRunToken.remove(pkg, token)
                }
            }
            allOk
        }

    private fun runOne(mode: Mode, trigger: String, pkg: String, onProgress: (Int, Int) -> Unit) {
        val h = host(pkg) ?: run {
            update(pkg) { Status(pkg, message = "没有安装") }
            return
        }
        if (!h.apk.canRead()) error("读不了【宿主】的安装包（${h.apk.path}）")
        val reason = when (mode) {
            Mode.CHECK -> evaluate(h) ?: run {
                refresh(pkg)
                update(pkg) { it.copy(phase = Phase.IDLE) }
                return
            }
            Mode.FORCE, Mode.SELF_CHECK -> trigger
        }
        val build = HostBuild.of(pkg, h.versionCode)
        val bundled = if (mode == Mode.SELF_CHECK) {
            build?.let { readBundled(h.versionCode) } ?: error("这个版本缺少自检所需的内置符号表")
        } else {
            null
        }
        update(pkg) { it.copy(phase = Phase.RUNNING, progress = 0, total = 0, message = "$reason：正在解析…", check = null) }
        val started = System.currentTimeMillis()
        nativeLoader.load("dexkit", classLoader = HostAdapter::class.java.classLoader)
        val digest = digest(h, compute = true) ?: error("读取安装包摘要失败")
        if (h.codeSplits.isNotEmpty()) {
            Log.i(TAG, "scanning ${h.codeSplits.size} code split(s) too: ${h.codeSplits.joinToString { it.name }}")
        }
        val table = RecyclableScan.run(
            tag = "clearstarter-$pkg",
            apks = h.codeFiles,
            dexSha256 = digest,
            config = DexKitConfig(),
            preverifiedDigest = true,
            warn = { msg, e -> Log.w(TAG, msg, e) },
        ) { source ->
            val resolver = if (mode == Mode.SELF_CHECK && build != null) {
                SymbolResolver(source, h.versionCode, pinFor = { it.pins[build.name] }, skip = { build.name in it.absentIn }, log = { Log.i(TAG, it) })
            } else {
                SymbolResolver(source, h.versionCode, log = { Log.i(TAG, it) })
            }
            val resolved = resolver.table(SymbolCatalog.all, onProgress).let { t ->
                val absent = SymbolCatalog.channelAbsentFor(pkg).filter { it in t.missing }
                if (absent.isEmpty() || mode == Mode.SELF_CHECK) t else t.copy(missing = t.missing - absent.toSet(), absent = (t.absent + absent).distinct())
            }
            if (mode == Mode.SELF_CHECK) resolved else resolver.withGuesses(resolved, SymbolCatalog.all) { id -> knownLocations(id) }
        }
        val seconds = (System.currentTimeMillis() - started) / 1000
        Log.i(TAG, "resolved $pkg ${h.versionCode} ($reason): ${table.entries.size} found, ${table.missing.size} missing in ${seconds}s")
        table.missing.forEach { (id, why) -> Log.i(TAG, "missing $id: $why") }
        val total = table.entries.size + table.missing.size
        if (bundled != null) {
            val result = AdaptPolicy.compare(bundled, table, seconds)
            result.different.forEach { Log.w(TAG, "check different $it: bundled=${bundled.entries[it]} local=${table.entries[it]}") }
            record(pkg, ScanRecord(System.currentTimeMillis(), h.versionCode, reason, true, table.entries.size, total, seconds))
            refresh(pkg)
            update(pkg) { it.copy(phase = Phase.DONE, check = result, message = "自检完成：${result.same} 个一致") }
            return
        }
        val stamped = AdaptPolicy.stamp(table, SymbolCatalog.fingerprint, BuildConfig.VERSION_NAME, h.identity, seconds, reason)
            .copy(packageName = pkg, dexSha256 = digest)
        val text = stamped.toJson()
        AtomicFiles.writeText(localTable(pkg, h.versionCode), text, fsync = true)
        val pushed = publish(h, stamped)
        record(pkg, ScanRecord(System.currentTimeMillis(), h.versionCode, reason, true, table.entries.size, total, seconds))
        refresh(pkg)
        val lost = affectedFeatures(table.missing.keys)
        update(pkg) {
            it.copy(
                phase = Phase.DONE,
                message = "找到 ${table.entries.size} / $total 处，用时 $seconds 秒" +
                    (if (lost.isNotEmpty()) "；暂不可用：${lost.joinToString("、")}" else "") +
                    if (pushed) "。【宿主】开着时会自动启用，没开的下次打开生效" else "。模块服务没连上，在 LSPosed 管理器里确认模块已启用后再试",
            )
        }
    }

    /** 符号在各内置版本里的位置（分级回退的候选）。 */
    private val knownTables by lazy { HostBuild.entries.mapNotNull { readBundled(it.versionCode) } }

    private fun knownLocations(id: String): List<Resolved> = knownTables.mapNotNull { it.entries[id] }

    private fun record(pkg: String, r: ScanRecord) {
        tryMaintenance("保存扫描记录失败") {
            AtomicFiles.writeText(lastScanFile(pkg), json.encodeToString(ScanRecord.serializer(), r), fsync = true)
        }
    }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            if (!ModuleApp.awaitReady()) return Result.retry()
            val adapter = ModuleApp.instance.hostAdapter
            if (inputData.getBoolean(KEY_DISPATCH, false)) {
                adapter.check(inputData.getString(KEY_TRIGGER) ?: "定时检查")
                return Result.success()
            }
            val mode = parseMode(inputData.getString(KEY_MODE))
            val trigger = inputData.getString(KEY_TRIGGER).orEmpty()
            val pkg = inputData.getString(KEY_PACKAGE)
            return try {
                if (mode != Mode.CHECK) ForegroundCompat.promote(this@Worker, info(0, 0), "适配扫描")
                var foreground = mode != Mode.CHECK
                val ok = adapter.run(mode, trigger, pkg) { p, done, total ->
                    if (isStopped) throw CancellationException("扫描已取消")
                    if (!foreground) {
                        foreground = true
                        ForegroundCompat.promoteAsync(this@Worker, info(done, total), "适配扫描")
                    }
                    adapter.update(p) { it.copy(progress = done, total = total, message = "正在解析 $done / $total") }
                    if (done % 40 == 0) ForegroundCompat.promoteAsync(this@Worker, info(done, total), "适配扫描")
                }
                if (ok) Result.success() else Result.failure()
            } catch (e: CancellationException) {
                if (pkg != null) {
                    adapter.update(pkg) { if (it.phase == Phase.RUNNING) it.copy(phase = Phase.IDLE, message = "扫描已取消") else it }
                }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "adapt worker failed ($trigger)", e)
                if (pkg != null) {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    adapter.record(pkg, ScanRecord(System.currentTimeMillis(), adapter._statuses.value[pkg]?.versionCode ?: 0, trigger, false, error = msg))
                    adapter.update(pkg) { it.copy(phase = Phase.FAILED, message = "失败：$msg") }
                }
                Result.failure()
            }
        }

        private fun parseMode(raw: String?): Mode = try {
            if (raw.isNullOrBlank()) Mode.CHECK else Mode.valueOf(raw)
        } catch (_: IllegalArgumentException) {
            Mode.CHECK
        }

        override suspend fun getForegroundInfo(): ForegroundInfo = info(0, 0)

        @android.annotation.SuppressLint("InlinedApi")
        private fun info(done: Int, total: Int): ForegroundInfo {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "适配进度", NotificationManager.IMPORTANCE_LOW))
            val n = Notification.Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("正在适配这个版本的【宿主】")
                .setContentText(if (total > 0) "解析 $done / $total" else "正在读取【宿主】安装包…")
                .setProgress(total.coerceAtLeast(1), done, total == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            return ForegroundInfo(NOTICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }
    }

    /** 模块（本 App）更新后系统发 MY_PACKAGE_REPLACED：唤醒 App，检查一次（查询变了时本机表要重扫）。 */
    class UpdateReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && ModuleApp.awaitReady(2_000L)) {
                ModuleApp.instance.hostAdapter.check("模块更新")
            }
        }
    }

    companion object {
        /** 本机表除了装着的版本，再多留最近生成的几个。 */
        private const val KEEP_RECENT = 3
        private val SHA256_REGEX = Regex("[0-9a-f]{64}")

        private const val TAG = "ClearAdapt"
        private const val WORK = "host-adapt"
        private const val PERIODIC = "host-adapt-periodic"
        private const val KEY_MODE = "mode"
        private const val KEY_TRIGGER = "trigger"
        private const val KEY_PACKAGE = "package"
        private const val KEY_DISPATCH = "dispatch"
        private const val CHANNEL = "adapt"
        private const val NOTICE_ID = 1031
        val DEXKIT_VERSION: String = BuildConfig.DEXKIT_VERSION

        /** [apk] 里有没有 classes*.dex（委托 DexAdapt v0.18.0 [ApkLiteInspector.hasDex]）。 */
        fun hasDex(apk: File): Boolean = ApkLiteInspector.hasDex(apk)
    }
}
