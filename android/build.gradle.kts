buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // AGP 9 has Kotlin built in and brings its own Kotlin Gradle plugin.
        // Pinning it to the catalog's Kotlin version keeps it in step with the
        // Compose and serialization compiler plugins, which must match it exactly.
        // It also provides org.jetbrains.kotlin.jvm for pure Kotlin modules.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}
