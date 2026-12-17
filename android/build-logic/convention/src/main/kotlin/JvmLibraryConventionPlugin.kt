import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** Pure Kotlin modules with no Android dependency, tested on the plain JVM. */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("org.jetbrains.kotlin.jvm")
            extensions.configure<JavaPluginExtension> {
                sourceCompatibility = ParlanceSdk.JAVA
                targetCompatibility = ParlanceSdk.JAVA
            }
            extensions.configure<KotlinJvmProjectExtension> {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                }
            }
            dependencies {
                add("testImplementation", libs.findLibrary("junit").get())
            }
            configureTestLogging()
            // The Android CI command runs testDebugUnitTest in every module. Pure Kotlin modules
            // answer to that name too, so their tests run without listing each one in the workflow.
            tasks.register("testDebugUnitTest") {
                group = "verification"
                description = "Runs this module's tests (the same as test), under the Android CI task name."
                dependsOn("test")
            }
        }
    }
}
