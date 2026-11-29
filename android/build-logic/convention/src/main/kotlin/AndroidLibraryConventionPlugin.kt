import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/** Android library modules (core and feature): same SDK, Java, unit-test and lint settings as the app. */
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.library")
            extensions.configure<LibraryExtension> {
                compileSdk {
                    version = release(ParlanceSdk.COMPILE) {
                        minorApiLevel = ParlanceSdk.COMPILE_MINOR
                    }
                }
                buildToolsVersion = ParlanceSdk.BUILD_TOOLS
                defaultConfig {
                    minSdk = ParlanceSdk.MIN
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                }
                compileOptions {
                    sourceCompatibility = ParlanceSdk.JAVA
                    targetCompatibility = ParlanceSdk.JAVA
                }
                testOptions {
                    unitTests {
                        // Robolectric UI tests need the module's resources.
                        isIncludeAndroidResources = true
                    }
                }
                lint {
                    abortOnError = true
                }
            }
            dependencies {
                add("testImplementation", libs.findLibrary("junit").get())
            }
            configureTestLogging()
        }
    }
}
