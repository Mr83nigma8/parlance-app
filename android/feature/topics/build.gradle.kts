// Things to talk about (issue #166): browse curated conversation prompts from :core:topics,
// optionally matched against one person's confirmed interests, hobbies and activities in X Vault.
// Saved and used marks hold opaque person IDs and prompt IDs only, encrypted in noBackupFilesDir.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.topics"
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
    implementation(project(":core:security"))
    implementation(project(":core:topics"))
    implementation(project(":core:vault"))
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
    // TEST ONLY: real X Vault logic on Robolectric's plain SQLite.
    testImplementation(libs.androidx.sqlite.core)
    testImplementation(libs.androidx.sqlite.framework)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
