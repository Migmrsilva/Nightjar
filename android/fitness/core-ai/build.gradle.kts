// Fitness fork: the optional AI layer (spec, "Optional AI layer"; docs/DECISIONS.md, D-044 to D-047).
// Every core feature works with it switched off, which is the default.
//
// Providers: on-device Gemma through the separate helper app (fitness/ai-helper), a local OpenAI-compatible
// server, and Claude with the user's own key. No new dependency: HTTP is HttpURLConnection, JSON is org.json,
// the key is sealed with the Android Keystore.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fitness.ai"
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

    // The prompts are versioned text files in core-ai/prompts (spec). They ship as Java resources, so the
    // JVM unit tests read the very files the app sends.
    sourceSets["main"].resources.srcDir("prompts")
}

dependencies {
    api(project(":core-daylog"))
    implementation(project(":core-ui"))

    // Same versions as :app, so these resolve to artifacts NOOP already verifies and locks.
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    // Real org.json on the JVM test classpath (android.jar only ships throwing stubs), as :app does.
    testImplementation("org.json:json:20240303")
}

// Resolve :app's exact AndroidX versions, which NOOP's dependency verification covers (D-008).
apply(from = "../app-aligned-versions.gradle.kts")
