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
        // Final package name is confirmed before the first Play upload,
        // after the trademark attorney clears the name.
        applicationId = "app.parlance"
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "GATEWAY_URL", "\"$gatewayUrl\"")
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

// TEMPORARY DIAGNOSTICS (issue #28): full stack traces and test output in the CI log, and every
// module's tests run even after a failure. Removed with the fix.
tasks.withType<Test>().configureEach {
    ignoreFailures = true
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
