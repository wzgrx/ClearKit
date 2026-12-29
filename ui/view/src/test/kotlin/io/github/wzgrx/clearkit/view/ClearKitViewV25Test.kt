package io.github.wzgrx.clearkit.view

import android.content.ContextWrapper
import android.content.Intent
import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ClearKit v2.5.0 纯 View 引擎单测套件：
 * 覆盖极端强调色种子对比度、宿主上下文防污染、动效/模糊降级策略、多窗口叠层栈、
 * 分层触摸闸门与宽限盒、返回事件去重、悬浮球世代生命周期与跨进程原子位置存储、
 * 线程安全拼音检索、壁纸取色、纯 Canvas 矢量图标、分页切片、导航栈/静默调度与工具面板算法。
 */
class ClearKitViewV25Test {

    @Test
    fun extremeSeedsMeetContrastFloorsAndExposeV25Tokens() {
        val extremeSeeds = listOf(
            0xFFFFFFFF.toInt(),
            0xFFFFFF00.toInt(),
            0xFF000000.toInt(),
            0xFFE0F2FE.toInt(),
        )
        for (seed in extremeSeeds) {
            val accent = ViewAccent.from(seed)
            val light = clearViewColors(accent, dark = false)
            val dark = clearViewColors(accent, dark = true)

            assertTrue(
                "浅色 accent 对白底应 ≥ 3.0，seed=#${seed.toUInt().toString(16)}",
                viewContrastRatio(light.accent, 0xFFFFFFFF.toInt()) >= 3.0,
            )
            assertTrue(
                "深色 accent 对深卡底应 ≥ 3.0，seed=#${seed.toUInt().toString(16)}",
                viewContrastRatio(dark.accent, 0xFF18191B.toInt()) >= 3.0,
            )
            assertTrue(
                "深色 onHero 对 hero 应 ≥ 4.5，seed=#${seed.toUInt().toString(16)}",
                viewContrastRatio(dark.onHero, dark.hero) >= 4.5,
            )
            assertTrue(
                "深色 onHeroSecondary 对 hero 应 ≥ 4.5，seed=#${seed.toUInt().toString(16)}",
                viewContrastRatio(dark.onHeroSecondary, dark.hero) >= 4.5,
            )
            for (c in listOf(light, dark)) {
                assertTrue("accentInk/surface ≥ 4.5", viewContrastRatio(c.accentInk, c.surface) >= 4.5)
                assertTrue("accentInk/accentSoft ≥ 4.5", viewContrastRatio(c.accentInk, c.accentSoft) >= 4.5)
                assertTrue("onInverseAccent/inverseAccent ≥ 4.5", viewContrastRatio(c.onInverseAccent, c.inverseAccent) >= 4.5)
                assertTrue("heroLiveDotColor 应对 hero 状态卡底色可见", viewContrastRatio(c.heroLiveDotColor, c.hero) >= 3.0 || c.heroLiveDotColor == c.onHero)
            }
            assertEquals(ClearViewPreviewPalette.Light, light.preview)
            assertEquals(ClearViewPreviewPalette.Dark, dark.preview)
        }

        // 向后兼容旧版 4 元素 ViewAccent
        val legacy4 = ViewAccent(
            light = intArrayOf(0xFF0B6E69.toInt(), 0xFFFFFFFF.toInt(), 0xFFE5F3F1.toInt(), 0xFF0A5C58.toInt()),
            dark = intArrayOf(0xFF39C2B6.toInt(), 0xFF062523.toInt(), 0xFF14312F.toInt(), 0xFF5FE0D4.toInt()),
        )
        assertEquals(0xFF0B6E69.toInt(), legacy4.hero(false))
        assertEquals(0xFFFFFFFF.toInt(), legacy4.onHero(false))
        assertEquals(0xFF39C2B6.toInt(), legacy4.hero(true))
    }

    @Test
    fun hostContextIsolationDefendsAgainstAutoSizeAndClampsFontScale() {
        // AndroidAutoSize 把 appDensity 改成 5.0（偏离系统 3.0 超过 25%）：应回退系统密度
        val poisoned = HostContextIsolation.resolveSafeMetricsPure(
            appDensity = 5.0f,
            appFontScale = 2.4f,
            systemDensity = 3.0f,
            systemFontScale = 1.0f,
            isRtl = true,
        )
        assertEquals(3.0f, poisoned.density, 0.001f)
        assertEquals(HostContextIsolation.MAX_FONT_SCALE, poisoned.fontScale, 0.001f)
        assertEquals(3.0f * HostContextIsolation.MAX_FONT_SCALE, poisoned.scaledDensity, 0.001f)
        assertTrue(poisoned.isRtl)

        // 合法微调密度（偏离 < 25%）保留宿主密度，过小字号夹到 0.85
        val normal = HostContextIsolation.resolveSafeMetricsPure(
            appDensity = 3.15f,
            appFontScale = 0.5f,
            systemDensity = 3.0f,
            systemFontScale = 1.0f,
            isRtl = false,
        )
        assertEquals(3.15f, normal.density, 0.001f)
        assertEquals(HostContextIsolation.MIN_FONT_SCALE, normal.fontScale, 0.001f)
        assertFalse(normal.isRtl)

        // 不跟随宿主 fontScale 时使用系统 fontScale
        val systemScale = HostContextIsolation.resolveSafeMetricsPure(
            appDensity = 2.0f,
            appFontScale = 1.8f,
            systemDensity = 2.0f,
            systemFontScale = 1.1f,
            respectHostFontScale = false,
        )
        assertEquals(1.1f, systemScale.fontScale, 0.001f)
    }

    @Test
    fun modernDisplayPrefersBoundScreenAndItsConfiguration() {
        assertEquals(2, HostContextIsolation.resolveModernDisplay({ 2 }) { error("不应查询默认屏") })
        assertEquals(0, HostContextIsolation.resolveModernDisplay({ null }) { 0 })
        assertEquals(0, HostContextIsolation.resolveModernDisplay({ error("未绑定显示器") }) { 0 })
        assertEquals(1f, HostContextIsolation.densityFromDisplayConfig(160, 5f), 0.001f)
        assertEquals(2.625f, HostContextIsolation.densityFromDisplayConfig(420, 3f), 0.001f)
        assertEquals(2f, HostContextIsolation.densityFromDisplayConfig(0, 2f), 0.001f)
    }

    @Test
    fun blurObserverTracksPowerSaverAndDropsQueuedChangesAfterStop() {
        val context = ContextWrapper(null)
        val powerEvent = object : Intent() {
            override fun getAction() = PowerManager.ACTION_POWER_SAVE_MODE_CHANGED
        }
        var powerSave = false
        var blurEnabled = true
        val changes = mutableListOf<Boolean>()
        val observer = HostMotionPolicy.BlurObserver(
            { HostMotionPolicy.resolveCanUseBlur(33, powerSave, blurEnabled) },
            changes::add,
        )
        observer.accept(true)
        assertTrue(changes.isEmpty())
        powerSave = true
        observer.onReceive(context, powerEvent)
        observer.accept(true)
        assertEquals(listOf(false), changes)
        powerSave = false
        observer.onReceive(context, powerEvent)
        assertEquals(listOf(false, true), changes)

        blurEnabled = false
        observer.accept(false)
        assertTrue(observer.stop())
        assertFalse(observer.stop())
        blurEnabled = true
        observer.accept(true)
        observer.onReceive(context, powerEvent)
        assertEquals(listOf(false, true, false), changes)
    }

    @Test
    fun hostMotionPolicyAndSpringReduceMotionWorkDeterministically() {
        assertTrue(HostMotionPolicy.resolveReduceMotion(animatorsEnabled = false, animatorDurationScale = 1f))
        assertTrue(HostMotionPolicy.resolveReduceMotion(animatorsEnabled = true, animatorDurationScale = 0f))
        assertFalse(HostMotionPolicy.resolveReduceMotion(animatorsEnabled = true, animatorDurationScale = 1f))

        assertFalse(HostMotionPolicy.resolveCanUseBlur(sdkInt = 30, powerSaveMode = false, crossWindowBlurEnabled = true))
        assertFalse(HostMotionPolicy.resolveCanUseBlur(sdkInt = 34, powerSaveMode = true, crossWindowBlurEnabled = true))
        assertFalse(HostMotionPolicy.resolveCanUseBlur(sdkInt = 34, powerSaveMode = false, crossWindowBlurEnabled = false))
        assertTrue(HostMotionPolicy.resolveCanUseBlur(sdkInt = 34, powerSaveMode = false, crossWindowBlurEnabled = true))

        // 减敏开启时，HostViewSpring 必须直接落位并回调结束
        val previous = HostMotionPolicy.reduceMotionOverride
        try {
            HostMotionPolicy.reduceMotionOverride = true
            val values = mutableListOf<Float>()
            var ended = false
            val spring = HostViewSpring(stiffness = 460f, dampingRatio = 0.86f) { v -> values += v }
            spring.animate(from = 10f, to = 250f) { ended = true }
            assertEquals(listOf(250f), values)
            assertTrue(ended)
            assertFalse(spring.running)
        } finally {
            HostMotionPolicy.reduceMotionOverride = previous
        }
    }

    @Test
    fun hostOverlayRegistryHandlesStackingPruningAndLifoSelection() {
        data class FakeWin(val id: String, var visible: Boolean = true, var alive: Boolean = true)

        val reg = HostOverlayRegistry<FakeWin>()
        val w1 = FakeWin("w1")
        val w2 = FakeWin("w2")
        val w3 = FakeWin("w3", visible = false)
        reg.push(w1)
        reg.push(w2)
        reg.push(w3)
        assertEquals(3, reg.size)
        // w3 不可见，top 应返回 w2
        assertEquals(w2, reg.top { it.visible })
        // 再次 push w1 置顶
        reg.push(w1)
        assertEquals(w1, reg.top { it.visible })
        // 裁剪已回收项
        w1.alive = false
        reg.prune { !it.alive }
        assertEquals(2, reg.size)
        assertEquals(w2, reg.top { it.visible })
        assertTrue(reg.remove(w2))
        reg.clear()
        assertEquals(0, reg.size)
    }

    @Test
    fun hostTouchGateOrderOwnerTrackerAndGraceBoxBehaveCorrectly() {
        data class Target(val name: String, val layer: Int, val hit: Boolean)

        val targets = listOf(
            Target("capsule", HostDecorLayers.TOUCH_LAYER_CAPSULE, true),
            Target("toast_old", HostDecorLayers.TOUCH_LAYER_TOAST, true),
            Target("toast_new", HostDecorLayers.TOUCH_LAYER_TOAST, true),
            Target("panel_miss", HostDecorLayers.TOUCH_LAYER_TOOL_PANEL, false),
        )
        // 同层后注册（LIFO）胜出，且高于低层 capsule
        val picked = HostGateOrder.pick(targets, layer = { it.layer }, claims = { it.hit })
        assertEquals("toast_new", picked?.name)

        // GestureOwner 在 DOWN 锁定，MOVE 沿用，UP 释放
        val owner = HostGestureOwner<String>()
        assertEquals("t1", owner.route(HostGestureOwner.ACTION_DOWN) { "t1" })
        assertEquals("t1", owner.route(2 /* ACTION_MOVE */) { "t2" })
        assertEquals("t1", owner.route(HostGestureOwner.ACTION_UP) { null })
        assertNull(owner.owner)
        assertNull(owner.route(2) { "t3" })

        // TapTracker 区分短按、拖动与超时
        val tracker = HostTapTracker(slop = 12f, maxDurationMs = 300L)
        tracker.down(100f, 100f, 1000L, eligible = true)
        tracker.move(105f, 104f)
        assertTrue(tracker.up(106f, 104f, 1180L))

        tracker.down(100f, 100f, 2000L, eligible = true)
        tracker.move(140f, 100f)
        assertFalse(tracker.up(140f, 100f, 2050L))

        tracker.down(100f, 100f, 3000L, eligible = true)
        assertFalse(tracker.up(100f, 100f, 3500L))

        // 宽限盒：收折后 800ms 内仍命中旧展开框，超时后拒绝
        val handleBox = HostTouchBox(1020f, 500f, 1080f, 620f)
        val expandedBox = HostTouchBox(940f, 500f, 1080f, 620f)
        assertTrue(expandedBox.contains(960f, 550f))
        assertFalse(handleBox.contains(960f, 550f))
        assertTrue(HostTouchGrace.claims(960f, 550f, nowMs = 1500L, current = handleBox, recent = expandedBox, recentUntilMs = 1800L))
        assertFalse(HostTouchGrace.claims(960f, 550f, nowMs = 1801L, current = handleBox, recent = expandedBox, recentUntilMs = 1800L))
    }

    @Test
    fun hostBackDedupSuppressesDuplicatesInsideWindow() {
        val dedup = HostBackDedup(windowMs = 200L)
        assertFalse(dedup.isRepeated(1000L))
        assertTrue(dedup.isRepeated(1050L))
        assertTrue(dedup.isRepeated(1199L))
        assertFalse(dedup.isRepeated(1200L))
        dedup.reset()
        assertFalse(dedup.isRepeated(1210L))
    }

    @Test
    fun hostFloatingLifecycleAndColdStartPreventStaleAttach() {
        val tracker = HostFloatingLifecycleTracker<String>()
        val key = "MainActivity"
        assertEquals(HostFloatingLifecycleTracker.State.DETACHED, tracker.stateOf(key))

        val gen1 = tracker.requestAttach(key)
        assertEquals(HostFloatingLifecycleTracker.State.PENDING_ATTACH, tracker.stateOf(key))
        assertTrue(tracker.confirmAttached(key, gen1))
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf(key))

        // detach 后旧世代作废
        val genDetach = tracker.detach(key)
        assertTrue(genDetach > gen1)
        assertFalse(tracker.isGenerationCurrent(key, gen1))
        assertFalse(tracker.confirmAttached(key, gen1))

        // 冷启扫表：前两次失败、第三次成功并自动停止
        val scheduled = ArrayDeque<Pair<Long, () -> Unit>>()
        val coldStart = HostFloatingColdStart(tracker) { delayMs, task ->
            scheduled.addLast(delayMs to task)
        }
        var attempts = 0
        val sweepGen = coldStart.sweep(key, delaysMs = longArrayOf(0L, 120L, 400L)) { gen ->
            attempts++
            if (attempts == 2) tracker.confirmAttached(key, gen) else false
        }
        while (scheduled.isNotEmpty()) {
            scheduled.removeFirst().second.invoke()
        }
        assertEquals(2, attempts)
        assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf(key))
        assertTrue(tracker.isGenerationCurrent(key, sweepGen))

        // Token 重试：异步等待期间若中途 detach 则静默中止不触发 onReady
        val retryGen = tracker.requestAttach("SecondActivity")
        var tokenReady = false
        var readyCalled = false
        coldStart.retryForWindowToken(
            key = "SecondActivity",
            generation = retryGen,
            delaysMs = longArrayOf(50L, 100L),
            isReady = { tokenReady },
            onReady = { readyCalled = true },
        )
        tokenReady = true
        tracker.detach("SecondActivity")
        while (scheduled.isNotEmpty()) {
            scheduled.removeFirst().second.invoke()
        }
        assertFalse("detach 后延迟的 token 回调绝不应触发 onReady", readyCalled)
    }

    @Test
    fun hostFloatingPositionStoreSupportsAtomicMergeSaveResetRevisionAndClamping() {
        val dir = Files.createTempDirectory("clearkit_pos_store_test").toFile()
        try {
            val file = File(dir, "positions.txt")
            val store = HostFloatingPositionStore(file)

            assertEquals(HostPositionSnapshot(), store.load())

            val s1 = store.mergeSave(
                mapOf(
                    "home" to HostFloatingPosition(rightEdge = false, yFraction = 0.25f),
                    "player" to HostFloatingPosition(rightEdge = true, yFraction = 1.8f), // 应夹紧到安全上限 0.95
                ),
            )
            assertEquals(0L, s1.resetRevision)
            assertEquals(false, s1.entries["home"]?.rightEdge)
            assertEquals(0.25f, s1.entries["home"]?.yFraction ?: -1f, 0.001f)
            assertEquals(0.95f, s1.entries["player"]?.yFraction ?: -1f, 0.001f)

            // 二次增量合并保留旧条目，负值夹紧到安全下限 0.05
            val s2 = store.mergeSave(mapOf("search" to HostFloatingPosition(rightEdge = true, yFraction = -0.3f)))
            assertEquals(3, s2.entries.size)
            assertEquals(0.05f, s2.entries["search"]?.yFraction ?: -1f, 0.001f)

            // 重置清空并递增修订号
            val afterReset = store.resetAll()
            assertEquals(1L, afterReset.resetRevision)
            assertTrue(afterReset.entries.isEmpty())

            // 过期的 expectedResetRevision = 0 写入必须被拒绝，防止旧进程覆盖回填
            val staleWrite = store.mergeSave(
                changed = mapOf("ghost" to HostFloatingPosition(true, 0.5f)),
                expectedResetRevision = 0L,
            )
            assertEquals(1L, staleWrite.resetRevision)
            assertTrue(staleWrite.entries.isEmpty())

            // 携带最新修订号 1 可正常写入
            val freshWrite = store.mergeSave(
                changed = mapOf("fresh" to HostFloatingPosition(false, 0.42f)),
                expectedResetRevision = 1L,
            )
            assertEquals(1, freshWrite.entries.size)
            assertEquals(0.42f, store.load().entries["fresh"]?.yFraction ?: -1f, 0.001f)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun hostPinyinMatcherRanksAccuratelyAndIsThreadSafe() {
        val pinyinOf: (String) -> Pair<String, String> = { text ->
            HostPinyinMatcher.ofWithSpanTransliterator(text) { span ->
                when (span) {
                    "悬浮球" -> "xuan fu qiu"
                    "屏蔽广告" -> "ping bi guang gao"
                    else -> ""
                }
            }
        }

        val (full, initials) = pinyinOf("悬浮球")
        assertEquals("xuanfuqiu", full)
        assertEquals("xfq", initials)

        assertTrue(HostPinyinMatcher.matchesWith("屏蔽广告", "pbgg", pinyinOf))
        assertTrue(HostPinyinMatcher.matchesWith("屏蔽广告", "pingbi gao", pinyinOf))
        assertFalse(HostPinyinMatcher.matchesWith("屏蔽广告", "xfq", pinyinOf))

        val exactScore = HostPinyinMatcher.scoreMatchWith("悬浮球", title = "悬浮球", pinyinOf = pinyinOf)
        val initialScore = HostPinyinMatcher.scoreMatchWith("xfq", title = "悬浮球", pinyinOf = pinyinOf)
        val fullScore = HostPinyinMatcher.scoreMatchWith("fuqiu", title = "悬浮球", pinyinOf = pinyinOf)
        val kwScore = HostPinyinMatcher.scoreMatchWith("ball", title = "悬浮球", keywords = "floating ball", pinyinOf = pinyinOf)
        assertTrue(exactScore > initialScore && initialScore > fullScore && fullScore > kwScore && kwScore > 0)

        // 并发线程安全压测
        HostPinyinMatcher.clearCache()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (1..8).map { worker ->
                Callable {
                    repeat(100) { idx ->
                        val sample = "ClearKit 规则_$worker#$idx"
                        val pair = HostPinyinMatcher.of(sample)
                        assertTrue(pair.first.isNotEmpty())
                        assertTrue(HostPinyinMatcher.matches(sample, "clearkit"))
                        assertTrue(HostPinyinMatcher.scoreMatch("clearkit", sample) > 0)
                    }
                    true
                }
            }
            val futures = pool.invokeAll(tasks)
            for (f in futures) {
                assertTrue(f.get(5, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun pinyinPreservesHanContextAndSkipsUntranslatedCodePoints() {
        val result = HostPinyinMatcher.ofWithSpanTransliterator("重庆A2银行-𠮷野") { span ->
            when (span) {
                "重庆" -> "Chong  Qing"
                "银行" -> "yin-hang"
                "𠮷野" -> "𠮷野 Ye"
                else -> error("意外的汉字段 $span")
            }
        }
        assertEquals("chongqinga2yinhangye" to "cqayhy", result)
    }

    @Test
    fun pinyinSkipsIcuForAsciiAndLimitsCacheKeyLength() {
        HostPinyinMatcher.clearCache()
        val key = "A-".repeat(256)
        assertFalse(HostPinyinMatcher.hasHanCodePoint(key))
        assertTrue(HostPinyinMatcher.hasHanCodePoint("A𠮷"))
        val letters = "a".repeat(256)
        assertEquals(letters to letters, HostPinyinMatcher.of(key))
        assertEquals(1, HostPinyinMatcher.cacheSizeForTest())
        assertEquals(letters + "9" to letters + "9", HostPinyinMatcher.of(key + "9"))
        assertEquals(1, HostPinyinMatcher.cacheSizeForTest())
    }

    @Test
    fun hostWallpaperPaletteExtractsDominantAndGuaranteesReadableGlass() {
        val emptyFallback = HostWallpaperPalette.extractDominantArgb(intArrayOf(), fallbackArgb = 0xFF223344.toInt())
        assertEquals(0xFF223344.toInt(), emptyFallback)

        // 构造偏亮黄色像素数组（极端场景）
        val brightPixels = IntArray(64) { if (it % 8 == 0) 0x00000000 else 0xFFFFF59D.toInt() }
        val lightGlass = HostWallpaperPalette.fromPixels(brightPixels)
        assertFalse("亮壁纸应推导浅色毛玻璃", lightGlass.isDark)
        assertTrue(((lightGlass.surfaceArgb ushr 16) and 0xFF) >= HostWallpaperPalette.LIGHT_MIN_CHANNEL)
        assertTrue(((lightGlass.surfaceArgb ushr 8) and 0xFF) >= HostWallpaperPalette.LIGHT_MIN_CHANNEL)
        assertTrue((lightGlass.surfaceArgb and 0xFF) >= HostWallpaperPalette.LIGHT_MIN_CHANNEL)
        val opaqueLightSurface = (0xFF shl 24) or (lightGlass.surfaceArgb and 0x00FFFFFF)
        assertTrue("浅色毛玻璃正文对比度 ≥ 4.5", viewContrastRatio(lightGlass.onSurfaceArgb, opaqueLightSurface) >= 4.5)

        // 构造深蓝紫壁纸像素数组
        val darkPixels = IntArray(64) { 0xFF1A237E.toInt() }
        val darkGlass = HostWallpaperPalette.fromPixels(darkPixels)
        assertTrue("暗壁纸应推导深色毛玻璃", darkGlass.isDark)
        assertTrue(((darkGlass.surfaceArgb ushr 16) and 0xFF) <= HostWallpaperPalette.DARK_MAX_CHANNEL)
        assertTrue(((darkGlass.surfaceArgb ushr 8) and 0xFF) <= HostWallpaperPalette.DARK_MAX_CHANNEL)
        assertTrue((darkGlass.surfaceArgb and 0xFF) <= HostWallpaperPalette.DARK_MAX_CHANNEL)
        val opaqueDarkSurface = (0xFF shl 24) or (darkGlass.surfaceArgb and 0x00FFFFFF)
        assertTrue("深色毛玻璃正文对比度 ≥ 4.5", viewContrastRatio(darkGlass.onSurfaceArgb, opaqueDarkSurface) >= 4.5)
    }

    @Test
    fun hostPaginationIconsNavStackQuietSchedulerToolMathAndSuppressionWork() {
        // 1. 分页切片
        val emptySlice = HostPagination.slice(emptyList<String>(), page = 5, pageSize = 10)
        assertEquals(0, emptySlice.page)
        assertEquals(1, emptySlice.totalPages)
        assertFalse(emptySlice.hasPrevious)
        assertFalse(emptySlice.hasNext)

        val items = (1..25).toList()
        val p1 = HostPagination.slice(items, page = 1, pageSize = 10)
        assertEquals(3, p1.totalPages)
        assertEquals((11..20).toList(), p1.items)
        assertTrue(p1.hasPrevious)
        assertTrue(p1.hasNext)
        val clamped = HostPagination.slice(items, page = 99, pageSize = 10)
        assertEquals(2, clamped.page)
        assertEquals((21..25).toList(), clamped.items)

        // 2. 纯 Canvas 矢量图标全覆盖 + 方向镜像声明
        for (icon in HostIcon.entries) {
            assertTrue("图标 ${icon.name} 至少包含 1 个矢量图元", HostIcons.primitiveCount(icon) >= 1)
        }
        assertTrue(HostIcon.Back.autoMirror)
        assertTrue(HostIcon.Chevron.autoMirror)
        assertTrue(HostIcon.Undo.autoMirror)
        assertFalse(HostIcon.Search.autoMirror)
        assertFalse(HostIcon.GridDots.autoMirror)

        // 3. 导航路由栈 + 按页记忆 scrollY
        val stack = HostNavRouteStack("root") { it }
        assertEquals(1, stack.depth)
        assertFalse(stack.canPop)
        stack.push("detail", currentScrollY = 420)
        stack.push("sub", currentScrollY = 180)
        assertEquals(3, stack.depth)
        assertEquals("sub", stack.current)
        assertEquals(420, stack.savedScrollYOf("root"))
        assertEquals(180, stack.savedScrollYOf("detail"))
        assertEquals("sub", stack.pop())
        assertEquals("detail", stack.current)
        stack.replaceTop("detail_v2")
        assertEquals("detail_v2", stack.current)
        assertEquals(1, stack.popToRoot())
        assertEquals("root", stack.current)

        // 4. 滚动静默调度器
        val scheduler = HostScrollQuietScheduler()
        scheduler.setScrolling(true)
        var ran = 0
        assertFalse(scheduler.offer { ran = 1 })
        assertEquals(1, scheduler.pendingCount)
        assertNull(scheduler.pollIfQuiet())
        scheduler.setScrolling(false)
        val task = scheduler.pollIfQuiet()
        assertNotNull(task)
        task?.invoke()
        assertEquals(1, ran)
        assertEquals(0, scheduler.pendingCount)

        // 5. HostToolPanelMath 列数重排 & 缩放枢轴
        assertEquals(1, HostToolPanelMath.resolveColumns(360, HostToolColumnMode.ONE))
        assertEquals(2, HostToolPanelMath.resolveColumns(220, HostToolColumnMode.TWO))
        assertEquals(3, HostToolPanelMath.resolveColumns(220, HostToolColumnMode.THREE))
        assertEquals(1, HostToolPanelMath.resolveColumns(220, HostToolColumnMode.AUTO))
        assertEquals(2, HostToolPanelMath.resolveColumns(280, HostToolColumnMode.AUTO))
        assertEquals(3, HostToolPanelMath.resolveColumns(370, HostToolColumnMode.AUTO))
        val (px, py) = HostToolPanelMath.computePivot(
            panelX = 100,
            panelY = 200,
            panelWidth = 300,
            panelHeight = 400,
            anchor = HostTouchBox(500f, 350f, 560f, 410f),
        )
        assertEquals(300f, px, 0.01f)
        assertEquals(180f, py, 0.01f)

        // 6. FloatingViewportReflow & FloatingPointerStream
        val reflow = FloatingViewportReflow()
        var reflowCount = 0
        reflow.requestOrDefer { reflowCount++ }
        assertEquals(1, reflowCount)
        reflow.beginInteraction()
        reflow.requestOrDefer { reflowCount += 10 }
        reflow.requestOrDefer { reflowCount += 100 } // 只保留最后一次重排
        assertEquals(1, reflowCount)
        reflow.endInteraction()
        assertEquals(101, reflowCount)

        val stream = FloatingPointerStream()
        assertTrue(stream.onDown(7))
        assertTrue(stream.onMove(7))
        assertFalse(stream.onMove(8))
        assertTrue(stream.onSecondaryPointerDown())
        assertFalse(stream.isActive)
        assertFalse(stream.onMove(7))

        // 7. HostAdaptSuppressionPolicy
        assertTrue(HostAdaptSuppressionPolicy.isSuitable(false, false, false, false, false))
        assertFalse(HostAdaptSuppressionPolicy.isSuitable(true, false, false, false, false))
        assertFalse(HostAdaptSuppressionPolicy.isSuitable(false, true, false, false, false))
        assertFalse(HostAdaptSuppressionPolicy.isSuitable(false, false, true, false, false))
        assertFalse(HostAdaptSuppressionPolicy.isSuitable(false, false, false, true, false))
        assertFalse(HostAdaptSuppressionPolicy.isSuitable(false, false, false, false, true))
    }

    @Test
    fun hostFloatingPositionStoreHandlesSameProcessConcurrentWritesWithoutLockOverlap() {
        val dir = Files.createTempDirectory("clearkit_pos_store_concurrent").toFile()
        val pool = Executors.newFixedThreadPool(6)
        try {
            val file = File(dir, "positions.txt")
            val tasks = (1..6).map { worker ->
                Callable {
                    val store = HostFloatingPositionStore(file)
                    repeat(15) { step ->
                        store.mergeSave(
                            mapOf(
                                "scene_${worker}_$step" to HostFloatingPosition(
                                    rightEdge = (worker + step) % 2 == 0,
                                    yFraction = 0.2f + (step % 5) * 0.1f,
                                ),
                            ),
                        )
                        store.load()
                    }
                    true
                }
            }
            val futures = pool.invokeAll(tasks)
            for (f in futures) {
                assertTrue(f.get(15, TimeUnit.SECONDS))
            }
            val finalSnapshot = HostFloatingPositionStore(file).load()
            assertEquals(6 * 15, finalSnapshot.entries.size)
        } finally {
            pool.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun hostContextIsolationHandlesNonFiniteMaxFontScaleSafely() {
        val m = HostContextIsolation.resolveSafeMetricsPure(
            appDensity = 3.0f,
            appFontScale = 2.0f,
            systemDensity = 3.0f,
            maxFontScale = Float.NaN,
        )
        assertEquals(HostContextIsolation.MAX_FONT_SCALE, m.fontScale, 0.001f)
    }
}
