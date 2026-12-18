// X Vault: the encrypted on-phone storage for Connections, and wrong-person protection.
// Room 3 on SQLCipher. The database key is random and is stored only wrapped by an
// Android Keystore key (see docs/DECISIONS.md).
plugins {
    id("parlance.android.library")
    id("parlance.hilt")
}

android {
    namespace = "app.parlance.core.vault"
}

dependencies {
    api(project(":core:model"))
    // The Keystore key wrapping, shared with the Gemini key in Settings.
    implementation(project(":core:security"))

    implementation(libs.androidx.room3.runtime)
    add("ksp", libs.androidx.room3.compiler)
    implementation(libs.androidx.sqlite.core)
    implementation(libs.sqlcipher.android)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    // TEST ONLY: Room on Robolectric's plain (unencrypted) SQLite, because SQLCipher's native
    // library is built for Android and can't load on the JVM.
    testImplementation(libs.androidx.sqlite.framework)
}
