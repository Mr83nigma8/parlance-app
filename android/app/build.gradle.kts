plugins {
    id("parlance.android.application")
    id("parlance.android.compose")
    id("parlance.hilt")
}

android {
    namespace = "app.parlance"

    defaultConfig {
        // Final package name is confirmed before the first Play upload,
        // after the trademark attorney clears the name.
        applicationId = "app.parlance"
        versionCode = 1
        versionName = "0.1.0"
    }

    // Two versions of the app from one codebase (see docs/DECISIONS.md).
    // They have different package names so both can be installed side by side.
    flavorDimensions += "distribution"
    productFlavors {
        create("playSafe") {
            dimension = "distribution"
            resValue("string", "app_name", "Parlance")
        }
        create("full") {
            dimension = "distribution"
            applicationIdSuffix = ".full"
            versionNameSuffix = "-full"
            resValue("string", "app_name", "Parlance Full")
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
        resValues = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:welcome"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
}
