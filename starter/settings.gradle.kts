pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven {
            url = uri(System.getenv("DEXKIT_MAVEN_REPO")
                ?: ((System.getenv("DEXKIT_SOURCE_HOME")
                    ?: (System.getProperty("user.home") + "/tools/dexkit-source")) + "/maven"))
            content {
                includeModule("org.luckypray", "dexkit")
                includeModule("com.google.flatbuffers", "flatbuffers-java")
            }
        }
        google()
        mavenCentral()
        maven {
            url = uri("https://api.xposed.info/")
            content { includeGroup("de.robv.android.xposed") }
        }
    }
}

rootProject.name = "clearstarter"

// 通用适配库 DexAdapt（查询、解析器、dexlib / DexKit 数据源）：优先使用 DEXADAPT_DIR 环境变量，再查找并排目录 ../dexadapt，用复合构建直接引用源码。
val dexAdaptDir = listOfNotNull(
    System.getenv("DEXADAPT_DIR")?.takeIf { it.isNotBlank() },
    "../dexadapt",
).map { file(it) }.firstOrNull { it.isDirectory }
    ?: error("未找到 DexAdapt 源码，请设置 DEXADAPT_DIR 或将仓库放在 ../dexadapt")
includeBuild(dexAdaptDir) {
    dependencySubstitution {
        for (m in listOf("core", "dexlib", "dexkit", "dexkit-desktop", "runtime", "android-runtime", "hooks", "apk-lite")) {
            substitute(module("io.github.wzgrx.dexadapt:dexadapt-$m")).using(project(":$m"))
        }
    }
}

// 优先使用环境变量指定的源码目录，再查找两种常用的并排目录名。
val clearKitDir = listOfNotNull(
    System.getenv("CLEARKIT_DIR")?.takeIf { it.isNotBlank() },
    "../ClearKit",
    "../clear-kit",
).map { file(it) }.firstOrNull { it.resolve("ui/compose").isDirectory && it.resolve("ui/view").isDirectory }
    ?: error("未找到 ClearKit 源码，请设置 CLEARKIT_DIR 或将仓库放在 ../ClearKit 或 ../clear-kit")
include(":clearkit-ui", ":clearkit-view")
project(":clearkit-ui").projectDir = clearKitDir.resolve("ui/compose")
project(":clearkit-view").projectDir = clearKitDir.resolve("ui/view")

include(":core:model")
include(":core:symbols")
include(":tools:symbolfinder")
include(":hook:runtime")
include(":hook:ui")
include(":hook:features")
include(":app")
