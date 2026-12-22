// Fitness fork: the insights engine (daily logs, baselines, flags, correlations), the insights screen and
// the strap debug screen. The daily job lives in :app, which already has WorkManager.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fitness.insights"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        // Must match :app (Kotlin 1.9.24).
        kotlinCompilerExtensionVersion = "1.5.14"
    }
}

dependencies {
    api(project(":core-daylog"))
    implementation(project(":bridge-noop"))
    // Training days and the exercise library for the insights (Phase 2).
    implementation(project(":feature-gym"))
    // Food days and the protein target for the insights (Phase 3, D-035).
    implementation(project(":feature-food"))
    // The weekly AI review and "Copy for Claude" (Phase 6, D-046).
    implementation(project(":core-ai"))

    // Same versions as :app, so these resolve to artifacts NOOP already verifies and locks.
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}

// Resolve :app's exact AndroidX versions, which NOOP's dependency verification covers (D-008).
apply(from = "../app-aligned-versions.gradle.kts")
