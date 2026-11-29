plugins {
    id("parlance.android.library")
    id("parlance.android.compose")
}

android {
    namespace = "app.parlance.core.designsystem"
}

dependencies {
    // Modules that use the theme get Material 3 and Compose UI with it.
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
}
