// Parlance Keyboard in visit mode (issue #27): an input method that inserts the reply chosen on the
// reply screen, then switches straight back to the owner's main keyboard. Plain Android views, no
// Compose: the panel is small, and views start fastest inside a keyboard.
plugins {
    id("parlance.android.library")
    id("parlance.hilt")
}

android {
    namespace = "app.parlance.feature.keyboard"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    // ReplyHandoff: the chosen reply, in memory only.
    implementation(project(":core:common"))

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
