package io.github.wzgrx.clearkit.ui.components

import android.os.Build

/**
 * 线程安全的拼音全拼 / 首字母与多关键词加权匹配器（v2.5.0）：
 * - Android 10+（API 29+）复用系统 `android.icu.text.Transliterator("Han-Latin; Latin-ASCII; Lower")`，
 *   全程受 [icuLock] 同步保护，按完整 Unicode 码点遍历（支持扩展区汉字如 `𠮷`）；
 * - 采用有界 LRU 淘汰缓存（上限 [MAX_CACHE_SIZE]）替代整表清空，避免稳定数据集反复冷启动；
 * - 支持全拼连写、首字母缩写、空格分隔多关键词 AND 匹配以及分层相关性权重打分
 *   （精确标题 > 前缀 > 子串 > 拼音 > 关键词 > 分组 > 摘要）。
 */
object ClearPinyinMatcher {
    private const val MAX_CACHE_SIZE = 4096
    private const val MAX_CACHE_KEY_LENGTH = 512
    private val TOKEN_SEPARATOR = Regex("\\s+")
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, Pair<String, String>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, String>>?): Boolean =
            size > MAX_CACHE_SIZE
    }
    private val icuLock = Any()

    @Volatile
    private var transliterator: Any? = null

    @Volatile
    private var transliteratorFailed = false

    /** 计算 [text] 的 `(全拼连写, 首字母缩写)`，线程安全并带 LRU 缓存。 */
    fun of(text: String): Pair<String, String> {
        if (text.isEmpty()) return "" to ""
        getCache(text)?.let { return it }
        if (!hasHanCodePoint(text) || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || transliteratorFailed) {
            return ofWithSpanTransliterator(text).also { putCache(text, it) }
        }
        // 仅按 icuLock → cacheLock 嵌套加锁，等待者拿到锁时即可复用结果。
        return synchronized(icuLock) {
            getCache(text)?.let { return it }
            if (!transliteratorFailed && transliterator == null) {
                transliterator = try {
                    android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower")
                } catch (_: Exception) {
                    null
                }
            }
            val tr = transliterator as? android.icu.text.Transliterator
            val result = if (tr == null) {
                ofWithSpanTransliterator(text)
            } else {
                ofWithSpanTransliterator(text) { span -> tr.transliterate(span) }
            }
            putCache(text, result)
            if (tr == null) transliteratorFailed = true
            result
        }
    }

    /** 保留逐码点回调，供扩展区汉字单测使用。 */
    internal fun ofWithCodePointTransliterator(
        text: String,
        transliterateHan: (String) -> String,
    ): Pair<String, String> = ofWithSpanTransliterator(text, groupHan = false, transliterateHan = transliterateHan)

    /** 连续汉字整段转写以保留多音字上下文，缺少转写器时跳过汉字。 */
    internal fun ofWithSpanTransliterator(
        text: String,
        groupHan: Boolean = true,
        transliterateHan: ((String) -> String)? = null,
    ): Pair<String, String> {
        val full = StringBuilder(text.length)
        val initials = StringBuilder(text.length)
        var inWord = false
        var i = 0
        while (i < text.length) {
            val start = i
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (isHanCodePoint(cp)) {
                inWord = false
                if (transliterateHan == null) continue
                while (groupHan && i < text.length) {
                    val next = text.codePointAt(i)
                    if (!isHanCodePoint(next)) break
                    i += Character.charCount(next)
                }
                appendSyllables(transliterateHan(text.substring(start, i)), full, initials)
            } else if (Character.isLetterOrDigit(cp)) {
                val lowerCp = Character.toLowerCase(cp)
                full.appendCodePoint(lowerCp)
                if (!inWord) initials.appendCodePoint(lowerCp)
                inWord = true
            } else {
                inWord = false
            }
        }
        return full.toString() to initials.toString()
    }

    // Latin-ASCII 后仅收录 ASCII 字母和数字，标点、空白及未转写的汉字均断开音节。
    private fun appendSyllables(output: String, full: StringBuilder, initials: StringBuilder) {
        var inSyllable = false
        for (ch in output) {
            if (ch.code <= 0x7F && ch.isLetterOrDigit()) {
                val lower = ch.lowercaseChar()
                full.append(lower)
                if (!inSyllable) initials.append(lower)
                inSyllable = true
            } else {
                inSyllable = false
            }
        }
    }

    /** 判断 [text] 是否命中 [query]（支持空格分隔多词 AND、直接子串及纯 ASCII 时的全拼/首字母）。 */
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

    /**
     * 分层相关性加权打分（0 表示不命中，正数越高相关性越强）：
     * 精确标题 > 标题前缀 > 标题子串 > 标题拼音 > 关键词 > 分组 > 摘要；支持多词 AND 累加总分。
     */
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
            val score = scoreSingleToken(
                token = token,
                title = title,
                subtitle = subtitle,
                keywords = keywords,
                group = group,
                pinyinOf = pinyinOf,
            )
            if (score <= 0) return 0
            total += score
        }
        return total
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
        val asciiToken = normalizeAsciiQuery(token)
        if (asciiToken != null) {
            val (full, initials) = pinyinOf(title)
            if (initials.startsWith(asciiToken)) return 54
            if (initials.contains(asciiToken) || full.startsWith(asciiToken)) return 48
            if (full.contains(asciiToken)) return 42
        }
        if (keywords.isNotEmpty()) {
            if (keywords.contains(token, ignoreCase = true)) return 35
            if (asciiToken != null && matchPinyin(keywords, asciiToken, pinyinOf)) return 28
        }
        if (!group.isNullOrEmpty()) {
            if (group.contains(token, ignoreCase = true)) return 24
            if (asciiToken != null && matchPinyin(group, asciiToken, pinyinOf)) return 20
        }
        if (!subtitle.isNullOrEmpty()) {
            if (subtitle.contains(token, ignoreCase = true)) return 18
            if (asciiToken != null && matchPinyin(subtitle, asciiToken, pinyinOf)) return 14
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

    private fun splitTokens(query: String): List<String> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) emptyList() else trimmed.split(TOKEN_SEPARATOR)
    }

    private fun normalizeAsciiQuery(token: String): String? {
        if (token.any { it.code > 0x7F }) return null
        if (token.all(Char::isLetterOrDigit)) return token.lowercase()
        return token.filter(Char::isLetterOrDigit).lowercase().ifEmpty { null }
    }

    internal fun hasHanCodePoint(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isHanCodePoint(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun isHanCodePoint(cp: Int): Boolean =
        cp > 0x7F && Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

    private fun getCache(key: String): Pair<String, String>? {
        if (key.length > MAX_CACHE_KEY_LENGTH) return null
        return synchronized(cacheLock) { cache[key] }
    }

    private fun putCache(key: String, value: Pair<String, String>) {
        if (key.length > MAX_CACHE_KEY_LENGTH) return
        synchronized(cacheLock) { cache[key] = value }
    }

    internal fun cacheSize(): Int = synchronized(cacheLock) { cache.size }

    /** 清理内部拼音缓存（通常仅用于极端内存回收或测试隔离）。 */
    fun clearCache() = synchronized(cacheLock) {
        cache.clear()
    }
}
