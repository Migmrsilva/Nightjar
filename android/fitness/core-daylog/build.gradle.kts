// Fitness fork: DayLog table, date utilities and the models shared by every fitness module.
// Plugins are applied without a version: both ship inside the AGP and Kotlin jars that the root
// build already loads, so no new artifact has to pass NOOP's dependency verification.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fitness.daylog"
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
}

dependencies {
    // Same versions as :app, so these resolve to artifacts NOOP already verifies and locks.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    testImplementation("junit:junit:4.13.2")
}
