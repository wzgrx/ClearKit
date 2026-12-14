package io.github.clearkit.starter.hook

import android.app.Activity
import io.github.clearkit.starter.hook.features.AllFeatures
import io.github.clearkit.starter.hook.features.entries.ModuleLauncher
import io.github.clearkit.starter.hook.runtime.AdaptationEvents
import io.github.clearkit.starter.hook.runtime.FeatureRuntime
import io.github.clearkit.starter.hook.runtime.FeatureStopNotices
import io.github.clearkit.starter.hook.runtime.HostActivities
import io.github.clearkit.starter.hook.runtime.HostRestart
import io.github.clearkit.starter.hook.runtime.HostVersion
import io.github.clearkit.starter.hook.runtime.ModuleLog
import io.github.clearkit.starter.hook.ui.AdaptCard
import io.github.clearkit.starter.model.HostBuild
import io.github.clearkit.starter.model.adapt.AdaptReport
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** libxposed 入口，登记在 META-INF/xposed/java_init.list。 */
class ModuleEntry : XposedModule() {
    private var processName = ""
    private val started = AtomicBoolean(false)

    @Volatile
    private var runtime: FeatureRuntime? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        ModuleLog.bind(this)
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val pkg = param.packageName
        // 只在主进程：推送、下载、WebView 等子进程没有要改的界面。
        if (HostBuild.channelOf(pkg) == null || processName != pkg) return
        if (!started.compareAndSet(false, true)) return

        val versionCode = HostVersion.read(pkg, fallbackSourceDir = param.applicationInfo.sourceDir)
        val build = versionCode?.let { HostBuild.of(pkg, it) }
        val moduleVersion = moduleVersionName()
        ModuleLog.i(
            "loaded $moduleVersion in $processName api=$apiVersion framework=$frameworkName $frameworkVersion " +
                "host=$pkg ${versionCode ?: "?"} ${build?.label ?: "未内置的版本"}",
        )
        var moveHandle: (() -> Unit)? = null
        var candidate: FeatureRuntime? = null
        try {
            AdaptCard.currentActivityProvider = { HostActivities.foreground() ?: HostActivities.resumed() }
            FeatureStopNotices.presenter = { activity, message, detail ->
                AdaptCard.notice(activity, message, detail, "查看") {
                    val live = HostActivities.foreground() ?: HostActivities.resumed() ?: activity
                    ModuleLauncher.open(live, "status")
                }
            }
            AdaptCard.actions = object : AdaptCard.Actions {
                override fun restart(activity: Activity) = HostRestart.restart(activity) { AdaptCard.restartFailed(it) }
                override fun open(activity: Activity, route: String) = ModuleLauncher.open(activity, route)
                override fun retry() { runtime?.retryAdaptation() }
                override fun restartPending(): Int = runtime?.restartPendingCount ?: 0
            }
            AdaptationEvents.listener = object : AdaptationEvents.Listener {
                private fun page() = HostActivities.foreground() ?: HostActivities.resumed()
                override fun onAdapting(versionName: String) = AdaptCard.adapting(page(), versionName)
                override fun onProgress(done: Int, total: Int) = AdaptCard.progress(done, total)
                override fun onResult(report: AdaptReport, card: Boolean) = AdaptCard.result(page(), report, card)
                override fun onTimeout(versionName: String, detail: String) = AdaptCard.timeout(page(), versionName, detail)
            }
            moveHandle = HostActivities.onResumed { AdaptCard.moveTo(it) }
            val created = FeatureRuntime(
                xposed = this,
                features = AllFeatures.list,
                hostClassLoader = param.classLoader,
                dataDir = File(param.applicationInfo.dataDir),
                hostPackage = pkg,
                hostVersionCode = versionCode,
                hostVersionName = build?.versionName
                    ?: HostVersion.readName(pkg, fallbackSourceDir = param.applicationInfo.sourceDir)
                    ?: versionCode?.toString().orEmpty(),
                moduleVersion = moduleVersion,
                hostApkIdentity = HostVersion.apkIdentity(pkg, fallbackSourceDir = param.applicationInfo.sourceDir),
            )
            candidate = created
            created.start()
            runtime = created
        } catch (e: Exception) {
            ModuleLog.e("runtime failed to start; the host runs unmodified", e)
            candidate?.rollbackStart()
            moveHandle?.invoke()
            FeatureStopNotices.presenter = null
            AdaptCard.actions = null
            AdaptCard.currentActivityProvider = null
            AdaptationEvents.listener = null
            runtime = null
            started.set(false)
        }
    }

    /** 复用 DexAdapt `HostVersion.ownContext()` 读取模块 APK 版本名，失败时返回 "?"。 */
    private fun moduleVersionName(): String = try {
        val context = HostVersion.ownContext()
        context?.let { HostVersion.archiveInfo(it.packageManager, moduleApplicationInfo.sourceDir)?.versionName } ?: "?"
    } catch (_: Exception) {
        "?"
    }
}
