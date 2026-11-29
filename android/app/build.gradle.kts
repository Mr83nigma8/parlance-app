plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.parlance"
    // Android 17 with its newest minor SDK update (37.2, QPR2). Minor SDK
    // updates add APIs but no behavior changes; targetSdk stays 37.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        // Final package name is confirmed before the first Play upload,
        // after the trademark attorney clears the name.
        applicationId = "app.parlance"
        // Android 10: RoleManager's assistant role, which X Assist uses.
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

// List every test result in the build log, so CI shows exactly what ran.
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
