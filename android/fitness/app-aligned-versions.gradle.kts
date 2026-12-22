// Fitness fork: applied by every fitness Compose module (`apply(from = "../app-aligned-versions.gradle.kts")`).
//
// NOOP verifies every dependency artifact against android/gradle/verification-metadata.xml, which was
// generated from :app's own graph. On its own, Compose resolves OLDER AndroidX versions than :app does,
// and NOOP has no checksums for those, so the build fails verification. Declaring :app's own versions
// here makes a fitness module resolve exactly the artifacts :app already resolves, verifies and locks.
// Nothing new reaches the APK. See docs/DECISIONS.md, D-008. Keep in step with android/app/build.gradle.kts
// after every upstream merge.
dependencies {
    // :app's direct pins.
    add("implementation", "androidx.core:core-ktx:1.13.1")
    add("implementation", "androidx.activity:activity-compose:1.9.0")
    add("implementation", "androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    add("implementation", "androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    add("implementation", "androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    add("implementation", "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Transitive versions as locked in android/app/gradle.lockfile (fullDebugRuntimeClasspath).
    // Constraints only: they align a version when something already depends on it, and add nothing.
    constraints {
        add("implementation", "androidx.collection:collection:1.4.0")
        // navigation-compose 2.7.7 asks for these older versions; :app's lockfile pins the newer ones
        // before resolution starts, so NOOP has checksums only for those.
        add("implementation", "androidx.collection:collection-ktx:1.4.0")
        add("implementation", "androidx.compose.runtime:runtime:1.6.8")
        add("implementation", "androidx.compose.runtime:runtime-saveable:1.6.8")
        add("implementation", "androidx.arch.core:core-common:2.2.0")
        add("implementation", "androidx.startup:startup-runtime:1.1.1")
        add("implementation", "androidx.annotation:annotation:1.8.0")
        // A module that reaches navigation-compose through another fitness module (insights through the gym)
        // meets its older foundation request before the Compose BOM's; these hold it to :app's locked one.
        add("implementation", "androidx.compose.foundation:foundation:1.6.8")
        add("implementation", "androidx.compose.foundation:foundation-layout:1.6.8")
    }
}
