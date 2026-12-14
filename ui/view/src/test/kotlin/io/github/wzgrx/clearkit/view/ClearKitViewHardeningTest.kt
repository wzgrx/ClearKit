package io.github.wzgrx.clearkit.view

import android.app.Application
import android.view.Window
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * ClearKit `:clearkit-view` 深度硬化回归与 `HostPreviewStyleMapper` 纯 JVM 单测套件：
 * 覆盖 P0-1 / P0-5 / P1-14 / P1-19 / P1-24 / P1-25 / P1-26 / P1-29 / P1-30 / P1-35 /
 * P2-6 / P2-7 / P2-8 以及 CK-2.3 `HostPreviewStyleMapper`。
 */
class ClearKitViewHardeningTest {

    // ---- P0-1：HostOverlayStack.resolveWindowOf 命中空/非 Window mWindow 字段不死循环 ----

    private open class NullWindowDecor : FrameLayout(Application()) {
        @Suppress("unused")
        private var mWindow: Window? = null
    }

    private class ShadowedNonWindowDecor : NullWindowDecor() {
        @Suppress("unused")
        private var mWindow: String = "not-a-window"
    }

    private open class NullWindowHolder {
        @Suppress("unused")
        private var mWindow: Window? = null
    }

    private class ShadowedNonWindowHolder : NullWindowHolder() {
        @Suppress("unused")
        private var mWindow: String = "not-a-window"
    }

    @Test
    fun hostOverlayStackResolveWindowTerminatesOnNullAndNonWindowField() {
        assertNull(HostOverlayStack.resolveWindowReflect(NullWindowHolder()))
        assertNull(HostOverlayStack.resolveWindowReflect(ShadowedNonWindowHolder()))
        assertNull(HostOverlayStack.resolveWindowOf(NullWindowDecor()))
        assertNull(HostOverlayStack.resolveWindowOf(ShadowedNonWindowDecor()))
    }

    // ---- P0-5：HostEditDiscardGuard 脏态下连续请求关闭持续拦截 ----

    @Test
    fun hostEditDiscardGuardNeverAllowsRepeatedDismissWhileDirty() {
        var dirty = true
        val guard = HostEditDiscardGuard { dirty }

        val first = guard.onRequestDismiss()
        assertFalse(first.first)
        assertTrue("首次拦截应触发拒绝触觉", first.second)
        assertTrue(guard.confirmingDiscard)

        val second = guard.onRequestDismiss()
        assertFalse("第二次普通关闭仍必须被拦截", second.first)
        assertFalse("二次拦截不再重复触发拒绝触觉", second.second)
        assertTrue(guard.confirmingDiscard)

        val third = guard.onRequestDismiss()
        assertFalse("第三次普通关闭仍必须被拦截", third.first)
        assertFalse(third.second)

        // 重置同步清除放弃确认状态
        guard.onReset()
        assertFalse(guard.confirmingDiscard)

        // 不再脏态后才放行普通关闭
        dirty = false
        val clean = guard.onRequestDismiss()
        assertTrue(clean.first)
        assertFalse(clean.second)
        assertFalse(guard.confirmingDiscard)
    }

    // ---- P1-14 + P2-6 + P2-7：对比度兜底、高对比 Hero、带符号 Hex 拒收与 ViewAccent 防御拷贝 ----

    @Test
    fun midGraySeedMeetsWcagContrastAndHighContrastEnhancesHero() {
        // #777777：默认 #FFFFFF (4.48) 与 #0E1418 (4.14) 均不足 4.5，应兜底纯黑 #000000 (4.69)
        val bestOnMidGray = bestOnColor(0xFF777777.toInt())
        assertEquals(0xFF000000.toInt(), bestOnMidGray)
        assertTrue(viewContrastRatio(bestOnMidGray, 0xFF777777.toInt()) >= 4.5)

        val trickySeeds = listOf(
            0xFF666666.toInt(),
            0xFF707070.toInt(),
            0xFF757575.toInt(),
            0xFF777777.toInt(),
            0xFF787878.toInt(),
            0xFF808080.toInt(),
            0xFF888888.toInt(),
        )
        for (seed in trickySeeds) {
            val accent = ViewAccent.from(seed)
            for (dark in listOf(false, true)) {
                val normal = clearViewColors(accent, dark = dark, highContrast = false)
                val hc = clearViewColors(accent, dark = dark, highContrast = true)
                assertTrue("onAccent/accent >= 4.5", viewContrastRatio(normal.onAccent, normal.accent) >= 4.5)
                assertTrue("onHero/hero >= 4.5", viewContrastRatio(normal.onHero, normal.hero) >= 4.5)
                assertTrue("onHeroSecondary/hero >= 4.5", viewContrastRatio(normal.onHeroSecondary, normal.hero) >= 4.5)
                assertTrue("accentInk/surface >= 4.5", viewContrastRatio(normal.accentInk, normal.surface) >= 4.5)
                assertTrue("accentInk/accentSoft >= 4.5", viewContrastRatio(normal.accentInk, normal.accentSoft) >= 4.5)

                assertTrue(
                    "高对比模式 Hero 主前景对比度不得弱于普通模式",
                    viewContrastRatio(hc.onHero, hc.hero) >= viewContrastRatio(normal.onHero, normal.hero),
                )
                assertTrue(
                    "高对比模式 Hero 次前景对比度不得弱于普通模式",
                    viewContrastRatio(hc.onHeroSecondary, hc.hero) >= viewContrastRatio(normal.onHeroSecondary, normal.hero),
                )
                assertEquals(
                    computeViewHeroLiveDotColor(hc.hero, hc.onHero),
                    hc.heroLiveDotColor,
                )
            }
        }
    }

    @Test
    fun parseViewAccentRejectsSignedHexStrings() {
        val invalid = listOf("#+12345", "#-00001", "+123456", "-123456", "#+1234567", "#-1234567", "0x123456", "#12345G")
        for (raw in invalid) {
            assertNull("应拒绝非法强调色串：$raw", parseViewAccent(raw))
        }
        assertEquals(0xFF0B6E69.toInt(), parseViewAccent("#0B6E69"))
        assertEquals(0xFF0B6E69.toInt(), parseViewAccent("0b6e69"))
        assertEquals(0xFF0B6E69.toInt(), parseViewAccent("#800B6E69"))
    }

    @Test
    fun viewAccentDefensiveCopiesProtectPresetsAndValidateLength() {
        val originalTealLight0 = ViewAccent.Teal.light[0]
        val originalTealDark0 = ViewAccent.Teal.dark[0]

        val mutatedLight = ViewAccent.Teal.light
        mutatedLight[0] = 0xFFFF0000.toInt()
        val mutatedDark = ViewAccent.Teal.dark
        mutatedDark[0] = 0xFFFF0000.toInt()

        assertEquals(originalTealLight0, ViewAccent.Teal.light[0])
        assertEquals(originalTealDark0, ViewAccent.Teal.dark[0])

        val srcLight = intArrayOf(0xFF0B6E69.toInt(), 0xFFFFFFFF.toInt(), 0xFFDCF1EE.toInt(), 0xFF08524E.toInt())
        val srcDark = intArrayOf(0xFF4FD1C5.toInt(), 0xFF00302C.toInt(), 0xFF1C3B39.toInt(), 0xFF7FE3DA.toInt())
        val custom = ViewAccent(srcLight, srcDark)
        srcLight[0] = 0xFF000000.toInt()
        assertEquals(0xFF0B6E69.toInt(), custom.light[0])

        try {
            ViewAccent(intArrayOf(1, 2, 3), srcDark)
            fail("长度小于 4 的 ViewAccent 应抛出 IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // 预期行为
        }
        try {
            ViewAccent(srcLight, intArrayOf(1, 2))
            fail("深色数组长度小于 4 应抛出 IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // 预期行为
        }
    }

    // ---- P1-19：HostTouchGate 包装链检测（含环路安全终止） ----

    private fun emptyWindowCallback(): Window.Callback {
        val handler = java.lang.reflect.InvocationHandler { _, _, _ -> false }
        return java.lang.reflect.Proxy.newProxyInstance(
            Window.Callback::class.java.classLoader,
            arrayOf(Window.Callback::class.java),
            handler,
        ) as Window.Callback
    }

    private inner class DummyCallback(
        @JvmField var wrapped: Window.Callback? = null,
    ) : Window.Callback by emptyWindowCallback()

    @Test
    fun hostTouchGateCallbackWrappingDetectsDelegationReplacementAndCycles() {
        val target = DummyCallback()
        val wrapper = DummyCallback(target)
        val unrelated = DummyCallback()
        val cycleA = DummyCallback()
        val cycleB = DummyCallback(cycleA)
        cycleA.wrapped = cycleB

        assertTrue(HostTouchGate.isCallbackWrapping(target, target))
        assertTrue(HostTouchGate.isCallbackWrapping(wrapper, target))
        assertFalse(HostTouchGate.isCallbackWrapping(unrelated, target))
        assertFalse(HostTouchGate.isCallbackWrapping(cycleA, target))
        assertFalse(HostTouchGate.isCallbackWrapping(null, target))
    }

    // ---- P1-04：HostTouchGate 反射遍历显式隔离 LinkageError，不吞 VirtualMachineError ----

    private open inner class ParentCallbackWrapper(
        @JvmField var parentWrapped: Window.Callback? = null,
    ) : Window.Callback by emptyWindowCallback()

    private inner class ChildCallbackWrapper(
        @JvmField var optionalSdkField: Any? = null,
        @JvmField var directWrapped: Window.Callback? = null,
        parent: Window.Callback? = null,
    ) : ParentCallbackWrapper(parent)

    @Test
    fun p1_04_hostTouchGateReflectionIsolatesLinkageErrorWithoutSwallowingVmError() {
        val target = DummyCallback()
        val childWithParent = ChildCallbackWrapper(parent = target)
        val childWithDirect = ChildCallbackWrapper(directWrapped = target)

        // 1. 子类 declaredFields 抛 NoClassDefFoundError 时，仍安全跳过并继续沿父类找到 target
        assertTrue(
            HostTouchGate.isCallbackWrapping(
                outer = childWithParent,
                target = target,
                declaredFieldsOf = { cls ->
                    if (cls == ChildCallbackWrapper::class.java) {
                        throw NoClassDefFoundError("missing optional host SDK class")
                    }
                    cls.declaredFields
                },
                fieldTypeOf = { it.type },
                readField = { field, instance ->
                    field.isAccessible = true
                    field.get(instance)
                },
            ),
        )

        // 2. 单个字段 field.type 抛 NoClassDefFoundError 时，仅跳过该字段并继续命中后续包装字段
        assertTrue(
            HostTouchGate.isCallbackWrapping(
                outer = childWithDirect,
                target = target,
                declaredFieldsOf = { it.declaredFields },
                fieldTypeOf = { field ->
                    if (field.name == "optionalSdkField") {
                        throw NoClassDefFoundError("missing optional field type")
                    }
                    field.type
                },
                readField = { field, instance ->
                    field.isAccessible = true
                    field.get(instance)
                },
            ),
        )

        // 3. field.get 抛 LinkageError 或 SecurityException 时不崩溃，安全返回 false
        assertFalse(
            HostTouchGate.isCallbackWrapping(
                outer = childWithDirect,
                target = target,
                declaredFieldsOf = { it.declaredFields },
                fieldTypeOf = { it.type },
                readField = { _, _ -> throw LinkageError("broken link on field read") },
            ),
        )
        assertFalse(
            HostTouchGate.isCallbackWrapping(
                outer = childWithDirect,
                target = target,
                declaredFieldsOf = { it.declaredFields },
                fieldTypeOf = { it.type },
                readField = { _, _ -> throw SecurityException("restricted reflection") },
            ),
        )

        // 4. 严禁吞掉 VirtualMachineError（如 StackOverflowError / OutOfMemoryError）
        var vmErrorPropagated = false
        try {
            HostTouchGate.isCallbackWrapping(
                outer = childWithDirect,
                target = target,
                declaredFieldsOf = { throw StackOverflowError("simulated vm error") },
                fieldTypeOf = { it.type },
                readField = { field, instance -> field.get(instance) },
            )
        } catch (_: StackOverflowError) {
            vmErrorPropagated = true
        }
        assertTrue("VirtualMachineError 绝不可被吞掉", vmErrorPropagated)
    }

    // ---- P2-03：HostFloatingLifecycleTracker.claimAttach 多线程竞争严格单胜者 ----

    @Test
    fun p2_03_hostFloatingLifecycleClaimAttachIsAtomicAcrossThreads() {
        val tracker = HostFloatingLifecycleTracker<String>()
        val key = "ConcurrentActivity"
        val threadsPerRound = 12
        repeat(40) {
            val gen = tracker.requestAttach(key)
            val ready = CountDownLatch(threadsPerRound)
            val start = CountDownLatch(1)
            val done = CountDownLatch(threadsPerRound)
            val winners = AtomicInteger(0)
            repeat(threadsPerRound) {
                Thread {
                    ready.countDown()
                    start.await(3, TimeUnit.SECONDS)
                    if (tracker.claimAttach(key, gen)) {
                        winners.incrementAndGet()
                    }
                    done.countDown()
                }.start()
            }
            assertTrue(ready.await(3, TimeUnit.SECONDS))
            start.countDown()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals("同一世代多线程并发 claimAttach 必须且仅能成功一次", 1, winners.get())
            assertEquals(HostFloatingLifecycleTracker.State.ATTACHED, tracker.stateOf(key))
        }
    }

    // ---- P2-04：HostFloatingPositionStore 旧格式无版本头文件保留字面键 %41 不与 A 碰撞 ----

    @Test
    fun p2_04_hostFloatingPositionStorePreservesLegacyPercentKeysWithoutCollision() {
        val dir = Files.createTempDirectory("clearkit_pos_legacy_compat").toFile()
        try {
            val file = File(dir, "legacy_positions.txt")
            // 旧格式文件（无 # clearkit-pos-v2 标记头），同时包含字面量键 A 与 %41
            val legacyContent = """
                # legacy comment
                _reset=3
                A=L,0.2000
                %41=R,0.8000
            """.trimIndent() + "\n"
            file.writeText(legacyContent, Charsets.UTF_8)

            val store = HostFloatingPositionStore(file)
            val loadedLegacy = store.load()
            assertEquals(3L, loadedLegacy.resetRevision)
            assertEquals("旧格式文件必须保留 A 与 %41 为两个独立场景键", setOf("A", "%41"), loadedLegacy.entries.keys)
            assertEquals(false, loadedLegacy.entries["A"]?.rightEdge)
            assertEquals(0.20f, loadedLegacy.entries["A"]?.yFraction ?: -1f, 0.001f)
            assertEquals(true, loadedLegacy.entries["%41"]?.rightEdge)
            assertEquals(0.80f, loadedLegacy.entries["%41"]?.yFraction ?: -1f, 0.001f)

            // 增量写入自动升级为 v2 格式并对 %41 编码为 %2541，后续读取仍零碰撞
            val upgraded = store.mergeSave(
                mapOf("B" to HostFloatingPosition(rightEdge = false, yFraction = 0.50f)),
                expectedResetRevision = 3L,
            )
            assertEquals(setOf("A", "%41", "B"), upgraded.entries.keys)
            val rawUpgraded = file.readText(Charsets.UTF_8)
            assertTrue("升级后的文件应带有 v2 格式头", rawUpgraded.startsWith(HostFloatingPositionStore.FORMAT_V2_HEADER))
            assertTrue("v2 格式应对字面 %41 编码为 %2541", rawUpgraded.contains("%2541=R,0.8000"))

            val reloaded = store.load()
            assertEquals(setOf("A", "%41", "B"), reloaded.entries.keys)
            assertEquals(0.20f, reloaded.entries["A"]?.yFraction ?: -1f, 0.001f)
            assertEquals(0.80f, reloaded.entries["%41"]?.yFraction ?: -1f, 0.001f)
            assertEquals(0.50f, reloaded.entries["B"]?.yFraction ?: -1f, 0.001f)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- P1-24：HostFloatingLifecycleTracker.claimAttach 同代唯一消费 ----

    @Test
    fun hostFloatingLifecycleClaimAttachPreventsDuplicateSameGenAttach() {
        val tracker = HostFloatingLifecycleTracker<String>()
        val key = "HomeActivity"
        val gen = tracker.requestAttach(key)

        assertTrue(tracker.claimAttach(key, gen))
        assertFalse("同世代二次 claimAttach 必须返回 false", tracker.claimAttach(key, gen))
        assertTrue(tracker.releaseAttachClaim(key, gen))
        assertTrue("释放认领后可再次消费一次", tracker.claimAttach(key, gen))

        // retryForWindowToken 即时就绪路径连调两次也仅触发一次 onReady
        val genImmediate = tracker.requestAttach("ImmediateAct")
        val scheduled = ArrayDeque<() -> Unit>()
        val cold = HostFloatingColdStart(tracker) { _, task -> scheduled.addLast(task) }
        var immediateCalls = 0
        cold.retryForWindowToken("ImmediateAct", genImmediate, isReady = { true }, onReady = { immediateCalls++ })
        cold.retryForWindowToken("ImmediateAct", genImmediate, isReady = { true }, onReady = { immediateCalls++ })
        assertEquals(1, immediateCalls)

        // retryForWindowToken 延迟路径并发发起两组重试也仅触发一次 onReady
        val genDelayed = tracker.requestAttach("DelayedAct")
        var ready = false
        var delayedCalls = 0
        cold.retryForWindowToken("DelayedAct", genDelayed, delaysMs = longArrayOf(50L, 100L), isReady = { ready }, onReady = { delayedCalls++ })
        cold.retryForWindowToken("DelayedAct", genDelayed, delaysMs = longArrayOf(50L, 100L), isReady = { ready }, onReady = { delayedCalls++ })
        ready = true
        while (scheduled.isNotEmpty()) {
            scheduled.removeFirst().invoke()
        }
        assertEquals(1, delayedCalls)
    }

    // ---- P1-25 / P1-26 / P2-8：HostFloatingPositionStore 键编码、超容保护、非法方向与溢出保护 ----

    @Test
    fun hostFloatingPositionStorePreservesHashKeysAvoidsCollisionsAndProtectsCorruptFiles() {
        val dir = Files.createTempDirectory("clearkit_pos_harden").toFile()
        try {
            val file = File(dir, "positions.txt")
            val store = HostFloatingPositionStore(file)

            // 1. #home 往返 + a=b 与 a_b 与 a%23b 互不碰撞 + 超长键不截断覆盖 96 字符键
            val key96 = "k".repeat(HostFloatingPositionStore.MAX_KEY_LENGTH)
            val key97 = key96 + "x"
            val saved = store.mergeSave(
                mapOf(
                    "#home" to HostFloatingPosition(rightEdge = false, yFraction = 0.31f),
                    "a=b" to HostFloatingPosition(rightEdge = true, yFraction = 0.44f),
                    "a_b" to HostFloatingPosition(rightEdge = false, yFraction = 0.77f),
                    "a%23b" to HostFloatingPosition(rightEdge = true, yFraction = 0.55f),
                    key96 to HostFloatingPosition(rightEdge = false, yFraction = 0.20f),
                    key97 to HostFloatingPosition(rightEdge = true, yFraction = 0.88f),
                ),
            )
            assertEquals(5, saved.entries.size)
            val loaded = store.load()
            assertEquals(5, loaded.entries.size)
            assertEquals(false, loaded.entries["#home"]?.rightEdge)
            assertEquals(0.31f, loaded.entries["#home"]?.yFraction ?: -1f, 0.001f)
            assertEquals(true, loaded.entries["a=b"]?.rightEdge)
            assertEquals(0.44f, loaded.entries["a=b"]?.yFraction ?: -1f, 0.001f)
            assertEquals(false, loaded.entries["a_b"]?.rightEdge)
            assertEquals(0.77f, loaded.entries["a_b"]?.yFraction ?: -1f, 0.001f)
            assertEquals(0.55f, loaded.entries["a%23b"]?.yFraction ?: -1f, 0.001f)
            assertEquals("超长键不得静默截断覆盖 96 字符原键", 0.20f, loaded.entries[key96]?.yFraction ?: -1f, 0.001f)
            assertNull(loaded.entries[key97])

            // 2. P2-8：非法方向跳过 + 非法 _reset 不覆盖先前有效修订号
            val parsed = store.parseSnapshot(
                """
                # comment line
                _reset=12
                _reset=invalid
                _reset=-5
                good_l=L,0.3000
                good_r=R,0.7000
                bad_side=invalid,0.5000
                bad_side2=X,0.5000
                """.trimIndent(),
            )
            assertEquals(12L, parsed.resetRevision)
            assertEquals(setOf("good_l", "good_r"), parsed.entries.keys)
            assertEquals(false, parsed.entries["good_l"]?.rightEdge)
            assertEquals(true, parsed.entries["good_r"]?.rightEdge)

            // 3. P1-26：超容文件（> 64KiB）执行 mergeSave 必须抛异常并保持原文件完整不被覆盖
            val oversizedFile = File(dir, "oversized.txt")
            val oversizedContent = buildString {
                append("_reset=12\n")
                append("keep=L,0.4000\n")
                repeat(4000) { append("# padding line $it 0123456789abcdef\n") }
            }
            oversizedFile.writeText(oversizedContent, Charsets.UTF_8)
            assertTrue(oversizedFile.length() > HostFloatingPositionStore.MAX_FILE_BYTES)
            val oversizedStore = HostFloatingPositionStore(oversizedFile)
            assertEquals(HostPositionSnapshot(), oversizedStore.load())
            try {
                oversizedStore.mergeSave(mapOf("new" to HostFloatingPosition()), expectedResetRevision = 1L)
                fail("超容文件 mergeSave 应中止并抛出异常")
            } catch (_: IllegalStateException) {
                // 预期中止
            }
            assertEquals("原超容文件内容不得被覆盖破坏", oversizedContent, oversizedFile.readText(Charsets.UTF_8))

            // 4. P2-8：_reset=Long.MAX_VALUE 防溢出
            val maxFile = File(dir, "max_reset.txt")
            maxFile.writeText("_reset=${Long.MAX_VALUE}\n", Charsets.UTF_8)
            val maxStore = HostFloatingPositionStore(maxFile)
            assertEquals(Long.MAX_VALUE, maxStore.load().resetRevision)
            try {
                maxStore.resetAll()
                fail("Long.MAX_VALUE 递增应抛出异常防止负溢")
            } catch (_: IllegalStateException) {
                // 预期行为
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- P1-29：HostNavRouteStack 同路由多实例滚动位置独立 ----

    @Test
    fun hostNavRouteStackKeepsScrollPositionsIndependentPerStackEntry() {
        val stack = HostNavRouteStack("A") { it }
        stack.push("A", currentScrollY = 120)
        stack.push("A", currentScrollY = 360)
        assertEquals(3, stack.depth)
        assertEquals(0, stack.currentScrollY)

        assertEquals("A", stack.pop())
        assertEquals("出栈回到第二层 A 应恢复 360", 360, stack.currentScrollY)
        assertEquals(360, stack.savedScrollYOf("A"))

        assertEquals("A", stack.pop())
        assertEquals("出栈回到根层 A 应恢复 120", 120, stack.currentScrollY)
        assertEquals(120, stack.savedScrollYOf("A"))

        stack.push("B", currentScrollY = 240)
        stack.replaceTop("C")
        assertEquals("replaceTop 后新条目滚动位置应从 0 开始", 0, stack.currentScrollY)
        assertEquals("根层 A 的滚动位置不受 replaceTop 影响", 240, stack.savedScrollYOf("A"))
    }

    // ---- P1-30：HostAdaptCard 折叠期间保留进度更新与重复折叠不丢原状态 ----

    @Test
    fun hostAdaptCardPreservesProgressUpdatesWhileCollapsedToPill() {
        val colors = clearViewColors(ViewAccent.Teal, dark = false)
        val card = HostAdaptCard(colors)
        card.show(
            activity = null,
            state = HostAdaptCardState(
                mode = HostAdaptCardMode.ADAPTING,
                title = "正在适配",
                progress = 0.2f,
            ),
        )
        card.collapseToEdgePill(activity = null, pillLabel = "重开生效 3")
        assertTrue(card.isCollapsedToPill)
        card.updateProgress(0.85f, counterLeft = "85 / 100", counterRight = "85%")
        val restored = card.restorableState()
        assertNotNull(restored)
        assertEquals(0.85f, restored?.progress ?: -1f, 0.001f)
        assertEquals("85 / 100", restored?.counterLeft)
        assertEquals("85%", restored?.counterRight)

        // 重复折叠不丢失已有最新进度状态
        card.collapseToEdgePill(activity = null, pillLabel = "重开生效 4")
        assertEquals(0.85f, card.restorableState()?.progress ?: -1f, 0.001f)
    }

    // ---- P1-35：HostContextIsolation 合法副屏低 DPI 不被误判为宿主污染 ----

    @Test
    fun hostContextIsolationHonorsLegitimateSecondaryDisplayDensity() {
        // 主屏系统密度 3.0，副屏真实物理密度 1.0，Activity 密度 1.0：必须保持 1.0 而非放大为 3.0
        val refSecondary = HostContextIsolation.resolveReferenceDensity(displayDensity = 1.0f, systemDensity = 3.0f)
        assertEquals(1.0f, refSecondary, 0.001f)
        val secondaryMetrics = HostContextIsolation.resolveSafeMetricsPure(
            appDensity = 1.0f,
            appFontScale = 1.0f,
            systemDensity = refSecondary,
        )
        assertEquals(1.0f, secondaryMetrics.density, 0.001f)

        // 副屏上被宿主 AutoSize 篡改为 2.5（偏离副屏物理基准 1.0 超 15%）：应回退副屏真实基准 1.0
        val poisonedSecondary = HostContextIsolation.resolveSafeMetricsPure(
            appDensity = 2.5f,
            appFontScale = 1.0f,
            systemDensity = refSecondary,
        )
        assertEquals(1.0f, poisonedSecondary.density, 0.001f)

        // 无 Display 或非法 Display 密度安全回退 systemDensity
        assertEquals(3.0f, HostContextIsolation.resolveReferenceDensity(displayDensity = null, systemDensity = 3.0f), 0.001f)
        assertEquals(3.0f, HostContextIsolation.resolveReferenceDensity(displayDensity = Float.NaN, systemDensity = 3.0f), 0.001f)
        assertEquals(3.0f, HostContextIsolation.resolveReferenceDensity(displayDensity = 0f, systemDensity = 3.0f), 0.001f)
    }

    // ---- CK-2.3：HostPreviewStyleMapper 全样式/全语义映射校验 ----

    @Test
    fun hostPreviewStyleMapperResolvesAllStylesAndEffectsAcrossThemes() {
        for (dark in listOf(false, true)) {
            val c = clearViewColors(ViewAccent.Teal, dark = dark)
            val p = c.preview

            // MEDIA 深色媒体舞台
            val media = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("m", "视频舞台", style = HostPreviewStyle.MEDIA),
                c,
            )
            assertEquals(p.mediaStage, media.backgroundColor)
            assertEquals(p.onMedia, media.textColor)
            assertEquals(p.onMediaSecondary, media.secondaryTextColor)
            assertFalse(media.strikeThrough)

            // OVERLAY 芯片（正常 / 已隐藏删除线 / 上下文）
            val overlayNormal = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("o1", "弹幕", style = HostPreviewStyle.OVERLAY, effect = HostPreviewEffect.HIDE, active = false),
                c,
            )
            assertEquals(p.overlayChip, overlayNormal.backgroundColor)
            assertEquals(p.onMedia, overlayNormal.textColor)
            assertFalse(overlayNormal.strikeThrough)

            val overlayHidden = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("o2", "礼物", style = HostPreviewStyle.OVERLAY, effect = HostPreviewEffect.HIDE, active = true),
                c,
            )
            assertEquals(p.overlayChipStruck, overlayHidden.backgroundColor)
            assertEquals(p.onMediaMuted, overlayHidden.textColor)
            assertTrue(overlayHidden.strikeThrough)
            assertEquals("✕", overlayHidden.badgeText)
            assertEquals(p.overlayDanger, overlayHidden.badgeTextColor)

            val overlayCtx = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("o3", "进度条", style = HostPreviewStyle.OVERLAY, effect = HostPreviewEffect.CONTEXT),
                c,
            )
            assertEquals(p.overlayChipContext, overlayCtx.backgroundColor)
            assertEquals(p.onOverlayContext, overlayCtx.textColor)

            // PLAIN 全部 5 种语义
            val plainHideOn = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("p1", "广告", style = HostPreviewStyle.PLAIN, effect = HostPreviewEffect.HIDE, active = true),
                c,
            )
            assertEquals(c.seg, plainHideOn.backgroundColor)
            assertTrue(plainHideOn.strikeThrough)
            assertEquals("✕", plainHideOn.badgeText)

            val plainAddOn = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("p2", "快捷按钮", style = HostPreviewStyle.PLAIN, effect = HostPreviewEffect.ADD, active = true),
                c,
            )
            assertEquals(c.accentSoft, plainAddOn.backgroundColor)
            assertEquals(c.accentInk, plainAddOn.textColor)

            val plainValueChanged = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("p3", "倍速", style = HostPreviewStyle.PLAIN, effect = HostPreviewEffect.VALUE, changed = true, valueLabel = "1.5x"),
                c,
            )
            assertEquals(c.accentSoft, plainValueChanged.backgroundColor)
            assertEquals("1.5x", plainValueChanged.badgeText)

            val plainMarkOn = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("p4", "日志", style = HostPreviewStyle.PLAIN, effect = HostPreviewEffect.MARK, active = true, mark = "详细"),
                c,
            )
            assertEquals(c.accentSoft, plainMarkOn.backgroundColor)
            assertEquals("详细", plainMarkOn.badgeText)

            val plainContext = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("p5", "正文", style = HostPreviewStyle.PLAIN, effect = HostPreviewEffect.CONTEXT),
                c,
            )
            assertEquals(c.muted, plainContext.backgroundColor)
            assertEquals(c.textSecondary, plainContext.textColor)

            // 容器样式：GROUP / TABS / KEYBOARD / LIST 展开态与整块隐藏折叠态
            for (style in listOf(HostPreviewStyle.GROUP, HostPreviewStyle.TABS, HostPreviewStyle.KEYBOARD, HostPreviewStyle.LIST)) {
                val visible = HostPreviewStyleMapper.resolve(
                    HostPreviewBlock("c_$style", "区块", style = style, effect = HostPreviewEffect.HIDE, active = false),
                    c,
                )
                assertFalse(visible.strikeThrough)
                assertNotEquals(c.seg, visible.backgroundColor)

                val collapsed = HostPreviewStyleMapper.resolve(
                    HostPreviewBlock("h_$style", "区块", style = style, effect = HostPreviewEffect.HIDE, active = true),
                    c,
                )
                assertTrue(collapsed.strikeThrough)
                assertEquals(c.seg, collapsed.backgroundColor)
                assertEquals("整块已隐藏", collapsed.badgeText)
            }

            // ROW 样式
            val rowVisual = HostPreviewStyleMapper.resolve(
                HostPreviewBlock("r1", "一行", style = HostPreviewStyle.ROW, effect = HostPreviewEffect.HIDE, active = false),
                c,
            )
            assertEquals(c.surface, rowVisual.backgroundColor)
            assertFalse(rowVisual.strikeThrough)
        }
    }
}
