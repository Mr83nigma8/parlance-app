// X Makeover (issue #158): live profile writing tips via :core:biocheck and readiness report +
// top priorities via :core:makeover. Drafts and saved reports are stored encrypted in the
// no-backup folder. Nothing leaves the device.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.makeover"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core:backupparts"))
    implementation(project(":core:biocheck"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:gateway"))
    implementation(project(":core:makeover"))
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
