package io.github.clearkit.starter.hook.ui

import android.text.SpannableString
import android.text.Spanned
import java.util.Locale

/**
 * 界面文字的简繁转换（App 和【宿主】里的面板共用）：设置“界面文字”选了繁体（或跟随系统、系统是繁体中文）时，
 * 显示前用系统 ICU 的 Hans-Hant 转换；使用有界 LRU 缓存跳过长动态文本，避免持续占用内存，并保留非纯文本 Span 样式。
 */
object ZhText {
    private const val MAX_CACHE_ENTRIES = 1024
    private const val MAX_CACHED_TEXT_LENGTH = 128

    /** system / hans / hant（设置 appearance.locale 的值）。 */
    @Volatile
    var mode: String = "system"
        set(value) {
            if (field != value) {
                field = value
                synchronized(cache) { cache.clear() }
            }
        }

    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    @Volatile
    private var tr: Any? = null

    @Volatile
    private var failed = false

    val traditional: Boolean
        get() = when (mode) {
            "hant" -> true
            "hans" -> false
            else -> Locale.getDefault().let {
                it.language == "zh" && (it.script == "Hant" || it.country in setOf("TW", "HK", "MO"))
            }
        }

    fun convert(text: String): String {
        if (!traditional || text.isEmpty() || android.os.Build.VERSION.SDK_INT < 29 || failed) return text
        if (text.none { it.code in 0x4E00..0x9FFF }) return text
        if (text.length <= MAX_CACHED_TEXT_LENGTH) {
            synchronized(cache) { cache[text] }?.let { return it }
        }
        val transliterator = (tr as? android.icu.text.Transliterator) ?: try {
            android.icu.text.Transliterator.getInstance("Hans-Hant").also { tr = it }
        } catch (_: Exception) {
            failed = true
            null
        } ?: return text
        val result = try {
            transliterator.transliterate(text)
        } catch (_: Exception) {
            text
        }
        if (text.length <= MAX_CACHED_TEXT_LENGTH) {
            synchronized(cache) { cache[text] = result }
        }
        return result
    }

    fun convert(text: CharSequence): CharSequence {
        if (text is String) return convert(text)
        if (!traditional) return text
        val raw = text.toString()
        val converted = convert(raw)
        if (converted == raw) return text
        if (text is Spanned && converted.length == raw.length) {
            val out = SpannableString(converted)
            for (span in text.getSpans(0, text.length, Any::class.java)) {
                val start = text.getSpanStart(span)
                val end = text.getSpanEnd(span)
                val flags = text.getSpanFlags(span)
                if (start >= 0 && end >= start && end <= out.length) {
                    out.setSpan(span, start, end, flags)
                }
            }
            return out
        }
        return converted
    }
}
