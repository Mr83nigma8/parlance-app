plugins {
    id("parlance.android.application")
    id("parlance.android.compose")
    id("parlance.hilt")
}

android {
    namespace = "app.parlance"

    defaultConfig {
        // One app with every feature (issue #39). Test builds add .debug (see buildTypes).
        applicationId = "app.parlance"
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            // The Galaxy Z Fold8 is arm64, so the APK leaves out native code for other CPUs
            // (SQLCipher and Compose graphics libraries: the test APK went from 44 MB to 39 MB).
            // CI checks the APK has arm64-v8a code only.
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        // Test builds only (package names ending in .debug). The key is checked
        // in on purpose so every new test build installs over the last one. It
        // can't publish to Google Play: release builds use the Play upload key.
        getByName("debug") {
            storeFile = file("test-signing.p12")
            storeType = "pkcs12"
            storePassword = "parlance-test"
            keyAlias = "parlance-test"
            keyPassword = "parlance-test"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:gateway"))
    // X Vault: Hilt picks up its module. No screen uses it yet.
    implementation(project(":core:vault"))
    // Parlance Keyboard: its service joins the app's manifest and reads the app's reply handoff.
    implementation(project(":feature:keyboard"))
    implementation(project(":feature:reply"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:welcome"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
}
