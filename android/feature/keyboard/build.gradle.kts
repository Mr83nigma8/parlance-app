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

dependencies {
    // ReplyHandoff: the chosen reply, in memory only.
    implementation(project(":core:common"))

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
