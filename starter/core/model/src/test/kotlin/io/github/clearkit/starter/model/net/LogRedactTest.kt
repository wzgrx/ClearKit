package io.github.clearkit.starter.model.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LogRedactTest {
    @Test fun `令牌和密钥打码，其它不动`() {
        assertEquals(
            """[{"token":{"mid":1,"accessToken":"***","refresh_token":"***"},"name":"x"}]""",
            LogRedact.redact("""[{"token":{"mid":1,"accessToken":"753a7a","refresh_token":"abc"},"name":"x"}]"""),
        )
        assertEquals("https://a/b?x=1&access_key=***&sign=s", LogRedact.redact("https://a/b?x=1&access_key=K&sign=s"))
        assertEquals("""{"session_id":"***","csrf_token":"***"}""", LogRedact.redact("""{"session_id":"v","csrf_token":"c"}"""))
    }

    @Test fun `转义引号、数值凭据、编码查询键和截断字符串均脱敏`() {
        assertEquals(
            """{"secret":"***","api_key":"***","ok":1}""",
            LogRedact.redact("""{"secret":"a\"b\"c","api_key":123456,"ok":1}"""),
        )
        assertEquals(
            "https://a/b?access%5Ftoken=***&page=2",
            LogRedact.redact("https://a/b?access%5Ftoken=secret99&page=2"),
        )
        val truncated = LogRedact.redact("""{"authorization":"super-long-secret""", maxChars = 32)
        assertFalse("截断后的凭据不应泄漏：$truncated", truncated.contains("super-long"))
    }
}
