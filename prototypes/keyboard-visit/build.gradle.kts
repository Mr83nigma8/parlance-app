buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Same Kotlin version as the main app (AGP 9's built-in Kotlin, pinned).
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
}
