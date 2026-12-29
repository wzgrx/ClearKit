package io.github.wzgrx.clearkit.catalog.perf

import android.content.Context
import android.graphics.Insets
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.catalog.DeviceTestEnvironment
import io.github.wzgrx.clearkit.catalog.DeviceTestHostActivity
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.ClearSlider
import io.github.wzgrx.clearkit.ui.components.LocalCardFlow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.PageStack
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * B2-P1-04 独立重组、IME Insets 监听安装次数与 CardFlow 收敛真实审计测试类：
 * 与正式 120Hz `FrameMetricsDeviceTest` 物理隔离在不同测试类，确保 `createAndroidComposeRule`
 * 测试时钟与 EspressoLink 探针绝不污染生产帧耗时数据。
 */
@RunWith(AndroidJUnit4::class)
class ComposeRecompositionAuditDeviceTest {
    companion object {
        @JvmStatic
        @org.junit.BeforeClass
        fun prepareHostLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<DeviceTestHostActivity>()

    @Test
    fun auditComposeSteadyStateRecompositions() {
        val activity = composeRule.activity
        val runId = DeviceTestEnvironment.runId()

        val pageCounter = RecompositionCounter()
        val sliderPageCounter = RecompositionCounter()
        val cardFlowCounter = RecompositionCounter()

        val auditStage = mutableStateOf("PAGESTACK")
        val navStack = mutableStateListOf<String>()
        val pageStackEntered = AtomicInteger(0)
        val pageStackExited = AtomicInteger(0)
        val sliderState = mutableFloatStateOf(0.2f)
        val sliderBoundsRef = AtomicReference<Rect?>(null)
        val sliderDragEvents = AtomicInteger(0)
        val flowItems = mutableStateListOf("A" to true, "B" to true, "C" to false)

        composeRule.setContent {
            val saved = rememberSaveableStateHolder()
            ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                when (auditStage.value) {
                    "PAGESTACK" -> {
                        PageStack(
                            stack = navStack.toList(),
                            saved = saved,
                            gestureEnabled = true,
                            onBack = { if (navStack.isNotEmpty()) navStack.removeAt(navStack.lastIndex) },
                            base = {
                                FixedAuditPageContent(pageCounter)
                            },
                            page = { id ->
                                DisposableEffect(id) {
                                    pageStackEntered.incrementAndGet()
                                    onDispose { pageStackExited.incrementAndGet() }
                                }
                                PageFrame(title = "二级页 $id", subtitle = "审计", back = false) {
                                    Text("转场二级页 $id")
                                }
                            },
                        )
                    }
                    "SLIDER" -> {
                        Column(Modifier.fillMaxSize().padding(16.dp)) {
                            FixedAuditSliderSibling(sliderPageCounter)
                            SliderAuditBox(
                                valueState = sliderState,
                                onBounds = { sliderBoundsRef.set(it) },
                                onChanged = { sliderDragEvents.incrementAndGet() },
                            )
                        }
                    }
                    "CARDFLOW" -> {
                        val flow = remember { CardFlow() }
                        CompositionLocalProvider(LocalCardFlow provides flow) {
                            Column(Modifier.fillMaxSize().padding(16.dp)) {
                                SideEffect { cardFlowCounter.recompositions.incrementAndGet() }
                                for ((label, div) in flowItems) {
                                    ValueRow(title = "流式项 $label", value = if (div) "含分割线" else "收口", divider = div)
                                }
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 真实 PageStack 动画期间固定内容零额外重组/测量审计
        assertTrue("PageStack 根页初始应已真实组合", pageCounter.recompositions.get() >= 1)
        assertTrue("PageStack 根页初始应已真实测量", pageCounter.measures.get() >= 1)
        pageCounter.reset()

        repeat(2) { round ->
            DeviceTestEnvironment.onMainSync { navStack.add("audit-p-$round") }
            composeRule.waitForIdle()
            DeviceTestEnvironment.onMainSync { if (navStack.isNotEmpty()) navStack.removeAt(navStack.lastIndex) }
            composeRule.waitForIdle()
        }
        assertTrue("PageStack 二级页必须真实进入至少 2 次 (entered=${pageStackEntered.get()})", pageStackEntered.get() >= 2)
        assertTrue("PageStack 二级页必须真实退出至少 2 次 (exited=${pageStackExited.get()})", pageStackExited.get() >= 2)
        val pageStackTransitions = pageStackEntered.get() + pageStackExited.get()
        val extraPageRecomp = pageCounter.recompositions.get()
        val extraPageMeasures = pageCounter.measures.get()

        // 2. 真实 ClearSlider 触摸拖拽期间外部无关子树零额外重组审计
        DeviceTestEnvironment.onMainSync { auditStage.value = "SLIDER" }
        composeRule.waitForIdle()
        assertTrue("Slider 外部子树初始应已真实组合", sliderPageCounter.recompositions.get() >= 1)
        sliderPageCounter.reset()
        sliderDragEvents.set(0)

        val bounds = requireNotNull(sliderBoundsRef.get()) { "未能获取 ClearSlider 真实窗口坐标" }
        val downTime = SystemClock.uptimeMillis()
        val cy = (bounds.top + bounds.bottom) * 0.5f
        DeviceTestEnvironment.onMainSync {
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, bounds.left + bounds.width * 0.1f, cy, 0)
            try {
                activity.window.decorView.dispatchTouchEvent(down)
            } finally {
                down.recycle()
            }
        }
        for (step in 1..20) {
            val frac = 0.1f + (step / 20f) * 0.8f
            val x = bounds.left + bounds.width * frac
            DeviceTestEnvironment.onMainSync {
                val move = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x, cy, 0)
                try {
                    activity.window.decorView.dispatchTouchEvent(move)
                } finally {
                    move.recycle()
                }
            }
            composeRule.waitForIdle()
        }
        DeviceTestEnvironment.onMainSync {
            val up = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, bounds.left + bounds.width * 0.9f, cy, 0)
            try {
                activity.window.decorView.dispatchTouchEvent(up)
            } finally {
                up.recycle()
            }
        }
        composeRule.waitForIdle()
        val extraSliderPageRecomp = sliderPageCounter.recompositions.get()
        val sliderEventsObserved = sliderDragEvents.get()

        // 3. 真实 IME Insets 监听安装计数审计
        val imeCallbacksObserved = AtomicInteger(0)
        var insetsReinstallsDuringIme = -1
        DeviceTestEnvironment.onMainSync {
            val decor = activity.window.decorView as ViewGroup
            val probeView = InsetsInstallCountingView(activity)
            decor.addView(probeView, FrameLayout.LayoutParams(16, 16))
            val unobserve = HostInsets.observeInsets(probeView, includeIme = true) {
                imeCallbacksObserved.incrementAndGet()
            }
            try {
                assertTrue("初始绑定必须实际安装至少 1 次平台 Insets 监听", probeView.installCount.get() >= 1)
                probeView.installCount.set(0)
                val heights = listOf(120, 260, 420, 580, 720, 560, 380, 200, 60, 0)
                for (h in heights) {
                    val insets = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        WindowInsets.Builder()
                            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, h))
                            .build()
                    } else {
                        WindowInsets.Builder().build()
                    }
                    probeView.dispatchApplyWindowInsets(insets)
                }
                insetsReinstallsDuringIme = probeView.installCount.get()
            } finally {
                unobserve()
                decor.removeView(probeView)
            }
        }

        // 4. 真实 CardFlow 动态插入/切换分割线/删除收敛审计（B2-P1-04-R1：逐次断言 passes in 1..6，杜绝 [1,0,0,0] 假绿）
        DeviceTestEnvironment.onMainSync { auditStage.value = "CARDFLOW" }
        composeRule.waitForIdle()
        var cardFlowMutations = 0
        var maxPassesPerMutation = 0
        var allMutationsWithinBounds = true

        fun mutateAndMeasure(mutation: () -> Unit) {
            cardFlowCounter.reset()
            DeviceTestEnvironment.onMainSync { mutation() }
            composeRule.waitForIdle()
            val passes = cardFlowCounter.recompositions.get()
            assertTrue(
                "CardFlow 第 ${cardFlowMutations + 1} 次结构变更重组轮次必须落在 1..6（实得 $passes）",
                passes in 1..6,
            )
            if (passes !in 1..6) allMutationsWithinBounds = false
            if (passes > maxPassesPerMutation) maxPassesPerMutation = passes
            cardFlowMutations++
        }

        mutateAndMeasure { flowItems.add(1, "INSERTED" to true) }
        mutateAndMeasure { flowItems[2] = "B" to false }
        mutateAndMeasure { flowItems.removeAt(1) }
        mutateAndMeasure { flowItems[1] = "B" to true }

        cardFlowCounter.reset()
        SystemClock.sleep(100)
        composeRule.waitForIdle()
        val postSettleRecomps = cardFlowCounter.recompositions.get()
        val cardFlowConverged = (cardFlowMutations == 4) &&
            allMutationsWithinBounds &&
            (maxPassesPerMutation in 1..6) &&
            (postSettleRecomps == 0)

        val recompJson = """
            {
              "runId": "${DeviceTestEnvironment.escapeJson(runId)}",
              "pageStackFixedContentExtraRecompositions": $extraPageRecomp,
              "pageStackFixedContentExtraMeasures": $extraPageMeasures,
              "pageStackTransitionsSampled": $pageStackTransitions,
              "sliderWholePageRecompositions": $extraSliderPageRecomp,
              "sliderDragEventsSampled": $sliderEventsObserved,
              "insetsListenerReinstallsDuringIme": $insetsReinstallsDuringIme,
              "imeInsetsCallbacksObserved": ${imeCallbacksObserved.get()},
              "cardFlowMutationsTested": $cardFlowMutations,
              "cardFlowMaxPassesPerMutation": $maxPassesPerMutation,
              "cardFlowPostSettleRecompositions": $postSettleRecomps,
              "cardFlowConverged": $cardFlowConverged
            }
        """.trimIndent() + "\n"
        DeviceTestEnvironment.writeMetricsFile("compose-recomposition.json", recompJson)

        assertTrue("PageStack 必须真实采样转场次数", pageStackTransitions >= 4)
        assertEquals("真实 PageStack 动画区间固定内容页额外重组必须为 0", 0, extraPageRecomp)
        assertEquals("真实 PageStack 动画区间固定内容页额外测量必须为 0", 0, extraPageMeasures)
        assertTrue("Slider 必须真实采样拖拽回调", sliderEventsObserved >= 10)
        assertEquals("Slider 拖拽期间无关复杂子树额外重组必须为 0", 0, extraSliderPageRecomp)
        assertTrue("IME Insets 回调必须真实触发", imeCallbacksObserved.get() >= 10)
        assertEquals("IME 变化期间 Insets 监听重复安装次数必须为 0", 0, insetsReinstallsDuringIme)
        assertTrue(
            "CardFlow 动态变更必须在有限轮次内收敛 (mutations=$cardFlowMutations, maxPasses=$maxPassesPerMutation, postSettle=$postSettleRecomps)",
            cardFlowConverged,
        )
    }
}

private class InsetsInstallCountingView(context: Context) : View(context) {
    val installCount = AtomicInteger(0)

    override fun setOnApplyWindowInsetsListener(listener: OnApplyWindowInsetsListener?) {
        if (listener != null) {
            installCount.incrementAndGet()
        }
        super.setOnApplyWindowInsetsListener(listener)
    }

    override fun setWindowInsetsAnimationCallback(callback: WindowInsetsAnimation.Callback?) {
        if (callback != null) {
            installCount.incrementAndGet()
        }
        super.setWindowInsetsAnimationCallback(callback)
    }
}

@Composable
private fun FixedAuditPageContent(counter: RecompositionCounter) {
    SideEffect { counter.recompositions.incrementAndGet() }
    Box(Modifier.fillMaxWidth().countMeasures(counter).padding(12.dp)) {
        Text("真实 PageStack 固定根页内容（零额外重组/测量审计）")
    }
}

@Composable
private fun FixedAuditSliderSibling(counter: RecompositionCounter) {
    SideEffect { counter.recompositions.incrementAndGet() }
    Text("Slider 无关外部子树（零额外重组审计）")
}

@Composable
private fun SliderAuditBox(
    valueState: MutableFloatState,
    onBounds: (Rect) -> Unit,
    onChanged: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp)
            .onGloballyPositioned { onBounds(it.boundsInWindow()) },
    ) {
        ClearSlider(
            value = valueState.floatValue,
            onValueChange = {
                valueState.floatValue = it
                onChanged()
            },
            valueRange = 0f..1f,
        )
    }
}
