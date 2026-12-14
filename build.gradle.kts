import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.GradleException
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.io.File
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val clearKitVersion = file("VERSION").readText().trim()

subprojects {
    group = "io.github.wzgrx.clearkit"
    version = clearKitVersion

    // 为 :clearkit-ui 与 :clearkit-view 挂载标准 Maven 发布（publishToMavenLocal / 私有仓库 / Maven Central），
    // 不写进 ui/*/build.gradle.kts，保持下游通过 projectDir 直接源码引入时零插件耦合。
    if (name == "clearkit-ui" || name == "clearkit-view") {
        pluginManager.withPlugin("com.android.library") {
            extensions.configure<LibraryExtension> {
                publishing {
                    singleVariant("release") {
                        withSourcesJar()
                    }
                }
            }
            apply(plugin = "maven-publish")
            afterEvaluate {
                extensions.configure<PublishingExtension> {
                    publications {
                        create<MavenPublication>("release") {
                            from(components["release"])
                            groupId = "io.github.wzgrx.clearkit"
                            artifactId = project.name
                            version = clearKitVersion
                            pom {
                                name.set("ClearKit ${project.name}")
                                description.set("ClearKit unified 120Hz Compose & zero-dependency host View UI library.")
                                url.set("https://github.com/wzgrx/ClearKit")
                                licenses {
                                    license {
                                        name.set("Apache-2.0")
                                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                                    }
                                }
                                developers {
                                    developer {
                                        id.set("wzgrx")
                                        name.set("wzgrx")
                                    }
                                }
                                scm {
                                    url.set("https://github.com/wzgrx/ClearKit")
                                    connection.set("scm:git:https://github.com/wzgrx/ClearKit.git")
                                    developerConnection.set("scm:git:ssh://git@github.com/wzgrx/ClearKit.git")
                                }
                            }
                        }
                    }
                    repositories {
                        maven {
                            name = "tmpConsumerMaven"
                            url = rootProject.layout.buildDirectory.dir("tmp-consumer-maven").get().asFile.toURI()
                        }
                    }
                }
            }
        }
    }

    // 零侵入挂载 Compose Compiler Metrics / Reports（绝不修改 ui/compose/build.gradle.kts），
    // 仅绑定 Release 正式编译任务写入独立目录，避免并行构建下 Debug/UnitTest 覆盖正式稳定性报告；
    // 外部可通过 -Pclearkit.composeMetrics=false 关闭。
    if (name == "clearkit-ui") {
        val enableMetrics = providers.gradleProperty("clearkit.composeMetrics")
            .map { !it.equals("false", ignoreCase = true) }
            .orElse(true)
        pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
            val metricsDir = layout.buildDirectory.dir("compose-metrics/release")
            val reportsDir = layout.buildDirectory.dir("compose-reports/release")
            tasks.withType(KotlinCompilationTask::class.java).configureEach {
                if (name == "compileReleaseKotlin" && enableMetrics.get()) {
                    compilerOptions.freeCompilerArgs.addAll(
                        listOf(
                            "-P",
                            "plugin:androidx.compose.compiler.plugins.kotlin:metricsDestination=${metricsDir.get().asFile.absolutePath}",
                            "-P",
                            "plugin:androidx.compose.compiler.plugins.kotlin:reportsDestination=${reportsDir.get().asFile.absolutePath}",
                        ),
                    )
                }
            }
        }
    }
}

/**
 * 仅允许已知非值类型控制器/内部底层节点（如 Modifier.Node / OverscrollEffect / ViewModel）豁免稳定类门禁，
 * 所有公开数据模型与状态控制器必须被 Compose 编译器判定为 stable。
 */
val composeStabilityAllowlist = setOf(
    "RubberBandOverscroll",
    "SliderDragTracker",
    "CardFlowRowState",
    "CardExpandShapes",
    "MutableRectShape",
    "PresentedHolder",
    "PageStores",
    "PageOwner",
)

/** 校验 `:clearkit-ui` Release 编译产出的 Compose Compiler 稳定性报告（零侵入根任务）。 */
tasks.register("verifyComposeStability") {
    group = "verification"
    description = "校验 :clearkit-ui 的 Compose 编译器稳定性与可跳过率（要求公开模型 100% stable 且可跳过率 ≥ 95%）"
    dependsOn(":clearkit-ui:compileReleaseKotlin")

    val reportsDir = layout.projectDirectory.dir("ui/compose/build/compose-reports/release").asFile
    doLast {
        if (!reportsDir.isDirectory) {
            throw GradleException("未找到 Compose 编译器报告目录：$reportsDir（请确认未禁用 clearkit.composeMetrics）")
        }
        val classesFiles = reportsDir.listFiles { f -> f.name.endsWith("-classes.txt") }?.sortedBy { it.name }.orEmpty()
        val csvFiles = reportsDir.listFiles { f -> f.name.endsWith("-composables.csv") }?.sortedBy { it.name }.orEmpty()

        if (classesFiles.isEmpty() || csvFiles.isEmpty()) {
            throw GradleException("Compose 报告文件缺失：$reportsDir")
        }

        val unstableRegex = Regex("""^unstable\s+class\s+(\S+)\s*\{""")
        val unstableViolations = mutableListOf<String>()
        var totalClasses = 0
        var stableClasses = 0
        for (file in classesFiles) {
            file.readLines(Charsets.UTF_8).forEach { raw ->
                val line = raw.trim()
                when {
                    line.startsWith("stable class ") || line.startsWith("runtime class ") -> {
                        totalClasses++
                        if (line.startsWith("stable class ")) stableClasses++
                    }
                    line.startsWith("unstable class ") -> {
                        totalClasses++
                        val clsName = unstableRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
                        val simple = clsName.substringAfterLast('.')
                        if (simple !in composeStabilityAllowlist && !simple.endsWith("Node") && !simple.endsWith("Element")) {
                            unstableViolations += "$clsName (${file.name})"
                        }
                    }
                }
            }
        }

        // 解析 Compose Compiler 原生 CSV（package,name,composable,skippable,restartable,readonly,inline,isLambda,...）
        var restartable = 0
        var skippable = 0
        val unskippableFunctions = mutableListOf<String>()
        for (file in csvFiles) {
            file.readLines(Charsets.UTF_8).drop(1).forEach { raw ->
                val cols = raw.split(',')
                if (cols.size < 8) return@forEach
                val pkg = cols[0].trim()
                val fnName = cols[1].trim()
                val isComposable = cols[2].trim() == "1"
                val isSkippable = cols[3].trim() == "1"
                val isRestartable = cols[4].trim() == "1"
                val isLambda = cols[7].trim() == "1"
                if (isComposable && isRestartable && !isLambda) {
                    restartable++
                    if (isSkippable) {
                        skippable++
                    } else {
                        unskippableFunctions += if (pkg.isNotEmpty()) "$pkg.$fnName" else fnName
                    }
                }
            }
        }

        val skipRate = if (restartable == 0) 100.0 else (skippable * 100.0 / restartable)
        logger.lifecycle(
            "Compose 稳定性报告：stable=$stableClasses/$totalClasses，skippable=$skippable/$restartable (${String.format("%.1f", skipRate)}%)"
        )
        if (unstableViolations.isNotEmpty()) {
            throw GradleException(
                "检测到未登记的不稳定 Compose 类（请补 @Immutable/@Stable 或登记 compose_compiler_config.conf）：\n" +
                    unstableViolations.joinToString("\n") { "  - $it" }
            )
        }
        if (restartable > 0 && skipRate < 95.0) {
            throw GradleException(
                "Compose 可跳过率过低：${String.format("%.1f", skipRate)}% < 95.0%（不可跳过示例：${unskippableFunctions.take(15).joinToString(", ")}）"
            )
        }
    }
}

/**
 * 基于 Release AAR `classes.jar` 提取规范化 JVM 二进制 ABI 快照：
 * AGP 9.5.3 Built-in Kotlin + Kotlin 2.5.0 受 KT-83410 / b/470109449 限制，原生 `abiValidation` 无法在无 `kotlin-android`
 * 插件的 Android Library 自动注册；因此在根构建中直接针对发货 Release AAR 字节码实施 ABI 守卫（绝不修改 `ui/compose/build.gradle.kts` 与 `ui/view/build.gradle.kts`），
 * 待 Kotlin 2.5.20+ 开放原生衔接后可直接切换为 `abiValidation { enabled.set(true) }`。
 */
fun extractReleaseAarBinaryAbi(aarFile: File, internalMangleSuffix: String): String {
    if (!aarFile.isFile) {
        throw GradleException("未找到 Release AAR：$aarFile")
    }
    val tmpDir = File.createTempFile("clearkit-abi-", "").apply {
        delete()
        mkdirs()
    }
    try {
        val classesJar = File(tmpDir, "classes.jar")
        ZipFile(aarFile).use { zip ->
            val entry = zip.getEntry("classes.jar")
                ?: throw GradleException("AAR 内缺少 classes.jar：$aarFile")
            zip.getInputStream(entry).use { input ->
                classesJar.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val classNames = mutableListOf<String>()
        ZipFile(classesJar).use { jar ->
            val entries = jar.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                if (!name.endsWith(".class")) continue
                if (name.startsWith("META-INF/")) continue
                val simple = name.substringAfterLast('/').removeSuffix(".class")
                if (simple == "BuildConfig" || simple == "R" || simple.startsWith("R$")) continue
                if (simple.startsWith("ComposableSingletons$") || simple.startsWith("LiveLiterals$")) continue
                if (simple.contains("$$") || Regex(""".*\$\d+(?:\$.*)?$""").matches(simple)) continue
                classNames += name.removeSuffix(".class").replace('/', '.')
            }
        }
        classNames.sort()
        if (classNames.isEmpty()) {
            throw GradleException("classes.jar 中未发现任何公开类：$aarFile")
        }

        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val javapBin = File(System.getProperty("java.home"), if (isWindows) "bin/javap.exe" else "bin/javap")
        if (!javapBin.isFile) {
            throw GradleException("未找到 JDK javap 工具：$javapBin")
        }

        // javap 不支持 @argfile，按每批 60 个类分片调用以兼容 Windows 命令行长度限制，并固定英文 Locale 保证输出确定性
        val rawBuilder = StringBuilder()
        for (chunk in classNames.chunked(60)) {
            val cmd = mutableListOf(
                javapBin.absolutePath,
                "-J-Duser.language=en",
                "-J-Duser.country=US",
                "-cp",
                classesJar.absolutePath,
                "-protected",
                "-constants",
            )
            cmd.addAll(chunk)
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val exitCode = proc.waitFor()
            if (exitCode != 0) {
                throw GradleException("javap 解析失败（退出码 $exitCode）：\n${out.take(2000)}")
            }
            rawBuilder.append(out).append('\n')
        }
        val rawOutput = rawBuilder.toString()

        // 逐类规范化：剔除源文件元信息、非 public 顶层类块、Kotlin internal 改名成员与编译器合成桥接
        val normalized = StringBuilder()
        normalized.append("# ClearKit Release AAR JVM 二进制 ABI 快照（KT-83410 待 Kotlin 2.5.20 切原生 abiValidation）\n")
        val lines = rawOutput.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("Compiled from ") || line.isBlank()) {
                i++
                continue
            }
            // 收集一个完整类块（从声明头到对应闭合 '}'）
            val block = mutableListOf<String>()
            val header = line
            block += header
            i++
            if (header.endsWith("{")) {
                while (i < lines.size) {
                    val bodyLine = lines[i]
                    block += bodyLine
                    i++
                    if (bodyLine == "}") break
                }
            }
            val isPublicClass = header.startsWith("public ")
            if (!isPublicClass) continue

            val keptBody = block.drop(1).dropLast(1).filter { member ->
                val trimmed = member.trim()
                trimmed.isNotEmpty() &&
                    !trimmed.contains("\$$internalMangleSuffix") &&
                    !trimmed.contains("access$") &&
                    !trimmed.contains("\$jacoco") &&
                    !trimmed.startsWith("static {};")
            }.sorted()

            normalized.append(header).append('\n')
            for (member in keptBody) {
                normalized.append(member).append('\n')
            }
            if (block.lastOrNull() == "}") {
                normalized.append("}\n")
            }
        }
        return normalized.toString()
    } finally {
        tmpDir.deleteRecursively()
    }
}

val binaryAbiTargets = listOf(
    Triple("clearkit-ui", "ui/compose/build/outputs/aar/clearkit-ui-release.aar", "clearkit_ui"),
    Triple("clearkit-view", "ui/view/build/outputs/aar/clearkit-view-release.aar", "clearkit_view"),
)

tasks.register("updateBinaryAbi") {
    group = "verification"
    description = "基于 Release AAR 字节码更新 ui/abi/*.abi 二进制 ABI 基线（兼容 AGP 9.5.3 / KT-83410）"
    dependsOn(":clearkit-ui:bundleReleaseAar", ":clearkit-view:bundleReleaseAar")
    val rootDir = layout.projectDirectory.asFile
    doLast {
        val abiDir = File(rootDir, "ui/abi").apply { mkdirs() }
        for ((modName, aarRel, mangleSuffix) in binaryAbiTargets) {
            val dump = extractReleaseAarBinaryAbi(File(rootDir, aarRel), mangleSuffix)
            val outFile = File(abiDir, "$modName.abi")
            outFile.writeText(dump, Charsets.UTF_8)
            logger.lifecycle("已更新二进制 ABI 基线：${outFile.relativeTo(rootDir)}（${dump.lines().size} 行）")
        }
    }
}

tasks.register("checkBinaryAbi") {
    group = "verification"
    description = "比对 Release AAR 字节码与 ui/abi/*.abi 二进制基线，拦截隐性二进制破坏（待 Kotlin 2.5.20 切原生）"
    dependsOn(":clearkit-ui:bundleReleaseAar", ":clearkit-view:bundleReleaseAar")
    val rootDir = layout.projectDirectory.asFile
    doLast {
        val diffs = mutableListOf<String>()
        for ((modName, aarRel, mangleSuffix) in binaryAbiTargets) {
            val expectedFile = File(rootDir, "ui/abi/$modName.abi")
            if (!expectedFile.isFile) {
                diffs += "缺少二进制 ABI 基线文件：ui/abi/$modName.abi（请先运行 ./gradlew updateBinaryAbi）"
                continue
            }
            val actual = extractReleaseAarBinaryAbi(File(rootDir, aarRel), mangleSuffix)
            val expected = expectedFile.readText(Charsets.UTF_8).replace("\r\n", "\n")
            if (actual != expected) {
                val expLines = expected.lines().toSet()
                val actLines = actual.lines().toSet()
                val removed = (expLines - actLines).take(20)
                val added = (actLines - expLines).take(20)
                diffs += buildString {
                    appendLine("模块 :$modName 二进制 ABI 与基线不一致（请核查是否为破坏性变更，确认后执行 ./gradlew updateBinaryAbi）：")
                    removed.forEach { appendLine("  - $it") }
                    added.forEach { appendLine("  + $it") }
                }
            } else {
                logger.lifecycle("✓ :$modName Release AAR 二进制 ABI 校验通过（${actual.lines().size} 行完全一致）")
            }
        }
        if (diffs.isNotEmpty()) {
            throw GradleException(diffs.joinToString("\n"))
        }
    }
}

/** 清理外部消费者隔离临时 Maven 仓库，确保 Gradle 入口亦无旧同版本产物残留。 */
val cleanTmpConsumerMaven = tasks.register<Delete>("cleanTmpConsumerMaven") {
    group = "verification"
    description = "清空 build/tmp-consumer-maven 防止同版本旧制品残留"
    delete(layout.buildDirectory.dir("tmp-consumer-maven"))
}

listOf(
    ":clearkit-bom:publishAllPublicationsToTmpConsumerMavenRepository",
    ":clearkit-ui:publishAllPublicationsToTmpConsumerMavenRepository",
    ":clearkit-view:publishAllPublicationsToTmpConsumerMavenRepository",
).forEach { pubPath ->
    gradle.projectsEvaluated {
        tasks.findByPath(pubPath)?.mustRunAfter(cleanTmpConsumerMaven)
    }
}

/** 独立外部 Maven 消费者兼容性校验（CK-04）：发布至隔离临时仓库并构建 3 个独立消费者工程。 */
tasks.register("verifyExternalConsumers") {
    group = "verification"
    description = "清空并发布至 build/tmp-consumer-maven，独立构建默认元数据与 POM-only 外部消费者"
    dependsOn(
        cleanTmpConsumerMaven,
        ":clearkit-bom:publishAllPublicationsToTmpConsumerMavenRepository",
        ":clearkit-ui:publishAllPublicationsToTmpConsumerMavenRepository",
        ":clearkit-view:publishAllPublicationsToTmpConsumerMavenRepository",
    )
    val rootDir = layout.projectDirectory.asFile
    doLast {
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val pyCandidates = if (isWindows) listOf("python", "python3") else listOf("python3", "python")
        val pyBin = pyCandidates.firstOrNull { cand ->
            try {
                ProcessBuilder(cand, "--version").start().waitFor() == 0
            } catch (_: Exception) {
                false
            }
        } ?: throw GradleException("未找到可用的 Python 3 以执行 tools/verify_external_consumers.py")
        val script = File(rootDir, "tools/verify_external_consumers.py")
        val proc = ProcessBuilder(pyBin, script.absolutePath, "--skip-publish")
            .directory(rootDir)
            .inheritIO()
            .start()
        val exitCode = proc.waitFor()
        if (exitCode != 0) {
            throw GradleException("独立外部消费者验证失败（退出码 $exitCode）")
        }
    }
}
