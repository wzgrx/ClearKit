package io.github.wzgrx.clearkit.catalog

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.graphics.Insets
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostCapsuleConfig
import io.github.wzgrx.clearkit.view.HostContextIsolation
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostFloatingColdStart
import io.github.wzgrx.clearkit.view.HostFloatingLifecycleTracker
import io.github.wzgrx.clearkit.view.HostFloatingPanel
import io.github.wzgrx.clearkit.view.HostFloatingPanelConfig
import io.github.wzgrx.clearkit.view.HostInsets
import io.github.wzgrx.clearkit.view.HostMotionPolicy
import io.github.wzgrx.clearkit.view.HostNavController
import io.github.wzgrx.clearkit.view.HostNavPage
import io.github.wzgrx.clearkit.view.HostNavPanel
import io.github.wzgrx.clearkit.view.HostOverlayStack
import io.github.wzgrx.clearkit.view.HostOverlayTouchTarget
import io.github.wzgrx.clearkit.view.HostPageDelivery
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostSheetMetrics
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToolItem
import io.github.wzgrx.clearkit.view.HostToolPanel
import io.github.wzgrx.clearkit.view.HostToolPanelConfig
import io.github.wzgrx.clearkit.view.HostTouchBox
import io.github.wzgrx.clearkit.view.HostTouchGate
import io.github.wzgrx.clearkit.view.HostTouchTarget
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.HostViewSpring
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/**
 * CK-01 纯 View 真实窗口生命周期组合集成测试套件（v2.7.0）：
 * 在 `:catalog` 测试源集中使用 Robolectric 真实 `ActivityController` / `Dialog` / `Window` / `DecorView` / `Display` / `Configuration`，
 * 自动化实测全部 8 个组合场景（生产 `:clearkit-view` 仍严守零 Compose / 零 AndroidX / 零 `R.*`）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class HostViewWindowLifecycleIntegrationTest {

    private val colors = clearViewColors(ViewAccent.Teal, dark = false)

    @After
    fun tearDown() {
        HostMotionPolicy.reduceMotionOverride = null
    }

    /**
     * 场景 1：`Activity → Dialog → HostSheet` 真实窗口/Dialog 分层返回分发（严禁绕过 Window.Callback 或跨窗口移植 AttachInfo）。
     */
    @Test
    fun scenario01_activityDialogSheetLayeredBackConsumesTopWithoutClosingUnderneath() {
        HostMotionPolicy.reduceMotionOverride = true
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()

        var dialogDismissed = 0
        var sheetDismissed = 0

        val hostDialog = HostDialog.confirm(
            activity = activity,
            title = "宿主设置弹窗",
            message = "底层弹窗在顶层抽屉返回时必须保持打开",
            colors = colors,
            onCancel = { dialogDismissed++ },
            onConfirm = {},
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("HostDialog 应成功显示", hostDialog)
        assertTrue("HostDialog 应处于显示状态", hostDialog!!.isShowing)

        val dialogWindow = requireNotNull(hostDialog.dialog.window) { "HostDialog 必须持有独立 Window" }
        val dialogDecor = dialogWindow.decorView as ViewGroup
        // 触发 Dialog 自身 ViewRootImpl 的真实 WMS 可见性通知（严禁跨窗口借用或移植其他 Activity 的 mAttachInfo）
        assertTrue("Dialog DecorView 必须已通过自身 ViewRootImpl 真实附着窗口", dialogDecor.isAttachedToWindow)
        if (dialogDecor.windowVisibility != View.VISIBLE) {
            val viewRoot = dialogDecor.parent
            assertNotNull("Dialog DecorView 必须挂接在真实 ViewRootImpl 下", viewRoot)
            runCatchingSafe {
                viewRoot.javaClass.getMethod("dispatchAppVisibility", Boolean::class.javaPrimitiveType)
                    .invoke(viewRoot, true)
            }
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(
            "独立 Dialog 显示后其自身 DecorView 必须真实附着并可见 (attached=${dialogDecor.isAttachedToWindow}, winVis=${dialogDecor.windowVisibility}, vis=${dialogDecor.visibility})",
            dialogDecor.isAttachedToWindow && dialogDecor.windowVisibility == View.VISIBLE && dialogDecor.visibility == View.VISIBLE,
        )
        assertTrue("存在顶层 Dialog 时 HostOverlayStack.covered 必须为 true", HostOverlayStack.covered(activity))
        assertSame(
            "HostOverlayStack.topOverlayFor 应指向最顶层 Dialog 的 DecorView",
            dialogDecor,
            HostOverlayStack.topOverlayFor(activity)?.decor,
        )
        val beforeSheetChildCount = dialogDecor.childCount

        val sheet = HostSheet.show(
            activity = activity,
            title = "顶层二级抽屉",
            colors = colors,
            onDismiss = { sheetDismissed++ },
        ) { container ->
            container.addView(sectionLabel("仅应消费最顶层返回"))
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("HostSheet 应挂载到顶层 Dialog DecorView", sheet)
        assertEquals("HostSheet 应作为子层挂载到 Dialog DecorView", beforeSheetChildCount + 1, dialogDecor.childCount)

        // 经由真实 Dialog Window.Callback 入口分发 KEYCODE_BACK：验证完整窗口 -> DecorView -> 焦点子树路由
        val backDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
        val backUp = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)
        assertTrue("Dialog Window 入口派发返回键 DOWN 应由顶层 Sheet 消费", dialogWindow.callback.dispatchKeyEvent(backDown))
        assertTrue("Dialog Window 入口派发返回键 UP 应由顶层 Sheet 消费", dialogWindow.callback.dispatchKeyEvent(backUp))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("HostSheet 应准确关闭一次", 1, sheetDismissed)
        assertEquals("Dialog DecorView 应回收 HostSheet 子树", beforeSheetChildCount, dialogDecor.childCount)
        assertTrue("底层 HostDialog 严禁被顶层返回误关", hostDialog.isShowing)
        assertEquals("底层 HostDialog 取消回调尚未触发", 0, dialogDismissed)
        assertFalse("底层 Activity 严禁被误关闭", activity.isFinishing)

        // 再次经由真实 Dialog Window.Callback 派发返回键：此时应关闭底层 HostDialog 而不影响宿主 Activity
        SystemClock.sleep(5)
        val backDown2 = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
        val backUp2 = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)
        dialogWindow.callback.dispatchKeyEvent(backDown2)
        dialogWindow.callback.dispatchKeyEvent(backUp2)
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("第二次返回后 HostDialog 应关闭", hostDialog.isShowing)
        assertEquals("底层 HostDialog 取消回调应触发一次", 1, dialogDismissed)
        assertFalse("所有弹窗关闭后 HostOverlayStack.covered 应恢复 false", HostOverlayStack.covered(activity))
        assertFalse("Activity 仍保持活跃未误关", activity.isFinishing)

        controller.destroy()
    }

    /**
     * 场景 2：`HostSheet.edit → IME 展开 → 真实配置变更重建` 草稿经 `onSaveInstanceState` 恢复、尺寸收敛与旧回调由生命周期自动失效。
     */
    @Test
    fun scenario02_hostSheetEditImeExpandAndRotationPreservesDraftConvergesSizeAndInvalidatesStaleCallback() {
        HostMotionPolicy.reduceMotionOverride = true
        val staleCallbackFired = AtomicInteger(0)

        // 竖屏宿主 Activity（不覆写 onDestroy；通过生产 HostSheet.onDismiss <- HostActivityDestroyWatcher 生命周期链自动取消旧页面 delivery）
        val controller = Robolectric.buildActivity(DraftHostActivity::class.java).setup()
        val portraitActivity = controller.get()
        val portraitDecor = portraitActivity.window.decorView as ViewGroup
        val basePortraitCount = portraitDecor.childCount
        layoutViewToBounds(portraitDecor, 1236, 2745) // 412dp x 915dp @ 3x

        portraitActivity.openEditSheet(colors)
        assertNotNull("竖屏编辑抽屉应成功打开", portraitActivity.sheet)
        assertEquals("DecorView 应挂载编辑抽屉", basePortraitCount + 1, portraitDecor.childCount)

        portraitActivity.editInput!!.setText("编辑中的跨旋屏草稿")
        assertEquals("宿主草稿状态应随输入更新", "编辑中的跨旋屏草稿", portraitActivity.draft)

        // 脏态下普通关闭请求必须被守卫拦下，草稿不丢失
        assertFalse("脏态下 requestDismiss 必须返回 false 拦截关闭", portraitActivity.sheet!!.requestDismiss())

        // 模拟软键盘 IME 展开（底部 720px），触发真实 WindowInsets 分发与重新测量
        val sheetOverlay = portraitDecor.getChildAt(portraitDecor.childCount - 1) as ViewGroup
        val sheetContainer = findSheetContainer(sheetOverlay)
        assertNotNull("应定位到 HostSheet 内容容器", sheetContainer)
        val padBeforeIme = sheetContainer!!.paddingBottom

        val imeInsets = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 84, 0, 0))
            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, 720))
            .build()
        sheetOverlay.dispatchApplyWindowInsets(imeInsets)
        layoutViewToBounds(sheetOverlay, 1236, 2745)

        val expectedMaxH = HostSheetMetrics.maxSheetHeightPx(
            decorHeightPx = 2745,
            safeTopPx = 84,
            topClearancePx = HostUi(portraitActivity, colors).dp(HostSheetMetrics.TOP_CLEARANCE_DP),
        )
        assertTrue(
            "IME 展开后抽屉底边距应抬升（before=$padBeforeIme, after=${sheetContainer.paddingBottom}）",
            sheetContainer.paddingBottom >= padBeforeIme + 600,
        )
        assertTrue(
            "IME 展开后抽屉高度必须收敛在上限内（measured=${sheetContainer.measuredHeight}, cap=$expectedMaxH）",
            sheetContainer.measuredHeight <= expectedMaxH,
        )

        // 在旧页面的真实 HostPageDelivery 上投递慢速异步回调，测试侧绝不手动调用 cancel() 或 dismiss()
        val posted = portraitActivity.delivery.post(delayMs = 200L) { staleCallbackFired.incrementAndGet() }
        assertTrue("旋屏前慢速异步回调应成功入队", posted)

        // 驱动真实 Android 配置变更重建（onSaveInstanceState -> pause -> stop -> destroy -> create(saved) -> resume）
        val landConfig = Configuration(portraitActivity.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
            screenWidthDp = 915
            screenHeightDp = 412
        }
        controller.configurationChange(landConfig)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

        val landActivity = controller.get()
        assertNotSame("配置变更必须重建出新的 Activity 实例", portraitActivity, landActivity)
        assertEquals("新 Activity 配置应切换为横屏", Configuration.ORIENTATION_LANDSCAPE, landActivity.resources.configuration.orientation)
        assertFalse(
            "旧页面 HostPageDelivery 必须由生产 HostActivityDestroyWatcher -> HostSheet.dismiss -> onDismiss 生命周期链自动取消",
            portraitActivity.delivery.isActive,
        )
        assertFalse(
            "旧页面销毁后已自动取消的 HostPageDelivery 必须拒绝后续新投递",
            portraitActivity.delivery.post { staleCallbackFired.incrementAndGet() },
        )
        assertEquals("旋屏前旧页面的延迟回调必须由生命周期自动失效，不得触发", 0, staleCallbackFired.get())
        assertEquals(
            "旧 Activity 销毁后生产 HostSheet 必须通过生命周期监视器自动摘除，零残留",
            basePortraitCount,
            portraitDecor.childCount,
        )

        // 校验横屏新 Activity 通过真实 onSaveInstanceState -> onCreate 恢复草稿与编辑抽屉
        assertEquals("旋屏重建后宿主草稿必须通过真实 Bundle 恢复", "编辑中的跨旋屏草稿", landActivity.draft)
        assertNotNull("横屏重建后编辑抽屉应自动重建显示", landActivity.sheet)
        assertEquals("横屏编辑输入框文本必须完整保留草稿", "编辑中的跨旋屏草稿", landActivity.editInput?.text?.toString())
        assertFalse("重建后脏态守卫仍应生效", landActivity.sheet!!.requestDismiss())

        val landDecor = landActivity.window.decorView as ViewGroup
        layoutViewToBounds(landDecor, 2745, 1236)
        val landOverlay = landDecor.getChildAt(landDecor.childCount - 1) as ViewGroup
        layoutViewToBounds(landOverlay, 2745, 1236)
        val landSheetContainer = findSheetContainer(landOverlay)!!
        val landMaxH = HostSheetMetrics.maxSheetHeightPx(
            decorHeightPx = 1236,
            safeTopPx = 0,
            topClearancePx = HostUi(landActivity, colors).dp(HostSheetMetrics.TOP_CLEARANCE_DP),
        )
        assertTrue(
            "横屏重建后抽屉高度必须收敛至横屏安全上限（measured=${landSheetContainer.measuredHeight}, cap=$landMaxH）",
            landSheetContainer.measuredHeight <= landMaxH,
        )

        controller.destroy()
        assertEquals("最终销毁后横屏 DecorView 亦应自动清理零残留", 1, landDecor.childCount)
    }

    /**
     * 场景 3：`HostFloatingCapsule` 跨 Activity 重建真实生命周期接入（无手动 detach、延迟就绪与积压旧世代任务执行验证）。
     */
    @Test
    fun scenario03_floatingCapsuleAcrossActivityRecreationNeverDuplicatesOrLeaksOldWindow() {
        HostMotionPolicy.reduceMotionOverride = true
        val tracker = HostFloatingLifecycleTracker<Activity>()
        val scheduledTasks = ArrayList<Pair<Activity, () -> Unit>>()
        var currentSchedulingActivity: Activity? = null
        val coldStart = HostFloatingColdStart(tracker) { _, task ->
            scheduledTasks.add(requireNotNull(currentSchedulingActivity) to task)
        }

        val capsule = HostFloatingCapsule(
            colors = colors,
            config = HostCapsuleConfig(badgeText = "净", protectTouch = true),
            onTap = { _, _ -> },
        )

        val windowReadyMap = java.util.IdentityHashMap<Activity, Boolean>()
        val attachCount = AtomicInteger(0)
        val genByActivity = java.util.IdentityHashMap<Activity, Long>()

        // 模拟真实宿主模块在 Application.ActivityLifecycleCallbacks 中的接入逻辑（注意：onActivityDestroyed 不手动调 capsule.detach()，验证生产组件自身自动摘除）
        val hostLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityResumed(a: Activity) {
                if (a !is PlainHostActivity) return
                val gen = tracker.requestAttach(a)
                genByActivity[a] = gen
                currentSchedulingActivity = a
                coldStart.retryForWindowToken(
                    key = a,
                    generation = gen,
                    isReady = { windowReadyMap[a] == true },
                ) {
                    attachCount.incrementAndGet()
                    capsule.attach(a)
                }
                currentSchedulingActivity = null
            }

            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) {
                if (a !is PlainHostActivity) return
                tracker.detach(a)
            }
        }

        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.registerActivityLifecycleCallbacks(hostLifecycleCallbacks)
        try {
            // 1) Activity #1 启动时 windowToken 尚未就绪（isReady = false），必须进入指数退避延迟重试队列
            val ctrl1 = Robolectric.buildActivity(PlainHostActivity::class.java).create().start().resume().visible()
            val act1 = ctrl1.get()
            val decor1 = act1.window.decorView as ViewGroup
            val baseCount1 = decor1.childCount
            val gen1 = requireNotNull(genByActivity[act1])

            val act1Tasks = scheduledTasks.filter { it.first === act1 }.map { it.second }
            assertEquals("窗口未就绪时应调度 3 次退避重试任务", HostFloatingColdStart.TOKEN_RETRY_DELAYS_MS.size, act1Tasks.size)
            assertFalse("窗口未就绪前悬浮胶囊不应挂载", capsule.isAttached)
            assertEquals("未就绪前挂载计数必须为 0", 0, attachCount.get())

            // 窗口就绪后执行第 1 个延迟任务：成功挂载一次；执行第 2 个任务：claimAttach 保证不重复挂载；保留第 3 个作为积压旧任务
            windowReadyMap[act1] = true
            act1Tasks[0].invoke()
            assertEquals("首次就绪延迟任务应精确挂载 1 次", 1, attachCount.get())
            assertTrue("悬浮胶囊应已挂载", capsule.isAttached)
            assertEquals("DecorView #1 应恰好增加 1 个胶囊容器", baseCount1 + 1, decor1.childCount)

            act1Tasks[1].invoke()
            assertEquals("同世代第 2 个延迟任务必须被 claimAttach 幂等拦截", 1, attachCount.get())
            assertEquals("DecorView #1 严禁出现双份胶囊", baseCount1 + 1, decor1.childCount)

            // 2) 直接销毁 Activity #1（测试侧绝不手动调用 tracker.detach 或 capsule.detach）
            ctrl1.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse("销毁后旧世代令牌必须由生命周期自动作废", tracker.isGenerationCurrent(act1, gen1))
            assertFalse("销毁后生产 HostFloatingCapsule 必须自动摘除并置 isAttached=false", capsule.isAttached)
            assertEquals("旧 Activity DecorView 不得残留任何悬浮胶囊子视图", baseCount1, decor1.childCount)

            // 3) 重建 Activity #2：同样先未就绪 -> 再就绪挂载
            val ctrl2 = Robolectric.buildActivity(PlainHostActivity::class.java).create().start().resume().visible()
            val act2 = ctrl2.get()
            val decor2 = act2.window.decorView as ViewGroup
            val baseCount2 = decor2.childCount
            val act2Tasks = scheduledTasks.filter { it.first === act2 }.map { it.second }
            assertEquals("新 Activity 未就绪时同样应调度 3 次重试任务", HostFloatingColdStart.TOKEN_RETRY_DELAYS_MS.size, act2Tasks.size)

            windowReadyMap[act2] = true
            act2Tasks[0].invoke()
            assertEquals("新 Activity 首次就绪应挂载 1 次（总计 2 次）", 2, attachCount.get())
            assertTrue("新 Activity 上胶囊应处于挂载态", capsule.isAttached)
            assertEquals("新 Activity DecorView 中应恰好存在 1 个胶囊", baseCount2 + 1, decor2.childCount)

            // 4) 此时真正执行全部积压的旧世代任务（act1Tasks[2]）与 act2 剩余重试任务：必须零副作用
            act1Tasks[2].invoke()
            act2Tasks[1].invoke()
            act2Tasks[2].invoke()

            assertEquals("执行积压旧世代与剩余重试任务后严禁再次挂载", 2, attachCount.get())
            assertEquals("旧 Activity DecorView 依然保持 0 残留", baseCount1, decor1.childCount)
            assertEquals("新 Activity DecorView 依然保持唯一 1 个胶囊", baseCount2 + 1, decor2.childCount)

            // 重复调用 attach(act2) 亦应幂等替换而不叠加双份胶囊
            capsule.attach(act2)
            assertEquals("重复 attach(act2) 应幂等维持唯一胶囊", baseCount2 + 1, decor2.childCount)

            ctrl2.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("Activity #2 销毁后胶囊应自动摘除", capsule.isAttached)
            assertEquals("Activity #2 销毁后 DecorView 应 0 残留", baseCount2, decor2.childCount)
        } finally {
            app.unregisterActivityLifecycleCallbacks(hostLifecycleCallbacks)
        }
    }

    /**
     * 场景 4：正常动效模式下的完整预测返回序列（入场自然收敛 → 跟手进度 → 取消弹簧复位 → 内部点击 → 再返回提交关闭），
     * 严禁手动重置透明度/位移、严禁取消前切减敏、严禁绕过栈顶回调校验。
     */
    @Test
    fun scenario04_predictiveBackStartCancelThenInvokeResetsTranslationAlphaAndClickability() {
        HostMotionPolicy.reduceMotionOverride = false
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()
        enablePredictiveBackOnAppInfo(activity)
        val decor = activity.window.decorView as ViewGroup
        layoutViewToBounds(decor, 1236, 2745)

        // 先注册一个底层默认优先级回调作为哨兵：抽屉在栈顶时绝不得命中此非栈顶回调
        val lowerCallbackInvoked = AtomicInteger(0)
        val lowerSentinel = OnBackInvokedCallback { lowerCallbackInvoked.incrementAndGet() }
        activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            lowerSentinel,
        )

        val clickCount = AtomicInteger(0)
        val dismissCount = AtomicInteger(0)
        var actionBtn: View? = null

        val sheet = HostSheet.show(
            activity = activity,
            title = "预测返回手势测试",
            colors = colors,
            onDismiss = { dismissCount.incrementAndGet() },
        ) { container ->
            val btn = pillButton("内部动作按钮") { clickCount.incrementAndGet() }
            actionBtn = btn
            container.addView(btn)
        }
        assertNotNull(sheet)

        val overlay = decor.getChildAt(decor.childCount - 1) as ViewGroup
        layoutViewToBounds(overlay, 1236, 2745)
        // 逐帧推进主线程 Choreographer，让真实入场动画自然完成，绝不手动覆写 scrim.alpha 或 translationY
        advanceAnimationFrames(60)
        val scrim = overlay.getChildAt(0)
        val sheetContainer = findSheetContainer(overlay)!!
        assertEquals("正常入场动画结束后遮罩透明度应自然收敛至 1", 1f, scrim.alpha, 0.02f)
        assertEquals("正常入场动画结束后抽屉位移应自然收敛至 0", 0f, sheetContainer.translationY, 0.5f)

        // 仅验证当前有效栈顶回调（绝不从对象图任意搜非栈顶回调）
        val topCallback = requireTopBackCallback(activity, decor)
        assertTrue(
            "栈顶回调必须是 HostBackDispatcherCompat / HostBackRegistration 注册的 OnBackAnimationCallback，实得 ${topCallback.javaClass.name}",
            topCallback is OnBackAnimationCallback &&
                (topCallback.javaClass.name.contains("HostBackDispatcherCompat") || topCallback.javaClass.name.contains("HostBackRegistration")),
        )
        val animCallback = topCallback as OnBackAnimationCallback

        // 1) 正常动效下预测返回开始并推进到 70%
        animCallback.onBackStarted(BackEvent(0f, 300f, 0.1f, BackEvent.EDGE_LEFT))
        animCallback.onBackProgressed(BackEvent(120f, 300f, 0.7f, BackEvent.EDGE_LEFT))
        assertTrue("预测返回进行中抽屉应产生正向位移，实得 ${sheetContainer.translationY}", sheetContainer.translationY > 10f)
        assertTrue("预测返回进行中遮罩透明度应随之降低，实得 ${scrim.alpha}", scrim.alpha < 1f)

        // 2) 保持正常动效（reduceMotionOverride == false）取消预测返回，驱动真实 HostViewSpring 弹簧逐帧复位
        assertEquals("整个预测返回主流程必须维持正常动效模式", false, HostMotionPolicy.reduceMotionOverride)
        animCallback.onBackCancelled()
        advanceAnimationFrames(80)

        assertEquals("正常动效弹簧复位后位移必须精确归零", 0f, sheetContainer.translationY, 0.5f)
        assertEquals("正常动效弹簧复位后遮罩透明度必须恢复至 1", 1f, scrim.alpha, 0.02f)
        assertEquals("取消返回不应触发关闭", 0, dismissCount.get())
        assertEquals("取消返回不得误触底层非栈顶回调", 0, lowerCallbackInvoked.get())
        assertTrue("取消返回后内部按钮点击态仍应正常响应", actionBtn!!.performClick())
        assertEquals("内部按钮应准确收到 1 次点击", 1, clickCount.get())

        // 3) 保持正常动效再次预测返回：必须重新从窗口 dispatcher.getTopCallback() 读取当前栈顶并校验仍是同一 Sheet 回调（绝不复用首次缓存）
        SystemClock.sleep(5)
        val secondTopCallback = requireTopBackCallback(activity, decor)
        assertSame("预测返回取消收敛后窗口当前栈顶回调必须仍为同一 Sheet 回调，不得丢失或回落哨兵", animCallback, secondTopCallback)
        assertTrue("二次手势栈顶回调仍须为 OnBackAnimationCallback", secondTopCallback is OnBackAnimationCallback)
        val secondAnimCallback = secondTopCallback as OnBackAnimationCallback
        secondAnimCallback.onBackStarted(BackEvent(0f, 300f, 0.2f, BackEvent.EDGE_LEFT))
        secondAnimCallback.onBackProgressed(BackEvent(160f, 300f, 0.85f, BackEvent.EDGE_LEFT))
        assertTrue("二次预测返回仍应跟随手势产生位移", sheetContainer.translationY > 10f)
        secondAnimCallback.onBackInvoked()
        advanceAnimationFrames(80)

        assertEquals("最终提交返回应准确关闭抽屉 1 次", 1, dismissCount.get())
        assertEquals("顶层抽屉消费后不得误触底层哨兵回调", 0, lowerCallbackInvoked.get())
        assertTrue("抽屉关闭后应已从 DecorView 移除", overlay.parent == null)

        // 抽屉注销后，栈顶回调应回落为原先的底层哨兵
        val afterDismissTop = requireTopBackCallback(activity, decor)
        assertSame("抽屉关闭解绑后栈顶回调应恢复为底层哨兵", lowerSentinel, afterDismissTop)

        activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(lowerSentinel)
        controller.destroy()
    }

    /**
     * 场景 4b：独立验证减敏模式下的返回分支（不注册跟手位移、提交返回零帧即时关闭）。
     */
    @Test
    fun scenario04b_predictiveBackReduceMotionBranchDismissesImmediately() {
        HostMotionPolicy.reduceMotionOverride = true
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()
        enablePredictiveBackOnAppInfo(activity)
        val decor = activity.window.decorView as ViewGroup
        layoutViewToBounds(decor, 1236, 2745)

        val dismissCount = AtomicInteger(0)
        val sheet = HostSheet.show(activity, "减敏预测返回分支", colors, onDismiss = { dismissCount.incrementAndGet() }) { c ->
            c.addView(sectionLabel("减敏关闭"))
        }
        assertNotNull(sheet)
        val overlay = decor.getChildAt(decor.childCount - 1) as ViewGroup
        val sheetContainer = findSheetContainer(overlay)!!
        val scrim = overlay.getChildAt(0)

        assertEquals("减敏模式入场应立即到位", 0f, sheetContainer.translationY, 0.01f)
        assertEquals("减敏模式遮罩应立即到位", 1f, scrim.alpha, 0.01f)

        val topCallback = requireTopBackCallback(activity, decor)
        assertTrue(
            "减敏分支仍应注册 HostBackDispatcherCompat / HostBackRegistration 顶层回调，实得 ${topCallback.javaClass.name}",
            topCallback.javaClass.name.contains("HostBackDispatcherCompat") || topCallback.javaClass.name.contains("HostBackRegistration"),
        )
        if (topCallback is OnBackAnimationCallback) {
            topCallback.onBackProgressed(BackEvent(120f, 300f, 0.7f, BackEvent.EDGE_LEFT))
            assertEquals("减敏模式进度回调不应产生跟手位移", 0f, sheetContainer.translationY, 0.01f)
        }
        topCallback.onBackInvoked()
        assertEquals("减敏模式提交返回应同步即时关闭 1 次", 1, dismissCount.get())
        assertTrue("减敏模式关闭后应已立即移除", overlay.parent == null)

        controller.destroy()
    }

    /**
     * 场景 5：快速打开关闭 100 次 `HostDialog`/`HostSheet`/`HostNavPanel`/`HostToolPanel`/`HostToast` 验证收敛防泄漏。
     */
    @Test
    fun scenario05_rapid100OpenCloseCyclesConvergeWindowsListenersAndReferences() {
        HostMotionPolicy.reduceMotionOverride = true
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()
        val decor = activity.window.decorView as ViewGroup
        layoutViewToBounds(decor, 1236, 2745)
        val initialDecorCount = decor.childCount

        val sheetDismisses = AtomicInteger(0)
        val navDismisses = AtomicInteger(0)
        val toolDismisses = AtomicInteger(0)
        val anchor = HostTouchBox(1080f, 1200f, 1220f, 1340f)
        var peakGateTargets = 0
        var peakGateObservers = 0

        val navRootPage = object : HostNavPage {
            override val route: String = "root"
            override val title: String = "压力测试页"
            override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
                container.addView(sectionLabel("轮次验证"))
            }
        }

        try {
            val cyclesPerKind = 20 // 5 类组件 × 20 轮 = 100 次真实打开关闭循环
            for (i in 0 until cyclesPerKind) {
                val dlg = HostDialog.confirm(activity, "弹窗 #$i", "正文", colors, onConfirm = {})
                assertNotNull(dlg)
                dlg!!.dismiss()

                val sheet = HostSheet.show(activity, "抽屉 #$i", colors, onDismiss = { sheetDismisses.incrementAndGet() }) { c ->
                    c.addView(sectionLabel("行 $i"))
                }
                assertNotNull(sheet)
                sheet!!.dismiss()

                val nav = HostNavPanel.show(activity, navRootPage, colors, onDismiss = { navDismisses.incrementAndGet() })
                assertNotNull(nav)
                nav!!.dismiss()

                val tool = HostToolPanel.show(
                    activity = activity,
                    anchor = anchor,
                    anchorOnRight = true,
                    colors = colors,
                    config = HostToolPanelConfig(title = "工具 #$i"),
                    items = listOf(HostToolItem.Action("a$i", "快捷动作") {}),
                    onDismiss = { toolDismisses.incrementAndGet() },
                )
                assertNotNull(tool)
                // 在浮层真实挂载期间验证 HostTouchGate 确有非零活跃目标/观察者，避免后续归零断言变成空壳
                HostTouchGate.of(activity.window)?.let { activeGate ->
                    peakGateTargets = maxOf(peakGateTargets, readGateInt(activeGate, "targetCount"))
                    peakGateObservers = maxOf(peakGateObservers, readGateInt(activeGate, "observerCount"))
                }
                tool!!.dismiss()

                HostToast.show(activity, colors, "提示 #$i", durationMs = 2000L)
                val token = HostToast.progress(activity, colors, "进度 #$i", 0.5f)
                HostToast.hideProgress(token)
                HostToast.dismissIfMessage("提示 #$i")

                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            }

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

            // 在任何兜底清理之前直接断言：100 次循环后自然收敛零残留
            assertEquals("20 轮 HostSheet 应精确触发 20 次关闭回调", cyclesPerKind, sheetDismisses.get())
            assertEquals("20 轮 HostNavPanel 应精确触发 20 次关闭回调", cyclesPerKind, navDismisses.get())
            assertEquals("20 轮 HostToolPanel 应精确触发 20 次关闭回调", cyclesPerKind, toolDismisses.get())
            assertEquals("100 次高频开关后 DecorView 子视图数必须自然收敛回初始值", initialDecorCount, decor.childCount)
            assertFalse("100 次高频开关后 HostOverlayStack 不得残留覆盖状态", HostOverlayStack.covered(activity))

            assertTrue("挂载期间 HostTouchGate 必须观测到非零目标或观察者 (targets=$peakGateTargets, observers=$peakGateObservers)", peakGateTargets > 0 || peakGateObservers > 0)
            val remainingGate = HostTouchGate.of(activity.window)
            if (remainingGate != null) {
                assertEquals("100 次高频开关后 HostTouchGate 目标数必须收敛为 0", 0, readGateInt(remainingGate, "targetCount"))
                assertEquals("100 次高频开关后 HostTouchGate 观察者数必须收敛为 0", 0, readGateInt(remainingGate, "observerCount"))
            }
        } finally {
            HostDialog.dismissOwned(activity)
            controller.destroy()
        }
    }

    /**
     * 场景 6：真实副屏 `Display` 独立 `densityDpi` 上下文与分屏窗口配置变更下的生产组件重排隔离。
     */
    @Test
    fun scenario06_splitScreenAndSecondaryDisplayIsolateCoordinatesAndMetrics() {
        HostMotionPolicy.reduceMotionOverride = true

        // 主屏竖屏窗口（412x915dp @ xxhdpi 480dpi = 3.0x）
        val primaryCtrl = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val primaryAct = primaryCtrl.get()
        val primaryDecor = primaryAct.window.decorView as ViewGroup
        layoutViewToBounds(primaryDecor, 1236, 2745)

        // 通过 ShadowDisplayManager 创建真实独立副屏 Display（hdpi 240dpi = 1.5x，与主屏 3.0x 物理隔离）
        val secondaryDisplayId = ShadowDisplayManager.addDisplay("w640dp-h480dp-hdpi")
        assertNotEquals("副屏 displayId 必须与主屏 DEFAULT_DISPLAY 不同", Display.DEFAULT_DISPLAY, secondaryDisplayId)
        val displayManager = primaryAct.getSystemService(DisplayManager::class.java)
        val secondaryDisplay = requireNotNull(displayManager.getDisplay(secondaryDisplayId)) { "必须解析到真实副屏 Display 对象" }
        val secondaryCtx = primaryAct.createDisplayContext(secondaryDisplay)

        try {
            assertEquals("副屏 Context 必须绑定真实副屏 displayId", secondaryDisplayId, secondaryCtx.display.displayId)
            assertEquals("主屏密度应为 xxhdpi (480dpi)", DisplayMetrics.DENSITY_XXHIGH, primaryAct.resources.displayMetrics.densityDpi)
            assertEquals("副屏真实密度应为 hdpi (240dpi)", DisplayMetrics.DENSITY_HIGH, secondaryCtx.resources.displayMetrics.densityDpi)
            assertEquals("副屏物理 density 应为 1.5f", 1.5f, secondaryCtx.resources.displayMetrics.density, 0.001f)

            // 1) 调用真实生产 HostContextIsolation.resolveSafeMetrics(Context)（而非仅纯函数）
            val primarySafe = HostContextIsolation.resolveSafeMetrics(primaryAct)
            val secondarySafe = HostContextIsolation.resolveSafeMetrics(secondaryCtx)
            assertEquals("主屏安全密度应为 3.0f", 3.0f, primarySafe.density, 0.001f)
            assertEquals("副屏合法低 DPI (1.5f) 不得被误判为污染或回退到主屏 3.0f", 1.5f, secondarySafe.density, 0.001f)

            // 2) 在副屏 Context 上模拟宿主 AutoSize 篡改 density（1.5f -> 2.4f，偏离 60% > 15%），生产 resolveSafeMetrics 必须纠偏回副屏物理 1.5f 而非主屏 3.0f
            secondaryCtx.resources.displayMetrics.density = 2.4f
            secondaryCtx.resources.configuration.fontScale = 2.0f
            val correctedSecondary = HostContextIsolation.resolveSafeMetrics(secondaryCtx)
            assertEquals("副屏遭遇 AutoSize 污染后必须纠偏至副屏物理基准 1.5f", 1.5f, correctedSecondary.density, 0.001f)
            assertEquals("极端字号倍率必须夹紧至 MAX_FONT_SCALE", HostContextIsolation.MAX_FONT_SCALE, correctedSecondary.fontScale, 0.001f)

            // 3) 分屏窗口验证生产组件（HostSheet + HostFloatingCapsule + HostToolPanel）真实布局与配置变更重排
            val splitCtrl = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
            val splitAct = splitCtrl.get()
            splitAct.window.setLayout(540, 960)
            val splitDecor = splitAct.window.decorView as ViewGroup
            layoutViewToBounds(splitDecor, 540, 960)

            try {
                val primaryVp = HostInsets.safeViewport(primaryAct, includeIme = false)
                val splitVp = HostInsets.safeViewport(splitAct, includeIme = false)
                assertEquals("主屏视口宽度应为 1236px", 1236, primaryVp.width())
                assertEquals("分屏视口宽度应为 540px", 540, splitVp.width())
                assertEquals("分屏视口高度应为 960px", 960, splitVp.bottom)

                // 在分屏窗口打开真实生产 HostToolPanel，校验实际面板视图落在分屏边界内
                val toolPanel = HostToolPanel.show(
                    activity = splitAct,
                    anchor = HostTouchBox(480f, 400f, 540f, 480f),
                    anchorOnRight = true,
                    colors = colors,
                    config = HostToolPanelConfig(title = "分屏工具盘"),
                    items = listOf(HostToolItem.Action("s1", "净化") {}),
                )
                assertNotNull("分屏 HostToolPanel 应成功打开", toolPanel)
                val toolOverlay = splitDecor.getChildAt(splitDecor.childCount - 1) as ViewGroup
                shadowOf(Looper.getMainLooper()).idle()
                layoutViewToBounds(splitDecor, 540, 960)
                layoutViewToBounds(toolOverlay, 540, 960)
                val panelCard = toolOverlay.getChildAt(0)
                assertTrue("分屏工具盘实际左边缘不得越界: x=${panelCard.x}", panelCard.x >= 0f)
                assertTrue("分屏工具盘实际右边缘不得突破 540px: right=${panelCard.x + panelCard.width}", panelCard.x + panelCard.width <= 540f)
                assertTrue("分屏工具盘实际底边缘不得突破 960px: bottom=${panelCard.y + panelCard.height}", panelCard.y + panelCard.height <= 960f)
                toolPanel!!.dismiss()

                // 在分屏窗口挂载真实生产 HostFloatingCapsule 与 HostSheet，然后触发运行期分屏缩小（540x960 -> 420x680）
                val capsule = HostFloatingCapsule(colors = colors, onTap = { _, _ -> })
                capsule.attach(splitAct)
                shadowOf(Looper.getMainLooper()).idle()
                layoutViewToBounds(splitDecor, 540, 960)
                val beforeBox = capsule.currentAnchorBox()

                val sheet = HostSheet.show(splitAct, title = "分屏重排抽屉", colors = colors) { body ->
                    repeat(15) { idx -> body.addView(sectionLabel("分屏条目 #$idx")) }
                }!!
                val sheetOverlay = splitDecor.getChildAt(splitDecor.childCount - 1) as ViewGroup
                layoutViewToBounds(sheetOverlay, 540, 960)
                val sheetBox = findSheetContainer(sheetOverlay)!!
                val heightBeforeResize = sheetBox.measuredHeight

                // 运行期分屏缩窄并变矮：同时更新分屏窗口尺寸、配置与真实 DecorView 尺寸，驱动生产 decorLayoutListener 自动重排
                val narrowCfg = Configuration(splitAct.resources.configuration).apply {
                    screenWidthDp = 280
                    screenHeightDp = 450
                }
                splitAct.window.setLayout(420, 680)
                splitAct.onConfigurationChanged(narrowCfg)
                layoutViewToBounds(splitDecor, 420, 680)
                layoutViewToBounds(sheetOverlay, 420, 680)
                shadowOf(Looper.getMainLooper()).idle()
                layoutViewToBounds(splitDecor, 420, 680)
                layoutViewToBounds(sheetOverlay, 420, 680)

                // 配置变化后同时校验两个窗口
                val primaryAfter = HostInsets.safeViewport(primaryAct, includeIme = false)
                val splitAfter = HostInsets.safeViewport(splitAct, includeIme = false)
                assertEquals("配置变更后主屏视口宽度不受分屏影响", 1236, primaryAfter.width())
                assertEquals("配置变更后主屏视口底边不受分屏影响", 2745, primaryAfter.bottom)
                assertEquals("配置变更后分屏视口宽度必须收敛至 420px", 420, splitAfter.width())
                assertEquals("配置变更后分屏视口底边必须收敛至 680px", 680, splitAfter.bottom)

                val expectedResizedCap = HostSheetMetrics.maxSheetHeightPx(
                    decorHeightPx = 680,
                    safeTopPx = splitAfter.top,
                    topClearancePx = HostUi(splitAct, colors).dp(HostSheetMetrics.TOP_CLEARANCE_DP),
                )
                assertTrue(
                    "分屏缩小后生产 HostSheet 必须真实重排收敛（before=$heightBeforeResize, after=${sheetBox.measuredHeight}, cap=$expectedResizedCap）",
                    sheetBox.measuredHeight <= expectedResizedCap && sheetBox.measuredHeight < heightBeforeResize,
                )
                val afterBox = capsule.currentAnchorBox()
                assertTrue(
                    "分屏缩窄后生产 HostFloatingCapsule 必须随布局监听重新贴边至 420px 内（beforeRight=${beforeBox.right}, afterRight=${afterBox.right}）",
                    afterBox.right <= 420f && afterBox.right < beforeBox.right,
                )

                sheet.dismiss()
                capsule.detach()
            } finally {
                splitCtrl.destroy()
            }
        } finally {
            ShadowDisplayManager.removeDisplay(secondaryDisplayId)
            primaryCtrl.destroy()
        }
    }

    /**
     * 场景 7：`ANIMATOR_DURATION_SCALE = 0`（真实系统减敏模式）所有结束回调确定执行恰好一次，并独立验证 `HostViewSpring` 减敏策略。
     */
    @Test
    fun scenario07_animatorDurationScaleZeroStillExecutesAllEndCallbacksDeterministically() {
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()
        val decor = activity.window.decorView as ViewGroup
        layoutViewToBounds(decor, 1236, 2745)

        val prevScale = Settings.Global.getFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        HostMotionPolicy.reduceMotionOverride = null
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            assertTrue("ANIMATOR_DURATION_SCALE=0 时 HostMotionPolicy.isReduceMotion 必须识别为 true", HostMotionPolicy.isReduceMotion(activity))

            val sheetCount = AtomicInteger(0)
            val toolCount = AtomicInteger(0)
            val navCount = AtomicInteger(0)
            val floatingCount = AtomicInteger(0)

            val sheet = HostSheet.show(activity, "减敏抽屉", colors, onDismiss = { sheetCount.incrementAndGet() }) { c ->
                c.addView(sectionLabel("减敏测试"))
            }
            sheet!!.dismiss()
            assertEquals("减敏模式下 HostSheet.onDismiss 必须确定执行恰好 1 次", 1, sheetCount.get())

            val tool = HostToolPanel.show(
                activity = activity,
                anchor = HostTouchBox(1080f, 1000f, 1200f, 1120f),
                anchorOnRight = true,
                colors = colors,
                config = HostToolPanelConfig(title = "减敏工具盘"),
                items = listOf(HostToolItem.Action("k", "测试") {}),
                onDismiss = { toolCount.incrementAndGet() },
            )
            tool!!.dismiss()
            assertEquals("减敏模式下 HostToolPanel.onDismiss 必须确定执行恰好 1 次", 1, toolCount.get())

            val nav = HostNavPanel.show(
                activity = activity,
                rootPage = object : HostNavPage {
                    override val route = "r"
                    override val title = "减敏导航"
                    override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) = Unit
                },
                colors = colors,
                onDismiss = { navCount.incrementAndGet() },
            )
            nav!!.dismiss()
            assertEquals("减敏模式下 HostNavPanel.onDismiss 必须确定执行恰好 1 次", 1, navCount.get())

            val panel = HostFloatingPanel.show(
                activity = activity,
                colors = colors,
                config = HostFloatingPanelConfig(title = "减敏浮窗"),
                onDismiss = { floatingCount.incrementAndGet() },
            ) { c -> c.addView(sectionLabel("内容")) }
            panel!!.dismiss()
            assertEquals("减敏模式下 HostFloatingPanel.onDismiss 必须确定执行恰好 1 次", 1, floatingCount.get())

            // 独立验证 HostViewSpring 在减敏覆写下零帧直达终点并恰好触发一次 onEnd
            val springEndCount = AtomicInteger(0)
            var springFinalValue = -1f
            HostMotionPolicy.reduceMotionOverride = true
            val spring = HostViewSpring { v -> springFinalValue = v }
            spring.animate(from = 0f, to = 100f) { springEndCount.incrementAndGet() }
            assertEquals("减敏模式下弹簧应直达目标值 100f", 100f, springFinalValue, 0.001f)
            assertEquals("减敏模式下弹簧 onEnd 必须精确执行 1 次", 1, springEndCount.get())
        } finally {
            HostMotionPolicy.reduceMotionOverride = null
            Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, prevScale)
            controller.destroy()
        }
    }

    /**
     * 场景 8：宿主替换 `Window.Callback` 后浮层二次包装迁移，关闭后全部事件与 `replayTap` 透明代理至宿主最新回调 V2（绝不回退 V1）。
     */
    @Test
    fun scenario08_hostReplacingWindowCallbackPreservesLatestHostCallbackAfterOverlayDismiss() {
        HostMotionPolicy.reduceMotionOverride = true
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()
        val window = activity.window
        val originalV1 = requireNotNull(window.callback)
        val v1TouchCount = AtomicInteger(0)
        val trackedV1 = object : Window.Callback by originalV1 {
            override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
                v1TouchCount.incrementAndGet()
                return originalV1.dispatchTouchEvent(event)
            }
        }
        window.callback = trackedV1

        // 1) 安装第一代浮层目标（触发 HostTouchGate #1 包裹 V1）
        val targetView1 = View(activity).apply { layout(0, 0, 100, 100) }
        (window.decorView as ViewGroup).addView(targetView1)
        val overlayTarget1 = HostOverlayTouchTarget(targetView1, layer = 5)
        overlayTarget1.attach(window)
        val gate1 = window.callback
        assertTrue("安装触摸目标后 window.callback 应为 HostTouchGate", gate1 is HostTouchGate)

        // 2) 宿主在中途主动替换全新的 Window.Callback（V2，独立记录收到的触摸次数）
        val v2TouchCount = AtomicInteger(0)
        val hostV2Callback = object : Window.Callback by originalV1 {
            override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
                v2TouchCount.incrementAndGet()
                return true
            }
        }
        window.callback = hostV2Callback
        assertSame("宿主替换后当前回调应为 V2", hostV2Callback, window.callback)

        // 3) 模块再挂载新浮层目标（HostTouchGate 应重新包装最新的 V2 而不是覆盖回 V1）
        val targetView2 = View(activity).apply { layout(0, 0, 100, 100) }
        (window.decorView as ViewGroup).addView(targetView2)
        val overlayTarget2 = HostOverlayTouchTarget(targetView2, layer = 10)
        overlayTarget2.attach(window)
        val gate2 = window.callback
        assertTrue("第二次挂载后 window.callback 应为包裹 V2 的新 HostTouchGate", gate2 is HostTouchGate)
        assertNotSame("迁移后必须产生新的 HostTouchGate 代理 V2 而非沿用旧 V1 闸门", gate1, gate2)

        // 4) 所有浮层关闭注销后，闸门归零并保持透明代理至最新宿主回调 V2，旧 V1 收到 0 次触摸
        overlayTarget2.detach()
        overlayTarget1.detach()
        assertEquals("全部目标注销后活跃闸门目标数应归零", 0, readGateInt(gate2 as HostTouchGate, "targetCount"))

        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 600f, 600f, 0)
        val up = MotionEvent.obtain(now, now + 30L, MotionEvent.ACTION_UP, 600f, 600f, 0)
        try {
            window.callback.dispatchTouchEvent(down)
            window.callback.dispatchTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        assertEquals("浮层退出后触摸事件必须流向宿主最新回调 V2", 2, v2TouchCount.get())
        assertEquals("已被宿主替换的旧回调 V1 不得收到任何事件", 0, v1TouchCount.get())

        // 通过窗口执行 replayTap 亦应准确转发到最新宿主回调 V2（+2 次：DOWN + UP）
        assertTrue("HostTouchGate.replayTap 应成功转发至 V2", HostTouchGate.replayTap(window, 500f, 500f))
        assertEquals("replayTap 后宿主最新回调 V2 应再收到 DOWN+UP", 4, v2TouchCount.get())
        assertEquals("replayTap 不得回退触发旧回调 V1", 0, v1TouchCount.get())

        controller.destroy()
    }

    /**
     * 场景 9（B1-P1-01/02/03/04）：`HostToast` 进度胶囊强锚定防 GC 幽灵、hideProgress(null) 复位、addView 重入防双挂载与子监听抛异常回滚。
     */
    @OptIn(ClearExperimentalApi::class)
    @Test
    fun scenario09_hostToastProgressGcSurvivalForceCloseReentrantUpdateAndMountRollback() {
        HostMotionPolicy.reduceMotionOverride = true
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()
        val decor = activity.window.decorView as ViewGroup
        val baseChildCount = decor.childCount

        // 1. B1-P1-01: 展示后多轮 GC 仍不得回收 ProgressHolder，update 原地更新且 close 彻底摘除
        val owner = HostToast.openProgress(activity, colors, "初始化", 0.1f)
        assertNotNull(owner)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("应准确挂载 1 个进度胶囊", baseChildCount + 1, decor.childCount)
        repeat(4) {
            System.gc()
            System.runFinalization()
        }
        assertTrue("GC 后 update 必须继续命中原 Holder 而非重复创建", owner!!.update("GC后更新", 0.7f))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("DecorView 不得出现重复幽灵胶囊（B1-P1-01）", baseChildCount + 1, decor.childCount)
        owner.close()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("close 后 DecorView 必须彻底回收进度胶囊（B1-P1-01）", baseChildCount, decor.childCount)

        // 2. B1-P1-02: A 显示 -> hideProgress(null) -> B 创建，B 必须正常显示
        HostToast.progress(activity, colors, "旧任务A", 0.3f)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baseChildCount + 1, decor.childCount)
        HostToast.hideProgress(null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("hideProgress(null) 后旧胶囊应回收", baseChildCount, decor.childCount)

        val tokenB = HostToast.progress(activity, colors, "新任务B", 0.6f)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("hideProgress(null) 后同 Activity 新进度 B 必须正常挂载显示（B1-P1-02）", baseChildCount + 1, decor.childCount)
        HostToast.hideProgress(tokenB)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baseChildCount, decor.childCount)

        // 3. B1-P1-03: decor.addView 期间宿主层级监听重入调用 update，绝不双挂载
        var reentrantOwner: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
        var reentrantTriggered = false
        decor.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                if (!reentrantTriggered) {
                    reentrantTriggered = true
                    reentrantOwner?.update("重入后文案", 0.9f)
                }
            }
            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })
        reentrantOwner = HostToast.openProgress(activity, colors, "初始文案", 0.2f)
        shadowOf(Looper.getMainLooper()).idle()
        decor.setOnHierarchyChangeListener(null)
        assertTrue("层级监听应已触发重入更新", reentrantTriggered)
        assertEquals("addView 重入期间同槽位最多挂载 1 份胶囊（B1-P1-03）", baseChildCount + 1, decor.childCount)
        reentrantOwner?.close()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baseChildCount, decor.childCount)

        // 4. B1-P1-04: decor.addView 建立父子关系后层级监听抛 RuntimeException，必须可靠 removeView 回滚
        decor.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                throw IllegalStateException("host hierarchy listener boom")
            }
            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })
        val failingOwner = HostToast.openProgress(activity, colors, "会回滚", 0.4f)
        shadowOf(Looper.getMainLooper()).idle()
        decor.setOnHierarchyChangeListener(null)
        assertEquals("addView 子监听抛异常后必须完整 removeView 回滚零残留（B1-P1-04）", baseChildCount, decor.childCount)
        assertFalse("挂载失败后令牌必须失效而非长期占位", failingOwner?.isActive == true)

        controller.destroy()
    }

    /**
     * 场景 10（B1-P1-08）：真实 `HostTouchGate` 在 MOVE 投递抛异常时保持 `DRAINING` 吞尾，尾事件绝不点穿宿主。
     */
    @OptIn(ClearExperimentalApi::class)
    @Test
    fun scenario10_hostTouchGateMoveExceptionDrainsTailWithoutLeakingToHost() {
        val controller = Robolectric.buildActivity(PlainHostActivity::class.java).setup()
        val activity = controller.get()
        val window = activity.window
        val hostReceivedActions = ArrayList<Int>()
        val originalCb = requireNotNull(window.callback)
        window.callback = object : Window.Callback by originalCb {
            override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
                if (event != null) hostReceivedActions.add(event.actionMasked)
                return originalCb.dispatchTouchEvent(event)
            }
        }

        val handle = HostTouchGate.registerHandle(
            window,
            object : HostTouchTarget {
                override val layer: Int = 10
                override fun claims(x: Float, y: Float, eventTime: Long): Boolean = true
                override fun deliver(event: MotionEvent) {
                    if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                        throw IllegalStateException("target move boom")
                    }
                }
            },
        )
        assertNotNull(handle)

        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        val move1 = MotionEvent.obtain(now, now + 10L, MotionEvent.ACTION_MOVE, 110f, 100f, 0)
        val move2 = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_MOVE, 120f, 100f, 0)
        val up = MotionEvent.obtain(now, now + 30L, MotionEvent.ACTION_UP, 120f, 100f, 0)
        try {
            assertTrue(window.callback.dispatchTouchEvent(down))
            assertTrue(window.callback.dispatchTouchEvent(move1))
            assertTrue(window.callback.dispatchTouchEvent(move2))
            assertTrue(window.callback.dispatchTouchEvent(up))
        } finally {
            down.recycle()
            move1.recycle()
            move2.recycle()
            up.recycle()
        }
        assertTrue(
            "MOVE 异常后的尾事件 MOVE/UP 必须被 DRAINING 吞掉，绝不得点穿给宿主（实得=$hostReceivedActions）",
            hostReceivedActions.isEmpty(),
        )
        handle!!.close()
        controller.destroy()
    }

    private fun advanceAnimationFrames(frames: Int, frameMs: Long = 16L) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(frames) {
            looper.idleFor(Duration.ofMillis(frameMs))
        }
    }

    private fun layoutViewToBounds(view: View, widthPx: Int, heightPx: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
    }

    private fun findSheetContainer(overlay: ViewGroup): LinearLayout? {
        for (i in 0 until overlay.childCount) {
            val child = overlay.getChildAt(i)
            if (child is LinearLayout) return child
        }
        return null
    }

    private fun readGateInt(gate: HostTouchGate, baseMethodName: String): Int {
        val method = gate.javaClass.declaredMethods.firstOrNull {
            it.parameterCount == 0 && (it.name == baseMethodName || it.name.startsWith("$baseMethodName$"))
        } ?: error("未找到 HostTouchGate 内部计数方法：$baseMethodName")
        method.isAccessible = true
        return method.invoke(gate) as Int
    }

    /** 在 Robolectric SDK 35 中显式开启 ApplicationInfo 预测返回标志以匹配真机 Manifest 配置。 */
    private fun enablePredictiveBackOnAppInfo(activity: Activity) {
        val setter = runCatchingSafe {
            android.content.pm.ApplicationInfo::class.java.getMethod(
                "setEnableOnBackInvokedCallback",
                Boolean::class.javaPrimitiveType,
            )
        }
        setter?.invoke(activity.applicationInfo, true)
        activity.application?.applicationInfo?.let { setter?.invoke(it, true) }
    }

    /** 仅提取当前窗口 `OnBackInvokedDispatcher` 的真实栈顶有效回调（严禁遍历对象图兜底非栈顶回调）。 */
    private fun requireTopBackCallback(activity: Activity, decor: View): OnBackInvokedCallback {
        val dispatchers = listOfNotNull(
            runCatchingSafe { decor.findOnBackInvokedDispatcher() },
            runCatchingSafe { activity.onBackInvokedDispatcher },
        )
        for (dispatcher in dispatchers) {
            val top = runCatchingSafe {
                dispatcher.javaClass.getMethod("getTopCallback").invoke(dispatcher)
            } as? OnBackInvokedCallback
            if (top != null) return top
        }
        error("当前窗口 OnBackInvokedDispatcher 不存在有效栈顶回调")
    }

    private fun <T> runCatchingSafe(block: () -> T): T? = try {
        block()
    } catch (_: Exception) {
        null
    }

    /** 最小纯 View 宿主测试 Activity（零 Compose 依赖）。 */
    class PlainHostActivity : Activity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val root = FrameLayout(this).apply {
                addView(TextView(this@PlainHostActivity).apply { text = "Plain Host" })
            }
            setContentView(root)
        }
    }

    /**
     * 带真实 `onSaveInstanceState` / `onCreate` 草稿恢复的宿主 Activity：
     * 严禁在测试 Activity 的 `onDestroy()` 中手动调用 `delivery.cancel()`，
     * 而是将 `delivery.cancel()` 绑定到生产 `HostSheet.edit(..., onDismiss = ...)`，
     * 依赖生产侧 `HostActivityDestroyWatcher` 在 Activity 销毁时自动驱动 `HostSheet.dismiss() -> onDismiss`。
     */
    class DraftHostActivity : Activity() {
        var draft: String = INITIAL_DRAFT
        var sheet: HostSheet? = null
        var editInput: EditText? = null
        val delivery = HostPageDelivery()
        private var sheetOpen: Boolean = false

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val root = FrameLayout(this).apply {
                addView(TextView(this@DraftHostActivity).apply { text = "Draft Host" })
            }
            setContentView(root)
            if (savedInstanceState != null) {
                draft = savedInstanceState.getString(KEY_DRAFT, INITIAL_DRAFT)
                if (savedInstanceState.getBoolean(KEY_SHEET_OPEN, false)) {
                    openEditSheet(clearViewColors(ViewAccent.Teal, dark = false))
                }
            }
        }

        fun openEditSheet(colors: io.github.wzgrx.clearkit.view.ClearViewColors) {
            sheetOpen = true
            sheet = HostSheet.edit(
                activity = this,
                title = "编辑过滤规则",
                colors = colors,
                isDirty = { draft != INITIAL_DRAFT },
                onDismiss = {
                    sheetOpen = false
                    delivery.cancel()
                },
                onConfirm = { true },
            ) { container ->
                val input = textInput(hint = "输入规则", initial = draft) { next ->
                    draft = next
                }
                editInput = input
                container.addView(input)
            }
        }

        override fun onSaveInstanceState(outState: Bundle) {
            super.onSaveInstanceState(outState)
            outState.putString(KEY_DRAFT, draft)
            outState.putBoolean(KEY_SHEET_OPEN, sheetOpen)
        }

        companion object {
            const val INITIAL_DRAFT = "初始规则"
            private const val KEY_DRAFT = "draft"
            private const val KEY_SHEET_OPEN = "sheet_open"
        }
    }
}
