// The check on a real Android system in the cloud (.github/workflows/phone-check.yml). It only has
// tests, which run in an app of their own and use Parlance the way a person does. Nothing here is
// part of the owner's app.
plugins {
    id("parlance.android.library")
    alias(libs.plugins.kotlin.serialization)
}

/**
 * What Parlance works out on the phone itself: chat check, days and times in messages, imports and so on.
 * Every build tests it on a computer. Android's own text, date and XML code differs from a computer's, so
 * the same tests also run here: the text-message import once used code Android doesn't have (2026-12-28).
 */
val workedOutOnThePhone = listOf(
    "biocheck", "checkin", "common", "dates", "factmerge", "followups", "framepick", "imports", "insights",
    "keyboardprefs", "lineup", "makeover", "model", "momentum", "occasions", "onboarding", "photolib",
    "photoquality", "pose", "ratings", "reminders", "replycheck", "shield", "similarity", "stitch", "studio",
    "timeparse", "topics", "vaultexport", "voice",
)

android {
    namespace = "app.parlance.phonecheck"
    sourceSets.named("androidTest") {
        for (module in workedOutOnThePhone) {
            // Its own code too, not the finished module: some tests look at internal parts.
            kotlin.directories.add("../core/$module/src/main/kotlin")
            kotlin.directories.add("../core/$module/src/test/kotlin")
            resources.directories.add("../core/$module/src/test/resources")
        }
    }
}

dependencies {
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.kotlinx.serialization.json)
}
