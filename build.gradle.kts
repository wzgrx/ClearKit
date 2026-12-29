import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.GradleException
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val clearKitVersion = providers.fileContents(layout.projectDirectory.file("VERSION")).asText.map { it.trim() }
val enableWerror = providers.gradleProperty("clearkit.werror")
    .map { !it.equals("false", ignoreCase = true) }
    .orElse(true)
val enableMetrics = providers.gradleProperty("clearkit.composeMetrics")
    .map { !it.equals("false", ignoreCase = true) }
    .orElse(true)

/** 清理外部消费者隔离临时 Maven 仓库，确保 Gradle 入口亦无旧同版本产物残留。 */
val cleanTmpConsumerMaven = tasks.register<Delete>("cleanTmpConsumerMaven") {
    group = "verification"
    description = "清空 build/tmp-consumer-maven 防止同版本旧制品残留"
    delete(layout.buildDirectory.dir("tmp-consumer-maven"))
}

subprojects {
    group = "io.github.wzgrx.clearkit"
    version = clearKitVersion.get()

    if (name in setOf("clearkit-ui", "clearkit-view", "catalog")) {
        tasks.withType(KotlinCompilationTask::class.java).configureEach {
            compilerOptions.allWarningsAsErrors.set(enableWerror)
        }
    }

    if (name in setOf("clearkit-bom", "clearkit-ui", "clearkit-view")) {
        tasks.withType<PublishToMavenRepository>().configureEach {
            if (name.endsWith("ToTmpConsumerMavenRepository")) {
                mustRunAfter(cleanTmpConsumerMaven)
            }
        }
    }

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
                            version = clearKitVersion.get()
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
        pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
            val metricsDir = layout.buildDirectory.dir("compose-metrics/release")
            val reportsDir = layout.buildDirectory.dir("compose-reports/release")
            tasks.withType(KotlinCompilationTask::class.java).configureEach {
                if (name == "compileReleaseKotlin" && enableMetrics.get()) {
                    outputs.dir(metricsDir)
                    outputs.dir(reportsDir)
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

abstract class VerifyComposeStabilityTask : DefaultTask() {
    @get:Input
    abstract val metricsEnabled: Property<Boolean>

    @get:Optional
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val reportsDirectory: DirectoryProperty

    @TaskAction
    fun verify() {
        if (!metricsEnabled.get()) {
            throw GradleException("verifyComposeStability 需要编译器报告，请移除 -Pclearkit.composeMetrics=false")
        }
        val reportsDir = reportsDirectory.get().asFile
        val classesFiles = reportsDir.listFiles { f -> f.name.endsWith("-classes.txt") }?.sortedBy { it.name }.orEmpty()
        val csvFiles = reportsDir.listFiles { f -> f.name.endsWith("-composables.csv") }?.sortedBy { it.name }.orEmpty()

        if (classesFiles.isEmpty() || csvFiles.isEmpty()) {
            throw GradleException("Compose 报告文件缺失：$reportsDir")
        }

        val unstableViolations = mutableListOf<String>()
        var totalClasses = 0
        var stableClasses = 0
        for (file in classesFiles) {
            file.readLines(Charsets.UTF_8).forEach { raw ->
                val line = raw.trim()
                when {
                    line.startsWith("stable class ") -> {
                        totalClasses++
                        stableClasses++
                    }
                    line.startsWith("unstable class ") || line.startsWith("runtime class ") -> {
                        totalClasses++
                        unstableViolations += "$line (${file.name})"
                    }
                }
            }
        }

        // 解析 Compose Compiler 原生 CSV（package,name,composable,skippable,restartable,readonly,inline,isLambda,...）
        var restartable = 0
        var skippable = 0
        val unskippableFunctions = mutableListOf<String>()
        for (file in csvFiles) {
            val lines = file.readLines(Charsets.UTF_8)
            val header = "package,name,composable,skippable,restartable,readonly,inline,isLambda"
            if (lines.firstOrNull()?.split(',')?.take(8)?.joinToString(",") != header) {
                throw GradleException("Compose CSV 表头不符合预期：$file，前八列应为 $header")
            }
            lines.drop(1).forEach { raw ->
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

        if (totalClasses == 0 || restartable == 0) {
            throw GradleException("Compose 报告缺少有效数据：类数=$totalClasses，可重启函数数=$restartable")
        }
        val skipRate = skippable * 100.0 / restartable
        logger.lifecycle(
            "Compose 稳定性报告：stable=$stableClasses/$totalClasses，skippable=$skippable/$restartable (${String.format("%.1f", skipRate)}%)"
        )
        if (unstableViolations.isNotEmpty()) {
            throw GradleException(
                "检测到不稳定 Compose 类（要求 100% stable / 0 unstable）：\n" +
                    unstableViolations.joinToString("\n") { "  - $it" }
            )
        }
        if (skippable < restartable) {
            throw GradleException(
                "Compose 可跳过率未达 100%：$skippable/$restartable（不可跳过示例：${unskippableFunctions.take(15).joinToString(", ")}）"
            )
        }
    }
}

tasks.register<VerifyComposeStabilityTask>("verifyComposeStability") {
    group = "verification"
    description = "校验 :clearkit-ui 的 Compose 编译器稳定性与可跳过率（要求 100% stable 且 100% skippable）"
    metricsEnabled.set(enableMetrics)
    if (enableMetrics.get()) {
        dependsOn(":clearkit-ui:compileReleaseKotlin")
        reportsDirectory.set(project(":clearkit-ui").layout.buildDirectory.dir("compose-reports/release"))
    }
}

/**
 * 基于 Release AAR `classes.jar` 提取规范化 JVM 二进制 ABI 快照：
 * AGP 9.5.3 Built-in Kotlin + Kotlin 2.5.0 受 KT-83410 / b/470109449 限制，原生 `abiValidation` 无法在无 `kotlin-android`
 * 插件的 Android Library 自动注册；因此在根构建中直接针对发货 Release AAR 字节码实施 ABI 守卫（绝不修改 `ui/compose/build.gradle.kts` 与 `ui/view/build.gradle.kts`），
 * 待 Kotlin 2.5.20+ 开放原生衔接后可直接切换为 `abiValidation { enabled.set(true) }`。
 */
abstract class BinaryAbiTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val uiAar: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val viewAar: RegularFileProperty

    protected fun snapshots() = mapOf(
        "clearkit-ui" to extractReleaseAarBinaryAbi(uiAar.get().asFile, "clearkit_ui"),
        "clearkit-view" to extractReleaseAarBinaryAbi(viewAar.get().asFile, "clearkit_view"),
    )

    private fun extractReleaseAarBinaryAbi(aarFile: File, internalMangleSuffix: String): String {
        val classesJar = File(temporaryDir, "classes.jar")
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
    }
}

abstract class UpdateBinaryAbiTask : BinaryAbiTask() {
    @get:OutputDirectory
    abstract val abiDirectory: DirectoryProperty

    @TaskAction
    fun update() {
        for ((module, dump) in snapshots()) {
            abiDirectory.file("$module.abi").get().asFile.writeText(dump)
            logger.lifecycle("已更新二进制 ABI 基线：ui/abi/$module.abi（${dump.lines().size} 行）")
        }
    }
}

abstract class CheckBinaryAbiTask : BinaryAbiTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val abiDirectory: DirectoryProperty

    private fun classes(snapshot: String): Map<String, List<String>> {
        val result = mutableMapOf<String, MutableList<String>>()
        var members: MutableList<String>? = null
        for (line in snapshot.lineSequence()) {
            when {
                line.startsWith("public ") && line.endsWith("{") -> {
                    members = result.getOrPut(line) { mutableListOf() }
                }
                line == "}" -> members = null
                line.isNotBlank() -> members?.add(line.trim())
            }
        }
        return result
    }

    @TaskAction
    fun checkAbi() {
        val diffs = mutableListOf<String>()
        for ((module, dump) in snapshots()) {
            val baseline = abiDirectory.file("$module.abi").get().asFile
            if (!baseline.isFile) {
                diffs += "缺少二进制 ABI 基线文件：ui/abi/$module.abi（请先运行 ./gradlew updateBinaryAbi）"
                continue
            }
            val expected = classes(baseline.readText())
            val actual = classes(dump)
            if (expected == actual) {
                logger.lifecycle("✓ :$module Release AAR 二进制 ABI 校验通过（${actual.size} 个公开类）")
                continue
            }
            diffs += buildString {
                appendLine("模块 :$module 二进制 ABI 与基线不一致（请核查变更，确认后执行 ./gradlew updateBinaryAbi）：")
                for (header in expected.keys + actual.keys) {
                    val before = expected[header]
                    val after = actual[header]
                    when {
                        before == null -> appendLine("  + $header")
                        after == null -> appendLine("  - $header")
                        before != after -> {
                            appendLine("  $header")
                            val added = after.toMutableList()
                            for (member in before) {
                                if (!added.remove(member)) appendLine("    - $member")
                            }
                            added.forEach { appendLine("    + $it") }
                        }
                    }
                }
            }
        }
        if (diffs.isNotEmpty()) throw GradleException(diffs.joinToString("\n"))
    }
}

tasks.withType<BinaryAbiTask>().configureEach {
    group = "verification"
    dependsOn(":clearkit-ui:bundleReleaseAar", ":clearkit-view:bundleReleaseAar")
    uiAar.set(project(":clearkit-ui").layout.buildDirectory.file("outputs/aar/clearkit-ui-release.aar"))
    viewAar.set(project(":clearkit-view").layout.buildDirectory.file("outputs/aar/clearkit-view-release.aar"))
}

tasks.register<UpdateBinaryAbiTask>("updateBinaryAbi") {
    description = "基于 Release AAR 字节码更新 ui/abi/*.abi 二进制 ABI 基线"
    abiDirectory.set(layout.projectDirectory.dir("ui/abi"))
}

tasks.register<CheckBinaryAbiTask>("checkBinaryAbi") {
    description = "按公开类比对 Release AAR 字节码与 ui/abi/*.abi 二进制基线"
    abiDirectory.set(layout.projectDirectory.dir("ui/abi"))
}

abstract class VerifyExternalConsumersTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scriptFile: RegularFileProperty

    @get:Internal
    abstract val workingDirectory: DirectoryProperty

    @TaskAction
    fun verify() {
        val candidates = buildList {
            if (System.getProperty("os.name").startsWith("Windows")) add(listOf("py", "-3"))
            add(listOf("python3"))
            add(listOf("python"))
        }
        val probe = "import sys; sys.exit(0 if sys.version_info.major == 3 else 1)"
        val python = candidates.firstOrNull { command ->
            try {
                ProcessBuilder(command + listOf("-c", probe)).start().waitFor() == 0
            } catch (_: IOException) {
                false
            }
        } ?: throw GradleException("未找到可用的 Python 3 以执行 tools/verify_external_consumers.py")
        val exitCode = ProcessBuilder(python + listOf(scriptFile.get().asFile.absolutePath, "--skip-publish"))
            .directory(workingDirectory.get().asFile)
            .inheritIO()
            .start()
            .waitFor()
        if (exitCode != 0) {
            throw GradleException("独立外部消费者验证失败（退出码 $exitCode）")
        }
    }
}

tasks.register<VerifyExternalConsumersTask>("verifyExternalConsumers") {
    group = "verification"
    description = "清空并发布至 build/tmp-consumer-maven，独立构建默认元数据与 POM-only 外部消费者"
    dependsOn(
        cleanTmpConsumerMaven,
        ":clearkit-bom:publishAllPublicationsToTmpConsumerMavenRepository",
        ":clearkit-ui:publishAllPublicationsToTmpConsumerMavenRepository",
        ":clearkit-view:publishAllPublicationsToTmpConsumerMavenRepository",
    )
    workingDirectory.set(layout.projectDirectory)
    scriptFile.set(layout.projectDirectory.file("tools/verify_external_consumers.py"))
}
