// About you (owner request, 2026-12-30): what he likes, how he jokes and what he's looking for, in his own
// notes, so ideas and rewrites can say true things about him. ChatGPT knows a lot of that already, but gives no
// other app its memory, so he asks it a ready-made question and pastes the answer here. Notes are read on the
// phone and stored encrypted in the no-backup folder. They go to Gemini only along with something he asks for.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.aboutyou"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core:backupparts"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:gateway"))
    implementation(project(":core:security"))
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
