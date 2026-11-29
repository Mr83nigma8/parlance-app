plugins {
    alias(libs.plugins.android.application)
}

// Throwaway prototype: tests X Keyboard's "visit mode" on real phones.
// No libraries, no network permission, fixed sample text only.
android {
    namespace = "app.parlance.prototype.keyboard"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "app.parlance.prototype.keyboard"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-prototype"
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
}

// List every test result in the build log, so CI shows exactly what ran.
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
    }
}

dependencies {
    testImplementation(libs.junit)
}
