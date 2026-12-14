package io.github.clearkit.starter.hook.features.net

import android.app.Activity
import android.app.Application
import io.github.clearkit.starter.hook.runtime.Feature
import io.github.clearkit.starter.hook.runtime.FeatureScope
import io.github.clearkit.starter.hook.runtime.HookCall
import io.github.clearkit.starter.hook.runtime.HostSettings
import io.github.clearkit.starter.hook.runtime.HostSymbols
import io.github.clearkit.starter.model.net.JsonRule
import io.github.clearkit.starter.model.settings.BoolSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.Reader
import java.lang.reflect.Executable

class NetPipelineReaderTest {
    private class FlakyChunkReader(
        private val firstChunk: String,
        private val remainingChunk: String,
        private val failure: IOException,
    ) : Reader() {
        private var stage = 0

        override fun read(cbuf: CharArray, off: Int, len: Int): Int = when (stage) {
            0 -> {
                stage = 1
                val n = minOf(len, firstChunk.length)
                firstChunk.toCharArray(cbuf, off, 0, n)
                n
            }
            1 -> {
                stage = 2
                throw failure
            }
            2 -> {
                stage = 3
                val n = minOf(len, remainingChunk.length)
                remainingChunk.toCharArray(cbuf, off, 0, n)
                n
            }
            else -> -1
        }

        override fun close() = Unit
    }

    private class DummyScope(override val feature: Feature) : FeatureScope {
        private val loader: ClassLoader = requireNotNull(javaClass.classLoader)
        override val settings: HostSettings = HostSettings(null)
        override val symbols: HostSymbols = HostSymbols(null, loader)
        override val hostClassLoader: ClassLoader = loader
        override val active: Boolean = true
        override fun hook(target: Executable, body: (HookCall) -> Any?) = Unit
        override fun hookAlways(target: Executable, body: (HookCall) -> Any?) = Unit
        override fun onApplication(block: (Application) -> Unit) = Unit
        override fun onActivityCreated(block: (Activity) -> Unit) = Unit
        override fun onActivityResumed(block: (Activity) -> Unit) = Unit
        override fun onActivityDestroyed(block: (Activity) -> Unit) = Unit
        override fun fail(where: String, error: Throwable) = Unit
    }

    private class DummyRuleFeature : NetRuleFeature("test.wildcard", "测试规则") {
        override val switches: List<BoolSetting> = emptyList()
        override val rules: List<JsonRule> = listOf(JsonRule("test.noop", emptyList()) { null })
    }

    @Test
    fun astra_p1_09_gsonPreservesConsumedPrefixAndOriginalExceptionWhenReadBoundedThrows() {
        val ruleFeature = DummyRuleFeature()
        val detach = NetPipeline.attach(ruleFeature, DummyScope(ruleFeature))
        try {
            val expectedError = IOException("mid-stream reset")
            val flaky = FlakyChunkReader("""{"id":1,""", """"ok":true}""", expectedError)
            var forwardedReader: Reader? = null
            val call = object : HookCall {
                override val thisObject: Any? = null
                override val args: List<Any?> = listOf(flaky, Any::class.java)
                override fun proceed(): Any? {
                    forwardedReader = flaky
                    return "raw"
                }

                override fun proceed(vararg newArgs: Any?): Any? {
                    forwardedReader = newArgs.firstOrNull() as? Reader
                    return "wrapped"
                }
            }

            val result = NetPipeline.gson(call)
            assertEquals("wrapped", result)
            val reader = requireNotNull(forwardedReader)
            assertTrue("异常路径必须通过 PrefixReader 还原前缀而非直接交回已前移原流", reader is NetPipeline.PrefixReader)

            // 1. 宿主先读回完整已消费前缀，绝不丢失任何字符
            val buf = CharArray(64)
            val firstCount = reader.read(buf, 0, buf.size)
            assertEquals("""{"id":1,""", String(buf, 0, firstCount))

            // 2. 前缀消费完后精确重抛原始异常，保持宿主异常语义
            try {
                reader.read(buf, 0, buf.size)
                fail("应重抛原始 IOException")
            } catch (caught: IOException) {
                assertEquals("mid-stream reset", caught.message)
            }

            // 3. 若宿主捕获异常后继续重试读取，则无缝续读原流剩余内容
            val tailCount = reader.read(buf, 0, buf.size)
            assertEquals(""""ok":true}""", String(buf, 0, tailCount))
            assertEquals(-1, reader.read(buf, 0, buf.size))
        } finally {
            detach()
        }
    }
}
