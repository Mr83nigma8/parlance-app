// Screen recordings (issue #118): picks clear frames on the phone, lets the owner check them, and
// then reads a chat, suggests details for one person, or saves the frames to the gallery. The video
// and the frames are never written to disk by Parlance, except frames the owner saves to the gallery.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.recording"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:factmerge"))
    implementation(project(":core:framepick"))
    implementation(project(":core:gateway"))
    implementation(project(":core:model"))
    implementation(project(":core:stitch"))
    implementation(project(":core:vault"))
    // How People names apps and websites, so a username is linked the same way from both screens.
    implementation(project(":feature:connections"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.core)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    // TEST ONLY: real X Vault logic on Robolectric's plain SQLite.
    testImplementation(libs.androidx.sqlite.core)
    testImplementation(libs.androidx.sqlite.framework)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
