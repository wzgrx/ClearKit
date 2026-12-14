package io.github.clearkit.starter.tools.symbolfinder

import io.github.clearkit.starter.model.HostBuild
import io.github.clearkit.starter.symbols.SymbolCatalog
import io.github.wzgrx.dexadapt.SymbolTable
import io.github.wzgrx.dexadapt.dexlib.DexIndex
import io.github.wzgrx.dexadapt.io.AtomicFiles
import io.github.wzgrx.dexadapt.resolve.MarginReport
import io.github.wzgrx.dexadapt.resolve.SymbolMargin
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.system.exitProcess

/** 每个内置版本的安装包在 `$HOST_APK_DIR` 里的位置：`<渠道小写>-<versionCode>/base.apk`（从手机上 adb pull 的原样）。 */
fun apkFor(build: HostBuild, dir: File): File = File(dir, "${build.channel.name.lowercase()}-${build.versionCode}/base.apk")

/** 有安装包的内置版本（没有安装包的跳过：符号表留给手机上的本机适配生成）。 */
fun buildsWithApk(dir: File?): List<HostBuild> = if (dir == null) emptyList() else HostBuild.entries.filter { apkFor(it, dir).isFile }

/**
 * 重新生成 core/symbols/src/main/resources/symbols/ 里的内置符号表、余量报告、版本矩阵、spec 和类型化访问器。
 * 用法：设好 HOST_APK_DIR 后 `./gradlew :tools:symbolfinder:run --args="<仓库根目录>"`。
 * - 没有安装包时只原子生成不需要安装包的文件（访问器、spec），绝不覆写已有的余量报告与版本矩阵；
 * - 任一构建解析异常或存在未解析符号时保留原有全部产物文件不变（含访问器与 spec），并带构建与 APK 路径退出非零码；
 * - 所有内容在内存生成并先写入同目录暂存文件核验，再统一提交，提交中途异常自动回滚已落盘文件，杜绝半套产物错位。
 */
fun main(args: Array<String>) {
    val root = File(args.firstOrNull() ?: ".").absoluteFile
    val apkDir = System.getenv("HOST_APK_DIR")?.let(::File)?.takeIf { it.isDirectory }
    val exitCode = runSymbolFinder(root, apkDir)
    if (exitCode != 0) exitProcess(exitCode)
}

internal fun runSymbolFinder(root: File, apkDir: File?): Int {
    val outDir = File(root, "core/symbols/src/main/resources/symbols")
    var failed = false
    val margins = LinkedHashMap<HostBuild, List<SymbolMargin>>()
    val tables = LinkedHashMap<HostBuild, SymbolTable>()
    val summaries = StringBuilder()
    val builds = buildsWithApk(apkDir)
    HostBuild.entries.filter { it !in builds }.forEach { b ->
        println("SKIP ${b.label}: 没有安装包（应在 ${apkDir?.let { apkFor(b, it).path } ?: "\$HOST_APK_DIR/${b.channel.name.lowercase()}-${b.versionCode}/base.apk"}）")
    }
    if (builds.isEmpty()) {
        val noApkOutputs = linkedMapOf(
            File(root, AdaptMatrix.SPEC_PATH) to AdaptMatrix.spec(),
            File(root, AdaptMatrix.ACCESS_PATH) to AdaptMatrix.access(),
        )
        commitOutputsAtomically(noApkOutputs)
        println("没有任何内置版本的安装包：只生成了访问器和 spec，保留既有余量与版本矩阵不变。准备安装包见 ClearKit docs/10-environment.md「收集安装包」。")
        return 0
    }

    for (build in builds) {
        val apk = apkFor(build, apkDir ?: continue)
        val started = System.currentTimeMillis()
        try {
            val index = DexIndex.load(apk)
            val resolver = Resolver(index, build)
            val table = resolver.table(SymbolCatalog.all)
            tables[build] = table
            println(
                "${build.label}: ${table.entries.size} resolved, ${table.missing.size} missing " +
                    "(${index.classes.size} classes, ${(System.currentTimeMillis() - started) / 1000}s)",
            )
            table.missing.forEach { (id, why) -> println("  missing $id: $why") }
            if (table.missing.isNotEmpty()) {
                System.err.println("ERROR ${build.label} (${apk.path}): ${table.missing.size} 个符号未解析，已保留既有产物不覆盖")
                failed = true
            }
            // 余量：逐个去掉一个条件，看哪些查询的唯一性只靠一个条件（下个版本最容易失效的）。
            val marginStarted = System.currentTimeMillis()
            val buildMargins = resolver.margins(SymbolCatalog.all)
            margins[build] = buildMargins
            summaries.append(Resolver.marginSummary(build.label, buildMargins))
                .append("  (${(System.currentTimeMillis() - marginStarted) / 1000}s)\n")
        } catch (e: Exception) {
            System.err.println("ERROR ${build.label} (${apk.path}): 解析失败：${e.javaClass.simpleName}: ${e.message}")
            failed = true
        }
    }
    print(summaries)

    if (failed) {
        System.err.println("存在构建解析失败或未解析符号，未覆写任何产物（含访问器、spec、内置符号表、余量报告与版本矩阵）。")
        return 1
    }

    // 所有构建全部通过后再在内存生成完整产物集并统一暂存提交，杜绝新访问器配旧符号表的半套产物。
    val outputs = LinkedHashMap<File, String>()
    outputs[File(root, AdaptMatrix.SPEC_PATH)] = AdaptMatrix.spec()
    outputs[File(root, AdaptMatrix.ACCESS_PATH)] = AdaptMatrix.access()
    for ((build, table) in tables) {
        outputs[File(outDir, SymbolTable.resourcePath(build.versionCode).substringAfter('/'))] = table.toJson() + "\n"
    }
    val buildMargins = margins.mapKeys { AdaptMatrix.build(it.key) }
    outputs[File(outDir, MarginReport.RESOURCE.substringAfter('/'))] =
        MarginReport.ofBuilds(SymbolCatalog.fingerprint, buildMargins).toJson() + "\n"
    outputs[File(root, AdaptMatrix.PATH)] = AdaptMatrix.render(tables, margins)
    outputs[File(root, AdaptMatrix.HTML_PATH)] = AdaptMatrix.html(tables, margins)
    commitOutputsAtomically(outputs)
    return 0
}

private data class StagedOutput(
    val target: File,
    val staged: File,
    val hadOriginal: Boolean,
    val originalBytes: ByteArray?,
)

/**
 * 批量暂存并原子提交产物文件：
 * 1. 先全部写至目标同目录暂存文件并读回核验；
 * 2. 逐一原子替换目标文件，若任一步失败则逆序回滚已替换文件至原始字节内容并清理全部暂存文件。
 */
internal fun commitOutputsAtomically(outputs: Map<File, String>) {
    if (outputs.isEmpty()) return
    val stagedList = ArrayList<StagedOutput>(outputs.size)
    val committed = ArrayList<StagedOutput>(outputs.size)
    try {
        for ((target, content) in outputs) {
            if (target.exists() && !target.isFile) {
                throw IOException("目标路径不是普通文件，无法写入：${target.path}")
            }
            val parent = target.parentFile ?: File(".")
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("无法创建输出目录：${parent.path}")
            }
            val staged = File.createTempFile(".${target.name}.stage-", ".tmp", parent)
            AtomicFiles.writeText(staged, content, fsync = true)
            if (staged.readText(Charsets.UTF_8) != content) {
                staged.delete()
                throw IOException("暂存文件读回内容不一致：${target.path}")
            }
            val hadOriginal = target.isFile
            val originalBytes = if (hadOriginal) target.readBytes() else null
            stagedList += StagedOutput(target, staged, hadOriginal, originalBytes)
        }
        for (entry in stagedList) {
            moveAtomically(entry.staged, entry.target)
            committed += entry
        }
    } catch (e: Exception) {
        for (entry in committed.asReversed()) {
            try {
                if (entry.hadOriginal && entry.originalBytes != null) {
                    AtomicFiles.writeBytes(entry.target, entry.originalBytes, fsync = true)
                } else {
                    entry.target.delete()
                }
            } catch (_: Exception) {
                // 回滚尽力恢复，保留原始异常抛出给调用方
            }
        }
        for (entry in stagedList) {
            if (entry.staged.exists()) entry.staged.delete()
        }
        throw e
    }
}

private fun moveAtomically(src: File, dst: File) {
    try {
        Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}
