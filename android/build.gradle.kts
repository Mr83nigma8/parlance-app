buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // AGP 9 has Kotlin built in and brings its own Kotlin Gradle plugin.
        // Pinning it to the catalog's Kotlin version keeps it in step with the
        // Compose compiler plugin, which must match it exactly.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
