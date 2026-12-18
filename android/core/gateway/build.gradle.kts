// Parlance's AI client: asks Google's Gemini API for reply suggestions, straight from the phone with
// the owner's own key (docs/DECISIONS.md, 2026-12-17). Names and contact details are masked, the
// chat is quoted as data, answers are checked, and a daily cap counts requests. Pure Kotlin, so its
// tests run on the plain JVM.
plugins {
    id("parlance.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(libs.okhttp.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.okhttp.mockwebserver)
}
