package io.github.clearkit.starter.hook.runtime

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.widget.Toast
import io.github.clearkit.starter.model.adapt.AdaptProgress
import io.github.clearkit.starter.model.adapt.AdaptReport
import io.github.clearkit.starter.model.bridge.Bridge
import io.github.clearkit.starter.model.bridge.FeatureStatus
import io.github.clearkit.starter.model.bridge.FeatureStatus.State
import io.github.clearkit.starter.model.bridge.RuntimeStatus
import io.github.clearkit.starter.model.bridge.SettingsSnapshot
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.SETTINGS_GROUP
import io.github.clearkit.starter.model.settings.Settings
import io.github.clearkit.starter.symbols.SymbolCatalog
import io.github.libxposed.api.XposedInterface
import io.github.wzgrx.dexadapt.SymbolTable
import io.github.wzgrx.dexadapt.android.FileContractStore
import io.github.wzgrx.dexadapt.hooks.ActiveHookStack
import io.github.wzgrx.dexadapt.hooks.BlackBoxFlightRecorder
import io.github.wzgrx.dexadapt.hooks.BootGuard
import io.github.wzgrx.dexadapt.hooks.BootMode
import io.github.wzgrx.dexadapt.io.AtomicFiles
import io.github.wzgrx.dexadapt.runtime.AdaptPolicy
import io.github.wzgrx.dexadapt.runtime.ContractMonitor
import java.io.File
import java.lang.reflect.Executable
import java.nio.file.Files
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 在【宿主】主进程里运行全部功能，每个进程一个实例。
 * 底层收口至 DexAdapt v0.18.0 的 [FileContractStore]、[ActiveHookStack]、[BootGuard]、[BlackBoxFlightRecorder]、
 * [HostVersion] 与 [AtomicFiles]。
 */
class FeatureRuntime(
    private val xposed: XposedInterface,
    private val features: List<Feature>,
    override val hostClassLoader: ClassLoader,
    private val dataDir: File,
    private val hostPackage: String,
    private val hostVersionCode: Long?,
    private val hostVersionName: String,
    private val moduleVersion: String,
    /** 宿主安装包身份；本机表必须是对着它生成的（同版本号换了灰度包 / 正式包时旧表不能用）。读不到时不核对。 */
    private val hostApkIdentity: String? = null,
) : RuntimeContext {
    private val hostChannel: String = ConfigScope.clientOf(hostPackage)

    init {
        HostSettings.client = hostChannel
    }

    override val settings = HostSettings(
        try {
            xposed.getRemotePreferences(SETTINGS_GROUP)
        } catch (e: Exception) {
            ModuleLog.e("remote settings unavailable", e)
            null
        },
    )

    /** 免 Root 加载（LSPatch / NPatch）时设置的缓存：上次从 App 拉到的快照，下次启动先用它。只在没有远程设置时读写。 */
    private val settingsCache = File(dataDir, "files/module/settings_cache.json")

    init {
        if (!settings.remote) {
            try {
                if (settingsCache.isFile) {
                    val map = Bridge.json.decodeFromString(SettingsSnapshot.serializer(), settingsCache.readText(Charsets.UTF_8)).toMap()
                    settings.replace(map)
                }
                ModuleLog.i("no remote settings (patched app?): ${if (settings.readable) "using cached settings" else "waiting for the app"}")
            } catch (e: Exception) {
                ModuleLog.w("读取设置缓存失败", e)
            }
        }
    }

    private val choice = hostVersionCode?.let { vc ->
        AdaptPolicy.choose(
            HostSymbols.loadRemote(xposed, vc, hostPackage, hostChannel) ?: cachedTable(vc),
            HostSymbols.loadTable(vc),
            SymbolCatalog.fingerprint,
            hostApkIdentity,
        )
    }

    override val symbols = HostSymbols(choice?.table, hostClassLoader).also {
        choice?.table?.let { t ->
            val what = if (choice.source == AdaptPolicy.Source.BUNDLED) "bundled" else "locally adapted (${choice.source.name.lowercase()})"
            ModuleLog.i("using $what symbol table for ${t.versionCode}: ${t.entries.size} found, ${t.missing.size} missing")
        }
    }

    private val activeHookStack = ActiveHookStack()
    private val flightRecorder = BlackBoxFlightRecorder(File(dataDir, "files/module/blackbox"), hostPackage).also {
        it.rotateSessionOnBoot()
    }
    private val bootGuard = BootGuard(File(dataDir, "files/module/boot_guard"), hostPackage, hostVersionCode ?: 0L)
    private val contractStore = FileContractStore(File(dataDir, "files/module/contracts"))

    @Volatile
    private var bootGuardSafeMode = false

    /** 这个渠道本来就没有的符号：找不到不算缺失，用到它们的功能算“不支持”而不是“用不了”。 */
    private val channelAbsent: Set<String> = SymbolCatalog.channelAbsentFor(hostPackage)

    private fun expectedAbsent(): Set<String> = channelAbsent + symbols.table?.absent.orEmpty()

    /** 需要 App 本机适配：没有可用的表，或只有模块更新前生成的本机表。热适配换表后按新表重新判断。 */
    private val needsAdaptation: Boolean
        get() = symbols.table.let { t -> t == null || (t.generator.isNotEmpty() && !fresh(t)) }

    private fun fresh(t: SymbolTable): Boolean =
        AdaptPolicy.choose(t, null, SymbolCatalog.fingerprint, hostApkIdentity).source == AdaptPolicy.Source.LOCAL

    /**
     * 观察模式（DexAdapt 的 [ContractMonitor] + [FileContractStore]）：本机适配出的表没在电脑上验证过，
     * 带契约的 Hook 点先只记录调用，满足契约后才放开；内置表直接用（null）。
     */
    @Volatile
    private var contracts: ContractMonitor? = choice?.takeIf { it.observe }?.table?.let(::monitorFor)

    private fun monitorFor(table: SymbolTable): ContractMonitor? {
        if (SymbolCatalog.catalog.contracts.isEmpty()) return null
        return ContractMonitor(SymbolCatalog.catalog.contracts, ContractMonitor.key(table), symbols::classOf, contractStore) { ModuleLog.i(it) }
            .also { ModuleLog.i("observing ${SymbolCatalog.catalog.contracts.size} contracted hook points on this locally adapted table") }
    }

    private val crashGuard = CrashGuard(File(dataDir, "files/module/crash_guard.json"), activeHookStack, flightRecorder) {
        features.associate { it.javaClass.name to it.id }
    }
    private val entries = features.associateWith { FeatureEntry(it) }

    /** 功能被自动停用（熔断、崩溃保护）时在【宿主】里提醒一次。 */
    private val stopNotices = FeatureStopNotices(File(dataDir, "files/module/stop_notices.txt"))
    private val main = Handler(Looper.getMainLooper())
    private val runtimeHandles = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    override var application: Application? = null
        private set
    private val appCallbacks = CopyOnWriteArrayList<(Application) -> Unit>()

    @Volatile
    private var adaptingThisRun = false
    private val adaptingInFlight = AtomicBoolean(false)

    @Volatile
    private var refreshNeeded = false
    private val lastPull = AtomicLong(0L)
    private val startedAt = System.currentTimeMillis()
    private val reportTask = Runnable { report() }

    fun start() {
        ModuleLog.verbose = settings[Settings.Module.verboseLog]
        if (settings.readable) {
            crashGuard.syncResetToken(settings[Settings.Module.crashResetToken])
        }
        crashGuard.install()
        val bootMode = bootGuard.selectBootMode(manualSafeMode = settings.safeMode, masterEnabled = settings.masterEnabled)
        bootGuardSafeMode = bootMode == BootMode.BOOT_GUARD_TRIPPED
        if (bootGuardSafeMode) {
            ModuleLog.w("boot guard tripped: starting in conservative safe mode for this launch")
        }
        hookApplicationCreate()
        runtimeHandles += HostActivities.onResumed {
            bootGuard.markHealthy()
            pullSettings()
        }
        if (!settings.remote) whenApplication { pullSettings() }
        if (!settings.readable) ModuleLog.e("settings unreadable: every feature stays off this launch")
        if (needsAdaptation && hostVersionCode != null && settings.readable && settings.masterEnabled) {
            earlyAdaptation(hostVersionCode)
        }
        if (settings.readable && settings.masterEnabled) {
            entries.values.forEach { it.tryInstall(FeatureInstall.Trigger.START) }
        }
        runtimeHandles += HostActivities.onResumed { stopNotices.flush(it) }
        entries.values.filter { it.state == State.CRASH_DISABLED }.forEach { e ->
            crashGuard.blocked(e.feature.id)?.let { stopNotices.crashDisabled(e.feature.id, e.feature.title, it.lastAt) }
        }
        runtimeHandles += settings.watch { onSettingsChanged() }
        if (needsAdaptation && hostVersionCode != null) {
            whenApplication { app -> requestAdaptation(app, hostVersionCode) }
        } else if (hostVersionCode != null && settings[Settings.Module.adaptCard]) {
            whenApplication { app -> verifyOnce(app, hostVersionCode) }
        }
        current = this
        flightRecorder.record(
            level = BlackBoxFlightRecorder.Level.INFO,
            category = "started",
            featureId = "runtime",
            symbolId = "",
            message = "runtime started",
            detail = "v=$hostVersionName($hostVersionCode) adapted=${symbols.supported}",
        )
        ModuleLog.i("runtime started: " + entries.values.groupingBy { it.state }.eachCount())
    }

    /** 启动失败时回滚已注册的钩子和监听器，不残留半初始化状态。 */
    fun rollbackStart() {
        if (current === this) current = null
        main.removeCallbacks(reportTask)
        appCallbacks.clear()
        entries.values.forEach { it.uninstall() }
        val handles = runtimeHandles.toList()
        runtimeHandles.clear()
        InstallRecorder.rollback(handles)
    }

    private fun requestAdaptation(app: Application, versionCode: Long) {
        if (!adaptingInFlight.compareAndSet(false, true)) return
        adaptingThisRun = true
        if (settings[Settings.Module.adaptCard]) {
            main.postDelayed({ AdaptationEvents.listener?.onAdapting(hostVersionName) }, 1200)
        }
        main.postDelayed({
            BridgeClient.post(app, Bridge.METHOD_HOST_ADAPT, arg = "$hostPackage:$versionCode") { reply ->
                ModuleLog.i("adaptation requested for $versionCode: ${reply?.getString(Bridge.KEY_JSON) ?: "app unreachable"}")
            }
            Thread({
                try {
                    waitForAdaptation(app, versionCode)
                } finally {
                    adaptingInFlight.set(false)
                }
            }, "ck-adapt-wait").apply { isDaemon = true }.start()
        }, 600)
    }

    private fun verifyOnce(app: Application, versionCode: Long) {
        val flag = verifiedFlag(app, versionCode)
        if (flag.exists()) return
        val all = SymbolCatalog.all
        if (all.isEmpty()) return
        var index = 0
        fun step() {
            val end = minOf(index + 8, all.size)
            while (index < end) {
                try {
                    symbols.available(all[index])
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 单个符号解析失败时继续检查后面的符号。
                } catch (_: LinkageError) {
                    // 宿主类链接缺失时继续检查后面的符号。
                }
                index++
            }
            if (index < all.size) {
                main.postDelayed(::step, 30)
                return
            }
            flag.writeFlag()
            val report = adaptReport()
            ModuleLog.i("verified ${report.found} / ${report.total} symbols; ${report.unavailable.size} features unavailable")
            if (report.tier != AdaptReport.Tier.OK) {
                AdaptationEvents.listener?.onResult(report, settings[Settings.Module.adaptCard])
            }
        }
        main.postDelayed(::step, 2500)
    }

    private fun File.writeFlag(value: String = "1") {
        try {
            AtomicFiles.writeText(this, value, fsync = true)
        } catch (e: Exception) {
            ModuleLog.w("保存适配标记失败", e)
        }
    }

    private fun verifiedFlag(app: Application, versionCode: Long) =
        File(app.filesDir, "module/adapt_verified_" + "${moduleVersion}_$versionCode".replace(Regex("[^A-Za-z0-9._-]"), "_"))

    private fun waitForAdaptation(app: Application, versionCode: Long) {
        val deadline = SystemClock.elapsedRealtime() + ADAPT_WAIT_MS
        val card = settings[Settings.Module.adaptCard]
        var tick = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                Thread.sleep(if (card) 500 else 1500)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
            if (card) adaptProgress(app)?.let { p -> main.post { AdaptationEvents.listener?.onProgress(p.done, p.total) } }
            if (card && ++tick % 3 != 0) continue
            val t = HostSymbols.loadRemote(xposed, versionCode, hostPackage, hostChannel)
                ?: if (!settings.remote) fetchTable(app, versionCode) else null
            if (t == null || !fresh(t) || t == symbols.table) continue
            main.post {
                val report = applyHotTable(t)
                verifiedFlag(app, versionCode).writeFlag()
                scheduleReport()
                val listener = AdaptationEvents.listener
                if (listener != null) listener.onResult(report, card)
                else toast(app, "【模块】已自动适配【宿主】 $hostVersionName，${report.active} 项已生效")
            }
            return
        }
        ModuleLog.w("adaptation for $versionCode did not finish in time")
        val detail = timeoutDetail()
        main.post { AdaptationEvents.listener?.onTimeout(hostVersionName, detail) }
    }

    private fun timeoutDetail(): String {
        val on = entries.values.filter { it.feature.isOn(settings) }
        val active = on.count { it.installed }
        val paused = on.size - active
        val why = if (Process.myUid() / 100_000 != 0) "这是分身 / 工作资料里的【宿主】，要在同一个空间里装【模块】才能适配"
        else "【模块】没能在后台启动（可能被省电或自启动限制拦住了）"
        return "$why。现在 $active 项照常生效，$paused 项等适配好后生效。"
    }

    /**
     * 新版本第一次打开时先在后台线程请求并等待（主线程严格不超过 [EARLY_WAIT_MS]）：
     * 全部 IPC 与远程文件读取都在后台线程完成，超时立即放行冷启动并交由后续热适配。
     */
    private fun earlyAdaptation(versionCode: Long) {
        val flag = File(dataDir, "files/module/adapt_early_${hostChannel}_$versionCode")
        val tries = try {
            if (flag.isFile) flag.readText(Charsets.UTF_8).trim().toIntOrNull() ?: 0 else 0
        } catch (_: Exception) {
            0
        }
        if (tries >= 2) return
        flag.writeFlag("${tries + 1}")
        val context = HostVersion.ownContext(hostPackage) ?: return
        val started = SystemClock.elapsedRealtime()
        val readyTable = AtomicReference<SymbolTable?>()
        val done = CountDownLatch(1)
        val worker = Thread({
            try {
                val reply = try {
                    BridgeClient.callDirect(context, Bridge.METHOD_HOST_ADAPT, arg = "$hostPackage:$versionCode")
                } catch (_: Exception) {
                    null
                }
                val ok = reply?.getBoolean(Bridge.KEY_OK, false) == true
                ModuleLog.i("early adaptation requested for $versionCode: ${if (ok) "accepted" else "app unreachable"} after ${SystemClock.elapsedRealtime() - started} ms")
                if (!ok) return@Thread
                val deadline = started + EARLY_WAIT_MS
                while (SystemClock.elapsedRealtime() < deadline && !Thread.currentThread().isInterrupted) {
                    val t = HostSymbols.loadRemote(xposed, versionCode, hostPackage, hostChannel)
                        ?: if (!settings.remote) fetchTable(context, versionCode, direct = true) else null
                    if (t != null && fresh(t)) {
                        readyTable.set(t)
                        return@Thread
                    }
                    val remaining = deadline - SystemClock.elapsedRealtime()
                    if (remaining <= 0L) break
                    try {
                        Thread.sleep(minOf(150L, remaining))
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@Thread
                    }
                }
            } finally {
                done.countDown()
            }
        }, "ck-adapt-early").apply { isDaemon = true }
        worker.start()
        try {
            val finished = done.await(EARLY_WAIT_MS, TimeUnit.MILLISECONDS)
            if (!finished) worker.interrupt()
        } catch (_: InterruptedException) {
            worker.interrupt()
            Thread.currentThread().interrupt()
        }
        val t = readyTable.get()
        if (t != null) {
            symbols.replace(t)
            contracts = monitorFor(t)
            ModuleLog.i("early adaptation: table for $versionCode ready after ${SystemClock.elapsedRealtime() - started} ms (${t.entries.size} found, ${t.missing.size} missing)")
            try {
                Files.deleteIfExists(flag.toPath())
            } catch (e: Exception) {
                ModuleLog.w("清理适配标记失败", e)
            }
        } else {
            ModuleLog.i("early adaptation: no table for $versionCode within $EARLY_WAIT_MS ms; continuing with hot adaptation")
        }
    }

    /** 免 Root 加载：经桥接问 App 要这一版的本机表，原子缓存到宿主目录；缓存失败不影响返回已解析的表。 */
    private fun fetchTable(context: Context, versionCode: Long, direct: Boolean = false): SymbolTable? {
        val arg = "$hostPackage:$versionCode"
        val json = try {
            val reply = if (direct) BridgeClient.callDirect(context, Bridge.METHOD_SYMBOL_TABLE, arg = arg)
            else BridgeClient.call(context, Bridge.METHOD_SYMBOL_TABLE, arg = arg)
            reply?.getString(Bridge.KEY_JSON)
        } catch (e: Exception) {
            ModuleLog.w("table $versionCode not fetched from the app", e)
            null
        } ?: return null

        val table = try {
            SymbolTable.fromJson(json).takeIf {
                it.versionCode == versionCode && (it.packageName.isEmpty() || it.packageName == hostPackage)
            }
        } catch (e: Exception) {
            ModuleLog.w("table $versionCode payload invalid", e)
            null
        } ?: return null

        try {
            AtomicFiles.writeText(tableCacheFile(versionCode), json, fsync = true)
        } catch (e: Exception) {
            ModuleLog.w("保存符号表缓存失败", e)
        }
        return table
    }

    private fun tableCacheFile(versionCode: Long): File =
        File(dataDir, "files/module/symbols/${hostChannel}_$versionCode.json")

    /** 免 Root 时上次从 App 取来的表（兼容旧未分渠道文件名）。 */
    private fun cachedTable(versionCode: Long): SymbolTable? {
        val candidates = listOf(
            tableCacheFile(versionCode),
            File(dataDir, "files/module/symbols/$versionCode.json"),
        )
        for (file in candidates) {
            if (!file.isFile) continue
            val table = try {
                SymbolTable.fromJson(file.readText(Charsets.UTF_8)).takeIf {
                    it.versionCode == versionCode && (it.packageName.isEmpty() || it.packageName == hostPackage)
                }
            } catch (_: Exception) {
                null
            }
            if (table != null) return table
        }
        return null
    }

    private fun applyHotTable(t: SymbolTable): AdaptReport {
        symbols.replace(t)
        contracts = monitorFor(t)
        val late = LinkedHashSet<Feature>()
        if (settings.readable && settings.masterEnabled) {
            entries.values.filter { it.installed && it.missesNowFound() }.forEach { e ->
                if (e.reinstall()) late += e.feature
            }
            val before = entries.values.filter { it.installed }.map { it.feature }.toSet()
            entries.values.forEach { it.tryInstall(FeatureInstall.Trigger.SYMBOLS) }
            late += entries.values.filter { it.installed && it.feature !in before }.map { it.feature }
        }
        entries.values.forEach { e ->
            if (e.installed && e.feature.startupOnly && (e.feature in late || e.feature.dependsOn in late)) {
                e.restartPending = true
            }
        }
        refreshNeeded = late.any { f -> entries.values.any { it.feature.dependsOn === f } }
        val report = adaptReport()
        ModuleLog.i(
            "hot adaptation: table for ${t.versionCode} applied, ${late.size} features (re)installed: ${late.joinToString { it.id }}; " +
                "restart needed for ${report.restart.size}, unavailable ${report.unavailable.size}",
        )
        return report
    }

    /** 这次运行的适配报告（卡片、启动提示、App 都用它）。 */
    fun adaptReport(): AdaptReport {
        val t = symbols.table
        val expected = expectedAbsent()
        val total = t?.let { it.entries.size + it.missing.keys.count { id -> id !in expected } } ?: SymbolCatalog.all.count { it.id !in expected }
        val statuses = entries.values.map { it to it.status() }
        val unavailable = statuses.mapNotNull { (e, st) -> e.issue(st)?.let { AdaptReport.Issue(e.feature.title, it) } }
        return AdaptReport(
            hostVersionName = hostVersionName,
            found = t?.entries?.size ?: 0,
            total = total,
            active = statuses.count { it.second.state == State.ACTIVE },
            restart = statuses.filter { it.second.state == State.RESTART_PENDING }.map { it.first.feature.title },
            unavailable = unavailable,
            observing = statuses.count { it.second.state == State.OBSERVING },
            local = t?.generator?.isNotEmpty() == true,
            refreshNeeded = refreshNeeded,
        )
    }

    /** 卡片上的“重试”：再请 App 适配一次、再等（自带并发去重）。 */
    fun retryAdaptation() {
        val app = application ?: return
        val vc = hostVersionCode ?: return
        if (!needsAdaptation) return
        requestAdaptation(app, vc)
    }

    /** 重开后生效的功能还有几项（“稍后”收成的小胶囊上的数字）。 */
    val restartPendingCount: Int get() = entries.values.count { it.restartPending && it.installed && it.feature.isOn(settings) }

    fun consumeFirstForVersion(): Boolean {
        if (adaptingThisRun) return false
        val app = application ?: return false
        val vc = hostVersionCode ?: return false
        val flag = File(app.filesDir, "module/announced_" + "${moduleVersion}_$vc".replace(Regex("[^A-Za-z0-9._-]"), "_"))
        if (flag.exists()) return false
        flag.writeFlag()
        return true
    }

    private fun adaptProgress(app: Application): AdaptProgress? = try {
        val reply = BridgeClient.call(app, Bridge.METHOD_HOST_ADAPT_STATUS, null, null)
        if (reply == null || !reply.getBoolean(Bridge.KEY_OK, false)) null
        else reply.getString(Bridge.KEY_JSON)?.let { Bridge.json.decodeFromString(AdaptProgress.serializer(), it) }
    } catch (_: Exception) {
        null
    }

    private fun toast(app: Application, text: String) {
        try {
            Toast.makeText(app, text, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            // 页面已退出时略过提示。
        }
    }

    private fun onSettingsChanged() {
        ModuleLog.verbose = settings[Settings.Module.verboseLog]
        if (settings.readable && crashGuard.syncResetToken(settings[Settings.Module.crashResetToken])) {
            ModuleLog.i("crash records cleared from the app")
        }
        if (settings.readable && settings.masterEnabled) {
            entries.values.forEach { it.tryInstall(FeatureInstall.Trigger.SETTINGS) }
        }
        scheduleReport()
    }

    // ---- Application ----

    private fun hookApplicationCreate() {
        val target = Instrumentation::class.java.getDeclaredMethod("callApplicationOnCreate", Application::class.java)
        val handle = xposed.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
            val result = chain.proceed()
            val app = chain.getArg(0) as? Application
            if (application == null && app != null) {
                application = app
                HostActivities.install(app)
                bootGuard.markHealthy()
                for (cb in appCallbacks) {
                    try {
                        cb(app)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ModuleLog.e("应用回调失败", e)
                    }
                }
                appCallbacks.clear()
                scheduleReport()
            }
            result
        }
        runtimeHandles += handle::unhook
    }

    private fun pullSettings() {
        val app = application ?: return
        val now = SystemClock.elapsedRealtime()
        val prev = lastPull.get()
        if (now - prev < 2000 || !lastPull.compareAndSet(prev, now)) return
        BridgeClient.post(app, Bridge.METHOD_SETTINGS) { reply ->
            val json = reply?.getString(Bridge.KEY_JSON) ?: return@post
            val values = try {
                Bridge.json.decodeFromString(SettingsSnapshot.serializer(), json).toMap()
            } catch (e: Exception) {
                ModuleLog.w("读取设置快照失败", e)
                return@post
            }
            main.post { settings.replace(values) }
            if (!settings.remote) {
                try {
                    AtomicFiles.writeText(settingsCache, json, fsync = true)
                } catch (e: Exception) {
                    ModuleLog.w("保存设置缓存失败", e)
                }
            }
        }
    }

    override fun whenApplication(block: (Application) -> Unit) {
        application?.let { block(it); return }
        appCallbacks += block
        InstallRecorder.record { appCallbacks.remove(block) }
    }

    // ---- Status ----

    private fun scheduleReport() {
        main.removeCallbacks(reportTask)
        main.postDelayed(reportTask, 1500)
    }

    private fun report() {
        val app = application ?: return
        val status = status()
        BridgeClient.post(app, Bridge.METHOD_STATUS, Bridge.json.encodeToString(RuntimeStatus.serializer(), status)) { reply ->
            if (reply == null) ModuleLog.d("status not delivered (app unreachable)")
        }
    }

    fun status() = RuntimeStatus(
        moduleVersion = moduleVersion,
        hostPackage = hostPackage,
        hostVersionCode = hostVersionCode ?: 0,
        hostVersionName = hostVersionName,
        adapted = symbols.supported,
        safeMode = settings.safeMode || bootGuardSafeMode,
        masterEnabled = settings.masterEnabled,
        features = entries.values.map(FeatureEntry::status),
        reportedAt = System.currentTimeMillis(),
        startedAt = startedAt,
        remoteSettings = settings.remote,
        report = try {
            adaptReport()
        } catch (_: Exception) {
            null
        },
    )

    /** 受设置键 [key] 控制的功能 id（设置说明里列出“对应的功能”）。 */
    fun featuresControlledBy(key: String): List<String> =
        features.filter { f -> f.switches.any { it.key == key } || f.listSwitches.any { it.key == key } }.map { it.id }

    val versionName: String get() = hostVersionName
    val moduleVersionName: String get() = moduleVersion

    companion object {
        private const val ADAPT_WAIT_MS = 150_000L
        private const val EARLY_WAIT_MS = 3_000L

        /** 本进程的运行时（【宿主】内设置浮层读功能状态用）。 */
        @Volatile
        var current: FeatureRuntime? = null
            private set
    }

    // ---- Features ----

    private inner class FeatureEntry(override val feature: Feature) : FeatureScope {
        private val lifecycle = FeatureInstall()
        val installed: Boolean get() = lifecycle.installed
        val state: State get() = lifecycle.state
        val circuit = Circuit()

        @Volatile
        var restartPending = false

        /** 本次安装成功的带契约符号集合（安装失败或卸载时不会残留旧 ID）。 */
        private val contracted = CopyOnWriteArraySet<String>()
        private val pendingContracted = ThreadLocal<MutableSet<String>?>()

        fun missesNowFound(): Boolean {
            val expected = expectedAbsent()
            return lifecycle.misses.any { id -> id !in expected && SymbolCatalog.all.firstOrNull { it.id == id }?.let { s -> symbols.problem(s) == null } == true }
        }

        fun uninstall() {
            contracted.clear()
            lifecycle.uninstall()
        }

        fun reinstall(): Boolean {
            uninstall()
            tryInstall(FeatureInstall.Trigger.SYMBOLS)
            return installed
        }

        fun issue(st: FeatureStatus): String? {
            if (!feature.isOn(settings) || !runtimeEnabled) return null
            return when (st.state) {
                State.UNAVAILABLE -> if (lifecycle.expected || (installed && violation == null)) null
                else if (violation != null) "这一版的调用方式变了，已自动停用"
                else "这一版找不到它要用的地方"
                State.FAILED -> if (circuit.open) "反复出错，这次运行里已自动停用" else "装不上（${lifecycle.detail?.substringBefore(':')?.take(40) ?: "未知原因"}）"
                State.CRASH_DISABLED -> "上次导致【宿主】崩溃，已自动停用"
                State.ACTIVE, State.OBSERVING -> {
                    val expected = expectedAbsent()
                    val missing = lifecycle.misses.count { id -> id !in expected && SymbolCatalog.all.firstOrNull { it.id == id }?.let { s -> symbols.problem(s) != null } == true }
                    if (missing > 0) "部分效果没有：这一版找不到 $missing 处" else null
                }
                else -> null
            }
        }

        override val settings: HostSettings get() = this@FeatureRuntime.settings
        override val symbols: HostSymbols get() = this@FeatureRuntime.symbols
        override val hostClassLoader: ClassLoader get() = this@FeatureRuntime.hostClassLoader

        private val maintenanceOff: Boolean get() = feature.id in settings[Settings.Module.disabledFeatures]
        private val effectiveSafeMode: Boolean get() = settings.safeMode || bootGuardSafeMode

        /** 统一运行许可判断：受主开关、安全模式与维护停用三者共同约束。 */
        private val runtimeEnabled: Boolean
            get() = settings.masterEnabled && (!effectiveSafeMode || feature.keepInSafeMode) && !maintenanceOff

        override val active: Boolean
            get() = installed && !circuit.open && runtimeEnabled && feature.isOn(settings) && !heldByContract

        private fun verdicts(): List<Pair<String, ContractMonitor.Verdict>> =
            contracts?.let { m -> contracted.map { it to m.verdict(it) } }.orEmpty()

        private val violation: String?
            get() = contracts?.let { m -> verdicts().firstOrNull { it.second == ContractMonitor.Verdict.VIOLATED }?.let { (id, _) -> "$id 契约不符：${m.reason(id)}" } }

        private val heldByContract: Boolean get() = verdicts().any { it.second != ContractMonitor.Verdict.PASSED }

        fun status(): FeatureStatus {
            val bad = violation
            if (!settings.masterEnabled) return FeatureStatus(feature.id, feature.title, State.OFF, "模块主开关关着")
            if (maintenanceOff) return FeatureStatus(feature.id, feature.title, State.OFF, "维护模式里停用")
            if (effectiveSafeMode && !feature.keepInSafeMode) return FeatureStatus(feature.id, feature.title, State.SAFE_MODE_OFF, "安全模式下暂停")
            val shown = when {
                installed && circuit.open -> State.FAILED
                installed && bad != null -> State.UNAVAILABLE
                installed && !feature.isOn(settings) -> State.OFF
                installed && heldByContract -> State.OBSERVING
                installed && restartPending -> State.RESTART_PENDING
                installed -> State.ACTIVE
                else -> state
            }
            val why = when (shown) {
                State.FAILED -> if (circuit.open) circuit.lastError?.let { "${it.javaClass.simpleName}: ${it.message}" } else lifecycle.detail
                State.UNAVAILABLE -> bad ?: lifecycle.detail
                State.OBSERVING -> verdicts().let { v -> "新版本先观察：${v.count { it.second == ContractMonitor.Verdict.PASSED }} / ${v.size} 个 Hook 点已验证" }
                State.RESTART_PENDING -> "启动时还没有适配好，重开【宿主】后生效"
                else -> lifecycle.detail
            }
            return FeatureStatus(feature.id, feature.title, shown, why)
        }

        private fun observe(chain: XposedInterface.Chain, id: String?): Any? {
            val m = contracts ?: return NOT_OBSERVED
            if (id == null || id !in contracted) return NOT_OBSERVED
            return when (m.verdict(id)) {
                ContractMonitor.Verdict.PASSED -> NOT_OBSERVED
                ContractMonitor.Verdict.VIOLATED -> chain.proceed()
                ContractMonitor.Verdict.OBSERVING -> {
                    val result = chain.proceed()
                    val now = m.record(id, chain.thisObject, chain.args, result, Looper.myLooper() == Looper.getMainLooper())
                    if (now != ContractMonitor.Verdict.OBSERVING) {
                        if (now == ContractMonitor.Verdict.VIOLATED) ModuleLog.w("feature ${feature.id}: $id 契约不符（${m.reason(id)}），本版本不启用")
                        else if (!heldByContract) ModuleLog.i("feature ${feature.id}: all contracted hook points verified, now active")
                        scheduleReport()
                    }
                    result
                }
            }
        }

        private fun contractedId(target: Executable): String? =
            symbols.idOf(target)?.takeIf { it in SymbolCatalog.catalog.contracts }?.also { id ->
                pendingContracted.get()?.add(id) ?: contracted.add(id)
            }

        private val conditions = object : FeatureInstall.Conditions {
            override val pausedBySafeMode get() = effectiveSafeMode && !feature.keepInSafeMode
            override val on get() = settings.masterEnabled && feature.isOn(settings) && !maintenanceOff
            override fun crashBlocked() = crashGuard.blocked(feature.id)?.takeIf { settings[Settings.Module.autoDisableCrashing] }?.message
            override fun missing() = feature.requires.firstNotNullOfOrNull { s -> symbols.problem(s)?.let { "${s.id}: $it" } }
            override fun missingIsExpected(): Boolean {
                val expected = expectedAbsent()
                return feature.requires.filter { symbols.problem(it) != null }.let { it.isNotEmpty() && it.all { s -> s.id in expected } }
            }
        }

        fun tryInstall(trigger: FeatureInstall.Trigger) {
            val roundContracts = LinkedHashSet<String>()
            val ok = lifecycle.attempt(
                trigger = trigger,
                conditions = conditions,
                install = {
                    val prev = pendingContracted.get()
                    pendingContracted.set(roundContracts)
                    try {
                        with(feature) { install() }
                    } finally {
                        if (prev == null) pendingContracted.remove() else pendingContracted.set(prev)
                    }
                },
            ) { t ->
                ModuleLog.e("feature ${feature.id} failed to install; hooks registered so far were removed", t)
            }
            if (ok) {
                contracted.clear()
                contracted.addAll(roundContracts)
                ModuleLog.i("feature ${feature.id} installed")
            }
        }

        override fun hook(target: Executable, body: (HookCall) -> Any?) {
            val id = contractedId(target)
            val handle = xposed.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val observed = if (installed && !circuit.open && runtimeEnabled && feature.isOn(settings)) observe(chain, id) else NOT_OBSERVED
                if (observed !== NOT_OBSERVED) observed
                else runHook(chain, { active }, ::onFailure, feature.id, id.orEmpty(), activeHookStack, body)
            }
            InstallRecorder.record(handle::unhook)
        }

        override fun hookAlways(target: Executable, body: (HookCall) -> Any?) {
            val id = contractedId(target)
            val handle = xposed.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val observed = if (installed && !circuit.open && runtimeEnabled) observe(chain, id) else NOT_OBSERVED
                if (observed !== NOT_OBSERVED) observed
                else runHook(chain, { installed && !circuit.open && runtimeEnabled && !heldByContract }, ::onFailure, feature.id, id.orEmpty(), activeHookStack, body)
            }
            InstallRecorder.record(handle::unhook)
        }

        override fun deoptimize(target: Executable): Boolean = try {
            xposed.deoptimize(target)
        } catch (e: Exception) {
            ModuleLog.w("deoptimize failed: $target", e)
            false
        }

        override fun onApplication(block: (Application) -> Unit) = whenApplication { app ->
            guarded("onApplication") { block(app) }
        }

        override fun onActivityCreated(block: (Activity) -> Unit) {
            HostActivities.onCreated { a -> guarded("activity created") { block(a) } }
        }

        override fun onActivityResumed(block: (Activity) -> Unit) {
            HostActivities.onResumed { a -> guarded("activity resumed") { block(a) } }
        }

        override fun onActivityPaused(block: (Activity) -> Unit) {
            HostActivities.onPaused { a -> guarded("activity paused") { block(a) } }
        }

        override fun onActivityDestroyed(block: (Activity) -> Unit) {
            HostActivities.onDestroyed { a -> guarded("activity destroyed") { block(a) } }
        }

        private inline fun guarded(where: String, block: () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(where, e)
            } catch (e: LinkageError) {
                fail(where, e)
            }
        }

        override fun fail(where: String, error: Throwable) = onFailure(error.also { ModuleLog.w("${feature.id} failed in $where", it) })

        private fun onFailure(error: Throwable) {
            ModuleLog.w("feature ${feature.id} hook failed", error)
            if (circuit.record(error)) {
                ModuleLog.e("feature ${feature.id} switched off for this session after repeated failures")
                flightRecorder.record(
                    level = BlackBoxFlightRecorder.Level.ERROR,
                    category = "circuit_open",
                    featureId = feature.id,
                    symbolId = "",
                    message = "feature circuit tripped",
                    detail = "${error.javaClass.simpleName}: ${error.message.orEmpty()}",
                    syncFlush = true,
                )
                scheduleReport()
                stopNotices.circuitTripped(feature.title)
            }
        }
    }
}

/** [FeatureRuntime] 里“这次调用不用观察”的标记（原方法可能返回 null，不能用 null 表示）。 */
private val NOT_OBSERVED = Any()

/** Process-wide services visible to features. */
interface RuntimeContext {
    val settings: HostSettings
    val symbols: HostSymbols
    val hostClassLoader: ClassLoader
    val application: Application?
    fun whenApplication(block: (Application) -> Unit)
}
