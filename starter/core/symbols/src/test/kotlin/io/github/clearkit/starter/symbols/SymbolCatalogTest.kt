package io.github.clearkit.starter.symbols

import io.github.clearkit.starter.model.HostBuild
import io.github.wzgrx.dexadapt.DexAdaptEngine
import io.github.wzgrx.dexadapt.SymbolTable
import io.github.wzgrx.dexadapt.resolve.SymbolGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 不需要 APK、秒级完成的目录和内置表检查（“表是否最新”由 tools/symbolfinder 的 SymbolTablesTest 对着真实 APK 做）。 */
class SymbolCatalogTest {
    @Test
    fun `catalog has no forward references, dangling references or cycles`() {
        assertEquals(emptyList<String>(), SymbolGraph.problems(SymbolCatalog.all))
    }

    @Test
    fun `built-in tables cover exactly the current catalog`() {
        // 内置表不记 catalog 指纹，只能比符号 id：加了、删了、改了名的符号没重新生成表，这里马上发现。
        for (build in HostBuild.entries) {
            val text = javaClass.classLoader?.getResourceAsStream(SymbolTable.resourcePath(build.versionCode))
                ?.bufferedReader()?.use { it.readText() }
            // 还没有安装包时没有内置表（App 在手机上本机适配）；完整门禁（HOST_REQUIRE_APKS=1）下必须有
            if (text == null && System.getenv("HOST_REQUIRE_APKS") != "1") {
                System.err.println("SKIP ${build.label}: 还没有内置表")
                continue
            }
            val table = SymbolTable.fromJson(requireNotNull(text) { "no built-in table for ${build.label}" })
            assertEquals(build.versionCode, table.versionCode)
            val expected = SymbolCatalog.all.filter { build.name !in it.absentIn }.map { it.id }.toSortedSet()
            assertEquals("${build.label}：内置表和查询目录不一致，运行 :tools:symbolfinder:run 重新生成", expected, (table.entries.keys + table.missing.keys).toSortedSet())
            assertEquals("${build.label} unresolved", emptyMap<String, String>(), table.missing)
        }
    }

    @Test
    fun `built-in version codes are unique across channels`() {
        // 内置表按版本号存放（symbols/<versionCode>.json）：两个渠道的版本号撞了会互相覆盖
        assertEquals(HostBuild.entries.size, HostBuild.entries.map { it.versionCode }.toSet().size)
    }

    @Test
    fun `catalog fingerprint delegates to DexAdapt engineFingerprint with DexKit version`() {
        val expected = SymbolCatalog.catalog.engineFingerprint(dexkitVersion = SymbolBuildInfo.DEXKIT_VERSION)
        assertEquals(expected, SymbolCatalog.fingerprint)
        assertTrue("指纹应为 16 位十六进制串", SymbolCatalog.fingerprint.matches(Regex("^[0-9a-f]{16}$")))
        assertTrue("DexAdapt 解析器摘要不应为空", DexAdaptEngine.resolverDigest().isNotBlank())
    }

    @Test
    fun `channel absence covers symbols missing from every bundled build of that channel`() {
        // 某个渠道每个内置版本都标了“没有”的符号，新版本本机适配找不到时不算缺失
        for (channel in HostBuild.Channel.entries) {
            val builds = HostBuild.entries.filter { it.channel == channel }.map { it.name }
            SymbolCatalog.channelAbsent(channel).forEach { id ->
                val s = SymbolCatalog.all.first { it.id == id }
                assertEquals(id, true, builds.all { it in s.absentIn })
            }
        }
    }
}
