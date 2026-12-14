package io.github.clearkit.starter.tools.symbolfinder

import io.github.clearkit.starter.model.HostBuild
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class SymbolFinderAtomicityTest {
    @Test
    fun astra_p1_13_failedApkBuildNeverOverwritesSpecOrAccessors() {
        val root = Files.createTempDirectory("symbolfinder-fail-root").toFile()
        val apkDir = Files.createTempDirectory("symbolfinder-bad-apk").toFile()
        try {
            val specFile = File(root, AdaptMatrix.SPEC_PATH).apply {
                parentFile.mkdirs()
                writeText("OLD_SPEC", Charsets.UTF_8)
            }
            val accessFile = File(root, AdaptMatrix.ACCESS_PATH).apply {
                parentFile.mkdirs()
                writeText("OLD_ACCESS", Charsets.UTF_8)
            }
            val matrixFile = File(root, AdaptMatrix.PATH).apply {
                parentFile.mkdirs()
                writeText("OLD_MATRIX", Charsets.UTF_8)
            }
            // 为第一个内置版本放入损坏 APK，确保解析失败
            val badApk = apkFor(HostBuild.entries.first(), apkDir)
            badApk.parentFile.mkdirs()
            badApk.writeText("not-a-valid-zip-apk", Charsets.UTF_8)

            val exitCode = runSymbolFinder(root, apkDir)
            assertEquals("解析失败必须返回非零退出码", 1, exitCode)
            assertEquals("失败时绝不可提前覆写 spec", "OLD_SPEC", specFile.readText(Charsets.UTF_8))
            assertEquals("失败时绝不可提前覆写类型化访问器", "OLD_ACCESS", accessFile.readText(Charsets.UTF_8))
            assertEquals("失败时绝不可覆写版本矩阵", "OLD_MATRIX", matrixFile.readText(Charsets.UTF_8))
        } finally {
            root.deleteRecursively()
            apkDir.deleteRecursively()
        }
    }

    @Test
    fun astra_p1_13_noApkModeUpdatesOnlySpecAndAccessorsPreservingMatrix() {
        val root = Files.createTempDirectory("symbolfinder-noapk-root").toFile()
        try {
            val matrixFile = File(root, AdaptMatrix.PATH).apply {
                parentFile.mkdirs()
                writeText("KEEP_MATRIX", Charsets.UTF_8)
            }
            val exitCode = runSymbolFinder(root, null)
            assertEquals(0, exitCode)
            assertEquals(AdaptMatrix.spec(), File(root, AdaptMatrix.SPEC_PATH).readText(Charsets.UTF_8))
            assertEquals(AdaptMatrix.access(), File(root, AdaptMatrix.ACCESS_PATH).readText(Charsets.UTF_8))
            assertEquals("无 APK 模式必须保留既有版本矩阵", "KEEP_MATRIX", matrixFile.readText(Charsets.UTF_8))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun astra_p1_13_commitOutputsAtomicallyRollsBackOnFailure() {
        val root = Files.createTempDirectory("symbolfinder-rollback-root").toFile()
        try {
            val firstTarget = File(root, "first.txt").apply { writeText("ORIGINAL_FIRST", Charsets.UTF_8) }
            val blockingDir = File(root, "second.txt").apply { mkdirs() }
            var failed = false
            try {
                commitOutputsAtomically(
                    linkedMapOf(
                        firstTarget to "NEW_FIRST",
                        blockingDir to "NEW_SECOND",
                    ),
                )
            } catch (_: IOException) {
                failed = true
            }
            assertTrue("第二文件为目录时应抛出 IOException", failed)
            assertEquals("失败时第一文件必须保持原始内容", "ORIGINAL_FIRST", firstTarget.readText(Charsets.UTF_8))
            val leftoverStages = root.listFiles()?.filter { it.name.contains(".stage-") }.orEmpty()
            assertTrue("失败后不得残留暂存文件：$leftoverStages", leftoverStages.isEmpty())
            assertFalse(File(root, "nonexistent").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
