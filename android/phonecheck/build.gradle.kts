// The check on a real Android system in the cloud (.github/workflows/phone-check.yml). It only has
// tests, which run in an app of their own and use Parlance the way a person does. Nothing here is
// part of the owner's app.
plugins {
    id("parlance.android.library")
}

android {
    namespace = "app.parlance.phonecheck"
}

dependencies {
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
