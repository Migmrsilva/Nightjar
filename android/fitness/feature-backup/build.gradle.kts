// Fitness fork: one file that holds everything the fitness modules keep on the phone (the food and gym
// databases, progress photos, the insights' and AI's preferences), saved where the user picks and restored
// from there (docs/DECISIONS.md, D-057). NOOP's own `.noopbak` covers the strap data and none of this.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fitness.backup"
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
    api(project(":core-ui"))
    // The databases and the photo folder this backs up.
    implementation(project(":feature-food"))
    implementation(project(":feature-gym"))
    // The preferences files: the running experiment (insights) and the AI choices, never the API key.
    implementation(project(":feature-insights"))
    implementation(project(":core-ai"))

    // Same versions as :app, so these resolve to artifacts NOOP already verifies and locks.
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    // Real org.json on the JVM test classpath (android.jar only ships throwing stubs), as :app does.
    testImplementation("org.json:json:20240303")
    // Real Room databases in JVM tests, the same runner version :app uses.
    testImplementation("org.robolectric:robolectric:4.13")
}

// Resolve :app's exact AndroidX versions, which NOOP's dependency verification covers (D-008).
apply(from = "../app-aligned-versions.gradle.kts")
