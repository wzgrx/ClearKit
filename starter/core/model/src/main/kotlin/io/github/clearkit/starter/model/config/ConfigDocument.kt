package io.github.clearkit.starter.model.config

import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ChoiceSetting
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.FloatSetting
import io.github.clearkit.starter.model.settings.IntSetting
import io.github.clearkit.starter.model.settings.Setting
import io.github.clearkit.starter.model.settings.SettingWrite
import io.github.clearkit.starter.model.settings.Settings
import io.github.clearkit.starter.model.settings.StringSetSetting
import io.github.clearkit.starter.model.settings.StringSetting
import io.github.clearkit.starter.model.settings.TextFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 配置文档（设计 027、028、030、133）：导出、备份、版本历史、远程备份共用的一份 JSON。
 *
 * - 只带用户显式保存过的设置（含各渠道/账号分层覆盖键 `层|设置键`），不带凭据（[TextFormat.SECRET]）和一次性令牌（[Settings.transient]）。
 * - 读入时也认偏好 XML（结构化解析，禁用 DTD/外部实体，忽略注释与非法码点）。
 * - 恢复先出计划（[plan]）：逐项列出新增、修改、恢复默认，值不合法的、不认识的键单独列出，不写入且在 `REPLACE` 模式下不会重置被拒绝的设置。
 */
object ConfigDocument {
    const val FORMAT = "clearstarter-config"
    const val VERSION = 1

    /** 读入的配置字符数上限，导入时按解码后的长度判断。 */
    const val MAX_SIZE = 4 * 1024 * 1024

    data class Meta(
        val createdAt: Long,
        /** 来源：手动保存、恢复前自动保存、应用方案前自动保存、导入文件、远程下载……（界面直接显示）。 */
        val source: String,
        val appVersion: String = "",
        /** 用户起的名字，可以空。 */
        val label: String = "",
    )

    enum class Origin(val label: String) {
        CURRENT("【模块】配置"), LEGACY_XML("旧版导出的偏好文件"), PREFS_XML("新版偏好文件"),
    }

    data class Document(
        val meta: Meta,
        /** 完整存储键（全局键或 `层|设置键`）→ 原始值（JSON 里读到的类型；名单是 Set）。 */
        val values: Map<String, Any>,
        val origin: Origin = Origin.CURRENT,
        /** 旧版文件迁移时跳过的旧键 → 原因。 */
        val skipped: Map<String, String> = emptyMap(),
        /** 文档中出现但无法转成合法类型的键 → 原因（用于 `plan` 明确拒绝且阻止 `REPLACE` 误重置）。 */
        val invalid: Map<String, String> = emptyMap(),
        /** 文档是否完整涵盖客户端/账号分层覆盖（新版含分层标记的备份与偏好 XML 为 true；旧版 `version=1` 纯全局备份为 false）。 */
        val layeredComplete: Boolean = false,
    )

    sealed interface Parsed {
        data class Ok(val document: Document) : Parsed
        data class Bad(val reason: String) : Parsed
    }

    /** 这项设置进不进备份。 */
    fun backupable(s: Setting<*>): Boolean = s !in Settings.transient && !(s is StringSetting && s.format == TextFormat.SECRET)

    /** 判断完整存储键是否允许备份，返回对应的基础 [Setting]（不合法时返回 null）。 */
    fun backupableSettingFor(rawKey: String): Setting<*>? {
        val split = ConfigScope.split(rawKey)
        if (split == null) {
            val s = Settings.byKey(rawKey) ?: return null
            return s.takeIf(::backupable)
        }
        val (layer, baseKey) = split
        if (!ConfigScope.isValidOverrideLayer(layer)) return null
        val s = Settings.byKey(baseKey) ?: return null
        return s.takeIf { ConfigScope.scopable(it) && backupable(it) }
    }

    /** 从存储里的原值（含全局键与合法的 `层|设置键` 覆盖）挑出要备份的项。 */
    fun collect(stored: Map<String, Any?>): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for (s in Settings.all) {
            if (!backupable(s)) continue
            val v = stored[s.key] ?: continue
            out[s.key] = v
        }
        for (rawKey in stored.keys.sorted()) {
            if (rawKey in out || ConfigScope.split(rawKey) == null) continue
            if (backupableSettingFor(rawKey) == null) continue
            val v = stored[rawKey] ?: continue
            out[rawKey] = v
        }
        return out
    }

    fun export(stored: Map<String, Any?>, meta: Meta): String =
        encode(Document(meta, collect(stored), layeredComplete = true))

    fun encode(doc: Document): String {
        val values = LinkedHashMap<String, JsonElement>()
        for ((k, v) in doc.values.toSortedMap()) values[k] = toJson(v) ?: continue
        val root = JsonObject(
            linkedMapOf(
                "format" to JsonPrimitive(FORMAT),
                "version" to JsonPrimitive(VERSION),
                "includesLayers" to JsonPrimitive(doc.layeredComplete),
                "createdAt" to JsonPrimitive(doc.meta.createdAt),
                "source" to JsonPrimitive(doc.meta.source),
                "appVersion" to JsonPrimitive(doc.meta.appVersion),
                "label" to JsonPrimitive(doc.meta.label),
                "values" to JsonObject(values),
            ),
        )
        return PRETTY.encodeToString(JsonObject.serializer(), root)
    }

    private val PRETTY = Json { prettyPrint = true }

    private fun toJson(v: Any): JsonElement? = when (v) {
        is Boolean -> JsonPrimitive(v)
        is Int -> JsonPrimitive(v)
        is Long -> JsonPrimitive(v)
        is Float -> if (v.isFinite()) JsonPrimitive(v) else null
        is Double -> if (v.isFinite()) JsonPrimitive(v) else null
        is String -> JsonPrimitive(v)
        is Set<*> -> if (v.all { it is String }) JsonArray(v.map { it as String }.sorted().map(::JsonPrimitive)) else null
        else -> null
    }

    fun parse(text: String, now: Long = System.currentTimeMillis()): Parsed {
        if (text.length > MAX_SIZE) return Parsed.Bad("文件太大（超过 ${MAX_SIZE / 1024 / 1024} MB），不像配置文件")
        val t = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return when {
            t.startsWith("{") -> parseJson(t)
            t.startsWith("<") -> parseXml(t, now)
            else -> Parsed.Bad("认不出这个文件：既不是【模块】的配置，也不是旧版导出的偏好文件")
        }
    }

    private fun parseJson(text: String): Parsed {
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return Parsed.Bad("数据文件格式不对")
        if ((root["format"] as? JsonPrimitive)?.contentOrNull != FORMAT) return Parsed.Bad("不是【模块】的配置文件（格式标记不对）")
        val version = (root["version"] as? JsonPrimitive)?.longOrNull ?: return Parsed.Bad("缺少版本号")
        if (version > VERSION) return Parsed.Bad("这是更新版本的【模块】导出的（格式 $version），请先更新【模块】")
        val values = root["values"] as? JsonObject ?: return Parsed.Bad("缺少设置内容")
        val out = LinkedHashMap<String, Any>()
        val invalid = LinkedHashMap<String, String>()
        for ((k, e) in values) {
            when (val decoded = fromJson(e)) {
                is JsonValue.Ok -> out[k] = decoded.value
                is JsonValue.Bad -> invalid[k] = decoded.reason
            }
        }
        fun str(name: String) = (root[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val layeredComplete = (root["includesLayers"] as? JsonPrimitive)?.booleanOrNull ?: (version >= 2L)
        val meta = Meta((root["createdAt"] as? JsonPrimitive)?.longOrNull ?: 0, str("source"), str("appVersion"), str("label"))
        return Parsed.Ok(Document(meta, out, invalid = invalid, layeredComplete = layeredComplete))
    }

    private sealed interface JsonValue {
        data class Ok(val value: Any) : JsonValue
        data class Bad(val reason: String) : JsonValue
    }

    private fun fromJson(e: JsonElement): JsonValue = when (e) {
        is JsonNull -> JsonValue.Bad("值为空")
        is JsonPrimitive -> when {
            e.isString -> JsonValue.Ok(e.content)
            e.booleanOrNull != null -> JsonValue.Ok(e.booleanOrNull == true)
            e.longOrNull != null -> JsonValue.Ok(e.longOrNull ?: 0L)
            else -> {
                val d = e.doubleOrNull
                if (d != null && d.isFinite()) JsonValue.Ok(d) else JsonValue.Bad("数字格式不对")
            }
        }
        is JsonArray -> {
            val items = LinkedHashSet<String>(e.size)
            var bad = false
            for (el in e) {
                val p = el as? JsonPrimitive
                if (p == null || !p.isString) {
                    bad = true
                    break
                }
                items += p.content
            }
            if (bad) JsonValue.Bad("列表里只能是文字") else JsonValue.Ok(items)
        }
        is JsonObject -> JsonValue.Bad("值格式不对")
    }

    // ---- 偏好 XML（SharedPreferences 的文件格式） ----

    private fun parseXml(text: String, now: Long): Parsed {
        if (text.contains("<!DOCTYPE", ignoreCase = true) || text.contains("<!ENTITY", ignoreCase = true)) {
            return Parsed.Bad("偏好文件里有不安全的声明，不读")
        }
        val map = prefsXml(text) ?: return Parsed.Bad("不是有效的偏好文件")
        val ours = map.keys.any { k -> Settings.byKey(ConfigScope.split(k)?.second ?: k) != null }
        if (ours) {
            val values = LinkedHashMap<String, Any>()
            val invalid = LinkedHashMap<String, String>()
            for ((k, v) in map) {
                if (v != null) values[k] = v else invalid[k] = "值格式不对"
            }
            return Parsed.Ok(
                Document(Meta(now, "新版偏好文件"), values, Origin.PREFS_XML, invalid = invalid, layeredComplete = true),
            )
        }
        return Parsed.Bad("这个偏好文件里没有能认出的设置")
    }

    /** 结构化解析偏好 XML → 键值（禁用 DTD/外部实体，只读 `<map>` 直接子元素，忽略 XML 注释）。 */
    fun prefsXml(text: String): Map<String, Any?>? {
        val doc = try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
                isXIncludeAware = false
                isExpandEntityReferences = false
                setSafeFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                setSafeFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setSafeFeature("http://xml.org/sax/features/external-general-entities", false)
                setSafeFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setSafeFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(text)))
        } catch (_: Exception) {
            return null
        }
        val root = doc.documentElement ?: return null
        if (root.tagName != "map") return null
        val out = LinkedHashMap<String, Any?>()
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val el = node as Element
            val name = el.getAttribute("name")
            if (name.isEmpty() && !el.hasAttribute("name")) continue
            out[name] = when (el.tagName) {
                "boolean" -> el.getAttribute("value").toBooleanStrictOrNull()
                "int" -> el.getAttribute("value").toIntOrNull()
                "long" -> el.getAttribute("value").toLongOrNull()
                "float" -> el.getAttribute("value").toFloatOrNull()?.takeIf { it.isFinite() }
                "string" -> el.textContent.orEmpty()
                "set" -> {
                    val set = LinkedHashSet<String>()
                    val items = el.childNodes
                    var valid = true
                    for (j in 0 until items.length) {
                        val item = items.item(j)
                        if (item.nodeType != Node.ELEMENT_NODE) continue
                        val childEl = item as Element
                        if (childEl.tagName != "string") {
                            valid = false
                            break
                        }
                        set += childEl.textContent.orEmpty()
                    }
                    if (valid) set else null
                }
                else -> null
            }
        }
        return out
    }

    private fun DocumentBuilderFactory.setSafeFeature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // 不同平台 XML 解析器可能不支持个别特性，继续配置其余安全特性
        }
    }

    // ---- 恢复计划 ----

    enum class Mode(val label: String, val summary: String) {
        MERGE("只改文件里有的", "文件里没有的设置保持现在的值"),
        REPLACE("整份替换", "文件里没有的设置恢复默认（凭据和一次性令牌不动）"),
    }

    enum class Kind(val label: String) { ADD("新设置"), CHANGE("修改"), RESET("恢复默认") }

    /** 一项变化：[before] / [after] 是存储里的原值，null 表示没保存过（默认值）；[storageKey] 保留完整存储键（含分层前缀）。 */
    data class Change(
        val setting: Setting<*>,
        val kind: Kind,
        val before: Any?,
        val after: Any?,
        val storageKey: String = setting.key,
    )

    data class Plan(
        val changes: List<Change>,
        /** 键 → 为什么不写（值不合法、凭据、一次性令牌、无效分层）。 */
        val rejected: Map<String, String>,
        /** 这个版本不认识的键（可能来自更新的版本），原样列出、不写。 */
        val unknown: List<String>,
        /** 和现在一样、不用改的项数。 */
        val same: Int,
    ) {
        /** 仅全局层的写入（兼容旧调用方）。 */
        val writes: Map<Setting<*>, Any>
            get() = buildMap {
                for (change in changes) {
                    if (change.kind != Kind.RESET && ConfigScope.split(change.storageKey) == null) {
                        put(change.setting, change.after ?: continue)
                    }
                }
            }

        /** 仅全局层的恢复默认（兼容旧调用方）。 */
        val resets: List<Setting<*>>
            get() = changes.filter { it.kind == Kind.RESET && ConfigScope.split(it.storageKey) == null }.map { it.setting }

        /** 含分层覆盖的完整存储键写入映射。 */
        val layeredWrites: Map<String, Any>
            get() = buildMap {
                for (change in changes) {
                    if (change.kind != Kind.RESET) put(change.storageKey, change.after ?: continue)
                }
            }

        /** 含分层覆盖的完整存储键恢复默认列表。 */
        val layeredResets: List<String>
            get() = changes.filter { it.kind == Kind.RESET }.map { it.storageKey }
    }

    fun plan(stored: Map<String, Any?>, doc: Document, mode: Mode): Plan {
        val changes = ArrayList<Change>()
        val rejected = LinkedHashMap<String, String>()
        val unknown = ArrayList<String>()
        var same = 0
        val inDoc = HashSet<String>()

        fun resolveTarget(rawKey: String): Pair<Setting<*>?, String?> {
            val split = ConfigScope.split(rawKey)
            val layer = split?.first
            val baseKey = split?.second ?: rawKey
            val s = Settings.byKey(baseKey) ?: return null to null
            if (layer != null) {
                if (!ConfigScope.isValidOverrideLayer(layer)) return s to "无效的配置层：$layer"
                if (!ConfigScope.scopable(s)) return s to "这项设置不支持分层覆盖"
            }
            if (!backupable(s)) {
                return s to (if (s in Settings.transient) "一次性令牌，不恢复" else "凭据不随配置恢复")
            }
            return s to null
        }

        for ((rawKey, reason) in doc.invalid) {
            inDoc += rawKey
            val (s, gateError) = resolveTarget(rawKey)
            if (s == null) {
                unknown += rawKey
            } else {
                rejected[rawKey] = gateError ?: reason
            }
        }

        for ((rawKey, raw) in doc.values) {
            inDoc += rawKey
            val (s, gateError) = resolveTarget(rawKey)
            if (s == null) {
                unknown += rawKey
                continue
            }
            if (gateError != null) {
                rejected[rawKey] = gateError
                continue
            }
            val value = when (val r = SettingWrite.checkOne(s, raw)) {
                is SettingWrite.Result.Ok -> r.value
                is SettingWrite.Result.Bad -> {
                    rejected[rawKey] = r.reason
                    continue
                }
            }
            val before = stored[rawKey]
            when {
                before == value -> same++
                before == null -> changes += Change(s, Kind.ADD, null, value, storageKey = rawKey)
                else -> changes += Change(s, Kind.CHANGE, before, value, storageKey = rawKey)
            }
        }

        if (mode == Mode.REPLACE) {
            val resetKeys = LinkedHashSet<String>()
            for (s in Settings.all) {
                if (!backupable(s) || s.key in inDoc) continue
                val before = stored[s.key] ?: continue
                resetKeys += s.key
                changes += Change(s, Kind.RESET, before, null, storageKey = s.key)
            }
            // 仅当文档具备完整分层视图（含新版分层标记或完整偏好 XML）时，REPLACE 才重置文档中缺席的客户端/账号分层覆盖键；
            // 旧版 version=1 纯全局备份只替换全局层，保留现有分层覆盖避免升级恢复误删。
            if (doc.layeredComplete) {
                for (rawKey in stored.keys.sorted()) {
                    if (rawKey in resetKeys || rawKey in inDoc || ConfigScope.split(rawKey) == null) continue
                    val s = backupableSettingFor(rawKey) ?: continue
                    val before = stored[rawKey] ?: continue
                    changes += Change(s, Kind.RESET, before, null, storageKey = rawKey)
                }
            }
        }
        return Plan(changes, rejected, unknown, same)
    }

    /** 界面上显示一个值（null = 默认值）。 */
    fun describe(s: Setting<*>, value: Any?): String {
        if (value == null) return "默认（${describe(s, s.default)}）"
        return when (s) {
            is BoolSetting -> if (value == true) "开" else "关"
            is ChoiceSetting -> s.label(value.toString())
            is IntSetting -> "$value${s.unit}"
            is FloatSetting -> value.toString()
            is StringSetSetting -> (value as? Set<*>)?.let { set ->
                if (set.isEmpty()) "空" else {
                    val labels = set.map { id -> s.choices.firstOrNull { it.id == id }?.label ?: id.toString() }.sorted()
                    labels.take(3).joinToString("、") + if (labels.size > 3) " 等 ${labels.size} 项" else ""
                }
            } ?: value.toString()
            is StringSetting -> value.toString().ifEmpty { "空" }.let { if (it.length > 40) it.take(40) + "…" else it }
        }
    }
}
