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

rootProject.name = "NOOP"
include(":app")

// FORK: fitness modules live under android/fitness/ (docs/FORK_CHANGES.md, FC-001).
listOf("core-daylog", "core-ui", "bridge-noop", "feature-gym", "feature-food", "feature-insights", "core-ai", "feature-backup").forEach {
    include(":$it")
    project(":$it").projectDir = file("fitness/$it")
}
