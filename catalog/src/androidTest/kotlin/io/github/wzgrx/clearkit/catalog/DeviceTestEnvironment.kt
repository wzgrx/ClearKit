package io.github.wzgrx.clearkit.catalog

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * CK28-13 & CK28-14 真机仪器化测试公共运行环境：
 * 负责主线程同步调用、条件等待、设备能力采集、失败截图归档与带唯一 `runId` 的性能/生命周期证据落盘。
 */
internal object DeviceTestEnvironment {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val defaultRunId = "run-${System.currentTimeMillis()}"

    fun targetContext(): Context = InstrumentationRegistry.getInstrumentation().targetContext

    fun runId(): String {
        val arg = InstrumentationRegistry.getArguments().getString("clearkitRunId")?.trim()
        return if (!arg.isNullOrEmpty()) arg else defaultRunId
    }

    fun minSamplesArg(defaultValue: Int = 600): Int {
        val raw = InstrumentationRegistry.getArguments().getString("clearkitMinSamples")?.trim()
        val parsed = raw?.toIntOrNull()
        return if (parsed != null && parsed >= 1) parsed else defaultValue
    }

    fun metricsDir(): File {
        val extBase = targetContext().getExternalFilesDir(null)
            ?: throw IllegalStateException("External files dir unavailable; refusing silent fallback to filesDir")
        val customSubdir = InstrumentationRegistry.getArguments().getString("clearkitMetricsSubdir")?.trim()
        val rel = if (!customSubdir.isNullOrEmpty()) {
            customSubdir
        } else {
            val explicitRunId = InstrumentationRegistry.getArguments().getString("clearkitRunId")?.trim()
            if (!explicitRunId.isNullOrEmpty()) "clearkit-device-metrics/$explicitRunId" else "clearkit-device-metrics"
        }
        return File(extBase, rel).apply { mkdirs() }
    }

    fun <T> onMainSync(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return block()
        }
        val latch = CountDownLatch(1)
        val result = AtomicReference<T>()
        val error = AtomicReference<Throwable?>()
        mainHandler.post {
            try {
                result.set(block())
            } catch (t: Throwable) {
                error.set(t)
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(15, TimeUnit.SECONDS)) {
            throw AssertionError("等待主线程同步执行超时（15s）")
        }
        error.get()?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result.get() as T
    }

    fun waitUntil(timeoutMs: Long = 5_000L, pollMs: Long = 25L, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(pollMs)
        }
        return condition()
    }

    fun displayRefreshRateHz(activity: Activity): Float {
        val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            (activity.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
        }
        return display?.refreshRate ?: 60f
    }

    fun sanitizedRunId(): String =
        runId().replace(Regex("[^A-Za-z0-9._-]"), "_")

    fun persistentShellMetricsDir(): String =
        "/data/local/tmp/clearkit-device-metrics/${sanitizedRunId()}"

    private fun runUiShell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
    }

    fun ensureHostActivityLaunchAllowed() {
        val pkg = targetContext().packageName
        try {
            // UiAutomation.executeShellCommand 按空格切分参数，不可包 sh -c 单引号。
            runUiShell("appops set $pkg 10021 allow")
        } catch (_: Throwable) {
            // 非 MIUI 设备或受限环境忽略，不影响测试执行。
        }
    }

    fun writeMetricsFile(fileName: String, content: String): File {
        val out = File(metricsDir(), fileName)
        out.writeText(content, Charsets.UTF_8)
        exportFileToPersistentShellDir(out)
        return out
    }

    private fun exportFileToPersistentShellDir(source: File) {
        val dstDir = persistentShellMetricsDir()
        val dstFile = "$dstDir/${source.name}"
        val mkdirOut = runUiShell("mkdir -p $dstDir")
        val cpOut = runUiShell("cp ${source.absolutePath} $dstFile")
        val checkOut = runUiShell("ls $dstFile")
        if (!checkOut.contains(source.name)) {
            throw IllegalStateException(
                "导出真机指标文件到持久目录失败 ($dstFile): mkdir=[$mkdirOut] cp=[$cpOut] ls=[$checkOut]",
            )
        }
    }

    fun writeDeviceAndDisplayInfo(activity: Activity) {
        val rid = runId()
        val dm = activity.resources.displayMetrics
        val cfg = activity.resources.configuration
        val hz = displayRefreshRateHz(activity)
        val debuggable = (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val deviceJson = """
            {
              "runId": "${escapeJson(rid)}",
              "manufacturer": "${escapeJson(Build.MANUFACTURER)}",
              "model": "${escapeJson(Build.MODEL)}",
              "device": "${escapeJson(Build.DEVICE)}",
              "androidSdk": ${Build.VERSION.SDK_INT},
              "androidRelease": "${escapeJson(Build.VERSION.RELEASE)}",
              "buildType": "${escapeJson(BuildConfig.BUILD_TYPE)}",
              "debuggable": $debuggable,
              "versionName": "${escapeJson(BuildConfig.VERSION_NAME)}",
              "refreshRateHz": ${"%.2f".format(Locale.ROOT, hz)},
              "densityDpi": ${dm.densityDpi},
              "density": ${"%.3f".format(Locale.ROOT, dm.density)},
              "fontScale": ${"%.3f".format(Locale.ROOT, cfg.fontScale)},
              "widthPx": ${dm.widthPixels},
              "heightPx": ${dm.heightPixels}
            }
        """.trimIndent() + "\n"
        writeMetricsFile("device-info.json", deviceJson)

        val displayJson = """
            {
              "runId": "${escapeJson(rid)}",
              "refreshRateHz": ${"%.2f".format(Locale.ROOT, hz)},
              "expectedFrameBudgetMs": ${"%.3f".format(Locale.ROOT, 1000.0 / hz.coerceAtLeast(1f))},
              "densityDpi": ${dm.densityDpi},
              "screenWidthDp": ${cfg.screenWidthDp},
              "screenHeightDp": ${cfg.screenHeightDp}
            }
        """.trimIndent() + "\n"
        writeMetricsFile("display-mode.json", displayJson)
    }

    fun appendLifecycleLog(line: String) {
        val file = File(metricsDir(), "window-lifecycle.log")
        file.appendText("[${SystemClock.uptimeMillis()}] $line\n", Charsets.UTF_8)
        exportFileToPersistentShellDir(file)
    }

    fun saveFailureScreenshot(tag: String) {
        try {
            val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
            val out = File(metricsDir(), "failure_${tag}_${System.currentTimeMillis()}.png")
            FileOutputStream(out).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, fos)
            }
            bmp.recycle()
        } catch (_: Exception) {
            // 截图失败不覆盖原始断言异常。
        }
    }

    fun escapeJson(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "")
}
