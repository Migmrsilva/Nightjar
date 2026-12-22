// Fitness fork: the on-device AI helper, a separate Gradle build (docs/DECISIONS.md, D-044).
//
// It is not part of NOOP's build. Google's on-device runtime (LiteRT-LM) needs Kotlin 2.4 and a newer Android
// Gradle plugin, NOOP builds with Kotlin 1.9 and AGP 8.5, so the model runs in this small second app and the
// fitness app talks to it (core-ai, OnDeviceEngine). It has its own Gradle wrapper (9.1.0). Build it from this
// directory with:
//   ./gradlew assembleDebug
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

rootProject.name = "fitness-ai-helper"
