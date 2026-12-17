plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
}

android {
    namespace = "app.parlance.core.designsystem"
}

dependencies {
    // Modules that use the theme get Material 3 and Compose UI with it.
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    // Window size classes. Screens use PaneLayout and AdaptivePanes from this module instead.
    implementation(libs.androidx.compose.material3.adaptive)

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
