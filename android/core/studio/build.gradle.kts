// Non-destructive edit model, undo/redo history, JSON codec and CPU reference renderer for X Studio.
// No Android, network or logging.
plugins {
    id("parlance.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
}
