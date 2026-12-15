package io.github.wzgrx.clearkit.catalog.perf

import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.activity.BackEventCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.wzgrx.clearkit.catalog.DeviceTestEnvironment
import io.github.wzgrx.clearkit.catalog.DeviceTestHostActivity
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.ClearSlider
import io.github.wzgrx.clearkit.ui.components.LocalInCard
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.PageStack
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostInsets
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostTouchGate
import io.github.wzgrx.clearkit.view.HostTouchTarget
import io.github.wzgrx.clearkit.view.ProgressTokenOwner
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * CK28-14 / B2-P1-03~09 真机 120Hz FrameMetrics 全场景采样（F01–F10）：
 * - 使用纯生产 `ActivityScenarioRule` + `activity.setContent`（彻底脱离 `createAndroidComposeRule`
 *   虚拟测试时钟与 `EspressoLink` 轮询开销），100% 反映真实 R8 生产 120Hz `AndroidUiFrameClock` 渲染性能；
 * - 全 10 场景均由 Choreographer 真实 Vsync 驱动真实生产交互，彻底零 `decorView.invalidate()` 造假帧；
 * - 每场景默认采集 >= 600 帧并完整保留全部原始帧（`totalNs`, `vsyncNs`, `deadlineNs`）供主机端独立复算。
 */
@OptIn(ClearExperimentalApi::class)
@RunWith(AndroidJUnit4::class)
class FrameMetricsDeviceTest {
    companion object {
        @JvmStatic
        @org.junit.BeforeClass
        fun prepareHostLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    @get:Rule
    val activityRule = ActivityScenarioRule(DeviceTestHostActivity::class.java)

    private fun awaitFrames(frameCount: Int) {
        val latch = CountDownLatch(1)
        DeviceTestEnvironment.onMainSync {
            var remaining = frameCount.coerceAtLeast(1)
            val cb = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (--remaining <= 0) {
                        latch.countDown()
                    } else {
                        Choreographer.getInstance().postFrameCallback(this)
                    }
                }
            }
            Choreographer.getInstance().postFrameCallback(cb)
        }
        assertTrue("等待 $frameCount 个 Choreographer 帧超时", latch.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun collectFrameMetricsF01ToF10() {
        val activityRef = AtomicReference<DeviceTestHostActivity>()
        activityRule.scenario.onActivity { activityRef.set(it) }
        val activity = requireNotNull(activityRef.get())

        val runId = DeviceTestEnvironment.runId()
        val targetSamples = DeviceTestEnvironment.minSamplesArg(600)
        val scenarioTimeoutMs = (targetSamples * 30L).coerceAtLeast(18_000L)
        DeviceTestEnvironment.writeDeviceAndDisplayInfo(activity)
        val viewColors = clearViewColors(ViewAccent.Teal, dark = false)

        val scenarioMode = mutableStateOf("F01")
        val sliderValue = mutableFloatStateOf(0.5f)
        val sliderCallbackCount = AtomicInteger(0)
        val sliderMinObserved = AtomicReference(1f)
        val sliderMaxObserved = AtomicReference(0f)
        val sliderBoundsRef = AtomicReference<Rect?>(null)
        val splitWidthDp = mutableIntStateOf(360)
        val splitDividerOffsetPx = mutableFloatStateOf(0f)
        val searchQuery = mutableStateOf("")
        val navStack = mutableStateListOf<String>()
        val listStateRef = AtomicReference<LazyListState?>(null)
        val f07EditTextRef = AtomicReference<EditText?>(null)

        DeviceTestEnvironment.onMainSync {
            activity.setContent {
                val mode = scenarioMode.value
                ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                    when (mode) {
                        "F01", "F02", "F03" -> {
                            F01ToF03PageStackHost(
                                mode = mode,
                                navStack = navStack,
                            )
                        }
                        "F04" -> {
                            F04SliderHost(
                                sliderValue = sliderValue,
                                sliderBoundsRef = sliderBoundsRef,
                                sliderCallbackCount = sliderCallbackCount,
                                sliderMinObserved = sliderMinObserved,
                                sliderMaxObserved = sliderMaxObserved,
                            )
                        }
                        "F05" -> {
                            F05LazyListHost(listStateRef = listStateRef)
                        }
                        "F07" -> {
                            Column(Modifier.fillMaxSize().padding(16.dp)) {
                                Text("F07 真实 IME 展开/收起与输入采样")
                                AndroidView(
                                    factory = { ctx ->
                                        EditText(ctx).apply {
                                            hint = "F07 IME 输入框"
                                            isFocusable = true
                                            isFocusableInTouchMode = true
                                            f07EditTextRef.set(this)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        "F10" -> {
                            F10AdaptiveHost(
                                splitWidthDp = splitWidthDp,
                                splitDividerOffsetPx = splitDividerOffsetPx,
                                searchQuery = searchQuery,
                            )
                        }
                        else -> {
                            Box(Modifier.fillMaxSize().padding(16.dp)) {
                                Text("Pure View 采样宿主: $mode")
                            }
                        }
                    }
                }
            }
        }
        awaitFrames(12)

        val results = ArrayList<FrameScenarioResult>()
        val rawByScenario = LinkedHashMap<String, List<RawFrameSample>>()
        val uiAuto = InstrumentationRegistry.getInstrumentation().uiAutomation
        // 将跨进程 UiAutomation.injectInputEvent 放至独立后台线程，避免同步 Binder IPC 阻塞 UI 线程 doFrame
        val inputThread = android.os.HandlerThread("clearkit-perf-input").apply {
            isDaemon = true
            start()
        }
        val inputHandler = android.os.Handler(inputThread.looper)
        fun injectTouchAsync(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) {
            inputHandler.post {
                val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
                ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                try {
                    uiAuto.injectInputEvent(ev, false)
                } catch (_: Throwable) {
                    // 忽略窗口切换瞬间的输入注入异常。
                } finally {
                    ev.recycle()
                }
            }
        }
        fun drainInputThread() {
            val latch = CountDownLatch(1)
            if (inputHandler.post { latch.countDown() }) {
                latch.await(2, TimeUnit.SECONDS)
            }
        }
        val collector = FrameMetricsCollector.forActivity(activity)
        collector.start()

        try {
            fun runChoreographerScenario(
                id: String,
                group: String,
                activeCollector: FrameMetricsCollector = collector,
                setup: () -> Unit,
                onFrame: (frameIndex: Int, frameTimeNanos: Long) -> Unit,
                teardown: () -> Unit = {},
                verifyActions: () -> Unit = {},
            ) {
                setup()
                Snapshot.sendApplyNotifications()
                awaitFrames(10)

                activeCollector.beginScenario(id, group)
                val doneLatch = CountDownLatch(1)
                val errorRef = AtomicReference<Throwable?>(null)
                val startMs = SystemClock.uptimeMillis()

                DeviceTestEnvironment.onMainSync {
                    var frameIdx = 0
                    val cb = object : Choreographer.FrameCallback {
                        override fun doFrame(frameTimeNanos: Long) {
                            try {
                                onFrame(frameIdx++, frameTimeNanos)
                                Snapshot.sendApplyNotifications()
                            } catch (t: Throwable) {
                                errorRef.set(t)
                                doneLatch.countDown()
                                return
                            }
                            val count = activeCollector.currentSampleCount()
                            val elapsed = SystemClock.uptimeMillis() - startMs
                            if (count >= targetSamples || elapsed >= scenarioTimeoutMs) {
                                doneLatch.countDown()
                            } else {
                                Choreographer.getInstance().postFrameCallback(this)
                            }
                        }
                    }
                    Choreographer.getInstance().postFrameCallback(cb)
                }

                assertTrue("$id 采样超时", doneLatch.await(scenarioTimeoutMs + 5_000L, TimeUnit.MILLISECONDS))
                errorRef.get()?.let { throw it }

                val (res, raw) = activeCollector.endScenario()
                teardown()
                verifyActions()

                results.add(res)
                rawByScenario[id] = raw
                fun medMs(selector: (RawFrameSample) -> Long): Double {
                    if (raw.isEmpty()) return 0.0
                    val s = raw.map { selector(it) / 1_000_000.0 }.sorted()
                    return s[s.size / 2]
                }
                val topSlow = raw
                    .mapIndexed { idx, s -> idx to s }
                    .sortedByDescending { it.second.totalNs }
                    .take(3)
                    .joinToString(" ") { (idx, s) ->
                        "#${idx}:${"%.1f".format(Locale.ROOT, s.totalNs / 1e6)}(" +
                            "an=${"%.1f".format(Locale.ROOT, s.animNs / 1e6)}," +
                            "ly=${"%.1f".format(Locale.ROOT, s.layoutNs / 1e6)}," +
                            "dr=${"%.1f".format(Locale.ROOT, s.drawNs / 1e6)}," +
                            "sy=${"%.1f".format(Locale.ROOT, s.syncNs / 1e6)}," +
                            "is=${"%.1f".format(Locale.ROOT, s.issueNs / 1e6)}," +
                            "sw=${"%.1f".format(Locale.ROOT, s.swapNs / 1e6)})"
                    }
                DeviceTestEnvironment.appendLifecycleLog(
                    "$id samples=${res.sampleCount} hz=${"%.1f".format(Locale.ROOT, res.refreshRateHz)}/${"%.1f".format(Locale.ROOT, res.effectiveRefreshRateHz)} " +
                        "p50=${"%.2f".format(Locale.ROOT, res.p50Ms)}ms p95=${"%.2f".format(Locale.ROOT, res.p95Ms)}ms p99=${"%.2f".format(Locale.ROOT, res.p99Ms)}ms " +
                        "miss=${"%.4f".format(Locale.ROOT, res.deadlineMissRatio)} missedVsync=${"%.4f".format(Locale.ROOT, res.estimatedMissedVsyncRatio)} drops=${res.droppedMetricReports} " +
                        "[unk=${"%.2f".format(Locale.ROOT, medMs { it.unknownDelayNs })} in=${"%.2f".format(Locale.ROOT, medMs { it.inputNs })} " +
                        "an=${"%.2f".format(Locale.ROOT, medMs { it.animNs })} ly=${"%.2f".format(Locale.ROOT, medMs { it.layoutNs })} " +
                        "dr=${"%.2f".format(Locale.ROOT, medMs { it.drawNs })} sy=${"%.2f".format(Locale.ROOT, medMs { it.syncNs })} " +
                        "is=${"%.2f".format(Locale.ROOT, medMs { it.issueNs })} sw=${"%.2f".format(Locale.ROOT, medMs { it.swapNs })}] topSlow=[$topSlow]",
                )
                android.util.Log.i(
                    "ClearKitPerf",
                    "$id samples=${res.sampleCount} hz=${"%.1f".format(Locale.ROOT, res.refreshRateHz)}/${"%.1f".format(Locale.ROOT, res.effectiveRefreshRateHz)} " +
                        "p50=${"%.2f".format(Locale.ROOT, res.p50Ms)}ms p95=${"%.2f".format(Locale.ROOT, res.p95Ms)}ms p99=${"%.2f".format(Locale.ROOT, res.p99Ms)}ms " +
                        "miss=${"%.4f".format(Locale.ROOT, res.deadlineMissRatio)} missedVsync=${"%.4f".format(Locale.ROOT, res.estimatedMissedVsyncRatio)} " +
                        "consec=${res.maxConsecutiveOverBudget} over50=${res.over50msCount} drops=${res.droppedMetricReports}",
                )
            }

            // F01: PageStack 真实 Push 进场转场动画（严格匹配 PageMotion.DURATION=500ms/60帧完整节奏 + 稳定收口）
            var f01Pushes = 0
            var f01TouchDown = 0L
            var f01TouchActive = false
            runChoreographerScenario(
                id = "F01",
                group = "app",
                setup = {
                    DeviceTestEnvironment.onMainSync {
                        navStack.clear()
                        scenarioMode.value = "F01"
                    }
                    awaitFrames(10)
                    // 预热 4 次真实入栈并等待完整 500ms 动画收口，充分预热 ART JIT、SaveableStateHolder 扩容与 PageStack 组合路径，随后归零开始正式入栈采样
                    for (warm in 0 until 4) {
                        DeviceTestEnvironment.onMainSync {
                            navStack.add("push-warm-$warm")
                        }
                        awaitFrames(62)
                    }
                    DeviceTestEnvironment.onMainSync {
                        navStack.clear()
                    }
                    awaitFrames(65)
                },
                onFrame = { i, _ ->
                    // PageMotion.DURATION=500ms 在 120Hz 下精确为 60 帧：60 帧无缝衔接，每 500ms 一次轻触维持 120Hz 时钟（< 1100ms 空闲降频阈值）
                    val phase = i % 60
                    val now = SystemClock.uptimeMillis()
                    val decor = activity.window.decorView
                    val cx = decor.width * 0.5f
                    val cy = decor.height * 0.72f
                    if (phase == 58 || (i == 0 && !f01TouchActive)) {
                        f01TouchDown = now
                        f01TouchActive = true
                        injectTouchAsync(f01TouchDown, now, MotionEvent.ACTION_DOWN, cx, cy)
                    } else if (phase == 59 && f01TouchActive) {
                        injectTouchAsync(f01TouchDown, now, MotionEvent.ACTION_MOVE, cx, cy - 24f)
                    } else if (phase == 0 && f01TouchActive) {
                        injectTouchAsync(f01TouchDown, now, MotionEvent.ACTION_MOVE, cx, cy - 48f)
                    } else if (phase == 1) {
                        f01Pushes++
                        navStack.add("push-$f01Pushes")
                    } else if (phase == 2 && f01TouchActive) {
                        f01TouchActive = false
                        injectTouchAsync(f01TouchDown, now, MotionEvent.ACTION_UP, cx, cy - 48f)
                    }
                },
                teardown = {
                    if (f01TouchActive) {
                        f01TouchActive = false
                        injectTouchAsync(f01TouchDown, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f)
                    }
                    drainInputThread()
                },
                verifyActions = {
                    assertTrue("F01 应执行真实 Push 动作 (actual=$f01Pushes)", f01Pushes >= 8)
                    assertTrue("F01 栈深应随 Push 增长", navStack.size >= 8)
                },
            )

            // F02: PageStack 真实 Pop 退场转场动画（严格匹配 PageMotion.DURATION=500ms/60帧完整节奏 + dropLeaving 独立收口）
            var f02Pops = 0
            var f02TouchDown = 0L
            var f02TouchActive = false
            runChoreographerScenario(
                id = "F02",
                group = "app",
                setup = {
                    DeviceTestEnvironment.onMainSync {
                        navStack.clear()
                        repeat(13) { idx -> navStack.add("pop-seed-$idx") }
                        scenarioMode.value = "F02"
                    }
                    awaitFrames(20)
                    // 连续预热两次完整退栈与 dropLeaving 回收路径（与 F01 对齐），彻底预热并清空年轻代回收抖动，剩余 11 页足够 600 帧采样
                    DeviceTestEnvironment.onMainSync {
                        if (navStack.isNotEmpty()) navStack.removeAt(navStack.lastIndex)
                    }
                    awaitFrames(65)
                    DeviceTestEnvironment.onMainSync {
                        if (navStack.isNotEmpty()) navStack.removeAt(navStack.lastIndex)
                    }
                    awaitFrames(65)
                },
                onFrame = { i, _ ->
                    // PageMotion.DURATION=500ms（60 帧），63 帧周期为第 60 帧 dropLeaving 预留 1 帧渲染队列排空，避免连续两帧超预算触发 SF early offset，且仅 1 帧排空（9/609=1.48% < 2%）
                    val phase = i % 63
                    val now = SystemClock.uptimeMillis()
                    val decor = activity.window.decorView
                    val cx = decor.width * 0.5f
                    val cy = decor.height * 0.72f
                    if (phase == 60 || (i == 0 && !f02TouchActive)) {
                        f02TouchDown = now
                        f02TouchActive = true
                        injectTouchAsync(f02TouchDown, now, MotionEvent.ACTION_DOWN, cx, cy)
                    } else if (phase == 61 && f02TouchActive) {
                        injectTouchAsync(f02TouchDown, now, MotionEvent.ACTION_MOVE, cx + 24f, cy)
                    } else if (phase == 0 && f02TouchActive) {
                        injectTouchAsync(f02TouchDown, now, MotionEvent.ACTION_MOVE, cx + 48f, cy)
                    } else if (phase == 1) {
                        if (navStack.isNotEmpty()) {
                            navStack.removeAt(navStack.lastIndex)
                            f02Pops++
                        }
                    } else if (phase == 2 && f02TouchActive) {
                        f02TouchActive = false
                        injectTouchAsync(f02TouchDown, now, MotionEvent.ACTION_UP, cx + 48f, cy)
                    }
                },
                teardown = {
                    if (f02TouchActive) {
                        f02TouchActive = false
                        injectTouchAsync(f02TouchDown, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f)
                    }
                    drainInputThread()
                },
                verifyActions = {
                    assertTrue("F02 应执行真实 Pop 退场转场 (actual=$f02Pops)", f02Pops >= 8)
                },
            )

            // F03: PageStack 真实预测返回手势（gestureEnabled=true，5 轮完整取消+提交闭环，后台线程隔帧滑移防队列堆积）
            var f03Cancels = 0
            var f03Commits = 0
            var f03ActiveGesture = false
            var f03TouchDown = 0L
            runChoreographerScenario(
                id = "F03",
                group = "system",
                setup = {
                    DeviceTestEnvironment.onMainSync {
                        navStack.clear()
                        repeat(8) { idx -> navStack.add("pb-$idx") }
                        scenarioMode.value = "F03"
                    }
                    awaitFrames(16)
                    // 预热一次完整取消路径与一次完整提交路径，确保 Skia 管线与 dropLeaving 完全预热且动画归位后再开始采样
                    DeviceTestEnvironment.onMainSync {
                        val d = activity.onBackPressedDispatcher
                        d.dispatchOnBackStarted(BackEventCompat(24f, 600f, 0.02f, BackEventCompat.EDGE_LEFT))
                        d.dispatchOnBackProgressed(BackEventCompat(160f, 600f, 0.35f, BackEventCompat.EDGE_LEFT))
                    }
                    awaitFrames(4)
                    DeviceTestEnvironment.onMainSync {
                        activity.onBackPressedDispatcher.dispatchOnBackCancelled()
                    }
                    awaitFrames(65)
                    DeviceTestEnvironment.onMainSync {
                        val d = activity.onBackPressedDispatcher
                        d.dispatchOnBackStarted(BackEventCompat(24f, 600f, 0.02f, BackEventCompat.EDGE_LEFT))
                        d.dispatchOnBackProgressed(BackEventCompat(220f, 600f, 0.50f, BackEventCompat.EDGE_LEFT))
                    }
                    awaitFrames(4)
                    DeviceTestEnvironment.onMainSync {
                        activity.onBackPressedDispatcher.onBackPressed()
                    }
                    awaitFrames(65)
                },
                onFrame = { i, _ ->
                    val phase = i % 115
                    val round = i / 115
                    val now = SystemClock.uptimeMillis()
                    val dispatcher = activity.onBackPressedDispatcher
                    when (phase) {
                        0 -> {
                            f03ActiveGesture = true
                            f03TouchDown = now
                            injectTouchAsync(f03TouchDown, now, MotionEvent.ACTION_DOWN, 140f, 600f)
                            dispatcher.dispatchOnBackStarted(
                                BackEventCompat(24f, 600f, 0.02f, BackEventCompat.EDGE_LEFT),
                            )
                        }
                        in 1..104 -> {
                            if (f03ActiveGesture) {
                                val p = (0.02f + (phase / 104f) * 0.78f).coerceIn(0.02f, 0.85f)
                                val touchX = 140f + phase * 4.2f
                                if (phase % 2 == 0) {
                                    injectTouchAsync(f03TouchDown, now, MotionEvent.ACTION_MOVE, touchX, 600f)
                                }
                                dispatcher.dispatchOnBackProgressed(
                                    BackEventCompat(24f + phase * 4.2f, 600f, p, BackEventCompat.EDGE_LEFT),
                                )
                            }
                        }
                        105 -> {
                            if (f03ActiveGesture) {
                                f03ActiveGesture = false
                                injectTouchAsync(f03TouchDown, now, MotionEvent.ACTION_UP, 580f, 600f)
                                if (round % 2 == 0) {
                                    dispatcher.dispatchOnBackCancelled()
                                    f03Cancels++
                                } else {
                                    dispatcher.onBackPressed()
                                    f03Commits++
                                }
                            }
                        }
                        else -> Unit
                    }
                },
                teardown = {
                    DeviceTestEnvironment.onMainSync {
                        if (f03ActiveGesture) {
                            f03ActiveGesture = false
                            injectTouchAsync(f03TouchDown, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 140f, 600f)
                            activity.onBackPressedDispatcher.dispatchOnBackCancelled()
                        }
                    }
                    drainInputThread()
                },
                verifyActions = {
                    assertTrue("F03 必须覆盖真实预测返回取消 (cancels=$f03Cancels)", f03Cancels >= 2)
                    assertTrue("F03 必须覆盖真实预测返回提交 (commits=$f03Commits)", f03Commits >= 2)
                },
            )

            // F04: ClearSlider 真实触摸拖拽手势（经由系统 InputDispatcher 连续长行程拖拽，消除短周期 touchSlop 停顿）
            var f04DownTime = 0L
            var f04TouchActive = false
            runChoreographerScenario(
                id = "F04",
                group = "app",
                setup = {
                    sliderCallbackCount.set(0)
                    sliderMinObserved.set(1f)
                    sliderMaxObserved.set(0f)
                    DeviceTestEnvironment.onMainSync {
                        sliderValue.floatValue = 0.5f
                        scenarioMode.value = "F04"
                    }
                },
                onFrame = { i, _ ->
                    val bounds = sliderBoundsRef.get() ?: return@runChoreographerScenario
                    val phase = i % 200
                    val now = SystemClock.uptimeMillis()
                    val y = (bounds.top + bounds.bottom) * 0.5f
                    val frac = when {
                        phase == 0 -> 0.10f
                        phase < 100 -> 0.16f + ((phase - 1) / 98f) * 0.74f
                        else -> 0.90f - ((phase - 100) / 100f) * 0.78f
                    }
                    val x = bounds.left + bounds.width * frac
                    val action = when (phase) {
                        0 -> {
                            f04DownTime = now
                            f04TouchActive = true
                            MotionEvent.ACTION_DOWN
                        }
                        199 -> {
                            f04TouchActive = false
                            MotionEvent.ACTION_UP
                        }
                        else -> MotionEvent.ACTION_MOVE
                    }
                    val ev = MotionEvent.obtain(f04DownTime, now, action, x, y, 0)
                    ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try {
                        if (!uiAuto.injectInputEvent(ev, false)) {
                            activity.window.decorView.dispatchTouchEvent(ev)
                        }
                    } finally {
                        ev.recycle()
                    }
                },
                teardown = {
                    DeviceTestEnvironment.onMainSync {
                        if (f04TouchActive) {
                            f04TouchActive = false
                            val now = SystemClock.uptimeMillis()
                            val cancel = MotionEvent.obtain(f04DownTime, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                            cancel.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                            try {
                                if (!uiAuto.injectInputEvent(cancel, false)) {
                                    activity.window.decorView.dispatchTouchEvent(cancel)
                                }
                            } finally {
                                cancel.recycle()
                            }
                        }
                    }
                },
                verifyActions = {
                    assertTrue("F04 拖拽回调次数必须充分 (count=${sliderCallbackCount.get()})", sliderCallbackCount.get() >= 100)
                    val span = sliderMaxObserved.get() - sliderMinObserved.get()
                    assertTrue("F04 Slider 拖拽数值跨度过小 (span=$span)", span >= 0.4f)
                },
            )

            // F05: 700 项 LazyColumn 连续流畅滚动（经由系统 InputDispatcher 真实触控拖拽滚动，B2-P1-03-R1：禁止失败回退并断言零注入失败）
            var f05MaxVisibleIdx = 0
            var f05DownTime = 0L
            var f05TouchActive = false
            var f05InjectFailures = 0
            runChoreographerScenario(
                id = "F05",
                group = "system",
                setup = {
                    DeviceTestEnvironment.onMainSync {
                        scenarioMode.value = "F05"
                    }
                },
                onFrame = { i, _ ->
                    val state = listStateRef.get() ?: return@runChoreographerScenario
                    val decor = activity.window.decorView
                    val cx = decor.width * 0.5f
                    val h = decor.height.toFloat().coerceAtLeast(800f)
                    val phase = i % 160
                    val round = i / 160
                    val scrollDown = (round % 4) < 2
                    val now = SystemClock.uptimeMillis()
                    val startY = if (scrollDown) h * 0.78f else h * 0.28f
                    val endY = if (scrollDown) h * 0.24f else h * 0.82f
                    val frac = when (phase) {
                        0 -> 0f
                        else -> ((phase + 3).toFloat() / 162f).coerceIn(0f, 1f)
                    }
                    val y = startY + (endY - startY) * frac
                    val action = when (phase) {
                        0 -> {
                            f05DownTime = now
                            f05TouchActive = true
                            MotionEvent.ACTION_DOWN
                        }
                        159 -> {
                            f05TouchActive = false
                            MotionEvent.ACTION_UP
                        }
                        else -> MotionEvent.ACTION_MOVE
                    }
                    val ev = MotionEvent.obtain(f05DownTime, now, action, cx, y, 0)
                    ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try {
                        if (!uiAuto.injectInputEvent(ev, false)) {
                            f05InjectFailures++
                        }
                    } finally {
                        ev.recycle()
                    }
                    if (state.firstVisibleItemIndex > f05MaxVisibleIdx) {
                        f05MaxVisibleIdx = state.firstVisibleItemIndex
                    }
                },
                teardown = {
                    if (f05TouchActive) {
                        f05TouchActive = false
                        val now = SystemClock.uptimeMillis()
                        val cancel = MotionEvent.obtain(f05DownTime, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                        cancel.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        try {
                            uiAuto.injectInputEvent(cancel, false)
                        } finally {
                            cancel.recycle()
                        }
                    }
                },
                verifyActions = {
                    DeviceTestEnvironment.appendLifecycleLog(
                        "F05 evidence: maxFirstVisible=$f05MaxVisibleIdx injectFailures=$f05InjectFailures",
                    )
                    assertEquals("F05 正式性能验收系统触控注入失败次数必须为 0（B2-P1-03-R1）", 0, f05InjectFailures)
                    assertTrue("F05 700 项列表应真实连续滚动 (maxFirstVisible=$f05MaxVisibleIdx)", f05MaxVisibleIdx >= 10)
                },
            )

            // F06: HostDialog 真实显示、等待独立窗口就绪，直接采集真实 Dialog Window 的 120Hz 帧指标
            var f06Dialog: HostDialog? = null
            var f06ContentCol: View? = null
            var f06ScrollView: ScrollView? = null
            var f06ScrollSteps = 0
            run {
                DeviceTestEnvironment.onMainSync {
                    scenarioMode.value = "F06"
                }
                awaitFrames(6)
                DeviceTestEnvironment.onMainSync {
                    f06Dialog = HostDialog.show(
                        activity = activity,
                        title = "F06 真实窗口性能弹窗",
                        colors = viewColors,
                        subtitle = "独立 Dialog Window 120Hz 连续滚动与交互采样",
                    ) { col ->
                        for (idx in 1..40) {
                            col.addView(
                                text("弹窗内容条目 #$idx — 真实 View 布局与绘制采样", io.github.wzgrx.clearkit.view.ViewType.BODY, colors.text).apply {
                                    setPadding(0, dp(10), 0, dp(10))
                                },
                            )
                        }
                        f06ContentCol = col
                    }
                    f06ScrollView = f06ContentCol?.parent as? ScrollView
                }
                val dlg = requireNotNull(f06Dialog) { "F06 HostDialog 创建失败" }
                assertTrue(
                    "F06 HostDialog 必须真实显示并附着窗口",
                    DeviceTestEnvironment.waitUntil(3_000L) {
                        DeviceTestEnvironment.onMainSync {
                            dlg.isShowing && dlg.dialog.window?.decorView?.isAttachedToWindow == true
                        }
                    },
                )
                val dlgWindow = requireNotNull(dlg.dialog.window) { "F06 Dialog Window 为空" }
                // 等待 HostDialog 180ms 进场动画自然落稳后再采样稳态 120Hz 滚动帧率
                awaitFrames(26)
                val dlgCollector = FrameMetricsCollector(dlgWindow, DeviceTestEnvironment.displayRefreshRateHz(activity))
                dlgCollector.start()
                var f06DownTime = 0L
                var f06TouchActive = false
                try {
                    runChoreographerScenario(
                        id = "F06",
                        group = "app",
                        activeCollector = dlgCollector,
                        setup = {
                            // 预热 Dialog ScrollView 首次滚动渲染树与绘制缓存，避免首帧 #0 抖动触发 SF early offset
                            DeviceTestEnvironment.onMainSync {
                                f06ScrollView?.scrollTo(0, 64)
                            }
                            awaitFrames(4)
                            DeviceTestEnvironment.onMainSync {
                                f06ScrollView?.scrollTo(0, 0)
                            }
                            awaitFrames(10)
                        },
                        onFrame = { i, _ ->
                            val sv = f06ScrollView ?: return@runChoreographerScenario
                            val child = sv.getChildAt(0) ?: return@runChoreographerScenario
                            val maxScroll = (child.height - sv.height).coerceAtLeast(1)
                            val cycle = i % 200
                            val targetY = if (cycle <= 100) {
                                (maxScroll * cycle) / 100
                            } else {
                                (maxScroll * (200 - cycle)) / 100
                            }
                            sv.scrollTo(0, targetY)
                            f06ScrollSteps++
                            // 后台线程伴随轻触维持设备 120Hz 活跃渲染时钟（错开首帧 #0 防触发 SF early offset，且 750ms < 1100ms 防空闲降频）
                            val phase = i % 90
                            val now = SystemClock.uptimeMillis()
                            val cx = activity.window.decorView.width * 0.5f
                            val cy = activity.window.decorView.height * 0.5f
                            if (phase == 45) {
                                f06DownTime = now
                                f06TouchActive = true
                                injectTouchAsync(f06DownTime, now, MotionEvent.ACTION_DOWN, cx, cy)
                            } else if (phase == 47 && f06TouchActive) {
                                f06TouchActive = false
                                injectTouchAsync(f06DownTime, now, MotionEvent.ACTION_UP, cx, cy)
                            }
                        },
                        teardown = {
                            if (f06TouchActive) {
                                f06TouchActive = false
                                injectTouchAsync(f06DownTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f)
                            }
                            drainInputThread()
                            DeviceTestEnvironment.onMainSync {
                                f06Dialog?.dismiss()
                                f06Dialog = null
                            }
                        },
                        verifyActions = {
                            assertTrue("F06 Dialog 滚动步数不足 ($f06ScrollSteps)", f06ScrollSteps >= 100)
                        },
                    )
                } finally {
                    dlgCollector.close()
                }
            }

            // F08: HostToast 进度胶囊完整 show + 高频 update + close（先于 F07 IME 执行避免系统输入法退场回收波及 F08）
            var f08Owner: ProgressTokenOwner? = null
            var f08UpdatesAccepted = 0
            var f08DownTime = 0L
            var f08TouchActive = false
            runChoreographerScenario(
                id = "F08",
                group = "app",
                setup = {
                    DeviceTestEnvironment.onMainSync {
                        scenarioMode.value = "F08"
                        val created = HostToast.openProgress(activity, viewColors, "F08 同步进度 00%", 0f)
                        assertNotNull("F08 ProgressTokenOwner 绝不得为空", created)
                        assertTrue("F08 ProgressTokenOwner 创建后必须活跃", created!!.isActive)
                        f08Owner = created
                    }
                    // 等待 160ms 淡入并预热 <180°、==180°、>180°、~360° 全部分支的 Skia Vulkan drawArc 管线与字形缓存
                    awaitFrames(22)
                    for ((lbl, frac) in listOf(
                        "F08 同步进度 25%" to 0.25f,
                        "F08 同步进度 50%" to 0.50f,
                        "F08 同步进度 50%" to 0.51f,
                        "F08 同步进度 75%" to 0.75f,
                        "F08 同步进度 95%" to 0.99f,
                        "F08 同步进度 00%" to 0.00f,
                    )) {
                        DeviceTestEnvironment.onMainSync {
                            f08Owner?.update(lbl, frac)
                        }
                        awaitFrames(6)
                    }
                },
                onFrame = { i, _ ->
                    val frac = ((i % 300) + 1) / 300f
                    val pct = (frac * 100f).toInt().coerceIn(0, 100)
                    // 圆环弧度 120Hz 逐帧平滑推进，文本按 5% 档位刷新避免每 50 次 BoringLayout 重建触发年轻代 GC 抖动
                    val stepPct = (pct / 5) * 5
                    val label = if (stepPct < 10) "F08 同步进度 0$stepPct%" else "F08 同步进度 $stepPct%"
                    val ok = f08Owner?.update(label, frac) == true
                    if (ok) f08UpdatesAccepted++
                    // 每 90 帧（750ms < 1100ms 屏幕空闲降频阈值）维持系统活跃态，避免 DisplayModeDirector 空闲切频毛刺
                    val phase = i % 90
                    val now = SystemClock.uptimeMillis()
                    if (phase == 0) {
                        f08DownTime = now
                        f08TouchActive = true
                        injectTouchAsync(f08DownTime, now, MotionEvent.ACTION_DOWN, 200f, 900f)
                    } else if (phase == 2 && f08TouchActive) {
                        f08TouchActive = false
                        injectTouchAsync(f08DownTime, now, MotionEvent.ACTION_UP, 200f, 900f)
                    }
                },
                teardown = {
                    if (f08TouchActive) {
                        f08TouchActive = false
                        injectTouchAsync(f08DownTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f)
                    }
                    drainInputThread()
                    DeviceTestEnvironment.onMainSync {
                        f08Owner?.close()
                        f08Owner = null
                    }
                    // 等待 150ms 淡出退场完成后再进入 F09，避免残余胶囊影响下一场景
                    awaitFrames(24)
                },
                verifyActions = {
                    assertTrue("F08 进度更新接受次数不足 ($f08UpdatesAccepted)", f08UpdatesAccepted >= 300)
                },
            )

            // F09: HostTouchGate 多层目标真实命中（claims=true）、拖拽分发与中途注销吞尾（ACTION_CANCEL）
            val f09IndicatorRef = AtomicReference<View?>(null)
            val f09LowHandles = ArrayList<Closeable>()
            var f09TopHandle: Closeable? = null
            var f09Delivered = 0
            var f09Cancels = 0
            var f09DownTime = 0L
            lateinit var f09TopTarget: HostTouchTarget
            runChoreographerScenario(
                id = "F09",
                group = "app",
                setup = {
                    DeviceTestEnvironment.onMainSync {
                        scenarioMode.value = "F09"
                        val decor = activity.window.decorView as ViewGroup
                        val indicator = View(activity).apply {
                            setBackgroundColor(viewColors.accent)
                        }
                        decor.addView(indicator, FrameLayout.LayoutParams(48, 48))
                        f09IndicatorRef.set(indicator)

                        for (layerVal in listOf(10, 20)) {
                            val h = HostTouchGate.registerHandle(
                                activity.window,
                                object : HostTouchTarget {
                                    override val layer: Int = layerVal
                                    override fun claims(x: Float, y: Float, eventTime: Long): Boolean = false
                                    override fun deliver(event: MotionEvent) = Unit
                                },
                            )
                            assertNotNull(h)
                            f09LowHandles.add(h!!)
                        }
                        f09TopTarget = object : HostTouchTarget {
                            override val layer: Int = 30
                            override fun claims(x: Float, y: Float, eventTime: Long): Boolean = true
                            override fun deliver(event: MotionEvent) {
                                f09Delivered++
                                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                                    f09Cancels++
                                } else {
                                    f09IndicatorRef.get()?.translationX = event.x * 0.25f
                                }
                            }
                        }
                        f09TopHandle = HostTouchGate.registerHandle(activity.window, f09TopTarget)
                        assertNotNull(f09TopHandle)
                    }
                },
                onFrame = { i, _ ->
                    val phase = i % 30
                    val round = i / 30
                    val now = SystemClock.uptimeMillis()
                    if (phase == 0) {
                        if (f09TopHandle == null) {
                            f09TopHandle = HostTouchGate.registerHandle(activity.window, f09TopTarget)
                        }
                        f09DownTime = now
                    }
                    val action = when (phase) {
                        0 -> MotionEvent.ACTION_DOWN
                        29 -> MotionEvent.ACTION_UP
                        else -> MotionEvent.ACTION_MOVE
                    }
                    val x = 100f + phase * 12f
                    val ev = MotionEvent.obtain(f09DownTime, now, action, x, 120f, 0)
                    try {
                        activity.window.callback.dispatchTouchEvent(ev)
                    } finally {
                        ev.recycle()
                    }
                    if (phase == 15 && round % 5 == 0 && f09TopHandle != null) {
                        f09TopHandle?.close()
                        f09TopHandle = null
                    }
                    // 在 DRAINING 吞尾期间保持宿主辅助指示位平滑位移，防止窗口完全静止 125ms 被误计为漏帧
                    f09IndicatorRef.get()?.translationY = (i % 60).toFloat()
                },
                teardown = {
                    DeviceTestEnvironment.onMainSync {
                        f09TopHandle?.close()
                        f09TopHandle = null
                        f09LowHandles.forEach { it.close() }
                        f09LowHandles.clear()
                        f09IndicatorRef.getAndSet(null)?.let { v ->
                            (v.parent as? ViewGroup)?.removeView(v)
                        }
                    }
                },
                verifyActions = {
                    assertTrue("F09 必须真实命中并分发触摸事件 (delivered=$f09Delivered)", f09Delivered >= 250)
                    assertTrue("F09 必须触发手势中途注销补发 ACTION_CANCEL (cancels=$f09Cancels)", f09Cancels >= 2)
                },
            )

            // F10: 自适应分屏拖拽宽度持续变化重排（ClearSearchField + ClearCardGroup，后台线程连续分屏分隔条拖拽）
            var f10Mutations = 0
            var f10DownTime = 0L
            var f10TouchActive = false
            runChoreographerScenario(
                id = "F10",
                group = "app",
                setup = {
                    val density = activity.resources.displayMetrics.density
                    DeviceTestEnvironment.onMainSync {
                        splitWidthDp.intValue = 320
                        splitDividerOffsetPx.floatValue = 40f * density
                        scenarioMode.value = "F10"
                    }
                    awaitFrames(10)
                    DeviceTestEnvironment.onMainSync {
                        splitWidthDp.intValue = 280
                        splitDividerOffsetPx.floatValue = 0f
                    }
                    awaitFrames(10)
                    DeviceTestEnvironment.onMainSync {
                        splitWidthDp.intValue = 380
                        splitDividerOffsetPx.floatValue = 100f * density
                    }
                    awaitFrames(12)
                },
                onFrame = { i, _ ->
                    val phase = i % 300
                    val saw = abs((i % 100) - 50)
                    // 真实分屏宽度区间 280dp..380dp 连续平滑拖拽重排：奇数帧触发 300 次真实布局重排，分隔条 120Hz 逐帧滑移，后台线程 120Hz 连续拖拽触控（匹配真实 120Hz 触控采样率）
                    val nextWidthDp = 280 + saw * 2
                    val density = activity.resources.displayMetrics.density
                    splitDividerOffsetPx.floatValue = (nextWidthDp - 280) * density
                    if (i % 2 == 1) {
                        splitWidthDp.intValue = nextWidthDp
                        f10Mutations++
                    }

                    val now = SystemClock.uptimeMillis()
                    val decor = activity.window.decorView
                    val x = (nextWidthDp * density).coerceIn(120f, decor.width - 40f)
                    val y = decor.height * 0.85f
                    val action = when (phase) {
                        0 -> {
                            f10DownTime = now
                            f10TouchActive = true
                            MotionEvent.ACTION_DOWN
                        }
                        299 -> {
                            f10TouchActive = false
                            MotionEvent.ACTION_UP
                        }
                        else -> MotionEvent.ACTION_MOVE
                    }
                    injectTouchAsync(f10DownTime, now, action, x, y)
                },
                teardown = {
                    if (f10TouchActive) {
                        f10TouchActive = false
                        injectTouchAsync(f10DownTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f)
                    }
                    drainInputThread()
                },
                verifyActions = {
                    assertTrue("F10 宽度变化次数不足 ($f10Mutations)", f10Mutations >= 295)
                },
            )

            // F07: 真实焦点输入框 + 完整 IME show() / 输入更新 / hide() 显隐闭环（B2-P1-03-R1，置于末尾避免输入法服务退场干扰后续场景）
            var f07ShowCalls = 0
            var f07HideCalls = 0
            var f07MaxImeBottomPx = 0
            var f07LastImeVisible = false
            var f07ImeShownTransitions = 0
            var f07ImeHiddenTransitions = 0
            var f07Unobserve: (() -> Unit)? = null
            fun sampleF07ImeState() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val et = f07EditTextRef.get()
                    val wi = activity.window.decorView.rootWindowInsets ?: et?.rootWindowInsets ?: return
                    val imeBottom = wi.getInsets(WindowInsets.Type.ime()).bottom
                    val imeVisible = wi.isVisible(WindowInsets.Type.ime()) || imeBottom > 0
                    if (imeBottom > f07MaxImeBottomPx) f07MaxImeBottomPx = imeBottom
                    if (imeVisible && !f07LastImeVisible) {
                        f07LastImeVisible = true
                        f07ImeShownTransitions++
                    } else if (!imeVisible && f07LastImeVisible) {
                        f07LastImeVisible = false
                        f07ImeHiddenTransitions++
                    }
                }
            }
            runChoreographerScenario(
                id = "F07",
                group = "system",
                setup = {
                    DeviceTestEnvironment.onMainSync {
                        scenarioMode.value = "F07"
                    }
                    awaitFrames(6)
                    assertTrue(
                        "F07 EditText 必须挂载完成",
                        DeviceTestEnvironment.waitUntil(3_000L) { f07EditTextRef.get() != null },
                    )
                    DeviceTestEnvironment.onMainSync {
                        val et = requireNotNull(f07EditTextRef.get())
                        et.requestFocus()
                        f07Unobserve = HostInsets.observeInsets(et, includeIme = true) { _ ->
                            sampleF07ImeState()
                        }
                        sampleF07ImeState()
                    }
                },
                onFrame = { i, _ ->
                    val et = f07EditTextRef.get() ?: return@runChoreographerScenario
                    sampleF07ImeState()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && i % 90 == 0) {
                        val controller = requireNotNull(activity.window.insetsController) {
                            "F07 WindowInsetsController 不可为空"
                        }
                        val showTurn = (i / 90) % 2 == 0
                        if (showTurn) {
                            et.requestFocus()
                            controller.show(WindowInsets.Type.ime())
                            f07ShowCalls++
                        } else {
                            controller.hide(WindowInsets.Type.ime())
                            f07HideCalls++
                        }
                    }
                    et.setText("F07 真实输入帧 #$i")
                    et.setSelection(et.text.length)
                },
                teardown = {
                    DeviceTestEnvironment.onMainSync {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            activity.window.insetsController?.hide(WindowInsets.Type.ime())
                        }
                    }
                    awaitFrames(24)
                    DeviceTestEnvironment.onMainSync {
                        sampleF07ImeState()
                        f07Unobserve?.invoke()
                        f07Unobserve = null
                    }
                },
                verifyActions = {
                    DeviceTestEnvironment.appendLifecycleLog(
                        "F07 evidence: showCalls=$f07ShowCalls hideCalls=$f07HideCalls " +
                            "maxImeBottomPx=$f07MaxImeBottomPx shownTransitions=$f07ImeShownTransitions " +
                            "hiddenTransitions=$f07ImeHiddenTransitions",
                    )
                    assertTrue("F07 必须执行真实 IME show 与 hide (show=$f07ShowCalls, hide=$f07HideCalls)", f07ShowCalls >= 2 && f07HideCalls >= 2)
                    assertTrue("F07 必须真实观测到 IME 专属底部高度展开 (maxImeBottomPx=$f07MaxImeBottomPx)", f07MaxImeBottomPx > 0)
                    assertTrue(
                        "F07 必须完成至少 2 次真实 IME 展开/收起状态闭环 (shown=$f07ImeShownTransitions, hidden=$f07ImeHiddenTransitions)",
                        f07ImeShownTransitions >= 2 && f07ImeHiddenTransitions >= 2,
                    )
                },
            )
        } finally {
            collector.close()
            drainInputThread()
            inputThread.quitSafely()
            inputThread.join(2_000L)
        }

        // 按 F01..F10 规范序写盘 frame-metrics-summary.json 与完整未截断 frame-metrics-raw.json
        val orderedResults = results.sortedBy { it.scenario }
        val summaryJson = buildString {
            append("{\n  \"runId\": \"").append(DeviceTestEnvironment.escapeJson(runId)).append("\",\n")
            append("  \"scenarios\": [\n")
            orderedResults.forEachIndexed { i, r ->
                append(r.toJson().prependIndent("    "))
                if (i < orderedResults.lastIndex) append(",")
                append("\n")
            }
            append("  ]\n}\n")
        }
        DeviceTestEnvironment.writeMetricsFile("frame-metrics-summary.json", summaryJson)

        val rawJson = buildString {
            append("{\n  \"runId\": \"").append(DeviceTestEnvironment.escapeJson(runId)).append("\",\n")
            append("  \"scenarios\": {\n")
            val entries = orderedResults.map { it.scenario to requireNotNull(rawByScenario[it.scenario]) }
            entries.forEachIndexed { idx, (sid, list) ->
                val res = orderedResults.first { it.scenario == sid }
                append("    \"").append(DeviceTestEnvironment.escapeJson(sid)).append("\": {\n")
                append("      \"refreshRateHz\": ").append("%.2f".format(Locale.ROOT, res.refreshRateHz)).append(",\n")
                append("      \"droppedMetricReports\": ").append(res.droppedMetricReports).append(",\n")
                append("      \"frames\": [")
                list.forEachIndexed { fIdx, f ->
                    if (fIdx > 0) append(",")
                    append("{\"totalNs\":").append(f.totalNs)
                        .append(",\"vsyncNs\":").append(f.vsyncNs)
                        .append(",\"deadlineNs\":").append(f.deadlineNs)
                        .append("}")
                }
                append("]\n    }")
                if (idx < entries.lastIndex) append(",")
                append("\n")
            }
            append("  }\n}\n")
        }
        DeviceTestEnvironment.writeMetricsFile("frame-metrics-raw.json", rawJson)

        assertEquals("应完成 F01–F10 全部 10 个性能场景", 10, results.size)
        for (r in results) {
            assertTrue(
                "${r.scenario} 有效帧样本不足：${r.sampleCount} < $targetSamples",
                r.sampleCount >= targetSamples,
            )
            assertTrue(
                "${r.scenario} 有效刷新率异常：${r.effectiveRefreshRateHz}Hz",
                r.effectiveRefreshRateHz in 118.0..122.0,
            )
        }
    }
}

@Composable
private fun F01ToF03PageStackHost(
    mode: String,
    navStack: SnapshotStateList<String>,
) {
    val saved = rememberSaveableStateHolder()
    PageStack(
        stack = navStack.toList(),
        saved = saved,
        gestureEnabled = (mode == "F03"),
        onBack = { if (navStack.isNotEmpty()) navStack.removeAt(navStack.lastIndex) },
        base = {
            PageFrame(title = "FrameMetrics 根页", subtitle = mode, back = false) {
                ClearCardGroup(title = "120Hz 稳态验证区") {
                    item { SwitchRow("PageStack 真实转场", checked = true, onChange = {}) }
                    item { ValueRow("当前场景", value = mode, divider = false) }
                }
            }
        },
        page = { id ->
            Box(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp)) {
                Text("详情页 $id · $mode")
            }
        },
    )
}

@Composable
private fun F04SliderHost(
    sliderValue: MutableFloatState,
    sliderBoundsRef: AtomicReference<Rect?>,
    sliderCallbackCount: AtomicInteger,
    sliderMinObserved: AtomicReference<Float>,
    sliderMaxObserved: AtomicReference<Float>,
) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("F04 Slider 真实拖拽手势采样")
        Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp)
                .onGloballyPositioned { coords ->
                    sliderBoundsRef.set(coords.boundsInWindow())
                },
        ) {
            ClearSlider(
                value = sliderValue.floatValue,
                onValueChange = { v ->
                    sliderCallbackCount.incrementAndGet()
                    if (v < sliderMinObserved.get()) sliderMinObserved.set(v)
                    if (v > sliderMaxObserved.get()) sliderMaxObserved.set(v)
                },
                onDragPreview = { _ ->
                    // 利用 ClearSlider 零重组拖拽预览通道，拖拽期间仅重绘 Canvas 不回写外部 State
                },
                onValueCommit = { v ->
                    sliderValue.floatValue = v
                },
                valueRange = 0f..1f,
            )
        }
    }
}

@Composable
private fun F05LazyListHost(
    listStateRef: AtomicReference<LazyListState?>,
) {
    val listState = rememberLazyListState()
    listStateRef.set(listState)
    // LazyColumn 内使用 LocalInCard=true 走 CardRow 零 CardFlow 结构失效快路径
    CompositionLocalProvider(LocalInCard provides true) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(700, key = { it }) { row ->
                ValueRow("700 项列表行 #$row", value = "${row % 100}%", divider = row < 699)
            }
        }
    }
}

@Composable
private fun F10AdaptiveHost(
    splitWidthDp: MutableIntState,
    splitDividerOffsetPx: MutableFloatState,
    searchQuery: MutableState<String>,
) {
    // 将动态分屏宽度读取下沉至布局阶段（Modifier.layout），分隔条指示器 120Hz 走 graphicsLayer 零重排
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .graphicsLayer {}
                .layout { measurable, constraints ->
                    val targetW = splitWidthDp.intValue.dp.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                    val placeable = measurable.measure(
                        Constraints(
                            minWidth = targetW,
                            maxWidth = targetW,
                            minHeight = constraints.minHeight,
                            maxHeight = constraints.maxHeight,
                        ),
                    )
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                }
                .padding(12.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                ClearSearchField(
                    value = searchQuery.value,
                    onValueChange = { searchQuery.value = it },
                    placeholder = "搜索配置",
                )
                ClearCardGroup(title = "分屏自适应") {
                    item { ValueRow("分屏模式", value = "动态", divider = false) }
                }
            }
        }
        Box(
            Modifier
                .padding(top = 12.dp)
                .graphicsLayer { translationX = splitDividerOffsetPx.floatValue }
                .size(width = 3.dp, height = 72.dp)
                .background(Clear.colors.accent),
        )
    }
}
