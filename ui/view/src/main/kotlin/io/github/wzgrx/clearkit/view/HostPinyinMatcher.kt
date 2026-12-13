package io.github.wzgrx.clearkit.view

import android.os.Build
import java.util.concurrent.ConcurrentHashMap

/**
 * 宿主进程零依赖、线程安全的拼音全拼 / 首字母与相关性加权匹配器（v2.5.0）：
 * - Android 10+（API 29+）复用系统 `android.icu.text.Transliterator("Han-Latin; Latin-ASCII; Lower")`，
 *   全程以 [icuLock] 同步锁保护非线程安全的 ICU 实例，消除多宿主并发搜索竞态；
 * - 与 Compose 端 `ClearPinyinMatcher` 同源支持全拼连写、首字母缩写、多词空格 AND 及分层相关性打分；
 * - API 28 自动平滑回退直串匹配，缓存封顶 [MAX_CACHE_SIZE] 防止宿主常驻内存膨胀。
 */
object HostPinyinMatcher {
    private const val MAX_CACHE_SIZE = 4096
    private val cache = ConcurrentHashMap<String, Pair<String, String>>()
    private val icuLock = Any()

    @Volatile
    private var transliterator: Any? = null

    @Volatile
    private var transliteratorFailed = false

    /** 计算 [text] 的 `(全拼连写, 首字母缩写)`，线程安全并带结果缓存。 */
    fun of(text: String): Pair<String, String> {
        if (text.isEmpty()) return "" to ""
        cache[text]?.let { return it }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || transliteratorFailed) {
            val asciiOnly = buildAsciiPinyin(text)
            putCache(text, asciiOnly)
            return asciiOnly
        }
        val computed = synchronized(icuLock) {
            cache[text]?.let { return@synchronized it }
            val tr = (transliterator as? android.icu.text.Transliterator) ?: run {
                val created = try {
                    android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower")
                } catch (_: Exception) {
                    null
                }
                if (created == null) {
                    transliteratorFailed = true
                    return@synchronized buildAsciiPinyin(text)
                }
                transliterator = created
                created
            }
            ofWithTransliterator(text) { ch -> tr.transliterate(ch.toString()) }
        }
        putCache(text, computed)
        return computed
    }

    /** 可注入单字转写函数的纯逻辑实现（100% JVM 可单测）。 */
    internal fun ofWithTransliterator(
        text: String,
        transliterateHan: (Char) -> String,
    ): Pair<String, String> {
        if (text.isEmpty()) return "" to ""
        val full = StringBuilder(text.length * 3)
        val initials = StringBuilder(text.length)
        var inAsciiWord = false
        for (ch in text) {
            if (isHanChar(ch)) {
                inAsciiWord = false
                val syllable = transliterateHan(ch).trim().lowercase().filter(Char::isLetterOrDigit)
                if (syllable.isNotEmpty()) {
                    full.append(syllable)
                    initials.append(syllable[0])
                }
            } else if (ch.isLetterOrDigit()) {
                val lower = ch.lowercaseChar()
                full.append(lower)
                if (!inAsciiWord) {
                    initials.append(lower)
                    inAsciiWord = true
                }
            } else {
                inAsciiWord = false
            }
        }
        return full.toString() to initials.toString()
    }

    /** 判断 [text] 是否命中 [query]（支持多词空格 AND、直接子串、全拼与首字母缩写）。 */
    fun matches(text: String, query: String): Boolean =
        matchesWith(text = text, query = query, pinyinOf = ::of)

    internal fun matchesWith(
        text: String,
        query: String,
        pinyinOf: (String) -> Pair<String, String>,
    ): Boolean {
        val tokens = splitTokens(query)
        if (tokens.isEmpty()) return true
        return tokens.all { token -> matchSingleToken(text, token, pinyinOf) }
    }

    /** 分层相关性加权打分（0 表示不命中，正数越高匹配度越高）。 */
    @JvmOverloads
    fun scoreMatch(
        query: String,
        title: String,
        subtitle: String? = null,
        keywords: String = "",
        group: String? = null,
    ): Int = scoreMatchWith(
        query = query,
        title = title,
        subtitle = subtitle,
        keywords = keywords,
        group = group,
        pinyinOf = ::of,
    )

    internal fun scoreMatchWith(
        query: String,
        title: String,
        subtitle: String? = null,
        keywords: String = "",
        group: String? = null,
        pinyinOf: (String) -> Pair<String, String>,
    ): Int {
        val tokens = splitTokens(query)
        if (tokens.isEmpty()) return 1
        var total = 0
        for (token in tokens) {
            val score = scoreSingleToken(token, title, subtitle, keywords, group, pinyinOf)
            if (score <= 0) return 0
            total += score
        }
        return total
    }

    /** 清空内部缓存（便于测试隔离或低内存释放）。 */
    fun clearCache() {
        cache.clear()
    }

    private fun scoreSingleToken(
        token: String,
        title: String,
        subtitle: String?,
        keywords: String,
        group: String?,
        pinyinOf: (String) -> Pair<String, String>,
    ): Int {
        if (title.equals(token, ignoreCase = true)) return 100
        if (title.startsWith(token, ignoreCase = true)) return 80
        if (title.contains(token, ignoreCase = true)) return 60
        val ascii = normalizeAsciiQuery(token)
        if (ascii != null) {
            val (full, initials) = pinyinOf(title)
            if (initials.startsWith(ascii)) return 54
            if (initials.contains(ascii) || full.startsWith(ascii)) return 48
            if (full.contains(ascii)) return 42
        }
        if (keywords.isNotEmpty()) {
            if (keywords.contains(token, ignoreCase = true)) return 35
            if (ascii != null && matchPinyin(keywords, ascii, pinyinOf)) return 28
        }
        if (!group.isNullOrEmpty()) {
            if (group.contains(token, ignoreCase = true)) return 24
            if (ascii != null && matchPinyin(group, ascii, pinyinOf)) return 20
        }
        if (!subtitle.isNullOrEmpty()) {
            if (subtitle.contains(token, ignoreCase = true)) return 18
            if (ascii != null && matchPinyin(subtitle, ascii, pinyinOf)) return 14
        }
        return 0
    }

    private fun matchSingleToken(
        text: String,
        token: String,
        pinyinOf: (String) -> Pair<String, String>,
    ): Boolean {
        if (text.contains(token, ignoreCase = true)) return true
        val ascii = normalizeAsciiQuery(token) ?: return false
        return matchPinyin(text, ascii, pinyinOf)
    }

    private fun matchPinyin(
        text: String,
        asciiQuery: String,
        pinyinOf: (String) -> Pair<String, String>,
    ): Boolean {
        val (full, initials) = pinyinOf(text)
        return initials.contains(asciiQuery) || full.contains(asciiQuery)
    }

    private fun splitTokens(query: String): List<String> =
        query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun normalizeAsciiQuery(token: String): String? {
        if (token.any { it.code > 0x7F }) return null
        val cleaned = token.lowercase().filter(Char::isLetterOrDigit)
        return cleaned.ifEmpty { null }
    }

    private fun buildAsciiPinyin(text: String): Pair<String, String> =
        ofWithTransliterator(text) { "" }

    private fun isHanChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF
    }

    private fun putCache(key: String, value: Pair<String, String>) {
        if (cache.size >= MAX_CACHE_SIZE) {
            cache.clear()
        }
        cache[key] = value
    }
}
