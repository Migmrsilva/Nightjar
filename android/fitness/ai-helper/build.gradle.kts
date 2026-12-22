import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

// Fitness fork: the on-device AI helper app (docs/DECISIONS.md, D-044). See settings.gradle.kts for why it is a
// separate build. Every artifact is checked against gradle/verification-metadata.xml, like NOOP's build.
plugins {
    // LiteRT-LM 0.20.1 ships Java 25 class files: NOOP's Android Gradle plugin (8.5.2) cannot dex them, 9.0.1
    // can. It carries Kotlin 2.4 metadata, hence Kotlin 2.4.21. gradle.properties keeps the classic Kotlin
    // plugin instead of AGP 9's built-in Kotlin.
    id("com.android.application") version "9.0.1"
    id("org.jetbrains.kotlin.android") version "2.4.21"
}

// Release signing reads the same git-ignored keystore.properties as NOOP, so both apps carry the same
// signature: the helper only answers an app signed like itself.
val keystorePropsFile = file("../../keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "fitness.ai.helper"
    compileSdk = 35

    defaultConfig {
        applicationId = "fitness.ai.helper"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        getByName("debug") {
            // NOOP's shared debug key, so a debug helper and a debug fitness app trust each other.
            val forkDebugKeystore = file("../../fork-debug.keystore")
            if (forkDebugKeystore.exists()) {
                storeFile = forkDebugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        create("release") {
            if (keystorePropsFile.exists()) {
                // Relative paths in keystore.properties are relative to android/, as in NOOP's build.
                val path = keystoreProps.getProperty("storeFile")
                storeFile = if (File(path).isAbsolute) File(path) else file("../../$path")
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystorePropsFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Google's on-device LLM runtime (Apache 2.0). Used by this helper only.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    // Already a dependency of LiteRT-LM at this version; named because the helper uses it directly.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    testImplementation("junit:junit:4.13.2")
}
