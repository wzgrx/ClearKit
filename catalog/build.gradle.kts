plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.wzgrx.clearkit.catalog"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    val clearKitVersion = providers.fileContents(rootProject.layout.projectDirectory.file("VERSION")).asText.map { it.trim() }
    val computedVersionCode = clearKitVersion.map { version ->
        val parts = version.substringBefore('-').split('.')
        val major = parts.getOrNull(0)?.toIntOrNull()
        val minor = parts.getOrNull(1)?.toIntOrNull()
        val patch = parts.getOrNull(2)?.toIntOrNull()
        if (parts.size != 3 || major == null || major < 0 || minor == null || minor !in 0..99 || patch == null || patch !in 0..99) {
            throw GradleException("VERSION 格式错误：$version，主版本号须非负，次版本号和补丁号须在 0..99 范围内")
        }
        val code = major * 10000L + minor * 100 + patch
        if (code > Int.MAX_VALUE) throw GradleException("VERSION 超出 versionCode 范围：$version")
        code.toInt()
    }

    val selectedTestBuildType = providers
        .gradleProperty("clearkit.androidTestBuildType")
        .orElse("debug")
        .get()

    defaultConfig {
        applicationId = "io.github.wzgrx.clearkit.catalog"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = computedVersionCode.get()
        versionName = clearKitVersion.get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // B2-P1-06：严格隔离 Debug 功能测试与 Perf 性能测试，防止 Debug 性能报告混入正式验收
        if (selectedTestBuildType == "perf") {
            testInstrumentationRunnerArguments["package"] = "io.github.wzgrx.clearkit.catalog.perf"
        } else {
            testInstrumentationRunnerArguments["notPackage"] = "io.github.wzgrx.clearkit.catalog.perf"
        }
    }

    testBuildType = selectedTestBuildType

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
            )
            signingConfig = signingConfigs.getByName("debug")
        }
        create("perf") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                file("proguard-perf.pro"),
            )
            testProguardFiles(
                file("proguard-perf.pro"),
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        disable += setOf("GradleDependency", "NewerVersionAvailable")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            val catalogDir = projectDir.absolutePath
            val recordGoldens = providers.gradleProperty("clearkit.recordGoldens").orElse("false").get()
            val recordOnly = providers.gradleProperty("clearkit.recordOnly").orElse("").get()
            all {
                it.jvmArgs("--enable-native-access=ALL-UNNAMED")
                it.systemProperty("clearkit.recordGoldens", recordGoldens)
                it.systemProperty("clearkit.recordOnly", recordOnly)
                it.systemProperty("clearkit.projectDir", catalogDir)
            }
        }
    }
}

dependencies {
    implementation(project(":clearkit-ui"))
    implementation(project(":clearkit-view"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    add("perfImplementation", libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
