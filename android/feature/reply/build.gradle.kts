plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
    id("parlance.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.parlance.feature.reply"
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
    implementation(project(":core:gateway"))
    implementation(project(":core:model"))
    implementation(project(":core:momentum"))
    implementation(project(":core:replycheck"))
    implementation(project(":core:similarity"))
    implementation(project(":core:vault"))
    // What now? and warnings, worked out on the phone from the chat on screen.
    implementation(project(":feature:chatcheck"))
    // Parlance Keyboard: whether it's turned on, and the phone's keyboard list.
    implementation(project(":feature:keyboard"))
    // Android's photo picker, for screenshots (issue #51).
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.core)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    // Saves the test activity's state, to check that no conversation or person detail is in it.
    testImplementation(libs.androidx.test.core)
    // TEST ONLY: real X Vault logic on Robolectric's plain SQLite for issue #62 tests.
    testImplementation(libs.androidx.sqlite.core)
    testImplementation(libs.androidx.sqlite.framework)
    // Registers the empty activity that Compose UI tests host their content in.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
