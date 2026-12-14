package io.github.clearkit.starter.app

import android.content.Context
import org.robolectric.RuntimeEnvironment
import io.github.clearkit.starter.app.bridge.BridgeCall
import io.github.clearkit.starter.app.bridge.BridgeHandlers
import io.github.clearkit.starter.app.data.ChangeJournal
import io.github.clearkit.starter.app.data.ConfigHistory
import io.github.clearkit.starter.app.data.HostControl
import io.github.clearkit.starter.app.data.Root
import io.github.clearkit.starter.app.data.SettingsStore
import io.github.clearkit.starter.app.data.StatsRepository
import io.github.clearkit.starter.app.data.StatusRepository
import io.github.clearkit.starter.app.data.Updater
import io.github.clearkit.starter.app.ui.components.parseSpeedPercent
import io.github.clearkit.starter.app.ui.pages.UpdateCheckCoordinator
import io.github.clearkit.starter.app.ui.pages.routeParam
import io.github.clearkit.starter.model.HOST_PACKAGE
import io.github.clearkit.starter.model.bridge.HostStats
import io.github.clearkit.starter.model.bridge.RuntimeStatus
import io.github.clearkit.starter.model.bridge.SettingsBatchRequest
import io.github.clearkit.starter.model.bridge.SettingsChange
import io.github.clearkit.starter.model.bridge.SettingsSnapshot
import io.github.clearkit.starter.model.config.ConfigDocument
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StarterSecurityAndDataTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun configHistoryBlocksPathTraversalIds() {
        val history = ConfigHistory(context)
        val secretFile = File(context.filesDir, "secret.json").apply { writeText("""{"format":"clearstarter-config","version":1,"values":{}}""") }
        try {
            val attacks = listOf(
                "../secret",
                "../../shared_prefs/host_settings",
                "123/../../secret",
                "..\\secret",
                "123.json",
                "abc",
                "",
                "123-45-6",
            )
            for (badId in attacks) {
                assertFalse("应拒绝非法 ID：$badId", ConfigHistory.isValidId(badId))
                assertNull("不应读出越界文件：$badId", history.read(badId))
                assertNull("不应读出越界原文：$badId", history.text(badId))
                assertFalse("不应删除越界文件：$badId", history.delete(badId))
            }
            assertTrue("越界文件必须保持完整", secretFile.isFile)
            assertTrue(ConfigHistory.isValidId("1700000000000"))
            assertTrue(ConfigHistory.isValidId("1700000000000-2"))
        } finally {
            secretFile.delete()
        }
    }

    @Test
    fun routeActivitySanitizesTraversalAndControlChars() {
        assertEquals("config", RouteActivity.sanitizeExternalRoute("config/history/item?id=../../shared_prefs/host_settings"))
        assertEquals("config", RouteActivity.sanitizeExternalRoute("config/history/item?id=bad-id"))
        assertEquals("config/history/item?id=1700000000000-1", RouteActivity.sanitizeExternalRoute("config/history/item?id=1700000000000-1"))
        assertEquals("", RouteActivity.sanitizeExternalRoute("adapt\n;rm -rf /"))
        assertNull(routeParam("adapt", "adapt"))
    }

    @Test
    fun hostControlAndRootRejectShellInjection() {
        val maliciousPackages = listOf(
            "com.example.host; id",
            "com.example.host\$(whoami)",
            "com.example.host`id`",
            "com.example.host\nid",
            "com.example.host && rm -rf /",
            "../evil",
            "123.starts.with.digit",
            "",
        )
        for (pkg in maliciousPackages) {
            assertFalse("应拒绝非法包名：$pkg", HostControl.isValidPackageName(pkg))
        }
        assertTrue(HostControl.isValidPackageName(HOST_PACKAGE))

        assertTrue(HostControl.isValidComponentName("com.example.host/.MainActivity"))
        assertFalse(HostControl.isValidComponentName("com.example.host/.Main; id"))
        assertFalse(HostControl.isValidComponentName("com.example.host/\$(id)"))

        assertTrue(Root.isRootUid("0\n"))
        assertFalse(Root.isRootUid("1000\n"))
        assertFalse(Root.isRootUid("10000\n"))
    }

    @Test
    fun updaterOnlyAllowsTrustedHttpsUrls() {
        assertTrue(Updater.isTrustedApkUrl("https://github.com/OWNER/ClearStarter/releases/download/v1.0/app.apk"))
        assertTrue(Updater.isTrustedApkUrl("https://objects.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(Updater.isTrustedApkUrl("http://github.com/OWNER/ClearStarter/releases/download/v1.0/app.apk"))
        assertFalse(Updater.isTrustedApkUrl("https://evil.example.com/app.apk"))
        assertFalse(Updater.isTrustedApkUrl("https://github.com.evil.example/app.apk"))
        assertFalse(Updater.isTrustedApkUrl("file:///data/local/tmp/app.apk"))
    }

    @Test
    fun bridgeRejectsForeignPackageAndConflictingKeys() {
        val app = ModuleApp.instance
        val foreignCall = BridgeCall(
            app = app,
            method = "host.adapt",
            arg = HOST_PACKAGE,
            json = null,
            callerPackages = setOf("com.other.unrelated"),
            isSelfCall = false,
        )
        var rejected = false
        try {
            foreignCall.requireAuthorizedPackage(HOST_PACKAGE)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("非归属包名必须拒绝", rejected)

        // 同一键跨类型桶重复 + values/reset 同时冲突均应被拒绝
        val dupAndConflict = SettingsChange(
            values = SettingsSnapshot(
                bools = mapOf(Settings.Cleanup.exampleAds.key to false, Settings.Misc.exampleToast.key to true),
                ints = mapOf(Settings.Cleanup.exampleAds.key to 1),
            ),
            reset = listOf(Settings.Misc.exampleToast.key),
        )
        val result = BridgeHandlers.write(app, dupAndConflict)
        assertTrue(Settings.Cleanup.exampleAds.key in result.rejected)
        assertTrue(Settings.Misc.exampleToast.key in result.rejected)
        assertFalse(Settings.Cleanup.exampleAds.key in result.applied)
        assertFalse(Settings.Misc.exampleToast.key in result.applied)
    }

    @Test
    fun settingsStoreAndJournalCrossLayerUndoAndPerKeyRestart() {
        val store = SettingsStore(context)
        val journal = ChangeJournal(context)
        store.onWrite = { ev -> journal.record(ev.storageKey, ev.baseKey, ev.before, ev.after) }

        val mainLayer = ConfigScope.LAYERS[1].first
        store.set(Settings.Scope.enabled, true)
        store.set(Settings.Scope.edit, mainLayer)
        store.set(Settings.Misc.exampleCount, 9)

        val storageKey = ConfigScope.key(mainLayer, Settings.Misc.exampleCount.key)
        assertEquals(9, store.rawStored(storageKey))

        // 切回全局层后再撤销，仍应精确撤销 mainLayer 而不误写全局层
        store.set(Settings.Scope.edit, ConfigScope.GLOBAL)
        val change = requireNotNull(journal.changes.value.firstOrNull { it.storageKey == storageKey })
        assertTrue(journal.undo(change, store))
        assertNull(store.rawStored(storageKey))
        assertNull(store.rawStored(Settings.Misc.exampleCount.key))

        // 按键时间戳清理待重启：仅清理旧于 startedAt 的键
        store.clearPendingRestart()
        store.set(Settings.Cleanup.adSdk, true)
        val mid = System.currentTimeMillis() + 50L
        store.hostStarted(mid)
        assertFalse(Settings.Cleanup.adSdk.key in store.pendingRestart.value)
    }

    @Test
    fun configHistoryApplyWritesAndVerifiesLayeredPlan() {
        val store = SettingsStore(context)
        val mainLayer = ConfigScope.LAYERS[1].first
        val scopedKey = ConfigScope.key(mainLayer, Settings.Misc.exampleCount.key)
        val doc = ConfigDocument.Document(
            meta = ConfigDocument.Meta(System.currentTimeMillis(), "测试"),
            values = mapOf(
                Settings.Misc.exampleCount.key to 4,
                scopedKey to 8,
            ),
        )
        val plan = ConfigDocument.plan(store.stored(), doc, ConfigDocument.Mode.MERGE)
        val bad = ConfigHistory.apply(store, plan)
        assertTrue("分层配置计划应全部落盘并通过读回核对：$bad", bad.isEmpty())
        assertEquals(4, store.rawStored(Settings.Misc.exampleCount.key))
        assertEquals(8, store.rawStored(scopedKey))
    }

    @Test
    fun speedParserRejectsNonFiniteInputsWithoutCrashing() {
        assertNull(parseSpeedPercent("NaN"))
        assertNull(parseSpeedPercent("Infinity"))
        assertNull(parseSpeedPercent("-Infinity"))
        assertNull(parseSpeedPercent("1e308"))
        assertEquals(125, parseSpeedPercent("1.25x"))
        assertEquals(150, parseSpeedPercent("1.5倍"))
    }

    @Test
    fun statusAndStatsRepositoriesRejectStaleReports() {
        val statusRepo = StatusRepository(context)
        val newer = RuntimeStatus("1.0", HOST_PACKAGE, 2, "2.0", true, false, true, emptyList(), reportedAt = 2000L)
        val older = RuntimeStatus("1.0", HOST_PACKAGE, 1, "1.0", false, false, true, emptyList(), reportedAt = 1000L)
        statusRepo.update(newer)
        statusRepo.update(older)
        assertEquals(2L, statusRepo.all.value[HOST_PACKAGE]?.hostVersionCode)

        val statsRepo = StatsRepository(context)
        statsRepo.update(HostStats(HOST_PACKAGE, mapOf("keep.a" to 3L, "drop.b" to 5L), reportedAt = 2000L))
        statsRepo.clearPrefix("drop.")
        assertEquals(mapOf("keep.a" to 3L), statsRepo.stats.value?.totals)
    }

    @Test
    fun astra_p1_01_updateChannelSwitchNeverDeadlocksBusyState() {
        val coord = UpdateCheckCoordinator()
        val first = requireNotNull(coord.beginCheck())
        assertEquals(1, first.first)
        assertFalse(first.second)
        assertTrue(coord.busy)
        assertTrue(coord.checking)

        // 检查更新期间切渠道：立即递增代次并释放 checking/busy，绝不永久锁死
        assertTrue(coord.switchChannel(nextPre = true))
        assertFalse("切换渠道后 busy 必须释放以便新渠道发起检查或选择文件", coord.busy)
        assertFalse(coord.checking)
        assertFalse("旧代次结果必须被忽略", coord.canApplyResult(first.first, first.second))

        // 在新渠道开启第二次检查，旧协程此时才进入 finally 绝不可误关新检查的 busy
        val second = requireNotNull(coord.beginCheck())
        assertTrue(coord.busy)
        coord.finishCheck(first.first)
        assertTrue("旧代次 finishCheck 不得清除新代次的 checking/busy", coord.busy)
        assertTrue(coord.canApplyResult(second.first, second.second))
        coord.finishCheck(second.first)
        assertFalse(coord.busy)

        // 文件核对进行中切渠道时，fileBusy 仍保持 busy 直到文件核对完成
        assertTrue(coord.beginFileOperation())
        assertTrue(coord.switchChannel(nextPre = false))
        assertTrue("文件核对未完成前 busy 仍应为 true", coord.busy)
        coord.finishFileOperation()
        assertFalse(coord.busy)
    }

    @Test
    fun astra_p1_02_03_04_bridgeBatchExcludesDupFromResetCommitsAtomicallyAndKeepsFullPointId() {
        val app = ModuleApp.instance
        app.settings.set(Settings.Misc.exampleCount, 6)
        app.settings.set(Settings.Cleanup.exampleAds, false)
        app.settings.set(Settings.Misc.exampleToast, true)

        // P1-02：同一键既跨类型桶重复（dupKeys）又出现在 reset，必须被拒绝且原值绝不被重置
        val tripleConflict = SettingsChange(
            values = SettingsSnapshot(
                bools = mapOf(Settings.Cleanup.exampleAds.key to true),
                ints = mapOf(Settings.Cleanup.exampleAds.key to 1),
            ),
            reset = listOf(Settings.Cleanup.exampleAds.key),
        )
        val conflictRes = BridgeHandlers.write(app, tripleConflict)
        assertTrue(Settings.Cleanup.exampleAds.key in conflictRes.rejected)
        assertFalse(Settings.Cleanup.exampleAds.key in conflictRes.applied)
        assertEquals("重复键被拒绝后原持久化值必须保持不变", false, app.settings.rawStored(Settings.Cleanup.exampleAds.key))

        // P1-03：批量同时写入 2 项并重置 1 项，本地 SharedPreferences 只执行 1 次原子 edit
        val editsBefore = app.settings.localEditCountForTest.get()
        val batchChange = SettingsChange(
            values = SettingsSnapshot(
                ints = mapOf(Settings.Misc.exampleCount.key to 8),
                bools = mapOf(Settings.Cleanup.exampleAds.key to true),
            ),
            reset = listOf(Settings.Misc.exampleToast.key),
        )
        val atomicRes = BridgeHandlers.write(app, batchChange)
        val editsAfter = app.settings.localEditCountForTest.get()
        assertTrue(atomicRes.rejected.isEmpty())
        assertEquals(3, atomicRes.applied.size)
        assertEquals("批量设置写入与重置应合并为单次原子本地提交", 1L, editsAfter - editsBefore)
        assertEquals(8, app.settings.rawStored(Settings.Misc.exampleCount.key))
        assertEquals(true, app.settings.rawStored(Settings.Cleanup.exampleAds.key))
        assertNull(app.settings.rawStored(Settings.Misc.exampleToast.key))

        // P1-04：同一毫秒连续两次批量提交保留完整唯一 pointId（含 -1 序号），且回滚点精确对应各自写前快照
        val sameMillis = 1_760_000_000_123L
        val firstBatch = BridgeHandlers.writeBatch(
            app = app,
            request = SettingsBatchRequest(
                label = "第一批",
                change = SettingsChange(values = SettingsSnapshot(ints = mapOf(Settings.Misc.exampleCount.key to 3))),
            ),
            nowMillis = sameMillis,
        )
        val secondBatch = BridgeHandlers.writeBatch(
            app = app,
            request = SettingsBatchRequest(
                label = "第二批",
                change = SettingsChange(values = SettingsSnapshot(ints = mapOf(Settings.Misc.exampleCount.key to 9))),
            ),
            nowMillis = sameMillis,
        )
        assertEquals(sameMillis.toString(), firstBatch.pointId)
        assertEquals("$sameMillis-1", secondBatch.pointId)
        assertNotEquals("同毫秒两次批量修改必须返回不同完整 pointId", firstBatch.pointId, secondBatch.pointId)

        val snap1 = requireNotNull(app.configHistory.read(firstBatch.pointId))
        val snap2 = requireNotNull(app.configHistory.read(secondBatch.pointId))
        assertEquals(8L, snap1.values[Settings.Misc.exampleCount.key])
        assertEquals(3L, snap2.values[Settings.Misc.exampleCount.key])
        assertEquals(9, app.settings.rawStored(Settings.Misc.exampleCount.key))
    }

    @Test
    fun astra_p1_05_settingsStoreDispatchesOnWriteStrictlyInCommitOrderAndPreservesThreadContext() {
        val store = SettingsStore(context)
        val journal = ChangeJournal(context)
        store.reset(Settings.Misc.exampleCount)
        val observed = Collections.synchronizedList(ArrayList<Pair<Any?, Any?>>())
        store.onWrite = { ev ->
            if (ev.baseKey == Settings.Misc.exampleCount.key) {
                observed += ev.before to ev.after
            }
            journal.record(ev.storageKey, ev.baseKey, ev.before, ev.after)
        }

        val threadAEnteredHook = CountDownLatch(1)
        val threadBReachedHook = CountDownLatch(1)
        val releaseThreadA = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            store.beforeDispatchHookForTest = {
                val name = Thread.currentThread().name
                if (name == "writer-A") {
                    // 线程 A 已提交 0->1 并释放写锁，在此刻意暂停等线程 B 先提交 1->2 并冲向派发锁
                    threadAEnteredHook.countDown()
                    releaseThreadA.await(5, TimeUnit.SECONDS)
                } else if (name == "writer-B") {
                    threadBReachedHook.countDown()
                }
            }
            val fA = pool.submit {
                Thread.currentThread().name = "writer-A"
                store.set(Settings.Misc.exampleCount, 1)
            }
            assertTrue(threadAEnteredHook.await(5, TimeUnit.SECONDS))
            val fB = pool.submit {
                Thread.currentThread().name = "writer-B"
                store.set(Settings.Misc.exampleCount, 2)
            }
            assertTrue(threadBReachedHook.await(5, TimeUnit.SECONDS))
            // 给线程 B 充足时间先抢占 dispatchLock（必须因票号不匹配等待线程 A）
            Thread.sleep(60L)
            releaseThreadA.countDown()
            fA.get(5, TimeUnit.SECONDS)
            fB.get(5, TimeUnit.SECONDS)
        } finally {
            store.beforeDispatchHookForTest = null
            pool.shutdownNow()
        }

        assertEquals("onWrite 必须严格按提交顺序收到 [null->1, 1->2]", listOf(null to 1, 1 to 2), observed)
        val merged = requireNotNull(journal.changes.value.firstOrNull { it.key == Settings.Misc.exampleCount.key })
        assertNull("合并后改前值必须为最早值 null", merged.before)
        assertEquals("合并后改后值必须为最新值 2", 2, merged.after)

        // 并发 paused 上下文隔离：paused 线程的写入不被记录，另一普通线程的写入仍按序记录
        val beforeCount = journal.changes.value.size
        journal.paused {
            store.set(Settings.Misc.exampleToast, true)
        }
        assertEquals("paused 线程写入不应记入历史", beforeCount, journal.changes.value.size)
        store.set(Settings.Misc.exampleToast, false)
        assertEquals(Settings.Misc.exampleToast.key, journal.changes.value.first().key)
    }

    @Test
    fun astra_p2_configHistoryApplyCheckedRejectsStaleSnapshotAtomically() {
        val store = SettingsStore(context)
        store.set(Settings.Misc.exampleCount, 2)
        val (snap, baseVer) = store.storedWithVersion()
        assertEquals(store.snapshotVersion, baseVer)

        val doc = ConfigDocument.Document(
            meta = ConfigDocument.Meta(System.currentTimeMillis(), "测试"),
            values = mapOf(Settings.Misc.exampleCount.key to 7),
            layeredComplete = true,
        )
        val plan = ConfigDocument.plan(snap, doc, ConfigDocument.Mode.MERGE)

        // 确认期间另一入口修改了设置导致版本递增
        store.set(Settings.Misc.exampleCount, 5)
        val staleOutcome = ConfigHistory.applyChecked(store, plan, expectedVersion = baseVer)
        assertEquals(ConfigHistory.ApplyResult.Stale, staleOutcome)
        assertEquals("过期恢复计划绝不可覆盖并发新值", 5, store.rawStored(Settings.Misc.exampleCount.key))

        // 重新成对读取快照与版本后可正常提交
        val (freshSnap, freshVer) = store.storedWithVersion()
        val freshPlan = ConfigDocument.plan(freshSnap, doc, ConfigDocument.Mode.MERGE)
        val okOutcome = ConfigHistory.applyChecked(store, freshPlan, expectedVersion = freshVer)
        assertEquals(ConfigHistory.ApplyResult.Applied(emptyList()), okOutcome)
        assertEquals(7, store.rawStored(Settings.Misc.exampleCount.key))
    }
}
