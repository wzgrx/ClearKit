import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication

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
                }
            }
        }
    }
}
