// X Voice (issue #142): teaches Parlance how the owner writes, on the phone. Pasted messages and
// exported chat files are analyzed in memory with :core:voice and never copied, stored or sent
// anywhere. A screen recording is read on the recording screen, by Gemini once the owner has checked
// its pictures, and only his own messages come back here. Only the resulting style profiles are stored encrypted in the no-backup folder.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.voice"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core:backupparts"))
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:imports"))
    implementation(project(":core:security"))
    implementation(project(":core:voice"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.core)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
