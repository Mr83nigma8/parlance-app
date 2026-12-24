// Plan finder (issue #168): finds times and meetup plans in a pasted message with :core:timeparse,
// handles two-date ambiguity, DST transitions, and past times, and opens the owner's calendar app
// with an ACTION_INSERT intent (no calendar permission). Pasted text stays in memory only.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.planfinder"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:timeparse"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.core)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.androidx.test.core)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
