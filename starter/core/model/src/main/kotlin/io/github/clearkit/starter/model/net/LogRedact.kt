package io.github.clearkit.starter.model.net

import java.net.URLDecoder
import java.util.Locale

/**
 * 写日志前给凭据打码：
 * - 覆盖 JSON 字段（含转义引号字符串、数值及截断片段）、URL 查询参数（解码键名并大小写无关匹配）、
 *   Bearer/Basic 鉴权头与 JWT 令牌；
 * - 仅匹配通用敏感字段名，不包含具体宿主业务字段。
 */
object LogRedact {
    private val SENSITIVE_TOKENS = listOf(
        "token",
        "access_key",
        "accesskey",
        "api_key",
        "apikey",
        "cookie",
        "session",
        "csrf",
        "password",
        "passwd",
        "secret",
        "authorization",
        "auth_key",
        "authkey",
    )

    private val JWT_REGEX = Regex("""eyJ[A-Za-z0-9_-]{8,}\.eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")
    private val BEARER_REGEX = Regex("""(?i)\b(Bearer|Basic)\s+[A-Za-z0-9._~+/=-]{6,}""")
    private val QUERY_PARAM_REGEX = Regex("""([?&])([^=&#\s"']+)(\s*=\s*)([^&#\s"']*)""")

    private fun isSensitiveKey(rawKey: String): Boolean {
        val decoded = try {
            URLDecoder.decode(rawKey, "UTF-8")
        } catch (_: Exception) {
            rawKey
        }
        val lower = decoded.lowercase(Locale.ROOT)
        return SENSITIVE_TOKENS.any { it in lower }
    }

    /** 脱敏日志文本；支持通过 [maxChars] 限制长文本扫描开销，并在截断处同样遮蔽未闭合敏感字符串。 */
    fun redact(text: String, maxChars: Int = Int.MAX_VALUE): String {
        if (text.isEmpty()) return text
        val input = if (maxChars in 0 until text.length) text.substring(0, maxChars) else text
        val afterJson = redactJsonLike(input)
        val afterQuery = QUERY_PARAM_REGEX.replace(afterJson) { m ->
            if (isSensitiveKey(m.groupValues[2])) "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}***" else m.value
        }
        val afterBearer = BEARER_REGEX.replace(afterQuery) { m -> "${m.groupValues[1]} ***" }
        return JWT_REGEX.replace(afterBearer, "***")
    }

    /** 识别 JSON 字符串转义与非字符串值的线性扫描脱敏（兼容完整 JSON 与日志截断片段）。 */
    private fun redactJsonLike(s: String): String {
        val n = s.length
        val out = StringBuilder(n)
        var i = 0
        while (i < n) {
            if (s[i] != '"') {
                out.append(s[i++])
                continue
            }
            val keyStart = i
            val keyEnd = scanStringEnd(s, i)
            if (keyEnd < 0) {
                out.append(s, i, n)
                break
            }
            val keyContent = s.substring(keyStart + 1, keyEnd)
            var j = keyEnd + 1
            while (j < n && s[j].isWhitespace()) j++
            if (j >= n || s[j] != ':' || !isSensitiveKey(keyContent)) {
                out.append(s, keyStart, keyEnd + 1)
                i = keyEnd + 1
                continue
            }
            // 找到敏感键后的冒号，跳过空白并遮蔽对应值（字符串、数值、布尔或截断字符串）
            var v = j + 1
            while (v < n && s[v].isWhitespace()) v++
            out.append(s, keyStart, v)
            if (v >= n) {
                i = v
                break
            }
            when (s[v]) {
                '"' -> {
                    val valEnd = scanStringEnd(s, v)
                    if (valEnd < 0) {
                        // 截断日志里未闭合的敏感字符串
                        out.append("\"***")
                        i = n
                    } else {
                        out.append("\"***\"")
                        i = valEnd + 1
                    }
                }
                '{', '[' -> {
                    // 复合对象/数组继续向下递归扫描其内部字段，避免把外层容器整体抹掉
                    i = v
                }
                else -> {
                    var valEnd = v
                    while (valEnd < n && s[valEnd] !in ",}] \t\r\n") valEnd++
                    out.append("\"***\"")
                    i = valEnd
                }
            }
        }
        return out.toString()
    }

    /** 从引号位置 [start] 向后扫描，跳过反斜杠转义，返回闭合引号下标；未闭合返回 -1。 */
    private fun scanStringEnd(s: String, start: Int): Int {
        var i = start + 1
        val n = s.length
        while (i < n) {
            val c = s[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '"') return i
            i++
        }
        return -1
    }
}
