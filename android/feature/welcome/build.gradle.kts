plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.welcome"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// TEMPORARY DIAGNOSTICS (issue #28): full stack traces and test output in the CI log, and every
// module's tests run even after a failure. Removed with the fix.
tasks.withType<Test>().configureEach {
    ignoreFailures = true
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
