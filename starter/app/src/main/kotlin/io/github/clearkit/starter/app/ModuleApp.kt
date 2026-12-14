package io.github.clearkit.starter.app

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import io.github.clearkit.starter.app.adapt.HostAdapter
import io.github.clearkit.starter.app.data.ChangeJournal
import io.github.clearkit.starter.app.data.ConfigHistory
import io.github.clearkit.starter.app.data.HostControl
import io.github.clearkit.starter.app.data.ModuleService
import io.github.clearkit.starter.app.data.Root
import io.github.clearkit.starter.app.data.SettingsStore
import io.github.clearkit.starter.app.data.StatsRepository
import io.github.clearkit.starter.app.data.StatusRepository
import io.github.clearkit.starter.model.HostBuild
import io.github.clearkit.starter.model.bridge.Bridge
import io.github.clearkit.starter.model.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ModuleApp : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var status: StatusRepository
        private set

    /** 【宿主】报来的计数（这周挡下几条、开关起作用几次）。 */
    val stats: StatsRepository by lazy { StatsRepository(this) }

    /** 最近改动（首页显示、可撤销）。 */
    val journal: ChangeJournal by lazy { ChangeJournal(this) }
    val configHistory: ConfigHistory by lazy { ConfigHistory(this) }

    /** 新版本【宿主】的本机适配：装着的版本没有内置符号表时，用 DexKit 现场生成。 */
    val hostAdapter: HostAdapter by lazy { HostAdapter(this) }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        try {
            instance = this
            ModuleService.start()
            settings = SettingsStore(this)
            Root.init(this)
            registerActivityLifecycleCallbacks(Foreground)
            settings.onWrite = { event -> journal.record(event.storageKey, event.baseKey, event.before, event.after) }
            status = StatusRepository(this)
            grantHostVisibility()
            // 电脑上的界面截图测试（Robolectric）只要界面，不起后台任务
            if (Build.FINGERPRINT == "robolectric") return
            // 全自动多版本适配：每次启动在后台判断一次，需要时用 DexKit 本机扫描；另外每 6 小时定时检查
            hostAdapter.check("【模块】启动")
            hostAdapter.schedulePeriodic()
            // App 正好在运行时【宿主】升级了：马上在后台适配，用户第一次打开新版时表已经在了
            registerPackageUpdateReceiver()
            scope.launch(Dispatchers.IO) {
                try {
                    hostAdapter.refresh()
                } catch (e: Exception) {
                    Log.w(TAG, "启动刷新适配状态失败", e)
                }
            }
            // 【宿主】重新启动后（报告里带启动时间），在该启动时间之前的待重启改动已生效，按项精准清理
            scope.launch {
                status.status.collect { s ->
                    if (s != null && s.startedAt > 0) settings.hostStarted(s.startedAt)
                }
            }
        } finally {
            ready.countDown()
        }
    }

    private fun registerPackageUpdateReceiver() {
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addDataScheme("package")
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val pkg = intent.data?.schemeSpecificPart ?: return
                    if (HostBuild.channelOf(pkg) != null) hostAdapter.checkNow("【宿主】升级到新版本", pkg)
                }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(receiver, filter)
            }
        } catch (e: Exception) {
            Log.w(TAG, "注册宿主升级监听失败", e)
        }
    }

    /**
     * 界面进出：第一次打开界面时按设置自动申请根权限；所有界面都切走后，如果有待重开的改动且打开了“离开时自动重开”，
     * 等一会儿（防止只是切到系统授权窗口、相册这类）再用根权限重启正在运行的【宿主】。
     */
    private object Foreground : ActivityLifecycleCallbacks {
        private var started = 0
        private var leaveJob: Job? = null

        override fun onActivityStarted(activity: Activity) {
            started++
            leaveJob?.cancel()
            val app = instance
            if (Build.FINGERPRINT == "robolectric") return
            Root.autoRequest(app.settings[Settings.Module.autoRoot])
        }

        override fun onActivityStopped(activity: Activity) {
            started = (started - 1).coerceAtLeast(0)
            if (started > 0 || activity.isChangingConfigurations) return
            val app = instance
            val m = Settings.Module
            if (!app.settings[m.autoRestartHost] || app.settings.pendingRestart.value.isEmpty() || !Root.granted) return
            leaveJob = app.scope.launch {
                delay(LEAVE_DELAY_MS)
                val startedAt = System.currentTimeMillis()
                val done = withContext(Dispatchers.IO) { HostControl.restartRunning(app) } ?: return@launch
                app.settings.clearPendingRestartBefore(startedAt)
                if (done.isNotEmpty()) {
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(app, "已重开【宿主】，刚才的改动生效了", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit

        private const val LEAVE_DELAY_MS = 1500L
    }

    /** 让【宿主】的指定渠道或全部渠道看得见桥接 Provider（Android 11+ 的包可见性）。 */
    fun grantHostVisibility(targetPackage: String? = null) {
        val targets = if (targetPackage != null) {
            listOfNotNull(HostBuild.channelOf(targetPackage)?.packageName)
        } else {
            HostBuild.Channel.entries.map { it.packageName }
        }
        val uri = Bridge.URI.toUri()
        for (pkg in targets) {
            try {
                grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                Log.w(TAG, "授予桥接可见性失败：$pkg", e)
            }
        }
    }

    companion object {
        private const val TAG = "ClearApp"

        lateinit var instance: ModuleApp
            private set

        /** onCreate 做完后放行：桥接 Provider 和 WorkManager 的任务可能在 Application.onCreate 之前或之中就被调用。 */
        private val ready = CountDownLatch(1)

        /** 等 App 初始化完，最多 [millis] 毫秒；主线程上不等。返回是否已就绪。 */
        fun awaitReady(millis: Long = 10_000L): Boolean {
            if (ready.count == 0L) return true
            if (Looper.myLooper() == Looper.getMainLooper()) return false
            return try {
                ready.await(millis, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
        }
    }
}
