package io.github.wzgrx.clearkit.catalog.perf

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import io.github.wzgrx.clearkit.catalog.DeviceTestEnvironment
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.roundToLong

internal data class RawFrameSample(
    val totalNs: Long,
    val inputNs: Long,
    val animNs: Long,
    val layoutNs: Long,
    val drawNs: Long,
    val syncNs: Long,
    val issueNs: Long,
    val swapNs: Long = 0L,
    val unknownDelayNs: Long = 0L,
    val intendedVsyncNs: Long,
    val vsyncNs: Long,
    val deadlineNs: Long,
)

internal data class FrameScenarioResult(
    val scenario: String,
    val group: String,
    val refreshRateHz: Float,
    val effectiveRefreshRateHz: Double,
    val sampleCount: Int,
    val p50Ms: Double,
    val p95Ms: Double,
    val p99Ms: Double,
    val deadlineMissRatio: Double,
    val maxConsecutiveOverBudget: Int,
    val estimatedMissedVsyncs: Long,
    val estimatedMissedVsyncRatio: Double,
    val over50msCount: Int,
    val droppedMetricReports: Long,
) {
    fun toJson(): String = """
        {
          "scenario": "${DeviceTestEnvironment.escapeJson(scenario)}",
          "group": "${DeviceTestEnvironment.escapeJson(group)}",
          "refreshRateHz": ${"%.2f".format(Locale.ROOT, refreshRateHz)},
          "effectiveRefreshRateHz": ${"%.2f".format(Locale.ROOT, effectiveRefreshRateHz)},
          "sampleCount": $sampleCount,
          "p50Ms": ${"%.3f".format(Locale.ROOT, p50Ms)},
          "p95Ms": ${"%.3f".format(Locale.ROOT, p95Ms)},
          "p99Ms": ${"%.3f".format(Locale.ROOT, p99Ms)},
          "deadlineMissRatio": ${"%.5f".format(Locale.ROOT, deadlineMissRatio)},
          "maxConsecutiveOverBudget": $maxConsecutiveOverBudget,
          "estimatedMissedVsyncs": $estimatedMissedVsyncs,
          "estimatedMissedVsyncRatio": ${"%.5f".format(Locale.ROOT, estimatedMissedVsyncRatio)},
          "over50msCount": $over50msCount,
          "droppedMetricReports": $droppedMetricReports
        }
    """.trimIndent()
}

/**
 * CK28-14 真实窗口 `Window.OnFrameMetricsAvailableListener` 帧耗时采集器：
 * - 运行在专属 `HandlerThread`，热路径仅做原始数值复制，绝不在主线程排序、写盘或打印日志；
 * - 严格区分 `dropCountSinceLastInvocation`（指标回调丢失）与连续动画 Vsync 间隔估算遗漏刷新次数。
 */
internal class FrameMetricsCollector(
    private val window: Window,
    private val refreshRateHz: Float,
) : Closeable {
    private val lock = Any()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var started = false
    private var activeScenario: String? = null
    private var activeGroup: String = "app"
    private val samples = ArrayList<RawFrameSample>(1024)
    private var droppedReports: Long = 0L
    private var lastRecordedVsyncNs: Long = -1L

    private val listener = Window.OnFrameMetricsAvailableListener { _, frameMetrics, dropCount ->
        val total = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val vsyncNs = frameMetrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP)
        val rawDeadline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            frameMetrics.getMetric(FrameMetrics.DEADLINE)
        } else {
            0L
        }
        val nominalPeriodNs = (1_000_000_000.0 / refreshRateHz.coerceAtLeast(1f)).roundToLong()
        // 部分新版本 ROM（如 API 37）FrameMetrics.DEADLINE 可能返回累计时间而非单帧预算；超出合理单帧预算（>100ms）时回落到真实屏幕周期。
        val saneDeadline = if (rawDeadline in 1L..100_000_000L) rawDeadline else nominalPeriodNs
        val sample = if (total > 0L) {
            RawFrameSample(
                totalNs = total,
                inputNs = frameMetrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION),
                animNs = frameMetrics.getMetric(FrameMetrics.ANIMATION_DURATION),
                layoutNs = frameMetrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),
                drawNs = frameMetrics.getMetric(FrameMetrics.DRAW_DURATION),
                syncNs = frameMetrics.getMetric(FrameMetrics.SYNC_DURATION),
                issueNs = frameMetrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
                swapNs = frameMetrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION),
                unknownDelayNs = frameMetrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION),
                intendedVsyncNs = frameMetrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
                vsyncNs = vsyncNs,
                deadlineNs = saneDeadline,
            )
        } else {
            null
        }
        synchronized(lock) {
            if (activeScenario == null) return@OnFrameMetricsAvailableListener
            // B2-P1-08-R1：在采样窗口内先累记 dropCount，再执行 total <= 0 或重复 vsyncNs 早退，绝不漏计丢失回调。
            if (dropCount > 0) {
                droppedReports += dropCount.toLong()
            }
            if (sample == null) return@OnFrameMetricsAvailableListener
            // 部分 Android 17 / HyperOS 设备对同一 Vsync 帧会重复回调两次相同帧指标，按 vsyncNs 严格去重。
            if (vsyncNs > 0L && vsyncNs == lastRecordedVsyncNs) {
                return@OnFrameMetricsAvailableListener
            }
            lastRecordedVsyncNs = vsyncNs
            samples.add(sample)
        }
    }

    fun start() {
        if (started) return
        val ht = HandlerThread("clearkit-frame-metrics").apply { start() }
        val h = Handler(ht.looper)
        thread = ht
        handler = h
        DeviceTestEnvironment.onMainSync {
            window.addOnFrameMetricsAvailableListener(listener, h)
        }
        started = true
    }

    private fun drainCollectorThread() {
        val h = handler ?: return
        val latch = CountDownLatch(1)
        if (h.post { latch.countDown() }) {
            latch.await(2, TimeUnit.SECONDS)
        }
    }

    fun beginScenario(name: String, group: String = "app") {
        // 先排空前一场景残余回调，再在采集线程串行开启新场景（P2-13）
        drainCollectorThread()
        synchronized(lock) {
            samples.clear()
            droppedReports = 0L
            lastRecordedVsyncNs = -1L
            activeScenario = name
            activeGroup = group
        }
    }

    fun currentSampleCount(): Int = synchronized(lock) { samples.size }

    fun endScenario(): Pair<FrameScenarioResult, List<RawFrameSample>> {
        // 排空已入队回调，保证当前场景末帧完整落账
        drainCollectorThread()
        val name: String
        val group: String
        val copy: List<RawFrameSample>
        val dropped: Long
        synchronized(lock) {
            name = activeScenario ?: "UNKNOWN"
            group = activeGroup
            copy = ArrayList(samples)
            dropped = droppedReports
            activeScenario = null
            samples.clear()
            droppedReports = 0L
        }
        return computeResult(name, group, copy, dropped) to copy
    }

    private fun computeResult(
        name: String,
        group: String,
        data: List<RawFrameSample>,
        dropped: Long,
    ): FrameScenarioResult {
        if (data.isEmpty()) {
            return FrameScenarioResult(
                scenario = name,
                group = group,
                refreshRateHz = refreshRateHz,
                effectiveRefreshRateHz = 0.0,
                sampleCount = 0,
                p50Ms = 0.0,
                p95Ms = 0.0,
                p99Ms = 0.0,
                deadlineMissRatio = 1.0,
                maxConsecutiveOverBudget = 0,
                estimatedMissedVsyncs = 0L,
                estimatedMissedVsyncRatio = 1.0,
                over50msCount = 0,
                droppedMetricReports = dropped,
            )
        }

        val totalsMs = data.map { it.totalNs / 1_000_000.0 }.sorted()
        val p50 = percentile(totalsMs, 0.50)
        val p95 = percentile(totalsMs, 0.95)
        val p99 = percentile(totalsMs, 0.99)

        val fallbackBudgetNs = (1_000_000_000.0 / refreshRateHz.coerceAtLeast(1f)).roundToLong()
        var missCount = 0
        var curConsec = 0
        var maxConsec = 0
        var over50 = 0
        for (s in data) {
            val budget = if (s.deadlineNs > 0L) s.deadlineNs else fallbackBudgetNs
            if (s.totalNs > budget) {
                missCount++
                curConsec++
                if (curConsec > maxConsec) maxConsec = curConsec
            } else {
                curConsec = 0
            }
            if (s.totalNs > 50_000_000L) {
                over50++
            }
        }

        // B2-P1-07-R1：去重后强制要求全部样本 vsyncNs > 0 且严格递增，有效间隔数必须等于 sampleCount - 1：
        // - 使用最近整数周期 roundToLong() - 1 消除 ceil() 对接近整数倍周期（如 16,666,667ns）的虚高重复计数；
        // - 绝不过滤 >150ms 真实大卡顿；
        // - 任一样本存在无效（<=0）或非递增 Vsync 时间戳时直接返回 0.0 触发门禁失败，绝不静默回退标称 refreshRateHz。
        var vsyncSequenceValid = data.size >= 2 && data[0].vsyncNs > 0L
        val vsyncDeltasNs = ArrayList<Long>((data.size - 1).coerceAtLeast(0))
        var missedVsyncs = 0L
        val nominalPeriodNs = 1_000_000_000.0 / refreshRateHz.coerceAtLeast(1f)
        if (vsyncSequenceValid) {
            for (i in 1 until data.size) {
                val prev = data[i - 1].vsyncNs
                val curr = data[i].vsyncNs
                if (curr <= 0L || curr <= prev) {
                    vsyncSequenceValid = false
                    break
                }
                val delta = curr - prev
                vsyncDeltasNs.add(delta)
                val slots = (delta / nominalPeriodNs).roundToLong().coerceAtLeast(1L)
                if (slots > 1L) {
                    missedVsyncs += (slots - 1L)
                }
            }
        }
        val effectiveHz = if (vsyncSequenceValid && vsyncDeltasNs.size == data.size - 1) {
            vsyncDeltasNs.sort()
            val medianNs = vsyncDeltasNs[vsyncDeltasNs.size / 2].toDouble()
            if (medianNs > 0.0) 1_000_000_000.0 / medianNs else 0.0
        } else {
            0.0
        }

        val totalSlots = (data.size.toLong() + missedVsyncs).coerceAtLeast(1L)
        return FrameScenarioResult(
            scenario = name,
            group = group,
            refreshRateHz = refreshRateHz,
            effectiveRefreshRateHz = effectiveHz,
            sampleCount = data.size,
            p50Ms = p50,
            p95Ms = p95,
            p99Ms = p99,
            deadlineMissRatio = missCount.toDouble() / data.size.toDouble(),
            maxConsecutiveOverBudget = maxConsec,
            estimatedMissedVsyncs = missedVsyncs,
            estimatedMissedVsyncRatio = missedVsyncs.toDouble() / totalSlots.toDouble(),
            over50msCount = over50,
            droppedMetricReports = dropped,
        )
    }

    /** 标准 nearest-rank 百分位算法，与主机端 check_device_metrics.py 复算口径 100% 一致（P2-13）。 */
    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val rank = ceil(p * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    override fun close() {
        if (started) {
            started = false
            try {
                DeviceTestEnvironment.onMainSync {
                    window.removeOnFrameMetricsAvailableListener(listener)
                }
            } catch (_: Exception) {
                // 忽略已销毁窗口注销异常。
            }
        }
        thread?.quitSafely()
        thread = null
        handler = null
    }

    companion object {
        fun forActivity(activity: Activity): FrameMetricsCollector =
            FrameMetricsCollector(activity.window, DeviceTestEnvironment.displayRefreshRateHz(activity))
    }
}
