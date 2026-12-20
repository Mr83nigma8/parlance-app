// X Vault's People screens (issue #56): the list of people and a page for each person, on top of
// the encrypted vault in :core:vault. Linking, merging and splitting go through the vault's
// proposal-and-confirm flow. Nothing about a person is logged or put in saved state.
plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.connections"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:vault"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.core)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    // Saves the test activity's state, to check that nothing about a person is in it.
    testImplementation(libs.androidx.test.core)
    // The screens' ViewModel made with the test activity's saved state, as Hilt makes it in the app.
    testImplementation(libs.androidx.lifecycle.viewmodel.compose)
    // Back inside People and Back out of it, through the app's own navigation.
    testImplementation(libs.androidx.navigation3.ui)
    testImplementation(libs.androidx.lifecycle.viewmodel.navigation3)
    // TEST ONLY: the vault on Robolectric's plain (unencrypted) SQLite, because SQLCipher's native
    // library is built for Android and can't load on the JVM.
    testImplementation(libs.androidx.sqlite.core)
    testImplementation(libs.androidx.sqlite.framework)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
