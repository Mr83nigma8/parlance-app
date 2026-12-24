// In-app Help guide (issue #191): plain-language guide to every Parlance feature, search, and
// "Something isn't working" troubleshooting. Completely offline — no screenshots or internet.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.help"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.androidx.test.core)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
