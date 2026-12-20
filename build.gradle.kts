// Top-level build file. Versions live in gradle/libs.versions.toml.
//
// The Android Gradle Plugin compiles Kotlin itself ("built-in Kotlin"), so the
// kotlin-android plugin is not applied anywhere. Declaring the Compose compiler
// plugin here is what pins the Kotlin version for the whole build.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
