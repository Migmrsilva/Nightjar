// Fitness fork: exercise library, routines, logging, rest timer, history (Phase 1); progression and
// programs follow in Phase 2. Data lives in its own Room database, fitness_gym.db (docs/DECISIONS.md, D-016).
import java.util.Properties

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

// Exercise pictures, for a personal build only (docs/DECISIONS.md, D-024). They are not public domain,
// so they live outside the repository, in the folder `fitness.gymAssets` names in android/local.properties
// (made by tools/prepare_exercise_images.py). Only debug builds pick them up; without the setting a
// build has no pictures and the screens show none.
val gymAssets: File? = rootProject.file("local.properties")
    .takeIf { it.isFile }
    ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }
    ?.getProperty("fitness.gymAssets")
    ?.let { File(it) }
if (gymAssets != null && !gymAssets.isDirectory) {
    logger.warn("fitness.gymAssets points to $gymAssets, which is not a folder: building without exercise pictures.")
}

android {
    namespace = "fitness.gym"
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

    sourceSets {
        getByName("debug") {
            gymAssets?.takeIf { it.isDirectory }?.let { assets.srcDir(it) }
        }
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
    // AI program drafts and "Copy for Claude" in the program builder (Phase 6, D-046).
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
