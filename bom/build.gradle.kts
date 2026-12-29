plugins {
    `java-platform`
    `maven-publish`
}

val clearKitVersion = providers.fileContents(rootProject.layout.projectDirectory.file("VERSION")).asText.map { it.trim() }

group = "io.github.wzgrx.clearkit"
version = clearKitVersion.get()

dependencies {
    constraints {
        api(project(":clearkit-ui"))
        api(project(":clearkit-view"))
    }
}

publishing {
    publications {
        create<MavenPublication>("bom") {
            from(components["javaPlatform"])
            groupId = "io.github.wzgrx.clearkit"
            artifactId = "clearkit-bom"
            version = clearKitVersion.get()
            pom {
                name.set("ClearKit BOM")
                description.set("Bill of Materials aligning ClearKit :clearkit-ui and :clearkit-view versions.")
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
