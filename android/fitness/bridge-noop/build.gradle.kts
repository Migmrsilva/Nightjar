// Fitness fork: the RecoverySource adapter over the strap app's data. Pure Kotlin: the strap app's
// own types never reach this module. The one read of the strap app's repository is a small shim in
// :app (com.noop.fork.NoopRecoveryReader) that hands this module plain NoopDayRow values, because a
// library module cannot depend on the application module (docs/DECISIONS.md, D-007).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fitness.bridge"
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
    api(project(":core-daylog"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
