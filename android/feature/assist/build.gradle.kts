// Parlance Assist (issue #47): the screen-reading prototype (prototypes/assist-capture) in the app.
// Tap the bubble on a chat: an accessibility service that gets no events reads it (or, when that finds
// nothing, one screenshot read on the phone with ML Kit), and the reply screen opens with it. Plain
// Android views, no Compose: the bubble and the consent screen are tiny.
plugins {
    id("parlance.android.library")
    id("parlance.hilt")
}

android {
    namespace = "app.parlance.feature.assist"
}

// CI's log shows why a test failed, since its reports can't be downloaded from here.
tasks.withType<Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    // ConversationHandoff: the chat that was read, in memory only, for the reply screen.
    implementation(project(":core:common"))
    // The screenshot backup: on-device text recognition with the Latin model bundled in the APK.
    implementation(libs.mlkit.text.recognition)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
