// Dashboard and reminders (issue #139): what's coming up, the owner's own reminders, and their
// notifications. Reminders are stored encrypted, with person IDs and never names. Nothing here
// sends a message or uses the network.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.dashboard"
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
    implementation(project(":core:model"))
    implementation(project(":core:occasions"))
    implementation(project(":core:reminders"))
    implementation(project(":core:security"))
    implementation(project(":core:vault"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.core)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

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
