package io.github.clearkit.starter.hook.features.net

import io.github.clearkit.starter.hook.features.module.Evidence
import io.github.clearkit.starter.hook.features.module.HostCounters
import io.github.clearkit.starter.hook.runtime.Feature
import io.github.clearkit.starter.hook.runtime.FeatureScope
import io.github.clearkit.starter.hook.runtime.HookCall
import io.github.clearkit.starter.hook.runtime.InstallRecorder
import io.github.clearkit.starter.hook.runtime.ModuleLog
import io.github.clearkit.starter.model.net.JsonRewrite
import io.github.clearkit.starter.model.net.JsonRule
import io.github.clearkit.starter.model.net.LogRedact
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.SettingsReader
import io.github.clearkit.starter.symbols.net.NetSymbols
import io.github.wzgrx.dexadapt.MethodSymbol
import java.io.Reader
import java.io.StringReader
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.util.Collections
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 接口返回数据的改写入口：【宿主】解析返回的 JSON 之前，先把文本交给已启用的规则（[NetRuleFeature.rules]）改一遍。
 *
 * - 支持热适配反注册：规则功能安装时通过 [InstallRecorder] 自动登记卸载回调，重装不残留旧监听；
 * - Gson `Reader` 路径使用有界缓冲，超限时通过 [PrefixReader] 保留已读前缀交回原解析器，且改写异常时仍将原文交给原解析器；
 * - 详细日志按 `(kind, name)` 有界去重（上限 [MAX_TRACED]）并先限长脱敏。
 */
object NetPipeline : Feature("net.rewrite", "接口数据改写") {
    private const val MAX_GSON_CHARS = 2 * 1024 * 1024
    private const val MAX_TRACED = 512

    /** 用到这条管线的功能（AllFeatures 登记）。 */
    var consumers: List<NetRuleFeature> = emptyList()

    override val switches: List<BoolSetting> get() = consumers.flatMap { it.switches }
    override val listSwitches get() = consumers.flatMap { it.listSwitches }
    override val keepInSafeMode = true

    override fun isOn(settings: SettingsReader): Boolean = consumers.any { it.isOn(settings) }

    private class Entry(val feature: NetRuleFeature, val scope: FeatureScope)

    private val entries = CopyOnWriteArrayList<Entry>()

    @Volatile
    private var gsonTargetTypes: Set<String> = emptySet()

    fun attach(feature: NetRuleFeature, scope: FeatureScope): () -> Unit {
        val entry = Entry(feature, scope)
        entries.removeAll { it.feature === feature }
        entries += entry
        rebuildGsonIndex()
        val detach: () -> Unit = {
            if (entries.remove(entry)) rebuildGsonIndex()
        }
        InstallRecorder.record(detach)
        return detach
    }

    private fun rebuildGsonIndex() {
        gsonTargetTypes = entries.flatMap { e ->
            e.feature.rules.flatMap { it.models + it.types }
        }.toSet()
    }

    override fun FeatureScope.install() {
        HostCounters.attachImpact()
        fun entry(symbol: MethodSymbol, body: (HookCall) -> Any?) {
            symbols.methodOrNull(symbol)?.let { hook(it, body) } ?: ModuleLog.w("net pipeline: ${symbol.id} missing")
        }
        entry(NetSymbols.fastJsonParse, ::fastJson)
        entry(NetSymbols.fastJsonParseFull, ::fastJson)
        entry(NetSymbols.fastJsonParseText, ::fastJsonText)
        entry(NetSymbols.gsonFromReaderType, ::gson)
        entry(NetSymbols.kotlinxDecode, ::kotlinx)
    }

    private fun fastJson(call: HookCall): Any? {
        val text = call.arg(0) as? String ?: return call.proceed()
        val types = typeNames(call.arg(1) as? Type)
        if (ModuleLog.verbose) trace("fastjson", types.joinToString(","), text)
        val out = rewriteJson(text, types) ?: return call.proceed()
        return call.proceed(out, *call.args.drop(1).toTypedArray())
    }

    private fun fastJsonText(call: HookCall): Any? {
        val text = call.arg(0) as? String ?: return call.proceed()
        if (ModuleLog.verbose) trace("fastjson-text", "JSONObject", text)
        val out = rewriteJson(text) ?: return call.proceed()
        return call.proceed(out)
    }

    internal sealed interface BoundedReadResult {
        data class Complete(val text: String) : BoundedReadResult
        data class Truncated(val prefix: String) : BoundedReadResult
        data class Failed(val prefix: String, val error: Exception) : BoundedReadResult
    }

    internal fun gson(call: HookCall): Any? {
        val reader = call.arg(0) as? Reader ?: return call.proceed()
        val types = typeNames(call.arg(1) as? Type)
        val hasTypeRule = types.any { it in gsonTargetTypes }
        val hasWildcardRule = entries.any { e ->
            e.scope.active && e.feature.rules.any { it.models.isEmpty() && it.types.isEmpty() }
        }
        if (!hasTypeRule && !hasWildcardRule) return call.proceed()

        val tailArgs = call.args.drop(1).toTypedArray()
        val payload = when (val read = readBounded(reader, MAX_GSON_CHARS)) {
            is BoundedReadResult.Failed -> {
                if (read.error is CancellationException) throw read.error
                // 读取部分前缀后发生异常：用 PrefixReader 还原已消费前缀并保留原始异常语义，绝不丢失已读字符
                return call.proceed(PrefixReader(read.prefix, reader, read.error), *tailArgs)
            }
            is BoundedReadResult.Truncated -> {
                // 超出上限：把已读前缀拼回未读流交给宿主原解析器，不丢失任何字节
                return call.proceed(PrefixReader(read.prefix, reader), *tailArgs)
            }
            is BoundedReadResult.Complete -> read.text
        }
        if (ModuleLog.verbose) trace("gson", types.joinToString(","), payload)
        val rewritten = try {
            rewriteJson(payload, types) ?: payload
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ModuleLog.w("net gson rewrite failed; forwarding original payload", e)
            payload
        }
        return call.proceed(StringReader(rewritten), *tailArgs)
    }

    internal fun readBounded(reader: Reader, maxChars: Int): BoundedReadResult {
        val sb = StringBuilder()
        val buf = CharArray(4096)
        return try {
            while (sb.length <= maxChars) {
                val want = minOf(buf.size, maxChars - sb.length + 1)
                val n = reader.read(buf, 0, want)
                if (n < 0) return BoundedReadResult.Complete(sb.toString())
                sb.append(buf, 0, n)
                if (sb.length > maxChars) return BoundedReadResult.Truncated(sb.toString())
            }
            BoundedReadResult.Truncated(sb.toString())
        } catch (e: Exception) {
            BoundedReadResult.Failed(sb.toString(), e)
        }
    }

    /**
     * 将已读前缀与剩余原流无缝拼接，避免超限大响应或中途读异常丢失开头数据；
     * 若预读期间捕获了 [pendingError]，在前缀消费完后原样重抛一次以保留宿主异常语义，之后若继续读则委托给 [tail]。
     */
    internal class PrefixReader(
        private val prefix: String,
        private val tail: Reader,
        private var pendingError: Exception? = null,
    ) : Reader() {
        private var pos = 0

        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || off + len > cbuf.size) {
                throw IndexOutOfBoundsException("off=$off len=$len size=${cbuf.size}")
            }
            if (len == 0) return 0
            if (pos < prefix.length) {
                val n = minOf(len, prefix.length - pos)
                prefix.toCharArray(cbuf, off, pos, pos + n)
                pos += n
                return n
            }
            val err = pendingError
            if (err != null) {
                pendingError = null
                throw err
            }
            return tail.read(cbuf, off, len)
        }

        override fun close() {
            pendingError = null
            tail.close()
        }
    }

    private fun kotlinx(call: HookCall): Any? {
        val text = call.arg(1) as? String ?: return call.proceed()
        if (ModuleLog.verbose) trace("kotlinx", "?", text)
        val out = rewriteJson(text) ?: return call.proceed()
        return call.proceed(call.arg(0), out)
    }

    private class Picked(val rule: JsonRule, val entry: Entry)

    private fun rewriteJson(text: String, types: Set<String>? = null): String? {
        if (entries.isEmpty()) return null
        val picked = entries.filter { it.scope.active }
            .flatMap { e ->
                e.feature.rules.filter { rule ->
                    rule.matches(text, types) || (types != null && rule.models.any { it in types } && rule.markers.all { text.contains(it) })
                }.map { Picked(it, e) }
            }
        if (picked.isEmpty()) return null
        val byRule = picked.associateBy { it.rule }
        return JsonRewrite.rewrite(
            text,
            picked.map { it.rule },
            onError = { rule, error -> byRule[rule]?.entry?.scope?.fail("rule ${rule.id}", error) },
            onChanged = { rule ->
                logOnce(rule.id)
                byRule[rule]?.entry?.let { Evidence.acted(it.feature, it.scope.settings) }
            },
        )
    }

    /** 排查用（只在“保存详细日志”打开时）：按解析器与模型名去重，有界缓存防内存泄漏。 */
    private val traced = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private fun trace(kind: String, name: String, text: String?) {
        val key = "$kind:$name"
        if (traced.size >= MAX_TRACED && key !in traced) return
        if (!traced.add(key)) return
        val snippet = text?.let {
            " len=${it.length} " + LogRedact.redact(it, maxChars = 480).take(400).replace('\n', ' ')
        }.orEmpty()
        ModuleLog.d("net $kind $name$snippet")
    }

    /** 每条规则这次启动第一次生效时记一行日志（冒烟测试据此确认规则真的命中了）。 */
    private val logged = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private fun logOnce(id: String) {
        if (logged.add(id)) ModuleLog.i("rule $id applied (first time this launch)")
    }

    private fun typeNames(type: Type?): Set<String> {
        val out = HashSet<String>(4)
        fun walk(t: Type?, depth: Int) {
            if (t == null || depth > 3) return
            when (t) {
                is Class<*> -> out += t.name
                is ParameterizedType -> {
                    walk(t.rawType, depth + 1)
                    t.actualTypeArguments.forEach { walk(it, depth + 1) }
                }
                else -> out += t.toString()
            }
        }
        walk(type, 0)
        return out
    }
}

/** 一个按接口数据净化的功能：声明自己的规则，安装时登记到 [NetPipeline]（支持热适配自动卸载重装）。 */
abstract class NetRuleFeature(id: String, title: String) : Feature(id, title) {
    override val dependsOn: Feature get() = NetPipeline

    open val rules: List<JsonRule> = emptyList()

    override fun FeatureScope.install() {
        NetPipeline.attach(this@NetRuleFeature, this)
    }
}
