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
        // Every CI build must install over the last one, so versionCode is the Android
        // workflow's GitHub Actions run number, which only goes up (issue #41). Renaming
        // android.yml would start the count again at 1. Builds outside CI use 1.
        val buildNumber = providers.environmentVariable("GITHUB_RUN_NUMBER").map { it.toInt() }.getOrElse(1)
        versionCode = buildNumber
        // The build number is also the last part of the version, so the welcome screen and
        // Android's App info show which build is installed, for example "0.1.52" (owner, 2026-12-19).
        versionName = "0.1.$buildNumber"
        ndk {
            // The Galaxy Z Fold8 is arm64, so the APK leaves out native code for other CPUs
            // (SQLCipher and Compose graphics libraries: the test APK went from 44 MB to 39 MB).
            // CI checks the APK has arm64-v8a code only.
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        // The checked-in test key signs both build types here, so a build needs no secrets. The
        // publish job then signs the owner's app again with his private key, which only he can
        // unlock (.github/scripts/sign-release.sh; owner request, 2026-12-24).
        getByName("debug") {
            storeFile = file("test-signing.p12")
            storeType = "pkcs12"
            storePassword = "parlance-test"
            keyAlias = "parlance-test"
            keyPassword = "parlance-test"
        }
    }

    buildTypes {
        // Only for tests in CI. Its own package, so it never replaces the owner's app.
        debug {
            applicationIdSuffix = ".debug"
        }
        // The owner's app: Parlance.apk on the parlance-latest release (issue #41).
        release {
            // Not debuggable, so run-as and debuggers can't reach the app's files or keys.
            // CI checks the APK for this.
            isDebuggable = false
            // R8 leaves out code and pictures nothing uses, so the app is a smaller download and
            // opens faster. A missing keep rule would only show up as a crash on the phone, so the
            // phone check (.github/workflows/phone-check.yml) opens every screen of this same build.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:gateway"))
    // X Vault: Hilt picks up its module. The People screens use it.
    implementation(project(":core:vault"))
    // Parlance Assist: its reader, bubble and screenshot backup join the app's manifest, and hand the
    // chat they read to the reply screen.
    implementation(project(":feature:aboutyou"))
    implementation(project(":feature:assist"))
    // X Vault's People screens (issue #56).
    implementation(project(":feature:connections"))
    // Parlance Keyboard: its service joins the app's manifest and reads the app's reply handoff.
    implementation(project(":feature:keyboard"))
    // Screen recordings: frames for a chat, a profile or the gallery (issue #118).
    implementation(project(":feature:recording"))
    // Reminders (issue #139) and his own photos (issue #140).
    implementation(project(":feature:dashboard"))
    implementation(project(":feature:photos"))
    // Date ideas (issue #141) and how he writes (issue #142).
    implementation(project(":feature:dates"))
    implementation(project(":feature:voice"))
    // Makeover, keep in touch, topics, face-off, keyboard rules and plan finder (issues #158, #163, #164 and #166 to #168).
    implementation(project(":core:keyboardprefs"))
    implementation(project(":core:makeover"))
    implementation(project(":feature:faceoff"))
    implementation(project(":feature:keepintouch"))
    implementation(project(":feature:keyboardrules"))
    implementation(project(":feature:makeover"))
    // Help inside the app (issue #191).
    implementation(project(":feature:help"))
    implementation(project(":feature:planfinder"))
    implementation(project(":feature:topics"))
    // Photo editor, check-ins, timer camera and setup (issues #157, #160, #161 and #162).
    implementation(project(":feature:pose"))
    implementation(project(":feature:safedate"))
    implementation(project(":feature:setup"))
    implementation(project(":feature:studio"))
    // Backup of the people in X Vault (issue #159).
    implementation(project(":feature:backup"))
    // Chat check (issue #151) and results (issue #152).
    implementation(project(":feature:chatcheck"))
    implementation(project(":feature:insights"))
    implementation(project(":feature:reply"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:welcome"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
}
