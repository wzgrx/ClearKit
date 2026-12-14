package io.github.clearkit.starter.model.config

import io.github.clearkit.starter.model.Impact
import io.github.clearkit.starter.model.adapt.AdaptCardText
import io.github.clearkit.starter.model.adapt.AdaptReport
import io.github.clearkit.starter.model.net.JsonRewrite
import io.github.clearkit.starter.model.net.JsonRule
import io.github.clearkit.starter.model.preview.PagePreviews
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.Settings
import io.github.clearkit.starter.model.settings.StringSetting
import io.github.clearkit.starter.model.settings.TextFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CancellationException

class ConfigDocumentSecurityTest {
    @Test
    fun replaceModeDoesNotResetRejectedOrInvalidSettings() {
        val stored: Map<String, Any?> = mapOf(
            Settings.Misc.exampleCount.key to 5,
            Settings.Cleanup.exampleAds.key to false,
            Settings.Misc.exampleToast.key to true,
        )
        // exampleCount 超出 1..10 范围被拒；exampleAds 值为 null 被拒；exampleToast 未出现在文件里应恢复默认
        val json = """
            {
              "format": "${ConfigDocument.FORMAT}",
              "version": ${ConfigDocument.VERSION},
              "createdAt": 1700000000000,
              "source": "测试",
              "values": {
                "${Settings.Misc.exampleCount.key}": 999,
                "${Settings.Cleanup.exampleAds.key}": null
              }
            }
        """.trimIndent()
        val parsed = ConfigDocument.parse(json) as ConfigDocument.Parsed.Ok
        val plan = ConfigDocument.plan(stored, parsed.document, ConfigDocument.Mode.REPLACE)

        assertTrue(Settings.Misc.exampleCount.key in plan.rejected)
        assertTrue(Settings.Cleanup.exampleAds.key in plan.rejected)
        assertFalse(plan.changes.any { it.storageKey == Settings.Misc.exampleCount.key })
        assertFalse(plan.changes.any { it.storageKey == Settings.Cleanup.exampleAds.key })
        assertTrue(plan.changes.any { it.storageKey == Settings.Misc.exampleToast.key && it.kind == ConfigDocument.Kind.RESET })
    }

    @Test
    fun prefsXmlRejectsDoctypeAndInvalidCharacterReferences() {
        val xxe = """
            <?xml version='1.0' encoding='utf-8'?>
            <!DOCTYPE map [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <map><string name="misc.exampleToast">&xxe;</string></map>
        """.trimIndent()
        assertTrue(ConfigDocument.parse(xxe) is ConfigDocument.Parsed.Bad)

        val badCodePoint = """
            <?xml version='1.0' encoding='utf-8'?>
            <map><string name="appearance.accent">&#9999999;</string></map>
        """.trimIndent()
        assertNull(ConfigDocument.prefsXml(badCodePoint))

        val commented = """
            <?xml version='1.0' encoding='utf-8'?>
            <map>
              <!-- <boolean name="cleanup.exampleAds" value="false" /> -->
              <int name="misc.exampleCount" value="7" />
              <set name="cleanup.exampleHide"><string>shop</string></set>
            </map>
        """.trimIndent()
        val parsed = ConfigDocument.prefsXml(commented)
        assertEquals(7, parsed?.get(Settings.Misc.exampleCount.key))
        assertEquals(setOf("shop"), parsed?.get(Settings.Cleanup.exampleHide.key))
        assertNull(parsed?.get(Settings.Cleanup.exampleAds.key))
    }

    @Test
    fun layeredBackupAndRestorePreservesOverridesAndBlocksGlobalOnlyLayerOverride() {
        val mainLayer = ConfigScope.LAYERS[1].first
        val scopedKey = ConfigScope.key(mainLayer, Settings.Misc.exampleCount.key)
        val forbiddenKey = ConfigScope.key(mainLayer, Settings.Module.safeMode.key)

        val stored: Map<String, Any?> = mapOf(
            Settings.Misc.exampleCount.key to 3,
            scopedKey to 8,
            forbiddenKey to true,
        )
        val exported = ConfigDocument.export(stored, ConfigDocument.Meta(1700000000000L, "测试"))
        val parsed = ConfigDocument.parse(exported) as ConfigDocument.Parsed.Ok

        // 合法分层覆盖保留，不可分层全局设置被过滤
        assertEquals(8L, parsed.document.values[scopedKey])
        assertFalse(forbiddenKey in parsed.document.values)

        // 恢复时保留合法分层键，并拒绝手工伪造的全局设置分层覆盖
        val forged = parsed.document.copy(values = parsed.document.values + (forbiddenKey to true))
        val plan = ConfigDocument.plan(emptyMap(), forged, ConfigDocument.Mode.MERGE)
        assertEquals(8, plan.layeredWrites[scopedKey])
        assertTrue(forbiddenKey in plan.rejected)
    }

    @Test
    fun configScopeBlocksGlobalOnlyOverridesAtRuntime() {
        val mainLayer = ConfigScope.LAYERS[1].first
        val stored = mapOf<String, Any?>(
            Settings.Module.safeMode.key to false,
            ConfigScope.key(mainLayer, Settings.Module.safeMode.key) to true,
            ConfigScope.key(mainLayer, Settings.Misc.exampleCount.key) to 9,
        )
        assertEquals(false, ConfigScope.lookup(stored, Settings.Module.safeMode.key, mainLayer, null))
        assertEquals(9, ConfigScope.lookup(stored, Settings.Misc.exampleCount.key, mainLayer, null))
        val overrides = ConfigScope.overrides(stored, mainLayer)
        assertFalse(Settings.Module.safeMode.key in overrides)
        assertEquals(9, overrides[Settings.Misc.exampleCount.key])
    }

    @Test(expected = CancellationException::class)
    fun jsonRewriteRethrowsCancellationException() {
        val rule = JsonRule("cancel", emptyList()) { throw CancellationException("cancelled") }
        JsonRewrite.rewrite("""{"a":1}""", listOf(rule))
    }

    @Test
    fun impactDedupAndEntryIdAreStableAndCollisionSafe() {
        Impact.resetSeen()
        val counts = mutableListOf<String>()
        Impact.sink = { cat, n -> repeat(n) { counts += cat } }
        try {
            val id1 = Impact.entryId("abc")
            val id2 = Impact.entryId("def")
            assertNotEquals(id1, id2)
            assertEquals(16, id1.length)
            Impact.hidden(Impact.CARD, 1, "item1")
            Impact.hidden(Impact.CARD, 1, "item1")
            Impact.hidden(Impact.CARD, 1, "item2")
            assertEquals(2, counts.size)
        } finally {
            Impact.sink = null
            Impact.resetSeen()
        }
    }

    @Test
    fun adaptCardSubtitleDisclosesUnavailableWithRestart() {
        val report = AdaptReport(
            hostVersionName = "1.0.0",
            found = 8,
            total = 10,
            active = 3,
            observing = 0,
            restart = listOf("开屏去广告"),
            unavailable = listOf(AdaptReport.Issue("评论区净化", "未找到符号")),
        )
        val text = AdaptCardText.resultSubtitle(report)
        assertTrue(text.contains("1 项这一版找不到"))
        assertTrue(text.contains("重开"))
    }

    @Test
    fun pagePreviewsValueTextNeverLeaksQueryOrCredentials() {
        val urlSetting = StringSetting("test.url", "", "网址", format = TextFormat.URL)
        val host = PagePreviews.valueText(
            urlSetting,
            "https://user:secret@api.example.com:8443/v1/feed?token=abc#frag",
            null,
            PagePreviews.Fmt.AUTO,
        )
        assertEquals("api.example.com", host)
        assertFalse(host.contains("secret"))
        assertFalse(host.contains("token"))
    }

    @Test
    fun astra_p1_07_legacyV1ReplacePreservesClientAndAccountOverridesWhileLayeredReplaceResetsThem() {
        val mainLayer = ConfigScope.LAYERS[1].first
        val accountLayer = ConfigScope.accountLayer(10086L)
        val clientKey = ConfigScope.key(mainLayer, Settings.Misc.exampleCount.key)
        val accountKey = ConfigScope.key(accountLayer, Settings.Cleanup.exampleAds.key)

        val stored: Map<String, Any?> = mapOf(
            Settings.Misc.exampleCount.key to 5,
            Settings.Misc.exampleToast.key to true,
            clientKey to 8,
            accountKey to false,
        )

        // 1. 旧版 v2.5.0 导出的纯全局 version=1 备份（不含 includesLayers 标记）：REPLACE 只重置缺失全局键，保留客户端/账号分层覆盖
        val legacyJson = """
            {
              "format": "${ConfigDocument.FORMAT}",
              "version": 1,
              "createdAt": 1700000000000,
              "source": "旧版导出",
              "values": {
                "${Settings.Misc.exampleCount.key}": 3
              }
            }
        """.trimIndent()
        val legacyDoc = (ConfigDocument.parse(legacyJson) as ConfigDocument.Parsed.Ok).document
        assertFalse("旧版 version=1 无分层标记的文档 layeredComplete 应为 false", legacyDoc.layeredComplete)
        val legacyPlan = ConfigDocument.plan(stored, legacyDoc, ConfigDocument.Mode.REPLACE)
        assertTrue(legacyPlan.changes.any { it.storageKey == Settings.Misc.exampleCount.key && it.after == 3 })
        assertTrue(legacyPlan.changes.any { it.storageKey == Settings.Misc.exampleToast.key && it.kind == ConfigDocument.Kind.RESET })
        assertFalse("旧版全局备份 REPLACE 不得删除客户端分层覆盖", legacyPlan.changes.any { it.storageKey == clientKey })
        assertFalse("旧版全局备份 REPLACE 不得删除账号分层覆盖", legacyPlan.changes.any { it.storageKey == accountKey })

        // 2. 新版 export 导出的带 includesLayers=true 完整分层备份：REPLACE 应一并重置文档中缺席的分层覆盖
        val modernJson = ConfigDocument.export(mapOf(Settings.Misc.exampleCount.key to 3), ConfigDocument.Meta(1700000000000L, "新版导出"))
        val modernDoc = (ConfigDocument.parse(modernJson) as ConfigDocument.Parsed.Ok).document
        assertTrue("新版导出文档 layeredComplete 应为 true", modernDoc.layeredComplete)
        val modernPlan = ConfigDocument.plan(stored, modernDoc, ConfigDocument.Mode.REPLACE)
        assertTrue(modernPlan.changes.any { it.storageKey == clientKey && it.kind == ConfigDocument.Kind.RESET })
        assertTrue(modernPlan.changes.any { it.storageKey == accountKey && it.kind == ConfigDocument.Kind.RESET })
    }
}
