// Client for Parlance's AI gateway (backend/): builds requests within the gateway's limits
// and calls it over HTTPS. Pure Kotlin, so its tests run on the plain JVM.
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

tasks.named<Test>("test") {
    // GatewayContractTest compares this module with the gateway's own source,
    // so a change there re-runs the tests.
    inputs.files(
        rootProject.file("../backend/src/routes/schemas.ts"),
        rootProject.file("../backend/src/app.ts"),
        rootProject.file("../backend/src/auth/verifier.ts"),
    ).withPropertyName("gatewaySource").withPathSensitivity(PathSensitivity.RELATIVE)
}
