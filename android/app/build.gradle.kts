plugins {
    id("parlance.android.application")
    id("parlance.android.compose")
    id("parlance.hilt")
}

// The AI gateway's address for this build, from the Gradle property parlanceGatewayUrl
// (for example -PparlanceGatewayUrl=https://…). Empty, the default, means this build isn't
// connected to AI, and the reply screen says so.
val gatewayUrl: String = providers.gradleProperty("parlanceGatewayUrl").getOrElse("").trim()
require(gatewayUrl.isEmpty() || Regex("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~/-]*)?").matches(gatewayUrl)) {
    "parlanceGatewayUrl must be an https:// address without spaces, quotes or a query."
}

android {
    namespace = "app.parlance"

    defaultConfig {
        // One app with every feature (issue #39). Test builds add .debug (see buildTypes).
        applicationId = "app.parlance"
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "GATEWAY_URL", "\"$gatewayUrl\"")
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
    implementation(project(":feature:reply"))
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
