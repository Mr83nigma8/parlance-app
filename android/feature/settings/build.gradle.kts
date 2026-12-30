// Settings: the owner's Gemini API key (stored encrypted on the phone), the daily request limit, how
// Parlance's AI handles privacy (issue #26), Parlance Keyboard's main keyboard (issue #27),
// Parlance Assist's bubble (issue #47) and the owner's usernames on each site or app (issue #61).
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.settings"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    // My usernames (issue #61): the owner's usernames, kept encrypted here, used by the reader and the reply screen.
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:gateway"))
    implementation(project(":core:security"))
    // Parlance Keyboard: the main keyboard it switches back to.
    implementation(project(":feature:keyboard"))
    // Parlance Assist: the bubble, and whether screen reading and "Appear on top" are allowed.
    implementation(project(":feature:assist"))
    // Opens ChatGPT's sign-in page from the screen he's on.
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.core)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core)
    // His ChatGPT connection is saved as JSON, encrypted.
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    // The app context for the key store's tests, and saving the test activity's state.
    testImplementation(libs.androidx.test.core)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
