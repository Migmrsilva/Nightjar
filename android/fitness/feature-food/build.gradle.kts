// Fitness fork: food database, logging, targets, saved meals, barcode scanning (Phase 3). Data lives in its
// own Room database, fitness_food.db (docs/DECISIONS.md, D-031).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

android {
    namespace = "fitness.food"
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

// Room writes each schema version here; the files are committed so every future migration can be
// tested against the exact schema a user's phone holds.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    api(project(":core-daylog"))
    api(project(":core-ui"))
    // The optional photo flow (Phase 6, D-047): the AI names foods, the user matches and weighs them.
    implementation(project(":core-ai"))

    // Same versions as :app, so these resolve to artifacts NOOP already verifies and locks.
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.7.7")

    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    // Real org.json on the JVM test classpath (android.jar only ships throwing stubs), as :app does.
    testImplementation("org.json:json:20240303")
    // A real Room database in JVM tests, the same runner version :app uses.
    testImplementation("org.robolectric:robolectric:4.13")
}

// Resolve :app's exact AndroidX versions, which NOOP's dependency verification covers (D-008).
apply(from = "../app-aligned-versions.gradle.kts")
