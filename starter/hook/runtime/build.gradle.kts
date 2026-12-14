plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.clearkit.starter.hook.runtime"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // 选表策略、“符号表 → 反射对象”、安全 Hook 护盾与宿主版本检查均来自 DexAdapt。
    api(libs.dexadapt.runtime)
    api(libs.dexadapt.hooks)
    api(libs.dexadapt.android.runtime)
    api(project(":core:model"))
    api(project(":core:symbols"))
    compileOnly(libs.libxposed.api)
    testImplementation(libs.junit)
}
