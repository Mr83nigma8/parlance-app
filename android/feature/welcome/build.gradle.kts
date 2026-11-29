plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.welcome"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
