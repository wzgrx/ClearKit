package io.github.clearkit.starter.hook.runtime

import android.content.SharedPreferences
import io.github.clearkit.starter.model.settings.Settings
import io.github.wzgrx.dexadapt.hooks.ActiveHookStack
import io.github.wzgrx.dexadapt.hooks.SafeHook as DexSafeHook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RuntimeHardeningTest {
    private class FailingPrefs(private val map: MutableMap<String, Any?>, @Volatile var failReads: Boolean = false) : SharedPreferences {
        override fun getAll(): MutableMap<String, *> {
            if (failReads) throw SecurityException("remote prefs unavailable")
            return HashMap(map)
        }
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = key in map
        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test
    fun hostSettingsKeepsLastGoodSnapshotOnRemoteReadFailure() {
        val prefs = FailingPrefs(mutableMapOf(Settings.Misc.exampleCount.key to 7))
        val settings = HostSettings(prefs)
        assertTrue(settings.readable)
        assertEquals(7, settings[Settings.Misc.exampleCount])
        assertEquals(0, settings.version)

        prefs.failReads = true
        settings.refresh(Settings.Misc.exampleCount.key)
        // 后续刷新失败保留上次有效快照且不误增版本号，也不降级为不可读
        assertTrue(settings.readable)
        assertEquals(7, settings[Settings.Misc.exampleCount])
        assertEquals(0, settings.version)
    }

    @Test
    fun hostSettingsInitialReadFailureMarksUnreadable() {
        val prefs = FailingPrefs(mutableMapOf(), failReads = true)
        val settings = HostSettings(prefs)
        assertFalse(settings.readable)
    }

    @Test
    fun hostSettingsConcurrentApplyLocalDoesNotLoseUpdates() {
        val settings = HostSettings(null)
        assertFalse(settings.readable)
        settings.replace(emptyMap())
        assertTrue(settings.readable)
        val baseVersion = settings.version
        val pool = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        val done = CountDownLatch(4)
        for (i in 0 until 4) {
            pool.submit {
                try {
                    start.await(5, TimeUnit.SECONDS)
                    repeat(50) { j ->
                        settings.applyLocal(mapOf("k.$i.$j" to j))
                    }
                } finally {
                    done.countDown()
                }
            }
        }
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertEquals(baseVersion + 200, settings.version)
        assertTrue(settings.readable)
    }

    @Test
    fun crashGuardHandlesHostileExceptionEqualsAndConcurrentSync() {
        val file = File.createTempFile("crash_guard_hardening", ".json").apply {
            delete()
            deleteOnExit()
        }
        val guard = CrashGuard(file) { mapOf("com.test.FeatureA" to "feat.a") }
        val hostile = object : RuntimeException("boom") {
            override fun equals(other: Any?): Boolean = error("hostile equals")
            override fun hashCode(): Int = error("hostile hashCode")
        }.apply {
            stackTrace = arrayOf(StackTraceElement("com.test.FeatureA", "run", "A.kt", 10))
        }
        assertEquals("feat.a", guard.culprit(hostile))

        assertTrue(guard.syncResetToken(1))
        assertNull(guard.blocked("feat.a"))
    }

    @Test
    fun astra_p1_08_crashGuardNeverOverwritesUnreadableDiskFileAndMergesAfterRecovery() {
        val file = File.createTempFile("crash_guard_corrupt", ".json").apply { deleteOnExit() }
        val corruptText = "{broken-json-keep-me"
        file.writeText(corruptText, Charsets.UTF_8)

        val guard = CrashGuard(file) {
            mapOf(
                "com.test.FeatureA" to "feat.a",
                "com.test.FeatureB" to "feat.b",
            )
        }
        assertFalse("读取/解析失败后状态应标记为不可信", guard.stateTrusted)

        // 1. 不可信期间 syncResetToken 绝不可基于空 State() 覆写原磁盘文件
        assertFalse(guard.syncResetToken(3))
        assertEquals("原磁盘文件必须原样保留", corruptText, file.readText(Charsets.UTF_8))

        // 2. 不可信期间 recordCrash 仅保留内存态禁用，同样绝不覆写损坏/暂不可读的磁盘文件
        val crashA = RuntimeException("boom A").apply {
            stackTrace = arrayOf(StackTraceElement("com.test.FeatureA", "run", "A.kt", 10))
        }
        guard.recordCrash(crashA)
        assertEquals(1, guard.blocked("feat.a")?.count)
        assertEquals("原磁盘文件在不可信状态下绝不得被覆写", corruptText, file.readText(Charsets.UTF_8))

        // 3. 磁盘文件恢复可读（原有 resetToken=3 及 feat.old 崩溃记录）后，重新读回并安全合并内存态 feat.a
        file.writeText(
            """{"resetToken":3,"features":{"feat.old":{"count":2,"lastAt":1000,"message":"old crash"}}}""",
            Charsets.UTF_8,
        )
        // 同 resetToken=3 不触发清空，而是恢复可信状态并保留旧记录与内存合并记录
        assertFalse(guard.syncResetToken(3))
        assertTrue(guard.stateTrusted)
        assertEquals(2, guard.blocked("feat.old")?.count)
        assertEquals(1, guard.blocked("feat.a")?.count)

        // 再发生新崩溃 feat.b 后落盘，原 feat.old 与 feat.a、feat.b 均完整留存
        val crashB = RuntimeException("boom B").apply {
            stackTrace = arrayOf(StackTraceElement("com.test.FeatureB", "run", "B.kt", 20))
        }
        guard.recordCrash(crashB)
        val reloaded = CrashGuard(file) { emptyMap() }
        assertEquals(3, reloaded.state.resetToken)
        assertEquals(2, reloaded.blocked("feat.old")?.count)
        assertEquals(1, reloaded.blocked("feat.a")?.count)
        assertEquals(1, reloaded.blocked("feat.b")?.count)
    }

    @Test
    fun astra_p2_hostSymbolsClassOfUsesBlockBodySafely() {
        val symbols = HostSymbols(table = null, loader = requireNotNull(javaClass.classLoader))
        assertNull(symbols.classOf("\$non_existent_symbol"))
        assertNull(symbols.classOf("no.such.ClassName"))
        assertEquals(String::class.java, symbols.classOf("java.lang.String"))
    }

    @Test
    fun circuitBreakerTripsExactlyOnceUnderConcurrency() {
        val circuit = Circuit(limit = 3)
        val trips = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        val done = CountDownLatch(4)
        repeat(4) {
            pool.submit {
                try {
                    start.await(5, TimeUnit.SECONDS)
                    repeat(10) {
                        if (circuit.record(IllegalStateException("fail"))) trips.incrementAndGet()
                    }
                } finally {
                    done.countDown()
                }
            }
        }
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertTrue(circuit.open)
        assertEquals(1, trips.get())
    }

    @Test
    fun safeHookDelegateRethrowsVirtualMachineErrorAndPropagatesHostErrorOnSkip() {
        val stack = ActiveHookStack()
        val err = object : VirtualMachineError("fatal") {}
        val okCall = DexSafeHook.ChainCall(null, emptyList()) { _, _ -> "ok" }
        try {
            DexSafeHook.execute(
                featureId = "test.vme",
                symbolId = "sym.1",
                call = okCall,
                activeStack = stack,
                onError = {},
            ) { throw err }
            fail("VirtualMachineError must not be swallowed")
        } catch (caught: VirtualMachineError) {
            assertEquals("fatal", caught.message)
        }
        assertTrue(stack.snapshot().isEmpty())

        val hostBoom = IllegalStateException("host failure")
        val failingCall = DexSafeHook.ChainCall(null, emptyList()) { _, _ -> throw hostBoom }
        try {
            DexSafeHook.execute(
                featureId = "test.skip",
                symbolId = "sym.2",
                call = failingCall,
                activeStack = stack,
                onError = {},
            ) {
                try {
                    it.proceed()
                } finally {
                    throw DexSafeHook.SkipHook()
                }
            }
            fail("Host error must propagate even if hook throws SkipHook")
        } catch (caught: IllegalStateException) {
            assertEquals("host failure", caught.message)
        }
        assertTrue(stack.snapshot().isEmpty())
    }
}
