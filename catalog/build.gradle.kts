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

    defaultConfig {
        applicationId = "io.github.wzgrx.clearkit.catalog"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = computedVersionCode
        versionName = rootProject.file("VERSION").readText().trim()
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
            )
            signingConfig = signingConfigs.getByName("debug")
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
                it.systemProperty("clearkit.projectDir", projectDir.absolutePath)
            }
        }
    }
}

dependencies {
    implementation(project(":clearkit-ui"))
    implementation(project(":clearkit-view"))
    implementation(libs.androidx.activity.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
