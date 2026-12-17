plugins {
    alias(libs.plugins.android.application)
}

// Throwaway prototype: tests how well X Assist can read a chat on screen, on the phone.
// No network permission (see the manifest), no AI, and nothing it reads is saved or logged.
android {
    namespace = "app.parlance.prototype.assist"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "app.parlance.prototype.assist"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-prototype"
        // The Galaxy Z Fold8 is a 64-bit ARM phone; this keeps ML Kit's model code small.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        // The same checked-in test key as the main app's test builds.
        getByName("debug") {
            storeFile = rootProject.file("../../android/app/test-signing.p12")
            storeType = "pkcs12"
            storePassword = "parlance-test"
            keyAlias = "parlance-test"
            keyPassword = "parlance-test"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            // The Robolectric layout tests need the app's resources.
            isIncludeAndroidResources = true
        }
    }

    lint {
        abortOnError = true
    }
}

// List every test result in the build log, so CI shows exactly what ran.
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
    }
}

dependencies {
    implementation(libs.mlkit.text.recognition)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
