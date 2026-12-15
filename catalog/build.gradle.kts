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

    val verParts = rootProject.file("VERSION").readText().trim().substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
    val computedVersionCode = (verParts.getOrElse(0) { 2 } * 10000) + (verParts.getOrElse(1) { 0 } * 100) + verParts.getOrElse(2) { 0 }

    val selectedTestBuildType = providers
        .gradleProperty("clearkit.androidTestBuildType")
        .orElse("debug")
        .get()

    defaultConfig {
        applicationId = "io.github.wzgrx.clearkit.catalog"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = computedVersionCode
        versionName = rootProject.file("VERSION").readText().trim()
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
            all {
                it.systemProperty(
                    "clearkit.recordGoldens",
                    providers.gradleProperty("clearkit.recordGoldens").orElse("false").get(),
                )
                it.systemProperty(
                    "clearkit.recordOnly",
                    providers.gradleProperty("clearkit.recordOnly").orElse("").get(),
                )
                it.systemProperty("clearkit.projectDir", projectDir.absolutePath)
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
