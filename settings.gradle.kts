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
        google()
        mavenCentral()
    }
}

rootProject.name = "ClearKit"

include(":clearkit-ui", ":clearkit-view", ":clearkit-bom", ":catalog")
project(":clearkit-ui").projectDir = file("ui/compose")
project(":clearkit-view").projectDir = file("ui/view")
project(":clearkit-bom").projectDir = file("bom")
project(":catalog").projectDir = file("catalog")
