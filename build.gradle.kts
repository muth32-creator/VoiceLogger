// Top-level build file: only the plugin versions live here.
plugins {
    // Android Gradle Plugin 9 (it compiles Kotlin by itself, no separate Kotlin plugin needed).
    id("com.android.application") version "9.2.1" apply false
    // Jetpack Compose compiler. Its version must match the Kotlin version AGP 9.2 uses (2.2.10).
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}
