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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || transliteratorFailed) {
            val asciiOnly = buildAsciiPinyin(text)
            putCache(text, asciiOnly)
            return asciiOnly
        }
        val computed = synchronized(icuLock) {
            getCache(text)?.let { return@synchronized it }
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
            ofWithCodePointTransliterator(text) { token -> tr.transliterate(token) }
        }
        putCache(text, computed)
        return computed
    }

    /** 可注入单字转写函数的纯逻辑实现（兼容 BMP 字符单测调用）。 */
    internal fun ofWithTransliterator(
        text: String,
        transliterateHan: (Char) -> String,
    ): Pair<String, String> = ofWithCodePointTransliterator(text) { token ->
        if (token.length == 1) transliterateHan(token[0]) else ""
    }

    /** 按完整 Unicode 码点遍历并转写汉字（支持代理对/扩展区汉字，供纯 JVM 单测校验）。 */
    internal fun ofWithCodePointTransliterator(
        text: String,
        transliterateHan: (String) -> String,
    ): Pair<String, String> {
        if (text.isEmpty()) return "" to ""
        val full = StringBuilder(text.length * 3)
        val initials = StringBuilder(text.length)
        var inAsciiWord = false
        var idx = 0
        while (idx < text.length) {
            val cp = Character.codePointAt(text, idx)
            val step = Character.charCount(cp)
            if (isHanCodePoint(cp)) {
                inAsciiWord = false
                val token = text.substring(idx, idx + step)
                val syllable = transliterateHan(token).trim().lowercase().filter(Char::isLetterOrDigit)
                if (syllable.isNotEmpty()) {
                    full.append(syllable)
                    initials.append(syllable[0])
                }
            } else if (Character.isLetterOrDigit(cp)) {
                val lowerCp = Character.toLowerCase(cp)
                full.appendCodePoint(lowerCp)
                if (!inAsciiWord) {
                    initials.appendCodePoint(lowerCp)
                    inAsciiWord = true
                }
            } else {
                inAsciiWord = false
            }
            idx += step
        }
        return full.toString() to initials.toString()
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

    private fun splitTokens(query: String): List<String> =
        query.trim().split(TOKEN_SEPARATOR).filter { it.isNotEmpty() }

    private fun normalizeAsciiQuery(token: String): String? {
        if (token.any { it.code > 0x7F }) return null
        val cleaned = token.lowercase().filter(Char::isLetterOrDigit)
        return cleaned.ifEmpty { null }
    }

    private fun buildAsciiPinyin(text: String): Pair<String, String> =
        ofWithCodePointTransliterator(text) { "" }

    private fun isHanCodePoint(cp: Int): Boolean =
        Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

    private fun getCache(key: String): Pair<String, String>? = synchronized(cacheLock) {
        cache[key]
    }

    private fun putCache(key: String, value: Pair<String, String>) = synchronized(cacheLock) {
        cache[key] = value
    }

    internal fun cacheSize(): Int = synchronized(cacheLock) { cache.size }

    /** 清理内部拼音缓存（通常仅用于极端内存回收或测试隔离）。 */
    fun clearCache() = synchronized(cacheLock) {
        cache.clear()
    }
}
